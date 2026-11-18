package com.example.kayara

// Filter names use the student status vocabulary shown everywhere else (see StudentStatusLabels).
enum class StudentRequestFilter(val label: String) { ALL("All"), PENDING(StudentStatusLabels.UNDER_REVIEW), APPROVED(StudentStatusLabels.MEMBER), DENIED(StudentStatusLabels.NOT_APPROVED) }

data class StudentApplicationRecord(val id: String, val organizationId: String, val organizationName: String,
    val status: String, val createdAt: Long, val organizationRequest: Boolean = false, val approvalStage:String="") {
    val filter: StudentRequestFilter? get() = when (status.trim().lowercase(java.util.Locale.ROOT)) {
        "pending", "revision" -> StudentRequestFilter.PENDING
        "approved" -> StudentRequestFilter.APPROVED
        "rejected", "denied" -> StudentRequestFilter.DENIED
        else -> null
    }
    val title get() = if (organizationRequest) "Organization Application" else "Membership Application"
    val statusLabel get()=StudentStatusLabels.forStatus(status, approvalStage, organizationRequest)
    companion object {
        fun visible(records: List<StudentApplicationRecord>, filter: StudentRequestFilter): List<StudentApplicationRecord> = records
            .filter { filter == StudentRequestFilter.ALL || it.filter == filter }
            .sortedWith(compareByDescending<StudentApplicationRecord> { it.createdAt }.thenBy { it.id })
    }
}
