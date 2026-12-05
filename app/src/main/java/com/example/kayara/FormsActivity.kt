package com.example.kayara

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.net.Uri
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K
import com.example.kayara.CoordinatorKit.Tone
import org.json.JSONObject
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Forms & Requirements. Coordinators configure campus processes (registration, renewal,
 * official submissions); an organization's President configures that organization's forms.
 * Every change is authorized again by the server, which also keeps published versions immutable.
 */
class FormsActivity : AppCompatActivity() {
    companion object {
        private const val EXTRA_ORG = "forms.organizationId"
        private const val EXTRA_ORG_NAME = "forms.organizationName"
        private const val EXTRA_GOOGLE_MEMBERSHIP = "forms.googleMembership"
        private const val EXTRA_REFERENCE = "forms.reference"
        /** [reference]: opened from an organization ("Campus forms & documents") rather than the Coordinator's "Forms & requirements". */
        fun campus(c: Context, reference: Boolean = false) = Intent(c, FormsActivity::class.java).apply { if (reference) putExtra(EXTRA_REFERENCE, true) }
        fun organization(c: Context, id: String, name: String) =
            Intent(c, FormsActivity::class.java).putExtra(EXTRA_ORG, id).putExtra(EXTRA_ORG_NAME, name)
        fun googleMembership(c: Context, id: String, name: String) =
            organization(c, id, name).putExtra(EXTRA_GOOGLE_MEMBERSHIP, true)
        private val POSITIONS = listOf("President", "Vice President", "Secretary", "Treasurer", "Auditor", "Public Information Officer", "Coordinator")
        private val FILTERS = listOf("All" to "", "Active" to "active", "Drafts" to "draft", "Inactive" to "inactive", "Archived" to "archived")
        private fun pillTone(status: String) = when (status) { "active" -> K.Pill.OK; "archived" -> K.Pill.OUTLINE; else -> K.Pill.MUTED }
    }

    private enum class Page { LIST, EDITOR, PREVIEW, VERSIONS }

    private val organizationId by lazy { intent.getStringExtra(EXTRA_ORG).orEmpty() }
    private val organizationName by lazy { intent.getStringExtra(EXTRA_ORG_NAME).orEmpty().ifBlank { "this organization" } }
    private val campus get() = organizationId.isBlank()
    private val googleEntry get() = !campus && intent.getBooleanExtra(EXTRA_GOOGLE_MEMBERSHIP, false)
    private val reference get() = campus && intent.getBooleanExtra(EXTRA_REFERENCE, false)
    /** Page title = the name of the entry that opened it (Membership form, Campus forms & documents, Forms & requirements). */
    private val listTitle get() = when { !campus -> "Membership form"; reference -> "Campus forms & documents"; else -> "Forms & requirements" }
    private lateinit var body: LinearLayout
    private lateinit var scroll: NestedScrollView
    private var uid = ""
    private var requested = false
    private var page = Page.LIST

    private var definitions: List<FormDefinition>? = null
    private var listError: String? = null
    private var mayEditScope = false
    private var filter = 0

    private var editing: FormDefinition? = null
    private var pendingDefinitionId=""
    private var editorLoading = false
    private var editorError: String? = null
    private var mayEdit = false
    private var versions = listOf<FormVersionInfo>()
    private var title = ""
    private var description = ""
    private var kind = ""
    private var schema = FormSchema()
    private var dirty = false
    private var busy = false
    private var documentsOnly = false
    private var googleFormEnabled = false
    private var pendingGoogleEntry = false
    private var googleAfterDefinition = false
    private var uploading = false
    private var uploadError: String? = null
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && active() && mayEdit && !busy) uploadResource(uri)
    }

    private var previewTitle = ""
    private var previewDescription = ""
    private var previewSchema = FormSchema()
    private var previewReturn = Page.EDITOR
    private var previewNote = ""
    private var recoveringEditor=false

    override fun onSaveInstanceState(state:Bundle){
        state.putString("pendingDefinition",pendingDefinitionId)
        state.putString("versions",org.json.JSONArray(versions.map {v->JSONObject().put("version",v.version).put("title",v.title).put("publishedAt",v.publishedAt).put("publishedByName",v.publishedBy)}).toString())
        state.putString("uid",uid);state.putString("page",page.name);state.putInt("filter",filter)
        state.putString("title",title);state.putString("description",description);state.putString("kind",kind)
        state.putString("schema",schema.toJson().toString());state.putBoolean("dirty",dirty)
        state.putBoolean("documentsOnly", documentsOnly);state.putBoolean("uploadInterrupted", busy)
        state.putBoolean("googleFormEnabled",googleFormEnabled)
        state.putBoolean("pendingGoogleEntry",pendingGoogleEntry);state.putBoolean("googleAfterDefinition",googleAfterDefinition)
        editing?.let {f->state.putString("editing",JSONObject().put("id",f.id).put("scope",if(f.campus)"campus" else "organization").put("organizationId",f.organizationId)
            .put("kind",f.kind).put("title",f.title).put("description",f.description).put("status",f.status).put("currentVersion",f.currentVersion)
            .put("updatedAt",f.updatedAt).put("hasUnpublishedChanges",f.hasUnpublishedChanges).put("draft",f.draft?.toJson()).toString())}
        state.putString("previewTitle",previewTitle);state.putString("previewDescription",previewDescription);state.putString("previewSchema",previewSchema.toJson().toString())
        state.putString("previewNote",previewNote);state.putString("previewReturn",previewReturn.name)
        super.onSaveInstanceState(state)
    }

    override fun onCreate(saved: Bundle?) {
        val state = SessionRestore.state(this, saved) // Unsaved form-builder edits survive a restart.
        super.onCreate(state)
        uid = SupabaseAuth.getInstance().currentUser?.uid.orEmpty()
        pendingGoogleEntry = if (state?.getString("uid") == uid) state.getBoolean("pendingGoogleEntry") else googleEntry
        googleAfterDefinition = state?.takeIf { it.getString("uid") == uid }?.getBoolean("googleAfterDefinition") ?: false
        if(state?.getString("uid")==uid){
            page=runCatching {Page.valueOf(state.getString("page").orEmpty())}.getOrDefault(Page.LIST)
            pendingDefinitionId=state.getString("pendingDefinition").orEmpty()
            val savedVersions=org.json.JSONArray(state.getString("versions")?:"[]")
            versions=(0 until savedVersions.length()).map {FormVersionInfo.fromJson(savedVersions.getJSONObject(it))}
            filter=state.getInt("filter");title=state.getString("title").orEmpty();description=state.getString("description").orEmpty();kind=state.getString("kind").orEmpty()
            schema=FormSchema.fromJson(state.getString("schema")?.let(::JSONObject));dirty=state.getBoolean("dirty")
            documentsOnly=state.getBoolean("documentsOnly")
            googleFormEnabled=state.getBoolean("googleFormEnabled")
            if(state.getBoolean("uploadInterrupted"))uploadError="An operation was interrupted. Review your draft and try again."
            editing=state.getString("editing")?.let {FormDefinition.fromJson(JSONObject(it))}
            previewTitle=state.getString("previewTitle").orEmpty();previewDescription=state.getString("previewDescription").orEmpty()
            previewSchema=FormSchema.fromJson(state.getString("previewSchema")?.let(::JSONObject));previewNote=state.getString("previewNote").orEmpty()
            previewReturn=runCatching {Page.valueOf(state.getString("previewReturn").orEmpty())}.getOrDefault(Page.EDITOR)
            recoveringEditor=page!=Page.LIST
        }
        scroll = NestedScrollView(this).apply { isFillViewport = true; background = UniviaGlass.AuraDrawable(resources) }
        val frame = FrameLayout(this)
        val width = minOf(resources.displayMetrics.widthPixels, CoordinatorUi.dp(this, 840))
        body = CoordinatorUi.column(this).apply {
            setPadding(CoordinatorUi.dp(context, 14), CoordinatorUi.dp(context, 8), CoordinatorUi.dp(context, 14), CoordinatorUi.dp(context, 48))
        }
        frame.addView(body, FrameLayout.LayoutParams(width, -2, Gravity.CENTER_HORIZONTAL))
        scroll.addView(frame)
        setContentView(scroll)
        onBackPressedDispatcher.addCallback(this) { back() }
        render()
        AccountAccessGuard.attach(this) { access ->
            val allowed = if (campus) access.coordinator || access.organizations.isNotEmpty() else access.coordinator || access.organizations.any { it.id == organizationId }
            if (allowed && !requested) { requested = true; loadList() }
            allowed
        }
        UniviaInsets.apply(this)
    }

    private fun active() = !isFinishing && !isDestroyed && SupabaseAuth.getInstance().currentUser?.uid == uid
    private fun notice(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun request(command: String) = JSONObject().put("command", command)
    private fun note(text: String, size: Float = 12f, gap: Int = 8) = K.add(body, K.secondary(this, text, size), gap)
    /** A section's add action: violet label with a plus, 44dp tall. */
    private fun addLink(label: String, click: () -> Unit) = K.text(this, label, 13f, 1, getColor(R.color.co_violet)).apply {
        minHeight = K.dp(context, 44); gravity = Gravity.CENTER_VERTICAL; setPadding(K.dp(context, 8), 0, K.dp(context, 4), 0)
        val plus = getDrawable(R.drawable.co_ic_plus)?.mutate()?.apply { setTint(getColor(R.color.co_violet)); setBounds(0, 0, K.dp(context, 16), K.dp(context, 16)) }
        setCompoundDrawablesRelative(plus, null, null, null); compoundDrawablePadding = K.dp(context, 4)
        isClickable = true; isFocusable = true; setOnClickListener { click() }; CoordinatorUi.interactive(this, 12)
    }
    private fun disabledWhileBusy(button: TextView) = button.apply { isEnabled = !busy; alpha = if (isEnabled) 1f else .55f }

    // ---------------------------------------------------------------- navigation

    private fun show(next: Page) { page = next; render(); scroll.scrollTo(0, 0) }

    private fun back() {
        if (busy) return
        fun leaveEditor() { if (googleEntry) finish() else { show(Page.LIST); loadList() } }
        when (page) {
            Page.PREVIEW -> show(previewReturn)
            Page.VERSIONS -> show(Page.EDITOR)
            Page.EDITOR -> if (dirty) AlertDialog.Builder(this).setTitle("Discard unsaved changes?")
                .setMessage("Your edits to this draft have not been saved.").setNegativeButton("Keep editing", null)
                .setPositiveButton("Discard") { _, _ -> dirty = false; leaveEditor() }.show()
                else leaveEditor()
            Page.LIST -> finish()
        }
    }

    private fun render() {
        K.cancelSkeleton(body)
        body.removeAllViews()
        when (page) {
            Page.LIST -> renderList()
            Page.EDITOR -> renderEditor()
            Page.PREVIEW -> renderPreview()
            Page.VERSIONS -> renderVersions()
        }
        K.revealIfWasLoading(body)
    }

    /** Rebuild the editor while keeping the reader's place. */
    private fun refresh() { val y = scroll.scrollY; render(); scroll.post { scroll.scrollTo(0, y) } }

    // ---------------------------------------------------------------- list

    private fun loadList() {
        listError = null
        SupabaseDatabase.getInstance().forms(request("list").apply { if (!campus) put("organizationId", organizationId) })
            .addOnSuccessListener(this) { reply ->
                if (!active()) return@addOnSuccessListener
                mayEditScope = reply.optBoolean("mayEdit")
                val rows = reply.optJSONArray("definitions")
                definitions = if (rows == null) emptyList() else (0 until rows.length()).map { FormDefinition.fromJson(rows.getJSONObject(it)) }
                if(pendingGoogleEntry){
                    pendingGoogleEntry=false
                    if(mayEditScope)openGoogleMembership() else {render();notice("Only this organization's authorized management can change its membership form.")}
                }
                else if(recoveringEditor){mayEdit=mayEditScope;recoveringEditor=false;if(pendingDefinitionId.isNotBlank())openDefinition(pendingDefinitionId,googleAfterDefinition) else render()}
                else if (page == Page.LIST) render()
            }.addOnFailureListener(this) {
                if (!active()) return@addOnFailureListener
                listError = it.message ?: "Forms couldn't load."
                if (page == Page.LIST) render()
            }
    }

    private fun renderList() {
        // Approved Coordinator redesign ("Forms & requirements"), shared by the President's membership and campus views.
        K.header(body, listTitle, when {
            !campus -> "What students answer and upload when they apply to $organizationName. Applicants only see the active published version."
            reference -> "Forms, templates and requirements the Coordinator publishes for registration, renewal and official submissions."
            else -> "Configure registration, renewal and submission requirements. Organizations always see the active published version."
        }, back = { back() })
        val list = definitions
        val error = listError
        when {
            list == null && error != null -> K.state(body, R.drawable.co_ic_wifi_off, "Forms couldn't load", error, "Try again" to { listError = null; render(); loadList() })
            list == null -> K.loading(body, "Loading forms…", 4, PageSkeletons.Kind.LIST)
            else -> {
                if (mayEditScope) {
                    val create = K.group(body, 18)
                    K.row(create, K.tile(this, R.drawable.co_ic_plus, Tone.VIOLET), "Create new form",
                        if (campus) "Questions, required documents and signatures" else "Questions and file uploads in Univia") { openNew() }
                    if (campus) K.row(create, K.tile(this, R.drawable.co_ic_paperclip, Tone.BLUE), "Upload documents", "Publish templates and reference files") { openNew(true); pickResource() }
                    else K.row(create, K.tile(this, R.drawable.co_ic_external, Tone.GREEN), "Add Google Form", "Use your own Google Form for membership applications") { openGoogleMembership() }
                }
                if (list.isEmpty()) {
                    K.state(body, R.drawable.co_ic_clipboard, "No forms yet", when {
                        mayEditScope && campus -> "Create a form to define what organizations submit for registration, renewal and official documents."
                        mayEditScope -> "Create a form, or add your Google Form, so students can apply to $organizationName."
                        campus -> "The Coordinator hasn't published any campus forms yet."
                        else -> "No active forms are published yet."
                    })
                } else {
                    // Filters only when there is something to filter, with counts like every other list.
                    K.chips(body, FILTERS.map { (label, status) -> label to list.count { status.isBlank() || it.status == status } }, filter) { filter = it; render() }
                    val status = FILTERS[filter].second
                    val shown = list.filter { status.isBlank() || it.status == status }
                    if (shown.isEmpty()) K.state(body, R.drawable.co_ic_inbox, "Nothing in this view", "Try another filter.", "Show all" to { filter = 0; render() })
                    else {
                        K.add(body, K.secondary(this, "${shown.size} ${if (shown.size == 1) "form" else "forms"}", 12f), 8)
                        val group = K.group(body)
                        shown.forEach { form ->
                            val details = K.joinMeta(form.kindLabel,
                                if (form.currentVersion > 0) "Version ${form.currentVersion}" else "Not published",
                                if (form.currentVersion > 0 && form.hasUnpublishedChanges && form.status != "archived") "Unpublished changes" else "")
                            K.row(group, K.tile(this, R.drawable.co_ic_clipboard, if (form.status == "active") Tone.VIOLET else Tone.SLATE), form.title, details,
                                K.pill(this, form.statusLabel, pillTone(form.status))) { openDefinition(form.id) }
                        }
                    }
                }
                if (!mayEditScope) K.note(body, if (campus) "Only the Coordinator can change campus forms."
                    else "Only this organization's President can change its forms.")
            }
        }
    }

    // ---------------------------------------------------------------- editor

    private fun openGoogleMembership() {
        if (!mayEditScope || campus || busy) return
        val existing = GoogleForms.existingMembership(definitions.orEmpty(), organizationId)
        if (existing == null) openNew(google = true) else openDefinition(existing.id, google = true)
    }

    private fun openNew(documents: Boolean = false, google: Boolean = false) {
        editing = null; mayEdit = mayEditScope; versions = emptyList(); editorError = null; editorLoading = false
        pendingDefinitionId="";googleAfterDefinition=false;documentsOnly=documents;uploadError=null
        title = ""; description = ""; kind = if(google)"membership" else ""
        googleFormEnabled=google
        schema = FormSchema(settings = FormSettings(requiresCoordinatorApproval = campus),processLabel=if(google)"Membership Application" else ""); dirty = false
        show(Page.EDITOR)
    }

    private fun openDefinition(id: String, google: Boolean = false) {
        googleAfterDefinition = google
        pendingDefinitionId=id
        editing = null; editorLoading = true; editorError = null; dirty = false
        show(Page.EDITOR)
        loadDefinition(id)
    }

    private fun loadDefinition(id: String) {
        SupabaseDatabase.getInstance().forms(request("get").put("id", id)).addOnSuccessListener(this) { reply ->
            if (!active()) return@addOnSuccessListener
            val definition = FormDefinition.fromJson(reply.getJSONObject("definition"))
            pendingDefinitionId=""
            editing = definition; mayEdit = reply.optBoolean("mayEdit")
            val rows = reply.optJSONArray("versions")
            versions = if (rows == null) emptyList() else (0 until rows.length()).map { FormVersionInfo.fromJson(rows.getJSONObject(it)) }
            title = definition.title; description = definition.description; kind = definition.kind
            val draft=definition.draft ?: FormSchema()
            schema = draft.copy(processLabel=draft.processLabel.ifBlank {FormProcessKind.label(definition.kind,campus)}); dirty = false; editorLoading = false
            documentsOnly=schema.resources.isNotEmpty()&&schema.fields.isEmpty()&&schema.documents.isEmpty()
            googleFormEnabled=schema.googleFormUrl.isNotBlank()
            if(googleAfterDefinition && mayEdit && !campus && definition.organizationId==organizationId && kind=="membership" && definition.status!="archived"){
                googleFormEnabled=true
                if(schema.googleFormUrl.isBlank())dirty=true
            }
            googleAfterDefinition=false
            if (page == Page.EDITOR || page == Page.VERSIONS) render()
        }.addOnFailureListener(this) {
            if (!active()) return@addOnFailureListener
            editorLoading = false; editorError = it.message ?: "This form couldn't load."
            if (page == Page.EDITOR) render()
        }
    }

    private fun renderEditor() {
        val form = editing
        K.header(body, if (form == null && !editorLoading) if (googleFormEnabled) "Google Form application" else if (documentsOnly) "Upload documents" else "New form"
            else form?.title?.ifBlank { null } ?: "Form", back = { back() })
        if (editorLoading) { K.loading(body, "Loading form…", 4, PageSkeletons.Kind.FORM); return }
        editorError?.let { error ->
            K.state(body, R.drawable.co_ic_wifi_off, "This form couldn't load", error, "Back to forms" to { show(Page.LIST); loadList() })
            return
        }
        val readOnly = !mayEdit || form?.status == "archived"
        val version = form?.currentVersion ?: 0
        val status = form?.status ?: "draft"

        // Status card: what applicants see now, and what to do next.
        val card = K.column(this).apply { background = K.surface(this@FormsActivity, CoordinatorSurface.GLASS, 20f); setPadding(K.dp(context, 14), K.dp(context, 12), K.dp(context, 14), K.dp(context, 14)) }
        card.addView(K.hRow(this).apply {
            addView(K.tile(context, if (googleFormEnabled) R.drawable.co_ic_external else R.drawable.co_ic_clipboard, if (status == "active") Tone.VIOLET else Tone.SLATE))
            addView(K.column(context).apply {
                addView(K.text(context, if (version > 0) "Version $version is published" else "Not published yet", 14f, 1, getColor(R.color.co_deep)))
                if (schema.processLabel.isNotBlank()) addView(K.secondary(context, schema.processLabel, 12f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(context, 2) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = K.dp(context, 12) })
            addView(K.pill(context, FormRules.statusLabel(status), pillTone(status)), LinearLayout.LayoutParams(-2, -2).apply { marginStart = K.dp(context, 8) })
        })
        val guidance = when {
            !mayEdit -> if (campus) "Only the Coordinator can change campus forms." else "Only this organization's President can change its forms."
            form?.status == "archived" -> "This form is archived. Restore it to make changes."
            dirty -> "You have unsaved changes."
            form != null && version > 0 && form.hasUnpublishedChanges -> "The draft has changes that applicants won't see until you publish a new version."
            version > 0 -> "Editing creates a draft. Applicants keep using version $version until you publish."
            else -> "Save your draft, preview it, then publish to make it available."
        }
        card.addView(K.secondary(this, guidance, 12f).apply { if (dirty) setTextColor(0xFF9A3412.toInt()) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(this@FormsActivity, 10) })
        K.add(body, card, 18)

        K.section(body, "Details")
        textField("Form title", title, readOnly, maxLength = 120, example = if (campus) "e.g. Organization Renewal 2026–2027" else "e.g. Membership Application 2026–2027") { title = it }
        label("Process type")
        val processText=schema.processLabel
        if (readOnly || version > 0 || googleFormEnabled) K.add(body, K.text(this, processText.ifBlank { "—" }, 13f), 12)
        else {
            val suggestions=(FormProcessKind.forScope(campus).map {it.label}+definitions.orEmpty().map {it.kindLabel})
                .distinctBy {it.lowercase(Locale.ROOT)}.take(50)
            K.add(body,FormRenderer.processTypeInput(this,processText,suggestions) { value ->
                schema=schema.copy(processLabel=value);kind=FormProcessKind.resolve(value,campus);dirty=true
            },4)
            note("Choose a suggestion or type another process name.",11f,12)
        }
        textField("Description (optional)", description, readOnly, multiLine = true, maxLength = 2000, example = "What this form is for") { description = it }
        textField("Instructions for applicants (optional)", schema.instructions, readOnly, multiLine = true, maxLength = 4000, example = "What applicants should prepare before they start") {
            schema = schema.copy(instructions = it)
        }

        if(!campus&&(kind in listOf("","membership")||googleFormEnabled)){
            K.section(body,"How students apply")
            if(!readOnly)K.segmented(body,listOf("In-app form","Google Form"),if(googleFormEnabled)1 else 0){index->
                if(!busy){
                    googleFormEnabled=index==1
                    if(googleFormEnabled){kind="membership";schema=schema.copy(processLabel="Membership Application")}
                    else schema=schema.withGoogleForm("")
                    dirty=true;refresh()
                }
            }
            else K.add(body,K.text(this,if(googleFormEnabled)"Google Form" else "In-app form",13f),12)
            if(googleFormEnabled){
                K.note(body,"Create your questions, required answers and uploads in Google Forms. Include university email and Student ID to match responses with applicants.")
                K.add(body,K.button(this,"Open Google Forms",K.Style.SECONDARY,R.drawable.co_ic_external) {openUrl(this,GoogleForms.HOME)},14)
                textField("Published Google Form link",schema.googleFormUrl,readOnly,maxLength=2048,uri=true,example="https://forms.gle/…") {schema=schema.withGoogleForm(it)}
                if(!readOnly)note("In Google Forms, publish the form, set responder access, then copy its responder link. Test it below to check students can open it.",11f,10)
                K.add(body,K.button(this,"Test the link",K.Style.SECONDARY,R.drawable.co_ic_external) {
                    val error=GoogleForms.error(schema.googleFormUrl)
                    if(error==null)openUrl(this,schema.googleFormUrl.trim()) else notice(error)
                },12)
                K.note(body,"Students return to Univia to send a pending membership request. Check their response in Google Forms before approving. Questions below are optional additions in Univia.")
            }
        }

        if(campus){
            K.section(body,"Templates & reference documents (${schema.resources.size})",if(readOnly)null else addLink("Upload") {pickResource()})
            if(documentsOnly)note("Upload blank forms or reference files for organizations to download. Files become available after you publish.",11f,10)
            uploadError?.let {K.note(body,it,warn=true)}
            if(busy)note(if(uploading)"Uploading document…" else "Please wait while the current operation finishes…",11f,10)
            if(schema.resources.isEmpty()&&!documentsOnly)note("No templates yet.",12f,14)
            else if(schema.resources.isNotEmpty()){
                val files=K.group(body)
                schema.resources.forEachIndexed {index,file->
                    K.row(files,K.tile(this,R.drawable.co_ic_file,Tone.BLUE),file.fileName,"Open or download",
                        if(readOnly)null else K.iconButton(this,R.drawable.co_ic_trash,"Remove ${file.fileName}",raised=false) {
                            if(!busy){schema=schema.copy(resources=schema.resources.filterIndexed {i,_->i!=index});dirty=true;refresh()}
                        }) {PrivateFiles.open(this,file.url)}
                }
            }
        }

        K.section(body, "Availability & review")
        val availability = K.group(body)
        dateRow(availability, "Opens on", schema.settings.opensAt, readOnly) { schema = schema.copy(settings = schema.settings.copy(opensAt = it)) }
        dateRow(availability, "Deadline", schema.settings.deadline, readOnly) { schema = schema.copy(settings = schema.settings.copy(deadline = it)) }
        toggle(availability, R.drawable.co_ic_refresh, "Allow revision requests", "Reviewers can return a submission for corrections instead of rejecting it.",
            schema.settings.allowRevisions, readOnly) { schema = schema.copy(settings = schema.settings.copy(allowRevisions = it)) }
        if (!campus) toggle(availability, R.drawable.co_ic_shield, "Also requires Coordinator approval", "After the President approves, the Coordinator gives the final decision.",
            schema.settings.requiresCoordinatorApproval, readOnly) { schema = schema.copy(settings = schema.settings.copy(requiresCoordinatorApproval = it)) }

        K.section(body, "Questions (${schema.fields.size})", if (readOnly) null else addLink("Add question") { chooseFieldType() })
        if (schema.fields.isEmpty()) note(if (readOnly) "No questions." else "No questions yet. Add what applicants should answer.", 12f, 14)
        else {
            val questions = K.group(body)
            schema.fields.forEachIndexed { index, field ->
                K.row(questions, K.tile(this, R.drawable.co_ic_help, Tone.SLATE), field.label, K.joinMeta(field.type.label, if (field.required) "Required" else "Optional"),
                    click = if (readOnly || (googleFormEnabled&&field.id==GoogleForms.CONFIRMATION_ID)) null else ({ editField(index, field.type) }))
            }
        }

        K.section(body, "Required documents (${schema.documents.size})", if (readOnly) null else addLink("Add document") { editDocument(null) })
        if (schema.documents.isEmpty()) note(if (readOnly) "No document requirements." else "No document requirements yet. Add the files applicants must upload.", 12f, 14)
        else {
            val documents = K.group(body)
            schema.documents.forEachIndexed { index, document ->
                val details = K.joinMeta(document.formats.joinToString(", ") { it.uppercase(Locale.US) }, if (document.required) "Required" else "Optional",
                    if (document.signatories.isEmpty()) "" else "Signed by ${document.signatories.joinToString(", ")}")
                K.row(documents, K.tile(this, R.drawable.co_ic_file, Tone.VIOLET), document.title, details, click = if (readOnly) null else ({ editDocument(index) }))
            }
        }

        // Actions: Save draft and Preview side by side, then the one primary action, Publish.
        val preview = { previewTitle = title; previewDescription = description; previewSchema = schema; previewReturn = Page.EDITOR
            previewNote = "Preview of the current draft. Nothing you enter here is saved."; show(Page.PREVIEW) }
        if (!readOnly) {
            val row = K.hRow(this)
            val saveButton = disabledWhileBusy(K.button(this, if (busy) if (uploading) "Uploading…" else "Saving…" else "Save draft", K.Style.SECONDARY) { save() })
            row.addView(saveButton, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(K.button(this, "Preview", K.Style.SECONDARY) { preview() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = K.dp(this@FormsActivity, 10) })
            K.add(body, row, 10)
            K.add(body, disabledWhileBusy(K.button(this, "Publish version ${version + 1}", K.Style.PRIMARY, R.drawable.co_ic_check) { publish() }), 16)
        } else K.add(body, K.button(this, "Preview as applicant", K.Style.SECONDARY) { preview() }, 16)
        if (mayEdit && form != null) when (form.status) {
            "active" -> K.add(body, K.button(this, "Deactivate", K.Style.DANGER) {
                changeStatus("inactive", "Deactivate this form?", "Applicants will no longer see it. Existing submissions are kept.")
            }, 10)
            "inactive" -> K.add(body, K.button(this, "Activate version ${form.currentVersion}", K.Style.SECONDARY) {
                changeStatus("active", "Activate this form?", "Applicants will use version ${form.currentVersion}.")
            }, 10)
            "archived" -> K.add(body, K.button(this, "Restore", K.Style.SECONDARY) {
                changeStatus("restore", "Restore this form?", "It returns as inactive so you can edit or activate it.")
            }, 10)
        }
        if (mayEdit && form != null && form.status != "archived") K.add(body, K.button(this, "Archive", K.Style.GHOST) {
            changeStatus("archived", "Archive this form?", "Archived forms are hidden and read-only. Published versions and submissions are kept.")
        }, 10)
        if (version > 0) K.row(K.group(body, 8), K.tile(this, R.drawable.co_ic_clock, Tone.SLATE), "Version history",
            "${versions.size} published ${if (versions.size == 1) "version" else "versions"}") { show(Page.VERSIONS) }
    }

    private fun label(text: String) = K.add(body, K.text(this, text, 12f, 1, getColor(R.color.co_ink)), 6)

    private fun textField(name: String, value: String, readOnly: Boolean, multiLine: Boolean = false, maxLength: Int, uri: Boolean = false, example: String = name, changed: (String) -> Unit) {
        label(name)
        if (readOnly) { K.add(body, K.text(this, value.ifBlank { "—" }, 13f), 12); return }
        K.add(body, FormRenderer.textInput(this, if (multiLine) FormFieldType.PARAGRAPH else FormFieldType.SHORT_TEXT).apply {
            if(uri)inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(value); hint = example; contentDescription = name
            filters = arrayOf(android.text.InputFilter.LengthFilter(maxLength))
            doAfterTextChanged { changed(it.toString()); dirty = true }
        }, 12)
    }

    private fun dateRow(group: LinearLayout, name: String, value: String, readOnly: Boolean, changed: (String) -> Unit) {
        val shown = if (value.isBlank()) "Not set" else FormRenderer.date(value)
        val lead = K.tile(this, R.drawable.co_ic_calendar, Tone.ORANGE)
        if (readOnly) { K.row(group, lead, name, shown); return }
        K.row(group, lead, name, shown) {
            val calendar = Calendar.getInstance()
            runCatching { java.time.LocalDate.parse(value) }.getOrNull()?.let { calendar.set(it.year, it.monthValue - 1, it.dayOfMonth) }
            DatePickerDialog(this, { _, year, month, day ->
                changed(String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)); dirty = true; refresh()
            }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).apply {
                if (value.isNotBlank()) setButton(DatePickerDialog.BUTTON_NEUTRAL, "Clear") { _, _ -> changed(""); dirty = true; refresh() }
            }.show()
        }.contentDescription = "$name: $shown. Change date"
    }

    private fun toggle(group: LinearLayout, icon: Int, name: String, detail: String, value: Boolean, readOnly: Boolean, changed: (Boolean) -> Unit) {
        K.row(group, K.tile(this, icon, Tone.VIOLET), name, detail, SwitchCompat(this).apply {
            isChecked = value; isEnabled = !readOnly; contentDescription = name; minimumHeight = K.dp(context, 48)
            // Same switch as Chat settings: violet when on, white when off (the default dark thumb looked "on" both ways).
            thumbTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(getColor(R.color.co_violet), android.graphics.Color.WHITE))
            trackTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(0x806D28D9.toInt(), 0xFFD9D2E4.toInt()))
            setOnCheckedChangeListener { _, checked -> changed(checked); dirty = true }
        })
    }

    // ---------------------------------------------------------------- question and document dialogs

    private fun chooseFieldType() {
        if (schema.fields.size >= 60) { notice("A form can have at most 60 questions."); return }
        K.menuSheet(this, "Question type", FormFieldType.entries.map { t ->
            Triple(R.drawable.co_ic_clipboard, t.label) { editField(null, t) }
        })
    }

    private fun dialogFrame(): Pair<ScrollView, LinearLayout> {
        val content = CoordinatorUi.column(this).apply {
            setPadding(CoordinatorUi.dp(context, 20), CoordinatorUi.dp(context, 4), CoordinatorUi.dp(context, 20), CoordinatorUi.dp(context, 8))
        }
        return ScrollView(this).apply { addView(content) } to content
    }

    private fun spaced(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = CoordinatorUi.dp(this@FormsActivity, top) }

    private fun dialogInput(parent: LinearLayout, name: String, value: String, type: FormFieldType = FormFieldType.SHORT_TEXT, maxLength: Int = 200) =
        FormRenderer.textInput(this, type).apply {
            parent.addView(CoordinatorUi.text(this@FormsActivity, name, 11f, true), spaced(8))
            setText(value); hint = name; contentDescription = name; filters = arrayOf(android.text.InputFilter.LengthFilter(maxLength))
            parent.addView(this, spaced(4))
        }

    private fun checkbox(parent: LinearLayout, text: String, checked: Boolean) = CheckBox(this).apply {
        this.text = text; isChecked = checked; textSize = 12f; minHeight = CoordinatorUi.dp(this@FormsActivity, 48); setTextColor(getColor(R.color.home_ink))
        parent.addView(this)
    }

    private fun errorText(parent: LinearLayout) = CoordinatorUi.text(this, "", 11f, true).apply {
        setTextColor(getColor(R.color.error)); visibility = View.GONE; parent.addView(this, spaced(8))
    }

    private fun reorderButtons(parent: LinearLayout): Pair<TextView, TextView> {
        val up = K.button(this, "Move up", K.Style.SECONDARY) {}
        val down = K.button(this, "Move down", K.Style.SECONDARY) {}
        parent.addView(LinearLayout(this).apply {
            addView(up, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = CoordinatorUi.dp(this@FormsActivity, 6) })
            addView(down, LinearLayout.LayoutParams(0, -2, 1f))
        }, spaced(12))
        return up to down
    }

    private fun <T> moved(list: List<T>, from: Int, to: Int): List<T>? {
        if (to !in list.indices) { notice("This item is already at the ${if (to < from) "top" else "bottom"}."); return null }
        return list.toMutableList().apply { add(to, removeAt(from)) }
    }

    private fun editField(index: Int?, type: FormFieldType) {
        val existing = index?.let { schema.fields[it] }
        val (frame, content) = dialogFrame()
        content.addView(FormRenderer.secondary(this, type.label, 11f))
        val label = dialogInput(content, if (type == FormFieldType.CONSENT) "Statement to acknowledge" else "Question", existing?.label.orEmpty())
        val help = dialogInput(content, "Help text (optional)", existing?.help.orEmpty(), maxLength = 500)
        val required = checkbox(content, "Required", existing?.required ?: true)
        val options = if (type.hasOptions) dialogInput(content, "Options (one per line)", existing?.options?.joinToString("\n").orEmpty(),
            FormFieldType.PARAGRAPH, 3200) else null
        val min = if (type == FormFieldType.NUMBER) dialogInput(content, "Minimum (optional)", existing?.min?.let { FormRenderer.plain(it) }.orEmpty(), FormFieldType.NUMBER, 20) else null
        val max = if (type == FormFieldType.NUMBER) dialogInput(content, "Maximum (optional)", existing?.max?.let { FormRenderer.plain(it) }.orEmpty(), FormFieldType.NUMBER, 20) else null
        val length = if (type == FormFieldType.SHORT_TEXT || type == FormFieldType.PARAGRAPH)
            dialogInput(content, "Character limit (optional)", existing?.maxLength?.toString().orEmpty(), FormFieldType.NUMBER, 4).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
            } else null
        val error = errorText(content)
        val reorder = if (index != null) reorderButtons(content) else null

        val dialog = AlertDialog.Builder(this).setTitle(if (existing == null) "Add question" else "Edit question").setView(frame)
            .setPositiveButton(if (existing == null) "Add" else "Done", null).setNegativeButton("Cancel", null)
            .apply { if (existing != null) setNeutralButton("Remove", null) }.create()
        fun apply(fields: List<FormField>) { schema = schema.copy(fields = fields); dirty = true; dialog.dismiss(); refresh() }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val minText = min?.text?.toString()?.trim().orEmpty(); val maxText = max?.text?.toString()?.trim().orEmpty()
                val field = FormField(existing?.id ?: FormRules.newId("question", schema.ids), type, label.text.toString().trim(),
                    help.text.toString().trim(), required.isChecked,
                    options?.text?.toString()?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                    minText.toDoubleOrNull(), maxText.toDoubleOrNull(), length?.text?.toString()?.trim()?.toIntOrNull())
                val problem = if ((minText.isNotEmpty() && field.min == null) || (maxText.isNotEmpty() && field.max == null))
                    "Number limits must be numbers." else FormRules.fieldError(field)
                if (problem != null) { error.text = problem; error.visibility = View.VISIBLE; return@setOnClickListener }
                apply(schema.fields.toMutableList().apply { if (index == null) add(field) else set(index, field) })
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                AlertDialog.Builder(this).setTitle("Remove this question?").setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove") { _, _ -> apply(schema.fields.filterIndexed { i, _ -> i != index }) }.show()
            }
            if (index != null && reorder != null) {
                reorder.first.setOnClickListener { moved(schema.fields, index, index - 1)?.let { apply(it) } }
                reorder.second.setOnClickListener { moved(schema.fields, index, index + 1)?.let { apply(it) } }
            }
        }
        dialog.show()
    }

    private fun editDocument(index: Int?) {
        if (index == null && schema.documents.size >= 30) { notice("A form can have at most 30 document requirements."); return }
        val existing = index?.let { schema.documents[it] }
        val (frame, content) = dialogFrame()
        val name = dialogInput(content, "Document title", existing?.title.orEmpty())
        val detail = dialogInput(content, "Description (optional)", existing?.description.orEmpty(), FormFieldType.PARAGRAPH, 500)
        val required = checkbox(content, "Required", existing?.required ?: true)
        content.addView(CoordinatorUi.text(this, "Accepted file formats", 11f, true), spaced(10))
        val chosenFormats = existing?.formats ?: listOf("pdf")
        val formats = FORM_FILE_FORMATS.chunked(3).flatMap { row ->
            val line = LinearLayout(this); content.addView(line)
            row.map { format ->
                CheckBox(this).apply {
                    text = format.uppercase(Locale.US); isChecked = format in chosenFormats; textSize = 12f
                    minHeight = CoordinatorUi.dp(this@FormsActivity, 48); setTextColor(getColor(R.color.home_ink))
                    line.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
                } to format
            }
        }
        content.addView(CoordinatorUi.text(this, "Required signatures", 11f, true), spaced(10))
        content.addView(FormRenderer.secondary(this, "Each selected position signs independently, in any order, with a drawn signature.", 10f))
        val chosenSigners = existing?.signatories.orEmpty()
        val positions = POSITIONS.map { position -> checkbox(content, position, chosenSigners.any { it.equals(position, true) }) to position }
        val others = dialogInput(content, "Other positions (comma separated, optional)",
            chosenSigners.filter { signer -> POSITIONS.none { it.equals(signer, true) } }.joinToString(", "), maxLength = 400)
        val error = errorText(content)
        val reorder = if (index != null) reorderButtons(content) else null

        val dialog = AlertDialog.Builder(this).setTitle(if (existing == null) "Add document requirement" else "Edit document requirement").setView(frame)
            .setPositiveButton(if (existing == null) "Add" else "Done", null).setNegativeButton("Cancel", null)
            .apply { if (existing != null) setNeutralButton("Remove", null) }.create()
        fun apply(documents: List<FormDocument>) { schema = schema.copy(documents = documents); dirty = true; dialog.dismiss(); refresh() }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val signers = positions.filter { it.first.isChecked }.map { it.second } +
                    others.text.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                val document = FormDocument(existing?.id ?: FormRules.newId("document", schema.ids), name.text.toString().trim(),
                    detail.text.toString().trim(), required.isChecked, formats.filter { it.first.isChecked }.map { it.second }, signers)
                val problem = FormRules.documentError(document)
                if (problem != null) { error.text = problem; error.visibility = View.VISIBLE; return@setOnClickListener }
                apply(schema.documents.toMutableList().apply { if (index == null) add(document) else set(index, document) })
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                AlertDialog.Builder(this).setTitle("Remove this document requirement?").setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove") { _, _ -> apply(schema.documents.filterIndexed { i, _ -> i != index }) }.show()
            }
            if (index != null && reorder != null) {
                reorder.first.setOnClickListener { moved(schema.documents, index, index - 1)?.let { apply(it) } }
                reorder.second.setOnClickListener { moved(schema.documents, index, index + 1)?.let { apply(it) } }
            }
        }
        dialog.show()
    }

    // ---------------------------------------------------------------- server actions

    private fun validDraft(): Boolean {
        val problem = FormRules.titleError(title) ?: FormRules.processError(schema.processLabel) ?:
            (if(googleFormEnabled)GoogleForms.error(schema.googleFormUrl) else null) ?: FormRules.schemaError(schema)
        if (problem != null) notice(problem)
        return problem == null
    }

    private fun pickResource(){
        if(busy||!campus||!mayEdit||editing?.status=="archived")return
        if(schema.resources.size>=10){notice("Attach at most 10 reference documents.");return}
        runCatching {filePicker.launch(FormFiles.mimeTypes(FORM_FILE_FORMATS))}
            .onFailure {notice("No app on this phone can choose files.")}
    }

    private fun uploadResource(uri:Uri){
        var name="";var size=-1L
        runCatching {contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use {cursor->
            if(cursor.moveToFirst()){
                cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf {it>=0}?.let {name=cursor.getString(it).orEmpty()}
                cursor.getColumnIndex(OpenableColumns.SIZE).takeIf {it>=0&&!cursor.isNull(it)}?.let {size=cursor.getLong(it)}
            }
        }}
        name=FormFiles.normalizedName(name,contentResolver.getType(uri))
        if(FormFiles.extension(name) !in FORM_FILE_FORMATS){notice("Choose a PDF, Office document, JPG, PNG or TXT file.");return}
        if(size>25L*1024*1024){notice("Choose a file smaller than 25 MB.");return}
        if(schema.resources.size>=10)return
        val fileName=name
        busy=true;uploading=true;uploadError=null;refresh()
        PrivateFiles.uploadCampusTemplate(this,uri,fileName,{ref->
            if(!active())return@uploadCampusTemplate
            busy=false;uploading=false;schema=schema.copy(resources=schema.resources+FormResource(fileName,ref));dirty=true
            if(title.isBlank())title=fileName.substringBeforeLast('.').replace('_',' ').take(120)
            refresh();notice("Document uploaded. Save and publish to share it.")
        },{message->
            if(active()){busy=false;uploading=false;uploadError=message;refresh()}
        })
    }

    private fun save(then: (() -> Unit)? = null) {
        if (busy || !validDraft()) return
        val form = editing
        val body = request("save_draft").put("title", title.trim()).put("description", description.trim()).put("kind", kind).put("draft", schema.toJson())
        if (form != null) body.put("id", form.id).put("updatedAt", form.updatedAt) else if (!campus) body.put("organizationId", organizationId)
        busy = true; refresh()
        SupabaseDatabase.getInstance().forms(body).addOnSuccessListener(this) { reply ->
            busy = false
            if (!active()) return@addOnSuccessListener
            val saved = FormDefinition.fromJson(reply.getJSONObject("definition"))
            editing = saved; dirty = false; schema = saved.draft ?: schema; title = saved.title; description = saved.description; kind = saved.kind
            if (then != null) then() else { notice("Draft saved."); refresh() }
        }.addOnFailureListener(this) {
            busy = false
            if (!active()) return@addOnFailureListener
            refresh(); notice(it.message ?: "The draft couldn't be saved. Try again.")
        }
    }

    private fun publish() {
        if (busy || !validDraft()) return
        val next = (editing?.currentVersion ?: 0) + 1
        AlertDialog.Builder(this).setTitle("Publish version $next?")
            .setMessage((if(googleFormEnabled)"Check that your Google Form is published and students have responder access. Its questions and responses are managed in Google Forms.\n\n" else "")+
                "New submissions will use this version immediately. Submitted applications keep their original version. Unsent drafts must be reviewed against the new version. Published versions cannot be edited.")
            .setNegativeButton("Cancel", null).setPositiveButton("Publish") { _, _ ->
                if (dirty || editing == null) save { publishSaved() } else publishSaved()
            }.show()
    }

    private fun publishSaved() {
        val form = editing ?: return
        busy = true; refresh()
        SupabaseDatabase.getInstance().forms(request("publish").put("id", form.id)).addOnSuccessListener(this) { reply ->
            busy = false
            if (!active()) return@addOnSuccessListener
            val published = FormDefinition.fromJson(reply.getJSONObject("definition"))
            notice("Version ${published.currentVersion} published.")
            loadDefinition(published.id)
        }.addOnFailureListener(this) {
            busy = false
            if (!active()) return@addOnFailureListener
            refresh(); notice(it.message ?: "The form couldn't be published. Try again.")
        }
    }

    private fun changeStatus(target: String, question: String, message: String) {
        val form = editing ?: return
        if (busy) return
        if (dirty) { notice("Save or discard your draft changes first."); return }
        AlertDialog.Builder(this).setTitle(question).setMessage(message).setNegativeButton("Cancel", null).setPositiveButton("Confirm") { _, _ ->
            busy = true; refresh()
            SupabaseDatabase.getInstance().forms(request("set_status").put("id", form.id).put("status", target)).addOnSuccessListener(this) {
                busy = false
                if (!active()) return@addOnSuccessListener
                notice("Form updated."); loadDefinition(form.id)
            }.addOnFailureListener(this) {
                busy = false
                if (!active()) return@addOnFailureListener
                refresh(); notice(it.message ?: "The form couldn't be updated. Try again.")
            }
        }.show()
    }

    // ---------------------------------------------------------------- preview and versions

    private fun renderPreview() {
        K.header(body, "Preview", previewNote, back = { back() })
        val session = FormRenderer.render(body, previewTitle, previewDescription, previewSchema, preview = true)
        if(previewSchema.fields.isEmpty()&&previewSchema.documents.isEmpty())return
        K.add(body, K.button(this, "Check required answers", K.Style.SECONDARY, R.drawable.co_ic_check) {
            val problems = session.problems()
            AlertDialog.Builder(this).setTitle(if (problems.isEmpty()) "All required answers are complete" else "Missing or invalid answers")
                .setMessage(if (problems.isEmpty()) "An applicant could continue to document uploads." else problems.joinToString("\n") { "• $it" })
                .setPositiveButton("OK", null).show()
        }, 16)
    }

    private fun renderVersions() {
        val form = editing
        K.header(body, "Version history", "Published versions never change. Submitted applications keep their original version. Unsent drafts must be reviewed against the latest published version.", back = { back() })
        if (form == null || versions.isEmpty()) { K.state(body, R.drawable.co_ic_clock, "No published versions yet", "Publish the draft to create version 1."); return }
        val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        val group = K.group(body)
        versions.forEach { version ->
            val details = K.joinMeta(version.title, "Published ${format.format(Date(version.publishedAt))}",
                version.publishedBy.takeIf { it.isNotBlank() }?.let { "by $it" }.orEmpty())
            K.row(group, K.tile(this, R.drawable.co_ic_clock, if (version.version == form.currentVersion) Tone.VIOLET else Tone.SLATE), "Version ${version.version}", details,
                if (version.version == form.currentVersion) K.pill(this, "Current", K.Pill.OK) else null) { openVersion(form.id, version.version) }
        }
    }

    private fun openVersion(id: String, version: Int) {
        if (busy) return
        busy = true
        K.loading(body, "Loading version $version…", rows = 3, kind = PageSkeletons.Kind.DETAIL)
        SupabaseDatabase.getInstance().forms(request("version").put("id", id).put("version", version)).addOnSuccessListener(this) { reply ->
            busy = false
            K.cancelSkeleton(body)
            if (!active()) return@addOnSuccessListener
            val published = reply.optJSONObject("form") ?: return@addOnSuccessListener
            previewTitle = published.optString("title"); previewDescription = published.optString("description")
            previewSchema = FormSchema.fromJson(published.optJSONObject("schema")); previewReturn = Page.VERSIONS
            previewNote = "Version $version as applicants received it. Published versions cannot be changed."
            show(Page.PREVIEW)
        }.addOnFailureListener(this) {
            busy = false
            K.cancelSkeleton(body)
            if (active()) { render(); notice(it.message ?: "This version couldn't load.") }
        }
    }
}
