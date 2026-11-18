package com.example.kayara

import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Tab changes animate the incoming page (user request 2026-11-14). Local views only; no data. */
@RunWith(AndroidJUnit4::class)
class TabMotionUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun directionFollowsTheDockAndDetailPagesRiseInPlace() {
        assertEquals(1, TabMotion.direction(0, 1))
        assertEquals(-1, TabMotion.direction(3, 1))
        assertEquals(0, TabMotion.direction(2, 2))
        assertEquals(0, TabMotion.direction(-1, 2))
        assertEquals(0, TabMotion.step("test-workspace", 0))
        assertEquals(1, TabMotion.step("test-workspace", 3))
        assertEquals("Detail pages keep the last tab", 0, TabMotion.step("test-workspace", -1))
        assertEquals(-1, TabMotion.step("test-workspace", 1))
    }

    @Test fun incomingPageFadesAndSlidesThenSettles() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var page: View
            scenario.onActivity { activity ->
                val motion = StudentPremiumUi.motionEnabled(activity)
                page = View(activity)
                activity.setContentView(FrameLayout(activity).apply { addView(page, FrameLayout.LayoutParams(-1, -1)) })
                TabMotion.enter(page, 1)
                if (motion) {
                    assertEquals("Starts transparent", 0f, page.alpha)
                    assertTrue("Starts offset toward the tapped icon", page.translationX > 0f)
                } else assertEquals("Remove animations shows the page at once", 1f, page.alpha)
            }
            Thread.sleep(700)
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertEquals(1f, page.alpha)
                assertEquals(0f, page.translationX)
                assertEquals(0f, page.translationY)
            }
        }
    }
}
