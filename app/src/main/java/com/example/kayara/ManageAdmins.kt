package com.example.kayara

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.example.kayara.data.DatabaseException
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.SupabaseDatabase
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import com.example.kayara.CoordinatorKit as K

/**
 * Coordinator-only President assignment. Changes go through the audited bbco_organization_access
 * command, which notifies the affected accounts; Student features are never removed.
 */
class ManageAdminsActivity : AppCompatActivity() {
    private val db = SupabaseDatabase.getInstance()
    private lateinit var spinner: Spinner
    private lateinit var current: TextView
    private lateinit var result: TextView
    private lateinit var error: TextView
    private lateinit var search: EditText
    /** President history as a list of rows (it was a bulleted paragraph). */
    private lateinit var history: LinearLayout
    private var organizations = emptyList<DocumentSnapshot>()
    private var selected: DocumentSnapshot? = null
    private var candidate: DocumentSnapshot? = null
    private var generation = 0
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_manage_org_access)
        // Coordinator redesign surfaces; ids and handlers below are unchanged.
        K.restyleAccess(this)
        UniviaInsets.apply(this)
        spinner = findViewById(R.id.organizationSpinner)
        current = findViewById(R.id.currentManager)
        result = findViewById(R.id.managerResult)
        error = findViewById(R.id.accessError)
        search = findViewById(R.id.managerSearch)
        history = K.column(this).apply { setPadding(0, K.dp(context, 18), 0, 0) }
        (error.parent as LinearLayout).addView(history)
        // The picker reads as a dropdown: a chevron at its end (the restyle removed the platform arrow).
        spinner.background = android.graphics.drawable.LayerDrawable(arrayOf(K.surface(this, CoordinatorSurface.RECESSED, 16f),
            getDrawable(R.drawable.co_ic_chevron_down)!!.mutate().apply { setTint(getColor(R.color.co_violet)) })).apply {
            setLayerGravity(1, android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL)
            setLayerSize(1, K.dp(this@ManageAdminsActivity, 18), K.dp(this@ManageAdminsActivity, 18))
            setLayerInsetEnd(1, K.dp(this@ManageAdminsActivity, 16))
        }
        spinner.setPadding(K.dp(this, 4), 0, K.dp(this, 40), 0)
        search.doAfterTextChanged {
            candidate = null
            result.visibility = View.GONE
            findViewById<View>(R.id.btnAssignManager).visibility = View.GONE
        }
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnRetryAccess).setOnClickListener { loadOrganizations() }
        findViewById<View>(R.id.btnFindManager).setOnClickListener { findAccount() }
        search.setOnEditorActionListener { _, _, _ -> findAccount(); true }
        findViewById<View>(R.id.btnAssignManager).setOnClickListener { confirmChange(false) }
        findViewById<View>(R.id.btnRemoveManager).setOnClickListener { confirmChange(true) }
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                selected = organizations.getOrNull(position)
                generation++
                candidate = null
                result.visibility = View.GONE
                findViewById<View>(R.id.btnAssignManager).visibility = View.GONE
                showCurrent()
            }
        }
        AccountAccessGuard.attach(this) { it.coordinator }
        loadOrganizations(intent.getStringExtra("organizationId"))
    }

    private fun loadOrganizations(preferredId: String? = selected?.id) {
        generation++
        candidate = null
        result.visibility = View.GONE
        findViewById<View>(R.id.btnAssignManager).visibility = View.GONE
        setBusy(true)
        error.visibility = View.GONE
        findViewById<View>(R.id.btnRetryAccess).visibility = View.GONE
        db.collection("organizations").get().addOnSuccessListener(this) { snapshot ->
            organizations = snapshot.documents.sortedBy { it.getString("orgName").orEmpty().lowercase() }
            selected = null
            spinner.adapter = ArrayAdapter(this, R.layout.registration_spinner_item,
                organizations.map { it.getString("orgName") ?: it.id })
                .apply { setDropDownViewResource(R.layout.registration_spinner_item) }
            setBusy(false)
            if (organizations.isEmpty()) {
                current.setText(R.string.no_organizations_access)
                findViewById<View>(R.id.btnRemoveManager).visibility = View.GONE
            } else {
                spinner.setSelection(organizations.indexOfFirst { it.id == preferredId }.coerceAtLeast(0))
            }
        }.addOnFailureListener(this) {
            setBusy(false)
            showError(it.message ?: getString(R.string.access_load_failed))
            findViewById<View>(R.id.btnRetryAccess).visibility = View.VISIBLE
        }
    }

    private fun showCurrent() {
        val org = selected ?: return
        loadHistory(org.id)
        val uid = org.getString("adminUid").orEmpty()
        findViewById<View>(R.id.btnRemoveManager).visibility = if (uid.isBlank()) View.GONE else View.VISIBLE
        if (uid.isBlank()) { current.text = presidentText(getString(R.string.no_manager), "Find a student below to assign one."); return }
        current.text = presidentText("Loading…")
        val request = generation
        db.collection("users").document(uid).get().addOnSuccessListener(this) {
            if (request == generation) current.text = presidentText(it.getString("fullName") ?: it.getString("email") ?: uid, it.getString("email").orEmpty())
        }.addOnFailureListener(this) {
            if (request == generation) current.text = presidentText(uid)
        }
    }

    /** "CURRENT PRESIDENT" eyebrow, the name, then an optional detail line. */
    private fun presidentText(name: String, detail: String = ""): CharSequence = android.text.SpannableStringBuilder().apply {
        append("CURRENT PRESIDENT", android.text.style.ForegroundColorSpan(getColor(R.color.co_violet)), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(android.text.style.RelativeSizeSpan(.8f), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        append("\n")
        val start = length; append(name)
        setSpan(android.text.style.RelativeSizeSpan(1.2f), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(android.text.style.ForegroundColorSpan(getColor(R.color.co_deep)), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (detail.isNotBlank() && detail != name) { append("\n"); val d = length; append(detail)
            setSpan(android.text.style.ForegroundColorSpan(getColor(R.color.co_ink_secondary)), d, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    private fun findAccount() {
        if (busy) return
        error.visibility = View.GONE
        candidate = null
        result.visibility = View.GONE
        findViewById<View>(R.id.btnAssignManager).visibility = View.GONE
        if (selected == null) { showError(getString(R.string.no_organizations_access)); return }
        val value = search.text.toString().trim().lowercase()
        if (value.isBlank()) { showError("Enter the student's school ID or email."); return }
        val request = ++generation
        setBusy(true)
        db.collection("users").whereEqualTo(if ('@' in value) "email" else "studentId", value).get()
            .addOnSuccessListener(this) { snapshot ->
                setBusy(false)
                if (request != generation) return@addOnSuccessListener
                val matches = snapshot.documents.filter { it.getString("role") in listOf("student", "admin") }
                if (matches.size != 1) {
                    showError(if (matches.isEmpty()) "No registered account matches. Ask the student to register first."
                        else "More than one account matches this school ID. Search by the exact email instead.")
                    return@addOnSuccessListener
                }
                candidate = matches.single()
                val person = candidate
                result.text = listOf(
                    person?.getString("fullName").orEmpty().ifBlank { listOf(person?.getString("firstName").orEmpty(), person?.getString("lastName").orEmpty()).joinToString(" ").trim() },
                    person?.getString("studentId").orEmpty(), person?.getString("email").orEmpty(),
                    listOf(person?.getString("course").orEmpty(), person?.getString("yearLevel").orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
                ).filter { it.isNotBlank() }.joinToString("\n")
                result.visibility = View.VISIBLE
                val alreadyAssigned = selected?.getString("adminUid") == candidate?.id
                findViewById<TextView>(R.id.btnAssignManager).apply {
                    visibility = View.VISIBLE
                    isEnabled = !alreadyAssigned
                    setText(if (selected?.getString("adminUid").isNullOrBlank()) R.string.assign_manager else R.string.replace_manager)
                }
                if (alreadyAssigned) showError("This account already manages the selected organization.")
            }.addOnFailureListener(this) { setBusy(false); showError(it.message ?: getString(R.string.access_load_failed)) }
    }

    private fun confirmChange(remove: Boolean) {
        if (busy) return
        val org = selected ?: return
        val target = if (remove) null else candidate ?: return
        val manager = target?.getString("fullName") ?: target?.getString("email").orEmpty()
        val orgName = org.getString("orgName") ?: org.id
        AlertDialog.Builder(this)
            .setTitle(if (remove) R.string.remove_manager else R.string.assign_manager)
            .setMessage(if (remove) "Remove President access for $orgName? The account keeps its Student features and is notified."
                else "Make $manager the President of $orgName? Any current President loses management access to this organization. Both accounts are notified.")
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (remove) R.string.remove_manager else R.string.assign_manager) { _, _ ->
                saveAssignment(org, target)
            }.show()
    }

    private fun saveAssignment(org: DocumentSnapshot, target: DocumentSnapshot?) {
        setBusy(true)
        val request = JSONObject().put("command", if (target == null) "remove" else "assign").put("organizationId", org.id)
            .put("expectedCurrent", org.getString("adminUid").orEmpty())
        target?.let { request.put("userId", it.id) }
        db.organizationAccess(request).addOnSuccessListener(this) {
            Toast.makeText(this, if (target == null) "President access removed." else "President access assigned.", Toast.LENGTH_LONG).show()
            candidate = null
            result.visibility = View.GONE
            findViewById<View>(R.id.btnAssignManager).visibility = View.GONE
            loadOrganizations(org.id)
        }.addOnFailureListener(this) {
            setBusy(false)
            showError(it.message ?: "Access could not be saved. Try again.")
            if ((it as? DatabaseException)?.code == DatabaseException.Code.CONFLICT) loadOrganizations(org.id)
            else findViewById<View>(R.id.btnRetryAccess).visibility = View.VISIBLE
        }
    }

    /** Assignment history comes from the append-only audit log. */
    private fun loadHistory(organizationId: String) {
        val request = generation
        history.removeAllViews()
        db.organizationAccess(JSONObject().put("command", "history").put("organizationId", organizationId)).addOnSuccessListener(this) { reply ->
            if (request != generation || selected?.id != organizationId) return@addOnSuccessListener
            val rows = reply.optJSONArray("history")
            val format = DateFormat.getDateInstance(DateFormat.MEDIUM)
            history.removeAllViews()
            K.section(history, "President history")
            if (rows == null || rows.length() == 0) { K.fine(history, "No President changes recorded yet."); return@addOnSuccessListener }
            val group = K.group(history, 0)
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val (change, icon, tone) = when (row.optString("action")) {
                    "organization.president_assigned" -> Triple("Assigned ${row.optString("next")}", R.drawable.co_ic_user_check, K.Tone.GREEN)
                    "organization.president_replaced" -> Triple("${row.optString("previous")} replaced by ${row.optString("next")}", R.drawable.co_ic_refresh, K.Tone.VIOLET)
                    else -> Triple("Removed ${row.optString("previous")}", R.drawable.co_ic_close, K.Tone.ROSE)
                }
                K.row(group, K.tile(this, icon, tone), change, K.joinMeta(format.format(Date(row.optLong("at"))), "by ${row.optString("by")}",
                    row.optString("reason").takeIf { it.isNotBlank() }?.let { "\u201C$it\u201D" }.orEmpty()))
            }
        }.addOnFailureListener(this) {
            if (request == generation) { history.removeAllViews(); K.note(history, "President history couldn't load.", warn = true) }
        }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        spinner.isEnabled = !value
        search.isEnabled = !value
        for (id in listOf(R.id.btnFindManager, R.id.btnAssignManager, R.id.btnRemoveManager, R.id.btnRetryAccess))
            findViewById<View>(id).isEnabled = !value
    }

    private fun showError(message: String) { error.text = message; error.visibility = View.VISIBLE }
}
