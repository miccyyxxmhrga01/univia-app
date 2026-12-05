package com.example.kayara

import android.content.res.ColorStateList
import android.content.res.Resources
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/** Student-scoped rendering: shared account/manager screens keep their existing design. */
object StudentPremiumUi {
    private val tabs = StudentTabs.ids.toSet()
    private val navIcons = StudentTabs.icons.toSet()
    private val navLabels = StudentTabs.labels.toSet()
    private val primaryInk = setOf(Color.rgb(54,32,79), Color.rgb(59,23,106), Color.rgb(48,27,67))
    private val secondaryInk = setOf(Color.rgb(102,86,114), Color.rgb(91,71,110))
    private val accents = setOf(Color.rgb(124,58,237), Color.rgb(91,33,182))

    fun install(root: View) {
        if (root.getTag(R.id.studentPremiumInstalled) == true) return
        root.setTag(R.id.studentPremiumInstalled, true)
        if (Build.VERSION.SDK_INT >= 29) root.isForceDarkAllowed = false
        root.background = StudentBackdropDrawable(root.resources)
        apply(root)
        val observer = ViewTreeObserver.OnGlobalLayoutListener { apply(root) }
        root.viewTreeObserver.addOnGlobalLayoutListener(observer)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                if (v.viewTreeObserver.isAlive) v.viewTreeObserver.removeOnGlobalLayoutListener(observer)
            }
        })
    }

    fun scene(root: View) {
        if (Build.VERSION.SDK_INT >= 29) root.isForceDarkAllowed = false
        val home = visibleContent(root, R.id.studentHomeHero) || visibleContent(root, R.id.studentExploreHero) || visibleContent(root, R.id.studentProfilePage) || visibleContent(root, R.id.notificationsPage) || visibleContent(root, R.id.studentChatsPage) || visibleContent(root, R.id.studentApplicationsPage) || visibleContent(root, R.id.studentOrganizationDetailsPage)
        if ((root.background as? StudentBackdropDrawable)?.isHome != home) root.background = StudentBackdropDrawable(root.resources, home)
        apply(root)
    }

    fun setHomeScene(root: View, home: Boolean) {
        if ((root.background as? StudentBackdropDrawable)?.isHome != home) root.background = StudentBackdropDrawable(root.resources, home)
    }

    fun apply(root: View) {
        val profile = visibleContent(root, R.id.studentProfilePage)
        val alerts = visibleContent(root, R.id.notificationsPage)
        val chats = visibleContent(root, R.id.studentChatsPage)
        val home = (root.background as? StudentBackdropDrawable)?.isHome == true || visibleContent(root, R.id.studentHomeHero) || visibleContent(root, R.id.studentExploreHero) || profile || alerts || chats || visibleContent(root, R.id.studentApplicationsPage) || visibleContent(root, R.id.studentOrganizationDetailsPage)
        root.findViewById<View>(R.id.studentNotificationsButton)?.visibility = if (profile || alerts || chats) View.GONE else View.VISIBLE
        StudentNotificationsUi.chrome(root, alerts)
        val ink = root.context.getColor(R.color.home_ink)
        val muted = root.context.getColor(R.color.home_secondary)
        val blue = root.context.getColor(R.color.home_violet)
        if (home) root.findViewById<TextView>(R.id.studentHeaderBrand)?.let { brand ->
            val bold = ResourcesCompat.getFont(root.context, R.font.poppins_bold)
            if (brand.typeface != bold) brand.typeface = bold
        }
        fun style(view: View) {
            val background = view.background
            when {
                view.id in tabs -> {
                    val kind = if (view is StudentNavItem) StudentGlassDrawable.CLEAR else if (view.isSelected) StudentGlassDrawable.SELECTED else StudentGlassDrawable.CLEAR
                    surface(view, kind, 16f)
                }
                view.id == R.id.customBottomNav -> if (view.getTag(R.id.studentPremiumSurface) != "dock") {
                    view.setTag(R.id.studentPremiumSurface, "dock"); view.background = UniviaGlass.dockBar(view.resources)
                }
                view.id == R.id.studentHomeAsk || view.id == R.id.studentHomeAskOrb ->
                    if (!(alerts && view.id == R.id.studentHomeAskOrb) && view.background != null) view.background = null
                view.id == R.id.studentNotificationsButton -> if (view.getTag(R.id.studentPremiumSurface) != "bell") {
                    view.setTag(R.id.studentPremiumSurface, "bell")
                    view.findViewById<ImageView>(R.id.studentNotificationIcon)?.let { UniviaGlass.bell(view, it) }
                }
                view.id == R.id.studentSearchButton -> surface(view, if (view.isSelected) StudentGlassDrawable.SELECTED else if (home) StudentGlassDrawable.CONTROL else StudentGlassDrawable.CLEAR, if (home) 16f else 22f)
                view is MaterialButton -> {
                    if (view.getTag(R.id.studentPremiumSurface) != "material") {
                        view.backgroundTintList = ColorStateList.valueOf(view.context.getColor(R.color.student_control_top))
                        view.strokeColor = ColorStateList.valueOf(view.context.getColor(R.color.student_rim_top))
                        view.strokeWidth = (view.resources.displayMetrics.density).toInt().coerceAtLeast(1)
                        view.cornerRadius = (16 * view.resources.displayMetrics.density).toInt()
                        view.setTextColor(blue)
                        view.setTag(R.id.studentPremiumSurface, "material")
                    }
                }
                view is MaterialCardView -> {
                    view.cardElevation = 0f
                    view.strokeWidth = 0
                    view.setCardBackgroundColor(Color.TRANSPARENT)
                    surface(view, StudentGlassDrawable.PANEL, view.radius / view.resources.displayMetrics.density)
                }
                view is EditText -> {
                    if (view.id != R.id.etSearchOrgStudent && view.id != R.id.studentChatsQuery) surface(view, StudentGlassDrawable.CONTROL, 16f)
                    view.setHintTextColor(muted)
                }
                background is NeumorphicDrawable && view.id !in navIcons -> {
                    val kind = if (background.surfaceKind == 2) StudentGlassDrawable.PRIMARY
                        else if (view.isSelected) StudentGlassDrawable.SELECTED else StudentGlassDrawable.CONTROL
                    surface(view, kind, if (view.width > 0 && view.width == view.height) 32f else 16f)
                }
                background is ColorDrawable && background.color in setOf(0xFFF1ECF8.toInt(), 0xFFFAF7FF.toInt()) ->
                    view.setBackgroundColor(Color.TRANSPARENT)
            }
            if (view is TextView) {
                val current = view.currentTextColor
                when {
                    view.id in navLabels -> {
                        view.visibility = View.VISIBLE
                        // Recessed selected tab (approved redesign): violet on the pressed lens, never white.
                        view.setTextColor(if ((view.parent as? View)?.isSelected == true) view.context.getColor(R.color.co_violet_selected) else muted)
                    }
                    current in primaryInk -> view.setTextColor(if (view.isClickable) blue else ink)
                    current in secondaryInk -> view.setTextColor(muted)
                    current in accents -> view.setTextColor(blue)
                }
            }
            if (view is ImageView) {
                // The bell keeps its own violet (UniviaGlass.bell); only the search icon follows the page ink.
                if (view.id == R.id.studentNotificationIcon) Unit
                else if (view.id == R.id.studentSearchIcon) {
                    view.imageTintList = ColorStateList.valueOf(if (home || (view.parent as? View)?.isSelected == true) blue else ink)
                } else if (view.id in navIcons) {
                    // Glass docks (UniviaGlass.dock, every role) draw their own frosted circles and violet orb.
                    if ((view.parent?.parent as? StudentGlassNavigation)?.raisedSelection != true) {
                        if (view.background != null) view.background = null
                        val tint = if ((view.parent as? View)?.isSelected == true) view.context.getColor(R.color.co_violet_selected) else muted
                        if (view.imageTintList?.defaultColor != tint) view.imageTintList = ColorStateList.valueOf(tint)
                    }
                } else view.imageTintList?.defaultColor?.let { tint ->
                    if (tint in primaryInk || tint in accents) view.imageTintList = ColorStateList.valueOf(blue)
                    else if (tint in secondaryInk) view.imageTintList = ColorStateList.valueOf(muted)
                }
            }
            UniviaPressFeedback.apply(view)
            if (view is ViewGroup) for (index in 0 until view.childCount) style(view.getChildAt(index))
        }
        style(root)
    }

    private fun visibleContent(root: View, id: Int): Boolean {
        var view: View? = root.findViewById(id)
        while (view != null) {
            if (view.visibility != View.VISIBLE) return false
            if (view === root) return true
            view = view.parent as? View
        }
        return false
    }

    fun surface(view: View, kind: Int = StudentGlassDrawable.PANEL, radius: Float = 20f) {
        val old = view.background as? StudentGlassDrawable
        if (old?.kind == kind) return
        view.background = StudentGlassDrawable(view.resources, kind, radius)
        view.setTag(R.id.studentPremiumSurface, kind)
    }

    fun status(view: TextView, status: String) {
        val colors = when (status) {
            "approved" -> R.color.student_member_fill to R.color.student_member_ink
            "pending" -> R.color.student_pending_fill to R.color.student_pending_ink
            "rejected" -> R.color.student_rejected_fill to R.color.student_rejected_ink
            else -> R.color.student_muted_fill to R.color.student_secondary
        }
        view.setTextColor(view.context.getColor(colors.second))
        view.background = GradientDrawable().apply { cornerRadius = 8 * view.resources.displayMetrics.density; setColor(view.context.getColor(colors.first)) }
        val dp = view.resources.displayMetrics.density
        view.setPadding((8*dp).toInt(), (3*dp).toInt(), (8*dp).toInt(), (3*dp).toInt())
    }

    fun motionEnabled(context: Context): Boolean = if (Build.VERSION.SDK_INT >= 26)
        android.animation.ValueAnimator.areAnimatorsEnabled()
    else Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
}

private class StudentGlassPalette(private val resources: Resources) {
    private fun color(id: Int) = ResourcesCompat.getColor(resources, id, null)
    val canvas = intArrayOf(color(R.color.student_canvas_top), color(R.color.student_canvas_bottom))
    val blooms = intArrayOf(color(R.color.student_bloom_violet), color(R.color.student_bloom_cyan), color(R.color.student_bloom_lilac))
    val panel = intArrayOf(color(R.color.student_glass_top), color(R.color.student_glass_bottom))
    val navigation = intArrayOf(color(R.color.student_nav_top), color(R.color.student_nav_bottom))
    val navLens = intArrayOf(color(R.color.student_primary_start), color(R.color.home_violet))
    val navReflection = intArrayOf(color(R.color.student_nav_reflection), Color.TRANSPARENT)
    val navRefraction = intArrayOf(color(R.color.student_nav_refraction), Color.TRANSPARENT)
    val navTint = intArrayOf(color(R.color.student_nav_tint), Color.TRANSPARENT)
    val navGlow = color(R.color.student_nav_glow)
    val navEdge = color(R.color.student_nav_edge)
    val lensGloss = intArrayOf(color(R.color.student_nav_lens_gloss), Color.TRANSPARENT)
    val lensGlow = color(R.color.student_nav_lens_glow)
    val lensRim = intArrayOf(color(R.color.student_nav_lens_rim_top), color(R.color.student_nav_lens_rim_bottom))
    val navMarker = color(R.color.student_nav_marker)
    val control = intArrayOf(color(R.color.student_control_top), color(R.color.student_control_bottom))
    val pressed = intArrayOf(color(R.color.student_glass_pressed_top), color(R.color.student_glass_pressed_bottom))
    val primary = intArrayOf(color(R.color.student_primary_start), color(R.color.student_primary_end))
    val primaryPressed = intArrayOf(color(R.color.student_primary_pressed_start), color(R.color.student_primary_pressed_end))
    val selected = intArrayOf(color(R.color.student_selected_top), color(R.color.student_selected_bottom))
    val rim = intArrayOf(color(R.color.student_rim_top), color(R.color.student_rim_bottom))
    val focus = color(R.color.student_accent)
    val shadow = color(R.color.student_shadow)
    val clearPressed = color(R.color.student_clear_pressed)
}

/** A diffuse, static backdrop makes the transparency visible without a noisy image behind text. */
class StudentBackdropDrawable(resources: Resources, val isHome: Boolean = false) : Drawable() {
    // Glass in every role (user request 2026-11-18): the same violet/blue/orange aura as the President workspace.
    private val aura = UniviaGlass.AuraDrawable(resources)
    override fun onBoundsChange(bounds: Rect) { aura.bounds = bounds }
    override fun draw(canvas: Canvas) { if (!bounds.isEmpty) aura.draw(canvas) }
    override fun setAlpha(alpha: Int) { aura.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { aura.colorFilter = colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.OPAQUE
}

/** Translucent material with a fine reflective rim, cached per size and interaction state. */
class StudentGlassDrawable(resources: Resources, val kind: Int = PANEL, private val cornerDp: Float = 20f) : Drawable() {
    private val palette = StudentGlassPalette(resources)
    private val density = resources.displayMetrics.density
    private var cached: Bitmap? = null
    private val output = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pressed = false
    private var focused = false
    private var enabled = true
    private var externalAlpha = 255
    override fun isStateful() = true
    override fun getOutline(outline: Outline) {
        val inset = (if (kind == PANEL) 6f else if (kind == NAVIGATION) 4f else 3f) * density
        val r = Rect(bounds).apply { inset(inset.toInt(), inset.toInt()) }
        outline.setRoundRect(r, minOf(cornerDp * density, r.height() / 2f))
        outline.alpha = 0f
    }
    override fun onBoundsChange(bounds: Rect) { cached = null }
    override fun onStateChange(state: IntArray): Boolean {
        val press = android.R.attr.state_pressed in state
        val focus = android.R.attr.state_focused in state
        val active = android.R.attr.state_enabled in state
        if (press == pressed && focus == focused && active == enabled) return false
        pressed=press; focused=focus; enabled=active; cached=null; invalidateSelf(); return true
    }
    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val bitmap = cached ?: Bitmap.createBitmap(bounds.width(),bounds.height(),Bitmap.Config.ARGB_8888).also { bitmap ->
            val c=Canvas(bitmap)
            val inset = (if (kind == PANEL) 6f else if (kind == NAVIGATION) 4f else 3f)*density
            val r=RectF(inset,inset,bitmap.width-inset,bitmap.height-inset)
            val radius=minOf(cornerDp*density,r.height()/2)
            when (kind) {
                NAVIGATION -> drawDock(c, r, radius)
                NAV_INDICATOR -> drawLens(c, r, radius)
                NAV_RECESSED -> drawRecessedLens(c, r, radius)
                else -> drawSurface(c, r, radius)
            }
            cached=bitmap
        }
        output.alpha=if(enabled) externalAlpha else externalAlpha*145/255
        canvas.drawBitmap(bitmap,null,bounds,output)
    }
    private fun drawSurface(c: Canvas, r: RectF, radius: Float) {
        val colors=when(kind) {
            PRIMARY -> if (pressed) palette.primaryPressed else palette.primary
            SELECTED -> palette.selected
            CLEAR -> intArrayOf(Color.TRANSPARENT,if(pressed) palette.clearPressed else Color.TRANSPARENT)
            PANEL -> if (pressed) palette.pressed else palette.panel
            HOME_SELECTED -> intArrayOf(0xFF138DFC.toInt(), 0xFF8252EF.toInt())
            else -> if (pressed) palette.pressed else palette.control
        }
        val p=Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader=LinearGradient(r.left,r.top,r.right,r.bottom,colors,null,Shader.TileMode.CLAMP)
        if(kind==PANEL || kind==PRIMARY || kind==HOME_SELECTED) p.setShadowLayer(5*density,0f,2*density,palette.shadow)
        c.drawRoundRect(r,radius,radius,p)
        p.clearShadowLayer()
        if(kind!=CLEAR || focused) {
            p.style=Paint.Style.STROKE; p.strokeWidth=if(focused) 1.5f*density else density
            p.shader=if(focused) null else LinearGradient(r.left,r.top,r.right,r.bottom,palette.rim,null,Shader.TileMode.CLAMP)
            p.color=if(kind==PRIMARY) Color.WHITE else palette.focus
            c.drawRoundRect(r,radius,radius,p)
        }
    }

    /**
     * Frosted dock. The float shadow is clipped to the outside of the shape so it never greys the
     * translucent body; tint, sheen, grain and a two-tone edge carry the glass. Cached like every kind.
     */
    private fun drawDock(c: Canvas, r: RectF, radius: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val shape = Path().apply { addRoundRect(r, radius, radius, Path.Direction.CW) }
        val outside = c.save()
        if (Build.VERSION.SDK_INT >= 26) c.clipOutPath(shape) else @Suppress("DEPRECATION") c.clipPath(shape, Region.Op.DIFFERENCE)
        p.color = Color.WHITE
        p.setShadowLayer(4f * density, 0f, 1.5f * density, palette.navGlow)
        c.drawPath(shape, p)
        p.clearShadowLayer()
        c.restoreToCount(outside)

        p.shader = LinearGradient(0f, r.top, 0f, r.bottom, palette.navigation, null, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, radius, radius, p)
        val inside = c.save()
        c.clipPath(shape)
        // Light refracting through tinted glass: violet low on the leading edge, cool high on the trailing one.
        p.shader = RadialGradient(r.left + r.width() * .1f, r.bottom, r.width() * .45f, palette.navTint, null, Shader.TileMode.CLAMP)
        c.drawRect(r, p)
        p.shader = RadialGradient(r.right - r.width() * .1f, r.top, r.width() * .4f, palette.navRefraction, null, Shader.TileMode.CLAMP)
        c.drawRect(r, p)
        // Specular sheen across the upper half, then a fine frost grain over the whole pane.
        p.shader = LinearGradient(0f, r.top, 0f, r.top + r.height() * .55f, palette.navReflection, null, Shader.TileMode.CLAMP)
        c.drawRect(r, p)
        p.shader = BitmapShader(grain(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        c.drawRect(r, p)
        c.restoreToCount(inside)

        // A faint violet hairline defines the pane on white; a bright inner rim catches the light.
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = density
        p.color = palette.navEdge
        c.drawRoundRect(r, radius, radius, p)
        val rim = RectF(r).apply { inset(density, density) }
        val rimRadius = (radius - density).coerceAtLeast(0f)
        p.shader = LinearGradient(0f, rim.top, 0f, rim.bottom, palette.rim, null, Shader.TileMode.CLAMP)
        c.drawRoundRect(rim, rimRadius, rimRadius, p)
    }

    /** The selection pill: brand gradient bead with a soft glow, a top gloss kept clear of the label, and a light rim. */
    private fun drawLens(c: Canvas, r: RectF, radius: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, palette.navLens, null, Shader.TileMode.CLAMP)
        p.setShadowLayer(2.5f * density, 0f, density, palette.lensGlow)
        c.drawRoundRect(r, radius, radius, p)
        p.clearShadowLayer()
        val inside = c.save()
        c.clipPath(Path().apply { addRoundRect(r, radius, radius, Path.Direction.CW) })
        p.shader = LinearGradient(0f, r.top, 0f, r.top + r.height() * .5f, palette.lensGloss, null, Shader.TileMode.CLAMP)
        c.drawRect(r, p)
        c.restoreToCount(inside)
        p.style = Paint.Style.STROKE
        p.strokeWidth = density
        val rim = RectF(r).apply { inset(density / 2, density / 2) }
        p.shader = LinearGradient(0f, rim.top, 0f, rim.bottom, palette.lensRim, null, Shader.TileMode.CLAMP)
        c.drawRoundRect(rim, radius - density / 2, radius - density / 2, p)
    }

    /** Coordinator selection: the current tab is pressed into the dock (recessed lavender with inner shadows). */
    private fun drawRecessedLens(c: Canvas, r: RectF, radius: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFE7DEF4.toInt()
        c.drawRoundRect(r, radius, radius, p)
        val inside = c.save()
        c.clipPath(Path().apply { addRoundRect(r, radius, radius, Path.Direction.CW) })
        val ring = RectF(r).apply { inset(-3f * density, -3f * density) }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 6f * density
        p.setShadowLayer(4f * density, 1.5f * density, 2f * density, 0x423B176A)
        c.drawRoundRect(ring, radius + 3f * density, radius + 3f * density, p)
        p.setShadowLayer(3f * density, -1.5f * density, -1.5f * density, 0xF0FFFFFF.toInt())
        c.drawRoundRect(ring, radius + 3f * density, radius + 3f * density, p)
        p.clearShadowLayer()
        c.restoreToCount(inside)
    }

    override fun setAlpha(alpha: Int) { externalAlpha=alpha.coerceIn(0,255); invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { output.colorFilter=colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
    companion object {
        const val NAV_RECESSED = 8
        const val PANEL=0; const val CONTROL=1; const val PRIMARY=2; const val SELECTED=3; const val CLEAR=4; const val NAVIGATION=5; const val HOME_SELECTED=6; const val NAV_INDICATOR=7
        private var grainTile: Bitmap? = null

        /** A 64px monochrome noise tile (≤3% alpha), built once per process and repeated. */
        private fun grain(): Bitmap = grainTile ?: run {
            val size = 64
            val random = java.util.Random(0x6024E8L)
            val pixels = IntArray(size * size) {
                val alpha = random.nextInt(9)
                if (random.nextBoolean()) Color.argb(alpha, 255, 255, 255) else Color.argb(alpha, 48, 32, 96)
            }
            Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).also { grainTile = it }
        }
    }
}
