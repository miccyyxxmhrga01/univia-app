package com.example.kayara

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide

/** Media belongs to the Explore fragment lifecycle, including rotation and Back. */
class StudentExplorePhotoViewer : DialogFragment() {
    private var pager: ViewPager2? = null
    private var pageCallback: ViewPager2.OnPageChangeCallback? = null
    private var selectedPage = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        selectedPage = savedInstanceState?.getInt("page") ?: requireArguments().getInt("page")
    }

    // A frame around the layout so Facebook's post bar can sit over the bottom of the photo.
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        android.widget.FrameLayout(inflater.context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(inflater.inflate(R.layout.dialog_student_explore_photos, this, false))
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        UniviaPressFeedback.install(view)
        val images = requireArguments().getStringArrayList("images").orEmpty()
        val current = view.findViewById<ViewPager2>(R.id.exploreViewerPager)
        pager = current
        val key = requireArguments().getString("key").orEmpty()
        val post = (parentFragment as? PhotoPostHost)?.photoPost(key)
        val adapter = StudentExplorePhotosAdapter(images)
        current.adapter = adapter
        val previous = view.findViewById<ImageButton>(R.id.exploreViewerPrevious)
        val next = view.findViewById<ImageButton>(R.id.exploreViewerNext)
        val label = view.findViewById<TextView>(R.id.exploreViewerPage)
        fun update(position: Int) {
            selectedPage = position
            label.text = getString(R.string.explore_photos, position + 1, images.size)
            previous.isEnabled = position > 0; next.isEnabled = position < images.lastIndex
            previous.alpha = if (previous.isEnabled) 1f else .35f
            next.alpha = if (next.isEnabled) 1f else .35f
        }
        current.setCurrentItem(selectedPage.coerceIn(0, images.lastIndex.coerceAtLeast(0)), false)
        pageCallback = object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = update(position)
        }.also(current::registerOnPageChangeCallback)
        update(current.currentItem)
        // With the post bar (Facebook) photos are swiped; the arrow row would sit under the bar.
        view.findViewById<View>(R.id.exploreViewerControls).visibility = if (images.size > 1 && post == null) View.VISIBLE else View.GONE
        post?.let { adapter.onTap = FacebookPhotoBar.attach(view as android.widget.FrameLayout, it, listOf(label.parent as View), insetBottom = false) }
        listOf(previous, next).forEach {
            it.background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF),
                StudentHomeSurface(resources.displayMetrics.density, intArrayOf(0x35FFFFFF, 0x18FFFFFF), 24f), null)
        }
        fun step(direction: Int) {
            val target = (current.currentItem + direction).coerceIn(0, images.lastIndex.coerceAtLeast(0))
            current.setCurrentItem(target, StudentPremiumUi.motionEnabled(requireContext()))
        }
        previous.setOnClickListener { step(-1) }; next.setOnClickListener { step(1) }
        view.findViewById<View>(R.id.exploreViewerClose).setOnClickListener { dismiss() }
        val padding = (8 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(view) { root, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            root.setPadding(padding + bars.left, padding + bars.top, padding + bars.right, padding + bars.bottom)
            insets
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { window ->
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            // Black from edge to edge, into the status bar and camera cutout, so the page behind never shows at the top.
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false
            }
        }
        view?.let(ViewCompat::requestApplyInsets)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page", pager?.currentItem ?: selectedPage)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        pageCallback?.let { pager?.unregisterOnPageChangeCallback(it) }
        pager?.adapter = null; pager = null; pageCallback = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "student.explore.photos"
        fun open(manager: FragmentManager, images: List<String>, page: Int, key: String = "") {
            if (manager.isDestroyed || manager.isStateSaved || manager.findFragmentByTag(TAG) != null || images.isEmpty()) return
            StudentExplorePhotoViewer().apply {
                arguments = Bundle().apply { putStringArrayList("images", ArrayList(images)); putInt("page", page); putString("key", key) }
            }.showNow(manager, TAG)
        }
    }
}

internal class StudentExplorePhotosAdapter(private val images: List<String>, private val onOpen: ((Int) -> Unit)? = null) : RecyclerView.Adapter<StudentExplorePhotosAdapter.Holder>() {
    var cropPreview = false
    /** In the full-screen viewer: a tap shows or hides the post bar. */
    var onTap: (() -> Unit)? = null
    class Holder(val image: ImageView) : RecyclerView.ViewHolder(image) {
        val requests = Glide.with(image)
    }
    override fun getItemCount() = images.size
    // Pinch to zoom: feed cards spring back (Instagram), the full-screen viewer keeps the zoom and adds double tap.
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(ZoomableImageView(parent.context).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        snapBack = onOpen != null; crop = cropPreview
        if (cropPreview) {
            background = android.graphics.drawable.GradientDrawable().apply { setColor(context.getColor(R.color.home_canvas)); cornerRadius = 10 * resources.displayMetrics.density }
            clipToOutline = true
        }
    })
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val request = holder.requests.load(images[position])
        if (cropPreview) request.centerCrop().into(holder.image) else request.fitCenter().into(holder.image)
        holder.image.contentDescription = holder.image.context.getString(if (onOpen == null) R.string.explore_photos else R.string.explore_photo, position + 1, images.size)
        holder.image.isClickable = onOpen != null || onTap != null; holder.image.isFocusable = onOpen != null
        holder.image.setOnClickListener(when {
            onOpen != null -> View.OnClickListener { onOpen.invoke(position) }
            onTap != null -> View.OnClickListener { onTap?.invoke() }
            else -> null
        })
    }
    override fun onViewRecycled(holder: Holder) { holder.requests.clear(holder.image); super.onViewRecycled(holder) }
}
