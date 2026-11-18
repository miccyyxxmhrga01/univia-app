package com.example.kayara

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.TouchDelegate
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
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
    data class Role(val workspace: AccountScreens.Workspace, val organizationId: String, val organizationName: String,
                    val label: String, val icon: Int)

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
                    val officers = OfficerWorkspaceData.currentAssignments(memberships.documents.map(::entry), organizations.documents.map(::entry))
                    // A President's own membership can also carry the position "President"; the President workspace
                    // already covers that organization, so it isn't listed again as an officer role.
                    val led = access.organizations.map { it.id }.toSet()
                    val roles = buildList {
                        access.organizations.sortedBy { it.name.lowercase(Locale.ROOT) }.forEach {
                            add(Role(AccountScreens.Workspace.PRESIDENT, it.id, it.name, "President · ${it.name}", R.drawable.co_ic_building))
                        }
                        officers.filterNot { it.first.id in led }.sortedBy { it.first.name.lowercase(Locale.ROOT) }.forEach { (org, member) ->
                            add(Role(AccountScreens.Workspace.OFFICER, org.id, org.name, "${member.text("position").ifBlank { "Officer" }} · ${org.name}", R.drawable.co_ic_id_card))
                        }
                        if (access.hasProfile) add(Role(AccountScreens.Workspace.STUDENT, "", "", "Student · Student Home", R.drawable.co_ic_home))
                        if (access.coordinator) add(Role(AccountScreens.Workspace.COORDINATOR, "", "", "Coordinator · Campus workspace", R.drawable.co_ic_shield))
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
        fun apply(roles: List<Role>) { if (roles.size > 1) chip(label) { show(activity, label, current, currentOrganization()) } }
        cache?.takeIf { it.first == uid }?.let { apply(it.second) }
        load(activity, ::apply) {}
    }

    private fun dp(c: Context, value: Number) = K.dp(c, value)

    /** Lavender pill with a chevron; reads as "Workspace role: President · CSG", with a "Switch role" action. */
    private fun chip(label: TextView, click: () -> Unit) {
        if (chips[label] == true) return
        chips[label] = true
        val c = label.context
        val deep = c.getColor(R.color.co_deep)
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        label.typeface = ResourcesCompat.getFont(c, R.font.poppins_semibold)
        label.setTextColor(deep)
        label.gravity = Gravity.CENTER_VERTICAL
        label.maxLines = 1
        label.minHeight = dp(c, 32)
        label.setPadding(dp(c, 10), dp(c, 4), dp(c, 8), dp(c, 4))
        label.background = GradientDrawable().apply { setColor(0xFFEFE7FD.toInt()); cornerRadius = dp(c, 16).toFloat(); setStroke(dp(c, 1), 0xFFC9B6F2.toInt()) }
        label.foreground = RippleDrawable(ColorStateList.valueOf(0x336D28D9), null,
            GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(c, 16).toFloat() })
        val chevron = c.getDrawable(R.drawable.co_ic_chevron_down)?.mutate()?.apply { setTint(deep); setBounds(0, 0, dp(c, 14), dp(c, 14)) }
        label.setCompoundDrawablesRelative(null, null, chevron, null); label.compoundDrawablePadding = dp(c, 4)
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
        // A 48dp touch target around the 32dp chip.
        (label.parent as? View)?.let { parent ->
            parent.post {
                val area = Rect(); label.getHitRect(area)
                val grow = dp(c, 8)
                area.inset(-grow, -grow)
                parent.touchDelegate = TouchDelegate(area, label)
            }
        }
    }

    /** The dropdown under the chip: heading, then every role; the current one is highlighted and ticked. */
    fun show(activity: Activity, anchor: View, current: AccountScreens.Workspace, currentOrganization: String) {
        val c: Context = activity
        val panel = K.column(c).apply { setPadding(dp(c, 8), dp(c, 14), dp(c, 8), dp(c, 8)) }
        panel.addView(K.text(c, "SWITCH WORKSPACE ROLE", 11f, 1, c.getColor(R.color.co_ink_secondary)).apply {
            letterSpacing = 0.08f; setPadding(dp(c, 12), 0, dp(c, 12), dp(c, 8))
            contentDescription = "Switch workspace role"; ViewCompat.setAccessibilityHeading(this, true)
        })
        val list = K.column(c)
        panel.addView(list)
        val width = minOf(c.resources.displayMetrics.widthPixels - dp(c, 32), dp(c, 380))
        val popup = PopupWindow(panel, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(c, 18).toFloat() })
            elevation = dp(c, 14).toFloat()
            isOutsideTouchable = true
            animationStyle = android.R.style.Animation_Dialog
        }
        fun message(text: String, retry: (() -> Unit)? = null) {
            list.removeAllViews()
            list.addView(K.hRow(c).apply {
                minimumHeight = dp(c, 48); setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8))
                if (retry == null && text.startsWith("Loading")) addView(ProgressBar(c).apply { isIndeterminate = true },
                    LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)).apply { marginEnd = dp(c, 10) })
                addView(K.text(c, text, 13f, 0, c.getColor(R.color.co_ink_secondary)), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (retry != null) { isClickable = true; isFocusable = true; setOnClickListener { retry() } }
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
        }
        fun render(roles: List<Role>) {
            list.removeAllViews()
            if (roles.size <= 1) {
                message("This account has no other workspace. President and officer roles appear here once they're assigned.")
                return
            }
            roles.forEachIndexed { index, role ->
                val selected = isCurrent(role, current, currentOrganization)
                list.addView(row(c, role, selected) {
                    popup.dismiss()
                    if (!selected) open(activity, role)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (index > 0) topMargin = dp(c, 4) })
            }
        }
        fun refresh() {
            load(activity, { if (popup.isShowing) render(it) }) {
                if (popup.isShowing) message("Couldn't load your roles. Tap to try again.") { message("Loading your roles…"); refresh() }
            }
        }
        val uid = SupabaseAuth.getInstance().currentUser?.uid
        cache?.takeIf { it.first == uid }?.let { render(it.second) } ?: message("Loading your roles…")
        // Line the panel up with the page gutter, just under the chip.
        val location = IntArray(2); anchor.getLocationOnScreen(location)
        popup.showAsDropDown(anchor, dp(c, 16) - location[0], dp(c, 8))
        panel.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        refresh()
    }

    private fun row(c: Context, role: Role, selected: Boolean, click: () -> Unit) = K.hRow(c).apply {
        minimumHeight = dp(c, 52); setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10))
        background = if (selected) GradientDrawable().apply { setColor(0xFFEFE7FD.toInt()); cornerRadius = dp(c, 12).toFloat() } else null
        foreground = RippleDrawable(ColorStateList.valueOf(0x226D28D9), null,
            GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(c, 12).toFloat() })
        addView(K.text(c, role.label, 14f, if (selected) 1 else 0, c.getColor(if (selected) R.color.co_deep else R.color.co_ink)).apply { maxLines = 2 },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (selected) addView(K.icon(c, R.drawable.co_ic_check, c.getColor(R.color.co_violet), 18),
            LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)).apply { marginStart = dp(c, 10) })
        isSelected = selected; isClickable = true; isFocusable = true
        contentDescription = if (selected) "${role.label}, current role" else "Switch to ${role.label}"
        setOnClickListener { click() }
    }
}
