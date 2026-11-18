package com.example.kayara

import android.content.Context
import android.graphics.*
import android.view.View

/**
 * Report charts. The donut draws only its ring and total (its legend is native text beside it, with
 * values and percentages); the trend draws an area, labelled gridlines and the latest value. Both
 * describe their values to accessibility services.
 */
internal class CoordinatorChart(context: Context, private val kind: Kind) : View(context) {
    enum class Kind { DONUT, LINE }
    companion object {
        /** Active, For renewal, Inactive, Status unavailable (outlined in the legend). */
        val COLORS = intArrayOf(0xFF2F8F6B.toInt(), 0xFFD97706.toInt(), 0xFF8B7FA0.toInt(), 0xFFBCB0CE.toInt())
    }
    var values: List<Int> = emptyList(); set(value) { field = value; describe(); invalidate() }
    var names: List<String> = emptyList(); set(value) { field = value; describe(); invalidate() }
    private val deep = context.getColor(R.color.co_deep)
    private val secondary = context.getColor(R.color.co_ink_secondary)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private fun describe() {
        contentDescription = if (kind == Kind.DONUT) names.zip(values).joinToString(". ") { "${it.first}: ${it.second}" } + ". ${values.sum()} organizations in total."
            else "Submissions per month. " + names.zip(values).joinToString(", ") { "${it.first}: ${it.second}" }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    override fun onMeasure(w: Int, h: Int) {
        if (kind == Kind.DONUT) { val size = (132 * d).toInt(); setMeasuredDimension(size, size); return }
        setMeasuredDimension(MeasureSpec.getSize(w), ((if (resources.configuration.fontScale >= 1.3f) 190 else 160) * d).toInt())
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        p.typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.poppins_regular)
        if (kind == Kind.DONUT) donut(canvas) else line(canvas)
    }
    private fun donut(canvas: Canvas) {
        val w = width.toFloat(); val stroke = 15 * d
        val radius = minOf(w, height.toFloat()) / 2 - stroke / 2 - d
        val rect = RectF(w / 2 - radius, height / 2f - radius, w / 2 + radius, height / 2f + radius)
        val total = values.sum()
        p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.strokeCap = Paint.Cap.BUTT
        p.color = 0xFFECE5F5.toInt(); canvas.drawOval(rect, p)
        if (total > 0) {
            val gap = if (values.count { it > 0 } > 1) 2.5f else 0f
            var start = -90f
            values.forEachIndexed { i, n ->
                if (n <= 0) return@forEachIndexed
                val sweep = n * 360f / total
                p.color = COLORS[i % COLORS.size]
                canvas.drawArc(rect, start + gap / 2, (sweep - gap).coerceAtLeast(.5f), false, p)
                start += sweep
            }
        }
        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER
        p.typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.poppins_semibold)
        p.color = deep; p.textSize = 24 * sp
        canvas.drawText(total.toString(), w / 2, height / 2f + 4 * d, p)
        p.typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.poppins_regular)
        p.color = secondary; p.textSize = 10 * sp
        canvas.drawText("organizations", w / 2, height / 2f + 20 * d, p)
    }
    private fun line(canvas: Canvas) {
        if (values.isEmpty()) return
        val w = width.toFloat(); val h = height.toFloat()
        val left = 28 * d; val right = w - 14 * d; val top = 22 * d; val bottom = h - 28 * d
        val peak = values.maxOrNull() ?: 0
        val max = maxOf(4, ((peak + 3) / 4) * 4)
        fun x(i: Int) = left + (right - left) * i / (values.size - 1).coerceAtLeast(1)
        fun y(v: Int) = bottom - (bottom - top) * v / max
        p.textSize = 10 * sp; p.style = Paint.Style.FILL
        listOf(0, max / 2, max).forEach { g ->
            p.color = 0xFFE3D9F0.toInt(); p.strokeWidth = d; canvas.drawLine(left, y(g), right, y(g), p)
            p.color = secondary; p.textAlign = Paint.Align.RIGHT; canvas.drawText(g.toString(), left - 7 * d, y(g) + 3.5f * d, p)
        }
        val path = Path(); val area = Path()
        values.forEachIndexed { i, n -> if (i == 0) { path.moveTo(x(i), y(n)); area.moveTo(x(i), y(n)) } else { path.lineTo(x(i), y(n)); area.lineTo(x(i), y(n)) } }
        area.lineTo(x(values.lastIndex), y(0)); area.lineTo(x(0), y(0)); area.close()
        p.shader = LinearGradient(0f, top, 0f, bottom, 0x427C3AED, 0x007C3AED, Shader.TileMode.CLAMP)
        canvas.drawPath(area, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f * d; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND
        p.color = 0xFF6D28D9.toInt(); canvas.drawPath(path, p)
        values.forEachIndexed { i, n ->
            val last = i == values.lastIndex
            p.style = Paint.Style.FILL; p.color = if (last) 0xFF6D28D9.toInt() else Color.WHITE
            canvas.drawCircle(x(i), y(n), if (last) 4.6f * d else 2.8f * d, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = if (last) 2 * d else 1.6f * d; p.color = if (last) Color.WHITE else 0xFF6D28D9.toInt()
            canvas.drawCircle(x(i), y(n), if (last) 4.6f * d else 2.8f * d, p)
        }
        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER
        p.typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.poppins_semibold)
        p.color = deep; p.textSize = 11 * sp
        canvas.drawText(values.last().toString(), x(values.lastIndex), y(values.last()) - 10 * d, p)
        p.typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.poppins_regular)
        p.color = secondary; p.textSize = 10 * sp
        values.indices.forEach { i -> canvas.drawText(names.getOrElse(i) { "" }, x(i), h - 8 * d, p) }
    }
}
