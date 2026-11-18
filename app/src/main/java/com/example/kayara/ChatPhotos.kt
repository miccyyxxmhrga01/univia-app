package com.example.kayara

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import java.io.File
import java.util.UUID
import com.example.kayara.CoordinatorKit as K

/**
 * Photos in conversations (user request 2026-11-17). Photos are shrunk on the phone, uploaded to private
 * storage for that conversation (migration 20261117110000) and shown through short-lived signed links.
 * Messages keep the references in `imageRefs`; their `text` is the caption, or "Sent a photo" when there is
 * none (`photoOnly`), so older app versions and chat previews still read sensibly.
 */
internal object ChatPhotos {
    /** Photos per message. */
    const val MAX = 6
    /** Longest side after shrinking, in pixels. */
    private const val MAX_SIDE = 1600
    /** Signed links last five minutes; reuse one for four. */
    private const val LINK_MS = 240_000L

    private val links = HashMap<String, Pair<String, Long>>()
    private val waiting = HashMap<String, MutableList<(String?) -> Unit>>()

    fun fallbackText(count: Int) = if (count == 1) "Sent a photo" else "Sent $count photos"

    /** Keeps only references this app can show: private chat storage, or older https links. */
    fun refs(value: Any?): List<String> = (value as? List<*>).orEmpty().mapNotNull { it as? String }
        .filter { PrivateFiles.isPrivate(it) || it.startsWith("https://") }.take(MAX)

    /** Decodes [source] upright, shrinks it to [MAX_SIDE] and writes a JPEG to the cache. Call off the main thread. */
    fun prepare(context: Context, source: Uri): File {
        val bitmap: Bitmap = Glide.with(context.applicationContext).asBitmap().load(source)
            .downsample(DownsampleStrategy.CENTER_INSIDE).override(MAX_SIDE, MAX_SIDE).disallowHardwareConfig()
            .submit().get()
        val folder = File(context.cacheDir, "chat-photos").apply { mkdirs() }
        val file = File(folder, "${UUID.randomUUID()}.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        return file
    }

    /** A usable link for [ref]: a cached signed link, a fresh one, or the https link itself. */
    fun resolve(ref: String, done: (String?) -> Unit) {
        if (!PrivateFiles.isPrivate(ref)) { done(ref.takeIf { it.startsWith("https://") }); return }
        links[ref]?.let { (url, at) -> if (SystemClock.elapsedRealtime() - at < LINK_MS) { done(url); return } }
        waiting[ref]?.let { it += done; return }
        waiting[ref] = mutableListOf(done)
        PrivateFiles.signedLink(ref) { url ->
            if (url != null) links[ref] = url to SystemClock.elapsedRealtime()
            waiting.remove(ref)?.forEach { it(url) }
        }
    }

    /** Glide caches by the private reference, so a new signed link never downloads the same photo twice. */
    private fun model(url: String, ref: String) = object : GlideUrl(url) { override fun getCacheKey() = ref }

    fun load(image: ImageView, ref: String) {
        image.setTag(R.id.chatPhotoRef, ref)
        Glide.with(image).clear(image)
        image.setImageDrawable(null)
        // Already on this phone: show it without asking the server for a link.
        Glide.with(image).load(model("https://cache.univia.invalid/photo", ref)).onlyRetrieveFromCache(true).centerCrop()
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean): Boolean {
                    // Glide forbids starting a load inside its own callback, so the network load is posted.
                    image.post {
                        resolve(ref) { url ->
                            if (url != null && image.getTag(R.id.chatPhotoRef) == ref)
                                Glide.with(image).load(model(url, ref)).centerCrop().into(image)
                        }
                    }
                    return true
                }
                override fun onResourceReady(resource: Drawable, model: Any, target: Target<Drawable>?, source: DataSource, first: Boolean) = false
            }).into(image)
    }

    /**
     * Photos inside a bubble: one wide photo, or a two-column grid of up to four with "+N" on the last.
     * [onOpen] receives the tapped photo's index.
     */
    fun bind(container: LinearLayout, refs: List<String>, onOpen: (Int) -> Unit) {
        container.removeAllViews()
        container.visibility = if (refs.isEmpty()) View.GONE else View.VISIBLE
        if (refs.isEmpty()) return
        val c = container.context
        val gap = K.dp(c, 4)
        if (refs.size == 1) {
            container.addView(tile(c, refs[0], 0, 0, onOpen), LinearLayout.LayoutParams(K.dp(c, 236), K.dp(c, 177)))
            return
        }
        val shown = refs.take(4)
        shown.chunked(2).forEachIndexed { row, pair ->
            val line = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { column, ref ->
                val index = row * 2 + column
                val more = if (index == shown.lastIndex) refs.size - shown.size else 0
                line.addView(tile(c, ref, index, more, onOpen), LinearLayout.LayoutParams(K.dp(c, 116), K.dp(c, 116)).apply {
                    if (column > 0) marginStart = gap
                })
            }
            container.addView(line, LinearLayout.LayoutParams(-2, -2).apply { if (row > 0) topMargin = gap })
        }
    }

    private fun tile(c: Context, ref: String, index: Int, more: Int, onOpen: (Int) -> Unit): View = FrameLayout(c).apply {
        background = GradientDrawable().apply { setColor(0xFFEDE6FB.toInt()); cornerRadius = K.dp(c, 14).toFloat() }
        outlineProvider = ViewOutlineProvider.BACKGROUND; clipToOutline = true
        val image = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        addView(image, FrameLayout.LayoutParams(-1, -1))
        load(image, ref)
        if (more > 0) addView(K.text(c, "+$more", 20f, 1, Color.WHITE).apply {
            gravity = Gravity.CENTER; setBackgroundColor(0x80000000.toInt())
        }, FrameLayout.LayoutParams(-1, -1))
        contentDescription = if (more > 0) "Photo ${index + 1}, and $more more" else "Photo ${index + 1}"
        isClickable = true; isFocusable = true
        setOnClickListener { onOpen(index) }
    }

    /** Opens the photos full screen once every link is ready. */
    fun view(c: Context, refs: List<String>, start: Int) {
        val urls = arrayOfNulls<String>(refs.size)
        var left = refs.size
        refs.forEachIndexed { i, ref ->
            resolve(ref) { url ->
                urls[i] = url
                if (--left == 0) {
                    val ready = urls.filterNotNull()
                    if (ready.isEmpty()) Toast.makeText(c, "This photo couldn't be opened.", Toast.LENGTH_SHORT).show()
                    else PhotoViewer.show(c, ready, start.coerceIn(0, ready.lastIndex))
                }
            }
        }
    }
}
