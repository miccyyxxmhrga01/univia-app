package com.example.kayara

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.AccountAccess
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/**
 * Student Profile tab, built from the same AccountScreens layout as the President, Officer and Coordinator
 * Profiles (user request 2026-11-17). Identity card, My organizations, Workspace, Account & app, Sign out.
 */
class StudentProfileFragment : Fragment() {
    private val auth by lazy { SupabaseAuth.getInstance() }
    private val db by lazy { SupabaseDatabase.getInstance() }
    private val listeners = mutableListOf<ListenerRegistration>()
    private var content: LinearLayout? = null
    private var user: DocumentSnapshot? = null
    private var userFailed = false
    private var memberships: List<CoordinatorEntry>? = null
    private var organizations: Map<String, CoordinatorEntry>? = null
    private var organizationsFailed = false
    private var access: AccountAccess? = null
    private var generation = 0

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val page = StudentShowcaseUi.page(requireContext(), R.id.studentProfilePage)
        content = page.second; render(); return page.first
    }

    override fun onResume() { super.onResume(); load() }
    override fun onPause() { stop(); super.onPause() }
    override fun onDestroyView() { stop(); content = null; super.onDestroyView() }

    private fun stop() { generation++; listeners.forEach(ListenerRegistration::remove); listeners.clear() }

    private fun load() {
        stop(); val ticket = generation
        val uid = auth.currentUser?.uid ?: return
        fun current() = ticket == generation && view != null && auth.currentUser?.uid == uid
        fun entry(record: DocumentSnapshot) = CoordinatorEntry(record.id, record.data.orEmpty())
        userFailed = false; organizationsFailed = false
        listeners += db.collection("users").document(uid).addSnapshotListener { document, error ->
            if (!current()) return@addSnapshotListener
            if (error != null || document == null || !document.exists()) { if (user == null) { userFailed = true; render() }; return@addSnapshotListener }
            user = document; userFailed = false; render()
        }
        listeners += db.collection("memberships").whereEqualTo("studentId", uid).addSnapshotListener(useCache = true) { snapshot, error ->
            if (!current()) return@addSnapshotListener
            if (error != null || snapshot == null) { organizationsFailed = true; render(); return@addSnapshotListener }
            memberships = snapshot.documents.map(::entry); organizationsFailed = false; render()
        }
        listeners += db.collection("organizations").addSnapshotListener(useCache = true) { snapshot, error ->
            if (!current()) return@addSnapshotListener
            if (error != null || snapshot == null) { if (organizations == null) { organizationsFailed = true; render() }; return@addSnapshotListener }
            organizations = snapshot.documents.map(::entry).associateBy { it.id }; render()
        }
        listeners += db.watchAccountAccess { value, _ -> if (current() && value != null) { access = value; render() } }
    }

    private fun render() {
        val p = content ?: return
        val c = p.context
        p.removeAllViews()
        val u = user
        AccountScreens.header(p, if (u == null) null else ({ open(StudentProfilePage.EDIT) }), { activity?.onBackPressedDispatcher?.onBackPressed() })
        if (u == null) {
            if (userFailed) K.state(p, R.drawable.co_ic_wifi_off, "Your profile couldn't load", "Check your connection and try again.", "Try again" to ::load)
            else K.loading(p, "Loading your profile…", 3, PageSkeletons.Kind.PROFILE)
            return
        }
        fun value(key: String) = u.getString(key).orEmpty().trim()
        val name = value("fullName").ifBlank { getString(R.string.student_premium_student) }
        val email = value("email").ifBlank { auth.currentUser?.email.orEmpty() }
        val orgs = organizations; val records = memberships
        val approved = if (orgs == null || records == null) null
            else records.filter { it.status == "approved" && it.text("organizationId") in orgs }
        AccountScreens.identity(p, name, value("profileImageUrl"), value("studentId"), email,
            listOf(getString(R.string.student_premium_student) to K.Pill.VIOLET, value("course") to K.Pill.OUTLINE),
            listOf(AccountScreens.Fact(R.drawable.co_ic_calendar, K.Tone.VIOLET, "Year level", value("yearLevel").ifBlank { getString(R.string.student_premium_not_set) }),
                AccountScreens.Fact(R.drawable.co_ic_users, K.Tone.BLUE, "Organizations", when (val n = approved?.size) { null -> "…"; 0 -> "None yet"; 1 -> "1 joined"; else -> "$n joined" }))) {
            open(StudentProfilePage.PHOTO)
        }

        // My organizations: full-name rows, like the President's member lists.
        K.section(p, "My organizations", if ((approved?.size ?: 0) > 3) K.link(c, "See all") { open(StudentProfilePage.MEMBERSHIPS) } else null)
        val group = K.group(p, 20).apply { id = R.id.accountOrganizations }
        when {
            approved == null && organizationsFailed -> K.row(group, K.tile(c, R.drawable.co_ic_refresh, K.Tone.ROSE), "Your organizations couldn't load", "Tap to try again", click = ::load)
            approved == null -> K.row(group, null, "Loading your organizations…")
            approved.isEmpty() -> K.row(group, K.tile(c, R.drawable.co_ic_users, K.Tone.VIOLET), "No organizations yet", "Browse organizations and request to join") {
                (activity as? StudentDashboardActivity)?.navigateToOrgsTab()
            }
            else -> approved.take(3).forEach { member ->
                val org = orgs!![member.text("organizationId")]
                val position = member.text("position").takeIf { member.text("role") == "officer" }
                K.row(group, K.orgAvatar(c, org), org?.name ?: "Organization", position ?: getString(R.string.student_home_member)) {
                    (activity as? StudentDashboardActivity)?.openStudentOrganization(org?.id.orEmpty(), org?.name.orEmpty())
                }
            }
        }

        // Workspace: Switch workspace appears only when the account has another role.
        val officers = if (orgs != null && records != null) OfficerWorkspaceData.currentAssignments(records, orgs.values.toList()) else emptyList()
        val otherRoles = access?.let { it.coordinator || it.organizations.isNotEmpty() } == true || officers.isNotEmpty()
        AccountScreens.links(p, "Workspace", listOfNotNull(
            if (otherRoles) AccountScreens.switchLink(K.joinMeta("Student Home", getString(R.string.student_premium_student)).toString()) {
                activity?.let { AccountScreens.switchWorkspace(it, AccountScreens.Workspace.STUDENT) }
            } else null,
            AccountScreens.Link(R.drawable.co_ic_id_card, K.Tone.BLUE, "Student ID & details", "ID card, QR code and personal information", R.id.accountStudentId) { open(StudentProfilePage.DETAILS) },
            AccountScreens.Link(R.drawable.co_ic_heart, K.Tone.ORANGE, "Saved posts", "Posts you saved from the campus feed", R.id.accountSaved) {
                (activity as? StudentDashboardActivity)?.navigateToSavedPosts()
            }))

        AccountScreens.footer(p, { open(StudentProfilePage.SETTINGS) }, {
            AccountScreens.help(c, "Join organizations from Organizations, follow your membership requests in Requests, and chat with your organizations in Messages. Edit profile updates your name, course, year level, gender and contact number.",
                "Ask the assistant" to {
                    if (isAdded && !parentFragmentManager.isStateSaved && parentFragmentManager.findFragmentByTag(StudentAssistantSheet.TAG) == null)
                        StudentAssistantSheet().show(parentFragmentManager, StudentAssistantSheet.TAG)
                })
        }, { activity?.let { AccountScreens.confirmSignOut(it) } }, email)
    }

    private fun open(page: StudentProfilePage) {
        if (isAdded) startActivity(StudentProfilePageActivity.intent(requireContext(), page))
    }
}
