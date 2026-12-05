package com.example.kayara

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import com.example.kayara.CoordinatorKit as K
import com.bumptech.glide.Glide
import com.bumptech.glide.signature.ObjectKey
import com.cloudinary.android.MediaManager
import com.cloudinary.android.callback.ErrorInfo
import com.cloudinary.android.callback.UploadCallback
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.SetOptions
import java.util.concurrent.Executors

/** Account pages opened from Profile (Edit profile, details, QR, photo, Settings) in the shared CoordinatorKit style. */
class StudentProfilePageActivity : StudentNavigationActivity(), PageSkeletons.Source {
    private val auth by lazy { SupabaseAuth.getInstance() }
    private val db by lazy { SupabaseDatabase.getInstance() }
    private val imageWorker = Executors.newSingleThreadExecutor()
    private lateinit var ui: StudentProfilePageUi
    private lateinit var page: StudentProfilePage
    /** Settings shows a settings outline, Edit a form, Memberships a list (before onCreate picks a page: Settings). */
    override fun loadingSkeleton() = PageSkeletons.profilePage(if (::page.isInitialized) page else StudentProfilePage.SETTINGS)
    private var uid = ""
    private var profile: StudentProfileData? = null
    private var policy: RegistrationPolicy? = null
    private var draft: Bundle? = null
    private var pendingImage: Uri? = null
    private var busy = false
    /** The Coordinator account can exist without a users/{uid} profile (it is not created at sign-up); the first save creates it. */
    private var profileMissing = false
    private val listeners = mutableListOf<ListenerRegistration>()
    private var membershipGeneration = 0
    private var selectedCollege = ""
    private var selectedCourse = ""
    private var selectedYear = ""
    private var selectedGender = ""
    private var showCourseError: ((String?) -> Unit)? = null
    private var showYearError: ((String?) -> Unit)? = null

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            pendingImage = uri
            if (page == StudentProfilePage.QR) importQr(uri) else {
                findViewById<ImageView>(R.id.profileQrPreview)?.let { it.imageTintList = null; Glide.with(this).load(uri).circleCrop().into(it) }
                findViewById<View>(R.id.profilePageSave)?.isEnabled = true
            }
        }
    }

    override fun onCreate(saved: Bundle?) {
        // Unsaved profile edits and a chosen photo survive the app closing (see SessionRestore).
        val savedInstanceState = SessionRestore.state(this, saved)
        super.onCreate(savedInstanceState)
        page = StudentProfilePage.entries.firstOrNull { it.name == intent.getStringExtra(PAGE) } ?: StudentProfilePage.SETTINGS
        uid = auth.currentUser?.uid.orEmpty()
        draft = savedInstanceState?.getBundle("profile.draft")
        pendingImage = savedInstanceState?.getString("profile.image")?.let(Uri::parse)
        setContentView(R.layout.activity_student_profile_page)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        ui = StudentProfilePageUi(findViewById(R.id.profilePageRoot), page)
        findViewById<View>(R.id.profilePageBack).setOnClickListener { finish() }
        UniviaPressFeedback.install(ui.root)
        if (uid.isBlank()) { finish(); return }
        // The Coordinator edits the same name and photo pages; the student-only pages still need a student profile.
        AccountAccessGuard.attach(this) { it.hasProfile || (it.coordinator && page in setOf(StudentProfilePage.EDIT, StudentProfilePage.PHOTO)) }
    }

    override fun onStart() {
        super.onStart()
        if (auth.currentUser?.uid != uid) { finish(); return }
        if (profile == null) loadProfile()
        else if (page == StudentProfilePage.MEMBERSHIPS) loadMemberships()
    }

    override fun onStop() {
        membershipGeneration++
        listeners.forEach(ListenerRegistration::remove); listeners.clear()
        super.onStop()
    }

    private fun active() = !isFinishing && !isDestroyed && auth.currentUser?.uid == uid

    private fun loadProfile() {
        ui.loading()
        db.collection("users").document(uid).get(useCache = true).addOnSuccessListener(this) { document ->
            if (!active()) return@addOnSuccessListener
            if (!document.exists()) {
                // Bug fix (2026-11-18): a Coordinator without a profile document saw "Couldn't load your profile" and could
                // never set a name or photo. Students always have one from registration, so only the Coordinator gets an empty editor.
                db.accountAccess().addOnSuccessListener(this) { access ->
                    if (!active()) return@addOnSuccessListener
                    if (!access.coordinator) { loadError(); return@addOnSuccessListener }
                    profileMissing = true
                    val data = StudentProfileData("", "", "", "", auth.currentUser?.email.orEmpty(), "", "", "")
                    profile = data
                    render(data)
                }.addOnFailureListener(this) { if (active()) loadError() }
                return@addOnSuccessListener
            }
            profileMissing = false
            fun value(key: String) = document.getString(key).orEmpty()
            val arrayInterests = (document.get("interests") as? List<*>)
                ?.mapNotNull { it?.toString()?.trim() }?.filter { it.isNotBlank() }?.joinToString(", ").orEmpty()
            val firstName = value("firstName")
            val middleName = value("middleName")
            val lastName = value("lastName")
            val fullName = value("fullName").ifBlank { joinFullName(firstName, middleName, lastName) }
            val data = StudentProfileData(
                name = fullName,
                studentId = value("studentId"),
                course = value("course"),
                year = value("yearLevel"),
                email = value("email").ifBlank { auth.currentUser?.email.orEmpty() },
                contact = value("contactNumber"),
                interests = value("interest").ifBlank { arrayInterests },
                photoUrl = value("profileImageUrl"),
                gender = value("gender"),
                firstName = firstName,
                middleName = middleName,
                lastName = lastName,
                college = value("college")
            )
            profile = data
            if (page == StudentProfilePage.EDIT && policy == null) {
                db.registrationConfig().addOnCompleteListener(this) { task ->
                    if (!active()) return@addOnCompleteListener
                    if (task.isSuccessful) {
                        policy = runCatching { RegistrationPolicy.fromJson(task.result) }.getOrNull()
                    }
                    render(data)
                }
            } else {
                render(data)
            }
        }.addOnFailureListener(this) { if (active()) loadError() }
    }

    private fun loadError() = ui.message(getString(R.string.profile_load_error), ::loadProfile)
    private fun open(destination: StudentProfilePage) = startActivity(intent(this, destination))

    private fun render(data: StudentProfileData) {
        ui.clear()
        when (page) {
            StudentProfilePage.EDIT -> {
                showCourseError = null
                showYearError = null
                val programsMap = defaultProgramsByCollege(policy)
                val legacy = if (data.firstName.isBlank() && data.middleName.isBlank() && data.lastName.isBlank()) {
                    splitLegacyName(data.name)
                } else {
                    Triple(data.firstName, data.middleName, data.lastName)
                }
                val initFirst = draft?.getString("firstName") ?: legacy.first
                val initMiddle = draft?.getString("middleName") ?: legacy.second
                val initLast = draft?.getString("lastName") ?: legacy.third
                val initFullName = draft?.getString("fullName") ?: data.name
                selectedCourse = draft?.getString("course") ?: data.course
                selectedCollege = (draft?.getString("college") ?: data.college)
                    .ifBlank { findCollege(selectedCourse, programsMap) }
                selectedYear = draft?.getString("yearLevel") ?: data.year
                selectedGender = draft?.getString("gender") ?: data.gender
                val initContact = draft?.getString("contactNumber") ?: data.contact
                val initInterest = draft?.getString("interest") ?: data.interests

                fun currentDisplayName(): String = if (data.student) {
                    joinFullName(
                        ui.fields["firstName"]?.text?.toString().orEmpty(),
                        ui.fields["middleName"]?.text?.toString().orEmpty(),
                        ui.fields["lastName"]?.text?.toString().orEmpty()
                    ).ifBlank { data.name }
                } else {
                    ui.fields["fullName"]?.text?.toString()?.trim().orEmpty().ifBlank { data.name }
                }

                val initialDisplayName = if (data.student) {
                    joinFullName(initFirst, initMiddle, initLast).ifBlank { data.name }
                } else {
                    initFullName
                }
                val updatePreview = ui.editIdentityCard(data, initialDisplayName, selectedCourse, selectedYear) {
                    open(StudentProfilePage.PHOTO)
                }

                ui.sectionTitle("Personal information")
                val personalCard = ui.glassCard(16)
                if (data.student) {
                    ui.nameFields(personalCard, initFirst, initLast, initMiddle) {
                        updatePreview(currentDisplayName(), selectedCourse, selectedYear)
                    }
                    lateinit var syncGender: (Set<String>, String?) -> Unit
                    syncGender = ui.choiceChips(
                        personalCard,
                        getString(R.string.profile_gender),
                        ProfileGender.options,
                        setOfNotNull(selectedGender.takeIf { it.isNotBlank() }),
                        gapBottom = 12
                    ) { tapped ->
                        selectedGender = tapped
                        syncGender(setOf(selectedGender), null)
                    }
                } else {
                    val nameEdit = K.inputField(
                        personalCard, R.id.profileEditName, getString(R.string.profile_full_name),
                        initFullName, getString(R.string.profile_full_name), max = 100
                    )
                    ui.fields["fullName"] = nameEdit
                    nameEdit.addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                        override fun afterTextChanged(s: Editable?) = updatePreview(currentDisplayName(), selectedCourse, selectedYear)
                    })
                }
                val contactEdit = K.inputField(
                    personalCard, R.id.profileEditContact, getString(R.string.student_premium_contact),
                    initContact, "0917 123 4567", max = 20
                ).apply { inputType = InputType.TYPE_CLASS_PHONE }
                ui.fields["contactNumber"] = contactEdit

                if (!data.student) {
                    ui.line(getString(R.string.profile_save_note))
                    ui.button(R.string.profile_save_changes, R.id.profilePageSave, action = ::saveProfile)
                    return
                }

                ui.sectionTitle("Academic details")
                val academicCard = ui.glassCard(16)
                val updateCourseRow = ui.coursePickerRow(academicCard, selectedCourse, selectedCollege) {
                    ui.showCoursePickerSheet(programsMap, selectedCourse) { chosenCourse, chosenCollege ->
                        selectedCourse = chosenCourse
                        selectedCollege = chosenCollege
                        showCourseError?.invoke(null)
                        updatePreview(currentDisplayName(), selectedCourse, selectedYear)
                    }
                }
                showCourseError = { err -> updateCourseRow(selectedCourse, selectedCollege, err) }

                val baseYears = policy?.years?.takeIf { it.isNotEmpty() } ?: DEFAULT_YEARS
                val yearOptions = if (selectedYear.isNotBlank() && baseYears.none { it.equals(selectedYear, ignoreCase = true) }) {
                    baseYears + selectedYear
                } else {
                    baseYears
                }
                lateinit var syncYear: (Set<String>, String?) -> Unit
                syncYear = ui.choiceChips(
                    academicCard,
                    getString(R.string.student_premium_year),
                    yearOptions,
                    setOfNotNull(selectedYear.takeIf { it.isNotBlank() }),
                    gapBottom = 4
                ) { tapped ->
                    selectedYear = tapped
                    syncYear(setOf(selectedYear), null)
                    updatePreview(currentDisplayName(), selectedCourse, selectedYear)
                }
                showYearError = { err -> syncYear(setOfNotNull(selectedYear.takeIf { it.isNotBlank() }), err) }

                ui.sectionTitle("Interests")
                val interestsCard = ui.glassCard(16)
                val interestSuggestions = policy?.interests?.takeIf { it.isNotEmpty() } ?: DEFAULT_INTERESTS
                val interestEdit = K.inputField(
                    interestsCard, R.id.profileEditInterests, "Your interests (comma-separated, optional)",
                    initInterest, "e.g. Leadership, Sports, Campus Media", max = 300
                )
                ui.fields["interest"] = interestEdit
                var syncingInterests = false
                lateinit var syncInterests: (Set<String>, String?) -> Unit
                syncInterests = ui.choiceChips(
                    interestsCard,
                    "Suggested interests",
                    interestSuggestions,
                    splitTokens(initInterest).toSet(),
                    gapBottom = 4
                ) { tag ->
                    val next = toggleInterestToken(interestEdit.text.toString(), tag)
                    syncingInterests = true
                    interestEdit.setText(next)
                    interestEdit.setSelection(next.length)
                    syncingInterests = false
                    syncInterests(splitTokens(next).toSet(), null)
                }
                interestEdit.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        if (!syncingInterests) syncInterests(splitTokens(s?.toString().orEmpty()).toSet(), null)
                    }
                })

                ui.line(getString(R.string.profile_save_note))
                ui.button(R.string.profile_save_changes, R.id.profilePageSave, action = ::saveProfile)
            }
            StudentProfilePage.DETAILS -> {
                ui.headerAction("Edit", R.drawable.co_ic_pen) { open(StudentProfilePage.EDIT) }
                val miniQr = runCatching {
                    if (data.studentId.isBlank() && data.name.isBlank()) null
                    else StudentProfileQr.bitmap(data.name, data.studentId, getString(R.string.profile_campus), K.dp(this, 104), data.course, data.year)
                }.getOrNull()
                ui.digitalIdCard(data, miniQr, { copyValue(data.studentId, "School ID copied") }) { open(StudentProfilePage.QR) }
                ui.quickIdActions({ open(StudentProfilePage.QR) }, { StudentAccountDialog.show(supportFragmentManager) })

                fun shown(value: String) = value.ifBlank { getString(R.string.student_premium_not_set) }
                ui.sectionTitle("Academic information")
                val academic = ui.infoGroup(18)
                ui.detailRow(academic, R.drawable.smart_ic_book, K.Tone.BLUE, shown(data.course), "Course / Program")
                ui.detailRow(academic, R.drawable.co_ic_calendar, K.Tone.VIOLET, shown(data.year), "Year level")
                if (data.college.isNotBlank()) ui.detailRow(academic, R.drawable.co_ic_building, K.Tone.GREEN, data.college, "College")
                ui.detailRow(academic, R.drawable.co_ic_building, K.Tone.SLATE, getString(R.string.profile_campus), "Campus")

                ui.sectionTitle("Personal & contact")
                val personal = ui.infoGroup(18)
                ui.detailRow(personal, R.drawable.glass_mail_outline, K.Tone.BLUE, shown(data.email),
                    if (data.email.isNotBlank()) "Email address · Tap to copy" else "Email address",
                    data.email.takeIf { it.isNotBlank() }?.let { email -> { copyValue(email, "Email copied") } })
                ui.detailRow(personal, R.drawable.co_ic_message, K.Tone.GREEN, shown(data.contact), "Contact number")
                ui.detailRow(personal, R.drawable.co_ic_user, K.Tone.VIOLET, shown(data.gender), "Gender")
                val interestTags = splitTokens(data.interests)
                if (interestTags.isNotEmpty()) ui.interestTagsRow(personal, interestTags)

                ui.button(R.string.student_premium_edit) { open(StudentProfilePage.EDIT) }
            }
            StudentProfilePage.QR -> renderQr(data)
            StudentProfilePage.PHOTO -> {
                val preview = ui.preview()
                if (pendingImage != null) Glide.with(this).load(pendingImage).circleCrop().into(preview)
                else if (data.photoUrl.isNotBlank()) Glide.with(this).load(data.photoUrl).circleCrop().into(preview)
                else { preview.setImageResource(R.drawable.ic_profile_person); preview.imageTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.home_violet)) }
                ui.button(R.string.profile_choose_photo, R.id.profilePhotoChoose, secondary = true) { picker.launch(arrayOf("image/*")) }
                ui.button(R.string.profile_save_photo, R.id.profilePageSave, action = ::savePhoto).isEnabled = pendingImage != null
            }
            StudentProfilePage.MEMBERSHIPS -> loadMemberships()
            // The same Settings page as the President, Officer and Coordinator (AccountScreens).
            StudentProfilePage.SETTINGS -> AccountScreens.settings(ui.content, data.email)
        }
    }

    private fun saveProfile() {
        if (busy || !active()) return
        val raw = ui.fields.mapValues { it.value.text.toString().trim() }
        val isStudent = profile?.student != false
        var invalid = false

        val contact = raw["contactNumber"].orEmpty()
        ContactNumber.error(contact)?.let { err ->
            ui.fields["contactNumber"]?.error = err
            invalid = true
        }

        val values = linkedMapOf<String, Any?>()
        if (!isStudent) {
            val fullName = raw["fullName"].orEmpty()
            if (fullName.isBlank()) {
                ui.fields["fullName"]?.error = getString(R.string.profile_required)
                invalid = true
            }
            values["fullName"] = fullName
            values["contactNumber"] = contact
        } else {
            val firstName = raw["firstName"].orEmpty()
            val middleName = raw["middleName"].orEmpty()
            val lastName = raw["lastName"].orEmpty()
            if (firstName.isBlank()) { ui.fields["firstName"]?.error = getString(R.string.profile_required); invalid = true }
            if (lastName.isBlank()) { ui.fields["lastName"]?.error = getString(R.string.profile_required); invalid = true }
            if (selectedCourse.isBlank()) { showCourseError?.invoke(getString(R.string.profile_required)); invalid = true }
            else showCourseError?.invoke(null)
            if (selectedYear.isBlank()) { showYearError?.invoke(getString(R.string.profile_required)); invalid = true }
            else showYearError?.invoke(null)

            val interestText = raw["interest"].orEmpty()
            val interestTokens = splitTokens(interestText)
            val normalizedInterest = interestTokens.joinToString(", ")
            values["firstName"] = firstName
            values["middleName"] = middleName
            values["lastName"] = lastName
            values["fullName"] = joinFullName(firstName, middleName, lastName)
            values["college"] = selectedCollege
            values["course"] = selectedCourse
            values["yearLevel"] = selectedYear
            values["gender"] = selectedGender
            values["contactNumber"] = contact
            values["interest"] = normalizedInterest
            values["interests"] = interestTokens
        }
        if (invalid) return
        setBusy(true, R.string.profile_saving)
        // Existing owned-profile fields only. School ID and email keep their signup identity.
        userWrite(values).addOnSuccessListener {
            if (!active()) return@addOnSuccessListener
            if (profile?.student == false) (values["fullName"] as? String)?.let(::renameOwnPosts)
            Toast.makeText(this, R.string.profile_saved_success, Toast.LENGTH_SHORT).show(); finish()
        }.addOnFailureListener { if (active()) { setBusy(false); ui.message(getString(R.string.profile_save_error)) } }
    }

    /** Coordinator posts carry the poster's name; keep them in step with the profile (as the old Coordinator editor did). */
    private fun renameOwnPosts(name: String) {
        val initials = name.split(Regex("\\s+")).filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase()
        db.collection("posts").whereEqualTo("createdBy", uid).get().addOnSuccessListener { result ->
            if (result.documents.isEmpty()) return@addOnSuccessListener
            val batch = db.batch()
            result.documents.forEach { batch.update(it.reference, mapOf("posterName" to name, "avatarInitials" to initials)) }
            batch.commit()
        }
    }

    private fun copyValue(value: String, toastMessage: String) {
        if (value.isBlank()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("Univia", value))
        Toast.makeText(this, toastMessage, Toast.LENGTH_SHORT).show()
    }

    private fun qrPrefs() = getSharedPreferences("univia.profile.qr", Context.MODE_PRIVATE)
    private fun qrRefPrefKey() = "ref_$uid"
    private fun savedQrRef(): String = qrPrefs().getString(qrRefPrefKey(), "").orEmpty()
    private fun saveQrRef(ref: String) {
        val edit = qrPrefs().edit()
        if (ref.isBlank()) edit.remove(qrRefPrefKey()) else edit.putString(qrRefPrefKey(), ref)
        edit.apply()
    }

    private var lastDecodedQrText = ""

    private fun renderQr(data: StudentProfileData) {
        ui.clear()
        val store = StudentProfileQrStore(this, uid)
        val uploadedFile = store.uploaded()
        val appLink = StudentProfileQr.appLink(data.name, data.studentId, data.course, data.year, savedQrRef())
        val image = ui.qrPassCard(
            data = data,
            modeText = if (uploadedFile != null) "Uploaded QR" else "Opens Univia App",
            isUploaded = uploadedFile != null,
            linkPreview = if (uploadedFile == null) appLink else null,
        )
        fun showSmartQr() {
            if (data.studentId.isBlank() && data.name.isBlank()) { ui.message(getString(R.string.profile_qr_id_missing)); return }
            val side = (minOf(228, resources.configuration.screenWidthDp - 88) * ui.dp).toInt()
            image.setImageBitmap(StudentProfileQr.bitmap(data.name, data.studentId, getString(R.string.profile_campus), side, data.course, data.year, savedQrRef()))
            ui.message("Smart App-Link QR ready — scans open Univia")
        }
        if (uploadedFile != null) {
            Glide.with(this).load(uploadedFile).signature(ObjectKey(uploadedFile.lastModified())).into(image)
            ui.message(getString(R.string.profile_qr_uploaded))
            ui.qrConvertBanner {
                if (busy) return@qrConvertBanner
                store.useGenerated()
                saveQrRef(lastDecodedQrText.ifBlank { "uploaded" })
                Toast.makeText(this, "Converted to Smart App-Link QR", Toast.LENGTH_SHORT).show()
                renderQr(data)
            }
        } else {
            showSmartQr()
        }
        ui.button(R.string.profile_qr_generate, R.id.profileQrGenerate, secondary = uploadedFile == null) {
            if (!busy) {
                store.useGenerated()
                saveQrRef("")
                if (uploadedFile != null) renderQr(data) else showSmartQr()
            }
        }.isEnabled = data.studentId.isNotBlank() || data.name.isNotBlank()
        ui.button(R.string.profile_qr_upload, R.id.profileQrUpload, secondary = uploadedFile != null) {
            if (!busy) picker.launch(arrayOf("image/*"))
        }
        val shareBtn = K.button(this, "Copy / share Univia app link", K.Style.SECONDARY, R.drawable.co_ic_share) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, appLink)
            }
            startActivity(Intent.createChooser(intent, "Share Univia pass link"))
        }
        K.add(ui.content, shareBtn, 10)
        pendingImage?.let { importQr(it) }
    }

    private fun importQr(uri: Uri) {
        if (busy || !active()) return
        setBusy(true, R.string.profile_qr_processing)
        imageWorker.execute {
            val result = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth > 0 && bounds.outHeight > 0)
                var sample = 1
                while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                val bitmap = contentResolver.openInputStream(uri).use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: error("Unreadable image")
                try {
                    check(active())
                    val decoded = runCatching { StudentProfileQrStore.decode(bitmap) }.getOrDefault("")
                    val file = StudentProfileQrStore(this, uid).import(bitmap)
                    decoded to file
                } finally { bitmap.recycle() }
            }
            runOnUiThread {
                if (!active()) return@runOnUiThread
                pendingImage = null; setBusy(false)
                result.onSuccess { (decoded, _) ->
                    lastDecodedQrText = decoded
                    profile?.let { renderQr(it) }
                    ui.message(getString(R.string.profile_qr_saved))
                }.onFailure { ui.message(getString(R.string.profile_qr_invalid)) }
            }
        }
    }

    private fun savePhoto() {
        val uri = pendingImage ?: return
        if (busy || !active()) return
        setBusy(true, R.string.profile_saving)
        MediaManager.get().upload(uri).unsigned("kayara_upload").option("folder", "kayara/profiles/$uid")
            .callback(object : UploadCallback {
                override fun onStart(requestId: String?) = Unit
                override fun onProgress(requestId: String?, bytes: Long, totalBytes: Long) = Unit
                override fun onReschedule(requestId: String?, error: ErrorInfo?) = Unit
                override fun onError(requestId: String?, error: ErrorInfo?) { runOnUiThread { if (active()) { setBusy(false); ui.message(getString(R.string.profile_save_error)) } } }
                override fun onSuccess(requestId: String?, resultData: Map<*, *>?) {
                    val url = resultData?.get("secure_url")?.toString().orEmpty()
                    runOnUiThread {
                        if (!active()) return@runOnUiThread
                        if (!url.startsWith("https://")) { setBusy(false); ui.message(getString(R.string.profile_save_error)); return@runOnUiThread }
                        userWrite(mapOf("profileImageUrl" to url)).addOnSuccessListener {
                            if (active()) finish()
                        }.addOnFailureListener { if (active()) { setBusy(false); ui.message(getString(R.string.profile_save_error)) } }
                    }
                }
            }).dispatch()
    }

    /** Updates the profile, or creates the Coordinator's first profile document (merge keeps anything already there). */
    private fun userWrite(values: Map<String, Any?>) = db.collection("users").document(uid).let { ref ->
        if (!profileMissing) ref.update(values)
        else ref.set(values + mapOf("uid" to uid, "email" to auth.currentUser?.email.orEmpty(), "role" to "coordinator"), SetOptions.merge())
            .also { task -> task.addOnSuccessListener { profileMissing = false } }
    }

    private fun setBusy(value: Boolean, message: Int? = null) {
        busy = value
        listOf(R.id.profilePageSave, R.id.profileQrUpload, R.id.profileQrGenerate, R.id.profilePhotoChoose).forEach { id ->
            findViewById<View>(id)?.isEnabled = !value
        }
        ui.message(message?.let(::getString))
    }

    private fun loadMemberships() {
        listeners.forEach(ListenerRegistration::remove); listeners.clear()
        val generation = ++membershipGeneration
        var organizations: Map<String, DocumentSnapshot>? = null
        var memberships: List<DocumentSnapshot>? = null
        ui.loading()
        fun draw() {
            if (!active() || generation != membershipGeneration) return
            val orgs = organizations ?: return
            val records = memberships ?: return
            ui.clear()
            val rows = records.filter { row -> row.getString("organizationId").orEmpty() in orgs && row.getString("status") == "approved" }
            if (rows.isEmpty()) ui.line(getString(R.string.profile_no_memberships))
            rows.forEach { row ->
                val id = row.getString("organizationId").orEmpty()
                val name = orgs[id]?.getString("orgName").orEmpty().ifBlank { orgs[id]?.getString("organizationName").orEmpty() }.ifBlank { row.getString("organizationName").orEmpty() }
                val status = getString(when (row.getString("status")) { "approved" -> R.string.student_home_member; "pending" -> R.string.student_home_pending; "rejected" -> R.string.student_home_rejected; else -> R.string.student_home_unknown_status })
                ui.row(name, status) { startActivity(Intent(this, StudentDashboardActivity::class.java)
                    .putExtra(StudentStandaloneNavigation.DESTINATION, "organization")
                    .putExtra("organizationId", id).putExtra("organizationName", name)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            }
        }
        listeners += db.collection("organizations").addSnapshotListener(useCache = true) { snapshot, error ->
            if (!active() || generation != membershipGeneration) return@addSnapshotListener
            if (error != null || snapshot == null) { ui.message(getString(R.string.student_home_load_error), ::loadMemberships); return@addSnapshotListener }
            organizations = snapshot.documents.associateBy { it.id }; draw()
        }
        listeners += db.collection("memberships").whereEqualTo("studentId", uid).addSnapshotListener(useCache = true) { snapshot, error ->
            if (!active() || generation != membershipGeneration) return@addSnapshotListener
            if (error != null || snapshot == null) { ui.message(getString(R.string.student_home_load_error), ::loadMemberships); return@addSnapshotListener }
            memberships = snapshot.documents; draw()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBundle("profile.draft", Bundle().apply {
            ui.fields.forEach { (key, field) -> putString(key, field.text.toString()) }
            putString("college", selectedCollege)
            putString("course", selectedCourse)
            putString("yearLevel", selectedYear)
            putString("gender", selectedGender)
        })
        outState.putString("profile.image", pendingImage?.toString())
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        membershipGeneration++; listeners.forEach(ListenerRegistration::remove); imageWorker.shutdownNow()
        super.onDestroy()
    }
    companion object {
        const val PAGE = "profile.page"
        private val DEFAULT_YEARS = listOf("1st Year", "2nd Year", "3rd Year", "4th Year")
        private val DEFAULT_INTERESTS = listOf(
            "Academic", "Arts & Culture", "Campus Media", "Community Service",
            "Leadership", "Sports", "Tech & Innovation"
        )
        private fun defaultProgramsByCollege(policy: RegistrationPolicy?): Map<String, List<String>> {
            val fromPolicy = policy?.programsByCollege.orEmpty()
            if (fromPolicy.isNotEmpty()) return fromPolicy
            val flat = policy?.programs.orEmpty()
            if (flat.isNotEmpty()) return mapOf("Campus Programs" to flat)
            return CampusPrograms.byDepartment
        }
        private fun findCollege(course: String, map: Map<String, List<String>>): String {
            val target = course.trim()
            if (target.isBlank()) return ""
            return map.entries.firstOrNull { (_, programs) ->
                programs.any { it.equals(target, ignoreCase = true) }
            }?.key.orEmpty()
        }
        private fun splitLegacyName(fullName: String): Triple<String, String, String> {
            val words = fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            return when (words.size) {
                0 -> Triple("", "", "")
                1 -> Triple(words[0], "", "")
                2 -> Triple(words[0], "", words[1])
                else -> Triple(words.first(), words.subList(1, words.size - 1).joinToString(" "), words.last())
            }
        }
        private fun joinFullName(first: String, middle: String, last: String): String =
            listOf(first.trim(), middle.trim(), last.trim()).filter { it.isNotBlank() }.joinToString(" ")
        private fun splitTokens(raw: String): List<String> =
            raw.split(Regex("[,\\n]+")).map { it.trim() }.filter { it.isNotBlank() }
        private fun toggleInterestToken(raw: String, tag: String): String {
            val current = splitTokens(raw).toMutableList()
            val idx = current.indexOfFirst { it.equals(tag, ignoreCase = true) }
            if (idx >= 0) current.removeAt(idx) else current.add(tag)
            return current.joinToString(", ")
        }
        fun intent(context: Context, page: StudentProfilePage): Intent = Intent(context, StudentProfilePageActivity::class.java)
            .putExtra(PAGE, page.name).also { StudentStandaloneNavigation.mark(it, "profile") }
    }
}
