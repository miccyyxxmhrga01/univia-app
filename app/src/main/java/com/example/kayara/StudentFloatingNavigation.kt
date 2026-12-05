package com.example.kayara

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView

/** Let content scroll behind the glass dock while keeping its final controls clear of it. */
object StudentFloatingNavigation {
    fun install(root: View) {
        if (root.findViewById<android.widget.LinearLayout>(R.id.navItemsContainer)?.orientation == android.widget.LinearLayout.VERTICAL) return
        if (root.getTag(R.id.studentFloatingDockInstalled) == true) return
        root.setTag(R.id.studentFloatingDockInstalled, true)
        root.findViewById<View>(R.id.customBottomNav)?.let { dock ->
            dock.layoutParams = dock.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
            // No white band behind the dock any more: it floats see-through over the page (2026-11-19).
        }
        val content = root.findViewById<View>(R.id.mainContentSurface) ?: return
        ViewCompat.setOnApplyWindowInsetsListener(content) { _, insets ->
            // A Coordinator decision screen hides the dock while its own action bar is showing.
            val suppressed = root.getTag(R.id.coDockSuppressed) == true
            root.findViewById<View>(R.id.customBottomNav)?.visibility = if (suppressed || insets.isVisible(WindowInsetsCompat.Type.ime())) View.GONE else View.VISIBLE
            update(root)
            insets
        }
        val observer = ViewTreeObserver.OnGlobalLayoutListener { update(root) }
        root.viewTreeObserver.addOnGlobalLayoutListener(observer)
        val scrolled = ViewTreeObserver.OnScrollChangedListener { onScroll(root) }
        root.viewTreeObserver.addOnScrollChangedListener(scrolled)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                if (view.viewTreeObserver.isAlive) { view.viewTreeObserver.removeOnGlobalLayoutListener(observer); view.viewTreeObserver.removeOnScrollChangedListener(scrolled) }
            }
        })
        ViewCompat.requestApplyInsets(content)
    }

    fun update(root: View) {
        val content = root.findViewById<ViewGroup>(R.id.mainContentSurface) ?: return
        val dock = root.findViewById<View>(R.id.customBottomNav) ?: return
        if (dock.visibility == View.VISIBLE && (!dock.isLaidOut || dock.height == 0)) return
        val density = root.resources.displayMetrics.density
        var overlap = if (dock.visibility == View.VISIBLE && dock.left < content.right && dock.right > content.left)
            (content.bottom - dock.top).coerceAtLeast(0) else 0
        // The compact dock is shorter; keep the full-size clearance so the page doesn't jump while it shrinks.
        if (root.getTag(R.id.dockCompact) == true) overlap = maxOf(overlap, root.getTag(R.id.dockExpandedOverlap) as? Int ?: 0)
        else if (overlap > 0) root.setTag(R.id.dockExpandedOverlap, overlap)
        // The last item rests above the backdrop's fade band, so it stays fully readable and tappable.
        val clearance = if (overlap > 0) overlap + (24 * density).toInt() else 0
        insetScrollContent(content, clearance)
    }

    fun configureAssistant(root: View) {
        val button = root.findViewById<View>(R.id.studentHomeAsk) ?: return
        val orb = root.findViewById<View>(R.id.studentHomeAskOrb) ?: return
        UniviaPressFeedback.visualTarget(button, orb)
        ViewCompat.setAccessibilityDelegate(button, object : androidx.core.view.AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
                info.isSelected = false
            }
        })
    }

    fun fitAssistant(root: View) {
        val target = root.findViewById<View>(R.id.studentHomeAsk) ?: return
        val orb = root.findViewById<View>(R.id.studentHomeAskOrb) ?: return
        if (target.width == 0) return
        val size = minOf(target.width, (56 * root.resources.displayMetrics.density).toInt())
        if (orb.layoutParams.width != size || orb.layoutParams.height != size) {
            orb.layoutParams = orb.layoutParams.apply { width = size; height = size }
        }
    }

    // ---------- Shrink while scrolling down (user request 2026-11-19) ----------
    private val offsets = java.util.WeakHashMap<View, Int>()

    private fun forEachVerticalScroller(view: View, action: (View) -> Unit) {
        val vertical = when (view) {
            is RecyclerView -> view.layoutManager?.canScrollVertically() == true
            is ScrollView, is NestedScrollView -> true
            else -> false
        }
        if (vertical) { action(view); return }
        if (view is ViewGroup) for (index in 0 until view.childCount) forEachVerticalScroller(view.getChildAt(index), action)
    }

    /** Scrolling down shrinks the dock and hides its labels; scrolling up (or reaching the top) brings it back. */
    private fun onScroll(root: View) {
        val content = root.findViewById<ViewGroup>(R.id.mainContentSurface) ?: return
        val dock = root.findViewById<View>(R.id.customBottomNav) ?: return
        if (dock.visibility != View.VISIBLE) return
        var delta = 0; var offset = 0
        forEachVerticalScroller(content) { scroller ->
            if (!scroller.isShown) return@forEachVerticalScroller
            val y = if (scroller is RecyclerView) scroller.computeVerticalScrollOffset() else scroller.scrollY
            val last = offsets.put(scroller, y) ?: y
            if (y != last) { delta = y - last; offset = y }
        }
        if (delta == 0) return
        val density = root.resources.displayMetrics.density
        var travel = root.getTag(R.id.dockScrollTravel) as? Int ?: 0
        travel = if ((travel > 0) == (delta > 0)) travel + delta else delta
        root.setTag(R.id.dockScrollTravel, travel)
        when {
            offset <= 8 * density -> setCompact(root, false)
            travel > 14 * density -> setCompact(root, true)
            travel < -14 * density -> setCompact(root, false)
        }
    }

    /** Compact dock: labels fade out and the bar settles a little smaller; full size brings the labels back. */
    fun setCompact(root: View, compact: Boolean) {
        if ((root.getTag(R.id.dockCompact) == true) == compact) return
        val nav = root.findViewById<android.widget.LinearLayout>(R.id.navItemsContainer) ?: return
        if (nav.orientation == android.widget.LinearLayout.VERTICAL) return
        val bar = root.findViewById<ViewGroup>(R.id.customBottomNav) ?: return
        root.setTag(R.id.dockCompact, compact)
        val motion = StudentPremiumUi.motionEnabled(root.context) && bar.isLaidOut
        if (motion) android.transition.TransitionManager.beginDelayedTransition(bar, android.transition.TransitionSet()
            .addTransition(android.transition.Fade()).addTransition(android.transition.ChangeBounds())
            .setDuration(220).setInterpolator(android.view.animation.PathInterpolator(.2f, 0f, 0f, 1f)))
        for (i in 0 until nav.childCount) {
            val label = (nav.getChildAt(i) as? ViewGroup)?.takeIf { it.childCount >= 2 }?.getChildAt(1) as? android.widget.TextView ?: continue
            label.visibility = if (compact) View.GONE else View.VISIBLE
        }
        bar.pivotX = bar.width / 2f; bar.pivotY = bar.height.toFloat()
        val scale = if (compact) .92f else 1f
        if (motion) bar.animate().scaleX(scale).scaleY(scale).setDuration(220).start() else { bar.scaleX = scale; bar.scaleY = scale }
    }

    fun insetScrollContent(content: View, clearance: Int) {
        fun inset(view: View) {
            val vertical = when (view) {
                is RecyclerView -> view.layoutManager?.canScrollVertically() == true
                is ScrollView, is NestedScrollView -> true
                else -> false
            }
            if (vertical) {
                val base = view.getTag(R.id.studentDockBasePadding) as? Int ?: view.paddingBottom.also { view.setTag(R.id.studentDockBasePadding, it) }
                val bottom = maxOf(base, clearance)
                if (view.paddingBottom != bottom) view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, bottom)
                (view as ViewGroup).clipToPadding = false
                return
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) inset(view.getChildAt(index))
        }
        inset(content)
    }
}
