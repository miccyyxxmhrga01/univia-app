package com.example.kayara

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.Query
import com.example.kayara.data.SupabaseDatabase

/** Joined organizations only. Existing server authorization still protects every message query. */
class StudentChatsFragment : Fragment(R.layout.fragment_student_chats) {
    private val auth = SupabaseAuth.getInstance()
    private val db = SupabaseDatabase.getInstance()
    private var header: StudentChatsHeaderAdapter? = null
    private var adapter: StudentChatsAdapter? = null
    private var query = ""
    private var unreadOnly = false
    private var loading = true
    private var failed = false
    private var generation = 0
    private var organizations: Map<String, DocumentSnapshot> = emptyMap()
    private var membershipIds: Set<String> = emptySet()
    private var organizationsReady = false
    private var membershipsReady = false
    private val rooms = linkedMapOf<String, StudentChatRoom>()
    private val listeners = mutableListOf<ListenerRegistration>()
    private val previews = mutableMapOf<String, ListenerRegistration>()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        query = savedInstanceState?.getString("chats.query") ?: query
        // Approved redesign: search only (no unread filter button); unread rows still show their count.
        header = StudentChatsHeaderAdapter({ query = it; render() }, {}, ::load).apply { query = this@StudentChatsFragment.query; unreadOnly = false }
        adapter = StudentChatsAdapter(open = { room ->
            if (room.id in membershipIds && auth.currentUser != null) openOrganizationChat(requireContext(), room.id, room.name, false)
        })
        (view as RecyclerView).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = ConcatAdapter(header!!, this@StudentChatsFragment.adapter!!, StudentChatsNoticeAdapter())
            itemAnimator = null
        }
        render()
    }

    override fun onResume() { super.onResume(); load() }
    override fun onPause() { stop(); super.onPause() }
    private fun stop() { generation++; listeners.forEach { it.remove() }; listeners.clear(); previews.values.forEach { it.remove() }; previews.clear() }
    private fun active(ticket: Int, uid: String) = view != null && ticket == generation && auth.currentUser?.uid == uid

    private fun load() {
        if (view == null) return
        stop()
        val ticket = generation
        val uid = auth.currentUser?.uid ?: run { rooms.clear(); loading = false; failed = true; render(); return }
        loading = true; failed = false; organizationsReady = false; membershipsReady = false
        rooms.clear(); membershipIds = emptySet(); organizations = emptyMap(); render()
        listeners += db.collection("organizations").addSnapshotListener(useCache = true) { snapshot, error ->
            if (!active(ticket, uid)) return@addSnapshotListener
            if (error != null || snapshot == null) { organizationsReady = false; fail(); return@addSnapshotListener }
            organizations = snapshot.documents.associateBy { it.id }; organizationsReady = true
            synchronize(ticket, uid)
        }
        listeners += db.collection("memberships").whereEqualTo("studentId", uid).whereEqualTo("status", "approved")
            .addSnapshotListener(useCache = false) { snapshot, error ->
                if (!active(ticket, uid)) return@addSnapshotListener
                if (error != null || snapshot == null) { membershipsReady = false; fail(); return@addSnapshotListener }
                membershipIds = snapshot.documents.mapNotNull { it.getString("organizationId")?.trim()?.takeIf { id -> id.isNotEmpty() && '/' !in id } }.toSet()
                membershipsReady = true; synchronize(ticket, uid)
            }
    }

    private fun fail() { loading = false; failed = true; rooms.clear(); previews.values.forEach { it.remove() }; previews.clear(); render() }

    private fun synchronize(ticket: Int, uid: String) {
        if (!organizationsReady || !membershipsReady || !active(ticket, uid)) return
        loading = false; failed = false
        val joined = membershipIds.intersect(organizations.keys)
        (rooms.keys - joined).forEach { rooms.remove(it); previews.remove(it)?.remove() }
        joined.forEach { id ->
            val document = organizations.getValue(id)
            val room = (rooms[id] ?: StudentChatRoom(id, "")).copy(
                name = document.getString("orgName")?.trim()?.takeIf { it.isNotEmpty() } ?: getString(R.string.chats_type),
                avatarUrl = document.getString("avatarUrl").orEmpty())
            rooms[id] = room
            if (id !in previews) {
                previews[id] = db.collection("chats").document(id).collection("messages")
                    .orderBy("createdAt", Query.Direction.ASCENDING).limitToLast(StudentChatInbox.PREVIEW_WINDOW)
                    .addSnapshotListener(useCache = false) { snapshot, error ->
                        if (!active(ticket, uid) || id !in membershipIds) return@addSnapshotListener
                        val current = rooms[id] ?: return@addSnapshotListener
                        rooms[id] = if (error != null || snapshot == null) current.copy(previewFailed = true) else {
                            val messages = snapshot.documents.map { message ->
                                StudentChatPreview(message.id, message.getString("senderId").orEmpty(), message.getString("senderName").orEmpty(),
                                    message.getString("text").orEmpty(), message.getTimestamp("createdAt")?.toDate()?.time ?: 0)
                            }
                            StudentChatInbox.summarize(current, messages, StudentChatReadStore.readAt(requireContext(), uid, id), uid)
                        }
                        render()
                    }
            }
        }
        render()
    }

    private fun render() {
        val visible = StudentChatInbox.visible(rooms.values.toList(), query, unreadOnly)
        adapter?.submitList(visible)
        header?.apply { this.query = this@StudentChatsFragment.query; this.unreadOnly = this@StudentChatsFragment.unreadOnly
            render(loading, failed, visible.isEmpty(), query.isNotBlank() || unreadOnly) }
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("chats.query", query); super.onSaveInstanceState(outState) }
    override fun onDestroyView() { stop(); (view as? RecyclerView)?.adapter = null; header = null; adapter = null; super.onDestroyView() }
}
