package com.example.kayara

import android.content.Context

/** Device-local and account-scoped, like a browser reading list. */
class StudentExploreBookmarks(context: Context, uid: String) {
    private val preferences = context.getSharedPreferences("univia.explore.saved", Context.MODE_PRIVATE)
    private val accountKey = "saved.$uid"
    fun keys(): Set<String> = preferences.getStringSet(accountKey, emptySet())?.toSet().orEmpty()
    fun toggle(key: String): Boolean {
        val saved = keys().toMutableSet()
        val added = if (key in saved) { saved.remove(key); false } else { saved.add(key); true }
        preferences.edit().putStringSet(accountKey, saved).apply()
        return added
    }
}
