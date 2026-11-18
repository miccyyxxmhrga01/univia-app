package com.example.kayara

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.kayara.CoordinatorKit as K

/**
 * The cover shown while a screen confirms the signed-in account's access with the server.
 *
 * Opaque from the first frame (privileged controls must never show before access is confirmed); its
 * content eases in only after [REVEAL_DELAY] ms, so quick checks never flash a loader. Behind, the outline
 * of the page being opened ([PageSkeletons]) shimmers faintly; in front, a glass card holds Univia's own
 * loader ([UniviaLoaderView]: the brand medallion with an orbiting comet), the page's name ("Opening
 * Documents") and the status, which keeps the "Checking account access…" wording screen readers and
 * tests rely on. A failure becomes a calm retry card; success fades the cover away.
 */
@SuppressLint("ViewConstructor")
class AccountLoadingView(context: Context) : FrameLayout(context) {
    companion object {
        const val REVEAL_DELAY = 120L
        private const val SLOW_AFTER = 6000L
        private const val PAGE_ALPHA = .5f
    }
    private val ease = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    private val motion = Logo3DView.motionEnabled(context)
    /** Holds the outline of the page being opened; rebuilt when the page changes. */
    private val page = FrameLayout(context)
    private var spec: PageSkeletons.Spec? = null
    /** Soft white light behind the card, lifting it off the page outline. */
    private val glow = View(context).apply {
        background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = K.dp(context, 190).toFloat()
            colors = intArrayOf(0xD9FFFFFF.toInt(), 0x00FFFFFF)
        }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val loader = UniviaLoaderView(context)
    /** "Opening Documents" — the page being opened. */
    val title: TextView = K.text(context, context.getString(R.string.loader_opening_workspace), 16f, 1, context.getColor(R.color.co_deep)).apply {
        gravity = Gravity.CENTER
    }
    /** The polite live status. Public so callers and tests can read the current state. */
    val status: TextView = K.secondary(context, context.getString(R.string.access_checking), 13f).apply {
        gravity = Gravity.CENTER
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val card = K.column(context).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        // Solid (not see-through glass) so the page outline behind never shows through the text; a violet-tinted
        // elevation shadow keeps the app's raised-surface look.
        background = GradientDrawable().apply {
            setColor(0xFAFFFFFF.toInt()); cornerRadius = K.dp(context, 28).toFloat(); setStroke(maxOf(1, K.dp(context, 1)), 0xFFF1EBFA.toInt())
        }
        elevation = K.dp(context, 10).toFloat()
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) { outlineSpotShadowColor = 0x666D28D9; outlineAmbientShadowColor = 0x406D28D9 }
        setPadding(K.dp(context, 28), K.dp(context, 26), K.dp(context, 28), K.dp(context, 22))
        minimumWidth = K.dp(context, 236)
        addView(loader, LinearLayout.LayoutParams(K.dp(context, 104), K.dp(context, 104)))
        addView(title, LinearLayout.LayoutParams(-2, -2).apply { topMargin = K.dp(context, 14) })
        addView(status, LinearLayout.LayoutParams(-2, -2).apply { topMargin = K.dp(context, 4) })
    }
    private val problem = K.column(context).apply { gravity = Gravity.CENTER_HORIZONTAL; visibility = GONE }
    private val slow = Runnable { if (isChecking()) status.setText(R.string.access_checking_slow) }
    private var checking = true

    init {
        background = StudentBackdropDrawable(resources, true)
        isClickable = true; isFocusable = true
        elevation = 100f
        page.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(page, LayoutParams(-1, -1))
        addView(glow, LayoutParams(K.dp(context, 380), K.dp(context, 380), Gravity.CENTER))
        addView(card, LayoutParams(-2, -2, Gravity.CENTER).apply { leftMargin = K.dp(context, 24); rightMargin = K.dp(context, 24) })
        addView(problem, LayoutParams(-1, -2, Gravity.CENTER).apply { leftMargin = K.dp(context, 20); rightMargin = K.dp(context, 20) })
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        hideContent()
    }

    fun isChecking() = checking

    /** Opaque at once (nothing privileged shows), without drawing yet: the screen picks its page outline on start. */
    fun prepare() { checking = true; animate().cancel(); visibility = VISIBLE; alpha = 1f; hideContent() }

    /** Show the loading state for [next] (or the current page). Content eases in after a short delay. */
    fun checking(next: PageSkeletons.Spec? = null) {
        checking = true
        show(next ?: spec ?: PageSkeletons.Spec(PageSkeletons.Kind.LIST))
        removeCallbacks(slow)
        status.setText(R.string.access_checking)
        problem.visibility = GONE; problem.removeAllViews()
        card.visibility = VISIBLE; glow.visibility = VISIBLE; page.visibility = VISIBLE
        if (visibility != VISIBLE) { visibility = VISIBLE; hideContent() }
        animate().cancel(); alpha = 1f
        if (card.alpha < 1f) reveal()
        postDelayed(slow, SLOW_AFTER)
    }

    /** Replace the loader with a retry card. The page outline stays faintly behind it for continuity. */
    fun failed(message: String, retry: () -> Unit) {
        checking = false
        removeCallbacks(slow)
        visibility = VISIBLE; animate().cancel(); alpha = 1f
        card.animate().cancel(); card.visibility = GONE; glow.visibility = GONE
        page.animate().cancel(); page.alpha = .35f
        status.text = message
        problem.removeAllViews()
        K.state(problem, R.drawable.co_ic_wifi_off, context.getString(R.string.access_failed_title), message,
            context.getString(R.string.access_try_again) to retry, 0)
        problem.visibility = VISIBLE
        problem.announceForAccessibility(message)
    }

    /** Access confirmed: the card lifts slightly as the cover fades, revealing the page underneath. */
    fun dismiss() {
        checking = false
        removeCallbacks(slow)
        if (visibility != VISIBLE) return
        if (!motion || !isAttachedToWindow) { visibility = GONE; return }
        card.animate().scaleX(1.04f).scaleY(1.04f).setDuration(200L).setInterpolator(ease).start()
        animate().alpha(0f).setDuration(200L).setInterpolator(ease).withEndAction {
            visibility = GONE; alpha = 1f; card.scaleX = 1f; card.scaleY = 1f
        }.start()
    }

    /** Hide at once, with no animation (saved content may show immediately). */
    fun hideNow() { checking = false; removeCallbacks(slow); animate().cancel(); visibility = GONE; alpha = 1f }

    /** Draw the outline of [next] and name it in the card ("Opening Settings", "Opening conversation"). */
    fun show(next: PageSkeletons.Spec) {
        if (next == spec) return
        spec = next
        page.removeAllViews()
        page.addView(PageSkeletons.page(context, next), LayoutParams(-1, -1))
        title.text = if (next.label.isBlank()) context.getString(R.string.loader_opening_workspace)
            else context.getString(R.string.loader_opening, next.label)
        // Keep the card centred on the content area, above a dock or chat composer.
        (card.layoutParams as? LayoutParams)?.let { it.bottomMargin = K.dp(context, PageSkeletons.bottomChrome(next)); card.layoutParams = it }
        (glow.layoutParams as? LayoutParams)?.let { it.bottomMargin = K.dp(context, PageSkeletons.bottomChrome(next)); glow.layoutParams = it }
    }

    /** The page outline currently drawn, for tests. */
    fun skeleton() = spec

    private fun hideContent() {
        page.animate().cancel(); card.animate().cancel(); glow.animate().cancel()
        page.alpha = 0f; glow.alpha = 0f; card.alpha = 0f
    }

    private fun reveal() {
        if (!motion) { page.alpha = PAGE_ALPHA; glow.alpha = 1f; card.alpha = 1f; card.scaleX = 1f; card.scaleY = 1f; card.translationY = 0f; return }
        page.animate().alpha(PAGE_ALPHA).setStartDelay(REVEAL_DELAY).setDuration(260L).setInterpolator(ease).start()
        glow.animate().alpha(1f).setStartDelay(REVEAL_DELAY).setDuration(260L).setInterpolator(ease).start()
        card.scaleX = .94f; card.scaleY = .94f; card.translationY = 10f * resources.displayMetrics.density
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setStartDelay(REVEAL_DELAY).setDuration(280L).setInterpolator(ease).start()
    }

    override fun onDetachedFromWindow() { removeCallbacks(slow); super.onDetachedFromWindow() }
}
