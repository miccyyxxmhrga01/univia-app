package com.example.kayara

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.TouchDelegate
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.SupabaseDatabase
import java.util.Locale
import java.util.WeakHashMap
import com.example.kayara.CoordinatorKit as K

/**
 * Workspace role switcher (user request 2026-11-18): a student can be President of one organization and an officer
 * (for example Senator) of another. The role line under "Univia" becomes a chip ("President · CSG ▾") that opens
 * "Switch workspace role", listing every role with the current one ticked. Roles come from server-checked access
 * and current officer assignments, the same data as Profile → Switch workspace; every destination still checks
 * its own permissions. The chip appears only when the account has more than one role.
 */
internal object WorkspaceRoleSwitcher {
    data class Role(
        val workspace: AccountScreens.Workspace,
        val organizationId: String,
        val organizationName: String,
        val label: String,
        val icon: Int,
        val title: String = label,
        val subtitle: String = "",
    )

    private data class ChipTheme(val tint: Int, val border: Int, val g1: Int, val g2: Int, val ink: Int, val icon: Int)
    private fun themeOf(ws: AccountScreens.Workspace) = when (ws) {
        AccountScreens.Workspace.PRESIDENT -> ChipTheme(0xFFF1EAFF.toInt(), 0x387C3AED, 0xFFB49AFF.toInt(), 0xFF5B21B6.toInt(), 0xFF171044.toInt(), R.drawable.co_ic_building)
        AccountScreens.Workspace.OFFICER -> ChipTheme(0xFFE9F2FF.toInt(), 0x381558BB, 0xFF7CB8FF.toInt(), 0xFF1558BB.toInt(), 0xFF142B66.toInt(), R.drawable.co_ic_id_card)
        AccountScreens.Workspace.STUDENT -> ChipTheme(0xFFF1ECFE.toInt(), 0x336024E8, 0xFFA594FF.toInt(), 0xFF4C1D95.toInt(), 0xFF171044.toInt(), R.drawable.co_ic_home)
        AccountScreens.Workspace.COORDINATOR -> ChipTheme(0xFFE4F8FC.toInt(), 0x380B6E86, 0xFF5EEAD4.toInt(), 0xFF0B6E86.toInt(), 0xFF114557.toInt(), R.drawable.co_ic_shield)
    }

    /** The last roles loaded for the signed-in account, so the chip and list show at once and then refresh. */
    private var cache: Pair<String, List<Role>>? = null
    private val chips = WeakHashMap<TextView, Boolean>()

    /** Every role the account has: President roles, officer positions, Student Home, Coordinator. */
    fun load(activity: Activity, done: (List<Role>) -> Unit, failed: () -> Unit) {
        val db = SupabaseDatabase.getInstance()
        val uid = SupabaseAuth.getInstance().currentUser?.uid ?: return failed()
        fun live() = !activity.isFinishing && !activity.isDestroyed && SupabaseAuth.getInstance().currentUser?.uid == uid
        fun fail() { if (live()) failed() }
        db.accountAccess().addOnSuccessListener(activity) { access ->
            db.collection("memberships").whereEqualTo("studentId", uid).get(useCache = false).addOnSuccessListener(activity) { memberships ->
                db.collection("organizations").get(useCache = false).addOnSuccessListener(activity) { organizations ->
                    if (!live()) return@addOnSuccessListener
                    fun entry(record: DocumentSnapshot) = CoordinatorEntry(record.id, record.data.orEmpty())
                    val orgEntries = organizations.documents.map(::entry)
                    val orgById = orgEntries.associateBy { it.id }
                    val officers = OfficerWorkspaceData.currentAssignments(memberships.documents.map(::entry), orgEntries)
                    // A President's own membership can also carry the position "President"; the President workspace
                    // already covers that organization, so it isn't listed again as an officer role.
                    val led = access.organizations.map { it.id }.toSet()
                    val roles = buildList {
                        access.organizations.sortedBy { it.name.lowercase(Locale.ROOT) }.forEach {
                            val ay = orgById[it.id]?.text("currentAcademicYear").orEmpty()
                            val sub = if (ay.isNotBlank()) "President · AY $ay" else "President"
                            add(Role(AccountScreens.Workspace.PRESIDENT, it.id, it.name, "President · ${it.name}", R.drawable.co_ic_building, it.name, sub))
                        }
                        officers.filterNot { it.first.id in led }.sortedBy { it.first.name.lowercase(Locale.ROOT) }.forEach { (org, member) ->
                            val pos = member.text("position").ifBlank { "Officer" }
                            val term = member.text("officerTerm").ifBlank { org.text("currentAcademicYear") }
                            val sub = if (term.isNotBlank()) "$pos · AY $term" else pos
                            add(Role(AccountScreens.Workspace.OFFICER, org.id, org.name, "$pos · ${org.name}", R.drawable.co_ic_id_card, org.name, sub))
                        }
                        if (access.hasProfile) {
                            add(Role(AccountScreens.Workspace.STUDENT, "", "", "Student · Student Home", R.drawable.co_ic_home, "Student Home", "Explore orgs, campus feed & requests"))
                        }
                        if (access.coordinator) {
                            add(Role(AccountScreens.Workspace.COORDINATOR, "", "", "Coordinator · Campus workspace", R.drawable.co_ic_shield, "Coordinator Workspace", "Campus oversight & approvals"))
                        }
                    }
                    cache = uid to roles
                    done(roles)
                }.addOnFailureListener(activity) { fail() }
            }.addOnFailureListener(activity) { fail() }
        }.addOnFailureListener(activity) { fail() }
    }

    fun isCurrent(role: Role, current: AccountScreens.Workspace, currentOrganization: String) = role.workspace == current &&
        (current == AccountScreens.Workspace.STUDENT || current == AccountScreens.Workspace.COORDINATOR || role.organizationId == currentOrganization)

    /** Opens a role's workspace (the same destinations as the Switch workspace sheet). */
    fun open(activity: Activity, role: Role) {
        when (role.workspace) {
            AccountScreens.Workspace.STUDENT -> {
                activity.startActivity(Intent(activity, StudentDashboardActivity::class.java).putExtra(StudentStandaloneNavigation.DESTINATION, "home")
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                activity.finish()
            }
            AccountScreens.Workspace.COORDINATOR -> activity.startActivity(Intent(activity, SuperAdminDashboardActivity::class.java))
            AccountScreens.Workspace.PRESIDENT -> activity.startActivity(Intent(activity, AdminDashboardActivity::class.java)
                .putExtra("organizationId", role.organizationId).putExtra("organizationName", role.organizationName))
            AccountScreens.Workspace.OFFICER -> activity.startActivity(Intent(activity, OfficerWorkspaceActivity::class.java)
                .putExtra("organizationId", role.organizationId).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    /**
     * Turns a header's role line into the switcher chip once the account is known to have more than one role.
     * The label's text stays owned by the screen (it may update it); [currentOrganization] is read when tapped.
     */
    fun install(label: TextView, activity: Activity, current: AccountScreens.Workspace, currentOrganization: () -> String = { "" }) {
        val uid = SupabaseAuth.getInstance().currentUser?.uid ?: return
        fun apply(roles: List<Role>) { if (roles.size > 1) chip(label, current) { show(activity, label, current, currentOrganization()) } }
        cache?.takeIf { it.first == uid }?.let { apply(it.second) }
        load(activity, ::apply) {}
    }

    private fun dp(c: Context, value: Number) = K.dp(c, value)

    /** Frosted glass pill with a glossy mini-gem icon and chevron; reads as "Workspace role: President · CSG". */
    private fun chip(label: TextView, workspace: AccountScreens.Workspace, click: () -> Unit) {
        if (chips[label] == true) return
        chips[label] = true
        val c = label.context
        val t = themeOf(workspace)
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        label.typeface = ResourcesCompat.getFont(c, R.font.poppins_semibold)
        label.setTextColor(t.ink)
        label.gravity = Gravity.CENTER_VERTICAL
        label.maxLines = 1
        label.ellipsize = TextUtils.TruncateAt.END
        label.minHeight = dp(c, 29)
        label.setPadding(dp(c, 5), dp(c, 3), dp(c, 9), dp(c, 3))
        label.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFAFFFFFF.toInt(), t.tint)).apply {
            cornerRadius = dp(c, 15).toFloat()
            setStroke(dp(c, 1), t.border)
        }
        label.elevation = dp(c, 2).toFloat()
        label.foreground = RippleDrawable(ColorStateList.valueOf(0x286D28D9), null,
            GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(c, 15).toFloat() })
        val gemSize = dp(c, 19)
        val badgeIcon = c.getDrawable(t.icon)?.mutate()?.apply { setTint(Color.WHITE) }
        val gem = LayerDrawable(listOfNotNull(
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(t.g1, t.g2)).apply { shape = GradientDrawable.OVAL },
            badgeIcon,
        ).toTypedArray()).apply {
            if (numberOfLayers > 1) {
                val inset = dp(c, 4)
                setLayerInset(1, inset, inset, inset, inset)
            }
            setBounds(0, 0, gemSize, gemSize)
        }
        val chevron = c.getDrawable(R.drawable.co_ic_chevron_down)?.mutate()?.apply {
            setTint(t.g2); alpha = 210; setBounds(0, 0, dp(c, 13), dp(c, 13))
        }
        label.setCompoundDrawablesRelative(gem, null, chevron, null)
        label.compoundDrawablePadding = dp(c, 6)
        label.isClickable = true; label.isFocusable = true
        label.setOnClickListener { click() }
        ViewCompat.setAccessibilityDelegate(label, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.contentDescription = "Workspace role: ${label.text}"
                info.roleDescription = "Button"
                info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_CLICK, "Switch role"))
            }
        })
        // Keep at least a 48dp touch target around the compact 29dp pill.
        (label.parent as? View)?.let { parent ->
            parent.post {
                val area = Rect(); label.getHitRect(area)
                val grow = dp(c, 10)
                area.inset(-grow, -grow)
                parent.touchDelegate = TouchDelegate(area, label)
            }
        }
    }

    /** Elevated lavender-mist workspace switcher card with pure white workspace cards, glossy icon gems, and Active pill. */
    fun show(activity: Activity, anchor: View, current: AccountScreens.Workspace, currentOrganization: String) {
        val c: Context = activity
        val panel = K.column(c).apply { setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 14)) }
        val subtitle = K.text(c, "Loading your workspaces…", 12f, 0, c.getColor(R.color.co_ink_secondary)).apply {
            setPadding(0, dp(c, 2), 0, 0)
        }
        lateinit var popup: PopupWindow
        val head = K.hRow(c).apply {
            setPadding(dp(c, 2), 0, dp(c, 2), dp(c, 10))
            addView(K.column(c).apply {
                addView(K.text(c, "Switch workspace", 16f, 2, 0xFF2B1052.toInt()).apply {
                    ViewCompat.setAccessibilityHeading(this, true)
                })
                addView(subtitle)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val btnSize = dp(c, 32)
            addView(FrameLayout(c).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(dp(c, 1), 0xFFEAE2F8.toInt())
                }
                elevation = dp(c, 2).toFloat()
                addView(K.icon(c, R.drawable.co_ic_close, c.getColor(R.color.co_deep), 15), FrameLayout.LayoutParams(dp(c, 15), dp(c, 15), Gravity.CENTER))
                contentDescription = "Close workspace switcher"; isClickable = true; isFocusable = true
                setOnClickListener { popup.dismiss() }
            }, LinearLayout.LayoutParams(btnSize, btnSize))
        }
        panel.addView(head)
        val list = K.column(c)
        panel.addView(list)
        val width = minOf(c.resources.displayMetrics.widthPixels - dp(c, 32), dp(c, 360))
        popup = PopupWindow(panel, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFFFDFCFF.toInt(), 0xFFF5F0FE.toInt())).apply {
                cornerRadius = dp(c, 22).toFloat(); setStroke(dp(c, 1), 0xFFECE4FA.toInt())
            })
            elevation = dp(c, 18).toFloat()
            isOutsideTouchable = true
            animationStyle = android.R.style.Animation_Dialog
        }
        fun message(text: String, retry: (() -> Unit)? = null) {
            list.removeAllViews()
            list.addView(K.hRow(c).apply {
                minimumHeight = dp(c, 52); setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10))
                background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(c, 14).toFloat(); setStroke(dp(c, 1), 0xFFECE4FA.toInt()) }
                if (retry == null && text.startsWith("Loading")) addView(ProgressBar(c).apply { isIndeterminate = true },
                    LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)).apply { marginEnd = dp(c, 10) })
                addView(K.text(c, text, 13f, 0, c.getColor(R.color.co_ink_secondary)), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (retry != null) { isClickable = true; isFocusable = true; setOnClickListener { retry() } }
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
        }
        fun groupLabel(text: String, topGap: Boolean) {
            if (topGap) {
                list.addView(View(c).apply { setBackgroundColor(0x146D28D9) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1)).apply { topMargin = dp(c, 12); bottomMargin = dp(c, 10) })
            }
            list.addView(K.text(c, text, 10.5f, 1, 0xFF7A6A93.toInt()).apply {
                letterSpacing = 0.08f; setPadding(dp(c, 4), 0, dp(c, 4), dp(c, 6))
                ViewCompat.setAccessibilityHeading(this, true)
            })
        }
        fun addGroup(items: List<Role>) {
            items.forEachIndexed { index, role ->
                val selected = isCurrent(role, current, currentOrganization)
                list.addView(row(c, role, selected) {
                    popup.dismiss()
                    if (!selected) open(activity, role)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (index > 0) topMargin = dp(c, 8) })
            }
        }
        fun render(roles: List<Role>) {
            list.removeAllViews()
            subtitle.text = if (roles.size > 1) "${roles.size} workspaces available" else "Your active workspace"
            if (roles.size <= 1) {
                message("This account has no other workspace. President and officer roles appear here once they're assigned.")
                return
            }
            val orgRoles = roles.filter { it.workspace == AccountScreens.Workspace.PRESIDENT || it.workspace == AccountScreens.Workspace.OFFICER }
            val campusRoles = roles.filter { it.workspace == AccountScreens.Workspace.STUDENT || it.workspace == AccountScreens.Workspace.COORDINATOR }
            if (orgRoles.isNotEmpty() && campusRoles.isNotEmpty()) {
                groupLabel("ORGANIZATIONS", false); addGroup(orgRoles)
                groupLabel("PERSONAL & CAMPUS", true); addGroup(campusRoles)
            } else {
                addGroup(roles)
            }
        }
        fun refresh() {
            load(activity, { if (popup.isShowing) render(it) }) {
                if (popup.isShowing) message("Couldn't load your roles. Tap to try again.") { message("Loading your roles…"); refresh() }
            }
        }
        val uid = SupabaseAuth.getInstance().currentUser?.uid
        cache?.takeIf { it.first == uid }?.let { render(it.second) } ?: message("Loading your roles…")
        // Line the panel up with the page gutter, just under the chip, and gently dim behind.
        val location = IntArray(2); anchor.getLocationOnScreen(location)
        popup.showAsDropDown(anchor, dp(c, 16) - location[0], dp(c, 8))
        runCatching {
            val root = popup.contentView.rootView
            val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val lp = root.layoutParams as WindowManager.LayoutParams
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_DIM_BEHIND
            lp.dimAmount = 0.30f
            wm.updateViewLayout(root, lp)
        }
        panel.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        refresh()
    }

    private fun row(c: Context, role: Role, selected: Boolean, click: () -> Unit) = K.hRow(c).apply {
        minimumHeight = dp(c, 62); setPadding(dp(c, 11), dp(c, 10), dp(c, 11), dp(c, 10))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, if (selected) intArrayOf(Color.WHITE, 0xFFF7F3FF.toInt()) else intArrayOf(Color.WHITE, Color.WHITE)).apply {
            cornerRadius = dp(c, 16).toFloat()
            setStroke(if (selected) dp(c, 1.5f) else dp(c, 1), if (selected) 0x5C6D28D9 else 0xFFECE4FA.toInt())
        }
        elevation = dp(c, if (selected) 3 else 1).toFloat()
        foreground = RippleDrawable(ColorStateList.valueOf(0x226D28D9), null,
            GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(c, 16).toFloat() })
        val t = themeOf(role.workspace)
        addView(FrameLayout(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(t.g1, t.g2)).apply { cornerRadius = dp(c, 12).toFloat() }
            elevation = dp(c, 2).toFloat()
            addView(K.icon(c, role.icon, Color.WHITE, 19), FrameLayout.LayoutParams(dp(c, 19), dp(c, 19), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(c, 40), dp(c, 40)).apply { marginEnd = dp(c, 12) })
        val copy = K.column(c).apply {
            addView(K.text(c, role.title, 13.5f, if (selected) 2 else 1, c.getColor(if (selected) R.color.co_deep else R.color.co_ink)).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            if (role.subtitle.isNotBlank()) {
                addView(K.text(c, role.subtitle, 11.5f, 0, c.getColor(R.color.co_ink_secondary)).apply {
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(c, 2), 0, 0)
                })
            }
        }
        addView(copy, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (selected) {
            addView(K.hRow(c).apply {
                setPadding(dp(c, 9), dp(c, 4), dp(c, 9), dp(c, 4))
                background = GradientDrawable().apply {
                    setColor(0xFFEFE7FD.toInt()); cornerRadius = dp(c, 99).toFloat(); setStroke(dp(c, 1), 0x2E6D28D9)
                }
                addView(K.icon(c, R.drawable.co_ic_check, 0xFF5B21B6.toInt(), 12), LinearLayout.LayoutParams(dp(c, 12), dp(c, 12)).apply { marginEnd = dp(c, 4) })
                addView(K.text(c, "Active", 11f, 1, 0xFF5B21B6.toInt()))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(c, 8) })
        } else {
            addView(K.icon(c, R.drawable.co_ic_chevron, 0xFF9A8BB0.toInt(), 16),
                LinearLayout.LayoutParams(dp(c, 16), dp(c, 16)).apply { marginStart = dp(c, 8) })
        }
        isSelected = selected; isClickable = true; isFocusable = true
        contentDescription = if (selected) "${role.label}, current role" else "Switch to ${role.label}"
        setOnClickListener { click() }
    }
}
