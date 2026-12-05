package com.example.kayara

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.TextView
import androidx.viewpager2.widget.ViewPager2
import com.example.kayara.CoordinatorKit as K

/**
 * Feed posts in the Facebook layout (user request 2026-11-19), shared by every post list (Campus feed, Home
 * preview, organization and Coordinator posts): a white card with a hairline edge, full-width photos that swipe
 * with Instagram dots, a "♥ 12 · 3 comments" line, then Like / Comment / Share spread across the card.
 */
internal object FacebookFeed {
    private const val TAG_SUMMARY = "fb.summary"
    private const val TAG_DOTS = "fb.dots"
    private val ROSE = 0xFFE11D48.toInt()

    fun card(c: Context): Drawable = GradientDrawable().apply {
        setColor(0xFFFFFFFF.toInt()); cornerRadius = K.dp(c, 16).toFloat(); setStroke(K.dp(c, 1), 0xFFE7E2EE.toInt())
    }

    /** White card that clips full-width photos to its rounded corners. */
    fun styleCard(card: View) {
        card.background = card(card.context)
        card.outlineProvider = ViewOutlineProvider.BACKGROUND; card.clipToOutline = true; card.elevation = 0f
    }

    /** The count line, inserted once just above [anchor] (the actions row or its divider). */
    fun summary(anchor: View): LinearLayout? {
        val parent = anchor.parent as? LinearLayout ?: return null
        parent.findViewWithTag<LinearLayout>(TAG_SUMMARY)?.let { return it }
        val c = anchor.context
        val row = K.hRow(c).apply { tag = TAG_SUMMARY; setPadding(K.dp(c, 14), K.dp(c, 8), K.dp(c, 14), K.dp(c, 2)); visibility = View.GONE }
        val likes = K.secondary(c, "", 12.5f).apply {
            val heart = c.getDrawable(R.drawable.co_ic_heart_fill)!!.mutate().apply { setTint(0xFFFFFFFF.toInt()) }
            val badge = android.graphics.drawable.LayerDrawable(arrayOf(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ROSE) },
                android.graphics.drawable.InsetDrawable(heart, K.dp(c, 3)))).apply { setBounds(0, 0, K.dp(c, 18), K.dp(c, 18)) }
            setCompoundDrawablesRelative(badge, null, null, null); compoundDrawablePadding = K.dp(c, 6)
        }
        row.addView(likes, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(K.secondary(c, "", 12.5f).apply { gravity = Gravity.END })
        parent.addView(row, parent.indexOfChild(anchor), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }

    fun bindSummary(row: LinearLayout?, likes: Int, comments: Int) {
        row ?: return
        val l = row.getChildAt(0) as TextView; val r = row.getChildAt(1) as TextView
        l.text = if (likes > 0) java.text.NumberFormat.getIntegerInstance().format(likes) else ""
        l.visibility = if (likes > 0) View.VISIBLE else View.INVISIBLE
        r.text = when { comments <= 0 -> ""; comments == 1 -> "1 comment"; else -> "${java.text.NumberFormat.getIntegerInstance().format(comments)} comments" }
        row.visibility = if (likes > 0 || comments > 0) View.VISIBLE else View.GONE
        row.contentDescription = listOfNotNull(if (likes > 0) "$likes likes" else null, r.text.toString().ifBlank { null }).joinToString(", ")
    }

    /** Like / Comment / Share share the card width equally, icon and word centred in each. */
    fun spread(actions: List<View>) {
        actions.forEach { action ->
            (action.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.width = 0; lp.weight = 1f; lp.marginStart = 0; lp.marginEnd = 0; action.layoutParams = lp
            }
            (action as? LinearLayout)?.gravity = Gravity.CENTER
            (action as? TextView)?.gravity = Gravity.CENTER
        }
        (actions.firstOrNull()?.parent as? LinearLayout)?.apply { setPadding(K.dp(context, 4), paddingTop, K.dp(context, 4), paddingBottom) }
    }

    /** Instagram dots under a photo pager (one per photo, the current one violet); hidden for a single photo. */
    fun dots(pager: ViewPager2, count: Int, current: Int) {
        val parent = pager.parent as? ViewGroup ?: return
        val c = pager.context
        val host = (parent.findViewWithTag<LinearLayout>(TAG_DOTS) ?: K.hRow(c).apply {
            tag = TAG_DOTS; gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            val index = parent.indexOfChild(pager) + 1
            if (parent is LinearLayout) parent.addView(this, index, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, K.dp(c, 18)).apply { topMargin = K.dp(c, 6) })
            else parent.addView(this, index)
        })
        host.visibility = if (count > 1) View.VISIBLE else View.GONE
        if (host.childCount != count) { host.removeAllViews(); repeat(count) { host.addView(View(c), LinearLayout.LayoutParams(K.dp(c, 6), K.dp(c, 6)).apply { marginStart = K.dp(c, 3); marginEnd = K.dp(c, 3) }) } }
        for (i in 0 until host.childCount) host.getChildAt(i).background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(if (i == current) c.getColor(R.color.co_violet) else 0xFFD6CEE3.toInt())
        }
    }
}
