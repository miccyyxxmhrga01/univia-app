package com.example.kayara

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.FieldValue
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.Query
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/** Whose notifications a Notifications page or a bell shows. */
internal sealed class NotificationScope(val key: String, val uid: String) {
    /** Students and officers: records addressed to your account. */
    class Personal(uid: String) : NotificationScope("personal:$uid", uid)
    /** A President: the organization's alerts, plus your own records for that organization. */
    class Organization(val organizationId: String, uid: String) : NotificationScope("organization:$organizationId:$uid", uid)
    /** The Coordinator: workflow alerts, new posts, group messages and pending renewals. */
    class Coordinator(uid: String) : NotificationScope("coordinator:$uid", uid)
}

/**
 * Where every role's notifications come from (user request 2026-11-17: one Notifications design for every role,
 * with unread counts). Removes notifications the account deleted, applies read state, and marks read or deletes.
 */
internal object NotificationFeeds {
    private val db get() = SupabaseDatabase.getInstance()
    private val WORKFLOW_TYPES = setOf("membership_application", "organization_application", "document_signature", "document_review", "document_review_result")

    class Watch internal constructor(private val stop: () -> Unit) { fun remove() = stop() }

    /**
     * Live notifications for [scope], newest first. [onChange] gets null until the main source answers
     * (and stays null if it fails before anything loaded); failed is true while the latest refresh failed.
     */
    fun watch(c: Context, scope: NotificationScope, onChange: (List<NotificationModel>?, Boolean) -> Unit): Watch {
        val app = c.applicationContext
        val uid = scope.uid
        val sources = linkedMapOf<String, List<NotificationModel>>()
        val registrations = mutableListOf<ListenerRegistration>()
        var dismissed = emptySet<String>()
        var loaded = false
        var failed = false
        var active = true
        var approvedOrgs = emptySet<String>()
        var recentPosts = emptyList<DocumentSnapshot>()
        var legacyPostIds = emptySet<String>()
        fun rebuildPersonalPosts() {
            if (scope !is NotificationScope.Personal || approvedOrgs.isEmpty()) {
                if (scope is NotificationScope.Personal) sources.remove("posts")
                return
            }
            sources["posts"] = recentPosts.mapNotNull { d ->
                val orgId = d.getString("organizationId")?.trim().orEmpty()
                if (orgId !in approvedOrgs || d.id in legacyPostIds) null else post(d, uid)
            }
        }
        fun emit() {
            if (!active) return
            if (!loaded) { if (failed) onChange(null, true); return }
            val reads = if (scope is NotificationScope.Coordinator || scope is NotificationScope.Personal) LocalReads.snapshot(app, uid) else null
            // Chat messages live in Messages (with their own unread state), not in Notifications or the bell count
            // (user request 2026-11-18). This also removes the "Chat" filter, which is built from the items shown.
            onChange(sources.values.flatten().filterNot { it.notificationId in dismissed || NotificationScreens.kind(it.type) == NotificationKind.CHAT }
                .map {
                    val synthetic = it.notificationId.startsWith("post_")
                    val useLocal = scope is NotificationScope.Coordinator || (scope is NotificationScope.Personal && synthetic)
                    if (!it.isRead && useLocal && reads?.read(it) == true) it.copy(isRead = true) else it
                }
                .sortedWith(compareByDescending<NotificationModel> { it.createdAtMillis }.thenBy { it.notificationId }), failed)
        }
        fun main(name: String, query: Query, map: (List<DocumentSnapshot>) -> List<NotificationModel>) {
            registrations += query.addSnapshotListener(useCache = true, pollSeconds = SupabaseDatabase.SLOW_POLL_SECONDS) { snapshot, error ->
                if (!active) return@addSnapshotListener
                if (error != null || snapshot == null) failed = true
                else { failed = false; loaded = true; sources[name] = map(snapshot.documents) }
                emit()
            }
        }
        fun extra(name: String, query: Query, map: (List<DocumentSnapshot>) -> List<NotificationModel>) {
            registrations += query.addSnapshotListener(useCache = true, pollSeconds = SupabaseDatabase.SLOW_POLL_SECONDS) { snapshot, error ->
                if (!active || error != null || snapshot == null) return@addSnapshotListener
                sources[name] = map(snapshot.documents); emit()
            }
        }
        registrations += db.collection("notificationDismissals").document(uid).collection("items")
            .addSnapshotListener(useCache = true, pollSeconds = SupabaseDatabase.SLOW_POLL_SECONDS) { snapshot, _ ->
            if (!active || snapshot == null) return@addSnapshotListener
            dismissed = snapshot.documents.map { it.id }.toSet(); emit()
        }
        when (scope) {
            is NotificationScope.Personal -> {
                main("records", db.collection("notifications").whereEqualTo("userId", uid).orderBy("createdAt", Query.Direction.DESCENDING).limit(80)) { records ->
                    legacyPostIds = records.mapNotNull { r ->
                        if (r.getString("type") in setOf("organization_post", "post")) {
                            r.getString("postId")?.ifBlank { null } ?: r.getString("referenceId")?.ifBlank { null }
                        } else null
                    }.toSet()
                    rebuildPersonalPosts()
                    records.map { record(it, personal = true) }
                }
                registrations += db.collection("memberships").whereEqualTo("studentId", uid).whereEqualTo("status", "approved").limit(50)
                    .addSnapshotListener(useCache = true, pollSeconds = SupabaseDatabase.SLOW_POLL_SECONDS) { snapshot, error ->
                        if (!active || error != null || snapshot == null) return@addSnapshotListener
                        approvedOrgs = snapshot.documents.mapNotNull { it.getString("organizationId")?.trim()?.ifBlank { null } }.toSet()
                        rebuildPersonalPosts(); emit()
                    }
                registrations += db.collection("posts").orderBy("createdAt", Query.Direction.DESCENDING).limit(25)
                    .addSnapshotListener(useCache = true, pollSeconds = SupabaseDatabase.SLOW_POLL_SECONDS) { snapshot, error ->
                        if (!active || error != null || snapshot == null) return@addSnapshotListener
                        recentPosts = snapshot.documents
                        rebuildPersonalPosts(); emit()
                    }
            }
            is NotificationScope.Organization -> main("records", db.collection("notifications").whereEqualTo("organizationId", scope.organizationId).orderBy("createdAt", Query.Direction.DESCENDING).limit(80)) { records ->
                records.filter { visibleToPresident(it, uid) }.map { record(it, personal = it.getString("userId") == uid).let { n -> n.copy(organizationId = n.organizationId.ifBlank { scope.organizationId }) } }
            }
            is NotificationScope.Coordinator -> {
                main("workflow", db.collection("notifications").whereEqualTo("recipientRole", "superadmin").orderBy("createdAt", Query.Direction.DESCENDING).limit(80)) { records ->
                    records.filter { it.getString("type") in WORKFLOW_TYPES }.map { record(it, personal = false, prefix = "workflow_") }
                }
                extra("posts", db.collection("posts").orderBy("createdAt", Query.Direction.DESCENDING).limit(30)) { posts -> posts.mapNotNull { post(it, uid) } }
                extra("chat", db.collectionGroup("messages").orderBy("createdAt", Query.Direction.DESCENDING).limit(50)) { messages -> messages.mapNotNull { message(it, uid) } }
                extra("renewals", db.collection("organizationRenewals").whereEqualTo("status", "pending").limit(100)) { renewals -> renewals.map(::renewal) }
            }
        }
        val unlisten = if (scope is NotificationScope.Coordinator || scope is NotificationScope.Personal) LocalReads.listen(uid) { emit() } else ({})
        return Watch { active = false; unlisten(); registrations.forEach(ListenerRegistration::remove); registrations.clear() }
    }

    /** Same recipients as before: not records addressed to another account, nor student-only ones; access grants open from Student Home. */
    private fun visibleToPresident(d: DocumentSnapshot, uid: String): Boolean {
        fun text(key: String) = d.getString(key)?.trim().orEmpty()
        if (text("type") == "organization_access") return false
        if (text("userId").let { it.isNotBlank() && it != uid }) return false
        if (text("recipientId").let { it.isNotBlank() && it != uid }) return false
        return text("targetRole").ifBlank { text("recipientRole") }.lowercase() !in setOf("student", "member")
    }

    private fun record(d: DocumentSnapshot, personal: Boolean, prefix: String = ""): NotificationModel {
        fun text(key: String) = d.getString(key)?.trim().orEmpty()
        return NotificationModel(notificationId = prefix + d.id, title = text("title"), message = text("message"), type = text("type").ifBlank { "info" },
            isRead = d.getBoolean("read") == true, organizationId = text("organizationId"), organizationName = text("organizationName"),
            referenceId = text("referenceId").ifBlank { text("membershipId") }.ifBlank { text("renewalId") }.ifBlank { text("postId") },
            studentId = text("studentId"), postId = text("postId"), createdAtMillis = d.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
            imageUrl = text("imageUrl").ifBlank { text("thumbnailUrl") }, eventId = text("eventId"), personal = personal)
    }

    private fun post(d: DocumentSnapshot, uid: String): NotificationModel? {
        if (d.getString("createdBy") == uid) return null
        val organization = d.getString("organizationName")?.takeIf(String::isNotBlank) ?: "Organization"
        val preview = listOf(d.getString("caption"), d.getString("textContent")).firstOrNull { !it.isNullOrBlank() }
            ?: if (d.getString("postType") == "photo") "Shared new photos." else "Published a new post."
        return NotificationModel(notificationId = "post_${d.id}", title = "$organization posted", message = preview, type = "post",
            organizationId = d.getString("organizationId").orEmpty(), organizationName = organization, postId = d.id, referenceId = d.id,
            createdAtMillis = d.getTimestamp("createdAt")?.toDate()?.time ?: 0L)
    }

    private fun message(d: DocumentSnapshot, uid: String): NotificationModel? {
        if (d.getString("senderId") == uid) return null
        val room = d.reference.parent.parent?.id.orEmpty()
        val roomName = if (room == "admins_all") "Org managers group chat" else "Organization group chat"
        return NotificationModel(notificationId = "chat_${room}_${d.id}", title = "New message",
            message = "${d.getString("senderName")?.takeIf(String::isNotBlank) ?: "Member"} in $roomName: ${d.getString("text").orEmpty()}", type = "chat",
            organizationId = room, organizationName = roomName, createdAtMillis = d.getTimestamp("createdAt")?.toDate()?.time ?: 0L)
    }

    private fun renewal(d: DocumentSnapshot): NotificationModel {
        val organization = d.getString("organizationName")?.takeIf(String::isNotBlank) ?: "Organization"
        val year = d.getString("academicYear")?.trim().orEmpty()
        return NotificationModel(notificationId = d.id, title = "Renewal request", type = "renewal", referenceId = d.id,
            message = if (year.isBlank()) "$organization submitted a renewal request." else "$organization submitted a renewal request for $year.",
            organizationId = d.getString("organizationId").orEmpty(), organizationName = organization,
            createdAtMillis = d.getTimestamp("submittedAt")?.toDate()?.time ?: 0L)
    }

    /** Marks [items] read. Records save their read state on the server; feed items are remembered on this phone. */
    fun markRead(c: Context, scope: NotificationScope, items: List<NotificationModel>, done: (Boolean) -> Unit) {
        val unread = items.filter { !it.isRead && it.notificationId.isNotBlank() }.distinctBy { it.notificationId }
        if (unread.isEmpty()) { done(true); return }
        if (scope is NotificationScope.Coordinator) {
            // Workflow records also keep their read state on the server where the account may change it.
            unread.filter { it.notificationId.startsWith("workflow_") }
                .forEach { db.collection("notifications").document(it.notificationId.removePrefix("workflow_")).update("read", true) }
            LocalReads.add(c.applicationContext, scope.uid, unread)
            done(true); return
        }
        val synthetic = unread.filter { it.notificationId.startsWith("post_") }
        if (synthetic.isNotEmpty()) LocalReads.add(c.applicationContext, scope.uid, synthetic)
        val serverIds = unread.filterNot { it.notificationId.startsWith("post_") }.map { it.notificationId }
        if (serverIds.isEmpty()) { done(true); return }
        val chunks = serverIds.chunked(400)
        fun commit(index: Int) {
            val batch = db.batch()
            chunks[index].forEach { batch.update(db.collection("notifications").document(it), "read", true) }
            batch.commit().addOnSuccessListener { if (index + 1 < chunks.size) commit(index + 1) else done(true) }.addOnFailureListener { done(false) }
        }
        commit(0)
    }

    /** Deletes notifications for this account only (others still see theirs). */
    fun dismiss(uid: String, ids: List<String>, done: (Boolean) -> Unit) {
        val chunks = ids.filter(String::isNotBlank).distinct().chunked(400)
        if (chunks.isEmpty()) { done(true); return }
        fun commit(index: Int) {
            val batch = db.batch()
            chunks[index].forEach { id ->
                batch.set(db.collection("notificationDismissals").document(uid).collection("items").document(id),
                    mapOf("notificationId" to id, "dismissedAt" to FieldValue.serverTimestamp()))
            }
            batch.commit().addOnSuccessListener { if (index + 1 < chunks.size) commit(index + 1) else done(true) }.addOnFailureListener { done(false) }
        }
        commit(0)
    }

    /**
     * Read state for the Coordinator's feed items (posts, group messages, renewals), which have no server read flag.
     * Posts and messages from before the first visit count as read; pending renewals stay unread until opened.
     */
    private object LocalReads {
        private const val FILE = "notification_reads"
        private val listeners = mutableMapOf<String, MutableSet<() -> Unit>>()
        class Snapshot(private val ids: Set<String>, private val watermark: Long) {
            fun read(item: NotificationModel) = item.notificationId in ids || (item.type in setOf("post", "chat") && item.createdAtMillis in 1..watermark)
        }
        fun snapshot(c: Context, uid: String): Snapshot {
            val prefs = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            if (!prefs.contains("watermark:$uid")) prefs.edit().putLong("watermark:$uid", System.currentTimeMillis()).apply()
            return Snapshot(prefs.getStringSet("ids:$uid", emptySet()).orEmpty(), prefs.getLong("watermark:$uid", 0L))
        }
        fun add(c: Context, uid: String, items: List<NotificationModel>) {
            val prefs = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            val ids = (prefs.getStringSet("ids:$uid", emptySet()).orEmpty() + items.map { it.notificationId }).toList().takeLast(800).toHashSet()
            prefs.edit().putStringSet("ids:$uid", ids).apply()
            listeners[uid]?.toList()?.forEach { it() }
        }
        fun listen(uid: String, changed: () -> Unit): () -> Unit {
            listeners.getOrPut(uid) { mutableSetOf() } += changed
            return { listeners[uid]?.remove(changed) }
        }
    }
}

/**
 * The unread count on a bell button, kept current while the bell is on screen. Pages re-create their bells on
 * every render, so one shared listener per account and role serves them all and stops a few seconds after the
 * last bell leaves the screen.
 */
internal object NotificationBell {
    private class Entry { var watch: NotificationFeeds.Watch? = null; val bells = mutableSetOf<FrameLayout>(); var stop: Runnable? = null }
    private val entries = mutableMapOf<String, Entry>()
    private val counts = mutableMapOf<String, Int>()
    private val main = Handler(Looper.getMainLooper())

    fun install(bell: FrameLayout, scope: NotificationScope) {
        val c = bell.context
        val label = bell.contentDescription?.toString() ?: "Notifications"
        bell.addView(K.text(c, "", 10f, 1, Color.WHITE).apply {
            id = R.id.notificationBellCount; gravity = Gravity.CENTER; minWidth = K.dp(c, 18); setPadding(K.dp(c, 5), 0, K.dp(c, 5), 0)
            UniviaGlass.badge(this)
            visibility = View.GONE; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, K.dp(c, 18), Gravity.TOP or Gravity.END).apply { topMargin = K.dp(c, 4); marginEnd = K.dp(c, 1) })
        bell.setTag(R.id.notificationBellCount, label)
        show(bell, counts[scope.key] ?: 0)
        bell.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = attach(bell, scope)
            override fun onViewDetachedFromWindow(v: View) = detach(bell, scope)
        })
        if (bell.isAttachedToWindow) attach(bell, scope)
    }

    private fun attach(bell: FrameLayout, scope: NotificationScope) {
        val entry = entries.getOrPut(scope.key) { Entry() }
        entry.stop?.let(main::removeCallbacks); entry.stop = null
        entry.bells += bell
        if (entry.watch == null) entry.watch = NotificationFeeds.watch(bell.context, scope) { items, _ ->
            if (items == null) return@watch
            val count = items.count { !it.isRead }
            counts[scope.key] = count
            entry.bells.forEach { show(it, count) }
        }
        show(bell, counts[scope.key] ?: 0)
    }

    private fun detach(bell: FrameLayout, scope: NotificationScope) {
        val entry = entries[scope.key] ?: return
        entry.bells -= bell
        if (entry.bells.isNotEmpty()) return
        val stop = Runnable { if (entry.bells.isEmpty()) { entry.watch?.remove(); entry.watch = null; entries.remove(scope.key) } }
        entry.stop = stop
        main.postDelayed(stop, 4000)
    }

    private fun show(bell: FrameLayout, count: Int) {
        val badge = bell.findViewById<TextView>(R.id.notificationBellCount) ?: return
        badge.text = if (count > 99) "99+" else count.toString()
        badge.visibility = if (count > 0) View.VISIBLE else View.GONE
        bell.contentDescription = if (count > 0) bell.resources.getQuantityString(R.plurals.alerts_unread_count, count, count)
            else bell.getTag(R.id.notificationBellCount) as? String ?: "Notifications"
    }
}
