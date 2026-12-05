package com.example.kayara

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import com.bumptech.glide.Glide
import com.example.kayara.data.FieldValue
import com.example.kayara.data.SetOptions
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.uploadRegistrationAvatar
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.ChipGroup
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import com.example.kayara.CoordinatorKit as K
import com.example.kayara.EditorUi as UI

/** The editor's three views, as in the user's Gemini mockup (2026-11-17). */
private enum class EditOrgTab(val label: String) { BASIC("Basic info"), RECRUITMENT("Recruitment"), ALL("All sections") }

/**
 * Edit Organization Profile (redesign 2026-11-17 from the user's Gemini mockup, then a ui-ux-pro-max review so text
 * fields, buttons and navigation no longer look alike; see [EditorUi]). A fixed header with Preview and underline tabs
 * (Basic info / Recruitment / All sections); the cover card (cover photo and logo, both changeable); cards for basic
 * information, advisers, recruitment, files for applicants and what students must submit (with quick-add
 * suggestions); and a fixed Save changes bar. Fields validate when you leave them and again on Save, with the
 * message under the field. Opened from Organization profile → Edit by the President or the Coordinator.
 *
 * organizations/{organizationId}
 *   orgName, organizationName, profileCategory, description, founded, adviserName, adviserName1, adviserName2
 *   avatarUrl (logo), coverUrl — written only when changed here, the same fields Organization profile writes
 *   recruitmentOpen, recruitmentLimit (0 = no limit), recruitmentInfo (instructions for applicants)
 *   recruitmentFiles         [ { name, url } ]
 *   recruitmentRequirements  [ { id, title, required } ]
 */
class EditOrgProfileActivity : AppCompatActivity() {

    companion object {
        private const val MAX_FILES = 5
        private const val MAX_REQUIREMENTS = 8
        private const val DESCRIPTION_MAX = 1000
        private const val STATE_TAB = "editOrg.tab"
        private const val STATE_COVER = "editOrg.cover"
        private const val STATE_LOGO = "editOrg.logo"
        private const val STATE_ADVISER2 = "editOrg.adviser2"
        private const val STATE_RECRUITMENT = "editOrg.recruitment"
        private const val STATE_FILES = "editOrg.files"
        private const val STATE_REQUIREMENTS = "editOrg.requirements"
        private const val HINT = 0xFF76688A.toInt() // placeholder text, 4.6:1 on white
        /** Quick picks for Category; any other category can still be typed. */
        private val CATEGORIES = listOf("Student Organization", "Academic Organization", "Service Organization",
            "Arts & Culture", "Sports", "Faith-based Organization", "Special Interest")
        /** One-tap requirements from the mockup; each is added as required. */
        private val PRESETS = listOf("Certificate of Registration (COR)", "2×2 ID Photo", "Student ID")
    }

    private val db = SupabaseDatabase.getInstance()

    private lateinit var etOrgName: EditText
    private lateinit var etOrgCategory: EditText
    private lateinit var etOrgDescription: EditText
    private lateinit var etOrgFounded: EditText
    private lateinit var etOrgAdviser1: EditText
    private lateinit var etOrgAdviser2: EditText
    private lateinit var etRecruitmentInfo: EditText
    private lateinit var etRecruitmentLimit: EditText
    private lateinit var switchRecruitmentOpen: SwitchCompat
    private lateinit var statusBox: LinearLayout
    private lateinit var statusDot: View
    private lateinit var statusTitle: TextView
    private lateinit var tvRecruitmentStatus: TextView
    private lateinit var tvRecruitmentCount: TextView
    private lateinit var filesList: LinearLayout
    private lateinit var tvUploadStatus: TextView
    private lateinit var btnAddRecruitFile: AppCompatButton
    private lateinit var requirementsList: LinearLayout
    private lateinit var presetsLabel: TextView
    private lateinit var presets: ChipGroup
    private lateinit var btnAddRequirement: AppCompatButton
    private lateinit var btnSaveProfile: AppCompatButton

    private lateinit var scroll: NestedScrollView
    private lateinit var tabsHost: LinearLayout
    private var tab = EditOrgTab.BASIC
    private val basicSections = mutableListOf<View>()
    private val recruitmentSections = mutableListOf<View>()

    private lateinit var coverImage: ImageView
    private lateinit var logoImage: ImageView
    private lateinit var logoInitials: TextView
    private lateinit var coverName: TextView
    private lateinit var coverCategory: TextView
    private lateinit var imageStatus: TextView
    private lateinit var descriptionCount: TextView
    private lateinit var advisersSubtitle: TextView
    private lateinit var addAdviser2: TextView
    private lateinit var adviser2Box: LinearLayout

    /** Each field's block (label row excluded) and its error line, by field id. */
    private val fieldBlocks = mutableMapOf<Int, LinearLayout>()
    private val fieldErrors = mutableMapOf<Int, TextView>()
    private val fieldHelpers = mutableMapOf<Int, TextView>()

    private var organizationId = ""
    private var coverUrl = ""
    private var logoUrl = ""
    private var coverChanged = false
    private var logoChanged = false

    // Values the profile passed in; a saved value replaces a field only while it still shows these.
    private var initialName = ""
    private var initialCategory = ""
    private var initialDescription = ""
    private var initialFounded = ""
    private var initialAdviser1 = ""
    private var initialAdviser2 = ""

    private val recruitmentFiles = mutableListOf<RecruitmentFile>()
    private val requirements = mutableListOf<RecruitmentRequirement>()

    private lateinit var unsaved: UnsavedChangesGuard
    /** Reopened from saved state: those values are unsaved edits, so loading must not mark them clean. */
    private var restored = false
    /** Files, requirements and the recruitment switch came back from saved state; the record must not replace them. */
    private var recruitmentRestored = false
    private var isLoaded = false
    private var recruitmentLoaded = false
    private var recruitmentTouched = false
    private var isUploading = false
    private var isSaving = false
    private var authorized = false

    private val pickFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) uploadAttachment(uri) }
    private val pickCover = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { uploadImage(it, cover = true) } }
    private val pickLogo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { uploadImage(it, cover = false) } }

    override fun onCreate(saved: Bundle?) {
        // Unsaved edits, the chosen view, new photos, files and requirements survive rotation and the app closing
        // (see SessionRestore); the saved record then only fills what wasn't edited.
        val savedInstanceState = SessionRestore.state(this, saved)
        super.onCreate(savedInstanceState)
        restored = savedInstanceState != null
        organizationId = intent.getStringExtra("organizationId")?.trim() ?: ""
        if (organizationId.isBlank()) { finish(); return }
        tab = EditOrgTab.entries.firstOrNull { it.name == savedInstanceState?.getString(STATE_TAB) } ?: EditOrgTab.BASIC
        savedInstanceState?.let { state ->
            state.getString(STATE_COVER)?.let { coverUrl = it; coverChanged = true }
            state.getString(STATE_LOGO)?.let { logoUrl = it; logoChanged = true }
            if (state.getBoolean(STATE_RECRUITMENT)) {
                recruitmentTouched = true; recruitmentRestored = true
                recruitmentFiles.addAll(parseRecruitmentFiles(jsonList(state.getString(STATE_FILES))))
                requirements.addAll(parseRecruitmentRequirements(jsonList(state.getString(STATE_REQUIREMENTS))))
            }
        }
        setContentView(build())
        unsaved = UnsavedChangesGuard(this, ::editorState)
        UniviaInsets.apply(this)
        AccountAccessGuard.attach(this) { access ->
            authorized = access.coordinator || access.organizations.any { it.id == organizationId }
            updateSaveState()
            authorized
        }

        // Prefill from the profile, then refresh from the saved record.
        initialName = intent.getStringExtra("orgName") ?: ""
        initialCategory = intent.getStringExtra("category") ?: ""
        initialDescription = intent.getStringExtra("description") ?: ""
        initialFounded = year(intent.getStringExtra("founded") ?: "")
        initialAdviser1 = intent.getStringExtra("adviserName1") ?: intent.getStringExtra("adviserName") ?: ""
        initialAdviser2 = intent.getStringExtra("adviserName2") ?: ""
        if (savedInstanceState == null) {
            etOrgName.setText(initialName)
            etOrgCategory.setText(initialCategory)
            etOrgDescription.setText(initialDescription)
            etOrgFounded.setText(initialFounded)
            etOrgAdviser1.setText(initialAdviser1)
            etOrgAdviser2.setText(initialAdviser2)
        }
        showAdviser2(initialAdviser2.isNotBlank() || savedInstanceState?.getBoolean(STATE_ADVISER2) == true)
        renderFiles()
        renderRequirements()
        renderCover()
        unsaved.markClean()

        switchRecruitmentOpen.setOnCheckedChangeListener { _, isChecked -> updateRecruitmentStatusText(isChecked); recruitmentTouched = true }
        etRecruitmentLimit.doAfterTextChanged { recruitmentTouched = true }

        updateRecruitmentStatusText(switchRecruitmentOpen.isChecked)
        updateSaveState()
        loadFromFirestore()
        loadMemberCount()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, tab.name)
        if (coverChanged) outState.putString(STATE_COVER, coverUrl)
        if (logoChanged) outState.putString(STATE_LOGO, logoUrl)
        outState.putBoolean(STATE_ADVISER2, ::adviser2Box.isInitialized && adviser2Box.visibility == View.VISIBLE)
        outState.putBoolean(STATE_RECRUITMENT, recruitmentTouched)
        if (recruitmentTouched) {
            outState.putString(STATE_FILES, JSONArray(recruitmentFiles.map { JSONObject().put("name", it.name).put("url", it.url) }).toString())
            outState.putString(STATE_REQUIREMENTS, JSONArray(requirements.map {
                JSONObject().put("id", it.id).put("title", it.title).put("required", it.required)
            }).toString())
        }
    }

    /** A saved JSON array of objects, as the list of maps the recruitment parsers read. */
    private fun jsonList(value: String?): List<Map<String, Any?>> = runCatching {
        val array = JSONArray(value ?: return emptyList())
        (0 until array.length()).map { i -> array.getJSONObject(i).let { item -> item.keys().asSequence().associateWith { item.get(it) } } }
    }.getOrDefault(emptyList())

    /** "Founded" holds a year; older versions saved placeholder words such as "Not specified". */
    private fun year(value: String) = value.trim().takeIf { Regex("\\d{4}").matches(it) }.orEmpty()

    // =========================================================
    // LAYOUT
    // =========================================================

    private fun build(): View {
        val c = this
        // One soft monochrome surface (neumorphism needs the cards and the page to share a colour).
        val root = K.column(c).apply { background = UniviaGlass.AuraDrawable(resources) }
        // The header and the tabs stay put; the sections scroll beneath them.
        val top = K.column(c).apply { setPadding(K.dp(c, 11), K.dp(c, 6), K.dp(c, 16), 0) }
        K.add(top, header(), 6)
        tabsHost = K.column(c)
        K.add(top, tabsHost, 0)
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        scroll = NestedScrollView(c).apply { id = R.id.orgEditorPage; isFillViewport = true; clipToPadding = false }
        // Cards keep 5dp inside their bounds for the soft shadows, so the page gutter is 11dp (16dp visually).
        val body = K.column(c).apply { setPadding(K.dp(c, 11), K.dp(c, 14), K.dp(c, 11), K.dp(c, 24)) }
        scroll.addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        basicSections += coverCard(body)
        basicSections += basicCard(body)
        basicSections += advisersCard(body)
        recruitmentSections += recruitmentCard(body)
        recruitmentSections += filesCard(body)
        recruitmentSections += requirementsCard(body)

        // The only solid button on the screen: the main action stands out from every raised secondary one.
        btnSaveProfile = UI.primaryButton(c, "Save changes", R.drawable.co_ic_check) { saveProfile() }.apply { id = R.id.btnSaveProfile }
        val bar = K.column(c).apply { setBackgroundColor(0xEBF7F4FD.toInt()); setPadding(K.dp(c, 11), K.dp(c, 4), K.dp(c, 11), K.dp(c, 8)) }
        bar.addView(UI.divider(c), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, K.dp(c, 1))).apply {
            marginStart = K.dp(c, 5); marginEnd = K.dp(c, 5); bottomMargin = K.dp(c, 6)
        })
        bar.addView(btnSaveProfile, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        showTab(tab, scrollToTop = false)
        return root
    }

    private fun header(): View {
        val c = this
        val row = K.hRow(c)
        row.addView(UI.iconButton(c, R.drawable.co_ic_back, "Back") { unsaved.requestExit() })
        val titles = K.column(c)
        // Short enough to stay whole beside Preview; the organization's name is on the cover card just below.
        titles.addView(K.text(c, "Edit profile", 18f, 1, getColor(R.color.co_deep)).apply {
            maxLines = 1; ViewCompat.setAccessibilityHeading(this, true); contentDescription = "Edit organization profile"
        })
        titles.addView(K.text(c, "What students will see", 12f, 0, UI.MUTED).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 2) })
        row.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = K.dp(c, 10) })
        row.addView(UI.button(c, "Preview", R.drawable.ic_eye, compact = true) { preview() }.apply { contentDescription = "Preview what students see" },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = K.dp(c, 8) })
        return row
    }

    private fun renderTabs() {
        tabsHost.removeAllViews()
        UI.tabs(tabsHost, EditOrgTab.entries.map { it.label }, tab.ordinal) { showTab(EditOrgTab.entries[it]) }
    }

    private fun showTab(next: EditOrgTab, scrollToTop: Boolean = true) {
        tab = next
        renderTabs()
        basicSections.forEach { it.visibility = if (next == EditOrgTab.RECRUITMENT) View.GONE else View.VISIBLE }
        recruitmentSections.forEach { it.visibility = if (next == EditOrgTab.BASIC) View.GONE else View.VISIBLE }
        if (scrollToTop) scroll.scrollTo(0, 0)
    }

    /** The cover photo with the campus chip and Change cover, then the logo (with its camera badge), name and category. */
    private fun coverCard(body: LinearLayout): View {
        val c = this
        val card = clippedCard(body, 16)

        val banner = FrameLayout(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF3B176A.toInt(), 0xFF6D28D9.toInt(), 0xFF4F46E5.toInt()))
        }
        coverImage = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        banner.addView(coverImage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // A button on top of a photo: solid white so it reads as tappable over any image.
        banner.addView(K.text(c, "Change cover", 13f, 1, UI.PRIMARY_DARK).apply {
            val glyph = getDrawable(R.drawable.ic_photo)?.mutate()?.apply { setTint(UI.PRIMARY_DARK); setBounds(0, 0, K.dp(c, 16), K.dp(c, 16)) }
            setCompoundDrawablesRelative(glyph, null, null, null); compoundDrawablePadding = K.dp(c, 6)
            gravity = Gravity.CENTER; minHeight = K.dp(c, 44); setPadding(K.dp(c, 14), 0, K.dp(c, 14), 0)
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = K.dp(c, 12).toFloat() }
            elevation = K.dp(c, 2).toFloat()
            contentDescription = "Change cover photo"; isClickable = true; isFocusable = true
            setOnClickListener { chooseImage(cover = true) }
            CoordinatorUi.interactive(this, 12)
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            setMargins(0, K.dp(c, 8), K.dp(c, 8), 0)
        })
        card.addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, K.dp(c, 112)))

        // The logo overlaps the banner; the name and category sit beside it, below the banner.
        val identity = K.hRow(c).apply { gravity = Gravity.TOP; clipChildren = false; setPadding(K.dp(c, 16), 0, K.dp(c, 16), K.dp(c, 14)) }
        identity.addView(logo(), LinearLayout.LayoutParams(K.dp(c, 80), K.dp(c, 80)))
        val names = K.column(c)
        coverName = K.text(c, "", 16f, 2, getColor(R.color.co_deep)).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        coverCategory = K.text(c, "", 12f, 1, UI.PRIMARY_DARK).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        names.addView(coverName)
        names.addView(coverCategory, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 2) })
        identity.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = K.dp(c, 12); topMargin = K.dp(c, 40) })
        card.addView(identity, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = -K.dp(c, 32) })
        imageStatus = K.text(c, "", 12f, 0, UI.MUTED).apply {
            visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE; setPadding(K.dp(c, 16), 0, K.dp(c, 16), K.dp(c, 14))
        }
        card.addView(imageStatus)
        return card.parent as View
    }

    /**
     * A raised card whose content is clipped to its rounded corners (for a full-bleed cover photo): the soft shadow
     * belongs to the outer frame, so clipping the content never cuts it off. Returns the inner column.
     */
    private fun clippedCard(parent: LinearLayout, gap: Int): LinearLayout {
        val c = this
        val outer = FrameLayout(c).apply {
            background = UI.neu(c, UI.Neu.Kind.RAISED, 20f)
            val room = K.dp(c, 5); setPadding(room, room, room, room)
        }
        val radius = K.dp(c, 20).toFloat()
        val inner = K.column(c).apply {
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
            clipToOutline = true
        }
        outer.addView(inner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        K.add(parent, outer, gap)
        return inner
    }

    /** Ring, white gap, then the logo or the initials; the camera badge changes it. */
    private fun logo(): View {
        val c = this
        val frame = FrameLayout(c).apply { clipChildren = false }
        frame.addView(View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF8B5CF6.toInt(), 0xFF6D28D9.toInt(), 0xFF4F46E5.toInt())).apply { shape = GradientDrawable.OVAL }
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val gap = K.dp(c, 3)
        frame.addView(View(c).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) } },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(gap, gap, gap, gap) })
        val inner = K.dp(c, 6)
        logoInitials = K.text(c, "", 22f, 2, getColor(R.color.co_deep)).apply {
            gravity = Gravity.CENTER; background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFEFE7FD.toInt()) }
        }
        frame.addView(logoInitials, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(inner, inner, inner, inner) })
        logoImage = ImageView(c).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; visibility = View.GONE }
        frame.addView(logoImage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(inner, inner, inner, inner) })
        frame.addView(FrameLayout(c).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(UI.PRIMARY); setStroke(K.dp(c, 2), Color.WHITE) }
            addView(K.icon(c, R.drawable.student_camera, Color.WHITE, 14), FrameLayout.LayoutParams(K.dp(c, 14), K.dp(c, 14), Gravity.CENTER))
        }, FrameLayout.LayoutParams(K.dp(c, 28), K.dp(c, 28), Gravity.BOTTOM or Gravity.END))
        frame.contentDescription = "Change logo"; frame.isClickable = true; frame.isFocusable = true
        frame.setOnClickListener { chooseImage(cover = false) }
        CoordinatorUi.interactive(frame, 40)
        return frame
    }

    private fun basicCard(body: LinearLayout): View {
        val card = UI.card(body, 16)
        cardHeader(card, "Basic information", "What students see on your directory card.")
        label(card, "Organization name", R.id.etEditOrgName)
        etOrgName = input(card, R.id.etEditOrgName, "e.g. Computer Science Guild", 150).words()
        label(card, "Category", R.id.etEditOrgCategory)
        etOrgCategory = input(card, R.id.etEditOrgCategory, "Type or choose a category", 60, trailing = R.drawable.co_ic_chevron_down,
            trailingLabel = "Choose a category") { chooseCategory() }.words()
        label(card, "Year founded", R.id.etEditOrgFounded, optional = true)
        etOrgFounded = input(card, R.id.etEditOrgFounded, "e.g. 2018", 4, helper = "Four digits. Leave empty if you're not sure.")
            .apply { inputType = InputType.TYPE_CLASS_NUMBER }
        descriptionCount = K.text(this, "0/$DESCRIPTION_MAX", 12f, 0, UI.MUTED)
        label(card, "Description", R.id.etEditOrgDescription, descriptionCount)
        etOrgDescription = input(card, R.id.etEditOrgDescription, "What your organization does and who it's for", DESCRIPTION_MAX, multiline = true)
        lastGap(card)
        etOrgName.doAfterTextChanged { renderCover(); advisersSubtitle.text = advisersText() }
        etOrgCategory.doAfterTextChanged { renderCover() }
        etOrgDescription.doAfterTextChanged { descriptionCount.text = "${it?.length ?: 0}/$DESCRIPTION_MAX" }
        // Check when leaving a field, not only on Save.
        etOrgName.setOnFocusChangeListener { _, focused -> if (!focused) nameError()?.let { showError(etOrgName, it) } }
        etOrgFounded.setOnFocusChangeListener { _, focused -> if (!focused) foundedError()?.let { showError(etOrgFounded, it) } }
        return card
    }

    private fun nameError(): String? {
        val name = etOrgName.text.toString().trim()
        return if (name.isEmpty() || name.length > 150) "Enter the organization name (up to 150 characters)." else null
    }

    private fun foundedError(): String? {
        val founded = etOrgFounded.text.toString().trim()
        return if (founded.isNotEmpty() && year(founded).isEmpty()) "Enter a four-digit year, like 2018, or leave it empty." else null
    }

    private fun advisersCard(body: LinearLayout): View {
        val c = this
        val card = UI.card(body, 16)
        advisersSubtitle = cardHeader(card, "Organization advisers", advisersText())
        label(card, "Adviser 1 (primary)", R.id.etEditOrgAdviser1)
        etOrgAdviser1 = input(card, R.id.etEditOrgAdviser1, "Full name of the faculty adviser", 100)
            .words(InputType.TYPE_TEXT_VARIATION_PERSON_NAME)
        addAdviser2 = UI.textButton(c, "Add a second adviser", R.drawable.co_ic_plus) { showAdviser2(true, focus = true) }
        K.add(card, addAdviser2, 0, ViewGroup.LayoutParams.WRAP_CONTENT)
        adviser2Box = K.column(c)
        val remove = UI.textButton(c, "Remove", R.drawable.co_ic_trash, UI.MUTED) { etOrgAdviser2.setText(""); showAdviser2(false) }
            .apply { contentDescription = "Remove second adviser" }
        label(adviser2Box, "Adviser 2", R.id.etEditOrgAdviser2, remove, optional = true)
        etOrgAdviser2 = input(adviser2Box, R.id.etEditOrgAdviser2, "Full name of the second adviser", 100)
            .words(InputType.TYPE_TEXT_VARIATION_PERSON_NAME)
        lastGap(adviser2Box)
        K.add(card, adviser2Box, 0)
        return card
    }

    private fun advisersText(): String {
        val name = if (::etOrgName.isInitialized) etOrgName.text.toString().trim() else initialName
        return "Faculty advisers currently assigned to ${name.ifBlank { "your organization" }}."
    }

    private fun showAdviser2(show: Boolean, focus: Boolean = false) {
        adviser2Box.visibility = if (show) View.VISIBLE else View.GONE
        addAdviser2.visibility = if (show) View.GONE else View.VISIBLE
        fieldBlocks[R.id.etEditOrgAdviser1]?.let { block ->
            (block.layoutParams as LinearLayout.LayoutParams).bottomMargin = K.dp(this, if (show) 16 else 4)
            block.requestLayout()
        }
        if (focus) etOrgAdviser2.requestFocus()
    }

    private fun recruitmentCard(body: LinearLayout): View {
        val c = this
        val card = UI.card(body, 16)
        cardHeader(card, "Recruitment", "Shown to students when they apply to join.")
        // A plain status row with the switch: the dot and the words carry the state, no extra panel.
        statusBox = K.hRow(c).apply {
            minimumHeight = K.dp(c, 56)
            isClickable = true; setOnClickListener { switchRecruitmentOpen.toggle() }
        }
        statusDot = View(c)
        statusBox.addView(statusDot, LinearLayout.LayoutParams(K.dp(c, 10), K.dp(c, 10)).apply { marginEnd = K.dp(c, 10) })
        val texts = K.column(c)
        statusTitle = K.text(c, "Recruitment is OPEN", 15f, 1, getColor(R.color.co_deep))
        tvRecruitmentStatus = K.text(c, "Students can send join requests.", 13f, 0, UI.MUTED)
        texts.addView(statusTitle)
        texts.addView(tvRecruitmentStatus, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 2) })
        statusBox.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        switchRecruitmentOpen = SwitchCompat(c).apply {
            id = R.id.switchRecruitmentOpen; isChecked = true; contentDescription = "Accepting new members"
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Color.WHITE, Color.WHITE))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(UI.PRIMARY, 0xFFB7AEC4.toInt()))
            minHeight = K.dp(c, 48)
        }
        statusBox.addView(switchRecruitmentOpen)
        K.add(card, statusBox, 12)
        K.add(card, UI.divider(c), 16, ViewGroup.LayoutParams.MATCH_PARENT)
        (card.getChildAt(card.childCount - 1).layoutParams as LinearLayout.LayoutParams).height = maxOf(1, K.dp(c, 1))
        label(card, "Member limit", R.id.etRecruitmentLimit, optional = true)
        etRecruitmentLimit = input(card, R.id.etRecruitmentLimit, "e.g. 50", 5, helper = "Leave empty for no limit.")
            .apply { inputType = InputType.TYPE_CLASS_NUMBER }
        // The current count sits in the helper line, so the label stays on one line.
        tvRecruitmentCount = fieldHelpers.getValue(R.id.etRecruitmentLimit)
        label(card, "Instructions for applicants", R.id.etEditRecruitmentInfo)
        etRecruitmentInfo = input(card, R.id.etEditRecruitmentInfo, "e.g. Fill out the application form, then upload your COR and a 2x2 photo.", 1000, multiline = true)
        lastGap(card)
        return card
    }

    private fun filesCard(body: LinearLayout): View {
        val card = UI.card(body, 16)
        cardHeader(card, "Files for applicants", "Reference documents or a Google Form for students who apply.")
        filesList = K.column(this)
        K.add(card, filesList, 0)
        tvUploadStatus = K.text(this, "", 12f, 0, UI.MUTED).apply { visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        K.add(card, tvUploadStatus, 10)
        btnAddRecruitFile = UI.button(this, "Add file or Google Form", R.drawable.co_ic_paperclip) { addFile() }
        K.add(card, btnAddRecruitFile, 0)
        return card
    }

    private fun requirementsCard(body: LinearLayout): View {
        val c = this
        val card = UI.card(body, 16)
        cardHeader(card, "What students must submit", "Each item becomes an upload slot when a student applies.")
        requirementsList = K.column(c)
        K.add(card, requirementsList, 0)
        presetsLabel = K.text(c, "Quick add", 13f, 1, UI.INK)
        K.add(card, presetsLabel, 8)
        presets = ChipGroup(c).apply { chipSpacingHorizontal = K.dp(c, 8); chipSpacingVertical = K.dp(c, 8) }
        K.add(card, presets, 16)
        btnAddRequirement = UI.button(c, "Add a custom requirement", R.drawable.co_ic_plus) { showAddRequirementDialog() }
        K.add(card, btnAddRequirement, 0)
        return card
    }

    // ---------- Small building blocks ----------

    private fun cardHeader(card: LinearLayout, title: String, subtitle: String, trailing: View? = null): TextView {
        val c = this
        val row = K.hRow(c).apply { gravity = Gravity.TOP }
        val texts = K.column(c)
        texts.addView(K.text(c, title, 16f, 1, getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) })
        val sub = K.text(c, subtitle, 13f, 0, UI.MUTED)
        texts.addView(sub, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 3) })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        trailing?.let { row.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = K.dp(c, 8) }) }
        K.add(card, row, 18)
        return sub
    }

    /** A readable sentence-case label tied to its field, with an optional badge, counter or action on the right. */
    private fun label(parent: LinearLayout, text: String, forId: Int, trailing: View? = null, optional: Boolean = false) {
        val c = this
        val row = K.hRow(c).apply { minimumHeight = K.dp(c, 24) }
        row.addView(K.text(c, UI.label(text, optional), 13f, 1, UI.INK).apply {
            labelFor = forId; contentDescription = if (optional) "$text, optional" else text
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        trailing?.let { row.addView(it) }
        K.add(parent, row, 6)
    }

    /**
     * An outlined text field (white, bordered, violet when focused) with an optional leading icon or trailing button,
     * optional helper text, and an error line that appears under it.
     */
    private fun input(parent: LinearLayout, id: Int, hint: String, max: Int, multiline: Boolean = false, lead: Int? = null,
                      trailing: Int? = null, trailingLabel: String = "", helper: String = "", trailingClick: (() -> Unit)? = null): EditText {
        val c = this
        val block = K.column(c)
        val edit = EditText(c).apply {
            this.id = id; this.hint = hint; setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); typeface = ResourcesCompat.getFont(c, R.font.poppins_regular)
            setTextColor(UI.INK); setHintTextColor(HINT); minHeight = K.dp(c, 52)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
            if (multiline) { minLines = 4; gravity = Gravity.TOP or Gravity.START } else setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(max))
            background = UI.field(c)
            setPaddingRelative(K.dp(c, if (lead != null) 44 else 16), K.dp(c, 13), K.dp(c, if (trailing != null) 48 else 16), K.dp(c, 13))
        }
        if (lead == null && trailing == null) block.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        else {
            val frame = FrameLayout(c)
            frame.addView(edit, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            lead?.let {
                frame.addView(K.icon(c, it, UI.PRIMARY, 18), FrameLayout.LayoutParams(K.dp(c, 18), K.dp(c, 18), Gravity.CENTER_VERTICAL or Gravity.START).apply {
                    marginStart = K.dp(c, 16)
                })
            }
            trailing?.let {
                frame.addView(K.iconButton(c, it, trailingLabel, raised = false) { trailingClick?.invoke() },
                    FrameLayout.LayoutParams(K.dp(c, 48), K.dp(c, 48), Gravity.CENTER_VERTICAL or Gravity.END))
            }
            block.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        if (helper.isNotBlank()) block.addView(K.text(c, helper, 12f, 0, UI.MUTED).also { fieldHelpers[id] = it },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 6) })
        val error = K.text(c, "", 12f, 1, UI.ERROR).apply {
            visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
            val alert = getDrawable(R.drawable.co_ic_alert)?.mutate()?.apply { setTint(UI.ERROR); setBounds(0, 0, K.dp(c, 14), K.dp(c, 14)) }
            setCompoundDrawablesRelative(alert, null, null, null); compoundDrawablePadding = K.dp(c, 6)
        }
        block.addView(error, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 6) })
        K.add(parent, block, 16)
        fieldBlocks[id] = block; fieldErrors[id] = error
        edit.doAfterTextChanged { if (error.visibility == View.VISIBLE) clearError(edit) }
        return edit
    }

    private fun showError(field: EditText, message: String) {
        field.background = UI.field(this, error = true)
        fieldErrors[field.id]?.apply { text = message; visibility = View.VISIBLE }
    }

    private fun clearError(field: EditText) {
        field.background = UI.field(this)
        fieldErrors[field.id]?.visibility = View.GONE
    }

    /** A flat list item (minimal): icon, text, an optional control and a delete button; hairlines separate rows. */
    private fun itemRow(parent: LinearLayout, icon: Int, tone: K.Tone, title: String, meta: String?, removeLabel: String,
                        remove: () -> Unit, control: View? = null, open: (() -> Unit)? = null) {
        val c = this
        if (parent.childCount > 0) parent.addView(UI.divider(c), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, K.dp(c, 1))))
        val row = K.hRow(c).apply {
            minimumHeight = K.dp(c, 64)
            setPadding(0, K.dp(c, 8), 0, K.dp(c, 8))
            if (open != null) { isClickable = true; isFocusable = true; setOnClickListener { open() }; CoordinatorUi.interactive(this, 12) }
        }
        row.addView(K.tile(c, icon, tone, 36))
        val texts = K.column(c)
        texts.addView(K.text(c, title, 14f, 1, UI.INK).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        if (!meta.isNullOrBlank()) texts.addView(K.text(c, meta, 12f, 0, UI.MUTED),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 2) })
        control?.let { texts.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 6) }) }
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = K.dp(c, 12) })
        row.addView(K.iconButton(c, R.drawable.co_ic_trash, removeLabel, raised = false) { remove() })
        K.add(parent, row, 0)
    }

    private fun EditText.words(variation: Int = 0) = apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS or variation }

    /** The card's own padding closes it; the last block needs no gap of its own. */
    private fun lastGap(card: LinearLayout) {
        card.getChildAt(card.childCount - 1)?.let { (it.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = 0 }
    }

    private fun chooseCategory() {
        val current = etOrgCategory.text.toString().trim()
        K.menuSheet(this, "Category", CATEGORIES.map { option ->
            Triple(if (option.equals(current, ignoreCase = true)) R.drawable.co_ic_check else R.drawable.co_ic_folder, option, { etOrgCategory.setText(option) })
        })
    }

    // =========================================================
    // COVER AND LOGO
    // =========================================================

    private fun renderCover() {
        val name = etOrgName.text.toString().trim()
        coverName.text = name.ifBlank { "Organization name" }
        coverCategory.text = etOrgCategory.text.toString().trim().ifBlank { "Add a category" }
        if (coverUrl.startsWith("https://")) Glide.with(this).load(coverUrl).centerCrop().into(coverImage)
        else { Glide.with(this).clear(coverImage); coverImage.setImageDrawable(null) }
        logoInitials.text = name.split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase().ifBlank { "?" }
        if (logoUrl.startsWith("https://")) { logoImage.visibility = View.VISIBLE; Glide.with(this).load(logoUrl).circleCrop().into(logoImage) }
        else { logoImage.visibility = View.GONE; Glide.with(this).clear(logoImage) }
    }

    private fun chooseImage(cover: Boolean) {
        if (!authorized || isSaving || isUploading) return
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        if (cover) pickCover.launch(request) else pickLogo.launch(request)
    }

    /** Uploads like Organization profile does; the new picture is published with Save changes. */
    private fun uploadImage(uri: Uri, cover: Boolean) {
        if (!authorized || isSaving || isUploading) return
        setUploading(true, if (cover) "Uploading cover photo…" else "Uploading logo…", imageStatus)
        db.uploadRegistrationAvatar(applicationContext, uri)
            .addOnSuccessListener { url ->
                if (isDestroyed) return@addOnSuccessListener
                if (cover) { coverUrl = url; coverChanged = true } else { logoUrl = url; logoChanged = true }
                renderCover()
                setUploading(false, "", imageStatus)
                Toast.makeText(this, "Photo ready. Tap Save changes to publish it.", Toast.LENGTH_SHORT).show()
            }
            .addOnFailureListener {
                if (isDestroyed) return@addOnFailureListener
                setUploading(false, "", imageStatus)
                Toast.makeText(this, R.string.org_image_failed, Toast.LENGTH_LONG).show()
            }
    }

    // =========================================================
    // PREVIEW
    // =========================================================

    /** The directory card students see, built from what's on screen now (including unsaved changes). */
    private fun preview() {
        val c = this
        val dialog = BottomSheetDialog(c)
        val content = K.column(c).apply {
            setPadding(K.dp(c, 20), K.dp(c, 10), K.dp(c, 20), K.dp(c, 24))
            background = GradientDrawable().apply {
                setColor(UI.BASE); val r = K.dp(c, 28).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        content.addView(View(c).apply { background = GradientDrawable().apply { setColor(0xFFCFC2DF.toInt()); cornerRadius = K.dp(c, 2).toFloat() } },
            LinearLayout.LayoutParams(K.dp(c, 40), K.dp(c, 4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = K.dp(c, 16) })
        K.add(content, K.text(c, "Student preview", 17f, 1, getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, 4)
        K.add(content, K.text(c, "How your organization appears to students, including changes you haven't saved yet.", 13f, 0, UI.MUTED), 14)

        val card = clippedCard(content, 16).apply { setPadding(0, 0, 0, K.dp(c, 16)) }
        val banner = FrameLayout(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF3B176A.toInt(), 0xFF6D28D9.toInt(), 0xFF4F46E5.toInt()))
        }
        if (coverUrl.startsWith("https://")) banner.addView(ImageView(c).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            Glide.with(this).load(coverUrl).centerCrop().into(this)
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        card.addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, K.dp(c, 84)))
        val inner = K.column(c).apply { setPadding(K.dp(c, 16), K.dp(c, 12), K.dp(c, 16), 0) }
        card.addView(inner)
        val name = etOrgName.text.toString().trim().ifBlank { "Organization name" }
        val identity = K.hRow(c)
        val avatar: View = if (logoUrl.startsWith("https://")) ImageView(c).apply { Glide.with(this).load(logoUrl).circleCrop().into(this) }
            else K.monogram(c, logoInitials.text.toString(), UI.PRIMARY, 44)
        identity.addView(avatar, LinearLayout.LayoutParams(K.dp(c, 44), K.dp(c, 44)))
        val names = K.column(c)
        names.addView(K.text(c, name, 15f, 1, getColor(R.color.co_deep)))
        etOrgCategory.text.toString().trim().takeIf { it.isNotBlank() }?.let {
            names.addView(K.text(c, it, 12f, 1, UI.PRIMARY_DARK), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = K.dp(c, 2) })
        }
        identity.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = K.dp(c, 12) })
        K.add(inner, identity, 10)
        val open = switchRecruitmentOpen.isChecked
        val pills = K.hRow(c)
        pills.addView(K.pill(c, if (open) "Recruiting" else "Not recruiting", if (open) K.Pill.OK else K.Pill.MUTED))
        year(etOrgFounded.text.toString()).takeIf { it.isNotBlank() }?.let {
            pills.addView(K.pill(c, "Since $it", K.Pill.VIOLET, dot = false), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = K.dp(c, 6) })
        }
        K.add(inner, pills, 10)
        K.add(inner, K.text(c, etOrgDescription.text.toString().trim().ifBlank { "No description yet." }, 13f, 0, UI.INK).apply { maxLines = 4; ellipsize = TextUtils.TruncateAt.END }, 8)
        listOf(etOrgAdviser1, etOrgAdviser2).map { it.text.toString().trim() }.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let {
            K.add(inner, K.text(c, "Adviser: ${it.joinToString(" · ")}", 12f, 0, UI.MUTED), 0)
        }
        lastGap(inner)
        K.add(content, UI.button(c, "Close") { dialog.dismiss() }, 0)
        dialog.setContentView(content)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED; dialog.behavior.skipCollapsed = true
        }
        dialog.show()
    }

    // =========================================================
    // LOAD THE SAVED RECORD
    // =========================================================

    private fun loadFromFirestore() {
        db.collection("organizations").document(organizationId).get()
            .addOnSuccessListener { document ->
                if (isDestroyed) return@addOnSuccessListener
                if (document.exists()) {
                    val savedName = document.getString("orgName")?.takeIf { it.isNotBlank() }
                        ?: document.getString("organizationName")?.takeIf { it.isNotBlank() } ?: ""
                    fillIfUnchanged(etOrgName, initialName, savedName)
                    fillIfUnchanged(etOrgCategory, initialCategory, document.getString("profileCategory") ?: initialCategory)
                    fillIfUnchanged(etOrgDescription, initialDescription, document.getString("description") ?: "")
                    fillIfUnchanged(etOrgFounded, initialFounded, year(document.getString("founded") ?: ""))
                    fillIfUnchanged(etOrgAdviser1, initialAdviser1, document.getString("adviserName1")?.takeIf { it.isNotBlank() }
                        ?: document.getString("adviserName")?.takeIf { it.isNotBlank() } ?: "")
                    fillIfUnchanged(etOrgAdviser2, initialAdviser2, document.getString("adviserName2") ?: "")
                    if (etOrgAdviser2.text.isNotBlank()) showAdviser2(true)
                    if (etRecruitmentInfo.text.isNullOrBlank()) etRecruitmentInfo.setText(document.getString("recruitmentInfo") ?: "")
                    if (!coverChanged) coverUrl = document.getString("coverUrl")?.takeIf { it.isNotBlank() } ?: document.getString("coverPhotoUrl") ?: ""
                    if (!logoChanged) logoUrl = document.getString("avatarUrl") ?: ""
                    renderCover()

                    if (!recruitmentRestored) {
                        recruitmentFiles.clear(); recruitmentFiles.addAll(parseRecruitmentFiles(document.get("recruitmentFiles")))
                        requirements.clear(); requirements.addAll(parseRecruitmentRequirements(document.get("recruitmentRequirements")))
                        renderFiles(); renderRequirements()

                        // Recruitment is open unless it was closed.
                        val isOpen = document.getBoolean("recruitmentOpen") ?: true
                        switchRecruitmentOpen.isChecked = isOpen
                        updateRecruitmentStatusText(isOpen)
                        val limit = document.getLong("recruitmentLimit") ?: 0L
                        if (limit > 0L && etRecruitmentLimit.text.isNullOrBlank()) etRecruitmentLimit.setText(limit.toString())
                    }
                }
                recruitmentLoaded = true
                isLoaded = true
                updateSaveState()
                // Loaded values are the saved state; only later edits need a discard warning. Restored values
                // are unsaved edits, so they keep the warning.
                if (!restored) unsaved.markClean()
            }
            .addOnFailureListener {
                if (isDestroyed) return@addOnFailureListener
                Toast.makeText(this, "Unable to load saved recruitment details.", Toast.LENGTH_SHORT).show()
                // The profile can still be saved; recruitment details are only written if they were changed.
                isLoaded = true
                updateSaveState()
                if (!restored) unsaved.markClean()
            }
    }

    /** Uses the saved value only while the field still shows what the profile passed in. */
    private fun fillIfUnchanged(editText: EditText, initialValue: String, savedValue: String) {
        if (savedValue.isBlank()) return
        if (editText.text.toString() == initialValue) editText.setText(savedValue)
    }

    // =========================================================
    // FILES FOR APPLICANTS
    // =========================================================

    private fun addFile() {
        if (!authorized || isSaving || isUploading) return
        val dialog = AlertDialog.Builder(this).setTitle(R.string.org_applicant_add_title)
            .setItems(arrayOf(getString(R.string.org_applicant_upload_file), getString(R.string.org_applicant_google_form))) { _, choice ->
                if (choice == 0) attachFile()
                else startActivity(FormsActivity.googleMembership(this, organizationId, etOrgName.text.toString().trim()))
            }.setNegativeButton(android.R.string.cancel, null).create()
        dialog.show()
    }

    private fun attachFile() {
        if (!authorized || isSaving || isUploading) return
        if (recruitmentFiles.size >= MAX_FILES) {
            Toast.makeText(this, "You can attach up to $MAX_FILES files.", Toast.LENGTH_SHORT).show()
            return
        }
        pickFileLauncher.launch(DOCUMENT_MIME_TYPES)
    }

    private fun uploadAttachment(uri: Uri) {
        if (!authorized || isSaving || isUploading) return
        val fileName = getFileName(this, uri)
        setUploading(true, "Uploading $fileName…")
        uploadFileToCloudinary(
            uri = uri,
            folder = "kayara/recruitment/$organizationId",
            onSuccess = { url ->
                if (!isDestroyed) {
                    recruitmentFiles.add(RecruitmentFile(name = fileName, url = url))
                    recruitmentTouched = true
                    renderFiles()
                    setUploading(false, "")
                    Toast.makeText(this, "File attached. Tap Save changes to publish.", Toast.LENGTH_SHORT).show()
                }
            },
            onError = { message ->
                if (!isDestroyed) {
                    setUploading(false, "")
                    Toast.makeText(this, "Upload failed: $message", Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    private fun setUploading(uploading: Boolean, message: String, status: TextView = tvUploadStatus) {
        isUploading = uploading
        status.visibility = if (uploading) View.VISIBLE else View.GONE
        status.text = message
        btnAddRecruitFile.isEnabled = !uploading
        updateSaveState()
    }

    private fun renderFiles() {
        filesList.removeAllViews()
        if (recruitmentFiles.isEmpty()) {
            K.add(filesList, K.text(this, "No files attached yet.", 13f, 0, UI.MUTED).apply { setTypeface(typeface, Typeface.ITALIC) }, 12)
            return
        }
        recruitmentFiles.toList().forEach { file ->
            itemRow(filesList, R.drawable.co_ic_file, K.Tone.BLUE, file.name, "Tap to open", getString(R.string.ui_remove_named_file, file.name),
                remove = { recruitmentFiles.remove(file); recruitmentTouched = true; renderFiles() }, open = { openUrl(this, file.url) })
        }
        (filesList.getChildAt(filesList.childCount - 1)?.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = K.dp(this, 12)
    }

    // =========================================================
    // REQUIREMENTS (what students upload)
    // =========================================================

    private fun showAddRequirementDialog() {
        if (requirements.size >= MAX_REQUIREMENTS) {
            Toast.makeText(this, "You can add up to $MAX_REQUIREMENTS requirements.", Toast.LENGTH_SHORT).show()
            return
        }
        val container = K.column(this).apply { setPadding(K.dp(context, 24), K.dp(context, 8), K.dp(context, 24), 0) }
        val input = K.field(this, "e.g. Application form, resume, 2x2 photo", "", 1).apply {
            setSingleLine(true); filters = arrayOf(InputFilter.LengthFilter(60)); contentDescription = "Requirement name"
            background = UI.field(context); setPadding(K.dp(context, 16), K.dp(context, 13), K.dp(context, 16), K.dp(context, 13))
        }
        val checkRequired = CheckBox(this).apply { text = "Required"; isChecked = true; minHeight = K.dp(context, 48) }
        container.addView(input)
        container.addView(checkRequired)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Add requirement")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add") { _, _ ->
                val title = input.text.toString().trim()
                if (title.isEmpty()) Toast.makeText(this, "Please enter a name for the requirement.", Toast.LENGTH_SHORT).show()
                else addRequirement(title, checkRequired.isChecked)
            }
            .create()
        dialog.show()
    }

    private fun addRequirement(title: String, required: Boolean) {
        if (requirements.size >= MAX_REQUIREMENTS) {
            Toast.makeText(this, "You can add up to $MAX_REQUIREMENTS requirements.", Toast.LENGTH_SHORT).show()
            return
        }
        requirements.add(RecruitmentRequirement(id = "req_" + UUID.randomUUID().toString().take(8), title = title, required = required))
        recruitmentTouched = true
        renderRequirements()
    }

    private fun renderRequirements() {
        requirementsList.removeAllViews()
        if (requirements.isEmpty()) {
            K.add(requirementsList, K.text(this, "No requirements yet. Students can join without uploading documents.", 13f, 0, UI.MUTED), 16)
        } else {
            requirements.toList().forEach { requirement ->
                // An explicit Required / Optional switch on each row, instead of a hidden "tap the row" action.
                val toggle = UI.toggle(this, requirement.required, "Required", "Optional",
                    "${requirement.title}: ${if (requirement.required) "required" else "optional"}. Double-tap to change.") {
                    val index = requirements.indexOf(requirement)
                    if (index >= 0) {
                        requirements[index] = requirement.copy(required = !requirement.required)
                        recruitmentTouched = true
                        renderRequirements()
                    }
                }
                itemRow(requirementsList, R.drawable.co_ic_clipboard, K.Tone.VIOLET, requirement.title, null,
                    getString(R.string.ui_remove_named_requirement, requirement.title),
                    remove = { requirements.remove(requirement); recruitmentTouched = true; renderRequirements() }, control = toggle)
            }
            (requirementsList.getChildAt(requirementsList.childCount - 1)?.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = K.dp(this, 16)
        }
        renderPresets()
    }

    /** Suggestions already on the list are hidden, so each can be added once. */
    private fun renderPresets() {
        presets.removeAllViews()
        PRESETS.filter { preset -> requirements.none { it.title.equals(preset, ignoreCase = true) } }.forEach { preset ->
            presets.addView(UI.suggestion(this, preset, "Add $preset as a requirement") { addRequirement(preset, required = true) })
        }
        val shown = if (presets.childCount == 0) View.GONE else View.VISIBLE
        presets.visibility = shown
        presetsLabel.visibility = shown
    }

    // =========================================================
    // RECRUITMENT STATUS
    // =========================================================

    private fun updateRecruitmentStatusText(isOpen: Boolean) {
        statusTitle.text = if (isOpen) "Recruitment is OPEN" else "Recruitment is CLOSED"
        statusTitle.setTextColor(if (isOpen) UI.INK else UI.ERROR)
        tvRecruitmentStatus.text = if (isOpen) "Students can send join requests." else "Students see that you aren't accepting new members."
        statusDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (isOpen) UI.OK else UI.ERROR) }
    }

    /** Approved members now, shown next to the member limit. */
    private fun loadMemberCount() {
        db.collection("memberships").whereEqualTo("organizationId", organizationId).whereEqualTo("status", "approved").get()
            .addOnSuccessListener { snapshot ->
                if (!isDestroyed) tvRecruitmentCount.text = "Leave empty for no limit. Current members: ${snapshot.size()}."
            }
    }

    // =========================================================
    // SAVE
    // =========================================================

    private fun saveProfile() {
        if (!authorized || isSaving || isUploading || !isLoaded) return
        val orgName = etOrgName.text.toString().trim()
        val category = etOrgCategory.text.toString().trim()
        val description = etOrgDescription.text.toString().trim()
        val founded = etOrgFounded.text.toString().trim()
        val adviserName1 = etOrgAdviser1.text.toString().trim()
        val adviserName2 = etOrgAdviser2.text.toString().trim()
        val recruitmentInfo = etRecruitmentInfo.text.toString().trim()

        // Problems are shown under their fields; the first one is brought into view.
        val problems = listOfNotNull(nameError()?.let { etOrgName to it }, foundedError()?.let { etOrgFounded to it })
        if (problems.isNotEmpty()) {
            problems.forEach { (field, message) -> showError(field, message) }
            if (tab == EditOrgTab.RECRUITMENT) showTab(EditOrgTab.BASIC)
            val first = problems.first().first
            first.requestFocus()
            scroll.post { fieldBlocks[first.id]?.let { block -> scroll.smoothScrollTo(0, (top(block) - K.dp(this, 72)).coerceAtLeast(0)) } }
            return
        }

        isSaving = true
        updateSaveState()

        val updates = hashMapOf<String, Any>(
            "orgName" to orgName,
            "organizationName" to orgName,
            "profileCategory" to category,
            "description" to description,
            "founded" to founded,
            "adviserName" to adviserName1,
            "adviserName1" to adviserName1,
            "adviserName2" to adviserName2,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (coverChanged) updates["coverUrl"] = coverUrl
        if (logoChanged) updates["avatarUrl"] = logoUrl

        // Recruitment details are written only once loaded or changed, so a failed load can't erase them.
        if (recruitmentLoaded || recruitmentTouched || recruitmentInfo.isNotBlank()) {
            updates["recruitmentInfo"] = recruitmentInfo
            updates["recruitmentOpen"] = switchRecruitmentOpen.isChecked
            updates["recruitmentLimit"] = etRecruitmentLimit.text.toString().trim().toLongOrNull() ?: 0L
            updates["recruitmentFiles"] = recruitmentFiles.map { file -> mapOf("name" to file.name, "url" to file.url) }
            updates["recruitmentRequirements"] = requirements.map { requirement ->
                mapOf("id" to requirement.id, "title" to requirement.title, "required" to requirement.required)
            }
        }

        db.collection("organizations").document(organizationId).set(updates, SetOptions.merge())
            .addOnSuccessListener {
                Toast.makeText(this, "Organization profile saved.", Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK, Intent()
                    .putExtra("orgName", orgName).putExtra("category", category).putExtra("description", description)
                    .putExtra("founded", founded).putExtra("recruitmentInfo", recruitmentInfo)
                    .putExtra("adviserName1", adviserName1).putExtra("adviserName2", adviserName2))
                unsaved.leave()
            }
            .addOnFailureListener {
                isSaving = false
                updateSaveState()
                Toast.makeText(this, "Profile wasn't saved. Check your connection and President access, then try again.", Toast.LENGTH_LONG).show()
            }
    }

    /** A view's top inside the scrolling content. */
    private fun top(view: View): Int {
        var y = 0; var current: View? = view
        while (current != null && current.parent !== scroll) { y += current.top; current = current.parent as? View }
        return y
    }

    /** Every value this editor can save, so leaving can warn about unsaved work. */
    private fun editorState(): String = listOf(
        etOrgName, etOrgCategory, etOrgDescription, etOrgFounded,
        etOrgAdviser1, etOrgAdviser2, etRecruitmentInfo, etRecruitmentLimit
    ).joinToString("\u0000") { it.text.toString().trim() } +
        "\u0001" + switchRecruitmentOpen.isChecked +
        "\u0001" + recruitmentFiles.joinToString { it.url } +
        "\u0001" + requirements.joinToString { "${it.id}:${it.title}:${it.required}" } +
        "\u0001" + coverUrl + "\u0001" + logoUrl

    private fun updateSaveState() {
        btnSaveProfile.isEnabled = authorized && isLoaded && !isUploading && !isSaving
        btnSaveProfile.alpha = if (btnSaveProfile.isEnabled || isSaving) 1f else 0.55f
        btnSaveProfile.text = when {
            isSaving -> "Saving…"
            isUploading -> "Uploading…"
            else -> "Save changes"
        }
    }
}
