package com.example.kayara

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Documents tree (2026-11-20): where folders and files land, counts, and the top-level loose files. */
class DocumentLibraryTest {
    private fun record(id: String, vararg values: Pair<String, Any?>) = LibraryRecord(id, mapOf(*values))

    private val source = LibrarySource(
        organization = mapOf("orgName" to "Sample Org", "documentsFolderName" to "Documents 2026-2027"),
        application = mapOf("status" to "approved", "createdAt" to 1_000L, "documents" to listOf(
            mapOf("label" to "Constitution", "fileName" to "constitution.pdf", "url" to "https://example.invalid/c.pdf"),
            mapOf("label" to "Officers", "fileName" to "officers.docx", "url" to "https://example.invalid/o.docx"))),
        folders = listOf(
            record("f-reports", "name" to "Reports", "parentId" to ""),
            record("f-2026", "name" to "2026", "parentId" to "f-reports"),
            record("f-minutes", "name" to "Minutes", "parentId" to "sys:Documents 2026-2027"),
            record("f-blank", "name" to "  ", "parentId" to "")),
        documents = listOf(
            record("d-loose-old", "fileName" to "budget.xlsx", "folderId" to "", "folderName" to "", "createdAt" to 10L),
            record("d-loose-new", "fileName" to "plan.pdf", "folderId" to "", "folderName" to "", "createdAt" to 20L),
            record("d-report", "fileName" to "q1.pdf", "folderId" to "f-reports", "folderName" to "", "createdAt" to 5L),
            record("d-legacy", "fileName" to "old.pdf", "folderName" to "Archive", "createdAt" to 1L),
            record("d-renewal-extra", "fileName" to "extra.pdf", "folderName" to "Documents 2026-2027", "createdAt" to 3L)),
        renewals = listOf(
            record("r2", "academicYear" to "2026-2027", "requirementNumber" to 2L, "requirementName" to "Officers list"),
            record("r1", "academicYear" to "2026-2027", "requirementNumber" to "1", "requirementName" to "Letter"),
            record("r-old", "academicYear" to "2025-2026", "requirementNumber" to 1L, "requirementName" to "Last year"))
    )

    @Test fun topLevelHasSystemAndCreatedFoldersPlusLooseFiles() {
        val library = DocumentLibrary.from(source)
        assertEquals("Sample Org", library.organizationName)
        assertEquals(listOf("Archive", "Documents 2026-2027", "Organization Requirements", "Reports"),
            library.folders(DocumentLibrary.ROOT).map { it.name })
        // Loose files (no folderId, no folderName) now show at the top level, newest first.
        assertEquals(listOf("plan.pdf", "budget.xlsx"), library.files(DocumentLibrary.ROOT).map { it.name })
    }

    @Test fun systemFoldersCannotBeManagedAndCountTheirItems() {
        val top = DocumentLibrary.from(source).folders(DocumentLibrary.ROOT).associateBy { it.name }
        assertTrue(top.getValue("Organization Requirements").id.isBlank())
        assertEquals(2, top.getValue("Organization Requirements").items)
        // Two renewal requirements for this year, one extra upload, one created subfolder.
        assertEquals(4, top.getValue("Documents 2026-2027").items)
        assertEquals("f-reports", top.getValue("Reports").id)
        assertEquals(2, top.getValue("Reports").items) // subfolder 2026 + q1.pdf
    }

    @Test fun renewalFolderListsThisYearInRequirementOrderThenUploads() {
        val files = DocumentLibrary.from(source).files("sys:Documents 2026-2027")
        assertEquals(listOf("1. Letter", "2. Officers list", "extra.pdf"), files.map { it.name })
        assertEquals("renewalRequirements", files.first().source)
        assertEquals(listOf("Minutes"), DocumentLibrary.from(source).folders("sys:Documents 2026-2027").map { it.name })
    }

    @Test fun createdFoldersNestByParentId() {
        val library = DocumentLibrary.from(source)
        assertEquals(listOf("2026"), library.folders("f-reports").map { it.name })
        assertEquals(listOf("q1.pdf"), library.files("f-reports").map { it.name })
        assertTrue(library.folders("f-2026").isEmpty() && library.files("f-2026").isEmpty())
    }

    @Test fun unapprovedApplicationAddsNoRequirementsFolder() {
        val library = DocumentLibrary.from(source.copy(application = source.application!! + ("status" to "pending")))
        assertTrue(library.folders(DocumentLibrary.ROOT).none { it.name == DocumentLibrary.ORIGINAL })
    }

    @Test fun keysMatchWhereUploadsAreSaved() {
        assertEquals("abc", DocumentLibrary.key("abc", "ignored"))
        assertEquals("sys:Documents 2026-2027", DocumentLibrary.key("", "Documents 2026-2027"))
        assertEquals(DocumentLibrary.ROOT, DocumentLibrary.key("", ""))
    }
}
