package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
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

/** Offscreen native renders only; no sample organizations are stored or shown in the installed app. */
@RunWith(AndroidJUnit4::class)
class StudentChatsUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun layout(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
        fun settle(node: View) { node.viewTreeObserver.dispatchOnPreDraw(); if (node is ViewGroup) for (index in 0 until node.childCount) settle(node.getChildAt(index)) }
        settle(view)
    }
    private fun capture(root: View, name: String) {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "student-chats-review").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
    }
    @Test fun inboxArtworkSearchEmptyErrorAndChatDockFitNativeSizes() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(360, 800, 1f), Triple(360, 640, 1.3f), Triple(360, 800, 2f), Triple(800, 360, 1f), Triple(800, 1280, 1f))) {
                scenario.onActivity { activity ->
                    val config = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                    val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                    val inflater = activity.layoutInflater.cloneInContext(context)
                    val root = inflater.inflate(R.layout.activity_student_dashboard, null) as ViewGroup
                    val rv = inflater.inflate(R.layout.fragment_student_chats, root.findViewById(R.id.fragmentContainer), true).findViewById<RecyclerView>(R.id.studentChatsPage)
                    var query = ""
                    var retried = false
                    val header = StudentChatsHeaderAdapter({ query = it }, {}, { retried = true })
                    val rooms = StudentChatsAdapter({}, loadImages = false)
                    rv.layoutManager = LinearLayoutManager(context); rv.adapter = ConcatAdapter(header, rooms, StudentChatsNoticeAdapter()); rv.itemAnimator = null
                    header.render(false, false, true, false)
                    UniviaNavigation.update(listOf(R.id.iconHome, R.id.iconOrgs, R.id.iconMessages, R.id.iconProfile).map { root.findViewById(it) },
                        listOf(R.id.labelHome, R.id.labelOrgs, R.id.labelMessages, R.id.labelProfile).map { root.findViewById(it) }, 2)
                    StudentPremiumUi.install(root); StudentPremiumUi.scene(root); StudentFloatingNavigation.install(root)
                    val dp = context.resources.displayMetrics.density
                    layout(root, (width * dp).toInt(), (height * dp).toInt()); StudentFloatingNavigation.update(root)
                    val search = root.findViewById<EditText>(R.id.studentChatsQuery)
                    assertNull("Messages uses the plain showcase heading", root.findViewById<View>(R.id.studentChatsHero).background)
                    assertTrue(search.height >= 48 * dp)
                    assertEquals(View.GONE, root.findViewById<View>(R.id.studentNotificationsButton).visibility)
                    assertNotNull(root.findViewById<android.widget.ImageView>(R.id.iconMessages).drawable)
                    search.setText("Search test"); assertEquals("Search test", query); search.setText("")
                    // Approved redesign: search only; the unread filter button is gone.
                    assertEquals(View.GONE, root.findViewById<View>(R.id.studentChatsFilter).visibility)
                    capture(root, "${width}x${height}-${scale}-empty")
                    header.render(false, true, true, false)
                    layout(root, (width * dp).toInt(), (height * dp).toInt())
                    root.findViewById<View>(R.id.studentChatsRetry).performClick(); assertTrue(retried)
                    capture(root, "${width}x${height}-${scale}-error")
                    header.render(false, false, false, false)
                    rooms.submitList(listOf(StudentChatRoom("render-only", "An organization with a long display name for layout checking", latest = StudentChatPreview("preview", "member", "Member", "A long conversation preview wraps without covering the unread indicator.", 1000), unreadCount = 3)))
                    layout(root, (width * dp).toInt(), (height * dp).toInt())
                    capture(root, "${width}x${height}-${scale}-row")
                    val lastPosition = rv.adapter!!.itemCount - 1
                    (rv.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(lastPosition, 0)
                    layout(root, (width * dp).toInt(), (height * dp).toInt())
                    val notice = rv.layoutManager!!.findViewByPosition(lastPosition)!!
                    val noticeBounds = android.graphics.Rect(0, 0, notice.width, notice.height)
                    root.offsetDescendantRectToMyCoords(notice, noticeBounds)
                    val dock = root.findViewById<View>(R.id.customBottomNav)
                    assertTrue("Last content stays clear of the dock or rail", if (root.findViewById<android.widget.LinearLayout>(R.id.navItemsContainer)?.orientation == android.widget.LinearLayout.VERTICAL) noticeBounds.left >= dock.right else noticeBounds.bottom <= dock.top)
                    capture(root, "${width}x${height}-${scale}-end")
                    rooms.submitList(emptyList()); rv.adapter = null
                }
            }
        }
    }
}
