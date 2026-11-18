package com.example.kayara

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import com.example.kayara.CoordinatorKit.Step
import com.example.kayara.CoordinatorKit.Style
import com.example.kayara.CoordinatorKit.Tone
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/**
 * A student requests a new organization (user decision 2026-11-13). The Coordinator approves or rejects it in
 * Requests; approval creates the organization and makes this student its President. Approved redesign layout:
 * a three-step explainer, recessed fields, one attach row per required document and inline errors.
 */
class OrganizationApplicationActivity : AppCompatActivity() {
    companion object {
        private const val EXTRA_ID = "organization.request.id"
        private const val EXTRA_NAME = "organization.request.name"
        private const val EXTRA_DESCRIPTION = "organization.request.description"
        /** Edit and resubmit a rejected request: the server accepts a refile of the student's own rejected record. */
        fun resubmit(c: Context, id: String, name: String, description: String) = Intent(c, OrganizationApplicationActivity::class.java)
            .putExtra(EXTRA_ID, id).putExtra(EXTRA_NAME, name).putExtra(EXTRA_DESCRIPTION, description)
    }
    private val model: OrganizationApplicationModel by viewModels()
    private lateinit var name: EditText
    private lateinit var description: EditText
    private lateinit var documents: LinearLayout
    private lateinit var counter: TextView
    private lateinit var status: TextView
    private lateinit var submit: AppCompatButton
    private var existingNames = emptySet<String>()
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val slot = model.selectedSlot
        model.uris[slot] = uri; model.names[slot] = displayName(uri); model.documents[slot] = null
        drawDocuments()
    }

    override fun onCreate(saved: Bundle?) {
        val state = SessionRestore.state(this, saved)
        super.onCreate(state)
        model.restore(state, com.example.kayara.auth.SupabaseAuth.getInstance().currentUser?.uid.orEmpty())
        val refile = intent.getStringExtra(EXTRA_ID).orEmpty()
        if (refile.isNotBlank() && !model.editing) { model.applicationId = refile; model.editing = true }
        setContentView(build(state == null))
        AccountAccessGuard.attach(this) { it.hasProfile }
        UniviaInsets.apply(this)
        drawDocuments()
        model.progress.observe(this) { progress ->
            status.visibility = if (progress.message.isBlank()) View.GONE else View.VISIBLE
            status.text = progress.message
            status.setTextColor(getColor(if (progress.failed) R.color.co_bad else R.color.co_ink_secondary))
            submit.isEnabled = !progress.busy && !progress.complete
            submit.text = if (progress.busy) progress.message.ifBlank { "Sending…" } else getString(R.string.organization_request_submit)
            if (progress.complete) { Toast.makeText(this, R.string.organization_request_sent, Toast.LENGTH_LONG).show(); finish() }
        }
        // Published organization names, for the duplicate-name check before uploading anything.
        SupabaseDatabase.getInstance().collection("organizations").get().addOnSuccessListener(this) { snapshot ->
            existingNames = snapshot.documents.mapNotNull { it.getString("orgName")?.trim()?.lowercase()?.takeIf(String::isNotBlank) }.toSet()
        }
    }

    private fun build(fresh: Boolean): View {
        val c = this
        val root = FrameLayout(c).apply { background = StudentBackdropDrawable(resources, true) }
        val scroll = NestedScrollView(c).apply { id = R.id.applicationScroll; isFillViewport = true; clipToPadding = false; isVerticalScrollBarEnabled = false }
        val column = K.column(c).apply { setPadding(K.dp(c, 16), K.dp(c, 8), K.dp(c, 16), K.dp(c, 32)); isFocusableInTouchMode = true }
        scroll.addView(column); root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        K.header(column, getString(if (model.editing) R.string.organization_request_resubmit else R.string.organization_request_row), getString(R.string.organization_request_intro), back = { finish() })
        K.steps(column, listOf(
            Triple(Step.NOW, "You send the details", "Name, description and five required documents"),
            Triple(Step.TODO, "The Coordinator reviews", "You're notified of the decision in Requests"),
            Triple(Step.TODO, "You become its President", "The President workspace opens from your Profile")))
        val card = K.card(column, 20)
        name = K.inputField(card, R.id.etOrgName, "Organization name", if (fresh) intent.getStringExtra(EXTRA_NAME).orEmpty() else "", "e.g. Robotics and Automation Club", max = 150).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS; doAfterTextChanged { error = null }
        }
        description = K.inputField(card, R.id.etDescription, "Description", if (fresh) intent.getStringExtra(EXTRA_DESCRIPTION).orEmpty() else "", "What it does and who it's for",
            multiline = true, max = 2000, note = "Shown on the organization's profile.").apply { doAfterTextChanged { error = null } }
        counter = K.secondary(c, "", 12f)
        K.section(column, "Required documents", counter)
        documents = K.group(column, 12)
        status = K.text(c, "", 12f).apply { visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        K.add(column, status, 12)
        submit = K.button(c, getString(R.string.organization_request_submit), Style.PRIMARY, R.drawable.co_ic_check) { send() }.apply { id = R.id.btnSignUp }
        K.add(column, submit, 10)
        K.fine(column, "Files upload when you send. If one fails, you can retry without losing the others.", 0)
        return root
    }

    override fun onSaveInstanceState(outState: Bundle) {
        com.example.kayara.auth.SupabaseAuth.getInstance().currentUser?.uid?.let { model.save(outState, it) }
        super.onSaveInstanceState(outState)
    }

    private fun send() {
        if (model.busy) return
        val n = name.text.toString().trim(); val d = description.text.toString().trim()
        var first: View? = null
        when {
            n.isBlank() -> { name.error = "Enter the organization's name."; first = name }
            n.lowercase() in existingNames -> { name.error = "An organization already uses this name. Choose another name."; first = name }
        }
        if (d.isBlank()) { description.error = "Describe the organization."; first = first ?: description }
        if (first != null) { first.requestFocus(); return }
        model.submit(n, d)
    }

    private fun drawDocuments() {
        documents.removeAllViews()
        var attachedCount = 0
        OrganizationApplicationModel.labels.forEachIndexed { i, label ->
            val attached = model.names[i].isNotBlank() || model.documents[i] != null
            if (attached) attachedCount++
            val action = K.button(this, if (attached) "Replace" else "Attach", Style.SECONDARY) {
                if (model.busy) return@button
                model.selectedSlot = i
                pick.launch(arrayOf("application/pdf", "image/*", "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
            }.apply { contentDescription = "${if (attached) "Replace" else "Attach"} $label" }
            K.row(documents, if (attached) K.tile(this, R.drawable.co_ic_check, Tone.GREEN) else K.tile(this, R.drawable.co_ic_paperclip, Tone.SLATE), label,
                if (attached) model.names[i].ifBlank { "Attached" } else "PDF, image or Word file · Required", action, below = K.large(this))
        }
        counter.text = "$attachedCount of ${OrganizationApplicationModel.labels.size} attached"
    }

    private fun displayName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
}
