package com.example.kayara

import android.view.View
import android.view.animation.PathInterpolator

/**
 * Smooth page changes between dock tabs (user request 2026-11-14: "add a smooth animation when navigating
 * to another icon"). The incoming page fades in while sliding a short distance in the direction of travel,
 * like a shared-axis transition, while the dock lens slides to the new icon. Only alpha and translation
 * animate (on a hardware layer), so no layout runs per frame. "Remove animations" turns it off.
 */
object TabMotion {
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)
    private const val DURATION_MS = 240L
    private const val SLIDE_DP = 28f
    private const val RISE_DP = 10f

    private val lastTab = mutableMapOf<String, Int>()

    /** Records the dock tab now showing in [workspace] (-1 for detail pages) and returns the direction travelled. */
    fun step(workspace: String, index: Int): Int {
        val from = lastTab[workspace] ?: -1
        if (index >= 0) lastTab[workspace] = index
        return direction(from, index)
    }

    /** +1 moving right along the dock, -1 moving left, 0 when the order is unknown (pages off the dock). */
    fun direction(from: Int, to: Int): Int = when {
        from < 0 || to < 0 || from == to -> 0
        to > from -> 1
        else -> -1
    }

    fun enter(page: View?, direction: Int) {
        val view = page ?: return
        view.animate().cancel()
        if (!StudentPremiumUi.motionEnabled(view.context)) { view.alpha = 1f; view.translationX = 0f; view.translationY = 0f; return }
        val density = view.resources.displayMetrics.density
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        view.alpha = 0f
        view.translationX = if (direction == 0) 0f else SLIDE_DP * density * direction * (if (rtl) -1 else 1)
        view.translationY = if (direction == 0) RISE_DP * density else 0f
        view.animate().alpha(1f).translationX(0f).translationY(0f)
            .setDuration(DURATION_MS).setInterpolator(ease).withLayer().start()
    }
}
