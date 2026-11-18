package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

class StudentHomeSectionsTest {
    @Test fun pendingAndRejectedApplicationsStayVisibleSeparateFromMemberships() {
        val sections = StudentHomeSections.from(listOf(
            StudentHomeMembership("member", "Technology Society", status = "approved"),
            StudentHomeMembership("review", "Volunteers", status = "pending"),
            StudentHomeMembership("rejected", "Arts Guild", status = "rejected")
        ))
        assertEquals(listOf("member"), sections.joined.map { it.organizationId })
        assertEquals(listOf("review", "rejected"), sections.applications.map { it.organizationId })
    }

    @Test fun unrecognizedStatusIsNeverShownAsApproved() {
        val sections = StudentHomeSections.from(listOf(StudentHomeMembership("org", "Organization", status = "")))
        assertTrue(sections.joined.isEmpty())
        assertEquals(1, sections.applications.size)
    }

    @Test fun duplicateAndMissingIdentifiersDoNotCreateExtraEntries() {
        val row = StudentHomeMembership("org", "Organization", status = " APPROVED ")
        val sections = StudentHomeSections.from(listOf(row, row, row.copy(organizationId = "")))
        assertEquals(1, sections.joined.size)
        assertEquals("approved", sections.joined.single().status)
        assertTrue(sections.applications.isEmpty())
    }
}
