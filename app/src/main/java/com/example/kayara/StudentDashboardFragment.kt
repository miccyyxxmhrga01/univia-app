package com.example.kayara

import android.graphics.Typeface
import android.os.Bundle
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.core.content.res.ResourcesCompat
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.ConcatAdapter
import com.bumptech.glide.Glide
import com.google.firebase.Timestamp
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.FieldValue
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.ListenerRegistration

class StudentDashboardFragment : DockPageFragment(), PhotoPostHost {

    // =========================================================
    // FIREBASE
    // =========================================================

    private lateinit var auth: SupabaseAuth
    private lateinit var db: SupabaseDatabase

    private var membershipListener: ListenerRegistration? = null
    private val eventListeners = mutableMapOf<String, ListenerRegistration>()
    private val upcomingEvents = mutableMapOf<String, StudentOrganizationActivity?>()
    private var postsListener: ListenerRegistration? = null
    private var organizationsListener: ListenerRegistration? = null
    private var orgAvatarListener: ListenerRegistration? = null

    // =========================================================
    // FEED
    // =========================================================

    private lateinit var feedAdapter: StudentExploreAdapter
    private var bookmarks: StudentExploreBookmarks? = null
    private val likeReady = mutableSetOf<String>()
    private val pendingLikes = mutableSetOf<String>()
    private var feedLoaded = false
    private var feedFailed = false
    private var homeGeneration = 0
    private lateinit var rvFeed: RecyclerView

    private var latestPostDocs:
            List<DocumentSnapshot> =
        emptyList()

    private var membershipDocs:
            List<DocumentSnapshot> =
        emptyList()

    private val validOrganizationIds =
        mutableSetOf<String>()

    // =========================================================
    // ORGANIZATION PROFILE PICTURES
    // organizationId -> avatarUrl
    // =========================================================

    private val organizationAvatarUrls =
        mutableMapOf<String, String>()

    private val likedPostIds =
        mutableSetOf<String>()

    private var likeRequestId =
        0

    // =========================================================
    // MY ORGANIZATIONS ROW
    // =========================================================

    private var homeContent: StudentHomeContent? = null
    private var membershipsLoaded = false
    private var organizationsLoaded = false
    private var membershipsFailed = false
    private var organizationsFailed = false
    private val organizationNames = mutableMapOf<String, String>()

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(
            savedInstanceState
        )

        auth =
            SupabaseAuth.getInstance()

        db =
            SupabaseDatabase.getInstance()
    }

    // =========================================================
    // CREATE VIEW
    // =========================================================

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {

        val view =
            inflater.inflate(
                R.layout.fragment_student_dashboard,
                container,
                false
            )

        rvFeed =
            view.findViewById(
                R.id.rvStudentFeed
            )

        rvFeed.layoutManager =
            LinearLayoutManager(
                requireContext()
            )

        homeGeneration++; feedLoaded = false
        bookmarks = auth.currentUser?.uid?.let { StudentExploreBookmarks(requireContext(), it) }
        feedAdapter = StudentExploreAdapter(
            onLike = { it.post?.let(::toggleLike) },
            onComment = { it.post?.let { post -> PostInteractions.showComments(requireContext(), post) } },
            onShare = ::shareHomePost, onSave = ::saveHomePost, onMore = ::homePostOptions,
            onOrganization = { (activity as? StudentDashboardActivity)?.openStudentOrganization(it.organizationId, it.author) },
            onPhoto = { item, page -> StudentExplorePhotoViewer.open(childFragmentManager, item.images, page, item.key) }
        ).apply { previewAction = { (activity as? StudentDashboardActivity)?.navigateToFeedPost(it.post?.postId.orEmpty()) } }

        val home = StudentHomeContent(
            rvFeed,
            onExplore = { (activity as? StudentDashboardActivity)?.navigateToExploreTab() },
            onOrganization = { openHomeOrganization(it) },
            onRetryOrganizations = { listenToOrganizations(); listenToMemberships() },
            onRetryFeed = { listenToPosts() },
            onTool = { openHomeTool(it) },
            onShowUpdates = { showHomeUpdates(it) },
            onJoinMore = { (activity as? StudentDashboardActivity)?.navigateToOrgsTab() },
            onSeeAllOrganizations = { startActivity(StudentProfilePageActivity.intent(requireContext(), StudentProfilePage.MEMBERSHIPS)) }
        )
        homeContent = home
        home.setGreeting((activity as? StudentDashboardActivity)?.studentDisplayName ?: "Student")
        rvFeed.adapter = ConcatAdapter(home.headerAdapter, home.footerAdapter, home.campusFeedHeadingAdapter, feedAdapter, home.campusFeedFooterAdapter)
        rvFeed.itemAnimator = null
        orgAvatarListener?.remove()

        orgAvatarListener =
            listenToOrgAvatars { avatars ->

                organizationAvatarUrls.putAll(avatars)
                if (feedLoaded) renderFeed()
            }

        // =====================================================
        // START LISTENERS
        // =====================================================

        listenToOrganizations()

        listenToMemberships()

        listenToPosts()

        return view
    }

    fun setStudentName(name: String) { homeContent?.setGreeting(name) }

    private fun openHomeOrganization(membership: StudentHomeMembership) {
        (activity as? StudentDashboardActivity)?.openStudentOrganization(membership.organizationId, membership.name)
    }

    private fun showHomeUpdates(postId: String?) {
        if (postId.isNullOrBlank()) (activity as? StudentDashboardActivity)?.navigateToFeedTab()
        else (activity as? StudentDashboardActivity)?.navigateToFeedPost(postId)
    }

    private fun openHomeTool(tool: StudentHomeTool) {
        when (tool) {
            StudentHomeTool.ORGANIZATION_REQUEST -> startActivity(Intent(requireContext(), OrganizationApplicationActivity::class.java))
            StudentHomeTool.ANNOUNCEMENTS -> showHomeUpdates(null)
            else -> {
                val organizations = homeContent?.joinedMemberships.orEmpty()
                fun open(membership: StudentHomeMembership) {
                    if (tool == StudentHomeTool.EVENTS) startActivity(Intent(requireContext(), EventsActivity::class.java)
                        .putExtra("organizationId", membership.organizationId).putExtra("organizationName", membership.name))
                    else parentFragmentManager.beginTransaction().replace(R.id.fragmentContainer,
                        RequirementsFragment.newInstance(membership.organizationId, viewOnly = true, canDelete = false))
                        .addToBackStack("student-forms").commit()
                }
                when (organizations.size) {
                    0 -> AlertDialog.Builder(requireContext()).setTitle(tool.label).setMessage(R.string.home_join_first)
                        .setPositiveButton(R.string.student_home_explore) { _, _ -> (activity as? StudentDashboardActivity)?.navigateToExploreTab() }
                        .setNegativeButton(android.R.string.cancel, null).show()
                    1 -> open(organizations.first())
                    else -> AlertDialog.Builder(requireContext()).setTitle(R.string.home_choose_org)
                        .setItems(organizations.map { it.name }.toTypedArray()) { _, position -> open(organizations[position]) }
                        .setNegativeButton(android.R.string.cancel, null).show()
                }
            }
        }
    }

    override fun onResume() { super.onResume(); if (feedLoaded && homeContent != null) renderFeed() }

    private fun saveHomePost(item: StudentExploreItem) {
        val added = bookmarks?.toggle(item.key) ?: return
        renderFeed()
        Toast.makeText(requireContext(), if (added) R.string.explore_saved_message else R.string.explore_removed_message, Toast.LENGTH_SHORT).show()
    }

    /** Facebook's photo viewer: the post under the photo, with actions that always use the post's latest state. */
    override fun photoPost(key: String): PhotoPost? {
        if (!::feedAdapter.isInitialized) return null
        fun current() = feedAdapter.currentList.firstOrNull { it.key == key }
        val item = current() ?: return null
        return FacebookPhotoBar.fromItem(item,
            onLike = { current()?.post?.let(::toggleLike) },
            onComment = { current()?.post?.let { PostInteractions.showComments(requireContext(), it) } },
            onShare = { current()?.let(::shareHomePost) })
    }

    private fun shareHomePost(item: StudentExploreItem) {
        PostSharing.show(requireContext(), item)
    }

    private fun homePostOptions(anchor: View, item: StudentExploreItem) {
        android.widget.PopupMenu(requireContext(), anchor).apply {
            menu.add(0, 1, 0, if (item.saved) R.string.explore_unsave else R.string.explore_save)
            menu.add(0, 2, 1, R.string.explore_share)
            menu.add(0, 3, 2, R.string.home_campus_feed_read_more)
            if (!item.likeReady) menu.add(0, 4, 3, R.string.home_campus_feed_retry_reaction)
            setOnMenuItemClickListener { choice ->
                when (choice.itemId) {
                    1 -> saveHomePost(item)
                    2 -> shareHomePost(item)
                    3 -> (activity as? StudentDashboardActivity)?.navigateToFeedPost(item.post?.postId.orEmpty())
                    4 -> fetchLikeStatus(visibleDocuments())
                }; true
            }
        }.show()
    }

    // =========================================================
    // VALID ORGANIZATIONS
    // + CURRENT ORGANIZATION PROFILE PICTURES
    // =========================================================

    private fun listenToOrganizations() {
        organizationsListener?.remove()
        organizationsFailed = false
        organizationsLoaded = false
        refreshMyOrgsRow()
        organizationsListener = db.collection("organizations").addSnapshotListener(useCache = true) { snapshot, error ->
            if (!isAdded || homeContent == null) return@addSnapshotListener
            organizationsLoaded = true
            organizationsFailed = error != null || snapshot == null
            if (!organizationsFailed) {
                validOrganizationIds.clear()
                organizationAvatarUrls.clear()
                organizationNames.clear()
                snapshot!!.documents.forEach { document ->
                    validOrganizationIds.add(document.id)
                    organizationAvatarUrls[document.id] = document.getString("avatarUrl").orEmpty().trim()
                    organizationNames[document.id] = document.getString("orgName")
                        ?: document.getString("organizationName") ?: document.getString("name") ?: "Organization"
                }
            }
            refreshMyOrgsRow()
            if (feedLoaded) renderFeed()
        }
    }

    private fun listenToMemberships() {
        val user = auth.currentUser ?: return
        membershipListener?.remove()
        membershipsLoaded = false
        membershipsFailed = false
        refreshMyOrgsRow()
        // Same student-scoped read as discovery; include pending/rejected applications for the home status list.
        membershipListener = db.collection("memberships").whereEqualTo("studentId", user.uid)
            .addSnapshotListener(useCache = true) { snapshot, error ->
                if (!isAdded || homeContent == null) return@addSnapshotListener
                membershipsLoaded = true
                membershipsFailed = error != null || snapshot == null
                if (!membershipsFailed) membershipDocs = snapshot!!.documents
                refreshMyOrgsRow()
            }
    }

    private fun refreshMyOrgsRow() {
        if (!isAdded) return
        val rows = membershipDocs.mapNotNull { document ->
            val id = document.getString("organizationId").orEmpty()
            if (id !in validOrganizationIds) return@mapNotNull null
            StudentHomeMembership(
                organizationId = id,
                name = organizationNames[id]?.takeIf { it.isNotBlank() }
                    ?: document.getString("organizationName")?.takeIf { it.isNotBlank() } ?: "Organization",
                shortCode = document.getString("shortCode").orEmpty(),
                avatarUrl = organizationAvatarUrls[id].orEmpty(),
                status = document.getString("status").orEmpty(),
                // Same rule as the Profile tab's My organizations: officers show their position, others "Member".
                position = document.getString("position").orEmpty().trim().takeIf { document.getString("role") == "officer" }.orEmpty()
            )
        }
        homeContent?.renderMemberships(rows, when {
            membershipsFailed || organizationsFailed -> StudentHomeLoadState.ERROR
            !membershipsLoaded || !organizationsLoaded -> StudentHomeLoadState.LOADING
            else -> StudentHomeLoadState.READY
        })
        syncComingUp()
    }

    /** Coming up (approved redesign): one read-only events listener per joined organization, the same query as Organization details. */
    private fun syncComingUp() {
        val joined = homeContent?.joinedMemberships.orEmpty().map { it.organizationId }.filter { it.isNotBlank() && '/' !in it }.toSet()
        (eventListeners.keys - joined).forEach { eventListeners.remove(it)?.remove(); upcomingEvents.remove(it) }
        val generation = homeGeneration
        (joined - eventListeners.keys).forEach { id ->
            eventListeners[id] = db.collection("events").whereEqualTo("organizationId", id).addSnapshotListener(useCache = true) { snapshot, error ->
                if (!isAdded || homeContent == null || generation != homeGeneration) return@addSnapshotListener
                upcomingEvents[id] = if (error != null || snapshot == null) null else StudentOrganizationActivity.upcoming(snapshot.documents.map { event ->
                    StudentOrganizationActivity(event.id, event.getString("title").orEmpty(), event.getString("date").orEmpty(), event.getString("time").orEmpty(),
                        event.getString("venue").orEmpty().ifBlank { event.getString("location").orEmpty() })
                }, System.currentTimeMillis())
                renderComingUp()
            }
        }
        renderComingUp()
    }
    private fun renderComingUp() {
        val content = homeContent ?: return
        val items = content.joinedMemberships.mapNotNull { m -> upcomingEvents[m.organizationId]?.let { m to it } }
            .sortedBy { it.second.startsAt() ?: Long.MAX_VALUE }.take(3)
        content.renderComingUp(items) { m ->
            startActivity(Intent(requireContext(), EventsActivity::class.java).putExtra("organizationId", m.organizationId).putExtra("organizationName", m.name))
        }
    }

    private fun listenToPosts() {
        feedLoaded = false
        feedFailed = false
        homeContent?.renderFeed(StudentHomeLoadState.LOADING)
        val generation = homeGeneration
        val accountId = auth.currentUser?.uid ?: return

        postsListener
            ?.remove()

        postsListener =
            db.collection(
                "posts"
            )
                .addSnapshotListener(useCache = true) { snapshot, error ->

                    if (
                        !isAdded || homeContent == null || homeGeneration != generation || auth.currentUser?.uid != accountId
                    ) {

                        return@addSnapshotListener
                    }

                    if (
                        error != null
                    ) {
                        feedFailed = true

                        Log.e(
                            "FEED_DEBUG",
                            "posts error",
                            error
                        )

                        homeContent?.renderFeed(StudentHomeLoadState.ERROR)

                        return@addSnapshotListener
                    }

                    if (
                        snapshot == null
                    ) {
                        feedFailed = true
                        homeContent?.renderFeed(StudentHomeLoadState.ERROR)
                        return@addSnapshotListener
                    }

                    Log.d(
                        "FEED_DEBUG",
                        "posts total = ${snapshot.size()}"
                    )

                    // Latest una.
                    // Ang post nga wala pa'y server timestamp
                    // mahimong pinaka-una.
                    latestPostDocs =
                        snapshot.documents
                            .sortedByDescending {

                                it.getTimestamp(
                                    "createdAt"
                                )
                                    ?.toDate()
                                    ?.time
                                    ?: Long.MAX_VALUE
                            }

                    feedLoaded = true; feedFailed = false
                    refreshFeed()
                }
    }

    // =========================================================
    // POST VISIBILITY TO STUDENTS
    // =========================================================

    private fun isPostVisibleToStudent(
        document: DocumentSnapshot
    ): Boolean {

        val audience =
            (
                    document.getString(
                        "audience"
                    )
                        ?: "everyone"
                    )
                .trim()
                .lowercase()

        return audience !=
                "admins_only"
    }

    // =========================================================
    // VISIBLE DOCUMENTS
    // =========================================================

    private fun visibleDocuments():
            List<DocumentSnapshot> {

        return latestPostDocs
            .filter {

                isPostVisibleToStudent(
                    it
                )
            }
    }

    // =========================================================
    // RENDER FEED
    // =========================================================

    private fun renderFeed() {

        if (!isAdded || homeContent == null) return

        val posts =
            visibleDocuments()
                .map { document ->

                    documentToFeedPost(
                        document,
                        likedPostIds.contains(
                            document.id
                        )
                    )
                }

        val documents = latestPostDocs.associateBy { it.id }
        val saved = bookmarks?.keys().orEmpty()
        feedAdapter.submitList(posts.take(StudentHomeFeedPreview.LIMIT).map { original ->
            val post = original.copy(organizationName = organizationNames[original.organizationId].orEmpty().ifBlank { original.organizationName })
            val document = documents[post.postId]
            StudentHomeFeedPreview.item(post, document?.getString("title").orEmpty(), document?.getTimestamp("createdAt")?.toDate()?.time ?: 0L)
                .copy(avatarUrl = organizationAvatarUrls[post.organizationId].orEmpty().ifBlank { document?.getString("avatarUrl").orEmpty() }, saved = "post:${post.postId}" in saved,
                    likeReady = post.postId in likeReady, likePending = post.postId in pendingLikes)
        })
        homeContent?.renderUpdates(posts)
        homeContent?.renderFeed(if (feedFailed) StudentHomeLoadState.ERROR else if (posts.isEmpty()) StudentHomeLoadState.EMPTY else StudentHomeLoadState.READY)
    }

    // =========================================================
    // REFRESH FEED
    // =========================================================

    private fun refreshFeed() {

        renderFeed()

        fetchLikeStatus(
            visibleDocuments()
        )
    }

    // =========================================================
    // LIKE STATUS
    // =========================================================

    private fun fetchLikeStatus(documents: List<DocumentSnapshot>) {
        val uid = auth.currentUser?.uid ?: return
        val request = ++likeRequestId
        val generation = homeGeneration
        val shown = documents.take(StudentHomeFeedPreview.LIMIT)
        likeReady.retainAll(shown.map { it.id }.toSet())
        shown.forEach { document ->
            db.collection("posts").document(document.id).collection("likes").document(uid).get(useCache = true)
                .addOnSuccessListener { like ->
                    if (homeContent == null || request != likeRequestId || generation != homeGeneration || auth.currentUser?.uid != uid || document.id in pendingLikes) return@addOnSuccessListener
                    likeReady.add(document.id)
                    if (like.exists()) likedPostIds.add(document.id) else likedPostIds.remove(document.id)
                    renderFeed()
                }.addOnFailureListener {
                    if (homeContent != null && request == likeRequestId && generation == homeGeneration && auth.currentUser?.uid == uid) {
                        likeReady.remove(document.id); renderFeed()
                    }
                }
        }
    }

    // =========================================================
    // CONVERT FIRESTORE DOCUMENT TO FEED MODEL
    // =========================================================

    private fun documentToFeedPost(
        document: DocumentSnapshot,
        liked: Boolean
    ): FeedPostModel {

        val createdAt =
            document.getTimestamp(
                "createdAt"
            )

        return FeedPostModel(

            postId =
                document.id,

            postType =
                document.getString(
                    "postType"
                )
                    ?: "text",

            posterName =
                document.getString(
                    "posterName"
                )
                    ?: "Unknown",

            posterRole =
                document.getString(
                    "posterRole"
                )
                    ?: "",

            organizationId =
                document.getString(
                    "organizationId"
                )
                    ?: "",

            organizationName =
                document.getString(
                    "organizationName"
                )
                    ?: "",

            timeAgo =
                formatTimeAgo(
                    createdAt
                ),

            avatarInitials =
                document.getString(
                    "avatarInitials"
                )
                    ?: "",

            avatarColorStart =
                document.getString(
                    "avatarColorStart"
                )
                    ?: "#3B176A",

            avatarColorEnd =
                document.getString(
                    "avatarColorEnd"
                )
                    ?: "#7C3AED",

            audience =
                document.getString(
                    "audience"
                )
                    ?: "everyone",

            textContent =
                document.getString(
                    "textContent"
                )
                    ?: "",

            caption =
                document.getString(
                    "caption"
                )
                    ?: "",

            imageUrls =
                (
                        document.get(
                            "imageUrls"
                        ) as? List<*>
                        )
                    ?.filterIsInstance<String>()
                    ?: emptyList(),

            likeCount =
                document
                    .getLong(
                        "likeCount"
                    )
                    ?.toInt()
                    ?: 0,

            likedByCurrentUser =
                liked,

            createdBy =
                document.getString(
                    "createdBy"
                )
                    ?: "",

            commentCount =
                (
                        document.getLong(
                            "commentCount"
                        )
                            ?: 0L
                        )
                    .toInt(),

            edited =
                document.getBoolean(
                    "edited"
                )
                    ?: false
        )
    }

    // =========================================================
    // HEART / LIKE
    // =========================================================

    private fun toggleLike(post: FeedPostModel) {
        val uid = auth.currentUser?.uid ?: return
        if (post.postId.isBlank() || post.postId !in likeReady || !pendingLikes.add(post.postId)) return
        val generation = homeGeneration
        likeRequestId++
        renderFeed()
        val postRef = db.collection("posts").document(post.postId)
        val likeRef = postRef.collection("likes").document(uid)
        db.runTransaction { transaction ->
            val like = transaction.get(likeRef)
            val current = transaction.get(postRef)
            check(current.exists()) { "This post is no longer available." }
            val count = (current.getLong("likeCount") ?: 0).toInt().coerceAtLeast(0)
            val adding = !like.exists()
            val next = if (adding) count + 1 else maxOf(0, count - 1)
            if (adding) transaction.set(likeRef, mapOf("userId" to uid, "createdAt" to FieldValue.serverTimestamp()))
            else transaction.delete(likeRef)
            transaction.update(postRef, "likeCount", next)
            Triple(adding, next, current.version)
        }.addOnSuccessListener { result ->
            if (homeContent == null || homeGeneration != generation || auth.currentUser?.uid != uid) return@addOnSuccessListener
            pendingLikes.remove(post.postId)
            if (result.first) likedPostIds.add(post.postId) else likedPostIds.remove(post.postId)
            latestPostDocs = latestPostDocs.map { current ->
                if (current.id == post.postId && current.version <= result.third)
                    DocumentSnapshot(current.reference, current.data.orEmpty() + ("likeCount" to result.second), current.version)
                else current
            }
            renderFeed(); fetchLikeStatus(visibleDocuments())
        }.addOnFailureListener {
            if (homeContent == null || homeGeneration != generation || auth.currentUser?.uid != uid) return@addOnFailureListener
            pendingLikes.remove(post.postId); renderFeed(); fetchLikeStatus(visibleDocuments())
            Toast.makeText(requireContext(), R.string.home_campus_feed_like_error, Toast.LENGTH_LONG).show()
        }
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private fun getInitials(
        name: String
    ): String {

        val words =
            name.trim()
                .split(
                    Regex("\\s+")
                )
                .filter {
                    it.isNotBlank()
                }

        return when {

            words.isEmpty() -> {

                "ORG"
            }

            words.size == 1 -> {

                words[0]
                    .take(3)
                    .uppercase()
            }

            else -> {

                words
                    .take(3)
                    .map {
                        it.first()
                    }
                    .joinToString(
                        ""
                    )
                    .uppercase()
            }
        }
    }

    // =========================================================
    // TIME AGO
    // =========================================================

    private fun formatTimeAgo(
        timestamp: Timestamp?
    ): String {

        if (
            timestamp == null
        ) {

            return ""
        }

        val createdTime =
            timestamp
                .toDate()
                .time

        val difference =
            System.currentTimeMillis() -
                    createdTime

        val minute =
            60 * 1000L

        val hour =
            60 * minute

        val day =
            24 * hour

        return when {

            difference <
                    minute -> {

                "Just now"
            }

            difference <
                    hour -> {

                val minutes =
                    difference /
                            minute

                if (
                    minutes == 1L
                ) {

                    "1 minute ago"

                } else {

                    "$minutes minutes ago"
                }
            }

            difference <
                    day -> {

                val hours =
                    difference /
                            hour

                if (
                    hours == 1L
                ) {

                    "1 hour ago"

                } else {

                    "$hours hours ago"
                }
            }

            difference <
                    7 * day -> {

                val days =
                    difference /
                            day

                if (
                    days == 1L
                ) {

                    "Yesterday"

                } else {

                    "$days days ago"
                }
            }

            else -> {

                java.text.SimpleDateFormat(
                    "MMM dd, yyyy",
                    java.util.Locale.getDefault()
                )
                    .format(
                        java.util.Date(
                            createdTime
                        )
                    )
            }
        }
    }

    // =========================================================
    // ERROR
    // =========================================================

    private fun showError(
        message: String
    ) {

        if (
            !isAdded
        ) {

            return
        }

        Toast.makeText(
            requireContext(),
            message,
            Toast.LENGTH_LONG
        ).show()
    }

    // =========================================================
    // DP
    // =========================================================

    private fun Int.dp(): Int {

        return (
                this *
                        resources
                            .displayMetrics
                            .density
                )
            .toInt()
    }

    // =========================================================
    // CLEAN UP
    // =========================================================

    override fun onDestroyView() {
        homeGeneration++; likeRequestId++; feedLoaded = false
        pendingLikes.clear(); likeReady.clear(); likedPostIds.clear(); bookmarks = null
        eventListeners.values.forEach { it.remove() }; eventListeners.clear(); upcomingEvents.clear()

        membershipListener
            ?.remove()

        membershipListener =
            null

        postsListener
            ?.remove()

        postsListener =
            null

        organizationsListener
            ?.remove()

        organizationsListener =
            null

        orgAvatarListener
            ?.remove()

        orgAvatarListener =
            null

        organizationAvatarUrls.clear()

        homeContent?.dispose()
        homeContent = null
        (rvFeed.adapter as? ConcatAdapter)?.let { combined ->
            combined.adapters.toList().forEach { combined.removeAdapter(it) }
        }
        rvFeed.adapter = null

        super.onDestroyView()
    }
}
