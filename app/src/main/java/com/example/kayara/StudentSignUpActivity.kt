package com.example.kayara

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import com.bumptech.glide.Glide
import com.example.kayara.auth.SupabaseAuth
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.io.File
import com.example.kayara.RegistrationViews as V

/**
 * Student account creation (redesign 2026-11-17): Create account → Verify email (VerifyEmailActivity) →
 * About you → Your studies → Profile photo → Interests → Review → Welcome. Each screen has one job;
 * the server confirms the profile after Studies and the whole registration after Review.
 * Staff applications remain independent.
 */
class StudentSignUpActivity : AppCompatActivity() {
    private val model: RegistrationModel by viewModels()
    private val auth = SupabaseAuth.getInstance()
    private lateinit var fields: LinearLayout
    private lateinit var primary: TextView
    private lateinit var secondary: TextView
    private lateinit var google: View
    private lateinit var progress: RegistrationProgressView
    private val inputs = linkedMapOf<String, TextInputLayout>()
    /** Values of the screen on display; text inputs and choices write here and to the draft. */
    private val form = linkedMapOf<String, String>()
    private val choiceErrors = linkedMapOf<String, TextView>()
    private var programs: LinearLayout? = null
    private var interestCount: TextView? = null
    private var photoSection: View? = null
    private var rendered: RegistrationStep? = null
    private var renderedReviewing = false
    private var leaving = false
    private var restoring = false
    private var pendingCapture: Uri? = null

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) preview(uri) }
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val uri = pendingCapture
        pendingCapture = null
        if (taken && uri != null) preview(uri)
    }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else model.report(getString(R.string.signup_photo_camera_denied))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_student_sign_up)
        UniviaInsets.apply(this)
        pendingCapture = savedInstanceState?.getString(CAPTURE)?.let(Uri::parse)
        fields = findViewById(R.id.signupFields)
        primary = findViewById(R.id.signupContinue)
        secondary = findViewById(R.id.signupSecondary)
        google = findViewById(R.id.signupGoogle)
        progress = findViewById(R.id.signupProgress)
        supportFragmentManager.setFragmentResultListener(RegistrationPhotoDialog.RESULT, this) { _, result ->
            if (result.getBoolean(RegistrationPhotoDialog.CHOOSE)) choosePhoto()
            else result.getString(RegistrationPhotoDialog.URI)?.let {
                model.choosePhoto(Uri.parse(it))
                updatePhoto()
                refreshFooter()
                photoSection?.announceForAccessibility(getString(R.string.signup_photo_updated))
            }
        }
        listOf(R.id.signupContinue, R.id.signupSecondary, R.id.signupGoogle).forEach { id -> asButton(findViewById(id)) }
        val scene = findViewById<View>(R.id.registrationScene)
        scene.viewTreeObserver.addOnGlobalLayoutListener {
            val editing = ViewCompat.getRootWindowInsets(scene)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            val compact = (scene.height - scene.paddingTop - scene.paddingBottom) / resources.displayMetrics.density < 560 * resources.configuration.fontScale
            // The keyboard needs the room: decorative copy steps aside, the step caption and actions stay.
            show(R.id.signupEyebrow, !editing && !compact && rendered != RegistrationStep.DONE)
            show(R.id.signupSubtitle, !editing)
            show(R.id.signupTitle, !editing || !compact)
            show(R.id.signupLogin, !editing && rendered == RegistrationStep.ACCOUNT)
        }
        findViewById<TextView>(R.id.signupLogin).bindAccountPrompt(R.string.signup_login, R.string.signup_sign_in_action) { exit() }
        findViewById<View>(R.id.signupBack).setOnClickListener { goBack() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { goBack() }
        })
        model.state.observe(this) { state -> onState(state) }
        model.load()
    }

    private fun onState(state: RegistrationUiState) {
        if (state.stage == RegistrationState.AwaitingEmailVerification && !state.loading && state.error == null) {
            if (!leaving) {
                leaving = true
                startActivity(Intent(this, VerifyEmailActivity::class.java).putExtra(VerifyEmailActivity.FROM_REGISTRATION, true))
                finish()
            }
            return
        }
        if (state.stage == RegistrationState.OnboardingComplete && !state.success && state.access != null) {
            if (!leaving) { leaving = true; RegistrationNavigation.open(this, state.access) }
            return
        }
        progress.render(state.step)
        if (!state.loading && (rendered != state.step || renderedReviewing != state.reviewing || fields.childCount == 0)) render(state)
        val busy = state.loading || state.busy
        fun enable(view: View) {
            view.isEnabled = !busy
            if (view is ViewGroup) for (i in 0 until view.childCount) enable(view.getChildAt(i))
        }
        enable(fields)
        listOf<View>(primary, secondary, google, findViewById(R.id.signupBack), findViewById(R.id.signupLogin)).forEach { it.isEnabled = !busy }
        findViewById<View>(R.id.signupLoading).visibility = if (busy) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.signupError).apply {
            text = state.error; visibility = if (state.error == null) View.GONE else View.VISIBLE
        }
        refreshFooter()
    }

    /** Primary and secondary actions for the current screen; also called when choices change the label. */
    private fun refreshFooter() {
        val state = model.state.value ?: return
        val step = state.step
        primary.text = when {
            state.loading -> getString(R.string.signup_loading)
            state.busy && step == RegistrationStep.ACCOUNT -> getString(R.string.signup_creating)
            state.busy && step == RegistrationStep.PHOTO -> getString(R.string.signup_photo_uploading)
            state.busy && step == RegistrationStep.REVIEW -> getString(R.string.signup_finishing)
            state.busy -> getString(R.string.signup_saving)
            state.retryLoad -> getString(R.string.signup_retry)
            state.photoUploadFailed -> getString(R.string.signup_photo_retry)
            else -> when (step) {
                RegistrationStep.ACCOUNT -> getString(R.string.signup_create_account)
                RegistrationStep.STUDIES -> getString(R.string.signup_save_continue)
                RegistrationStep.ABOUT -> getString(if (state.reviewing) R.string.signup_save_continue else R.string.signup_continue)
                RegistrationStep.PHOTO -> getString(if (model.photo == null) R.string.signup_photo_choose else R.string.signup_continue)
                RegistrationStep.INTERESTS -> getString(if (model.interests.isEmpty() && !state.reviewing) R.string.signup_photo_skip else R.string.signup_continue)
                RegistrationStep.REVIEW -> getString(R.string.signup_finish)
                RegistrationStep.DONE -> getString(R.string.signup_go_dashboard)
                RegistrationStep.VERIFY -> getString(R.string.signup_continue)
            }
        }
        primary.setOnClickListener {
            dismissKeyboard()
            val current = model.state.value ?: return@setOnClickListener
            when {
                current.busy || current.loading -> Unit
                current.retryLoad -> model.load(true)
                current.photoUploadFailed -> if (current.step == RegistrationStep.REVIEW) model.complete() else model.continuePhoto()
                else -> submit(current)
            }
        }
        val secondaryText = when {
            state.loading || state.retryLoad -> null
            state.photoUploadFailed -> getString(R.string.signup_photo_without)
            step == RegistrationStep.PHOTO && model.photo == null -> getString(R.string.signup_photo_skip)
            else -> null
        }
        secondary.text = secondaryText
        secondary.visibility = if (secondaryText == null) View.GONE else View.VISIBLE
        secondary.setOnClickListener {
            val current = model.state.value ?: return@setOnClickListener
            if (current.busy) return@setOnClickListener
            if (current.photoUploadFailed) model.continueWithoutPhoto() else if (current.step == RegistrationStep.PHOTO) model.continuePhoto()
        }
        google.visibility = if (step == RegistrationStep.ACCOUNT && !state.loading) View.VISIBLE else View.GONE
    }

    private fun render(state: RegistrationUiState) {
        val previous = rendered
        rendered = state.step; renderedReviewing = state.reviewing
        fields.animate().cancel()
        fields.removeAllViews(); inputs.clear(); form.clear(); choiceErrors.clear()
        programs = null; interestCount = null; photoSection = null
        val (title, subtitle, eyebrow) = when (state.step) {
            RegistrationStep.ACCOUNT -> Triple(R.string.signup_account_title, R.string.signup_account_subtitle, R.string.signup_phase_account)
            RegistrationStep.ABOUT -> Triple(R.string.signup_about_title, R.string.signup_about_subtitle, R.string.signup_phase_profile)
            RegistrationStep.STUDIES -> Triple(R.string.signup_studies_title, R.string.signup_studies_subtitle, R.string.signup_phase_profile)
            RegistrationStep.PHOTO -> Triple(R.string.signup_photo_title, R.string.signup_photo_subtitle, R.string.signup_phase_personalize)
            RegistrationStep.INTERESTS -> Triple(R.string.signup_interests_title, R.string.signup_interests_subtitle, R.string.signup_phase_personalize)
            RegistrationStep.REVIEW -> Triple(R.string.signup_review_title, R.string.signup_review_subtitle, R.string.signup_phase_personalize)
            RegistrationStep.DONE, RegistrationStep.VERIFY -> Triple(R.string.signup_success_title, R.string.signup_done_subtitle, R.string.signup_step_done)
        }
        findViewById<TextView>(R.id.signupTitle).setText(title)
        findViewById<TextView>(R.id.signupSubtitle).setText(subtitle)
        findViewById<TextView>(R.id.signupEyebrow).setText(eyebrow)
        val ready = model.policy != null || state.step == RegistrationStep.DONE
        if (ready) when (state.step) {
            RegistrationStep.ACCOUNT -> account()
            RegistrationStep.ABOUT -> about()
            RegistrationStep.STUDIES -> studies()
            RegistrationStep.PHOTO -> photo()
            RegistrationStep.INTERESTS -> interests()
            RegistrationStep.REVIEW -> review()
            RegistrationStep.DONE, RegistrationStep.VERIFY -> done()
        }
        val done = state.step == RegistrationStep.DONE
        show(R.id.signupBack, !done)
        show(R.id.signupLogin, state.step == RegistrationStep.ACCOUNT)
        show(R.id.signupEyebrow, !done)
        findViewById<View>(R.id.signupBack).contentDescription =
            getString(if (state.step == RegistrationStep.ACCOUNT) R.string.registration_exit else R.string.signup_previous)
        ViewCompat.setAccessibilityPaneTitle(fields, findViewById<TextView>(R.id.signupTitle).text)
        findViewById<NestedScrollView>(R.id.signupScroll).scrollTo(0, 0)
        // Highlight what blocked the last attempt when the model sent the student back here.
        if (state.error != null && (state.step == RegistrationStep.ABOUT || state.step == RegistrationStep.STUDIES))
            model.policy?.let { policy ->
                val errors = policy.stepErrors(state.step, model.profileDraft() + form, model.email)
                showErrors(if (state.step == RegistrationStep.ABOUT) errors else errors.filterKeys { it in RegistrationFields.studies })
            }
        if (previous != null && previous != state.step && Logo3DView.motionEnabled(this)) {
            val forward = previous.number < state.step.number
            fields.alpha = 0f; fields.translationX = V.dp(this, if (forward) 28 else -28).toFloat()
            fields.animate().alpha(1f).translationX(0f).setDuration(220).start()
        } else { fields.alpha = 1f; fields.translationX = 0f }
    }

    // ---- Create account -------------------------------------------------------------------------------------

    private fun account() {
        val policy = model.policy ?: return
        restoring = true
        input("email", "University email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            placeholder = getString(R.string.signup_email_hint), autofill = "emailAddress").setText(model.draft().optString("email"))
        restoring = false
        input("password", "Password", password = true, placeholder = getString(R.string.signup_password_hint))
        val confirmation = input("confirmation", "Confirm password", password = true, placeholder = getString(R.string.registration_confirm_hint))
        confirmation.imeOptions = EditorInfo.IME_ACTION_DONE
        confirmation.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { primary.performClick(); true } else false }
        val requirements = PasswordRequirementsView(this, policy)
        fields.addView(requirements, LinearLayout.LayoutParams(-1, -2).apply { topMargin = V.dp(this@StudentSignUpActivity, 14) })
        inputs.getValue("password").editText!!.doAfterTextChanged { requirements.updatePassword(it ?: "") }
        V.body(fields, getString(R.string.signup_terms), top = 14)
        val termsUrl = policy.termsUrl.ifBlank { "https://univia-app-sigma.vercel.app/terms" }
        val privacyUrl = policy.privacyUrl.ifBlank { "https://univia-app-sigma.vercel.app/privacy" }
        listOf("Terms of Service" to termsUrl, "Privacy Policy" to privacyUrl).forEach { (label, url) ->
            if (url.isNotBlank() && Uri.parse(url).scheme == "https") textButton(label) { openUrl(url) }
        }
        google.setOnClickListener {
            RegistrationNavigation.google(this, { busy -> if (busy) model.busy() else model.idle() }, model::report)
        }
        V.body(fields, getString(R.string.signup_resume_note), top = 10)
    }

    // ---- About you ------------------------------------------------------------------------------------------

    private fun about() {
        val values = model.profileDraft()
        restoring = true
        input("firstName", getString(R.string.signup_first_name), placeholder = getString(R.string.signup_first_name_hint),
            autofill = "personGivenName").setText(values["firstName"])
        input("middleName", getString(R.string.signup_middle_name), autofill = "personMiddleName").setText(values["middleName"])
        input("lastName", getString(R.string.signup_last_name), placeholder = getString(R.string.signup_last_name_hint),
            autofill = "personFamilyName").setText(values["lastName"])
        restoring = false
        V.label(fields, getString(R.string.profile_gender))
        val gender = values["gender"].orEmpty().takeIf { it in ProfileGender.options }.orEmpty()
        form["gender"] = gender
        V.chips(fields, "gender", ProfileGender.options, setOfNotNull(gender.ifBlank { null }), single = true) { option, checked ->
            if (checked) { form["gender"] = option; choiceErrors["gender"]?.visibility = View.GONE; model.saveDraft(form) }
            else if (form["gender"] == option) { form["gender"] = ""; model.saveDraft(form) }
        }
        choiceErrors["gender"] = V.inlineError(fields)
        restoring = true
        val contact = input("contactNumber", getString(R.string.signup_contact), InputType.TYPE_CLASS_PHONE,
            placeholder = getString(R.string.signup_contact_hint), autofill = "phone", maxLength = 20)
        contact.setText(values["contactNumber"])
        restoring = false
        contact.imeOptions = EditorInfo.IME_ACTION_DONE
        contact.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { primary.performClick(); true } else false }
        V.body(fields, getString(R.string.signup_contact_note), top = 6, size = 11f)
    }

    // ---- Your studies ---------------------------------------------------------------------------------------

    private fun studies() {
        val policy = model.policy ?: return
        val values = model.profileDraft()
        V.label(fields, getString(R.string.signup_student_id), top = 10)
        val derived = model.studentIdFromEmail()
        if (derived != null) {
            form["studentId"] = derived
            V.locked(fields, derived, getString(R.string.signup_student_id_locked, model.email),
                getString(R.string.signup_student_id_locked_description, derived))
        } else {
            restoring = true
            input("studentId", null, InputType.TYPE_CLASS_NUMBER, placeholder = getString(R.string.signup_student_id_hint)).setText(values["studentId"])
            restoring = false
        }

        V.label(fields, getString(R.string.signup_college), top = 18)
        if (policy.colleges.isEmpty()) {
            restoring = true; input("college", null, placeholder = getString(R.string.signup_college)).setText(values["college"]); restoring = false
        } else {
            val college = values["college"].orEmpty().takeIf { it in policy.colleges }.orEmpty()
            form["college"] = college
            V.cards(fields, "college", policy.colleges, college) { chosen ->
                form["college"] = chosen
                choiceErrors["college"]?.visibility = View.GONE
                if (form["course"] !in policy.programsFor(chosen)) form["course"] = ""
                model.saveDraft(form)
                renderPrograms(policy)
                programs?.announceForAccessibility(getString(R.string.signup_program_updated))
            }
            choiceErrors["college"] = V.inlineError(fields)
        }

        V.label(fields, getString(R.string.signup_program), top = 18)
        if (policy.programsByCollege.isEmpty() && policy.programs.isEmpty()) {
            restoring = true; input("course", null, placeholder = getString(R.string.signup_program)).setText(values["course"]); restoring = false
        } else {
            form["course"] = values["course"].orEmpty().takeIf { it in policy.programsFor(form["college"].orEmpty()) }.orEmpty()
            programs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = "courseList" }
            fields.addView(programs, LinearLayout.LayoutParams(-1, -2))
            renderPrograms(policy)
            choiceErrors["course"] = V.inlineError(fields)
        }

        V.label(fields, getString(R.string.signup_year), top = 18)
        val year = values["yearLevel"].orEmpty().takeIf { it in policy.years }.orEmpty()
        form["yearLevel"] = year
        V.chips(fields, "yearLevel", policy.years, setOfNotNull(year.ifBlank { null }), single = true) { option, checked ->
            if (checked) { form["yearLevel"] = option; choiceErrors["yearLevel"]?.visibility = View.GONE; model.saveDraft(form) }
            else if (form["yearLevel"] == option) { form["yearLevel"] = ""; model.saveDraft(form) }
        }
        choiceErrors["yearLevel"] = V.inlineError(fields)
    }

    /** Programs follow the chosen college; changing college clears a program it doesn't offer. */
    private fun renderPrograms(policy: RegistrationPolicy) {
        val list = programs ?: return
        list.removeAllViews()
        val college = form["college"].orEmpty()
        val options = policy.programsFor(college)
        if (options.isEmpty()) {
            V.body(list, getString(if (policy.colleges.isNotEmpty() && college.isBlank()) R.string.signup_program_first else R.string.signup_program_hint), top = 0)
            return
        }
        V.cards(list, "course", options, form["course"].orEmpty()) { chosen ->
            form["course"] = chosen; choiceErrors["course"]?.visibility = View.GONE; model.saveDraft(form)
        }
    }

    // ---- Profile photo --------------------------------------------------------------------------------------

    private fun photo() {
        val section = layoutInflater.inflate(R.layout.view_registration_photo, fields, false)
        fields.addView(section)
        photoSection = section
        val profile = model.savedProfile ?: model.profileDraft()
        section.findViewById<TextView>(R.id.signupPhotoName).text = fullName(profile).ifBlank { model.email }
        val meta = listOf(profile["course"], profile["yearLevel"]).filter { !it.isNullOrBlank() }.joinToString(" · ")
        section.findViewById<TextView>(R.id.signupPhotoMeta).apply { text = meta; visibility = if (meta.isBlank()) View.GONE else View.VISIBLE }
        section.findViewById<View>(R.id.signupPhotoChoose).setOnClickListener { choosePhoto() }
        section.findViewById<View>(R.id.signupPhotoGallery).setOnClickListener { openGallery() }
        section.findViewById<View>(R.id.signupPhotoCamera).setOnClickListener { takePhoto() }
        section.findViewById<View>(R.id.signupPhotoRemove).setOnClickListener { removePhoto() }
        listOf(R.id.signupPhotoGallery, R.id.signupPhotoCamera, R.id.signupPhotoRemove).forEach { asButton(section.findViewById(it)) }
        updatePhoto()
    }

    private fun updatePhoto() {
        val section = photoSection ?: return
        val view = section.findViewById<ImageView>(R.id.signupPhoto)
        val profile = model.savedProfile ?: model.profileDraft()
        val photo = model.photo
        Glide.with(this).clear(view)
        section.findViewById<TextView>(R.id.signupPhotoInitials).text = V.initials(profile["firstName"].orEmpty(), profile["lastName"].orEmpty(), model.email)
        if (photo != null) { view.visibility = View.VISIBLE; Glide.with(this).load(photo).circleCrop().into(view) } else view.visibility = View.INVISIBLE
        section.findViewById<TextView>(R.id.signupPhotoStatus).setText(if (photo == null) R.string.signup_photo_default else R.string.signup_photo_ready)
        section.findViewById<View>(R.id.signupPhotoRemove).visibility = if (photo == null) View.GONE else View.VISIBLE
        section.findViewById<View>(R.id.signupPhotoChoose).contentDescription = getString(if (photo == null) R.string.signup_photo_add else R.string.signup_photo_change)
    }

    private fun removePhoto() {
        if (model.state.value?.busy == true) return
        model.removePhoto(); updatePhoto(); refreshFooter()
        photoSection?.announceForAccessibility(getString(R.string.signup_photo_removed))
    }

    /** Gallery, camera and (when a photo is set) remove, in one sheet. */
    private fun choosePhoto() {
        if (model.state.value?.busy == true || isFinishing || supportFragmentManager.isStateSaved) return
        val sheet = BottomSheetDialog(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(V.dp(context, 20), V.dp(context, 18), V.dp(context, 20), V.dp(context, 24))
        }
        V.heading(content, getString(R.string.signup_photo_sheet_title), top = 0)
        fun option(icon: Int, label: Int, tint: Int, action: () -> Unit) {
            content.addView(TextView(this).apply {
                setText(label); textSize = 15f; gravity = Gravity.CENTER_VERTICAL; minHeight = V.dp(context, 56)
                typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
                setTextColor(getColor(tint)); compoundDrawablePadding = V.dp(context, 16)
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
                compoundDrawableTintList = android.content.res.ColorStateList.valueOf(getColor(tint))
                val ripple = android.util.TypedValue(); theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
                setBackgroundResource(ripple.resourceId); isClickable = true; isFocusable = true
                setOnClickListener { sheet.dismiss(); action() }
                asButton(this)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = V.dp(this@StudentSignUpActivity, 6) })
        }
        option(R.drawable.ic_photo, R.string.signup_photo_gallery, R.color.action_blue_dark) { openGallery() }
        option(R.drawable.student_camera, R.string.signup_photo_camera, R.color.action_blue_dark) { takePhoto() }
        if (model.photo != null) option(R.drawable.co_ic_trash, R.string.signup_photo_remove, R.color.error) { removePhoto() }
        sheet.setContentView(content)
        sheet.show()
    }

    private fun openGallery() {
        if (model.state.value?.busy == true) return
        runCatching { picker.launch("image/*") }.onFailure { model.report(getString(R.string.signup_photo_unreadable)) }
    }

    private fun takePhoto() {
        if (model.state.value?.busy == true) return
        // ACTION_IMAGE_CAPTURE needs no permission unless the app declares CAMERA; then it must be granted first.
        val declared = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.contains(Manifest.permission.CAMERA) == true
        }.getOrDefault(false)
        if (declared && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) cameraPermission.launch(Manifest.permission.CAMERA)
        else launchCamera()
    }

    private fun launchCamera() {
        val uri = runCatching {
            val directory = File(cacheDir, RegistrationPhotos.DIRECTORY).apply { mkdirs() }
            FileProvider.getUriForFile(this, RegistrationPhotos.authority(this), File(directory, "capture-${System.currentTimeMillis()}.jpg"))
        }.getOrNull() ?: run { model.report(getString(R.string.signup_photo_unreadable)); return }
        pendingCapture = uri
        try { camera.launch(uri) } catch (_: ActivityNotFoundException) {
            pendingCapture = null; model.report(getString(R.string.signup_photo_camera_missing))
        }
    }

    /** Every pick is confirmed in a circular preview before it replaces the current photo. */
    private fun preview(uri: Uri) {
        if (!supportFragmentManager.isStateSaved && supportFragmentManager.findFragmentByTag(RegistrationPhotoDialog.RESULT) == null)
            RegistrationPhotoDialog.create(uri).show(supportFragmentManager, RegistrationPhotoDialog.RESULT)
    }

    // ---- Interests ------------------------------------------------------------------------------------------

    private fun interests() {
        val policy = model.policy ?: return
        if (policy.interests.isNotEmpty()) {
            val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            fields.addView(header, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = V.dp(this@StudentSignUpActivity, 14); bottomMargin = V.dp(this@StudentSignUpActivity, 8)
            })
            header.addView(TextView(this).apply {
                setText(R.string.signup_step_interests); textSize = 13f; setTextColor(getColor(R.color.login_secondary))
                typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            interestCount = TextView(this).apply {
                textSize = 12f; setTextColor(getColor(R.color.action_blue_dark)); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
            }.also { header.addView(it) }
            updateInterestCount()
            V.chips(fields, "interests", policy.interests, model.interests.toSet(), single = false) { option, checked ->
                model.toggleInterest(option, checked); updateInterestCount(); refreshFooter()
            }
        }
        V.heading(fields, getString(R.string.signup_notifications))
        listOf(Triple("announcements", R.string.signup_notify_announcements, R.string.signup_notify_announcements_hint),
            Triple("events", R.string.signup_notify_events, R.string.signup_notify_events_hint),
            Triple("updates", R.string.signup_notify_updates, R.string.signup_notify_updates_hint),
            Triple("activities", R.string.signup_notify_activities, R.string.signup_notify_activities_hint)).forEach { (key, title, hint) ->
            V.switchRow(fields, getString(title), getString(hint), model.notifications[key] ?: true) { model.setNotification(key, it) }
        }
        V.body(fields, getString(R.string.signup_notifications_note), top = 8, size = 11f)
    }

    private fun updateInterestCount() {
        interestCount?.text = if (model.interests.isEmpty()) getString(R.string.signup_interests_none)
            else getString(R.string.signup_interests_count, model.interests.size)
    }

    // ---- Review ---------------------------------------------------------------------------------------------

    private fun review() {
        val profile = model.savedProfile ?: model.profileDraft()
        fun shown(value: String?) = value?.trim().orEmpty().ifBlank { getString(R.string.signup_review_not_set) }
        fun edit(step: RegistrationStep) = getString(R.string.signup_review_edit_description, getString(step.label))
        val identity = V.card(fields, 12)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        identity.addView(row, LinearLayout.LayoutParams(-1, -2))
        row.addView(V.avatar(this, 64, model.photo, V.initials(profile["firstName"].orEmpty(), profile["lastName"].orEmpty(), model.email)))
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; isFocusable = true }
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = V.dp(this@StudentSignUpActivity, 14) })
        text.addView(TextView(this).apply {
            this.text = fullName(profile); textSize = 16f; setTextColor(getColor(R.color.text_primary))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
        })
        text.addView(TextView(this).apply { this.text = model.email; textSize = 12f; setTextColor(getColor(R.color.login_secondary)) })
        text.addView(TextView(this).apply {
            setText(if (model.photo == null) R.string.signup_photo_default else R.string.signup_photo_added)
            textSize = 11f; setTextColor(getColor(R.color.login_secondary))
        })
        row.addView(V.editLink(this, edit(RegistrationStep.PHOTO)) { model.goTo(RegistrationStep.PHOTO, reviewing = true) })

        V.section(fields, getString(R.string.signup_step_about), listOf(
            getString(R.string.signup_first_name) to shown(profile["firstName"]),
            getString(R.string.signup_middle_name).substringBefore(" (") to shown(profile["middleName"]),
            getString(R.string.signup_last_name) to shown(profile["lastName"]),
            getString(R.string.profile_gender) to shown(profile["gender"]),
            getString(R.string.signup_contact).substringBefore(" (") to shown(profile["contactNumber"])),
            edit(RegistrationStep.ABOUT)) { model.goTo(RegistrationStep.ABOUT, reviewing = true) }
        V.section(fields, getString(R.string.signup_step_studies), listOf(
            getString(R.string.signup_student_id) to shown(profile["studentId"]),
            getString(R.string.signup_college) to shown(profile["college"]),
            getString(R.string.signup_program) to shown(profile["course"]),
            getString(R.string.signup_year) to shown(profile["yearLevel"])),
            edit(RegistrationStep.STUDIES)) { model.goTo(RegistrationStep.STUDIES, reviewing = true) }
        val notifications = when (model.notifications.count { it.value }) {
            model.notifications.size -> getString(R.string.signup_review_notifications_all)
            0 -> getString(R.string.signup_review_notifications_none)
            else -> listOf("announcements" to R.string.signup_notify_announcements, "events" to R.string.signup_notify_events,
                "updates" to R.string.signup_notify_updates, "activities" to R.string.signup_notify_activities)
                .filter { model.notifications[it.first] == true }.joinToString { getString(it.second) }
        }
        V.section(fields, getString(R.string.signup_step_interests), listOf(
            getString(R.string.signup_step_interests) to model.interests.joinToString().ifBlank { getString(R.string.signup_interests_none) },
            getString(R.string.signup_notifications) to notifications),
            edit(RegistrationStep.INTERESTS)) { model.goTo(RegistrationStep.INTERESTS, reviewing = true) }
        V.body(fields, getString(R.string.signup_review_note), top = 14, size = 11f)
    }

    // ---- Welcome --------------------------------------------------------------------------------------------

    private fun done() {
        fields.addView(RegistrationSuccessView(this), LinearLayout.LayoutParams(-1, V.dp(this, 120)).apply { topMargin = V.dp(this@StudentSignUpActivity, 8) })
        val first = model.firstName.trim()
        findViewById<TextView>(R.id.signupTitle).text = if (first.isBlank()) getString(R.string.signup_welcome_generic) else getString(R.string.signup_welcome, first)
        val profile = model.savedProfile ?: return
        val card = V.card(fields, 18)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; isFocusable = true }
        card.addView(row, LinearLayout.LayoutParams(-1, -2))
        row.addView(V.avatar(this, 56, model.photo, V.initials(profile["firstName"].orEmpty(), profile["lastName"].orEmpty(), model.email)))
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = V.dp(this@StudentSignUpActivity, 14) })
        text.addView(TextView(this).apply {
            this.text = fullName(profile); textSize = 15f; setTextColor(getColor(R.color.text_primary))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
        })
        text.addView(TextView(this).apply {
            this.text = listOf(profile["course"], profile["yearLevel"]).filter { !it.isNullOrBlank() }.joinToString(" · ")
            textSize = 12f; setTextColor(getColor(R.color.login_secondary))
        })
    }

    // ---- Actions --------------------------------------------------------------------------------------------

    private fun submit(state: RegistrationUiState) {
        inputs.values.forEach(::clearError)
        choiceErrors.values.forEach { it.visibility = View.GONE }
        val policy = model.policy
        when (state.step) {
            RegistrationStep.ACCOUNT -> {
                policy ?: return
                val emailError = policy.emailError(value("email"))
                val passwordError = policy.passwordError(value("password"), value("confirmation"))
                fieldError("email", emailError)
                fieldError(if (passwordError == "Passwords do not match.") "confirmation" else "password", passwordError)
                if (emailError == null && passwordError == null) model.create(value("email"), value("password"), value("confirmation"))
            }
            RegistrationStep.ABOUT -> {
                policy ?: return
                val errors = policy.stepErrors(RegistrationStep.ABOUT, form, model.email)
                showErrors(errors)
                if (errors.isEmpty()) model.continueAbout(form) else model.report("Complete the highlighted details.")
            }
            RegistrationStep.STUDIES -> {
                policy ?: return
                val errors = policy.stepErrors(RegistrationStep.STUDIES, model.profileDraft() + form, model.email)
                    .filterKeys { it in RegistrationFields.studies }
                showErrors(errors)
                if (errors.isEmpty()) model.continueStudies(form) else model.report("Complete the highlighted student information.")
            }
            RegistrationStep.PHOTO -> if (model.photo == null) choosePhoto() else model.continuePhoto()
            RegistrationStep.INTERESTS -> model.goTo(RegistrationStep.REVIEW)
            RegistrationStep.REVIEW -> model.complete()
            RegistrationStep.DONE -> openDashboard(state)
            RegistrationStep.VERIFY -> Unit
        }
    }

    private fun openDashboard(state: RegistrationUiState) {
        val access = state.access ?: return
        if (!leaving) { leaving = true; RegistrationNavigation.open(this, access) }
    }

    private fun showErrors(errors: Map<String, String>) {
        var first: View? = null
        errors.forEach { (key, message) ->
            val input = inputs[key]
            if (input != null) { fieldError(key, message); if (first == null) first = input }
            else choiceErrors[key]?.let { it.text = message; it.visibility = View.VISIBLE; if (first == null) first = it }
        }
        val target = first ?: return
        val scroll = findViewById<NestedScrollView>(R.id.signupScroll)
        scroll.post {
            var top = 0; var view: View? = target
            while (view != null && view !== fields) { top += view.top; view = view.parent as? View }
            scroll.smoothScrollTo(0, (top - V.dp(this, 48)).coerceAtLeast(0))
        }
    }

    private fun goBack() {
        val state = model.state.value ?: return
        if (state.busy) return
        when (state.step) {
            RegistrationStep.ACCOUNT -> exit()
            RegistrationStep.DONE -> openDashboard(state)
            else -> {
                if (rendered == RegistrationStep.ABOUT || rendered == RegistrationStep.STUDIES) model.saveDraft(form)
                if (!model.back()) confirmLeave()
            }
        }
    }

    /** Leaving profile setup signs out; the saved draft and server progress resume at the next sign-in. */
    private fun confirmLeave() {
        if (isFinishing) return
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.signup_leave_title)
            .setMessage(R.string.signup_leave_message)
            .setNegativeButton(R.string.signup_leave_stay, null)
            .setPositiveButton(R.string.signup_leave_confirm) { _, _ ->
                auth.signOut(); auth.abandonVerification(); exit()
            }
            .create()
        dialog.show()
    }

    private fun input(key: String, label: String?, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS, password: Boolean = false,
                      placeholder: CharSequence? = null, autofill: String? = null, maxLength: Int = 160): EditText {
        val container = TextInputLayout(this).apply {
            isHintEnabled = false; boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_NONE
            errorIconDrawable = null
            if (password) endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        }
        val edit = TextInputEditText(container.context).apply {
            id = View.generateViewId(); tag = key
            hint = placeholder
            setHintTextColor(getColor(R.color.text_hint))
            inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else type
            minHeight = V.dp(context, 54); textSize = 14f; isSingleLine = true; isSaveEnabled = false
            imeOptions = EditorInfo.IME_ACTION_NEXT
            background = object : android.graphics.drawable.InsetDrawable(getDrawable(R.drawable.neo_inset), 0) {
                // Material's whole-background error tint would erase the incumbent recessed material.
                override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
            }
            setPadding(V.dp(context, 18), V.dp(context, 12), V.dp(context, if (password) 60 else 18), V.dp(context, 12))
            filters = arrayOf(InputFilter.LengthFilter(if (password) 1024 else maxLength))
            if (Build.VERSION.SDK_INT >= 26) {
                if (password) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                else if (autofill != null) { setAutofillHints(autofill); importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES }
            }
        }
        if (label != null) V.label(fields, label, top = 14).labelFor = edit.id
        else edit.contentDescription = placeholder
        container.addView(edit)
        if (password) {
            edit.transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
            container.setEndIconDrawable(R.drawable.ic_eye)
            container.setEndIconContentDescription(R.string.ui_show_password)
            container.setEndIconOnClickListener {
                val show = edit.transformationMethod is android.text.method.PasswordTransformationMethod
                edit.transformationMethod = if (show) null else android.text.method.PasswordTransformationMethod.getInstance()
                container.setEndIconDrawable(if (show) R.drawable.ic_eye_off else R.drawable.ic_eye)
                container.setEndIconContentDescription(if (show) R.string.ui_hide_password else R.string.ui_show_password)
                edit.setSelection(edit.text?.length ?: 0)
            }
        }
        fields.addView(container, LinearLayout.LayoutParams(-1, -2))
        inputs[key] = container
        edit.doAfterTextChanged {
            clearError(container)
            if (!password) {
                form[key] = it?.toString().orEmpty()
                if (!restoring) model.saveDraft(form)
            }
        }
        return edit
    }
    private fun value(key: String) = inputs[key]?.editText?.text?.toString().orEmpty()
    private fun fieldError(key: String, message: String?) {
        val container = inputs[key] ?: return
        if (message == null) { clearError(container); return }
        container.error = message
        container.findViewById<TextView>(com.google.android.material.R.id.textinput_error)?.apply {
            setTextColor(getColor(R.color.error)); setPadding(V.dp(context, 6), V.dp(context, 2), V.dp(context, 6), V.dp(context, 2))
        }
    }
    /** Material keeps the error row's space after error = null; disabling it closes the gap once the field is fixed. */
    private fun clearError(container: TextInputLayout) {
        container.error = null
        container.isErrorEnabled = false
    }
    private fun fullName(profile: Map<String, String>) =
        listOf(profile["firstName"], profile["middleName"], profile["lastName"]).mapNotNull { it?.trim()?.ifBlank { null } }.joinToString(" ")
    private fun textButton(label: String, action: () -> Unit) {
        fields.addView(MaterialButton(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = label; isAllCaps = false; minHeight = V.dp(context, 48); setTextColor(getColor(R.color.action_blue_dark)); setOnClickListener { action() }
        }, LinearLayout.LayoutParams(-1, -2))
    }
    private fun asButton(view: View) {
        view.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info); info.className = "android.widget.Button"
            }
        }
    }
    private fun show(id: Int, visible: Boolean) {
        val view = findViewById<View>(id) ?: return
        val target = if (visible) View.VISIBLE else View.GONE
        if (view.visibility != target) view.visibility = target
    }
    private fun openUrl(url: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { model.report("No browser is available to open this link.") } }
    private fun dismissKeyboard() { currentFocus?.clearFocus(); WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.ime()) }
    private fun exit() {
        if (model.state.value?.busy == true) return
        startActivity(Intent(this, StudentLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); finish()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(CAPTURE, pendingCapture?.toString())
        super.onSaveInstanceState(outState)
    }
    override fun onPause() {
        if (rendered == RegistrationStep.ACCOUNT && inputs.isNotEmpty()) model.saveDraft(mapOf("email" to value("email")))
        if (rendered == RegistrationStep.ABOUT || rendered == RegistrationStep.STUDIES) model.saveDraft(form)
        super.onPause()
    }
    private companion object { const val CAPTURE = "signup.pendingCapture" }
}
