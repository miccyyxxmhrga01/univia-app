package com.example.kayara

import java.util.Locale

/**
 * The student membership limit, checked before an application is started so nobody fills in
 * a form they cannot submit. The server still enforces its own rules on submission.
 */
internal object MembershipEligibility {
    const val LIMIT = 3

    enum class Decision { ALLOWED, ALREADY_MEMBER, ALREADY_PENDING, LIMIT_REACHED }

    private fun normalized(status: String) = status.trim().lowercase(Locale.ROOT)

    /** Approved memberships and pending requests occupy a slot; revision/rejected ones do not. */
    fun occupiesSlot(status: String) = normalized(status) in setOf("approved", "pending")

    /** Active slots used by organizations other than [organizationId]. */
    fun activeCount(statuses: Map<String, String>, organizationId: String = ""): Int =
        statuses.count { (id, status) -> id != organizationId && occupiesSlot(status) }

    fun decide(statuses: Map<String, String>, organizationId: String): Decision {
        when (statuses[organizationId]?.let(::normalized)) {
            "approved" -> return Decision.ALREADY_MEMBER
            "pending" -> return Decision.ALREADY_PENDING
        }
        return if (activeCount(statuses, organizationId) >= LIMIT) Decision.LIMIT_REACHED else Decision.ALLOWED
    }
}
