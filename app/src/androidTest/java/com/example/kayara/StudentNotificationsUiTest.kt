package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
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

/** The shared Notifications page (every role) from local fixtures: unread count, groups, Mark all read and inline decisions. */
@RunWith(AndroidJUnit4::class)
class StudentNotificationsUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun measure(root: View, width: Int, height: Int) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }
    private fun capture(root: View, name: String) {
        fun settle(view: View) { view.viewTreeObserver.dispatchOnPreDraw(); if (view is ViewGroup) for (index in 0 until view.childCount) settle(view.getChildAt(index)) }
        settle(root)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "notifications").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
    }
    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view); is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }; else -> emptyList()
    }

    @Test fun notificationsShowUnreadCountGroupsAndActionsAcrossNativeSizes() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(393, 698, 1f), Triple(360, 800, 1f), Triple(360, 640, 1.3f), Triple(360, 800, 2f), Triple(800, 1280, 1f))) {
                scenario.onActivity { activity ->
                    val config = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                    val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                    val inflater = activity.layoutInflater.cloneInContext(context)
                    val root = inflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                    root.layoutDirection = config.layoutDirection
                    val now = System.currentTimeMillis()
                    var marked = false
                    var approved = ""
                    val actions = NotificationScreens.Actions(back = {}, markAllRead = { marked = true }, open = {}, options = {}, filter = {}, retry = {},
                        inline = { item -> if (item.notificationId == "applicant") listOf(NotificationScreens.Action("Approve", true) { approved = item.referenceId },
                            NotificationScreens.Action("Review", false) {}) else emptyList() })
                    val (scroll, page) = NotificationFixtures.page(context, NotificationFixtures.sample(now), actions, now)
                    root.findViewById<ViewGroup>(R.id.fragmentContainer).addView(scroll)
                    assertNotNull("Unread badge exists on phone and tablet", root.findViewById<TextView>(R.id.studentNotificationsBadge))
                    val tabs = listOf(R.id.navHome, R.id.navOrgs, R.id.navMessages, R.id.navProfile).map { root.findViewById<ViewGroup>(it) }
                    UniviaNavigation.update(tabs.map { it.getChildAt(0) as ImageView }, tabs.map { it.getChildAt(1) as TextView }, -1)
                    StudentPremiumUi.install(root); StudentPremiumUi.scene(root); StudentFloatingNavigation.install(root)
                    val dp = root.resources.displayMetrics.density
                    measure(root, (width * dp).toInt(), (height * dp).toInt()); StudentFloatingNavigation.update(root)
                    measure(root, (width * dp).toInt(), (height * dp).toInt())
                    // The header bell gives way to the page itself, and no dock tab is selected on Notifications.
                    assertEquals(View.GONE, root.findViewById<View>(R.id.studentNotificationsButton).visibility)
                    assertTrue(tabs.none { it.isSelected })

                    val text = texts(page).joinToString("\n") { it.text }
                    assertEquals("3 unread", page.findViewById<TextView>(R.id.notificationsUnreadCount).text.toString())
                    assertTrue("Groups follow the mockup", text.contains("RECENT") && text.contains("EARLIER ·"))
                    assertTrue(text.contains("New Membership Application") && text.contains("Mic Dahryl: uejeu"))
                    val mark = page.findViewById<View>(R.id.notificationsMarkAllRead)
                    assertTrue("Mark all read is a 48dp button while anything is unread", mark.isEnabled && mark.height >= 48 * dp)
                    assertTrue(mark.performClick()); assertTrue(marked)
                    var approve: View = texts(page).first { it.text == "Approve" }
                    while (!approve.isClickable) approve = approve.parent as View
                    assertTrue(approve.height >= 48 * dp)
                    assertTrue(approve.performClick()); assertEquals("membership-1", approved)
                    capture(root, "notifications-${width}x$height-$scale")

                    // Nothing yet: a calm empty state, and Mark all read has nothing to do.
                    NotificationScreens.render(page, NotificationScreens.State(emptyList()), actions, now)
                    measure(root, (width * dp).toInt(), (height * dp).toInt())
                    assertTrue(texts(page).any { it.text == "You're all caught up" })
                    assertFalse(page.findViewById<View>(R.id.notificationsMarkAllRead).isEnabled)
                    assertNull(page.findViewById<View>(R.id.notificationsUnreadCount))
                    capture(root, "empty-${width}x$height-$scale")
                }
            }
        }
    }
}
