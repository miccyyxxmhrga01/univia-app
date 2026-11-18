package com.example.kayara

data class StudentChatPreview(val id: String, val senderId: String, val senderName: String, val text: String, val timeMillis: Long)

data class StudentChatRoom(
    val id: String, val name: String, val avatarUrl: String = "",
    val latest: StudentChatPreview? = null, val unreadCount: Int = 0,
    val unreadUnknown: Boolean = false, val previewFailed: Boolean = false
) {
    val hasUnread get() = unreadCount > 0 || unreadUnknown
}

object StudentChatInbox {
    const val PREVIEW_WINDOW = 200L

    fun summarize(room: StudentChatRoom, messages: List<StudentChatPreview>, readAt: Long, uid: String): StudentChatRoom {
        val ordered = messages.sortedWith(compareBy({ it.timeMillis }, { it.id }))
        val unread = ordered.count { it.timeMillis > readAt && it.senderId != uid }
        return room.copy(latest = ordered.lastOrNull(),
            unreadCount = unread,
            // A bounded history cannot establish an exact count before its oldest message.
            unreadUnknown = unread > 0 && ordered.size >= PREVIEW_WINDOW && (ordered.firstOrNull()?.timeMillis ?: 0L) > readAt,
            previewFailed = false)
    }

    fun visible(rooms: List<StudentChatRoom>, query: String, unreadOnly: Boolean): List<StudentChatRoom> = rooms
        .filter { (!unreadOnly || it.hasUnread) && it.name.contains(query.trim(), ignoreCase = true) }
        .sortedWith(compareByDescending<StudentChatRoom> { it.latest?.timeMillis ?: 0L }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}
