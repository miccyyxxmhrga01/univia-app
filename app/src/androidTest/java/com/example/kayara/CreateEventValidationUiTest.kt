package com.example.kayara

import android.content.Intent
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.textfield.TextInputLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Required-field feedback on Create Event is inline (under each field) instead of a toast, every
 * missing field is marked at once, and an error clears as soon as that field changes. The form
 * is never completed, so no event is written.
 */
@RunWith(AndroidJUnit4::class)
class CreateEventValidationUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun box(field: EditText): TextInputLayout =
        generateSequence(field.parent) { it.parent }.filterIsInstance<TextInputLayout>().first()

    @Test fun missingFieldsShowInlineErrorsThatClearOnChange() {
        val intent = Intent(instrumentation.targetContext, CreateEventActivity::class.java)
            .putExtra("organizationId", "layout-check-organization")
            .putExtra("organizationName", "Layout Check Organization")
        ActivityScenario.launch<CreateEventActivity>(intent).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val title = activity.findViewById<EditText>(R.id.etEventTitle)
                val date = activity.findViewById<EditText>(R.id.etEventDate)
                val time = activity.findViewById<EditText>(R.id.etEventTime)
                val venue = activity.findViewById<EditText>(R.id.etEventVenue)
                activity.findViewById<android.view.View>(R.id.btnSaveEvent).performClick()

                assertEquals(activity.getString(R.string.event_error_title), box(title).error?.toString())
                assertEquals(activity.getString(R.string.event_error_date), box(date).error?.toString())
                assertEquals(activity.getString(R.string.event_error_time), box(time).error?.toString())
                assertEquals(activity.getString(R.string.event_error_venue), box(venue).error?.toString())
                assertTrue("The first missing field takes focus", title.isFocused)
                // The save button stays available: validation never started a request.
                assertTrue(activity.findViewById<android.view.View>(R.id.btnSaveEvent).isEnabled)

                title.setText("Layout check")
                date.setText("Nov 20, 2026")
                assertNull(box(title).error)
                assertNull(box(date).error)
                assertEquals(activity.getString(R.string.event_error_time), box(time).error?.toString())

                // Only the fields that are still empty are reported on the next attempt.
                activity.findViewById<android.view.View>(R.id.btnSaveEvent).performClick()
                assertNull(box(title).error)
                assertEquals(activity.getString(R.string.event_error_venue), box(venue).error?.toString())
                assertTrue(activity.findViewById<android.view.View>(R.id.btnSaveEvent).isEnabled)
            }
        }
    }
}
