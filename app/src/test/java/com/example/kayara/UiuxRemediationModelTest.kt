package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

/** Regression tests for the 2026-11-09 UI/UX audit remediation (pure logic only). */
class UiuxRemediationModelTest {

    // D1: eligibility is decided before a student starts an application.
    @Test fun membershipLimitIsReachedOnlyByApprovedAndPendingElsewhere() {
        val three = mapOf("a" to "approved", "b" to "pending", "c" to "approved")
        assertEquals(MembershipEligibility.Decision.LIMIT_REACHED, MembershipEligibility.decide(three, "new"))
        val withRejected = mapOf("a" to "approved", "b" to "rejected", "c" to "revision", "d" to "pending")
        assertEquals(MembershipEligibility.Decision.ALLOWED, MembershipEligibility.decide(withRejected, "new"))
        assertEquals(2, MembershipEligibility.activeCount(withRejected))
    }

    @Test fun reapplyingToARevisionOrRejectedOrganizationDoesNotCountItself() {
        val statuses = mapOf("a" to "approved", "b" to "pending", "target" to "revision")
        assertEquals(MembershipEligibility.Decision.ALLOWED, MembershipEligibility.decide(statuses, "target"))
        assertEquals(2, MembershipEligibility.activeCount(statuses, "target"))
    }

    @Test fun existingMembershipOrPendingRequestIsExplainedInsteadOfReopeningTheForm() {
        assertEquals(MembershipEligibility.Decision.ALREADY_MEMBER, MembershipEligibility.decide(mapOf("x" to " Approved "), "x"))
        assertEquals(MembershipEligibility.Decision.ALREADY_PENDING, MembershipEligibility.decide(mapOf("x" to "pending"), "x"))
    }

    // D9: one student vocabulary across Home, Orgs and Requests.
    @Test fun studentStatusVocabularyIsSharedAndSentenceCase() {
        assertEquals("Member", StudentStatusLabels.forStatus("approved"))
        assertEquals("Approved", StudentStatusLabels.forStatus("approved", organizationRequest = true))
        assertEquals("Under review", StudentStatusLabels.forStatus("pending"))
        assertEquals("Awaiting Coordinator", StudentStatusLabels.forStatus("pending", approvalStage = "coordinator"))
        assertEquals("Needs revision", StudentStatusLabels.forStatus("REVISION"))
        assertEquals("Not approved", StudentStatusLabels.forStatus("rejected"))
        assertEquals("Not approved", StudentStatusLabels.forStatus("denied"))
        assertEquals("Check status", StudentStatusLabels.forStatus("archived"))
    }

    @Test fun requestFiltersUseTheSameWordsAsStatusBadges() {
        assertEquals(listOf("All", "Under review", "Member", "Not approved"), StudentRequestFilter.entries.map { it.label })
        val record = StudentApplicationRecord("r", "org", "Org", "approved", 1)
        assertEquals(StudentRequestFilter.APPROVED.label, record.statusLabel)
    }

    // D3: the confirmation names the actual decision.
    @Test fun decisionKindFollowsTheSavedDecisionValue() {
        assertEquals(DecisionConfirmation.Kind.APPROVE, DecisionConfirmation.kind("approved"))
        assertEquals(DecisionConfirmation.Kind.REJECT, DecisionConfirmation.kind("rejected"))
        assertEquals(DecisionConfirmation.Kind.REVISION, DecisionConfirmation.kind("revision"))
        assertEquals(R.string.decision_reject_action, DecisionConfirmation.action(DecisionConfirmation.Kind.REJECT))
        assertEquals(R.string.decision_approve_action, DecisionConfirmation.action(DecisionConfirmation.Kind.APPROVE))
    }
}
