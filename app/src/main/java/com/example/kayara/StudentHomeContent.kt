package com.example.kayara

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

enum class StudentHomeLoadState { LOADING, READY, EMPTY, ERROR }

/** Student-only home sections. Uses the same scrolling list as posts, retaining feed virtualization. */
class StudentHomeContent(
    parent: RecyclerView,
    private val onExplore: () -> Unit,
    private val onOrganization: (StudentHomeMembership) -> Unit,
    onRetryOrganizations: () -> Unit,
    onRetryFeed: () -> Unit,
    private val onTool: (StudentHomeTool) -> Unit = {},
    private val onShowUpdates: (String?) -> Unit = {},
    private val onJoinMore: () -> Unit = onExplore,
    // "See All" beside My organizations lists the student's own memberships.
    private val onSeeAllOrganizations: () -> Unit = onExplore
) {
    private val list = parent
    private val inflater = LayoutInflater.from(parent.context)
    val header: View = inflater.inflate(R.layout.view_student_home_header, parent, false)
    val footer: View = inflater.inflate(R.layout.view_student_home_feed_state, parent, false)
    val headerAdapter = StudentHomeSectionAdapter(header)
    val footerAdapter = StudentHomeSectionAdapter(footer)
    val campusFeedHeading: View = inflater.inflate(R.layout.view_student_home_campus_feed_header, parent, false)
    val campusFeedFooter: View = inflater.inflate(R.layout.view_student_home_campus_feed_footer, parent, false)
    val campusFeedHeadingAdapter = StudentHomeSectionAdapter(campusFeedHeading)
    val campusFeedFooterAdapter = StudentHomeSectionAdapter(campusFeedFooter)
    var joinedMemberships: List<StudentHomeMembership> = emptyList()
        private set
    private val news = header.findViewById<RecyclerView>(R.id.studentHomeNews)
    private val newsAdapter = StudentHomeUpdatesAdapter { onShowUpdates(it) }
    private val snap = PagerSnapHelper()
    private val showFeedLoading = Runnable { footerAdapter.show(true) }
    /** First loads show page-shaped outlines (PageSkeletons), like every other page: organization rows, then a feed card. */
    private val membershipSkeleton by lazy {
        val status = header.findViewById<TextView>(R.id.studentHomeOrganizationState)
        PageSkeletonView(header.context).shape(PageSkeletons.Kind.LIST, 2).describe(header.context.getString(R.string.student_home_loading)).also { skeleton ->
            (status.parent as? ViewGroup)?.let { it.addView(skeleton, it.indexOfChild(status) + 1, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        }
    }
    private val feedSkeleton by lazy {
        PageSkeletonView(footer.context).shape(PageSkeletons.Kind.EXPLORE, 1).describe(footer.context.getString(R.string.student_home_loading_updates)).also {
            (footer as ViewGroup).addView(it, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }


    init {
        header.findViewById<View>(R.id.btnJoinOrgShortcut).apply {
            contentDescription = context.getString(R.string.home_see_all_organizations)
            setOnClickListener { onSeeAllOrganizations() }
        }
        header.findViewById<View>(R.id.studentHomeJoinMore).setOnClickListener { onJoinMore() }
        header.findViewById<View>(R.id.studentHomeViewUpdates).setOnClickListener { onShowUpdates(null) }
        header.findViewById<View>(R.id.studentHomeRetryOrganizations).setOnClickListener { onRetryOrganizations() }
        footer.findViewById<View>(R.id.studentHomeFeedRetry).setOnClickListener { onRetryFeed() }
        campusFeedHeading.findViewById<View>(R.id.homeCampusFeedSeeAll).setOnClickListener { onShowUpdates(null) }
        // Approved redesign: one "Campus updates" section; its empty state is a glass card and the feed link a raised secondary button.
        campusFeedFooter.findViewById<TextView>(R.id.homeCampusFeedOpen).apply {
            background = CoordinatorKit.surface(context, CoordinatorSurface.RAISED, 24f)
            setTextColor(context.getColor(R.color.co_violet))
            setOnClickListener { onShowUpdates(null) }
        }
        campusFeedFooter.findViewById<TextView>(R.id.homeCampusFeedState).apply {
            background = CoordinatorKit.surface(context, CoordinatorSurface.GLASS, 20f)
            gravity = Gravity.CENTER; setTextColor(context.getColor(R.color.co_ink_secondary))
            val pad = CoordinatorKit.dp(context, 18); setPadding(pad, pad, pad, pad)
        }
        val dp = header.resources.displayMetrics.density
        // Approved redesign: violet tile on a dashed "Explore organizations" card.
        header.findViewById<View>(R.id.studentHomeJoinMoreFace).background = GradientDrawable().apply { setColor(0xFFEFE7FD.toInt()); cornerRadius = 12 * dp }
        header.findViewById<View>(R.id.studentHomeJoinMore).background = GradientDrawable().apply {
            cornerRadius = 20 * dp; setStroke((1.5f * dp).toInt(), 0xFFC9B8DE.toInt(), 5 * dp, 4 * dp)
        }
        if (header.resources.configuration.fontScale >= 1.3f) header.findViewById<View>(R.id.studentHomeJoinMore).layoutParams.width = (180 * dp).toInt()
        header.findViewById<TextView>(R.id.studentHomeHeroEyebrow).text = CoordinatorKit.eyebrow("")
        buildTools()
        if (header.resources.configuration.fontScale >= 1.3f) {
            stackSectionAction(R.id.btnJoinOrgShortcut)
            stackSectionAction(R.id.studentHomeViewUpdates)
            val heading = campusFeedHeading as LinearLayout
            val action = heading.findViewById<View>(R.id.homeCampusFeedSeeAll)
            val icon = heading.getChildAt(0); val title = heading.getChildAt(1)
            heading.removeAllViews(); heading.orientation = LinearLayout.VERTICAL
            heading.addView(LinearLayout(heading.context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(icon); addView(title)
            }, LinearLayout.LayoutParams(-1, -2))
            heading.addView(action, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END })
        }
        setGreeting("Student")
        news.layoutManager = LinearLayoutManager(header.context, RecyclerView.HORIZONTAL, false)
        news.adapter = newsAdapter
        news.itemAnimator = null
        snap.attachToRecyclerView(news)
        renderUpdates(emptyList())
        news.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) updateNewsDots()
            }
        })
        renderMemberships(emptyList(), StudentHomeLoadState.LOADING)
        renderFeed(StudentHomeLoadState.LOADING)
    }

    fun renderMemberships(rows: List<StudentHomeMembership>, state: StudentHomeLoadState) {
        val sections = StudentHomeSections.from(rows)
        joinedMemberships = sections.joined
        bindJoined(header.findViewById(R.id.myOrgsContainer), sections.joined)
        bindRows(header.findViewById(R.id.studentHomeApplications), sections.applications)
        val status = header.findViewById<TextView>(R.id.studentHomeOrganizationState)
        status.visibility = if (state == StudentHomeLoadState.ERROR) View.VISIBLE else View.GONE
        membershipSkeleton.loading(state == StudentHomeLoadState.LOADING && rows.isEmpty())
        status.setText(if (state == StudentHomeLoadState.ERROR) R.string.student_home_load_error else R.string.student_home_loading)
        header.findViewById<View>(R.id.studentHomeRetryOrganizations).visibility = if (state == StudentHomeLoadState.ERROR) View.VISIBLE else View.GONE
        header.findViewById<View>(R.id.studentHomeNoOrganizations).visibility =
            if (state == StudentHomeLoadState.READY && sections.joined.isEmpty()) View.VISIBLE else View.GONE
        // Application status lives in Requests; the greeting summarizes memberships and waiting requests.
        header.findViewById<View>(R.id.studentHomeApplicationHeading).visibility = View.GONE
        header.findViewById<TextView>(R.id.studentHomeHeroSummary).text = when {
            state == StudentHomeLoadState.LOADING && rows.isEmpty() -> header.context.getString(R.string.student_home_loading)
            state == StudentHomeLoadState.ERROR -> "Your organizations couldn't load. Try again below."
            else -> {
                val joined = sections.joined.size; val waiting = rows.count { it.status == "pending" }
                val lead = if (joined == 0) "Find an organization to join, or request a new one." else "You're a member of $joined ${if (joined == 1) "organization" else "organizations"}."
                if (waiting == 0) lead else "$lead $waiting ${if (waiting == 1) "request is" else "requests are"} waiting for a decision."
            }
        }
        listOf(R.id.studentToolForms).forEach { id -> header.findViewById<View>(id).apply {
            isEnabled = state != StudentHomeLoadState.LOADING || joinedMemberships.isNotEmpty()
            alpha = if (isEnabled) 1f else .55f
        } }
    }

    /** Coming up: the next published activity of each joined organization (up to three); hidden when none. */
    fun renderComingUp(items: List<Pair<StudentHomeMembership, StudentOrganizationActivity>>, open: (StudentHomeMembership) -> Unit) {
        val box = header.findViewById<LinearLayout>(R.id.studentHomeComingUp) ?: return
        box.removeAllViews()
        box.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        if (items.isEmpty()) return
        val c = box.context
        val dp = c.resources.displayMetrics.density
        box.addView(TextView(c).apply {
            setText(R.string.home_coming_up); setTextAppearance(R.style.TextAppearance_Home_Section)
            typeface = ResourcesCompat.getFont(c, R.font.poppins_bold); androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (14 * dp).toInt(); bottomMargin = (8 * dp).toInt() })
        val group = CoordinatorKit.group(box, 6)
        items.forEach { (membership, event) ->
            CoordinatorKit.row(group, CoordinatorKit.tile(c, R.drawable.co_ic_calendar, CoordinatorKit.Tone.ROSE), event.title.ifBlank { "Organization activity" },
                CoordinatorKit.joinMeta(listOf(event.date, event.time).filter { it.isNotBlank() }.joinToString(" · "), event.location, membership.name)) { open(membership) }
        }
    }

    fun setGreeting(name: String) {
        val firstName = name.trim().split(Regex("\\s+")).firstOrNull { it.isNotBlank() } ?: "Student"
        // Approved redesign: one line, "Good afternoon, Ana".
        header.findViewById<TextView>(R.id.studentHomeHeroGreeting).text = "${CoordinatorKit.greeting(header.context)}, $firstName"
    }

    private fun bindJoined(container: LinearLayout, rows: List<StudentHomeMembership>) {
        for (i in 0 until container.childCount) container.getChildAt(i).findViewById<ImageView>(R.id.studentHomeOrgAvatar)?.let { Glide.with(it).clear(it) }
        container.removeAllViews()
        val context = container.context
        val dp = container.resources.displayMetrics.density
        val width = ((if (resources(context).configuration.fontScale >= 1.3f) 180 else 148) * dp).toInt()
        // Approved redesign: raised cards with the organization's colour, full name and membership.
        rows.forEach { membership ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.START
                minimumHeight = (128 * dp).toInt(); isClickable = true; isFocusable = true
                setPadding((14 * dp).toInt(), (14 * dp).toInt(), (14 * dp).toInt(), (14 * dp).toInt())
                background = CoordinatorKit.surface(context, CoordinatorSurface.RAISED, 20f)
                contentDescription = context.getString(R.string.student_home_open_organization, membership.name, membership.position.ifBlank { context.getString(R.string.student_home_member) })
                setOnClickListener { onOrganization(membership) }
                CoordinatorUi.interactive(this, 20)
            }
            val face = android.widget.FrameLayout(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(CoordinatorKit.orgColor(membership.organizationId.ifBlank { membership.name })) }
                clipToOutline = true; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            face.addView(TextView(context).apply {
                gravity = Gravity.CENTER; textSize = 12f; setTextColor(Color.WHITE)
                typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
                text = membership.shortCode.ifBlank { membership.name.split(" ").filter { it.isNotBlank() && it.lowercase() !in setOf("of", "and", "the") }.take(3).joinToString("") { it.take(1) } }.take(3).uppercase()
            }, android.widget.FrameLayout.LayoutParams(-1, -1))
            val image = ImageView(context).apply { id = R.id.studentHomeOrgAvatar; visibility = View.GONE }
            face.addView(image, android.widget.FrameLayout.LayoutParams(-1, -1))
            if (membership.avatarUrl.isNotBlank()) { image.visibility = View.VISIBLE; Glide.with(image).load(membership.avatarUrl).circleCrop().into(image) }
            card.addView(face, LinearLayout.LayoutParams((40 * dp).toInt(), (40 * dp).toInt()))
            card.addView(TextView(context).apply {
                id = R.id.studentHomeOrgName; text = membership.name; textSize = 12f
                typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
                setTextColor(context.getColor(R.color.co_ink)); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (8 * dp).toInt() })
            card.addView(CoordinatorKit.secondary(context, membership.position.ifBlank { StudentStatusLabels.MEMBER }, 11f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = (4 * dp).toInt() })
            androidx.appcompat.widget.TooltipCompat.setTooltipText(card, membership.name)
            container.addView(card, LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = (10 * dp).toInt() })
        }
    }
    private fun resources(context: android.content.Context) = context.resources

    private fun buildTools() {
        val container = header.findViewById<LinearLayout>(R.id.studentHomeTools)
        val context = container.context
        val dp = container.resources.displayMetrics.density
        container.removeAllViews()
        // Approved redesign: equal raised tiles in a grid (3 columns, 2 with large text); every tile in a row has the same height.
        val tools = StudentHomeTool.entries.filter { it != StudentHomeTool.EVENTS }
        val columns = if (container.resources.configuration.fontScale >= 1.3f) 2 else 3
        fun tone(tool: StudentHomeTool) = when (tool) { StudentHomeTool.ANNOUNCEMENTS -> CoordinatorKit.Tone.ORANGE; StudentHomeTool.ORGANIZATION_REQUEST -> CoordinatorKit.Tone.BLUE; else -> CoordinatorKit.Tone.VIOLET }
        fun icon(tool: StudentHomeTool) = when (tool) { StudentHomeTool.FORMS -> R.drawable.co_ic_clipboard; StudentHomeTool.ANNOUNCEMENTS -> R.drawable.co_ic_megaphone
            StudentHomeTool.ORGANIZATION_REQUEST -> R.drawable.co_ic_plus; StudentHomeTool.EVENTS -> R.drawable.co_ic_calendar }
        tools.chunked(columns).forEachIndexed { r, chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
            for (i in 0 until columns) {
                val tool = chunk.getOrNull(i)
                val cell = if (tool == null) View(context) else CoordinatorKit.tool(context, context.getString(tool.label), icon(tool), tone(tool)) { onTool(tool) }.apply { id = tool.viewId }
                row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i < columns - 1) marginEnd = (10 * dp).toInt() })
            }
            container.addView(row, LinearLayout.LayoutParams(-1, -2).apply { if (r > 0) topMargin = (10 * dp).toInt() })
        }
    }

    private fun stackSectionAction(actionId: Int) {
        val action = header.findViewById<View>(actionId)
        val row = action.parent as LinearLayout
        val icon = row.getChildAt(0)
        val title = row.getChildAt(1)
        row.removeView(icon); row.removeView(title)
        row.orientation = LinearLayout.VERTICAL
        val heading = LinearLayout(row.context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        heading.addView(icon); heading.addView(title)
        row.addView(heading, 0, LinearLayout.LayoutParams(-1, -2))
        action.layoutParams = LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END }
    }

    /**
     * The older highlight carousel showed the same posts as the Campus updates cards right below it, under the same
     * "Campus updates" title, so every post appeared twice. The approved workspace redesign has one Campus updates
     * section (post cards with See All), so the carousel stays hidden and no longer loads images.
     */
    @Suppress("UNUSED_PARAMETER")
    fun renderUpdates(posts: List<FeedPostModel>) {
        if (newsAdapter.itemCount > 0) newsAdapter.submit(emptyList())
        news.visibility = View.GONE
        header.findViewById<View>(R.id.studentHomeViewUpdates).visibility = View.GONE
        header.findViewById<View>(R.id.studentHomeUpdatesHeading).visibility = View.GONE
        header.findViewById<LinearLayout>(R.id.studentHomeNewsDots).apply { removeAllViews(); visibility = View.GONE }
    }

    private fun updateNewsDots() {
        val position = snap.findSnapView(news.layoutManager)?.let { news.getChildAdapterPosition(it) }?.coerceAtLeast(0) ?: 0
        val dots = header.findViewById<LinearLayout>(R.id.studentHomeNewsDots)
        for (i in 0 until dots.childCount) dots.getChildAt(i).background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(header.context.getColor(if (i == position) R.color.home_blue else R.color.student_accent_soft))
        }
        if (newsAdapter.itemCount > 0) news.contentDescription = header.context.getString(R.string.home_news_page, position + 1, newsAdapter.itemCount)
    }

    fun dispose() { news.adapter = null }

    private fun bindRows(container: LinearLayout, rows: List<StudentHomeMembership>) {
        for (index in 0 until container.childCount) {
            container.getChildAt(index).findViewById<ImageView>(R.id.studentHomeOrgAvatar)?.let { Glide.with(it).clear(it) }
        }
        container.removeAllViews()
        for (membership in rows) {
            val row = inflater.inflate(R.layout.item_student_home_organization, container, false)
            val statusLabel = when (membership.status) {
                "approved" -> R.string.student_home_member
                "pending" -> R.string.student_home_pending
                "rejected" -> R.string.student_home_rejected
                else -> R.string.student_home_unknown_status
            }
            row.findViewById<TextView>(R.id.studentHomeOrgName).text = membership.name
            row.findViewById<TextView>(R.id.studentHomeOrgStatus).apply {
                setText(statusLabel)
                setTextColor(context.getColor(when (membership.status) {
                    "approved" -> R.color.success
                    "rejected" -> R.color.error
                    else -> R.color.action_blue_dark
                }))
                StudentPremiumUi.status(this, membership.status)
            }
            row.findViewById<TextView>(R.id.studentHomeOrgHelp).apply {
                visibility = if (membership.status == "rejected") View.VISIBLE else View.GONE
                setText(if (membership.status == "pending") R.string.student_home_pending_help else R.string.student_home_rejected_help)
            }
            row.findViewById<TextView>(R.id.studentHomeOrgInitials).text = membership.shortCode.ifBlank {
                membership.name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }
            }.take(3).uppercase()
            val avatar = row.findViewById<ImageView>(R.id.studentHomeOrgAvatar)
            if (membership.avatarUrl.isNotBlank()) {
                avatar.visibility = View.VISIBLE
                Glide.with(avatar).load(membership.avatarUrl).circleCrop().into(avatar)
            }
            row.contentDescription = row.context.getString(R.string.student_home_open_organization, membership.name, row.context.getString(statusLabel))
            row.setOnClickListener { onOrganization(membership) }
            container.addView(row)
        }
    }

    fun renderFeed(state: StudentHomeLoadState) {
        campusFeedFooter.findViewById<TextView>(R.id.homeCampusFeedState).apply {
            visibility = if (state == StudentHomeLoadState.READY) View.GONE else View.VISIBLE
            setText(when (state) {
                StudentHomeLoadState.LOADING -> R.string.home_campus_feed_loading
                StudentHomeLoadState.ERROR -> R.string.home_campus_feed_error
                else -> R.string.home_campus_feed_empty
            })
        }
        list.removeCallbacks(showFeedLoading)
        // The campus feed section already says when it's empty; this footer only carries errors (with Try again) and loading.
        footerAdapter.show(state == StudentHomeLoadState.ERROR)
        if (state == StudentHomeLoadState.LOADING) list.postDelayed(showFeedLoading, 200)
        footer.findViewById<TextView>(R.id.studentHomeFeedStateTitle).setText(when (state) {
            StudentHomeLoadState.ERROR -> R.string.student_home_updates_error
            StudentHomeLoadState.LOADING -> R.string.student_home_loading_updates
            else -> R.string.student_home_empty_updates
        })
        footer.findViewById<TextView>(R.id.studentHomeFeedStateBody).apply {
            visibility = if (state == StudentHomeLoadState.ERROR) View.VISIBLE else View.GONE
            setText(if (state == StudentHomeLoadState.ERROR) R.string.student_home_updates_error_body else R.string.student_home_empty_updates_body)
        }
        footer.findViewById<View>(R.id.studentHomeFeedRetry).visibility = if (state == StudentHomeLoadState.ERROR) View.VISIBLE else View.GONE
        // The footer itself appears after 200 ms (showFeedLoading), so the card outline shows with it.
        footer.findViewById<UniviaLoadingIndicator>(R.id.studentHomeFeedProgress).loading(false)
        feedSkeleton.loading(state == StudentHomeLoadState.LOADING, delayMillis = 0L)
        footer.findViewById<TextView>(R.id.studentHomeFeedStateTitle).visibility = if (state == StudentHomeLoadState.LOADING) View.GONE else View.VISIBLE
    }
}

class StudentHomeSectionAdapter(private val content: View) : RecyclerView.Adapter<StudentHomeSectionAdapter.Holder>() {
    private var shown = true
    class Holder(view: View) : RecyclerView.ViewHolder(view)
    override fun getItemCount() = if (shown) 1 else 0
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        (content.parent as? ViewGroup)?.removeView(content)
        return Holder(content)
    }
    override fun onBindViewHolder(holder: Holder, position: Int) = Unit
    fun show(visible: Boolean) {
        if (shown == visible) return
        shown = visible
        if (visible) notifyItemInserted(0) else notifyItemRemoved(0)
    }
}
