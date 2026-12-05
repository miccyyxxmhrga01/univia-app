package com.example.kayara

import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase

/** Reads start only after AccountAccessGuard has confirmed current Coordinator access. */
internal class CoordinatorRepository(private val changed: (CoordinatorData) -> Unit) {
    var data = CoordinatorData(); private set
    private val listeners = mutableListOf<ListenerRegistration>()
    private var generation = 0
    private var uid = ""
    private val students = mutableMapOf<String, CoordinatorEntry>()
    private val requestedStudents = mutableSetOf<String>()
    fun start() {
        if (listeners.isNotEmpty()) return
        val current = SupabaseAuth.getInstance().currentUser?.uid ?: return
        if (uid != current) { data = CoordinatorData(); students.clear() }
        uid = current
        val userId = uid; val ticket = ++generation
        fun active() = ticket == generation && SupabaseAuth.getInstance().currentUser?.uid == userId
        val db = SupabaseDatabase.getInstance()
        CoordinatorModel.sources.forEach { source ->
            val sourceQuery = when (source) {
                "memberships" -> db.collection(source).limit(500)
                "organizations", "events" -> db.collection(source).limit(200)
                else -> db.collection(source).limit(300)
            }
            listeners += sourceQuery.addSnapshotListener(useCache = false, pollSeconds = SupabaseDatabase.SLOW_POLL_SECONDS) { snapshot, error ->
                if (!active()) return@addSnapshotListener
                val failed = error != null || snapshot == null
                data = data.copy(rows = data.rows + (source to if (failed) emptyList() else snapshot!!.documents.map(::entry)),
                    ready = data.ready + source, failed = if (failed) data.failed + source else data.failed - source)
                if (source == "memberships" && !failed) {
                    enrichOfficers()
                    data.officers.map { it.text("studentId") }.filter { it.isNotBlank() && it !in students && requestedStudents.add(it) }.distinct().forEach { studentId ->
                        db.collection("users").document(studentId).get(useCache = false).addOnSuccessListener { profile ->
                            if (active() && profile.exists()) { students[studentId] = entry(profile); enrichOfficers(); changed(data) }
                        }.addOnFailureListener { if (active()) requestedStudents.remove(studentId) }
                    }
                }
                changed(data)
            }
        }
        listeners += db.collection("users").document(userId).addSnapshotListener(useCache = false, pollSeconds = SupabaseDatabase.SLOW_POLL_SECONDS) { row, error ->
            if (active()) { data = data.copy(profile = if (error == null && row?.exists() == true) entry(row) else CoordinatorEntry(userId,
                mapOf("fullName" to "Coordinator", "email" to SupabaseAuth.getInstance().currentUser?.email.orEmpty()))); changed(data) }
        }
    }
    fun stop(clear: Boolean = false) {
        generation++; listeners.forEach { it.remove() }; listeners.clear(); requestedStudents.clear()
        if (clear) { students.clear(); data = CoordinatorData(); changed(data) }
    }
    fun retry() { stop(); start() }
    private var previewsAt = 0L
    /**
     * Latest message per conversation for the Messages list (one read per room, at most once a minute).
     * Unread counts are not shown: the chat stores no per-reader receipts.
     */
    fun loadChatPreviews() {
        val current = SupabaseAuth.getInstance().currentUser?.uid ?: return
        if (current != uid || System.currentTimeMillis() - previewsAt < 60_000L) return
        previewsAt = System.currentTimeMillis()
        val ticket = generation
        val db = SupabaseDatabase.getInstance()
        (data.organizations.map { it.id } + ChatActivity.ADMINS_ROOM_ID).distinct().forEach { room ->
            db.collection("chats").document(room).collection("messages").orderBy("createdAt", com.example.kayara.data.Query.Direction.ASCENDING).limitToLast(1).get()
                .addOnSuccessListener { snapshot ->
                    if (ticket != generation || SupabaseAuth.getInstance().currentUser?.uid != current) return@addOnSuccessListener
                    val last = snapshot.documents.lastOrNull()?.let(::entry) ?: return@addOnSuccessListener
                    val preview = CoordinatorEntry(room, mapOf("text" to last.text("text"), "senderName" to last.text("senderName"), "createdAt" to (last.number("createdAt") ?: 0L)))
                    data = data.copy(rows = data.rows + ("chatPreviews" to (data.entries("chatPreviews").filter { it.id != room } + preview)))
                    changed(data)
                }
        }
    }
    private fun enrichOfficers() {
        val rows = data.members.map { member ->
            val profile = students[member.text("studentId")]
            if (profile == null) member else member.copy(values = member.values + mapOf(
                "fullName" to profile.text("fullName"), "profileImageUrl" to profile.text("profileImageUrl")))
        }
        data = data.copy(rows = data.rows + ("memberships" to rows))
    }
    private fun entry(doc: DocumentSnapshot): CoordinatorEntry {
        val values = doc.data.orEmpty().toMutableMap()
        listOf("createdAt", "submittedAt", "approvedAt", "updatedAt", "lastRenewalDate").forEach { key ->
            doc.getTimestamp(key)?.toDate()?.time?.let { values[key] = it }
        }
        return CoordinatorEntry(doc.id, values)
    }
}
