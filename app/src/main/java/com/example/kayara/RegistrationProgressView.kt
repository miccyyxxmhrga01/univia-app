package com.example.kayara

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat

/**
 * Compact, non-interactive progress for account creation (redesign 2026-11-17): "Step 3 of 7 · About you"
 * above seven thin segments. Completed segments are solid blue, the current one fills with the brand
 * gradient, upcoming ones stay empty. A viewed page cannot mark an identity verified.
 */
class RegistrationProgressView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private val caption = TextView(context)
    private val segments = LinearLayout(context)
    private val fills = mutableListOf<View>()
    private var shown: RegistrationStep? = null
    private var customShown = 0
    private var animation: ValueAnimator? = null

    init {
        orientation = VERTICAL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        isFocusable = true
        caption.textSize = 12f
        caption.setTextColor(context.getColor(R.color.login_secondary))
        caption.typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
        caption.includeFontPadding = false
        caption.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(caption, LayoutParams(-1, -2))
        segments.orientation = HORIZONTAL
        segments.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(segments, LayoutParams(-1, dp(6)).apply { topMargin = dp(8) })
        render(RegistrationStep.ACCOUNT)
    }

    private fun build(count: Int) {
        if (fills.size == count) return
        segments.removeAllViews(); fills.clear()
        repeat(count) { index ->
            val track = FrameLayout(context).apply { background = pill(context.getColor(R.color.surface_muted)) }
            val fill = View(context).apply {
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(context.getColor(R.color.action_blue_dark), context.getColor(R.color.action_blue))).apply { cornerRadius = dp(3).toFloat() }
                pivotX = 0f; scaleX = 0f
            }
            track.addView(fill, FrameLayout.LayoutParams(-1, -1))
            fills += fill
            segments.addView(track, LayoutParams(0, -1, 1f).apply { if (index > 0) marginStart = dp(4) })
        }
    }

    /** Compatibility for screens that only know the server phase (Verify uses AwaitingEmailVerification). */
    fun render(state: RegistrationState) = render(RegistrationStep.resolve(state, null))

    /** Any other short flow with the same look, e.g. password reset: "Step 2 of 3 · Check your email". */
    fun render(number: Int, count: Int, label: String) {
        build(count)
        caption.text = context.getString(R.string.signup_progress, number, count, label)
        contentDescription = context.getString(R.string.signup_progress_accessibility, number, count, label)
        val previous = customShown
        customShown = number; shown = null
        animation?.cancel()
        fills.forEachIndexed { index, fill -> fill.scaleX = if (index < number) 1f else 0f }
        val current = fills.getOrNull(number - 1) ?: return
        if (previous in 1 until number && Logo3DView.motionEnabled(context)) {
            current.scaleX = 0f
            animation = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 320; interpolator = DecelerateInterpolator()
                addUpdateListener { current.scaleX = it.animatedValue as Float }
                start()
            }
        }
    }

    fun render(step: RegistrationStep) {
        build(RegistrationStep.COUNT); customShown = 0
        val number = step.number.coerceAtMost(RegistrationStep.COUNT)
        val label = context.getString(step.label)
        caption.text = if (step == RegistrationStep.DONE) label
            else context.getString(R.string.signup_progress, number, RegistrationStep.COUNT, label)
        contentDescription = if (step == RegistrationStep.DONE) label
            else context.getString(R.string.signup_progress_accessibility, number, RegistrationStep.COUNT, label)
        val previous = shown
        shown = step
        animation?.cancel()
        fills.forEachIndexed { index, fill -> fill.scaleX = if (step == RegistrationStep.DONE || index + 1 <= number) 1f else 0f }
        // The current segment fills in when the step changes, so moving forward reads as progress.
        val current = fills.getOrNull(number - 1) ?: return
        if (step != RegistrationStep.DONE && previous != null && previous.number < step.number && Logo3DView.motionEnabled(context)) {
            current.scaleX = 0f
            animation = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 320; interpolator = DecelerateInterpolator()
                addUpdateListener { current.scaleX = it.animatedValue as Float }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() { animation?.cancel(); super.onDetachedFromWindow() }
    /** Kept for keyboard layouts; the segments are only 6dp tall, so nothing needs hiding. */
    @Suppress("UNUSED_PARAMETER") fun setCompact(compact: Boolean) = Unit
    private fun pill(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(3).toFloat() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
