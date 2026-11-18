package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/**
 * The Coordinator's public profile, opened from a Coordinator post in the Campus feed: the shared profile
 * header and identity card, then their posts. On your own profile it also offers Edit and the photo badge,
 * which open the same Profile pages every role uses. Your own account settings live in Profile.
 */
class SuperAdminProfileActivity : AppCompatActivity() {
    private val auth by lazy { SupabaseAuth.getInstance() }
    private val db by lazy { SupabaseDatabase.getInstance() }
    private var uid = ""
    private var profile: DocumentSnapshot? = null
    private var failed = false
    private var posts: List<FeedPostModel>? = null
    private lateinit var content: LinearLayout
    private lateinit var adapter: FeedAdapter
    private lateinit var list: RecyclerView
    private val listeners = mutableListOf<ListenerRegistration>()
    private var generation = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (auth.currentUser == null) { finish(); return }
        uid = owner(intent)
        val page = StudentShowcaseUi.page(this, R.id.coordinatorProfilePage)
        page.first.background = StudentBackdropDrawable(resources, true)
        content = page.second
        adapter = FeedAdapter(mutableListOf(),
            onLikeClick = { post -> ProfilePosts.like(this, post) },
            onDeleteClick = { post -> ProfilePosts.confirmDelete(this, post) })
        list = ProfilePosts.list(this, adapter, R.id.organizationProfilePosts)
        setContentView(page.first)
        UniviaInsets.apply(this, avoidKeyboard = false)
        render()
    }

    private fun owner(intent: Intent) = intent.getStringExtra("superAdminUid")?.trim()?.takeIf(String::isNotBlank) ?: auth.currentUser?.uid.orEmpty()

    /** singleTop: a post's name on this page opens this page again; show the requested profile in place. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val next = owner(intent)
        if (next == uid) return
        setIntent(intent); uid = next; profile = null; posts = null; failed = false
        adapter.updatePosts(emptyList()); render(); load()
    }

    override fun onStart() { super.onStart(); load() }
    override fun onStop() { stop(); super.onStop() }
    private fun stop() { generation++; listeners.forEach(ListenerRegistration::remove); listeners.clear() }

    private fun load() {
        stop()
        val ticket = generation
        fun current() = ticket == generation && !isFinishing && !isDestroyed
        if (uid.isBlank()) { failed = true; render(); return }
        failed = false
        listeners += db.collection("users").document(uid).addSnapshotListener(useCache = true) { document, error ->
            if (!current()) return@addSnapshotListener
            if (error != null || document == null || !document.exists()) { if (profile == null) { failed = true; render() }; return@addSnapshotListener }
            profile = document; failed = false; render()
        }
        listeners += db.collection("posts").whereEqualTo("createdBy", uid).addSnapshotListener(useCache = true) { snapshot, error ->
            if (!current()) return@addSnapshotListener
            if (error != null || snapshot == null) { if (posts == null) { posts = emptyList(); render() }; return@addSnapshotListener }
            // Coordinator announcements only: a Coordinator who also leads an organization posts those on its page.
            val loaded = snapshot.documents.filter { it.getString("organizationId").orEmpty().let { org -> org.isBlank() || org == "SUPER_ADMIN" } }
                .sortedByDescending { it.getTimestamp("createdAt")?.toDate()?.time ?: 0L }
                .map { ProfilePosts.model(it, fallbackName = name(), fallbackOrganization = "Coordinator") }
            posts = loaded; adapter.updatePosts(loaded); render()
            ProfilePosts.liked(loaded) { postId, liked ->
                if (!current()) return@liked
                posts = posts?.map { if (it.postId == postId) it.copy(likedByCurrentUser = liked) else it }
                posts?.let(adapter::updatePosts)
            }
        }
    }

    private fun name() = profile?.let { p -> listOf("fullName", "name").firstNotNullOfOrNull { p.getString(it)?.trim()?.takeIf(String::isNotBlank) } } ?: "Coordinator"

    private fun render() {
        if (!::content.isInitialized) return
        val p = content
        p.removeAllViews()
        val own = uid == auth.currentUser?.uid
        val record = profile
        AccountScreens.header(p, if (own && record != null) ({ open(StudentProfilePage.EDIT) }) else null, ::finish, "Coordinator profile")
        if (record == null) {
            if (failed) K.state(p, R.drawable.co_ic_wifi_off, "This profile couldn't load", "Check your connection and try again.", "Try again" to ::load)
            else K.loading(p, "Loading profile…", 3, PageSkeletons.Kind.PROFILE)
            return
        }
        val shown = posts
        AccountScreens.identity(p, name(), record.getString("profileImageUrl").orEmpty().trim(), "", record.getString("email").orEmpty().trim(),
            listOf("Coordinator" to K.Pill.VIOLET),
            listOf(AccountScreens.Fact(R.drawable.co_ic_building, K.Tone.BLUE, "Campus", getString(R.string.profile_campus)),
                AccountScreens.Fact(R.drawable.co_ic_megaphone, K.Tone.ORANGE, "Posts", when (val n = shown?.size) { null -> "…"; 0 -> "None yet"; 1 -> "1 post"; else -> "$n posts" })),
            if (own) ({ open(StudentProfilePage.PHOTO) }) else null)
        K.section(p, "Posts")
        when {
            shown == null -> K.loading(p, "Loading posts…", 2, PageSkeletons.Kind.EXPLORE)
            shown.isEmpty() -> K.state(p, R.drawable.co_ic_megaphone, "No posts yet",
                if (own) "Announcements you post to the Campus feed appear here." else "The Coordinator's announcements appear here.")
            else -> {
                (list.parent as? android.view.ViewGroup)?.removeView(list)
                p.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        }
    }

    private fun open(page: StudentProfilePage) = startActivity(StudentProfilePageActivity.intent(this, page))
}
