package com.example.kayara

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.kayara.auth.SupabaseAuth
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Existing signed-in session, read-only. No profile save, photo upload, QR import or sign-out is submitted. */
@RunWith(AndroidJUnit4::class)
class StudentProfileDeviceReviewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var current: Activity? = null

    private fun ready(check: (Activity) -> Boolean): Activity {
        val deadline = android.os.SystemClock.uptimeMillis() + 20000
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            var result: Activity? = null
            instrumentation.runOnMainSync {
                val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).lastOrNull()
                if (activity != null) {
                    val root = activity.findViewById<ViewGroup>(android.R.id.content)
                    val covered = (0 until root.childCount).any { index -> root.getChildAt(index).let { it is TextView && it.visibility == View.VISIBLE && it.elevation >= 90f } }
                    if (!covered && check(activity)) result = activity
                }
            }
            if (result != null) { current = result; return result!! }
            Thread.sleep(100)
        }
        fail("Expected a fully loaded Profile page within 20 seconds")
        error("unreachable")
    }

    private fun capture(activity: Activity, name: String) {
        val frame = CountDownLatch(1)
        instrumentation.runOnMainSync { activity.window.decorView.postOnAnimation { frame.countDown() } }
        assertTrue(frame.await(5, TimeUnit.SECONDS))
        val done = CountDownLatch(1)
        lateinit var bitmap: Bitmap
        var result = -1
        instrumentation.runOnMainSync {
            val decor = activity.window.decorView
            bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(activity.window, bitmap, { result = it; done.countDown() }, Handler(Looper.getMainLooper()))
        }
        assertTrue(done.await(5, TimeUnit.SECONDS)); assertEquals(PixelCopy.SUCCESS, result)
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "student-profile-device").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun captureWindow(name: String) {
        instrumentation.waitForIdleSync(); android.os.SystemClock.sleep(250)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "student-profile-device").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun profileControlsOpenLoadedFullPagesAndQrOffersTheImagePicker() {
        assumeTrue("A signed-in phone is needed for the read-only device tour", SupabaseAuth.getInstance().currentUser != null)
        instrumentation.runOnMainSync {
            instrumentation.targetContext.startActivity(Intent(instrumentation.targetContext, StudentDashboardActivity::class.java)
                .putExtra(StudentStandaloneNavigation.DESTINATION, "profile")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        // The shared Profile layout (same as President, Officer and Coordinator): no header gear, one Settings row.
        val home = ready { it is StudentDashboardActivity && it.findViewById<View>(R.id.accountEditProfile)?.isShown == true }
        capture(home, "profile-phone")
        instrumentation.runOnMainSync {
            listOf(R.id.accountSettings, R.id.accountHelp, R.id.accountSignOut, R.id.accountStudentId, R.id.accountSaved).forEach { id ->
                assertNotNull("Shared Profile row $id is present", home.findViewById<View>(id))
            }
        }
        val routes = listOf(R.id.accountEditProfile to StudentProfilePage.EDIT, R.id.accountStudentId to StudentProfilePage.DETAILS,
            R.id.accountSettings to StudentProfilePage.SETTINGS)
        for ((id, page) in routes) {
            instrumentation.runOnMainSync { assertTrue(home.findViewById<View>(id).performClick()) }
            val destination = ready { activity -> activity is StudentProfilePageActivity && activity.intent.getStringExtra(StudentProfilePageActivity.PAGE) == page.name &&
                activity.findViewById<ViewGroup>(R.id.profilePageContent).childCount > 0 &&
                activity.findViewById<TextView>(R.id.profilePageStatus).text.toString() != activity.getString(R.string.profile_loading) }
            capture(destination, "page-${page.name.lowercase()}-phone")
            if (page == StudentProfilePage.SETTINGS) instrumentation.runOnMainSync {
                // Same rows as every role's Settings; neither is tapped (both leave the app or start a reset).
                assertNotNull(destination.findViewById<View>(R.id.accountNotifications))
                assertNotNull(destination.findViewById<View>(R.id.accountPassword))
            }
            if (page == StudentProfilePage.DETAILS) {
                val owner = destination as androidx.appcompat.app.AppCompatActivity
                instrumentation.runOnMainSync { assertTrue(destination.findViewById<View>(R.id.profileShowStudentId).performClick()) }
                ready { owner.supportFragmentManager.findFragmentByTag(StudentAccountDialog.ID_TAG).let {
                    it is StudentAccountDialog && it.dialog?.isShowing == true && it.dialog?.findViewById<TextView>(R.id.studentIdentityNumber) != null
                } }
                captureWindow("student-id-window")
                instrumentation.runOnMainSync { (owner.supportFragmentManager.findFragmentByTag(StudentAccountDialog.ID_TAG) as StudentAccountDialog).dismissNow() }
                instrumentation.runOnMainSync { assertTrue(destination.findViewById<View>(R.id.profileOpenQr).performClick()) }
                val qr = ready { activity -> activity is StudentProfilePageActivity && activity.intent.getStringExtra(StudentProfilePageActivity.PAGE) == StudentProfilePage.QR.name &&
                    activity.findViewById<View>(R.id.profileQrUpload) != null }
                capture(qr, "page-qr-phone")
                val filter = IntentFilter(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); addDataType("*/*") }
                val monitor = Instrumentation.ActivityMonitor(filter, Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
                instrumentation.addMonitor(monitor)
                try {
                    instrumentation.runOnMainSync {
                        assertNotNull(qr.findViewById<View>(R.id.profileQrGenerate))
                        assertTrue(qr.findViewById<View>(R.id.profileQrUpload).performClick())
                    }
                    assertEquals("Upload invokes the system image selection contract", 1, monitor.hits)
                } finally { instrumentation.removeMonitor(monitor) }
                instrumentation.runOnMainSync { qr.finish() }
                ready { it === destination }
            }
            instrumentation.runOnMainSync { destination.finish() }
            ready { it === home }
        }
        // Leave the signed-in user on the redesigned Profile, without mutating their account.
        capture(home, "profile-phone-final")
    }
}
