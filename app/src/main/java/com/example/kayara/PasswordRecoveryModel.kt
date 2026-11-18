package com.example.kayara

import android.os.SystemClock
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskExecutors
import com.example.kayara.auth.SupabaseAuth
import java.util.concurrent.Executor

interface PasswordRecoveryGateway { fun send(email: String): Task<Unit> }

class SupabasePasswordRecoveryGateway : PasswordRecoveryGateway {
    override fun send(email: String): Task<Unit> = SupabaseAuth.getInstance().sendPasswordResetEmail(email)
}

data class PasswordRecoveryState(val busy: Boolean = false, val sent: Boolean = false,
                                 val error: Boolean = false, val message: Int = R.string.password_recovery_description)

class PasswordRecoveryModel(
    private val gateway: PasswordRecoveryGateway = SupabasePasswordRecoveryGateway(),
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
    private val callbacks: Executor = TaskExecutors.MAIN_THREAD
) : ViewModel() {
    val state = MutableLiveData(PasswordRecoveryState())
    private var resendAfter = 0L
    private var cleared = false
    private var currentEmail: String? = null
    val remainingSeconds: Int get() = ((resendAfter - now()).coerceAtLeast(0) + 999L).div(1000L).toInt()

    fun editEmail(address: String) {
        val email = RegistrationEmailPolicy.normalize(address)
        if (state.value?.busy == true || currentEmail == email) return
        currentEmail = email
        state.value = PasswordRecoveryState()
    }

    fun send(address: String) {
        if (cleared || state.value?.busy == true || remainingSeconds > 0) return
        val email = RegistrationEmailPolicy.normalize(address)
        currentEmail = email
        if (email.length > 320 || !Regex("^[^\\s@<>]+@[^\\s@<>]+\\.[^\\s@<>]+$").matches(email)) {
            state.value = PasswordRecoveryState(error = true, message = R.string.password_recovery_invalid_email)
            return
        }
        state.value = PasswordRecoveryState(busy = true, message = R.string.password_recovery_sending)
        gateway.send(email).addOnCompleteListener(callbacks) { result ->
            if (cleared) return@addOnCompleteListener
            if (result.isSuccessful) {
                resendAfter = now() + 60_000L
                state.value = PasswordRecoveryState(sent = true, message = R.string.password_recovery_sent)
            } else {
                val problem = authenticationProblem(result.exception)
                if (problem == AuthProblem.RATE_LIMITED) resendAfter = now() + 60_000L
                state.value = PasswordRecoveryState(error = true, message = when (problem) {
                    AuthProblem.NETWORK -> R.string.auth_network_error
                    AuthProblem.RATE_LIMITED -> R.string.auth_rate_limited
                    AuthProblem.INVALID_EMAIL -> R.string.password_recovery_invalid_email
                    AuthProblem.EMAIL_UNAVAILABLE -> R.string.auth_email_unavailable
                    else -> R.string.password_recovery_failed
                })
            }
        }
    }

    override fun onCleared() { cleared = true; super.onCleared() }
}
