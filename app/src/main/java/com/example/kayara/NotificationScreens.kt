package com.example.kayara

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import com.example.kayara.auth.SupabaseAuth
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong
import com.example.kayara.CoordinatorKit as K

/** What a notification is about: its filter chip and default icon. */
internal enum class NotificationKind(val label: String, val icon: Int, val tone: K.Tone) {
    POSTS("Posts", R.drawable.co_ic_megaphone, K.Tone.VIOLET),
    CHAT("Chat", R.drawable.co_ic_message, K.Tone.BLUE),
    APPROVALS("Roles & approvals", R.drawable.co_ic_user_check, K.Tone.GREEN),
    DOCUMENTS("Documents", R.drawable.co_ic_file, K.Tone.ORANGE),
    UPDATES("Updates", R.drawable.co_ic_bell, K.Tone.SLATE)
}

/**
 * The one Notifications page every role uses (user request 2026-11-17, from the approved mockup): an "N unread"
 * count and Mark all read in the header, All / Unread / kind chips, Recent and Earlier groups, and one card per
 * notification with its unread dot and, where the role can act, Approve or Review right on the card.
 */
internal object NotificationScreens {
    const val ALL = "all"
    const val UNREAD = "unread"

    class Action(val label: String, val primary: Boolean, val run: () -> Unit)
    class Actions(val back: (() -> Unit)?, val markAllRead: () -> Unit, val open: (NotificationModel) -> Unit, val options: (NotificationModel) -> Unit,
                  val filter: (String) -> Unit, val retry: () -> Unit, val inline: (NotificationModel) -> List<Action>)
    /** [items] is null while the first load runs. */
    data class State(val items: List<NotificationModel>?, val failed: Boolean = false, val busy: Boolean = false, val filter: String = ALL)

    fun kind(type: String): NotificationKind = when (type.trim().lowercase(Locale.ROOT)) {
        "announcement", "announcements", "announcement_reminder", "organization_post", "post", "comment" -> NotificationKind.POSTS
        "chat", "message", "messages", "group_message", "direct_message" -> NotificationKind.CHAT
        "membership_application", "membership", "signup", "resubmission", "organization_access", "position", "membership_removed",
        "organization_application", "renewal", "application", "officer" -> NotificationKind.APPROVALS
        "document", "document_signature", "document_review", "document_review_result" -> NotificationKind.DOCUMENTS
        else -> NotificationKind.UPDATES
    }

    fun icon(item: NotificationModel): Pair<Int, K.Tone> = when (item.type.trim().lowercase(Locale.ROOT)) {
        "organization_access", "position", "officer" -> R.drawable.co_ic_shield to K.Tone.ORANGE
        "membership_removed", "warning" -> R.drawable.co_ic_alert to K.Tone.ROSE
        "renewal" -> R.drawable.co_ic_refresh to K.Tone.GREEN
        "organization_application" -> R.drawable.co_ic_building to K.Tone.VIOLET
        "document_signature" -> R.drawable.co_ic_pen to K.Tone.ORANGE
        "success" -> R.drawable.co_ic_check_circle to K.Tone.GREEN
        // Your own application's result reads as approved or as an update; a new applicant is someone to review.
        "membership_application" -> if (!item.personal) R.drawable.co_ic_user_check to K.Tone.BLUE
            else if (item.message.contains("approved", ignoreCase = true)) R.drawable.co_ic_check_circle to K.Tone.GREEN
            else R.drawable.co_ic_info to K.Tone.VIOLET
        else -> kind(item.type).let { it.icon to it.tone }
    }

    private fun startOfDay(at: Long, zone: TimeZone) = Calendar.getInstance(zone).apply {
        timeInMillis = at; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private fun daysBetween(at: Long, now: Long, zone: TimeZone) = ((startOfDay(now, zone) - startOfDay(at, zone)) / 86_400_000.0).roundToLong()
    private fun date(at: Long, now: Long, zone: TimeZone, pattern: String): String {
        val sameYear = Calendar.getInstance(zone).apply { timeInMillis = at }.get(Calendar.YEAR) == Calendar.getInstance(zone).apply { timeInMillis = now }.get(Calendar.YEAR)
        return SimpleDateFormat(if (sameYear) pattern else "$pattern, yyyy", Locale.getDefault()).apply { timeZone = zone }.format(Date(at))
    }

    /** "Just now", "5m ago", "3h ago", "Yesterday", "2d ago", then the date. */
    fun time(at: Long, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): String {
        if (at <= 0L) return ""
        val minutes = (now - at) / 60_000
        val days = daysBetween(at, now, zone)
        return when {
            minutes < 1 -> "Just now"
            minutes < 60 && days == 0L -> "${minutes}m ago"
            days == 0L -> "${minutes / 60}h ago"
            days == 1L -> "Yesterday"
            days < 7 -> "${days}d ago"
            else -> date(at, now, zone, "MMM dd")
        }
    }

    /** Newest first: the last seven days under Recent, then one group per earlier day. */
    fun groups(items: List<NotificationModel>, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): List<Pair<String, List<NotificationModel>>> {
        val out = linkedMapOf<String, MutableList<NotificationModel>>()
        items.sortedWith(compareByDescending<NotificationModel> { it.createdAtMillis }.thenBy { it.notificationId }).forEach { item ->
            val at = item.createdAtMillis
            val label = when {
                at <= 0L -> "Earlier"
                daysBetween(at, now, zone) < 7 -> "Recent"
                else -> "Earlier · " + date(at, now, zone, "MMM dd").let { if (',' in it) it else "$it, " + Calendar.getInstance(zone).apply { timeInMillis = at }.get(Calendar.YEAR) }
            }
            out.getOrPut(label) { mutableListOf() } += item
        }
        return out.map { it.key to it.value }
    }

    fun filtered(items: List<NotificationModel>, filter: String) = items.filter {
        when (filter) { ALL -> true; UNREAD -> !it.isRead; else -> kind(it.type).name == filter }
    }

    fun render(p: LinearLayout, s: State, a: Actions, now: Long = System.currentTimeMillis()) {
        val c = p.context
        p.removeAllViews()
        val items = s.items
        val unread = items?.count { !it.isRead } ?: 0
        header(p, unread, s.busy, a)
        if (items == null) {
            if (s.failed) K.state(p, R.drawable.co_ic_wifi_off, "Notifications couldn't load", "Check your connection and try again.", "Try again" to a.retry)
            else K.loading(p, "Loading notifications…", 4, PageSkeletons.Kind.NOTIFICATIONS)
            return
        }
        val kinds = NotificationKind.entries.filter { k -> items.any { kind(it.type) == k } }
        val keys = listOf(ALL, UNREAD) + kinds.map { it.name }
        val selected = keys.indexOf(s.filter).coerceAtLeast(0)
        if (items.isNotEmpty()) K.chips(p, listOf("All" to items.size, "Unread" to unread) + kinds.map { it.label to null }, selected) { a.filter(keys[it]) }
        if (s.failed) K.note(p, "Couldn't refresh. Showing the notifications already on this phone.", warn = true)
        val shown = filtered(items, keys[selected])
        when {
            items.isEmpty() -> { K.state(p, R.drawable.co_ic_bell, "You're all caught up", "New posts, messages and approvals for you appear here."); return }
            shown.isEmpty() && keys[selected] == UNREAD -> { K.state(p, R.drawable.co_ic_check_double, "No unread notifications", "You've read everything. Choose All to see earlier notifications."); return }
            shown.isEmpty() -> { K.state(p, R.drawable.co_ic_inbox, "Nothing here", "No notifications match this filter."); return }
        }
        groups(shown, now).forEachIndexed { index, (label, list) ->
            section(p, label, list.size, index > 0)
            list.forEach { card(p, it, now, a) }
        }
        K.fine(p, "Press and hold a notification to delete it or clear all.", 0).apply { gravity = Gravity.CENTER; setPadding(0, K.dp(c, 6), 0, 0) }
    }

    private fun header(p: LinearLayout, unread: Int, busy: Boolean, a: Actions) {
        val c = p.context
        val row = K.hRow(c)
        a.back?.let { back -> row.addView(K.iconButton(c, R.drawable.co_ic_back, "Back", raised = false, click = back), LinearLayout.LayoutParams(K.dp(c, 48), K.dp(c, 48)).apply { marginStart = -K.dp(c, 6) }) }
        // The count sits beside the title, and moves under it when the row is too narrow (never cut off).
        val titles = AccountScreens.Flow(c, K.dp(c, 8), K.dp(c, 4))
        titles.addView(K.text(c, "Notifications", 20f, 2, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) })
        if (unread > 0) titles.addView(K.text(c, "$unread unread", 11f, 1, Color.WHITE).apply {
            id = R.id.notificationsUnreadCount
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF6D28D9.toInt(), 0xFF8B5CF6.toInt())).apply { cornerRadius = K.dp(c, 999).toFloat() }
            setPadding(K.dp(c, 10), K.dp(c, 4), K.dp(c, 10), K.dp(c, 5))
        })
        row.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (a.back != null) K.dp(c, 2) else 0 })
        val mark = K.button(c, if (busy) "Marking…" else "Mark all read", K.Style.SECONDARY, R.drawable.co_ic_check_double) { a.markAllRead() }.apply {
            id = R.id.notificationsMarkAllRead; isEnabled = unread > 0 && !busy
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f); setPadding(K.dp(c, 12), K.dp(c, 4), K.dp(c, 14), K.dp(c, 6))
        }
        // With large text the button takes its own line, so "Notifications" never breaks mid-word.
        if (K.large(c)) {
            K.add(p, row, 6)
            K.add(p, K.hRow(c).apply { gravity = Gravity.END; addView(mark) }, 14)
        } else {
            row.addView(mark, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = K.dp(c, 8) })
            K.add(p, row, 14)
        }
    }

    private fun section(p: LinearLayout, label: String, count: Int, spaced: Boolean) {
        val c = p.context
        val row = K.hRow(c)
        row.addView(K.text(c, label.uppercase(Locale.getDefault()), 11f, 1, c.getColor(R.color.co_ink_secondary)).apply {
            letterSpacing = 0.08f; ViewCompat.setAccessibilityHeading(this, true)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(K.secondary(c, if (count == 1) "1 item" else "$count items", 11f))
        K.add(p, row, 8)
        if (spaced) (row.layoutParams as LinearLayout.LayoutParams).topMargin = K.dp(c, 8)
    }

    private fun card(p: LinearLayout, item: NotificationModel, now: Long, a: Actions) {
        val c = p.context
        val unread = !item.isRead
        val card = K.hRow(c).apply {
            gravity = Gravity.TOP
            // Unread: a solid white card with a violet edge, a dot and a violet time; read cards are the lighter glass
            // (as in the mockup). The edge follows the surface's own inset outline; the state is also spoken.
            background = K.surface(c, if (unread) CoordinatorSurface.RAISED else CoordinatorSurface.GLASS, 20f)
            setPadding(K.dp(c, 14), K.dp(c, 14), K.dp(c, 14), K.dp(c, 14))
        }
        val (icon, tone) = icon(item)
        card.addView(K.tile(c, icon, tone, 44))
        val body = K.column(c)
        val top = K.hRow(c).apply { gravity = Gravity.TOP }
        top.addView(K.text(c, item.title.ifBlank { "Notification" }, 14f, if (unread) 2 else 1, c.getColor(if (unread) R.color.co_deep else R.color.co_ink)),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val time = time(item.createdAtMillis, now)
        if (time.isNotBlank()) top.addView(K.text(c, time, 11f, if (unread) 1 else 0, c.getColor(if (unread) R.color.co_violet else R.color.co_ink_secondary)),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = K.dp(c, 8); topMargin = K.dp(c, 2) })
        if (unread) top.addView(View(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c.getColor(R.color.co_violet)) } },
            LinearLayout.LayoutParams(K.dp(c, 8), K.dp(c, 8)).apply { marginStart = K.dp(c, 6); topMargin = K.dp(c, 5) })
        body.addView(top)
        if (item.message.isNotBlank()) body.addView(K.secondary(c, item.message, 13f).apply { maxLines = 4; ellipsize = TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 4) })
        val inline = a.inline(item)
        if (inline.isNotEmpty()) body.addView(K.hRow(c).apply {
            inline.forEachIndexed { i, action ->
                addView(K.button(c, action.label, if (action.primary) K.Style.PRIMARY else K.Style.SECONDARY) { action.run() }.apply {
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f); setPadding(K.dp(c, 16), K.dp(c, 4), K.dp(c, 16), K.dp(c, 6))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) marginStart = K.dp(c, 8) })
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 10) })
        card.addView(body, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = K.dp(c, 12) })
        card.contentDescription = listOf(if (unread) "Unread" else "", item.title, item.message, time).filter(String::isNotBlank).joinToString(". ")
        card.isClickable = true; card.isFocusable = true
        card.setOnClickListener { a.open(item) }
        card.setOnLongClickListener { a.options(item); true }
        ViewCompat.addAccessibilityAction(card, "Delete or clear all") { _, _ -> a.options(item); true }
        CoordinatorUi.interactive(card, 20)
        // interactive() sets the press/focus foreground; the unread edge is layered over it.
        if (unread) card.foreground = android.graphics.drawable.LayerDrawable(arrayOf(card.foreground, android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
            cornerRadius = K.dp(c, 20).toFloat(); setStroke(maxOf(1, K.dp(c, 1.5f)), 0xB37C3AED.toInt())
        }, K.dp(c, 2), K.dp(c, 1.5f), K.dp(c, 2), K.dp(c, 3.5f))).filterNotNull().toTypedArray())
        K.add(p, card, 10)
    }
}

/**
 * The Notifications page for one role: loads through [NotificationFeeds], draws with [NotificationScreens], and
 * handles reading, Mark all read and deleting. A role supplies whose notifications to show and what opening one does.
 */
internal abstract class NotificationsPageFragment : Fragment() {
    protected val auth by lazy { SupabaseAuth.getInstance() }
    private var content: LinearLayout? = null
    protected var items: List<NotificationModel>? = null
        private set
    private var failed = false
    private var busy = false
    private var filter = NotificationScreens.ALL
    private var watch: NotificationFeeds.Watch? = null
    private var dialog: AlertDialog? = null

    protected abstract fun scope(): NotificationScope?
    protected abstract fun open(item: NotificationModel)
    protected open fun inline(item: NotificationModel): List<NotificationScreens.Action> = emptyList()
    protected open fun onWatchStarted() {}
    protected open fun onWatchStopped() {}

    private val actions by lazy {
        NotificationScreens.Actions(
            back = { activity?.onBackPressedDispatcher?.onBackPressed() },
            markAllRead = { markRead(items.orEmpty(), all = true) },
            open = { item -> markRead(listOf(item)); open(item) },
            options = ::options,
            filter = { chosen -> filter = chosen; render(); (view as? NestedScrollView)?.scrollTo(0, 0) },
            retry = ::start,
            inline = { item -> inline(item).map { action -> NotificationScreens.Action(action.label, action.primary) { markRead(listOf(item)); action.run() } } })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FullScreenPage.attach(this) // full screen, no dock (user request 2026-11-18)
        filter = savedInstanceState?.getString("notifications.filter") ?: filter
    }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString("notifications.filter", filter) }
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val page = StudentShowcaseUi.page(requireContext(), R.id.notificationsPage)
        content = page.second
        render()
        return page.first
    }
    override fun onStart() { super.onStart(); if (!isHidden) start() }
    override fun onStop() { stop(); super.onStop() }
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) stop() else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) start()
    }
    override fun onDestroyView() { stop(); dialog?.dismiss(); dialog = null; content = null; super.onDestroyView() }

    protected fun start() {
        stop()
        val scope = scope() ?: run { failed = true; render(); return }
        failed = false; render()
        watch = NotificationFeeds.watch(requireContext(), scope) { list, error ->
            if (view == null) return@watch
            if (list != null) items = list
            failed = error; render()
        }
        onWatchStarted()
    }
    private fun stop() { watch?.remove(); watch = null; onWatchStopped() }
    protected fun render() {
        val p = content ?: return
        NotificationScreens.render(p, NotificationScreens.State(items, failed, busy, filter), actions)
    }

    /** Marks read right away on screen; if the server refuses, the page reloads what was saved. */
    private fun markRead(list: List<NotificationModel>, all: Boolean = false) {
        val scope = scope() ?: return
        val unread = list.filter { !it.isRead }
        if (unread.isEmpty() || (all && busy)) return
        val ids = unread.map { it.notificationId }.toSet()
        items = items?.map { if (it.notificationId in ids) it.copy(isRead = true) else it }
        if (all) busy = true
        render()
        val app = requireContext().applicationContext
        NotificationFeeds.markRead(app, scope, unread) { saved ->
            if (all) busy = false
            if (!saved) { Toast.makeText(app, R.string.alerts_read_failed, Toast.LENGTH_LONG).show(); if (view != null) start() }
            else if (view != null) render()
        }
    }

    private fun options(item: NotificationModel) {
        val uid = auth.currentUser?.uid ?: return
        dialog?.dismiss()
        val picker = MaterialAlertDialogBuilder(requireContext()).setTitle(item.title.ifBlank { getString(R.string.alerts_options) })
            .setItems(arrayOf(getString(R.string.alerts_delete), getString(R.string.alerts_clear))) { _, which -> confirm(uid, item, which == 1) }
            .setNegativeButton(android.R.string.cancel, null).create()
        dialog = picker
        picker.show()
    }

    private fun confirm(uid: String, item: NotificationModel, all: Boolean) {
        val ids = if (all) items.orEmpty().map { it.notificationId } else listOf(item.notificationId)
        val app = requireContext().applicationContext
        val question = MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (all) R.string.alerts_clear_question else R.string.alerts_delete_question)
            .setMessage(if (all) R.string.alerts_clear_body else R.string.alerts_delete_body)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (all) R.string.alerts_clear else R.string.alerts_delete) { _, _ ->
                NotificationFeeds.dismiss(uid, ids) { done -> if (!done) Toast.makeText(app, R.string.alerts_dismiss_failed, Toast.LENGTH_LONG).show() }
            }.create()
        dialog = question
        question.show()
    }

    /** For notifications with nowhere to go: the full title and message. */
    protected fun info(item: NotificationModel) {
        dialog?.dismiss()
        val shown = MaterialAlertDialogBuilder(requireContext()).setTitle(item.title.ifBlank { "Notification" }).setMessage(item.message)
            .setPositiveButton(R.string.alerts_close, null).create()
        dialog = shown
        shown.show()
    }
}
