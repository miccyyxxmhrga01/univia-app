package com.example.kayara

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class CoordinatorModelTest {
    @Test fun unknownOrganizationStatusIsNeverInventedAsActive() {
        val active=CoordinatorEntry("a",mapOf("category" to "normal"))
        val inactive=CoordinatorEntry("i",mapOf("status" to "inactive"))
        val due=CoordinatorEntry("r",mapOf("status" to "active"))
        val data=CoordinatorData(rows=mapOf("organizationRenewals" to listOf(CoordinatorEntry("renewal",mapOf("organizationId" to "r","status" to "pending")))))
        assertEquals(CoordinatorOrgStatus.ACTIVE,data.orgStatus(active))
        assertEquals(CoordinatorOrgStatus.INACTIVE,data.orgStatus(inactive))
        assertEquals(CoordinatorOrgStatus.RENEWAL,data.orgStatus(due))
        assertEquals(CoordinatorOrgStatus.UNKNOWN,data.orgStatus(CoordinatorEntry("unknown")))
    }
    @Test fun requestAndOfficerCountsUseActualSavedStatuses() {
        val data=CoordinatorData(rows=mapOf("adminApplications" to listOf(CoordinatorEntry("a",mapOf("status" to "pending")),CoordinatorEntry("b",mapOf("status" to "approved"))),
            "memberships" to listOf(CoordinatorEntry("m",mapOf("status" to "approved","role" to "officer")),CoordinatorEntry("n",mapOf("status" to "pending","role" to "officer")))))
        assertEquals(1,data.pendingApplications.size);assertEquals(1,data.officers.size)
        assertFalse(CoordinatorModel.pending(""));assertFalse(CoordinatorModel.pending("unknown"));assertTrue(CoordinatorModel.pending(" For_Review "))
    }
    @Test fun packetProgressCountsSixRealRequirementsAndDeduplicatesUploads() {
        val files=(1..6).map {CoordinatorEntry("$it",mapOf("requirementNumber" to it,"fileUrl" to "https://example.org/$it.pdf"))}
        assertEquals(6,CoordinatorModel.renewalRequirements.size)
        assertEquals(6,CoordinatorModel.submittedCount(files+files.first()+CoordinatorEntry("outside",mapOf("requirementNumber" to 7,"fileUrl" to "x"))))
        assertEquals(5,CoordinatorModel.submittedCount(files.dropLast(1)+CoordinatorEntry("missing",mapOf("requirementNumber" to 6,"fileUrl" to ""))))
    }
    @Test fun exportedCsvQuotesTextAndNeutralizesSpreadsheetFormulas() {
        val data=CoordinatorData(rows=mapOf("organizations" to listOf(CoordinatorEntry("a",mapOf("orgName" to "  =FORMULA()","shortCode" to "A\"B","category" to "normal","memberCount" to 3)))))
        val csv=CoordinatorModel.csv(data)
        assertTrue(csv.contains("\"'=FORMULA()\""));assertTrue(csv.contains("\"A\"\"B\""));assertTrue(csv.contains("\"3\""))
    }
    @Test fun sixMonthTrendExcludesMissingAndFutureTimestamps() {
        val now=Calendar.getInstance().apply {set(2026,Calendar.NOVEMBER,7,12,0,0);set(Calendar.MILLISECOND,0)}.timeInMillis
        val june=Calendar.getInstance().apply {set(2026,Calendar.JUNE,5,12,0,0)}.timeInMillis
        val rows=listOf(CoordinatorEntry("old",mapOf("submittedAt" to june)),CoordinatorEntry("now",mapOf("createdAt" to now)),CoordinatorEntry("future",mapOf("createdAt" to now+86400000)),CoordinatorEntry("missing"))
        assertEquals(listOf(1,0,0,0,0,1),CoordinatorModel.monthlyCounts(rows,now))
    }
    @Test fun searchUsesEveryQueryWordAndPreservesSourceText() {
        val row=CoordinatorEntry("o",mapOf("orgName" to "Computer Science Organization","shortCode" to "CSO"))
        assertTrue(CoordinatorModel.matches(row,"science CSO"));assertFalse(CoordinatorModel.matches(row,"science music"))
        assertEquals("Computer Science Organization",row.name)
    }
}
