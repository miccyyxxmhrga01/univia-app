package com.example.kayara

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import com.example.kayara.CoordinatorKit as K
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.FieldValue
import com.example.kayara.data.SupabaseDatabase

class MembersFragment : Fragment() {

    private lateinit var summaryHost: LinearLayout
    private lateinit var chipsHost: LinearLayout
    private lateinit var listHost: LinearLayout
    private lateinit var searchEdit: EditText
    private var membersLoaded = false
    private var loadError: String? = null
    private var searchQuery = ""

    private val db =
        SupabaseDatabase.getInstance()

    private val auth =
        SupabaseAuth.getInstance()

    private val members =
        mutableListOf<MemberModel>()

    private var currentFilter =
        "all"

    private val officerPositions =
        listOf(
            "President",
            "Vice President",
            "Secretary",
            "Treasurer",
            "Auditor",
            "Public Information Officer"
        )

    // =========================================================
    // ORGANIZATION
    // =========================================================

    private var organizationId: String =
        ""

    // =========================================================
    // NEW INSTANCE
    // =========================================================

    companion object {

        private const val ARG_ORGANIZATION_ID =
            "organizationId"

        private const val ARG_FILTER =
            "initialFilter"

        fun newInstance(
            organizationId: String,
            initialFilter: String = "all"
        ): MembersFragment {

            val fragment =
                MembersFragment()

            val bundle =
                Bundle()

            bundle.putString(
                ARG_ORGANIZATION_ID,
                organizationId
            )

            bundle.putString(
                ARG_FILTER,
                initialFilter
            )

            fragment.arguments =
                bundle

            return fragment
        }
    }

    // =========================================================
    // ON CREATE
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(
            savedInstanceState
        )

        organizationId =
            arguments?.getString(
                ARG_ORGANIZATION_ID
            ) ?: ""

        currentFilter =
            arguments?.getString(
                ARG_FILTER
            ) ?: "all"
    }

    // =========================================================
// OPEN REAL STUDENT PROFILE
// =========================================================

    private fun openStudentProfile(
        member: MemberModel
    ) {

        if (!isAdded) {
            return
        }

        if (
            member.studentId.isBlank()
        ) {

            Toast.makeText(
                requireContext(),
                "Student profile ID is missing.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val profileFragment =
            ProfileFragment.newInstance(
                studentUid =
                    member.studentId,

                viewOnly =
                    true
            )

        parentFragmentManager
            .beginTransaction()
            .replace(
                R.id.fragmentContainer,
                profileFragment
            )
            .addToBackStack(
                "student_profile"
            )
            .commit()
    }

    // =========================================================
    // CREATE VIEW
    // =========================================================

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        FullScreenPage.attach(this)
        val c = inflater.context
        val root = K.column(c).apply {
            background = UniviaGlass.AuraDrawable(resources)
            fitsSystemWindows = true
        }
        val scroll = NestedScrollView(c).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        val col = K.column(c).apply {
            setPadding(K.dp(c, 16), K.dp(c, 8), K.dp(c, 16), K.dp(c, 28))
        }
        scroll.addView(col)
        root.addView(scroll, LinearLayout.LayoutParams(-1, -1))

        K.header(col, "Members", "Approved members and requests", back = {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        })

        summaryHost = K.column(c)
        col.addView(summaryHost)

        searchEdit = EditText(c).apply {
            id = R.id.etSearchMember
            hint = "Search name, student ID, or position"
            setSingleLine()
            minimumHeight = K.dp(c, 48)
            setTextColor(c.getColor(R.color.co_ink))
            setHintTextColor(0xFF6B5B7D.toInt())
            typeface = androidx.core.content.res.ResourcesCompat.getFont(c, R.font.poppins_regular)
            doAfterTextChanged { text ->
                searchQuery = text?.toString().orEmpty()
                if (membersLoaded) renderMembers()
            }
        }
        K.add(col, CoordinatorUi.searchBox(searchEdit).apply {
            background = K.surface(c, CoordinatorSurface.RECESSED, 24f)
            setPadding(K.dp(c, 16), 0, 0, 0)
        }, 12)

        chipsHost = K.column(c)
        col.addView(chipsHost)

        listHost = K.column(c)
        col.addView(listHost)

        K.loading(listHost, "Loading members…", rows = 4, kind = PageSkeletons.Kind.LIST)
        UniviaPressFeedback.install(root)
        loadMembers()
        return root
    }

    private fun refreshList() {
        membersLoaded = true
        loadError = null
        renderMembers()
    }

    private fun showMemberMenu(member: MemberModel) {
        if (!isAdded) return
        val c = requireContext()
        val items = mutableListOf<Triple<Int, String, () -> Unit>>()
        if (member.role == "pending") {
            items += Triple(R.drawable.co_ic_info, "View application") { showApplicantDetails(member) }
            items += Triple(R.drawable.co_ic_check, "Approve member") { approveMember(member) }
            items += Triple(R.drawable.co_ic_close, "Reject application") { rejectMember(member) }
        } else {
            items += Triple(R.drawable.co_ic_user, "Open profile") { openStudentProfile(member) }
            items += Triple(R.drawable.co_ic_id_card, if (member.role == "officer") "Change officer position" else "Assign officer position") {
                showAssignPositionDialog(member)
            }
            if (member.documents.isNotEmpty()) {
                items += Triple(R.drawable.co_ic_paperclip, "View submitted documents") { showDocumentsDialog(member) }
            }
            items += Triple(R.drawable.co_ic_trash, "Remove member") { showRemoveMemberConfirmation(member) }
        }
        K.menuSheet(c, member.fullName.ifBlank { "Member options" }, items)
    }

    private fun renderMembers() {
        if (!isAdded || !::listHost.isInitialized) return
        val c = requireContext()
        K.cancelSkeleton(listHost)

        val approvedCount = members.count { it.role != "pending" }
        val officerCount = members.count { it.role == "officer" }
        val pendingCount = members.count { it.role == "pending" }

        summaryHost.removeAllViews()
        if (membersLoaded) {
            val stats = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            listOf(
                Triple(approvedCount, "Approved", R.color.co_deep),
                Triple(officerCount, "Officers", R.color.co_violet),
                Triple(pendingCount, "Pending", R.color.co_warn)
            ).forEachIndexed { idx, (value, label, colorRes) ->
                val tile = K.column(c).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = K.surface(c, CoordinatorSurface.GLASS, 16f)
                    setPadding(K.dp(c, 8), K.dp(c, 10), K.dp(c, 8), K.dp(c, 10))
                }
                tile.addView(K.text(c, value.toString(), 17f, 2, c.getColor(colorRes)).apply { gravity = Gravity.CENTER })
                tile.addView(K.secondary(c, label, 11f).apply { gravity = Gravity.CENTER })
                stats.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (idx < 2) marginEnd = K.dp(c, 8)
                })
            }
            K.add(summaryHost, stats, 12)
        }

        chipsHost.removeAllViews()
        val selectedIdx = when (currentFilter) {
            "officer" -> 1
            "pending" -> 2
            else -> 0
        }
        K.chips(
            chipsHost,
            listOf(
                "All" to if (membersLoaded) members.size else null,
                "Officers" to if (membersLoaded) officerCount else null,
                "Pending" to if (membersLoaded) pendingCount else null
            ),
            selectedIdx
        ) { next ->
            currentFilter = when (next) {
                1 -> "officer"
                2 -> "pending"
                else -> "all"
            }
            if (membersLoaded) renderMembers()
        }

        listHost.removeAllViews()
        if (!membersLoaded && loadError != null) {
            K.state(
                listHost,
                R.drawable.co_ic_wifi_off,
                "Couldn’t load members",
                loadError.orEmpty(),
                "Try again" to {
                    loadError = null
                    K.loading(listHost, "Loading members…", rows = 4, kind = PageSkeletons.Kind.LIST)
                    loadMembers()
                }
            )
            K.revealIfWasLoading(listHost)
            return
        }

        val words = searchQuery.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val filtered = members.filter { m ->
            val roleOk = when (currentFilter) {
                "officer" -> m.role == "officer"
                "pending" -> m.role == "pending"
                else -> true
            }
            if (!roleOk) return@filter false
            if (words.isEmpty()) return@filter true
            val hay = listOf(m.fullName, m.details, m.position, m.organizationName, m.role)
                .joinToString(" ").lowercase()
            words.all { it in hay }
        }.sortedWith(
            compareBy<MemberModel> {
                when (it.role) {
                    "officer" -> 0
                    "member" -> 1
                    else -> 2
                }
            }.thenBy { it.fullName.lowercase() }
        )

        val narrowed = currentFilter != "all" || words.isNotEmpty()
        if (filtered.isEmpty()) {
            K.state(
                listHost,
                R.drawable.co_ic_users,
                if (narrowed) "No members match" else "No members yet",
                if (narrowed) "No members match the selected filter or search." else "Approved organization members and requests appear here.",
                if (narrowed) "Reset filters" to {
                    currentFilter = "all"
                    searchQuery = ""
                    searchEdit.setText("")
                    renderMembers()
                } else null
            )
        } else {
            K.add(listHost, K.secondary(c, "${filtered.size} member${if (filtered.size == 1) "" else "s"}", 12f), 8)
            val group = K.group(listHost, 16)
            filtered.forEach { m ->
                val name = m.fullName.ifBlank { "Member" }
                val meta = listOf(
                    m.details,
                    if (m.role == "officer" && m.position.isNotBlank()) m.position else ""
                ).filter { it.isNotBlank() }.joinToString(" · ")
                val pill = when (m.role) {
                    "pending" -> K.pill(c, "Pending", K.Pill.WARN)
                    "officer" -> K.pill(c, m.position.ifBlank { "Officer" }, K.Pill.VIOLET)
                    else -> K.pill(c, "Member", K.Pill.OK)
                }
                val row = K.row(
                    group,
                    K.personAvatar(c, name, m.avatarUrl),
                    name,
                    meta.takeIf { it.isNotBlank() },
                    pill,
                    below = true
                ) {
                    if (m.role == "pending") showApplicantDetails(m) else openStudentProfile(m)
                }
                row.setOnLongClickListener {
                    showMemberMenu(m)
                    true
                }
            }
        }
        K.revealIfWasLoading(listHost)
    }

    // =========================================================
    // LOAD MEMBERS
    // =========================================================

    private fun loadMembers() {

        if (
            organizationId.isBlank()
        ) {

            Toast.makeText(
                requireContext(),
                "Organization assignment is missing.",
                Toast.LENGTH_LONG
            ).show()

            return
        }

        db.collection(
            "memberships"
        )
            .whereEqualTo(
                "organizationId",
                organizationId
            )
            .get()
            .addOnSuccessListener { result ->

                if (!isAdded) {
                    return@addOnSuccessListener
                }

                members.clear()

                if (
                    result.documents.isEmpty()
                ) {

                    refreshList()

                    return@addOnSuccessListener
                }

                var completed =
                    0

                val total =
                    result.documents.size

                fun finishOne() {

                    completed++

                    if (
                        completed >= total &&
                        isAdded
                    ) {

                        refreshList()
                    }
                }

                for (
                document in result.documents
                ) {

                    val studentId =
                        document.getString(
                            "studentId"
                        )

                    val status =
                        document.getString(
                            "status"
                        )
                            ?.trim()
                            ?.lowercase()
                            ?: "pending"

                    // =================================================
                    // IMPORTANT:
                    // REMOVED MEMBERS ARE NOT ACTIVE ANYMORE
                    // =================================================

                    if (
                        status == "removed" ||
                        status == "rejected"
                    ) {

                        finishOne()

                        continue
                    }

                    val organizationName =
                        document.getString(
                            "organizationName"
                        )
                            ?: "Organization"

                    val applicationNote =
                        document.getString(
                            "applicationNote"
                        )
                            ?: ""

                    val membershipRole =
                        document.getString(
                            "role"
                        )
                            ?: ""

                    val position =
                        document.getString(
                            "position"
                        )
                            ?: ""

                    val submittedDocs =
                        parseSubmittedDocuments(
                            document.get(
                                "submittedDocuments"
                            )
                        )

                    val membershipId =
                        document.id

                    if (
                        studentId.isNullOrBlank()
                    ) {

                        finishOne()

                        continue
                    }

                    db.collection(
                        "users"
                    )
                        .document(
                            studentId
                        )
                        .get()
                        .addOnSuccessListener { userDocument ->

                            if (!isAdded) {
                                return@addOnSuccessListener
                            }

                            val fullName =
                                userDocument.getString(
                                    "fullName"
                                )
                                    ?: "Unknown Student"

                            val course =
                                userDocument.getString(
                                    "course"
                                )
                                    ?: ""

                            val yearLevel =
                                userDocument.getString(
                                    "yearLevel"
                                )
                                    ?: ""

                            val profileImageUrl =
                                userDocument.getString(
                                    "profileImageUrl"
                                )
                                    ?: ""

                            // =========================================
                            // DETAILS
                            // =========================================

                            val details =
                                when (
                                    status
                                ) {

                                    "pending" -> {

                                        "$organizationName • Application Pending"
                                    }

                                    "approved" -> {

                                        if (
                                            course.isNotBlank() &&
                                            yearLevel.isNotBlank()
                                        ) {

                                            "$course-$yearLevel • $organizationName"

                                        } else {

                                            "$organizationName • Member"
                                        }
                                    }

                                    else -> {

                                        organizationName
                                    }
                                }

                            // =========================================
                            // ROLE
                            // =========================================

                            val role =
                                when (
                                    status
                                ) {

                                    "pending" -> {

                                        "pending"
                                    }

                                    "approved" -> {

                                        if (
                                            membershipRole.equals(
                                                "officer",
                                                ignoreCase = true
                                            )
                                        ) {

                                            "officer"

                                        } else {

                                            "member"
                                        }
                                    }

                                    else -> {

                                        "member"
                                    }
                                }

                            // =========================================
                            // ADD
                            // =========================================

                            members.add(
                                MemberModel(
                                    fullName =
                                        fullName,

                                    details =
                                        details,

                                    role =
                                        role,

                                    avatarColorStart =
                                        if (
                                            role == "pending"
                                        ) {

                                            "#A38ACB"

                                        } else {

                                            "#3B176A"
                                        },

                                    avatarColorEnd =
                                        if (
                                            role == "pending"
                                        ) {

                                            "#69508D"

                                        } else {

                                            "#3B176A"
                                        },

                                    applicationNote =
                                        applicationNote,

                                    membershipId =
                                        membershipId,

                                    organizationName =
                                        organizationName,

                                    position =
                                        if (
                                            role == "officer"
                                        ) {

                                            position

                                        } else {

                                            ""
                                        },

                                    avatarUrl =
                                        profileImageUrl,

                                    documents =
                                        submittedDocs,

                                    studentId =
                                        studentId
                                )
                            )

                            finishOne()
                        }
                        .addOnFailureListener {

                            finishOne()
                        }
                }
            }
            .addOnFailureListener { error ->

                if (!isAdded) {
                    return@addOnFailureListener
                }

                loadError = error.message ?: "Failed to load members."
                renderMembers()
            }
    }

    // =========================================================
    // DETAILS
    // =========================================================

    private fun showApplicantDetails(
        member: MemberModel
    ) {

        if (!isAdded) {
            return
        }

        ApplicantDetailsDialog(
            fragment = this,
            member = member,
            onApprove = {
                approveMember(
                    member
                )
            },
            onReject = {
                rejectMember(
                    member
                )
            }
        ).show()
    }

    // =========================================================
    // DOCUMENTS
    // =========================================================

    private fun showDocumentsDialog(
        member: MemberModel
    ) {

        if (!isAdded) {
            return
        }

        if (
            member.documents.isEmpty()
        ) {

            Toast.makeText(
                requireContext(),
                "No documents submitted.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val labels =
            member.documents
                .map { document ->

                    if (
                        document.fileName.isBlank()
                    ) {

                        document.title

                    } else {

                        "${document.title}\n${document.fileName}"
                    }
                }
                .toTypedArray()

        AlertDialog.Builder(
            requireContext()
        )
            .setTitle(
                "${member.fullName}'s documents"
            )
            .setItems(
                labels
            ) { _, which ->

                openUrl(
                    requireContext(),
                    member.documents[
                        which
                    ].url
                )
            }
            .setNegativeButton(
                "Close",
                null
            )
            .show()
    }

    // =========================================================
    // REMOVE MEMBER CONFIRMATION
    // =========================================================

    private fun showRemoveMemberConfirmation(
        member: MemberModel
    ) {

        if (!isAdded) {
            return
        }

        if (
            member.role == "pending"
        ) {

            Toast.makeText(
                requireContext(),
                "Pending applicants cannot be removed as active members.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        AlertDialog.Builder(
            requireContext()
        )
            .setTitle(
                "Remove Member?"
            )
            .setMessage(
                "Are you sure you want to remove ${member.fullName} from this organization?\n\n" +
                        "The membership record will be kept for history, but the student will no longer appear as an active member."
            )
            .setNegativeButton(
                "Cancel",
                null
            )
            .setPositiveButton(
                "Remove"
            ) { _, _ ->

                removeMember(
                    member
                )
            }
            .show()
    }

    // =========================================================
    // REMOVE MEMBER
    // =========================================================

    private fun removeMember(
        member: MemberModel
    ) {

        if (!isAdded) {
            return
        }

        if (
            member.membershipId.isBlank()
        ) {

            Toast.makeText(
                requireContext(),
                "Membership record not found.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val membershipRef =
            db.collection(
                "memberships"
            )
                .document(
                    member.membershipId
                )

        membershipRef
            .get()
            .addOnSuccessListener { membershipDoc ->

                if (!isAdded) {
                    return@addOnSuccessListener
                }

                if (
                    !membershipDoc.exists()
                ) {

                    Toast.makeText(
                        requireContext(),
                        "Membership record not found.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@addOnSuccessListener
                }

                // =================================================
                // SECURITY CHECK:
                // SAME ORGANIZATION ONLY
                // =================================================

                val membershipOrganizationId =
                    membershipDoc.getString(
                        "organizationId"
                    )

                if (
                    membershipOrganizationId !=
                    organizationId
                ) {

                    Toast.makeText(
                        requireContext(),
                        "You can only remove members of your organization.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@addOnSuccessListener
                }

                // =================================================
                // ONLY ACTIVE APPROVED MEMBERS
                // =================================================

                val status =
                    membershipDoc.getString(
                        "status"
                    )
                        ?.trim()
                        ?.lowercase()
                        ?: ""

                if (
                    status != "approved"
                ) {

                    Toast.makeText(
                        requireContext(),
                        "Only active members can be removed.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@addOnSuccessListener
                }

                val studentId =
                    membershipDoc.getString(
                        "studentId"
                    )
                        ?: member.studentId

                val organizationName =
                    membershipDoc.getString(
                        "organizationName"
                    )
                        ?: member.organizationName

                val currentAdminUid =
                    auth.currentUser?.uid
                        ?: ""

                // =================================================
                // SOFT REMOVE
                // =================================================

                val updates =
                    hashMapOf<String, Any>(
                        "status" to
                                "removed",

                        "role" to
                                "member",

                        "removedAt" to
                                FieldValue.serverTimestamp(),

                        "updatedAt" to
                                FieldValue.serverTimestamp()
                    )

                if (
                    currentAdminUid.isNotBlank()
                ) {

                    updates[
                        "removedBy"
                    ] = currentAdminUid
                }

                membershipRef
                    .update(
                        updates
                    )
                    .addOnSuccessListener {

                        // =========================================
                        // NOTIFY STUDENT
                        // =========================================

                        if (
                            studentId.isNotBlank()
                        ) {

                            StudentNotificationHelper.create(
                                studentId = studentId,

                                title = "Organization Membership Update",

                                message =
                                    "You are no longer an active member of $organizationName.",

                                type = "membership_removed",

                                organizationId = organizationId,

                                organizationName = organizationName,

                                referenceId = member.membershipId
                            )
                        }

                        if (
                            isAdded
                        ) {

                            Toast.makeText(
                                requireContext(),
                                "${member.fullName} has been removed from the organization.",
                                Toast.LENGTH_LONG
                            ).show()

                            loadMembers()
                        }
                    }
                    .addOnFailureListener { error ->

                        if (!isAdded) {
                            return@addOnFailureListener
                        }

                        Toast.makeText(
                            requireContext(),
                            "Failed to remove member: ${error.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
            .addOnFailureListener { error ->

                if (!isAdded) {
                    return@addOnFailureListener
                }

                Toast.makeText(
                    requireContext(),
                    "Failed to load membership: ${error.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    // =========================================================
    // ASSIGN OFFICER POSITION
    // =========================================================

    private fun showAssignPositionDialog(
        member: MemberModel
    ) {

        if (!isAdded) {
            return
        }

        if (
            member.role == "pending"
        ) {

            Toast.makeText(
                requireContext(),
                "Approve the member first before assigning a position.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val options =
            mutableListOf<String>()

        options.addAll(
            officerPositions
        )

        options.add(
            "Other position..."
        )

        if (
            member.role == "officer"
        ) {

            options.add(
                "Remove officer role"
            )
        }

        AlertDialog.Builder(
            requireContext()
        )
            .setTitle(
                "Assign position: ${member.fullName}"
            )
            .setItems(
                options.toTypedArray()
            ) { _, which ->

                when {

                    which <
                            officerPositions.size -> {

                        saveOfficerPosition(
                            member,
                            officerPositions[
                                which
                            ]
                        )
                    }

                    which ==
                            officerPositions.size -> {

                        showCustomPositionDialog(
                            member
                        )
                    }

                    else -> {

                        saveOfficerPosition(
                            member,
                            null
                        )
                    }
                }
            }
            .setNegativeButton(
                "Cancel",
                null
            )
            .show()
    }

    // =========================================================
    // CUSTOM POSITION
    // =========================================================

    private fun showCustomPositionDialog(
        member: MemberModel
    ) {

        if (!isAdded) {
            return
        }

        val container =
            LinearLayout(
                requireContext()
            )

        container.setPadding(
            60,
            20,
            60,
            0
        )

        val input =
            EditText(
                requireContext()
            )

        input.hint =
            "Position (e.g. Peace Officer)"

        input.setSingleLine(
            true
        )

        container.addView(
            input,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        AlertDialog.Builder(
            requireContext()
        )
            .setTitle(
                "Position for ${member.fullName}"
            )
            .setView(
                container
            )
            .setNegativeButton(
                "Cancel",
                null
            )
            .setPositiveButton(
                "Save"
            ) { _, _ ->

                val customPosition =
                    input.text
                        .toString()
                        .trim()

                if (
                    customPosition.isEmpty()
                ) {

                    Toast.makeText(
                        requireContext(),
                        "Please enter a position.",
                        Toast.LENGTH_SHORT
                    ).show()

                } else {

                    saveOfficerPosition(
                        member,
                        customPosition
                    )
                }
            }
            .show()
    }

    // =========================================================
    // SAVE OFFICER POSITION
    // =========================================================

    private fun saveOfficerPosition(
        member: MemberModel,
        position: String?
    ) {

        if (member.membershipId.isBlank()) {

            Toast.makeText(
                requireContext(),
                "Membership record not found.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val membershipRef =
            db.collection("memberships")
                .document(member.membershipId)

        membershipRef.get()
            .addOnSuccessListener { membershipDoc ->

                if (!isAdded) {
                    return@addOnSuccessListener
                }

                if (!membershipDoc.exists()) {

                    Toast.makeText(
                        requireContext(),
                        "Membership record not found.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@addOnSuccessListener
                }

                // =================================================
                // SECURITY CHECK
                // =================================================

                if (
                    membershipDoc.getString("organizationId")
                    != organizationId
                ) {

                    Toast.makeText(
                        requireContext(),
                        "You can only manage members of your organization.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@addOnSuccessListener
                }

                if (
                    membershipDoc.getString("status")
                    != "approved"
                ) {

                    Toast.makeText(
                        requireContext(),
                        "Only approved members can be assigned a position.",
                        Toast.LENGTH_LONG
                    ).show()

                    return@addOnSuccessListener
                }

                val studentId =
                    membershipDoc.getString("studentId")
                        ?: ""

                val organizationName =
                    membershipDoc.getString("organizationName")
                        ?: member.organizationName

                // =================================================
                // CURRENT STATE
                // =================================================

                val currentRole =
                    membershipDoc.getString("role")
                        ?: "member"

                val currentPosition =
                    membershipDoc.getString("position")
                        ?.trim()
                        ?: ""

                // =================================================
                // PREVENT DUPLICATE ACTION
                // =================================================

                if (position == null) {

                    if (
                        currentRole == "member" &&
                        currentPosition.isBlank()
                    ) {

                        Toast.makeText(
                            requireContext(),
                            "${member.fullName} is already a regular member.",
                            Toast.LENGTH_SHORT
                        ).show()

                        return@addOnSuccessListener
                    }

                } else {

                    if (
                        currentRole == "officer" &&
                        currentPosition.equals(
                            position,
                            ignoreCase = true
                        )
                    ) {

                        Toast.makeText(
                            requireContext(),
                            "${member.fullName} is already $position.",
                            Toast.LENGTH_SHORT
                        ).show()

                        return@addOnSuccessListener
                    }
                }

                // =================================================
                // UPDATE MEMBERSHIP
                // =================================================

                val updates: Map<String, Any> =
                    if (position == null) {

                        mapOf(
                            "role" to "member",
                            "position" to FieldValue.delete()
                        )

                    } else {

                        mapOf(
                            "role" to "officer",
                            "position" to position
                        )
                    }

                membershipRef.update(updates)
                    .addOnSuccessListener {

                        // =========================================
                        // STUDENT NOTIFICATION
                        // =========================================

                        if (studentId.isNotBlank()) {

                            StudentNotificationHelper.create(
                                studentId = studentId,

                                title =
                                    if (position == null) {
                                        "Organization Position Update"
                                    } else if (
                                        currentRole == "officer" &&
                                        currentPosition.isNotBlank()
                                    ) {
                                        "Organization Position Changed"
                                    } else {
                                        "Organization Position Update"
                                    },

                                message =
                                    if (position == null) {

                                        "You are now a regular member of $organizationName."

                                    } else if (
                                        currentRole == "officer" &&
                                        currentPosition.isNotBlank()
                                    ) {

                                        "Your position in $organizationName was changed from $currentPosition to $position."

                                    } else {

                                        "You have been assigned as $position of $organizationName."
                                    },

                                type = "position",

                                organizationId =
                                    organizationId,

                                organizationName =
                                    organizationName,

                                referenceId =
                                    member.membershipId
                            )
                        }

                        if (isAdded) {

                            Toast.makeText(
                                requireContext(),

                                if (position == null) {
                                    "${member.fullName} is now a regular member."
                                } else {
                                    "${member.fullName} is now $position."
                                },

                                Toast.LENGTH_SHORT
                            ).show()
                        }

                        loadMembers()
                    }
                    .addOnFailureListener { error ->

                        if (!isAdded) {
                            return@addOnFailureListener
                        }

                        Toast.makeText(
                            requireContext(),
                            "Failed to assign position: ${error.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
            .addOnFailureListener { error ->

                if (!isAdded) {
                    return@addOnFailureListener
                }

                Toast.makeText(
                    requireContext(),
                    "Failed to load membership: ${error.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    // =========================================================
    // APPROVE MEMBER
    // =========================================================

    private fun approveMember(member: MemberModel) = reviewMember(member, "approved")

    private fun rejectMember(member: MemberModel) = reviewMember(member, "rejected")

    private fun reviewMember(member: MemberModel, decision: String) {
        if (!isAdded || member.membershipId.isBlank()) return
        val remarks=FormRenderer.textInput(requireContext(),FormFieldType.PARAGRAPH).apply {
            hint=if(decision=="approved")"Remarks (optional)" else "Reason for rejection (required)"
            contentDescription=hint
            filters=arrayOf(android.text.InputFilter.LengthFilter(2000))
        }
        val dialog=androidx.appcompat.app.AlertDialog.Builder(requireContext())
            .setTitle(if(decision=="approved")"Approve application?" else "Reject application?")
            .setMessage("${member.fullName} will receive your decision. Applications requiring Coordinator approval remain pending until their final decision.")
            .setView(remarks).setNegativeButton("Cancel",null).setPositiveButton("Save Decision",null).create()
        dialog.setOnShowListener {dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val message=remarks.text.toString().trim()
            if(decision!="approved"&&message.isBlank()){remarks.error="Include a reason.";remarks.requestFocus();return@setOnClickListener}
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).isEnabled=false
            db.organizationWorkflow(org.json.JSONObject().put("command","review_application").put("membershipId",member.membershipId).put("decision",decision).put("remarks",message))
                .addOnSuccessListener {if(isAdded){dialog.dismiss();Toast.makeText(requireContext(),"Decision saved.",Toast.LENGTH_SHORT).show()}}
                .addOnFailureListener {if(isAdded){dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).isEnabled=true;remarks.error=it.message?:"Could not save the decision. Try again."}}
        }}
        dialog.show()
    }

    // =========================================================
    // STUDENT NOTIFICATION
    // =========================================================

    private fun createNotification(
        studentId: String,
        title: String,
        message: String,
        type: String
    ) {

        val notification =
            hashMapOf(
                "userId" to
                        studentId,

                "title" to
                        title,

                "message" to
                        message,

                "type" to
                        type,

                "read" to
                        false,

                "createdAt" to
                        FieldValue.serverTimestamp()
            )

        db.collection(
            "notifications"
        )
            .add(
                notification
            )
            .addOnFailureListener { error ->

                if (!isAdded) {
                    return@addOnFailureListener
                }

                Toast.makeText(
                    requireContext(),
                    "Notification could not be created: ${error.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    // =========================================================
    // ADMIN NOTIFICATION
    // =========================================================

    private fun createAdminNotification(
        title: String,
        message: String,
        type: String
    ) {

        if (
            organizationId.isBlank()
        ) {
            return
        }

        val notification =
            hashMapOf(
                "organizationId" to
                        organizationId,

                "title" to
                        title,

                "message" to
                        message,

                "type" to
                        type,

                "read" to
                        false,

                "recipientRole" to
                        "admin",

                "createdAt" to
                        FieldValue.serverTimestamp()
            )

        db.collection(
            "notifications"
        )
            .add(
                notification
            )
            .addOnFailureListener { error ->

                if (!isAdded) {
                    return@addOnFailureListener
                }

                Toast.makeText(
                    requireContext(),
                    "Org Manager notification could not be created: ${error.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

}