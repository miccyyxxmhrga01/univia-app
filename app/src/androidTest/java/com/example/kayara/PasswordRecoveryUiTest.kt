package com.example.kayara

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Navigation and invalid-input tests only. Never request a real reset email. */
@RunWith(AndroidJUnit4::class)
class PasswordRecoveryUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val email = "bal_123456@bisu.edu.ph"

    private fun Activity.type(id: Int, value: String) = findViewById<EditText>(id).setText(value)

    @Test fun signInRecoveryPrefillsEmailAndReturnsToTheForm() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            val monitor = instrumentation.addMonitor(PasswordRecoveryActivity::class.java.name, null, false)
            try {
                scenario.onActivity {
                    it.type(R.id.etUsername, email)
                    it.findViewById<View>(R.id.forgotPassword).performClick()
                }
                val recovery = instrumentation.waitForMonitorWithTimeout(monitor, 5000)
                assertNotNull(recovery)
                instrumentation.runOnMainSync {
                    assertEquals(email, recovery.findViewById<TextView>(R.id.recoveryEmail).text.toString())
                    assertEquals(View.GONE, recovery.findViewById<View>(R.id.recoveryOpenEmail).visibility)
                    recovery.findViewById<View>(R.id.recoveryBack).performClick()
                }
                scenario.onActivity { assertEquals(email, it.findViewById<TextView>(R.id.etUsername).text.toString()) }
            } finally { instrumentation.removeMonitor(monitor) }
        }
    }

    @Test fun invalidAddressIsBlockedAndEmailSurvivesRotation() {
        val context = instrumentation.targetContext
        ActivityScenario.launch<PasswordRecoveryActivity>(PasswordRecoveryActivity.intent(context, email)).use { scenario ->
            scenario.recreate()
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertEquals(email, it.findViewById<TextView>(R.id.recoveryEmail).text.toString())
                it.type(R.id.recoveryEmail, "not-an-email")
                it.findViewById<View>(R.id.recoverySend).performClick()
                assertEquals(it.getString(R.string.password_recovery_invalid_email),
                    it.findViewById<TextView>(R.id.recoveryStatus).text.toString())
                assertTrue(it.findViewById<View>(R.id.recoverySend).isEnabled)
                it.type(R.id.recoveryEmail, email)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                val root = it.window.decorView
                assertTrue(root.width > 0 && root.height > 0)
                val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bitmap))
                val directory = File(it.getExternalFilesDir(null), "password-recovery-review").apply { mkdirs() }
                File(directory, "recovery.png").outputStream().use { file -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, file) }
                bitmap.recycle()
            }
            capture(scenario, "1-forgot-password")
        }
    }

    // Password reset redesign (2026-11-17): offline fixtures only; no reset email is requested.
    private fun capture(scenario: ActivityScenario<out Activity>, name: String) {
        scenario.onActivity { it.currentFocus?.clearFocus() }
        // `-e holdMs 5000` keeps each screen up long enough to look at it on the phone.
        val hold = InstrumentationRegistry.getArguments().getString("holdMs")?.toLongOrNull() ?: 500L
        instrumentation.waitForIdleSync(); android.os.SystemClock.sleep(hold)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "password-reset-redesign").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    private fun caption(activity: Activity, id: Int) = (activity.findViewById<android.view.ViewGroup>(id).getChildAt(0) as TextView).text.toString()

    @Test fun settingsLocksTheSignedInEmailAndShowsTheThreeSteps() {
        val context = instrumentation.targetContext
        ActivityScenario.launch<PasswordRecoveryActivity>(PasswordRecoveryActivity.intent(context, email, fromSettings = true)).use { scenario ->
            scenario.onActivity {
                assertEquals(it.getString(R.string.password_change_title), it.findViewById<TextView>(R.id.recoveryTitle).text.toString())
                val field = it.findViewById<EditText>(R.id.recoveryEmail)
                assertEquals(email, field.text.toString())
                assertFalse("The link can only reset the signed-in account", field.isFocusable)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.recoveryEmailLock).visibility)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.recoverySteps).visibility)
                assertEquals(View.GONE, it.findViewById<View>(R.id.recoveryStatus).visibility)
                assertEquals("Step 1 of 3 · Request a link", caption(it, R.id.recoveryProgress))
                assertEquals(it.getString(R.string.password_recovery_send), it.findViewById<TextView>(R.id.recoverySend).text.toString())
            }
            capture(scenario, "2-change-password-from-settings")
            scenario.onActivity {
                // What the student sees after the link is sent (set directly: nothing is requested).
                androidx.lifecycle.ViewModelProvider(it)[PasswordRecoveryModel::class.java].state.value =
                    PasswordRecoveryState(sent = true, message = R.string.password_recovery_sent)
                assertEquals("Step 2 of 3 · Check your email", caption(it, R.id.recoveryProgress))
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.recoveryOpenEmail).visibility)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.recoveryStatus).visibility)
                assertEquals(it.getString(R.string.password_recovery_resend), it.findViewById<TextView>(R.id.recoverySend).text.toString())
            }
            capture(scenario, "3-link-sent")
        }
    }

    @Test fun newPasswordScreenUsesEyeTogglesAndTheLiveChecklist() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity {
                // The layout of ResetPasswordActivity, which itself needs a real recovery session from the email link.
                it.setContentView(R.layout.activity_reset_password)
                UniviaInsets.apply(it)
                it.findViewById<RegistrationProgressView>(R.id.resetProgress).render(3, 3, it.getString(R.string.password_recovery_progress_password))
                it.findViewById<TextView>(R.id.resetAccount).apply { text = it.getString(R.string.password_reset_account, email); visibility = View.VISIBLE }
                it.findViewById<android.widget.LinearLayout>(R.id.resetRequirements).addView(PasswordRequirementsView(it))
                assertEquals("Step 3 of 3 · New password", caption(it, R.id.resetProgress))
                for (box in listOf(R.id.resetPasswordBox, R.id.resetConfirmationBox)) assertEquals(
                    com.google.android.material.textfield.TextInputLayout.END_ICON_PASSWORD_TOGGLE,
                    it.findViewById<com.google.android.material.textfield.TextInputLayout>(box).endIconMode)
                assertEquals(it.getString(R.string.password_reset_save), it.findViewById<TextView>(R.id.resetSave).text.toString())
            }
            capture(scenario, "4-choose-new-password")
        }
    }
}
