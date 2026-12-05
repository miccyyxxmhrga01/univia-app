package com.example.kayara

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputFilter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.example.kayara.CoordinatorKit as K

/**
 * President "Create post", redesigned from the user's prototype (2026-11-16): Publish in the header, the
 * organization with its public audience, a post type, a writing card with a counter and a tip, a dashed photo
 * drop zone, and a tool bar (Photo, Template, Preview). View ids are unchanged, so AdminDashboardFragment's
 * publishing flow attaches as before. Nothing is ever pre-filled with sample content.
 */
internal class PresidentPostsUi(c: Context, organizationName: String, back: () -> Unit, compose: () -> Unit) {
    /** Post types match the Student feed's filters (StudentExploreFilter.category). */
    enum class Kind(
        val key: String,
        val label: String,
        val icon: Int,
        val tip: String,
        val hint: String,
        val template: String
    ) {
        ANNOUNCEMENT(
            "announcement",
            "Announcement",
            R.drawable.co_ic_megaphone,
            "Lead with what changed and who it's for.",
            "Share an announcement, deadline, or campus-wide notice…",
            "What: \nFor: \nWhen: "
        ),
        EVENT(
            "event",
            "Event",
            R.drawable.co_ic_calendar,
            "Include the date, time and venue.",
            "Share the event highlights, schedule, and who can join…",
            "Event: \nDate and time: \nVenue: \nWho can join: "
        ),
        UPDATE(
            "update",
            "Update",
            R.drawable.home_layers,
            "Share news, results or reminders.",
            "Share recent progress, results, or a quick reminder…",
            "Update: \nDetails: "
        )
    }

    private val org = organizationName.ifBlank { "Organization" }
    private val ctx = c
    private fun dp(v: Number) = K.dp(ctx, v)
    var category = Kind.ANNOUNCEMENT.key
        private set
    private val kind get() = Kind.entries.first { it.key == category }

    val root = K.column(c).apply { background = StudentBackdropDrawable(resources, true) }
    private val title = K.text(c, "Create post", 20f, 1, c.getColor(R.color.co_deep)).apply { K.fitOneLine(this, 15f) }
    // Organization posts: a labelled "New post" action instead of a bare pencil.
    private val newPost = K.button(c, "New post", K.Style.PRIMARY, R.drawable.co_ic_plus) { compose() }.apply { setPadding(dp(14), 0, dp(16), 0) }
    private val publishSlot = FrameLayout(c)
    val publish = K.button(c, "Publish", K.Style.PRIMARY) {}.apply {
        id = R.id.btnSubmitPost; isEnabled = false; setPadding(dp(18), 0, dp(16), 0)
    }
    val editor = ScrollView(c).apply { isFillViewport = true; clipToPadding = false }
    val content = K.column(c).apply { setPadding(dp(20), dp(16), dp(20), dp(20)) }
    val author = K.secondary(c, "President", 12f)
    private val avatar = StudentShowcaseUi.avatar(c, organizationName, "", 50) as FrameLayout
    val avatarPhoto = ImageView(c).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private var avatarUrl: String? = null
    private val kinds = K.hRow(c)
    private val tip = K.secondary(c, "", 11.5f)
    private val counter = K.secondary(c, "0/$MAX_TEXT", 11.5f)
    val input = K.field(c, "What’s on your mind? Share an update with the campus…", lines = 5).apply {
        id = R.id.etComposeText; filters = arrayOf(InputFilter.LengthFilter(MAX_TEXT)); minHeight = dp(150)
        background = null; setPadding(0, dp(6), 0, dp(6)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        contentDescription = "Post text"; isSaveEnabled = true
    }
    val photoCount = K.secondary(c, "Photos are optional", 12f).apply { id = R.id.tvPhotoCount; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    /** The dashed drop zone is the Add photos control (id btnAddPhoto); the fragment attaches the picker to it. */
    val addPhotos: LinearLayout = K.hRow(c).apply {
        id = R.id.btnAddPhoto; minimumHeight = dp(84); setPadding(dp(16), dp(14), dp(14), dp(14))
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat(); setColor(0xB3FFFFFF.toInt()); setStroke(dp(1.5f), 0xFFC9B8DE.toInt(), dp(6).toFloat(), dp(5).toFloat())
        }
        isClickable = true; isFocusable = true; contentDescription = "Add photos or flyers"
        CoordinatorUi.interactive(this, 20)
    }
    val removePhotos = K.link(c, "Remove all photos") {}.apply { id = R.id.btnRemovePhoto; minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL }
    val photos = K.column(c).apply { id = R.id.photoPreviewContainer }
    val previews = K.column(c).apply { id = R.id.photoPreviewList }
    val error = K.text(c, "", 12f, color = c.getColor(R.color.co_bad)).apply { visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    private val footer = K.column(c)
    private val tools = mutableListOf<View>()
    val status = K.secondary(c, "Loading posts…", 13f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE; setPadding(dp(24), dp(12), dp(24), dp(12)) }
    val success = K.text(c, K.withIcon(c, R.drawable.co_ic_check_circle, c.getColor(R.color.co_ok), "Post published", 15f), 13f, 1, c.getColor(R.color.co_ok)).apply {
        visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setPadding(dp(24), dp(12), dp(24), dp(12))
    }
    val feed = RecyclerView(c).apply { id = R.id.rvFeed; clipToPadding = false; setPadding(dp(12), 0, dp(12), dp(24)) }
    private val feedPage = K.column(c)
    /** Posts list filter: all, announcement, event or update (StudentExploreFilter categories). */
    var filter = "all"
        private set
    var onFilter: (() -> Unit)? = null
    var onSwitchMode: ((Boolean) -> Unit)? = null
    var selectedPhotosProvider: (() -> List<Uri>)? = null
    private var totalPosts = 0
    private var composerOpen = true
    private lateinit var modeCreate: TextView
    private lateinit var modePublished: TextView
    private lateinit var quickTemplate: TextView
    private val filterHost = K.column(c).apply { setPadding(dp(16), 0, dp(16), 0) }
    private val empty = K.column(c).apply { setPadding(dp(16), 0, dp(16), 0); visibility = View.GONE }
    private val summaryPhoto = ImageView(c).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    val renewal = K.column(c).apply { id = R.id.renewalBanner; visibility = View.GONE }

    init {
        // Header: back, title, and Publish (the bar's only primary action, as in the prototype).
        val header = K.hRow(c).apply { setPadding(dp(6), dp(8), dp(16), dp(8)) }
        header.addView(K.iconButton(c, R.drawable.co_ic_back, "Back", raised = false, click = back))
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        header.addView(newPost)
        publishSlot.addView(publish, FrameLayout.LayoutParams(-2, -2))
        header.addView(publishSlot)
        root.addView(header)
        root.addView(View(c).apply { setBackgroundColor(0x1F3B176A) }, LinearLayout.LayoutParams(-1, maxOf(1, dp(1))))

        val switcher = K.hRow(c).apply {
            background = K.surface(c, CoordinatorSurface.RECESSED, 18f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        fun modeTab(text: String, openComposer: Boolean) = K.text(c, text, 12.5f, 1, c.getColor(R.color.co_deep)).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(36)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            isClickable = true; isFocusable = true
            setOnClickListener {
                if (composerOpen != openComposer) {
                    onSwitchMode?.invoke(openComposer) ?: showComposer(openComposer)
                }
            }
        }
        modeCreate = modeTab("Create post", true)
        modePublished = modeTab("Published", false)
        switcher.addView(modeCreate, LinearLayout.LayoutParams(0, -2, 1f))
        switcher.addView(modePublished, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(switcher, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(10), dp(16), dp(2)) })

        // Organization, author and the public audience.
        val identity = K.hRow(c).apply { gravity = Gravity.TOP }
        identity.addView(ringedAvatar(c), LinearLayout.LayoutParams(dp(60), dp(60)))
        val names = K.column(c)
        names.addView(K.text(c, org, 16f, 1, c.getColor(R.color.co_deep)).apply { maxLines = 2 })
        names.addView(author, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
        names.addView(audiencePill(c), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
        identity.addView(names, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
        K.add(content, identity, 18)

        // Post type.
        // Three types share the row, so all of them stay visible at any text size.
        content.addView(kinds.apply { setPadding(0, dp(2), 0, dp(6)) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        drawKinds()

        // Writing card: text, then a tip for the chosen type and the character counter.
        val card = K.column(c).apply { background = K.surface(c, CoordinatorSurface.GLASS, 20f); setPadding(dp(16), dp(10), dp(16), dp(4)) }
        card.addView(input, LinearLayout.LayoutParams(-1, -2))
        card.addView(View(c).apply { setBackgroundColor(c.getColor(R.color.co_line)) }, LinearLayout.LayoutParams(-1, maxOf(1, dp(1))).apply { topMargin = dp(6) })
        val foot = K.hRow(c).apply { minimumHeight = dp(40); setPadding(0, dp(4), 0, dp(4)) }
        foot.addView(K.icon(c, R.drawable.home_sparkle, c.getColor(R.color.co_violet), 14), LinearLayout.LayoutParams(dp(14), dp(14)))
        foot.addView(tip, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6); marginEnd = dp(8) })
        quickTemplate = K.text(c, "Template", 11.5f, 1, c.getColor(R.color.co_violet)).apply {
            background = GradientDrawable().apply { setColor(0xFFEFE7FD.toInt()); cornerRadius = dp(999).toFloat() }
            setPadding(dp(10), dp(5), dp(10), dp(5))
            isClickable = true; isFocusable = true
            contentDescription = "Insert post template"
            setOnClickListener { insertTemplate() }
        }
        foot.addView(quickTemplate, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        foot.addView(counter)
        card.addView(foot)
        K.add(content, card, 14)
        input.doAfterTextChanged { text ->
            val n = text?.length ?: 0
            counter.text = "$n/$MAX_TEXT"
            counter.setTextColor(if (n >= MAX_TEXT * 9 / 10) 0xFF9A3412.toInt() else c.getColor(R.color.co_ink_secondary))
        }

        // Chosen photos, then the dashed drop zone.
        K.add(photos, previews, 8); K.add(photos, removePhotos, 4)
        K.add(content, photos, 8)
        addPhotos.addView(K.tile(c, R.drawable.ic_post_photo, K.Tone.VIOLET, 44))
        val copy = K.column(c)
        copy.addView(K.text(c, "Add photos or flyers", 14f, 1, c.getColor(R.color.co_deep)))
        copy.addView(K.secondary(c, "Up to 100 photos · Flyers, posters or highlights", 11.5f),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        copy.addView(photoCount, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        addPhotos.addView(copy, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14); marginEnd = dp(8) })
        addPhotos.addView(K.text(c, "+ Add", 12f, 1, c.getColor(R.color.co_violet)).apply {
            background = GradientDrawable().apply { setColor(0xFFEFE7FD.toInt()); cornerRadius = dp(999).toFloat() }
            setPadding(dp(12), dp(7), dp(12), dp(7)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        K.add(content, addPhotos, 12)
        K.add(content, error, 8)
        K.add(content, K.secondary(c, "Your post will appear on the public Campus Feed. Approved members of $org also get a notification.", 11.5f).apply {
            gravity = Gravity.CENTER
        }, 0)
        editor.addView(content); root.addView(editor, LinearLayout.LayoutParams(-1, 0, 1f))

        // Tool bar: only tools that work today (no polls, links or scheduling behind them yet).
        footer.addView(View(c).apply { setBackgroundColor(0x1F3B176A) }, LinearLayout.LayoutParams(-1, maxOf(1, dp(1))))
        val bar = K.hRow(c).apply { setBackgroundColor(0xF7FFFFFF.toInt()); setPadding(dp(8), dp(2), dp(8), dp(2)) }
        bar.addView(tool(c, "Photo", R.drawable.ic_post_photo, 0xFF15803D.toInt()) { addPhotos.performClick() }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(tool(c, "Template", R.drawable.co_ic_clipboard, 0xFFC2410C.toInt()) { insertTemplate() }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(tool(c, "Preview", R.drawable.ic_eye, 0xFF6D28D9.toInt()) { preview() }, LinearLayout.LayoutParams(0, -2, 1f))
        footer.addView(bar)
        root.addView(footer)

        K.add(renewal, K.secondary(c, "").apply { id = R.id.tvRenewalAcademicYear }, 4)
        K.add(renewal, K.link(c, "Renew organization") {}.apply { id = R.id.btnRenewNow }, 0)
        // Summary (user's design): logo, name with the verified check, campus and post count, and the public audience.
        val summary = K.hRow(c).apply { background = K.surface(c, CoordinatorSurface.GLASS, 20f); setPadding(dp(12), dp(12), dp(12), dp(12)) }
        val small = StudentShowcaseUi.avatar(c, organizationName, "", 40) as FrameLayout
        small.addView(summaryPhoto, FrameLayout.LayoutParams(-1, -1))
        summary.addView(ring(c, small, 46))
        val summaryText = K.column(c)
        summaryText.addView(nameWithCheck(c, org, 15f))
        status.setPadding(0, dp(2), 0, 0); status.textSize = 12f; status.maxLines = 2
        summaryText.addView(status)
        summary.addView(summaryText, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12); marginEnd = dp(8) })
        summary.addView(K.text(c, K.withIcon(c, R.drawable.co_ic_globe, c.getColor(R.color.co_violet), "Public Feed", 11.5f), 11.5f, 1, c.getColor(R.color.co_violet)).apply {
            background = GradientDrawable().apply { setColor(0xFFEFE7FD.toInt()); cornerRadius = dp(999).toFloat() }
            setPadding(dp(10), dp(6), dp(12), dp(6)); isClickable = true; isFocusable = true
            contentDescription = "Public Feed. Who sees these posts"
            setOnClickListener {
                K.infoSheet(c, "Who sees these posts", "Posts from $org appear on the public Campus feed for everyone on Univia. Approved members also get a notification when you publish.")
            }
        })
        feedPage.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(12), dp(16), dp(10)) })
        feedPage.addView(filterHost)
        K.add(feedPage, renewal, 0); K.add(feedPage, success, 0)
        feedPage.addView(empty)
        feedPage.addView(feed, LinearLayout.LayoutParams(-1, 0, 1f)); root.addView(feedPage, LinearLayout.LayoutParams(-1, 0, 1f))
        tip.text = kind.tip
        input.hint = kind.hint
        paintPublish(false)
        showComposer(true)
    }

    /** The organization photo in a violet ring with a check badge: an approved organization's official voice. */
    private fun ringedAvatar(c: Context): View {
        val ring = FrameLayout(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF7C3AED.toInt(), 0xFF4F46E5.toInt())).apply { shape = GradientDrawable.OVAL }
        }
        val inner = FrameLayout(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) } }
        avatar.addView(avatarPhoto, FrameLayout.LayoutParams(-1, -1))
        inner.addView(avatar, FrameLayout.LayoutParams(dp(50), dp(50), Gravity.CENTER))
        ring.addView(inner, FrameLayout.LayoutParams(dp(55), dp(55), Gravity.CENTER))
        ring.addView(ImageView(c).apply {
            setImageResource(R.drawable.co_ic_check); imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF6D28D9.toInt()); setStroke(dp(2), Color.WHITE) }
            setPadding(dp(4), dp(4), dp(4), dp(4)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.BOTTOM or Gravity.END))
        ring.contentDescription = "$org, official organization"
        return ring
    }

    private fun audiencePill(c: Context) = K.hRow(c).apply {
        background = K.surface(c, CoordinatorSurface.RAISED, 20f); setPadding(dp(12), dp(8), dp(12), dp(8))
        addView(K.icon(c, R.drawable.co_ic_globe, c.getColor(R.color.co_violet), 16), LinearLayout.LayoutParams(dp(16), dp(16)))
        addView(K.text(c, "Campus feed · Everyone on Univia", 12f, 1, c.getColor(R.color.co_ink)).apply { K.fitOneLine(this, 10.5f, wordsOnly = false) },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8); marginEnd = dp(6) })
        addView(K.icon(c, R.drawable.co_ic_chevron_down, c.getColor(R.color.co_ink_secondary), 14), LinearLayout.LayoutParams(dp(14), dp(14)))
        isClickable = true; isFocusable = true; contentDescription = "Audience: Campus feed, everyone on Univia. Learn more"
        setOnClickListener {
            K.infoSheet(c, "Who sees this post",
                "Posts from $org appear on the public Campus feed for everyone on Univia. Approved members of $org also get a notification when you publish.")
        }
        CoordinatorUi.interactive(this, 20)
    }

    private fun drawKinds() {
        val c = ctx
        kinds.removeAllViews()
        Kind.entries.forEach { k ->
            val on = k.key == category
            val chip = K.hRow(c).apply {
                minimumHeight = dp(42); setPadding(dp(8), 0, dp(8), 0); gravity = Gravity.CENTER
                background = K.surface(c, if (on) CoordinatorSurface.SELECTED else CoordinatorSurface.RAISED, 21f)
                addView(K.icon(c, k.icon, if (on) Color.WHITE else c.getColor(R.color.co_violet), 15), LinearLayout.LayoutParams(dp(15), dp(15)))
                addView(K.text(c, k.label, 12.5f, if (on) 1 else 0, if (on) Color.WHITE else c.getColor(R.color.co_ink)).apply { K.fitOneLine(this, 10f) },
                    LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
                contentDescription = k.label + " post"; isSelected = on; isClickable = true; isFocusable = true
                ViewCompat.setStateDescription(this, if (on) "Selected" else "Not selected")
                setOnClickListener { if (category != k.key) { category = k.key; tip.text = k.tip; input.hint = k.hint; drawKinds() } }
                CoordinatorUi.interactive(this, 21, choice = true)
            }
            kinds.addView(chip, LinearLayout.LayoutParams(0, -2, if (k == Kind.ANNOUNCEMENT) 1.35f else 1f).apply { if (k != Kind.entries.last()) marginEnd = dp(6) })
        }
    }

    private fun tool(c: Context, label: String, icon: Int, color: Int, click: () -> Unit) = K.hRow(c).apply {
        gravity = Gravity.CENTER; minimumHeight = dp(52)
        addView(K.icon(c, icon, color, 20), LinearLayout.LayoutParams(dp(20), dp(20)))
        addView(K.text(c, label, 13f, 1, c.getColor(R.color.co_ink)), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        contentDescription = label; isClickable = true; isFocusable = true; setOnClickListener { click() }
        CoordinatorUi.interactive(this, 14)
        tools.add(this)
    }

    /** Inserts a structure for the chosen type (labels only, never sample content). */
    private fun insertTemplate() {
        val skeleton = kind.template
        val text = input.text
        if (text.isNullOrBlank()) {
            input.setText(skeleton); input.setSelection(skeleton.indexOf('\n').coerceAtLeast(0).coerceAtMost(input.length()))
        } else if (text.length + skeleton.length + 2 <= MAX_TEXT) {
            text.insert(input.selectionEnd.coerceIn(0, text.length), "\n\n$skeleton")
        }
        input.requestFocus()
    }

    /** How the post will look on the Campus feed, before publishing. */
    private fun preview() {
        val c = ctx
        val dialog = BottomSheetDialog(c)
        val sheet = K.column(c).apply {
            setPadding(dp(20), dp(10), dp(20), dp(24))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.WHITE, 0xFFF7F2FC.toInt())).apply {
                val r = dp(28).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        sheet.addView(View(c).apply { background = GradientDrawable().apply { setColor(0xFFCFC2DF.toInt()); cornerRadius = dp(2).toFloat() } },
            LinearLayout.LayoutParams(dp(40), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(16) })
        K.add(sheet, K.text(c, "Preview", 17f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, 4)
        K.add(sheet, K.secondary(c, "How your post will look on the Campus feed.", 12f), 14)
        val post = K.card(sheet)
        val head = K.hRow(c)
        head.addView(StudentShowcaseUi.avatar(c, org, avatarUrl.orEmpty(), 40))
        val who = K.column(c)
        who.addView(nameWithCheck(c, org, 14f))
        who.addView(K.secondary(c, "${kind.label} · Campus feed · Just now", 11.5f))
        head.addView(who, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
        K.add(post, head, 12)
        val body = input.text.toString().trim()
        K.add(post, K.text(c, body.ifBlank { "Your text appears here." }, 14f, 0,
            c.getColor(if (body.isBlank()) R.color.co_ink_secondary else R.color.co_ink)).apply { setLineSpacing(dp(3).toFloat(), 1f) }, 8)
        val selectedUris = selectedPhotosProvider?.invoke().orEmpty()
        if (selectedUris.isNotEmpty()) {
            val coverWrap = FrameLayout(c)
            val coverImg = ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = K.surface(c, CoordinatorSurface.RECESSED, 16f)
                clipToOutline = true
                contentDescription = "Post cover photo preview"
            }
            coverWrap.addView(coverImg, FrameLayout.LayoutParams(-1, dp(180)))
            Glide.with(c).load(selectedUris.first()).centerCrop().into(coverImg)
            coverWrap.addView(K.text(c, "Cover", 11f, 1, Color.WHITE).apply {
                background = GradientDrawable().apply { setColor(0xB33B176A.toInt()); cornerRadius = dp(999).toFloat() }
                setPadding(dp(10), dp(4), dp(10), dp(4))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { topMargin = dp(8); marginStart = dp(8) })
            if (selectedUris.size > 1) {
                coverWrap.addView(K.text(c, "+${selectedUris.size - 1} more", 11.5f, 1, Color.WHITE).apply {
                    background = GradientDrawable().apply { setColor(0xCC1E1035.toInt()); cornerRadius = dp(999).toFloat() }
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { bottomMargin = dp(8); marginEnd = dp(8) })
            }
            K.add(post, coverWrap, 8)
            K.add(post, K.fact(c, R.drawable.ic_post_photo, photoCount.text), 0)
        } else if (previews.childCount > 0) {
            K.add(post, K.fact(c, R.drawable.ic_post_photo, photoCount.text), 0)
        }
        K.add(sheet, K.button(c, "Keep editing", K.Style.SECONDARY) { dialog.dismiss() }, 0)
        dialog.setContentView(sheet)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
            dialog.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED; dialog.behavior.skipCollapsed = true
        }
        dialog.show()
    }

    /** Publish is a solid violet pill when the post can go out, and a quiet recessed pill otherwise. */
    private fun paintPublish(ready: Boolean) {
        val c = ctx
        val color = if (ready) Color.WHITE else 0xFF8A7F99.toInt()
        publish.background = K.surface(c, if (ready) CoordinatorSurface.PRIMARY else CoordinatorSurface.RECESSED, 24f)
        publish.setTextColor(color)
        val send = c.getDrawable(R.drawable.ic_send)?.mutate()?.apply { setTint(color); setBounds(0, 0, dp(16), dp(16)) }
        publish.setCompoundDrawablesRelative(null, null, send, null); publish.compoundDrawablePadding = dp(8)
    }

    /** Counted chips: All, Announcements, Events, Updates. */
    fun drawFilters(total: Int, counts: Map<String, Int>) {
        filterHost.removeAllViews()
        val keys = listOf("all", "announcement", "event", "update")
        val labels = listOf("All", "Announcements", "Events", "Updates")
        K.chips(filterHost, labels.mapIndexed { i, l -> l to (if (i == 0) total else counts[keys[i]] ?: 0) }, keys.indexOf(filter).coerceAtLeast(0)) { i ->
            if (filter != keys[i]) { filter = keys[i]; onFilter?.invoke() }
        }
    }

    fun showEmpty(show: Boolean, filtered: Boolean) {
        empty.removeAllViews()
        empty.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        if (filtered) K.state(empty, R.drawable.co_ic_search, "No posts in this view", "Try another filter.", "Show all" to { filter = "all"; onFilter?.invoke() })
        else K.state(empty, R.drawable.co_ic_megaphone, "No posts yet", "Share your first update with the campus.", "Create post" to { newPost.performClick() })
    }

    private fun ring(c: Context, inner: View, size: Int): View = FrameLayout(c).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF7C3AED.toInt(), 0xFF4F46E5.toInt())).apply { shape = GradientDrawable.OVAL }
        val white = FrameLayout(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) } }
        white.addView(inner, FrameLayout.LayoutParams(dp(size - 6), dp(size - 6), Gravity.CENTER))
        addView(white, FrameLayout.LayoutParams(dp(size - 3), dp(size - 3), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    /** The check is a trailing drawable, so it stays next to the name and long names ellipsize before it. */
    private fun nameWithCheck(c: Context, name: String, sp: Float) = K.text(c, name, sp, 1, c.getColor(R.color.co_deep)).apply {
        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        setCompoundDrawablesRelative(null, null, PostCardStyle.verified(c, 16), null); compoundDrawablePadding = dp(6)
    }

    fun restoreCategory(value: String?) {
        val chosen = Kind.entries.firstOrNull { it.key == value } ?: return
        category = chosen.key; tip.text = chosen.tip; input.hint = chosen.hint; drawKinds()
    }

    fun setPostCount(count: Int) {
        totalPosts = count.coerceAtLeast(0)
        paintMode()
    }

    private fun paintMode() {
        val c = ctx
        modeCreate.text = "Create post"
        modePublished.text = if (totalPosts > 0) "Published ($totalPosts)" else "Published"
        listOf(modeCreate to composerOpen, modePublished to !composerOpen).forEach { (tab, active) ->
            tab.background = if (active) K.surface(c, CoordinatorSurface.RAISED, 14f) else null
            tab.setTextColor(c.getColor(if (active) R.color.co_deep else R.color.co_ink_secondary))
            tab.typeface = ResourcesCompat.getFont(c, if (active) R.font.poppins_semibold else R.font.poppins_regular)
        }
    }

    fun showComposer(show: Boolean) {
        composerOpen = show
        paintMode()
        title.text = if (show) "Create post" else "Organization posts"
        title.setTag(R.id.navLabelFitted, null); title.requestLayout()
        editor.visibility = if (show) View.VISIBLE else View.GONE
        footer.visibility = editor.visibility
        publishSlot.visibility = editor.visibility
        feedPage.visibility = if (show) View.GONE else View.VISIBLE
        newPost.visibility = feedPage.visibility
    }

    fun setOrganizationAvatar(url: String) {
        val current = url.trim()
        if (avatarUrl == current) return
        avatarUrl = current
        Glide.with(avatarPhoto).load(current.takeIf { it.isNotEmpty() })
            .override(dp(50)).circleCrop().into(avatarPhoto)
        Glide.with(summaryPhoto).load(current.takeIf { it.isNotEmpty() })
            .override(dp(40)).circleCrop().into(summaryPhoto)
    }

    fun updatePublishingState(photoCount: Int, busy: Boolean) {
        input.isEnabled = !busy
        val canAdd = !busy && photoCount < 100
        addPhotos.isEnabled = canAdd; addPhotos.alpha = if (canAdd) 1f else .55f
        removePhotos.isEnabled = !busy
        quickTemplate.isEnabled = !busy; quickTemplate.alpha = if (busy) .55f else 1f
        tools.forEach { it.isEnabled = !busy; it.alpha = if (busy) .55f else 1f }
        val ready = !busy && (input.text.isNotBlank() || photoCount > 0)
        publish.isEnabled = ready
        publish.text = if (busy) "Publishing…" else "Publish"
        paintPublish(ready)
    }

    private companion object { const val MAX_TEXT = 2000 }
}
