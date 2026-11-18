package com.example.kayara

import java.util.Calendar
import java.util.Locale

internal data class CoordinatorEntry(val id: String, val values: Map<String, Any?> = emptyMap()) {
    fun text(key: String) = (values[key] as? String).orEmpty().trim()
    fun number(key: String) = (values[key] as? Number)?.toLong()
    fun flag(key: String) = values[key] == true
    val name get() = text("orgName").ifBlank { text("organizationName") }.ifBlank { text("name") }.ifBlank { "Organization" }
    val status get() = text("status").lowercase(Locale.ROOT)
    val date get() = number("submittedAt") ?: number("createdAt") ?: 0L
}

internal enum class CoordinatorOrgStatus(val label: String) { ACTIVE("Active"), RENEWAL("For Renewal"), INACTIVE("Inactive"), UNKNOWN("Status unavailable") }
internal enum class CoordinatorPage(val title: String, val tab: Int = -1) {
    // Tab titles match their dock labels ("Orgs" expands to Organizations).
    HOME("Home", 0), ORGANIZATIONS("Organizations", 1), REQUESTS("Requests", 2), REPORTS("Reports", 3), PROFILE("Profile", 4),
    ORGANIZATION("Organization Details", 1), MEMBERSHIP("Membership Application", 2), OFFICERS("Officer Documents", 2), MESSAGES("Messages"), DOCUMENTS("Documents", 1), SETTINGS("App Settings", 4)
}

internal data class CoordinatorData(
    val rows: Map<String, List<CoordinatorEntry>> = emptyMap(),
    val ready: Set<String> = emptySet(), val failed: Set<String> = emptySet(), val profile: CoordinatorEntry? = null
) {
    fun entries(source: String) = rows[source].orEmpty()
    val organizations get() = entries("organizations")
    val renewals get() = entries("organizationRenewals")
    val applications get() = entries("adminApplications")
    val members get() = entries("memberships")
    val files get() = entries("organizationDocuments")
    val pendingMemberships get() = members.filter { it.status == "pending" && it.text("approvalStage") == "coordinator" }
    val pendingRenewals get() = renewals.filter { CoordinatorModel.pending(it.status) }
    val pendingApplications get() = applications.filter { CoordinatorModel.pending(it.status) }
    val officers get() = members.filter { it.status == "approved" && it.text("role").equals("officer", true) }
    val activityRequests get() = entries("events").filter { CoordinatorModel.pending(it.status) }
    fun organization(id: String) = organizations.firstOrNull { it.id == id }
    fun orgStatus(org: CoordinatorEntry): CoordinatorOrgStatus {
        val status = org.text("renewalStatus").ifBlank { org.status }.lowercase(Locale.ROOT)
        return when {
            status in setOf("inactive", "suspended", "disabled", "expired") || org.values["active"] == false -> CoordinatorOrgStatus.INACTIVE
            org.id in pendingRenewals.map { it.text("organizationId") } || status in setOf("renewal_due", "for_renewal", "due", "pending") || org.text("category") == "renewal_due" -> CoordinatorOrgStatus.RENEWAL
            status in setOf("active", "approved", "renewed") || org.text("category") == "normal" || org.flag("active") -> CoordinatorOrgStatus.ACTIVE
            else -> CoordinatorOrgStatus.UNKNOWN
        }
    }
    fun officerFiles() = files.filter { file ->
        when (file.text("documentPurpose")) {
            "officer_list" -> true
            "" -> (file.text("fileName") + " " + file.text("requirementName")).contains("officer", true)
            else -> false
        }
    }
}

internal object CoordinatorModel {
    val sources = listOf("organizations", "memberships", "organizationRenewals", "adminApplications", "organizationDocuments", "renewalRequirements", "events")
    // The existing RenewalRequestActivity collects these six requirements.
    val renewalRequirements = listOf("Student Organization Accreditation Form", "Accomplishment Report", "Copy of Constitutional and By Laws", "Updated List of Members", "Annual Work Plan of Activities", "Financial Statement")
    fun pending(status: String) = status.trim().lowercase(Locale.ROOT) in setOf("pending", "submitted", "for_review", "for review", "under_review", "for_validation")
    fun matches(row: CoordinatorEntry, query: String) = query.trim().split(Regex("\\s+")).filter(String::isNotBlank).all { word ->
        listOf(row.name, row.text("organizationName"), row.text("shortCode"), row.text("fullName"), row.text("fileName"), row.text("title")).any { it.contains(word, true) }
    }
    fun packetFiles(data: CoordinatorData, renewal: CoordinatorEntry) = data.entries("renewalRequirements").filter {
        !it.flag("archived") && it.text("organizationId") == renewal.text("organizationId") && it.text("academicYear") == renewal.text("academicYear")
    }.sortedBy { it.number("requirementNumber") ?: Long.MAX_VALUE }
    fun renewalDocuments(renewal:CoordinatorEntry?):List<FormDocument> {
        val form=renewal?.values?.get("form") as? Map<*,*>
        val schema=form?.get("schema") as? Map<*,*>
        if(schema!=null)return FormSchema.fromJson(org.json.JSONObject(schema)).documents
        return renewalRequirements.mapIndexed {i,title->FormDocument("${i+1}",title)}
    }
    fun submittedCount(files: List<CoordinatorEntry>) = files.filter { it.text("fileUrl").isNotBlank() }
        .mapNotNull { it.number("requirementNumber")?.toInt()?.takeIf { n -> n in 1..renewalRequirements.size } }.distinct().size
    /** Members of [org]: the stored count, but never fewer than the approved memberships loaded. */
    fun memberCount(data: CoordinatorData, org: CoordinatorEntry): Long = maxOf(org.number("memberCount") ?: 0L,
        data.members.count { it.text("organizationId") == org.id && it.status == "approved" }.toLong())
    fun csv(data: CoordinatorData): String {
        fun quote(value: String) = "\"" + value.replace("\"", "\"\"").let { if (it.trimStart().firstOrNull() in listOf('=', '+', '-', '@') || it.firstOrNull() in listOf('\t','\r')) "'" + it else it } + "\""
        return "Organization,Code,Status,Members,Academic Year\r\n" + data.organizations.sortedBy { it.name }.joinToString("\r\n") { row ->
            listOf(row.name, row.text("shortCode"), data.orgStatus(row).label,
                memberCount(data, row).toString(), row.text("currentAcademicYear"))
                .joinToString(",", transform = ::quote)
        }
    }
    fun monthlyCounts(rows: List<CoordinatorEntry>, now: Long): List<Int> {
        val end = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        return (5 downTo 0).map { back ->
            val start = (end.clone() as Calendar).apply { add(Calendar.MONTH, -back) }
            val next = (start.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
            rows.count { it.date > 0 && it.date <= now && it.date >= start.timeInMillis && it.date < next.timeInMillis }
        }
    }
}
