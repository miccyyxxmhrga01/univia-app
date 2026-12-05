package com.example.kayara

import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class TabMotionUiTest {
    class Page : DockPageFragment(android.R.layout.simple_list_item_1)

    @Test fun switchesOverlapAndARapidReturnRestoresTheCachedPage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.setInTouchMode(true)
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            val home = Page()
            val orgs = Page()
            lateinit var container: FrameLayout
            lateinit var originalHome: View
            scenario.onActivity { activity ->
                container = FrameLayout(activity).apply { id = View.generateViewId() }
                activity.setContentView(container)
                activity.supportFragmentManager.beginTransaction().add(container.id, home).commitNow()
                originalHome = home.requireView()
            }
            instrumentation.waitForIdleSync()

            val inFlight = CountDownLatch(1)
            var animated = false
            scenario.onActivity { activity ->
                animated = StudentPremiumUi.motionEnabled(activity)
                val observer = object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        val next = orgs.view ?: return true
                        val rail = container.resources.configuration.screenWidthDp >= 600
                        val rtl = container.layoutDirection == View.LAYOUT_DIRECTION_RTL
                        val delta = if (rail) next.translationY else next.translationX * (if (rtl) -1 else 1)
                        if (originalHome.isShown && next.isShown && originalHome.alpha > 0f &&
                            next.alpha > 0f && next.alpha < 1f && delta > 0f) {
                            container.viewTreeObserver.removeOnPreDrawListener(this)
                            inFlight.countDown()
                        }
                        return true
                    }
                }
                if (animated) container.viewTreeObserver.addOnPreDrawListener(observer)
                val switch = activity.supportFragmentManager.beginTransaction().setReorderingAllowed(true)
                TabMotion.configure(switch, originalHome, 0, 1)
                switch.hide(home).add(container.id, orgs).commitNow()
                if (!animated) {
                    assertFalse(originalHome.isShown)
                    assertEquals(1f, orgs.requireView().alpha)
                }
            }
            if (animated) assertTrue("Both pages draw during the switch", inFlight.await(3, TimeUnit.SECONDS))

            val settled = CountDownLatch(1)
            scenario.onActivity { activity ->
                container.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (originalHome.isShown && originalHome.alpha == 1f && !orgs.requireView().isShown) {
                            container.viewTreeObserver.removeOnPreDrawListener(this)
                            settled.countDown()
                        }
                        return true
                    }
                })
                val switch = activity.supportFragmentManager.beginTransaction().setReorderingAllowed(true)
                TabMotion.configure(switch, orgs.requireView(), 1, 0)
                switch.hide(orgs).show(home).commitNow()
            }
            assertTrue("The last selected page settles", settled.await(3, TimeUnit.SECONDS))
            scenario.onActivity {
                assertSame(originalHome, home.requireView())
                assertTrue(originalHome.isShown)
                assertFalse(orgs.requireView().isShown)
                for (page in listOf(originalHome, orgs.requireView())) {
                    assertEquals(1f, page.alpha)
                    assertEquals(0f, page.translationX)
                    assertEquals(0f, page.translationY)
                }
            }
        }
    }
}
