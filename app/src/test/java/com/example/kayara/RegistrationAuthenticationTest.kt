package com.example.kayara

import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executor

class RegistrationAuthenticationTest {
    private val direct = Executor { it.run() }
    private val duplicate = IllegalStateException("Duplicate fixture")

    @Test fun newAccountDoesNotTryAnExistingPassword() {
        var signIns = 0
        val result = RegistrationAuthentication.run({ Tasks.forResult("created") },
            { signIns++; Tasks.forResult("signed in") }, { it === duplicate }, direct)
        assertEquals("created", result.result)
        assertEquals(0, signIns)
    }

    @Test fun existingAccountCanResumeOnlyWithItsCurrentPassword() {
        val result = RegistrationAuthentication.run({ Tasks.forException<String>(duplicate) },
            { Tasks.forResult("existing identity") }, { it === duplicate }, direct)
        assertEquals("existing identity", result.result)
    }

    @Test fun duplicateAndWrongPasswordKeepTheRecoveryContext() {
        val wrongPassword = AuthProblemException(AuthProblem.INVALID_CREDENTIALS)
        val result = RegistrationAuthentication.run({ Tasks.forException<String>(duplicate) },
            { Tasks.forException(wrongPassword) }, { it === duplicate }, direct)
        assertFalse(result.isSuccessful)
        assertTrue(result.exception is ExistingRegistrationSignInException)
        assertSame(wrongPassword, result.exception!!.cause)
        assertEquals(R.string.registration_existing_password, RegistrationAuthentication.errorMessage(result.exception))
    }

    @Test fun networkFailureDuringResumeDoesNotBlameThePassword() {
        val failure = ExistingRegistrationSignInException(AuthProblemException(AuthProblem.NETWORK))
        assertEquals(R.string.auth_network_error, RegistrationAuthentication.errorMessage(failure))
        assertEquals(R.string.auth_rate_limited, RegistrationAuthentication.errorMessage(
            ExistingRegistrationSignInException(AuthProblemException(AuthProblem.RATE_LIMITED))))
    }

    @Test fun creationFailureDoesNotAttemptToSignIn() {
        val offline = AuthProblemException(AuthProblem.NETWORK)
        var signIns = 0
        val result = RegistrationAuthentication.run({ Tasks.forException<String>(offline) },
            { signIns++; Tasks.forResult("unexpected") }, { it === duplicate }, direct)
        assertSame(offline, result.exception)
        assertEquals(0, signIns)
    }

    @Test fun pendingExistingSignInCannotPrematurelyCompleteRegistration() {
        val pending = TaskCompletionSource<String>()
        val result = RegistrationAuthentication.run({ Tasks.forException<String>(duplicate) },
            { pending.task }, { it === duplicate }, direct)
        assertFalse(result.isComplete)
        pending.setException(AuthProblemException(AuthProblem.INVALID_CREDENTIALS))
        assertTrue(result.isComplete)
        assertFalse(result.isSuccessful)
    }
}
