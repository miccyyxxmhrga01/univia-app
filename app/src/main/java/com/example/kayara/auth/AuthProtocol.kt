package com.example.kayara.auth

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.Locale

class SupabaseAuthException @JvmOverloads constructor(val errorCode: String, message: String, val status: Int = 0, val retryAfterSeconds: Int = 0) : Exception(message)
class SupabaseAccountExistsException : Exception("This email already has an account.")

interface AuthStore { fun read(): JSONObject?; fun write(value: JSONObject) }
interface AuthTransport { fun request(method: String, path: String, body: JSONObject? = null, token: String? = null): JSONObject }

data class SupabaseUser(val uid: String, val authId: String, val email: String, val isEmailVerified: Boolean,
                        val displayName: String?, val registrationDraft: JSONObject?) {
    companion object {
        fun parse(value: JSONObject): SupabaseUser {
            val id = value.getString("id")
            require(id.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"))) { "Invalid authentication identity." }
            // Only server-owned app_metadata may connect an imported account to legacy records.
            val mapping = value.optJSONObject("app_metadata")
            val legacy = if (mapping?.has("univia_uid") == true) {
                val selected = mapping.get("univia_uid")
                require(selected is String && selected.matches(Regex("^[A-Za-z0-9_-]{1,128}$"))) { "Invalid migrated identity." }
                selected
            } else ""
            val metadata = value.optJSONObject("user_metadata")
            val address = AuthProtocol.normalize(value.getString("email"))
            require(address.contains('@') && address.none(Char::isWhitespace)) { "Invalid authentication email." }
            val confirmed = (value.opt("email_confirmed_at") as? String)?.let {
                runCatching { Instant.parse(it) }.isSuccess
            } == true
            return SupabaseUser(legacy.ifEmpty { id }, id, address, confirmed,
                metadata?.optString("full_name")?.takeIf { it.isNotBlank() },
                metadata?.optJSONObject("univia_registration")?.let { JSONObject(it.toString()) })
        }
    }
}

data class SupabaseAuthResult(val user: SupabaseUser)
enum class AuthCallbackDestination { REGISTRATION, PASSWORD_RECOVERY }

/** Supabase GoTrue protocol. Network calls run outside the state lock; logout cannot be undone by a late refresh. */
class AuthProtocol(private val transport: AuthTransport, private val store: AuthStore,
                   private val now: () -> Long = { System.currentTimeMillis() },
                   private val random: () -> String = ::randomSecret) {
    private val lock = Any()
    private val refreshLock = Any()
    private var revision = 0L
    private var state = try { store.read() ?: JSONObject() } catch (_: Exception) { JSONObject() }

    init {
        try {
            for (name in listOf("session", "recovery")) state.optJSONObject(name)?.let { stored ->
                require(SupabaseUser.parse(stored.getJSONObject("user")).isEmailVerified)
                require(stored.getString("access_token").isNotBlank() && stored.getString("refresh_token").isNotBlank())
                require(stored.getLong("expires_at") > 0)
            }
        } catch (_: Exception) {
            state = JSONObject()
            try { store.write(state) } catch (_: Exception) { /* A broken saved session cannot authenticate the app. */ }
        }
    }

    val currentUser: SupabaseUser? get() = synchronized(lock) { state.optJSONObject("session")?.optJSONObject("user")?.let(SupabaseUser::parse) }
    val verificationEmail: String? get() = currentUser?.email ?: synchronized(lock) {
        state.optJSONObject("pending")?.takeIf { it.optString("kind") == "signup" }?.optString("email")
    }
    val recoveryUser: SupabaseUser? get() = synchronized(lock) { state.optJSONObject("recovery")?.optJSONObject("user")?.let(SupabaseUser::parse) }
    val verificationCodeSent: Boolean get() = synchronized(lock) {
        state.optJSONObject("pending")?.takeIf { it.optString("kind") == "signup" }?.optLong("sent_at", 0L)?.let { it > 0 } == true
    }
    val verificationRetryAfterSeconds: Int get() = synchronized(lock) {
        val sent = state.optJSONObject("pending")?.takeIf { it.optString("kind") == "signup" }?.optLong("sent_at", 0L) ?: 0L
        val until = maxOf(if (sent > 0) sent + 60_000 else 0L, state.optJSONObject("pending")?.optLong("retry_until", 0L) ?: 0L)
        ((until - now()).coerceIn(0L, 86_400_000L) + 999L).div(1000L).toInt()
    }

    fun signUp(email: String, password: String, draft: JSONObject): SupabaseAuthResult {
        val address = normalize(email)
        val flow = newFlow("signup", address).put("draft", JSONObject(draft.toString()))
        val version = putFlow(flow, clearSession = true)
        val request = JSONObject().put("email", address).put("password", password)
            .put("data", JSONObject().put("univia_registration", draft))
        val response = transport.request("POST", "/signup", request)
        val value = response.optJSONObject("user") ?: response
        val identities = value.optJSONArray("identities")
        if (identities != null && identities.length() == 0) throw SupabaseAccountExistsException()
        val user = SupabaseUser.parse(value)
        if (response.has("access_token")) {
            // Registration must require real email confirmation; never silently accept auto-confirm configuration.
            throw SupabaseAuthException("confirmation_disabled", "Email verification must be enabled for registration.")
        }
        synchronized(lock) {
            unchanged(version)
            state.getJSONObject("pending").put("sent_at", now())
            save()
        }
        return SupabaseAuthResult(user)
    }

    fun signIn(email: String, password: String): SupabaseAuthResult {
        val version = synchronized(lock) { revision }
        val address = normalize(email)
        val response = try {
            transport.request("POST", "/token?grant_type=password", JSONObject().put("email", address).put("password", password))
        } catch (error: SupabaseAuthException) {
            if (error.errorCode == "email_not_confirmed") {
                synchronized(lock) {
                    unchanged(version)
                    if (state.optJSONObject("pending")?.optString("email") != address) {
                        state.put("pending", newFlow("signup", address)); revision++; save()
                    }
                }
            }
            throw error
        }
        val session = session(response)
        val user = SupabaseUser.parse(session.getJSONObject("user"))
        if (!user.isEmailVerified) throw SupabaseAuthException("email_not_confirmed", "Verify your email before signing in.")
        synchronized(lock) { unchanged(version); state.put("session", session); revision++; save() }
        return SupabaseAuthResult(user)
    }

    fun accessToken(forceRefresh: Boolean = false): String = synchronized(refreshLock) {
        val (previous, version) = synchronized(lock) {
            val value = state.optJSONObject("session") ?: throw SupabaseAuthException("session_missing", "Please sign in again.")
            JSONObject(value.toString()) to revision
        }
        if (!forceRefresh && previous.getLong("expires_at") > now() + 60_000) return@synchronized previous.getString("access_token")
        val next = try {
            session(transport.request("POST", "/token?grant_type=refresh_token",
                JSONObject().put("refresh_token", previous.getString("refresh_token"))))
        } catch (error: SupabaseAuthException) {
            if (error.status in listOf(400, 401, 403)) synchronized(lock) {
                if (version == revision) { state.remove("session"); revision++; save() }
            }
            throw error
        }
        if (SupabaseUser.parse(next.getJSONObject("user")).authId != SupabaseUser.parse(previous.getJSONObject("user")).authId) {
            throw SupabaseAuthException("identity_changed", "Your sign-in session changed.")
        }
        synchronized(lock) { unchanged(version); state.put("session", next); save() }
        next.getString("access_token")
    }

    fun reloadUser(): SupabaseUser {
        val version = synchronized(lock) { revision }
        val value = transport.request("GET", "/user", token = accessToken())
        val user = SupabaseUser.parse(value)
        synchronized(lock) {
            unchanged(version)
            val old = state.getJSONObject("session")
            if (SupabaseUser.parse(old.getJSONObject("user")).authId != user.authId) throw SupabaseAuthException("identity_changed", "Your account changed.")
            old.put("user", value); save()
        }
        return user
    }

    fun resendVerification() {
        if (currentUser?.isEmailVerified == true) return
        val flow = pending("signup")
        if (verificationRetryAfterSeconds > 0) return // Signup already sent the first email.
        // Resend the signup OTP through Supabase's existing account; no new user or magic-link flow.
        try {
            transport.request("POST", "/resend", JSONObject().put("type", "signup").put("email", flow.getString("email")))
        } catch (error: SupabaseAuthException) {
            if (error.status == 429 || error.errorCode.contains("rate_limit")) synchronized(lock) {
                if (state.optJSONObject("pending")?.optString("state") == flow.getString("state")) {
                    state.getJSONObject("pending").put("retry_until", now() + error.retryAfterSeconds.coerceIn(60, 86_400) * 1000L); save()
                }
            }
            throw error
        }
        synchronized(lock) {
            if (state.optJSONObject("pending")?.optString("state") == flow.getString("state")) {
                state.getJSONObject("pending").put("sent_at", now()); save()
            }
        }
    }

    fun verifyEmailCode(code: String): SupabaseUser {
        if (!code.matches(Regex("^[0-9]{6}$"))) {
            throw SupabaseAuthException("otp_code_format", "Enter the verification code from your email.")
        }
        val (flow, version) = synchronized(lock) { pending("signup") to revision }
        val response = transport.request("POST", "/verify", JSONObject()
            .put("email", flow.getString("email")).put("token", code).put("type", "email"))
        val next = session(response)
        val issued = SupabaseUser.parse(next.getJSONObject("user"))
        if (!issued.isEmailVerified || issued.email != flow.getString("email")) {
            throw SupabaseAuthException("identity_changed", "The verification code does not match this account.")
        }
        val value = transport.request("GET", "/user", token = next.getString("access_token"))
        val user = SupabaseUser.parse(value)
        if (!user.isEmailVerified || user.email != flow.getString("email") || user.authId != issued.authId) {
            throw SupabaseAuthException("identity_changed", "The verification code does not match this account.")
        }
        next.put("user", value)
        synchronized(lock) {
            unchanged(version)
            if (state.optJSONObject("pending")?.optString("state") != flow.getString("state")) {
                throw SupabaseAuthException("session_changed", "A different verification request was started.")
            }
            state.put("registration_draft", flow.optJSONObject("draft") ?: user.registrationDraft ?: JSONObject())
            state.put("registration_draft_email", user.email)
            state.put("session", next)
            state.remove("pending"); revision++; save()
        }
        return user
    }

    fun requestRecovery(email: String) {
        val flow = newFlow("recovery", normalize(email))
        synchronized(lock) {
            val previous = state.optJSONObject("pending")
            if (previous?.optString("email") == flow.getString("email") && previous.has("draft")) {
                state.put("registration_draft", previous.getJSONObject("draft"))
                state.put("registration_draft_email", flow.getString("email"))
            }
        }
        putFlow(flow)
        transport.request("POST", "/recover?redirect_to=${encoded(redirect(flow))}",
            JSONObject().put("email", flow.getString("email"))
                .put("code_challenge", challenge(flow.getString("verifier"))).put("code_challenge_method", "s256"))
    }

    fun handleCallback(url: String): AuthCallbackDestination {
        val uri = URI(url)
        if (uri.scheme != "univia" || uri.host != "auth" || uri.path != "/callback" || uri.fragment != null) {
            throw SupabaseAuthException("invalid_link", "This sign-in link cannot be opened here.")
        }
        val query = (uri.rawQuery ?: "").split('&').filter { it.contains('=') }.associate {
            decode(it.substringBefore('=')) to decode(it.substringAfter('='))
        }
        val flow = pending()
        if (query["state"] != flow.getString("state") || query["code"].isNullOrBlank()) {
            throw SupabaseAuthException("invalid_link", "This link is expired or belongs to another sign-in request.")
        }
        val version = synchronized(lock) { revision }
        val response = transport.request("POST", "/token?grant_type=pkce",
            JSONObject().put("auth_code", query.getValue("code")).put("code_verifier", flow.getString("verifier")))
        val next = session(response)
        val value = transport.request("GET", "/user", token = next.getString("access_token"))
        val user = SupabaseUser.parse(value)
        if (!user.isEmailVerified || (flow.getString("kind") != "google" && normalize(user.email) != flow.getString("email"))) {
            throw SupabaseAuthException("identity_changed", "The email link does not match this account.")
        }
        next.put("user", value)
        val recovery = flow.getString("kind") == "recovery"
        synchronized(lock) {
            unchanged(version)
            if (state.optJSONObject("pending")?.optString("state") != flow.getString("state")) {
                throw SupabaseAuthException("invalid_link", "A newer email link was requested.")
            }
            if (!recovery) {
                // Keep a pending draft until its authenticated profile is saved.
                state.put("registration_draft", flow.optJSONObject("draft") ?: JSONObject())
                state.put("registration_draft_email", normalize(user.email))
            }
            state.put(if (recovery) "recovery" else "session", next)
            state.remove("pending"); revision++; save()
        }
        return if (recovery) AuthCallbackDestination.PASSWORD_RECOVERY else AuthCallbackDestination.REGISTRATION
    }

    /** Google tokens remain in memory and are trusted only after Supabase verifies the token and nonce. */
    fun signInWithGoogleIdToken(idToken: String, nonce: String): SupabaseAuthResult {
        require(idToken.isNotBlank() && nonce.isNotBlank()) { "Missing Google sign-in response." }
        val version = synchronized(lock) { revision }
        val next = session(transport.request("POST", "/token?grant_type=id_token",
            JSONObject().put("provider", "google").put("id_token", idToken).put("nonce", nonce)))
        val value = transport.request("GET", "/user", token = next.getString("access_token"))
        val user = SupabaseUser.parse(value)
        if (!user.isEmailVerified || user.authId != SupabaseUser.parse(next.getJSONObject("user")).authId) {
            throw SupabaseAuthException("identity_changed", "Google sign-in could not verify this account.")
        }
        next.put("user", value)
        synchronized(lock) {
            unchanged(version)
            if (normalize(user.email) != state.optString("registration_draft_email")) {
                state.remove("registration_draft"); state.remove("registration_draft_email")
            }
            state.put("session", next)
            state.remove("pending"); state.remove("recovery")
            revision++; save()
        }
        return SupabaseAuthResult(user)
    }

    /** System browser OAuth with a per-request verifier. Callback URLs never carry accepted tokens. */
    fun beginGoogle(baseUrl: String): String {
        val flow = newFlow("google", "")
        putFlow(flow, clearSession = true)
        return baseUrl + "/auth/v1/authorize?provider=google&redirect_to=" + encoded(redirect(flow)) +
            "&code_challenge=" + encoded(challenge(flow.getString("verifier"))) + "&code_challenge_method=s256"
    }

    fun abandonVerification() = synchronized(lock) {
        state.remove("pending"); revision++; save()
    }

    fun updateRecoveredPassword(password: String): String {
        val (previous, version) = synchronized(lock) {
            val value = state.optJSONObject("recovery") ?: throw SupabaseAuthException("session_missing", "Request a new password reset link.")
            JSONObject(value.toString()) to revision
        }
        if (previous.getLong("expires_at") <= now()) throw SupabaseAuthException("session_expired", "Request a new password reset link.")
        val user = SupabaseUser.parse(previous.getJSONObject("user"))
        transport.request("PUT", "/user", JSONObject().put("password", password), previous.getString("access_token"))
        synchronized(lock) {
            unchanged(version); state.remove("recovery")
            if (currentUser?.authId == user.authId) state.remove("session")
            revision++; save()
        }
        try { transport.request("POST", "/logout?scope=global", JSONObject(), previous.getString("access_token")) } catch (_: Exception) { /* Local credentials are already removed. */ }
        return user.email
    }

    fun registrationDraft(): JSONObject? = currentUser?.registrationDraft ?: synchronized(lock) {
        state.optJSONObject("registration_draft")?.takeIf {
            currentUser?.email?.let(::normalize) == state.optString("registration_draft_email")
        }?.let { JSONObject(it.toString()) }
    }
    fun clearRegistrationDraft() = synchronized(lock) { state.remove("registration_draft"); state.remove("registration_draft_email"); save() }
    fun signOut(): String? = synchronized(lock) {
        val token = state.optJSONObject("session")?.optString("access_token")
        state.remove("session"); state.remove("recovery")
        revision++; save(); token
    }

    private fun session(value: JSONObject): JSONObject {
        SupabaseUser.parse(value.getJSONObject("user"))
        require(value.getString("access_token").isNotBlank() && value.getString("refresh_token").isNotBlank()) { "Missing authentication session." }
        return JSONObject().put("access_token", value.getString("access_token"))
            .put("refresh_token", value.getString("refresh_token"))
            .put("expires_at", now() + value.optLong("expires_in", 3600L).coerceIn(1, 86_400) * 1000L)
            .put("user", value.getJSONObject("user"))
    }
    private fun putFlow(flow: JSONObject, clearSession: Boolean = false): Long = synchronized(lock) {
        if (clearSession) state.remove("session")
        state.put("pending", flow); revision++; save(); revision
    }
    private fun pending(kind: String? = null): JSONObject = synchronized(lock) {
        val flow = state.optJSONObject("pending") ?: throw SupabaseAuthException("session_missing", "Start registration or request a new email link.")
        if ((kind != null && flow.optString("kind") != kind) ||
            (flow.optString("kind") != "signup" && now() - flow.getLong("created_at") > 86_400_000)) {
            throw SupabaseAuthException("invalid_link", "Request a new email link on this phone.")
        }
        JSONObject(flow.toString())
    }
    private fun newFlow(kind: String, email: String) = JSONObject().put("kind", kind).put("email", email)
        .put("state", random()).put("verifier", random()).put("created_at", now())
    private fun unchanged(expected: Long) { if (revision != expected) throw SupabaseAuthException("session_changed", "Your sign-in session changed. Try again.") }
    private fun save() = store.write(JSONObject(state.toString()))

    companion object {
        fun normalize(value: String) = value.trim().lowercase(Locale.ROOT)
        fun challenge(verifier: String): String = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        private fun randomSecret(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }
            .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        private fun encoded(value: String) = URLEncoder.encode(value, "UTF-8")
        private fun decode(value: String) = URLDecoder.decode(value, "UTF-8")
        private fun redirect(flow: JSONObject) = "univia://auth/callback?state=${flow.getString("state")}"
    }
}
