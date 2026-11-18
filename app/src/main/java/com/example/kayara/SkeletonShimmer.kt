package com.example.kayara

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.animation.PathInterpolator

/**
 * Placeholder shape for content that is still loading. Every instance shares one clock, so a page of
 * skeleton bars shimmers in step instead of flickering independently. Only the shader moves; nothing is
 * allocated per frame. With system animations off the shape stays still.
 */
class SkeletonDrawable(context: Context, private val radius: Float) : Drawable() {
    companion object {
        const val PERIOD = 1400L
        private val ease = PathInterpolator(0.4f, 0f, 0.2f, 1f)
        /** 0..1 position of the highlight, shared by all skeletons on screen. */
        fun phase(now: Long = SystemClock.uptimeMillis()): Float = ease.getInterpolation((now % PERIOD) / PERIOD.toFloat())
    }
    private val base = 0xFFE8DFF3.toInt()
    private val motion = Logo3DView.motionEnabled(context)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = base }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val shift = Matrix()
    private var band = 0f
    private val tick = Runnable { invalidateSelf() }

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        box.set(bounds)
        band = maxOf(bounds.width() * .55f, 120f)
        shine.shader = LinearGradient(0f, 0f, band, 0f, intArrayOf(0x00FFFFFF, 0x8CFFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRoundRect(box, radius, radius, fill)
        if (!motion || box.isEmpty) return
        // Travel from fully left of the shape to fully right of it.
        shift.setTranslate(box.left - band + (box.width() + band) * phase(), box.top)
        shine.shader?.setLocalMatrix(shift)
        canvas.drawRoundRect(box, radius, radius, shine)
        if (isVisible) scheduleSelf(tick, SystemClock.uptimeMillis() + 16)
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (!visible) unscheduleSelf(tick) else if (changed) invalidateSelf()
        return changed
    }

    override fun setAlpha(alpha: Int) { fill.alpha = alpha; shine.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { fill.colorFilter = filter; shine.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A skeleton bar for code-built layouts. Hidden from accessibility; the page announces loading once. */
fun skeletonBar(c: Context, radiusDp: Int): View = View(c).apply {
    background = SkeletonDrawable(c, radiusDp * c.resources.displayMetrics.density)
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}
