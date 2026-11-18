package com.example.kayara

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.AccountAccess
import com.example.kayara.data.DatabaseException
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.deleteRegistrationAvatar
import com.example.kayara.data.uploadRegistrationAvatar
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * [stage] is the server-owned phase; [step] is the screen inside it. [reviewing] means the screen was
 * opened from Review's Edit link, so Continue and Back return to Review.
 */
data class RegistrationUiState(val stage: RegistrationState = RegistrationState.NotStarted, val loading: Boolean = true,
    val busy: Boolean = false, val error: String? = null, val access: AccountAccess? = null, val success: Boolean = false,
    val retryLoad: Boolean = false, val photoUploadFailed: Boolean = false,
    val step: RegistrationStep = RegistrationStep.resolve(stage, null), val reviewing: Boolean = false)

class RegistrationModel(application: Application) : AndroidViewModel(application) {
    val state = MutableLiveData(RegistrationUiState())
    var policy: RegistrationPolicy? = null; private set
    /** Photo chosen on the Photo screen; it uploads when the student continues from that screen. */
    var photoUri: Uri? = null; private set
    /** Public URL of the uploaded photo; complete_registration attaches it to the profile. */
    var avatarUrl: String? = null; private set
    private var uploadedFrom: Uri? = null
    var firstName = ""
    /** Profile the server accepted most recently (the values Review shows), or null before the first save. */
    var savedProfile: Map<String, String>? = null; private set
    val interests = linkedSetOf<String>()
    val notifications = linkedMapOf("announcements" to true, "events" to true, "updates" to true, "activities" to true)
    private val auth = SupabaseAuth.getInstance()
    private val db = SupabaseDatabase.getInstance()
    private val drafts = application.getSharedPreferences("registration_drafts", Context.MODE_PRIVATE)
    private var loaded = false
    private var loading = false
    private var acceptLoadResults = true
    private val account get() = auth.currentUser?.uid ?: "anonymous"
    private val draftKey get() = "profile.$account"
    private val stepKey get() = "step.$account"
    private val choicesKey get() = "choices.$account"

    fun draft(): JSONObject = runCatching { JSONObject(drafts.getString(draftKey, "{}")!!) }.getOrDefault(JSONObject())
    fun saveDraft(fields: Map<String, String>) {
        val safe = fields.filterKeys { it == "email" || it in RegistrationFields.profile }
        val merged = draft()
        safe.forEach { (key, value) -> merged.put(key, value) }
        drafts.edit().putString(draftKey, merged.toString()).apply()
    }
    /** Draft values for the profile screens, with the Student ID taken from the verified email when the email fixes it. */
    fun profileDraft(): MutableMap<String, String> {
        val draft = draft()
        val values = RegistrationFields.profile.associateWith { draft.optString(it) }.toMutableMap()
        studentIdFromEmail()?.let { values["studentId"] = it }
        return values
    }
    fun studentIdFromEmail(): String? = auth.currentUser?.email?.let { policy?.studentIdFromEmail(it) }
    val email: String get() = auth.currentUser?.email.orEmpty()

    fun load(force: Boolean = false) {
        if (loading || state.value?.busy == true || (loaded && !force)) return
        loading = true
        state.value = state.value!!.copy(loading = true, error = null, retryLoad = false)
        db.registrationConfig().addOnSuccessListener { config ->
            if (!acceptLoadResults) return@addOnSuccessListener
            policy = try { RegistrationPolicy.fromJson(config) } catch (_: Exception) {
                finishLoad(null, "Registration settings are unavailable. Please contact campus support.")
                return@addOnSuccessListener
            }
            restoreChoices()
            if (auth.currentUser == null) finishLoad(null)
            else auth.reloadUser().continueWithTask { refreshed ->
                if (!refreshed.isSuccessful) throw refreshed.exception ?: IllegalStateException()
                db.accountAccess()
            }.addOnSuccessListener { access ->
                if (!acceptLoadResults) return@addOnSuccessListener
                // Existing authorized accounts retain access. New accounts must meet campus policy for every provider.
                val current = auth.currentUser
                if (current == null) {
                    finishLoad(null, "Your session changed. Sign in again to continue.")
                } else if (!access.coordinator && !access.onboardingComplete && policy!!.emailError(current.email) != null) {
                    auth.signOut(); auth.abandonVerification()
                    finishLoad(null, "Use a university Google account or register with your university email.")
                } else if (!access.coordinator && !access.onboardingComplete && access.profileComplete) loadSavedProfile(access)
                else finishLoad(access)
            }.addOnFailureListener { finishLoad(null, safeError(it)) }
        }.addOnFailureListener { error ->
            val message = if (error is DatabaseException && (error.code == DatabaseException.Code.INVALID_ARGUMENT || error.serverCode == "PGRST202"))
                "Registration setup is not available yet. Please contact campus support."
            else "Unable to load registration settings. Check your connection and retry."
            finishLoad(null, message)
        }
    }
    /** A resumed session past the required screens reads the accepted profile back, so Review shows server truth. */
    private fun loadSavedProfile(access: AccountAccess) {
        val uid = auth.currentUser?.uid ?: run { finishLoad(null, "Your session changed. Sign in again to continue."); return }
        db.collection("users").document(uid).get().addOnSuccessListener { document ->
            if (!acceptLoadResults) return@addOnSuccessListener
            val profile = RegistrationFields.profile.associateWith { document.getString(it).orEmpty() }
            savedProfile = profile
            firstName = profile["firstName"].orEmpty()
            saveDraft(profile)
            finishLoad(access)
        }.addOnFailureListener { if (acceptLoadResults) finishLoad(null, "Unable to load your saved profile. Check your connection and retry.") }
    }
    private fun finishLoad(access: AccountAccess?, error: String? = null) {
        if (!acceptLoadResults) return
        loading = false; loaded = error == null
        val stage = RegistrationRouter.resolve(auth.currentUser != null,
            auth.currentUser?.isEmailVerified == true, auth.verificationEmail != null, access)
        val step = RegistrationStep.resolve(stage, savedStep())
        state.value = RegistrationUiState(stage, loading = false, error = error, access = access, retryLoad = error != null, step = step)
    }

    private fun savedStep(): RegistrationStep? = drafts.getString(stepKey, null)?.let { name -> RegistrationStep.entries.firstOrNull { it.name == name } }
    /** Moves to another screen of the current phase. The server phase never changes here. */
    fun goTo(step: RegistrationStep, reviewing: Boolean = false) {
        val current = state.value ?: return
        if (current.busy) return
        val target = RegistrationStep.resolve(current.stage, step)
        if (target in RegistrationStep.profile || target in RegistrationStep.personalization)
            drafts.edit().putString(stepKey, target.name).apply()
        state.value = current.copy(step = target, reviewing = reviewing && target != RegistrationStep.REVIEW, error = null, photoUploadFailed = false)
    }
    /** Returns false when there is no earlier screen in this phase (the Activity decides how to leave). */
    fun back(): Boolean {
        val current = state.value ?: return false
        if (current.busy) return true
        if (current.reviewing) {
            // Edits abandoned with Back are reset to what the server accepted, so Review never disagrees with the form.
            savedProfile?.let(::saveDraft)
            goTo(RegistrationStep.REVIEW); return true
        }
        val previous = RegistrationStep.previous(current.step) ?: return false
        goTo(previous)
        return true
    }

    /** About you validates its own fields; the profile is saved when Studies continues (or straight away when editing from Review). */
    fun continueAbout(fields: Map<String, String>) {
        val config = policy ?: return
        if (state.value?.busy == true) return
        saveDraft(fields)
        if (config.stepErrors(RegistrationStep.ABOUT, fields, email).isNotEmpty()) { report("Complete the highlighted details."); return }
        val current = state.value ?: return
        if (current.reviewing && savedProfile != null) saveProfile(profileDraft() + fields.filterKeys { it in RegistrationFields.about }, RegistrationStep.REVIEW)
        else goTo(RegistrationStep.STUDIES)
    }
    fun continueStudies(fields: Map<String, String>) {
        val next = if (state.value?.reviewing == true) RegistrationStep.REVIEW else RegistrationStep.PHOTO
        saveProfile(profileDraft() + fields.filterKeys { it in RegistrationFields.studies }, next)
    }

    fun saveProfile(fields: Map<String, String>, next: RegistrationStep = RegistrationStep.PHOTO) {
        val user = auth.currentUser ?: run { report("Your session expired. Sign in again to continue."); return }
        if (state.value?.busy == true || !user.isEmailVerified) return
        val config = policy ?: return
        val values = RegistrationFields.profile.associateWith { fields[it].orEmpty().trim() }.toMutableMap()
        config.studentIdFromEmail(user.email)?.let { values["studentId"] = it }
        saveDraft(values)
        val errors = config.setupErrors(values, user.email)
        if (errors.isNotEmpty()) {
            val aboutMissing = errors.keys.any { it in RegistrationFields.about }
            if (aboutMissing && state.value?.step != RegistrationStep.ABOUT) goTo(RegistrationStep.ABOUT, state.value?.reviewing == true)
            report(if (aboutMissing) "Complete the highlighted details." else "Complete the highlighted student information.")
            return
        }
        busy()
        val ref = db.collection("users").document(user.uid)
        val payload = values + mapOf("uid" to user.uid, "email" to user.email,
            "fullName" to listOf(values["firstName"], values["middleName"], values["lastName"]).filter { !it.isNullOrBlank() }.joinToString(" "))
        ref.get().continueWithTask { existing ->
            if (!existing.isSuccessful) throw existing.exception ?: IllegalStateException()
            if (existing.result.exists()) ref.update(payload)
            else ref.create(payload + mapOf("role" to "student", "username" to user.email, "createdAt" to System.currentTimeMillis()))
        }.continueWithTask { saved ->
            if (!saved.isSuccessful) throw saved.exception ?: IllegalStateException()
            db.accountAccess()
        }.addOnSuccessListener { access ->
            if (!acceptLoadResults) return@addOnSuccessListener
            val stage = RegistrationRouter.resolve(true, true, false, access)
            if (stage == RegistrationState.OnboardingComplete) { finishLoad(access); return@addOnSuccessListener }
            if (stage != RegistrationState.Personalization) {
                report("Your student details couldn't be confirmed. Check them and try again."); return@addOnSuccessListener
            }
            savedProfile = values
            firstName = values["firstName"].orEmpty()
            drafts.edit().putString(stepKey, next.name).apply()
            state.value = RegistrationUiState(stage, loading = false, access = access, step = next)
        }.addOnFailureListener { if (acceptLoadResults) report(safeError(it)) }
    }

    /** True when the chosen photo has not been uploaded yet (a new pick, or one changed from Review). */
    private val photoPending get() = photoUri != null && (photoUri != uploadedFrom || avatarUrl == null)
    /** Uploads the chosen photo once; a replaced upload is deleted (best effort). Failure offers Retry or Continue without photo. */
    private fun uploadPhoto(then: () -> Unit) {
        val uri = photoUri
        if (uri == null || !photoPending) { then(); return }
        busy()
        db.uploadRegistrationAvatar(getApplication(), uri).addOnSuccessListener { url ->
            if (!acceptLoadResults) return@addOnSuccessListener
            val replaced = avatarUrl
            avatarUrl = url; uploadedFrom = uri
            saveChoices()
            replaced?.takeIf { it != url }?.let { old -> db.deleteRegistrationAvatar(old) }
            idle(); then()
        }.addOnFailureListener {
            if (!acceptLoadResults) return@addOnFailureListener
            state.value = state.value!!.copy(busy = false, error = getApplication<Application>().getString(R.string.signup_photo_failed), photoUploadFailed = true)
        }
    }
    /** Photo screen Continue: uploads a newly chosen photo, then moves on. No photo simply moves on. */
    fun continuePhoto() {
        val current = state.value ?: return
        if (current.busy) return
        val next = if (current.reviewing) RegistrationStep.REVIEW else RegistrationStep.INTERESTS
        uploadPhoto { goTo(next) }
    }
    fun choosePhoto(uri: Uri) {
        photoUri = uri
        state.value = state.value?.copy(error = null, photoUploadFailed = false)
    }
    /** Removes the chosen photo; an already uploaded copy is deleted (best effort) and never attached. */
    fun removePhoto() {
        avatarUrl?.let { db.deleteRegistrationAvatar(it) }
        photoUri = null; avatarUrl = null; uploadedFrom = null
        saveChoices()
        state.value = state.value?.copy(error = null, photoUploadFailed = false)
    }
    /** Upload failure recovery on Photo and Review: continue with the default avatar. */
    fun continueWithoutPhoto() {
        if (state.value?.busy == true) return
        removePhoto()
        if (state.value?.step == RegistrationStep.REVIEW) complete() else continuePhoto()
    }
    /** The photo Review and Welcome show: the local pick, or the uploaded copy after a restart. */
    val photo: Any? get() = photoUri ?: avatarUrl

    fun toggleInterest(label: String, selected: Boolean) {
        if (selected) interests.add(label) else interests.remove(label)
        saveChoices()
    }
    fun setNotification(key: String, enabled: Boolean) {
        if (key !in notifications) return
        notifications[key] = enabled
        saveChoices()
    }
    private fun saveChoices() {
        val value = JSONObject().put("interests", JSONArray(interests.toList()))
            .put("notifications", JSONObject(notifications as Map<*, *>))
        avatarUrl?.let { value.put("avatarUrl", it) }
        drafts.edit().putString(choicesKey, value.toString()).apply()
    }
    /** Interests, notification choices and an uploaded photo survive process death; only campus-listed interests return. */
    private fun restoreChoices() {
        val saved = runCatching { JSONObject(drafts.getString(choicesKey, "{}")!!) }.getOrNull() ?: return
        val allowed = policy?.interests.orEmpty()
        saved.optJSONArray("interests")?.let { list ->
            if (interests.isEmpty()) (0 until list.length()).map(list::optString).filter { it in allowed }.forEach { interests.add(it) }
        }
        saved.optJSONObject("notifications")?.let { values ->
            notifications.keys.toList().forEach { key -> if (values.has(key)) notifications[key] = values.optBoolean(key, true) }
        }
        if (avatarUrl == null) avatarUrl = saved.optString("avatarUrl").takeIf { it.startsWith("https://") }
    }

    /** Finish setup: a pending photo uploads first; the server then checks the profile, choices and photo ownership. */
    fun complete() {
        if (state.value?.busy == true) return
        uploadPhoto(::submitCompletion)
    }
    private fun submitCompletion() {
        if (state.value?.busy == true) return
        firstName = savedProfile?.get("firstName").orEmpty().ifBlank { firstName.ifBlank { draft().optString("firstName") } }
        val preferences = JSONObject().put("interests", JSONArray(interests.toList()))
            .put("notifications", JSONObject(notifications as Map<*, *>))
        val photo = avatarUrl
        photo?.let { preferences.put("avatarUrl", it) }
        busy()
        db.completeRegistration(preferences).addOnSuccessListener { access ->
            if (!acceptLoadResults) return@addOnSuccessListener
            if (!access.onboardingComplete) { report("Finish your required student information first."); return@addOnSuccessListener }
            drafts.edit().remove(draftKey).remove(stepKey).remove(choicesKey).apply()
            auth.clearRegistrationDraft()
            File(getApplication<Application>().cacheDir, RegistrationPhotos.DIRECTORY).deleteRecursively()
            state.value = RegistrationUiState(RegistrationState.OnboardingComplete, loading = false, access = access, success = true, step = RegistrationStep.DONE)
        }.addOnFailureListener { error ->
            if (!acceptLoadResults) return@addOnFailureListener
            // The server refuses a photo it cannot verify as this student's upload; offer to finish without it.
            if (photo != null && error is DatabaseException && error.code == DatabaseException.Code.PERMISSION_DENIED)
                state.value = state.value!!.copy(busy = false, error = getApplication<Application>().getString(R.string.signup_photo_attach_failed), photoUploadFailed = true)
            else report(safeError(error))
        }
    }

    fun create(email: String, password: String, confirmation: String) {
        val config = policy ?: return
        if (state.value?.busy == true) return
        val error = config.emailError(email) ?: config.passwordError(password, confirmation)
        if (error != null) { report(error); return }
        busy()
        // Supabase may return an indistinguishable signup response for an existing email.
        // Never interpret that as ownership or overwrite credentials.
        auth.createUserWithEmailAndPassword(email.trim(), password, emptyMap()).addOnSuccessListener {
            state.value = RegistrationUiState(RegistrationState.AwaitingEmailVerification, loading = false)
        }.addOnFailureListener { report(safeError(it)) }
    }
    fun report(error: String) { state.value = state.value!!.copy(loading = false, busy = false, error = error, retryLoad = false) }
    fun busy() { state.value = state.value!!.copy(busy = true, error = null, photoUploadFailed = false) }
    fun idle() { state.value = state.value!!.copy(busy = false) }
    private fun safeError(error: Exception): String = when {
        error is com.example.kayara.auth.SupabaseAccountExistsException -> "If you already have an account, sign in or use Forgot password. Otherwise check your email for a verification code."
        error is DatabaseException && error.serverCode == "23505" -> "This Student ID is already linked to another account. Check your details or contact campus support."
        error is DatabaseException && error.code == DatabaseException.Code.PERMISSION_DENIED -> "Your details could not be accepted. Check your university email and Student ID, then retry."
        authenticationProblem(error) == AuthProblem.WEAK_PASSWORD -> "Choose a stronger password that meets the requirements below."
        authenticationProblem(error) == AuthProblem.RATE_LIMITED -> "Too many requests. Wait a moment before trying again."
        authenticationProblem(error) == AuthProblem.EMAIL_UNAVAILABLE -> "Email registration is temporarily unavailable. Please try again later."
        else -> "Unable to save your progress. Check your connection and try again. If your session expired, sign in again."
    }
    override fun onCleared() { acceptLoadResults = false; super.onCleared() }
}

/** Camera captures live in the app cache under this folder and are shared with the camera app through a FileProvider. */
object RegistrationPhotos {
    const val DIRECTORY = "registration-photos"
    fun authority(context: Context) = "${context.packageName}.registrationphotos"
}
