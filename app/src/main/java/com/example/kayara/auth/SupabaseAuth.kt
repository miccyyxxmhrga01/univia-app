package com.example.kayara.auth

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.kayara.BuildConfig
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class SupabaseAuth private constructor(context: Context) {
    private val io = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(SupabaseAuth) -> Unit>()
    private val signOutListeners = CopyOnWriteArrayList<(String) -> Unit>()
    private val transport = SupabaseAuthHttp()
    private val protocol = AuthProtocol(transport, KeystoreAuthStore(context.applicationContext))
    val currentUser get() = protocol.currentUser
    val verificationEmail get() = protocol.verificationEmail
    val verificationCodeSent get() = protocol.verificationCodeSent
    val verificationRetryAfterSeconds get() = protocol.verificationRetryAfterSeconds
    val recoveryUser get() = protocol.recoveryUser

    fun addAuthStateListener(listener: (SupabaseAuth) -> Unit) { listeners += listener; main.post { listener(this) } }
    fun removeAuthStateListener(listener: (SupabaseAuth) -> Unit) { listeners -= listener }
    private fun changed() { main.post { listeners.forEach { it(this) } } }
    private fun <T> async(work: () -> T): Task<T> = Tasks.call(io) { try { work() } finally { changed() } }

    fun createUserWithEmailAndPassword(email: String, password: String, profile: Map<String, Any?>): Task<SupabaseAuthResult> =
        async { protocol.signUp(email, password, JSONObject(profile)) }
    fun signInWithEmailAndPassword(email: String, password: String): Task<SupabaseAuthResult> = async { protocol.signIn(email, password) }
    fun signInWithGoogleIdToken(idToken: String, nonce: String): Task<SupabaseAuthResult> =
        async { protocol.signInWithGoogleIdToken(idToken, nonce) }
    fun reloadUser(): Task<SupabaseUser> = async { protocol.reloadUser() }
    fun resendVerification(): Task<Unit> = async { protocol.resendVerification() }
    fun verifyEmailCode(code: String): Task<SupabaseUser> = async { protocol.verifyEmailCode(code) }
    fun sendPasswordResetEmail(email: String): Task<Unit> = async { protocol.requestRecovery(email) }
    fun handleCallback(url: String): Task<AuthCallbackDestination> = async { protocol.handleCallback(url) }
    fun updateRecoveredPassword(password: String): Task<String> = async { protocol.updateRecoveredPassword(password) }
    fun registrationDraft() = protocol.registrationDraft()
    fun clearRegistrationDraft() = protocol.clearRegistrationDraft()
    fun beginGoogle() = protocol.beginGoogle(BuildConfig.SUPABASE_URL)
    fun abandonVerification() = protocol.abandonVerification()

    /** Blocking only on the database's IO executor, including serialized refresh-token rotation. */
    fun accessToken(): String = try { protocol.accessToken() } finally { changed() }

    /** Called with the account id after an explicit sign-out, e.g. to delete that account's saved session. */
    fun addSignOutListener(listener: (String) -> Unit) { signOutListeners += listener }

    fun signOut() {
        val uid = currentUser?.uid
        val token = protocol.signOut()
        if (!uid.isNullOrBlank()) signOutListeners.forEach { it(uid) }
        changed()
        if (!token.isNullOrBlank()) io.execute {
            try { transport.request("POST", "/logout?scope=local", JSONObject(), token) } catch (_: Exception) { /* Local logout always succeeds. */ }
        }
    }

    companion object {
        @Volatile private var instance: SupabaseAuth? = null
        fun initialize(context: Context) { if (instance == null) synchronized(this) { if (instance == null) instance = SupabaseAuth(context) } }
        fun getInstance(): SupabaseAuth = checkNotNull(instance) { "Supabase authentication has not been initialized." }
    }
}

private class SupabaseAuthHttp : AuthTransport {
    override fun request(method: String, path: String, body: JSONObject?, token: String?): JSONObject {
        val connection = URL(BuildConfig.SUPABASE_URL + "/auth/v1" + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                connection.doOutput = true
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val text = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val result = if (text.isBlank()) JSONObject() else try { JSONObject(text) }
                catch (_: Exception) { throw SupabaseAuthException("unavailable", "Authentication is temporarily unavailable.", status) }
            if (status !in 200..299) {
                val code = result.optString("error_code").ifBlank { result.optString("code") }
                    .ifBlank { result.optString("error", "unknown") }
                if (code == "user_already_exists" || code == "email_exists") throw SupabaseAccountExistsException()
                throw SupabaseAuthException(code, result.optString("msg").ifBlank {
                    result.optString("message").ifBlank { result.optString("error_description", "Authentication could not complete.") }
                }, status, connection.getHeaderField("Retry-After")?.toIntOrNull()?.coerceIn(0, 86_400) ?: 0)
            }
            return result
        } catch (error: SocketTimeoutException) {
            throw SupabaseAuthException("network_error", "The authentication request timed out.")
        } catch (error: IOException) {
            throw SupabaseAuthException("network_error", "Cannot connect to authentication. Check your connection.")
        } finally { connection.disconnect() }
    }
}
