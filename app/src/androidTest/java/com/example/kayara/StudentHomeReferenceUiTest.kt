package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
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

/** Supplied-artwork reference fixture; sample memberships/posts never leave the test process. */
@RunWith(AndroidJUnit4::class)
class StudentHomeReferenceUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun measure(view: View, width: Int, height: Int? = null) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            if (height == null) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            else View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }
    private fun capture(view: View, name: String) {
        fun preDraw(child: View) {
            child.viewTreeObserver.dispatchOnPreDraw()
            if (child is ViewGroup) for (i in 0 until child.childCount) preDraw(child.getChildAt(i))
        }
        preDraw(view)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(view.context.getColor(R.color.home_canvas))
        canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
        view.draw(canvas)
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "student-home-reference").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun suppliedArtworkAndCampusToolsRemainUsableAtPhoneTabletAndLargeTextSizes() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(393, 800, 1f), Triple(360, 800, 1f),
                Triple(360, 640, 1.3f), Triple(375, 667, 2f), Triple(800, 1280, 1f))) {
                scenario.onActivity { activity ->
                    activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val config = Configuration(activity.resources.configuration).apply {
                        screenWidthDp = width; screenHeightDp = height; fontScale = scale
                    }
                    val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                    val inflater = activity.layoutInflater.cloneInContext(context)
                    val root = inflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                    inflater.inflate(R.layout.fragment_student_dashboard, root.findViewById<ViewGroup>(R.id.fragmentContainer), true)
                    val list = root.findViewById<RecyclerView>(R.id.rvStudentFeed)
                    list.layoutManager = LinearLayoutManager(context)
                    var explore = 0
                    var selected = ""
                    val tools = mutableListOf<StudentHomeTool>()
                    val updates = mutableListOf<String?>()
                    val home = StudentHomeContent(list, { explore++ }, { selected = it.organizationId }, {}, {},
                        { tools.add(it) }, { updates.add(it) })
                    list.adapter = ConcatAdapter(home.headerAdapter, home.footerAdapter, home.campusFeedHeadingAdapter, home.campusFeedFooterAdapter)
                    list.itemAnimator = null
                    home.setGreeting("Mic Dela Cruz")
                    home.renderMemberships(listOf(
                        StudentHomeMembership("test-tech", "CCIS Society", "CS", status = "approved"),
                        StudentHomeMembership("test-game", "Game Dev Club", "GD", status = "approved"),
                        StudentHomeMembership("test-ai", "AI Research Group", "AI", status = "approved")), StudentHomeLoadState.READY)
                    home.renderUpdates((1..3).map { FeedPostModel(postId = "local-update-$it",
                        textContent = "Organization Enrollment is Now Open!", timeAgo = "Nov 3, 2026") })
                    home.renderFeed(StudentHomeLoadState.READY)
                    val dp = context.resources.displayMetrics.density
                    val nav = root.findViewById<ViewGroup>(R.id.navItemsContainer)
                    val tabs = (0 until nav.childCount).map { nav.getChildAt(it) as ViewGroup }.filter { it.id != R.id.studentHomeAsk }
                    UniviaNavigation.update(tabs.map { it.getChildAt(0) as ImageView }, tabs.map { it.getChildAt(1) as TextView }, 0)
                    measure(root, (width * dp).toInt(), (height * dp).toInt())
                    StudentFloatingNavigation.install(root); StudentPremiumUi.scene(root); StudentFloatingNavigation.update(root)
                    measure(root, (width * dp).toInt(), (height * dp).toInt())
                    assertTrue((root.background as StudentBackdropDrawable).isHome)
                    assertTrue(home.header.findViewById<TextView>(R.id.studentHomeHeroGreeting).text.contains("Mic"))
                    assertEquals(3, home.header.findViewById<LinearLayout>(R.id.myOrgsContainer).childCount)
                    // One Campus updates section (approved redesign): the duplicate highlight carousel stays hidden.
                    assertEquals(View.GONE, home.header.findViewById<View>(R.id.studentHomeUpdatesHeading).visibility)
                    assertEquals(View.GONE, home.header.findViewById<View>(R.id.studentHomeNews).visibility)
                    assertEquals(0, home.header.findViewById<LinearLayout>(R.id.studentHomeNewsDots).childCount)
                    val joined = home.header.findViewById<LinearLayout>(R.id.myOrgsContainer)
                    joined.getChildAt(0).performClick(); assertEquals("test-ai", selected)
                    home.header.findViewById<View>(R.id.studentHomeJoinMore).performClick(); assertEquals(1, explore)
                    val toolCards = StudentHomeTool.entries.filter { it != StudentHomeTool.EVENTS }.map { home.header.findViewById<ViewGroup>(it.viewId) }
                    // Approved redesign: an equal-width grid (3 columns, 2 with large text); tiles in a row share one height.
                    assertEquals("All campus tools use the same width", 1, toolCards.map { it.width }.distinct().size)
                    toolCards.groupBy { it.parent }.values.forEach { row -> assertEquals("Tiles in a row share one height", 1, row.map { it.height }.distinct().size) }
                    toolCards.forEach { button ->
                        assertTrue(button.width >= 88 * dp && button.height >= 96 * dp)
                        assertFalse(button.contentDescription.isNullOrBlank())
                        val label = button.getChildAt(1) as TextView
                        assertTrue("A label wraps between words, never inside one", label.lineCount <= 3)
                        button.performClick()
                    }
                    assertEquals(StudentHomeTool.entries.filter { it != StudentHomeTool.EVENTS }, tools)
                    capture(home.header.findViewById(R.id.studentHomeTools), "campus-tools-${width}x$height-$scale")
                    home.header.findViewById<View>(R.id.studentHomeViewUpdates).performClick()
                    assertEquals(listOf<String?>(null), updates)
                    capture(root, "viewport-${width}x$height-$scale")
                    // Full native header capture makes all reference sections reviewable without shrinking text.
                    measure(home.header, list.width - list.paddingLeft - list.paddingRight)
                    capture(home.header, "full-home-${width}x$height-$scale")
                    home.dispose(); list.adapter = null
                }
                instrumentation.waitForIdleSync()
            }
        }
    }
}
