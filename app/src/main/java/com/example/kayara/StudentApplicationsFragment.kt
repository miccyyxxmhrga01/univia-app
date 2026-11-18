package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import com.example.kayara.CoordinatorKit.Pill
import com.example.kayara.CoordinatorKit.Tone
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/** Student Requests tab (approved redesign): membership applications and new-organization requests. */
class StudentApplicationsFragment : Fragment() {
    private val db = SupabaseDatabase.getInstance()
    private val auth = SupabaseAuth.getInstance()
    private val listeners = mutableListOf<ListenerRegistration>()
    private var records = emptyList<StudentApplicationRecord>()
    /** Organization requests: id → (rejection reason, description), for the status sheet and resubmission. */
    private var details = emptyMap<String, Pair<String, String>>()
    private var filter = StudentRequestFilter.ALL
    private var content: LinearLayout? = null
    private var loading = true
    private var failed = false
    private var generation = 0

    override fun onCreateView(inflater: android.view.LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        filter = StudentRequestFilter.entries.firstOrNull { it.name == savedInstanceState?.getString("filter") } ?: filter
        val page = StudentShowcaseUi.page(requireContext(), R.id.studentApplicationsPage)
        content = page.second; render(); return page.first
    }
    override fun onResume() { super.onResume(); load() }
    override fun onPause() { stop(); super.onPause() }
    private fun stop() { generation++; listeners.forEach { it.remove() }; listeners.clear() }
    private fun load() {
        stop(); val ticket = generation
        val uid = auth.currentUser?.uid ?: return
        loading = true; failed = false; records = emptyList(); render()
        var memberships: List<DocumentSnapshot>? = null
        var requests: List<DocumentSnapshot>? = null
        fun update() {
            if (view == null || ticket != generation || auth.currentUser?.uid != uid) return
            val a = memberships ?: return; val b = requests ?: return
            records = a.map { record(it, false) } + b.map { record(it, true) }
            details = b.associate { it.id to (it.getString("rejectionReason").orEmpty() to it.getString("organizationDescription").orEmpty()) }
            loading = false; failed = false; render()
        }
        fun readError() { if (ticket == generation && view != null) { loading = false; failed = true; records = emptyList(); render() } }
        listeners += db.collection("memberships").whereEqualTo("studentId", uid).addSnapshotListener(useCache = true) { data, error ->
            if (ticket != generation || auth.currentUser?.uid != uid) return@addSnapshotListener
            if (error != null || data == null) { memberships = null; readError(); return@addSnapshotListener }
            memberships = data.documents; update()
        }
        listeners += db.collection("adminApplications").whereEqualTo("uid", uid).addSnapshotListener(useCache = true) { data, error ->
            if (ticket != generation || auth.currentUser?.uid != uid) return@addSnapshotListener
            if (error != null || data == null) { requests = null; readError(); return@addSnapshotListener }
            requests = data.documents; update()
        }
    }
    private fun record(document: DocumentSnapshot, organization: Boolean) = StudentApplicationRecord(document.id,
        document.getString("organizationId").orEmpty(), document.getString("organizationName").orEmpty().ifBlank { document.getString("orgName").orEmpty() },
        document.getString("status").orEmpty(),
        (document.getTimestamp("createdAt") ?: document.getTimestamp("dateApplied") ?: document.getTimestamp("appliedAt") ?: document.getTimestamp("approvedAt"))?.toDate()?.time ?: 0L, organization,document.getString("approvalStage").orEmpty())

    private fun tone(record: StudentApplicationRecord) = when (record.filter) {
        StudentRequestFilter.APPROVED -> Pill.OK; StudentRequestFilter.DENIED -> Pill.BAD; else -> Pill.WARN
    }
    private fun render() {
        val root = content ?: return; root.removeAllViews()
        val c = root.context
        // A top-level tab: no back arrow; the title matches the dock label.
        K.header(root, getString(R.string.nav_requests), getString(R.string.student_requests_intro))
        // Students now request organizations here; the Coordinator approves them and the requester becomes President.
        K.row(K.group(root, 16), K.tile(c, R.drawable.co_ic_plus, Tone.BLUE), getString(R.string.organization_request_start), getString(R.string.organization_request_row_body)) {
            startActivity(Intent(requireContext(), OrganizationApplicationActivity::class.java))
        }
        val counts = if (loading || failed) emptyList() else StudentRequestFilter.entries.map { StudentApplicationRecord.visible(records, it).size }
        K.chips(root, StudentRequestFilter.entries.mapIndexed { i, f -> f.label to counts.getOrNull(i) }, filter.ordinal) { filter = StudentRequestFilter.entries[it]; render() }
        when {
            loading -> K.loading(root, "Loading your requests…", 3)
            failed -> K.state(root, R.drawable.co_ic_wifi_off, "Your requests couldn't load", "Check your connection, then try again.", "Try again" to ::load)
            else -> {
                val shown = StudentApplicationRecord.visible(records, filter)
                if (shown.isEmpty()) {
                    if (filter == StudentRequestFilter.ALL) K.state(root, R.drawable.co_ic_inbox, "No requests yet", "Apply to an organization from Orgs, or request a new one above.",
                        "Explore organizations" to { (activity as? StudentDashboardActivity)?.navigateToOrgsTab(); Unit })
                    else K.state(root, R.drawable.co_ic_inbox, "Nothing in this view", "Try another filter.", "Show all" to { filter = StudentRequestFilter.ALL; render() })
                    return
                }
                K.add(root, K.secondary(c, "${shown.size} ${if (shown.size == 1) "request" else "requests"} · newest first", 12f), 8)
                val g = K.group(root, 12)
                shown.forEach { record ->
                    val date = if (record.createdAt > 0) DateUtils.formatDateTime(c, record.createdAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH) else ""
                    val lead = if (record.organizationRequest) K.tile(c, R.drawable.co_ic_flag, Tone.ORANGE)
                        else K.orgAvatar(c, CoordinatorEntry(record.organizationId, mapOf("orgName" to record.organizationName)))
                    val title = record.organizationName.ifBlank { if (record.organizationRequest) "New organization" else "Organization" }
                    // Non-breaking spaces keep "Sent Nov 9" on one line beside the status pill (it used to split as "Sent / Nov 9").
                    K.row(g, lead, title, K.joinMeta(if (record.organizationRequest) "New organization" else "Membership", if (date.isBlank()) "" else "Sent " + date.replace(' ', ' ')),
                        K.pill(c, record.statusLabel, tone(record)), below = K.large(c)) { open(record) }
                }
            }
        }
    }
    private fun open(record: StudentApplicationRecord) {
        if (!record.organizationRequest) { (activity as? StudentDashboardActivity)?.openStudentOrganization(record.organizationId, record.organizationName); return }
        val c = requireContext()
        val (reason, description) = details[record.id] ?: ("" to "")
        val name = record.organizationName.ifBlank { "New organization" }
        when (record.filter) {
            StudentRequestFilter.DENIED -> K.infoSheet(c, name, "Not approved by the Coordinator." + (if (reason.isBlank()) "" else "\n\nReason: $reason") +
                "\n\nYou can edit the request, attach the documents again and send it back.", "Edit and resubmit" to {
                startActivity(OrganizationApplicationActivity.resubmit(c, record.id, record.organizationName, description))
            })
            StudentRequestFilter.APPROVED -> K.infoSheet(c, name, "Approved. The organization was created and you are its President. Open the President workspace from your Profile.",
                if (record.organizationId.isBlank()) null else "Open President workspace" to {
                    startActivity(Intent(c, AdminDashboardActivity::class.java).putExtra("organizationId", record.organizationId))
                })
            else -> K.infoSheet(c, name, "${record.statusLabel}. The Coordinator reviews your name, description and five documents. " +
                "If approved, the organization is created and you become its President; the President workspace then opens from your Profile.")
        }
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("filter", filter.name); super.onSaveInstanceState(outState) }
    override fun onDestroyView() { stop(); content = null; super.onDestroyView() }
}
