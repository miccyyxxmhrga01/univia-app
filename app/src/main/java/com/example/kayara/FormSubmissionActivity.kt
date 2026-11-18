package com.example.kayara

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import com.example.kayara.CoordinatorKit as K
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DatabaseException
import com.example.kayara.data.SupabaseDatabase
import org.json.JSONArray
import org.json.JSONObject

/**
 * Applicants complete an organization's published membership form here. Answers and files are
 * validated against that exact version by the server, which also applies every membership rule.
 */
class FormSubmissionActivity : AppCompatActivity() {
    companion object {
        private const val EXTRA_ORG = "submission.organizationId"
        private const val EXTRA_KIND="submission.kind"
        private const val EXTRA_ORG_NAME = "submission.organizationName"
        private const val MAX_FILE_BYTES = 25L * 1024 * 1024
        fun openCampus(activity:AppCompatActivity,kind:String,organizationId:String="",organizationName:String="",fallback:()->Unit){
            SupabaseDatabase.getInstance().forms(JSONObject().put("command","campus_form").put("kind",kind).put("organizationId",organizationId))
                .addOnSuccessListener(activity){reply->
                    if(reply.optJSONObject("form")!=null){activity.startActivity(Intent(activity,FormSubmissionActivity::class.java).putExtras(activity.intent).putExtra(EXTRA_KIND,kind).putExtra(EXTRA_ORG,organizationId).putExtra(EXTRA_ORG_NAME,organizationName));activity.finish()}
                    else fallback()
                }.addOnFailureListener(activity){fallback()}
        }
        fun membership(c: Context, organizationId: String, organizationName: String) =
            Intent(c, FormSubmissionActivity::class.java).putExtra(EXTRA_ORG, organizationId).putExtra(EXTRA_ORG_NAME, organizationName)
    }

    private val campusKind by lazy {intent.getStringExtra(EXTRA_KIND).orEmpty()}
    private val registration get()=campusKind=="organization_registration"
    private var campusYear=""
    private var organizationDescription=""
    private var nameInput:EditText?=null
    private var descriptionInput:EditText?=null

    private data class PickedFile(val uri: Uri, val name: String)

    private val organizationId by lazy { intent.getStringExtra(EXTRA_ORG).orEmpty() }
    private var organizationName = ""
    private lateinit var body: LinearLayout
    private lateinit var scroll: NestedScrollView
    private var uid = ""
    private var requested = false

    private var loading = true
    private var loadError: String? = null
    private var unavailable: String? = null
    private var existing: JSONObject? = null
    private var schema = FormSchema()
    private var definitionId = ""
    private var version = 0
    private var formTitle = ""
    private var formDescription = ""

    private var session: FormRenderer.Session? = null
    private var noteInput: EditText? = null
    private var submitButton: TextView? = null
    private val picked = mutableMapOf<String, PickedFile>()
    private val kept = mutableMapOf<String, JSONObject>()
    private val uploaded = mutableMapOf<String, Pair<Uri, JSONObject>>()
    private var pendingDocument: FormDocument? = null
    private var busy = false
    private var draftAnswers:JSONObject?=null
    private var draftNote:String?=null
    private var restoredState:Bundle?=null
    private fun captureDraft(){nameInput?.let {organizationName=it.text.toString()};descriptionInput?.let {organizationDescription=it.text.toString()};session?.let {draftAnswers=it.draftJson()};noteInput?.let {draftNote=it.text.toString()}}
    override fun onSaveInstanceState(state:Bundle){
        captureDraft();state.putString("uid",uid);state.putString("draft",draftAnswers?.toString());state.putString("note",draftNote)
        state.putString("organizationName",organizationName);state.putString("organizationDescription",organizationDescription);state.putString("definition",definitionId);state.putString("schema",schema.toJson().toString())
        state.putInt("version",version)
        state.putString("pending",pendingDocument?.id)
        state.putString("picked",JSONObject().apply {picked.forEach {(id,f)->put(id,JSONObject().put("uri",f.uri.toString()).put("name",f.name))}}.toString())
        state.putString("uploaded",JSONObject().apply {uploaded.forEach {(id,f)->put(id,JSONObject().put("uri",f.first.toString()).put("file",f.second))}}.toString())
        super.onSaveInstanceState(state)
    }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val document = pendingDocument
        pendingDocument = null
        if (uri != null && document != null) accept(document, uri)
    }

    override fun onCreate(saved: Bundle?) {
        // Unfinished answers, note and chosen files survive the app closing (see SessionRestore);
        // load() still reconciles them with the server's current form version.
        val state = SessionRestore.state(this, saved)
        super.onCreate(state)
        uid = SupabaseAuth.getInstance().currentUser?.uid.orEmpty()
        if(state?.getString("uid")==uid){
            restoredState=state
            draftAnswers=state.getString("draft")?.let(::JSONObject);draftNote=state.getString("note")
            schema=FormSchema.fromJson(state.getString("schema")?.let(::JSONObject))
            pendingDocument=schema.documents.firstOrNull {it.id==state.getString("pending")}
        }
        organizationName = state?.getString("organizationName") ?: intent.getStringExtra(EXTRA_ORG_NAME).orEmpty()
        organizationDescription=state?.getString("organizationDescription").orEmpty()
        scroll = NestedScrollView(this).apply { isFillViewport = true; background = StudentBackdropDrawable(resources, true) }
        val frame = FrameLayout(this)
        body = CoordinatorUi.column(this).apply {
            setPadding(CoordinatorUi.dp(context, 14), CoordinatorUi.dp(context, 8), CoordinatorUi.dp(context, 14), CoordinatorUi.dp(context, 48))
        }
        frame.addView(body, FrameLayout.LayoutParams(minOf(resources.displayMetrics.widthPixels, CoordinatorUi.dp(this, 840)), -2, Gravity.CENTER_HORIZONTAL))
        scroll.addView(frame)
        setContentView(scroll)
        onBackPressedDispatcher.addCallback(this) { leave() }
        render()
        AccountAccessGuard.attach(this) { access ->
            if (access.hasProfile && !requested) { requested = true; load() }
            access.hasProfile
        }
        UniviaInsets.apply(this)
    }

    private fun active() = !isFinishing && !isDestroyed && SupabaseAuth.getInstance().currentUser?.uid == uid
    private fun notice(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun note(text: String, size: Float = 12f) = CoordinatorUi.add(body, FormRenderer.secondary(this, text, size), 8)

    private fun leave() {
        if (busy) { notice("Please wait until your application finishes sending."); return }
        val started = session?.draftJson()?.length() ?: 0
        if (started > 0 || picked.isNotEmpty() || !noteInput?.text.isNullOrBlank()) AlertDialog.Builder(this).setTitle("Leave this application?")
            .setMessage("Your answers and chosen files on this screen will be lost.").setNegativeButton("Stay", null)
            .setPositiveButton("Leave") { _, _ -> finish() }.show()
        else finish()
    }

    private fun load() {
        captureDraft();loading = true; loadError = null; render()
        SupabaseDatabase.getInstance().forms(JSONObject().put("command",if(campusKind.isBlank())"membership_form" else "campus_form").put("kind",campusKind).put("organizationId", organizationId))
            .addOnSuccessListener(this) { reply ->
                if (!active()) return@addOnSuccessListener
                loading = false
                if(!registration)organizationName = reply.optString("organizationName").ifBlank { organizationName }
                campusYear=reply.optString("academicYear")
                unavailable = if (reply.isNull("unavailable")) null else reply.optString("unavailable")
                existing = if (reply.isNull("existing")) null else reply.optJSONObject("existing")
                if(registration&&organizationName.isBlank()){organizationName=existing?.optString("organizationName").orEmpty();organizationDescription=existing?.optString("organizationDescription").orEmpty()}
                val form = if (reply.isNull("form")) null else reply.optJSONObject("form")
                if (form == null) {
                    unavailable = unavailable ?: "This organization no longer uses an online application form. Go back and apply again."
                } else {
                    val previousDefinition=restoredState?.getString("definition") ?: definitionId
                    val previousVersion=restoredState?.getInt("version") ?: version
                    val previousGoogleUrl=schema.googleFormUrl
                    definitionId = form.optString("definitionId"); version = form.optInt("version")
                    formTitle = form.optString("title"); formDescription = form.optString("description")
                    schema = FormSchema.fromJson(form.optJSONObject("schema"))
                    if(previousDefinition!=definitionId||previousVersion!=version||previousGoogleUrl!=schema.googleFormUrl)
                        draftAnswers?.remove(GoogleForms.CONFIRMATION_ID)
                    keepPreviousFiles()
                    restoredState?.let {saved->
                        if(saved.getString("definition")==definitionId){
                            val chosen=JSONObject(saved.getString("picked")?:"{}")
                            chosen.keys().forEach {id-> val f=chosen.getJSONObject(id);val req=schema.documents.firstOrNull {it.id==id}
                                if(req!=null&&FormFiles.accepts(req,f.optString("name")))picked.putIfAbsent(id,PickedFile(Uri.parse(f.getString("uri")),f.getString("name")))}
                            val sent=JSONObject(saved.getString("uploaded")?:"{}")
                            sent.keys().forEach {id->if(id in picked){val f=sent.getJSONObject(id);uploaded[id]=Uri.parse(f.getString("uri")) to f.getJSONObject("file")}}
                        }
                    };restoredState=null
                }
                render()
            }.addOnFailureListener(this) {
                if (!active()) return@addOnFailureListener
                loading = false; loadError = it.message ?: "The application couldn't load."; render()
            }
    }

    /** On a revision, files already submitted for the same requirement can be kept. */
    private fun keepPreviousFiles() {
        kept.clear()
        picked.keys.retainAll(schema.documents.filter {d->picked[d.id]?.let {FormFiles.accepts(d,it.name)}==true}.map {it.id}.toSet())
        uploaded.keys.retainAll(picked.keys)
        val previous = existing ?: return
        if (previous.optJSONObject("form")?.optString("definitionId") != definitionId) return
        val documents = previous.optJSONArray("documents") ?: return
        for (i in 0 until documents.length()) {
            val file = documents.optJSONObject(i) ?: continue
            val requirement = schema.documents.firstOrNull { it.id == file.optString("requirementId") } ?: continue
            if ((file.optString("url").startsWith("https://") || PrivateFiles.isPrivate(file.optString("url"))) && FormFiles.accepts(requirement, file.optString("fileName")))
                kept[requirement.id] = JSONObject().put("requirementId", requirement.id).put("fileName", file.optString("fileName")).put("url", file.optString("url"))
        }
    }

    private fun render() {
        captureDraft();body.removeAllViews(); session = null; noteInput = null; submitButton = null
        // Approved redesign (2026-11-14): kit header and states, an organization card on membership applications,
        // glass panels, secondary buttons inside the form and one primary Submit.
        val membershipForm = campusKind.isBlank() && !registration
        K.header(body, when { registration -> "Register organization"; campusKind.isNotBlank() -> "Organization renewal"; else -> "Apply to join" },
            when { membershipForm -> organizationName; campusYear.isNotBlank() -> "Academic year $campusYear"; else -> "" }, back = { leave() })
        if (loading) { K.loading(body, "Loading the application form…", 3, PageSkeletons.Kind.FORM); return }
        loadError?.let { error ->
            K.state(body, R.drawable.co_ic_wifi_off, "This couldn't load", error, "Try again" to { load() })
            return
        }
        unavailable?.let { reason ->
            K.state(body, R.drawable.co_ic_info, "You can't apply right now", reason, "Back" to { finish() })
            return
        }
        if (membershipForm) {
            val card = K.card(body)
            val code = organizationName.split(Regex("\\s+")).filter { it.isNotBlank() && it.lowercase() !in setOf("of", "and", "the", "&") }
                .take(3).joinToString("") { it.take(1) }.uppercase().ifBlank { "ORG" }
            K.identity(card, K.monogram(this, code, K.orgColor(organizationId), 48), organizationName.ifBlank { "Organization" }, "Membership application · version $version")
            K.note(card, "Your answers and files go to the President of ${organizationName.ifBlank { "this organization" }}. You're notified when they decide.", gap = 0)
        }
        if(registration){
            K.section(body,"Organization details")
            nameInput=OrganizationWorkspaceScreens.field(body,android.view.View.generateViewId(),"Organization name (required)",value=organizationName)
            descriptionInput=OrganizationWorkspaceScreens.field(body,android.view.View.generateViewId(),"Organization description (required)",true,organizationDescription).apply {filters=arrayOf(android.text.InputFilter.LengthFilter(5000))}
        }
        val previous = existing
        val status = previous?.optString("status").orEmpty()
        val feedback = previous?.optString("feedback").orEmpty()
        if (status in setOf("revision", "rejected") && feedback.isNotBlank()) {
            K.note(body, "${if (status == "revision") "Requested changes" else "Previous decision"}: $feedback", warn = true)
        }
        val reuse = previous?.optJSONObject("form")?.optString("definitionId") == definitionId
        val initial=draftAnswers ?: if(reuse)previous?.optJSONObject("answers")?.let {JSONObject(it.toString()).apply {
            if(schema.googleFormUrl.isNotBlank())remove(GoogleForms.CONFIRMATION_ID)
        }} else null
        val renderer = FormRenderer.render(body, formTitle, formDescription, schema, preview = false,
            initial = initial) { document -> pick(document) }
        session = renderer
        kept.forEach { (id, file) -> renderer.showFile(id, "Current file: ${file.optString("fileName")}. Choose a new file to replace it.") }
        picked.forEach { (id, file) -> renderer.showFile(id, "Selected: ${file.name}") }

        restyleKit(body)
        K.section(body, if(campusKind.isBlank())"Message to the organization" else "Message to the Coordinator", K.secondary(this, "Optional", 11f))
        noteInput = FormRenderer.textInput(this, FormFieldType.PARAGRAPH).apply {
            hint = "Anything else the reviewer should know"; contentDescription = if(campusKind.isBlank())"Message to the organization" else "Message to the Coordinator"
            filters = arrayOf(android.text.InputFilter.LengthFilter(2000))
            setText(draftNote ?: if(reuse)previous?.optString("note").orEmpty() else "")
            background = K.surface(context, CoordinatorSurface.RECESSED, 16f)
        }.also { CoordinatorUi.add(body, it, 14) }
        submitButton = K.button(this, submitLabel(), K.Style.PRIMARY, R.drawable.co_ic_check) { submit() }
            .also { CoordinatorUi.add(body, it, 8) }
        K.fine(body, if (membershipForm) "You can't edit answers after sending. The President can send it back for changes."
            else "Version $version of this form. Your answers are checked against this version when you submit.")
    }

    private fun submitLabel() = if (existing?.optString("status") == "revision") "Resubmit application" else "Submit application"

    /** Brings the shared form renderer's panels and buttons onto the redesign kit (glass panels, recessed inputs, raised buttons). */
    private fun restyleKit(view: android.view.View) {
        val background = view.background
        when {
            view is EditText -> view.background = K.surface(this, CoordinatorSurface.RECESSED, 16f)
            view is TextView && view.isClickable && (background is android.graphics.drawable.GradientDrawable || background is StudentHomeSurface) -> {
                view.background = K.surface(this, CoordinatorSurface.RAISED, 24f); view.setTextColor(getColor(R.color.co_violet))
            }
            view is LinearLayout && background is StudentHomeSurface -> {
                view.background = K.surface(this, CoordinatorSurface.GLASS, 20f)
                view.setPadding(K.dp(this, 16), K.dp(this, 14), K.dp(this, 16), K.dp(this, 14))
            }
        }
        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) restyleKit(view.getChildAt(i))
    }

    private fun pick(document: FormDocument) {
        if (busy) return
        val types = FormFiles.mimeTypes(document.formats)
        if (types.isEmpty()) { notice("This requirement has no accepted file types."); return }
        pendingDocument = document
        runCatching { picker.launch(types) }.onFailure { pendingDocument = null; notice("No app on this phone can choose files.") }
    }

    private fun accept(document: FormDocument, uri: Uri) {
        // Keep read access so a chosen file still uploads after the app is closed and reopened.
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        var displayName = ""; var size = -1L
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { displayName = cursor.getString(it).orEmpty() }
                    cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let { size = cursor.getLong(it) }
                }
            }
        }
        val name = FormFiles.normalizedName(displayName, contentResolver.getType(uri))
        when {
            size > MAX_FILE_BYTES -> notice("Choose a file smaller than 25 MB.")
            !FormFiles.accepts(document, name) -> notice("\"${document.title}\" accepts only ${FormFiles.describe(document.formats)} files.")
            else -> {
                runCatching {contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                picked[document.id] = PickedFile(uri, name); kept.remove(document.id)
                session?.showFile(document.id, "Selected: $name")
            }
        }
    }

    private fun setSubmitting(label: String?) {
        fun enable(view:android.view.View){
            if(view is android.view.ViewGroup)for(i in 0 until view.childCount)enable(view.getChildAt(i))
            if(view.isClickable||view is EditText)view.isEnabled=label==null
        };enable(body)
        submitButton?.let { button ->
            button.text = label ?: submitLabel()
            button.isEnabled = label == null; button.alpha = if (label == null) 1f else .6f
        }
    }

    private fun submit() {
        val form = session ?: return
        if (busy) return
        if(registration&&(nameInput?.text.toString().trim().length !in 2..150 || descriptionInput?.text.isNullOrBlank())){
            nameInput?.error="Enter a name (2?150 characters) and description.";nameInput?.requestFocus();return
        }
        val problems = form.problems().map { "Answer: $it" } +
            schema.documents.filter { it.required && it.id !in picked && it.id !in kept }.map { "Attach: ${it.title}" }
        if (problems.isNotEmpty()) {
            AlertDialog.Builder(this).setTitle("Complete the application").setMessage(problems.joinToString("\n") { "• $it" })
                .setPositiveButton("Review") {_,_->form.focusFirstProblem()}.show()
            return
        }
        AlertDialog.Builder(this).setTitle("Submit your application?")
            .setMessage((if(schema.googleFormUrl.isNotBlank())"The President will check your Google Form response before approving membership.\n\n" else "")+
                "${if(campusKind.isBlank())organizationName.ifBlank {"The organization"} else "The Coordinator"} will review your answers and files. You can't edit them while the application is pending.")
            .setNegativeButton("Cancel", null).setPositiveButton("Submit") { _, _ ->
                if(busy)return@setPositiveButton
                captureDraft();busy = true
                setSubmitting("Preparing files?")
                upload(picked.entries.filter { uploaded[it.key]?.first != it.value.uri }.map { it.key to it.value }, 0)
            }.show()
    }

    /** Upload chosen files one at a time; files already uploaded for this screen are reused on retry. */
    private fun upload(queue: List<Pair<String, PickedFile>>, index: Int) {
        if (!active()) return
        if (index >= queue.size) { send(); return }
        setSubmitting("Uploading ${index + 1} of ${queue.size}…")
        val (requirementId, file) = queue[index]
        session?.showFile(requirementId,"Uploading: ${file.name}")
        val done: (String) -> Unit = { url ->
            if (active()) {
                uploaded[requirementId] = file.uri to JSONObject().put("requirementId", requirementId).put("fileName", file.name).put("url", url)
                session?.showFile(requirementId,"Uploaded: ${file.name}")
                upload(queue, index + 1)
            }
        }
        val failed: (String) -> Unit = { error ->
            if (active()) { busy = false; setSubmitting(null);session?.showFile(requirementId,"Upload failed. Selected file: ${file.name}");notice("Upload failed: $error") }
        }
        // Membership files use private storage. Campus registration/renewal files keep the existing
        // upload until the Coordinator PDF viewer and signing screen can open private references.
        if (campusKind.isBlank()) PrivateFiles.uploadMembershipFile(this, file.uri, organizationId, file.name, onSuccess = done, onError = failed)
        else uploadFileToCloudinary(file.uri, "kayara/${if (registration) "registrations" else "renewals/$organizationId"}/$uid", onSuccess = done, onError = failed)
    }

    private fun send() {
        val form = session ?: run { busy = false; return }
        setSubmitting("Submitting…")
        val documents = JSONArray()
        schema.documents.forEach { document ->
            (picked[document.id]?.let { uploaded[document.id]?.second } ?: kept[document.id])?.let { documents.put(it) }
        }
        val request = JSONObject().put("command",if(campusKind.isBlank())"submit_membership" else "submit_campus").put("kind",campusKind)
            .put("organizationName",nameInput?.text?.toString()?.trim().orEmpty()).put("organizationDescription",descriptionInput?.text?.toString()?.trim().orEmpty()).put("organizationId", organizationId)
            .put("definitionId", definitionId).put("version", version).put("answers", form.answersJson())
            .put("documents", documents).put("note", noteInput?.text?.toString()?.trim().orEmpty())
        SupabaseDatabase.getInstance().forms(request).addOnSuccessListener(this) {
            busy = false
            if (!active()) return@addOnSuccessListener
            notice(if(campusKind.isBlank())"Application sent to ${organizationName.ifBlank {"the organization"}}." else "Request sent to the Coordinator.")
            setResult(RESULT_OK); finish()
        }.addOnFailureListener(this) { error ->
            busy = false
            if (!active()) return@addOnFailureListener
            setSubmitting(null)
            if ((error as? DatabaseException)?.code == DatabaseException.Code.CONFLICT) {
                AlertDialog.Builder(this).setTitle("The form changed")
                    .setMessage(error.message ?: "This application form was updated. Review the latest version and submit again.")
                    .setPositiveButton("Reload Form") { _, _ -> load() }.setNegativeButton("Cancel", null).show()
            } else notice(error.message ?: "Your application couldn't be sent. Try again.")
        }
    }
}
