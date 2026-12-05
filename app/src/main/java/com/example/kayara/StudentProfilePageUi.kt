package com.example.kayara

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.text.Editable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.example.kayara.CoordinatorKit as K

/**
 * Account pages opened from every role's Profile. Settings is the shared AccountScreens page; workspace
 * switching is the shared Switch workspace sheet (AccountScreens.switchWorkspace), not a page here.
 */
enum class StudentProfilePage(val title: Int) {
    EDIT(R.string.student_premium_edit), QR(R.string.profile_qr), PHOTO(R.string.profile_photo), DETAILS(R.string.profile_details),
    MEMBERSHIPS(R.string.profile_memberships), SETTINGS(R.string.settings_title)
}

data class StudentProfileData(
    val name: String,
    val studentId: String,
    val course: String,
    val year: String,
    val email: String,
    val contact: String,
    val interests: String,
    val photoUrl: String,
    val gender: String = "",
    val firstName: String = "",
    val middleName: String = "",
    val lastName: String = "",
    val college: String = ""
) {
    /** False for a staff-only account (the Coordinator), which has no school ID, course or year level. */
    val student get() = studentId.isNotBlank() || course.isNotBlank() || year.isNotBlank()
}

/** Full-page account components in the shared CoordinatorKit style (the President's Profile look), also used by layout fixtures. */
class StudentProfilePageUi(val root: View, val page: StudentProfilePage) {
    val context: Context = root.context
    val content: LinearLayout = root.findViewById(R.id.profilePageContent)
    private val status = root.findViewById<TextView>(R.id.profilePageStatus)
    private val retry = root.findViewById<MaterialButton>(R.id.profilePageRetry)
    val fields = linkedMapOf<String, EditText>()
    val dp = context.resources.displayMetrics.density
    private var group: LinearLayout? = null
    private val showLoading = Runnable { message(context.getString(R.string.profile_loading)) }

    init {
        root.background = StudentBackdropDrawable(root.resources, true)
        // Same detail header as the President, Officer and Coordinator pages: flat back arrow and a 17sp title.
        root.findViewById<ImageView>(R.id.profilePageBack).apply {
            setImageResource(R.drawable.co_ic_back); imageTintList = ColorStateList.valueOf(context.getColor(R.color.co_deep))
            background = null; foreground = null; CoordinatorUi.interactive(this, 24)
        }
        root.findViewById<TextView>(R.id.profilePageTitle).apply {
            setText(page.title); textSize = 17f; setTextColor(context.getColor(R.color.co_deep))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
            (layoutParams as? LinearLayout.LayoutParams)?.let { it.marginStart = K.dp(context, 2); layoutParams = it }
        }
        status.setTextColor(context.getColor(R.color.co_ink_secondary))
    }

    fun clear() { content.removeAllViews(); fields.clear(); group = null; message(null) }
    fun loading() {
        root.removeCallbacks(showLoading)
        if (content.childCount == 0) root.postDelayed(showLoading, 200)
    }
    fun message(value: String?, action: (() -> Unit)? = null) {
        root.removeCallbacks(showLoading)
        status.text = value.orEmpty(); status.visibility = if (value.isNullOrBlank()) View.GONE else View.VISIBLE
        retry.visibility = if (action == null) View.GONE else View.VISIBLE
        retry.setOnClickListener { action?.invoke() }
    }
    /** A heading ([title]) or a line of body text. */
    fun line(value: CharSequence, title: Boolean = false): TextView {
        group = null
        val view = if (title) K.text(context, value, 14f, 1, context.getColor(R.color.co_deep)) else K.text(context, value, 13f, 0, context.getColor(R.color.co_ink_secondary))
        view.setPadding(K.dp(context, 2), 0, K.dp(context, 2), 0)
        K.add(content, view, if (title) 4 else 12)
        return view
    }
    /** Primary actions are filled violet; [secondary] ones use the glass style, as on every workspace page. */
    fun button(label: Int, id: Int = View.NO_ID, secondary: Boolean = false, action: () -> Unit): Button {
        group = null
        val button = K.button(context, context.getString(label), if (secondary) K.Style.SECONDARY else K.Style.PRIMARY) { action() }.apply { this.id = id }
        K.add(content, button, 10)
        return button
    }
    /** Consecutive rows share one glass group with inset dividers. */
    fun row(title: String, hint: String, action: () -> Unit) {
        val target = group ?: K.group(content, 12).also { group = it }
        K.row(target, null, title, hint.takeIf(String::isNotBlank), click = action)
    }
    fun field(key: String, label: Int, value: String, id: Int, phone: Boolean = false) {
        group = null
        val edit = K.inputField(content, id, context.getString(label), value, max = if (key == "interest") 300 else 100)
        if (phone) edit.inputType = InputType.TYPE_CLASS_PHONE
        fields[key] = edit
    }
    fun preview(id: Int = R.id.profileQrPreview): ImageView = ImageView(context).apply {
        group = null
        this.id = id; scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = context.getString(if (page == StudentProfilePage.PHOTO) R.string.profile_picture_description else R.string.profile_qr_description)
        val side = (minOf(240, context.resources.configuration.screenWidthDp - 64) * dp).toInt()
        content.addView(this, LinearLayout.LayoutParams(-1, side).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = (8 * dp).toInt(); bottomMargin = (12 * dp).toInt() })
    }
    /** The Profile identity card (same avatar ring and ID chip), with the campus instead of the email. */
    fun identity(profile: StudentProfileData) {
        group = null
        AccountScreens.identity(content, profile.name, profile.photoUrl, profile.studentId, context.getString(R.string.profile_campus), emptyList(), emptyList(), null)
    }
    /** Label → value facts (Details page), in the shared key-value group. */
    fun facts(rows: List<Pair<String, String>>) { group = null; K.kv(content, rows, 16) }

    // ---------- Upgraded Edit Profile sections (matching Web ProfileEdit.tsx) ----------

    fun sectionTitle(title: String) {
        group = null
        val label = K.text(context, title, 14f, 1, context.getColor(R.color.co_deep)).apply {
            ViewCompat.setAccessibilityHeading(this, true)
            setPadding(K.dp(context, 2), 0, K.dp(context, 2), 0)
        }
        K.add(content, label, 8)
    }

    fun glassCard(gap: Int = 16): LinearLayout {
        group = null
        return K.card(content, gap)
    }

    /** Top live identity preview card; returns (name, course, year) updater lambda. */
    fun editIdentityCard(
        data: StudentProfileData,
        initialDisplayName: String,
        initialCourse: String,
        initialYear: String,
        onPhotoClick: () -> Unit
    ): (String, String, String) -> Unit {
        group = null
        val c = context
        val card = K.card(content, 16)
        val row = K.hRow(c).apply { gravity = Gravity.TOP }
        row.addView(AccountScreens.avatar(c, initialDisplayName, data.photoUrl, "", onPhotoClick, "Change profile photo"))
        val copy = K.column(c)
        val nameTv = K.text(c, initialDisplayName, 17f, 2, c.getColor(R.color.co_deep)).apply {
            ViewCompat.setAccessibilityHeading(this, true)
        }
        copy.addView(nameTv)
        val subText = if (data.student) listOf(initialCourse, initialYear).filter { it.isNotBlank() }.joinToString(" · ")
            else c.getString(R.string.profile_campus)
        val subTv = K.secondary(c, subText, 12f).apply {
            visibility = if (subText.isBlank()) View.GONE else View.VISIBLE
        }
        copy.addView(subTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 2) })
        val meta = AccountScreens.Flow(c, K.dp(c, 8), K.dp(c, 4))
        if (data.student && data.studentId.isNotBlank()) meta.addView(AccountScreens.idChip(c, data.studentId))
        else if (!data.student) meta.addView(K.pill(c, "Coordinator", K.Pill.VIOLET, false))
        if (data.email.isNotBlank()) {
            meta.addView(K.secondary(c, if ('@' in data.email) data.email.replace(".", ".\u2060").replace("@", "\u200B@") else data.email, 12f))
        }
        if (meta.childCount > 0) copy.addView(meta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 6) })
        val changePhoto = K.text(c, K.withIcon(c, R.drawable.ic_post_photo, c.getColor(R.color.co_violet), "Change photo", 12f), 12f, 1, c.getColor(R.color.co_violet)).apply {
            minHeight = K.dp(c, 36); gravity = Gravity.CENTER_VERTICAL
            isClickable = true; isFocusable = true; setOnClickListener { onPhotoClick() }
        }
        copy.addView(changePhoto, LinearLayout.LayoutParams(-2, -2).apply { topMargin = K.dp(c, 6) })
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = K.dp(c, 14) })
        card.addView(row)
        return { nextName, nextCourse, nextYear ->
            nameTv.text = nextName.ifBlank { if (data.student) "Student" else "Coordinator" }
            if (data.student) {
                val joined = listOf(nextCourse.trim(), nextYear.trim()).filter { it.isNotBlank() }.joinToString(" · ")
                subTv.text = joined
                subTv.visibility = if (joined.isBlank()) View.GONE else View.VISIBLE
            }
        }
    }

    /** 2-column First/Last name + Middle name (optional) inside [card], registering keys into [fields]. */
    fun nameFields(
        card: LinearLayout,
        first: String,
        last: String,
        middle: String,
        onChange: () -> Unit
    ) {
        val c = card.context
        val grid = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        val left = K.column(c); val right = K.column(c)
        val fnEdit = K.inputField(left, R.id.profileEditFirstName, "First name", first, "First name", max = 80)
        val lnEdit = K.inputField(right, R.id.profileEditLastName, "Last name", last, "Last name", max = 80)
        grid.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = K.dp(c, 5) })
        grid.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = K.dp(c, 5) })
        card.addView(grid)
        val mnEdit = K.inputField(card, R.id.profileEditMiddleName, "Middle name (optional)", middle, "Middle name", max = 80)
        fields["firstName"] = fnEdit
        fields["lastName"] = lnEdit
        fields["middleName"] = mnEdit
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
            override fun afterTextChanged(s: Editable?) = onChange()
        }
        fnEdit.addTextChangedListener(watcher)
        lnEdit.addTextChangedListener(watcher)
        mnEdit.addTextChangedListener(watcher)
    }

    /** Course / Program picker row inside [card]; returns (course, college, errorText?) updater. */
    fun coursePickerRow(
        card: LinearLayout,
        initialCourse: String,
        initialCollege: String,
        onClick: () -> Unit
    ): (String, String, String?) -> Unit {
        val c = card.context
        K.add(card, K.text(c, "Course / Program", 12f, 1), 6)
        val trigger = K.hRow(c).apply {
            id = R.id.profileEditCourse
            minimumHeight = K.dp(c, 54)
            setPadding(K.dp(c, 14), K.dp(c, 10), K.dp(c, 14), K.dp(c, 10))
            background = K.surface(c, CoordinatorSurface.RECESSED, 16f)
            isClickable = true; isFocusable = true
            setOnClickListener { onClick() }
            CoordinatorUi.interactive(this, 16)
        }
        val copy = K.column(c)
        val titleTv = K.text(c, initialCourse.ifBlank { "Choose your course" }, 13.5f, if (initialCourse.isBlank()) 0 else 1,
            if (initialCourse.isBlank()) 0xFF6B5B7D.toInt() else c.getColor(R.color.co_ink))
        val subTv = K.secondary(c, initialCollege.ifBlank { "Tap to choose from campus programs" }, 11.5f)
        copy.addView(titleTv)
        copy.addView(subTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 2) })
        trigger.addView(copy, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = K.dp(c, 10) })
        trigger.addView(K.icon(c, R.drawable.co_ic_chevron_down, c.getColor(R.color.co_violet), 18))
        K.add(card, trigger, 6)
        val errTv = K.text(c, "", 12f, 0, c.getColor(R.color.co_bad)).apply { visibility = View.GONE }
        K.add(card, errTv, 12)
        return { nextCourse, nextCollege, err ->
            titleTv.text = nextCourse.ifBlank { "Choose your course" }
            titleTv.setTextColor(if (nextCourse.isBlank()) 0xFF6B5B7D.toInt() else c.getColor(R.color.co_ink))
            titleTv.typeface = ResourcesCompat.getFont(c, if (nextCourse.isBlank()) R.font.poppins_regular else R.font.poppins_semibold)
            subTv.text = nextCollege.ifBlank { "Tap to choose from campus programs" }
            errTv.text = err.orEmpty()
            errTv.visibility = if (err.isNullOrBlank()) View.GONE else View.VISIBLE
        }
    }

    /** Tactile wrapping choice/suggestion chips (Year level, Gender, Suggested interests). Returns sync((Set<String>) -> Unit). */
    fun choiceChips(
        parent: LinearLayout,
        label: String,
        options: List<String>,
        initialSelected: Set<String>,
        gapBottom: Int = 12,
        onTap: (String) -> Unit
    ): (Set<String>, String?) -> Unit {
        val c = parent.context
        K.add(parent, K.text(c, label, 12f, 1), 6)
        val flow = AccountScreens.Flow(c, K.dp(c, 8), K.dp(c, 8))
        val views = linkedMapOf<String, LinearLayout>()
        var currentSelected = initialSelected.map { it.trim().lowercase() }.toSet()

        fun paintChip(chip: LinearLayout, option: String, on: Boolean) {
            chip.removeAllViews()
            chip.background = K.surface(c, if (on) CoordinatorSurface.SELECTED else CoordinatorSurface.RAISED, 20f)
            chip.isSelected = on
            if (on) {
                chip.addView(K.icon(c, R.drawable.co_ic_check, Color.WHITE, 14), LinearLayout.LayoutParams(K.dp(c, 14), K.dp(c, 14)).apply { marginEnd = K.dp(c, 6) })
            }
            chip.addView(K.text(c, option, 12.5f, if (on) 1 else 0, if (on) Color.WHITE else c.getColor(R.color.co_ink)))
        }

        options.forEach { opt ->
            val on = opt.trim().lowercase() in currentSelected
            val chip = K.hRow(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = K.dp(c, 40)
                setPadding(K.dp(c, 14), K.dp(c, 6), K.dp(c, 14), K.dp(c, 6))
                isClickable = true; isFocusable = true
                contentDescription = opt
                setOnClickListener { onTap(opt) }
                CoordinatorUi.interactive(this, 20, choice = true)
            }
            paintChip(chip, opt, on)
            views[opt] = chip
            flow.addView(chip)
        }
        K.add(parent, flow, 4)
        val errTv = K.text(c, "", 12f, 0, c.getColor(R.color.co_bad)).apply { visibility = View.GONE }
        K.add(parent, errTv, gapBottom)
        return { nextSet, err ->
            currentSelected = nextSet.map { it.trim().lowercase() }.toSet()
            views.forEach { (opt, chip) -> paintChip(chip, opt, opt.trim().lowercase() in currentSelected) }
            errTv.text = err.orEmpty()
            errTv.visibility = if (err.isNullOrBlank()) View.GONE else View.VISIBLE
        }
    }

    /** Searchable bottom sheet grouped by College for choosing a campus program (supports abbreviations like BSIT/BSCS). */
    fun showCoursePickerSheet(
        programsByCollege: Map<String, List<String>>,
        selectedCourse: String,
        onSelect: (course: String, college: String) -> Unit
    ) {
        val c = context
        val dialog = BottomSheetDialog(c)
        val sheet = K.column(c).apply {
            setPadding(K.dp(c, 18), K.dp(c, 10), K.dp(c, 18), K.dp(c, 20))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.WHITE, 0xFFF7F2FC.toInt())).apply {
                val r = K.dp(c, 28).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            addView(View(c).apply { background = GradientDrawable().apply { setColor(0xFFCFC2DF.toInt()); cornerRadius = K.dp(c, 2).toFloat() } },
                LinearLayout.LayoutParams(K.dp(c, 40), K.dp(c, 4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = K.dp(c, 14) })
        }
        val head = K.hRow(c)
        head.addView(K.text(c, "Choose your course", 17f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, LinearLayout.LayoutParams(0, -2, 1f))
        val done = K.text(c, "Done", 12f, 1, c.getColor(R.color.co_violet)).apply {
            background = GradientDrawable().apply { setColor(0xFFEFE7FD.toInt()); cornerRadius = K.dp(c, 18).toFloat() }
            setPadding(K.dp(c, 12), K.dp(c, 7), K.dp(c, 12), K.dp(c, 7))
            isClickable = true; isFocusable = true; setOnClickListener { dialog.dismiss() }
        }
        head.addView(done)
        K.add(sheet, head, 10)

        val searchInput = EditText(c).apply {
            hint = "Search course or BSIT, BSCS…"
            setSingleLine()
            minimumHeight = K.dp(c, 44)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = ResourcesCompat.getFont(c, R.font.poppins_regular)
            setTextColor(c.getColor(R.color.co_ink))
            setHintTextColor(0xFF6B5B7D.toInt())
        }
        val searchBox = CoordinatorUi.searchBox(searchInput).apply {
            background = K.surface(c, CoordinatorSurface.RECESSED, 14f)
            setPadding(K.dp(c, 12), 0, 0, 0)
        }
        K.add(sheet, searchBox, 12)

        val listHost = K.column(c)
        val scroll = ScrollView(c).apply { isVerticalScrollBarEnabled = false; addView(listHost) }
        sheet.addView(scroll, LinearLayout.LayoutParams(-1, (c.resources.displayMetrics.heightPixels * 0.56f).toInt()))

        val abbrevs = listOf(
            Regex("\\bcomputer science\\b", RegexOption.IGNORE_CASE) to listOf("bscs", "cs", "comsci"),
            Regex("\\binformation technology\\b", RegexOption.IGNORE_CASE) to listOf("bsit", "it", "infotech"),
            Regex("\\belectrical technology\\b", RegexOption.IGNORE_CASE) to listOf("bset", "electrical"),
            Regex("\\bfood technology\\b", RegexOption.IGNORE_CASE) to listOf("bsft", "fpst", "food"),
            Regex("\\belectronics technology\\b", RegexOption.IGNORE_CASE) to listOf("bselex", "electronics", "ece"),
            Regex("\\bcriminology\\b", RegexOption.IGNORE_CASE) to listOf("bscrim", "crim")
        )
        fun matches(college: String, program: String, query: String): Boolean {
            val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (words.isEmpty()) return true
            val extra = abbrevs.filter { it.first.containsMatchIn(program) }.flatMap { it.second }
            val haystack = (listOf(college, program) + extra).joinToString(" ").lowercase()
            return words.all { it in haystack }
        }

        fun renderList(q: String) {
            listHost.removeAllViews()
            var any = false
            programsByCollege.forEach { (col, programs) ->
                val matched = programs.filter { matches(col, it, q) }
                if (matched.isEmpty()) return@forEach
                any = true
                K.add(listHost, K.text(c, col.uppercase(), 11f, 1, c.getColor(R.color.co_violet)), 6)
                matched.forEach { program ->
                    val on = program.equals(selectedCourse.trim(), ignoreCase = true)
                    val optRow = K.hRow(c).apply {
                        minimumHeight = K.dp(c, 48)
                        setPadding(K.dp(c, 14), K.dp(c, 10), K.dp(c, 14), K.dp(c, 10))
                        background = GradientDrawable().apply {
                            cornerRadius = K.dp(c, 14).toFloat()
                            setColor(if (on) 0xFFEFE7FD.toInt() else 0xDCFFFFFF.toInt())
                            setStroke(K.dp(c, 1), if (on) 0xFFC4B0F2.toInt() else 0xFFFFFFFF.toInt())
                        }
                        addView(K.text(c, program, 13.5f, if (on) 1 else 0, if (on) c.getColor(R.color.co_deep) else c.getColor(R.color.co_ink)),
                            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = K.dp(c, 8) })
                        if (on) addView(K.icon(c, R.drawable.co_ic_check, c.getColor(R.color.co_violet), 17))
                        isClickable = true; isFocusable = true
                        setOnClickListener { dialog.dismiss(); onSelect(program, col) }
                        CoordinatorUi.interactive(this, 14)
                    }
                    K.add(listHost, optRow, 6)
                }
                K.add(listHost, View(c), 6)
            }
            if (!any) {
                K.add(listHost, K.secondary(c, "No courses match “${q.trim()}”.", 13f).apply {
                    gravity = Gravity.CENTER; setPadding(0, K.dp(c, 24), 0, K.dp(c, 24))
                }, 0)
            }
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
            override fun afterTextChanged(s: Editable?) = renderList(s?.toString().orEmpty())
        })
        renderList("")

        dialog.setContentView(sheet)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            dialog.behavior.skipCollapsed = true
        }
        dialog.show()
    }

    // ---------- Upgraded Digital Student ID Card & Smart App-Link QR Pass ----------

    fun headerAction(label: String, iconRes: Int, onClick: () -> Unit) {
        val bar = root.findViewById<View>(R.id.profilePageTitle)?.parent as? LinearLayout ?: return
        val existing = bar.findViewWithTag<View>("peHeaderAction")
        if (existing != null) bar.removeView(existing)
        val btn = K.button(context, label, K.Style.SECONDARY, iconRes, onClick).apply {
            tag = "peHeaderAction"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(K.dp(context, 14), K.dp(context, 4), K.dp(context, 16), K.dp(context, 6))
        }
        bar.addView(btn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = K.dp(context, 8) })
    }

    fun digitalIdCard(
        data: StudentProfileData,
        qrBitmap: Bitmap?,
        onCopyId: () -> Unit,
        onQrClick: (() -> Unit)? = null,
    ) {
        group = null
        val c = context
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF240E4D.toInt(), 0xFF4C1D95.toInt(), 0xFF1558BB.toInt())
            ).apply {
                cornerRadius = K.dp(c, 24).toFloat()
                setStroke(K.dp(c, 1), 0x45FFFFFF)
            }
            elevation = K.dp(c, 6).toFloat()
            val inset = K.dp(c, 18)
            setPadding(inset, inset, inset, inset)
        }
        val top = K.hRow(c)
        top.addView(K.text(c, c.getString(R.string.profile_campus), 11.5f, 1, 0xE6FFFFFF.toInt()),
            LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(K.text(c, "OFFICIAL STUDENT ID", 9.5f, 1, Color.WHITE).apply {
            setPadding(K.dp(c, 8), K.dp(c, 3), K.dp(c, 8), K.dp(c, 3))
            background = GradientDrawable().apply {
                setColor(0x28FFFFFF); cornerRadius = K.dp(c, 99).toFloat(); setStroke(K.dp(c, 1), 0x38FFFFFF)
            }
        })
        card.addView(top)

        val main = K.hRow(c).apply { setPadding(0, K.dp(c, 14), 0, K.dp(c, 14)) }
        main.addView(StudentShowcaseUi.avatar(c, data.name.ifBlank { "Student" }, data.photoUrl, 52),
            LinearLayout.LayoutParams(K.dp(c, 52), K.dp(c, 52)).apply { marginEnd = K.dp(c, 13) })
        val copy = K.column(c)
        copy.addView(K.text(c, data.name.ifBlank { "Student" }, 18f, 2, Color.WHITE).apply {
            ViewCompat.setAccessibilityHeading(this, true)
        })
        val pills = AccountScreens.Flow(c, K.dp(c, 6), K.dp(c, 5))
        listOf(data.course, data.year).filter { it.isNotBlank() }.forEach { label ->
            pills.addView(K.text(c, label, 11f, 0, Color.WHITE).apply {
                setPadding(K.dp(c, 9), K.dp(c, 3), K.dp(c, 9), K.dp(c, 3))
                background = GradientDrawable().apply {
                    setColor(0x26FFFFFF); cornerRadius = K.dp(c, 99).toFloat(); setStroke(K.dp(c, 1), 0x33FFFFFF)
                }
            })
        }
        if (pills.childCount > 0) copy.addView(pills, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 6) })
        main.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(main)

        card.addView(View(c).apply { setBackgroundColor(0x30FFFFFF) },
            LinearLayout.LayoutParams(-1, maxOf(1, K.dp(c, 1))).apply { bottomMargin = K.dp(c, 12) })

        val foot = K.hRow(c)
        val idBtn = K.hRow(c).apply {
            setPadding(K.dp(c, 10), K.dp(c, 6), K.dp(c, 10), K.dp(c, 6))
            background = GradientDrawable().apply { setColor(0x20FFFFFF); cornerRadius = K.dp(c, 12).toFloat() }
            isClickable = true; isFocusable = true; setOnClickListener { onCopyId() }
            contentDescription = if (data.studentId.isNotBlank()) "School ID ${data.studentId}. Tap to copy" else "Student ID not set"
            CoordinatorUi.interactive(this, 12)
            addView(K.column(c).apply {
                addView(K.text(c, "STUDENT ID", 9.5f, 1, 0xCCFFFFFF.toInt()))
                addView(K.text(c, data.studentId.ifBlank { "Not set" }, 14f, 2, Color.WHITE))
            })
            if (data.studentId.isNotBlank()) {
                addView(K.icon(c, R.drawable.co_ic_copy, 0xDDFFFFFF.toInt(), 14),
                    LinearLayout.LayoutParams(K.dp(c, 14), K.dp(c, 14)).apply { marginStart = K.dp(c, 8) })
            }
        }
        foot.addView(idBtn, LinearLayout.LayoutParams(-2, -2))
        foot.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))

        if (onQrClick != null) {
            val qrTile = FrameLayout(c).apply {
                val side = K.dp(c, 52)
                layoutParams = LinearLayout.LayoutParams(side, side)
                setPadding(K.dp(c, 4), K.dp(c, 4), K.dp(c, 4), K.dp(c, 4))
                background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = K.dp(c, 12).toFloat() }
                elevation = K.dp(c, 3).toFloat()
                if (qrBitmap != null) {
                    addView(ImageView(c).apply { setImageBitmap(qrBitmap); scaleType = ImageView.ScaleType.FIT_CENTER },
                        FrameLayout.LayoutParams(-1, -1))
                } else {
                    addView(K.icon(c, R.drawable.co_ic_id_card, c.getColor(R.color.co_deep), 22),
                        FrameLayout.LayoutParams(K.dp(c, 22), K.dp(c, 22), Gravity.CENTER))
                }
                contentDescription = "Open My QR & Univia app link"
                isClickable = true; isFocusable = true; setOnClickListener { onQrClick() }
                CoordinatorUi.interactive(this, 12)
            }
            foot.addView(qrTile)
        }
        card.addView(foot)
        K.add(content, card, 14)
    }

    fun quickIdActions(onQrClick: () -> Unit, onFullIdClick: () -> Unit) {
        group = null
        val c = context
        fun actionTile(iconRes: Int, tone: K.Tone, title: String, sub: String, click: () -> Unit) = K.hRow(c).apply {
            setPadding(K.dp(c, 12), K.dp(c, 12), K.dp(c, 12), K.dp(c, 12))
            background = K.surface(c, CoordinatorSurface.RAISED, 18f)
            isClickable = true; isFocusable = true; setOnClickListener { click() }
            CoordinatorUi.interactive(this, 18)
            addView(K.tile(c, iconRes, tone, 38), LinearLayout.LayoutParams(K.dp(c, 38), K.dp(c, 38)).apply { marginEnd = K.dp(c, 10) })
            addView(K.column(c).apply {
                addView(K.text(c, title, 13f, 1, c.getColor(R.color.co_deep)))
                addView(K.secondary(c, sub, 11f))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val row = K.hRow(c).apply { isBaselineAligned = false }
        row.addView(actionTile(R.drawable.co_ic_id_card, K.Tone.VIOLET, "My QR", "App pass & link", onQrClick),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = K.dp(c, 5) })
        row.addView(actionTile(R.drawable.co_ic_zoom_in, K.Tone.BLUE, "Full ID card", "Scannable view", onFullIdClick),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = K.dp(c, 5) })
        K.add(content, row, 18)
    }

    fun infoGroup(gap: Int = 18): LinearLayout {
        group = null
        return K.group(content, gap)
    }

    internal fun detailRow(targetGroup: LinearLayout, iconRes: Int, tone: K.Tone, value: String, label: String, onClick: (() -> Unit)? = null) {
        K.row(targetGroup, K.tile(context, iconRes, tone), value, label, click = onClick)
    }

    fun interestTagsRow(targetGroup: LinearLayout, tags: List<String>) {
        if (tags.isEmpty()) return
        val c = context
        if (targetGroup.childCount > 0) {
            targetGroup.addView(View(c).apply { setBackgroundColor(c.getColor(R.color.co_line)) },
                LinearLayout.LayoutParams(-1, maxOf(1, K.dp(c, 1))).apply { marginStart = K.dp(c, 14); marginEnd = K.dp(c, 14) })
        }
        val wrap = K.column(c).apply { setPadding(K.dp(c, 14), K.dp(c, 10), K.dp(c, 14), K.dp(c, 12)) }
        wrap.addView(K.secondary(c, "Interests", 11.5f))
        val flow = AccountScreens.Flow(c, K.dp(c, 6), K.dp(c, 6))
        tags.forEach { tag -> flow.addView(K.pill(c, tag, K.Pill.VIOLET, false)) }
        wrap.addView(flow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 6) })
        targetGroup.addView(wrap)
    }

    fun qrPassCard(data: StudentProfileData, modeText: String, isUploaded: Boolean, linkPreview: String?): ImageView {
        group = null
        val c = context
        val card = K.card(content, 14)
        val top = K.hRow(c)
        top.addView(K.text(c, c.getString(R.string.profile_campus), 13f, 1, c.getColor(R.color.co_deep)),
            LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(K.pill(c, modeText, if (isUploaded) K.Pill.MUTED else K.Pill.VIOLET, false))
        K.add(card, top, 12)

        val side = K.dp(c, minOf(228, c.resources.configuration.screenWidthDp - 88))
        val frame = FrameLayout(c).apply {
            background = GradientDrawable().apply {
                setColor(Color.WHITE); cornerRadius = K.dp(c, 20).toFloat(); setStroke(K.dp(c, 1), 0xFFEAE2F8.toInt())
            }
            elevation = K.dp(c, 3).toFloat()
            setPadding(K.dp(c, 10), K.dp(c, 10), K.dp(c, 10), K.dp(c, 10))
        }
        val qrImage = ImageView(c).apply {
            id = R.id.profileQrPreview
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = c.getString(R.string.profile_qr_description)
        }
        frame.addView(qrImage, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        card.addView(frame, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = K.dp(c, 12) })

        card.addView(K.text(c, data.name.ifBlank { "Student" }, 15f, 2, c.getColor(R.color.co_deep)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        card.addView(K.secondary(c, if (data.studentId.isNotBlank()) "ID ${data.studentId}" else c.getString(R.string.profile_campus), 12f).apply {
            gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, K.dp(c, 2), 0, 0)
        })
        if (!linkPreview.isNullOrBlank()) {
            card.addView(K.text(c, linkPreview.removePrefix("https://"), 11f, 1, 0xFF5B21B6.toInt()).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(K.dp(c, 10), K.dp(c, 4), K.dp(c, 10), K.dp(c, 4))
                background = GradientDrawable().apply { setColor(0xFFF4EFFB.toInt()); cornerRadius = K.dp(c, 99).toFloat() }
            }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = K.dp(c, 8) })
        }
        return qrImage
    }

    fun qrConvertBanner(onConvert: () -> Unit) {
        group = null
        val c = context
        val box = K.column(c).apply {
            setPadding(K.dp(c, 14), K.dp(c, 14), K.dp(c, 14), K.dp(c, 14))
            background = GradientDrawable().apply {
                setColor(0xFFEFE7FD.toInt()); cornerRadius = K.dp(c, 18).toFloat(); setStroke(K.dp(c, 1), 0x386D28D9)
            }
        }
        box.addView(K.text(c, "Guide scanners directly to Univia", 13f, 1, c.getColor(R.color.co_deep)))
        box.addView(K.secondary(c, "Convert your uploaded QR image into a Smart App-Link QR so scanning opens your pass in Univia (or opens the app download page if not installed).", 12f).apply {
            setPadding(0, K.dp(c, 4), 0, K.dp(c, 10))
        })
        box.addView(K.button(c, "Convert to Smart App-Link QR", K.Style.PRIMARY) { onConvert() })
        K.add(content, box, 12)
    }
}
