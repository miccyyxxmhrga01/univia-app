package com.example.kayara

data class StudentHomeMembership(
    val organizationId: String,
    val name: String,
    val shortCode: String = "",
    val avatarUrl: String = "",
    val status: String,
    /** Officer position (e.g. "President") when the membership is an officer role; blank for regular members. */
    val position: String = ""
)

data class StudentHomeSections(val joined: List<StudentHomeMembership>, val applications: List<StudentHomeMembership>) {
    companion object {
        fun from(memberships: List<StudentHomeMembership>): StudentHomeSections {
            val rows = memberships.filter { it.organizationId.isNotBlank() }
                .distinctBy { it.organizationId }
                .map { it.copy(status = it.status.trim().lowercase()) }
            return StudentHomeSections(
                rows.filter { it.status == "approved" }.sortedBy { it.name.lowercase() },
                rows.filter { it.status != "approved" }.sortedWith(compareBy({ it.status != "pending" }, { it.name.lowercase() }))
            )
        }
    }
}
