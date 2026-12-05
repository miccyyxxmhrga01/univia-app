package com.example.kayara

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputLayout
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class CreateEventActivity : AppCompatActivity() {

    private val db =
        SupabaseDatabase.getInstance()

    private val auth =
        SupabaseAuth.getInstance()

    private lateinit var etTitle: EditText
    private lateinit var etDate: EditText
    private lateinit var etTime: EditText
    private lateinit var etVenue: EditText
    private lateinit var etDescription: EditText

    private lateinit var btnSaveEvent: MaterialButton

    private var organizationId = ""
    private var organizationName = ""

    private lateinit var unsaved: UnsavedChangesGuard

    /**
     * A read-only field that opens a picker. It stays focusable so keyboard, D-pad and switch
     * users can reach it, opens on Enter/D-pad center as well as tap, and never shows the IME.
     */
    private fun pickerField(field: EditText, open: () -> Unit) {
        field.isFocusable = true
        field.isFocusableInTouchMode = false
        field.isCursorVisible = false
        field.keyListener = null
        field.showSoftInputOnFocus = false
        field.setOnClickListener { open() }
        field.setOnKeyListener { _, keyCode, event ->
            val activate = keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
                keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
                keyCode == android.view.KeyEvent.KEYCODE_SPACE
            if (activate && event.action == android.view.KeyEvent.ACTION_UP) open()
            activate
        }
        androidx.core.view.ViewCompat.setAccessibilityDelegate(field, object : androidx.core.view.AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
                info.isEditable = false
            }
        })
    }

    private fun boxOf(field: EditText): TextInputLayout? =
        generateSequence(field.parent) { it.parent }.filterIsInstance<TextInputLayout>().firstOrNull()

    /**
     * Inline error under the field (announced by the layout's live region), never a toast. Picker
     * fields can't take touch focus, so they are scrolled into view instead.
     */
    private fun showFieldError(field: EditText, message: Int, reveal: Boolean) {
        val box = boxOf(field)
        if (box != null) box.error = getString(message) else field.error = getString(message)
        if (!reveal) return
        if (field.isFocusableInTouchMode) field.requestFocus()
        else field.requestRectangleOnScreen(android.graphics.Rect(0, 0, field.width, field.height))
    }

    private fun clearErrorOnChange(field: EditText) {
        field.doAfterTextChanged {
            boxOf(field)?.takeIf { it.error != null }?.apply { error = null; isErrorEnabled = false }
        }
    }


    // =========================================================
    // ON CREATE
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        setContentView(
            R.layout.activity_create_event
        )

        // Glass in every role (2026-11-18): the shared aura behind the form.
        UniviaGlass.page(this)
        findViewById<android.widget.ImageView>(R.id.btnBackEvents)?.apply {
            setImageResource(R.drawable.co_ic_back)
            imageTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.co_deep))
        }
        listOf(R.id.etEventTitle, R.id.etEventDate, R.id.etEventTime, R.id.etEventVenue, R.id.etEventDescription).forEach { id ->
            findViewById<EditText>(id)?.apply {
                background = CoordinatorKit.surface(context, CoordinatorSurface.RECESSED, 16f)
                setTextColor(getColor(R.color.co_ink))
                setHintTextColor(0xFF6B5B7D.toInt())
                setPadding(CoordinatorKit.dp(context, 14), CoordinatorKit.dp(context, 12), CoordinatorKit.dp(context, 14), CoordinatorKit.dp(context, 12))
            }
        }
        findViewById<MaterialButton>(R.id.btnSaveEvent)?.apply {
            backgroundTintList = null
            background = CoordinatorKit.surface(context, CoordinatorSurface.PRIMARY, 18f)
            setTextColor(android.graphics.Color.WHITE)
        }


        // =====================================================
        // GET ORGANIZATION
        // =====================================================

        organizationId =
            intent.getStringExtra(
                "organizationId"
            )?.trim()
                ?: ""

        organizationName =
            intent.getStringExtra(
                "organizationName"
            )?.trim()
                ?: ""


        // =====================================================
        // FIND VIEWS
        // =====================================================

        etTitle =
            findViewById(
                R.id.etEventTitle
            )

        etDate =
            findViewById(
                R.id.etEventDate
            )

        etTime =
            findViewById(
                R.id.etEventTime
            )

        etVenue =
            findViewById(
                R.id.etEventVenue
            )

        etDescription =
            findViewById(
                R.id.etEventDescription
            )

        btnSaveEvent =
            findViewById(
                R.id.btnSaveEvent
            )


        // =====================================================
        // BACK BUTTON
        // btnBackCreateEvent is a FrameLayout/View
        // =====================================================

        unsaved = UnsavedChangesGuard(this) {
            listOf(etTitle, etDate, etTime, etVenue, etDescription)
                .joinToString("\u0000") { it.text.toString().trim() }
        }
        unsaved.markClean()
        listOf(etTitle, etDate, etTime, etVenue).forEach(::clearErrorOnChange)

        findViewById<View>(
            R.id.btnBackCreateEvent
        ).setOnClickListener {

            unsaved.requestExit()
        }


        // =====================================================
        // DATE
        // =====================================================

        pickerField(etDate) { showDatePicker() }


        // =====================================================
        // TIME
        // =====================================================

        pickerField(etTime) { showTimePicker() }


        // =====================================================
        // SAVE
        // =====================================================

        btnSaveEvent.setOnClickListener {

            saveEvent()
        }
    }


    // =========================================================
    // DATE PICKER
    // =========================================================

    private fun showDatePicker() {

        val calendar =
            Calendar.getInstance()

        val dialog =
            DatePickerDialog(
                this,
                { _, year, month, day ->

                    val selected =
                        Calendar.getInstance()

                    selected.set(
                        Calendar.YEAR,
                        year
                    )

                    selected.set(
                        Calendar.MONTH,
                        month
                    )

                    selected.set(
                        Calendar.DAY_OF_MONTH,
                        day
                    )

                    val format =
                        SimpleDateFormat(
                            "MMMM dd, yyyy",
                            Locale.getDefault()
                        )

                    etDate.setText(
                        format.format(
                            selected.time
                        )
                    )
                },

                calendar.get(
                    Calendar.YEAR
                ),

                calendar.get(
                    Calendar.MONTH
                ),

                calendar.get(
                    Calendar.DAY_OF_MONTH
                )
            )

        // Do not allow past dates
        dialog.datePicker.minDate =
            System.currentTimeMillis() - 1000

        dialog.show()
    }


    // =========================================================
    // TIME PICKER
    // =========================================================

    private fun showTimePicker() {

        val calendar =
            Calendar.getInstance()

        TimePickerDialog(
            this,

            { _, hour, minute ->

                val selected =
                    Calendar.getInstance()

                selected.set(
                    Calendar.HOUR_OF_DAY,
                    hour
                )

                selected.set(
                    Calendar.MINUTE,
                    minute
                )

                val format =
                    SimpleDateFormat(
                        "h:mm a",
                        Locale.getDefault()
                    )

                etTime.setText(
                    format.format(
                        selected.time
                    )
                )
            },

            calendar.get(
                Calendar.HOUR_OF_DAY
            ),

            calendar.get(
                Calendar.MINUTE
            ),

            false
        ).show()
    }


    // =========================================================
    // SAVE EVENT
    // =========================================================

    private fun saveEvent() {

        val title =
            etTitle.text
                .toString()
                .trim()

        val date =
            etDate.text
                .toString()
                .trim()

        val time =
            etTime.text
                .toString()
                .trim()

        val venue =
            etVenue.text
                .toString()
                .trim()

        val description =
            etDescription.text
                .toString()
                .trim()


        // =====================================================
        // VALIDATION
        // =====================================================

        // Every missing field is marked at once; the first one is brought into view.
        val missing = listOf(
            Triple(etTitle, title, R.string.event_error_title),
            Triple(etDate, date, R.string.event_error_date),
            Triple(etTime, time, R.string.event_error_time),
            Triple(etVenue, venue, R.string.event_error_venue)
        ).filter { it.second.isBlank() }

        if (missing.isNotEmpty()) {

            missing.forEachIndexed { index, (field, _, message) -> showFieldError(field, message, reveal = index == 0) }

            return
        }


        if (organizationId.isBlank()) {

            Toast.makeText(
                this,
                "Organization information is missing.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }


        val uid =
            auth.currentUser?.uid

        if (uid == null) {

            Toast.makeText(
                this,
                "User not signed in.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }


        // =====================================================
        // DISABLE WHILE SAVING
        // =====================================================

        btnSaveEvent.isEnabled =
            false

        btnSaveEvent.text =
            "Creating Event..."


        // =====================================================
        // CREATE FIRESTORE DOCUMENT
        // =====================================================

        val eventRef =
            db.collection(
                "events"
            ).document()


        val data =
            hashMapOf<String, Any>(

                "eventId" to
                        eventRef.id,

                "organizationId" to
                        organizationId,

                "organizationName" to
                        organizationName,

                "title" to
                        title,

                "date" to
                        date,

                "time" to
                        time,

                "venue" to
                        venue,

                "description" to
                        description,

                "createdBy" to
                        uid,

                "status" to
                        "upcoming",

                "createdAt" to
                        System.currentTimeMillis()
            )


        eventRef
            .set(data)
            .addOnSuccessListener {

                Toast.makeText(
                    this,
                    "Event created successfully.",
                    Toast.LENGTH_SHORT
                ).show()

                unsaved.leave()
            }
            .addOnFailureListener { error ->

                btnSaveEvent.isEnabled =
                    true

                btnSaveEvent.text =
                    "Create Event"

                android.util.Log.w("CreateEvent", "Event insert failed", error)

                // The form keeps its values; offer the retry right where the user is.
                Snackbar.make(btnSaveEvent, R.string.event_error_save, Snackbar.LENGTH_LONG)
                    .setAction(R.string.join_try_again) { saveEvent() }
                    .show()
            }
    }
}