package com.example.kayara

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.res.ResourcesCompat
import com.bumptech.glide.Glide

/** Compact native components shared by the reference's student pages. */
internal object StudentShowcaseUi {
    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()
    fun text(context: Context, value: CharSequence, size: Float = 12f, bold: Boolean = false) = TextView(context).apply {
        text = value; textSize = maxOf(size,context.resources.getDimension(R.dimen.ui_text_metadata)/context.resources.displayMetrics.scaledDensity); setTextColor(context.getColor(R.color.home_ink))
        typeface = ResourcesCompat.getFont(context, if (bold) R.font.poppins_bold else R.font.poppins_regular)
    }
    fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    fun page(context: Context, id: Int): Pair<androidx.core.widget.NestedScrollView, LinearLayout> {
        val scroll = androidx.core.widget.NestedScrollView(context).apply { this.id = id; clipToPadding = false; isFillViewport = true; isVerticalScrollBarEnabled = false }
        val content = column(context).apply { setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 112)) }
        scroll.addView(content, ViewGroup.LayoutParams(-1, -2)); return scroll to content
    }
    fun title(parent: LinearLayout, title: String, subtitle: String = "", back: (() -> Unit)? = null, notifications: Boolean = true) {
        val context = parent.context
        val largeText = context.resources.configuration.fontScale >= 1.3f
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        if (back != null) row.addView(iconButton(context, R.drawable.ic_chat_back, "Back", back), LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)))
        val heading = text(context, title, 20f, true).apply { androidx.core.view.ViewCompat.setAccessibilityHeading(this, true) }
        row.addView(if (largeText) View(context) else heading, LinearLayout.LayoutParams(0, -2, 1f))
        if (notifications) row.addView(iconButton(context, R.drawable.ic_bell, "Notifications") { (context as? StudentDashboardActivity)?.navigateToNotificationsTab() }, LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)))
        parent.addView(row, LinearLayout.LayoutParams(-1, -2))
        if (largeText) parent.addView(heading, LinearLayout.LayoutParams(-1, -2))
        if (subtitle.isNotBlank()) parent.addView(text(context, subtitle, 11f).apply { setTextColor(context.getColor(R.color.home_secondary)) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 14) })
    }
    fun panel(context: Context) = StudentHomeGlassCard(context).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12))
        background = StudentHomeSurface(context.resources.displayMetrics.density, intArrayOf(0xF5FFFFFF.toInt(), 0xE6F3EFFF.toInt()), 14f)
    }
    fun iconButton(context: Context, icon: Int, label: String, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon); imageTintList = android.content.res.ColorStateList.valueOf(context.getColor(R.color.home_violet))
        background = context.getDrawable(android.R.drawable.list_selector_background); contentDescription = label
        setPadding(dp(context, 13), dp(context, 13), dp(context, 13), dp(context, 13)); setOnClickListener { action() }
        // The bell matches every role: a white bell on a tool icon's violet gem (UniviaGlass.bell, 2026-11-20).
        if (icon == R.drawable.ic_bell) {
            setImageResource(R.drawable.co_ic_bell); imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
            background = UniviaGlass.bellBackground(resources)
            val side = (48 - UniviaGlass.BELL_GLYPH) / 2
            setPadding(dp(context, side), dp(context, side - 1), dp(context, side), dp(context, side + 1))
        }
    }
    fun row(parent: LinearLayout, title: String, body: String = "", icon: Int = R.drawable.home_forms, action: (() -> Unit)? = null): LinearLayout {
        val context = parent.context
        val row = panel(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(context, 56) }
        row.addView(ImageView(context).apply { setImageResource(icon); imageTintList = android.content.res.ColorStateList.valueOf(context.getColor(R.color.home_violet)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)).apply { marginEnd = dp(context, 10) })
        row.addView(column(context).apply { addView(text(context, title, 12f, true)); if (body.isNotBlank()) addView(text(context, body, 11f).apply { setTextColor(context.getColor(R.color.home_secondary)) }) }, LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null) {
            row.isClickable = true; row.isFocusable = true; row.setOnClickListener { action() }; CoordinatorUi.interactive(row)
            row.addView(ImageView(context).apply { setImageResource(R.drawable.ic_arrow_right); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(dp(context, 16), dp(context, 16)))
        }
        parent.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(context, 8) }); return row
    }
    fun button(context: Context, label: String, action: () -> Unit) = text(context, label, 12f, true).apply {
        gravity = Gravity.CENTER; minimumHeight = dp(context, 48); setTextColor(Color.WHITE)
        setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
        background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF086BCF.toInt(), 0xFF7842CF.toInt())).apply { cornerRadius = dp(context, 24).toFloat() }
        isClickable = true; isFocusable = true; setOnClickListener { action() }
    }
    fun avatar(context: Context, name: String, url: String, size: Int = 48): View = FrameLayout(context).apply {
        val initials = text(context, name.split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase(), 15f, true).apply {
            gravity = Gravity.CENTER; setTextColor(context.getColor(R.color.home_violet))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFEAE2FF.toInt()) }
        }
        addView(initials, FrameLayout.LayoutParams(-1, -1))
        if (url.startsWith("https://")) addView(ImageView(context).apply { Glide.with(this).load(url).circleCrop().into(this) }, FrameLayout.LayoutParams(-1, -1))
        layoutParams = LinearLayout.LayoutParams(dp(context, size), dp(context, size))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    fun organizationChip(context: Context, name: String, code: String, avatar: String, action: () -> Unit) = panel(context).apply {
        gravity = Gravity.CENTER; setPadding(dp(context, 6), dp(context, 8), dp(context, 6), dp(context, 8))
        addView(StudentShowcaseUi.avatar(context, code.ifBlank { name }, avatar, 36))
        addView(text(context, code.ifBlank { name }, 10f, true).apply { gravity = Gravity.CENTER; maxLines = 2 }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 4) })
        addView(text(context, "Member", 9f).apply { gravity = Gravity.CENTER })
        isClickable = true; isFocusable = true; contentDescription = "Open $name"; setOnClickListener { action() };CoordinatorUi.interactive(this)
    }
}
