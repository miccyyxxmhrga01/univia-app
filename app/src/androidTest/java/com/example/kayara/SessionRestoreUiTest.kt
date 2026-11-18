package com.example.kayara

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.fragment.app.Fragment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.kayara.auth.SupabaseAuth
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Loading cover, shimmer and persistent session restoration. The restore checks use the phone's existing
 * signed-in account for local navigation and typing only: nothing is submitted or written to the server,
 * and the test closes the restored form so the account's saved session does not keep test text.
 */
@RunWith(AndroidJUnit4::class)
class SessionRestoreUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun views(root: View): List<View> = if (root is ViewGroup) listOf(root) + (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else listOf(root)

    @Test fun accountLoaderChecksThenOffersRetryThenHides() {
        instrumentation.runOnMainSync {
            val loader = AccountLoadingView(ContextThemeWrapper(context, R.style.Theme_Univia))
            loader.checking()
            assertEquals(View.VISIBLE, loader.visibility)
            assertTrue(loader.isChecking())
            assertTrue(loader.status.text.startsWith("Checking account access"))
            val all = views(loader)
            assertTrue("The Univia medallion loader animates while checking", all.any { it is UniviaLoaderView })
            assertTrue("The workspace outline is drawn with shimmering skeletons", all.count { it.background is SkeletonDrawable } >= 15)
            assertTrue("The cover blocks touches to privileged controls", loader.isClickable)

            var retried = 0
            loader.failed("Unable to load access.") { retried++ }
            assertFalse(loader.isChecking())
            assertEquals("Unable to load access.", loader.status.text.toString())
            val retry = views(loader).filterIsInstance<TextView>().single { it.text == context.getString(R.string.access_try_again) }
            retry.performClick()
            assertEquals(1, retried)

            loader.checking()
            assertTrue(views(loader).none { it is TextView && it.text == context.getString(R.string.access_try_again) })
            loader.dismiss() // not attached to a window: hides at once
            assertEquals(View.GONE, loader.visibility)
            loader.checking()
            loader.hideNow()
            assertEquals(View.GONE, loader.visibility)
        }
    }

    @Test fun skeletonsShareOneShimmerClock() {
        val period = SkeletonDrawable.PERIOD
        assertEquals(SkeletonDrawable.phase(1_000L), SkeletonDrawable.phase(1_000L + period), 0.0001f)
        assertTrue(SkeletonDrawable.phase(period / 4) < SkeletonDrawable.phase(period * 3 / 4))
        assertTrue(SkeletonDrawable.phase(0L) in 0f..1f)
    }

    @Test fun vaultEncryptsPerAccountAndRejectsAnotherAccountsFile() {
        val vault = SessionVault(context)
        val a = "test-" + UUID.randomUUID(); val b = "test-" + UUID.randomUUID()
        fun file(uid: String) = File(File(context.noBackupFilesDir, "session-restore-v1"), MessageDigest.getInstance("SHA-256")
            .digest("univia-session\u0000$uid".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) } + ".bin")
        try {
            vault.write(a, JSONObject().put("marker", "draft-answer-plaintext"))
            assertEquals("draft-answer-plaintext", vault.read(a)?.optString("marker"))
            assertFalse("Stored bytes are encrypted", String(file(a).readBytes(), Charsets.ISO_8859_1).contains("draft-answer-plaintext"))
            assertNull(vault.read(b))
            file(a).copyTo(file(b), overwrite = true)
            assertNull("A file moved to another account cannot be decrypted", vault.read(b))
            assertFalse("The unusable file is removed", file(b).exists())
        } finally { vault.delete(a); vault.delete(b) }
    }

    @Test fun studentTabSurvivesTheAppClosing() {
        assumeNotNull(SupabaseAuth.getInstance().currentUser)
        assumeNotNull(StartupDestinationCache.landingIntent(context))
        val first = launch<StudentDashboardActivity>(Intent(context, StudentDashboardActivity::class.java))
        instrumentation.runOnMainSync { first.findViewById<View>(R.id.navApplications).performClick() }
        instrumentation.runOnMainSync { assertTrue(visible(first) is StudentApplicationsFragment) }
        val restored = closeAndRelaunch(first) { it is StudentDashboardActivity && it !== first } as StudentDashboardActivity
        try {
            assertNotSame(first, restored)
            instrumentation.runOnMainSync {
                assertTrue("The Requests tab reopens instead of Home", visible(restored) is StudentApplicationsFragment)
                // Restored from saved fragment state (the previously visited Home tab is kept, hidden),
                // not merely re-opened by tab name.
                val home = restored.supportFragmentManager.findFragmentByTag("student.tab:home")
                assertTrue("Saved fragments come back with the page", home is StudentDashboardFragment && home.isHidden)
                restored.findViewById<View>(R.id.navHome).performClick()
            }
        } finally { instrumentation.runOnMainSync { restored.finish() } }
    }

    @Test fun unfinishedOrganizationRequestSurvivesTheAppClosing() {
        assumeNotNull(SupabaseAuth.getInstance().currentUser)
        assumeNotNull(StartupDestinationCache.landingIntent(context))
        val typed = "Session restore check " + UUID.randomUUID().toString().take(6)
        val first = launch<OrganizationApplicationActivity>(Intent(context, OrganizationApplicationActivity::class.java))
        instrumentation.runOnMainSync { first.findViewById<EditText>(R.id.etOrgName).setText(typed) }
        val restored = closeAndRelaunch(first) { it is OrganizationApplicationActivity && it !== first }
        try {
            instrumentation.runOnMainSync {
                assertEquals("Typed name comes back after the restart", typed, restored.findViewById<EditText>(R.id.etOrgName).text.toString())
            }
        } finally {
            // Leaving on purpose forgets the draft, so the account's real session keeps no test text.
            instrumentation.runOnMainSync { restored.finish() }
        }
    }

    @Test fun unsavedProfileEditSurvivesTheAppClosing() {
        assumeNotNull(SupabaseAuth.getInstance().currentUser)
        assumeNotNull(StartupDestinationCache.landingIntent(context))
        val typed = "Restore Check " + UUID.randomUUID().toString().take(5)
        val first = launch<StudentProfilePageActivity>(Intent(context, StudentProfilePageActivity::class.java)
            .putExtra(StudentProfilePageActivity.PAGE, StudentProfilePage.EDIT.name))
        val field = awaitView(first, R.id.profileEditName)
        instrumentation.runOnMainSync { field.setText(typed) } // typed only; never saved
        val restored = closeAndRelaunch(first) { it is StudentProfilePageActivity && it !== first }
        try {
            val again = awaitView(restored, R.id.profileEditName)
            instrumentation.runOnMainSync { assertEquals("The unsaved edit comes back after the restart", typed, again.text.toString()) }
        } finally {
            // Leaving without saving forgets the draft; the real profile is untouched.
            instrumentation.runOnMainSync { restored.finish() }
        }
    }

    /** User report 2026-11-18: pressing Back to a screen already open replayed the loading animation. */
    @Test fun backToAnOpenScreenNeedsNoLoadingCover() {
        assumeNotNull(SupabaseAuth.getInstance().currentUser)
        val landing = StartupDestinationCache.landingIntent(context)
        assumeNotNull(landing)
        AccountAccessGuard.forgetRecentAccess()
        val home = launch<Activity>(landing!!)
        awaitCoverGone(home) // the first open still waits for the server
        fun settings(from: Activity) = Intent(from, StudentProfilePageActivity::class.java).putExtra(StudentProfilePageActivity.PAGE, StudentProfilePage.SETTINGS.name)
        val second = awaitActivity({ it is StudentProfilePageActivity }) { instrumentation.runOnMainSync { home.startActivity(settings(home)) } }
        instrumentation.runOnMainSync { assertEquals("Opening another screen right after needs no cover", View.GONE, cover(second).visibility) }
        awaitActivity({ it === home }) { instrumentation.runOnMainSync { second.finish() } }
        instrumentation.runOnMainSync { assertEquals("Back shows the open screen at once", View.GONE, cover(home).visibility) }
        // Without a recent confirmation (a long time away, another account) the screen is still guarded.
        AccountAccessGuard.forgetRecentAccess()
        val guarded = awaitActivity({ it is StudentProfilePageActivity && it !== second }) { instrumentation.runOnMainSync { home.startActivity(settings(home)) } }
        try {
            instrumentation.runOnMainSync { assertEquals("Unconfirmed access is still covered", View.VISIBLE, cover(guarded).visibility) }
            awaitCoverGone(guarded)
        } finally { instrumentation.runOnMainSync { guarded.finish(); home.finish() } }
    }

    private fun cover(activity: Activity) = views(activity.findViewById(android.R.id.content)).filterIsInstance<AccountLoadingView>().single()

    private fun awaitCoverGone(activity: Activity) {
        repeat(80) {
            var gone = false
            instrumentation.runOnMainSync { gone = cover(activity).visibility == View.GONE }
            if (gone) return
            Thread.sleep(250)
        }
        throw AssertionError("Access was not confirmed in time")
    }

    /** Profile fields render after the profile loads from the server. */
    private fun awaitView(activity: Activity, id: Int): EditText {
        repeat(60) {
            var found: EditText? = null
            instrumentation.runOnMainSync { found = activity.findViewById(id) }
            found?.let { return it }
            Thread.sleep(250)
        }
        throw AssertionError("Field $id did not appear")
    }

    private fun visible(activity: StudentDashboardActivity): Fragment = activity.supportFragmentManager.fragments.last {
        it.id == R.id.fragmentContainer && it.isAdded && !it.isHidden
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : Activity> launch(intent: Intent): T {
        val target = intent.component?.className
        val found = awaitActivity({ it.javaClass.name == target }) {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
        return found as T
    }

    /**
     * What a swipe-away or reboot does to the app: the screen is backgrounded (Android saves its state),
     * then destroyed without the user leaving it, and the next launch starts at the launcher activity.
     */
    private fun closeAndRelaunch(activity: Activity, match: (Activity) -> Boolean): Activity {
        val stopped = CountDownLatch(1)
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val callback = ActivityLifecycleCallback { a, stage -> if (a === activity && stage == Stage.STOPPED) stopped.countDown() }
        instrumentation.runOnMainSync { monitor.addLifecycleCallback(callback) }
        try {
            instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            assertTrue("The screen must stop when the app goes to the background", stopped.await(15, TimeUnit.SECONDS))
        } finally { instrumentation.runOnMainSync { monitor.removeLifecycleCallback(callback) } }
        Thread.sleep(800) // the encrypted write is asynchronous
        instrumentation.runOnMainSync { activity.finish() }
        Thread.sleep(500)
        SessionRestore.dropMemoryForTest()
        return awaitActivity(match) {
            context.startActivity(Intent(context, WelcomeActivity::class.java)
                .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun awaitActivity(match: (Activity) -> Boolean, start: () -> Unit): Activity {
        val ready = CountDownLatch(1)
        val found = AtomicReference<Activity>()
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val callback = ActivityLifecycleCallback { activity, stage ->
            if (stage == Stage.RESUMED && match(activity)) { found.set(activity); ready.countDown() }
        }
        instrumentation.runOnMainSync { monitor.addLifecycleCallback(callback) }
        try {
            start()
            assertTrue("Expected screen did not open", ready.await(20, TimeUnit.SECONDS))
        } finally { instrumentation.runOnMainSync { monitor.removeLifecycleCallback(callback) } }
        return found.get()
    }
}
