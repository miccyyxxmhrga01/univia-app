package com.example.kayara

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FormsModelTest {
    @Test fun googleFormEntryReusesTheOrganizationsActiveMembershipFormAndItsFields() {
        fun definition(id: String, status: String, updated: Long, org: String = "org", campus: Boolean = false, kind: String = "membership") =
            FormDefinition.fromJson(JSONObject().put("id", id).put("scope", if (campus) "campus" else "organization")
                .put("organizationId", org).put("kind", kind).put("status", status).put("updatedAt", updated)
                .put("draft", membership.toJson()))
        val active = definition("active", "active", 10)
        val options = listOf(definition("draft", "draft", 100), definition("archived", "archived", 500),
            definition("other-org", "active", 900, "another"), definition("campus", "active", 1000, campus = true),
            definition("custom", "active", 1100, kind = "custom"), active)
        val selected = GoogleForms.existingMembership(options, "org")
        assertSame(active, selected)
        assertEquals(membership.fields, selected!!.draft!!.fields)
        assertNull(GoogleForms.existingMembership(options, "unassigned-org"))
    }

    @Test fun googleFormEntryPrefersTheNewestDraftBeforeReusingAnInactiveForm() {
        fun definition(id: String, status: String, updated: Long) = FormDefinition.fromJson(JSONObject().put("id", id)
            .put("scope", "organization").put("organizationId", "org").put("kind", "membership").put("status", status).put("updatedAt", updated))
        val newest = definition("new", "draft", 20)
        val inactive = definition("inactive", "inactive", 200)
        assertSame(newest, GoogleForms.existingMembership(listOf(inactive, definition("old", "draft", 10), newest), "org"))
        assertSame(inactive, GoogleForms.existingMembership(listOf(inactive), "org"))
        assertNull(GoogleForms.existingMembership(listOf(definition("archived", "archived", 1000)), "org"))
        assertNull(GoogleForms.existingMembership(emptyList(), "org"))
    }

    private val membership = FormSchema(
        instructions = "Tell us about yourself.",
        fields = listOf(
            FormField("question_1", FormFieldType.PARAGRAPH, "Why do you want to join?", maxLength = 1000),
            FormField("question_2", FormFieldType.DROPDOWN, "Year level", options = listOf("1st", "2nd", "3rd", "4th")),
            FormField("question_3", FormFieldType.NUMBER, "General weighted average", required = false, min = 1.0, max = 5.0),
            FormField("question_4", FormFieldType.CONSENT, "I agree to follow the constitution."),
        ),
        documents = listOf(FormDocument("document_1", "Proof of enrollment", formats = listOf("pdf", "jpg"), signatories = listOf("President", "Treasurer"))),
        settings = FormSettings(opensAt = "2026-06-01", deadline = "2026-06-30", allowRevisions = true),
    )

    @Test fun schemaSurvivesServerJsonRoundTrip() {
        val restored = FormSchema.fromJson(JSONObject(membership.toJson().toString()))
        assertEquals(membership, restored)
    }

    @Test fun serializedSchemaUsesOnlyServerKeys() {
        val json = membership.toJson()
        assertEquals(setOf("instructions", "fields", "documents", "settings"), json.keys().asSequence().toSet())
        val dropdown = json.getJSONArray("fields").getJSONObject(1)
        assertFalse(dropdown.has("min")); assertFalse(dropdown.has("maxLength"))
        val number = json.getJSONArray("fields").getJSONObject(2)
        assertFalse(number.has("options")); assertEquals(5.0, number.getDouble("max"), 0.0)
        assertTrue(json.getJSONObject("settings").has("requiresCoordinatorApproval"))
    }

    @Test fun validSchemaHasNoErrors() = assertNull(FormRules.schemaError(membership))

    @Test fun rulesMirrorServerValidation() {
        assertEquals("Add at least one question, document requirement or reference document.", FormRules.schemaError(FormSchema()))
        val oneOption = membership.copy(fields = listOf(FormField("question_1", FormFieldType.DROPDOWN, "Pick", options = listOf("Only"))))
        assertEquals("Question \"Pick\" needs 2 to 30 options.", FormRules.schemaError(oneOption))
        val duplicateOptions = membership.copy(fields = listOf(FormField("question_1", FormFieldType.CHECKBOXES, "Pick", options = listOf("A", "a"))))
        assertEquals("Options for \"Pick\" must all be different.", FormRules.schemaError(duplicateOptions))
        val duplicateIds = membership.copy(documents = listOf(FormDocument("question_1", "Clash")))
        assertEquals("Each question needs a unique identifier.", FormRules.schemaError(duplicateIds))
        val badFormat = membership.copy(documents = listOf(FormDocument("document_1", "Report", formats = listOf("exe"))))
        assertEquals("Choose the accepted file formats for \"Report\".", FormRules.schemaError(badFormat))
        val noFormats = membership.copy(documents = listOf(FormDocument("document_1", "Report", formats = emptyList())))
        assertEquals("Choose the accepted file formats for \"Report\".", FormRules.schemaError(noFormats))
        val repeatedSigner = membership.copy(documents = listOf(FormDocument("document_1", "Report", signatories = listOf("President", "president"))))
        assertEquals("Signatories for \"Report\" must be up to 10 different positions.", FormRules.schemaError(repeatedSigner))
        val backwardsLimits = membership.copy(fields = listOf(FormField("question_1", FormFieldType.NUMBER, "Age", min = 30.0, max = 18.0)))
        assertEquals("Number limits for \"Age\" are invalid.", FormRules.schemaError(backwardsLimits))
        assertEquals("The deadline must be on or after the opening date.",
            FormRules.schemaError(membership.copy(settings = FormSettings(opensAt = "2026-07-01", deadline = "2026-06-01"))))
        assertEquals("The opening date is invalid.", FormRules.schemaError(membership.copy(settings = FormSettings(opensAt = "2026-02-30"))))
        assertEquals("Enter a title of 3 to 120 characters.", FormRules.titleError("  ab "))
        assertNull(FormRules.titleError("Membership Application"))
    }

    @Test fun newIdsNeverCollide() {
        assertEquals("question_6", FormRules.newId("question", membership.ids))
        assertEquals("document_3", FormRules.newId("document", listOf("document_1", "document_2")))
        assertEquals("question_3", FormRules.newId("question", listOf("question_2", "question_1")))
        assertEquals("question_4", FormRules.newId("question", listOf("question_3", "question_1", "question_2")))
        val removedMiddle = listOf("question_1", "question_3")
        assertFalse(FormRules.newId("question", removedMiddle) in removedMiddle)
    }

    @Test fun definitionsParseServerSummaries() {
        val campus = FormDefinition.fromJson(JSONObject("""{"id":"3f2a8b8e-0000-4000-8000-000000000001","scope":"campus","organizationId":null,
            "kind":"organization_renewal","title":"Organization Renewal","description":"","status":"active","currentVersion":2,
            "updatedAt":1762560000000,"hasUnpublishedChanges":false}"""))
        assertTrue(campus.campus); assertEquals("", campus.organizationId); assertEquals("Organization Renewal", campus.kindLabel)
        assertEquals("Active", campus.statusLabel); assertNull(campus.draft); assertEquals(1762560000000L, campus.updatedAt)
        val organization = FormDefinition.fromJson(JSONObject("""{"id":"3f2a8b8e-0000-4000-8000-000000000002","scope":"organization",
            "organizationId":"org_1","kind":"custom","title":"Volunteer Sign-up","status":"draft","currentVersion":0,"updatedAt":1,
            "hasUnpublishedChanges":true,"draft":${membership.toJson()}}"""))
        assertFalse(organization.campus); assertEquals("Other Organization Form", organization.kindLabel)
        assertEquals("org_1", organization.organizationId); assertEquals(membership, organization.draft)
    }

    @Test fun summaryAndAvailabilityDescribeTheForm() {
        assertEquals("4 questions  ·  1 document  ·  4 required", FormRules.summary(membership))
        assertEquals("Due Jun 30, 2026", FormRenderer.availability(FormSettings(deadline = "2026-06-30")))
        assertEquals("Open Jun 1, 2026 – Jun 30, 2026", FormRenderer.availability(membership.settings))
        assertNull(FormRenderer.availability(FormSettings()))
    }

    @Test fun sessionSendsAnswersInServerShape() {
        val session = FormRenderer.Session(membership)
        session.answers["question_1"] = "  I like coding.  "
        session.answers["question_2"] = "2nd"
        session.answers["question_3"] = "2"
        session.answers["question_4"] = true
        val json = session.answersJson()
        assertEquals("I like coding.", json.getString("question_1"))
        assertEquals(2L, json.get("question_3"))
        assertTrue(json.getBoolean("question_4"))
        session.answers["question_3"] = "1.75"; session.answers["question_4"] = false; session.answers["question_1"] = " "
        val updated = session.answersJson()
        assertEquals(1.75, updated.getDouble("question_3"), 0.0)
        assertFalse(updated.has("question_4")); assertFalse(updated.has("question_1"))
        val checkboxes = FormRenderer.Session(FormSchema(fields = listOf(FormField("question_1", FormFieldType.CHECKBOXES, "Interests", options = listOf("A", "B")))))
        checkboxes.answers["question_1"] = listOf("B", "A")
        assertEquals("[\"B\",\"A\"]", checkboxes.answersJson().getJSONArray("question_1").toString())
    }

    @Test fun sessionReportsMissingAndOutOfRangeAnswers() {
        val session = FormRenderer.Session(membership)
        assertEquals(listOf("Why do you want to join? is required.", "Year level is required.", "I agree to follow the constitution. is required."), session.problems())
        session.answers["question_1"] = "Reason"; session.answers["question_2"] = "1st"; session.answers["question_4"] = true
        session.answers["question_3"] = "9"
        assertEquals(listOf("General weighted average (at most 5)"), session.problems())
        session.answers["question_3"] = "abc"
        assertEquals(listOf("General weighted average (enter a number)"), session.problems())
        session.answers["question_3"] = ""
        assertTrue(session.problems().isEmpty())
    }

    @Test fun fileChecksMatchAcceptedFormats() {
        val document = membership.documents.first()
        assertTrue(FormFiles.accepts(document, "COR.PDF")); assertTrue(FormFiles.accepts(document, "scan.jpeg"))
        assertFalse(FormFiles.accepts(document, "notes.docx")); assertFalse(FormFiles.accepts(document, "no-extension"))
        assertEquals("scan.jpg", FormFiles.normalizedName("scan", "image/jpeg"))
        assertEquals("report.pdf", FormFiles.normalizedName("report.pdf", "application/octet-stream"))
        assertEquals("a_b.pdf", FormFiles.normalizedName("a/b.pdf", null))
        assertEquals("document", FormFiles.normalizedName("  ", null))
        assertEquals(listOf("application/pdf", "image/jpeg"), FormFiles.mimeTypes(listOf("pdf", "jpg")).toList())
        assertEquals("PDF, JPG", FormFiles.describe(document.formats))
    }

    @Test fun typedProcessNamesResolveOnlyRecognizedWorkflowsWithinTheirScope() {
        assertEquals("organization_renewal", FormProcessKind.resolve(" renewal ", true))
        assertEquals("organization_registration", FormProcessKind.resolve("Org Registration", true))
        assertEquals("organization_documents", FormProcessKind.resolve("Official Document Submission", true))
        assertEquals("custom", FormProcessKind.resolve("Campus Clearance", true))
        assertEquals("custom", FormProcessKind.resolve("renew", true))
        assertEquals("custom", FormProcessKind.resolve("Renewal", false))
        assertEquals("membership", FormProcessKind.resolve("Membership Application", false))
        assertNull(FormRules.processError("Campus Clearance"))
        assertTrue(FormRules.processError(" ") != null)
        assertTrue(FormRules.processError("a".repeat(81)) != null)
        assertTrue(FormRules.processError("Renewal\nAdmin") != null)
    }

    @Test fun referenceOnlyPackagesRoundTripAndRejectInvalidOrDuplicateLinks() {
        val file=FormResource("Guide.pdf","storage://univia-documents/campus_template/campus/coordinator/00000000-0000-4000-8000-000000000001.pdf")
        val schema=FormSchema(processLabel="Campus Clearance",resources=listOf(file))
        assertNull(FormRules.schemaError(schema))
        assertEquals(schema,FormSchema.fromJson(JSONObject(schema.toJson().toString())))
        assertTrue(FormRules.schemaError(schema.copy(resources=listOf(file,file)))!=null)
        assertTrue(FormRules.schemaError(schema.copy(resources=listOf(file.copy(url="https://example.invalid/private.pdf"))))!=null)
        val definition=FormDefinition.fromJson(JSONObject().put("id","reference").put("scope","campus").put("kind","custom")
            .put("processLabel","Campus Clearance"))
        assertEquals("Campus Clearance",definition.kindLabel)
    }

    @Test fun googleFormsAcceptOnlyHttpsResponderLinks() {
        listOf("https://forms.gle/Abc123", " https://docs.google.com/forms/d/e/Published123/viewform?usp=header ",
            "https://docs.google.com/forms/u/0/d/Form123/viewform").forEach {assertTrue(it,GoogleForms.valid(it))}
        listOf("", "http://forms.gle/Abc123", "https://docs.google.com/forms/d/Form123/edit",
            "https://forms.gle.evil.invalid/Abc123", "https://docs.google.com@evil.invalid/forms/d/Form/viewform",
            "https://docs.google.com/forms/d/e/Form123/viewform?edit2=secret",
            "https://docs.google.com/forms/d/e/Form123/viewform?%65dit2=secret",
            "javascript:alert(1)", "https://docs.google.com/forms/", "https://forms.gle/a#edit",
            "https://forms.gle/a\nnext", "https://forms.gle/"+"a".repeat(2048)).forEach {assertFalse(it,GoogleForms.valid(it))}
    }

    @Test fun googleApplicationsPreserveOtherRequirementsAndRequireExplicitConfirmation() {
        val schema=membership.withGoogleForm("https://forms.gle/Abc123")
        assertNull(FormRules.schemaError(schema))
        assertEquals(schema,FormSchema.fromJson(JSONObject(schema.toJson().toString())))
        assertEquals(membership.fields.size+1,schema.fields.size)
        assertEquals(schema,schema.withGoogleForm(schema.googleFormUrl))
        assertEquals(membership,schema.withGoogleForm(""))
        assertTrue(FormRules.schemaError(schema.copy(fields=membership.fields))!=null)
        val session=FormRenderer.Session(FormSchema().withGoogleForm(schema.googleFormUrl))
        assertTrue(session.problems().any {it.contains("Google Form")})
        session.answers[GoogleForms.CONFIRMATION_ID]=true
        assertTrue(session.problems().isEmpty())
        assertTrue(session.answersJson().getBoolean(GoogleForms.CONFIRMATION_ID))
    }
}
