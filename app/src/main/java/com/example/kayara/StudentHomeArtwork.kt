package com.example.kayara

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.max
import kotlin.math.min

/** Native photo panels from the supplied campus artwork, with a readable white text area. */
class StudentCampusCard @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    private val community = id == R.id.studentHomeCommunityCard || id == R.id.studentExploreHero
    private val chats = id == R.id.studentChatsHero
    private val compactArtwork = id == R.id.studentExploreHero || chats
    init {
        background = CampusPhotoSurface(context, community, chats, compactArtwork)
        clipToOutline = true
        elevation = 4 * resources.displayMetrics.density
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = View.MeasureSpec.getSize(widthMeasureSpec)
        val scale = resources.configuration.fontScale
        val portion = when { chats && scale >= 1.3f -> 1f; scale >= 1.8f -> .88f; scale >= 1.3f -> .76f; chats -> .76f; community -> .68f; else -> .64f }
        getChildAt(0)?.let { child ->
            val params = child.layoutParams
            val desired = (width * portion).toInt()
            if (params.width != desired) { params.width = desired; child.layoutParams = params }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

internal object CampusArt {
    private val images = mutableMapOf<Int, Bitmap>()
    fun bitmap(context: Context, id: Int): Bitmap = images.getOrPut(id) {
        BitmapFactory.decodeResource(context.resources, id, BitmapFactory.Options().apply { inScaled = false })
    }
}

private class CampusPhotoSurface(context: Context, private val community: Boolean, chats: Boolean = false, private val compactArtwork: Boolean = false) : Drawable() {
    private val image = CampusArt.bitmap(context, if (chats) R.drawable.chats_screen else if (community) R.drawable.campus_explore else R.drawable.campus_entrance_sideview)
    private val softImage = Bitmap.createScaledBitmap(image, 48, (48f * image.height / image.width).toInt().coerceAtLeast(1), true)
    private val dp = context.resources.displayMetrics.density
    private val fontScale = context.resources.configuration.fontScale
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val output = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var cached: Bitmap? = null
    private val clip = Path()
    private var veil: Shader? = null
    override fun onBoundsChange(bounds: Rect) {
        cached = null
        clip.reset(); clip.addRoundRect(RectF(bounds), 20 * dp, 20 * dp, Path.Direction.CW)
        val solid = when { fontScale >= 1.8f -> .78f; fontScale >= 1.3f -> .61f; else -> .34f }
        val clear = when { fontScale >= 1.8f -> 1f; fontScale >= 1.3f -> .93f; else -> .72f }
        veil = LinearGradient(bounds.left.toFloat(), 0f, bounds.right.toFloat(), 0f,
            intArrayOf(Color.WHITE, Color.WHITE, 0xF0FFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, solid, (solid + clear) / 2, clear), Shader.TileMode.CLAMP)
    }
    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val bitmap = cached ?: Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888).also {
            val layer = Canvas(it)
            layer.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
            render(layer)
            cached = it
        }
        canvas.drawBitmap(bitmap, bounds.left.toFloat(), bounds.top.toFloat(), output)
    }

    private fun render(canvas: Canvas) {
        paint.alpha = 255
        paint.style = Paint.Style.FILL
        val save = canvas.save(); canvas.clipPath(clip)
        canvas.drawColor(Color.WHITE)
        val width = bounds.width().toFloat(); val height = bounds.height().toFloat()
        val left = width * if (!community) .40f else if (width / height > 3f) .34f else .22f
        val scale = max(height / image.height, width * .78f / image.width)
        paint.shader = null
        val fill = RectF(left, (height - image.height * scale) / 2,
            left + image.width * scale, (height + image.height * scale) / 2)
        // A soft copy fills the edges; the compact headers fit the sharp artwork without cropping it.
        paint.alpha = 96
        canvas.drawBitmap(softImage, null, if (compactArtwork) RectF(width * .32f, 0f, width, height) else fill, paint)
        paint.alpha = 255
        val photo = if (compactArtwork) {
            val fitted = min(height / image.height, width * .70f / image.width) * .96f
            RectF(width - image.width * fitted, (height - image.height * fitted) / 2,
                width, (height + image.height * fitted) / 2)
        } else RectF(fill).apply { inset(width() * .075f, height() * .075f) }
        val photoLayer = canvas.saveLayer(photo, null)
        canvas.drawBitmap(image, null, photo, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        paint.shader = LinearGradient(0f, photo.top, 0f, photo.bottom,
            intArrayOf(Color.TRANSPARENT, Color.BLACK, Color.BLACK, Color.TRANSPARENT),
            floatArrayOf(0f, .045f, .955f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(photo, paint)
        paint.xfermode = null; paint.shader = null
        canvas.restoreToCount(photoLayer)
        paint.shader = veil; canvas.drawRect(bounds, paint); paint.shader = null
        paint.style = Paint.Style.STROKE; paint.strokeWidth = dp; paint.color = 0xDFFFFFFF.toInt()
        canvas.drawRoundRect(RectF(bounds).apply { inset(dp / 2, dp / 2) }, 20 * dp, 20 * dp, paint)
        paint.style = Paint.Style.FILL; canvas.restoreToCount(save)
    }
    override fun getOutline(outline: Outline) { outline.setRoundRect(bounds, 20 * dp) }
    override fun setAlpha(alpha: Int) { output.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { output.colorFilter = colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

class StudentHomeGlassCard @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    // Native elevation casts a dark silhouette through translucent fills on API 30.
    init { background = StudentHomeSurface(resources.displayMetrics.density); elevation = 0f }
}

class StudentHomeSurface(private val dp: Float, private val colors: IntArray = intArrayOf(0xDCFFFFFF.toInt(), 0xA6F6F3FF.toInt()), private val radius: Float = 18f,
                         private val edge: Int = 0xEFFFFFFF.toInt()) : Drawable() {
    companion object {
        /** Text fields need a visible resting boundary (≥3:1, WCAG 1.4.11); cards keep the soft white edge. */
        fun field(c: Context, radius: Float = 14f) =
            StudentHomeSurface(c.resources.displayMetrics.density, radius = radius, edge = c.getColor(R.color.field_outline))
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var focused = false
    private var opacity = 255
    override fun isStateful() = true
    override fun onStateChange(state: IntArray): Boolean {
        val next = android.R.attr.state_focused in state
        if (next == focused) return false
        focused = next; invalidateSelf(); return true
    }
    override fun draw(canvas: Canvas) {
        val r = RectF(bounds).apply { inset(dp / 2, dp / 2) }
        paint.shader = LinearGradient(r.left, r.top, r.right, r.bottom, colors, null, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL; paint.alpha = opacity; canvas.drawRoundRect(r, radius * dp, radius * dp, paint)
        paint.shader = null; paint.style = Paint.Style.STROKE
        paint.color = if (focused) 0xFF6024E8.toInt() else edge; paint.alpha = opacity
        paint.strokeWidth = if (focused) 2 * dp else dp
        canvas.drawRoundRect(r, radius * dp, radius * dp, paint)
        paint.style = Paint.Style.FILL
    }
    override fun getOutline(outline: Outline) { outline.setRoundRect(bounds, radius * dp) }
    override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

class StudentGradientText @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : AppCompatTextView(context, attrs) {
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        paint.shader = LinearGradient(0f, 0f, w.toFloat().coerceAtLeast(1f), 0f,
            intArrayOf(context.getColor(R.color.home_gradient_blue), context.getColor(R.color.home_gradient_violet)), null, Shader.TileMode.CLAMP)
    }
}
