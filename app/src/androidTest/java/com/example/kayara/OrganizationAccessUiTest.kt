package com.example.kayara

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.google.android.gms.tasks.Tasks
import org.junit.Assert.*
import org.junit.Assume.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Read-only integration check using the existing Student session, without changing roles. */
@RunWith(AndroidJUnit4::class)
class OrganizationAccessUiTest {
    @Test fun studentSessionIsReturnedToStudentDashboardWithoutLoadingStaffData() {
        assumeNotNull(SupabaseAuth.getInstance().currentUser)
        val access=try {Tasks.await(SupabaseDatabase.getInstance().accountAccess(),25,TimeUnit.SECONDS)} catch(error:java.util.concurrent.ExecutionException) {
            if(error.cause is com.example.kayara.auth.SupabaseAuthException)assumeNoException("A live, restorable Student session is required",error)
            throw error
        }
        assumeFalse(access.coordinator)
        assumeTrue(access.organizations.isEmpty())
        assumeTrue(access.emailVerified&&access.onboardingComplete)
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val manager=AtomicReference<AdminDashboardActivity>()
        val created=CountDownLatch(1)
        val denied=CountDownLatch(1)
        val monitor=ActivityLifecycleMonitorRegistry.getInstance()
        val callback=ActivityLifecycleCallback {activity,stage->
            if(activity is AdminDashboardActivity&&stage==Stage.CREATED){manager.set(activity);created.countDown()}
            if(activity is StudentDashboardActivity&&stage==Stage.RESUMED&&manager.get()!=null)denied.countDown()
        }
        instrumentation.runOnMainSync {monitor.addLifecycleCallback(callback)}
        try {
            instrumentation.targetContext.startActivity(Intent(instrumentation.targetContext,AdminDashboardActivity::class.java).putExtra("organizationId","__unauthorized_workspace_check").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            assertTrue("The guarded workspace must start for the access check",created.await(15,TimeUnit.SECONDS))
            assertTrue("A Student must be returned to the authorized Student dashboard",denied.await(25,TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                val activity=manager.get()
                assertTrue(activity.isFinishing||activity.isDestroyed)
                assertTrue("Unauthorized sessions must not load organization records",activity.workspaceData.rows.isEmpty())
            }
        } finally {
            instrumentation.runOnMainSync {monitor.removeLifecycleCallback(callback);manager.get()?.takeIf {!it.isFinishing&&!it.isDestroyed}?.finish()}
        }
    }
}
