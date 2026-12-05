package com.example.kayara

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.PopupMenu
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.DatabaseException
import com.example.kayara.data.FieldValue
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase

/** Live, read-first campus feed. There is intentionally no student publish/FAB control. */
class StudentExploreFragment : Fragment(R.layout.fragment_student_explore), PhotoPostHost {
    private val db by lazy { SupabaseDatabase.getInstance() }
    private val auth by lazy { SupabaseAuth.getInstance() }
    private var content: StudentExploreContent? = null
    private var cards: StudentExploreAdapter? = null
    private var list: RecyclerView? = null
    private var bookmarks: StudentExploreBookmarks? = null
    private var uid = ""
    private val listeners = mutableListOf<ListenerRegistration>()
    private var posts = emptyList<DocumentSnapshot>()
    private var events = emptyList<DocumentSnapshot>()
    private var organizations = emptyMap<String, DocumentSnapshot>()
    private val liked = mutableMapOf<String, Boolean>()
    private val likeErrors = mutableSetOf<String>()
    private val pending = mutableSetOf<String>()
    private var likeGeneration = 0
    private var viewGeneration = 0
    private var postsLoading = true
    private var eventsLoading = true
    private var postsError = false
    private var eventsError = false
    private var category = ExploreCategory.ALL
    private var query = ""
    private var savedOnly = false
    private var searchOpen = false
    private var source = StudentFeedSource.ALL
    private var focusedPostId: String? = null

    fun focusPost(postId: String) {
        if (postId.isBlank()) return
        focusedPostId = postId
        content?.restore(ExploreCategory.ALL, "", false, false, StudentFeedSource.ALL)
        render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedOnly = arguments?.getBoolean("explore.savedOnly") == true
        savedInstanceState?.let {
            source = StudentFeedSource.entries.firstOrNull { value -> value.name == it.getString("source") } ?: StudentFeedSource.ALL
            category = ExploreCategory.entries.firstOrNull { category -> category.name == it.getString("category") } ?: ExploreCategory.ALL
            query = it.getString("query").orEmpty(); savedOnly = it.getBoolean("savedOnly"); searchOpen = it.getBoolean("searchOpen")
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        uid = auth.currentUser?.uid.orEmpty()
        if (uid.isBlank()) return
        viewGeneration++
        bookmarks = StudentExploreBookmarks(requireContext(), uid)
        val recycler = view as RecyclerView
        list = recycler
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.itemAnimator = null
        cards = StudentExploreAdapter(
            onLike = ::toggleLike,
            onComment = { it.post?.let { post -> PostInteractions.showComments(requireContext(), post) } },
            onShare = ::share,
            onSave = ::save,
            onMore = ::showOptions,
            onOrganization = ::openOrganization,
            onPhoto = { item, page -> StudentExplorePhotoViewer.open(childFragmentManager, item.images, page, item.key) }
        )
        val sections = StudentExploreContent(recycler, ::render, ::listen) { activity?.onBackPressedDispatcher?.onBackPressed() }
        content = sections
        sections.restore(category, query, savedOnly, searchOpen, source)
        recycler.adapter = ConcatAdapter(sections.headerAdapter, cards!!, sections.footerAdapter)
        listen()
        (activity as? StudentDashboardActivity)?.refreshStudentChrome()
    }

    fun toggleSearch() {
        val sections = content ?: return
        if (sections.searchOpen) { closeSearch(); return }
        sections.setSearchOpen(true)
        list?.scrollToPosition(0)
        sections.query.requestFocus()
        sections.query.post {
            if (content !== sections || !sections.searchOpen) return@post
            (sections.query.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(sections.query, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun closeSearch(): Boolean {
        val sections = content ?: return false
        if (!sections.searchOpen) return false
        sections.setSearchOpen(false); return true
    }

    private fun active(generation: Int) = content != null && viewGeneration == generation && auth.currentUser?.uid == uid

    private fun listen() {
        listeners.forEach(ListenerRegistration::remove); listeners.clear()
        val generation = viewGeneration
        postsLoading = true; eventsLoading = true; postsError = false; eventsError = false
        render()
        // The authenticated document API applies the existing audience and organization rules.
        listeners += db.collection("posts").addSnapshotListener(useCache = true) { snapshot, error ->
            if (!active(generation)) return@addSnapshotListener
            postsLoading = false; postsError = error != null || snapshot == null
            if (!postsError) {
                posts = snapshot!!.documents.filter { it.getString("audience")?.trim()?.lowercase() != "admins_only" }
                render(); loadLikes(generation)
            } else {
                if (error is DatabaseException && error.code == DatabaseException.Code.PERMISSION_DENIED) { posts = emptyList(); liked.clear() }
                render()
            }
        }
        listeners += db.collection("events").addSnapshotListener(useCache = true) { snapshot, error ->
            if (!active(generation)) return@addSnapshotListener
            eventsLoading = false; eventsError = error != null || snapshot == null
            if (!eventsError) events = snapshot!!.documents
            else if (error is DatabaseException && error.code == DatabaseException.Code.PERMISSION_DENIED) events = emptyList()
            render()
        }
        listeners += db.collection("organizations").addSnapshotListener(useCache = true) { snapshot, _ ->
            if (!active(generation) || snapshot == null) return@addSnapshotListener
            organizations = snapshot.documents.associateBy { it.id }; render()
        }
    }

    private fun loadLikes(generation: Int) {
        val request = ++likeGeneration
        val visibleIds = posts.map { it.id }.toSet()
        liked.keys.retainAll(visibleIds)
        likeErrors.retainAll(visibleIds)
        posts.forEach { post ->
            db.collection("posts").document(post.id).collection("likes").document(uid).get(useCache = true)
                .addOnSuccessListener { snapshot ->
                    if (active(generation) && request == likeGeneration && post.id !in pending) {
                        liked[post.id] = snapshot.exists(); likeErrors.remove(post.id); render()
                    }
                }
                .addOnFailureListener {
                    if (active(generation) && request == likeGeneration) { likeErrors.add(post.id); render() }
                }
        }
    }

    private fun render() {
        val sections = content ?: return
        category = sections.category; query = sections.query.text.toString(); savedOnly = sections.savedOnly; searchOpen = sections.searchOpen
        val saved = bookmarks?.keys().orEmpty()
        val items = posts.map { postItem(it, saved) } + events.map { eventItem(it, saved) }
        source = sections.source
        val visible = StudentExploreFilter.visible(items, category, query, savedOnly, source)
        cards?.submitList(visible) {
            if (content !== sections) return@submitList
            val target = focusedPostId ?: return@submitList
            val index = visible.indexOfFirst { it.post?.postId == target }
            if (index >= 0) {
                list?.scrollToPosition(sections.headerAdapter.itemCount + index)
                focusedPostId = null
            }
        }
        sections.renderState(postsLoading || eventsLoading, postsError || eventsError || likeErrors.isNotEmpty(), visible.size)
    }

    private fun postItem(document: DocumentSnapshot, saved: Set<String>): StudentExploreItem {
        fun string(field: String) = document.getString(field).orEmpty()
        val orgId = string("organizationId")
        val org = organizations[orgId]
        val orgName = org?.getString("orgName").orEmpty().ifBlank { string("organizationName") }
        val role = string("posterRole")
        val timestamp = createdAt(document)
        val time = time(timestamp)
        val images = (document.get("imageUrls") as? List<*>)?.filterIsInstance<String>()?.filter(String::isNotBlank).orEmpty()
        val post = FeedPostModel(
            postId = document.id, postType = string("postType").ifBlank { "text" },
            posterName = string("posterName"), posterRole = role, organizationId = orgId, organizationName = orgName,
            timeAgo = time, avatarInitials = string("avatarInitials"),
            avatarColorStart = string("avatarColorStart").ifBlank { "#1268E8" }, avatarColorEnd = string("avatarColorEnd").ifBlank { "#6024E8" },
            audience = string("audience"), textContent = string("textContent"), caption = string("caption"), imageUrls = images,
            likeCount = (document.getLong("likeCount") ?: 0).toInt().coerceAtLeast(0), likedByCurrentUser = liked[document.id] == true,
            createdBy = string("createdBy"), commentCount = (document.getLong("commentCount") ?: 0).toInt().coerceAtLeast(0),
            edited = document.getBoolean("edited") == true
        )
        val copy = post.textContent.ifBlank { post.caption }.trim()
        val firstLine = copy.substringBefore('\n')
        val title = string("title").ifBlank { if ('\n' in copy && firstLine.length <= 160) firstLine else "" }
        val body = if (title.isNotBlank() && copy.startsWith(title)) copy.removePrefix(title).trim() else copy
        val key = "post:${document.id}"
        val kind = StudentExploreFilter.category(string("category").ifBlank { string("type") }.ifBlank { string("postType") }, role, orgId)
        return StudentExploreItem(key, kind, timestamp,
            orgName.ifBlank { post.posterName }.ifBlank { getString(R.string.student_home_brand) }, roleLabel(role), time, title, body,
            orgId, org?.getString("avatarUrl").orEmpty().ifBlank { string("avatarUrl") }, images, post = post,
            saved = key in saved, likeReady = document.id in liked, likePending = document.id in pending)
    }

    private fun eventItem(document: DocumentSnapshot, saved: Set<String>): StudentExploreItem {
        fun string(field: String) = document.getString(field).orEmpty()
        val orgId = string("organizationId")
        val org = organizations[orgId]
        val key = "event:${document.id}"
        val timestamp = createdAt(document)
        return StudentExploreItem(key, ExploreCategory.EVENT, timestamp,
            org?.getString("orgName").orEmpty().ifBlank { string("organizationName") }.ifBlank { getString(R.string.student_home_brand) },
            getString(R.string.explore_org_role), time(timestamp), string("title"), string("description"), orgId,
            avatarUrl = org?.getString("avatarUrl").orEmpty(),
            eventDetails = listOf(string("date"), string("time"), string("venue")).filter(String::isNotBlank).joinToString(" · "), saved = key in saved)
    }

    private fun createdAt(doc: DocumentSnapshot): Long = doc.getTimestamp("createdAt")?.toDate()?.time ?: doc.getLong("createdAt") ?: 0L
    private fun time(value: Long): String = if (value == 0L) "" else DateUtils.getRelativeTimeSpanString(value, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    private fun roleLabel(role: String) = when (role.lowercase()) {
        "admin", "org_manager", "organization manager" -> getString(R.string.explore_org_role)
        "superadmin", "super_admin", "coordinator" -> getString(R.string.explore_coordinator_role)
        else -> role
    }

    private fun toggleLike(item: StudentExploreItem) {
        val post = item.post ?: return
        if (!active(viewGeneration) || !pending.add(post.postId)) return
        val generation = viewGeneration
        val accountId = uid
        likeGeneration++ // Discard like-status reads started before this transaction.
        render()
        val postRef = db.collection("posts").document(post.postId)
        val likeRef = postRef.collection("likes").document(accountId)
        db.runTransaction { transaction ->
            val like = transaction.get(likeRef)
            val current = transaction.get(postRef)
            check(current.exists()) { "This post is no longer available." }
            val count = (current.getLong("likeCount") ?: 0).toInt().coerceAtLeast(0)
            val adding = !like.exists()
            val next = if (adding) count + 1 else maxOf(0, count - 1)
            if (adding) transaction.set(likeRef, mapOf("userId" to accountId, "createdAt" to FieldValue.serverTimestamp())) else transaction.delete(likeRef)
            transaction.update(postRef, "likeCount", next)
            Triple(adding, next, current.version)
        }.addOnSuccessListener { result ->
            if (active(generation)) {
                pending.remove(post.postId); liked[post.postId] = result.first
                // Apply the committed count immediately, retaining any newer server snapshot.
                posts = posts.map { current ->
                    if (current.id == post.postId && current.version <= result.third)
                        DocumentSnapshot(current.reference, current.data.orEmpty() + ("likeCount" to result.second), current.version)
                    else current
                }
                render(); loadLikes(generation)
            }
        }.addOnFailureListener {
            if (active(generation)) { pending.remove(post.postId); render(); loadLikes(generation); toast(R.string.explore_like_error) }
        }
    }

    private fun save(item: StudentExploreItem) {
        val added = bookmarks?.toggle(item.key) ?: return
        render(); toast(if (added) R.string.explore_saved_message else R.string.explore_removed_message)
    }

    /** Facebook's photo viewer: the post under the photo, with actions that always use the post's latest state. */
    override fun photoPost(key: String): PhotoPost? {
        fun current() = cards?.currentList?.firstOrNull { it.key == key }
        val item = current() ?: return null
        return FacebookPhotoBar.fromItem(item,
            onLike = { current()?.let(::toggleLike) },
            onComment = { current()?.post?.let { PostInteractions.showComments(requireContext(), it) } },
            onShare = { current()?.let(::share) })
    }

    private fun share(item: StudentExploreItem) {
        PostSharing.show(requireContext(), item)
    }

    private fun showOptions(anchor: View, item: StudentExploreItem) {
        PopupMenu(requireContext(), anchor).apply {
            menu.add(0, 1, 0, if (item.saved) R.string.explore_unsave else R.string.explore_save)
            menu.add(0, 2, 1, R.string.explore_share)
            menu.add(0, 3, 2, R.string.explore_copy)
            if (item.organizationId.isNotBlank() && item.organizationId != "SUPER_ADMIN") menu.add(0, 4, 3, R.string.explore_open_org)
            setOnMenuItemClickListener { choice ->
                when (choice.itemId) {
                    1 -> save(item)
                    2 -> share(item)
                    3 -> { (requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(item.author, item.shareText)); toast(R.string.explore_copied) }
                    4 -> openOrganization(item)
                }; true
            }
        }.show()
    }

    private fun openOrganization(item: StudentExploreItem) {
        if (item.organizationId.isBlank() || item.organizationId == "SUPER_ADMIN") return
        content?.dismissKeyboard()
        (activity as? StudentDashboardActivity)?.openStudentOrganization(item.organizationId, item.author)
    }

    private fun toast(message: Int) { context?.let { Toast.makeText(it, message, Toast.LENGTH_SHORT).show() } }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("source", source.name)
        outState.putString("category", category.name); outState.putString("query", query)
        outState.putBoolean("savedOnly", savedOnly); outState.putBoolean("searchOpen", searchOpen)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        viewGeneration++; likeGeneration++
        listeners.forEach(ListenerRegistration::remove); listeners.clear()
        list?.adapter = null; list = null; cards = null; content = null; bookmarks = null
        pending.clear(); liked.clear(); likeErrors.clear(); posts = emptyList(); events = emptyList(); organizations = emptyMap()
        super.onDestroyView()
    }
}
