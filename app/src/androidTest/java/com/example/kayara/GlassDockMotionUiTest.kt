package com.example.kayara

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Local native rendering only: selection motion of the shared glass dock. No account or network use. */
@RunWith(AndroidJUnit4::class)
class GlassDockMotionUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun lensStretchesWhileTravellingSelectedTabPopsAndEverythingComesToRest() {
        // Touch selections animate; focused (keyboard) selections are immediate by design.
        instrumentation.setInTouchMode(true)
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var root: ViewGroup
            lateinit var tabs: List<ViewGroup>
            fun select(position: Int) = UniviaNavigation.update(
                tabs.map { it.getChildAt(0) as ImageView }, tabs.map { it.getChildAt(1) as TextView }, position)
            fun lens() = root.findViewById<View>(R.id.studentDockIndicator)
            scenario.onActivity { activity ->
                assumeTrue("Device animations are off, so selection is immediate", StudentPremiumUi.motionEnabled(activity))
                root = activity.layoutInflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                StudentPremiumUi.install(root)
                activity.setContentView(root)
                UniviaInsets.apply(activity)
                val nav = root.findViewById<ViewGroup>(R.id.navItemsContainer)
                tabs = (0 until nav.childCount).map { nav.getChildAt(it) as ViewGroup }.filter { it.id != R.id.studentHomeAsk }
                select(0)
            }
            instrumentation.waitForIdleSync()

            var peakStretch = 1f
            var peakPop = 1f
            var lowestLabel = 1f
            scenario.onActivity { select(4) }
            val start = System.nanoTime()
            while (System.nanoTime() - start < 220_000_000L) {
                scenario.onActivity {
                    peakStretch = maxOf(peakStretch, lens().scaleX)
                    peakPop = maxOf(peakPop, tabs[4].getChildAt(0).scaleX)
                    lowestLabel = minOf(lowestLabel, tabs[4].getChildAt(1).alpha)
                }
                Thread.sleep(8)
            }
            Thread.sleep(400)

            scenario.onActivity {
                assertTrue("Lens stretches along a four-tab jump (peak scaleX $peakStretch)", peakStretch > 1.03f)
                assertTrue("Selected icon overshoots before settling (peak scale $peakPop)", peakPop > 1.03f)
                assertTrue("Selected label fades up into place (lowest alpha $lowestLabel)", lowestLabel < .95f)
                assertEquals("Lens lands round", 1f, lens().scaleX, .001f)
                assertEquals(1f, lens().scaleY, .001f)
                assertEquals(1f, lens().alpha, .001f)
                val icon = tabs[4].getChildAt(0)
                val label = tabs[4].getChildAt(1)
                assertEquals("Icon comes to rest", 1f, icon.scaleX, .001f)
                assertEquals(1f, icon.alpha, .001f)
                assertEquals("Label comes to rest", 0f, label.translationY, .001f)
                assertEquals(1f, label.alpha, .001f)
                tabs.take(4).forEach { tab ->
                    assertEquals("Unselected labels are untouched", 1f, tab.getChildAt(1).alpha, .001f)
                    assertEquals(1f, tab.getChildAt(0).scaleX, .001f)
                }
            }
        }
    }
}
