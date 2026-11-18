package com.example.kayara

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.content.ContextCompat

/** Shared selection semantics, with motion owned by the student glass navigation. */
object UniviaNavigation {
    /** Smallest label size (dp, absolute so 200% text still fits one line) and the label's side inset. */
    internal const val LABEL_FLOOR_DP = 10f
    internal const val LABEL_INSET_DP = 4

    /**
     * One-line labels sharing one size per navigation row: the largest size (capped at 11sp and
     * 20dp) at which every destination's full name fits inside its selection pill, never below 10dp.
     * A shared size keeps the row even, so "Documents" no longer reads smaller than "Home".
     */
    internal fun fitNavigationLabels(labels: List<TextView>) {
        val first = labels.firstOrNull() ?: return
        val metrics = first.resources.displayMetrics
        val max = minOf(first.resources.getDimension(R.dimen.ui_nav_label), 20f * metrics.density)
        // Floor of 10dp (not 10sp): at 200% text a full name still fits one line in a 64dp tab,
        // instead of wrapping onto a hidden second line. The cap above already limits growth.
        val min = minOf(max, LABEL_FLOOR_DP * metrics.density)
        // The selection pill is a few dp narrower than the tab; fit the label inside the pill so
        // the white selected label never runs onto the white glass. On compact phones the row
        // widens long names' tabs instead (StudentGlassNavigation.fitFullNames).
        val inset = (LABEL_INSET_DP * metrics.density).toInt()
        val gap = (3 * metrics.density).toInt()
        labels.forEach { label ->
            label.setPadding(inset, label.paddingTop, inset, label.paddingBottom)
            label.maxLines = 1
            // Slightly tighter tracking: "Documents" is 59dp at 10sp in Poppins and the pill leaves ~57dp.
            label.letterSpacing = -0.03f
            // A little more air between the icon and its name.
            (label.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { params ->
                if (params.topMargin != gap) { params.topMargin = gap; label.layoutParams = params }
            }
        }
        // Measured explicitly (platform auto-size did not apply to these wrap-height labels).
        val fit = Runnable {
            val shown = labels.filter { it.visibility != View.GONE }
            if (shown.isEmpty() || shown.any { it.width - it.paddingLeft - it.paddingRight <= 0 }) return@Runnable
            val paints = shown.map { android.text.TextPaint(it.paint) }
            fun fits(size: Float) = shown.indices.all { i ->
                paints[i].textSize = size
                paints[i].measureText(shown[i].text?.toString().orEmpty()) <= shown[i].width - shown[i].paddingLeft - shown[i].paddingRight
            }
            var size = max
            while (size > min && !fits(size)) size -= 0.5f * metrics.density
            size = size.coerceAtLeast(min)
            labels.forEach { label ->
                if (kotlin.math.abs(label.textSize - size) <= 0.5f) return@forEach
                label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
                // setTextSize discards the text layout until the next pass; rebuild it in place so the
                // label is correct immediately (same bounds, so this does not re-trigger the listener).
                if (label.width > 0 && label.height > 0) {
                    label.measure(View.MeasureSpec.makeMeasureSpec(label.width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(label.height, View.MeasureSpec.EXACTLY))
                    label.layout(label.left, label.top, label.right, label.bottom)
                }
            }
        }
        labels.forEach { label ->
            val listening = label.getTag(R.id.navLabelFitted) != null
            // The latest fit for this row: a width change on any tab re-fits all of them together.
            label.setTag(R.id.navLabelFitted, fit)
            if (!listening) label.addOnLayoutChangeListener { view, l, _, r, _, oldL, _, oldR, _ ->
                if (r - l != oldR - oldL) (view.getTag(R.id.navLabelFitted) as? Runnable)?.run()
            }
        }
        if (labels.all { it.width > 0 }) fit.run() else first.post(fit)
    }

    fun update(icons: List<ImageView>, labels: List<TextView>, selectedPosition: Int) {
        icons.forEachIndexed { index, icon ->
            val selected = index == selectedPosition
            val color = ContextCompat.getColor(icon.context,
                if (selected) R.color.brand_navy else R.color.text_secondary)
            val glassItem = icon.parent is StudentNavItem
            if (!glassItem) {
                icon.animate().cancel()
                icon.translationY = 0f
                icon.scaleX = 1f
                icon.scaleY = 1f
                icon.background = NeumorphicDrawable(icon.resources, if (selected) 1 else 0, 16f)
            }
            icon.alpha = 1f
            icon.elevation = 0f
            icon.imageTintList = ColorStateList.valueOf(color)
            icon.clearColorFilter()
            (icon.parent as? View)?.apply {
                val vertical=(parent as? android.widget.LinearLayout)?.orientation==android.widget.LinearLayout.VERTICAL
                isSelected = selected
                // The spoken name always starts with the visible label (WCAG 2.5.3); an icon
                // description may only extend it, e.g. "Requests, 3 pending".
                val visible = labels[index].text?.toString().orEmpty()
                val described = icon.contentDescription?.toString().orEmpty()
                contentDescription = if (visible.isNotBlank() && described.startsWith(visible, ignoreCase = true)) described
                    else visible.ifBlank { described }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                ViewCompat.setScreenReaderFocusable(this, true)
                if (background == null) {
                    val mask = GradientDrawable().apply {
                        setColor(Color.WHITE)
                        cornerRadius = 16f * resources.displayMetrics.density
                    }
                    background = RippleDrawable(
                        ColorStateList.valueOf((color and 0x00FFFFFF) or 0x18000000), null, mask)
                }
                ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = "android.widget.Button"
                        info.roleDescription = host.context.getString(R.string.ui_navigation_tab)
                        info.isSelected = selected
                        info.setCollectionItemInfo(AccessibilityNodeInfoCompat.CollectionItemInfoCompat.obtain(
                            if(vertical)index else 0, 1, if(vertical)0 else index, 1, false, selected))
                    }
                })
                (parent as? View)?.let { navigation ->
                    ViewCompat.setAccessibilityDelegate(navigation, object : AccessibilityDelegateCompat() {
                        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                            super.onInitializeAccessibilityNodeInfo(host, info)
                            info.setCollectionInfo(AccessibilityNodeInfoCompat.CollectionInfoCompat.obtain(
                                if(vertical)icons.size else 1, if(vertical)1 else icons.size, false, AccessibilityNodeInfoCompat.CollectionInfoCompat.SELECTION_MODE_SINGLE))
                        }
                    })
                }
            }
            icon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            labels[index].apply {
                // Every destination keeps its full name (it matches the page title and the spoken
                // name). Five tabs leave ~64dp each on a 360dp phone, so a long name shrinks on one
                // line rather than being swapped for an abbreviation. The cap stays at 20dp.
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                // Glass tabs own their arrival motion (StudentNavItem); only other tabs reset here.
                if (!glassItem) {
                    animate().cancel()
                    translationY = 0f
                    alpha = 1f
                }
                setTextColor(color)
                // One weight for every tab: selection is carried by the pill, white label and the
                // selected state, so a long name (Documents) fits the pill without dropping below 10sp.
                typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.poppins_regular)
            }
        }
        fitNavigationLabels(labels)
        ((icons.firstOrNull()?.parent as? View)?.parent as? StudentGlassNavigation)?.let { navigation ->
            val selected = icons.getOrNull(selectedPosition)?.parent as? View
            navigation.updateSelection(if (selected == null) -1 else navigation.indexOfChild(selected))
        }
    }
}
