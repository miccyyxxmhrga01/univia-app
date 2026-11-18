package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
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

/** Native layout and local interaction fixtures. Does not authenticate or modify remote data. */
@RunWith(AndroidJUnit4::class)
class StudentHomeUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val exampleRows = listOf(
        StudentHomeMembership("tech", "Student Technology and Community Innovation Society", "TC", status = "approved"),
        StudentHomeMembership("volunteers", "Campus Volunteers", "CV", status = "pending"),
        StudentHomeMembership("arts", "Arts and Culture Guild", "AC", status = "rejected")
    )

    private fun measure(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun capture(root: View, name: String) {
        fun preDraw(view: View) {
            view.viewTreeObserver.dispatchOnPreDraw()
            if (view is ViewGroup) for (i in 0 until view.childCount) preDraw(view.getChildAt(i))
        }
        preDraw(root)
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "student-home-review").apply { mkdirs() }
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun homeKeepsOrganizationsReadableAndActionsReachableAcrossSizes() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(360, 640, 1f), Triple(360, 640, 1.3f), Triple(800, 1280, 1f), Triple(800, 360, 1.3f))) {
                scenario.onActivity { activity ->
                    activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val config = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                    val themed = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                    val inflater = activity.layoutInflater.cloneInContext(themed)
                    val root = inflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                    val content = root.findViewById<ViewGroup>(R.id.fragmentContainer)
                    inflater.inflate(R.layout.fragment_student_dashboard, content, true)
                    val list = root.findViewById<RecyclerView>(R.id.rvStudentFeed)
                    list.layoutManager = LinearLayoutManager(themed)
                    var explore = 0
                    var selected = ""
                    val home = StudentHomeContent(list, { explore++ }, { selected = it.organizationId }, {}, {})
                    list.adapter = ConcatAdapter(home.headerAdapter, home.footerAdapter, home.campusFeedHeadingAdapter, home.campusFeedFooterAdapter)
                    list.itemAnimator = null
                    home.renderMemberships(exampleRows, StudentHomeLoadState.READY)
                    home.renderFeed(StudentHomeLoadState.EMPTY)
                    val density = themed.resources.displayMetrics.density
                    val nav = root.findViewById<ViewGroup>(R.id.navItemsContainer)
                    val tabs = (0 until nav.childCount).map { nav.getChildAt(it) as ViewGroup }.filter { it.id != R.id.studentHomeAsk }
                    UniviaNavigation.update(tabs.map { it.getChildAt(0) as android.widget.ImageView }, tabs.map { it.getChildAt(1) as TextView }, 0)
                    measure(root, (width * density).toInt(), (height * density).toInt())
                    StudentFloatingNavigation.install(root); StudentPremiumUi.scene(root); StudentFloatingNavigation.update(root)
                    measure(root, (width * density).toInt(), (height * density).toInt())
                    assertTrue(content.height >= 100 * density)
                    val joined = home.header.findViewById<LinearLayout>(R.id.myOrgsContainer)
                    val applications = home.header.findViewById<LinearLayout>(R.id.studentHomeApplications)
                    assertEquals(1, joined.childCount)
                    assertEquals(2, applications.childCount)
                    val name = joined.getChildAt(0).findViewById<TextView>(R.id.studentHomeOrgName)
                    // Approved redesign: cards show the organization's full name (the code is on the avatar).
                    assertFalse("Organization cards show the organization's name", name.text.isNullOrBlank())
                    assertTrue(joined.getChildAt(0).height >= 48 * density)
                    assertEquals("Under review", applications.getChildAt(0).findViewById<TextView>(R.id.studentHomeOrgStatus).text.toString())
                    assertEquals("Not approved", applications.getChildAt(1).findViewById<TextView>(R.id.studentHomeOrgStatus).text.toString())
                    joined.getChildAt(0).performClick()
                    assertEquals("tech", selected)
                    home.header.findViewById<View>(R.id.btnJoinOrgShortcut).performClick()
                    assertEquals(1, explore)
                    val bar = root.findViewById<View>(R.id.customBottomNav)
                    val surface = root.findViewById<View>(R.id.mainContentSurface)
                    assertTrue("Floating navigation overlays the scrolling content", surface.bottom > bar.top)
                    capture(root, "content-${width}x$height-$scale")
                    list.scrollBy(0, (210 * density).toInt())
                    StudentPremiumUi.apply(root)
                    capture(root, "applications-${width}x$height-$scale")
                }
                instrumentation.waitForIdleSync()
            }
        }
    }

    @Test fun emptyLoadingAndErrorStatesProvideHonestRecoveryActions() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val root = activity.layoutInflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                activity.layoutInflater.inflate(R.layout.fragment_student_dashboard, root.findViewById<ViewGroup>(R.id.fragmentContainer), true)
                val list = root.findViewById<RecyclerView>(R.id.rvStudentFeed)
                list.layoutManager = LinearLayoutManager(activity)
                var explore = 0; var organizationsRetry = 0; var feedRetry = 0
                val home = StudentHomeContent(list, { explore++ }, {}, { organizationsRetry++ }, { feedRetry++ })
                list.adapter = ConcatAdapter(home.headerAdapter, home.footerAdapter, home.campusFeedHeadingAdapter, home.campusFeedFooterAdapter)
                list.itemAnimator = null
                val density = activity.resources.displayMetrics.density
                fun render(name: String) {
                    measure(root, (360 * density).toInt(), (700 * density).toInt())
                    StudentFloatingNavigation.install(root); StudentPremiumUi.scene(root); StudentFloatingNavigation.update(root)
                    measure(root, (360 * density).toInt(), (700 * density).toInt())
                    capture(root, name)
                }
                // Approved redesign: the dashed "Explore organizations" card replaces the community banner.
                home.renderMemberships(emptyList(), StudentHomeLoadState.LOADING)
                assertEquals(View.VISIBLE, home.header.findViewById<View>(R.id.studentHomeJoinMore).visibility)
                render("loading")
                home.renderMemberships(emptyList(), StudentHomeLoadState.READY)
                home.renderFeed(StudentHomeLoadState.EMPTY)
                assertEquals(View.VISIBLE, home.header.findViewById<View>(R.id.studentHomeJoinMore).visibility)
                home.header.findViewById<View>(R.id.studentHomeJoinMore).performClick()
                assertEquals(1, explore)
                render("empty")
                home.renderMemberships(exampleRows, StudentHomeLoadState.ERROR)
                home.renderFeed(StudentHomeLoadState.ERROR)
                assertEquals(View.VISIBLE, home.header.findViewById<View>(R.id.studentHomeJoinMore).visibility)
                assertEquals(1, home.header.findViewById<LinearLayout>(R.id.myOrgsContainer).childCount)
                home.header.findViewById<View>(R.id.studentHomeRetryOrganizations).performClick()
                home.footer.findViewById<View>(R.id.studentHomeFeedRetry).performClick()
                assertEquals(1, organizationsRetry); assertEquals(1, feedRetry)
                render("error-cached-content")
                home.renderFeed(StudentHomeLoadState.READY)
                assertEquals(0, home.footerAdapter.itemCount)
                // A real feed row must keep its action target after the home header shifts adapter positions.
                var likedPost = ""
                val post = FeedPostModel(postId = "local-preview-post", posterName = "Campus updates",
                    posterRole = "superadmin", organizationId = "SUPER_ADMIN", timeAgo = "Today",
                    avatarInitials = "CU", textContent = "Explore organizations, submit your requirements and follow your application from Home.")
                val posts = FeedAdapter(mutableListOf(post), { likedPost = it.postId }, showOrganizationNames = true)
                (list.adapter as ConcatAdapter).addAdapter(1, posts)
                home.renderMemberships(emptyList(), StudentHomeLoadState.READY)
                (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(1, 0)
                render("campus-updates")
                val postHolder = list.findViewHolderForAdapterPosition(1)
                assertNotNull("The post following the home sections must bind", postHolder)
                postHolder!!.itemView.findViewById<View>(R.id.imgHeart).performClick()
                assertEquals("local-preview-post", likedPost)
            }
        }
    }
}
