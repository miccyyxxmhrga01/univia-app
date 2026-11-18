package com.example.kayara

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.AccountAccess
import com.example.kayara.data.AccountHome
import com.example.kayara.data.ManagedOrganization
import com.example.kayara.data.SupabaseDatabase
import com.google.android.gms.tasks.Tasks
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class AutomaticWorkspaceNavigationUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun authenticationDestinationsCarryTheAssignedOrganizationAndClearOldScreens() {
        val student = AccountAccess(false, true, emptyList(), true, true, true)
        val org = ManagedOrganization("assigned-org", "Assigned organization")
        val cases = listOf(
            student to StudentDashboardActivity::class.java,
            student.copy(organizations = listOf(org)) to AdminDashboardActivity::class.java,
            student.copy(officerOrganizations = listOf(org)) to OfficerWorkspaceActivity::class.java,
            student.copy(coordinator = true) to SuperAdminDashboardActivity::class.java,
            student.copy(emailVerified = false, organizations = listOf(org)) to VerifyEmailActivity::class.java,
            student.copy(onboardingComplete = false, officerOrganizations = listOf(org)) to StudentSignUpActivity::class.java
        )
        for ((access, target) in cases) {
            val intent = RegistrationNavigation.destinationIntent(context, access)
            assertEquals(target.name, intent.component?.className)
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK, intent.flags)
            if (target in listOf(AdminDashboardActivity::class.java, OfficerWorkspaceActivity::class.java))
                assertEquals(org.id, intent.getStringExtra("organizationId"))
            else assertFalse(intent.hasExtra("organizationId"))
        }
    }

    /** Real session and read-only server checks; no login credentials or role changes. */
    @Test fun restoredSessionAutomaticallyOpensItsCurrentRoleHome() {
        assumeTrue("Requires explicit live routing opt-in", InstrumentationRegistry.getArguments().getString("automaticWorkspaceLive") == "true")
        val auth = SupabaseAuth.getInstance()
        val uid = checkNotNull(auth.currentUser).uid
        val access = Tasks.await(SupabaseDatabase.getInstance().accountAccess(), 45, TimeUnit.SECONDS)
        val landing = access.landing()
        assertTrue(landing.home in setOf(AccountHome.COORDINATOR, AccountHome.PRESIDENT, AccountHome.OFFICER, AccountHome.STUDENT))
        assumeTrue("Existing intro must be complete", IntroPreferences.isComplete(context))
        val expected = RegistrationNavigation.destinationIntent(context, access).component!!.className
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val activity = AtomicReference<Activity>()
        val resumed = CountDownLatch(1)
        val unexpectedPicker = java.util.concurrent.atomic.AtomicBoolean(false)
        val callback = ActivityLifecycleCallback { current, stage ->
            if (current is StudentProfilePageActivity && stage == Stage.CREATED) unexpectedPicker.set(true)
            if (current.javaClass.name == expected && stage == Stage.RESUMED) { activity.set(current); resumed.countDown() }
        }
        instrumentation.runOnMainSync { monitor.addLifecycleCallback(callback) }
        try {
            context.startActivity(Intent(context, WelcomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            assertTrue("App launch must open the assigned role home", resumed.await(45, TimeUnit.SECONDS))
            val deadline = SystemClock.uptimeMillis() + 45_000
            var ready = false
            while (!ready && SystemClock.uptimeMillis() < deadline) {
                instrumentation.runOnMainSync {
                    ready = when (val current = activity.get()) {
                        is AdminDashboardActivity -> current.workspaceData.let { data ->
                            data.organization?.id == landing.organizationId && data.user != null &&
                                data.ready.containsAll(OrganizationWorkspaceData.sources + "organization") && data.failed.isEmpty()
                        }
                        is OfficerWorkspaceActivity -> current.workspaceData.let { data ->
                            data.organization?.id == landing.organizationId && data.membership != null &&
                                data.ready.containsAll(OfficerWorkspaceData.sources) && data.failed.isEmpty()
                        }
                        is SuperAdminDashboardActivity -> "organizations" in current.workspaceData.ready
                        is StudentDashboardActivity -> !current.isFinishing
                        else -> false
                    }
                }
                if (!ready) SystemClock.sleep(150)
            }
            assertTrue("The role's real authorized data must load", ready)
            assertFalse("No manual workspace selection is required", unexpectedPicker.get())
            assertEquals(uid, auth.currentUser?.uid)
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
            try {
                File(context.getExternalFilesDir(null), "automatic-workspace-live.png").outputStream().use {
                    screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
            } finally { screenshot.recycle() }
        } finally { instrumentation.runOnMainSync { monitor.removeLifecycleCallback(callback) } }
    }
}
