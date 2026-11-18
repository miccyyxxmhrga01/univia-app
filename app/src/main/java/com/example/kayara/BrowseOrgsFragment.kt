package com.example.kayara

import android.app.Dialog
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.FieldValue
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.ListenerRegistration
import org.json.JSONObject
import android.app.Activity
import android.content.Intent


class BrowseOrgsFragment : Fragment() {

    private lateinit var orgAdapter: BrowseOrgAdapter
    private var browseRoot: View? = null
    private var browseSkeleton: PageSkeletonView? = null
    private var organizationsLoading = true
    private var organizationsFailed = false
    private var joinOffered = false
    private var selectedOrganizationCategory = ""
    private fun Int.dp() = (this * resources.displayMetrics.density).toInt()

    private lateinit var chipAll: TextView
    private lateinit var chipJoined: TextView
    private lateinit var chipPending: TextView

    private lateinit var auth: SupabaseAuth
    private lateinit var db: SupabaseDatabase

    // Maximum number of organizations a student can join
    private val MAX_ORGANIZATIONS = MembershipEligibility.LIMIT

    // FIX: gikan sa Firestore (parehas sa Super Admin)
    private var baseOrganizations: List<OrganizationModel> = emptyList()

    // FIX: organizationId -> status ("approved" / "pending" / "rejected")
    private val membershipStatus = mutableMapOf<String, String>()

    private var organizationsListener: ListenerRegistration? = null
    private var membershipsListener: ListenerRegistration? = null

    // organizationId -> pila ka approved members (para sa FULL status)
    private val approvedCounts = mutableMapOf<String, Int>()
    private var approvedCountsListener: ListenerRegistration? = null

    // =========================================================
    // FILE PICKER (para sa documents nga gi-require sa organization)
    // =========================================================

    private var pendingPickCallback: ((Uri) -> Unit)? = null

    private val pickDocumentLauncher =
        registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->

            if (uri != null) {
                pendingPickCallback?.invoke(uri)
            }

            pendingPickCallback = null
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {

        val view = inflater.inflate(
            R.layout.fragment_browse_orgs,
            container,
            false
        )
        view.findViewById<View>(R.id.showcaseDirectoryBell).setOnClickListener { (activity as? StudentDashboardActivity)?.navigateToNotificationsTab() }


        // OPEN AI ORGANIZATION MATCHER

        view.findViewById<View>(
            R.id.btnSmartMatch
        ).setOnClickListener {

            val intent = Intent(
                requireContext(),
                SmartMatchActivity::class.java
            )

            smartMatchLauncher.launch(intent)
        }


        auth = SupabaseAuth.getInstance()
        db = SupabaseDatabase.getInstance()

        val rvBrowseOrgs =
            view.findViewById<RecyclerView>(R.id.rvBrowseOrgs)

        val etSearch =
            view.findViewById<EditText>(R.id.etSearchOrgStudent)

        chipAll = view.findViewById(R.id.chipAllStudentOrgs)
        chipJoined = view.findViewById(R.id.chipJoined)
        chipPending = view.findViewById(R.id.chipPendingOrgs)
        setActiveChip(chipAll)

        rvBrowseOrgs.layoutManager =
            LinearLayoutManager(requireContext())

        orgAdapter = BrowseOrgAdapter(
            fullList = emptyList(),
            onJoinClick = { org ->
                showJoinDialog(org)
            },
            onOrgClick = { org ->
                openOrganizationProfile(org)
            }
        )

        rvBrowseOrgs.adapter = orgAdapter
        browseRoot = view
        restyle(view)
        organizationsLoading = true
        organizationsFailed = false
        orgAdapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { renderBrowseState() }
        })
        view.findViewById<View>(R.id.studentExploreRetry).setOnClickListener {
            organizationsLoading = true
            organizationsFailed = false
            renderBrowseState()
            listenForOrganizations()
        }

        listenForOrganizations()
        listenForMemberships()
        listenForApprovedCounts()

        chipAll.setOnClickListener {
            setActiveChip(chipAll)
            orgAdapter.filter("all")
        }

        chipJoined.setOnClickListener {
            setActiveChip(chipJoined)
            orgAdapter.filter("joined")
        }

        chipPending.setOnClickListener {
            setActiveChip(chipPending)
            orgAdapter.filter("pending")
        }
        view.findViewById<View>(R.id.showcaseOrganizationFilter).setOnClickListener { anchor ->
            android.widget.PopupMenu(requireContext(), anchor).apply {
                listOf("All" to "all", "Joined" to "joined", "Pending" to "pending").forEachIndexed { index, (label, _) -> menu.add(0, index, index, label) }
                setOnMenuItemClickListener { orgAdapter.filter(listOf("all", "joined", "pending")[it.itemId]); renderBrowseState(); true }; show()
            }
        }

        etSearch.addTextChangedListener(
            object : TextWatcher {

                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) {
                }

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int
                ) {
                    orgAdapter.search(s.toString())
                }

                override fun afterTextChanged(
                    s: Editable?
                ) {
                }
            }
        )

        return view
    }


    // ==========================================
    // AI ORGANIZATION MATCHER
    // ==========================================

    private val smartMatchLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->

            if (
                result.resultCode == Activity.RESULT_OK &&
                isAdded
            ) {

                val selectedOrganizationId =
                    result.data?.getStringExtra(
                        SmartMatchActivity.RESULT_ORGANIZATION_ID
                    )

                val selectedOrganization =
                    baseOrganizations.firstOrNull {
                        it.organizationId == selectedOrganizationId
                    }

                if (selectedOrganization != null) {

                    openOrganizationProfile(
                        selectedOrganization
                    )

                } else {

                    Toast.makeText(
                        requireContext(),
                        "Organization not found. Please refresh.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }


    private fun openOrganizationProfile(org: OrganizationModel) {

        val fragment = StudentOrganizationDetailsFragment.newInstance(org.organizationId, org.orgName)

        parentFragmentManager.beginTransaction()
            .replace(R.id.fragmentContainer, fragment)
            .addToBackStack(null)
            .commit()
    }

    // =========================================================
    // FIX: LISTEN TO ORGANIZATIONS (same source as Super Admin)
    // =========================================================

    private fun listenForOrganizations() {

        organizationsListener?.remove()

        organizationsListener =
            db.collection("organizations")
                .addSnapshotListener { snapshot, error ->

                    if (!isAdded) {
                        return@addSnapshotListener
                    }

                    organizationsLoading = false
                    organizationsFailed = error != null || snapshot == null
                    if (organizationsFailed) {
                        renderBrowseState()
                        return@addSnapshotListener
                    }

                    val loaded =
                        mutableListOf<OrganizationModel>()

                    for (document in snapshot!!.documents) {

                        val orgName =
                            document.getString("orgName")
                                ?.trim()
                                ?: ""

                        if (orgName.isBlank()) {
                            continue
                        }

                        val shortCode =
                            document.getString("shortCode")
                                ?.trim()
                                ?: ""

                        val avatarUrl =
                            document.getString(
                                "avatarUrl"
                            )
                                ?.trim()
                                ?: ""

                        loaded.add(
                            OrganizationModel(

                                orgName =
                                    orgName,

                                shortCode =
                                    if (shortCode.isBlank()) {
                                        getShortCode(orgName)
                                    } else {
                                        shortCode
                                    },

                                memberCount =
                                    document.getLong("memberCount")
                                        ?.toInt()
                                        ?: 0,

                                adviserName =
                                    document.getString("adviserName")
                                        ?.takeIf { it.isNotBlank() }
                                        ?: "Organization Adviser",

                                category =
                                    "available",
                                organizationCategory = document.getString("organizationCategory").orEmpty().ifBlank { document.getString("category").orEmpty() },
                                description = document.getString("description").orEmpty().ifBlank { document.getString("organizationDescription").orEmpty() },

                                colorStart =
                                    document.getString("colorStart")
                                        ?: "#7C3AED",

                                colorEnd =
                                    document.getString("colorEnd")
                                        ?: "#7C3AED",

                                recruitmentInfo =
                                    document.getString("recruitmentInfo")
                                        ?: "",

                                // OPEN / CLOSED + member limit (gi-set sa admin)
                                recruitmentOpen =
                                    document.getBoolean("recruitmentOpen")
                                        ?: true,

                                recruitmentLimit =
                                    (
                                            document.getLong(
                                                "recruitmentLimit"
                                            )
                                                ?: 0L
                                            ).toInt(),

                                organizationId =
                                    document.id,

                                avatarUrl =
                                    avatarUrl


                            )
                        )
                    }

                    baseOrganizations =
                        loaded.sortedBy {
                            it.orgName.lowercase()
                        }

                    refreshOrganizationList()
                }
    }

    // =========================================================
    // FIX: LISTEN TO STUDENT MEMBERSHIPS
    // =========================================================

    private fun listenForMemberships() {

        val currentUser = auth.currentUser ?: return

        membershipsListener?.remove()

        membershipsListener =
            db.collection("memberships")
                .whereEqualTo("studentId", currentUser.uid)
                .addSnapshotListener { snapshot, error ->

                    if (!isAdded) {
                        return@addSnapshotListener
                    }

                    if (error != null) {

                        Toast.makeText(
                            requireContext(),
                            "Unable to load memberships.",
                            Toast.LENGTH_SHORT
                        ).show()

                        return@addSnapshotListener
                    }

                    membershipStatus.clear()

                    snapshot?.documents?.forEach { document ->

                        val orgId =
                            document.getString("organizationId")

                        val status =
                            document.getString("status")

                        if (
                            !orgId.isNullOrEmpty() &&
                            !status.isNullOrEmpty()
                        ) {
                            membershipStatus[orgId] = status
                        }
                    }

                    refreshOrganizationList()
                }
    }

    // =========================================================
    // APPROVED MEMBERS PER ORGANIZATION (para sa FULL status)
    // =========================================================

    private fun listenForApprovedCounts() {

        approvedCountsListener?.remove()

        approvedCountsListener =
            db.collection("memberships")
                .whereEqualTo("status", "approved")
                .addSnapshotListener { snapshot, error ->

                    if (!isAdded || error != null || snapshot == null) {
                        return@addSnapshotListener
                    }

                    approvedCounts.clear()

                    snapshot.documents.forEach { document ->

                        val orgId =
                            document.getString("organizationId")

                        if (!orgId.isNullOrBlank()) {
                            approvedCounts[orgId] =
                                (approvedCounts[orgId] ?: 0) + 1
                        }
                    }

                    refreshOrganizationList()
                }
    }

    // =========================================================
    // FIX: COMBINE ORGANIZATIONS + MEMBERSHIP STATUS
    // =========================================================

    private fun refreshOrganizationList() {

        if (!isAdded) {
            return
        }

        val updatedOrganizations =
            baseOrganizations.map { stored ->

                // The stored memberCount field can lag behind approvals; never show fewer members
                // than the live approved memberships already loaded for the Full check.
                val org = stored.copy(memberCount = maxOf(stored.memberCount, approvedCounts[stored.organizationId] ?: 0))

                when (membershipStatus[org.organizationId]) {

                    "approved" ->
                        org.copy(category = "joined")

                    "pending" ->
                        org.copy(category = "pending")

                    else -> {

                        val approved =
                            approvedCounts[org.organizationId] ?: 0

                        val status =
                            when {
                                !org.recruitmentOpen ->
                                    "closed"

                                org.recruitmentLimit > 0 &&
                                        approved >= org.recruitmentLimit ->
                                    "full"

                                else ->
                                    "open"
                            }

                        org.copy(
                            category = "available",
                            recruitmentStatus = status
                        )
                    }
                }
            }

        orgAdapter.updateList(updatedOrganizations)
        drawStatusChips()
        val pendingJoin = arguments?.getString("joinOrganizationId")
        if (!joinOffered && !pendingJoin.isNullOrBlank()) updatedOrganizations.firstOrNull { it.organizationId == pendingJoin }?.let { org ->
            joinOffered = true; arguments?.remove("joinOrganizationId"); browseRoot?.post { if (isAdded && view != null) showJoinDialog(org) }
        }
        updateChipCounts(updatedOrganizations)
    }

    // =========================================================
    // UPDATE CHIP COUNTS
    // =========================================================

    private fun updateChipCounts(
        list: List<OrganizationModel>
    ) {

        val joinedCount =
            list.count { it.category == "joined" }

        val pendingCount =
            list.count { it.category == "pending" }

        chipAll.text = "All (${list.size})"
        chipJoined.text = "Joined ($joinedCount)"
        chipPending.text = "Pending ($pendingCount)"
    }

    /** Approved redesign: counted chips (All, Open to join, My organizations, Applied) and "N organizations · A to Z". */
    private var statusFilter = 0
    private fun drawStatusChips() {
        val root = browseRoot ?: return
        val host = root.findViewById<android.widget.LinearLayout>(R.id.showcaseOrganizationCategories) ?: return
        val scroll = host.parent as? View
        val column = scroll?.parent as? android.widget.LinearLayout ?: return
        // Replace the category strip with the redesign's chip row (same position in the page).
        val slot = column.findViewWithTag<android.widget.LinearLayout>("org-status-chips") ?: android.widget.LinearLayout(requireContext()).apply {
            tag = "org-status-chips"; orientation = android.widget.LinearLayout.VERTICAL
            column.addView(this, column.indexOfChild(scroll) + 1, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10.dp() })
        }
        scroll.visibility = View.GONE
        slot.removeAllViews()
        val ready = !organizationsLoading && !organizationsFailed
        val counts = orgAdapter.counts()
        CoordinatorKit.chips(slot, listOf("All", "Open to join", "My organizations", StudentStatusLabels.UNDER_REVIEW).mapIndexed { i, l -> l to if (ready) counts[i] else null }, statusFilter) { i ->
            statusFilter = i; orgAdapter.filter(listOf("all", "open", "joined", "pending")[i]); drawStatusChips(); renderBrowseState()
        }
        val shown = orgAdapter.itemCount
        root.findViewById<TextView>(R.id.showcaseOrganizationCount)?.apply {
            text = if (ready) "$shown ${if (shown == 1) "organization" else "organizations"} · A to Z" else ""
            setTextColor(requireContext().getColor(R.color.co_ink_secondary)); textSize = 12f
            typeface = androidx.core.content.res.ResourcesCompat.getFont(requireContext(), R.font.poppins_regular)
        }
    }
    private fun restyle(view: View) {
        val c = requireContext()
        view.findViewById<View>(R.id.showcaseDirectoryBell).background = CoordinatorKit.surface(c, CoordinatorSurface.RAISED, 24f)
        view.findViewById<EditText>(R.id.etSearchOrgStudent).apply {
            background = CoordinatorKit.surface(c, CoordinatorSurface.RECESSED, 24f); hint = "Search name, code or interest"
            setPadding(16.dp(), 12.dp(), 16.dp(), 12.dp()); setTextColor(c.getColor(R.color.co_ink)); setHintTextColor(0xFF6B5B7D.toInt())
        }
        // Counted chips replace the filter menu (approved redesign).
        view.findViewById<View>(R.id.showcaseOrganizationFilter).visibility = View.GONE
        view.findViewById<TextView>(R.id.btnSmartMatch).apply {
            setTextColor(c.getColor(R.color.co_violet)); typeface = androidx.core.content.res.ResourcesCompat.getFont(c, R.font.poppins_semibold); textSize = 12f
        }
        // Students request new organizations here too; the list ends with the same entry as Requests.
        val list = view.findViewById<View>(R.id.rvBrowseOrgs)
        (list.parent as? android.widget.LinearLayout)?.let { column ->
            val holder = CoordinatorKit.column(c)
            column.addView(holder, column.indexOfChild(list) + 1, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = 4.dp() })
            CoordinatorKit.row(CoordinatorKit.group(holder, 0), CoordinatorKit.tile(c, R.drawable.co_ic_plus, CoordinatorKit.Tone.BLUE), getString(R.string.organization_request_start),
                getString(R.string.organization_request_row_body)) { startActivity(Intent(c, OrganizationApplicationActivity::class.java)) }
        }
    }

    private fun renderBrowseState() {
        val root = browseRoot ?: return
        drawStatusChips()
        val firstLoad = organizationsLoading && orgAdapter.itemCount == 0
        // First load: organization-row outlines under the search and chips (PageSkeletons LIST), not a text line.
        val state = root.findViewById<TextView>(R.id.studentExploreState)
        val skeleton = browseSkeleton ?: PageSkeletonView(root.context).shape(PageSkeletons.Kind.LIST, 4)
            .describe(getString(R.string.student_premium_explore_loading)).also { created ->
                browseSkeleton = created
                (state.parent as? android.view.ViewGroup)?.let { it.addView(created, it.indexOfChild(state) + 1, state.layoutParams.let { lp ->
                    android.view.ViewGroup.MarginLayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = (lp as? android.view.ViewGroup.MarginLayoutParams)?.topMargin ?: 0 } }) }
            }
        skeleton.loading(firstLoad)
        state.apply {
            visibility = if (!firstLoad && (organizationsLoading || organizationsFailed || orgAdapter.itemCount == 0)) View.VISIBLE else View.GONE
            setText(when {
                organizationsLoading -> R.string.student_premium_explore_loading
                organizationsFailed -> R.string.student_premium_explore_error
                else -> R.string.student_premium_explore_empty
            })
        }
        root.findViewById<View>(R.id.studentExploreRetry).visibility = if (organizationsFailed) View.VISIBLE else View.GONE
    }

    // =========================================================
    // CHIP DESIGN
    // =========================================================

    private fun setActiveChip(
        activeChip: TextView
    ) {

        val allChips =
            listOf(chipAll, chipJoined, chipPending)

        allChips.forEach { chip ->
            val selected = chip == activeChip
            chip.isSelected = selected
            StudentPremiumUi.surface(chip, if (selected) StudentGlassDrawable.SELECTED else StudentGlassDrawable.CONTROL, 16f)
            chip.setTextColor(requireContext().getColor(if (selected) R.color.student_accent else R.color.student_secondary))
            chip.typeface = androidx.core.content.res.ResourcesCompat.getFont(requireContext(),
                if (selected) R.font.poppins_semibold else R.font.poppins_regular)
        }
    }

    // =========================================================
    // JOIN DIALOG
    // Ipakita ang recruitment info/files sa org ug ipa-upload
    // ang documents nga gi-require (tan-awa ang JoinOrgDialog).
    // =========================================================

    private var checkingApplicationForm = false

    /**
     * Organizations with an active published membership form use the full-screen form;
     * others keep the existing join dialog. The server enforces the same choice.
     */
    private fun showJoinDialog(
        org: OrganizationModel
    ) {
        if (checkingApplicationForm) return
        val uid = auth.currentUser?.uid ?: return
        checkingApplicationForm = true
        // Feedback for slow checks only; quick replies never flash a message.
        val progress = com.google.android.material.snackbar.Snackbar.make(requireView(), R.string.join_checking,
            com.google.android.material.snackbar.Snackbar.LENGTH_INDEFINITE)
        requireActivity().findViewById<View>(R.id.customBottomNav)?.takeIf { it.isShown }?.let { progress.anchorView = it }
        val showProgress = Runnable { if (checkingApplicationForm && isAdded) progress.show() }
        requireView().postDelayed(showProgress, 300)
        fun finished() {
            checkingApplicationForm = false
            view?.removeCallbacks(showProgress)
            progress.dismiss()
        }
        // Eligibility comes from the server's current records, not the cached list, and is
        // checked before any form opens so a student never fills in an application they can't send.
        db.collection("memberships").whereEqualTo("studentId", uid).get()
            .addOnSuccessListener { snapshot ->
                if (!isAdded) { finished(); return@addOnSuccessListener }
                val statuses = snapshot.documents.associate { it.getString("organizationId").orEmpty() to it.getString("status").orEmpty() }
                when (MembershipEligibility.decide(statuses, org.organizationId)) {
                    MembershipEligibility.Decision.ALREADY_MEMBER -> { finished(); explainJoinBlocked(getString(R.string.join_already_member, org.orgName), viewRequests = false) }
                    MembershipEligibility.Decision.ALREADY_PENDING -> { finished(); explainJoinBlocked(getString(R.string.join_already_pending, org.orgName), viewRequests = true) }
                    MembershipEligibility.Decision.LIMIT_REACHED -> { finished(); explainJoinBlocked(getString(R.string.join_limit_message, MembershipEligibility.LIMIT), viewRequests = true, title = getString(R.string.join_limit_title)) }
                    MembershipEligibility.Decision.ALLOWED -> openApplication(org) { finished() }
                }
            }
            .addOnFailureListener {
                finished()
                if (!isAdded) return@addOnFailureListener
                android.app.AlertDialog.Builder(requireContext()).setMessage(R.string.join_check_failed)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.join_try_again) { _, _ -> showJoinDialog(org) }.show()
            }
    }

    private fun openApplication(org: OrganizationModel, done: () -> Unit) {
        db.forms(JSONObject().put("command", "membership_form").put("organizationId", org.organizationId))
            .addOnSuccessListener { reply ->
                done()
                if (!isAdded) return@addOnSuccessListener
                if (reply.isNull("form")) showLegacyJoinDialog(org)
                else startActivity(FormSubmissionActivity.membership(requireContext(), org.organizationId, org.orgName))
            }
            .addOnFailureListener {
                done()
                if (!isAdded) return@addOnFailureListener
                android.app.AlertDialog.Builder(requireContext()).setMessage("The application form couldn't load. Check your connection and try again.")
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.join_try_again) { _, _ -> showJoinDialog(org) }.show()
            }
    }

    /** Confirms a sent request above the dock and offers to open it. */
    private fun confirmSent(org: OrganizationModel) {
        val root = view ?: return
        com.google.android.material.snackbar.Snackbar.make(root, getString(R.string.join_sent, org.orgName),
            com.google.android.material.snackbar.Snackbar.LENGTH_LONG).apply {
            requireActivity().findViewById<View>(R.id.customBottomNav)?.takeIf { it.isShown }?.let { anchorView = it }
            setAction(R.string.join_view_requests) { (activity as? StudentDashboardActivity)?.navigateToApplicationsTab() }
        }.show()
    }

    /** Explains why applying isn't possible right now, with a route to the student's requests. */
    private fun explainJoinBlocked(message: String, viewRequests: Boolean, title: String? = null) {
        if (!isAdded) return
        android.app.AlertDialog.Builder(requireContext()).apply {
            if (title != null) setTitle(title)
            setMessage(message)
            if (viewRequests) {
                setNegativeButton(R.string.ui_close, null)
                setPositiveButton(R.string.join_view_requests) { _, _ -> (activity as? StudentDashboardActivity)?.navigateToApplicationsTab() }
            } else setPositiveButton(android.R.string.ok, null)
        }.show()
    }

    private fun showLegacyJoinDialog(
        org: OrganizationModel
    ) {

        JoinOrgDialog(
            fragment = this,
            org = org,

            requestFile = { onPicked ->

                pendingPickCallback = onPicked

                pickDocumentLauncher.launch(DOCUMENT_MIME_TYPES)
            },

            onSubmit = { message, documents, dialog, button, showError ->

                submitJoinRequest(
                    org = org,
                    message = message,
                    dialog = dialog,
                    button = button,
                    documents = documents,
                    showError = showError
                )
            }
        ).show()
    }

    // =========================================================
    // SAVE JOIN REQUEST TO FIRESTORE
    // =========================================================

    private fun submitJoinRequest(
        org: OrganizationModel,
        message: String,
        dialog: Dialog,
        button: TextView,
        documents: List<Map<String, Any>> = emptyList(),
        showError: (String) -> Unit = {}
    ) {

        val currentUser = auth.currentUser

        if (currentUser == null) {

            showError("Your session ended. Sign in again to send this request.")

            return
        }

        if (org.organizationId.isBlank()) {

            showError("This organization couldn't be found. Refresh the list and try again.")

            return
        }

        val uid = currentUser.uid

        // FIX: tinuod nga organization ID (document.id)
        val realOrgId = org.organizationId

        button.isEnabled = false
        button.alpha = 0.6f

        db.collection("memberships")
            .whereEqualTo("studentId", uid)
            .get()
            .addOnSuccessListener { snapshot ->

                // approved AND pending ang giihap (excluding this organization's own record)
                val activeCount =
                    MembershipEligibility.activeCount(
                        snapshot.documents.associate {
                            it.getString("organizationId").orEmpty() to it.getString("status").orEmpty()
                        },
                        realOrgId
                    )

                if (activeCount >= MAX_ORGANIZATIONS) {

                    button.isEnabled = true
                    button.alpha = 1f

                    // Keep the sheet open: the student's message and files stay intact.
                    showError(getString(R.string.join_limit_inline, activeCount, MAX_ORGANIZATIONS))

                    return@addOnSuccessListener
                }

                val membershipId = "${uid}_$realOrgId"

                db.collection("memberships")
                    .document(membershipId)
                    .get()
                    .addOnSuccessListener { existingDocument ->

                        if (existingDocument.exists()) {

                            val existingStatus =
                                existingDocument.getString("status")

                            if (existingStatus == "approved") {

                                button.isEnabled = true
                                button.alpha = 1f

                                dialog.dismiss()

                                explainJoinBlocked(getString(R.string.join_already_member, org.orgName), viewRequests = false)

                                return@addOnSuccessListener
                            }

                            if (existingStatus == "pending") {

                                button.isEnabled = true
                                button.alpha = 1f

                                dialog.dismiss()

                                explainJoinBlocked(getString(R.string.join_already_pending, org.orgName), viewRequests = true)

                                return@addOnSuccessListener
                            }
                            // "rejected" = allowed to apply again
                        }

                        db.collection("users")
                            .document(uid)
                            .get()
                            .addOnSuccessListener { userDocument ->

                                val fullName =
                                    userDocument.getString("fullName")
                                        ?: currentUser.displayName
                                        ?: "A student"

                                val membershipData =
                                    hashMapOf<String, Any>(
                                        "studentId" to uid,
                                        "fullName" to fullName,
                                        "organizationId" to realOrgId,
                                        "organizationName" to org.orgName,
                                        "shortCode" to org.shortCode,
                                        "adviserName" to org.adviserName,
                                        "status" to "pending",
                                        "applicationNote" to message,
                                        "submittedDocuments" to documents,
                                        "dateApplied" to FieldValue.serverTimestamp()
                                    )

                                db.collection("memberships")
                                    .document(membershipId)
                                    .set(membershipData)
                                    .addOnSuccessListener {

                                        createAdminNotification(
                                            organizationId = realOrgId,

                                            studentName = fullName,

                                            organizationName = org.orgName,

                                            membershipId = membershipId,

                                            studentId = uid
                                        )

                                        dialog.dismiss()

                                        confirmSent(org)
                                        // wala na kinahanglan i-reload:
                                        // real-time na ang membership listener
                                    }
                                    .addOnFailureListener {

                                        button.isEnabled = true
                                        button.alpha = 1f

                                        showError(getString(R.string.join_send_failed))
                                    }
                            }
                            .addOnFailureListener {

                                button.isEnabled = true
                                button.alpha = 1f

                                showError(getString(R.string.join_send_failed))
                            }
                    }
                    .addOnFailureListener {

                        button.isEnabled = true
                        button.alpha = 1f

                        showError(getString(R.string.join_check_failed))
                    }
            }
            .addOnFailureListener {

                button.isEnabled = true
                button.alpha = 1f

                showError(getString(R.string.join_check_failed))
            }
    }

    // =========================================================
    // CREATE ADMIN NOTIFICATION
    // =========================================================


    private fun createAdminNotification(
        organizationId: String,
        studentName: String,
        organizationName: String,
        membershipId: String = "",
        studentId: String = ""
    ) {

        if (organizationId.isBlank()) {
            return
        }

        AdminNotificationHelper.create(
            organizationId = organizationId,

            organizationName = organizationName,

            title = "New Membership Application",

            message = "$studentName applied to join $organizationName.",

            type = "membership_application",

            referenceId = membershipId,

            studentId = studentId
        )
    }

    // =========================================================
    // SHORT CODE (parehas sa Super Admin)
    // =========================================================

    private fun getShortCode(
        organizationName: String
    ): String {

        val words =
            organizationName
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }

        if (words.isEmpty()) {
            return "ORG"
        }

        if (words.size == 1) {
            return words[0].take(3).uppercase()
        }

        return words
            .take(3)
            .map { it.first() }
            .joinToString("")
            .uppercase()
    }

    // =========================================================
    // CLEANUP
    // =========================================================

    override fun onDestroyView() {

        browseRoot = null; browseSkeleton = null

        organizationsListener?.remove()
        organizationsListener = null

        membershipsListener?.remove()
        membershipsListener = null

        approvedCountsListener?.remove()
        approvedCountsListener = null

        super.onDestroyView()
    }
}
