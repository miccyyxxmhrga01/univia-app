package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.ListenerRegistration

class EventsActivity : StudentNavigationActivity() {

    private val db =
        SupabaseDatabase.getInstance()

    private val auth =
        SupabaseAuth.getInstance()

    private lateinit var rvEvents: RecyclerView

    private lateinit var adapter: EventAdapter

    private lateinit var tvEmpty: TextView

    private lateinit var fabAddEvent: FloatingActionButton

    private var organizationId = ""

    private var organizationName = ""

    private var eventsListener:
            ListenerRegistration? = null

    private var canManageEvents = false


    // =========================================================
    // CREATE
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        setContentView(
            R.layout.activity_events
        )

        // Glass in every role (user request 2026-11-18).
        UniviaGlass.events(this)

        organizationId =
            intent.getStringExtra(
                "organizationId"
            )?.trim()
                ?: ""

        organizationName =
            intent.getStringExtra(
                "organizationName"
            )?.trim()
                ?: "Organization"


        // =====================================================
        // TITLE
        // =====================================================

        // Same name as the "Activities" tool that opens this page (it used to read "<Organization> Events" and
        // wrap onto two large lines); the organization becomes a smaller second line.
        findViewById<TextView>(
            R.id.tvEventsTitle
        ).text =
            android.text.SpannableStringBuilder("Activities").apply {
                if (organizationName.isNotBlank()) {
                    val start = length
                    append("\n").append(organizationName)
                    setSpan(android.text.style.RelativeSizeSpan(.62f), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(android.text.style.ForegroundColorSpan(getColor(R.color.co_ink_secondary)), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }


        // =====================================================
        // BACK
        // =====================================================

        findViewById<View>(
            R.id.btnBackEvents
        ).setOnClickListener {
            finish()
        }

        // =====================================================
        // VIEWS
        // =====================================================

        rvEvents =
            findViewById(
                R.id.rvEvents
            )

        tvEmpty =
            findViewById(
                R.id.tvEmptyEvents
            )

        fabAddEvent =
            findViewById(
                R.id.fabAddEvent
            )


        // hide first until permission is verified
        fabAddEvent.visibility =
            View.GONE


        // =====================================================
        // RECYCLER
        // =====================================================

        adapter =
            EventAdapter(
                events = mutableListOf(),

                onLongClick = { event ->

                    handleEventLongClick(
                        event
                    )
                }
            )

        rvEvents.layoutManager =
            LinearLayoutManager(this)

        rvEvents.adapter =
            adapter


        // =====================================================
        // LOAD
        // =====================================================

        checkManagePermission()

        listenToEvents()
    }


    // =========================================================
    // CHECK ROLE / PERMISSION
    // =========================================================

    private fun checkManagePermission() {

        val uid =
            auth.currentUser?.uid

        if (uid == null) {

            canManageEvents =
                false

            fabAddEvent.visibility =
                View.GONE

            return
        }

        // Current server-checked access (2026-11-18), replacing the legacy users.role == "admin" field, which
        // Presidents no longer have: the organization's President creates and deletes its events; the Coordinator
        // can view and delete them. The server applies the same rule (bbco_private.manages) to every event write.
        db.accountAccess()
            .addOnSuccessListener(this) { access ->

                if (auth.currentUser?.uid != uid) return@addOnSuccessListener

                val president =
                    organizationId.isNotBlank() &&
                            access.organizations.any { it.id == organizationId }

                canManageEvents =
                    president || access.coordinator

                // Only the President creates events; the Coordinator can view and delete.
                val canCreate =
                    president


                fabAddEvent.visibility =
                    if (canCreate) {
                        View.VISIBLE
                    } else {
                        View.GONE
                    }

                // Events may have loaded first: add the "Tap +" hint to an already-shown empty state.
                if (canCreate && tvEmpty.visibility == View.VISIBLE && tvEmpty.text.toString() == "No activities yet.")
                    tvEmpty.text = "No activities yet.\nTap + to plan the first one."


                if (canCreate) {

                    fabAddEvent.setOnClickListener {

                        openCreateEvent()
                    }
                }
            }
            .addOnFailureListener {

                canManageEvents =
                    false

                fabAddEvent.visibility =
                    View.GONE
            }
    }


    // =========================================================
    // OPEN CREATE EVENT
    // =========================================================

    private fun openCreateEvent() {

        if (organizationId.isBlank()) {

            Toast.makeText(
                this,
                "Organization not found.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val intent =
            Intent(
                this,
                CreateEventActivity::class.java
            )

        intent.putExtra(
            "organizationId",
            organizationId
        )

        intent.putExtra(
            "organizationName",
            organizationName
        )

        startActivity(intent)
    }


    // =========================================================
    // LISTEN TO EVENTS
    // =========================================================

    private fun listenToEvents() {

        if (organizationId.isBlank()) {

            tvEmpty.visibility =
                View.VISIBLE

            tvEmpty.text =
                "Organization not found."

            return
        }

        eventsListener?.remove()


        eventsListener =
            db.collection("events")
                .whereEqualTo(
                    "organizationId",
                    organizationId
                )
                .addSnapshotListener { snapshot, error ->

                    if (error != null) {

                        Toast.makeText(
                            this,
                            "Unable to load events.",
                            Toast.LENGTH_SHORT
                        ).show()

                        return@addSnapshotListener
                    }


                    if (snapshot == null) {
                        return@addSnapshotListener
                    }


                    val events =
                        snapshot.documents
                            .map { document ->

                                EventModel(

                                    eventId =
                                        document.id,

                                    organizationId =
                                        document.getString(
                                            "organizationId"
                                        ) ?: "",

                                    organizationName =
                                        document.getString(
                                            "organizationName"
                                        ) ?: "",

                                    title =
                                        document.getString(
                                            "title"
                                        ) ?: "",

                                    description =
                                        document.getString(
                                            "description"
                                        ) ?: "",

                                    date =
                                        document.getString(
                                            "date"
                                        ) ?: "",

                                    time =
                                        document.getString(
                                            "time"
                                        ) ?: "",

                                    venue =
                                        document.getString(
                                            "venue"
                                        ) ?: "",

                                    createdBy =
                                        document.getString(
                                            "createdBy"
                                        ) ?: "",

                                    status =
                                        document.getString(
                                            "status"
                                        ) ?: "upcoming",

                                    createdAt =
                                        document.getLong(
                                            "createdAt"
                                        ) ?: 0L
                                )
                            }
                            .sortedByDescending {
                                it.createdAt
                            }


                    adapter.updateEvents(
                        events
                    )


                    tvEmpty.visibility =
                        if (events.isEmpty()) {
                            View.VISIBLE
                        } else {
                            View.GONE
                        }

                    // Tell the President how to start; other viewers just see that nothing is planned.
                    tvEmpty.text =
                        if (fabAddEvent.visibility == View.VISIBLE) "No activities yet.\nTap + to plan the first one."
                        else "No activities yet."


                    rvEvents.visibility =
                        if (events.isEmpty()) {
                            View.GONE
                        } else {
                            View.VISIBLE
                        }
                }
    }


    // =========================================================
    // LONG PRESS
    // =========================================================

    private fun handleEventLongClick(
        event: EventModel
    ) {

        if (!canManageEvents) {

            // Student / unauthorized account:
            // no delete option.
            return
        }

        confirmDeleteEvent(
            event
        )
    }


    // =========================================================
    // CONFIRM DELETE
    // =========================================================

    private fun confirmDeleteEvent(
        event: EventModel
    ) {

        AlertDialog.Builder(this)
            .setTitle(
                "Delete Event"
            )
            .setMessage(
                "Are you sure you want to delete \"${event.title}\"?"
            )
            .setNegativeButton(
                "Cancel",
                null
            )
            .setPositiveButton(
                "Delete"
            ) { _, _ ->

                deleteEvent(
                    event
                )
            }
            .show()
    }


    // =========================================================
    // DELETE EVENT
    // =========================================================

    private fun deleteEvent(
        event: EventModel
    ) {

        if (!canManageEvents) {

            Toast.makeText(
                this,
                "You do not have permission to delete this event.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }


        if (event.eventId.isBlank()) {

            Toast.makeText(
                this,
                "Event ID not found.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }


        db.collection("events")
            .document(
                event.eventId
            )
            .delete()
            .addOnSuccessListener {

                Toast.makeText(
                    this,
                    "Event deleted.",
                    Toast.LENGTH_SHORT
                ).show()

                // No need to manually remove from adapter.
                // Firestore listener updates automatically.
            }
            .addOnFailureListener { error ->

                Toast.makeText(
                    this,
                    "Unable to delete event: ${error.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }


    // =========================================================
    // CLEANUP
    // =========================================================

    override fun onDestroy() {

        eventsListener?.remove()

        eventsListener =
            null

        super.onDestroy()
    }
}