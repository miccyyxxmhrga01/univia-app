package com.example.kayara

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.FieldValue
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.Query
import com.example.kayara.data.SetOptions
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.uploadRegistrationAvatar

/**
 * The organization profile: the President's "Organization profile", the Coordinator's organization tools, and
 * the page students and staff open from a post or the organization list (OrganizationProfileActivity). Loads the
 * record, approved members, posts and the activity count; [OrganizationProfileUi] draws the page.
 */
class OrganizationProfileFragment : Fragment() {
    companion object {
        private const val ARG_ID = "organizationId"
        private const val ARG_NAME = "organizationName"
        fun newInstance(organizationId: String, organizationName: String) = OrganizationProfileFragment().apply {
            arguments = Bundle().apply { putString(ARG_ID, organizationId); putString(ARG_NAME, organizationName) }
        }

        /** Values older records kept in "category" that describe a workflow state, not the kind of organization. */
        private val STATUS_CATEGORIES = setOf("renewal_due", "new_request", "normal", "available", "joined", "pending")
    }

    private val db by lazy { SupabaseDatabase.getInstance() }
    private val auth by lazy { SupabaseAuth.getInstance() }
    private var organizationId = ""
    private var state = OrganizationProfileState("")
    private var tab = OrganizationProfileUi.Tab.POSTS
    private var content: LinearLayout? = null
    private var postsView: RecyclerView? = null
    private var adapter: FeedAdapter? = null
    private var posts = emptyList<FeedPostModel>()
    private var memberships: List<DocumentSnapshot>? = null
    private val users = mutableMapOf<String, DocumentSnapshot?>()
    private val listeners = mutableListOf<ListenerRegistration>()
    private var generation = 0
    private var renderQueued = false

    private val pickLogo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { upload(it, "avatarUrl") } }
    private val pickCover = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { upload(it, "coverUrl") } }

    private val actions by lazy {
        OrganizationProfileUi.Actions(
            back = { activity?.onBackPressedDispatcher?.onBackPressed() },
            edit = ::edit,
            logo = { if (state.canEdit && !state.uploading) pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            cover = { if (state.canEdit && !state.uploading) pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            tab = { chosen -> tab = chosen; render() },
            activities = ::openActivities,
            retry = ::load)
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        organizationId = arguments?.getString(ARG_ID)?.trim().orEmpty()
        state = state.copy(name = arguments?.getString(ARG_NAME)?.trim().orEmpty())
        tab = OrganizationProfileUi.Tab.entries.firstOrNull { it.name == saved?.getString("tab") } ?: tab
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("tab", tab.name) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, saved: Bundle?): View {
        FullScreenPage.attach(this)
        val c = requireContext()
        val page = StudentShowcaseUi.page(c, R.id.organizationProfilePage)
        content = page.second
        val feed = FeedAdapter(mutableListOf(),
            onLikeClick = { post -> context?.let { ProfilePosts.like(it, post) } },
            onDeleteClick = { post -> context?.let { ProfilePosts.confirmDelete(it, post) } },
            // Already on this organization's page, so its name on a post opens nothing.
            onOrganizationClick = {})
        adapter = feed
        postsView = ProfilePosts.list(c, feed, R.id.organizationProfilePosts)
        feed.updatePosts(posts)
        feed.setOrgAvatars(mapOf(organizationId to state.logoUrl).filterValues(String::isNotBlank))
        render()
        return page.first
    }

    override fun onStart() { super.onStart(); load() }
    override fun onStop() { stop(); super.onStop() }
    override fun onDestroyView() { stop(); content = null; postsView = null; adapter = null; super.onDestroyView() }

    private fun stop() { generation++; listeners.forEach(ListenerRegistration::remove); listeners.clear() }

    private fun render() {
        val p = content ?: return
        OrganizationProfileUi.render(p, state, tab, actions, postsView)
    }

    /** Several listeners report at once while the page opens; draw once per frame. */
    private fun queueRender() {
        val p = content ?: return
        if (renderQueued) return
        renderQueued = true
        p.post { renderQueued = false; render() }
    }

    private fun load() {
        stop()
        val ticket = generation
        fun current() = ticket == generation && view != null
        if (organizationId.isBlank()) { findOwnOrganization(ticket); return }
        state = state.copy(failed = false); render()
        val id = organizationId

        listeners += db.collection("organizations").document(id).addSnapshotListener(useCache = true) { document, error ->
            if (!current()) return@addSnapshotListener
            if (error != null || document == null || !document.exists()) {
                if (!state.loaded) { state = state.copy(failed = true); render() }
                return@addSnapshotListener
            }
            fun value(vararg keys: String) = keys.firstNotNullOfOrNull { key -> document.getString(key)?.trim()?.takeIf(String::isNotBlank) }.orEmpty()
            state = state.copy(
                name = value("orgName", "organizationName").ifBlank { state.name },
                code = value("shortCode"),
                // "category" also held workflow states (renewal_due, pending…) on older records.
                category = value("profileCategory").ifBlank { value("category").takeUnless { it.lowercase() in STATUS_CATEGORIES }.orEmpty() },
                description = value("description"), founded = value("founded"),
                logoUrl = value("avatarUrl"), coverUrl = value("coverUrl"),
                advisers = listOf(value("adviserName1", "adviserName"), value("adviserName2")),
                recruitmentOpen = document.getBoolean("recruitmentOpen") ?: true,
                recruitmentInfo = value("recruitmentInfo"),
                loaded = true, failed = false)
            adapter?.setOrgAvatars(mapOf(id to state.logoUrl).filterValues(String::isNotBlank))
            queueRender()
        }

        listeners += db.collection("memberships").whereEqualTo("organizationId", id).whereEqualTo("status", "approved")
            .addSnapshotListener(useCache = true) { snapshot, error ->
                if (!current() || error != null || snapshot == null) return@addSnapshotListener
                memberships = snapshot.documents
                snapshot.documents.mapNotNull { it.getString("studentId")?.takeIf(String::isNotBlank) }.filter { it !in users }.forEach { uid ->
                    users[uid] = null
                    db.collection("users").document(uid).get(useCache = true).addOnSuccessListener { profile ->
                        if (!current()) return@addOnSuccessListener
                        users[uid] = profile.takeIf { it.exists() }
                        updateMembers()
                    }
                }
                updateMembers()
            }

        listeners += db.collection("posts").whereEqualTo("organizationId", id).orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener(useCache = true) { snapshot, error ->
                if (!current()) return@addSnapshotListener
                if (error != null || snapshot == null) { if (state.posts == null) { state = state.copy(posts = 0); queueRender() }; return@addSnapshotListener }
                // Pinned posts first; the rest stay newest first.
                posts = snapshot.documents.map { ProfilePosts.model(it, fallbackOrganization = state.name) }.sortedByDescending { it.pinned }
                adapter?.updatePosts(posts)
                state = state.copy(posts = posts.size)
                queueRender()
                ProfilePosts.liked(posts) { postId, liked ->
                    if (!current()) return@liked
                    posts = posts.map { if (it.postId == postId) it.copy(likedByCurrentUser = liked) else it }
                    adapter?.updatePosts(posts)
                }
            }

        listeners += db.collection("events").whereEqualTo("organizationId", id).addSnapshotListener(useCache = true) { snapshot, error ->
            if (!current() || error != null || snapshot == null) return@addSnapshotListener
            state = state.copy(activities = snapshot.documents.size); queueRender()
        }

        val uid = auth.currentUser?.uid
        if (uid != null) listeners += db.watchAccountAccess { access, _ ->
            if (!current() || access == null) return@watchAccountAccess
            val canEdit = auth.currentUser?.uid == uid && (access.coordinator || access.organizations.any { it.id == id })
            if (canEdit != state.canEdit) { state = state.copy(canEdit = canEdit); queueRender() }
        }
    }

    private fun updateMembers() {
        val records = memberships ?: return
        state = state.copy(members = records.map { membership ->
            val user = users[membership.getString("studentId")]
            val position = membership.getString("position").orEmpty().trim()
            OrganizationProfileMember(
                name = user?.getString("fullName")?.takeIf(String::isNotBlank) ?: membership.getString("fullName")?.takeIf(String::isNotBlank) ?: "Student",
                photoUrl = user?.getString("profileImageUrl").orEmpty(),
                position = position,
                officer = membership.getString("role").equals("officer", ignoreCase = true) || position.isNotBlank(),
                info = meta(user?.getString("course"), user?.getString("yearLevel")))
        })
        queueRender()
    }

    /** Same separator as every other meta line (CoordinatorKit.joinMeta). */
    private fun meta(vararg parts: String?) = CoordinatorKit.joinMeta(*parts.map { it?.trim() }.toTypedArray()).toString()

    /** Older entry points opened the page without an id: use the signed-in President's organization. */
    private fun findOwnOrganization(ticket: Int) {
        val uid = auth.currentUser?.uid ?: run { state = state.copy(failed = true); render(); return }
        db.collection("users").document(uid).get().addOnSuccessListener { document ->
            if (ticket != generation || view == null) return@addOnSuccessListener
            organizationId = document.getString("organizationId")?.trim().orEmpty()
            if (organizationId.isBlank()) { state = state.copy(failed = true); render() } else load()
        }.addOnFailureListener { if (ticket == generation && view != null) { state = state.copy(failed = true); render() } }
    }

    private fun edit() {
        if (!state.canEdit || state.uploading || !isAdded) return
        startActivity(Intent(requireContext(), EditOrgProfileActivity::class.java)
            .putExtra("organizationId", organizationId)
            .putExtra("orgName", state.name)
            .putExtra("category", OrganizationProfileUi.real(state.category))
            .putExtra("description", OrganizationProfileUi.real(state.description))
            .putExtra("founded", OrganizationProfileUi.real(state.founded))
            .putExtra("adviserName1", OrganizationProfileUi.real(state.advisers.getOrNull(0).orEmpty()))
            .putExtra("adviserName2", OrganizationProfileUi.real(state.advisers.getOrNull(1).orEmpty())))
    }

    private fun openActivities() {
        if (!isAdded || organizationId.isBlank()) return
        startActivity(Intent(requireContext(), EventsActivity::class.java).putExtra("organizationId", organizationId).putExtra("organizationName", state.name))
    }

    private fun upload(uri: Uri, field: String) {
        val uid = auth.currentUser?.uid ?: return
        if (!state.canEdit || state.uploading || organizationId.isBlank()) return
        val app = requireContext().applicationContext
        val org = organizationId
        state = state.copy(uploading = true); render()
        fun finished(saved: Boolean) {
            state = state.copy(uploading = false)
            if (view != null) render()
            Toast.makeText(app, if (saved) R.string.org_image_saved else R.string.org_image_failed, Toast.LENGTH_LONG).show()
        }
        db.uploadRegistrationAvatar(app, uri).addOnSuccessListener { url ->
            if (auth.currentUser?.uid != uid) { finished(false); return@addOnSuccessListener }
            db.collection("organizations").document(org)
                .set(mapOf(field to url, "updatedAt" to FieldValue.serverTimestamp()), SetOptions.merge())
                .addOnSuccessListener { finished(true) }
                .addOnFailureListener { finished(false) }
        }.addOnFailureListener { finished(false) }
    }
}
