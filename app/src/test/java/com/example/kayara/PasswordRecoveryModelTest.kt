package com.example.kayara

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executor

/** No Firebase accounts or real mailboxes are used. */
class PasswordRecoveryModelTest {
    private var time = 1000L
    private val gateway = FakeGateway()
    private lateinit var model: PasswordRecoveryModel

    @Before fun setup() {
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread() = true
        })
        model = PasswordRecoveryModel(gateway, { time }, Executor { it.run() })
    }

    @After fun cleanup() { ArchTaskExecutor.getInstance().setDelegate(null) }

    @Test fun recoveryNeverSendsBeforeAnExplicitRequest() {
        assertEquals(0, gateway.emails.size)
        assertFalse(model.state.value!!.sent)
    }

    @Test fun invalidEmailNeverReachesFirebase() {
        for (value in listOf("", "student", "a@@b.com", "a b@example.com", "<a@example.com>")) {
            model.send(value)
            assertTrue(model.state.value!!.error)
        }
        assertTrue(gateway.emails.isEmpty())
    }

    @Test fun successfulRequestNormalizesEmailAndShowsNeutralConfirmation() {
        model.send(" BAL_123456@BISU.EDU.PH ")
        assertEquals(listOf("bal_123456@bisu.edu.ph"), gateway.emails)
        assertTrue(model.state.value!!.sent)
        assertEquals(R.string.password_recovery_sent, model.state.value!!.message)
        assertEquals(60, model.remainingSeconds)
    }

    @Test fun existingCoordinatorEmailCanAlsoRecoverItsPassword() {
        model.send("coordinator@example.com")
        assertEquals(listOf("coordinator@example.com"), gateway.emails)
        assertTrue(model.state.value!!.sent)
    }

    @Test fun repeatedTapsCannotSendDuplicateRequests() {
        val pending = TaskCompletionSource<Unit>()
        gateway.result = pending.task
        model.send("student@example.com")
        model.send("student@example.com")
        assertEquals(1, gateway.emails.size)
        assertTrue(model.state.value!!.busy)
        pending.setResult(Unit)
        model.send("student@example.com")
        assertEquals(1, gateway.emails.size)
        time += 60_000L
        model.send("student@example.com")
        assertEquals(2, gateway.emails.size)
    }

    @Test fun networkFailureNeverClaimsThatAnEmailWasSent() {
        gateway.result = Tasks.forException(AuthProblemException(AuthProblem.NETWORK))
        model.send("student@example.com")
        assertFalse(model.state.value!!.sent)
        assertTrue(model.state.value!!.error)
        assertEquals(R.string.auth_network_error, model.state.value!!.message)
        assertEquals(0, model.remainingSeconds)
    }

    @Test fun rateLimitsDisableImmediateResend() {
        gateway.result = Tasks.forException(AuthProblemException(AuthProblem.RATE_LIMITED))
        model.send("student@example.com")
        assertEquals(R.string.auth_rate_limited, model.state.value!!.message)
        assertEquals(60, model.remainingSeconds)
        model.send("student@example.com")
        assertEquals(1, gateway.emails.size)
    }

    @Test fun correctingTheEmailClearsOldErrors() {
        model.send("not-an-email")
        model.editEmail("student@example.com")
        assertFalse(model.state.value!!.error)
        assertEquals(R.string.password_recovery_description, model.state.value!!.message)
    }

    @Test fun editingAnEmailDoesNotBypassResendCooldownOrEraseUnchangedFeedback() {
        model.send("student@example.com")
        model.editEmail("student@example.com")
        assertTrue(model.state.value!!.sent)
        model.editEmail("another@example.com")
        assertFalse(model.state.value!!.sent)
        assertEquals(60, model.remainingSeconds)
        model.send("another@example.com")
        assertEquals(1, gateway.emails.size)
    }

    private class FakeGateway : PasswordRecoveryGateway {
        val emails = mutableListOf<String>()
        var result: Task<Unit> = Tasks.forResult(Unit)
        override fun send(email: String): Task<Unit> { emails += email; return result }
    }
}
