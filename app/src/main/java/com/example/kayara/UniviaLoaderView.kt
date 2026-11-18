package com.example.kayara

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import android.util.AttributeSet
import android.util.LruCache
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Univia's own loading animation (user request 2026-11-17: "a loading animation that suits the app
 * interface, not just skeletons"). The brand medallion from the welcome screen sits on a raised glass
 * disc, like the app's raised controls; a violet comet orbits it, and a soft pulse ripples outward while
 * the app checks or fetches. Below 48dp it becomes the orbit alone, for inline status lines.
 *
 * Only transforms of cached shaders and one cached logo bitmap change per frame. With system animations
 * off it draws a still medallion and arc.
 */
open class UniviaLoaderView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    companion object {
        private const val ORBIT_MILLIS = 1150L
        private const val PULSE_MILLIS = 1800L
        private const val ARC_DEGREES = 130f
        private val logos = LruCache<Int, Bitmap>(3)

        /** The medallion artwork at [size]px, decoded once per size (the source is 1080px). */
        private fun logo(res: Resources, size: Int): Bitmap? {
            if (size <= 0) return null
            logos.get(size)?.let { return it }
            return runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeResource(res, R.drawable.univia_logo, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= size) sample *= 2
                val decoded = BitmapFactory.decodeResource(res, R.drawable.univia_logo, BitmapFactory.Options().apply { inSampleSize = sample })
                Bitmap.createScaledBitmap(decoded, size, size, true).also { if (it !== decoded) decoded.recycle() }
            }.getOrNull()?.also { logos.put(size, it) }
        }
    }

    private val d = resources.displayMetrics.density
    private val motion = Logo3DView.motionEnabled(context)
    private val violet = context.getColor(R.color.co_violet)
    private val headColor = 0xFFA855F7.toInt()
    private val ease = PathInterpolator(0.23f, 1f, 0.32f, 1f)

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x1F6D28D9 }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val headGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = headColor; alpha = 110 }
    private val pulse = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = violet }
    private val discFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val discShadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val discEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xE6FFFFFF.toInt() }
    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val oval = RectF()
    private val turn = Matrix()
    private var sweep: SweepGradient? = null
    private var cx = 0f; private var cy = 0f; private var orbit = 0f; private var disc = 0f; private var stroke = 0f
    private var compact = true
    private var bitmap: Bitmap? = null

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val size = min(w, h).toFloat()
        cx = w / 2f; cy = h / 2f
        compact = size < 48 * d
        stroke = if (compact) maxOf(2f * d, size * .12f) else 3.5f * d
        // Leave room for the head's glow and the outward pulse.
        orbit = size / 2f - stroke * 1.1f - (if (compact) 0f else 3f * d)
        disc = orbit * .74f
        oval.set(cx - orbit, cy - orbit, cx + orbit, cy + orbit)
        track.strokeWidth = stroke; arc.strokeWidth = stroke; pulse.strokeWidth = 2f * d
        // Tail (transparent) to head (bright violet) across the comet's length; rotated each frame.
        val f = ARC_DEGREES / 360f
        sweep = SweepGradient(cx, cy, intArrayOf(0x006D28D9, 0x806D28D9.toInt(), violet, headColor, headColor),
            floatArrayOf(0f, f * .45f, f * .8f, f, 1f))
        arc.shader = sweep
        discFill.shader = LinearGradient(cx - disc, cy - disc, cx + disc, cy + disc, 0xFFFFFFFF.toInt(), 0xFFE4D8F7.toInt(), Shader.TileMode.CLAMP)
        discShadow.shader = RadialGradient(cx, cy + 4f * d, disc * 1.22f, intArrayOf(0x386D28D9, 0x006D28D9), floatArrayOf(.72f, 1f), Shader.TileMode.CLAMP)
        discEdge.strokeWidth = 1.5f * d
        bitmap = if (compact) null else logo(resources, (disc * 1.5f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val now = if (motion) SystemClock.uptimeMillis() else 0L
        if (!compact) {
            val phase = (now % PULSE_MILLIS) / PULSE_MILLIS.toFloat()
            if (motion) {
                // Sonar-like pulse: leaves the disc and fades before reaching the orbit.
                val out = ease.getInterpolation(phase)
                pulse.alpha = ((1f - out) * 80).toInt()
                canvas.drawCircle(cx, cy, disc * (1f + .3f * out), pulse)
            }
            canvas.drawCircle(cx, cy, disc * 1.22f, discShadow)
            // The disc breathes gently, like a raised control being pressed and released.
            val breath = 1f + .028f * ((sin(phase * 2 * Math.PI) + 1) / 2).toFloat()
            canvas.save()
            canvas.scale(breath, breath, cx, cy)
            canvas.drawCircle(cx, cy, disc, discFill)
            canvas.drawCircle(cx, cy, disc - discEdge.strokeWidth / 2, discEdge)
            bitmap?.let { canvas.drawBitmap(it, cx - it.width / 2f, cy - it.height / 2f, logoPaint) }
            canvas.restore()
        }
        canvas.drawOval(oval, track)
        val start = (now % ORBIT_MILLIS) / ORBIT_MILLIS.toFloat() * 360f - 90f
        turn.setRotate(start, cx, cy)
        sweep?.setLocalMatrix(turn)
        canvas.drawArc(oval, start, ARC_DEGREES, false, arc)
        val angle = Math.toRadians((start + ARC_DEGREES).toDouble())
        val hx = cx + orbit * cos(angle).toFloat(); val hy = cy + orbit * sin(angle).toFloat()
        canvas.drawCircle(hx, hy, stroke * 1.05f, headGlow)
        canvas.drawCircle(hx, hy, stroke * .42f, head)
        if (motion && isShown) postInvalidateOnAnimation()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) invalidate()
    }
}
