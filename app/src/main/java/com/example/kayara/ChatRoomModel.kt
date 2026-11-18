package com.example.kayara

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * One member's record in chats/{room}/readers/{uid} (migration 20261117090000): when they last read the
 * conversation and when they last had it open. Server times in milliseconds; 0 means none.
 */
data class ChatReader(val uid: String, val readAt: Long = 0L, val activeAt: Long = 0L)

/** Someone who belongs to the conversation. [role] is the label shown ("President", an officer position or "Member"). */
data class ChatMember(val uid: String, val name: String, val role: String = "", val staff: Boolean = false)

/** Read receipts and active members, computed from reader records. */
object ChatReceipts {
    /** The open conversation writes a heartbeat every 30 seconds; one missed beat still counts as active. */
    const val ACTIVE_WINDOW_MS = 75_000L

    /** Other members whose last read is at or after [message] was sent, most recent first. */
    fun seenBy(message: ChatMessageModel, readers: Collection<ChatReader>, me: String): List<ChatReader> =
        readers.filter { it.uid != me && it.uid != message.senderId && it.readAt > 0 && it.readAt >= message.timeMillis }
            .sortedByDescending { it.readAt }

    /** Other members with the conversation open, judged against server time so phone clocks don't matter. */
    fun active(readers: Collection<ChatReader>, me: String, serverNow: Long): List<ChatReader> =
        readers.filter { it.uid != me && it.activeAt > 0 && serverNow - it.activeAt in -ACTIVE_WINDOW_MS..ACTIVE_WINDOW_MS }

    /** "Seen by Ana", "Seen by Ana and Ben", "Seen by Ana, Ben +3". */
    fun seenLabel(names: List<String>): String = when (names.size) {
        0 -> ""
        1 -> "Seen by ${names[0]}"
        2 -> "Seen by ${names[0]} and ${names[1]}"
        else -> "Seen by ${names[0]}, ${names[1]} +${names.size - 2}"
    }

    fun firstName(name: String): String = name.trim().split(Regex("\\s+")).firstOrNull().orEmpty().ifBlank { name.trim() }
}

/** A row of the conversation list: the welcome card, a day divider or a message. */
sealed class ChatRow {
    object Intro : ChatRow()
    data class Day(val label: String) : ChatRow()
    /**
     * [first] and [last] mark the ends of a run of messages from one sender (name on the first, avatar on the
     * last). [seen] is who has read one of my messages; [showSeen] puts "Seen by …" under my newest message.
     */
    data class Message(val message: ChatMessageModel, val mine: Boolean, val first: Boolean, val last: Boolean,
                       val seen: List<ChatReader> = emptyList(), val showSeen: Boolean = false) : ChatRow()
}

object ChatTimeline {
    /** Messages from one sender less than five minutes apart, on the same day, read as one group. */
    const val GROUP_GAP_MS = 5 * 60_000L

    fun rows(messages: List<ChatMessageModel>, me: String, readers: Collection<ChatReader>,
             now: Long = System.currentTimeMillis(), locale: Locale = Locale.getDefault()): List<ChatRow> {
        val rows = mutableListOf<ChatRow>(ChatRow.Intro)
        val newestMine = messages.indexOfLast { it.senderId == me }
        var day = Long.MIN_VALUE
        messages.forEachIndexed { index, message ->
            val key = dayKey(message.timeMillis)
            if (key != day) { rows += ChatRow.Day(dayLabel(message.timeMillis, now, locale)); day = key }
            val mine = message.senderId == me
            rows += ChatRow.Message(message, mine,
                first = messages.getOrNull(index - 1)?.let { !sameGroup(it, message) } ?: true,
                last = messages.getOrNull(index + 1)?.let { !sameGroup(message, it) } ?: true,
                seen = if (mine) ChatReceipts.seenBy(message, readers, me) else emptyList(),
                showSeen = mine && index == newestMine)
        }
        return rows
    }

    fun sameGroup(earlier: ChatMessageModel, later: ChatMessageModel) = earlier.senderId == later.senderId &&
        later.timeMillis - earlier.timeMillis in 0..GROUP_GAP_MS && dayKey(earlier.timeMillis) == dayKey(later.timeMillis)

    /** "Today", "Yesterday", "Nov 14", or "Nov 14, 2025" for another year. */
    fun dayLabel(time: Long, now: Long = System.currentTimeMillis(), locale: Locale = Locale.getDefault()): String {
        val today = dayKey(now)
        val key = dayKey(time)
        val yesterday = dayKey(Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis)
        val sameYear = Calendar.getInstance().apply { timeInMillis = time }.get(Calendar.YEAR) ==
            Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)
        return when (key) {
            today -> "Today"
            yesterday -> "Yesterday"
            else -> SimpleDateFormat(if (sameYear) "MMM d" else "MMM d, yyyy", locale).format(Date(time))
        }
    }

    fun time(time: Long, locale: Locale = Locale.getDefault()): String = SimpleDateFormat("h:mm a", locale).format(Date(time))

    private fun dayKey(time: Long): Long = Calendar.getInstance().apply { timeInMillis = time }.let {
        it.get(Calendar.YEAR) * 1000L + it.get(Calendar.DAY_OF_YEAR)
    }
}
