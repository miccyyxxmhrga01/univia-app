package com.example.kayara

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.view.drawToBitmap
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import org.hamcrest.Matcher
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.roundToInt

/** Verification layout checks only: no real verification emails or accounts are created. */
@RunWith(AndroidJUnit4::class)
class EmailVerificationUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun verificationWorksWithTheKeyboardAndSecondaryActionsAfterDismissal() {
        ActivityScenario.launch<StudentLoginActivity>(Intent(instrumentation.targetContext, StudentLoginActivity::class.java)).use { scenario ->
            lateinit var activity: StudentLoginActivity
            scenario.onActivity {
                activity = it
                it.setContentView(R.layout.activity_verify_email)
                UniviaInsets.apply(it)
                VerifyEmailActivity.installKeyboardLayout(it)
                it.findViewById<RegistrationProgressView>(R.id.verificationStepProgress).render(RegistrationState.AwaitingEmailVerification)
                it.findViewById<TextView>(R.id.verificationEmail).text = "bal_123456@bisu.edu.ph"
                val input = it.findViewById<EmailCodeInput>(R.id.verificationCode)
                input.setText("12")
                input.onCreateInputConnection(android.view.inputmethod.EditorInfo())!!.commitText("012345", 1)
                assertEquals("012345", input.text.toString())
                input.text?.clear()
            }
            onView(withId(R.id.verificationCode)).perform(scrollTo(), click(), typeText("01234567"))
            // Espresso does not idle for the system keyboard's animation on this OEM build.
            onView(withId(R.id.verificationCode)).perform(object : ViewAction {
                override fun getConstraints(): Matcher<View> = isDisplayed()
                override fun getDescription() = "Wait for the native keyboard to finish opening"
                override fun perform(uiController: UiController, view: View) { uiController.loopMainThreadForAtLeast(500) }
            })
            try {
                onView(withId(R.id.checkVerification)).check(matches(isDisplayed()))
                scenario.onActivity {
                    assertEquals("012345", it.findViewById<android.widget.EditText>(R.id.verificationCode).text.toString())
                }
            } finally {
                val bitmap = instrumentation.uiAutomation.takeScreenshot()
                val output = File(activity.getExternalFilesDir(null), "email-verification-review").apply { mkdirs() }
                File(output, "verify-email-keyboard.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
            onView(withId(R.id.verificationCode)).perform(closeSoftKeyboard())
            onView(withId(R.id.verificationCode)).perform(object : ViewAction {
                override fun getConstraints(): Matcher<View> = isDisplayed()
                override fun getDescription() = "Wait for keyboard dismissal and responsive header restoration"
                override fun perform(uiController: UiController, view: View) { uiController.loopMainThreadForAtLeast(600) }
            })
            onView(withId(R.id.verificationSignOut)).check(matches(isDisplayed()))
        }
    }

    @Test fun completedRegistrationReturnsToSignInWithVerifiedEmail() {
        val email = "bal_123456@bisu.edu.ph"
        val intent = Intent(instrumentation.targetContext, StudentLoginActivity::class.java)
            .putExtra(StudentLoginActivity.VERIFIED_REGISTRATION_EMAIL, email)
        ActivityScenario.launch<StudentLoginActivity>(intent).use { scenario ->
            scenario.onActivity {
                assertEquals(email, it.findViewById<TextView>(R.id.etUsername).text.toString())
                assertEquals("", it.findViewById<TextView>(R.id.etPassword).text.toString())
                assertEquals(it.getString(R.string.registration_verified_sign_in),
                    it.findViewById<TextView>(R.id.tvError).text.toString())
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.tvError).visibility)
            }
        }
    }

    @Test fun verificationShowsTheAddressAndClearRecoveryActions() {
        ActivityScenario.launch<StudentLoginActivity>(Intent(instrumentation.targetContext, StudentLoginActivity::class.java)).use { scenario ->
            lateinit var activity: StudentLoginActivity
            scenario.onActivity {
                activity = it
                it.setContentView(R.layout.activity_verify_email)
                UniviaInsets.apply(it)
                VerifyEmailActivity.installKeyboardLayout(it)
                it.findViewById<RegistrationProgressView>(R.id.verificationStepProgress).render(RegistrationState.AwaitingEmailVerification)
                it.findViewById<TextView>(R.id.verificationEmail).text = "bal_123456@bisu.edu.ph"
                it.findViewById<TextView>(R.id.verificationStatus).setText(R.string.verification_sent)
            }
            instrumentation.waitForIdleSync()
            SystemClock.sleep(300)
            scenario.onActivity {
                for (id in listOf(R.id.checkVerification, R.id.resendVerification, R.id.openVerificationEmail, R.id.verificationSignOut)) {
                    val button = it.findViewById<TextView>(id)
                    assertTrue(button.text.isNotBlank())
                    assertTrue("${it.resources.getResourceEntryName(id)} has height ${button.height}",
                        button.height >= (48 * it.resources.displayMetrics.density).roundToInt())
                }
                assertEquals("bal_123456@bisu.edu.ph", it.findViewById<TextView>(R.id.verificationEmail).text.toString())
                val code = it.findViewById<android.widget.EditText>(R.id.verificationCode)
                assertEquals(View.VISIBLE, code.visibility)
                assertFalse(code.isSaveEnabled)
                code.setText("0123456789")
                assertEquals("012345", code.text.toString())
                assertTrue("OTP input must have usable width", code.width > 200 * it.resources.displayMetrics.density)
                assertTrue("OTP input must have usable height", code.height >= 48 * it.resources.displayMetrics.density)
                assertFalse("Digit boxes must draw", code.willNotDraw())
                code.clearFocus()
                val filled = code.drawToBitmap()
                code.text.clear()
                val empty = code.drawToBitmap()
                var changed = 0
                for (y in 0 until filled.height) for (x in 0 until filled.width) if (filled.getPixel(x, y) != empty.getPixel(x, y)) changed++
                assertTrue("Entered digits must produce visible pixels", changed > 50)
                for (digit in 0..5) assertTrue("Each digit box must be visible", android.graphics.Color.alpha(empty.getPixel((empty.width * (digit + .5f) / 6).toInt(), empty.height / 2)) > 0)
                val cellOutput = File(it.getExternalFilesDir(null), "email-verification-review").apply { mkdirs() }
                File(cellOutput, "verification-code-cells.png").outputStream().use { stream -> filled.compress(Bitmap.CompressFormat.PNG, 100, stream) }
                filled.recycle(); empty.recycle()
                assertEquals(it.getString(R.string.verification_check), it.findViewById<TextView>(R.id.checkVerification).text.toString())
                assertNull(it.findViewById<View>(R.id.etPassword))
                val root = activity.window.decorView
                val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bitmap))
                val output = File(activity.getExternalFilesDir(null), "email-verification-review").apply { mkdirs() }
                File(output, "verify-email.png").outputStream().use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream) }
                bitmap.recycle()
                it.findViewById<TextView>(R.id.resendVerification).apply {
                    text = it.getString(R.string.verification_resend_wait, 60)
                    isEnabled = false
                }
                assertFalse(it.findViewById<View>(R.id.resendVerification).isEnabled)
            }
        }
    }
}
