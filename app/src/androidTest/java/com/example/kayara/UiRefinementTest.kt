package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Local rendering and input checks only; never submits credentials or changes server data. */
@RunWith(AndroidJUnit4::class)
class UiRefinementTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun configuredContext(activity: android.app.Activity, configuration: Configuration): ContextThemeWrapper {
        val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply {
            applyOverrideConfiguration(configuration)
        }
        val activityRipple = android.util.TypedValue()
        val configuredRipple = android.util.TypedValue()
        activity.theme.resolveAttribute(androidx.appcompat.R.attr.selectableItemBackground, activityRipple, true)
        val resolved = context.theme.resolveAttribute(androidx.appcompat.R.attr.selectableItemBackground, configuredRipple, true)
        assertTrue("Configured theme must resolve ripple: activity=$activityRipple configured=$configuredRipple",
            resolved && configuredRipple.type != android.util.TypedValue.TYPE_ATTRIBUTE)
        return context
    }

    private fun draw(view: View): Bitmap = Bitmap.createBitmap(view.width, view.height,
        Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private fun capture(view: View, name: String) {
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null),
            "ui-refinement").apply { mkdirs() }
        val bitmap = draw(view)
        File(directory, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val geometry = StringBuilder()
        fun record(child: View, depth: Int) {
            val id = if (child.id == View.NO_ID) "" else
                runCatching { child.resources.getResourceEntryName(child.id) }.getOrDefault("")
            geometry.append(" ".repeat(depth)).append(child.javaClass.simpleName)
                .append(" #").append(id).append(" ").append(child.left).append(',').append(child.top)
                .append(' ').append(child.width).append('x').append(child.height)
                .append(" visibility=").append(child.visibility).append('\n')
            if (child is ViewGroup) for (index in 0 until child.childCount) record(child.getChildAt(index), depth + 1)
        }
        record(view, 0)
        File(directory, "$name-layout.txt").writeText(geometry.toString())
        bitmap.recycle()
    }

    private fun measure(view: View, width: Int, height: Int? = null) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            if (height == null) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            else View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    @Test fun compactDashboardsKeepContentAboveAccessibleNavigation() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            for ((widthDp, heightDp, fontScale) in listOf(
                Triple(360, 640, 1f), Triple(360, 640, 1.3f),
                Triple(800, 1280, 1f), Triple(800, 360, 1.3f))) {
                for ((layout, body, name) in listOf(
                    Triple(R.layout.activity_student_dashboard, R.layout.fragment_student_dashboard, "student"),
                    Triple(R.layout.activity_super_admin_dashboard, R.layout.fragment_dashboard, "coordinator"))) {
                    scenario.onActivity { activity ->
                        activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        val config = Configuration(activity.resources.configuration).apply {
                            this.fontScale = fontScale
                            screenWidthDp = widthDp
                            screenHeightDp = heightDp
                        }
                        val context = configuredContext(activity, config)
                        val inflater = activity.layoutInflater.cloneInContext(context)
                        val dp = context.resources.displayMetrics.density
                        val root = inflater.inflate(layout, null) as ViewGroup
                        inflater.inflate(body, root.findViewById<ViewGroup>(R.id.fragmentContainer), true)
                        measure(root, (widthDp * dp).toInt(), (heightDp * dp).toInt())
                        val nav = root.findViewById<ViewGroup>(R.id.navItemsContainer)
                        val tabs = (0 until nav.childCount).map { nav.getChildAt(it) as ViewGroup }.filter { it.id != R.id.studentHomeAsk }
                        val icons = tabs.map { it.getChildAt(0) as ImageView }
                        val labels = tabs.map { it.getChildAt(1) as TextView }
                        UniviaNavigation.update(icons, labels, 0)
                        measure(root, (widthDp * dp).toInt(), (heightDp * dp).toInt())
                        if (name == "student") { StudentFloatingNavigation.install(root); StudentPremiumUi.scene(root); StudentFloatingNavigation.update(root) }
                        if (name == "coordinator") { CoordinatorUi.selectNav(root,0);StudentFloatingNavigation.install(root);StudentFloatingNavigation.update(root) }
                        capture(root, "$name-${widthDp}x${heightDp}dp-${fontScale}")
                        if (name == "manager") { OrganizationWorkspaceNavigation.select(root,0);StudentFloatingNavigation.install(root);StudentFloatingNavigation.update(root) }
                        if (name == "manager" && widthDp == 360 && fontScale == 1.3f) {
                            val members = tabs.first { it.id == R.id.mgrNavApplications }.getChildAt(1) as TextView
                            assertEquals("Applications navigation label must fit", 1, members.lineCount)
                        }
                        val content = root.findViewById<View>(R.id.mainContentSurface)
                        val bottom = root.findViewById<View>(R.id.customBottomNav)
                        if (name in setOf("student","coordinator","manager")) assertTrue("The $name dock floats over its content", content.bottom > bottom.top)
                        else assertTrue("$name content must end above navigation", content.bottom <= bottom.top)
                        assertTrue("$name ${widthDp}x${heightDp}dp scale=$fontScale fragment must retain usable space",
                            root.findViewById<View>(R.id.fragmentContainer).height >= 70 * dp)
                        tabs.forEachIndexed { index, tab ->
                            assertTrue("$name navigation target too small", tab.height >= 48 * dp)
                            assertTrue("$name tab must be focusable", tab.isFocusable)
                            assertFalse("$name tab needs a spoken label", tab.contentDescription.isNullOrBlank())
                            val node = tab.createAccessibilityNodeInfo()
                            assertEquals("android.widget.Button", node.className.toString())
                            assertEquals(index == 0, node.isSelected)
                            assertNotNull(node.collectionItemInfo)
                            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, icons[index].importantForAccessibility)
                            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, labels[index].importantForAccessibility)
                        }
                    }
                    // Yield between renders so focus/input events never wait behind the whole matrix.
                    instrumentation.waitForIdleSync()
                }
            }
        }
    }

    @Test fun discoverySearchAndFilterActionStayReachableAtLargeText() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val config = Configuration(activity.resources.configuration).apply {
                    fontScale = 1.3f
                    screenWidthDp = 360
                    screenHeightDp = 640
                }
                val context = configuredContext(activity, config)
                val dp = context.resources.displayMetrics.density
                val root = activity.layoutInflater.cloneInContext(context).inflate(R.layout.fragment_browse_orgs, null)
                measure(root, (360 * dp).toInt(), (640 * dp).toInt())
                assertTrue(root.findViewById<View>(R.id.etSearchOrgStudent).height >= 48 * dp)
                // Membership filters now open from the named Filter button; former chips are compatibility IDs.
                val filter=root.findViewById<View>(R.id.showcaseOrganizationFilter)
                assertTrue(filter.isClickable && filter.isFocusable)
                assertTrue(filter.height>=48*dp && filter.width>=48*dp)
                assertEquals("Filter organizations",filter.contentDescription.toString())
                assertTrue(filter.right<=root.width)
                capture(root, "discovery-360x640dp-1.3")
            }
        }
    }

    @Test fun feedRowsKeepLongContentAndActionsInsideTheCard() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val config = Configuration(activity.resources.configuration).apply { fontScale = 1.3f }
                val context = configuredContext(activity, config)
                val dp = context.resources.displayMetrics.density
                for ((layout, name) in listOf(R.layout.item_feed_text_post to "text",
                    R.layout.item_feed_photo_post to "photo")) {
                    val card = activity.layoutInflater.cloneInContext(context).inflate(layout, null) as NeoCardView
                    card.findViewById<TextView>(R.id.tvPosterName).text =
                        "BISU Balilihan Campus Student Technology and Community Volunteers Organization"
                    card.findViewById<TextView>(if (name == "text") R.id.tvTextContent else R.id.tvCaption).text =
                        "Campus organization updates and application details. ".repeat(30)
                    listOf(R.id.tvLikeCount, R.id.tvCommentCount, R.id.tvShareCount).forEach {
                        card.findViewById<TextView>(it).text = "9,999"
                    }
                    card.findViewById<View>(R.id.tvSeeMore).visibility = View.VISIBLE
                    measure(card, (320 * dp).toInt())
                    val actions = listOf(R.id.btnLike, R.id.btnComment, R.id.btnShare)
                        .map { card.findViewById<ViewGroup>(it) }
                    assertTrue(actions.maxOf { it.width } - actions.minOf { it.width } <= 1)
                    actions.forEach { action ->
                        assertTrue(action.height >= 48 * dp)
                        assertTrue(action.width >= 48 * dp)
                        for (index in 0 until action.childCount) {
                            val child = action.getChildAt(index)
                            assertTrue("$name action content overflows", child.left >= 0 && child.right <= action.width)
                        }
                    }
                    assertTrue(card.findViewById<View>(R.id.tvSeeMore).height >= 48 * dp)
                    assertEquals(16 * dp, card.radius, 0.1f)
                    capture(card, "feed-$name-320dp-1.3")
                }
            }
        }
    }

    @Test fun runtimeCardShapeAndInteractionStatesRemainDistinct() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val card = activity.layoutInflater.inflate(R.layout.item_feed_text_post, null) as NeoCardView
                val dp = activity.resources.displayMetrics.density
                measure(card, (320 * dp).toInt())
                assertEquals(16 * dp, card.radius, 0.1f)
                val background = card.background
                background.state = intArrayOf(android.R.attr.state_enabled)
                val original = draw(card)
                card.radius = 4 * dp
                val square = draw(card)
                assertFalse("Runtime corner change must affect rendering", original.sameAs(square))
                original.recycle(); square.recycle()
                background.state = intArrayOf(android.R.attr.state_enabled)
                val resting = draw(card)
                background.state = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_focused)
                val focused = draw(card)
                background.state = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_selected)
                val selected = draw(card)
                background.state = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed)
                val pressed = draw(card)
                background.state = intArrayOf()
                val disabled = draw(card)
                assertFalse("Focus needs visible feedback", resting.sameAs(focused))
                assertFalse("Selection must differ from focus", focused.sameAs(selected))
                assertFalse("Press needs visible feedback", resting.sameAs(pressed))
                assertFalse("Disabled state needs visible feedback", resting.sameAs(disabled))
                listOf(resting, focused, selected, pressed, disabled).forEach { it.recycle() }
            }
        }
    }

    @Test fun signInExposesButtonRolesAndPasswordVisibilityWithoutSubmitting() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val identity = activity.findViewById<EditText>(R.id.etUsername)
                val password = activity.findViewById<EditText>(R.id.etPassword)
                val toggle = activity.findViewById<View>(R.id.btnTogglePassword)
                val submit = activity.findViewById<View>(R.id.btnLogin)
                assertEquals("android.widget.Button", submit.createAccessibilityNodeInfo().className.toString())
                assertEquals(EditorInfo.IME_ACTION_DONE, password.imeOptions and EditorInfo.IME_MASK_ACTION)
                assertEquals(activity.getString(R.string.ui_show_password), toggle.contentDescription.toString())
                toggle.performClick()
                assertEquals(activity.getString(R.string.ui_hide_password), toggle.contentDescription.toString())
                identity.setText(""); password.setText("")
                submit.performClick()
                assertTrue(identity.hasFocus())
                val error = activity.findViewById<TextView>(R.id.tvError)
                assertEquals(View.VISIBLE, error.visibility)
                assertFalse(error.text.isBlank())
                assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, error.accessibilityLiveRegion)
            }
        }
    }

    @Test fun signInFitsTheViewportWithoutScrollingIncludingValidationAndLargeText() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(360, 800, 1f), Triple(360, 640, 1f),
                Triple(360, 640, 1.3f), Triple(360, 800, 2f), Triple(800, 1280, 1f))) {
                scenario.onActivity { activity ->
                    val config = Configuration(activity.resources.configuration).apply {
                        screenWidthDp = width; screenHeightDp = height; fontScale = scale
                    }
                    val context = configuredContext(activity, config)
                    val root = activity.layoutInflater.cloneInContext(context).inflate(R.layout.activity_student_login, null) as ViewGroup
                    val dp = context.resources.displayMetrics.density
                    root.setPadding(0, (32 * dp).toInt(), 0, (44 * dp).toInt())
                    fun checkBounds() {
                        measure(root, (width * dp).toInt(), (height * dp).toInt())
                        for (id in listOf(R.id.etUsername, R.id.etPassword, R.id.forgotPassword, R.id.btnLogin, R.id.loginGoogle, R.id.tvGoToSignUp)) {
                            val view = root.findViewById<View>(id)
                            val bounds = android.graphics.Rect(0, 0, view.width, view.height)
                            root.offsetDescendantRectToMyCoords(view, bounds)
                            assertEquals("Login action hidden at ${width}x$height/$scale: $id", View.VISIBLE, view.visibility)
                            assertTrue("Login control clipped at ${width}x$height/$scale: $id $bounds", bounds.top >= root.paddingTop && bounds.bottom <= root.height - root.paddingBottom)
                            assertTrue("Touch target too short at ${width}x$height/$scale: ${context.resources.getResourceEntryName(id)} ${view.height / dp}dp", view.height >= 48 * dp)
                        }
                        assertFalse(root.canScrollVertically(1) || root.canScrollVertically(-1))
                        val scroll = root.findViewById<View>(R.id.loginScroll)
                        assertFalse(scroll.canScrollVertically(1) || scroll.canScrollVertically(-1))
                    }
                    checkBounds()
                    if (width == 360 && height == 800 && scale == 1f) {
                        val logos = root.findViewById<View>(R.id.loginLogos)
                        assertEquals("Logos move down by 8dp from their previous 12dp inset", (20 * dp).toInt(), logos.top)
                    }
                    capture(root, "login-fit-${width}x$height-$scale")
                    root.findViewById<TextView>(R.id.tvError).apply {
                        text = context.getString(R.string.auth_invalid_details); visibility = View.VISIBLE
                    }
                    checkBounds()
                    capture(root, "login-fit-error-${width}x$height-$scale")
                }
            }
        }
    }

    @Test fun signInScrollsAboveKeyboardWithoutResizingFields() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            instrumentation.waitForIdleSync()
            val ids = listOf(R.id.loginContent, R.id.loginBrand, R.id.loginHeading, R.id.loginCard,
                R.id.loginForm, R.id.etUsername, R.id.etPassword, R.id.btnLogin, R.id.loginGoogle, R.id.tvGoToSignUp)
            fun bounds(root: ViewGroup, id: Int): android.graphics.Rect {
                val view = root.findViewById<View>(id)
                return android.graphics.Rect(0, 0, view.width, view.height).also {
                    root.offsetDescendantRectToMyCoords(view, it)
                }
            }
            fun waitForKeyboard(visible: Boolean) {
                val deadline = android.os.SystemClock.uptimeMillis() + 5000
                var matched = false
                while (!matched && android.os.SystemClock.uptimeMillis() < deadline) {
                    scenario.onActivity {
                        matched = androidx.core.view.ViewCompat.getRootWindowInsets(it.findViewById(R.id.loginScene))
                            ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == visible
                    }
                    if (!matched) android.os.SystemClock.sleep(100)
                }
                assertTrue("Keyboard visibility must become $visible", matched)
                instrumentation.waitForIdleSync()
            }
            var baseline = emptyMap<Int, android.graphics.Rect>()
            var visibility = emptyMap<Int, Int>()
            var paddingBottom = 0
            scenario.onActivity { activity ->
                val root = activity.findViewById<ViewGroup>(R.id.loginScene)
                baseline = ids.associateWith { bounds(root.findViewById(R.id.loginContent), it) }
                visibility = ids.associateWith { root.findViewById<View>(it).visibility }
                paddingBottom = root.paddingBottom
                capture(activity.window.decorView, "login-before-keyboard")
            }
            for (id in listOf(R.id.etUsername, R.id.etPassword)) {
                androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(id))
                    .perform(androidx.test.espresso.action.ViewActions.scrollTo(),
                        androidx.test.espresso.action.ViewActions.click(),
                        androidx.test.espresso.action.ViewActions.typeText("local-check"))
                waitForKeyboard(true)
                scenario.onActivity { activity ->
                    val root = activity.findViewById<ViewGroup>(R.id.loginScene)
                    ids.forEach { control ->
                        assertEquals("Typing must preserve login geometry: $control", baseline[control], bounds(root.findViewById(R.id.loginContent), control))
                        assertEquals("Typing must not hide login controls: $control", visibility[control], root.findViewById<View>(control).visibility)
                    }
                    assertTrue("The scroll viewport must leave room for the keyboard", root.paddingBottom > paddingBottom)
                    val field = root.findViewById<EditText>(id)
                    val position = IntArray(2).also { field.getLocationOnScreen(it) }
                    val visibleWindow = android.graphics.Rect().also { root.getWindowVisibleDisplayFrame(it) }
                    assertTrue("The focused field must stay above the keyboard", position[1] + field.height <= visibleWindow.bottom)
                    assertEquals("local-check", field.text.toString())
                    capture(activity.window.decorView, if (id == R.id.etUsername) "login-typing-identity" else "login-typing-password")
                }
                androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.loginScroll))
                    .perform(androidx.test.espresso.action.ViewActions.swipeUp())
                androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.tvGoToSignUp))
                    .perform(androidx.test.espresso.action.ViewActions.scrollTo())
                    .check(androidx.test.espresso.assertion.ViewAssertions.matches(
                        androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed()))
                waitForKeyboard(true)
                scenario.onActivity { activity ->
                    val scroll = activity.findViewById<android.widget.ScrollView>(R.id.loginScroll)
                    assertTrue("Bottom actions must be reachable by scrolling with the keyboard open", scroll.scrollY > 0)
                    val bottomAction = activity.findViewById<View>(R.id.tvGoToSignUp)
                    val position = IntArray(2).also { bottomAction.getLocationOnScreen(it) }
                    val visibleWindow = android.graphics.Rect().also { scroll.getWindowVisibleDisplayFrame(it) }
                    assertTrue("Create account must be above the keyboard", position[1] + bottomAction.height <= visibleWindow.bottom)
                }
            }
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
            val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "ui-refinement").apply { mkdirs() }
            File(folder, "login-keyboard-window.png").outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            screenshot.recycle()
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            waitForKeyboard(false)
            scenario.onActivity {
                val root = it.findViewById<ViewGroup>(R.id.loginScene)
                ids.forEach { id -> assertEquals("Dismissal must preserve login geometry: $id", baseline[id], bounds(root.findViewById(R.id.loginContent), id)) }
                assertEquals(paddingBottom, root.paddingBottom)
                assertEquals("Dismissal must restore the unscrolled page", 0, root.findViewById<View>(R.id.loginScroll).scrollY)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.loginGoogle).visibility)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.tvGoToSignUp).visibility)
                capture(it.window.decorView, "login-keyboard-dismissed")
            }
            // Done dismisses the keyboard and exposes validation without submitting credentials.
            scenario.onActivity { it.findViewById<EditText>(R.id.etUsername).setText("") }
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.etPassword))
                .perform(androidx.test.espresso.action.ViewActions.click(),
                    androidx.test.espresso.action.ViewActions.pressImeActionButton())
            waitForKeyboard(false)
            scenario.onActivity { assertEquals(View.VISIBLE, it.findViewById<View>(R.id.tvError).visibility) }
        }
    }
}
