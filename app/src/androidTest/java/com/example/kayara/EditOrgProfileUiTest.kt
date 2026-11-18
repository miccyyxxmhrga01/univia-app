package com.example.kayara

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.ManagedOrganization
import com.example.kayara.data.SupabaseDatabase
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Edit Organization Profile redesign (2026-11-17, from the user's Gemini mockup). Opens the editor for the signed-in
 * President's own organization and only reads: it switches views, opens Preview and takes screenshots, and never
 * saves. Skipped when the phone isn't signed in as a President.
 */
@RunWith(AndroidJUnit4::class)
class EditOrgProfileUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    companion object {
        /** Looked up once per run: a second watch right after a test closes the editor can come back empty. */
        private var cachedOrganization: ManagedOrganization? = null
    }

    private fun managedOrganization(): ManagedOrganization? {
        cachedOrganization?.let { return it }
        repeat(3) { attempt ->
            lookupOrganization()?.let { cachedOrganization = it; return it }
            if (attempt < 2) SystemClock.sleep(1500)
        }
        return null
    }

    private fun lookupOrganization(): ManagedOrganization? {
        val latch = CountDownLatch(1)
        var found: ManagedOrganization? = null
        var registration: ListenerRegistration? = null
        instrumentation.runOnMainSync {
            registration = SupabaseDatabase.getInstance().watchAccountAccess { access, error ->
                // The first update can arrive before access is known; wait for real access (or an error).
                if (access == null && error == null) return@watchAccountAccess
                found = access?.organizations?.firstOrNull()
                latch.countDown()
            }
        }
        latch.await(20, TimeUnit.SECONDS)
        instrumentation.runOnMainSync { registration?.remove() }
        return found
    }

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }
    // Icon labels ("Preview", "Change cover") start with an image span, so compare trimmed text.
    private fun shown(activity: Activity, label: String) = texts(activity.window.decorView).any { it.text.toString().trim() == label && it.isShown }
    /** Clicks the label's nearest clickable ancestor (tabs are cells around a label). */
    private fun tap(activity: Activity, label: String) {
        var view: View? = texts(activity.window.decorView).first { it.text.toString().trim() == label && it.isShown }
        while (view != null && !view.isClickable) view = view.parent as? View
        assertNotNull("Something clickable holds \"$label\"", view)
        view!!.performClick()
    }
    private fun described(activity: Activity, description: String): View? {
        fun find(view: View): View? = if (view.contentDescription?.toString() == description && view.isShown) view
            else (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return find(activity.window.decorView)
    }

    private fun capture(name: String) {
        val hold = InstrumentationRegistry.getArguments().getString("holdMs")?.toLongOrNull() ?: 600L
        instrumentation.waitForIdleSync(); SystemClock.sleep(hold)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "edit-org-profile").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun editorFollowsTheMockupViews() {
        val organization = managedOrganization()
        assumeTrue("Needs the phone signed in as an organization President", organization != null)
        val intent = Intent(instrumentation.targetContext, EditOrgProfileActivity::class.java)
            .putExtra("organizationId", organization!!.id).putExtra("orgName", organization.name)
        ActivityScenario.launch<EditOrgProfileActivity>(intent).use { scenario ->
            // Wait for access and the saved record (Save turns on once both are ready).
            var ready = false
            repeat(80) { if (!ready) { scenario.onActivity { ready = it.findViewById<View>(R.id.btnSaveProfile).isEnabled }; if (!ready) SystemClock.sleep(250) } }
            assertTrue("Editor loads for the President's organization", ready)
            scenario.onActivity {
                assertTrue(shown(it, "Edit profile"))
                assertTrue(shown(it, "Basic information")); assertTrue(shown(it, "Organization advisers"))
                assertFalse("Recruitment is on its own view", shown(it, "What students must submit"))
                assertTrue(shown(it, "Change cover")); assertTrue(shown(it, "Preview"))
            }
            capture("1-basic-info")
            scenario.onActivity { it.findViewById<NestedScrollView>(R.id.orgEditorPage).fullScroll(View.FOCUS_DOWN); it.currentFocus?.clearFocus() }
            capture("2-basic-info-bottom")
            scenario.onActivity {
                tap(it, "Recruitment") // the tab comes before the card title in the hierarchy
                assertFalse(shown(it, "Basic information"))
                assertTrue(shown(it, "Shown to students when they apply to join.")); assertTrue(shown(it, "Files for applicants"))
            }
            capture("3-recruitment")
            scenario.onActivity { it.findViewById<NestedScrollView>(R.id.orgEditorPage).fullScroll(View.FOCUS_DOWN); it.currentFocus?.clearFocus() }
            capture("4-recruitment-bottom")
            scenario.onActivity {
                tap(it, "All sections")
                assertTrue(shown(it, "Basic information")); assertTrue(shown(it, "Files for applicants"))
            }
            capture("5-all-sections")
            scenario.onActivity { tap(it, "Preview") }
            capture("6-preview")
        }
    }

    /** Unsaved edits (typed text, a new requirement, the chosen view) come back after recreation. Nothing is saved. */
    @Test fun unsavedEditsSurviveRecreation() {
        val organization = managedOrganization()
        assumeTrue("Needs the phone signed in as an organization President", organization != null)
        val intent = Intent(instrumentation.targetContext, EditOrgProfileActivity::class.java)
            .putExtra("organizationId", organization!!.id).putExtra("orgName", organization.name)
        fun awaitReady(scenario: ActivityScenario<EditOrgProfileActivity>) {
            var ready = false
            repeat(80) { if (!ready) { scenario.onActivity { ready = it.findViewById<View>(R.id.btnSaveProfile).isEnabled }; if (!ready) SystemClock.sleep(250) } }
            assertTrue("Editor loads for the President's organization", ready)
        }
        ActivityScenario.launch<EditOrgProfileActivity>(intent).use { scenario ->
            awaitReady(scenario)
            var hadStudentId = false
            scenario.onActivity {
                it.findViewById<android.widget.EditText>(R.id.etEditOrgDescription).setText("Draft description from the restore test")
                tap(it, "Recruitment")
                val chip = described(it, "Add Student ID as a requirement")
                hadStudentId = chip == null
                chip?.performClick()
            }
            assumeTrue("The organization already requires a Student ID", !hadStudentId)
            scenario.recreate()
            awaitReady(scenario)
            scenario.onActivity {
                assertTrue("The Recruitment view is still chosen", shown(it, "Shown to students when they apply to join.") && !shown(it, "Basic information"))
                assertTrue("The unsaved requirement is still listed", shown(it, "Student ID"))
                assertNull("Its quick-add chip stays hidden", described(it, "Add Student ID as a requirement"))
                assertEquals("Draft description from the restore test",
                    it.findViewById<android.widget.EditText>(R.id.etEditOrgDescription).text.toString())
            }
            capture("7-restored-after-recreate")
        }
    }
}
