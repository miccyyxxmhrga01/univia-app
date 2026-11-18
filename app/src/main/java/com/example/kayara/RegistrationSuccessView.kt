package com.example.kayara

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View

class RegistrationSuccessView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var progress = if (Logo3DView.motionEnabled(context)) 0f else 1f
    private var animator: ValueAnimator? = null
    init { contentDescription = "Account setup complete" }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (progress < 1f) animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 480; addUpdateListener { progress = it.animatedValue as Float; invalidate() }; start()
        }
    }
    override fun onDraw(canvas: Canvas) {
        val radius = height * .34f
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(width / 2f - radius, 0f, width / 2f + radius, height.toFloat(),
            context.getColor(R.color.action_blue), context.getColor(R.color.brand_violet), Shader.TileMode.CLAMP)
        canvas.drawCircle(width / 2f, height / 2f, radius, paint)
        paint.shader = null; paint.color = Color.WHITE; paint.style = Paint.Style.STROKE
        paint.strokeWidth = radius * .12f; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
        val path = Path().apply { moveTo(width / 2f - radius * .43f, height / 2f); rLineTo(radius * .3f, radius * .3f); rLineTo(radius * .6f, -radius * .65f) }
        val measure = PathMeasure(path, false)
        val drawn = Path(); measure.getSegment(0f, measure.length * progress, drawn, true)
        canvas.drawPath(drawn, paint)
    }
    override fun onDetachedFromWindow() { animator?.cancel(); super.onDetachedFromWindow() }
}
