package com.example.kayara

import org.json.JSONArray
import org.json.JSONObject

/**
 * One open screen: which activity, the extras it was opened with and its last saved instance state.
 * [extras] and [state] are opaque encoded Bundles; this model never interprets them.
 */
internal data class SessionScreen(
    val token: String,
    val className: String,
    val extras: String = "",
    val state: String = "",
    val stateAt: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().put("token", token).put("cls", className)
        .put("extras", extras).put("state", state).put("stateAt", stateAt)

    companion object {
        fun fromJson(json: JSONObject?): SessionScreen? {
            if (json == null) return null
            val token = json.optString("token"); val cls = json.optString("cls")
            if (token.isBlank() || cls.isBlank()) return null
            return SessionScreen(token, cls, json.optString("extras"), json.optString("state"), json.optLong("stateAt"))
        }
    }
}

/**
 * Where one account was in the app: its home workspace (with tab and page state) and up to [MAX_STACK]
 * screens opened on top of it (forms, conversations, documents). Pure and immutable so the rules can be
 * unit-tested; [SessionRestore] persists it encrypted per account and replays it on a cold start.
 *
 * Rules:
 * - A home resuming means it is visible, so nothing above it is still open: the stack is cleared.
 * - A screen resuming moves to the top; screens above it have already closed.
 * - A screen the user closes (Back, Submit, Cancel) is forgotten, so it never comes back unasked.
 * - Saved state is replaced only by a newer save of the same screen instance.
 */
internal data class SessionSnapshot(
    val uid: String,
    val build: String,
    val updatedAt: Long = 0L,
    val home: SessionScreen? = null,
    val stack: List<SessionScreen> = emptyList(),
    /** Cold restores started but not yet confirmed healthy; stops a crash loop from re-opening a bad screen. */
    val attempts: Int = 0
) {
    companion object {
        const val VERSION = 1
        const val MAX_STACK = 3
        const val MAX_AGE_MILLIS = 14L * 24 * 60 * 60 * 1000
        const val MAX_ATTEMPTS = 2

        fun empty(uid: String, build: String) = SessionSnapshot(uid, build)

        fun fromJson(json: JSONObject?): SessionSnapshot? {
            if (json == null || json.optInt("v") != VERSION) return null
            val uid = json.optString("uid"); if (uid.isBlank()) return null
            val stack = json.optJSONArray("stack")?.let { array ->
                (0 until array.length()).mapNotNull { SessionScreen.fromJson(array.optJSONObject(it)) }
            }.orEmpty()
            return SessionSnapshot(uid, json.optString("build"), json.optLong("updatedAt"),
                SessionScreen.fromJson(json.optJSONObject("home")), stack.takeLast(MAX_STACK), json.optInt("attempts"))
        }
    }

    fun toJson(): JSONObject = JSONObject().put("v", VERSION).put("uid", uid).put("build", build)
        .put("updatedAt", updatedAt).put("attempts", attempts)
        .put("home", home?.toJson() ?: JSONObject.NULL)
        .put("stack", JSONArray().apply { stack.forEach { put(it.toJson()) } })

    val isEmpty get() = home == null && stack.isEmpty()

    fun resumed(screen: SessionScreen, isHome: Boolean, now: Long): SessionSnapshot {
        if (isHome) {
            val kept = home?.takeIf { it.token == screen.token }
            return copy(home = screen.copy(state = kept?.state.orEmpty(), stateAt = kept?.stateAt ?: 0L),
                stack = emptyList(), updatedAt = now)
        }
        val index = stack.indexOfFirst { it.token == screen.token }
        val next = if (index >= 0) {
            val kept = stack[index]
            stack.take(index) + screen.copy(state = kept.state, stateAt = kept.stateAt)
        } else stack + screen
        return copy(stack = next.takeLast(MAX_STACK), updatedAt = now)
    }

    fun saved(token: String, state: String, now: Long): SessionSnapshot {
        val homeMatch = home?.takeIf { it.token == token }
        if (homeMatch != null) return copy(home = homeMatch.copy(state = state, stateAt = now), updatedAt = now)
        if (stack.none { it.token == token }) return this
        return copy(stack = stack.map { if (it.token == token) it.copy(state = state, stateAt = now) else it }, updatedAt = now)
    }

    fun closed(token: String, now: Long): SessionSnapshot {
        val clearHome = home?.token == token
        if (!clearHome && stack.none { it.token == token }) return this
        return copy(home = if (clearHome) null else home, stack = stack.filterNot { it.token == token }, updatedAt = now)
    }

    /**
     * Screens to reopen, bottom first, or empty when this snapshot must not be replayed: another account,
     * another app build or OS build (saved state is only readable by the build that wrote it), too old,
     * or recent restores that never became healthy.
     */
    fun restorable(currentUid: String, currentBuild: String, now: Long): List<SessionScreen> {
        if (uid != currentUid || build != currentBuild || isEmpty) return emptyList()
        if (now - updatedAt !in 0 until MAX_AGE_MILLIS || attempts >= MAX_ATTEMPTS) return emptyList()
        return listOfNotNull(home) + stack
    }

    fun attempting(now: Long) = copy(attempts = attempts + 1, updatedAt = now)
    fun healthy() = if (attempts == 0) this else copy(attempts = 0)
}
