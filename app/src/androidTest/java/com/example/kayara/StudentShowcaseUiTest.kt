package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.SupabaseDatabase
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Native, offscreen presentation fixtures. No authentication, account writes or sample records in production. */
@RunWith(AndroidJUnit4::class)
class StudentShowcaseUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun measure(root: View, width: Int, height: Int) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, width, height)
        fun settle(view: View) { view.viewTreeObserver.dispatchOnPreDraw(); if (view is ViewGroup) for (index in 0 until view.childCount) settle(view.getChildAt(index)) }
        settle(root)
    }
    private fun capture(root: View, name: String) {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "student-showcase").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
    }
    private fun field(target: Any, name: String, value: Any) { target.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(target, value) }
    private fun render(target: Any) { target.javaClass.getDeclaredMethod("render").apply { isAccessible = true }.invoke(target) }

    @Test fun allEightReferenceSurfacesAndFiveDestinationsRenderWithoutBackendWrites() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(360, 800, 1f), Triple(360, 800, 2f), Triple(320, 640, 1f), Triple(800, 1280, 1f))) {
                for (page in listOf("home", "orgs", "details", "applications", "feed", "messages", "notifications", "profile")) {
                    scenario.onActivity { activity ->
                        val configuration = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                        val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(configuration) }
                        val inflater = activity.layoutInflater.cloneInContext(context)
                        val root = inflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                        val frame = root.findViewById<ViewGroup>(R.id.fragmentContainer)
                        root.findViewById<View>(R.id.headerLayout).visibility = if (page == "home") View.VISIBLE else View.GONE
                        var dispose: (() -> Unit)? = null
                        when (page) {
                            "home" -> {
                                val view = inflater.inflate(R.layout.fragment_student_dashboard, frame, true)
                                val rv = view.findViewById<RecyclerView>(R.id.rvStudentFeed).apply { layoutManager = LinearLayoutManager(context); itemAnimator = null }
                                val content = StudentHomeContent(rv, {}, {}, {}, {})
                                rv.adapter = ConcatAdapter(content.headerAdapter, content.footerAdapter, content.campusFeedHeadingAdapter, content.campusFeedFooterAdapter)
                                content.setGreeting("Student")
                                content.renderMemberships(listOf(StudentHomeMembership("fixture", "Layout Check Organization", "ORG", status = "approved")), StudentHomeLoadState.READY)
                                content.renderFeed(StudentHomeLoadState.EMPTY)
                                dispose = { content.dispose(); rv.adapter = null }
                            }
                            "orgs" -> {
                                val view = inflater.inflate(R.layout.fragment_browse_orgs, frame, true)
                                val rv = view.findViewById<RecyclerView>(R.id.rvBrowseOrgs).apply { layoutManager = LinearLayoutManager(context); itemAnimator = null }
                                val adapter = BrowseOrgAdapter(listOf(OrganizationModel(orgName = "Layout Check Organization", shortCode = "ORG", memberCount = 12,
                                    organizationId = "fixture", organizationCategory = "Layout category", description = "Synthetic description used only by this offscreen layout check.")), {}, {})
                                rv.adapter = adapter
                                view.findViewById<View>(R.id.studentExploreState).visibility = View.GONE
                                dispose = { rv.adapter = null }
                            }
                            "details", "applications" -> {
                                val fragment = if (page == "details") StudentOrganizationDetailsFragment.newInstance("layout-fixture", "Layout Check Organization") else StudentApplicationsFragment()
                                activity.supportFragmentManager.beginTransaction().add(fragment, "showcase:$page:$scale").setMaxLifecycle(fragment, Lifecycle.State.STARTED).commitNow()
                                val preview = StudentShowcaseUi.page(context, if (page == "details") R.id.studentOrganizationDetailsPage else R.id.studentApplicationsPage)
                                field(fragment, "content", preview.second)
                                if (page == "details") {
                                    field(fragment, "loading", false)
                                    field(fragment, "membership", "")
                                    field(fragment, "document", DocumentSnapshot(SupabaseDatabase.getInstance().collection("organizations").document("layout-fixture"), mapOf(
                                        "orgName" to "Layout Check Organization", "shortCode" to "ORG", "memberCount" to 12L, "category" to "Layout category",
                                        "description" to "Synthetic organization used only to verify the native interface. No organization is created.", "adviserName" to "Published contact")))
                                    field(fragment, "activities", listOf(StudentOrganizationActivity("layout", "Layout Check Activity", "November 07, 2099", "2:00 PM", "Campus")))
                                } else {
                                    field(fragment, "loading", false)
                                    field(fragment, "records", listOf(StudentApplicationRecord("layout-a", "layout", "Layout Check Organization", "approved", 1000L),
                                        StudentApplicationRecord("layout-b", "layout", "Layout Check Organization", "pending", 2000L)))
                                }
                                render(fragment)
                                val view = preview.first
                                // The fragment never reaches RESUMED, so its network loaders never run.
                                frame.addView(view)
                                dispose = { frame.removeView(view); activity.supportFragmentManager.beginTransaction().remove(fragment).commitNow() }
                            }
                            "feed" -> {
                                val rv = inflater.inflate(R.layout.fragment_student_explore, frame, true).findViewById<RecyclerView>(R.id.rvStudentExplore)
                                rv.layoutManager = LinearLayoutManager(context); rv.itemAnimator = null
                                val content = StudentExploreContent(rv, {}, {})
                                content.renderState(false, false, 1)
                                val posts = StudentExploreAdapter({}, {}, {}, {}, { _, _ -> }, {}, { _, _ -> })
                                posts.submitList(listOf(StudentExploreItem("layout", ExploreCategory.ANNOUNCEMENT, 1000, "Layout Check Organization", "Organization", "Just now",
                                    "Layout Check Announcement", "Offscreen feed presentation only. No post is created.", organizationId = "layout")))
                                rv.adapter = ConcatAdapter(content.headerAdapter, posts, content.footerAdapter)
                                dispose = { rv.adapter = null }
                            }
                            "messages" -> {
                                val rv = inflater.inflate(R.layout.fragment_student_chats, frame, true).findViewById<RecyclerView>(R.id.studentChatsPage)
                                rv.layoutManager = LinearLayoutManager(context); rv.itemAnimator = null
                                val header = StudentChatsHeaderAdapter({}, {}, {})
                                header.render(false, false, false, false)
                                val adapter = StudentChatsAdapter({}, loadImages = false)
                                adapter.submitList(listOf(StudentChatRoom("layout", "Layout Check Organization", latest = StudentChatPreview("m", "fixture", "Member", "Offscreen conversation preview.", 1000), unreadCount = 1)))
                                rv.adapter = ConcatAdapter(header, adapter)
                                dispose = { rv.adapter = null }
                            }
                            // Notifications is the shared NotificationScreens page (every role).
                            "notifications" -> frame.addView(NotificationFixtures.page(context, listOf(NotificationModel(notificationId = "layout", title = "Layout Check Notification",
                                message = "Offscreen notification presentation only.", type = "announcement", createdAtMillis = System.currentTimeMillis()))).first)
                            // The Profile tab is the shared AccountScreens layout (same as President, Officer and Coordinator).
                            "profile" -> frame.addView(ProfileFixtures.studentProfile(context, "Student").first)
                        }
                        StudentPremiumUi.install(root); StudentPremiumUi.setHomeScene(root, true)
                        StudentTabs.update(root, if (page == "details") "orgs" else page)
                        StudentPremiumUi.apply(root)
                        StudentFloatingNavigation.install(root)
                        val dp = context.resources.displayMetrics.density
                        measure(root, (width * dp).toInt(), (height * dp).toInt()); StudentFloatingNavigation.update(root)
                        measure(root, (width * dp).toInt(), (height * dp).toInt())
                        measure(root, (width * dp).toInt(), (height * dp).toInt())
                        assertEquals(5, root.findViewById<ViewGroup>(R.id.navItemsContainer).childCount)
                        StudentTabs.labels.forEach { assertEquals(View.VISIBLE, root.findViewById<View>(it).visibility) }
                        StudentTabs.ids.forEach { id -> assertTrue(root.findViewById<View>(id).height >= 48 * dp) }
                        if (page != "notifications") {
                            // Glass dock (2026-11-18): no sliding lens; the selected tab's icon rises as the violet orb.
                            val selectedTab = root.findViewById<ViewGroup>(StudentTabs.ids[if (page == "details") 1 else if (page == "feed") 0 else StudentTabs.routes.indexOf(page)])
                            val orb = selectedTab.getChildAt(0)
                            assertTrue(orb.background != null && orb.width >= 48 * dp)
                            // Approved redesign: the selected tab is recessed and violet (white was unreadable on the pressed lens).
                            assertEquals(context.getColor(R.color.co_violet_selected), root.findViewById<TextView>(StudentTabs.labels[if (page == "details") 1 else if (page == "feed") 0 else StudentTabs.routes.indexOf(page)]).currentTextColor)
                        }
                        capture(root, if (width == 360) "$page-$scale" else "$page-${width}x$height-$scale")
                        dispose?.invoke()
                    }
                }
            }
        }
    }
}
