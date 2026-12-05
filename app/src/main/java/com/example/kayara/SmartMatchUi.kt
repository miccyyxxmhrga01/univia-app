package com.example.kayara

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.example.kayara.CoordinatorKit as K

/**
 * Smart Match, "Find an organization for me" (redesign 2026-11-21, user: "add a icon of ai there and make it look like a
 * button"). The AI entry point is a glossy violet button with the AI sparkle, the same gem the Home tools and the bell
 * use, stretched to a full-width button. The pop-up reuses it for its own AI moments (Find my matches).
 */
internal object SmartMatchUi {
    /** Room the glow needs around the button face (dp): sides, top, bottom. Padding must include it. */
    const val GLOW_SIDE = 3f
    const val GLOW_TOP = 1.5f
    const val GLOW_BOTTOM = 6f

    /** Violet gradient face with a soft light at the upper left, a top sheen, a bright rim and its own violet glow. */
    private class AiGlow(res: Resources, private val radiusDp: Float) : Drawable() {
        private val d = res.displayMetrics.density
        private var cached: Bitmap? = null
        private var pressed = false
        private val out = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        override fun isStateful() = true
        override fun onStateChange(state: IntArray): Boolean {
            val p = android.R.attr.state_pressed in state
            if (p == pressed) return false
            pressed = p; cached = null; invalidateSelf(); return true
        }
        override fun onBoundsChange(bounds: Rect) { cached = null }
        override fun draw(canvas: Canvas) {
            if (bounds.isEmpty) return
            val bitmap = cached ?: render(bounds.width(), bounds.height()).also { cached = it }
            canvas.drawBitmap(bitmap, null, bounds, out)
        }
        /** The face, not the glow: UniviaPressFeedback shapes its ripple mask from this outline. */
        override fun getOutline(outline: Outline) {
            val face = Rect((bounds.left + GLOW_SIDE * d).toInt(), (bounds.top + GLOW_TOP * d).toInt(),
                (bounds.right - GLOW_SIDE * d).toInt(), (bounds.bottom - GLOW_BOTTOM * d).toInt())
            if (face.isEmpty) { outline.setEmpty(); return }
            outline.setRoundRect(face, minOf(radiusDp * d, face.height() / 2f))
            outline.alpha = 0f
        }
        private fun render(w: Int, h: Int): Bitmap {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bitmap)
            val r = RectF(GLOW_SIDE * d, GLOW_TOP * d, w - GLOW_SIDE * d, h - GLOW_BOTTOM * d)
            if (r.width() <= 0 || r.height() <= 0) return bitmap
            val rad = minOf(radiusDp * d, r.height() / 2f)
            val colors = if (pressed) intArrayOf(0xFF7E52E6.toInt(), 0xFF6425CF.toInt(), 0xFF441A8C.toInt())
                else intArrayOf(0xFF9B6DFF.toInt(), 0xFF7C3AED.toInt(), 0xFF5B21B6.toInt())
            c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colors[1]; setShadowLayer(if (pressed) 4 * d else 7 * d, 0f, if (pressed) 2 * d else 4 * d, 0x806D28D9.toInt())
            })
            c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(r.left, r.top, r.right, r.bottom, colors, floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
            })
            c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(r.left + r.width() * .16f, r.top, maxOf(1f, r.width() * .5f), 0x4DFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            })
            val sheen = RectF(r.left + 1.5f * d, r.top + 1.5f * d, r.right - 1.5f * d, r.top + r.height() * .48f)
            c.drawRoundRect(sheen, rad * .85f, rad * .6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, sheen.top, 0f, sheen.bottom, 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            })
            c.drawRoundRect(RectF(r).apply { inset(.5f * d, .5f * d) }, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = d
                shader = LinearGradient(0f, r.top, 0f, r.bottom, 0x8CFFFFFF.toInt(), 0x14FFFFFF, Shader.TileMode.CLAMP)
            })
            return bitmap
        }
        override fun setAlpha(alpha: Int) { out.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { out.colorFilter = colorFilter; invalidateSelf() }
        @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Gives [view] the glossy violet face with a white ripple that stays on the face, not on the glow. */
    fun aiButton(view: View, radiusDp: Float = 22f) {
        val c = view.context
        val mask = InsetDrawable(GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = K.dp(c, radiusDp).toFloat() },
            K.dp(c, GLOW_SIDE), K.dp(c, GLOW_TOP), K.dp(c, GLOW_SIDE), K.dp(c, GLOW_BOTTOM))
        view.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), AiGlow(c.resources, radiusDp), mask)
        // Ripple is already in place, so interactive() keeps it and adds the focus ring and the Button role.
        CoordinatorUi.interactive(view, radiusDp.toInt())
    }

    /** The Organizations tab's "Find an organization for me" button (fragment_browse_orgs.xml, btnSmartMatch). */
    fun styleLauncher(button: View) {
        val c = button.context
        aiButton(button)
        button.setPadding(K.dp(c, 12 + GLOW_SIDE), K.dp(c, 10 + GLOW_TOP), K.dp(c, 12 + GLOW_SIDE), K.dp(c, 10 + GLOW_BOTTOM))
        button.findViewById<View>(R.id.smartMatchIcon)?.background = frostedTile(c, 13f)
        button.findViewById<ImageView>(R.id.smartMatchArrow)?.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x29FFFFFF) }
    }

    /** White-on-violet tile behind a glyph (the sparkle on the launcher). */
    fun frostedTile(c: Context, radiusDp: Float) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0x47FFFFFF, 0x1FFFFFFF)).apply {
        cornerRadius = K.dp(c, radiusDp).toFloat(); setStroke(K.dp(c, 1), 0x66FFFFFF)
    }

    /** A pill with the AI sparkle instead of a dot ("AI picks", "Best match"). */
    fun sparklePill(c: Context, label: String, tone: K.Pill): TextView = K.pill(c, label, tone, dot = false).apply {
        val glyph = c.getDrawable(R.drawable.ic_ai_sparkle)?.mutate()?.apply { setTint(tone.fg); setBounds(0, 0, K.dp(c, 12), K.dp(c, 12)) }
        setCompoundDrawablesRelative(glyph, null, null, null); compoundDrawablePadding = K.dp(c, 5)
        maxLines = 1
    }
}
