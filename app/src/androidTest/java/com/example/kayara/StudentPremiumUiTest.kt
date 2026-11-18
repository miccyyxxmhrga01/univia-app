package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Local native rendering only. No authentication, uploads or membership submissions. */
@RunWith(AndroidJUnit4::class)
class StudentPremiumUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun measure(root: View, width: Int, height: Int) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }

    private fun capture(root: View, name: String) {
        fun preDraw(view: View) {
            view.viewTreeObserver.dispatchOnPreDraw()
            if (view is ViewGroup) for (i in 0 until view.childCount) preDraw(view.getChildAt(i))
        }
        // Detached Views keep separate observers; single-line text resolves its scroll on pre-draw.
        preDraw(root)
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "student-premium-review").apply { mkdirs() }
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun studentDestinationsKeepControlsReadableAcrossNativeConfigurations() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(360, 640, 1f), Triple(360, 640, 1.3f), Triple(375, 667, 2f),
                Triple(800, 1280, 1f), Triple(800, 360, 1.3f))) {
                for ((page, layout, selected) in listOf(
                    Triple("directory", R.layout.fragment_browse_orgs, 1),
                    Triple("alerts", 0, -1),
                    Triple("profile", 0, 4))) {
                    scenario.onActivity { activity ->
                        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        val config = Configuration(activity.resources.configuration).apply {
                            screenWidthDp = width; screenHeightDp = height; fontScale = scale
                            // The app deliberately retains its light branded surface in system night mode.
                            if (width == 800 && height == 360) uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
                        }
                        val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                        val inflater = activity.layoutInflater.cloneInContext(context)
                        val dp = context.resources.displayMetrics.density
                        val root = inflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                        val content = root.findViewById<ViewGroup>(R.id.fragmentContainer)
                        // The Student Profile tab is built in code from the shared AccountScreens layout.
                        // Notifications is the shared NotificationScreens page (empty here: "You're all caught up").
                        val body = when (page) {
                            "profile" -> ProfileFixtures.studentProfile(context, "Alexandra Marie Santos").first
                            "alerts" -> NotificationFixtures.page(context, emptyList()).first
                            else -> inflater.inflate(layout, content, false)
                        }
                        content.addView(body)
                        StudentPremiumUi.install(root)
                        when (page) {
                            "directory" -> {
                                body.findViewById<View>(R.id.studentExploreState).visibility = View.GONE
                                body.findViewById<RecyclerView>(R.id.rvBrowseOrgs).apply {
                                    layoutManager = LinearLayoutManager(context)
                                    adapter = BrowseOrgAdapter(listOf(
                                        OrganizationModel(orgName = "Student Technology and Community Innovation Society", shortCode = "TC", memberCount = 24, category = "joined"),
                                        OrganizationModel(orgName = "Campus Volunteers", shortCode = "CV", memberCount = 18, category = "pending")), {}, {})
                                }
                                body.findViewById<View>(R.id.chipAllStudentOrgs).isSelected = true
                            }
                        }
                        val nav = root.findViewById<ViewGroup>(R.id.navItemsContainer)
                        val tabs = (0 until nav.childCount).map { nav.getChildAt(it) as ViewGroup }.filter { it.id != R.id.studentHomeAsk }
                        root.findViewById<View>(R.id.studentNotificationsButton).isSelected = selected == -1
                        UniviaNavigation.update(tabs.map { it.getChildAt(0) as ImageView }, tabs.map { it.getChildAt(1) as TextView }, selected)
                        measure(root, (width * dp).toInt(), (height * dp).toInt())
                        StudentFloatingNavigation.install(root); StudentPremiumUi.scene(root); StudentFloatingNavigation.update(root)
                        measure(root, (width * dp).toInt(), (height * dp).toInt())
                        // Recycled/dynamically attached children must receive the same student material.
                        assertTrue(root.background is StudentBackdropDrawable)
                        assertEquals(StudentGlassDrawable.NAVIGATION, (root.findViewById<View>(R.id.customBottomNav).background as StudentGlassDrawable).kind)
                        if (selected >= 0) assertTrue(tabs[selected].isSelected)
                        else assertTrue("Notifications no longer select a bottom destination", tabs.none { it.isSelected })
                        val header = root.findViewById<ViewGroup>(R.id.headerLayout)
                        assertEquals(if (page == "directory") 3 else 2, (0 until header.childCount).count { header.getChildAt(it).visibility == View.VISIBLE })
                        tabs.forEach { tab ->
                            val label = tab.getChildAt(1) as TextView
                            assertEquals("Navigation shows its destination label", View.VISIBLE, label.visibility)
                            assertTrue(tab.width >= 48 * dp && tab.height >= 48 * dp)
                            assertFalse("Navigation retains its spoken name", tab.contentDescription.isNullOrBlank())
                        }
                        val targets = when (page) {
                            "directory" -> listOf(R.id.etSearchOrgStudent, R.id.showcaseDirectoryBell, R.id.showcaseOrganizationFilter, R.id.btnSmartMatch)
                            "profile" -> listOf(R.id.accountEditProfile, R.id.accountSettings, R.id.accountSignOut)
                            else -> emptyList()
                        }
                        targets.forEach { id -> assertTrue("$page ${context.resources.getResourceEntryName(id)} at $width/$scale must be at least 48dp; actual ${body.findViewById<View>(id).height / dp}dp", body.findViewById<View>(id).height >= 48 * dp) }
                        capture(root, "$page-${width}x$height-$scale")
                    }
                    instrumentation.waitForIdleSync()
                }
            }
        }
    }

    @Test fun glassIsTranslucentAndInteractionStatesStayDistinct() {
        val resources = instrumentation.targetContext.resources
        val glass = StudentGlassDrawable(resources)
        glass.setBounds(0, 0, 240, 140)
        fun draw(state: IntArray): Bitmap {
            glass.state = state
            return Bitmap.createBitmap(240, 140, Bitmap.Config.ARGB_8888).also { glass.draw(Canvas(it)) }
        }
        val rest = draw(intArrayOf(android.R.attr.state_enabled))
        assertTrue("Panel must transmit the backdrop", Color.alpha(rest.getPixel(120, 70)) in 80..200)
        val pressed = draw(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed))
        assertFalse(rest.sameAs(pressed))
        val focused = draw(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_focused))
        assertFalse(rest.sameAs(focused))
        val disabled = draw(intArrayOf())
        assertTrue(Color.alpha(disabled.getPixel(120, 70)) < Color.alpha(rest.getPixel(120, 70)))
        listOf(rest, pressed, focused, disabled).forEach { it.recycle() }
        // Check the darkest diffuse backdrop as well as white; text never depends on a blur for contrast.
        val backgrounds = listOf(Color.WHITE, Color.rgb(198, 213, 239))
        for (id in listOf(R.color.student_ink, R.color.student_secondary, R.color.student_accent)) {
            val color = resources.getColor(id, null)
            backgrounds.forEach { background -> assertTrue("Student text contrast must be at least 4.5:1", ColorUtils.calculateContrast(color, background) >= 4.5) }
        }
        for (id in listOf(R.color.student_primary_start, R.color.student_primary_end)) {
            assertTrue(ColorUtils.calculateContrast(Color.WHITE, resources.getColor(id, null)) >= 4.5)
        }
    }

    @Test fun navigationHoverAndCancelledPressReturnToRestWithoutChangingTheTab() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var item: StudentNavItem
            var clicks = 0
            scenario.onActivity { activity ->
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val root = activity.layoutInflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                StudentPremiumUi.install(root)
                activity.setContentView(root)
                UniviaInsets.apply(activity)
                item = root.findViewById(R.id.navOrgs)
                item.setOnClickListener { clicks++ }
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                val event = android.view.MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_HOVER_ENTER, 10f, 10f, 0)
                event.source = android.view.InputDevice.SOURCE_MOUSE
                item.onHoverEvent(event)
                event.recycle()
            }
            Thread.sleep(220)
            scenario.onActivity {
                assertEquals("Pointer feedback keeps the dock baseline stable", 0f, item.getChildAt(0).translationY, .01f)
                assertEquals(1.02f, item.getChildAt(0).scaleX, .01f)
                assertEquals("Hover does not navigate", 0, clicks)
                val exit = android.view.MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_HOVER_EXIT, 10f, 10f, 0)
                exit.source = android.view.InputDevice.SOURCE_MOUSE
                item.onHoverEvent(exit); exit.recycle()
                // Interrupt the return with a press, then a cancellation (scroll/gesture interruption).
                item.isPressed = true
                val cancel = android.view.MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_CANCEL, 10f, 10f, 0)
                item.onTouchEvent(cancel); cancel.recycle()
            }
            Thread.sleep(220)
            scenario.onActivity {
                assertEquals(0f, item.getChildAt(0).translationY, .01f)
                assertEquals(1f, item.getChildAt(0).scaleX, .01f)
                assertEquals("Cancelled gestures never activate a destination", 0, clicks)
                item.performClick()
                assertEquals(1, clicks)
            }
        }
    }

    @Test fun touchCompressesTheIconAndCancelledPressRestoresItsSelectedPose() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var item: StudentNavItem
            var clicks = 0
            scenario.onActivity { activity ->
                val root = activity.layoutInflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                StudentPremiumUi.install(root)
                activity.setContentView(root)
                UniviaInsets.apply(activity)
                item = root.findViewById(R.id.navHome)
                item.isSelected = true
                item.setOnClickListener { clicks++ }
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                val press = android.view.MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(),
                    android.view.MotionEvent.ACTION_DOWN, item.width / 2f, item.height / 2f, 0)
                item.onTouchEvent(press)
                press.recycle()
            }
            Thread.sleep(220)
            scenario.onActivity {
                val density = item.resources.displayMetrics.density
                assertEquals("Touch keeps the dock baseline stable", 0f, item.getChildAt(0).translationY, .1f)
                assertEquals(.96f, item.getChildAt(0).scaleX, .01f)
                val cancel = android.view.MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(),
                    android.view.MotionEvent.ACTION_CANCEL, 10f, 10f, 0)
                item.onTouchEvent(cancel)
                cancel.recycle()
            }
            Thread.sleep(220)
            scenario.onActivity {
                assertEquals(0f, item.getChildAt(0).translationY, .1f)
                assertEquals(1f, item.getChildAt(0).scaleX, .01f)
                assertTrue(item.isSelected)
                assertEquals("Cancellation must not activate a destination", 0, clicks)
            }
        }
    }

    @Test fun glassLensSettlesOnTheLatestTabAndKeyboardSelectionIsImmediate() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var root: ViewGroup
            lateinit var nav: StudentGlassNavigation
            lateinit var tabs: List<ViewGroup>
            fun select(position: Int) {
                UniviaNavigation.update(tabs.map { it.getChildAt(0) as ImageView },
                    tabs.map { it.getChildAt(1) as TextView }, position)
                StudentPremiumUi.apply(root)
            }
            fun assertLensAt(position: Int) {
                val indicator = root.findViewById<View>(R.id.studentDockIndicator)
                val tab = tabs[position]
                assertEquals("Selection covers the current destination", tab.width, indicator.width)
                assertEquals(nav.left + tab.left + tab.width / 2f, indicator.x + indicator.width / 2f, 1f)
                assertEquals(1f, indicator.alpha)

            }
            scenario.onActivity { activity ->
                root = activity.layoutInflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                StudentPremiumUi.install(root)
                activity.setContentView(root)
                UniviaInsets.apply(activity)
                nav = root.findViewById(R.id.navItemsContainer)
                tabs = (0 until nav.childCount).map { nav.getChildAt(it) as ViewGroup }.filter { it.id != R.id.studentHomeAsk }
                tabs.forEachIndexed { index, tab -> tab.setOnClickListener { select(index) } }
                select(0)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { select(1) }
            Thread.sleep(45)
            scenario.onActivity { select(4) }
            Thread.sleep(280)
            scenario.onActivity {
                assertEquals(listOf(false, false, false, false, true), tabs.map { it.isSelected })
                assertLensAt(4)
                capture(root, "glass-dock-profile")
                val home = tabs[0]
                home.isFocusableInTouchMode = true
                assertTrue(home.requestFocus())
                home.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER))
                home.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_ENTER))
                assertTrue("Keyboard selection does not wait for a transition", home.isSelected)
                assertLensAt(0)
                select(-1)
                assertTrue("Header Notifications clears dock selection", tabs.none { it.isSelected })
            }
        }
    }
}
