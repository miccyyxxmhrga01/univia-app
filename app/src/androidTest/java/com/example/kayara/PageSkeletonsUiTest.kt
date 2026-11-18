package com.example.kayara

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.kayara.PageSkeletons.Kind
import com.example.kayara.PageSkeletons.Spec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Each page loads with an outline of its own layout (user request 2026-11-17). Local views only. */
@RunWith(AndroidJUnit4::class)
class PageSkeletonsUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_Univia)

    private fun views(root: View): List<View> = if (root is ViewGroup) listOf(root) + (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else listOf(root)

    private fun layOut(view: View) {
        val d = context.resources.displayMetrics.density
        view.measure(View.MeasureSpec.makeMeasureSpec((360 * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((800 * d).toInt(), View.MeasureSpec.EXACTLY))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    /** Position and size of every shape on a laid-out page, in dp relative to the page: a comparable fingerprint. */
    private fun fingerprint(page: View): List<String> {
        val d = context.resources.displayMetrics.density
        val origin = IntArray(2).also { page.getLocationInWindow(it) }
        return views(page).filter { it.background is SkeletonDrawable }.map { v ->
            val at = IntArray(2).also { v.getLocationInWindow(it) }
            "${((at[0] - origin[0]) / d).toInt()},${((at[1] - origin[1]) / d).toInt()} ${(v.width / d).toInt()}x${(v.height / d).toInt()}"
        }
    }

    @Test fun everyPageKindDrawsItsOwnOutline() {
        instrumentation.runOnMainSync {
            val fingerprints = Kind.entries.associateWith { kind ->
                val page = PageSkeletons.page(context, Spec(kind))
                layOut(page)
                val shapes = views(page).filter { it.background is SkeletonDrawable }
                assertTrue("$kind needs a recognisable outline", shapes.size >= 8)
                assertTrue("$kind shapes must all have a size", shapes.all { it.width > 0 && it.height > 0 })
                assertEquals("$kind is hidden from screen readers (the status line speaks instead)",
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, page.importantForAccessibility)
                fingerprint(page)
            }
            Kind.entries.forEach { a -> Kind.entries.filter { it != a }.forEach { b ->
                assertFalse("$a and $b must not share one outline", fingerprints[a] == fingerprints[b])
            } }
        }
    }

    private fun same(expected: Spec, actual: Spec) = assertEquals(expected.kind to expected.dock, actual.kind to actual.dock)

    @Test fun eachRolePageMapsToAMatchingOutline() {
        // The loader names the page with its dock label ("Opening Documents"); Home says "your workspace".
        assertEquals("App Settings", PageSkeletons.coordinator(CoordinatorPage.SETTINGS).label)
        assertEquals("Documents", PageSkeletons.president(OrganizationPage.DOCUMENTS).label)
        assertEquals("", PageSkeletons.officer(OfficerPage.HOME).label)
        assertEquals("Messages", PageSkeletons.student("messages", false).label)
        same(Spec(Kind.SETTINGS), PageSkeletons.coordinator(CoordinatorPage.SETTINGS))
        same(Spec(Kind.PROFILE, dock = true), PageSkeletons.coordinator(CoordinatorPage.PROFILE))
        same(Spec(Kind.REPORTS, dock = true), PageSkeletons.coordinator(CoordinatorPage.REPORTS))
        same(Spec(Kind.LIST, dock = true), PageSkeletons.coordinator(CoordinatorPage.REQUESTS))
        same(Spec(Kind.DETAIL), PageSkeletons.coordinator(CoordinatorPage.MEMBERSHIP))
        same(Spec(Kind.DOCUMENTS, dock = true), PageSkeletons.president(OrganizationPage.DOCUMENTS))
        same(Spec(Kind.MESSAGES, dock = true), PageSkeletons.president(OrganizationPage.MESSAGES))
        same(Spec(Kind.SETTINGS), PageSkeletons.president(OrganizationPage.SETTINGS))
        same(Spec(Kind.LIST, dock = true), PageSkeletons.officer(OfficerPage.TASKS))
        same(Spec(Kind.DETAIL), PageSkeletons.officer(OfficerPage.TASK))
        same(Spec(Kind.MESSAGES, dock = true), PageSkeletons.student("messages", false))
        same(Spec(Kind.EXPLORE, dock = true), PageSkeletons.student("orgs", false))
        same(Spec(Kind.DETAIL), PageSkeletons.student("orgs", true))
        same(Spec(Kind.SETTINGS), PageSkeletons.profilePage(StudentProfilePage.SETTINGS))
        same(Spec(Kind.FORM), PageSkeletons.profilePage(StudentProfilePage.EDIT))
    }

    @Test fun accessCoverFollowsTheOpenPage() {
        instrumentation.runOnMainSync {
            val cover = AccountLoadingView(context)
            cover.checking(Spec(Kind.SETTINGS, label = "App Settings"))
            assertEquals(Spec(Kind.SETTINGS, label = "App Settings"), cover.skeleton())
            assertEquals("Opening App Settings", cover.title.text.toString())
            assertTrue("The Univia medallion loader is in the card", views(cover).any { it is UniviaLoaderView })
            assertTrue(cover.status.text.startsWith("Checking account access"))
            cover.checking(Spec(Kind.CONVERSATION))
            assertEquals(Spec(Kind.CONVERSATION), cover.skeleton())
            assertEquals("Opening your workspace", cover.title.text.toString())
            cover.checking() // re-checking the same page keeps its outline
            assertEquals(Spec(Kind.CONVERSATION), cover.skeleton())
        }
    }

    /** XML/RecyclerView screens: no flash for quick loads, rebinding never restarts the delay, done hides at once. */
    @Test fun pageSkeletonViewWaitsThenShowsThePageShape() {
        // Attached to a real window, as on screen (delayed reveals only run for attached views).
        androidx.test.core.app.ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var view: PageSkeletonView
            scenario.onActivity { activity ->
                view = PageSkeletonView(activity).shape(Kind.MESSAGES, 4).describe("Loading your chats…")
                activity.addContentView(view, android.widget.FrameLayout.LayoutParams(-1, -2))
                assertTrue(views(view).count { it.background is SkeletonDrawable } >= 15)
                assertEquals("Loading your chats…", view.label().toString())
                assertTrue("The orbit animates beside the label", views(view).any { it is UniviaLoaderView })
                view.loading(true); view.loading(false)
            }
            Thread.sleep(300)
            scenario.onActivity { assertEquals("A quick load never flashes the outline", View.GONE, view.visibility); view.loading(true) }
            Thread.sleep(120)
            scenario.onActivity { view.loading(true) } // an adapter rebind
            Thread.sleep(200)
            scenario.onActivity {
                assertEquals("Shown 200 ms after the first request, despite the rebind", View.VISIBLE, view.visibility)
                view.loading(false)
                assertEquals(View.GONE, view.visibility)
            }
        }
    }

    /** Document viewer: the Univia orbit turns beside any in-progress status ("…") and stops for a final one. */
    @Test fun documentStatusShowsTheOrbitOnlyWhileWorking() {
        androidx.test.core.app.ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var ui: CoordinatorDocumentLayout
            scenario.onActivity { activity ->
                ui = CoordinatorDocumentUi.build(activity, {}, {}, {}, {}, {}, {})
                activity.addContentView(ui.root, android.widget.FrameLayout.LayoutParams(-1, -1))
                ui.status.text = "Renewal Packet.pdf" + System.lineSeparator() + "Loading PDF preview…"
            }
            Thread.sleep(400)
            scenario.onActivity {
                val orbit = views(ui.root).filterIsInstance<UniviaLoadingIndicator>().single()
                assertEquals("Shown while the preview loads", View.VISIBLE, orbit.visibility)
                ui.status.text = "Renewal Packet.pdf"
                assertEquals("Stops once the document is ready", View.GONE, orbit.visibility)
            }
        }
    }

    /** Renders every outline at 360×800dp for visual review (app-private external files). */
    @Test fun renderGallery() {
        val out = File(instrumentation.targetContext.getExternalFilesDir(null), "skeletons").apply { mkdirs() }
        val docked = setOf(Kind.HOME, Kind.LIST, Kind.DOCUMENTS, Kind.MESSAGES, Kind.PROFILE, Kind.REPORTS, Kind.EXPLORE, Kind.NOTIFICATIONS)
        instrumentation.runOnMainSync {
            Kind.entries.forEach { kind ->
                val cover = AccountLoadingView(context)
                cover.checking(Spec(kind, dock = kind in docked, label = if (kind == Kind.HOME) "" else kind.name.lowercase().replaceFirstChar { it.uppercase() }))
                layOut(cover)
                views(cover).forEach { it.animate().cancel(); it.alpha = 1f; it.translationY = 0f }
                val bitmap = Bitmap.createBitmap(cover.width, cover.height, Bitmap.Config.ARGB_8888)
                cover.draw(Canvas(bitmap))
                File(out, "${kind.name.lowercase()}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        assertEquals(Kind.entries.size, out.listFiles { f -> f.extension == "png" }?.size ?: 0)
    }
}
