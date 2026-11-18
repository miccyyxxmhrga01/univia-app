package com.example.kayara

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class ChatRoomModelTest {
    private val me = "me"
    private fun at(day: Int, hour: Int, minute: Int): Long = Calendar.getInstance().apply {
        set(2026, Calendar.NOVEMBER, day, hour, minute, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private fun message(id: String, sender: String, time: Long) = ChatMessageModel(id = id, senderId = sender, senderName = sender, text = id, timeMillis = time)

    @Test fun aMessageIsSeenOnlyByOtherMembersWhoReadItAfterItWasSent() {
        val sent = at(14, 16, 21)
        val mine = message("m1", me, sent)
        val readers = listOf(
            ChatReader("ana", readAt = sent + 60_000),
            ChatReader("ben", readAt = sent - 60_000),   // read before it arrived
            ChatReader("cy", readAt = 0),                 // never shared a read
            ChatReader(me, readAt = sent + 120_000))      // my own record never counts
        assertEquals(listOf("ana"), ChatReceipts.seenBy(mine, readers, me).map { it.uid })
        assertEquals("The sender never counts as a reader", emptyList<String>(),
            ChatReceipts.seenBy(message("o1", "ana", sent), readers, me).map { it.uid })
    }

    @Test fun activeMembersUseServerTimeAndExcludeMe() {
        val now = at(17, 8, 0)
        val readers = listOf(
            ChatReader("open", activeAt = now - 20_000),
            ChatReader("missedOneBeat", activeAt = now - 70_000),
            ChatReader("gone", activeAt = now - 5 * 60_000),
            ChatReader("left", activeAt = 0),
            ChatReader(me, activeAt = now))
        assertEquals(setOf("open", "missedOneBeat"), ChatReceipts.active(readers, me, now).map { it.uid }.toSet())
    }

    @Test fun seenLabelsNameUpToTwoPeople() {
        assertEquals("", ChatReceipts.seenLabel(emptyList()))
        assertEquals("Seen by Ana", ChatReceipts.seenLabel(listOf("Ana")))
        assertEquals("Seen by Ana and Ben", ChatReceipts.seenLabel(listOf("Ana", "Ben")))
        assertEquals("Seen by Ana, Ben +3", ChatReceipts.seenLabel(listOf("Ana", "Ben", "Cy", "Di", "Ed")))
        assertEquals("Andrea", ChatReceipts.firstName("  Andrea Lim "))
    }

    @Test fun timelineStartsWithTheWelcomeCardAndGroupsRunsByDay() {
        val now = at(17, 9, 0)
        val messages = listOf(
            message("a1", "ana", at(14, 16, 18)),
            message("a2", "ana", at(14, 16, 20)),        // same run
            message("m1", me, at(14, 16, 21)),
            message("m2", me, at(14, 16, 40)),           // more than five minutes later: a new run
            message("m3", me, at(17, 8, 30)))            // a new day
        val rows = ChatTimeline.rows(messages, me, listOf(ChatReader("ana", readAt = at(14, 16, 45))), now, Locale.US)
        assertEquals(ChatRow.Intro, rows.first())
        assertEquals(listOf("Nov 14", "Today"), rows.filterIsInstance<ChatRow.Day>().map { it.label })
        val byId = rows.filterIsInstance<ChatRow.Message>().associateBy { it.message.id }
        assertTrue(byId.getValue("a1").first && !byId.getValue("a1").last)
        assertTrue(!byId.getValue("a2").first && byId.getValue("a2").last)
        assertTrue(byId.getValue("m2").first && byId.getValue("m2").last)
        assertEquals("Ana read both of my Nov 14 messages", listOf("ana"), byId.getValue("m2").seen.map { it.uid })
        assertTrue("Ana hasn't read today's message", byId.getValue("m3").seen.isEmpty())
        assertEquals("Only my newest message carries \"Seen by\"", listOf("m3"),
            rows.filterIsInstance<ChatRow.Message>().filter { it.showSeen }.map { it.message.id })
        assertTrue("Other people's messages carry no receipts", byId.getValue("a1").seen.isEmpty())
    }

    @Test fun dayLabelsSayTodayYesterdayOrTheDate() {
        val now = at(17, 9, 0)
        assertEquals("Today", ChatTimeline.dayLabel(at(17, 0, 5), now, Locale.US))
        assertEquals("Yesterday", ChatTimeline.dayLabel(at(16, 23, 59), now, Locale.US))
        assertEquals("Nov 14", ChatTimeline.dayLabel(at(14, 12, 0), now, Locale.US))
        val lastYear = Calendar.getInstance().apply { timeInMillis = at(14, 12, 0); add(Calendar.YEAR, -1) }.timeInMillis
        assertEquals("Nov 14, 2025", ChatTimeline.dayLabel(lastYear, now, Locale.US))
    }

    @Test fun photoMessagesReadSensiblyWithoutTheNewApp() {
        assertEquals("Sent a photo", ChatPhotos.fallbackText(1))
        assertEquals("Sent 3 photos", ChatPhotos.fallbackText(3))
        val stored = listOf("storage://univia-documents/chat_photo/room/uid/00000000-0000-0000-0000-000000000000.jpg",
            "https://res.cloudinary.com/a.jpg", "http://plain.example/a.jpg", "javascript:alert(1)", 42)
        assertEquals("Only private storage and https links are shown", stored.take(2), ChatPhotos.refs(stored))
        assertEquals(ChatPhotos.MAX, ChatPhotos.refs(List(10) { "https://res.cloudinary.com/$it.jpg" }).size)
        assertTrue(ChatPhotos.refs("not a list").isEmpty())
    }

    @Test fun storedRolesReadAsTitles() {
        assertEquals("President", ChatStyle.roleLabel("ADMIN"))
        assertEquals("VP Internal", ChatStyle.roleLabel(" VP Internal "))
        assertEquals("", ChatStyle.roleLabel(""))
        assertEquals("AL", ChatStyle.initials("Andrea Lim"))
    }
}
