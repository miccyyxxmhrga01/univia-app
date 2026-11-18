package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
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

/** Native presentation fixtures only; no accounts, posts, reactions or comments are written. */
@RunWith(AndroidJUnit4::class)
class StudentHomeCampusFeedUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun layout(root: View, width: Int, height: Int) {
        repeat(3) {
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, width, height)
            StudentFloatingNavigation.update(root)
        }
    }
    private fun capture(root: View, name: String) {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "home-campus-feed").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun campusFeedFollowsUpdatesWithWorkingPostActionsAndReachableFooter() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var host: StudentLoginActivity
            scenario.onActivity { host = it }
            for ((width, height, scale) in listOf(Triple(360, 800, 1f), Triple(320, 640, 1f), Triple(360, 800, 2f), Triple(800, 1280, 1f))) {
                lateinit var root: ViewGroup
                lateinit var rv: RecyclerView
                lateinit var home: StudentHomeContent
                lateinit var cards: StudentExploreAdapter
                var pixels = 0 to 0
                var opens = 0; var reads = 0; var likes = 0; var comments = 0; var saved = 0; var retries = 0
                instrumentation.runOnMainSync {
                    val activity = host
                    val config = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                    val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                    val inflater = activity.layoutInflater.cloneInContext(context)
                    root = inflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                    inflater.inflate(R.layout.fragment_student_dashboard, root.findViewById(R.id.fragmentContainer), true)
                    rv = root.findViewById(R.id.rvStudentFeed)
                    rv.layoutManager = LinearLayoutManager(context); rv.itemAnimator = null
                    home = StudentHomeContent(rv, {}, {}, {}, { retries++ }, onShowUpdates = { opens++ })
                    home.renderMemberships(emptyList(), StudentHomeLoadState.READY)
                    cards = StudentExploreAdapter({ likes++ }, { comments++ }, {}, { saved++ }, { _, _ -> }, {}, { _, _ -> }).apply { previewAction = { reads++ } }
                    val post = FeedPostModel(postId = "layout-only", posterRole = "org_manager", organizationName = "Layout Check Organization",
                        textContent = "Layout Check Announcement\nOffscreen presentation fixture. These records are never saved in the app database.", timeAgo = "Published time",
                        imageUrls = listOf("android.resource://com.example.kayara/${R.drawable.campus_entrance_sideview}"), likeCount = 12, commentCount = 3)
                    cards.submitList(listOf(StudentHomeFeedPreview.item(post).copy(likeReady = true)))
                    home.renderUpdates(listOf(post)); home.renderFeed(StudentHomeLoadState.READY)
                    val adapters = listOf(home.headerAdapter, home.footerAdapter, home.campusFeedHeadingAdapter, cards, home.campusFeedFooterAdapter)
                    rv.adapter = ConcatAdapter(adapters)
                    assertTrue(adapters.indexOf(home.campusFeedHeadingAdapter) > adapters.indexOf(home.headerAdapter))
                    StudentPremiumUi.install(root); StudentTabs.update(root, "home"); StudentFloatingNavigation.install(root)
                    activity.setContentView(root)
                    val dp = context.resources.displayMetrics.density
                    pixels = (width * dp).toInt() to (height * dp).toInt()
                    layout(root, pixels.first, pixels.second)
                    (rv.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(home.headerAdapter.itemCount + home.footerAdapter.itemCount, 0)
                    layout(root, pixels.first, pixels.second)
                }
                Thread.sleep(500) // Let the local drawable image request finish before capturing it.
                instrumentation.runOnMainSync {
                    layout(root, pixels.first, pixels.second)
                    assertEquals(1, cards.itemCount)
                    val post = rv.findViewHolderForAdapterPosition(home.headerAdapter.itemCount + home.footerAdapter.itemCount + home.campusFeedHeadingAdapter.itemCount)!!.itemView
                    assertNotNull(post.findViewById<View>(R.id.explorePostPhotos))
                    assertEquals(View.GONE, post.findViewById<View>(R.id.exploreCategory).visibility)
                    post.findViewById<View>(R.id.exploreLike).performClick()
                    post.findViewById<View>(R.id.exploreComment).performClick()
                    post.findViewById<View>(R.id.exploreBookmark).performClick()
                    post.findViewById<View>(R.id.homeFeedReadMore).performClick()
                    assertEquals(1, likes); assertEquals(1, comments); assertEquals(1, saved); assertEquals(1, reads)
                    home.campusFeedHeading.findViewById<View>(R.id.homeCampusFeedSeeAll).performClick()
                    capture(root, "feed-${width}x$height-$scale")
                    rv.scrollToPosition(rv.adapter!!.itemCount - 1)
                    layout(root, pixels.first, pixels.second)
                    val open = home.campusFeedFooter.findViewById<View>(R.id.homeCampusFeedOpen)
                    open.performClick(); assertEquals(2, opens)
                    val bounds = Rect(); open.getDrawingRect(bounds); root.offsetDescendantRectToMyCoords(open, bounds)
                    val dockView = root.findViewById<View>(R.id.customBottomNav)
                    assertTrue("Explore Campus Feed stays clear of the dock or rail", if (root.findViewById<android.widget.LinearLayout>(R.id.navItemsContainer)?.orientation == android.widget.LinearLayout.VERTICAL) bounds.left >= dockView.right else bounds.bottom <= dockView.top)
                    capture(root, "footer-${width}x$height-$scale")
                    home.renderFeed(StudentHomeLoadState.ERROR)
                    assertEquals(View.VISIBLE, home.campusFeedFooter.findViewById<View>(R.id.homeCampusFeedState).visibility)
                    home.footer.findViewById<View>(R.id.studentHomeFeedRetry).performClick(); assertEquals(1, retries)
                    home.renderFeed(StudentHomeLoadState.EMPTY)
                    assertEquals(root.context.getString(R.string.home_campus_feed_empty), home.campusFeedFooter.findViewById<TextView>(R.id.homeCampusFeedState).text.toString())
                    home.dispose(); rv.adapter = null
                    host.setContentView(android.widget.FrameLayout(host))
                }
            }
        }
    }
}
