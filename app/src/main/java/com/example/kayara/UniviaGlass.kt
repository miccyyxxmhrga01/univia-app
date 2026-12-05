package com.example.kayara

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.kayara.CoordinatorKit as K

/**
 * Univia glass (user-approved mockup, 2026-11-18; first built for the President, then extended to every role):
 * frosted white panels over a soft violet, blue and orange aura, glossy tool icons and a dock whose selected tab rises
 * as a violet orb with its label kept. The shared greeting card (StudentCampusCard) is deliberately unchanged in every
 * role. Everything is drawn once per size into cached bitmaps or plain drawables, so nothing blurs per frame.
 */
internal object UniviaGlass {
    /** Glass applies in every role's workspace (Student, Officer, President, Coordinator). Kept as a single switch. */
    @Suppress("UNUSED_PARAMETER") fun on(c: Context): Boolean = true

    /** The glass look for a shared surface kind: panels frost, raised controls turn to glass, fields become wells. */
    fun kind(kind: Int) = when (kind) {
        CoordinatorSurface.GLASS -> CoordinatorSurface.FROST
        CoordinatorSurface.RAISED -> CoordinatorSurface.FROST_RAISED
        CoordinatorSurface.RECESSED -> CoordinatorSurface.WELL
        else -> kind
    }

    // ---------- Glossy tone icons ----------
    enum class Gem(val light: Int, val mid: Int, val dark: Int, val glow: Int) {
        VIOLET(0xFFB9A2FF.toInt(), 0xFF7C3AED.toInt(), 0xFF5B21B6.toInt(), 0x8C6D28D9.toInt()),
        BLUE(0xFF93C5FD.toInt(), 0xFF2563EB.toInt(), 0xFF1558BB.toInt(), 0x801558BB.toInt()),
        ORANGE(0xFFFFC58F.toInt(), 0xFFF97316.toInt(), 0xFFC2410C.toInt(), 0x80EA580C.toInt()),
        ROSE(0xFFFBB6D6.toInt(), 0xFFE5488F.toInt(), 0xFFB81E66.toInt(), 0x73DB2777),
        GREEN(0xFF86EFC4.toInt(), 0xFF16A37A.toInt(), 0xFF0E7055.toInt(), 0x730F8A63),
        TEAL(0xFF99F0F0.toInt(), 0xFF0EA5B7.toInt(), 0xFF0B6E86.toInt(), 0x730EA5B7),
        SLATE(0xFFC9BEDC.toInt(), 0xFF7A6A93.toInt(), 0xFF4F4266.toInt(), 0x664F4266);
        companion object {
            fun of(tone: K.Tone) = when (tone) {
                K.Tone.VIOLET -> VIOLET; K.Tone.BLUE -> BLUE; K.Tone.ORANGE -> ORANGE
                K.Tone.GREEN -> GREEN; K.Tone.ROSE -> ROSE; K.Tone.SLATE -> SLATE
            }
        }
    }

    /** A rounded gradient square with a top sheen and a soft glow of its own colour, rendered once per size. */
    private class GemDrawable(res: Resources, private val gem: Gem) : Drawable() {
        private val d = res.displayMetrics.density
        private var cached: Bitmap? = null
        private val out = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        override fun onBoundsChange(bounds: Rect) { cached = null }
        override fun draw(canvas: Canvas) {
            if (bounds.isEmpty) return
            val bitmap = cached ?: render(bounds.width(), bounds.height()).also { cached = it }
            canvas.drawBitmap(bitmap, null, bounds, out)
        }
        private fun render(w: Int, h: Int): Bitmap {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bitmap)
            val r = RectF(3 * d, 1.5f * d, w - 3 * d, h - 5.5f * d)
            if (r.width() <= 0 || r.height() <= 0) return bitmap
            val rad = r.height() * .32f
            c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gem.mid; setShadowLayer(5 * d, 0f, 3.5f * d, gem.glow) })
            c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(r.left, r.top, r.right, r.bottom, intArrayOf(gem.light, gem.mid, gem.dark), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
            })
            val sheen = RectF(r.left + 1.5f * d, r.top + 1.5f * d, r.right - 1.5f * d, r.top + r.height() * .5f)
            c.drawRoundRect(sheen, rad * .85f, rad * .6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, sheen.top, 0f, sheen.bottom, 0x8CFFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
            })
            c.drawRoundRect(RectF(r).apply { inset(.5f * d, .5f * d) }, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = d
                shader = LinearGradient(0f, r.top, 0f, r.bottom, 0x99FFFFFF.toInt(), 0x14FFFFFF, Shader.TileMode.CLAMP)
            })
            return bitmap
        }
        override fun setAlpha(alpha: Int) { out.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { out.colorFilter = colorFilter; invalidateSelf() }
        @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /**
     * The notification bell in every role (2026-11-20, user: "make it same to the tools"): a white bell on the same
     * glossy violet gem as the Home tool icons (Posts, Activities, Membership form): rounded square, gradient, top sheen,
     * bright rim and its own violet glow. The unread count keeps its rose badge with a white ring ([badge]).
     */
    fun bell(button: View, icon: ImageView) {
        val c = button.context
        button.background = bellBackground(c.resources)
        icon.setImageResource(R.drawable.co_ic_bell)
        icon.imageTintList = ColorStateList.valueOf(Color.WHITE)
        (icon.layoutParams as? FrameLayout.LayoutParams)?.let {
            // Same glyph size and lift as gem(): 44% of the tile, 2dp up (the gem's glow sits below it).
            it.width = K.dp(c, BELL_GLYPH); it.height = K.dp(c, BELL_GLYPH); it.gravity = Gravity.CENTER; it.bottomMargin = K.dp(c, 2); icon.layoutParams = it
        }
    }
    /** The bell's glyph size (dp) on its 48dp gem, as gem() sizes a tool icon. */
    const val BELL_GLYPH = 21
    /** The bell's gem: exactly a tool icon's violet gem. */
    fun bellBackground(res: Resources): Drawable = GemDrawable(res, Gem.VIOLET)
    /** The unread count on any bell: white numerals on rose with a white ring, clear against the violet bell. */
    fun badge(view: TextView) {
        val c = view.context
        view.background = GradientDrawable().apply { cornerRadius = K.dp(c, 10).toFloat(); setColor(0xFFE11D48.toInt()); setStroke(K.dp(c, 1.5f), Color.WHITE) }
        view.setTextColor(Color.WHITE)
    }

    /**
     * The dock's own background: see-through glass (2026-11-19, "make the bottom navigation bg transparent") — a light
     * white veil and a hairline edge, so page content shows through while the tab labels stay readable.
     */
    fun dockBar(res: Resources): Drawable = GradientDrawable().apply {
        val d = res.displayMetrics.density
        // 80% white: at 45% the page's own icons showed through and mixed with the tab icons and labels (checked on device).
        setColor(0xCCFFFFFF.toInt()); cornerRadius = 30 * d; setStroke(maxOf(1, d.toInt()), 0x266D28D9)
    }

    /** A glossy icon tile; [size] includes the glow margin. */
    fun gem(c: Context, res: Int, gem: Gem, size: Int = 48) = FrameLayout(c).apply {
        background = GemDrawable(c.resources, gem)
        val glyph = (size * .44f).toInt()
        addView(K.icon(c, res, Color.WHITE, glyph), FrameLayout.LayoutParams(K.dp(c, glyph), K.dp(c, glyph), Gravity.CENTER).apply { bottomMargin = K.dp(c, 2) })
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(K.dp(c, size), K.dp(c, size))
    }

    /** A Home tool card: frosted glass, glossy icon, name and a short line about what it does. */
    fun tool(c: Context, label: String, caption: String, res: Int, gem: Gem, click: () -> Unit, spoken: String = label) = K.column(c).apply {
        background = K.surface(c, CoordinatorSurface.GLASS, 22f)
        setPadding(K.dp(c, 12), K.dp(c, 12), K.dp(c, 8), K.dp(c, 14)); minimumHeight = K.dp(c, if (caption.isBlank()) 108 else 124)
        addView(gem(c, res, gem, 50), LinearLayout.LayoutParams(K.dp(c, 50), K.dp(c, 50)).apply { marginStart = -K.dp(c, 3) })
        // Words never split ("Membe/rship"): the name shrinks just enough for its longest word, then lays out again so
        // the caption stays right under it.
        addView(K.text(c, label, 13f, 1, c.getColor(R.color.co_deep)).apply { maxLines = 2; fitWords(this, 10.5f) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 8) })
        if (caption.isNotBlank()) addView(K.secondary(c, caption, 11f).apply { maxLines = 2 },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 2) })
        contentDescription = if (caption.isBlank()) spoken else "$spoken. $caption"
        isClickable = true; isFocusable = true; setOnClickListener { click() }
        CoordinatorUi.interactive(this, 22)
    }

    /** Shrinks [label] (never below [minSp]) until its longest word fits its width; re-measures after the change. */
    private fun fitWords(label: TextView, minSp: Float) {
        val preferred = label.textSize
        label.addOnLayoutChangeListener { v, l, _, r, _, _, _, _, _ ->
            val tv = v as TextView
            val room = (r - l) - tv.paddingLeft - tv.paddingRight
            if (room <= 0) return@addOnLayoutChangeListener
            val metrics = tv.resources.displayMetrics
            val paint = android.text.TextPaint(tv.paint)
            val words = tv.text.toString().split(Regex("\\s+")).filter { it.isNotEmpty() }
            fun widest(size: Float): Float { paint.textSize = size; return words.maxOfOrNull { paint.measureText(it) } ?: 0f }
            var size = preferred
            val floor = minSp * metrics.scaledDensity
            while (size > floor && widest(size) > room) size -= .5f * metrics.density
            size = size.coerceAtLeast(floor)
            if (kotlin.math.abs(tv.textSize - size) > .5f) {
                tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
                // A size change inside a layout pass is not re-measured until the next one; ask for it explicitly.
                tv.post { tv.requestLayout() }
            }
        }
    }

    // ---------- Backdrop ----------
    /**
     * The page canvas behind every role's screens. Plain white since 2026-11-19 (user request: "make the bg of white
     * instead of gradient violet"); it used to be a lavender gradient with four soft brand lights.
     */
    @Suppress("UNUSED_PARAMETER")
    class AuraDrawable(res: Resources) : Drawable() {
        private val paint = Paint().apply { color = Color.WHITE }
        override fun draw(canvas: Canvas) { if (!bounds.isEmpty) canvas.drawRect(bounds, paint) }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.OPAQUE
    }

    // ---------- Profile photo button ----------
    /** The signed-in President's photo in a violet ring (initials until it loads); opens My profile. */
    fun avatarButton(c: Context, click: () -> Unit) = FrameLayout(c).apply {
        val ring = FrameLayout(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFC4B5FD.toInt(), 0xFF7C3AED.toInt(), 0xFF1558BB.toInt())).apply { shape = GradientDrawable.OVAL }
            setPadding(K.dp(c, 2), K.dp(c, 2), K.dp(c, 2), K.dp(c, 2))
            addView(FrameLayout(c).apply {
                id = R.id.presidentAvatarHolder
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
                setPadding(K.dp(c, 2), K.dp(c, 2), K.dp(c, 2), K.dp(c, 2))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            elevation = K.dp(c, 3).toFloat()
            outlineProvider = ViewOutlineProvider.BACKGROUND
            if (Build.VERSION.SDK_INT >= 28) outlineSpotShadowColor = 0xFF6D28D9.toInt()
        }
        addView(ring, FrameLayout.LayoutParams(K.dp(c, 44), K.dp(c, 44), Gravity.CENTER))
        minimumWidth = K.dp(c, 48); minimumHeight = K.dp(c, 48)
        contentDescription = "My profile"; isClickable = true; isFocusable = true; setOnClickListener { click() }
        CoordinatorUi.interactive(this, 24)
        bindAvatar(this, "", "")
    }
    /** Shows [url] (or the initials of [name]) in a button from [avatarButton]; rebuilds only when either changes. */
    fun bindAvatar(button: View, name: String, url: String) {
        val holder = button.findViewById<FrameLayout>(R.id.presidentAvatarHolder) ?: return
        val key = "$name|$url"
        if (holder.tag == key) return
        holder.tag = key
        holder.removeAllViews()
        holder.addView(StudentShowcaseUi.avatar(holder.context, name.ifBlank { "President" }, url, 36), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ---------- Dock ----------
    private fun orb(res: Resources, selected: Boolean): Drawable {
        val d = res.displayMetrics.density
        if (!selected) return GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x6BFFFFFF); setStroke((1 * d).toInt().coerceAtLeast(1), 0xD9FFFFFF.toInt()) }
        val ring = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
        val fill = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFB9A2FF.toInt(), 0xFF7C3AED.toInt(), 0xFF5B21B6.toInt())).apply { shape = GradientDrawable.OVAL }
        val sheen = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x73FFFFFF, 0x00FFFFFF)).apply { shape = GradientDrawable.OVAL }
        return LayerDrawable(arrayOf(ring, fill, sheen)).apply {
            val inset = (3 * d).toInt()
            setLayerInset(1, inset, inset, inset, inset)
            setLayerInset(2, (8 * d).toInt(), (5 * d).toInt(), (8 * d).toInt(), (24 * d).toInt())
        }
    }
    /** Lift of the selected dock tab above the bar (StudentNavItem applies it as the icon's resting translation). */
    const val LIFT_DP = 12f
    /**
     * Dock tab icon: a frosted circle at rest; the selected tab grows into a white-ringed violet orb that floats above
     * the bar (on the tablet rail it stays in line). Labels stay visible on every tab.
     */
    fun dockIcon(icon: ImageView, selected: Boolean, float: Boolean) {
        val c = icon.context
        val size = if (selected) 52 else 38
        (icon.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            val margin = if (selected && float) -K.dp(c, 14) else 0
            if (lp.width != K.dp(c, size) || lp.topMargin != margin) { lp.width = K.dp(c, size); lp.height = K.dp(c, size); lp.topMargin = margin; icon.layoutParams = lp }
        }
        val pad = K.dp(c, if (selected) 14 else 8)
        icon.setPadding(pad, pad, pad, pad)
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        icon.background = orb(c.resources, selected)
        icon.imageTintList = ColorStateList.valueOf(if (selected) Color.WHITE else c.getColor(R.color.co_ink_secondary))
        icon.outlineProvider = ViewOutlineProvider.BACKGROUND
        icon.elevation = if (selected) K.dp(c, 8).toFloat() else 0f
        if (Build.VERSION.SDK_INT >= 28) { icon.outlineSpotShadowColor = 0xFF6D28D9.toInt(); icon.outlineAmbientShadowColor = 0xFF6D28D9.toInt() }
    }
    /** Selected labels read in violet semibold; the others in muted ink. */
    fun dockLabel(label: TextView, selected: Boolean) {
        val c = label.context
        label.setTextColor(c.getColor(if (selected) R.color.co_violet_selected else R.color.co_ink_secondary))
        label.typeface = androidx.core.content.res.ResourcesCompat.getFont(c, if (selected) R.font.poppins_semibold else R.font.poppins_regular)
    }
    /**
     * Every role's dock (Student, Officer, President, Coordinator): no sliding lens; the selected tab ([index], or none
     * when -1) rises as a violet orb; every tab keeps its label. Shared selection semantics stay in UniviaNavigation.
     */
    fun dock(root: View, icons: List<ImageView>, labels: List<TextView>, index: Int) {
        val nav = root.findViewById<StudentGlassNavigation>(R.id.navItemsContainer)
        nav?.raisedSelection = true
        val float = nav?.orientation != LinearLayout.VERTICAL
        // Switching tabs (2026-11-19, "smooth transition"): the old orb settles back into the bar while the new one grows
        // and rises into place, then pops; the page itself slides and fades in (TabMotion).
        val previous = nav?.getTag(R.id.dockSelectedTab) as? Int
        val changed = previous != null && previous != index && index >= 0
        nav?.setTag(R.id.dockSelectedTab, index)
        val bar = root.findViewById<View>(R.id.customBottomNav)
        if (changed) StudentFloatingNavigation.setCompact(root, false)
        if (changed && nav != null && bar is ViewGroup && StudentPremiumUi.motionEnabled(root.context) && bar.isLaidOut) {
            android.transition.TransitionManager.beginDelayedTransition(bar, android.transition.ChangeBounds().apply {
                duration = 320; interpolator = android.view.animation.PathInterpolator(.2f, .9f, .25f, 1.08f)
            })
        }
        UniviaNavigation.update(icons, labels, index)
        icons.forEachIndexed { i, icon -> dockIcon(icon, i == index, float); dockLabel(labels[i], i == index) }
        if (changed && StudentPremiumUi.motionEnabled(root.context)) icons.getOrNull(index)?.let { orb ->
            orb.animate().cancel(); orb.scaleX = .72f; orb.scaleY = .72f
            orb.animate().scaleX(1f).scaleY(1f).setStartDelay(60).setDuration(300).setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
        }
        bar ?: return
        bar.background = dockBar(root.resources)
        // The orb rises above the bar: whatever holds the dock (a layout root or a tool screen's content frame) must not clip it.
        (bar.parent as? ViewGroup)?.let {
            it.clipChildren = false; it.clipToPadding = false
            // On tool screens the dock sits in the window's content frame below the page: paint the aura there too,
            // so the band behind the dock matches the page instead of showing the plain window colour.
            if (it.id == android.R.id.content) {
                if (it.background == null) it.background = AuraDrawable(it.resources)
                // One aura for the whole screen: a page that only painted the standard backdrop becomes transparent,
                // otherwise its shorter copy of the aura leaves a seam above the dock.
                val page = it.getChildAt(0)
                if (page !== bar && (page?.background is StudentBackdropDrawable || page?.background is AuraDrawable)) page.background = null
            }
        }
    }

    // ---------- Older XML screens (Files, Activities, the folder-name dialog) ----------
    private fun font(c: Context, weight: Int) = androidx.core.content.res.ResourcesCompat.getFont(c,
        when (weight) { 2 -> R.font.poppins_bold; 1 -> R.font.poppins_semibold; else -> R.font.poppins_regular })
    /** Styles each list row once, as it first attaches (rows are recycled, so the tag stops repeat work). */
    private fun styleRows(list: androidx.recyclerview.widget.RecyclerView, style: (View) -> Unit) {
        list.addOnChildAttachStateChangeListener(object : androidx.recyclerview.widget.RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) { if (view.getTag(R.id.glassStyled) != true) { view.setTag(R.id.glassStyled, true); style(view) } }
            override fun onChildViewDetachedFromWindow(view: View) = Unit
        })
    }
    /** A frosted empty-state card with a violet icon above the message. */
    private fun emptyCard(tv: TextView, iconRes: Int) {
        val c = tv.context
        tv.background = K.surface(c, CoordinatorSurface.GLASS, 22f)
        tv.setPadding(K.dp(c, 24), K.dp(c, 26), K.dp(c, 24), K.dp(c, 26))
        tv.typeface = font(c, 0); tv.textSize = 13f; tv.setTextColor(c.getColor(R.color.co_ink_secondary)); tv.gravity = Gravity.CENTER
        tv.minWidth = K.dp(c, 240)
        val icon = c.getDrawable(iconRes)?.mutate()?.apply { setTint(c.getColor(R.color.co_violet)); setBounds(0, 0, K.dp(c, 28), K.dp(c, 28)) }
        tv.setCompoundDrawablesRelative(null, icon, null, null); tv.compoundDrawablePadding = K.dp(c, 10)
    }
    /** A round violet orb action (the dock's selected look) for an ImageView "+" button. */
    private fun orbButton(view: ImageView) {
        val c = view.context
        view.background = orb(c.resources, true)
        view.imageTintList = ColorStateList.valueOf(Color.WHITE)
        view.setPadding(K.dp(c, 17), K.dp(c, 17), K.dp(c, 17), K.dp(c, 17))
        view.outlineProvider = ViewOutlineProvider.BACKGROUND
        view.elevation = K.dp(c, 8).toFloat()
        if (Build.VERSION.SDK_INT >= 28) { view.outlineSpotShadowColor = 0xFF6D28D9.toInt(); view.outlineAmbientShadowColor = 0xFF6D28D9.toInt() }
    }

    /** Files (organization document folders) in every role: aura shows through, glass folder rows, glass empty state. */
    fun files(root: View) {
        val c = root.context
        root.background = null
        root.findViewById<ViewGroup>(R.id.topBar)?.let { bar ->
            bar.background = null
            bar.setPadding(K.dp(c, 18), K.dp(c, 16), K.dp(c, 18), K.dp(c, 6))
            (bar.getChildAt(0) as? TextView)?.apply { typeface = font(c, 1); textSize = 22f; setTextColor(c.getColor(R.color.co_deep)) }
            (bar.getChildAt(1) as? TextView)?.apply { typeface = font(c, 0); textSize = 13f; setTextColor(c.getColor(R.color.co_ink_secondary)) }
        }
        root.findViewById<View>(R.id.columnHeader)?.visibility = View.GONE
        root.findViewById<View>(R.id.headerDivider)?.visibility = View.GONE
        root.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvDocumentFolders)?.let { list ->
            list.setPadding(K.dp(c, 16), K.dp(c, 10), K.dp(c, 16), K.dp(c, 120)); list.clipToPadding = false
            styleRows(list) { row ->
                row.background = K.surface(c, CoordinatorSurface.GLASS, 18f)
                (row.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.bottomMargin = K.dp(c, 8); row.layoutParams = it }
                val group = row as? ViewGroup ?: return@styleRows
                group.getChildAt(1)?.visibility = View.GONE // the old hairline divider
                val inner = group.getChildAt(0) as? ViewGroup ?: return@styleRows
                inner.setPadding(K.dp(c, 12), K.dp(c, 10), K.dp(c, 16), K.dp(c, 10)); inner.minimumHeight = K.dp(c, 60)
                (inner.getChildAt(0) as? ImageView)?.apply {
                    (layoutParams as? LinearLayout.LayoutParams)?.let { it.width = K.dp(c, 40); it.height = K.dp(c, 40); layoutParams = it }
                    setImageResource(R.drawable.co_ic_folder); imageTintList = ColorStateList.valueOf(c.getColor(R.color.co_violet))
                    setPadding(K.dp(c, 10), K.dp(c, 10), K.dp(c, 10), K.dp(c, 10))
                    background = GradientDrawable().apply { setColor(0x8CFFFFFF.toInt()); cornerRadius = K.dp(c, 13).toFloat(); setStroke(K.dp(c, 1), 0xD9FFFFFF.toInt()) }
                }
                (inner.getChildAt(1) as? TextView)?.apply { typeface = font(c, 1); textSize = 14f; setTextColor(c.getColor(R.color.co_ink)) }
                (inner.getChildAt(2) as? TextView)?.apply { typeface = font(c, 0); textSize = 12f; setTextColor(c.getColor(R.color.co_ink_secondary)) }
            }
        }
        root.findViewById<TextView>(R.id.tvEmptyDocuments)?.let { emptyCard(it, R.drawable.co_ic_folder) }
        root.findViewById<ImageView>(R.id.fabAddFolder)?.let { orbButton(it) }
    }

    /**
     * An older full-screen page on the glass aura: one aura on the full-height content frame and a transparent page,
     * so there is no seam where a dock sits.
     */
    fun page(activity: android.app.Activity) {
        activity.findViewById<ViewGroup>(android.R.id.content)?.let { frame ->
            frame.background = AuraDrawable(activity.resources)
            frame.getChildAt(0)?.background = null
        }
    }

    /** Activities (organization events) in every role: aura, glass back button and title, glass event cards. */
    fun events(activity: android.app.Activity) {
        val c: Context = activity
        page(activity)
        activity.findViewById<View>(R.id.btnBackEvents)?.background = K.surface(c, CoordinatorSurface.RAISED, 24f)
        activity.findViewById<TextView>(R.id.tvEventsTitle)?.apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL; typeface = font(c, 1); textSize = 20f; maxLines = 2
            setTextColor(c.getColor(R.color.co_deep)); setPadding(K.dp(c, 12), 0, 0, 0)
        }
        activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvEvents)?.let { list ->
            styleRows(list) { card ->
                (card as? com.google.android.material.card.MaterialCardView)?.setCardBackgroundColor(Color.TRANSPARENT)
                card.background = K.surface(c, CoordinatorSurface.GLASS, 18f)
                card.findViewById<TextView>(R.id.tvEventTitle)?.apply { typeface = font(c, 1); setTextColor(c.getColor(R.color.co_deep)) }
            }
        }
        activity.findViewById<TextView>(R.id.tvEmptyEvents)?.let { emptyCard(it, R.drawable.co_ic_calendar) }
        activity.findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(R.id.fabAddEvent)?.apply {
            backgroundTintList = ColorStateList.valueOf(0xFF6D28D9.toInt()); imageTintList = ColorStateList.valueOf(Color.WHITE)
            // Round, like the Files "+" orb (Material's default FAB shape is a rounded square).
            shapeAppearanceModel = com.google.android.material.shape.ShapeAppearanceModel.builder()
                .setAllCornerSizes(com.google.android.material.shape.RelativeCornerSize(.5f)).build()
            if (Build.VERSION.SDK_INT >= 28) { outlineSpotShadowColor = 0xFF6D28D9.toInt(); outlineAmbientShadowColor = 0xFF6D28D9.toInt() }
        }
    }

    /** The folder-name dialog field: a properly inset recessed field (its text used to start outside the pill). */
    fun nameField(input: android.widget.EditText) {
        val c = input.context
        input.background = CoordinatorSurface(c.resources, CoordinatorSurface.RECESSED, 16f)
        input.setPadding(K.dp(c, 14), K.dp(c, 12), K.dp(c, 14), K.dp(c, 12))
        input.minHeight = K.dp(c, 48)
        input.typeface = font(c, 0); input.textSize = 14f
        input.setTextColor(c.getColor(R.color.co_ink)); input.setHintTextColor(0xFF6B5B7D.toInt())
    }
}
