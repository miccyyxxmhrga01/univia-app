package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

class WorkflowUiModelTest {
    @Test fun configuredRenewalUsesSubmittedRequirementsIncludingEmptyAndSeven() {
        for(count in listOf(0,2,7)) {
            val documents=(1..count).map {mapOf("id" to "doc_$it","title" to "Requirement $it","required" to (it%2==1),"formats" to listOf("pdf"))}
            val record=CoordinatorEntry("renewal",mapOf("form" to mapOf("schema" to mapOf("documents" to documents))))
            val actual=CoordinatorModel.renewalDocuments(record)
            assertEquals(count,actual.size)
            if(count>0)assertEquals("doc_1",actual.first().id)
        }
        assertEquals(6,CoordinatorModel.renewalDocuments(null).size)
    }
    @Test fun signingRejectsKnownNonPdfButRetainsLegacyNamelessPdfAccess() {
        assertFalse(DocumentSigning.supportsSigning(CoordinatorEntry("id",mapOf("fileName" to "report.DOCX"))))
        assertFalse(DocumentSigning.supportsSigning(CoordinatorEntry("id",mapOf("fileUrl" to "https://example.invalid/report.png?version=1"))))
        assertTrue(DocumentSigning.supportsSigning(CoordinatorEntry("id",mapOf("fileName" to "report.pdf"))))
        assertTrue(DocumentSigning.supportsSigning(CoordinatorEntry("id",mapOf("fileName" to "Historical document","fileUrl" to "https://example.invalid/raw/file"))))
    }
    @Test fun rawDraftKeepsInvalidNumberAndRejectsInfiniteSubmission() {
        val session=FormRenderer.Session(FormSchema(fields=listOf(FormField("number",FormFieldType.NUMBER,"Number",required=false))))
        session.answers["number"]="-"
        assertEquals("-",session.draftJson().getString("number"))
        session.answers["number"]="1e309"
        assertTrue(session.problems().isNotEmpty());assertFalse(session.answersJson().has("number"))
    }
    @Test fun awaitingCoordinatorStaysPendingAndAppearsInCoordinatorQueue() {
        val row=CoordinatorEntry("membership",mapOf("status" to "pending","approvalStage" to "coordinator"))
        val data=CoordinatorData(rows=mapOf("memberships" to listOf(row,row.copy(id="normal",values=mapOf("status" to "pending")))))
        assertEquals(listOf(row),data.pendingMemberships)
        val record=StudentApplicationRecord("id","org","Organization","pending",0,approvalStage="coordinator")
        assertEquals(StudentRequestFilter.PENDING,record.filter);assertEquals("Awaiting Coordinator",record.statusLabel)
    }
}
