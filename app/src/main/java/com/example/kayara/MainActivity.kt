package com.example.kayara

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.PathInterpolator
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle

/** A short, interruptible brand reveal before onboarding or sign-in. */
class WelcomeActivity : AppCompatActivity() {
    private var sequence: AnimatorSet? = null
    private var hasPlayed = false
    private var navigating = false
    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    private val textIds = listOf(R.id.introTitle, R.id.introSubtitle, R.id.introCampus)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Returning users already know the brand; avoid inflating and replaying the intro.
        if (IntroPreferences.isComplete(this)) {
            continueFlow()
            return
        }
        setContentView(R.layout.activity_main)
        UniviaInsets.apply(this)
        hasPlayed = savedInstanceState?.getBoolean("intro_played") ?: false
        if (!hasPlayed && motionEnabled()) prepareReveal()
    }

    override fun onResume() {
        super.onResume()
        if (navigating) return
        if (hasPlayed || !motionEnabled()) {
            restoreFinalState()
            continueFlow()
        } else {
            hasPlayed = true
            findViewById<Logo3DView>(R.id.introLogo).afterFirstFrame {
                if (!navigating && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) playReveal()
            }
        }
    }

    private fun motionEnabled() = Logo3DView.motionEnabled(this)

    private fun prepareReveal() {
        findViewById<Logo3DView>(R.id.introLogo).prepareReveal()
        textIds.forEach { id ->
            findViewById<View>(id).apply {
                alpha = 0f
                translationY = if (id == R.id.introCampus) 0f else 8f * resources.displayMetrics.density
            }
        }
    }

    private fun animate(view: View, property: String, end: Float, duration: Long, delay: Long = 0L) =
        ObjectAnimator.ofFloat(view, property, end).apply {
            this.duration = duration
            startDelay = delay
            interpolator = easeOut
        }

    private fun playReveal() {
        val reveal = mutableListOf<Animator>(
            findViewById<Logo3DView>(R.id.introLogo).createRevealAnimator()
        )
        textIds.forEachIndexed { index, id ->
            val text = findViewById<View>(id)
            val delay = 240L + index * 80L
            reveal += animate(text, "alpha", 1f, 300L, delay)
            reveal += animate(text, "translationY", 0f, 300L, delay)
        }
        val entrance = AnimatorSet().apply { playTogether(reveal) }
        // Keep the brand visible while the destination prepares its first frame.
        // Android crossfades the windows once sign-in or onboarding is ready.
        val hold = ValueAnimator.ofFloat(0f, 1f).apply { duration = 300L }
        sequence = AnimatorSet().apply {
            playSequentially(entrance, hold)
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) continueFlow()
                }
            })
            start()
        }
    }

    private fun restoreFinalState() {
        findViewById<Logo3DView>(R.id.introLogo).restoreFinalState()
        (textIds + listOf(R.id.introRoot)).forEach { id ->
            findViewById<View>(id).apply {
                alpha = 1f; translationY = 0f; scaleX = 1f; scaleY = 1f
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun continueFlow() {
        if (navigating || isFinishing || isDestroyed) return
        navigating = true
        val auth = com.example.kayara.auth.SupabaseAuth.getInstance()
        val next = when {
            !IntroPreferences.isComplete(this) -> Intent(this, OnboardingActivity::class.java)
            // Returning, fully registered account (a stored session is always email-verified, and the
            // cache is only written once the server confirmed a complete account): open its last
            // confirmed home directly; that screen's access guard re-checks with the server.
            // Otherwise resolve the account's state via registration.
            auth.currentUser != null -> {
                val landing = StartupDestinationCache.landingIntent(this)
                // Reopen where this account left off (tab, open form, conversation), then let each
                // screen's access guard confirm access again with the server.
                if (landing != null && SessionRestore.resume(this, landing)) {
                    if (motionEnabled()) overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                    finish()
                    return
                }
                landing ?: Intent(this, StudentSignUpActivity::class.java)
            }
            auth.verificationEmail != null -> Intent(this, StudentSignUpActivity::class.java)
            else -> Intent(this, StudentLoginActivity::class.java)
        }
        startActivity(next)
        if (motionEnabled()) overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onPause() {
        sequence?.cancel()
        sequence = null
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("intro_played", hasPlayed)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        sequence?.cancel()
        sequence = null
        super.onDestroy()
    }
}
