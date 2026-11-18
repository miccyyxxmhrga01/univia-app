package com.example.kayara

import android.content.Context
import android.util.AttributeSet

/**
 * Busy indicator for actions over content that is already on screen (marking alerts read, opening an
 * alert, matching organizations). It is the compact Univia orbit, the same motion as page loading
 * ([UniviaLoaderView], [PageSkeletonView]), so the app has one loading language instead of the stock
 * Material spinner. It appears only after 200 ms, so quick actions and cache reads never flash it.
 */
class UniviaLoadingIndicator @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : UniviaLoaderView(context, attrs) {
    private var pending = false
    private val reveal = Runnable { pending = false; visibility = VISIBLE }

    init { visibility = GONE }

    /** Repeated calls keep the pending reveal; false hides at once. */
    fun loading(value: Boolean) {
        if (value) { if (visibility != VISIBLE && !pending) { pending = true; postDelayed(reveal, 200L) } }
        else { pending = false; removeCallbacks(reveal); visibility = GONE }
    }

    override fun onDetachedFromWindow() { pending = false; removeCallbacks(reveal); super.onDetachedFromWindow() }
}
