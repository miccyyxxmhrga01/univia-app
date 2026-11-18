package com.example.kayara

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.ManagedOrganization
import com.example.kayara.data.SupabaseDatabase
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Workspace role switcher (2026-11-18): on the signed-in President's home, the role line under "Univia" becomes a
 * "President · … ▾" chip that opens "Switch workspace role". Read-only: it opens and closes the list and never
 * switches roles.
 */
@RunWith(AndroidJUnit4::class)
class WorkspaceRoleSwitcherUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun managedOrganization(): ManagedOrganization? {
        repeat(3) { attempt ->
            val latch = CountDownLatch(1)
            var found: ManagedOrganization? = null
            var registration: ListenerRegistration? = null
            instrumentation.runOnMainSync {
                registration = SupabaseDatabase.getInstance().watchAccountAccess { access, error ->
                    if (access == null && error == null) return@watchAccountAccess
                    found = access?.organizations?.firstOrNull()
                    latch.countDown()
                }
            }
            latch.await(20, TimeUnit.SECONDS)
            instrumentation.runOnMainSync { registration?.remove() }
            found?.let { return it }
            if (attempt < 2) SystemClock.sleep(1500)
        }
        return null
    }

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun capture(name: String) {
        val hold = InstrumentationRegistry.getArguments().getString("holdMs")?.toLongOrNull() ?: 800L
        instrumentation.waitForIdleSync(); SystemClock.sleep(hold)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "workspace-role").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun presidentHomeShowsTheRoleChipAndItsList() {
        val organization = managedOrganization()
        assumeTrue("Needs the phone signed in as an organization President", organization != null)
        val intent = Intent(instrumentation.targetContext, AdminDashboardActivity::class.java)
            .putExtra("organizationId", organization!!.id).putExtra("organizationName", organization.name)
        ActivityScenario.launch<AdminDashboardActivity>(intent).use { scenario ->
            // The chip appears once the roles load and there is more than one.
            var chip: TextView? = null
            repeat(100) {
                if (chip == null) {
                    scenario.onActivity { activity ->
                        chip = texts(activity.window.decorView).firstOrNull { it.isShown && it.isClickable && it.text.toString().startsWith("President") }
                    }
                    if (chip == null) SystemClock.sleep(250)
                }
            }
            assertNotNull("The role line becomes a chip when the account has more than one role", chip)
            capture("1-role-chip")
            scenario.onActivity { chip!!.performClick() }
            SystemClock.sleep(2500) // roles refresh inside the list
            capture("2-role-list")
            // Close the list with Back (the list is a focusable popup), without choosing another role.
            instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            capture("3-closed")
        }
    }
}
