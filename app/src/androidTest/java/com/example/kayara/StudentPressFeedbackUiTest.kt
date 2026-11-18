package com.example.kayara

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Hardware-window captures exercise the held ripple, not only software Drawable rendering. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 26)
class StudentPressFeedbackUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun capture(scenario: ActivityScenario<StudentLoginActivity>, name: String): Bitmap {
        lateinit var window: android.view.Window
        scenario.onActivity { window = it.window }
        return captureWindow(window, name)
    }
    private fun captureWindow(window: android.view.Window, name: String): Bitmap {
        lateinit var bitmap: Bitmap
        val ready = CountDownLatch(1)
        var result = -1
        instrumentation.runOnMainSync {
            val decor = window.decorView
            bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(window, bitmap, { result = it; ready.countDown() }, Handler(Looper.getMainLooper()))
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS)); assertEquals(PixelCopy.SUCCESS, result)
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "student-press-feedback").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    @Test fun heldFeedbackStaysInsideCircularAndRoundedSurfacesOnHardware() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            val controls = mutableListOf<View>()
            val positions = mutableListOf<Pair<Int, Int>>()
            scenario.onActivity { activity ->
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val dp = activity.resources.displayMetrics.density
                val root = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE)
                    setPadding((24 * dp).toInt(), (24 * dp).toInt(), (24 * dp).toInt(), (24 * dp).toInt())
                }
                val circle = FrameLayout(activity).apply {
                    background = StudentHomeSurface(dp, intArrayOf(Color.WHITE, Color.WHITE), 28f)
                    foreground = RippleDrawable(ColorStateList.valueOf(Color.BLACK), null, null)
                    isClickable = true; isFocusable = true
                }
                val pill = TextView(activity).apply {
                    text = "Explore"; gravity = android.view.Gravity.CENTER
                    background = RippleDrawable(ColorStateList.valueOf(Color.BLACK), StudentHomeSurface(dp, radius = 24f), null)
                    isClickable = true; isFocusable = true
                }
                val card = StudentHomeGlassCard(activity).apply {
                    foreground = RippleDrawable(ColorStateList.valueOf(Color.BLACK), null, null)
                    isClickable = true; isFocusable = true
                }
                val icon = ImageButton(activity).apply {
                    background = RippleDrawable(ColorStateList.valueOf(Color.BLACK), null, null)
                    contentDescription = "Local test icon"
                }
                controls.addAll(listOf(circle, pill, card, icon))
                listOf(Triple(circle, 56, 56), Triple(pill, 220, 48), Triple(card, 280, 96), Triple(icon, 48, 48)).forEach { (view, width, height) ->
                    root.addView(view, LinearLayout.LayoutParams((width * dp).toInt(), (height * dp).toInt()).apply { bottomMargin = (16 * dp).toInt() })
                }
                activity.setContentView(root); UniviaInsets.apply(activity); UniviaPressFeedback.install(root)
            }
            instrumentation.waitForIdleSync()
            val normal = capture(scenario, "rounded-controls-rest")
            scenario.onActivity {
                controls.forEach { control ->
                    val ripple = (control.foreground as? RippleDrawable) ?: control.background as RippleDrawable
                    val mask = ripple.findDrawableByLayerId(android.R.id.mask)
                    assertNotNull("Every native press highlight needs a shape mask", mask)
                    val bitmap = Bitmap.createBitmap(control.width, control.height, Bitmap.Config.ARGB_8888)
                    mask.setBounds(0, 0, control.width, control.height); mask.draw(Canvas(bitmap))
                    assertEquals("Rounded corners must stay outside the highlight", 0, Color.alpha(bitmap.getPixel(0, 0)))
                    assertEquals(255, Color.alpha(bitmap.getPixel(control.width / 2, control.height / 2)))
                    bitmap.recycle()
                    val location = IntArray(2); control.getLocationInWindow(location); positions.add(location[0] to location[1])
                    control.drawableHotspotChanged(control.width / 2f, control.height / 2f); control.isPressed = true
                }
            }
            Thread.sleep(400)
            val held = capture(scenario, "rounded-controls-held")
            fun difference(a: Int, b: Int) = maxOf(kotlin.math.abs(Color.red(a) - Color.red(b)), kotlin.math.abs(Color.green(a) - Color.green(b)), kotlin.math.abs(Color.blue(a) - Color.blue(b)))
            controls.forEachIndexed { index, control ->
                val (x, y) = positions[index]
                assertTrue("Holding must not paint a square in the corner", difference(normal.getPixel(x + 1, y + 1), held.getPixel(x + 1, y + 1)) <= 2)
                assertTrue("Press feedback stays visible inside the control", difference(normal.getPixel(x + control.width / 2, y + control.height * 3 / 4), held.getPixel(x + control.width / 2, y + control.height * 3 / 4)) > 2)
            }
            scenario.onActivity { controls.forEach { it.isPressed = false } }
            normal.recycle(); held.recycle()
        }
    }

    @Test fun fourApplicationCardsHaveBordersAndNeumorphicPressedStatesWithWorkingActions() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            val calls = mutableListOf<StudentHomeTool>()
            val layoutReady = CountDownLatch(1)
            lateinit var host: StudentLoginActivity
            lateinit var home: StudentHomeContent
            lateinit var list: RecyclerView
            scenario.onActivity { activity ->
                host = activity
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val root = activity.layoutInflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                activity.layoutInflater.inflate(R.layout.fragment_student_dashboard, root.findViewById<ViewGroup>(R.id.fragmentContainer), true)
                list = root.findViewById(R.id.rvStudentFeed)
                list.layoutManager = LinearLayoutManager(activity); list.itemAnimator = null
                home = StudentHomeContent(list, {}, {}, {}, {}, { calls.add(it) })
                list.adapter = ConcatAdapter(home.headerAdapter, home.footerAdapter, home.campusFeedHeadingAdapter, home.campusFeedFooterAdapter)
                home.renderMemberships(emptyList(), StudentHomeLoadState.READY); home.renderFeed(StudentHomeLoadState.READY)
                root.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                    if (right > left && bottom > top) layoutReady.countDown()
                }
                activity.setContentView(root); StudentPremiumUi.install(root); StudentPremiumUi.scene(root); UniviaInsets.apply(activity)
                StudentFloatingNavigation.install(root)
            }
            assertTrue("Application layout must appear within five seconds", layoutReady.await(5, TimeUnit.SECONDS))
            val frameReady = CountDownLatch(1)
            instrumentation.runOnMainSync {
                val activity = host
                val position = IntArray(2); home.header.findViewById<View>(R.id.studentHomeTools).getLocationInWindow(position)
                val listPosition = IntArray(2); list.getLocationInWindow(listPosition)
                list.scrollBy(0, position[1] - listPosition[1] - (64 * activity.resources.displayMetrics.density).toInt())
                // Home builds every tool except Events (StudentHomeContent.buildTools), as StudentHomeReferenceUiTest checks.
                val shown = StudentHomeTool.entries.filter { it != StudentHomeTool.EVENTS }
                shown.forEach { tool ->
                    val card = home.header.findViewById<View>(tool.viewId)
                    // Approved redesign: tools are the kit's raised tiles (a ripple over the raised surface).
                    val surface = (card.background as? android.graphics.drawable.RippleDrawable)?.getDrawable(0) ?: card.background
                    assertTrue(surface is CoordinatorSurface)
                    assertTrue(card.isEnabled); card.performClick()
                    surface.state = intArrayOf(android.R.attr.state_enabled)
                    val rest = Bitmap.createBitmap(card.width, card.height, Bitmap.Config.ARGB_8888).also { surface.draw(Canvas(it)) }
                    surface.state = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed)
                    val pressed = Bitmap.createBitmap(card.width, card.height, Bitmap.Config.ARGB_8888).also { surface.draw(Canvas(it)) }
                    assertFalse("Pressed cards sink into the surface", rest.sameAs(pressed))
                    rest.recycle(); pressed.recycle(); card.refreshDrawableState()
                }
                assertEquals(shown, calls)
                activity.window.decorView.postOnAnimation { frameReady.countDown() }
            }
            // Await the next frame with a deadline before capturing the hardware window.
            assertTrue("Application cards must render within five seconds", frameReady.await(5, TimeUnit.SECONDS))
            captureWindow(host.window, "applications-rest").recycle()
            instrumentation.runOnMainSync { home.header.findViewById<View>(R.id.studentToolForms).isPressed = true }
            Thread.sleep(120)
            captureWindow(host.window, "applications-held").recycle()
            instrumentation.runOnMainSync {
                home.header.findViewById<View>(R.id.studentToolForms).isPressed = false
                home.dispose(); list.adapter = null
                host.setContentView(FrameLayout(host))
            }
        }
    }
}
