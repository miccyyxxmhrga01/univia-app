package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

class OrganizationWorkspaceModelTest {
    private fun file(vararg states:Pair<String,String>,extra:Map<String,Any?> = emptyMap())=CoordinatorEntry("file",extra+mapOf("signing" to mapOf("required" to states.map {(uid,status)->mapOf("kind" to if(uid=="coordinator")"coordinator" else "officer","userId" to if(uid=="coordinator")"" else uid,"position" to "Officer","status" to status)})))
    @Test fun signaturesRequireRecordedSignersRatherThanReviewStatus() {
        assertFalse(DocumentSigning.signed(CoordinatorEntry("file",mapOf("status" to "approved"))))
        assertFalse(DocumentSigning.needs(file("coordinator" to "pending"),""))
        assertTrue(DocumentSigning.needs(file("coordinator" to "pending"),"coordinator-user",true))
        assertFalse(DocumentSigning.needs(file("officer" to "pending"),"another-officer"))
        assertTrue(DocumentSigning.needs(file("officer" to "pending"),"officer"))
        assertFalse(DocumentSigning.signed(file("officer" to "signed","manager" to "pending")))
        assertTrue(DocumentSigning.signed(file("officer" to "signed","manager" to "signed")))
    }
    @Test fun archivedAndCancelledRequestsCannotAppearAsPending() {
        val archived=file("officer" to "pending",extra=mapOf("archived" to true))
        assertFalse(DocumentSigning.needs(archived,"officer"));assertEquals("Archived",DocumentSigning.label(archived))
        val cancelled=file("officer" to "signed").let {it.copy(values=it.values+("signing" to ((it.values["signing"] as Map<*,*>)+("cancelled" to true))))}
        assertFalse(DocumentSigning.signed(cancelled));assertFalse(DocumentSigning.needs(cancelled,"officer"))
        assertEquals("Request Cancelled",DocumentSigning.label(cancelled))
    }
    @Test fun applicantFiltersAndSearchUseActualProfileFields() {
        val revision=StudentApplicationRecord("revision","org","Organization","revision",1)
        assertEquals("Needs revision",revision.statusLabel);assertEquals(StudentRequestFilter.PENDING,revision.filter)
        val rows=listOf(CoordinatorEntry("one",mapOf("fullName" to "Jane Cano","studentSchoolId" to "2024-12345","status" to "revision")),CoordinatorEntry("two",mapOf("fullName" to "James Cano","status" to "approved")))
        val data=OrganizationWorkspaceData(rows=mapOf("memberships" to rows))
        assertEquals(listOf("one"),data.applicants(3,"cano 12345").map {it.id})
        assertTrue(data.applicants(1,"").isEmpty());assertTrue(data.applicants(0,"no match").isEmpty())
    }
    @Test fun officerTermsAndNextRenewalYearAreExplicit() {
        val org=CoordinatorEntry("org",mapOf("currentAcademicYear" to "2026–2027"))
        val current=CoordinatorEntry("one",mapOf("role" to "officer","status" to "approved","officerTerm" to "2026-2027"))
        val past=current.copy(id="past",values=current.values+("officerTerm" to "2025-2026"))
        val data=OrganizationWorkspaceData(organization=org,rows=mapOf("memberships" to listOf(current,past)))
        assertEquals(listOf("one"),data.officers.map {it.id});assertEquals("2027-2028",data.renewalTerm)
        assertTrue(OrganizationWorkspaceData.validTerm("2026-2027"));assertFalse(OrganizationWorkspaceData.validTerm("2026-2028"))
        assertFalse(OrganizationWorkspaceData.validTerm(""));assertEquals("2026-2027",OrganizationWorkspaceData.normalizedTerm(" 2026 – 2027 "))
        assertEquals("2028-2029",data.copy(rows=mapOf("organizationRenewals" to listOf(CoordinatorEntry("renew",mapOf("academicYear" to "2028-2029","status" to "revision"))))).renewalTerm)
    }
    @Test fun documentsFilterByOwnPendingSignaturesAndArchive() {
        val data=OrganizationWorkspaceData(uid="officer",rows=mapOf("organizationDocuments" to listOf(file("officer" to "pending"),file("another" to "pending").copy(id="other"),file("officer" to "signed").copy(id="signed"),file("officer" to "pending",extra=mapOf("archived" to true)).copy(id="archived"))))
        assertEquals(listOf("file"),data.documents(1,"").map {it.entry.id})
        assertEquals(listOf("signed"),data.documents(2,"").map {it.entry.id})
        assertEquals(listOf("archived"),data.documents(3,"").map {it.entry.id})
    }
}
