package com.example.kayara

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.RecyclerView

/** One scrolling header and an honest loading/error footer; ready/empty has no placeholder posts. */
class StudentExploreContent(
    parent: RecyclerView,
    private val onChange: () -> Unit,
    onRetry: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    val header: View = LayoutInflater.from(parent.context).inflate(R.layout.view_student_explore_header, parent, false)
    val headerAdapter = StudentHomeSectionAdapter(header)
    val query: EditText = header.findViewById(R.id.exploreQuery)
    var category = ExploreCategory.ALL
        private set
    var source = StudentFeedSource.ALL
        private set
    var savedOnly = false
        private set
    var searchOpen = false
        private set
    private val filters = listOf(R.id.exploreFilterAll, R.id.exploreFilterAnnouncements, R.id.exploreFilterEvents, R.id.exploreFilterUpdates)
        .zip(ExploreCategory.entries)
    private val footer = LinearLayout(parent.context).apply {
        orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER
        layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setPadding(16, 16, 16, 16)
    }
    /** First load: post-card outlines (PageSkeletons EXPLORE), like every other page's loading state. */
    private val skeleton = PageSkeletonView(parent.context).shape(PageSkeletons.Kind.EXPLORE, 2)
        .describe(parent.context.getString(R.string.page_loading_feed))
    private val message = TextView(parent.context).apply {
        textSize = 13f; setTextColor(context.getColor(R.color.home_secondary)); gravity = android.view.Gravity.CENTER
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val retry = TextView(parent.context).apply {
        textSize = 14f; setText(R.string.explore_retry); setTextColor(context.getColor(R.color.home_violet))
        minHeight = (48 * resources.displayMetrics.density).toInt(); minWidth = minHeight * 2
        gravity = android.view.Gravity.CENTER; isFocusable = true; isClickable = true
        setOnClickListener { onRetry() }
        background = StudentHomeSurface(resources.displayMetrics.density)
    }
    val footerAdapter = StudentHomeSectionAdapter(footer)

    init {
        header.findViewById<View>(R.id.showcaseFeedSearch).setOnClickListener { setSearchOpen(!searchOpen) }
        listOf(R.id.feedSourceAll, R.id.feedSourceCampus, R.id.feedSourceOrganizations).zip(StudentFeedSource.entries).forEach { (id, choice) ->
            header.findViewById<View>(id).setOnClickListener { source = choice; refreshFilters(); onChange() }
        }
        header.findViewById<View>(R.id.feedTypeFilter).setOnClickListener { anchor ->
            android.widget.PopupMenu(anchor.context, anchor).apply {
                ExploreCategory.entries.forEachIndexed { index, item -> menu.add(0, index, index, item.label) }
                setOnMenuItemClickListener { category = ExploreCategory.entries[it.itemId]; refreshFilters(); onChange(); true }; show()
            }
        }
        androidx.core.view.ViewCompat.setAccessibilityHeading(header.findViewById(R.id.exploreHeading), true)
        restyle(onBack)
        footer.addView(skeleton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)); footer.addView(message); footer.addView(retry)
        filters.forEach { (id, value) -> header.findViewById<View>(id).setOnClickListener {
            category = value; refreshFilters(); onChange()
        } }
        query.doAfterTextChanged { onChange() }
        query.setOnEditorActionListener { _, action, event ->
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH ||
                (event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER && event.action == android.view.KeyEvent.ACTION_DOWN)) {
                dismissKeyboard(); true
            } else false
        }
        header.findViewById<View>(R.id.exploreSavedFilter).setOnClickListener {
            savedOnly = !savedOnly; refreshFilters(); onChange()
        }
        header.findViewById<View>(R.id.exploreCloseSearch).setOnClickListener { setSearchOpen(false) }
        refreshFilters()
    }

    /**
     * Approved redesign: Campus feed is a page opened from Home, so it gets a back arrow and title; search and
     * filter are raised buttons, source chips read All / Campus / Organizations, and empty or error states sit in a glass card.
     */
    private fun restyle(onBack: (() -> Unit)?) {
        val c = header.context
        val heading = header.findViewById<TextView>(R.id.exploreHeading)
        heading.textSize = 22f; heading.setTextColor(c.getColor(R.color.co_ink))
        if (onBack != null) (heading.parent as? LinearLayout)?.let { row ->
            row.addView(CoordinatorKit.iconButton(c, R.drawable.co_ic_back, c.getString(R.string.explore_back)) { onBack() }, 0,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = CoordinatorKit.dp(c, 12) })
        }
        header.findViewById<View>(R.id.showcaseFeedSearch).background = CoordinatorKit.surface(c, CoordinatorSurface.RAISED, 24f)
        header.findViewById<View>(R.id.feedTypeFilter).background = CoordinatorKit.surface(c, CoordinatorSurface.RAISED, 24f)
        listOf(R.id.feedSourceAll to R.string.feed_source_all, R.id.feedSourceCampus to R.string.feed_source_campus,
            R.id.feedSourceOrganizations to R.string.feed_source_organizations).forEach { (id, label) -> header.findViewById<TextView>(id).setText(label) }
        footer.background = CoordinatorKit.surface(c, CoordinatorSurface.GLASS, 20f)
        val pad = CoordinatorKit.dp(c, 20); footer.setPadding(pad, pad, pad, pad)
        (footer.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = CoordinatorKit.dp(c, 4)
        message.setTextColor(c.getColor(R.color.co_ink_secondary))
        retry.background = CoordinatorKit.surface(c, CoordinatorSurface.RAISED, 24f)
    }

    @JvmOverloads
    fun restore(category: ExploreCategory, text: String, savedOnly: Boolean, open: Boolean, source: StudentFeedSource = StudentFeedSource.ALL) {
        this.source = source
        this.category = category; this.savedOnly = savedOnly
        query.setText(text); setSearchOpen(open, clear = false); refreshFilters()
    }

    fun setSearchOpen(open: Boolean, clear: Boolean = true) {
        searchOpen = open
        header.findViewById<View>(R.id.exploreSearchPanel).visibility = if (open) View.VISIBLE else View.GONE
        header.findViewById<View>(R.id.studentExploreHero).visibility = if (open) View.GONE else View.VISIBLE
        if (!open) {
            dismissKeyboard()
            if (clear) { savedOnly = false; query.setText("") }
        }
        refreshFilters(); onChange()
    }

    fun dismissKeyboard() {
        query.clearFocus()
        (query.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(query.windowToken, 0)
    }

    private fun refreshFilters() {
        listOf(R.id.feedSourceAll, R.id.feedSourceCampus, R.id.feedSourceOrganizations).zip(StudentFeedSource.entries).forEach { (id, choice) ->
            styleFilter(header.findViewById(id), source == choice, R.drawable.home_layers)
            header.findViewById<TextView>(id).setCompoundDrawables(null, null, null, null)
        }
        filters.forEach { (id, value) -> styleFilter(header.findViewById(id), value == category, value.icon) }
        styleFilter(header.findViewById(R.id.exploreSavedFilter), savedOnly, R.drawable.explore_bookmark)
    }

    private fun styleFilter(view: TextView, selected: Boolean, icon: Int) {
        view.isSelected = selected
        view.setTextColor(if (selected) Color.WHITE else view.context.getColor(R.color.home_ink))
        val dp = view.resources.displayMetrics.density
        // Prefer four readable category labels on compact phones; larger text can scroll.
        val compact = view.id != R.id.exploreSavedFilter && view.resources.configuration.screenWidthDp < 450 && view.resources.configuration.fontScale < 1.3f
        if (compact) {
            view.textSize = 12f; view.minWidth = (48 * dp).toInt()
            view.setPaddingRelative((8 * dp).toInt(), 0, (8 * dp).toInt(), 0)
            (view.layoutParams as? LinearLayout.LayoutParams)?.let { it.marginEnd = (6 * dp).toInt() }
        }
        // Same chips as Organizations and Requests: the selected one is solid violet, the rest are raised.
        // home_ink, not co_ink: the Student theme pass recolors clickable co_ink text violet.
        view.setTextColor(if (selected) Color.WHITE else view.context.getColor(R.color.home_ink))
        view.background = RippleDrawable(ColorStateList.valueOf(0x306024E8), CoordinatorKit.surface(view.context, if (selected) CoordinatorSurface.SELECTED else CoordinatorSurface.RAISED, 22f), null)
        val drawable = ContextCompat.getDrawable(view.context, icon)?.mutate()?.apply {
            setTint(if (selected) Color.WHITE else view.context.getColor(R.color.home_ink))
            setBounds(0, 0, (18 * dp).toInt(), (18 * dp).toInt())
        }
        view.setCompoundDrawablesRelative(if (compact) null else drawable, null, null, null)
        androidx.core.view.ViewCompat.setAccessibilityDelegate(view, object : androidx.core.view.AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = if (view.id == R.id.exploreSavedFilter) "android.widget.CheckBox" else "android.widget.RadioButton"
                info.isCheckable = true; info.isChecked = selected
            }
        })
    }

    fun renderState(loading: Boolean, error: Boolean, count: Int) {
        skeleton.loading(loading && count == 0)
        retry.visibility = if (error) View.VISIBLE else View.GONE
        message.text = when {
            error -> header.context.getString(R.string.explore_error)
            count == 0 && savedOnly && !loading -> header.context.getString(R.string.explore_no_saved)
            count == 0 && query.text.isNotBlank() && !loading -> header.context.getString(R.string.explore_no_results)
            count == 0 && !loading -> header.context.getString(R.string.showcase_feed_empty)
            else -> ""
        }
        message.visibility = if (message.text.isBlank()) View.GONE else View.VISIBLE
        footer.visibility = if (!loading && retry.visibility == View.GONE && message.visibility == View.GONE) View.GONE else View.VISIBLE
    }
}
