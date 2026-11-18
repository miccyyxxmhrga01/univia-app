package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import com.bumptech.glide.Glide
import com.example.kayara.CoordinatorKit.Style
import com.example.kayara.CoordinatorKit.Tone
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/**
 * Organization details for students (approved redesign). Uses organization-published fields; the main action
 * (Apply to join, Open chat, Update application) sits in a fixed bar that replaces the dock while it shows.
 */
class StudentOrganizationDetailsFragment : Fragment() {
    companion object {
        fun newInstance(id: String, name: String = "") = StudentOrganizationDetailsFragment().apply {
            arguments = Bundle().apply { putString("organizationId", id); putString("organizationName", name) }
        }
    }
    private val db = SupabaseDatabase.getInstance()
    private var content: LinearLayout? = null
    private var bar: LinearLayout? = null
    private val listeners = mutableListOf<ListenerRegistration>()
    private var document: DocumentSnapshot? = null
    private var membership = "loading"
    private var applicationFeedback = ""
    private var officerTerm: String? = null
    private var failed = false
    private var loading = true
    private var generation = 0
    private var activities = emptyList<StudentOrganizationActivity>()
    private val organizationId get() = arguments?.getString("organizationId").orEmpty()
    override fun onCreateView(inflater: android.view.LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val c = requireContext()
        val page = StudentShowcaseUi.page(c, R.id.studentOrganizationDetailsPage)
        val frame = FrameLayout(c)
        frame.addView(page.first, FrameLayout.LayoutParams(-1, -1))
        bar = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        frame.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        content = page.second; render(); return frame
    }
    override fun onResume() { super.onResume(); load() }
    override fun onPause() { stop(); dock(false); super.onPause() }
    private fun stop() { generation++; listeners.forEach { it.remove() }; listeners.clear() }
    /** The fixed action bar replaces the phone dock while it shows (same rule as the staff workspaces). */
    private fun dock(hidden: Boolean) {
        val root = activity?.findViewById<View>(R.id.rootDashboard) ?: return
        val rail = activity?.findViewById<LinearLayout>(R.id.navItemsContainer)?.orientation == LinearLayout.VERTICAL
        val hide = hidden && !rail && isResumed
        if ((root.getTag(R.id.coDockSuppressed) == true) == hide) return
        root.setTag(R.id.coDockSuppressed, hide)
        activity?.findViewById<View>(R.id.customBottomNav)?.visibility = if (hide) View.GONE else View.VISIBLE
        StudentFloatingNavigation.update(root)
    }
    private fun load() {
        stop(); val ticket = generation
        val uid = SupabaseAuth.getInstance().currentUser?.uid ?: return
        if (organizationId.isBlank() || '/' in organizationId) { failed = true; loading = false; render(); return }
        loading = true; failed = false; membership = "loading"; render()
        listeners += db.collection("organizations").document(organizationId).addSnapshotListener { record, error ->
            if (ticket != generation || view == null || SupabaseAuth.getInstance().currentUser?.uid != uid) return@addSnapshotListener
            loading = false; failed = error != null || record?.exists() != true; document = if (failed) null else record; render()
        }
        listeners += db.collection("memberships").whereEqualTo("studentId", uid).whereEqualTo("organizationId", organizationId)
            .addSnapshotListener(useCache = false) { records, error ->
                if (ticket != generation || view == null || SupabaseAuth.getInstance().currentUser?.uid != uid) return@addSnapshotListener
                officerTerm = if (error == null) records?.documents?.firstOrNull { it.getString("status") == "approved" && it.getString("role") == "officer" }?.getString("officerTerm").orEmpty()
                    .takeIf { records?.documents?.any { row -> row.getString("status") == "approved" && row.getString("role") == "officer" } == true } else null
                membership = if (error == null && records != null) {
                    val statuses = records.documents.map { it.getString("status").orEmpty().trim().lowercase(java.util.Locale.ROOT) }
                    when { "approved" in statuses -> "approved"; "pending" in statuses -> "pending"; else -> statuses.firstOrNull().orEmpty() }
                } else "unavailable"
                val application = records?.documents?.firstOrNull { it.getString("status") == membership }
                applicationFeedback = application?.getString("managerMessage").orEmpty().ifBlank { application?.getString("rejectionReason").orEmpty() }
                render()
            }
        listeners += db.collection("events").whereEqualTo("organizationId", organizationId).addSnapshotListener(useCache = true) { records, error ->
            if (ticket != generation || view == null || SupabaseAuth.getInstance().currentUser?.uid != uid) return@addSnapshotListener
            activities = if (error == null) records?.documents.orEmpty().map { event ->
                StudentOrganizationActivity(event.id, event.getString("title").orEmpty(), event.getString("date").orEmpty(), event.getString("time").orEmpty(), event.getString("venue").orEmpty().ifBlank { event.getString("location").orEmpty() })
            } else emptyList()
            render()
        }
    }
    private fun join() {
        parentFragmentManager.beginTransaction().replace(R.id.fragmentContainer, BrowseOrgsFragment().apply {
            arguments = Bundle().apply { putString("joinOrganizationId", organizationId) }
        }).addToBackStack("student.join").commit()
    }
    private fun render() {
        val root = content ?: return; root.removeAllViews(); val c = root.context
        val actionBar = bar
        actionBar?.apply { removeAllViews(); visibility = View.GONE }
        val back = { requireActivity().onBackPressedDispatcher.onBackPressed() }
        val record = document
        val name = record?.getString("orgName").orEmpty().trim().ifBlank { arguments?.getString("organizationName").orEmpty() }.ifBlank { "Organization" }
        fun value(key: String) = record?.getString(key).orEmpty().trim()
        val share = K.iconButton(c, R.drawable.co_ic_external, "Share organization", raised = false) {
            val text = listOf(name, value("description")).filter { it.isNotBlank() }.joinToString("\n\n")
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share organization"))
        }
        K.header(root, "Organization", back = back, actions = if (record != null) listOf(share) else emptyList())
        if (loading) { K.loading(root, "Loading organization…", 3, PageSkeletons.Kind.DETAIL); dock(false); return }
        if (failed || record == null) { K.state(root, R.drawable.co_ic_wifi_off, "This organization couldn't load", "Check your connection, then try again.", "Try again" to ::load); dock(false); return }

        // Identity card: cover photo, avatar, name, category and the student's own status.
        val card = K.card(root, 20).apply { setPadding(0, 0, 0, K.dp(c, 16)) }
        val cover = value("coverUrl").ifBlank { value("coverPhotoUrl") }
        card.addView(ImageView(c).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            // Round only the top corners so the photo follows the card's 20dp corners.
            val radius = K.dp(c, 20).toFloat()
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height + radius.toInt(), radius)
            }
            clipToOutline = true
            if (cover.startsWith("https://")) Glide.with(this).load(cover).into(this) else setImageResource(R.drawable.campus_explore)
        }, LinearLayout.LayoutParams(-1, K.dp(c, 104)))
        val body = K.column(c).apply { setPadding(K.dp(c, 16), K.dp(c, 12), K.dp(c, 16), 0) }
        card.addView(body)
        val category = value("organizationCategory").ifBlank { value("category") }.takeUnless { it.lowercase(java.util.Locale.ROOT) in setOf("normal", "available", "joined", "pending") }.orEmpty()
        val count = record.getLong("memberCount")
        K.identity(body, K.orgAvatar(c, CoordinatorEntry(organizationId, mapOf("orgName" to name, "shortCode" to value("shortCode"), "avatarUrl" to value("avatarUrl"))), 56),
            name, listOf(value("shortCode"), category).filter(String::isNotBlank).joinToString(" · "))
        val you = when (membership) { "approved" -> "Member"; "pending" -> "Applied"; "revision" -> "Needs changes"; "loading" -> "Checking…"; else -> "Not joined" }
        K.facts(body, listOfNotNull(count?.let { it.toString() to "Members" }, (category.ifBlank { "Campus" }) to "Category", you to "You"))

        val description = value("description").ifBlank { value("organizationDescription") }.ifBlank { value("recruitmentInfo") }
        if (description.isNotBlank()) { K.section(root, "About"); K.prose(root, description, 20) }

        K.section(root, "Next activity")
        val upcoming = StudentOrganizationActivity.upcoming(activities, System.currentTimeMillis())
        K.row(K.group(root, 20), K.tile(c, R.drawable.co_ic_calendar, Tone.ROSE), upcoming?.title?.ifBlank { "Organization activity" } ?: "Events and activities",
            upcoming?.let { listOf(it.date, it.time, it.location).filter { v -> v.isNotBlank() }.joinToString(" · ") } ?: "No upcoming activity is published. Open the schedule.") {
            startActivity(Intent(c, EventsActivity::class.java).putExtra("organizationId", organizationId).putExtra("organizationName", name))
        }

        when (membership) {
            "approved" -> {
                K.section(root, "Membership")
                val g = K.group(root, 20)
                K.row(g, K.tile(c, R.drawable.co_ic_message, Tone.VIOLET), "Organization chat", "Group conversation with all members") { openOrganizationChat(c, organizationId, name, false) }
                val term = officerTerm
                val officer = term != null && (term.isBlank() || value("currentAcademicYear").isBlank() ||
                    OrganizationWorkspaceData.normalizedTerm(term) == OrganizationWorkspaceData.normalizedTerm(value("currentAcademicYear")))
                if (officer) {
                    K.row(g, K.tile(c, R.drawable.co_ic_id_card, Tone.BLUE), "Officer workspace", "Your tasks, reviews and signatures") {
                        startActivity(Intent(c, OfficerWorkspaceActivity::class.java).putExtra("organizationId", organizationId))
                    }
                    K.row(g, K.tile(c, R.drawable.co_ic_users, Tone.BLUE), "Officers chat", "Current officers and the President") {
                        startActivity(Intent(c, ChatActivity::class.java).putExtra("organizationId", organizationId).putExtra("organizationName", name).putExtra("organization.officersChat", true))
                    }
                }
                K.row(g, K.tile(c, R.drawable.co_ic_clipboard, Tone.SLATE), "Forms and requirements") {
                    parentFragmentManager.beginTransaction().replace(R.id.fragmentContainer, RequirementsFragment.newInstance(organizationId, viewOnly = true, canDelete = false)).addToBackStack("student.forms").commit()
                }
            }
            "pending" -> K.note(root, "Your membership application is waiting for a decision. You're notified when it's decided.", gap = 20)
            "revision" -> K.note(root, "Changes requested: " + applicationFeedback.ifBlank { "Update the requirements requested by the organization." }, true, 20)
            "rejected" -> K.note(root, "Your last application wasn't approved." + (if (applicationFeedback.isBlank()) "" else " Reason: $applicationFeedback") + " You can apply again.", true, 20)
            "unavailable" -> K.state(root, R.drawable.co_ic_info, "Membership status couldn't load", "Check your connection, then try again.", "Try again" to ::load, gap = 20)
        }

        K.section(root, "Contact")
        val contact = K.group(root, 20)
        val manager = value("adminName").ifBlank { value("adviserName1") }.ifBlank { value("adviserName") }
        if (manager.isNotBlank()) K.row(contact, K.tile(c, R.drawable.co_ic_user, Tone.SLATE), manager, "Organization contact")
        val email = value("email").ifBlank { value("adviserEmail") }
        if (email.isNotBlank()) K.row(contact, K.tile(c, R.drawable.co_ic_message, Tone.SLATE), email, "Email") {
            runCatching { startActivity(Intent(Intent.ACTION_SENDTO, android.net.Uri.fromParts("mailto", email, null))) }
                .onFailure { android.widget.Toast.makeText(c, "No email app is available. Address: $email", android.widget.Toast.LENGTH_LONG).show() }
        }
        K.row(contact, K.tile(c, R.drawable.co_ic_building, Tone.SLATE), "BISU Balilihan Campus", "Campus")
        K.row(K.group(root, 8), K.tile(c, R.drawable.co_ic_users, Tone.VIOLET), "Posts and members", "Open the full organization profile") {
            parentFragmentManager.beginTransaction().replace(R.id.fragmentContainer, OrganizationProfileFragment().apply {
                arguments = Bundle().apply { putString("organizationId", organizationId); putString("organizationName", name) }
            }).addToBackStack("student.organization.profile").commit()
        }

        // The main action, fixed at the bottom.
        val button = when (membership) {
            "approved" -> K.button(c, "Open organization chat", Style.PRIMARY, R.drawable.co_ic_message) { openOrganizationChat(c, organizationId, name, false) }
            "pending" -> K.button(c, "View my requests", Style.SECONDARY, R.drawable.co_ic_inbox) { (activity as? StudentDashboardActivity)?.navigateToApplicationsTab() }
            "revision" -> K.button(c, "Update application", Style.PRIMARY, R.drawable.co_ic_pen) { join() }
            "loading", "unavailable" -> null
            "rejected" -> K.button(c, "Apply again", Style.PRIMARY, R.drawable.co_ic_user_check) { join() }
            else -> K.button(c, "Apply to join", Style.PRIMARY, R.drawable.co_ic_user_check) { join() }
        }
        if (button != null && actionBar != null) {
            actionBar.addView(K.decisionBar(c, listOf(button)), LinearLayout.LayoutParams(-1, -2))
            actionBar.visibility = View.VISIBLE
        }
        dock(actionBar?.visibility == View.VISIBLE)
    }
    override fun onDestroyView() { stop(); dock(false); content = null; bar = null; super.onDestroyView() }
}
