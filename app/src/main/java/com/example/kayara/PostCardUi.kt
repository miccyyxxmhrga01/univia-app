package com.example.kayara

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.example.kayara.CoordinatorKit as K

/**
 * Organization post cards, following the user's design (2026-11-17): the organization name with a verified
 * check, "time · type" under it (plus Pinned), the photo in a rounded frame with an Expand button, and compact
 * Like / Comment / Share actions. FeedAdapter keeps its view ids and listeners; this restyles views once per
 * card and binds the per-post parts. View counts are not shown: the server only lets viewers change likes and
 * comments, so counting views needs a database change.
 */
internal object PostCardStyle {
    private const val TAG_META = "post.card.meta"
    private const val TAG_BADGE = "post.card.badge"
    private const val TAG_PIN = "post.card.pinned"
    private const val TAG_EXPAND = "post.card.expand"
    private val ROSE = 0xFFE11D48.toInt()

    /** The violet verified check: posts come only from approved organizations and the Coordinator. */
    fun verified(c: Context, sizeDp: Int): Drawable {
        val size = K.dp(c, sizeDp)
        val circle = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF6D28D9.toInt()) }
        val check = c.getDrawable(R.drawable.co_ic_check)!!.mutate().apply { setTint(Color.WHITE) }
        val inset = (size * .2f).toInt()
        return LayerDrawable(arrayOf(circle, InsetDrawable(check, inset))).apply { setBounds(0, 0, size, size) }
    }

    fun apply(card: View) {
        if (card.getTag(R.id.postCardStyled) == true) return
        card.setTag(R.id.postCardStyled, true)
        val c = card.context
        val ink = c.getColor(R.color.co_ink)
        val muted = c.getColor(R.color.co_ink_secondary)
        // Facebook layout (user request 2026-11-19): white card, full-width photos, counts line, spread actions.
        FacebookFeed.styleCard(card)

        card.findViewById<TextView>(R.id.tvPosterName)?.apply {
            setTextColor(c.getColor(R.color.co_deep)); textSize = 15f; typeface = ResourcesCompat.getFont(c, R.font.poppins_semibold)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setCompoundDrawablesRelative(null, null, verified(c, 16), null); compoundDrawablePadding = K.dp(c, 6)
        }
        // "1 day ago · [Announcement]  [Pinned]" under the name.
        card.findViewById<TextView>(R.id.tvTimeAgo)?.let { time ->
            time.setTextColor(muted); time.textSize = 12f
            val parent = time.parent as? LinearLayout ?: return@let
            val index = parent.indexOfChild(time)
            parent.removeView(time)
            val meta = MetaFlow(c).apply { tag = TAG_META }
            meta.addView(time)
            meta.addView(K.secondary(c, "·", 12f).apply { tag = MetaFlow.SEPARATOR }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = K.dp(c, 6); marginEnd = K.dp(c, 6) })
            val badge = card.findViewById<TextView>(R.id.tvAudienceBadge)?.also { (it.parent as? ViewGroup)?.removeView(it) } ?: TextView(c)
            badge.tag = TAG_BADGE; styleBadge(badge)
            meta.addView(badge, LinearLayout.LayoutParams(-2, -2))
            meta.addView(K.text(c, K.withIcon(c, R.drawable.co_ic_pin, c.getColor(R.color.co_violet), "Pinned", 11.5f), 11.5f, 1, c.getColor(R.color.co_violet)).apply {
                tag = TAG_PIN; visibility = View.GONE
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = K.dp(c, 8) })
            parent.addView(meta, index, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 3) })
        }
        card.findViewById<ImageView>(R.id.btnPostMenu)?.apply {
            setImageResource(R.drawable.co_ic_more); imageTintList = ColorStateList.valueOf(muted); contentDescription = "Post options"
            // Same 48dp target, moved into the header's end padding so the name column gains the space.
            (layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.marginEnd = -K.dp(c, 8); layoutParams = it }
        }
        listOf(R.id.tvTextContent, R.id.tvCaption).forEach { id ->
            card.findViewById<TextView>(id)?.apply { setTextColor(ink); textSize = 14.5f; setLineSpacing(K.dp(c, 3).toFloat(), 1f) }
        }
        card.findViewById<TextView>(R.id.tvSeeMore)?.setTextColor(c.getColor(R.color.co_violet))
        dividers(card, c.getColor(R.color.co_line))
        framePhotos(card)

        // Compact actions on the left: heart, comments, Share.
        listOf(R.id.btnLike to R.drawable.co_ic_heart, R.id.btnComment to R.drawable.co_ic_message, R.id.btnShare to R.drawable.co_ic_share).forEach { (id, icon) ->
            val action = card.findViewById<LinearLayout>(id) ?: return@forEach
            (action.getChildAt(0) as? ImageView)?.apply {
                setImageResource(icon); imageTintList = ColorStateList.valueOf(muted)
                layoutParams = layoutParams.apply { width = K.dp(c, 20); height = K.dp(c, 20) }
            }
            (action.getChildAt(1) as? TextView)?.apply {
                setTextColor(muted); textSize = 13f; typeface = ResourcesCompat.getFont(c, R.font.poppins_semibold)
                (layoutParams as? ViewGroup.MarginLayoutParams)?.marginStart = K.dp(c, 6)
            }
            // Thirds of the card: tight padding and one-line words so "Comment" never wraps.
            action.setPadding(K.dp(c, 2), 0, K.dp(c, 2), 0)
            (action.getChildAt(1) as? TextView)?.apply { maxLines = 1; isSingleLine = true; (layoutParams as? ViewGroup.MarginLayoutParams)?.marginStart = K.dp(c, 5) }
            CoordinatorUi.interactive(action, 14)
        }
        val actions = listOfNotNull(card.findViewById<View>(R.id.btnLike), card.findViewById<View>(R.id.btnComment), card.findViewById<View>(R.id.btnShare))
        FacebookFeed.spread(actions)
        // "♥ 12 · 3 comments" above the actions (and above their divider when there is one).
        (actions.firstOrNull()?.parent as? View)?.let { row ->
            val parent = row.parent as? ViewGroup
            val before = parent?.getChildAt(parent.indexOfChild(row) - 1)
            FacebookFeed.summary(if (before != null && before.javaClass == View::class.java) before else row)
        }
        // Shares are not counted, so the action is labelled instead of showing a permanent 0.
        card.findViewById<TextView>(R.id.tvShareCount)?.text = "Share"
    }

    /** The photo carousel sits in a rounded frame with an Expand button. */
    private fun framePhotos(card: View) {
        val pager = card.findViewById<View>(R.id.photoViewPager) ?: return
        val parent = pager.parent as? LinearLayout ?: return
        val c = card.context
        val index = parent.indexOfChild(pager)
        val height = pager.layoutParams.height
        parent.removeView(pager)
        pager.background = null
        // Facebook layout: the photo runs edge to edge across the card (the column's side padding is cancelled);
        // tap it to open the viewer, pinch to zoom.
        parent.clipToPadding = false
        val frame = FrameLayout(c).apply { setBackgroundColor(0xFFF3F1F6.toInt()) }
        frame.addView(pager, FrameLayout.LayoutParams(-1, height))
        parent.addView(frame, index, LinearLayout.LayoutParams(-1, -2).apply { setMargins(-parent.paddingStart, K.dp(c, 10), -parent.paddingEnd, 0) })
    }

    /** Per post: the type pill, the Pinned label and the Expand button. */
    fun bind(card: View, post: FeedPostModel) {
        val c = card.context
        card.findViewWithTag<TextView>(TAG_BADGE)?.let { badge ->
            val kind = StudentExploreFilter.category(post.category, post.posterRole, post.organizationId)
            val (label, icon, colors) = when (kind) {
                ExploreCategory.EVENT -> Triple("Event", R.drawable.co_ic_calendar, 0xFFE1ECFA.toInt() to 0xFF1558BB.toInt())
                ExploreCategory.UPDATE -> Triple("Update", R.drawable.home_layers, 0xFFDFF1E8.toInt() to 0xFF276653.toInt())
                else -> Triple("Announcement", R.drawable.co_ic_megaphone, 0xFFFFF0D6.toInt() to 0xFF9A3412.toInt())
            }
            badge.text = label
            badge.setTextColor(colors.second)
            badge.background = GradientDrawable().apply { setColor(colors.first); cornerRadius = K.dp(c, 999).toFloat() }
            val glyph = c.getDrawable(icon)?.mutate()?.apply { setTint(colors.second); setBounds(0, 0, K.dp(c, 11), K.dp(c, 11)) }
            badge.setCompoundDrawablesRelative(glyph, null, null, null)
            badge.compoundDrawablePadding = K.dp(c, 4)
            badge.contentDescription = "$label post"
        }
        card.findViewWithTag<View>(TAG_PIN)?.visibility = if (post.pinned) View.VISIBLE else View.GONE
        // Facebook layout: the actions say what they do; the counts sit on the line above them.
        (card.findViewById<LinearLayout>(R.id.btnLike)?.getChildAt(1) as? TextView)?.text = "Like"
        (card.findViewById<LinearLayout>(R.id.btnComment)?.getChildAt(1) as? TextView)?.text = "Comment"
        card.findViewById<View>(R.id.btnLike)?.contentDescription = "Like. ${post.likeCount} likes"
        card.findViewById<View>(R.id.btnComment)?.contentDescription = "Comment. ${post.commentCount} comments"
        FacebookFeed.bindSummary(card.findViewWithTag("fb.summary"), post.likeCount, post.commentCount)
        card.findViewWithTag<View>(TAG_EXPAND)?.let { expand ->
            val photos = post.imageUrls.filter { it.isNotBlank() }
            expand.visibility = if (photos.isEmpty()) View.GONE else View.VISIBLE
            expand.setOnClickListener {
                val pager = card.findViewById<ViewPager2>(R.id.photoViewPager)
                PhotoViewer.show(c, photos, pager?.currentItem ?: 0)
            }
        }
    }

    /** Liked: a filled rose heart and count, with a small pop when it changes to liked. */
    fun heart(heart: ImageView, liked: Boolean) {
        val c = heart.context
        val was = heart.getTag(R.id.postHeartLiked) as? Boolean
        heart.setTag(R.id.postHeartLiked, liked)
        heart.clearColorFilter()
        heart.setImageResource(if (liked) R.drawable.co_ic_heart_fill else R.drawable.co_ic_heart)
        val color = if (liked) ROSE else c.getColor(R.color.co_ink_secondary)
        heart.imageTintList = ColorStateList.valueOf(color)
        ((heart.parent as? ViewGroup)?.getChildAt(1) as? TextView)?.setTextColor(color)
        heart.contentDescription = if (liked) "Unlike" else "Like"
        if (liked && was == false && StudentPremiumUi.motionEnabled(c)) {
            heart.animate().cancel(); heart.scaleX = .7f; heart.scaleY = .7f
            heart.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
        }
    }

    private fun styleBadge(badge: TextView) {
        val c = badge.context
        badge.textSize = 11f; badge.isAllCaps = false; badge.typeface = ResourcesCompat.getFont(c, R.font.poppins_semibold)
        badge.setPadding(K.dp(c, 8), K.dp(c, 3), K.dp(c, 9), K.dp(c, 3)); badge.gravity = Gravity.CENTER_VERTICAL
        badge.isSingleLine = true; badge.ellipsize = android.text.TextUtils.TruncateAt.END
        (badge.layoutParams as? ViewGroup.MarginLayoutParams)?.setMargins(0, 0, 0, 0)
    }

    private fun dividers(view: View, color: Int) {
        if (view.javaClass == View::class.java && view.background is ColorDrawable) view.setBackgroundColor(color)
        if (view is ViewGroup) for (i in 0 until view.childCount) dividers(view.getChildAt(i), color)
    }
}

/**
 * The "time · type · Pinned" row. Items stay on one line while they fit; an item that doesn't fit moves to
 * the next line whole instead of being cut to "Announcem…", and a "·" left at the end of a line is dropped.
 * Children are vertically centred in their line; an item wider than the row still ellipsizes.
 */
internal class MetaFlow(context: Context) : ViewGroup(context) {
    companion object { const val SEPARATOR = "post.card.meta.separator" }
    private val lineGap = K.dp(context, 4)
    private val frames = HashMap<View, IntArray>()

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val limit = if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
            else MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight
        val items = (0 until childCount).map(::getChildAt).filter { it.visibility != GONE }
        items.forEach { child ->
            val lp = child.layoutParams as MarginLayoutParams
            child.measure(getChildMeasureSpec(widthSpec, paddingLeft + paddingRight + lp.marginStart + lp.marginEnd, lp.width),
                getChildMeasureSpec(heightSpec, paddingTop + paddingBottom, lp.height))
        }
        fun span(v: View) = (v.layoutParams as MarginLayoutParams).let { it.marginStart + v.measuredWidth + it.marginEnd }
        val lines = ArrayList<MutableList<View>>()
        var line = ArrayList<View>(); var x = 0; var breakNext = false
        frames.clear()
        items.forEachIndexed { i, child ->
            if (child.tag == SEPARATOR) {
                val next = items.getOrNull(i + 1)
                // Keep "·" only together with the item after it; otherwise drop it and start that item on a new line.
                if (line.isEmpty() || next == null || x + span(child) + span(next) > limit) {
                    frames[child] = IntArray(4); breakNext = line.isNotEmpty(); return@forEachIndexed
                }
            }
            if (line.isNotEmpty() && (breakNext || x + span(child) > limit)) { lines += line; line = ArrayList(); x = 0 }
            breakNext = false
            // The first item of a line ignores its start margin (see onLayout).
            x += span(child) - if (line.isEmpty()) (child.layoutParams as MarginLayoutParams).marginStart else 0
            line += child
        }
        if (line.isNotEmpty()) lines += line

        var y = paddingTop; var widest = 0
        lines.forEach { row ->
            val height = row.maxOf { it.measuredHeight + (it.layoutParams as MarginLayoutParams).let { lp -> lp.topMargin + lp.bottomMargin } }
            var left = 0
            row.forEachIndexed { index, child ->
                val lp = child.layoutParams as MarginLayoutParams
                if (index > 0) left += lp.marginStart
                val top = y + (height - child.measuredHeight) / 2
                frames[child] = intArrayOf(left, top, child.measuredWidth, child.measuredHeight)
                left += child.measuredWidth + lp.marginEnd
            }
            widest = maxOf(widest, left)
            y += height + lineGap
        }
        if (lines.isNotEmpty()) y -= lineGap
        val width = if (MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(widthSpec)
            else minOf(widest, limit) + paddingLeft + paddingRight
        setMeasuredDimension(width, resolveSize(y + paddingBottom, heightSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val f = frames[child] ?: continue
            if (f[2] == 0 && f[3] == 0) { child.layout(0, 0, 0, 0); continue }
            val left = if (rtl) width - paddingRight - f[0] - f[2] else paddingLeft + f[0]
            child.layout(left, f[1], left + f[2], f[1] + f[3])
        }
    }

    override fun checkLayoutParams(p: LayoutParams?) = p is MarginLayoutParams
    override fun generateDefaultLayoutParams(): LayoutParams = MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(attrs: android.util.AttributeSet?): LayoutParams = MarginLayoutParams(context, attrs)
    override fun generateLayoutParams(p: LayoutParams?): LayoutParams = MarginLayoutParams(p)
}

/** The "⋯" dropdown under the button (user's design): icon rows, a divider, and Delete in rose. */
internal object PostMenuPopup {
    data class Item(val icon: Int, val label: String, val danger: Boolean = false, val dividerBefore: Boolean = false, val run: () -> Unit)

    fun show(anchor: View, items: List<Item>) {
        val c = anchor.context
        val width = K.dp(c, 232)
        val box = K.column(c).apply { setPadding(K.dp(c, 6), K.dp(c, 6), K.dp(c, 6), K.dp(c, 6)) }
        val popup = PopupWindow(box, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true; elevation = K.dp(c, 14).toFloat()
            setBackgroundDrawable(GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFCFFFFFF.toInt(), 0xFCF8F4FE.toInt())).apply {
                cornerRadius = K.dp(c, 18).toFloat(); setStroke(K.dp(c, 1), 0xFFE4D9F2.toInt())
            })
        }
        items.forEach { item ->
            if (item.dividerBefore) box.addView(View(c).apply { setBackgroundColor(c.getColor(R.color.co_line)) },
                LinearLayout.LayoutParams(-1, maxOf(1, K.dp(c, 1))).apply { setMargins(K.dp(c, 10), K.dp(c, 4), K.dp(c, 10), K.dp(c, 4)) })
            val color = if (item.danger) 0xFFE11D48.toInt() else c.getColor(R.color.co_deep)
            box.addView(K.hRow(c).apply {
                minimumHeight = K.dp(c, 48); setPadding(K.dp(c, 12), 0, K.dp(c, 14), 0)
                addView(K.icon(c, item.icon, color, 18), LinearLayout.LayoutParams(K.dp(c, 18), K.dp(c, 18)))
                addView(K.text(c, item.label, 14f, 1, color), LinearLayout.LayoutParams(-2, -2).apply { marginStart = K.dp(c, 12) })
                contentDescription = item.label; isClickable = true; isFocusable = true
                setOnClickListener { popup.dismiss(); item.run() }
                CoordinatorUi.interactive(this, 12)
            }, LinearLayout.LayoutParams(-1, -2))
        }
        popup.showAsDropDown(anchor, anchor.width - width, -K.dp(c, 6))
    }
}

/** Full-screen photos from a post: swipe between them, page count, close; with [post], Facebook's bar of the post's actions. */
internal object PhotoViewer {
    fun show(c: Context, urls: List<String>, start: Int, post: PhotoPost? = null) {
        if (urls.isEmpty()) return
        val dialog = Dialog(c, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(c).apply { setBackgroundColor(Color.BLACK) }
        val pages = Pages(urls)
        val pager = ViewPager2(c).apply { adapter = pages; setCurrentItem(start.coerceIn(0, urls.size - 1), false) }
        root.addView(pager, FrameLayout.LayoutParams(-1, -1))
        val counter = K.text(c, "", 13f, 1, Color.WHITE).apply { visibility = if (urls.size > 1) View.VISIBLE else View.GONE }
        root.addView(counter, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = K.dp(c, 28) })
        fun count(position: Int) { counter.text = "${position + 1} / ${urls.size}" }
        count(pager.currentItem)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() { override fun onPageSelected(position: Int) = count(position) })
        val close = ImageView(c).apply {
            setImageResource(R.drawable.co_ic_close); imageTintList = ColorStateList.valueOf(Color.WHITE)
            setPadding(K.dp(c, 12), K.dp(c, 12), K.dp(c, 12), K.dp(c, 12))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
            contentDescription = "Close"; isClickable = true; isFocusable = true; setOnClickListener { dialog.dismiss() }
        }
        root.addView(close, FrameLayout.LayoutParams(K.dp(c, 48), K.dp(c, 48), Gravity.TOP or Gravity.END).apply { setMargins(0, K.dp(c, 16), K.dp(c, 16), 0) })
        post?.let { pages.onTap = FacebookPhotoBar.attach(root, it, listOf(close, counter)) }
        // Black reaches into the camera cutout; Close and the counter stay below it.
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val top = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout()).top
            (close.layoutParams as FrameLayout.LayoutParams).topMargin = top + K.dp(c, 16)
            (counter.layoutParams as FrameLayout.LayoutParams).topMargin = top + K.dp(c, 28)
            close.requestLayout(); counter.requestLayout()
            insets
        }
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) attributes = attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        dialog.show()
    }

    /** Black, whole-photo pages (the feed carousel's pages keep the card's light background). */
    private class Pages(private val urls: List<String>) : androidx.recyclerview.widget.RecyclerView.Adapter<Pages.Holder>() {
        var onTap: (() -> Unit)? = null
        class Holder(val image: ImageView) : androidx.recyclerview.widget.RecyclerView.ViewHolder(image)
        override fun getItemCount() = urls.size
        // Pinch or double-tap to zoom, drag to look around; swipe sideways at normal size for the next photo.
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(ZoomableImageView(parent.context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(Color.BLACK); contentDescription = "Post photo"
        })
        override fun onBindViewHolder(holder: Holder, position: Int) {
            com.bumptech.glide.Glide.with(holder.image).load(urls[position]).fitCenter().into(holder.image)
            holder.image.contentDescription = "Post photo ${position + 1} of ${urls.size}"
            holder.image.setOnClickListener(onTap?.let { tap -> View.OnClickListener { tap() } })
        }
    }
}

/** Rounded bottom sheet used by the share sheet. */
internal object PostSheets {
    fun base(c: Context): Pair<BottomSheetDialog, LinearLayout> {
        val dialog = BottomSheetDialog(c)
        val sheet = K.column(c).apply {
            setPadding(K.dp(c, 20), K.dp(c, 10), K.dp(c, 20), K.dp(c, 22))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.WHITE, 0xFFF7F2FC.toInt())).apply {
                val r = K.dp(c, 28).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        sheet.addView(View(c).apply { background = GradientDrawable().apply { setColor(0xFFCFC2DF.toInt()); cornerRadius = K.dp(c, 2).toFloat() } },
            LinearLayout.LayoutParams(K.dp(c, 40), K.dp(c, 4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = K.dp(c, 16) })
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED; dialog.behavior.skipCollapsed = true
        }
        return dialog to sheet
    }

    fun title(sheet: LinearLayout, title: String) =
        K.add(sheet, K.text(sheet.context, title, 17f, 1, sheet.context.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, 12)

    /** A compact preview of the post: who posted it and the first lines of its text. */
    fun snippet(sheet: LinearLayout, name: String, text: String) {
        val c = sheet.context
        val card = K.hRow(c).apply {
            gravity = Gravity.TOP; background = K.surface(c, CoordinatorSurface.RECESSED, 16f)
            setPadding(K.dp(c, 12), K.dp(c, 10), K.dp(c, 12), K.dp(c, 10))
        }
        card.addView(K.monogram(c, initials(name), K.orgColor(name), 36))
        val copy = K.column(c)
        copy.addView(K.text(c, name.ifBlank { "Post" }, 13f, 1, c.getColor(R.color.co_deep)))
        copy.addView(K.secondary(c, text.ifBlank { "Photo post" }, 12f).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        card.addView(copy, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = K.dp(c, 10) })
        K.add(sheet, card, 14)
    }

    fun initials(name: String) = name.split(Regex("\\s+")).filter { it.isNotBlank() && it.lowercase() !in setOf("of", "and", "the", "&") }
        .take(3).joinToString("") { it.take(1) }.uppercase().ifBlank { "U" }

    fun copy(c: Context, text: String) {
        (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Univia post", text))
        // Android 13+ shows its own copied confirmation.
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(c, "Copied", Toast.LENGTH_SHORT).show()
    }
}
