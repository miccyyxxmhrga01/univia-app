package com.example.kayara

import android.content.Context

/** Device-local reading preferences, scoped by account. Never used to authorize chat access. */
object StudentChatReadStore {
    private fun preferences(context: Context) = context.getSharedPreferences("student_chat_reads", Context.MODE_PRIVATE)
    private fun key(uid: String, room: String) = "$uid/$room"
    fun readAt(context: Context, uid: String, room: String): Long = preferences(context).getLong(key(uid, room), 0)
    fun markSeen(context: Context, uid: String, room: String, timeMillis: Long) {
        if (uid.isBlank() || room.isBlank() || timeMillis <= 0) return
        val prefs = preferences(context)
        val key = key(uid, room)
        if (timeMillis > prefs.getLong(key, 0)) prefs.edit().putLong(key, timeMillis).apply()
    }
}
