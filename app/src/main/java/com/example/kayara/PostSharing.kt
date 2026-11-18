package com.example.kayara

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ResolveInfo
import android.text.SpannableString
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/**
 * One share sheet (user request 2026-11-16: "share to apps, chats, and other apps"): the post preview, then
 * "Send in Univia" with the chats the user belongs to (the chat opens with the post ready to send), then
 * "Share to apps" with installed apps, Copy text and More apps (the system chooser).
 */
internal object PostSharing {
    fun show(context: Context, post: FeedPostModel) =
        show(context, PostShareContent.from(post), post.organizationName.ifBlank { post.posterName }, post.textContent.ifBlank { post.caption })
    fun show(context: Context, item: StudentExploreItem) = show(context,
        item.post?.let(PostShareContent::from) ?: PostShareContent((listOf(item.shareText) + item.images.filter { it.startsWith("https://") }).joinToString("\n\n")),
        item.post?.organizationName?.ifBlank { null } ?: item.author, item.shareText)

    internal fun externalIntent(text: String) = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
    }

    private fun external(context: Context, text: String) {
        try {
            context.startActivity(Intent.createChooser(externalIntent(text), "Share post"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app is available to share this post.", Toast.LENGTH_LONG).show()
        }
    }

    private data class Room(val id: String, val label: String, val admin: Boolean, val coordinator: Boolean,
                            val officers: Boolean = false, val avatarUrl: String = "", val managers: Boolean = false)

    /** Messaging apps first, then the rest alphabetically. */
    private val preferred = listOf("com.facebook.orca", "com.facebook.mlite", "com.google.android.apps.messaging", "org.telegram.messenger",
        "com.viber.voip", "com.whatsapp", "com.google.android.gm", "com.facebook.katana", "com.facebook.lite", "com.instagram.android",
        "com.discord", "com.microsoft.teams")

    /** Not useful for sharing a post (Bluetooth, browsers, phone backup); they stay under More apps. */
    private val hidden = listOf("com.android.bluetooth", "com.android.nfc", "com.android.chrome", "com.brave.browser", "org.mozilla.",
        "com.opera.", "com.microsoft.emmx", "com.sec.android.app.sbrowser", "com.heytap.browser", "com.heytap.cloud", "com.coloros.", "com.oplus.")

    private fun activityOf(context: Context): AppCompatActivity? {
        var host = context
        while (host is ContextWrapper && host !is AppCompatActivity) host = host.baseContext
        return host as? AppCompatActivity
    }

    private fun show(context: Context, content: PostShareContent, name: String, text: String) {
        val c = context
        val (dialog, sheet) = PostSheets.base(c)
        PostSheets.title(sheet, "Share post")
        PostSheets.snippet(sheet, name, text)

        K.section(sheet, "Send in Univia")
        K.add(sheet, K.secondary(c, "The chat opens with the post ready. You choose when to send.", 12f), 8)
        val chats = K.column(c)
        K.add(sheet, chats, 16)

        K.section(sheet, "Share to apps")
        val tiles = mutableListOf<View>()
        tiles += tile(c, "Copy text", iconRes = R.drawable.co_ic_copy) { dialog.dismiss(); PostSheets.copy(c, content.text) }
        installedApps(c, content.text).forEach { app ->
            val pm = c.packageManager
            tiles += tile(c, app.loadLabel(pm).toString(), drawable = app.loadIcon(pm)) {
                dialog.dismiss()
                try {
                    c.startActivity(Intent(externalIntent(content.text)).setClassName(app.activityInfo.packageName, app.activityInfo.name))
                } catch (_: Exception) { external(c, content.text) }
            }
        }
        tiles += tile(c, "More apps", iconRes = R.drawable.co_ic_more) { dialog.dismiss(); external(c, content.text) }
        K.grid(sheet, tiles, 4, gap = 8, bottom = 14, equal = true)
        K.add(sheet, K.button(c, "Cancel", K.Style.SECONDARY) { dialog.dismiss() }, 0)

        dialog.setContentView(NestedScrollView(c).apply { addView(sheet) })
        dialog.show()

        val activity = activityOf(c)
        val uid = SupabaseAuth.getInstance().currentUser?.uid
        if (activity == null || uid == null) {
            K.add(chats, K.secondary(c, "Sign in to share in Univia chats.", 12f), 0); return
        }
        fun load() {
            chats.removeAllViews()
            K.loading(chats, "Loading your chats…", 2, PageSkeletons.Kind.MESSAGES)
            loadRooms(activity, uid, { dialog.isShowing }, { rooms -> renderRooms(activity, chats, rooms, content, uid) { dialog.dismiss() } }) {
                chats.removeAllViews()
                val row = K.hRow(c)
                row.addView(K.secondary(c, "Couldn’t load your chats.", 12f), LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(K.link(c, "Try again") { load() })
                K.add(chats, row, 0)
            }
        }
        load()
    }

    private fun installedApps(c: Context, text: String): List<ResolveInfo> = try {
        @Suppress("DEPRECATION")
        c.packageManager.queryIntentActivities(externalIntent(text), 0)
            .filter { it.activityInfo.packageName != c.packageName && hidden.none { prefix -> it.activityInfo.packageName.startsWith(prefix) } }
            .distinctBy { it.activityInfo.packageName }
            .sortedWith(compareBy({ preferred.indexOf(it.activityInfo.packageName).let { i -> if (i < 0) Int.MAX_VALUE else i } },
                { it.loadLabel(c.packageManager).toString().lowercase() }))
            .take(6)
    } catch (_: Exception) { emptyList() }

    /** A 4-column share target: a raised round icon over a short label. */
    private fun tile(c: Context, label: String, iconRes: Int = 0, drawable: android.graphics.drawable.Drawable? = null, click: () -> Unit) =
        K.column(c).apply {
            gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, K.dp(c, 6), 0, K.dp(c, 4))
            val box = android.widget.FrameLayout(c).apply { background = K.surface(c, CoordinatorSurface.RAISED, 26f) }
            val icon = ImageView(c).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                if (drawable != null) setImageDrawable(drawable)
                else { setImageResource(iconRes); imageTintList = android.content.res.ColorStateList.valueOf(c.getColor(R.color.co_violet)) }
            }
            val size = if (drawable != null) 30 else 22
            box.addView(icon, android.widget.FrameLayout.LayoutParams(K.dp(c, size), K.dp(c, size), Gravity.CENTER))
            addView(box, LinearLayout.LayoutParams(K.dp(c, 52), K.dp(c, 52)))
            addView(K.text(c, label, 11f, 0, c.getColor(R.color.co_ink)).apply {
                gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 6) })
            contentDescription = "Share to $label"; isClickable = true; isFocusable = true; setOnClickListener { click() }
            CoordinatorUi.interactive(this, 16)
        }

    private fun renderRooms(activity: AppCompatActivity, box: LinearLayout, rooms: List<Room>, content: PostShareContent, uid: String,
                            showAll: Boolean = false, close: () -> Unit) {
        val c = box.context
        box.removeAllViews()
        if (rooms.isEmpty()) { K.add(box, K.secondary(c, "Join an organization to share posts in its chat.", 12f), 0); return }
        val shown = if (showAll) rooms else rooms.take(5)
        val group = K.group(box, 0)
        shown.forEach { room ->
            val lead = when {
                room.managers -> K.tile(c, R.drawable.co_ic_shield, K.Tone.BLUE)
                room.officers -> K.tile(c, R.drawable.co_ic_users, K.Tone.VIOLET)
                room.avatarUrl.isNotBlank() -> StudentShowcaseUi.avatar(c, room.label, room.avatarUrl, 40)
                else -> K.monogram(c, PostSheets.initials(room.label), K.orgColor(room.id), 40)
            }
            val meta = when { room.managers -> "Organization managers"; room.officers -> "Officers chat"; else -> "Organization members" }
            val row = K.row(group, lead, room.label, meta) {
                if (SupabaseAuth.getInstance().currentUser?.uid != uid) return@row
                close()
                activity.startActivity(Intent(activity, ChatActivity::class.java)
                    .putExtra(ChatActivity.EXTRA_ORG_ID, room.id).putExtra(ChatActivity.EXTRA_ORG_NAME, room.label)
                    .putExtra(ChatActivity.EXTRA_AS_ADMIN, room.admin).putExtra(ChatActivity.EXTRA_AS_SUPER_ADMIN, room.coordinator)
                    .putExtra("organization.officersChat", room.officers).putExtra(ChatActivity.EXTRA_SHARED_TEXT, content.chatText))
            }
            // A "Send" pill reads as an action rather than a page.
            row.removeViewAt(row.childCount - 1)
            row.addView(K.text(c, "Send", 12f, 1, c.getColor(R.color.co_violet)).apply {
                background = android.graphics.drawable.GradientDrawable().apply { setColor(0xFFEFE7FD.toInt()); cornerRadius = K.dp(c, 999).toFloat() }
                setPadding(K.dp(c, 12), K.dp(c, 6), K.dp(c, 12), K.dp(c, 6)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = K.dp(c, 8) })
        }
        if (!showAll && rooms.size > shown.size) {
            K.add(box, K.link(c, "Show all ${rooms.size} chats") { renderRooms(activity, box, rooms, content, uid, true, close) }.apply {
                minHeight = K.dp(c, 44); gravity = Gravity.CENTER_VERTICAL
            }, 0)
        }
    }

    /** The chats this account belongs to: joined organizations, their officer chats, and the managers' group. */
    private fun loadRooms(activity: AppCompatActivity, uid: String, open: () -> Boolean, done: (List<Room>) -> Unit, failed: () -> Unit) {
        val db = SupabaseDatabase.getInstance()
        fun active() = open() && !activity.isFinishing && !activity.isDestroyed && SupabaseAuth.getInstance().currentUser?.uid == uid
        db.accountAccess().addOnSuccessListener(activity) accessLoaded@{ access ->
            if (!active()) return@accessLoaded
            db.collection("memberships").whereEqualTo("studentId", uid).whereEqualTo("status", "approved").get()
                .addOnSuccessListener(activity) membershipsLoaded@{ memberships ->
                    if (!active()) return@membershipsLoaded
                    db.collection("organizations").get().addOnSuccessListener(activity) organizationsLoaded@{ organizations ->
                        if (!active()) return@organizationsLoaded
                        val managed = access.organizations.map { it.id }.toSet()
                        val joined = memberships.documents.mapNotNull { it.getString("organizationId") }.toSet()
                        val officers = access.officerOrganizations.map { it.id }.toSet()
                        val rooms = mutableListOf<Room>()
                        organizations.documents.forEach { org ->
                            val id = org.id
                            val name = org.getString("orgName").orEmpty().ifBlank { "Organization" }
                            val avatar = org.getString("avatarUrl").orEmpty()
                            if (access.coordinator || id in managed || id in joined) rooms += Room(id, name, id in managed, access.coordinator, avatarUrl = avatar)
                            if (access.coordinator || id in managed || id in officers) rooms += Room(id, "$name · Officers", id in managed, access.coordinator, true)
                        }
                        val sorted = rooms.sortedBy { it.label.lowercase() }.toMutableList()
                        if (access.coordinator || managed.isNotEmpty())
                            sorted.add(0, Room(ChatActivity.ADMINS_ROOM_ID, "Org Managers Group Chat", true, access.coordinator, managers = true))
                        done(sorted)
                    }.addOnFailureListener(activity) { if (active()) failed() }
                }.addOnFailureListener(activity) { if (active()) failed() }
        }.addOnFailureListener(activity) { if (active()) failed() }
    }

    fun bindMessage(view: TextView, message: String) {
        val text = SpannableString(message)
        android.text.util.Linkify.addLinks(text, android.text.util.Linkify.WEB_URLS)
        Regex("univia://post/[^\\s]+").findAll(message).forEach { match ->
            val id = PostShareContent.postId(match.value) ?: return@forEach
            text.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    widget.context.startActivity(Intent(widget.context, SharedPostActivity::class.java).putExtra("postId", id))
                }
                override fun updateDrawState(ds: android.text.TextPaint) { ds.color = view.currentTextColor; ds.isUnderlineText = true }
            }, match.range.first, match.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        view.text = text
        view.setLinkTextColor(view.currentTextColor)
        view.movementMethod = LinkMovementMethod.getInstance()
    }
}
