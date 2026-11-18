package com.example.kayara

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.kayara.auth.SupabaseAuth
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Opens and cancels Google's real chooser. Never selects an account or submits authentication. */
@RunWith(AndroidJUnit4::class)
class GoogleAccountPickerUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun await(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 30000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        fail(description)
    }

    private fun dismissGoogleWindow() {
        if (instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() == "com.google.android.gms") {
            assertTrue(instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
        }
    }

    private fun checkPicker(type: Class<out androidx.appcompat.app.AppCompatActivity>, buttonId: Int, name: String) {
        dismissGoogleWindow()
        val originalUser = SupabaseAuth.getInstance().currentUser?.authId
        ActivityScenario.launch(type).use { scenario ->
            await("Google button must become available") {
                var ready = false
                scenario.onActivity {
                    it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    ready = it.findViewById<View>(buttonId).let { button -> button.visibility == View.VISIBLE && button.isEnabled }
                }
                ready
            }
            scenario.onActivity { it.findViewById<View>(buttonId).performClick() }
            try {
                await("Continue with Google must open Google's native account chooser") {
                    val root = instrumentation.uiAutomation.rootInActiveWindow
                    fun hasAccount(node: android.view.accessibility.AccessibilityNodeInfo): Boolean {
                        if (node.isVisibleToUser && node.text?.contains('@') == true) return true
                        return (0 until node.childCount).any { node.getChild(it)?.let(::hasAccount) == true }
                    }
                    root?.packageName?.toString() == "com.google.android.gms" &&
                        root.findAccessibilityNodeInfosByText("Choose an account").any { it.isVisibleToUser } && hasAccount(root)
                }
                val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "google-picker").apply { mkdirs() }
                val bitmap = instrumentation.uiAutomation.takeScreenshot()
                File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            } finally {
                // Google's window belongs to another package; use the automation connection for Back.
                dismissGoogleWindow()
            }
            await("Cancelling Google must restore the form") {
                var enabled = false
                scenario.onActivity { enabled = it.findViewById<View>(buttonId).isEnabled }
                enabled && instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() == "com.example.kayara"
            }
            assertEquals("Cancelling the chooser must preserve the session", originalUser, SupabaseAuth.getInstance().currentUser?.authId)
        }
    }

    @Test fun loginOpensNativeGoogleChooserAndCanCancel() =
        checkPicker(StudentLoginActivity::class.java, R.id.loginGoogle, "login-google-picker")

    @Test fun signupOpensNativeGoogleChooserAndCanCancel() =
        checkPicker(StudentSignUpActivity::class.java, R.id.signupGoogle, "signup-google-picker")
}
