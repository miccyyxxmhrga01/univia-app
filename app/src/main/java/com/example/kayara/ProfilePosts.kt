package com.example.kayara

import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.FieldValue
import com.example.kayara.data.SupabaseDatabase
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Posts on a profile page (an organization's or the Coordinator's): one mapping from a post record, likes
 * that are saved, delete with its comments and likes, and a list that scrolls with the page around it.
 */
internal object ProfilePosts {
    private val db get() = SupabaseDatabase.getInstance()
    private val uid get() = SupabaseAuth.getInstance().currentUser?.uid

    fun model(d: DocumentSnapshot, fallbackName: String = "", fallbackOrganization: String = ""): FeedPostModel {
        val name = d.getString("posterName")?.takeIf(String::isNotBlank) ?: fallbackName
        val organization = d.getString("organizationName")?.takeIf(String::isNotBlank) ?: fallbackOrganization
        return FeedPostModel(
            postId = d.id, postType = d.getString("postType") ?: "text",
            posterName = name, posterRole = d.getString("posterRole").orEmpty(),
            organizationId = d.getString("organizationId").orEmpty(), organizationName = organization,
            timeAgo = timeAgo(d.getTimestamp("createdAt")?.toDate()?.time ?: 0L),
            avatarInitials = d.getString("avatarInitials")?.takeIf(String::isNotBlank) ?: PostSheets.initials(organization.ifBlank { name }),
            avatarColorStart = d.getString("avatarColorStart") ?: "#3B176A", avatarColorEnd = d.getString("avatarColorEnd") ?: "#7C3AED",
            audience = d.getString("audience") ?: "everyone",
            textContent = d.getString("textContent") ?: d.getString("text").orEmpty(), caption = d.getString("caption").orEmpty(),
            imageUrls = images(d), likeCount = (d.getLong("likeCount") ?: 0L).toInt(),
            createdBy = d.getString("createdBy").orEmpty(), commentCount = (d.getLong("commentCount") ?: 0L).toInt(),
            edited = d.getBoolean("edited") == true, category = d.getString("category").orEmpty(), pinned = d.getBoolean("pinned") == true)
    }

    /** Older posts stored one image, or used "photoUrls". */
    private fun images(d: DocumentSnapshot): List<String> =
        (d.get("imageUrls") as? List<*>)?.filterIsInstance<String>()
            ?: (d.get("photoUrls") as? List<*>)?.filterIsInstance<String>()
            ?: listOfNotNull(d.getString("imageUrl")?.takeIf(String::isNotBlank))

    fun timeAgo(at: Long): String {
        if (at <= 0L) return "Just now"
        val minutes = (System.currentTimeMillis() - at) / 60_000
        val days = minutes / 1_440
        return when {
            minutes < 1 -> "Just now"
            minutes < 60 -> if (minutes == 1L) "1 min ago" else "$minutes mins ago"
            minutes < 1_440 -> (minutes / 60).let { if (it == 1L) "1 hour ago" else "$it hours ago" }
            days == 1L -> "Yesterday"
            days < 7 -> "$days days ago"
            else -> {
                val sameYear = Calendar.getInstance().get(Calendar.YEAR) == Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR)
                SimpleDateFormat(if (sameYear) "MMM d" else "MMM d, yyyy", Locale.getDefault()).format(Date(at))
            }
        }
    }

    /** A list of post cards that scrolls with the page it sits in (profile pages hold a few dozen posts at most). */
    fun list(c: Context, adapter: FeedAdapter, id: Int) = RecyclerView(c).apply {
        this.id = id; layoutManager = LinearLayoutManager(c); this.adapter = adapter
        isNestedScrollingEnabled = false; itemAnimator = null; overScrollMode = RecyclerView.OVER_SCROLL_NEVER
    }

    /** Likes or unlikes [post] for the signed-in account; the post's listener brings the new count. */
    fun like(c: Context, post: FeedPostModel) {
        val me = uid ?: return
        if (post.postId.isBlank()) return
        val postRef = db.collection("posts").document(post.postId)
        val likeRef = postRef.collection("likes").document(me)
        db.runTransaction { t ->
            val count = t.get(postRef).getLong("likeCount") ?: 0L
            if (t.get(likeRef).exists()) { t.delete(likeRef); t.update(postRef, "likeCount", maxOf(0L, count - 1)) }
            else { t.set(likeRef, mapOf("userId" to me, "createdAt" to FieldValue.serverTimestamp())); t.update(postRef, "likeCount", count + 1) }
            null
        }.addOnFailureListener { Toast.makeText(c.applicationContext, "Your like wasn't saved. Check your connection and try again.", Toast.LENGTH_SHORT).show() }
    }

    /** Reports which of [posts] the signed-in account has liked, one post at a time. */
    fun liked(posts: List<FeedPostModel>, result: (String, Boolean) -> Unit) {
        val me = uid ?: return
        posts.forEach { post ->
            db.collection("posts").document(post.postId).collection("likes").document(me).get()
                .addOnSuccessListener { result(post.postId, it.exists()) }
        }
    }

    /** Asks first, then removes the post with its comments and likes. Only the author sees the option (FeedAdapter). */
    fun confirmDelete(c: Context, post: FeedPostModel): AlertDialog? {
        if (post.postId.isBlank() || post.createdBy != uid) return null
        val dialog = AlertDialog.Builder(c).setTitle("Delete this post?")
            .setMessage("It will be removed from the Campus feed for everyone, along with its likes and comments. This can't be undone.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> delete(c.applicationContext, post) }
            .create()
        dialog.show()
        return dialog
    }

    private fun delete(app: Context, post: FeedPostModel) {
        val postRef = db.collection("posts").document(post.postId)
        fun failed() = Toast.makeText(app, "The post wasn't deleted. Check your connection and try again.", Toast.LENGTH_LONG).show()
        postRef.collection("comments").get().addOnSuccessListener { comments ->
            postRef.collection("likes").get().addOnSuccessListener { likes ->
                val batch = db.batch()
                comments.documents.forEach { batch.delete(it.reference) }
                likes.documents.forEach { batch.delete(it.reference) }
                batch.delete(postRef)
                batch.commit().addOnSuccessListener { Toast.makeText(app, "Post deleted.", Toast.LENGTH_SHORT).show() }.addOnFailureListener { failed() }
            }.addOnFailureListener { failed() }
        }.addOnFailureListener { failed() }
    }
}
