package com.example.kayara

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.ImageSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.doOnAttach
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Coordinator surfaces from the approved redesign: glass panels hold content, raised controls can be
 * pressed, recessed means selected or editable. Shadows are rendered once per size/state and cached.
 */
internal class CoordinatorSurface(res: Resources, private val kind: Int, private val radiusDp: Float) : Drawable() {
    companion object {
        const val GLASS = 0; const val RAISED = 1; const val RECESSED = 2; const val PRIMARY = 3
        const val DANGER = 4; const val SELECTED = 5; const val DANGER_SOLID = 6; const val FLAT = 7
        /** President glass (UniviaGlass.kind): translucent frosted panel, frosted control, translucent input well. */
        const val FROST = 8; const val FROST_RAISED = 9; const val WELL = 10
    }
    private val d = res.displayMetrics.density
    private val recess = res.getColor(R.color.co_recess, null)
    private val focus = res.getColor(R.color.co_violet, null)
    private var pressed = false; private var focused = false; private var enabled = true; private var selected = false
    private var cached: Bitmap? = null
    private val out = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    override fun isStateful() = true
    override fun onStateChange(state: IntArray): Boolean {
        val p = android.R.attr.state_pressed in state; val f = android.R.attr.state_focused in state
        val e = android.R.attr.state_enabled in state; val s = android.R.attr.state_selected in state
        if (p == pressed && f == focused && e == enabled && s == selected) return false
        pressed = p; focused = f; enabled = e; selected = s; cached = null; invalidateSelf(); return true
    }
    override fun onBoundsChange(bounds: Rect) { cached = null }
    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val bitmap = cached ?: render(bounds.width(), bounds.height()).also { cached = it }
        out.alpha = if (enabled) 255 else 112
        canvas.drawBitmap(bitmap, null, bounds, out)
    }
    private fun render(w: Int, h: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val lifted = kind != RECESSED && kind != FLAT && kind != WELL
        val r = if (lifted) RectF(2 * d, 1.5f * d, w - 2 * d, h - 3.5f * d) else RectF(d, d, w - d, h - d)
        if (r.width() <= 0 || r.height() <= 0) return bitmap
        val rad = minOf(radiusDp * d, r.height() / 2f)
        val press = pressed && (kind == RAISED || kind == DANGER || kind == FROST_RAISED)
        when {
            // Lavender-tinted so fields stay visible on white sheets and dialogs as well as on the aura.
            kind == WELL -> inset(c, r, rad, 0xA6F1EBFA.toInt())
            kind == FROST_RAISED && press -> inset(c, r, rad, 0xA6E9E0F8.toInt())
            kind == RECESSED || press -> inset(c, r, rad, if (kind == DANGER) 0xFFFCEFF2.toInt() else recess)
            // Frosted glass: translucent white over the President aura, a diagonal sheen and a white rim.
            kind == FROST -> { shadow(c, r, rad, 0x2E3B176A, true); fill(c, r, rad, intArrayOf(0xC2FFFFFF.toInt(), 0x7AFFFFFF)); sheen(c, r, rad); rim(c, r, rad) }
            kind == FROST_RAISED -> { shadow(c, r, rad, 0x383B176A, true); fill(c, r, rad, intArrayOf(0xD9FFFFFF.toInt(), 0x99FFFFFF.toInt())); sheen(c, r, rad); rim(c, r, rad) }
            kind == GLASS -> { shadow(c, r, rad, 0x243B176A, true); fill(c, r, rad, intArrayOf(0xE8FFFFFF.toInt(), 0xBDFAF7FF.toInt())); rim(c, r, rad) }
            kind == RAISED -> { shadow(c, r, rad, 0x2E3B176A, false); fill(c, r, rad, intArrayOf(Color.WHITE, 0xFFF3EEFA.toInt())); rim(c, r, rad) }
            kind == PRIMARY -> { shadow(c, r, rad, 0x5C1558BB, false); fill(c, r, rad, if (pressed) intArrayOf(0xFF0B3170.toInt(), 0xFF0F4A9E.toInt(), 0xFF0663A5.toInt()) else intArrayOf(0xFF103E8C.toInt(), 0xFF1558BB.toInt(), 0xFF0875C1.toInt())) }
            kind == SELECTED -> { shadow(c, r, rad, 0x5C5B21B6, false); fill(c, r, rad, intArrayOf(0xFF5B21B6.toInt(), 0xFF7C3AED.toInt())) }
            kind == DANGER -> { shadow(c, r, rad, 0x2E3B176A, false); fill(c, r, rad, intArrayOf(Color.WHITE, 0xFFFCF2F5.toInt())); stroke(c, r, rad, 0xFFF0C8D2.toInt(), d) }
            kind == DANGER_SOLID -> { shadow(c, r, rad, 0x5CAC3C4E, false); fill(c, r, rad, if (pressed) intArrayOf(0xFF8E2F3F.toInt(), 0xFF8E2F3F.toInt()) else intArrayOf(0xFFAC3C4E.toInt(), 0xFFA0364A.toInt())) }
        }
        if (focused) stroke(c, r, rad, focus, 2 * d)
        return bitmap
    }
    private fun path(r: RectF, rad: Float) = Path().apply { addRoundRect(r, rad, rad, Path.Direction.CW) }
    /** Soft violet shadow from an upper-left light; glass keeps it outside so the pane stays translucent. */
    private fun shadow(c: Canvas, r: RectF, rad: Float, color: Int, outsideOnly: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE; setShadowLayer(4 * d, 1.2f * d, 2.2f * d, color) }
        val save = c.save()
        if (outsideOnly) { if (Build.VERSION.SDK_INT >= 26) c.clipOutPath(path(r, rad)) else @Suppress("DEPRECATION") c.clipPath(path(r, rad), Region.Op.DIFFERENCE) }
        c.drawRoundRect(r, rad, rad, p)
        c.restoreToCount(save)
    }
    private fun fill(c: Canvas, r: RectF, rad: Float, colors: IntArray) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(r.left, r.top, r.right, r.bottom, colors, null, Shader.TileMode.CLAMP) }
        c.drawRoundRect(r, rad, rad, p)
    }
    private fun rim(c: Canvas, r: RectF, rad: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = d
            shader = LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(Color.WHITE, 0x99FFFFFF.toInt()), null, Shader.TileMode.CLAMP)
        }
        val inner = RectF(r).apply { inset(d / 2, d / 2) }
        c.drawRoundRect(inner, rad, rad, p)
    }
    /** Light catching the glass from the upper left. */
    private fun sheen(c: Canvas, r: RectF, rad: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(r.left, r.top, r.left + r.width() * .4f, r.top + r.height() * .7f, 0x73FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(r, rad, rad, p)
    }
    private fun stroke(c: Canvas, r: RectF, rad: Float, color: Int, width: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = width; this.color = color }
        val inner = RectF(r).apply { inset(width / 2, width / 2) }
        c.drawRoundRect(inner, rad, rad, p)
    }
    /** Pressed-in look: fill, then a dark inner shadow from the top-left and a light one from the bottom-right. */
    private fun inset(c: Canvas, r: RectF, rad: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        c.drawRoundRect(r, rad, rad, p)
        val save = c.save(); c.clipPath(path(r, rad))
        val ring = RectF(r).apply { inset(-3 * d, -3 * d) }
        p.style = Paint.Style.STROKE; p.strokeWidth = 6 * d
        p.setShadowLayer(4 * d, 1.5f * d, 2 * d, 0x423B176A)
        c.drawRoundRect(ring, rad + 3 * d, rad + 3 * d, p)
        p.setShadowLayer(3 * d, -1.5f * d, -1.5f * d, 0xF0FFFFFF.toInt())
        c.drawRoundRect(ring, rad + 3 * d, rad + 3 * d, p)
        c.restoreToCount(save)
    }
    override fun setAlpha(alpha: Int) { out.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { out.colorFilter = colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Requirement progress: one segment per requirement, so a missing file is visible at a glance. */
internal class CoordinatorSegmentBar(context: Context) : View(context) {
    var total = 6; set(value) { field = value.coerceAtLeast(1); describe(); invalidate() }
    var filled = 0; set(value) { field = value.coerceAtLeast(0); describe(); invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    init { describe() }
    private fun describe() { contentDescription = "$filled of $total requirements uploaded"; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (10 * d).toInt())
    override fun onDraw(canvas: Canvas) {
        val gap = 5 * d; val w = (width - gap * (total - 1)) / total; val rad = 4 * d
        for (i in 0 until total) {
            val r = RectF(i * (w + gap), d, i * (w + gap) + w, d + 8 * d)
            if (i < filled) { p.shader = LinearGradient(r.left, 0f, r.right, 0f, 0xFF6D28D9.toInt(), 0xFF8B5CF6.toInt(), Shader.TileMode.CLAMP); p.color = Color.WHITE }
            else { p.shader = null; p.color = context.getColor(R.color.co_recess) }
            canvas.drawRoundRect(r, rad, rad, p)
        }
    }
}

internal object CoordinatorKit {
    enum class Tone(val bg: Int, val fg: Int) {
        VIOLET(0xFFEFE7FD.toInt(), 0xFF6D28D9.toInt()), BLUE(0xFFE1ECFA.toInt(), 0xFF1558BB.toInt()), ORANGE(0xFFFFEBDD.toInt(), 0xFFC2410C.toInt()),
        GREEN(0xFFDFF1E8.toInt(), 0xFF276653.toInt()), ROSE(0xFFFBE5EC.toInt(), 0xFFAC3C4E.toInt()), SLATE(0xFFECE7F2.toInt(), 0xFF5A4E66.toInt())
    }
    enum class Pill(val bg: Int, val fg: Int) {
        OK(0xFFDCEFE5.toInt(), 0xFF276653.toInt()), WARN(0xFFFFEAD9.toInt(), 0xFF9A3412.toInt()), BAD(0xFFFBE4EA.toInt(), 0xFFAC3C4E.toInt()),
        MUTED(0xFFECE7F2.toInt(), 0xFF55496A.toInt()), VIOLET(0xFFEFE7FD.toInt(), 0xFF5B21B6.toInt()), OUTLINE(Color.TRANSPARENT, 0xFF665672.toInt())
    }
    enum class Style { PRIMARY, SECONDARY, DANGER, DANGER_SOLID, GHOST }
    private val ORG_COLORS = intArrayOf(0xFF4338CA.toInt(), 0xFF0E7490.toInt(), 0xFF7C3AED.toInt(), 0xFFB45309.toInt(), 0xFFBE185D.toInt(), 0xFF15803D.toInt(),
        0xFF1D4ED8.toInt(), 0xFF9333EA.toInt(), 0xFF0F766E.toInt(), 0xFFC2410C.toInt(), 0xFFA21CAF.toInt(), 0xFF047857.toInt())

    fun dp(c: Context, n: Number) = (n.toFloat() * c.resources.displayMetrics.density).toInt()
    fun large(c: Context) = c.resources.configuration.fontScale >= 1.3f
    fun wide(c: Context) = c.resources.configuration.screenWidthDp >= 600
    /** Inside the President workspace panels and controls turn to frosted glass (UniviaGlass); elsewhere unchanged. */
    fun surface(c: Context, kind: Int, radius: Float) = CoordinatorSurface(c.resources, if (UniviaGlass.on(c)) UniviaGlass.kind(kind) else kind, radius)
    private fun font(c: Context, weight: Int) = ResourcesCompat.getFont(c, when (weight) { 2 -> R.font.poppins_bold; 1 -> R.font.poppins_semibold; else -> R.font.poppins_regular })

    fun text(c: Context, value: CharSequence, sp: Float = 13f, weight: Int = 0, color: Int = c.getColor(R.color.co_ink)) = TextView(c).apply {
        text = value; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); typeface = font(c, weight); setTextColor(color)
        includeFontPadding = false; setLineSpacing(dp(c, 2).toFloat(), 1f)
    }
    fun secondary(c: Context, value: CharSequence, sp: Float = 12f) = text(c, value, sp, 0, c.getColor(R.color.co_ink_secondary))
    fun add(parent: ViewGroup, view: View, gap: Int = 12, width: Int = ViewGroup.LayoutParams.MATCH_PARENT) {
        parent.addView(view, LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(parent.context, gap) })
    }
    fun column(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    fun hRow(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    fun icon(c: Context, res: Int, color: Int, size: Int = 20) = ImageView(c).apply {
        setImageResource(res); imageTintList = ColorStateList.valueOf(color); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(c, size), dp(c, size))
    }
    /** An inline icon in running text (for example the clock before "Waiting 9 days"). */
    fun withIcon(c: Context, res: Int, color: Int, label: CharSequence, sizeSp: Float = 13f): CharSequence {
        val drawable = c.getDrawable(res)?.mutate() ?: return label
        val px = (sizeSp * c.resources.displayMetrics.scaledDensity).toInt()
        drawable.setBounds(0, 0, px, px); drawable.setTint(color)
        return SpannableStringBuilder("  ").append(label).apply {
            setSpan(ImageSpan(drawable, ImageSpan.ALIGN_BOTTOM), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(color), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    fun joinMeta(vararg parts: CharSequence?): CharSequence {
        val shown = parts.filterNotNull().filter { it.isNotBlank() }
        val out = SpannableStringBuilder()
        shown.forEachIndexed { i, part -> if (i > 0) out.append("  ·  "); out.append(part) }
        return out
    }

    // ---------- Header ----------
    fun header(parent: LinearLayout, title: String, subtitle: String = "", back: (() -> Unit)? = null, actions: List<View> = emptyList(), detail: Boolean = back != null) {
        val c = parent.context
        val row = hRow(c)
        if (back != null) row.addView(iconButton(c, R.drawable.co_ic_back, "Back", raised = false, click = back), LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)).apply { marginStart = -dp(c, 6) })
        val heading = text(c, title, if (detail) 17f else 22f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }
        row.addView(heading, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (back != null) dp(c, 2) else 0 })
        actions.forEach { row.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(c, 8) }) }
        add(parent, row, if (subtitle.isBlank()) 14 else 4)
        if (subtitle.isNotBlank()) add(parent, secondary(c, subtitle, 13f), 14)
    }
    fun iconButton(c: Context, res: Int, description: String, raised: Boolean = true, dot: Boolean = false, click: () -> Unit) = FrameLayout(c).apply {
        val size = dp(c, 48)
        minimumWidth = size; minimumHeight = size
        background = if (raised) surface(c, CoordinatorSurface.RAISED, 24f) else null
        addView(icon(c, res, c.getColor(R.color.co_deep), 22), FrameLayout.LayoutParams(dp(c, 22), dp(c, 22), Gravity.CENTER))
        if (dot) addView(View(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c.getColor(R.color.co_badge)); setStroke(dp(c, 2), Color.WHITE) } },
            FrameLayout.LayoutParams(dp(c, 11), dp(c, 11), Gravity.TOP or Gravity.END).apply { topMargin = dp(c, 10); marginEnd = dp(c, 11) })
        contentDescription = description; isClickable = true; isFocusable = true; setOnClickListener { click() }
        CoordinatorUi.interactive(this, 24)
        layoutParams = ViewGroup.LayoutParams(size, size)
        // Every role's bell is the violet gem (2026-11-19).
        if (res == R.drawable.co_ic_bell && raised) UniviaGlass.bell(this, getChildAt(0) as ImageView)
    }

    // ---------- Sections and lists ----------
    fun section(parent: LinearLayout, title: CharSequence, trailing: View? = null): LinearLayout {
        val c = parent.context
        val row = hRow(c).apply { minimumHeight = dp(c, 28) }
        row.addView(text(c, title, 15f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        trailing?.let { row.addView(it) }
        add(parent, row, 8)
        return row
    }
    fun link(c: Context, label: String, click: () -> Unit) = text(c, label, 12f, 1, c.getColor(R.color.co_violet)).apply {
        minHeight = dp(c, 44); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(c, 8), 0, dp(c, 4), 0)
        val chevron = c.getDrawable(R.drawable.co_ic_chevron)?.mutate()?.apply { setTint(c.getColor(R.color.co_violet)); setBounds(0, 0, dp(c, 14), dp(c, 14)) }
        setCompoundDrawablesRelative(null, null, chevron, null); compoundDrawablePadding = dp(c, 2)
        isClickable = true; isFocusable = true; setOnClickListener { click() }; CoordinatorUi.interactive(this, 12)
    }
    fun metaText(c: Context, value: CharSequence) = secondary(c, value, 12f)
    fun group(parent: LinearLayout, gap: Int = 14): LinearLayout {
        val c = parent.context
        val g = column(c).apply { background = surface(c, CoordinatorSurface.GLASS, 20f); setPadding(dp(c, 2), dp(c, 5), dp(c, 2), dp(c, 7)) }
        add(parent, g, gap); return g
    }
    /** A list row inside a [group]. Rows after the first get an inset divider; long trailing pills move under the text. */
    fun row(group: LinearLayout, lead: View?, title: CharSequence, meta: CharSequence? = null, trail: View? = null, below: Boolean = false, click: (() -> Unit)? = null): LinearLayout {
        val c = group.context
        if (group.childCount > 0) group.addView(View(c).apply { setBackgroundColor(c.getColor(R.color.co_line)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(c, 1))).apply { marginStart = dp(c, if (lead == null) 14 else 66); marginEnd = dp(c, 14) })
        val row = hRow(c).apply { minimumHeight = dp(c, 60); setPadding(dp(c, 12), dp(c, 10), dp(c, 10), dp(c, 10)) }
        lead?.let { row.addView(it) }
        val body = column(c)
        body.addView(text(c, title, 14f, 1))
        if (!meta.isNullOrBlank()) body.addView(metaText(c, meta), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 3) })
        row.addView(body, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (lead == null) dp(c, 2) else dp(c, 12) })
        if (trail != null) {
            if (below || large(c)) body.addView(trail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 6) })
            else row.addView(trail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(c, 8) })
        }
        if (click != null) {
            row.addView(icon(c, R.drawable.co_ic_chevron, c.getColor(R.color.co_chevron), 18), LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)).apply { marginStart = dp(c, 6) })
            row.isClickable = true; row.isFocusable = true; row.setOnClickListener { click() }
            CoordinatorUi.interactive(row, 16)
        }
        group.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }
    fun tile(c: Context, res: Int, tone: Tone, size: Int = 40) = FrameLayout(c).apply {
        val glyph = if (size >= 40) 20 else 17
        background = GradientDrawable().apply { setColor(tone.bg); cornerRadius = dp(c, size * 0.3f).toFloat() }
        addView(icon(c, res, tone.fg, glyph), FrameLayout.LayoutParams(dp(c, glyph), dp(c, glyph), Gravity.CENTER))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(c, size), dp(c, size))
    }
    fun numberTile(c: Context, n: Int, tone: Tone) = FrameLayout(c).apply {
        background = GradientDrawable().apply { setColor(tone.bg); cornerRadius = dp(c, 12).toFloat() }
        addView(text(c, n.toString(), 13f, 1, tone.fg).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(c, 40), dp(c, 40))
    }
    fun orgColor(key: String) = ORG_COLORS[(key.hashCode() and 0x7FFFFFFF) % ORG_COLORS.size]
    fun monogram(c: Context, label: String, color: Int, size: Int) = TextView(c).apply {
        text = label; gravity = Gravity.CENTER; setTextColor(Color.WHITE); typeface = font(c, 1); includeFontPadding = false
        setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(c, size * if (label.length >= 3) 0.28f else 0.34f).toFloat())
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(c, size), dp(c, size))
    }
    fun orgAvatar(c: Context, org: CoordinatorEntry?, size: Int = 40): View {
        val name = org?.name ?: "Organization"
        val url = org?.text("avatarUrl").orEmpty()
        if (url.isNotBlank()) return StudentShowcaseUi.avatar(c, name, url, size).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        val code = org?.text("shortCode").orEmpty().ifBlank { name.split(Regex("\\s+")).filter { it.isNotBlank() && it.lowercase() !in setOf("of", "and", "the", "&") }.take(3).joinToString("") { it.take(1) } }
        return monogram(c, code.uppercase().take(3), orgColor(org?.id ?: name), size)
    }
    fun personAvatar(c: Context, name: String, url: String = "", size: Int = 40): View = StudentShowcaseUi.avatar(c, name.ifBlank { "Member" }, url, size).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    fun pill(c: Context, label: String, tone: Pill, dot: Boolean = true) = text(c, label, 11f, 1, tone.fg).apply {
        background = GradientDrawable().apply { setColor(tone.bg); cornerRadius = dp(c, 999).toFloat(); if (tone == Pill.OUTLINE) setStroke(dp(c, 1), 0xFFC4B5D8.toInt()) }
        setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4)); gravity = Gravity.CENTER_VERTICAL; maxLines = 2
        if (dot) {
            val marker = GradientDrawable().apply { shape = GradientDrawable.OVAL; if (tone == Pill.OUTLINE) setStroke(dp(c, 1.5f), tone.fg) else setColor(tone.fg); setSize(dp(c, 6), dp(c, 6)) }
            setCompoundDrawablesRelativeWithIntrinsicBounds(marker, null, null, null); compoundDrawablePadding = dp(c, 6)
        }
    }
    /** Status words used across Coordinator data, mapped to one tone each; the label always carries the meaning. */
    fun statusPill(c: Context, label: String): TextView {
        val l = label.lowercase()
        val tone = when {
            l.contains("unavailable") -> Pill.OUTLINE
            l.contains("reject") || l == "missing" -> Pill.BAD
            l in setOf("active", "approved", "signed", "reviewed", "uploaded", "verified", "current officer") -> Pill.OK
            l.contains("renewal") || l.contains("pending") || l.contains(" of ") || l.contains("revision") -> Pill.WARN
            l.contains("inactive") || l == "draft" || l == "archived" -> Pill.MUTED
            else -> Pill.VIOLET
        }
        return pill(c, label, tone)
    }
    fun orgStatusPill(c: Context, status: CoordinatorOrgStatus) = when (status) {
        CoordinatorOrgStatus.ACTIVE -> pill(c, "Active", Pill.OK)
        CoordinatorOrgStatus.RENEWAL -> pill(c, "For renewal", Pill.WARN)
        CoordinatorOrgStatus.INACTIVE -> pill(c, "Inactive", Pill.MUTED)
        CoordinatorOrgStatus.UNKNOWN -> pill(c, "Status unavailable", Pill.OUTLINE)
    }
    fun count(c: Context, n: Int) = text(c, n.toString(), 11f, 1, Color.WHITE).apply {
        gravity = Gravity.CENTER; minWidth = dp(c, 24); minHeight = dp(c, 24); setPadding(dp(c, 7), 0, dp(c, 7), 0)
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF5B21B6.toInt(), 0xFF7C3AED.toInt())).apply { cornerRadius = dp(c, 12).toFloat() }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    // ---------- Filters and view switches ----------
    /** Filter chips with counts in their own badges; the row scrolls and fades at its edges when it doesn't fit. */
    fun chips(parent: LinearLayout, items: List<Pair<String, Int?>>, selected: Int, choose: (Int) -> Unit): HorizontalScrollView {
        val c = parent.context
        val gutter = dp(c, 14)
        val strip = hRow(c).apply { setPadding(gutter, dp(c, 2), gutter, dp(c, 6)) }
        items.forEachIndexed { i, (label, n) ->
            val on = i == selected
            val chip = hRow(c).apply {
                minimumHeight = dp(c, 44); setPadding(dp(c, 16), 0, if (n == null) dp(c, 16) else dp(c, 7), 0)
                background = surface(c, if (on) CoordinatorSurface.SELECTED else CoordinatorSurface.RAISED, 22f)
                addView(text(c, label, 12f, if (on) 1 else 0, if (on) Color.WHITE else c.getColor(R.color.co_ink)))
                if (n != null) addView(text(c, n.toString(), 11f, 1, if (on) Color.WHITE else c.getColor(R.color.co_deep)).apply {
                    gravity = Gravity.CENTER; minWidth = dp(c, 26); minHeight = dp(c, 26); setPadding(dp(c, 7), 0, dp(c, 7), 0)
                    background = GradientDrawable().apply { cornerRadius = dp(c, 13).toFloat(); setColor(if (on) 0x38FFFFFF else c.getColor(R.color.co_recess)) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(c, 8) })
                contentDescription = if (n == null) label else "$label, $n"
                isSelected = on; isClickable = true; isFocusable = true; setOnClickListener { choose(i) }
                CoordinatorUi.interactive(this, 22, choice = true)
            }
            strip.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(c, 8) })
        }
        val scroll = HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false; isHorizontalFadingEdgeEnabled = true; setFadingEdgeLength(dp(c, 28)); clipToPadding = false; addView(strip)
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        parent.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = -gutter; marginEnd = -gutter; bottomMargin = dp(c, 10)
        })
        // The row reaches into the page gutter (negative margins above) so a chip that doesn't fit runs to the screen
        // edge and fades out. The containers between the row and the scrolling page would otherwise clip it flat at the
        // page margin, which reads as a cut-off chip. Stop at the scrolling page; it already draws into its padding.
        scroll.doOnAttach { row ->
            var p = row.parent
            var levels = 0
            while (p is ViewGroup && p !is androidx.core.widget.NestedScrollView && p !is android.widget.ScrollView &&
                p !is androidx.recyclerview.widget.RecyclerView && levels++ < 4) {
                p.clipChildren = false; p.clipToPadding = false; p = p.parent
            }
        }
        // Keep the chosen chip in view after a re-render.
        scroll.post { strip.getChildAt(selected)?.let { chip -> if (chip.right > scroll.width) scroll.scrollTo(chip.left - gutter, 0) } }
        return scroll
    }
    /** A view switch: recessed track with the current view raised out of it. */
    fun segmented(parent: LinearLayout, labels: List<String>, selected: Int, small: Boolean = false, gap: Int = 14, choose: (Int) -> Unit): View {
        val c = parent.context
        val track = hRow(c).apply { background = surface(c, CoordinatorSurface.RECESSED, 16f); setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4)) }
        val scroll = large(c) || labels.size > 4
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val seg = text(c, label, if (small) 11f else 12f, if (on) 1 else 0, c.getColor(if (on) R.color.co_deep else R.color.co_ink_secondary)).apply {
                gravity = Gravity.CENTER; minHeight = dp(c, if (small) 36 else 42); setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6)); maxLines = 1
                background = if (on) surface(c, CoordinatorSurface.RAISED, 12f) else null
                isSelected = on; isClickable = true; isFocusable = true; setOnClickListener { if (!on) choose(i) }
                CoordinatorUi.interactive(this, 12, choice = true)
                minimumWidth = 0
            }
            if (!scroll) { seg.setPadding(dp(c, 4), dp(c, 6), dp(c, 4), dp(c, 6)); fitOneLine(seg, if (small) 9f else 10f) }
            track.addView(seg, if (scroll) LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val view: View = if (scroll) HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(track) } else track
        add(parent, view, gap)
        return view
    }

    /**
     * Keeps a label whole on one line: once laid out, shrinks it just enough to fit its width (never below
     * [minSp]), so equal-width segments show "Documents" instead of "Docume". Works on every API level.
     */
    fun fitOneLine(view: TextView, minSp: Float, wordsOnly: Boolean = false) {
        val preferred = view.textSize
        view.maxLines = if (wordsOnly) 3 else 1
        view.addOnLayoutChangeListener { v, l, _, r, _, ol, _, or, _ ->
            if (r - l == or - ol && (v as TextView).getTag(R.id.navLabelFitted) == true) return@addOnLayoutChangeListener
            val tv = v as TextView
            val room = (r - l) - tv.paddingLeft - tv.paddingRight
            if (room <= 0) return@addOnLayoutChangeListener
            val paint = android.text.TextPaint(tv.paint)
            val floor = minSp * tv.resources.displayMetrics.scaledDensity
            val step = tv.resources.displayMetrics.density * 0.5f
            val text = tv.text.toString()
            fun widest(size: Float): Float { paint.textSize = size; return text.split(Regex("\\s+")).maxOfOrNull { paint.measureText(it) } ?: 0f }
            fun whole(size: Float): Float { paint.textSize = size; return paint.measureText(text) }
            var size = preferred
            if (!wordsOnly) while (size > floor && whole(size) > room) size -= step
            if (wordsOnly || whole(size) > room) {
                // Too long for one line even at the floor: wrap between words, never inside one.
                size = preferred
                while (size > floor && widest(size) > room) size -= step
                tv.maxLines = 3
            }
            tv.setTag(R.id.navLabelFitted, true)
            if (kotlin.math.abs(tv.textSize - size) > 0.5f) tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        }
    }

    // ---------- Tiles, cards and states ----------
    fun metric(c: Context, label: String, value: String, sub: String, res: Int, tone: Tone, click: () -> Unit) = column(c).apply {
        background = surface(c, CoordinatorSurface.RAISED, 20f); setPadding(dp(c, 16), dp(c, 14), dp(c, 14), dp(c, 16)); minimumHeight = dp(c, 112)
        // Narrow tiles (small phones, large text, the tablet's two-column Home) stack the icon above the label.
        if (large(c) || wide(c) || c.resources.configuration.screenWidthDp < 360) {
            addView(tile(c, res, tone, 32))
            addView(secondary(c, label, 12f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 8) })
        } else {
            val top = hRow(c).apply { gravity = Gravity.TOP }
            top.addView(secondary(c, label, 12f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            top.addView(tile(c, res, tone, 32))
            addView(top)
        }
        addView(text(c, value, 26f, 1, c.getColor(R.color.co_deep)).apply { fontFeatureSettings = "tnum" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 10) })
        addView(secondary(c, sub, 11f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 2) })
        contentDescription = "$label, $value. $sub"; isClickable = true; isFocusable = true; setOnClickListener { click() }
        CoordinatorUi.interactive(this, 20)
    }
    /** A tool tile. With glass on (every role) it is the frosted card with a glossy icon used on the President's Home. */
    fun tool(c: Context, label: String, res: Int, tone: Tone, click: () -> Unit): LinearLayout =
        if (UniviaGlass.on(c)) UniviaGlass.tool(c, label, "", res, UniviaGlass.Gem.of(tone), click) else column(c).apply {
        gravity = Gravity.CENTER_HORIZONTAL; background = surface(c, CoordinatorSurface.RAISED, 18f); setPadding(dp(c, 6), dp(c, 14), dp(c, 6), dp(c, 14)); minimumHeight = dp(c, 100)
        addView(tile(c, res, tone))
        addView(text(c, label, 12f, 0).apply { gravity = Gravity.CENTER; fitOneLine(this, 9f, wordsOnly = true) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 8) })
        contentDescription = label; isClickable = true; isFocusable = true; setOnClickListener { click() }
        CoordinatorUi.interactive(this, 18)
    }
    /** Lays [views] out in rows of [columns] equal cells with matching gaps. */
    fun grid(parent: LinearLayout, views: List<View>, columns: Int, gap: Int = 10, bottom: Int = 14, equal: Boolean = false) {
        val c = parent.context
        val rows = views.chunked(columns)
        rows.forEachIndexed { r, cells ->
            // Cells wrap their content (tiles carry a minimum height); match-parent heights stretched them on the tablet's two-column Home.
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
            for (i in 0 until columns) {
                val cell = cells.getOrNull(i) ?: View(c)
                // equal: every tile in a row takes the tallest tile's height (tool labels that wrap to two lines).
                row.addView(cell, LinearLayout.LayoutParams(0, if (equal) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i < columns - 1) marginEnd = dp(c, gap) })
            }
            add(parent, row, if (r == rows.lastIndex) bottom else gap)
        }
    }
    fun card(parent: LinearLayout, gap: Int = 14): LinearLayout {
        val c = parent.context
        val card = column(c).apply { background = surface(c, CoordinatorSurface.GLASS, 20f); setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 18)) }
        add(parent, card, gap); return card
    }
    fun identity(card: LinearLayout, lead: View, title: String, subtitle: String, trailing: View? = null, gap: Int = 12) {
        val c = card.context
        val row = hRow(c)
        row.addView(lead)
        val copy = column(c)
        copy.addView(text(c, title, 15f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) })
        if (subtitle.isNotBlank()) copy.addView(secondary(c, subtitle, 12f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 3) })
        row.addView(copy, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(c, 12) })
        trailing?.let { row.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(c, 8) }) }
        add(card, row, gap)
    }
    /** Small facts under an identity line (status pill, "Submitted Nov 10", submitter): two per line, then wrapped. */
    fun metaFlow(card: LinearLayout, items: List<View>, gap: Int = 12) {
        val c = card.context
        val wrap = column(c)
        val perLine = if (large(c)) 1 else 2
        items.chunked(perLine).forEachIndexed { i, chunk ->
            val line = hRow(c)
            chunk.forEach { line.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(c, 12) }) }
            wrap.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) topMargin = dp(c, 6) })
        }
        add(card, wrap, gap)
    }
    fun fact(c: Context, res: Int, label: CharSequence) = secondary(c, withIcon(c, res, c.getColor(R.color.co_ink_secondary), label, 12f), 12f)
    /** A recessed strip of figures: value above label, divided by fine white rules. */
    fun facts(parent: LinearLayout, items: List<Pair<String, String>>, gap: Int = 0) {
        val c = parent.context
        val strip = column(c).apply { background = surface(c, CoordinatorSurface.RECESSED, 14f); setPadding(dp(c, 4), dp(c, 10), dp(c, 4), dp(c, 10)) }
        val perRow = if (large(c)) 2 else items.size
        items.chunked(perRow).forEachIndexed { r, chunk ->
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEachIndexed { i, (value, label) ->
                if (i > 0) row.addView(View(c).apply { setBackgroundColor(0xD9FFFFFF.toInt()) }, LinearLayout.LayoutParams(maxOf(1, dp(c, 1)), ViewGroup.LayoutParams.MATCH_PARENT))
                row.addView(column(c).apply {
                    gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(c, 4), 0, dp(c, 4), 0)
                    addView(text(c, value, 14f, 1, c.getColor(R.color.co_deep)).apply { gravity = Gravity.CENTER })
                    addView(secondary(c, label, 11f).apply { gravity = Gravity.CENTER; fitOneLine(this, 8.5f, wordsOnly = true) },LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 2) })
                    contentDescription = "$label: $value"; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            strip.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (r > 0) topMargin = dp(c, 10) })
        }
        add(parent, strip, gap)
    }
    fun kv(parent: LinearLayout, rows: List<Pair<String, String>>, gap: Int = 14): LinearLayout {
        val c = parent.context
        val g = group(parent, gap)
        rows.forEachIndexed { i, (k, v) ->
            if (i > 0) g.addView(View(c).apply { setBackgroundColor(c.getColor(R.color.co_line)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(c, 1))).apply { marginStart = dp(c, 14); marginEnd = dp(c, 14) })
            val row = if (large(c)) column(c) else hRow(c)
            row.setPadding(dp(c, 16), dp(c, 11), dp(c, 16), dp(c, 11))
            row.addView(secondary(c, k, 12f), if (large(c)) LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(text(c, v, 12f, 1).apply { gravity = if (large(c)) Gravity.START else Gravity.END }, LinearLayout.LayoutParams(if (large(c)) ViewGroup.LayoutParams.WRAP_CONTENT else 0, ViewGroup.LayoutParams.WRAP_CONTENT, if (large(c)) 0f else 1.4f))
            g.addView(row)
        }
        return g
    }
    fun prose(parent: LinearLayout, value: CharSequence, gap: Int = 14) = text(parent.context, value, 13f).apply {
        background = surface(context, CoordinatorSurface.GLASS, 20f); setPadding(dp(context, 18), dp(context, 14), dp(context, 18), dp(context, 16))
        setLineSpacing(dp(context, 4).toFloat(), 1f); add(parent, this, gap)
    }
    fun note(parent: LinearLayout, value: CharSequence, warn: Boolean = false, gap: Int = 14) = hRow(parent.context).apply {
        val c = parent.context
        gravity = Gravity.TOP
        background = GradientDrawable().apply { cornerRadius = dp(c, 12).toFloat(); setColor(if (warn) 0xFFFFEAD9.toInt() else 0xFFEFE7FD.toInt()) }
        setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10))
        val color = if (warn) 0xFF7C2D12.toInt() else 0xFF4C1D95.toInt()
        addView(icon(c, if (warn) R.drawable.co_ic_alert else R.drawable.co_ic_info, color, 17), LinearLayout.LayoutParams(dp(c, 17), dp(c, 17)).apply { topMargin = dp(c, 1) })
        addView(text(c, value, 12f, 0, color), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(c, 8) })
        add(parent, this, gap)
    }
    fun fine(parent: LinearLayout, value: CharSequence, gap: Int = 14) = secondary(parent.context, value, 11f).apply { setPadding(dp(context, 2), 0, dp(context, 2), 0); add(parent, this, gap) }
    fun state(parent: LinearLayout, res: Int, title: String, body: String, action: Pair<String, () -> Unit>? = null, gap: Int = 14) {
        val c = parent.context
        val box = column(c).apply { gravity = Gravity.CENTER_HORIZONTAL; background = surface(c, CoordinatorSurface.GLASS, 20f); setPadding(dp(c, 22), dp(c, 26), dp(c, 22), dp(c, 26)) }
        box.addView(FrameLayout(c).apply {
            background = surface(c, CoordinatorSurface.RECESSED, 32f)
            addView(icon(c, res, c.getColor(R.color.co_violet), 24), FrameLayout.LayoutParams(dp(c, 24), dp(c, 24), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(c, 64), dp(c, 64)))
        box.addView(text(c, title, 15f, 1, c.getColor(R.color.co_deep)).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 12) })
        box.addView(secondary(c, body, 13f).apply { gravity = Gravity.CENTER; setLineSpacing(dp(c, 3).toFloat(), 1f) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 6) })
        action?.let { (label, click) -> box.addView(button(c, label, Style.SECONDARY, null, click), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 14) }) }
        add(parent, box, gap)
    }

    // ---------- Buttons, decision bar and sheets ----------
    fun button(c: Context, label: String, style: Style = Style.PRIMARY, res: Int? = null, click: () -> Unit) = AppCompatButton(c).apply {
        text = label; isAllCaps = false; setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); typeface = font(c, 1); stateListAnimator = null
        minHeight = dp(c, 48); minimumHeight = dp(c, 48); setPadding(dp(c, 18), dp(c, 6), dp(c, 18), dp(c, 8)); gravity = Gravity.CENTER
        val fg = when (style) { Style.PRIMARY, Style.DANGER_SOLID -> Color.WHITE; Style.DANGER -> c.getColor(R.color.co_bad); Style.SECONDARY -> c.getColor(R.color.co_deep); Style.GHOST -> c.getColor(R.color.co_violet) }
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf((fg and 0x00FFFFFF) or 0x8C000000.toInt(), fg)))
        background = when (style) {
            Style.PRIMARY -> surface(c, CoordinatorSurface.PRIMARY, 24f); Style.DANGER -> surface(c, CoordinatorSurface.DANGER, 24f)
            Style.DANGER_SOLID -> surface(c, CoordinatorSurface.DANGER_SOLID, 24f); Style.SECONDARY -> surface(c, CoordinatorSurface.RAISED, 24f); Style.GHOST -> null
        }
        if (style == Style.PRIMARY) tag = "primary"
        if (res != null) {
            val glyph = c.getDrawable(res)?.mutate()?.apply { setTint(fg); setBounds(0, 0, dp(c, 17), dp(c, 17)) }
            setCompoundDrawablesRelative(glyph, null, null, null); compoundDrawablePadding = dp(c, 8)
        }
        setOnClickListener { click() }
        CoordinatorUi.interactive(this, 24)
    }
    /** The fixed bar that holds a review's decisions, so nobody scrolls past the documents to act. */
    fun decisionBar(c: Context, buttons: List<AppCompatButton>): LinearLayout {
        val bar = LinearLayout(c).apply {
            id = R.id.coDecisionBar
            orientation = if (large(c)) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 14))
            background = if (UniviaGlass.on(c)) GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xE0FFFFFF.toInt(), 0xF5F4EFFB.toInt())).apply {
                val r = dp(c, 24).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f); setStroke(dp(c, 1), 0xE6FFFFFF.toInt())
            } else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xD9F6F2FB.toInt(), 0xFAF3EEFA.toInt()))
            ViewCompat.setAccessibilityPaneTitle(this, "Decision")
            isClickable = true
        }
        val ordered = if (large(c)) buttons.sortedBy { if (it.tag == "primary") 0 else 1 } else buttons
        ordered.forEachIndexed { i, b ->
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); b.setPadding(dp(c, 10), dp(c, 6), dp(c, 10), dp(c, 8))
            bar.addView(b, if (large(c)) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) topMargin = dp(c, 6) }
                else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, if (b.tag == "primary") 1.3f else if (b.text.length > 10) 1.45f else 1f).apply { if (i > 0) marginStart = dp(c, 8) })
        }
        return bar
    }
    private fun sheet(c: Context, build: (LinearLayout, BottomSheetDialog) -> Unit): BottomSheetDialog {
        val dialog = BottomSheetDialog(c)
        val content = column(c).apply {
            setPadding(dp(c, 20), dp(c, 10), dp(c, 20), dp(c, 24))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.WHITE, 0xFFF7F2FC.toInt())).apply {
                val r = dp(c, 28).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            addView(View(c).apply { background = GradientDrawable().apply { setColor(0xFFCFC2DF.toInt()); cornerRadius = dp(c, 2).toFloat() } },
                LinearLayout.LayoutParams(dp(c, 40), dp(c, 4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(c, 16) })
        }
        build(content, dialog)
        dialog.setContentView(content)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED; dialog.behavior.skipCollapsed = true
        }
        return dialog
    }
    private fun sheetTitle(content: LinearLayout, title: String, body: String) {
        val c = content.context
        add(content, text(c, title, 17f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, 6)
        if (body.isNotBlank()) add(content, text(c, body, 13f).apply { setLineSpacing(dp(c, 3).toFloat(), 1f) }, 16)
    }
    fun field(c: Context, hint: String, initial: String = "", lines: Int = 4) = EditText(c).apply {
        id = R.id.coReasonField; setText(initial); this.hint = hint; setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); typeface = font(c, 0)
        setTextColor(c.getColor(R.color.co_ink)); setHintTextColor(0xFF6B5B7D.toInt()); minLines = lines; gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        filters = arrayOf(android.text.InputFilter.LengthFilter(500))
        background = surface(c, CoordinatorSurface.RECESSED, 16f); setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12))
    }
    /**
     * A decision that needs a reason (reject, request revision): the field is required, the count is
     * visible, and [onConfirm] receives the trimmed text. Dismissing keeps nothing.
     */
    fun reasonSheet(c: Context, title: String, body: String, label: String, hint: String, shared: String, confirm: String, destructive: Boolean,
                    initial: String = "", onConfirm: (String) -> Unit): BottomSheetDialog = sheet(c) { content, dialog ->
        sheetTitle(content, title, body)
        add(content, text(c, "$label (required)", 12f, 1), 6)
        val input = field(c, hint, initial)
        input.contentDescription = label
        add(content, input, 6)
        val counter = secondary(c, "${initial.length}/500", 11f)
        val foot = hRow(c).apply { addView(secondary(c, shared, 11f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)); addView(counter) }
        add(content, foot, 6)
        val error = text(c, withIcon(c, R.drawable.co_ic_alert, c.getColor(R.color.co_bad), "Add a reason before continuing.", 12f), 12f, 0, c.getColor(R.color.co_bad)).apply {
            visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        add(content, error, 12)
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) { counter.text = "${s?.length ?: 0}/500"; if (!s.isNullOrBlank()) error.visibility = View.GONE }
        })
        val actions = hRow(c)
        actions.addView(button(c, "Cancel", Style.SECONDARY) { dialog.dismiss() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(button(c, confirm, if (destructive) Style.DANGER_SOLID else Style.PRIMARY) {
            val reason = input.text.toString().trim()
            if (reason.isBlank()) { error.visibility = View.VISIBLE; input.requestFocus(); return@button }
            dialog.dismiss(); onConfirm(reason)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { marginStart = dp(c, 10) })
        add(content, actions, 0)
    }.also { it.show() }
    /** A short list of related tools (the ⋯ menu on Organization details). */
    fun menuSheet(c: Context, title: String, items: List<Triple<Int, String, () -> Unit>>): BottomSheetDialog = sheet(c) { content, dialog ->
        sheetTitle(content, title, "")
        val list = column(c)
        items.forEach { (res, label, click) ->
            list.addView(hRow(c).apply {
                minimumHeight = dp(c, 56); setPadding(dp(c, 4), dp(c, 6), dp(c, 4), dp(c, 6))
                addView(tile(c, res, Tone.VIOLET))
                addView(text(c, label, 14f, 0), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(c, 12) })
                isClickable = true; isFocusable = true; setOnClickListener { dialog.dismiss(); click() }
                CoordinatorUi.interactive(this, 14)
            })
        }
        add(content, list, 12)
        add(content, button(c, "Close", Style.SECONDARY) { dialog.dismiss() }, 0)
    }.also { it.show() }
    /** Informational sheet with an optional primary action (Signature & security, Help, document details). */
    fun infoSheet(c: Context, title: String, body: String, primary: Pair<String, () -> Unit>? = null): BottomSheetDialog = sheet(c) { content, dialog ->
        sheetTitle(content, title, body)
        val actions = hRow(c)
        actions.addView(button(c, "Close", Style.SECONDARY) { dialog.dismiss() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        primary?.let { (label, click) -> actions.addView(button(c, label) { dialog.dismiss(); click() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { marginStart = dp(c, 10) }) }
        add(content, actions, 0)
    }.also { it.show() }
    /**
     * President access (ManageAdminsActivity) in the redesign. Call right after setContentView: views keep
     * their ids (buttons are swapped for redesign buttons with the same id), so the activity's handlers and
     * its audited assignment flow attach unchanged.
     */
    fun restyleAccess(activity: android.app.Activity) {
        val c = activity
        val back = activity.findViewById<View>(R.id.btnBack) ?: return
        val column = back.parent as? LinearLayout ?: return
        (column.parent as? View)?.background = StudentBackdropDrawable(c.resources, true)
        column.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 32))
        // The header replaces the Back button, title and description.
        val body = (column.getChildAt(2) as? TextView)?.text?.toString().orEmpty()
        repeat(3) { column.removeViewAt(0) }
        val holder = column(c)
        header(holder, "President access", body, back = { activity.finish() })
        ((holder.getChildAt(0) as? LinearLayout)?.getChildAt(0))?.id = R.id.btnBack
        while (holder.childCount > 0) { val v = holder.getChildAt(holder.childCount - 1); holder.removeView(v); column.addView(v, 0) }
        fun swap(id: Int, style: Style, res: Int? = null) {
            val old = activity.findViewById<View>(id) ?: return
            val parent = old.parent as? LinearLayout ?: return
            val index = parent.indexOfChild(old); val params = old.layoutParams
            val label = (old as? TextView)?.text?.toString().orEmpty()
            parent.removeViewAt(index)
            parent.addView(button(c, label, style, res) {}.apply { this.id = id; visibility = old.visibility }, index, params)
        }
        swap(R.id.btnRemoveManager, Style.DANGER)
        swap(R.id.btnFindManager, Style.PRIMARY, R.drawable.co_ic_search)
        swap(R.id.btnAssignManager, Style.PRIMARY, R.drawable.co_ic_shield)
        swap(R.id.btnRetryAccess, Style.SECONDARY, R.drawable.co_ic_refresh)
        for (i in 0 until column.childCount) {
            val v = column.getChildAt(i)
            when {
                v.id == R.id.organizationSpinner -> { v.background = surface(c, CoordinatorSurface.RECESSED, 16f); v.minimumHeight = dp(c, 48) }
                v.id == R.id.managerSearch -> (v as EditText).apply {
                    background = surface(c, CoordinatorSurface.RECESSED, 16f); setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12))
                    setTextColor(c.getColor(R.color.co_ink)); setHintTextColor(0xFF6B5B7D.toInt())
                }
                v.id == R.id.currentManager || v.id == R.id.managerResult -> (v as TextView).apply {
                    background = surface(c, CoordinatorSurface.GLASS, 20f); setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 16))
                    setTextColor(c.getColor(R.color.co_ink)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setLineSpacing(dp(c, 3).toFloat(), 1f)
                }
                v.id == R.id.accessError -> (v as TextView).setTextColor(c.getColor(R.color.co_bad))
                v is TextView && v !is EditText && v !is android.widget.Button && v.id == View.NO_ID -> {
                    // Field labels become section labels.
                    v.setTextColor(c.getColor(R.color.co_deep)); v.typeface = font(c, 1); v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                }
            }
        }
    }
    // ---------- Shared by the Student, President and Officer redesigns ----------
    enum class Step { DONE, NOW, TODO, BAD, WARN }
    fun greeting(c: Context) = c.getString(when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) { in 0..11 -> R.string.home_morning; in 12..17 -> R.string.home_afternoon; else -> R.string.home_evening })
    /** "Friday, November 13 · AY 2026‑2027": a no-break space and hyphen keep the academic year on one line. */
    fun eyebrow(term: String): String {
        val today = java.text.SimpleDateFormat("EEEE, MMMM d", java.util.Locale.getDefault()).format(java.util.Date())
        return if (term.isBlank()) today else "$today · AY ${term.trim().replace('-', '‑').replace('–', '‑')}"
    }
    /** The greeting card on the campus photo: date and academic year, greeting, and what is waiting. */
    fun hero(parent: LinearLayout, eyebrow: String, title: String, summary: CharSequence, gap: Int = 20) {
        val c = parent.context
        val card = StudentCampusCard(c)
        val copy = column(c).apply { setPadding(dp(c, 16), dp(c, 16), dp(c, 8), dp(c, 18)) }
        copy.addView(text(c, eyebrow, 11f, 1, c.getColor(R.color.co_violet)))
        copy.addView(text(c, title, 19f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 4) })
        copy.addView(text(c, summary, 12f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 6) })
        card.addView(copy, FrameLayout.LayoutParams(-1, -2))
        add(parent, card, gap)
    }
    /** A progress line: what is done, who has the request now, and what comes next. */
    fun steps(parent: LinearLayout, items: List<Triple<Step, String, String>>, gap: Int = 20): LinearLayout {
        val c = parent.context
        val box = card(parent, gap)
        items.forEachIndexed { i, (kind, title, detail) ->
            val (bg, fg, res) = when (kind) {
                Step.DONE -> Triple(0xFFDCEFE5.toInt(), 0xFF276653.toInt(), R.drawable.co_ic_check)
                Step.NOW -> Triple(0xFFEFE7FD.toInt(), 0xFF6D28D9.toInt(), R.drawable.co_ic_clock)
                Step.TODO -> Triple(c.getColor(R.color.co_recess), 0xFF8C7CA2.toInt(), R.drawable.co_ic_dashed)
                Step.BAD -> Triple(0xFFFBE4EA.toInt(), 0xFFAC3C4E.toInt(), R.drawable.co_ic_close)
                Step.WARN -> Triple(0xFFFFEAD9.toInt(), 0xFF9A3412.toInt(), R.drawable.co_ic_pen)
            }
            val row = hRow(c).apply { gravity = Gravity.TOP }
            row.addView(FrameLayout(c).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
                addView(icon(c, res, fg, 14), FrameLayout.LayoutParams(dp(c, 14), dp(c, 14), Gravity.CENTER))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(c, 26), dp(c, 26)))
            row.addView(column(c).apply {
                addView(text(c, title, 12f, 1))
                if (detail.isNotBlank()) addView(secondary(c, detail, 12f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 2) })
                contentDescription = listOf(when (kind) { Step.DONE -> "Done"; Step.NOW -> "Current step"; Step.TODO -> "Next"; Step.BAD -> "Not approved"; Step.WARN -> "Needs changes" }, title, detail).filter(String::isNotBlank).joinToString(". ")
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 12); topMargin = dp(c, 3) })
            box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(c, 12) })
        }
        return box
    }
    private val skeletonEase = PathInterpolator(.23f, 1f, .32f, 1f)

    /** Cancels any pending delayed skeleton reveal on [parent]. */
    fun cancelSkeleton(parent: View) {
        (parent.getTag(R.id.coSkeletonPending) as? Runnable)?.let { parent.removeCallbacks(it) }
        parent.setTag(R.id.coSkeletonPending, null)
    }

    /**
     * Smoothly fades/rises loaded content into [parent] ONLY when a skeleton had actually become
     * visible on screen (so fast cached loads or search/filter updates never animate unnecessarily).
     */
    fun revealIfWasLoading(parent: View) {
        cancelSkeleton(parent)
        if (parent.getTag(R.id.coSkeletonShown) != true) return
        parent.setTag(R.id.coSkeletonShown, false)
        parent.animate().cancel()
        if (!Logo3DView.motionEnabled(parent.context)) {
            parent.alpha = 1f
            parent.translationY = 0f
            return
        }
        parent.alpha = 0f
        parent.translationY = dp(parent.context, 6).toFloat()
        parent.animate().alpha(1f).translationY(0f)
            .setDuration(190L).setInterpolator(skeletonEase).withLayer().start()
    }

    /**
     * Delayed skeletal placeholder while data loads: waits ~180ms before fading in so fast or cached
     * transitions never flash a skeleton. One polite announcement; shapes are hidden from accessibility.
     */
    fun loading(parent: LinearLayout, label: String, rows: Int = 4, kind: PageSkeletons.Kind = PageSkeletons.Kind.LIST) {
        val c = parent.context
        cancelSkeleton(parent)
        val wrapper = column(c).apply {
            alpha = 0f
            add(this, hRow(c).apply {
                addView(UniviaLoaderView(c), LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)))
                addView(secondary(c, label, 12f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(c, 8) })
            }, 10)
            val shapes = column(c).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
            PageSkeletons.content(shapes, kind, rows)
            add(this, shapes, 14)
        }
        add(parent, wrapper, 0)
        val reveal = Runnable {
            parent.setTag(R.id.coSkeletonPending, null)
            if (!wrapper.isAttachedToWindow) return@Runnable
            parent.setTag(R.id.coSkeletonShown, true)
            if (!Logo3DView.motionEnabled(c)) {
                wrapper.alpha = 1f
            } else {
                ObjectAnimator.ofPropertyValuesHolder(wrapper, PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f)).apply {
                    duration = 180L
                    interpolator = skeletonEase
                }.start()
            }
        }
        parent.setTag(R.id.coSkeletonPending, reveal)
        parent.postDelayed(reveal, 180L)
    }
    /** A labelled, recessed text field. [id] keeps existing handlers that read the field by id working. */
    fun inputField(parent: LinearLayout, id: Int, label: String, value: String = "", hint: String = label, multiline: Boolean = false, max: Int = 100, note: String = ""): EditText {
        val c = parent.context
        val title = text(c, label, 12f, 1)
        add(parent, title, 6)
        val input = EditText(c).apply {
            this.id = id; title.labelFor = id; setText(value); this.hint = hint; setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); typeface = font(c, 0)
            setTextColor(c.getColor(R.color.co_ink)); setHintTextColor(0xFF6B5B7D.toInt()); minHeight = dp(c, 48)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
            if (multiline) { minLines = 4; gravity = Gravity.TOP or Gravity.START } else setSingleLine()
            filters = arrayOf(android.text.InputFilter.LengthFilter(max))
            background = surface(c, CoordinatorSurface.RECESSED, 16f); setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12))
        }
        add(parent, input, if (note.isBlank()) 14 else 6)
        if (note.isNotBlank()) add(parent, secondary(c, note, 11f), 14)
        return input
    }
    /** Accessibility: report a custom view as a tab, with its selected state. */
    fun asTab(view: View, selected: Boolean) = ViewCompat.setAccessibilityDelegate(view, object : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info); info.roleDescription = "Tab"; info.isSelected = selected
        }
    })
}
