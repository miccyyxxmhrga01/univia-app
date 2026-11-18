package com.example.kayara

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import com.bumptech.glide.Glide
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/**
 * The one Profile and Settings layout every role uses (user request 2026-11-17: the Student Profile and
 * Settings must match the President's). A role supplies its identity, one role section and its actions;
 * everything else (Account & app, Sign out, the Settings page and the workspace switcher) is identical.
 */
internal object AccountScreens {
    /** A row in a Profile section. [badge] is a short status next to the title ("Active" on Switch workspace). */
    class Link(val icon: Int, val tone: K.Tone, val title: String, val meta: String = "", val id: Int = View.NO_ID, val badge: String = "", val action: () -> Unit)

    /** A labelled figure under the identity, such as Active term · 2026-2027. */
    class Fact(val icon: Int, val tone: K.Tone, val label: String, val value: String)

    /**
     * The profile header with an Edit button, the same on every profile page: "My profile" on your own, the
     * page's name on organization and public profiles. [back] only where the profile is a pushed page.
     */
    fun header(p: LinearLayout, edit: (() -> Unit)?, back: (() -> Unit)? = null, title: String = "My profile", editDescription: String = "Edit profile") {
        val c = p.context
        val actions = listOfNotNull(edit?.let { action ->
            K.button(c, "Edit", K.Style.SECONDARY, R.drawable.co_ic_pen, action).apply {
                id = R.id.accountEditProfile; contentDescription = editDescription
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(K.dp(c, 14), K.dp(c, 4), K.dp(c, 16), K.dp(c, 6))
            }
        })
        // "My profile" keeps the large tab title; pushed pages (organization, Coordinator) use the detail-page size so the name fits beside Edit.
        K.header(p, title, back = back, actions = actions, detail = back != null && title != "My profile")
    }

    /** A cover photo across the top of an identity card (organization profiles). [change] adds a camera button on it. */
    class Cover(val url: String, val change: (() -> Unit)?)

    /**
     * Identity card: avatar ring with a camera badge ([photo]; null on someone else's profile), name, a
     * copyable school ID chip and email, role pills, then up to two [facts] tiles.
     */
    fun identity(p: LinearLayout, name: String, photoUrl: String, schoolId: String, email: String,
                 pills: List<Pair<String, K.Pill>>, facts: List<Fact>, photo: (() -> Unit)?) =
        card(p, name, photoUrl, "", schoolId, email, pills, facts, photo, "Change profile photo", null, "")

    /**
     * The same card for an organization: its cover photo on top, the logo in the ring (camera badge when [logo]
     * is set), name, a [detail] line, pills, the description ([about]) and facts.
     */
    fun organizationIdentity(p: LinearLayout, name: String, logoUrl: String, initials: String, detail: String,
                             pills: List<Pair<String, K.Pill>>, about: String, facts: List<Fact>, cover: Cover, logo: (() -> Unit)?) =
        card(p, name, logoUrl, initials, "", detail, pills, facts, logo, "Change logo", cover, about)

    private fun card(p: LinearLayout, name: String, photoUrl: String, initials: String, schoolId: String, detail: String,
                     pills: List<Pair<String, K.Pill>>, facts: List<Fact>, photo: (() -> Unit)?, photoLabel: String, cover: Cover?, about: String) {
        val c = p.context
        val card = K.card(p, 22)
        val top = K.hRow(c).apply { gravity = Gravity.TOP }
        if (cover != null) {
            card.addView(banner(c, cover), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, K.dp(c, if (K.large(c)) 104 else 124)))
            // The logo overlaps the cover's lower edge; the name starts just below the cover.
            card.clipChildren = false; top.clipChildren = false
        }
        val ring = avatar(c, name, photoUrl, initials, photo, photoLabel)
        if (cover != null) (ring.layoutParams as LinearLayout.LayoutParams).apply { topMargin = -K.dp(c, 42); marginStart = K.dp(c, 12) }
        top.addView(ring)
        val copy = K.column(c)
        copy.addView(K.text(c, name, 18f, 2, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) })
        val line = Flow(c, K.dp(c, 8), K.dp(c, 4))
        if (schoolId.isNotBlank()) line.addView(idChip(c, schoolId))
        // Account values are never cut off: a long email wraps instead of ending in "…".
        // An email may only break before "@" (word joiners after its dots), so it never splits as "…bisu.edu / .ph".
        if (detail.isNotBlank()) line.addView(K.secondary(c, if ('@' in detail) detail.replace(".", ".⁠").replace("@", "​@") else detail, 12f)
            .apply { contentDescription = detail })
        if (line.childCount > 0) copy.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 6) })
        val tags = Flow(c, K.dp(c, 6), K.dp(c, 6))
        pills.filter { it.first.isNotBlank() }.forEach { (label, tone) -> tags.addView(K.pill(c, label, tone, false)) }
        if (tags.childCount > 0) copy.addView(tags, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 10) })
        top.addView(copy, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = K.dp(c, 14); topMargin = K.dp(c, 2) })
        K.add(card, top, 0)
        if (cover != null) (top.layoutParams as LinearLayout.LayoutParams).topMargin = K.dp(c, 12)
        if (about.isNotBlank()) card.addView(K.text(c, about, 13f).apply { setLineSpacing(K.dp(c, 4).toFloat(), 1f) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 14) })
        val shown = facts.filter { it.value.isNotBlank() }
        if (shown.isEmpty()) return
        card.addView(View(c).apply { setBackgroundColor(c.getColor(R.color.co_line)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, K.dp(c, 1))).apply { topMargin = K.dp(c, 16); bottomMargin = K.dp(c, 14) })
        K.grid(card, shown.map { factTile(c, it) }, if (K.large(c) || shown.size == 1) 1 else 2, gap = 10, bottom = 0, equal = true)
    }

    /** The cover photo (or the brand gradient when there is none), with a camera button when it can be changed. */
    private fun banner(c: Context, cover: Cover): View {
        val radius = K.dp(c, 16).toFloat()
        val frame = FrameLayout(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF3B176A.toInt(), 0xFF6D28D9.toInt(), 0xFF4F46E5.toInt())).apply { cornerRadius = radius }
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
            clipToOutline = true
        }
        if (cover.url.startsWith("https://")) frame.addView(ImageView(c).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            Glide.with(this).load(cover.url).centerCrop().into(this)
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        cover.change?.let { change ->
            // A 34dp glass disc inside a 48dp touch target.
            frame.addView(FrameLayout(c).apply {
                id = R.id.accountChangeCover; contentDescription = "Change cover photo"
                addView(FrameLayout(c).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE6FFFFFF.toInt()) }
                    addView(K.icon(c, R.drawable.student_camera, c.getColor(R.color.co_deep), 16), FrameLayout.LayoutParams(K.dp(c, 16), K.dp(c, 16), Gravity.CENTER))
                }, FrameLayout.LayoutParams(K.dp(c, 34), K.dp(c, 34), Gravity.CENTER))
                isClickable = true; isFocusable = true; setOnClickListener { change() }
                CoordinatorUi.interactive(this, 24)
            }, FrameLayout.LayoutParams(K.dp(c, 48), K.dp(c, 48), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, K.dp(c, 4), K.dp(c, 4)) })
        }
        return frame
    }

    /** A titled group of rows; nothing is drawn when [rows] is empty. */
    fun links(p: LinearLayout, title: String, rows: List<Link>, trailing: View? = null) {
        if (rows.isEmpty()) return
        val c = p.context
        K.section(p, title, trailing)
        val group = K.group(p, 20)
        rows.forEach { link ->
            val row = K.row(group, K.tile(c, link.icon, link.tone), link.title, link.meta.takeIf(String::isNotBlank), click = link.action)
            row.id = link.id
            if (link.badge.isNotBlank()) {
                // The badge sits beside the title, as in the reference design ("Switch workspace  Active").
                val body = row.getChildAt(1) as LinearLayout
                val title = body.getChildAt(0)
                body.removeViewAt(0)
                val titleLine = Flow(c, K.dp(c, 8), K.dp(c, 4)).apply { addView(title); addView(K.pill(c, link.badge, K.Pill.OK, false)) }
                body.addView(titleLine, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
    }

    /** The shared Profile photo page, opened from the avatar's camera badge in the staff workspaces (they add their own dock marker). */
    fun openPhoto(c: Context) = c.startActivity(Intent(c, StudentProfilePageActivity::class.java).putExtra(StudentProfilePageActivity.PAGE, StudentProfilePage.PHOTO.name))

    /** "Switch workspace" with the workspace you're in now, marked Active. */
    fun switchLink(current: String, action: () -> Unit) =
        Link(R.drawable.co_ic_building, K.Tone.VIOLET, "Switch workspace", current, R.id.accountSwitchWorkspace, "Active", action)

    private fun avatar(c: Context, name: String, url: String, label: String, photo: (() -> Unit)?, photoLabel: String): View {
        val size = if (K.large(c)) 64 else 76
        val frame = FrameLayout(c)
        // Gradient ring, a white gap, then the photo or initials.
        frame.addView(View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF8B5CF6.toInt(), 0xFF6D28D9.toInt(), 0xFF4F46E5.toInt(), 0xFFC4B5FD.toInt()))
                .apply { shape = GradientDrawable.OVAL }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(View(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) } },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(K.dp(c, 3), K.dp(c, 3), K.dp(c, 3), K.dp(c, 3)) })
        val inner = K.dp(c, 5)
        val initials = label.uppercase().take(3).ifBlank { name.split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase().ifBlank { "?" } }
        frame.addView(K.text(c, initials, 13f, 2, c.getColor(R.color.co_deep)).apply {
            // Sized to the ring, not the font scale, so "CSG" stays inside it at large text sizes (the name carries the meaning).
            setTextSize(TypedValue.COMPLEX_UNIT_PX, K.dp(c, size * if (initials.length > 2) 0.25f else 0.29f).toFloat())
            gravity = Gravity.CENTER; background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFEFE7FD.toInt()) }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(inner, inner, inner, inner) })
        if (url.startsWith("https://")) frame.addView(ImageView(c).apply { Glide.with(this).load(url).circleCrop().into(this) },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(inner, inner, inner, inner) })
        val wrap = FrameLayout(c).apply { clipChildren = false }
        wrap.addView(frame, FrameLayout.LayoutParams(K.dp(c, size), K.dp(c, size)))
        if (photo != null) {
            wrap.addView(FrameLayout(c).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c.getColor(R.color.co_deep)); setStroke(K.dp(c, 2), Color.WHITE) }
                addView(K.icon(c, R.drawable.student_camera, Color.WHITE, 13), FrameLayout.LayoutParams(K.dp(c, 13), K.dp(c, 13), Gravity.CENTER))
            }, FrameLayout.LayoutParams(K.dp(c, 26), K.dp(c, 26), Gravity.BOTTOM or Gravity.END))
            wrap.id = R.id.accountChangePhoto
            wrap.contentDescription = photoLabel; wrap.isClickable = true; wrap.isFocusable = true
            wrap.setOnClickListener { photo() }; CoordinatorUi.interactive(wrap, size / 2)
        } else wrap.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        wrap.layoutParams = LinearLayout.LayoutParams(K.dp(c, size), K.dp(c, size))
        return wrap
    }

    /** The school ID as a small chip; tapping copies it. */
    private fun idChip(c: Context, id: String) = K.hRow(c).apply {
        background = GradientDrawable().apply { setColor(0xFFEFE7FD.toInt()); cornerRadius = K.dp(c, 8).toFloat() }
        setPadding(K.dp(c, 8), K.dp(c, 3), K.dp(c, 7), K.dp(c, 3)); minimumHeight = K.dp(c, 26)
        addView(K.text(c, id, 12f, 1, c.getColor(R.color.co_violet)).apply { fontFeatureSettings = "tnum"; maxLines = 1 })
        addView(K.icon(c, R.drawable.co_ic_copy, c.getColor(R.color.co_violet), 13), LinearLayout.LayoutParams(K.dp(c, 13), K.dp(c, 13)).apply { marginStart = K.dp(c, 5) })
        contentDescription = "School ID $id. Copy"; isClickable = true; isFocusable = true
        setOnClickListener {
            (c.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("School ID", id))
            // Android 13+ confirms clipboard writes itself.
            if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(c, "School ID copied", Toast.LENGTH_SHORT).show()
        }
        CoordinatorUi.interactive(this, 8)
        // interactive() enforces 48dp; the chip is a compact secondary control beside the email, as in the reference.
        minimumHeight = K.dp(c, 28); minimumWidth = 0
    }

    private fun factTile(c: Context, f: Fact) = K.hRow(c).apply {
        gravity = Gravity.TOP
        background = GradientDrawable().apply { setColor((f.tone.bg and 0x00FFFFFF) or 0xA6000000.toInt()); cornerRadius = K.dp(c, 14).toFloat() }
        setPadding(K.dp(c, 12), K.dp(c, 10), K.dp(c, 10), K.dp(c, 11)); minimumHeight = K.dp(c, 58)
        addView(K.icon(c, f.icon, f.tone.fg, 17), LinearLayout.LayoutParams(K.dp(c, 17), K.dp(c, 17)).apply { topMargin = K.dp(c, 1) })
        addView(K.column(c).apply {
            addView(K.secondary(c, f.label, 11f))
            addView(K.text(c, f.value, 13f, 1, c.getColor(R.color.co_deep)).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 2) })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = K.dp(c, 8) })
        contentDescription = "${f.label}: ${f.value}"
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        for (i in 0 until childCount) getChildAt(i).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    /** Lays children left to right and wraps to a new line when the next one doesn't fit; each line is centred vertically. */
    internal class Flow(c: Context, private val gapX: Int, private val gapY: Int) : ViewGroup(c) {
        private fun lines(max: Int): List<List<View>> {
            val out = mutableListOf<MutableList<View>>(); var x = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i); if (child.visibility == GONE) continue
                if (out.isEmpty() || (x > 0 && x + child.measuredWidth > max)) { out += mutableListOf<View>(); x = 0 }
                out.last() += child; x += child.measuredWidth + gapX
            }
            return out
        }
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val max = MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight
            for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val rows = lines(max)
            val height = rows.sumOf { row -> row.maxOf { it.measuredHeight } } + gapY * maxOf(0, rows.size - 1)
            val widest = rows.maxOfOrNull { row -> row.sumOf { it.measuredWidth } + gapX * (row.size - 1) } ?: 0
            val width = if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) widest + paddingLeft + paddingRight else MeasureSpec.getSize(widthSpec)
            setMeasuredDimension(width, height + paddingTop + paddingBottom)
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val max = r - l - paddingLeft - paddingRight
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            var y = paddingTop
            lines(max).forEach { row ->
                val height = row.maxOf { it.measuredHeight }; var x = 0
                row.forEach { child ->
                    val left = if (rtl) r - l - paddingRight - x - child.measuredWidth else paddingLeft + x
                    val top = y + (height - child.measuredHeight) / 2
                    child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
                    x += child.measuredWidth + gapX
                }
                y += height + gapY
            }
        }
    }

    /** "Account & app" and Sign out: the same two rows and button on every Profile. */
    fun footer(p: LinearLayout, settings: () -> Unit, help: () -> Unit, signOut: () -> Unit, email: String = "") {
        links(p, "Account & app", listOf(
            Link(R.drawable.co_ic_sliders, K.Tone.SLATE, "Settings", "App settings, notifications and password", R.id.accountSettings, action = settings),
            Link(R.drawable.co_ic_help, K.Tone.SLATE, "Help & support", "", R.id.accountHelp, action = help)))
        // Labelled like the sections above, and says which account is signed in.
        val c = p.context
        K.section(p, "Login")
        val row = K.row(K.group(p, 8), K.tile(c, R.drawable.co_ic_logout, K.Tone.ROSE), "Sign out", email.takeIf(String::isNotBlank)?.let { "Signed in as $it" }, click = signOut)
        row.id = R.id.accountSignOut
        row.removeViewAt(row.childCount - 1) // no chevron: it asks for confirmation instead of opening a page
        ((row.getChildAt(1) as? LinearLayout)?.getChildAt(0) as? TextView)?.setTextColor(c.getColor(R.color.co_bad))
    }

    /** The single Settings page, opened from Profile → Settings in every role. */
    fun settings(p: LinearLayout, email: String, extra: List<Link> = emptyList()) {
        val c = p.context
        links(p, "App settings", listOf(
            Link(R.drawable.co_ic_bell, K.Tone.VIOLET, "Notifications", "Choose which alerts Univia can send", R.id.accountNotifications) { notificationSettings(c) },
            Link(R.drawable.co_ic_sliders, K.Tone.BLUE, "Permissions & storage", "Camera, photos and storage for Univia", R.id.accountAppPermissions) { appDetails(c) }))
        K.fine(p, "Both open your phone's settings for Univia. Essential account security emails are sent either way.", 20)
        val account = buildList {
            if (email.isNotBlank()) add(Link(R.drawable.co_ic_shield, K.Tone.SLATE, "Change password",
                c.getString(R.string.password_change_settings_hint, email), R.id.accountPassword) {
                c.startActivity(PasswordRecoveryActivity.intent(c, email, fromSettings = true))
            })
            addAll(extra)
        }
        links(p, "Account", account)
        K.section(p, "About")
        K.kv(p, listOf("App" to "Univia", "Version" to version(c).ifBlank { "—" }, "Campus" to c.getString(R.string.profile_campus)), 0)
    }

    fun help(c: Context, body: String, primary: Pair<String, () -> Unit>? = null) {
        K.infoSheet(c, "Help & support", body, primary)
    }

    @Suppress("DEPRECATION")
    fun version(c: Context): String = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName.orEmpty() }.getOrDefault("")

    fun notificationSettings(c: Context) {
        open(c, if (android.os.Build.VERSION.SDK_INT >= 26)
            Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, c.packageName)
        else appDetailsIntent(c))
    }

    /** Android's page for Univia: permissions, storage and cache. */
    private fun appDetails(c: Context) = open(c, appDetailsIntent(c))
    private fun appDetailsIntent(c: Context) = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))
    private fun open(c: Context, intent: Intent) {
        try { c.startActivity(intent) } catch (_: ActivityNotFoundException) {
            Toast.makeText(c, R.string.settings_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    /** The same sign-out confirmation in every role. [before] stops the role's listeners first. */
    fun confirmSignOut(activity: Activity, before: () -> Unit = {}): AlertDialog {
        val confirm = android.content.DialogInterface.OnClickListener { _, _ ->
            before()
            SupabaseAuth.getInstance().signOut()
            activity.startActivity(Intent(activity, StudentLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            activity.finish()
        }
        val dialog = AlertDialog.Builder(activity).setTitle("Sign out of Univia?").setMessage("You can sign back in with your existing account.")
            .setNegativeButton("Cancel", null).setPositiveButton("Sign out", confirm).create()
        dialog.show()
        return dialog
    }

    enum class Workspace { STUDENT, COORDINATOR, PRESIDENT, OFFICER }

    /**
     * One "Switch workspace" sheet for every role: Student Home, the Coordinator workspace, each organization
     * the account manages as President, and each current officer assignment. The current workspace is left out.
     * Presentation only; every destination still checks its server permissions.
     */
    fun switchWorkspace(activity: Activity, current: Workspace, currentOrganization: String = "") {
        // The role list is shared with the top-bar role chip (WorkspaceRoleSwitcher, 2026-11-18).
        WorkspaceRoleSwitcher.load(activity, { roles ->
            val items = roles.filterNot { WorkspaceRoleSwitcher.isCurrent(it, current, currentOrganization) }
                .map { role -> Triple(role.icon, role.label, { WorkspaceRoleSwitcher.open(activity, role) }) }
            if (items.isEmpty()) K.infoSheet(activity, "Switch workspace", "This account has no other workspace. President and officer workspaces appear here once they're assigned.")
            else K.menuSheet(activity, "Switch workspace", items)
        }) { Toast.makeText(activity, R.string.access_load_failed, Toast.LENGTH_LONG).show() }
    }
}
