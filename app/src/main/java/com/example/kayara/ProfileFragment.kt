package com.example.kayara

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/**
 * Read-only member profile that staff open from member lists (President's Members, Coordinator). Same
 * identity card as every role's own Profile (AccountScreens), without the camera badge or Edit button.
 * A student's own Profile tab is StudentProfileFragment.
 */
class ProfileFragment : Fragment() {
    private val db by lazy { SupabaseDatabase.getInstance() }
    private val listeners = mutableListOf<ListenerRegistration>()
    private var content: LinearLayout? = null
    private var user: DocumentSnapshot? = null
    private var userFailed = false
    private var memberships: List<CoordinatorEntry>? = null
    private var organizations: Map<String, CoordinatorEntry>? = null
    private var organizationsFailed = false
    private var generation = 0
    private val uid get() = arguments?.getString(ARG_PROFILE_USER_ID)?.trim().orEmpty()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val page = StudentShowcaseUi.page(requireContext(), R.id.memberProfilePage)
        content = page.second; render(); return page.first
    }

    override fun onResume() { super.onResume(); load() }
    override fun onPause() { stop(); super.onPause() }
    override fun onDestroyView() { stop(); content = null; super.onDestroyView() }

    private fun stop() { generation++; listeners.forEach(ListenerRegistration::remove); listeners.clear() }

    private fun load() {
        stop(); val ticket = generation
        val id = uid
        if (id.isBlank()) { userFailed = true; render(); return }
        fun current() = ticket == generation && view != null
        fun entry(record: DocumentSnapshot) = CoordinatorEntry(record.id, record.data.orEmpty())
        userFailed = false; organizationsFailed = false
        listeners += db.collection("users").document(id).addSnapshotListener { document, error ->
            if (!current()) return@addSnapshotListener
            if (error != null || document == null || !document.exists()) { if (user == null) { userFailed = true; render() }; return@addSnapshotListener }
            user = document; userFailed = false; render()
        }
        listeners += db.collection("memberships").whereEqualTo("studentId", id).addSnapshotListener(useCache = true) { snapshot, error ->
            if (!current()) return@addSnapshotListener
            if (error != null || snapshot == null) { organizationsFailed = true; render(); return@addSnapshotListener }
            memberships = snapshot.documents.map(::entry); organizationsFailed = false; render()
        }
        listeners += db.collection("organizations").addSnapshotListener(useCache = true) { snapshot, error ->
            if (!current()) return@addSnapshotListener
            if (error != null || snapshot == null) { if (organizations == null) { organizationsFailed = true; render() }; return@addSnapshotListener }
            organizations = snapshot.documents.map(::entry).associateBy { it.id }; render()
        }
    }

    private fun render() {
        val p = content ?: return
        val c = p.context
        p.removeAllViews()
        K.header(p, "Member profile", back = { activity?.onBackPressedDispatcher?.onBackPressed() })
        val u = user
        if (u == null) {
            if (userFailed) K.state(p, R.drawable.co_ic_wifi_off, "This profile couldn't load", "Check your connection and try again.", "Try again" to ::load)
            else K.loading(p, "Loading profile…", 3, PageSkeletons.Kind.PROFILE)
            return
        }
        fun value(key: String) = u.getString(key).orEmpty().trim()
        fun shown(key: String) = value(key).ifBlank { getString(R.string.student_premium_not_set) }
        val orgs = organizations; val records = memberships
        val approved = if (orgs == null || records == null) null
            else records.filter { it.status == "approved" && it.text("organizationId") in orgs }
        AccountScreens.identity(p, value("fullName").ifBlank { "Student" }, value("profileImageUrl"), value("studentId"), value("email"),
            listOf(getString(R.string.student_premium_student) to K.Pill.VIOLET, value("course") to K.Pill.OUTLINE),
            listOf(AccountScreens.Fact(R.drawable.co_ic_calendar, K.Tone.VIOLET, "Year level", shown("yearLevel")),
                AccountScreens.Fact(R.drawable.co_ic_users, K.Tone.BLUE, "Organizations", when (val n = approved?.size) { null -> "…"; 0 -> "None yet"; 1 -> "1 joined"; else -> "$n joined" })),
            photo = null)

        // Name, ID, email, course and year level are on the card above; only the remaining details are listed here.
        K.section(p, "Details")
        K.kv(p, listOf(getString(R.string.student_premium_contact) to shown("contactNumber"), getString(R.string.profile_gender) to shown("gender")), 20)

        K.section(p, "Organizations")
        val group = K.group(p, 20)
        when {
            approved == null && organizationsFailed -> K.row(group, K.tile(c, R.drawable.co_ic_refresh, K.Tone.ROSE), "Organizations couldn't load", "Tap to try again", click = ::load)
            approved == null -> K.row(group, null, "Loading organizations…")
            approved.isEmpty() -> K.row(group, K.tile(c, R.drawable.co_ic_users, K.Tone.SLATE), "Not a member of any organization yet")
            else -> approved.forEach { member ->
                val org = orgs!![member.text("organizationId")]
                val position = member.text("position").takeIf { member.text("role") == "officer" && it.isNotBlank() }
                K.row(group, K.orgAvatar(c, org), org?.name ?: "Organization", position ?: getString(R.string.student_home_member))
            }
        }
    }

    companion object {
        private const val ARG_PROFILE_USER_ID = "profileUserId"
        private const val ARG_VIEW_ONLY = "viewOnly"

        /** [viewOnly] is kept for callers; this screen is always read-only. */
        fun newInstance(studentUid: String, viewOnly: Boolean = true) = ProfileFragment().apply {
            arguments = Bundle().apply { putString(ARG_PROFILE_USER_ID, studentUid); putBoolean(ARG_VIEW_ONLY, viewOnly) }
        }
    }
}
