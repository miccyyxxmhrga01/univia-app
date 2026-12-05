package com.example.kayara

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.example.kayara.CoordinatorKit as K

class EventsActivity : StudentNavigationActivity() {

    private val db = SupabaseDatabase.getInstance()
    private val auth = SupabaseAuth.getInstance()

    private lateinit var rvEvents: RecyclerView
    private lateinit var adapter: EventAdapter
    private lateinit var tvEmpty: TextView
    private lateinit var fabAddEvent: TextView
    private lateinit var chipsHost: LinearLayout
    private lateinit var skeletonHost: LinearLayout
    private lateinit var emptyHost: LinearLayout

    private var organizationId = ""
    private var organizationName = ""
    private var eventsListener: ListenerRegistration? = null
    private var canManageEvents = false
    private var canCreateEvents = false
    private var allEvents = listOf<EventModel>()
    private var filterIndex = 0
    private var initialLoaded = false
    private var loadError: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        organizationId = intent.getStringExtra("organizationId")?.trim() ?: ""
        organizationName = intent.getStringExtra("organizationName")?.trim()?.ifBlank { "Organization" } ?: "Organization"

        val dp = { v: Number -> K.dp(this, v) }
        val root = K.column(this).apply {
            background = UniviaGlass.AuraDrawable(resources)
            fitsSystemWindows = true
        }

        val header = K.hRow(this).apply { setPadding(dp(8), dp(8), dp(16), dp(8)) }
        val backBtn = K.iconButton(this, R.drawable.co_ic_back, getString(R.string.back), raised = false) { finish() }.apply {
            id = R.id.btnBackEvents
        }
        val titleCol = K.column(this)
        val titleTv = K.text(this, "Activities", 19f, 2, getColor(R.color.co_deep)).apply {
            id = R.id.tvEventsTitle
            ViewCompat.setAccessibilityHeading(this, true)
        }
        titleCol.addView(titleTv)
        if (organizationName.isNotBlank()) {
            titleCol.addView(K.secondary(this, organizationName, 12f))
        }
        fabAddEvent = K.button(this, "New", K.Style.PRIMARY, R.drawable.co_ic_plus) { openCreateEvent() }.apply {
            id = R.id.fabAddEvent
            contentDescription = getString(R.string.ui_create_event)
            minHeight = dp(40)
            setPadding(dp(12), 0, dp(14), 0)
            visibility = View.GONE
        }
        header.addView(backBtn)
        header.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4); marginEnd = dp(8) })
        header.addView(fabAddEvent)
        root.addView(header)
        root.addView(View(this).apply { setBackgroundColor(0x1F3B176A) }, LinearLayout.LayoutParams(-1, maxOf(1, dp(1))))

        chipsHost = K.column(this).apply {
            setPadding(dp(16), dp(10), dp(16), 0)
            visibility = View.GONE
        }
        root.addView(chipsHost)

        val stage = FrameLayout(this)
        skeletonHost = K.column(this).apply { setPadding(dp(16), dp(12), dp(16), dp(16)) }
        emptyHost = K.column(this).apply { setPadding(dp(16), dp(24), dp(16), dp(24)); visibility = View.GONE }
        tvEmpty = TextView(this).apply { id = R.id.tvEmptyEvents; visibility = View.GONE }
        rvEvents = RecyclerView(this).apply {
            id = R.id.rvEvents
            clipToPadding = false
            setPadding(dp(14), dp(6), dp(14), dp(24))
            visibility = View.GONE
        }
        stage.addView(rvEvents, FrameLayout.LayoutParams(-1, -1))
        stage.addView(emptyHost, FrameLayout.LayoutParams(-1, -1))
        stage.addView(skeletonHost, FrameLayout.LayoutParams(-1, -1))
        stage.addView(tvEmpty, FrameLayout.LayoutParams(-2, -2))
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        UniviaPressFeedback.install(root)

        adapter = EventAdapter(
            events = mutableListOf(),
            onLongClick = { event -> handleEventLongClick(event) },
            onDeleteClick = { event -> handleEventLongClick(event) }
        )
        rvEvents.layoutManager = LinearLayoutManager(this)
        rvEvents.adapter = adapter

        if (organizationId.isNotBlank()) {
            K.loading(skeletonHost, "Loading activities…", rows = 3, kind = PageSkeletons.Kind.LIST)
        }
        checkManagePermission()
        listenToEvents()
    }

    private fun checkManagePermission() {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            canManageEvents = false
            canCreateEvents = false
            fabAddEvent.visibility = View.GONE
            adapter.canManage = false
            return
        }
        db.accountAccess().addOnSuccessListener(this) { access ->
            if (auth.currentUser?.uid != uid) return@addOnSuccessListener
            val president = organizationId.isNotBlank() && access.organizations.any { it.id == organizationId }
            canManageEvents = president || access.coordinator
            canCreateEvents = president
            fabAddEvent.visibility = if (canCreateEvents) View.VISIBLE else View.GONE
            adapter.canManage = canManageEvents
            if (initialLoaded) renderState()
        }.addOnFailureListener {
            canManageEvents = false
            canCreateEvents = false
            fabAddEvent.visibility = View.GONE
            adapter.canManage = false
        }
    }

    private fun openCreateEvent() {
        if (organizationId.isBlank()) {
            Toast.makeText(this, "Organization not found.", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(
            Intent(this, CreateEventActivity::class.java)
                .putExtra("organizationId", organizationId)
                .putExtra("organizationName", organizationName)
        )
    }

    private fun listenToEvents() {
        if (organizationId.isBlank()) {
            K.cancelSkeleton(skeletonHost)
            skeletonHost.visibility = View.GONE
            emptyHost.removeAllViews()
            K.state(emptyHost, R.drawable.co_ic_calendar, "Organization not found", "Select an organization first.")
            emptyHost.visibility = View.VISIBLE
            return
        }

        eventsListener?.remove()
        eventsListener = db.collection("events")
            .whereEqualTo("organizationId", organizationId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    loadError = error.message ?: "Unable to load events."
                    if (!initialLoaded) renderState()
                    else Toast.makeText(this, "Unable to load events.", Toast.LENGTH_SHORT).show()
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                loadError = null
                initialLoaded = true
                allEvents = snapshot.documents.map { document ->
                    EventModel(
                        eventId = document.id,
                        organizationId = document.getString("organizationId") ?: "",
                        organizationName = document.getString("organizationName") ?: "",
                        title = document.getString("title") ?: "",
                        description = document.getString("description") ?: "",
                        date = document.getString("date") ?: "",
                        time = document.getString("time") ?: "",
                        venue = document.getString("venue") ?: "",
                        createdBy = document.getString("createdBy") ?: "",
                        status = document.getString("status") ?: "upcoming",
                        createdAt = document.getLong("createdAt") ?: 0L
                    )
                }
                renderState()
            }
    }

    private fun renderState() {
        K.cancelSkeleton(skeletonHost)
        skeletonHost.visibility = View.GONE

        if (!initialLoaded && loadError != null) {
            chipsHost.visibility = View.GONE
            rvEvents.visibility = View.GONE
            emptyHost.removeAllViews()
            K.state(
                emptyHost,
                R.drawable.co_ic_wifi_off,
                "Couldn’t load activities",
                loadError.orEmpty(),
                "Try again" to {
                    loadError = null
                    skeletonHost.visibility = View.VISIBLE
                    K.loading(skeletonHost, "Loading activities…", rows = 3, kind = PageSkeletons.Kind.LIST)
                    listenToEvents()
                }
            )
            emptyHost.visibility = View.VISIBLE
            K.revealIfWasLoading(emptyHost)
            return
        }

        val enriched = allEvents.map { it to EventAdapter.parseDate(it.date) }
        val upcomingCount = enriched.count { !it.second.past }
        val pastCount = enriched.size - upcomingCount

        if (allEvents.isEmpty()) {
            chipsHost.visibility = View.GONE
            rvEvents.visibility = View.GONE
            emptyHost.removeAllViews()
            K.state(
                emptyHost,
                R.drawable.co_ic_calendar,
                "No activities yet",
                if (canCreateEvents) "Plan campus events, assemblies, and organization activities." else "No activities have been posted yet.",
                if (canCreateEvents) "Plan activity" to { openCreateEvent() } else null
            )
            emptyHost.visibility = View.VISIBLE
            K.revealIfWasLoading(emptyHost)
            return
        }

        chipsHost.visibility = View.VISIBLE
        chipsHost.removeAllViews()
        K.chips(
            chipsHost,
            listOf("All" to enriched.size, "Upcoming" to upcomingCount, "Past" to pastCount),
            filterIndex
        ) { next ->
            if (filterIndex != next) {
                filterIndex = next
                renderState()
            }
        }

        val visible = enriched.filter { (_, meta) ->
            when (filterIndex) {
                1 -> !meta.past
                2 -> meta.past
                else -> true
            }
        }.sortedWith { a, b ->
            if (a.second.past != b.second.past) if (a.second.past) 1 else -1
            else if (!a.second.past && a.second.timeMs > 0 && b.second.timeMs > 0) a.second.timeMs.compareTo(b.second.timeMs)
            else b.first.createdAt.compareTo(a.first.createdAt)
        }.map { it.first }

        adapter.updateEvents(visible)
        if (visible.isEmpty()) {
            rvEvents.visibility = View.GONE
            emptyHost.removeAllViews()
            K.state(emptyHost, R.drawable.co_ic_calendar, "No activities in this view", "Try another filter.", "Show all" to {
                filterIndex = 0
                renderState()
            })
            emptyHost.visibility = View.VISIBLE
            K.revealIfWasLoading(emptyHost)
        } else {
            emptyHost.visibility = View.GONE
            rvEvents.visibility = View.VISIBLE
            K.revealIfWasLoading(rvEvents)
        }
    }

    private fun handleEventLongClick(event: EventModel) {
        if (!canManageEvents) return
        confirmDeleteEvent(event)
    }

    private fun confirmDeleteEvent(event: EventModel) {
        val dp = { v: Number -> K.dp(this, v) }
        val dialog = BottomSheetDialog(this)
        val sheet = K.column(this).apply {
            setPadding(dp(20), dp(12), dp(20), dp(24))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.WHITE, 0xFFF7F2FC.toInt())).apply {
                val r = dp(28).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        sheet.addView(View(this).apply {
            background = GradientDrawable().apply { setColor(0xFFCFC2DF.toInt()); cornerRadius = dp(2).toFloat() }
        }, LinearLayout.LayoutParams(dp(40), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(14) })
        K.add(sheet, K.text(this, "Delete event?", 17f, 1, getColor(R.color.co_deep)), 4)
        K.add(sheet, K.secondary(this, "Are you sure you want to delete “${event.title}”? This cannot be undone.", 13f), 16)
        K.add(sheet, K.button(this, "Delete event", K.Style.DANGER) { dialog.dismiss(); deleteEvent(event) }, 8)
        K.add(sheet, K.button(this, "Cancel", K.Style.SECONDARY) { dialog.dismiss() }, 0)
        dialog.setContentView(sheet)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
        }
        dialog.show()
    }

    private fun deleteEvent(event: EventModel) {
        if (!canManageEvents) {
            Toast.makeText(this, "You do not have permission to delete this event.", Toast.LENGTH_SHORT).show()
            return
        }
        if (event.eventId.isBlank()) {
            Toast.makeText(this, "Event ID not found.", Toast.LENGTH_SHORT).show()
            return
        }
        db.collection("events").document(event.eventId).delete()
            .addOnSuccessListener { Toast.makeText(this, "Event deleted.", Toast.LENGTH_SHORT).show() }
            .addOnFailureListener { error -> Toast.makeText(this, "Unable to delete event: ${error.message}", Toast.LENGTH_LONG).show() }
    }

    override fun onDestroy() {
        eventsListener?.remove()
        eventsListener = null
        super.onDestroy()
    }
}
