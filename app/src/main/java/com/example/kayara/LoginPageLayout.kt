package com.example.kayara

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Fits sign-in to the screen size, keeping the same card and field sizes during typing. */
class LoginPageLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun View.height(value: Int) {
        if (layoutParams.height != value) layoutParams = layoutParams.apply { height = value }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val brand = findViewById<LinearLayout>(R.id.loginBrand)
        val card = findViewById<View>(R.id.loginCard)
        val insets = ViewCompat.getRootWindowInsets(this)
        val keyboard = insets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
        val navigation = insets?.getInsets(WindowInsetsCompat.Type.systemBars())?.bottom ?: 0
        // Fit to the keyboard-free height; only the surrounding scroll viewport shrinks for typing.
        val pageHeight = MeasureSpec.getSize(heightMeasureSpec) + (keyboard - navigation).coerceAtLeast(0)
        val available = (pageHeight - paddingTop - paddingBottom).coerceAtLeast(0)
        val freeHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val modes = 0..4
        for (mode in modes) {
            configure(mode)
            brand.height(LayoutParams.WRAP_CONTENT)
            measureChildWithMargins(brand, widthMeasureSpec, 0, freeHeight, 0)
            measureChildWithMargins(card, widthMeasureSpec, 0, freeHeight, 0)
            val headerHeight = if (brand.visibility == GONE) 0 else brand.measuredHeight
            if (headerHeight + card.measuredHeight <= available || mode == modes.last) {
                // Spend spare room above the card, rather than overflowing below the screen.
                if (brand.visibility != GONE) brand.height((available - card.measuredHeight).coerceAtLeast(headerHeight))
                break
            }
        }
        super.onMeasure(widthMeasureSpec, freeHeight)
        setMeasuredDimension(measuredWidth, maxOf(measuredHeight, pageHeight))
    }

    private fun configure(mode: Int) {
        val compact = mode >= 2
        fun show(id: Int, visible: Boolean) { findViewById<View>(id).visibility = if (visible) VISIBLE else GONE }
        show(R.id.loginBrand, mode < 4)
        show(R.id.loginUniversity, mode == 0)
        show(R.id.loginCampusTitle, mode < 3)
        show(R.id.loginSwoosh, mode < 3)
        listOf(R.id.loginHeading, R.id.loginSubtitle, R.id.loginAccent).forEach { show(it, !compact) }
        show(R.id.loginAlternativeDivider, mode != 4)
        val logoSize = dp(when (mode) { 0 -> 90; 1 -> 64; else -> 48 })
        val logos = findViewById<LinearLayout>(R.id.loginLogos)
        logos.height(logoSize)
        for (index in 0 until logos.childCount) {
            logos.getChildAt(index).let { logo ->
                if (logo.layoutParams.width != logoSize || logo.layoutParams.height != logoSize)
                    logo.layoutParams = logo.layoutParams.apply { width = logoSize; height = logoSize }
            }
        }
        findViewById<View>(R.id.loginBisuLogo).let { logo ->
            val artworkSize = logoSize - dp(16)
            if (logo.layoutParams.width != artworkSize || logo.layoutParams.height != artworkSize)
                logo.layoutParams = logo.layoutParams.apply { width = artworkSize; height = artworkSize }
        }
        val form = findViewById<LinearLayout>(R.id.loginForm)
        val horizontal = dp(if (mode == 4) 8 else if (compact) 16 else 26)
        val top = if (mode == 4) dp(8) else if (compact) dp(12) else resources.getDimensionPixelSize(R.dimen.login_card_top)
        val bottom = if (mode == 4) dp(8) else resources.getDimensionPixelSize(R.dimen.login_card_bottom)
        if (form.paddingLeft != horizontal || form.paddingTop != top || form.paddingBottom != bottom)
            form.setPadding(horizontal, top, horizontal, bottom)
        val fieldHeight = if (compact) dp(48) else resources.getDimensionPixelSize(R.dimen.login_field_height)
        findViewById<View>(R.id.etUsername).height(fieldHeight)
        (findViewById<View>(R.id.etPassword).parent as View).height(fieldHeight)
        val button = findViewById<ViewGroup>(R.id.btnLogin)
        val label = button.getChildAt(0) as TextView
        val font = label.paint.fontMetricsInt
        val minimum = font.bottom - font.top + dp(16)
        button.height(maxOf(minimum, if (compact) dp(48) else resources.getDimensionPixelSize(R.dimen.login_action_height)))
    }
}
