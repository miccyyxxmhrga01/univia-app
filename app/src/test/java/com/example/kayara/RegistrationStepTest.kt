package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

/** Account-creation redesign (2026-11-17): step routing, Student ID from email and per-screen validation. */
class RegistrationStepTest {
    private val catalog = linkedMapOf(
        "College of Computing and Information Sciences" to listOf("Bachelor of Science in Computer Science", "Bachelor of Science in Information Technology"),
        "College of Criminal Justice" to listOf("Bachelor of Science in Criminology"))
    private val policy = RegistrationPolicy(listOf("bisu.edu.ph"), "^[0-9]+$", "bal_{studentId}@bisu.edu.ph", 8,
        catalog.values.flatten(), catalog.keys.toList(), listOf("1st Year", "2nd Year", "3rd Year", "4th Year"),
        listOf("Technology", "Sports"), "", "", programsByCollege = catalog)
    private val email = "bal_123456@bisu.edu.ph"
    private val complete = mapOf("firstName" to "Maria", "middleName" to "", "lastName" to "Santos", "gender" to "Female",
        "contactNumber" to "", "studentId" to "123456", "college" to "College of Criminal Justice",
        "course" to "Bachelor of Science in Criminology", "yearLevel" to "2nd Year")

    @Test fun serverPhaseDecidesTheScreenAndSavedStepsOnlyMoveWithinIt() {
        assertEquals(RegistrationStep.ACCOUNT, RegistrationStep.resolve(RegistrationState.NotStarted, RegistrationStep.REVIEW))
        assertEquals(RegistrationStep.VERIFY, RegistrationStep.resolve(RegistrationState.AwaitingEmailVerification, null))
        assertEquals(RegistrationStep.ABOUT, RegistrationStep.resolve(RegistrationState.ProfileIncomplete, null))
        assertEquals(RegistrationStep.STUDIES, RegistrationStep.resolve(RegistrationState.ProfileIncomplete, RegistrationStep.STUDIES))
        // A saved Review step cannot skip the required profile.
        assertEquals(RegistrationStep.ABOUT, RegistrationStep.resolve(RegistrationState.ProfileIncomplete, RegistrationStep.REVIEW))
        assertEquals(RegistrationStep.PHOTO, RegistrationStep.resolve(RegistrationState.Personalization, null))
        assertEquals(RegistrationStep.REVIEW, RegistrationStep.resolve(RegistrationState.Personalization, RegistrationStep.REVIEW))
        assertEquals(RegistrationStep.STUDIES, RegistrationStep.resolve(RegistrationState.Personalization, RegistrationStep.STUDIES))
        assertEquals(RegistrationStep.DONE, RegistrationStep.resolve(RegistrationState.OnboardingComplete, RegistrationStep.ABOUT))
    }

    @Test fun backWalksThroughTheFlowAndStopsAtEachPhaseStart() {
        assertNull(RegistrationStep.previous(RegistrationStep.ACCOUNT))
        assertNull(RegistrationStep.previous(RegistrationStep.ABOUT))
        assertEquals(RegistrationStep.ABOUT, RegistrationStep.previous(RegistrationStep.STUDIES))
        assertEquals(RegistrationStep.STUDIES, RegistrationStep.previous(RegistrationStep.PHOTO))
        assertEquals(RegistrationStep.PHOTO, RegistrationStep.previous(RegistrationStep.INTERESTS))
        assertEquals(RegistrationStep.INTERESTS, RegistrationStep.previous(RegistrationStep.REVIEW))
        assertEquals(7, RegistrationStep.COUNT)
        assertEquals(RegistrationStep.REVIEW.number, RegistrationStep.COUNT)
    }

    @Test fun studentIdComesFromTheUniversityEmailOnlyWhenItMatchesTheTemplate() {
        assertEquals("123456", policy.studentIdFromEmail(email))
        assertEquals("123456", policy.studentIdFromEmail(" BAL_123456@BISU.EDU.PH "))
        assertNull(policy.studentIdFromEmail("maria@bisu.edu.ph"))
        assertNull(policy.studentIdFromEmail("bal_12ab@bisu.edu.ph"))
        assertNull(policy.studentIdFromEmail("bal_@bisu.edu.ph"))
        assertNull(policy.studentIdFromEmail("bal_123456@bisu.edu.ph.evil.com"))
        assertNull(policy.copy(emailStudentTemplate = "").studentIdFromEmail(email))
        // The derived ID always satisfies the server's email/ID match.
        assertTrue(policy.profileErrors(complete, email).isEmpty())
    }

    @Test fun contactNumberIsOptionalButMustLookLikeAPhoneNumber() {
        listOf("", "  ", "09171234567", "0917 123 4567", "+63 917 123 4567", "(032) 123-4567").forEach { assertNull(it, ContactNumber.error(it)) }
        listOf("abc", "12345", "0917-ABC-4567", "++639171234567", "1234567890123456").forEach { assertNotNull(it, ContactNumber.error(it)) }
    }

    @Test fun departmentsOfferOnlyTheirOwnProgramsWrittenInFull() {
        val catalog = CampusPrograms.byDepartment
        assertEquals(listOf(CampusPrograms.CCIS, CampusPrograms.CTAS, CampusPrograms.CCJ), catalog.keys.toList())
        assertEquals(listOf("Bachelor of Science in Computer Science", "Bachelor of Science in Information Technology"), catalog[CampusPrograms.CCIS])
        assertEquals(setOf("Bachelor of Science in Food Technology", "Bachelor of Science in Electrical Technology",
            "Bachelor of Science in Electronics Technology"), catalog.getValue(CampusPrograms.CTAS).toSet())
        assertEquals(listOf("Bachelor of Science in Criminology"), catalog[CampusPrograms.CCJ])
        catalog.values.flatten().forEach { assertTrue("Never abbreviated: $it", it.startsWith("Bachelor of Science in ")) }

        fun settings(serverCatalog: Boolean) = org.json.JSONObject().put("emailDomains", org.json.JSONArray(listOf("bisu.edu.ph")))
            .put("studentIdPattern", "^[0-9]+$").put("minimumPasswordLength", 8).put("programs", org.json.JSONArray())
            .put("colleges", org.json.JSONArray()).put("years", org.json.JSONArray(listOf("2nd Year"))).put("interests", org.json.JSONArray())
            .apply { if (serverCatalog) put("programsByCollege", org.json.JSONObject().put("Server college", org.json.JSONArray(listOf("Server program")))) }
        // Settings without a catalog still give fixed choices instead of free text or every program.
        val fallback = RegistrationPolicy.fromJson(settings(serverCatalog = false))
        assertEquals(catalog.keys.toList(), fallback.colleges)
        catalog.forEach { (department, programs) -> assertEquals(programs, fallback.programsFor(department)) }
        assertTrue(fallback.profileErrors(complete + mapOf("college" to CampusPrograms.CCJ,
            "course" to "Bachelor of Science in Computer Science"), email).containsKey("course"))
        assertTrue(fallback.profileErrors(complete + mapOf("college" to CampusPrograms.CCJ,
            "course" to "Bachelor of Science in Criminology"), email).isEmpty())
        // The server's catalog always wins over the built-in one.
        val configured = RegistrationPolicy.fromJson(settings(serverCatalog = true))
        assertEquals(listOf("Server college"), configured.colleges)
        assertEquals(listOf("Server program"), configured.programsFor("Server college"))
    }

    @Test fun eachScreenReportsOnlyItsOwnFields() {
        assertTrue(policy.setupErrors(complete, email).isEmpty())
        val about = policy.stepErrors(RegistrationStep.ABOUT, mapOf("firstName" to "Maria", "lastName" to "", "gender" to ""), email)
        assertEquals(setOf("lastName", "gender"), about.keys)
        assertTrue(policy.stepErrors(RegistrationStep.ABOUT, complete + ("contactNumber" to "abc"), email).containsKey("contactNumber"))
        val studies = policy.stepErrors(RegistrationStep.STUDIES, complete + ("course" to "Bachelor of Science in Computer Science"), email)
        assertEquals(setOf("course"), studies.keys)
        assertTrue(policy.stepErrors(RegistrationStep.STUDIES, complete + ("yearLevel" to ""), email).containsKey("yearLevel"))
        assertTrue(policy.setupErrors(complete + ("gender" to "Other"), email).containsKey("gender"))
        assertTrue(RegistrationFields.profile.containsAll(complete.keys))
    }
}
