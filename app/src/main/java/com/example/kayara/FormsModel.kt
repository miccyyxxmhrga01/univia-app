package com.example.kayara

import org.json.JSONArray
import org.json.JSONObject

/**
 * Configurable forms and requirements. The server (bbco_process) is authoritative;
 * these rules mirror it so authors see problems before saving.
 */
internal enum class FormFieldType(val key: String, val label: String, val hasOptions: Boolean = false) {
    SHORT_TEXT("short_text", "Short answer"),
    PARAGRAPH("paragraph", "Paragraph"),
    NUMBER("number", "Number"),
    DATE("date", "Date"),
    DROPDOWN("dropdown", "Dropdown", true),
    MULTIPLE_CHOICE("multiple_choice", "Multiple choice", true),
    CHECKBOXES("checkboxes", "Checkboxes", true),
    CONSENT("consent", "Acknowledgment");
    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

internal enum class FormProcessKind(val key: String, val label: String, val campus: Boolean) {
    ORGANIZATION_REGISTRATION("organization_registration", "Organization Registration", true),
    ORGANIZATION_RENEWAL("organization_renewal", "Organization Renewal", true),
    ORGANIZATION_DOCUMENTS("organization_documents", "Official Document Submission", true),
    MEMBERSHIP("membership", "Membership Application", false),
    OFFICER_APPLICATION("officer_application", "Officer Application", false),
    CAMPUS_CUSTOM("custom", "Other Campus Form", true),
    ORGANIZATION_CUSTOM("custom", "Other Organization Form", false);
    companion object {
        fun forScope(campus: Boolean) = entries.filter { it.campus == campus }
        fun label(key: String, campus: Boolean) = forScope(campus).firstOrNull { it.key == key }?.label ?: "Form"
        fun resolve(text: String, campus: Boolean): String {
            val value = text.trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")
            return forScope(campus).firstOrNull { it.label.lowercase(java.util.Locale.ROOT) == value || it.key == value }?.key
                ?: when {
                    campus && value in listOf("renewal", "org renewal", "organization renewal") -> "organization_renewal"
                    campus && value in listOf("registration", "org registration", "organization registration") -> "organization_registration"
                    else -> "custom"
                }
        }
    }
}

internal val FORM_FILE_FORMATS = listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "jpg", "png", "txt")

internal object GoogleForms {
    const val HOME = "https://docs.google.com/forms/"
    const val CONFIRMATION_ID = "google_form_submitted"
    private val responder = Regex("^https://(?:forms\\.gle/[A-Za-z0-9_-]+|docs\\.google\\.com/forms/(?:u/[0-9]+/)?d/(?:e/)?[A-Za-z0-9_-]+/viewform)/?(?:\\?[^\\s#]*)?$")
    private val editResponse = Regex("[?&](?:edit2|edit_requested)(?:=|&|$)", RegexOption.IGNORE_CASE)
    private val encodedParameter = Regex("[?&][^=&?]*%")
    fun valid(url: String) = url.none { it.isISOControl() } && url.trim().length <= 2048 && responder.matches(url.trim()) &&
        !editResponse.containsMatchIn(url) && !encodedParameter.containsMatchIn(url) && ';' !in url
    fun error(url: String) = if (valid(url)) null else "Paste a published Google Form responder link from forms.gle or docs.google.com/forms. Edit links are not accepted."
    fun existingMembership(forms: List<FormDefinition>, organizationId: String): FormDefinition? = forms
        .filter { !it.campus && it.organizationId == organizationId && it.kind == "membership" && it.status != "archived" }
        .minWithOrNull(compareBy<FormDefinition> { when (it.status) { "active" -> 0; "draft" -> 1; else -> 2 } }
            .thenByDescending { it.updatedAt }.thenBy { it.id })
    val confirmation get() = FormField(CONFIRMATION_ID, FormFieldType.CONSENT,
        "I have submitted the Google Form for this application.",
        help = "The President will check your Google response before approving your membership.")
}

internal data class FormField(
    val id: String, val type: FormFieldType, val label: String, val help: String = "", val required: Boolean = true,
    val options: List<String> = emptyList(), val min: Double? = null, val max: Double? = null, val maxLength: Int? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("type", type.key).put("label", label.trim()).put("required", required).apply {
        if (help.isNotBlank()) put("help", help.trim())
        if (type.hasOptions) put("options", JSONArray(options.map { it.trim() }))
        if (type == FormFieldType.NUMBER) { min?.let { put("min", it) }; max?.let { put("max", it) } }
        if (type == FormFieldType.SHORT_TEXT || type == FormFieldType.PARAGRAPH) maxLength?.let { put("maxLength", it) }
    }
}

internal data class FormDocument(
    val id: String, val title: String, val description: String = "", val required: Boolean = true,
    val formats: List<String> = listOf("pdf"), val signatories: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("title", title.trim()).put("description", description.trim())
        .put("required", required).put("formats", JSONArray(formats)).put("signatories", JSONArray(signatories.map { it.trim() }))
}

internal data class FormSettings(
    val opensAt: String = "", val deadline: String = "", val allowRevisions: Boolean = true, val requiresCoordinatorApproval: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("allowRevisions", allowRevisions).put("requiresCoordinatorApproval", requiresCoordinatorApproval).apply {
        if (opensAt.isNotBlank()) put("opensAt", opensAt)
        if (deadline.isNotBlank()) put("deadline", deadline)
    }
}

internal data class FormResource(val fileName: String, val url: String) {
    fun toJson(): JSONObject = JSONObject().put("fileName", fileName).put("url", url)
}

internal data class FormSchema(
    val instructions: String = "", val fields: List<FormField> = emptyList(),
    val documents: List<FormDocument> = emptyList(), val settings: FormSettings = FormSettings(),
    val processLabel: String = "", val resources: List<FormResource> = emptyList(),
    val googleFormUrl: String = "",
) {
    val ids get() = fields.map { it.id } + documents.map { it.id }
    fun toJson(): JSONObject = JSONObject().put("instructions", instructions.trim())
        .put("fields", JSONArray(fields.map { it.toJson() })).put("documents", JSONArray(documents.map { it.toJson() }))
        .put("settings", settings.toJson()).apply {
            if (processLabel.isNotBlank()) put("processLabel", processLabel.trim())
            if (resources.isNotEmpty()) put("resources", JSONArray(resources.map { it.toJson() }))
            if (googleFormUrl.isNotBlank()) put("googleFormUrl", googleFormUrl.trim())
        }

    fun withGoogleForm(url: String) = copy(googleFormUrl = url,
        fields = fields.filterNot { it.id == GoogleForms.CONFIRMATION_ID } + if (url.isNotBlank()) listOf(GoogleForms.confirmation) else emptyList())

    companion object {
        fun fromJson(value: JSONObject?): FormSchema {
            if (value == null) return FormSchema()
            val fields = value.optJSONArray("fields").objects().mapNotNull { item ->
                val type = FormFieldType.of(item.optString("type")) ?: return@mapNotNull null
                FormField(item.optString("id"), type, item.optString("label"), item.optString("help"), item.optBoolean("required", true),
                    item.optJSONArray("options").strings(), item.number("min"), item.number("max"),
                    if (item.has("maxLength")) item.optInt("maxLength") else null)
            }
            val documents = value.optJSONArray("documents").objects().map { item ->
                FormDocument(item.optString("id"), item.optString("title"), item.optString("description"), item.optBoolean("required", true),
                    item.optJSONArray("formats").strings(), item.optJSONArray("signatories").strings())
            }
            val settings = value.optJSONObject("settings")
            return FormSchema(value.optString("instructions"), fields, documents, FormSettings(
                settings?.optString("opensAt").orEmpty(), settings?.optString("deadline").orEmpty(),
                settings?.optBoolean("allowRevisions", true) ?: true, settings?.optBoolean("requiresCoordinatorApproval", false) ?: false),
                value.optString("processLabel"), value.optJSONArray("resources").objects().map { FormResource(it.optString("fileName"), it.optString("url")) },
                value.optString("googleFormUrl"))
        }
        private fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
        private fun JSONArray?.strings() = if (this == null) emptyList() else (0 until length()).map { optString(it) }
        private fun JSONObject.number(key: String) = if (has(key) && !isNull(key)) optDouble(key).takeIf { !it.isNaN() } else null
    }
}

internal data class FormDefinition(
    val id: String, val campus: Boolean, val organizationId: String, val kind: String, val title: String, val description: String,
    val status: String, val currentVersion: Int, val updatedAt: Long, val hasUnpublishedChanges: Boolean, val draft: FormSchema? = null,
    val processLabel: String = "",
) {
    val kindLabel get() = processLabel.ifBlank { draft?.processLabel.orEmpty() }.ifBlank { FormProcessKind.label(kind, campus) }
    val statusLabel get() = FormRules.statusLabel(status)
    companion object {
        fun fromJson(value: JSONObject) = FormDefinition(
            value.getString("id"), value.optString("scope") == "campus",
            if (value.isNull("organizationId")) "" else value.optString("organizationId"),
            value.optString("kind"), value.optString("title"), value.optString("description"), value.optString("status"),
            value.optInt("currentVersion"), value.optLong("updatedAt"), value.optBoolean("hasUnpublishedChanges"),
            if (value.has("draft")) FormSchema.fromJson(value.optJSONObject("draft")) else null, value.optString("processLabel"))
    }
}

internal data class FormVersionInfo(val version: Int, val title: String, val publishedAt: Long, val publishedBy: String) {
    companion object {
        fun fromJson(value: JSONObject) = FormVersionInfo(value.optInt("version"), value.optString("title"),
            value.optLong("publishedAt"), value.optString("publishedByName"))
    }
}

internal object FormRules {
    private val idPattern = Regex("^[a-z][a-z0-9_]{0,39}$")
    private val datePattern = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun statusLabel(status: String) = when (status) {
        "active" -> "Active"; "inactive" -> "Inactive"; "archived" -> "Archived"; else -> "Draft"
    }

    /** A stable identifier that never reuses one already present in this form. */
    fun newId(prefix: String, existing: Collection<String>): String {
        var index = existing.size + 1
        while ("${prefix}_$index" in existing) index++
        return "${prefix}_$index"
    }

    fun titleError(title: String) = if (title.trim().length !in 3..120) "Enter a title of 3 to 120 characters." else null
    fun processError(value: String) = if (value.trim().length !in 2..80 || value.any { it.isISOControl() })
        "Enter a process type of 2 to 80 characters." else null

    fun fieldError(field: FormField): String? {
        val name = field.label.trim().take(60)
        if (field.label.isBlank() || field.label.trim().length > 200) return "Every question needs a label of up to 200 characters."
        if (field.help.length > 500) return "Help text for \"$name\" must be up to 500 characters."
        if (field.type.hasOptions) {
            val options = field.options.map { it.trim() }
            if (options.size !in 2..30) return "Question \"$name\" needs 2 to 30 options."
            if (options.any { it.length !in 1..100 }) return "Options for \"$name\" must be 1 to 100 characters."
            if (options.map { it.lowercase() }.toSet().size != options.size) return "Options for \"$name\" must all be different."
        }
        if (field.min != null && field.max != null && field.min > field.max) return "Number limits for \"$name\" are invalid."
        if (field.maxLength != null && field.maxLength !in 1..5000) return "The length limit for \"$name\" is invalid."
        return null
    }

    fun documentError(document: FormDocument): String? {
        val name = document.title.trim().take(60)
        if (document.title.isBlank() || document.title.trim().length > 200) return "Every document requirement needs a title of up to 200 characters."
        if (document.description.length > 500) return "The description for \"$name\" must be up to 500 characters."
        if (document.formats.isEmpty() || document.formats.any { it !in FORM_FILE_FORMATS } || document.formats.toSet().size != document.formats.size)
            return "Choose the accepted file formats for \"$name\"."
        val signers = document.signatories.map { it.trim() }
        if (signers.size > 10 || signers.any { it.length !in 1..60 } || signers.map { it.lowercase() }.toSet().size != signers.size)
            return "Signatories for \"$name\" must be up to 10 different positions."
        return null
    }

    fun schemaError(schema: FormSchema): String? {
        if (schema.googleFormUrl.isNotEmpty()) {
            GoogleForms.error(schema.googleFormUrl)?.let { return it }
            if (schema.fields.none { it.id == GoogleForms.CONFIRMATION_ID && it.type == FormFieldType.CONSENT && it.required && it.label == GoogleForms.confirmation.label })
                return "Google Form applications require the submission confirmation."
        }
        if (schema.processLabel.isNotEmpty()) processError(schema.processLabel)?.let { return it }
        if (schema.resources.size > 10) return "Attach at most 10 reference documents."
        if (schema.resources.map { it.url }.distinct().size != schema.resources.size || schema.resources.any {
            it.fileName.length !in 1..200 || FormFiles.extension(it.fileName) !in FORM_FILE_FORMATS ||
                !Regex("^storage://univia-documents/campus_template/campus/[A-Za-z0-9_-]{1,128}/[0-9a-f-]{36}\\.[a-z0-9]{1,8}$").matches(it.url)
        }) return "Choose valid uploaded reference documents."
        if (schema.instructions.length > 4000) return "Instructions must be text of up to 4000 characters."
        if (schema.fields.size > 60) return "A form can have at most 60 questions."
        if (schema.documents.size > 30) return "A form can have at most 30 document requirements."
        if (schema.fields.isEmpty() && schema.documents.isEmpty() && schema.resources.isEmpty()) return "Add at least one question, document requirement or reference document."
        if (schema.ids.any { !idPattern.matches(it) } || schema.ids.toSet().size != schema.ids.size) return "Each question needs a unique identifier."
        schema.fields.firstNotNullOfOrNull { fieldError(it) }?.let { return it }
        schema.documents.firstNotNullOfOrNull { documentError(it) }?.let { return it }
        val opens = schema.settings.opensAt; val deadline = schema.settings.deadline
        if (opens.isNotBlank() && (!datePattern.matches(opens) || !validDate(opens))) return "The opening date is invalid."
        if (deadline.isNotBlank() && (!datePattern.matches(deadline) || !validDate(deadline))) return "The deadline is invalid."
        if (opens.isNotBlank() && deadline.isNotBlank() && deadline < opens) return "The deadline must be on or after the opening date."
        return null
    }

    private fun validDate(value: String) = runCatching { java.time.LocalDate.parse(value) }.isSuccess

    fun summary(schema: FormSchema): String {
        val questions = schema.fields.size; val documents = schema.documents.size
        val required = schema.fields.count { it.required } + schema.documents.count { it.required }
        return listOf("$questions ${if (questions == 1) "question" else "questions"}",
            "$documents ${if (documents == 1) "document" else "documents"}", "$required required").joinToString("  ·  ")
    }
}

/** Accepted-format checks shared by the file picker and the submission screen. */
internal object FormFiles {
    private val mimeByFormat = mapOf(
        "pdf" to "application/pdf",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "jpg" to "image/jpeg",
        "png" to "image/png",
        "txt" to "text/plain",
    )
    private val formatByMime = mimeByFormat.entries.associate { it.value to it.key } + mapOf("image/jpg" to "jpg", "image/pjpeg" to "jpg")

    fun mimeTypes(formats: List<String>): Array<String> = formats.mapNotNull { mimeByFormat[it] }.distinct().toTypedArray()

    fun extension(fileName: String): String? = fileName.substringAfterLast('.', "").lowercase()
        .takeIf { it.isNotEmpty() && it.length <= 8 && it.all(Char::isLetterOrDigit) }?.let { if (it == "jpeg") "jpg" else it }

    /** A safe display name that ends with an extension the server can check. */
    fun normalizedName(displayName: String, mimeType: String?): String {
        val name = displayName.trim().replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").take(200).ifBlank { "document" }
        if (extension(name) != null) return name
        val format = mimeType?.lowercase()?.let { formatByMime[it] } ?: return name
        return "$name.$format"
    }

    fun accepts(document: FormDocument, fileName: String) = extension(fileName)?.let { it in document.formats } == true

    fun describe(formats: List<String>) = formats.joinToString(", ") { it.uppercase(java.util.Locale.US) }
}
