package com.example.kayara

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.view.View
import android.view.animation.PathInterpolator
import androidx.annotation.LayoutRes
import androidx.core.animation.doOnEnd
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction

/** FragmentManager draws both pages during hide/show and finishes interrupted switches. */
abstract class DockPageFragment(@LayoutRes layout: Int = 0) : Fragment(layout) {
    override fun onCreateAnimator(transit: Int, enter: Boolean, nextAnim: Int): Animator? {
        val direction = when (transit) {
            FragmentTransaction.TRANSIT_FRAGMENT_OPEN -> 1
            FragmentTransaction.TRANSIT_FRAGMENT_CLOSE -> -1
            else -> return super.onCreateAnimator(transit, enter, nextAnim)
        }
        return TabMotion.animator(requireView(), direction, enter)
    }
}

internal object TabMotion {
    private val easeOut = PathInterpolator(.23f, 1f, .32f, 1f)
    // Tab switches (2026-11-19, "smooth transition"): a longer, more visible slide and fade than before (220 ms, 24 dp).
    private const val DURATION_MS = 300L
    private const val TRAVEL_DP = 56f

    fun configure(transaction: FragmentTransaction, outgoing: View?, from: Int, to: Int) {
        if (from < 0 || to < 0 || from == to || outgoing?.isLaidOut != true ||
            !outgoing.isInTouchMode || !StudentPremiumUi.motionEnabled(outgoing.context)) return

        val transit = if (to > from) FragmentTransaction.TRANSIT_FRAGMENT_OPEN else FragmentTransaction.TRANSIT_FRAGMENT_CLOSE
        transaction.setTransition(transit)
    }

    fun animator(page: View, direction: Int, entering: Boolean): Animator {
        val rail = page.resources.configuration.screenWidthDp >= 600
        val translation = if (rail) View.TRANSLATION_Y else View.TRANSLATION_X
        val rtl = !rail && page.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val offset = TRAVEL_DP * page.resources.displayMetrics.density * direction * (if (rtl) -1 else 1)
        val alpha = if (entering) floatArrayOf(0f, 1f) else floatArrayOf(page.alpha, 0f)
        val travel = if (entering) floatArrayOf(offset, 0f) else floatArrayOf(translation.get(page), -offset / 2f)
        // The incoming page also settles from 97% scale; the outgoing one leaves a little faster.
        val scale = if (entering) floatArrayOf(.97f, 1f) else floatArrayOf(1f, 1f)
        return ObjectAnimator.ofPropertyValuesHolder(page,
            PropertyValuesHolder.ofFloat(View.ALPHA, *alpha),
            PropertyValuesHolder.ofFloat(translation, *travel),
            PropertyValuesHolder.ofFloat(View.SCALE_X, *scale),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, *scale)
        ).apply {
            duration = if (entering) DURATION_MS else DURATION_MS * 2 / 3
            interpolator = easeOut
            // Hidden tab views are reused, including when a later switch has motion disabled.
            doOnEnd { page.alpha = 1f; translation.set(page, 0f); page.scaleX = 1f; page.scaleY = 1f }
        }
    }

    fun enterDetail(page: View?) {
        if (page == null) return
        page.animate().cancel()
        if (!page.isInTouchMode || !StudentPremiumUi.motionEnabled(page.context)) {
            page.alpha = 1f
            page.translationY = 0f
            return
        }
        page.alpha = 0f
        page.translationY = 10f * page.resources.displayMetrics.density
        page.animate().alpha(1f).translationY(0f)
            .setDuration(DURATION_MS).setInterpolator(easeOut).withLayer().start()
    }
}
