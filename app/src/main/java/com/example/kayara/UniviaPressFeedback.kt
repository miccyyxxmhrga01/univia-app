package com.example.kayara

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.CompoundButton
import android.widget.AbsSeekBar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import java.lang.ref.WeakReference

/** Bound feedback to the visible surface, without clipping its soft shadows or changing clicks. */
object UniviaPressFeedback {
    fun install(root: View) {
        if (root.getTag(R.id.univiaPressFeedbackInstalled) == true) return
        root.setTag(R.id.univiaPressFeedbackInstalled, true)
        applyTree(root)
        val listener = ViewTreeObserver.OnGlobalLayoutListener { applyTree(root) }
        root.viewTreeObserver.addOnGlobalLayoutListener(listener)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnGlobalLayoutListener(listener)
            }
        })
    }

    fun applyTree(root: View) {
        apply(root)
        if (root is ViewGroup) for (index in 0 until root.childCount) applyTree(root.getChildAt(index))
    }

    fun apply(view: View) {
        // Material owns its shape masks and checked/disabled state lists.
        if (view is MaterialButton || view is MaterialCardView || view is CompoundButton || view is AbsSeekBar) return
        (view.background as? RippleDrawable)?.let { mask(view, it) }
        (view.foreground as? RippleDrawable)?.let { mask(view, it) }
    }

    /** Keep the 48dp target on the parent while the smaller visible icon/pill receives feedback. */
    fun visualTarget(target: View, surface: View) {
        target.foreground = null
        surface.isDuplicateParentStateEnabled = true
        surface.foreground = RippleDrawable(ColorStateList.valueOf(surface.context.getColor(R.color.press_feedback)), null, SurfaceMask(surface))
    }

    private fun mask(view: View, original: RippleDrawable) {
        if (original.findDrawableByLayerId(android.R.id.mask) is SurfaceMask) return
        val ripple = original.mutate() as RippleDrawable
        val dark = generateSequence(view) { it.parent as? View }.mapNotNull { (it.background as? ColorDrawable)?.color }
            .firstOrNull { Color.alpha(it) > 200 }?.let { Color.luminance(it) < .15f } == true
        ripple.setColor(ColorStateList.valueOf(if (dark) 0x33FFFFFF else view.context.getColor(R.color.press_feedback)))
        val mask = SurfaceMask(view)
        if (!ripple.setDrawableByLayerId(android.R.id.mask, mask)) {
            val layer = ripple.addLayer(mask)
            ripple.setId(layer, android.R.id.mask)
            // Refresh RippleDrawable's cached mask reference after adding the layer.
            ripple.setDrawableByLayerId(android.R.id.mask, mask)
        }
    }

    private class SurfaceMask(view: View) : Drawable() {
        private val owner = WeakReference(view)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val outline = Outline()
        private val rect = Rect()
        private val face = RectF()
        override fun draw(canvas: Canvas) {
            val view = owner.get() ?: return
            outline.setEmpty()
            view.background?.getOutline(outline)
            val shaped = outline.getRect(rect) && outline.radius > 0f
            if (shaped) face.set(rect) else face.set(bounds)
            val dp = view.resources.displayMetrics.density
            val icon = view is ImageView || (view is ViewGroup && view.childCount > 0 &&
                (0 until view.childCount).all { view.getChildAt(it) is ImageView })
            val radius = if (shaped) outline.radius else if (icon && kotlin.math.abs(face.width() - face.height()) <= 2 * dp)
                minOf(face.width(), face.height()) / 2 else 12 * dp
            canvas.drawRoundRect(face, radius, radius, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
