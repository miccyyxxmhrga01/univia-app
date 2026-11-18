package com.example.kayara

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A sibling glass lens slides between destinations independently of fragment layout. It only
 * animates view properties (translation, scale, alpha), so no layout pass runs per frame.
 */
class StudentGlassNavigation @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    // 12dp, not a capsule: the label sits ~8dp above the pill's bottom edge, where a 22dp corner
    // curved ~5dp inwards and cut the ends of the widest name ("Documents") onto the white glass.
    private var lens = StudentGlassDrawable(resources, StudentGlassDrawable.NAV_INDICATOR, PILL_RADIUS_DP)

    /** Coordinator docks show the selected tab pressed into the glass instead of the brand gradient bead. */
    var recessedSelection = false
        set(value) {
            if (field == value) return
            field = value
            lens = StudentGlassDrawable(resources, if (value) StudentGlassDrawable.NAV_RECESSED else StudentGlassDrawable.NAV_INDICATOR, PILL_RADIUS_DP)
            indicator()
        }
    /**
     * President dock (UniviaGlass): no sliding lens; the selected tab's icon rises out of the bar as a violet orb
     * (StudentNavItem lifts it, OrganizationWorkspaceNavigation styles it). Labels stay on every tab.
     */
    var raisedSelection = false
        set(value) {
            if (field == value) return
            field = value
            indicator()?.alpha = 0f
            (0 until childCount).forEach { getChildAt(it)?.refreshDrawableState() }
        }
    private var slide: ValueAnimator? = null
    private var selectedPosition = -1
    private var targetX = Float.NaN
    private var targetY = Float.NaN
    private var baseX = Int.MIN_VALUE
    private var baseY = Int.MIN_VALUE

    init { clipChildren = false; clipToPadding = false }

    private fun indicator(): View? = (parent as? ViewGroup)?.findViewById<View>(R.id.studentDockIndicator)?.also {
        if (it.background !== lens) it.background = lens
    }

    fun updateSelection(position: Int, animate: Boolean = true) {
        val selectionChanged = selectedPosition != position
        selectedPosition = position
        val indicator = indicator() ?: return
        if (raisedSelection) { indicator.animate().cancel(); slide?.cancel(); slide = null; indicator.alpha = 0f; return }
        val target = getChildAt(position)
        if (target == null) {
            if (selectionChanged || !animate) move(indicator, indicator.translationX, indicator.translationY, 0f, animate)
            return
        }
        if (target.width == 0 || target.height == 0) return
        val x = (left + target.left - indicator.left).toFloat()
        val y = (top + target.top - indicator.top).toFloat()
        val resize = indicator.width != target.width || indicator.height != target.height
        val reflow = !selectionChanged && (targetX != x || targetY != y || baseX != indicator.left || baseY != indicator.top)
        if (!selectionChanged && !resize && !reflow && animate) return
        // Tabs of different widths (compact phones): the visible pill morphs to the new width as it
        // travels instead of jumping, by starting the resized view scaled back to its old size.
        val morph = resize && selectionChanged && animate && indicator.alpha > 0f && indicator.width > 0 && indicator.height > 0
        if (resize) {
            val oldWidth = indicator.width; val oldHeight = indicator.height
            indicator.layoutParams = indicator.layoutParams.apply { width = target.width; height = target.height }
            // The overlay is laid out before this row. Size it now, including the first frame.
            indicator.measure(MeasureSpec.makeMeasureSpec(target.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(target.height, MeasureSpec.EXACTLY))
            indicator.layout(indicator.left, indicator.top, indicator.left + target.width, indicator.top + target.height)
            if (morph) {
                // Same visible size and centre as before the resize (the pivot is the view's centre).
                indicator.scaleX *= oldWidth / target.width.toFloat()
                indicator.scaleY *= oldHeight / target.height.toFloat()
                indicator.translationX += (oldWidth - target.width) / 2f
                indicator.translationY += (oldHeight - target.height) / 2f
            }
        }
        targetX = x; targetY = y; baseX = indicator.left; baseY = indicator.top
        if (indicator.alpha == 0f) { indicator.translationX = x; indicator.translationY = y }
        move(indicator, x, y, 1f, animate && selectionChanged && (!resize || morph))
    }

    private fun move(indicator: View, x: Float, y: Float, opacity: Float, animate: Boolean) {
        indicator.animate().cancel()
        slide?.cancel()
        slide = null
        val motion = animate && isAttachedToWindow && isLaidOut && !hasFocus() && StudentPremiumUi.motionEnabled(context)
        if (!motion) {
            settle(indicator, x, y, opacity)
            return
        }
        // A pill that is appearing grows in from slightly smaller; a moving one keeps its current shape.
        if (indicator.alpha == 0f) { indicator.scaleX = APPEAR_SCALE; indicator.scaleY = APPEAR_SCALE }
        val fromX = indicator.translationX; val fromY = indicator.translationY; val fromAlpha = indicator.alpha
        val fromScaleX = indicator.scaleX; val fromScaleY = indicator.scaleY
        val horizontal = orientation == HORIZONTAL
        val extent = (if (horizontal) indicator.width else indicator.height).coerceAtLeast(1)
        val distance = kotlin.math.abs(if (horizontal) x - fromX else y - fromY)
        // Liquid travel: the lens stretches along its path in proportion to the jump (max 20%),
        // narrows slightly across it, and is round again by the time it lands.
        val stretch = if (fromAlpha == 0f) 0f else (distance / extent * STRETCH_PER_TAB).coerceAtMost(MAX_STRETCH)
        slide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = easeOut
            addUpdateListener {
                val e = it.animatedValue as Float
                val pulse = stretch * 4f * e * (1f - e)
                val along = 1f + pulse
                val across = 1f - pulse * .3f
                indicator.translationX = fromX + (x - fromX) * e
                indicator.translationY = fromY + (y - fromY) * e
                indicator.alpha = fromAlpha + (opacity - fromAlpha) * e
                indicator.scaleX = (fromScaleX + (1f - fromScaleX) * e) * (if (horizontal) along else across)
                indicator.scaleY = (fromScaleY + (1f - fromScaleY) * e) * (if (horizontal) across else along)
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) settle(indicator, x, y, opacity)
                    if (slide === animation) slide = null
                }
            })
            start()
        }
    }

    private fun settle(indicator: View, x: Float, y: Float, opacity: Float) {
        indicator.translationX = x; indicator.translationY = y; indicator.alpha = opacity
        indicator.scaleX = 1f; indicator.scaleY = 1f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val items = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != GONE }
        if (orientation == HORIZONTAL) fitFullNames(items)
        val height = items.maxOfOrNull { it.measuredHeight } ?: return
        // A wrapped label grows every tab equally; the selection pill stays on one baseline.
        items.forEach { item ->
            if (item.measuredHeight != height) item.measure(
                MeasureSpec.makeMeasureSpec(item.measuredWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        }
    }

    /**
     * Tabs share the row equally whenever every full name fits its share at the label floor. On a
     * compact phone (~320dp) where one does not ("Documents" needs ~64dp with its insets), widths
     * are water-filled instead: a long name gets exactly the width it needs and the remaining tabs
     * share the rest equally, so no destination is abbreviated, wrapped or cut.
     */
    private fun fitFullNames(items: List<View>) {
        val inner = measuredWidth - paddingLeft - paddingRight
        if (items.isEmpty() || inner <= 0) return
        val density = resources.displayMetrics.density
        val touchTarget = 48f * density
        val needs = items.map { item ->
            val label = (item as? ViewGroup)?.getChildAt(1) as? TextView ?: return
            val paint = android.text.TextPaint(label.paint).apply { textSize = UniviaNavigation.LABEL_FLOOR_DP * density }
            val insets = maxOf(label.paddingLeft + label.paddingRight, (2 * UniviaNavigation.LABEL_INSET_DP * density).toInt())
            // +1px so rounding never leaves a name a fraction short of its width; never under 48dp.
            maxOf(touchTarget, kotlin.math.ceil(paint.measureText(label.text?.toString().orEmpty())) + insets + item.paddingLeft + item.paddingRight + 1f)
        }
        if (needs.max() <= inner / items.size.toFloat()) return
        if (needs.sum() > inner) return // Not even content widths fit: keep equal tabs.
        // Water level: the width every tab gets unless its own name needs more.
        val descending = needs.sortedDescending()
        var kept = 0f
        var level = inner / items.size.toFloat()
        for (k in descending.indices) {
            level = (inner - kept) / (items.size - k)
            if (descending[k] <= level) break
            kept += descending[k]
        }
        var start = 0f
        items.forEachIndexed { index, item ->
            val end = if (index == items.lastIndex) inner.toFloat() else start + maxOf(needs[index], level)
            val width = kotlin.math.round(end).toInt() - kotlin.math.round(start).toInt()
            start = end
            if (width != item.measuredWidth) item.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(item.measuredHeight, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // An unrelated content layout must not cancel a running selection transition.
        updateSelection(selectedPosition)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateSelection(selectedPosition, false)
    }

    override fun onDetachedFromWindow() {
        indicator()?.animate()?.cancel()
        slide?.cancel()
        slide = null
        super.onDetachedFromWindow()
    }

    internal companion object {
        /** Corner radius of the selection pill and the matching press highlight. */
        const val PILL_RADIUS_DP = 12f
        private const val APPEAR_SCALE = .92f
        const val STRETCH_PER_TAB = .09f
        const val MAX_STRETCH = .2f
    }
}
