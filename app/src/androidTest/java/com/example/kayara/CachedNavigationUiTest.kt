package com.example.kayara

import android.view.View
import android.content.Intent
import androidx.fragment.app.Fragment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.kayara.auth.SupabaseAuth
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Uses the existing session for navigation only; never writes records or changes the account. */
@RunWith(AndroidJUnit4::class)
class CachedNavigationUiTest {
    @Test fun repeatedTabVisitsReuseContentAndKeepTheCurrentHeader() {
        assumeNotNull(SupabaseAuth.getInstance().currentUser)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ready = CountDownLatch(1)
        val launched = AtomicReference<StudentDashboardActivity>()
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val callback = ActivityLifecycleCallback { activity, stage ->
            if (activity is StudentDashboardActivity && stage == Stage.RESUMED) {
                launched.set(activity); ready.countDown()
            }
        }
        instrumentation.runOnMainSync { monitor.addLifecycleCallback(callback) }
        try {
            instrumentation.targetContext.startActivity(Intent(instrumentation.targetContext, StudentDashboardActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            assertTrue("Dashboard must resume", ready.await(15, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                val activity = launched.get()
                fun current(): Fragment = activity.supportFragmentManager.fragments.last {
                    it.id == R.id.fragmentContainer && it.isAdded && !it.isHidden
                }
                fun tap(id: Int) { activity.findViewById<View>(id).performClick() }
                val home = current()
                val homeView = home.requireView()
                tap(R.id.navOrgs)
                val explore = current()
                val exploreView = explore.requireView()
                tap(R.id.navApplications)
                val applications = current()
                val applicationsView = applications.requireView()
                tap(R.id.navMessages)
                val messages = current()
                val messagesView = messages.requireView()
                tap(R.id.navProfile)
                val profile = current()
                val profileView = profile.requireView()
                assertEquals("Profile is the shared AccountScreens page", R.id.studentProfilePage, profileView.id)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.headerLayout).visibility)
                repeat(3) {
                    tap(R.id.navHome)
                    assertSame(home, current()); assertSame(homeView, current().requireView())
                    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.headerLayout).visibility)
                    assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.studentNotificationsButton).visibility)
                    tap(R.id.navOrgs)
                    assertSame(explore, current()); assertSame(exploreView, current().requireView())
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.headerLayout).visibility)
                    assertTrue(exploreView.findViewById<View>(R.id.etSearchOrgStudent).isShown)
                    tap(R.id.navApplications)
                    assertSame(applications, current()); assertSame(applicationsView, current().requireView())
                    tap(R.id.navMessages)
                    assertSame(messages, current()); assertSame(messagesView, current().requireView())
                    tap(R.id.navProfile)
                    assertSame(profile, current()); assertSame(profileView, current().requireView())
                    assertEquals(View.GONE, activity.findViewById<View>(R.id.headerLayout).visibility)
                    assertEquals("Profile is the shared AccountScreens page", R.id.studentProfilePage, profileView.id)
                }
            }
        } finally {
            instrumentation.runOnMainSync { monitor.removeLifecycleCallback(callback); launched.get()?.finish() }
        }
    }
}
