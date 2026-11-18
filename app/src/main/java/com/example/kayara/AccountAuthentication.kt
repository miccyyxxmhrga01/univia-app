package com.example.kayara

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.TaskExecutors
import com.example.kayara.auth.SupabaseAuthException
import java.util.concurrent.Executor

enum class AuthProblem { INVALID_CREDENTIALS, INVALID_EMAIL, WEAK_PASSWORD, NETWORK, RATE_LIMITED, DISABLED, EMAIL_NOT_VERIFIED, EMAIL_UNAVAILABLE, UNKNOWN }

fun authenticationProblem(error: Exception?): AuthProblem = when (error) {
    is AuthProblemException -> error.problem
    is SupabaseAuthException -> when (error.errorCode) {
        "invalid_credentials", "invalid_grant", "user_not_found" -> AuthProblem.INVALID_CREDENTIALS
        "email_address_invalid", "email_address_not_authorized", "email_not_allowed" ->
            if (error.errorCode == "email_address_not_authorized") AuthProblem.EMAIL_UNAVAILABLE else AuthProblem.INVALID_EMAIL
        "weak_password", "same_password" -> AuthProblem.WEAK_PASSWORD
        "user_banned", "user_disabled" -> AuthProblem.DISABLED
        "over_email_send_rate_limit", "over_request_rate_limit", "email_send_rate_limit" -> AuthProblem.RATE_LIMITED
        "network_error" -> AuthProblem.NETWORK
        "email_not_confirmed" -> AuthProblem.EMAIL_NOT_VERIFIED
        "confirmation_disabled", "email_provider_disabled", "smtp_config_error", "unexpected_failure" -> AuthProblem.EMAIL_UNAVAILABLE
        else -> AuthProblem.UNKNOWN
    }
    else -> AuthProblem.UNKNOWN
}

class AuthProblemException(val problem: AuthProblem, cause: Exception? = null) : Exception(problem.name, cause)
class ExistingRegistrationSignInException(cause: Exception) : Exception("Existing account sign-in failed.", cause)

/** A duplicate email can resume registration only after its existing password succeeds. */
object RegistrationAuthentication {
    fun <T> run(create: () -> Task<T>, signIn: () -> Task<T>, isDuplicate: (Exception?) -> Boolean,
                executor: Executor = TaskExecutors.MAIN_THREAD): Task<T> {
        val result = TaskCompletionSource<T>()
        create().addOnCompleteListener(executor) { created ->
            when {
                created.isSuccessful -> result.setResult(created.result)
                isDuplicate(created.exception) -> signIn().addOnCompleteListener(executor) { resumed ->
                    if (resumed.isSuccessful) result.setResult(resumed.result)
                    else result.setException(ExistingRegistrationSignInException(
                        resumed.exception ?: IllegalStateException("Unable to sign in.")))
                }
                else -> result.setException(created.exception ?: IllegalStateException("Unable to create account."))
            }
        }
        return result.task
    }

    fun errorMessage(error: Exception?): Int {
        val existing = error is ExistingRegistrationSignInException
        val cause = if (existing) error?.cause as? Exception else error
        return when (authenticationProblem(cause)) {
            AuthProblem.NETWORK -> R.string.auth_network_error
            AuthProblem.RATE_LIMITED -> R.string.auth_rate_limited
            AuthProblem.DISABLED -> R.string.auth_account_disabled
            AuthProblem.INVALID_EMAIL -> R.string.password_recovery_invalid_email
            AuthProblem.WEAK_PASSWORD -> R.string.registration_short_password
            AuthProblem.EMAIL_NOT_VERIFIED -> R.string.verification_not_yet
            AuthProblem.EMAIL_UNAVAILABLE -> R.string.auth_email_unavailable
            AuthProblem.INVALID_CREDENTIALS -> if (existing) R.string.registration_existing_password else R.string.auth_invalid_details
            AuthProblem.UNKNOWN -> if (existing) R.string.registration_existing_retry else R.string.registration_auth_failed
        }
    }
}
