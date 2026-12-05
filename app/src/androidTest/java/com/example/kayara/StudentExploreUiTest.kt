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

/** Isolated view fixtures only; no records, likes or comments are sent to the live project. */
@RunWith(AndroidJUnit4::class)
class StudentExploreUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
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
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "student-explore-review").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun emptyFeedFiltersAndSearchKeepNativeControlsAccessibleWithoutAPublishButton() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(360, 800, 1f), Triple(360, 640, 1.3f), Triple(375, 667, 2f), Triple(800, 1280, 1f), Triple(800, 360, 1.3f))) {
                scenario.onActivity { activity ->
                    activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val configuration = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                    val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(configuration) }
                    val inflater = activity.layoutInflater.cloneInContext(context)
                    val root = inflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                    inflater.inflate(R.layout.fragment_student_explore, root.findViewById<ViewGroup>(R.id.fragmentContainer), true)
                    val list = root.findViewById<RecyclerView>(R.id.rvStudentExplore)
                    list.layoutManager = LinearLayoutManager(context)
                    val content = StudentExploreContent(list, {}, {})
                    list.adapter = ConcatAdapter(content.headerAdapter, content.footerAdapter)
                    list.itemAnimator = null
                    content.renderState(false, false, 0)
                    root.findViewById<View>(R.id.studentSearchButton).visibility = View.VISIBLE
                    val nav = root.findViewById<ViewGroup>(R.id.navItemsContainer)
                    val tabs = (0 until nav.childCount).map { nav.getChildAt(it) as ViewGroup }.filter { it.id != R.id.studentHomeAsk }
                    UniviaNavigation.update(tabs.map { it.getChildAt(0) as ImageView }, tabs.map { it.getChildAt(1) as TextView }, 1)
                    val dp = context.resources.displayMetrics.density
                    fun layout() { measure(root, (width * dp).toInt(), (height * dp).toInt()); StudentFloatingNavigation.install(root); StudentPremiumUi.scene(root); StudentFloatingNavigation.update(root); measure(root, (width * dp).toInt(), (height * dp).toInt()) }
                    layout()
                    assertTrue((root.background as StudentBackdropDrawable).isHome)
                    assertEquals(ExploreCategory.ALL, content.category)
                    val ids = listOf(R.id.feedSourceAll, R.id.feedSourceCampus, R.id.feedSourceOrganizations)
                    ids.zip(StudentFeedSource.entries).forEach { (id, expected) ->
                        val target = content.header.findViewById<TextView>(id)
                        assertTrue(target.height >= 48 * dp)
                        target.performClick(); assertEquals(expected, content.source); assertTrue(target.isSelected)
                    }
                    content.header.findViewById<View>(R.id.feedSourceAll).performClick()
                    assertEquals(0, (root.findViewById<ViewGroup>(R.id.fragmentContainer)).childCount - 1) // No overlay or floating create button.
                    capture(root, "empty-${width}x$height-$scale")
                    content.setSearchOpen(true); content.query.setText("ccis")
                    content.header.findViewById<View>(R.id.exploreSavedFilter).performClick()
                    content.renderState(false, false, 0); layout()
                    assertTrue(content.savedOnly); assertEquals(View.GONE, content.header.findViewById<View>(R.id.studentExploreHero).visibility)
                    content.query.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)
                    assertFalse(content.query.hasFocus())
                    assertEquals("ccis", content.query.text.toString())
                    val savedInfo = content.header.findViewById<View>(R.id.exploreSavedFilter).createAccessibilityNodeInfo()
                    assertEquals("android.widget.CheckBox", savedInfo.className.toString())
                    assertTrue(savedInfo.isChecked)
                    capture(root, "search-${width}x$height-$scale")
                    content.header.findViewById<View>(R.id.exploreCloseSearch).performClick()
                    assertFalse(content.searchOpen); assertFalse(content.savedOnly); assertTrue(content.query.text.isEmpty())
                    list.adapter = null
                }
                instrumentation.waitForIdleSync()
            }
        }
    }

    @Test fun realPostActionsAreWiredAndEventRecordsDoNotInventSocialCounters() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val list = RecyclerView(activity).apply { layoutManager = LinearLayoutManager(activity); itemAnimator = null }
                val calls = mutableListOf<String>()
                val adapter = StudentExploreAdapter({ calls.add("like") }, { calls.add("comment") }, { calls.add("share") },
                    { calls.add("save") }, { _, _ -> calls.add("more") }, { calls.add("organization") }, { _, _ -> })
                list.adapter = adapter
                activity.setContentView(list)
                val item = StudentExploreItem("post:fixture", ExploreCategory.ANNOUNCEMENT, 1, "CCIS Society", "Organization Management", "2h ago",
                    "Membership Enrollment", "This content exists only in the test process.", "fixture-org", post = FeedPostModel(postId = "fixture", likeCount = 124, commentCount = 23), likeReady = true)
                adapter.submitList(listOf(item))
                val dp = activity.resources.displayMetrics.density
                measure(list, (360 * dp).toInt(), (780 * dp).toInt())
                val card = list.findViewHolderForAdapterPosition(0)!!.itemView
                listOf(R.id.exploreLike, R.id.exploreComment, R.id.exploreShare, R.id.exploreBookmark, R.id.exploreMore, R.id.exploreAuthorLink).forEach {
                    assertTrue(card.findViewById<View>(it).height >= 48 * dp)
                    card.findViewById<View>(it).performClick()
                }
                assertEquals(listOf("like", "comment", "share", "save", "more", "organization"), calls)
                capture(list, "isolated-post-actions")
                val holder = adapter.createViewHolder(list, 0)
                val events = StudentExploreAdapter({}, {}, {}, {}, { _, _ -> }, {}, { _, _ -> })
                events.submitList(listOf(item.copy(key = "event:fixture", category = ExploreCategory.EVENT, post = null, eventDetails = "Nov 14 · Campus")))
                events.bindViewHolder(holder, 0)
                assertEquals(View.GONE, holder.itemView.findViewById<View>(R.id.exploreLike).visibility)
                assertEquals(View.GONE, holder.itemView.findViewById<View>(R.id.exploreComment).visibility)
                assertEquals(View.VISIBLE, holder.itemView.findViewById<View>(R.id.exploreEventDetails).visibility)
                list.adapter = null
            }
        }
    }

    @Test fun bookmarksAreIsolatedBetweenAccountsAndPersistOnThisDevice() {
        val context = instrumentation.targetContext
        val first = StudentExploreBookmarks(context, "native-test-account-a")
        val second = StudentExploreBookmarks(context, "native-test-account-b")
        val key = "post:isolated-native-test"
        if (key in first.keys()) first.toggle(key)
        if (key in second.keys()) second.toggle(key)
        try {
            assertTrue(first.toggle(key))
            assertTrue(key in StudentExploreBookmarks(context, "native-test-account-a").keys())
            assertFalse(key in second.keys())
            assertFalse(first.toggle(key))
        } finally { if (key in first.keys()) first.toggle(key) }
    }

    @Test fun photoViewerOpensFromCardAndRetainsItsPageAcrossActivityRecreation() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val list = RecyclerView(activity).apply { layoutManager = LinearLayoutManager(activity); itemAnimator = null }
                activity.setContentView(list)
                val urls = listOf(R.drawable.campus_entrance_sideview, R.drawable.campus_explore, R.drawable.univia_logo)
                    .map { "android.resource://${activity.packageName}/$it" }
                val cards = StudentExploreAdapter({}, {}, {}, {}, { _, _ -> }, {}, { item, page ->
                    StudentExplorePhotoViewer.open(activity.supportFragmentManager, item.images, page)
                })
                list.adapter = cards
                cards.submitList(listOf(StudentExploreItem("post:local-photos", ExploreCategory.UPDATE, 1, "Local photo fixture", "", "", "", "", images = urls)))
                val dp = activity.resources.displayMetrics.density
                measure(list, (360 * dp).toInt(), (780 * dp).toInt())
                val card = list.findViewHolderForAdapterPosition(0)!!.itemView
                val pager = card.findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.explorePostPhotos)
                val images = pager.getChildAt(0) as RecyclerView
                images.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
                val viewer = activity.supportFragmentManager.findFragmentByTag(StudentExplorePhotoViewer.TAG) as StudentExplorePhotoViewer
                val root = viewer.requireView()
                val viewerPager = root.findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.exploreViewerPager)
                assertEquals(0, viewerPager.currentItem)
                assertFalse(root.findViewById<View>(R.id.exploreViewerPrevious).isEnabled)
                root.findViewById<View>(R.id.exploreViewerNext).performClick()
                assertEquals(1, viewerPager.currentItem)
            }
            instrumentation.waitForIdleSync()
            scenario.recreate()
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val viewer = activity.supportFragmentManager.findFragmentByTag(StudentExplorePhotoViewer.TAG) as StudentExplorePhotoViewer
                val root = viewer.requireView()
                val pager = root.findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.exploreViewerPager)
                assertEquals("Recreation preserves the selected photo", 1, pager.currentItem)
                assertEquals(activity.getString(R.string.explore_photos, 2, 3), root.findViewById<TextView>(R.id.exploreViewerPage).text.toString())
                listOf(R.id.exploreViewerPrevious, R.id.exploreViewerNext, R.id.exploreViewerClose).forEach { id ->
                    val control = root.findViewById<View>(id)
                    assertTrue(control.width >= 48 * activity.resources.displayMetrics.density)
                    assertTrue(control.height >= 48 * activity.resources.displayMetrics.density)
                    assertFalse(control.contentDescription.isNullOrBlank())
                }
                capture(root, "local-gallery-recreated")
                root.findViewById<View>(R.id.exploreViewerNext).performClick()
                assertEquals(2, pager.currentItem)
                assertFalse(root.findViewById<View>(R.id.exploreViewerNext).isEnabled)
                root.findViewById<View>(R.id.exploreViewerPrevious).performClick()
                assertEquals(1, pager.currentItem)
                root.findViewById<View>(R.id.exploreViewerClose).performClick()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertNull(activity.supportFragmentManager.findFragmentByTag(StudentExplorePhotoViewer.TAG))
                StudentExplorePhotoViewer.open(activity.supportFragmentManager, emptyList(), 0)
                assertNull(activity.supportFragmentManager.findFragmentByTag(StudentExplorePhotoViewer.TAG))
            }
        }
    }
}
