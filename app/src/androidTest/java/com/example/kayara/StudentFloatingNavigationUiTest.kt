package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Local navigation fixtures. No memberships, messages or AI requests are submitted. */
@RunWith(AndroidJUnit4::class)
class StudentFloatingNavigationUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun measure(root: View, width: Int, height: Int) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }
    private fun capture(root: View, name: String) {
        fun preDraw(view: View) {
            view.viewTreeObserver.dispatchOnPreDraw()
            if (view is ViewGroup) for (i in 0 until view.childCount) preDraw(view.getChildAt(i))
        }
        preDraw(root)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "student-floating-dock").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun floatingDockKeepsFiveControlsReachableAndHomeExploreRoutesSeparateFromJoining() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(320, 640, 1f), Triple(360, 800, 1f), Triple(375, 667, 2f), Triple(800, 1280, 1f), Triple(800, 360, 1.3f))) {
                scenario.onActivity { activity ->
                    activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val config = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                    val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                    val inflater = activity.layoutInflater.cloneInContext(context)
                    val root = inflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                    inflater.inflate(R.layout.fragment_student_dashboard, root.findViewById<ViewGroup>(R.id.fragmentContainer), true)
                    val list = root.findViewById<RecyclerView>(R.id.rvStudentFeed)
                    list.layoutManager = LinearLayoutManager(context); list.itemAnimator = null
                    var explore = 0; var join = 0
                    val home = StudentHomeContent(list, { explore++ }, {}, {}, {}, onJoinMore = { join++ })
                    list.adapter = ConcatAdapter(home.headerAdapter, home.footerAdapter, home.campusFeedHeadingAdapter, home.campusFeedFooterAdapter)
                    home.renderMemberships(emptyList(), StudentHomeLoadState.READY); home.renderFeed(StudentHomeLoadState.READY)
                    StudentPremiumUi.install(root); StudentFloatingNavigation.install(root)
                    val tabs = StudentTabs.ids.map { root.findViewById<ViewGroup>(it) }
                    StudentTabs.update(root, "profile")
                    val dp = context.resources.displayMetrics.density
                    repeat(3) {
                        measure(root, (width * dp).toInt(), (height * dp).toInt()); StudentPremiumUi.scene(root); StudentFloatingNavigation.update(root)
                    }
                    val dock = root.findViewById<View>(R.id.customBottomNav)
                    val navigation = root.findViewById<ViewGroup>(R.id.navItemsContainer)
                    val content = root.findViewById<View>(R.id.mainContentSurface)
                    assertEquals(5, navigation.childCount)
                    // Phones float a bottom dock over the content; widths of 600dp and up reserve a side rail.
                    if ((navigation as android.widget.LinearLayout).orientation == android.widget.LinearLayout.VERTICAL) {
                        assertTrue("Wide layouts reserve the rail beside the content", content.left >= dock.right)
                    } else {
                        assertTrue("Phones use a bottom dock", content.bottom > dock.top)
                        assertTrue("Scrolling content clears the dock", list.paddingBottom >= content.bottom - dock.top)
                        assertTrue(dock.width <= 520 * dp)
                    }
                    tabs.forEach { target ->
                        assertTrue("Five controls retain 48dp targets", target.width >= 48 * dp && target.height >= 48 * dp)
                        assertFalse(target.contentDescription.isNullOrBlank())
                        assertEquals("android.widget.Button", target.createAccessibilityNodeInfo().className.toString())
                    }
                    assertTrue(root.findViewById<View>(R.id.navProfile).isSelected)
                    assertNull("Ask Univia is available in Help instead of the dock", root.findViewById<View>(R.id.studentHomeAsk))
                    home.header.findViewById<View>(R.id.btnJoinOrgShortcut).performClick()
                    home.header.findViewById<View>(R.id.studentHomeJoinMore).performClick()
                    assertEquals(1, explore); assertEquals(1, join)
                    capture(root, "dock-${width}x$height-$scale")
                    dock.visibility = View.GONE; StudentFloatingNavigation.update(root)
                    assertEquals("Hidden navigation restores normal scrolling clearance", (20 * dp).toInt(), list.paddingBottom)
                    home.dispose(); list.adapter = null
                }
                instrumentation.waitForIdleSync()
            }
        }
    }

    @Test fun assistantActionsWorkFromTheSharedSheetWithoutChangingTheSelectedTab() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            val actions = mutableListOf<String>()
            scenario.onActivity { activity ->
                activity.supportFragmentManager.setFragmentResultListener(StudentAssistantSheet.RESULT, activity) { _, result -> actions.add(result.getString("action").orEmpty()) }
            }
            StudentAssistantAction.entries.forEach { action ->
                scenario.onActivity { activity -> StudentAssistantSheet().showNow(activity.supportFragmentManager, StudentAssistantSheet.TAG) }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val sheet = activity.supportFragmentManager.findFragmentByTag(StudentAssistantSheet.TAG) as StudentAssistantSheet
                    val button = sheet.requireView().findViewById<View>(action.viewId)
                    assertTrue(button.height >= 48 * activity.resources.displayMetrics.density)
                    if (action == StudentAssistantAction.MATCH) capture(sheet.requireView(), "assistant-sheet")
                    button.performClick()
                }
                instrumentation.waitForIdleSync()
            }
            assertEquals(StudentAssistantAction.entries.map { it.name }, actions)
        }
    }

    @Test fun conversationsOpenFullScreenWithOnlyTheirBackArrow() {
        // User request (2026-11-14): opening a conversation hides the dock and shows only a back icon.
        val context = instrumentation.targetContext
        val chat = android.content.Intent(context, ChatActivity::class.java)
        StudentStandaloneNavigation.mark(chat, "messages")
        assertFalse("Conversations get no dock", chat.getBooleanExtra(StudentStandaloneNavigation.ENABLED, false))
        val events = android.content.Intent(context, EventsActivity::class.java)
        StudentStandaloneNavigation.mark(events, "home")
        assertTrue("Other tool pages keep the dock", events.getBooleanExtra(StudentStandaloneNavigation.ENABLED, false))
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val body = activity.layoutInflater.inflate(R.layout.activity_chat, null)
                activity.setContentView(body); UniviaInsets.apply(activity)
                StudentStandaloneNavigation.install(activity)
                assertNull("No dock over a conversation", activity.findViewById<View>(R.id.customBottomNav))
                assertEquals(View.VISIBLE, body.findViewById<View>(R.id.btnChatBack).visibility)
                capture(activity.findViewById(android.R.id.content), "chat-full-screen")
            }
        }
    }
}
