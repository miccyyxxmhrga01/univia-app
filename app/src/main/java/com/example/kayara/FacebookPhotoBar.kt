package com.example.kayara

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.kayara.CoordinatorKit as K

/** The post a full-screen photo belongs to, and what its actions do. */
data class PhotoPost(
    val author: String, val time: String, val caption: String,
    val liked: Boolean, val likes: Int, val comments: Int,
    val onLike: () -> Unit, val onComment: () -> Unit, val onShare: () -> Unit
)

/** Lets a full-screen viewer opened from a feed find the post it shows, even after the viewer is recreated. */
interface PhotoPostHost { fun photoPost(key: String): PhotoPost? }

/**
 * Facebook's photo viewer (user request 2026-11-20: "when tapping the image it still shows comments like and share"):
 * the photo stays full screen on black and the post stays with it at the bottom: who posted it and when, the caption,
 * "♥ 12 · 3 comments" and Like / Comment / Share. Tapping the photo hides or shows the bar and the viewer's controls.
 */
internal object FacebookPhotoBar {
    private val ROSE = 0xFFE11D48.toInt()

    /** Adds the bar to [root] (bottom) and returns the tap handler for the photo pages. */
    fun attach(root: FrameLayout, post: PhotoPost, alsoToggle: List<View> = emptyList(), insetBottom: Boolean = true): () -> Unit {
        val c = root.context
        var liked = post.liked
        var likes = post.likes.coerceAtLeast(0)
        val soft = 0xD9FFFFFF.toInt()
        val bar = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xB3000000.toInt(), 0xE6000000.toInt()))
            setPadding(K.dp(c, 16), K.dp(c, 56), K.dp(c, 16), K.dp(c, 8))
            // Taps on the bar never reach the photo underneath.
            isClickable = true
        }
        bar.addView(K.text(c, post.author.ifBlank { "Post" }, 15f, 1, Color.WHITE).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setCompoundDrawablesRelative(null, null, PostCardStyle.verified(c, 14), null); compoundDrawablePadding = K.dp(c, 6)
        }, LinearLayout.LayoutParams(-2, -2))
        if (post.time.isNotBlank()) bar.addView(K.text(c, post.time, 12f, 0, 0xB3FFFFFF.toInt()), LinearLayout.LayoutParams(-2, -2).apply { topMargin = K.dp(c, 2) })
        if (post.caption.isNotBlank()) bar.addView(K.text(c, post.caption, 14f, 0, Color.WHITE).apply {
            maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(K.dp(c, 2).toFloat(), 1f)
            contentDescription = post.caption
            // Like Facebook, a long caption opens in place when tapped.
            setOnClickListener { maxLines = if (maxLines == 3) Int.MAX_VALUE else 3 }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 8) })

        // "♥ 12" on the left, "3 comments" on the right, then a hairline and the actions.
        val summary = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val heartCount = K.text(c, "", 13f, 0, soft).apply { gravity = Gravity.CENTER_VERTICAL; compoundDrawablePadding = K.dp(c, 6) }
        val commentCount = K.text(c, "", 13f, 0, soft).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        summary.addView(heartCount, LinearLayout.LayoutParams(0, -2, 1f))
        summary.addView(commentCount, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 12) })
        bar.addView(View(c).apply { setBackgroundColor(0x40FFFFFF) }, LinearLayout.LayoutParams(-1, maxOf(1, K.dp(c, 1))).apply { topMargin = K.dp(c, 10) })
        val actions = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        bar.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 2) })

        fun action(icon: Int, label: String, run: () -> Unit): Pair<ImageView, TextView> {
            val image = ImageView(c).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(Color.WHITE); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
            val text = K.text(c, label, 13f, 1, Color.WHITE).apply { maxLines = 1; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
            actions.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; minimumHeight = K.dp(c, 48)
                background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = K.dp(c, 10).toFloat() })
                isClickable = true; isFocusable = true; contentDescription = label
                addView(image, LinearLayout.LayoutParams(K.dp(c, 20), K.dp(c, 20)))
                addView(text, LinearLayout.LayoutParams(-2, -2).apply { marginStart = K.dp(c, 6) })
                setOnClickListener { run() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            return image to text
        }

        lateinit var like: Pair<ImageView, TextView>
        fun render() {
            val number = java.text.NumberFormat.getIntegerInstance()
            heartCount.text = if (likes > 0) number.format(likes) else ""
            val heart = if (likes > 0) c.getDrawable(R.drawable.co_ic_heart_fill)?.mutate()?.apply { setTint(ROSE); setBounds(0, 0, K.dp(c, 15), K.dp(c, 15)) } else null
            heartCount.setCompoundDrawablesRelative(heart, null, null, null)
            heartCount.contentDescription = if (likes > 0) "$likes likes" else null
            commentCount.text = when (post.comments) { 0 -> ""; 1 -> "1 comment"; else -> "${number.format(post.comments)} comments" }
            summary.visibility = if (likes > 0 || post.comments > 0) View.VISIBLE else View.GONE
            val (icon, label) = like
            icon.setImageResource(if (liked) R.drawable.co_ic_heart_fill else R.drawable.co_ic_heart)
            icon.imageTintList = ColorStateList.valueOf(if (liked) ROSE else Color.WHITE)
            label.setTextColor(if (liked) ROSE else Color.WHITE)
            (icon.parent as? View)?.contentDescription = if (liked) "Unlike. $likes likes" else "Like. $likes likes"
        }
        like = action(R.drawable.co_ic_heart, "Like") {
            // Shown at once, like Facebook; the feed saves it and corrects the count if the save fails.
            liked = !liked; likes = (likes + if (liked) 1 else -1).coerceAtLeast(0); render()
            if (liked && StudentPremiumUi.motionEnabled(c)) like.first.apply {
                animate().cancel(); scaleX = .7f; scaleY = .7f
                animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
            }
            post.onLike()
        }
        action(R.drawable.co_ic_message, "Comment") { post.onComment() }
        action(R.drawable.co_ic_share, "Share") { post.onShare() }
        render()

        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        if (insetBottom) ViewCompat.setOnApplyWindowInsetsListener(bar) { view, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, K.dp(c, 8) + bottom)
            insets
        }

        var shown = true
        var hidden = emptyList<View>()
        return {
            shown = !shown
            if (!shown) hidden = (alsoToggle + bar).filter { it.visibility == View.VISIBLE }
            hidden.forEach { view ->
                view.animate().cancel()
                if (shown) { view.visibility = View.VISIBLE; view.animate().alpha(1f).setDuration(160).start() }
                else view.animate().alpha(0f).setDuration(160).withEndAction { view.visibility = View.INVISIBLE }.start()
            }
        }
    }

    /** The bar for a FeedAdapter photo post, built from what its card shows. */
    fun fromCard(author: CharSequence?, time: CharSequence?, caption: CharSequence?, post: FeedPostModel,
                 onLike: () -> Unit, onComment: () -> Unit, onShare: () -> Unit) = PhotoPost(
        author?.toString().orEmpty(), time?.toString().orEmpty(), caption?.toString().orEmpty(),
        post.likedByCurrentUser, post.likeCount, post.commentCount, onLike, onComment, onShare)

    /** The bar for a Home / Campus feed item. */
    fun fromItem(item: StudentExploreItem, onLike: () -> Unit, onComment: () -> Unit, onShare: () -> Unit) = PhotoPost(
        item.author, item.time, listOf(item.title, item.body).filter { it.isNotBlank() }.distinct().joinToString("\n"),
        item.post?.likedByCurrentUser == true, item.post?.likeCount ?: 0, item.post?.commentCount ?: 0, onLike, onComment, onShare)
}
