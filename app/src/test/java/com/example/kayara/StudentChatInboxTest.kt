package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

class StudentChatInboxTest {
    private fun message(id: String, time: Long, sender: String = "other") = StudentChatPreview(id, sender, "Member", "Message", time)
    @Test fun emptyInboxNeverInventsConversations() {
        assertTrue(StudentChatInbox.visible(emptyList(), "", false).isEmpty())
        val empty = StudentChatInbox.summarize(StudentChatRoom("joined", "Joined organization"), emptyList(), 0, "me")
        assertNull(empty.latest); assertFalse(empty.hasUnread)
    }
    @Test fun previewsUseLatestMessageAndUnreadExcludesOwnAndPreviouslyReadMessages() {
        val room = StudentChatInbox.summarize(StudentChatRoom("joined", "Joined"),
            listOf(message("3", 300), message("1", 100), message("2", 200, "me")), 100, "me")
        assertEquals("3", room.latest?.id); assertEquals(1, room.unreadCount)
        assertFalse(StudentChatInbox.summarize(room, listOf(message("3", 300)), 300, "me").hasUnread)
    }
    @Test fun searchAndUnreadFiltersKeepRecentConversationsFirst() {
        val rooms = listOf(StudentChatRoom("a", "Science Society"), StudentChatRoom("b", "Arts Society", latest = message("latest", 99), unreadCount = 1))
        assertEquals(listOf("b", "a"), StudentChatInbox.visible(rooms, "  SOCIETY ", false).map { it.id })
        assertEquals(listOf("b"), StudentChatInbox.visible(rooms, "", true).map { it.id })
        assertTrue(StudentChatInbox.visible(rooms, "missing", false).isEmpty())
    }
    @Test fun boundedHistoryDoesNotClaimAnExactUnreadTotal() {
        val room = StudentChatInbox.summarize(StudentChatRoom("joined", "Joined"), (1..200).map { message(it.toString(), it.toLong()) }, 0, "me")
        assertTrue(room.unreadUnknown)
        assertFalse(StudentChatInbox.summarize(room, (1..200).map { message(it.toString(), it.toLong()) }, 100, "me").unreadUnknown)
        assertFalse(StudentChatInbox.summarize(room, (1..200).map { message(it.toString(), it.toLong(), "me") }, 0, "me").hasUnread)
    }
}
