package com.example.kayara

import android.app.DatePickerDialog
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.AutoCompleteTextView
import android.widget.ArrayAdapter
import androidx.core.widget.doAfterTextChanged
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/**
 * Renders a published (or previewed) form the way applicants see it. Answers stay in the
 * returned session; file choice and upload belong to the caller through [render]'s onPickFile.
 */
internal object FormRenderer {
    class Session internal constructor(private val schema: FormSchema) {
        internal val answers = mutableMapOf<String, Any>()
        fun draftJson(): JSONObject = JSONObject().apply {answers.forEach {(id,value)->put(id,if(value is Collection<*>) JSONArray(value) else value)}}
        internal val controls=mutableMapOf<String,View>()
        internal val errors=mutableMapOf<String,TextView>()
        private var firstProblem:String?=null
        fun focusFirstProblem(){firstProblem?.let {controls[it]?.requestFocus()}}
        internal val fileLabels = mutableMapOf<String, TextView>()

        /** Update the status line under a document requirement. */
        fun showFile(requirementId: String, text: String) { fileLabels[requirementId]?.text = text }

        /** Answers in the server's shape; blank answers are omitted and numbers are JSON numbers. */
        fun answersJson(): JSONObject = JSONObject().apply {
            schema.fields.forEach { field ->
                when (val value = answers[field.id]) {
                    is String -> if (value.isNotBlank()) {
                        if (field.type == FormFieldType.NUMBER) value.trim().toDoubleOrNull()?.takeIf {it.isFinite()}?.let { number ->
                            if (number == Math.floor(number) && kotlin.math.abs(number) < 1e15) put(field.id, number.toLong()) else put(field.id, number)
                        } else put(field.id, value.trim())
                    }
                    is Collection<*> -> if (value.isNotEmpty()) put(field.id, JSONArray(value.map { it.toString() }))
                    is Boolean -> if (value) put(field.id, true)
                }
            }
        }

        /** Required answers that are missing, plus number limit problems, in form order. */
        fun problems(): List<String> {
            firstProblem=null
            return schema.fields.mapNotNull { field ->
            val value = answers[field.id]
            val empty = when (value) {
                null -> true
                is String -> value.isBlank()
                is Collection<*> -> value.isEmpty()
                is Boolean -> !value
                else -> false
            }
            val problem=when {
                field.required && empty -> "${field.label} is required."
                field.type == FormFieldType.NUMBER && !empty -> {
                    val number = (value as String).toDoubleOrNull()?.takeIf {it.isFinite()}
                    when {
                        number == null -> "${field.label} (enter a number)"
                        field.min != null && number < field.min -> "${field.label} (at least ${plain(field.min)})"
                        field.max != null && number > field.max -> "${field.label} (at most ${plain(field.max)})"
                        else -> null
                    }
                }
                else -> null
            }
            errors[field.id]?.apply {text=problem.orEmpty();visibility=if(problem==null)View.GONE else View.VISIBLE}
            (controls[field.id] as? EditText)?.error=problem
            if(problem!=null&&firstProblem==null)firstProblem=field.id
            problem
        }
        }
    }

    fun render(parent: LinearLayout, title: String, description: String, schema: FormSchema, preview: Boolean,
               initial: JSONObject? = null, onPickFile: ((FormDocument) -> Unit)? = null): Session {
        val c = parent.context
        val session = Session(schema)
        val header = CoordinatorUi.panel(c)
        header.addView(CoordinatorUi.text(c, title.ifBlank { "Untitled form" }, 17f, true))
        if (description.isNotBlank()) header.addView(secondary(c, description, 11f), gap(c, 4))
        availability(schema.settings)?.let { header.addView(CoordinatorUi.status(c, it).apply { maxWidth = Int.MAX_VALUE }, gap(c, 8)) }
        if (schema.instructions.isNotBlank()) header.addView(CoordinatorUi.text(c, schema.instructions, 12f), gap(c, 8))
        CoordinatorUi.add(parent, header, 10)

        if(schema.googleFormUrl.isNotBlank()){
            CoordinatorUi.section(parent,"Organization Google Form")
            CoordinatorUi.add(parent,secondary(c,"Complete the President's Google Form, then return here to confirm and send your membership request. The President checks your response before approving.",12f))
            CoordinatorUi.add(parent,CoordinatorUi.button(c,"Open Google Form") {
                if(GoogleForms.valid(schema.googleFormUrl))openUrl(c,schema.googleFormUrl.trim())
            }.apply {isEnabled=GoogleForms.valid(schema.googleFormUrl)})
        }

        if (schema.resources.isNotEmpty()) CoordinatorUi.section(parent, "Templates & Reference Documents")
        schema.resources.forEach { file ->
            CoordinatorUi.row(parent, file.fileName, "Open or download document", R.drawable.ic_nav_documents) {
                PrivateFiles.open(c, file.url)
            }
        }

        if (schema.fields.isNotEmpty()) CoordinatorUi.section(parent, "Questions")
        schema.fields.forEach { field ->
            val panel = CoordinatorUi.panel(c)
            val label=CoordinatorUi.text(c, field.label + if (field.required) " (required)" else " (optional)", 14f, true)
            if(field.id!=GoogleForms.CONFIRMATION_ID)panel.addView(label)
            if (field.help.isNotBlank()) panel.addView(secondary(c, field.help, 10f), gap(c, 3))
            val control=input(c, field, session, initial?.opt(field.id))
            control.id=View.generateViewId();session.controls[field.id]=control
            if(control is EditText)label.labelFor=control.id
            panel.addView(control,gap(c,8))
            panel.addView(CoordinatorUi.text(c,"",12f).apply {setTextColor(c.getColor(R.color.error));visibility=View.GONE;accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE;session.errors[field.id]=this},gap(c,4))
            CoordinatorUi.add(parent, panel, 8)
        }

        if (schema.documents.isNotEmpty()) CoordinatorUi.section(parent, "Documents")
        schema.documents.forEach { document ->
            val panel = CoordinatorUi.panel(c)
            panel.addView(CoordinatorUi.text(c, document.title + if (document.required) " (required)" else " (optional)", 12f, true))
            if (document.description.isNotBlank()) panel.addView(secondary(c, document.description, 10f), gap(c, 3))
            panel.addView(secondary(c, "Accepted: " + document.formats.joinToString(", ") { it.uppercase(Locale.US) }, 10f), gap(c, 4))
            if (document.signatories.isNotEmpty())
                panel.addView(secondary(c, "Must be signed by: " + document.signatories.joinToString(", "), 10f), gap(c, 2))
            if (!preview) panel.addView(secondary(c, "No file chosen", 12f).also { it.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE; session.fileLabels[document.id] = it }, gap(c, 6))
            panel.addView(CoordinatorUi.button(c, if (preview) "Choose File (preview)" else "Choose File") { onPickFile?.invoke(document) }.apply {
                isEnabled = !preview && onPickFile != null; alpha = if (isEnabled) 1f else .5f
                contentDescription = "Choose a file for ${document.title}"
            }, gap(c, 8))
            CoordinatorUi.add(parent, panel, 8)
        }
        if (schema.fields.isNotEmpty() || schema.documents.isNotEmpty())
            CoordinatorUi.add(parent, secondary(c, "* Required", 10f), 8)
        return session
    }

    fun availability(settings: FormSettings): String? = when {
        settings.opensAt.isNotBlank() && settings.deadline.isNotBlank() -> "Open ${date(settings.opensAt)} – ${date(settings.deadline)}"
        settings.opensAt.isNotBlank() -> "Opens ${date(settings.opensAt)}"
        settings.deadline.isNotBlank() -> "Due ${date(settings.deadline)}"
        else -> null
    }

    fun date(value: String): String = runCatching {
        java.time.LocalDate.parse(value).format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))
    }.getOrDefault(value)

    private fun input(c: Context, field: FormField, session: Session, start: Any?): View = when (field.type) {
        FormFieldType.SHORT_TEXT, FormFieldType.PARAGRAPH, FormFieldType.NUMBER -> textInput(c, field.type).apply {
            hint = if (field.type == FormFieldType.NUMBER)
                listOfNotNull(field.min?.let { "Min ${plain(it)}" }, field.max?.let { "Max ${plain(it)}" }).joinToString("  ·  ").ifBlank { "Enter a number" }
            else "Your answer"
            filters = arrayOf(InputFilter.LengthFilter(field.maxLength ?: if (field.type == FormFieldType.PARAGRAPH) 5000 else 500))
            contentDescription = field.label + if(field.required) ", required" else ", optional"
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { session.answers[field.id] = s?.toString().orEmpty() }
            })
            when (start) {
                is Number -> setText(plain(start.toDouble()))
                is String -> setText(start)
            }
        }
        FormFieldType.DATE -> CoordinatorUi.button(c, "Choose date") {}.also { button ->
            button.contentDescription = field.label + if(field.required) ", required" else ", optional"
            (start as? String)?.takeIf { value -> runCatching { java.time.LocalDate.parse(value) }.isSuccess }?.let { value ->
                session.answers[field.id] = value; button.text = date(value);button.contentDescription="${field.label}, ${if(field.required)"required" else "optional"}, ${button.text}"
            }
            button.setOnClickListener {
                val now = Calendar.getInstance()
                DatePickerDialog(c, { _, year, month, day ->
                    val value = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)
                    session.answers[field.id] = value; button.text = date(value);button.contentDescription="${field.label}, ${if(field.required)"required" else "optional"}, ${button.text}"
                }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        FormFieldType.DROPDOWN -> CoordinatorUi.button(c, "Choose an option") {}.also { button ->
            button.contentDescription = field.label + if(field.required) ", required" else ", optional"
            (start as? String)?.takeIf { it in field.options }?.let { value -> session.answers[field.id] = value; button.text = value;button.contentDescription="${field.label}, ${if(field.required)"required" else "optional"}, $value" }
            button.setOnClickListener {
                val current = field.options.indexOf(session.answers[field.id] as? String)
                AlertDialog.Builder(c).setTitle(field.label).setSingleChoiceItems(field.options.toTypedArray(), current) { dialog, index ->
                    session.answers[field.id] = field.options[index]; button.text = field.options[index];button.contentDescription="${field.label}, ${if(field.required)"required" else "optional"}, ${button.text}";dialog.dismiss()
                }.setNegativeButton("Cancel", null).show()
            }
        }
        FormFieldType.MULTIPLE_CHOICE -> RadioGroup(c).apply {
            field.options.forEach { option ->
                addView(RadioButton(c).apply {
                    text = option; contentDescription="${field.label}: $option"; textSize = 14f; minHeight = CoordinatorUi.dp(c, 48); setTextColor(c.getColor(R.color.home_ink))
                    setOnCheckedChangeListener { _, checked -> if (checked) session.answers[field.id] = option }
                    isChecked = start == option
                })
            }
        }
        FormFieldType.CHECKBOXES -> CoordinatorUi.column(c).apply {
            val chosen = linkedSetOf<String>()
            field.options.forEach { option ->
                addView(CheckBox(c).apply {
                    text = option; contentDescription="${field.label}: $option"; textSize = 14f; minHeight = CoordinatorUi.dp(c, 48); setTextColor(c.getColor(R.color.home_ink))
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) chosen += option else chosen -= option
                        session.answers[field.id] = chosen.toList()
                    }
                    isChecked = (start as? JSONArray)?.let { list -> (0 until list.length()).any { list.optString(it) == option } } == true
                })
            }
        }
        FormFieldType.CONSENT -> CheckBox(c).apply {
            text = field.label + if(field.required) " (required)" else " (optional)"; textSize = 14f; minHeight = CoordinatorUi.dp(c, 48); setTextColor(c.getColor(R.color.home_ink))
            setOnCheckedChangeListener { _, checked -> session.answers[field.id] = checked }
            isChecked = start == true
        }
    }

    fun processTypeInput(c: Context, value: String, suggestions: List<String>, changed: (String) -> Unit) = AutoCompleteTextView(c).apply {
        textSize = 13f; minimumHeight = CoordinatorUi.dp(c, 48); setSingleLine(); threshold = 1
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setTextColor(c.getColor(R.color.home_ink)); setHintTextColor(c.getColor(R.color.home_secondary))
        background = StudentHomeSurface.field(c)
        setPadding(CoordinatorUi.dp(c, 12), CoordinatorUi.dp(c, 10), CoordinatorUi.dp(c, 12), CoordinatorUi.dp(c, 10))
        filters = arrayOf(InputFilter.LengthFilter(80)); contentDescription = "Process type, required"
        hint = "e.g. Renewal or Organization Registration"
        setAdapter(ArrayAdapter(c, android.R.layout.simple_dropdown_item_1line, suggestions))
        setText(value, false); setOnClickListener { showDropDown() }
        doAfterTextChanged { changed(it.toString()) }
    }

    fun textInput(c: Context, type: FormFieldType = FormFieldType.SHORT_TEXT) = EditText(c).apply {
        textSize = 13f; minimumHeight = CoordinatorUi.dp(c, 48); gravity = Gravity.TOP or Gravity.START
        setTextColor(c.getColor(R.color.home_ink)); setHintTextColor(c.getColor(R.color.home_secondary))
        background = StudentHomeSurface.field(c)
        setPadding(CoordinatorUi.dp(c, 12), CoordinatorUi.dp(c, 10), CoordinatorUi.dp(c, 12), CoordinatorUi.dp(c, 10))
        when (type) {
            FormFieldType.PARAGRAPH -> { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; minLines = 3 }
            FormFieldType.NUMBER -> inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            else -> { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; setSingleLine() }
        }
    }

    fun secondary(c: Context, value: String, size: Float): TextView =
        CoordinatorUi.text(c, value, size).apply { setTextColor(c.getColor(R.color.home_secondary)) }

    fun plain(value: Double): String = if (value == Math.floor(value) && !value.isInfinite()) value.toLong().toString() else value.toString()

    private fun gap(c: Context, top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = CoordinatorUi.dp(c, top) }
}
