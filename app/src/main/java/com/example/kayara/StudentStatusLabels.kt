package com.example.kayara

import java.util.Locale

/**
 * The single vocabulary students see for a membership, wherever it appears (Home, Orgs,
 * Requests). Reviewers keep decision words (Approved / Rejected) in their own workspaces.
 */
internal object StudentStatusLabels {
    const val MEMBER = "Member"
    const val UNDER_REVIEW = "Under review"
    const val AWAITING_COORDINATOR = "Awaiting Coordinator"
    const val NEEDS_REVISION = "Needs revision"
    const val NOT_APPROVED = "Not approved"
    const val APPROVED = "Approved"
    const val UNKNOWN = "Check status"

    // Directory badges for organizations the student hasn't joined.
    const val JOIN = "Join"
    const val FULL = "Full"
    const val CLOSED = "Closed"

    /** Label for a membership (or, with [organizationRequest], an organization registration) status. */
    fun forStatus(status: String, approvalStage: String = "", organizationRequest: Boolean = false): String =
        when (status.trim().lowercase(Locale.ROOT)) {
            "approved" -> if (organizationRequest) APPROVED else MEMBER
            "pending" -> if (approvalStage == "coordinator") AWAITING_COORDINATOR else UNDER_REVIEW
            "revision" -> NEEDS_REVISION
            "rejected", "denied" -> NOT_APPROVED
            else -> UNKNOWN
        }
}
