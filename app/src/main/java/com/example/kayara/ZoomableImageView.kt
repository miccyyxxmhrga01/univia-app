package com.example.kayara

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.max
import kotlin.math.min

/**
 * Post photos you can zoom like Instagram (user request 2026-11-19): pinch to zoom, drag to pan while zoomed.
 * [snapBack] (feeds): the photo springs back when the fingers lift, and a tap opens the full-screen viewer.
 * Otherwise (the full-screen viewer): the zoom stays, and a double tap zooms in or back out.
 * While pinching or zoomed it keeps its parents (the photo pager, the feed list) from taking the gesture;
 * at normal size a sideways swipe still pages to the next photo.
 */
class ZoomableImageView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : AppCompatImageView(context, attrs) {
    var snapBack = false
    /** Fill the frame (edges may be cropped) instead of showing the whole photo. */
    var crop = false
        set(value) { field = value; reset() }
    private val maxZoom = 4f
    private var zoom = 1f
    private var tx = 0f
    private var ty = 0f
    private val base = Matrix()
    private val shown = Matrix()
    private val rect = RectF()
    private var animator: ValueAnimator? = null
    /** False while the platform constructor may already set an image (fields below are not ready yet). */
    private var ready = false

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            animator?.cancel(); parent?.requestDisallowInterceptTouchEvent(true); return true
        }
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomAround((zoom * detector.scaleFactor).coerceIn(1f, maxZoom), detector.focusX, detector.focusY); return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (zoom <= 1.01f || pinch.isInProgress) return false
            tx -= dx; ty -= dy; update(); return true
        }
        override fun onSingleTapUp(e: MotionEvent) = snapBack && performClick()
        override fun onSingleTapConfirmed(e: MotionEvent) = !snapBack && performClick()
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (snapBack) return false
            animateTo(if (zoom > 1.01f) 1f else 2.5f, e.x, e.y); return true
        }
    })

    init { scaleType = ScaleType.MATRIX; ready = true; reset() }

    override fun setImageDrawable(drawable: Drawable?) { super.setImageDrawable(drawable); reset() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); reset() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        gestures.onTouchEvent(event)
        if (event.pointerCount > 1 || zoom > 1.01f) parent?.requestDisallowInterceptTouchEvent(true)
        val ended = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        if (ended && snapBack && zoom > 1f) animateTo(1f, width / 2f, height / 2f)
        return true
    }

    /** Back to the whole photo, e.g. when a pager page is reused for another photo. */
    fun reset() {
        if (!ready) return
        animator?.cancel(); zoom = 1f; tx = 0f; ty = 0f
        val d = drawable
        val dw = d?.intrinsicWidth?.toFloat() ?: 0f
        val dh = d?.intrinsicHeight?.toFloat() ?: 0f
        base.reset()
        if (dw > 0f && dh > 0f && width > 0 && height > 0) {
            val s = if (crop) max(width / dw, height / dh) else min(width / dw, height / dh)
            base.setScale(s, s); base.postTranslate((width - dw * s) / 2f, (height - dh * s) / 2f)
        }
        update()
    }

    private fun zoomAround(next: Float, fx: Float, fy: Float) {
        tx = fx - (fx - tx) * next / zoom; ty = fy - (fy - ty) * next / zoom; zoom = next; update()
    }

    private fun animateTo(target: Float, fx: Float, fy: Float) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(zoom, target).apply {
            duration = 220; interpolator = DecelerateInterpolator()
            addUpdateListener { zoomAround(it.animatedValue as Float, fx, fy) }
            start()
        }
    }

    /** Keeps the photo covering the frame while zoomed and centred when it is smaller than the frame. */
    private fun update() {
        val d = drawable
        if (d != null && d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
            rect.set(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat()); base.mapRect(rect)
            val w = rect.width() * zoom; val h = rect.height() * zoom
            val left = rect.left * zoom; val top = rect.top * zoom
            tx = if (w <= width) (width - w) / 2f - left else tx.coerceIn(width - (left + w), -left)
            ty = if (h <= height) (height - h) / 2f - top else ty.coerceIn(height - (top + h), -top)
        }
        shown.set(base); shown.postScale(zoom, zoom); shown.postTranslate(tx, ty)
        imageMatrix = shown
    }
}
