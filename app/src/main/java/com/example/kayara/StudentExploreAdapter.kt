package com.example.kayara

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide

/** Student-only cards. Managers retain their existing composer and feed controls. */
class StudentExploreAdapter(
    private val onLike: (StudentExploreItem) -> Unit,
    private val onComment: (StudentExploreItem) -> Unit,
    private val onShare: (StudentExploreItem) -> Unit,
    private val onSave: (StudentExploreItem) -> Unit,
    private val onMore: (View, StudentExploreItem) -> Unit,
    private val onOrganization: (StudentExploreItem) -> Unit,
    private val onPhoto: (List<String>, Int) -> Unit
) : ListAdapter<StudentExploreItem, StudentExploreAdapter.Holder>(object : DiffUtil.ItemCallback<StudentExploreItem>() {
    override fun areItemsTheSame(a: StudentExploreItem, b: StudentExploreItem) = a.key == b.key
    override fun areContentsTheSame(a: StudentExploreItem, b: StudentExploreItem) = a == b
}) {
    var previewAction: ((StudentExploreItem) -> Unit)? = null
    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val requests = Glide.with(view)
        var photoCallback: ViewPager2.OnPageChangeCallback? = null
        var photoKey: String? = null
        var photoUrls = emptyList<String>()
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(LayoutInflater.from(parent.context)
        .inflate(if (previewAction == null) R.layout.item_student_explore_post else R.layout.item_student_home_feed_post, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        val root = holder.itemView
        val context = root.context
        val dp = root.resources.displayMetrics.density
        fun text(id: Int, value: String) = root.findViewById<TextView>(id).apply {
            text = value; visibility = if (value.isBlank()) View.GONE else View.VISIBLE
        }
        text(R.id.exploreAuthor, item.author)
        text(R.id.exploreMeta, listOf(item.role, item.time).filter(String::isNotBlank).joinToString(" · "))
        text(R.id.explorePostTitle, item.title)
        text(R.id.explorePostBody, item.body)
        text(R.id.exploreEventDetails, item.eventDetails)
        root.findViewById<TextView>(R.id.homeFeedReadMore)?.apply {
            visibility = if (item.body.isBlank()) View.GONE else View.VISIBLE
            setOnClickListener { previewAction?.invoke(item) }
        }
        val categoryColor = context.getColor(when (item.category) {
            ExploreCategory.EVENT -> R.color.home_blue
            ExploreCategory.UPDATE -> R.color.home_violet
            else -> R.color.home_orange
        })
        root.findViewById<TextView>(R.id.exploreCategory).apply {
            setText(when (item.category) { ExploreCategory.EVENT -> R.string.explore_event; ExploreCategory.UPDATE -> R.string.explore_update; else -> R.string.explore_announcement })
            setTextColor(when (item.category) { ExploreCategory.ANNOUNCEMENT -> 0xFF9D4100.toInt(); else -> categoryColor })
            background = GradientDrawable().apply { cornerRadius = 16 * dp; setColor((categoryColor and 0xFFFFFF) or 0x18000000) }
        }
        val initials = item.author.trim().split(Regex("\\s+")).filter(String::isNotEmpty).take(2).joinToString("") { it.take(1) }.uppercase()
        val avatar = root.findViewById<TextView>(R.id.exploreAvatar)
        avatar.text = initials
        val avatarColors = item.post?.let { post ->
            runCatching { intArrayOf(Color.parseColor(post.avatarColorStart), Color.parseColor(post.avatarColorEnd)) }.getOrNull()
        } ?: intArrayOf(context.getColor(R.color.home_blue), context.getColor(R.color.home_violet))
        avatar.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, avatarColors).apply { shape = GradientDrawable.OVAL }
        val image = root.findViewById<ImageView>(R.id.exploreAvatarImage)
        holder.requests.clear(image)
        image.visibility = if (item.avatarUrl.isBlank()) View.GONE else View.VISIBLE
        avatar.visibility = if (item.avatarUrl.isBlank()) View.VISIBLE else View.GONE
        if (item.avatarUrl.isNotBlank()) holder.requests.load(item.avatarUrl).placeholder(avatar.background).error(avatar.background).into(image)
        root.findViewById<View>(R.id.exploreAuthorLink).apply {
            val canOpen = item.organizationId.isNotBlank() && item.organizationId != "SUPER_ADMIN"
            isClickable = canOpen; isFocusable = canOpen
            setOnClickListener(if (canOpen) View.OnClickListener { onOrganization(item) } else null)
        }
        val like = root.findViewById<TextView>(R.id.exploreLike)
        val comment = root.findViewById<TextView>(R.id.exploreComment)
        listOf(like, comment).forEach { it.visibility = if (item.post == null) View.GONE else View.VISIBLE }
        item.post?.let { post ->
            like.text = java.text.NumberFormat.getIntegerInstance().format(post.likeCount.coerceAtLeast(0))
            like.contentDescription = context.resources.getQuantityString(if (post.likedByCurrentUser) R.plurals.explore_unlike else R.plurals.explore_like, post.likeCount, post.likeCount)
            like.isSelected = post.likedByCurrentUser
            val heart = ContextCompat.getDrawable(context, if (post.likedByCurrentUser) R.drawable.ic_heart_filled else R.drawable.ic_heart)?.mutate()
            heart?.setTint(if (post.likedByCurrentUser) 0xFFDC157C.toInt() else context.getColor(R.color.home_ink))
            heart?.setBounds(0, 0, (22 * dp).toInt(), (22 * dp).toInt())
            like.setCompoundDrawablesRelative(heart, null, null, null)
            like.isEnabled = item.likeReady && !item.likePending
            like.alpha = if (like.isEnabled) 1f else .45f
            like.setOnClickListener { onLike(item) }
            comment.text = java.text.NumberFormat.getIntegerInstance().format(post.commentCount.coerceAtLeast(0))
            comment.contentDescription = context.resources.getQuantityString(R.plurals.explore_comments, post.commentCount, post.commentCount)
            val bubble = ContextCompat.getDrawable(context, R.drawable.ic_comment)?.mutate()?.apply {
                setTint(context.getColor(R.color.home_ink)); setBounds(0, 0, (22 * dp).toInt(), (22 * dp).toInt())
            }
            comment.setCompoundDrawablesRelative(bubble, null, null, null)
            comment.setOnClickListener { onComment(item) }
            // Keep all actions reachable when text or real counters are very large.
            if (root.resources.configuration.fontScale >= 1.3f) {
                like.setCompoundDrawablesRelative(null, heart, null, null)
                comment.setCompoundDrawablesRelative(null, bubble, null, null)
            }
        }
        root.findViewById<ImageButton>(R.id.exploreBookmark).apply {
            setImageResource(if (item.saved) R.drawable.explore_bookmark_filled else R.drawable.explore_bookmark)
            contentDescription = context.getString(if (item.saved) R.string.explore_unsave else R.string.explore_save)
            isSelected = item.saved; setOnClickListener { onSave(item) }
            imageTintList = ColorStateList.valueOf(context.getColor(if (item.saved) R.color.home_violet else R.color.home_ink))
        }
        listOf(R.id.exploreShare, R.id.exploreMore).forEach { root.findViewById<ImageButton>(it).imageTintList = ColorStateList.valueOf(context.getColor(R.color.home_ink)) }
        root.findViewById<View>(R.id.exploreShare).setOnClickListener { onShare(item) }
        root.findViewById<View>(R.id.exploreMore).setOnClickListener { onMore(it, item) }
        val photos = root.findViewById<ViewPager2>(R.id.explorePostPhotos)
        val page = root.findViewById<TextView>(R.id.explorePhotoPage)
        photos.visibility = if (item.images.isEmpty()) View.GONE else View.VISIBLE
        page.visibility = if (item.images.size > 1) View.VISIBLE else View.GONE
        if (holder.photoKey != item.key || holder.photoUrls != item.images) {
            holder.photoCallback?.let(photos::unregisterOnPageChangeCallback)
            holder.photoKey = item.key; holder.photoUrls = item.images
            photos.adapter = StudentExplorePhotosAdapter(item.images) { index -> onPhoto(item.images, index) }.apply { cropPreview = previewAction != null }
            photos.setCurrentItem(0, false)
            holder.photoCallback = object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) { page.text = context.getString(R.string.explore_photos, position + 1, item.images.size) }
            }.also(photos::registerOnPageChangeCallback)
        }
        page.text = context.getString(R.string.explore_photos, photos.currentItem + 1, item.images.size)
    }

    override fun onViewRecycled(holder: Holder) {
        val photos = holder.itemView.findViewById<ViewPager2>(R.id.explorePostPhotos)
        holder.photoCallback?.let(photos::unregisterOnPageChangeCallback)
        holder.photoCallback = null; holder.photoKey = null; holder.photoUrls = emptyList(); photos.adapter = null
        val image = holder.itemView.findViewById<ImageView>(R.id.exploreAvatarImage)
        holder.requests.clear(image)
        super.onViewRecycled(holder)
    }
}
