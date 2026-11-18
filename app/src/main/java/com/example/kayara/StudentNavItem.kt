package com.example.kayara

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.Keyframe
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.util.AttributeSet
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.animation.PathInterpolator
import android.widget.LinearLayout

/** Interruptible touch, pointer and selection feedback for the glass dock and rail. */
class StudentNavItem @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private var ready = false
    private var pointerInside = false
    private var keyboardActivation = false
    private var touchPressed = false
    private var glassAlpha = 0f
    private var targetGlassAlpha = -1f
    private var targetScale = Float.NaN
    private var targetLift = Float.NaN
    private var fade: ValueAnimator? = null
    private var pop: ObjectAnimator? = null
    private val glass = StudentGlassDrawable(resources, StudentGlassDrawable.SELECTED, StudentGlassNavigation.PILL_RADIUS_DP)
    // Same ease-out curve as the existing welcome/logo motion; native property animation only.
    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    // Gentle ease-in-out for the pop's return to rest, so the overshoot never snaps back.
    private val settle = PathInterpolator(0.3f, 0f, 0.2f, 1f)

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        ready = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (glassAlpha <= 0f) return
        glass.setBounds(0, 0, width, height)
        glass.alpha = (glassAlpha * 255).toInt()
        glass.draw(canvas)
    }

    override fun setSelected(selected: Boolean) {
        val changed = selected != isSelected
        super.setSelected(selected)
        if (ready && changed) {
            updateFeedback(!keyboardActivation)
            if (selected) celebrate() else restSelection()
        }
    }

    /**
     * Arrival feedback for a pointer or touch selection: the icon pops (overshoots ~12%, then
     * settles) and the label rises into place while the glass pill slides underneath. The fade-in
     * also hides the instant the icon and label turn white before the pill has fully arrived.
     * Keyboard and reduced-motion selections stay immediate.
     */
    private fun celebrate() {
        val icon = getChildAt(0) ?: return
        val label = getChildAt(1)
        if (keyboardActivation || isFocused || !isAttachedToWindow || !isLaidOut || !StudentPremiumUi.motionEnabled(context)) return
        pop?.cancel()
        icon.animate().cancel()
        // Starts from wherever the press left the icon (≈0.96), so there is no jump.
        val from = icon.scaleX.coerceAtMost(1f)
        fun scale(property: android.util.Property<View, Float>) = PropertyValuesHolder.ofKeyframe(property,
            Keyframe.ofFloat(0f, from),
            Keyframe.ofFloat(.4f, POP_PEAK).apply { interpolator = easeOut },
            Keyframe.ofFloat(1f, 1f).apply { interpolator = settle })
        val fade = PropertyValuesHolder.ofKeyframe(View.ALPHA,
            Keyframe.ofFloat(0f, .55f), Keyframe.ofFloat(.4f, 1f).apply { interpolator = easeOut }, Keyframe.ofFloat(1f, 1f))
        // The pop replaces any running icon animation, so it also carries the icon to its resting lift (President dock).
        val rise = PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, icon.translationY, if (targetLift.isNaN()) 0f else targetLift)
        pop = ObjectAnimator.ofPropertyValuesHolder(icon, scale(View.SCALE_X), scale(View.SCALE_Y), fade, rise).apply {
            duration = 340L
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { if (pop === animation) pop = null }
            })
            start()
        }
        if (label != null) {
            label.animate().cancel()
            label.translationY = 3f * resources.displayMetrics.density
            label.alpha = .5f
            label.animate().translationY(0f).alpha(1f).setDuration(220L).setInterpolator(easeOut).start()
        }
    }

    /** Leaving a destination drops any arrival motion still running, so the tab rests at once. */
    private fun restSelection() {
        pop?.let { running ->
            pop = null
            running.cancel()
            getChildAt(0)?.apply { alpha = 1f; scaleX = 1f; scaleY = 1f; translationY = if (targetLift.isNaN()) 0f else targetLift }
        }
        getChildAt(1)?.apply { animate().cancel(); translationY = 0f; alpha = 1f }
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        if (ready) updateFeedback(!keyboardActivation && !isFocused)
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val accessibility = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val pointer = event.isFromSource(InputDevice.SOURCE_MOUSE) || event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS
        if (pointer && !accessibility.isTouchExplorationEnabled) {
            pointerInside = event.actionMasked != MotionEvent.ACTION_HOVER_EXIT
            updateFeedback(true)
        }
        return super.onHoverEvent(event)
    }

    // Gesture recognition stays in native View.onTouchEvent, which calls performClick itself.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pointerInside = false; touchPressed = true }
            MotionEvent.ACTION_MOVE -> touchPressed = touchPressed && event.x >= 0 && event.x < width && event.y >= 0 && event.y < height
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { pointerInside = false; touchPressed = false }
        }
        val handled = super.onTouchEvent(event)
        updateFeedback(true)
        return handled
    }

    // Native View handles gesture recognition and invokes this for touch and accessibility.
    override fun performClick(): Boolean = super.performClick()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        keyboardActivation = true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val handled = super.onKeyUp(keyCode, event)
        keyboardActivation = false
        updateFeedback(false)
        return handled
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (ready) updateFeedback(false)
    }

    private fun updateFeedback(animate: Boolean) {
        val enabledMotion = StudentPremiumUi.motionEnabled(context)
        val motion = animate && isAttachedToWindow && isLaidOut && enabledMotion
        val pressed = (touchPressed || isPressed) && isEnabled
        val targetAlpha = when {
            isSelected && parent is StudentGlassNavigation -> 0f
            isSelected -> 1f
            pressed -> .65f
            pointerInside && isEnabled -> .35f
            else -> 0f
        }
        if (targetAlpha != targetGlassAlpha || !motion) {
            targetGlassAlpha = targetAlpha
            fade?.cancel()
            fade = null
            if (motion && kotlin.math.abs(glassAlpha - targetAlpha) > .001f) {
                fade = ValueAnimator.ofFloat(glassAlpha, targetAlpha).apply {
                    duration = 160L
                    interpolator = easeOut
                    addUpdateListener { glassAlpha = it.animatedValue as Float; invalidate() }
                    start()
                }
            } else { glassAlpha = targetAlpha; invalidate() }
        }
        val icon = getChildAt(0) ?: return
        val scale = when {
            !enabledMotion -> 1f
            pressed -> .96f
            pointerInside && isEnabled -> 1.02f
            else -> 1f
        }
        // President dock: the selected icon floats above the bar (horizontal docks only; the rail keeps it in line).
        val dock = parent as? StudentGlassNavigation
        val lift = if (isSelected && dock?.raisedSelection == true && dock.orientation == HORIZONTAL) -UniviaGlass.LIFT_DP * resources.displayMetrics.density else 0f
        if (targetScale == scale && targetLift == lift && motion) return
        targetScale = scale
        targetLift = lift
        // The arrival pop already ends at rest; only a new press or hover interrupts it.
        if (pop != null) {
            if (scale == 1f && motion) return
            pop?.cancel(); pop = null
            icon.alpha = 1f
        }
        icon.animate().cancel()
        if (motion) icon.animate().scaleX(scale).scaleY(scale).translationY(lift).setDuration(160L).setInterpolator(easeOut).withLayer().start()
        else { icon.scaleX = scale; icon.scaleY = scale; icon.translationY = lift }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pointerInside = false
        touchPressed = false
        updateFeedback(false)
    }

    override fun onDetachedFromWindow() {
        fade?.cancel(); fade = null
        pop?.cancel(); pop = null
        pointerInside = false
        touchPressed = false
        getChildAt(0)?.apply { animate().cancel(); scaleX = 1f; scaleY = 1f; translationY = 0f; alpha = 1f }
        getChildAt(1)?.apply { animate().cancel(); translationY = 0f; alpha = 1f }
        glassAlpha = 0f
        targetGlassAlpha = -1f
        targetScale = Float.NaN
        targetLift = Float.NaN
        super.onDetachedFromWindow()
    }

    private companion object {
        const val POP_PEAK = 1.12f
    }
}
