package com.example.kayara

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnPreDraw

/** A layered medallion: the original artwork, a beveled edge and a stationary soft shadow. */
class Logo3DView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {
    private val density = resources.displayMetrics.density
    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)
    private val easeInOut = PathInterpolator(0.77f, 0f, 0.175f, 1f)
    private val shadow = View(context)
    private val medallion = FrameLayout(context)
    private val edge = View(context)
    private val face = FrameLayout(context)
    private val artwork = ImageView(context)
    private val sheen = View(context)

    init {
        val values = context.obtainStyledAttributes(attrs, R.styleable.Logo3DView)
        val artworkInset = values.getDimensionPixelSize(R.styleable.Logo3DView_logoArtworkInset, 0)
        values.recycle()
        isFocusable = false
        clipChildren = false
        clipToPadding = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        val inset = (7f * density).toInt()
        fun layerParams() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            setMargins(inset, inset, inset, inset)
        }
        shadow.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            colors = intArrayOf(color(R.color.surface_action_shadow), Color.TRANSPARENT)
        }
        shadow.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(shadow, layerParams())
        medallion.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        medallion.clipChildren = false
        medallion.cameraDistance = 1200f * density
        addView(medallion, layerParams())
        edge.background = oval(R.color.outline, R.color.brand_violet, R.color.brand_navy)
        medallion.addView(edge, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        face.background = oval(R.color.surface_card, R.color.surface, R.color.surface_muted).apply {
            setStroke(density.toInt().coerceAtLeast(1), color(R.color.surface_edge_start))
        }
        face.clipToOutline = true
        medallion.addView(face, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        artwork.setImageResource(R.drawable.univia_logo)
        artwork.scaleType = ImageView.ScaleType.FIT_CENTER
        face.addView(artwork, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            setMargins(artworkInset, artworkInset, artworkInset, artworkInset)
        })
        sheen.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.TRANSPARENT, color(R.color.surface_edge_end), Color.TRANSPARENT))
        sheen.rotation = -24f
        sheen.scaleX = 0.55f
        face.addView(sheen, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        restoreFinalState()
    }

    private fun color(id: Int) = ContextCompat.getColor(context, id)

    private fun oval(vararg colors: Int) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, colors.map(::color).toIntArray()
    ).apply { shape = GradientDrawable.OVAL }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        (shadow.background as GradientDrawable).gradientRadius = minOf(w, h) * 0.46f
        shadow.translationY = h * 0.39f
    }

    /** Keep first-window rasterization and texture uploads outside the animation's clock. */
    fun afterFirstFrame(action: () -> Unit) {
        doOnPreDraw {
            val start = Runnable { action() }
            if (Build.VERSION.SDK_INT >= 29 && isHardwareAccelerated) {
                viewTreeObserver.registerFrameCommitCallback { postOnAnimation(start) }
            } else {
                postOnAnimation { postOnAnimation(start) }
            }
        }
    }

    fun prepareReveal(subtle: Boolean = false) {
        medallion.rotationX = if (subtle) 12f else 18f
        medallion.rotationY = if (subtle) -24f else -34f
        medallion.rotation = if (subtle) -2f else -4f
        medallion.scaleX = 0.94f
        medallion.scaleY = 0.94f
        medallion.translationY = -6f * density
        edge.translationX = 3f * density
        edge.translationY = 6f * density
        artwork.translationX = -2f * density
        shadow.scaleX = 0.8f
        shadow.alpha = 0.55f
        sheen.alpha = 0f
    }

    /** Only transforms and opacity change during playback; no layout or bitmap blur per frame. */
    fun createRevealAnimator(subtle: Boolean = false): AnimatorSet {
        val turnDuration = if (subtle) 400L else 520L
        fun motion(view: View, property: String, end: Float, duration: Long = turnDuration) =
            ObjectAnimator.ofFloat(view, property, end).apply {
                this.duration = duration
                interpolator = easeOut
            }
        sheen.translationX = -resources.displayMetrics.density * 100f
        val turn = AnimatorSet().apply {
            playTogether(
                motion(medallion, "rotationX", -3f),
                motion(medallion, "rotationY", 5f),
                motion(medallion, "rotation", 0.5f),
                motion(medallion, "scaleX", 1.015f),
                motion(medallion, "scaleY", 1.015f),
                motion(medallion, "translationY", -density),
                motion(edge, "translationX", 0f),
                motion(edge, "translationY", 3f * density),
                motion(artwork, "translationX", density),
                motion(shadow, "scaleX", 1f),
                motion(shadow, "alpha", 1f),
                motion(sheen, "alpha", 0.45f),
                motion(sheen, "translationX", 100f * density)
            )
        }
        val settle = AnimatorSet().apply {
            playTogether(
                motion(medallion, "rotationX", 0f, 200L),
                motion(medallion, "rotationY", 0f, 200L),
                motion(medallion, "rotation", 0f, 200L),
                motion(medallion, "scaleX", 1f, 200L),
                motion(medallion, "scaleY", 1f, 200L),
                motion(medallion, "translationY", 0f, 200L),
                motion(artwork, "translationX", 0f, 200L),
                motion(sheen, "alpha", 0f, 200L)
            )
            interpolator = easeInOut
        }
        return AnimatorSet().apply {
            playSequentially(turn, settle)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    // Cache the artwork separately from its moving light reflection.
                    listOf(edge, artwork).forEach { it.setLayerType(LAYER_TYPE_HARDWARE, null) }
                }
                override fun onAnimationEnd(animation: Animator) { restoreFinalState() }
            })
        }
    }

    fun restoreFinalState() {
        medallion.apply {
            rotationX = 0f; rotationY = 0f; rotation = 0f
            translationY = 0f; scaleX = 1f; scaleY = 1f
        }
        edge.translationX = 0f
        edge.translationY = 3f * density
        artwork.translationX = 0f
        sheen.alpha = 0f
        shadow.scaleX = 1f
        shadow.scaleY = 0.18f
        shadow.alpha = 1f
        listOf(edge, artwork).forEach { it.setLayerType(LAYER_TYPE_NONE, null) }
    }

    companion object {
        fun motionEnabled(context: Context) = Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        ) > 0f
    }
}
