package com.example.kayara

import com.example.kayara.data.EmailCodeReply
import com.google.android.gms.tasks.Task
import com.example.kayara.auth.SupabaseAuth
import com.google.android.gms.tasks.Tasks

data class VerificationIdentity(val uid: String, val email: String?)
class EmailVerificationRateLimited(cause: Throwable? = null) : Exception("Too many verification requests.", cause)

interface EmailVerificationGateway {
    val identity: VerificationIdentity?
    fun refreshVerified(): Task<Boolean>
    fun codeStatus(): Task<EmailCodeReply>
    fun sendCode(): Task<EmailCodeReply>
    fun verifyCode(code: String): Task<EmailCodeReply>
    fun sendLink(): Task<Unit>
}

/** Supabase confirms email ownership before issuing the app's authenticated session. */
class SupabaseEmailVerificationGateway : EmailVerificationGateway {
    private val auth = SupabaseAuth.getInstance()
    override val identity: VerificationIdentity?
        get() = auth.verificationEmail?.let { VerificationIdentity(it.lowercase(), it) }

    override fun refreshVerified(): Task<Boolean> {
        if (auth.currentUser == null) return Tasks.forResult(false)
        return auth.reloadUser().continueWith { task ->
            if (!task.isSuccessful) throw task.exception ?: IllegalStateException("Unable to refresh sign-in.")
            task.result.isEmailVerified
        }
    }

    override fun codeStatus(): Task<EmailCodeReply> = Tasks.forResult(EmailCodeReply(
        auth.currentUser?.isEmailVerified == true, true, auth.verificationCodeSent, auth.verificationRetryAfterSeconds))
    override fun sendCode(): Task<EmailCodeReply> = auth.resendVerification().continueWith { task ->
        if (!task.isSuccessful) throw task.exception ?: IllegalStateException("Unable to send verification code.")
        EmailCodeReply(auth.currentUser?.isEmailVerified == true, true, auth.verificationCodeSent, auth.verificationRetryAfterSeconds)
    }
    override fun verifyCode(code: String): Task<EmailCodeReply> = auth.verifyEmailCode(code).continueWith { task ->
        if (!task.isSuccessful) throw task.exception ?: IllegalStateException("Unable to verify email.")
        EmailCodeReply(task.result.isEmailVerified, true, false, 0)
    }
    override fun sendLink(): Task<Unit> = auth.resendVerification()
}
