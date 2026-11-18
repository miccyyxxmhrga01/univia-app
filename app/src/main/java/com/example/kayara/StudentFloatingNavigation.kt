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
            addBackdrop(root, dock)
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
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnGlobalLayoutListener(observer)
            }
        })
        ViewCompat.requestApplyInsets(content)
    }

    fun update(root: View) {
        val content = root.findViewById<ViewGroup>(R.id.mainContentSurface) ?: return
        val dock = root.findViewById<View>(R.id.customBottomNav) ?: return
        if (dock.visibility == View.VISIBLE && (!dock.isLaidOut || dock.height == 0)) return
        val density = root.resources.displayMetrics.density
        val overlap = if (dock.visibility == View.VISIBLE && dock.left < content.right && dock.right > content.left)
            (content.bottom - dock.top).coerceAtLeast(0) else 0
        // The last item rests above the backdrop's fade band, so it stays fully readable and tappable.
        val clearance = if (overlap > 0) overlap + ((BACKDROP_FADE_DP + 8) * density).toInt() else 0
        insetScrollContent(content, clearance)
        root.findViewWithTag<View>(BACKDROP_TAG)?.let { backdrop ->
            val height = if (dock.visibility == View.VISIBLE)
                (root.height - root.paddingBottom - dock.top + (BACKDROP_FADE_DP * density).toInt()).coerceAtLeast(0) else 0
            val visibility = if (height > 0) View.VISIBLE else View.GONE
            if (backdrop.visibility != visibility) backdrop.visibility = visibility
            if (height > 0 && backdrop.layoutParams.height != height) backdrop.layoutParams = backdrop.layoutParams.apply { this.height = height }
        }
    }

    private const val BACKDROP_TAG = "univia.dockBackdrop"
    private const val BACKDROP_FADE_DP = 16

    /**
     * A band behind the floating dock: it fades in just above the dock and is nearly opaque canvas
     * below it. Scrolling content stays visible as it approaches the glass, but text no longer
     * competes with the tab labels, and taps around the dock land here instead of on hidden content.
     */
    private fun addBackdrop(root: View, dock: View) {
        val parent = root as? androidx.constraintlayout.widget.ConstraintLayout ?: return
        if (dock.parent !== parent || parent.findViewWithTag<View>(BACKDROP_TAG) != null) return
        val canvas = root.context.getColor(R.color.student_canvas_bottom) and 0x00FFFFFF
        val backdrop = View(root.context).apply {
            tag = BACKDROP_TAG
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(canvas, canvas or 0xD9000000.toInt(), canvas or 0xF5000000.toInt()))
            isClickable = true
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.GONE
        }
        val params = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(0, 0).apply {
            startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
            bottomToBottom = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
        }
        // Inserted directly beneath the dock: above page content, below the navigation itself.
        parent.addView(backdrop, parent.indexOfChild(dock), params)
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
