package com.example.kayara

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.res.ResourcesCompat
import com.example.kayara.CoordinatorKit as K

/**
 * Neumorphic + minimal component language for editor screens (user request 2026-11-17, ui-ux-pro-max "Soft UI
 * Evolution" + "Minimalism"). One soft monochrome surface; depth only carries meaning:
 *  - Raised (light shadow above-left, cool shadow below-right): cards, buttons, chips. Pressing sinks them in.
 *  - Inset (inner shadows): text fields, plus a crisp border and a 2dp violet focus ring (red on error), so a
 *    field never looks like a button.
 *  - Primary: the single solid violet action.
 * Minimal: one accent colour, sentence-case labels, no decorative icons or badges, 4.5:1+ text contrast, 44dp+ targets.
 */
internal object EditorUi {
    const val BASE = 0xFFECEAF3.toInt()          // the one surface colour
    const val PRIMARY = 0xFF6D28D9.toInt()
    const val PRIMARY_DARK = 0xFF5B21B6.toInt()  // violet text, 6.6:1 on BASE
    const val INK = 0xFF231633.toInt()
    const val MUTED = 0xFF56496A.toInt()         // 6.4:1 on BASE
    const val BORDER = 0xFFC3BBD3.toInt()
    const val DIVIDER = 0xFFD9D4E4.toInt()
    const val ERROR = 0xFFB42339.toInt()
    const val OK = 0xFF1E7A55.toInt()

    /** Soft-depth surface. [room] is kept inside the bounds for the outer shadows. */
    class Neu(private val density: Float, private val kind: Kind, radiusDp: Float, var error: Boolean = false) : Drawable() {
        enum class Kind { RAISED, INSET, PRIMARY }
        private val radius = radiusDp * density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val clip = Path()
        private var pressed = false
        private var focused = false
        private var enabled = true
        val room: Int get() = if (kind == Kind.INSET) 0 else (5 * density).toInt()

        override fun isStateful() = true
        override fun onStateChange(state: IntArray): Boolean {
            val p = android.R.attr.state_pressed in state
            val f = android.R.attr.state_focused in state
            val e = android.R.attr.state_enabled in state
            val changed = p != pressed || f != focused || e != enabled
            pressed = p; focused = f; enabled = e
            if (changed) invalidateSelf()
            return changed
        }

        override fun draw(canvas: Canvas) {
            val d = density
            val r = RectF(bounds).apply { inset(room.toFloat(), room.toFloat()) }
            val sunken = kind == Kind.INSET || (pressed && enabled)
            paint.style = Paint.Style.FILL; paint.shader = null
            if (!sunken && enabled) {
                // Two soft shadows from a light above-left: a white glow and a cool shade.
                paint.color = BASE
                paint.setShadowLayer(4.5f * d, -2.5f * d, -2.5f * d, Color.WHITE)
                canvas.drawRoundRect(r, radius, radius, paint)
                paint.setShadowLayer(5.5f * d, 3f * d, 3.5f * d, if (kind == Kind.PRIMARY) 0x705B21B6 else 0x5C9C93B5)
                canvas.drawRoundRect(r, radius, radius, paint)
                paint.clearShadowLayer()
            }
            val fill = when {
                kind == Kind.PRIMARY -> if (sunken) intArrayOf(0xFF4C1D95.toInt(), 0xFF5B21B6.toInt()) else intArrayOf(0xFF7C3AED.toInt(), PRIMARY)
                kind == Kind.INSET -> intArrayOf(0xFFE9E6F1.toInt(), 0xFFF8F7FC.toInt())
                sunken -> intArrayOf(0xFFE2DEEB.toInt(), 0xFFEEECF5.toInt())
                else -> intArrayOf(0xFFF8F6FC.toInt(), 0xFFE7E4EF.toInt())
            }
            paint.shader = LinearGradient(r.left, r.top, r.right, r.bottom, fill, null, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(r, radius, radius, paint)
            paint.shader = null
            if (sunken) innerShadow(canvas, r)
            val edge = when {
                kind == Kind.INSET && error -> ERROR to 2f
                kind == Kind.INSET && focused -> PRIMARY to 2f
                kind == Kind.INSET -> BORDER to 1f
                focused -> (if (kind == Kind.PRIMARY) INK else PRIMARY) to 2f
                else -> null
            }
            edge?.let { (color, width) ->
                paint.style = Paint.Style.STROKE; paint.strokeWidth = width * d; paint.color = color
                val half = width * d / 2
                canvas.drawRoundRect(RectF(r).apply { inset(half, half) }, radius, radius, paint)
            }
            if (!enabled) { paint.style = Paint.Style.FILL; paint.color = 0x80ECEAF3.toInt(); canvas.drawRoundRect(r, radius, radius, paint) }
        }

        /** Pressed-in look: a cool shade inside the top-left edges and a white one inside the bottom-right. */
        private fun innerShadow(canvas: Canvas, r: RectF) {
            val d = density
            clip.reset(); clip.addRoundRect(r, radius, radius, Path.Direction.CW)
            val saved = canvas.save()
            canvas.clipPath(clip)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 6 * d; paint.color = BASE
            val ring = RectF(r).apply { inset(-3 * d, -3 * d) }
            paint.setShadowLayer(4 * d, 2 * d, 2 * d, 0x6E9C93B5)
            canvas.drawRoundRect(ring, radius + 3 * d, radius + 3 * d, paint)
            paint.setShadowLayer(4 * d, -2 * d, -2 * d, 0xE6FFFFFF.toInt())
            canvas.drawRoundRect(ring, radius + 3 * d, radius + 3 * d, paint)
            paint.clearShadowLayer()
            canvas.restoreToCount(saved)
            paint.style = Paint.Style.FILL
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        @Suppress("OVERRIDE_DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    fun neu(c: Context, kind: Neu.Kind, radius: Float, error: Boolean = false) = Neu(c.resources.displayMetrics.density, kind, radius, error)
    private fun room(c: Context) = K.dp(c, 5)

    fun rounded(c: Context, fill: Int, radius: Int, stroke: Float = 0f, strokeColor: Int = Color.TRANSPARENT): GradientDrawable =
        GradientDrawable().apply { setColor(fill); cornerRadius = K.dp(c, radius).toFloat(); if (stroke > 0f) setStroke(K.dp(c, stroke), strokeColor) }

    /** A raised card. Children sit inside its padding; the shadow room is part of it. */
    fun card(parent: LinearLayout, gap: Int = 14): LinearLayout {
        val c = parent.context
        val pad = K.dp(c, 18) + room(c)
        val card = K.column(c).apply { background = neu(c, Neu.Kind.RAISED, 20f); setPadding(pad, pad, pad, pad) }
        K.add(parent, card, gap)
        return card
    }

    /** Inset text-field background; [error] switches the border to red. */
    fun field(c: Context, error: Boolean = false): Drawable = neu(c, Neu.Kind.INSET, 14f, error)

    private fun styleButton(view: AppCompatButton, c: Context, label: String, sp: Float) = view.apply {
        text = label; isAllCaps = false; stateListAnimator = null; gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); typeface = ResourcesCompat.getFont(c, R.font.poppins_semibold)
    }

    /** The single solid action. */
    fun primaryButton(c: Context, label: String, icon: Int? = null, click: () -> Unit) = AppCompatButton(c).apply {
        styleButton(this, c, label, 15f)
        setTextColor(Color.WHITE)
        background = neu(c, Neu.Kind.PRIMARY, 16f)
        minHeight = K.dp(c, 58); minimumHeight = minHeight
        setPadding(K.dp(c, 20), 0, K.dp(c, 20), 0)
        icon?.let { res ->
            val glyph = c.getDrawable(res)?.mutate()?.apply { setTint(Color.WHITE); setBounds(0, 0, K.dp(c, 18), K.dp(c, 18)) }
            setCompoundDrawablesRelative(glyph, null, null, null); compoundDrawablePadding = K.dp(c, 8)
        }
        setOnClickListener { click() }
    }

    /** A raised secondary action: violet label, sinks in when pressed. */
    fun button(c: Context, label: String, icon: Int? = null, compact: Boolean = false, click: () -> Unit) = AppCompatButton(c).apply {
        styleButton(this, c, label, if (compact) 13f else 14f)
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(MUTED, PRIMARY_DARK)))
        background = neu(c, Neu.Kind.RAISED, 14f)
        // 44dp+ visible target plus the shadow room.
        minHeight = K.dp(c, if (compact) 54 else 58); minimumHeight = minHeight; minWidth = 0; minimumWidth = 0
        val side = K.dp(c, if (compact) 14 else 18) + room(c)
        setPadding(side, 0, side, 0)
        icon?.let { res ->
            val glyph = c.getDrawable(res)?.mutate()?.apply { setTint(PRIMARY_DARK); setBounds(0, 0, K.dp(c, 18), K.dp(c, 18)) }
            setCompoundDrawablesRelative(glyph, null, null, null); compoundDrawablePadding = K.dp(c, 8)
        }
        setOnClickListener { click() }
    }

    /** A raised round icon button (Back). */
    fun iconButton(c: Context, icon: Int, description: String, click: () -> Unit) = FrameLayout(c).apply {
        background = neu(c, Neu.Kind.RAISED, 24f)
        addView(K.icon(c, icon, INK, 20), FrameLayout.LayoutParams(K.dp(c, 20), K.dp(c, 20), Gravity.CENTER))
        contentDescription = description; isClickable = true; isFocusable = true; setOnClickListener { click() }
        layoutParams = ViewGroup.LayoutParams(K.dp(c, 58), K.dp(c, 58))
    }

    /** Tertiary action: violet text (with an optional icon), 44dp tall, no surface. */
    fun textButton(c: Context, label: String, icon: Int? = null, color: Int = PRIMARY_DARK, click: () -> Unit) =
        K.text(c, label, 14f, 1, color).apply {
            gravity = Gravity.CENTER_VERTICAL; minHeight = K.dp(c, 44); setPadding(K.dp(c, 2), 0, K.dp(c, 8), 0)
            icon?.let { res ->
                val glyph = c.getDrawable(res)?.mutate()?.apply { setTint(color); setBounds(0, 0, K.dp(c, 18), K.dp(c, 18)) }
                setCompoundDrawablesRelative(glyph, null, null, null); compoundDrawablePadding = K.dp(c, 6)
            }
            isClickable = true; isFocusable = true; setOnClickListener { click() }
            CoordinatorUi.interactive(this, 10)
        }

    /** A raised suggestion pill with a plus; adds something in one tap. */
    fun suggestion(c: Context, label: String, description: String, click: () -> Unit) = K.text(c, label, 13f, 1, PRIMARY_DARK).apply {
        gravity = Gravity.CENTER; minHeight = K.dp(c, 54)
        setPadding(K.dp(c, 14) + room(c), 0, K.dp(c, 16) + room(c), 0)
        background = neu(c, Neu.Kind.RAISED, 22f)
        val plus = c.getDrawable(R.drawable.co_ic_plus)?.mutate()?.apply { setTint(PRIMARY); setBounds(0, 0, K.dp(c, 16), K.dp(c, 16)) }
        setCompoundDrawablesRelative(plus, null, null, null); compoundDrawablePadding = K.dp(c, 6)
        contentDescription = description; isClickable = true; isFocusable = true; setOnClickListener { click() }
    }

    /** Two-state toggle: the "on" state sits pressed in (violet), "off" is raised. */
    fun toggle(c: Context, on: Boolean, onLabel: String, offLabel: String, description: String, click: () -> Unit) =
        K.text(c, if (on) onLabel else offLabel, 12f, 1, if (on) PRIMARY_DARK else MUTED).apply {
            gravity = Gravity.CENTER; minHeight = K.dp(c, 44); setPadding(K.dp(c, 12) + room(c), 0, K.dp(c, 12) + room(c), 0)
            background = neu(c, if (on) Neu.Kind.INSET else Neu.Kind.RAISED, 16f)
            contentDescription = description; isClickable = true; isFocusable = true; setOnClickListener { click() }
        }

    /** A hairline between flat list rows. */
    fun divider(c: Context) = View(c).apply { setBackgroundColor(DIVIDER); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }

    /**
     * Minimal underline tabs: labels with a violet indicator under the current one and a hairline below the row,
     * so navigation never looks like a field or a button.
     */
    fun tabs(parent: LinearLayout, labels: List<String>, selected: Int, choose: (Int) -> Unit): View {
        val c = parent.context
        val wrap = K.column(c)
        val row = K.hRow(c)
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val cell = FrameLayout(c).apply {
                minimumHeight = K.dp(c, 48)
                contentDescription = label; isClickable = true; isFocusable = true; isSelected = on
                setOnClickListener { if (!on) choose(i) }
                CoordinatorUi.interactive(this, 8, choice = true)
                K.asTab(this, on)
            }
            cell.addView(K.text(c, label, 14f, if (on) 1 else 0, if (on) PRIMARY_DARK else MUTED).apply {
                gravity = Gravity.CENTER; maxLines = 1; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, K.dp(c, 48), Gravity.TOP))
            cell.addView(View(c).apply {
                background = if (on) rounded(c, PRIMARY, 2) else null; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, K.dp(c, 3), Gravity.BOTTOM).apply {
                marginStart = K.dp(c, 14); marginEnd = K.dp(c, 14)
            })
            row.addView(cell, LinearLayout.LayoutParams(0, K.dp(c, 51), 1f))
        }
        wrap.addView(row)
        wrap.addView(divider(c), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, K.dp(c, 1))))
        parent.addView(wrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return wrap
    }

    /** A sentence-case field label, with "(optional)" in a quieter tone. */
    fun label(text: String, optional: Boolean): CharSequence =
        if (!optional) text else SpannableStringBuilder(text).apply {
            val start = length
            append("  (optional)")
            setSpan(ForegroundColorSpan(MUTED), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.NORMAL), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
}
