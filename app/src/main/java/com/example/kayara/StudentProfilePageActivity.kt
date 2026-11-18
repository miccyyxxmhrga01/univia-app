package com.example.kayara

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AlertDialog
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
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
    private var draft: Bundle? = null
    private var pendingImage: Uri? = null
    private var busy = false
    /** The Coordinator account can exist without a users/{uid} profile (it is not created at sign-up); the first save creates it. */
    private var profileMissing = false
    private val listeners = mutableListOf<ListenerRegistration>()
    private var membershipGeneration = 0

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
            val data = StudentProfileData(value("fullName"), value("studentId"), value("course"), value("yearLevel"),
                value("email").ifBlank { auth.currentUser?.email.orEmpty() }, value("contactNumber"), value("interest"), value("profileImageUrl"), value("gender"))
            profile = data
            render(data)
        }.addOnFailureListener(this) { if (active()) loadError() }
    }

    private fun loadError() = ui.message(getString(R.string.profile_load_error), ::loadProfile)
    private fun open(destination: StudentProfilePage) = startActivity(intent(this, destination))

    private fun render(data: StudentProfileData) {
        ui.clear()
        when (page) {
            StudentProfilePage.EDIT -> {
                ui.row(getString(R.string.profile_photo), getString(R.string.profile_photo_hint)) { open(StudentProfilePage.PHOTO) }
                ui.line(getString(R.string.profile_save_note))
                fun field(key: String, label: Int, value: String, id: Int, phone: Boolean = false) =
                    ui.field(key, label, draft?.getString(key) ?: value, id, phone)
                field("fullName", R.string.profile_full_name, data.name, R.id.profileEditName)
                if (!data.student) {
                    // Coordinator: name and contact number only (no course, year level or student details).
                    field("contactNumber", R.string.student_premium_contact, data.contact, R.id.profileEditContact, true)
                    ui.button(R.string.profile_save_changes, R.id.profilePageSave, action = ::saveProfile)
                    return
                }
                field("course", R.string.profile_course, data.course, R.id.profileEditCourse)
                field("yearLevel", R.string.student_premium_year, data.year, R.id.profileEditYear)
                // Gender is chosen from the same options as profile setup (a picker, not free text).
                field("gender", R.string.profile_gender, data.gender, View.generateViewId())
                ui.fields["gender"]?.apply {
                    isFocusable = false; isCursorVisible = false; isLongClickable = false
                    setOnClickListener {
                        val options = ProfileGender.options.toTypedArray()
                        AlertDialog.Builder(this@StudentProfilePageActivity).setTitle(R.string.profile_gender)
                            .setSingleChoiceItems(options, options.indexOf(text.toString())) { dialog, which -> setText(options[which]); dialog.dismiss() }
                            .setNegativeButton(android.R.string.cancel, null).show()
                    }
                }
                field("contactNumber", R.string.student_premium_contact, data.contact, R.id.profileEditContact, true)
                field("interest", R.string.profile_interests, data.interests, R.id.profileEditInterests)
                ui.button(R.string.profile_save_changes, R.id.profilePageSave, action = ::saveProfile)
            }
            StudentProfilePage.DETAILS -> {
                ui.identity(data)
                fun shown(value: String) = value.ifBlank { getString(R.string.student_premium_not_set) }
                ui.facts(listOf(getString(R.string.student_premium_email) to shown(data.email), getString(R.string.student_premium_contact) to shown(data.contact),
                    getString(R.string.student_premium_year) to shown(data.year), getString(R.string.profile_course) to shown(data.course),
                    getString(R.string.profile_gender) to shown(data.gender)))
                ui.button(R.string.profile_student_id, R.id.profileShowStudentId, secondary = true) { StudentAccountDialog.show(supportFragmentManager) }
                ui.button(R.string.profile_qr, R.id.profileOpenQr, secondary = true) { open(StudentProfilePage.QR) }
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
        val values = ui.fields.mapValues { it.value.text.toString().trim() }
        var invalid = false
        listOf("fullName", "course", "yearLevel").filter { it in ui.fields }.forEach { key ->
            if (values[key].isNullOrBlank()) { ui.fields[key]?.error = getString(R.string.profile_required); invalid = true }
        }
        if (invalid) return
        setBusy(true, R.string.profile_saving)
        // Existing owned-profile fields only. School ID and email keep their signup identity.
        userWrite(values).addOnSuccessListener {
            if (!active()) return@addOnSuccessListener
            if (profile?.student == false) values["fullName"]?.let(::renameOwnPosts)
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

    private fun renderQr(data: StudentProfileData) {
        ui.identity(data)
        val image = ui.preview()
        ui.line(getString(R.string.profile_qr_upload_note))
        fun generated() {
            if (data.studentId.isBlank()) { ui.message(getString(R.string.profile_qr_id_missing)); return }
            val side = (minOf(240, resources.configuration.screenWidthDp - 64) * ui.dp).toInt()
            image.setImageBitmap(StudentProfileQr.bitmap(data.name, data.studentId, getString(R.string.profile_campus), side))
            ui.message(getString(R.string.profile_qr_generated))
        }
        val store = StudentProfileQrStore(this, uid)
        store.uploaded()?.let { file -> Glide.with(this).load(file).signature(ObjectKey(file.lastModified())).into(image)
            ui.message(getString(R.string.profile_qr_uploaded)) } ?: generated()
        ui.button(R.string.profile_qr_generate, R.id.profileQrGenerate) {
            if (!busy) { store.useGenerated(); generated() }
        }.isEnabled = data.studentId.isNotBlank()
        ui.button(R.string.profile_qr_upload, R.id.profileQrUpload) { if (!busy) picker.launch(arrayOf("image/*")) }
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
                try { check(active()); StudentProfileQrStore(this, uid).import(bitmap) } finally { bitmap.recycle() }
            }
            runOnUiThread {
                if (!active()) return@runOnUiThread
                pendingImage = null; setBusy(false)
                result.onSuccess { file ->
                    Glide.with(this).load(file).signature(ObjectKey(file.lastModified())).into(findViewById<ImageView>(R.id.profileQrPreview))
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
        outState.putBundle("profile.draft", Bundle().apply { ui.fields.forEach { (key, field) -> putString(key, field.text.toString()) } })
        outState.putString("profile.image", pendingImage?.toString())
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        membershipGeneration++; listeners.forEach(ListenerRegistration::remove); imageWorker.shutdownNow()
        super.onDestroy()
    }
    companion object {
        const val PAGE = "profile.page"
        fun intent(context: Context, page: StudentProfilePage): Intent = Intent(context, StudentProfilePageActivity::class.java)
            .putExtra(PAGE, page.name).also { StudentStandaloneNavigation.mark(it, "profile") }
    }
}
