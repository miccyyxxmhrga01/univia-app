package com.example.kayara

import com.example.kayara.data.AccountAccess
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import org.json.JSONArray

class RegistrationStateTest {
    private val policy = RegistrationPolicy(listOf("campus.edu"), "^[0-9]{6}$", "s{studentId}@campus.edu", 8,
        listOf("Existing program"), emptyList(), listOf("1st Year", "2nd Year", "3rd Year", "4th Year"), emptyList(), "", "")
    @Test fun onlyServerCompletionOpensDashboard() {
        assertEquals(RegistrationState.NotStarted, RegistrationRouter.resolve(false, false, false, null))
        assertEquals(RegistrationState.AwaitingEmailVerification, RegistrationRouter.resolve(false, false, true, null))
        val incomplete = AccountAccess(false, true, emptyList(), true)
        assertEquals(RegistrationState.ProfileIncomplete, RegistrationRouter.resolve(true, true, false, incomplete))
        assertEquals(RegistrationState.Personalization, RegistrationRouter.resolve(true, true, false, incomplete.copy(profileComplete = true)))
        assertEquals(RegistrationState.OnboardingComplete, RegistrationRouter.resolve(true, true, false, incomplete.copy(onboardingComplete = true)))
        assertEquals(RegistrationState.AwaitingEmailVerification, RegistrationRouter.resolve(true, false, false, incomplete.copy(onboardingComplete = true)))
    }
    @Test fun universityDomainsCannotBeBypassedWithSuffixes() {
        assertNull(policy.emailError(" S123456@CAMPUS.EDU "))
        for (email in listOf("s123456@campus.edu.evil.com", "s123456@sub.campus.edu", "bad", "s123456@gmail.com")) assertNotNull(policy.emailError(email))
        assertNull(policy.copy(domains = emptyList()).emailError("student@example.org"))
    }
    @Test fun passwordPolicyAndConfirmationAreBothRequired() {
        assertNotNull(policy.passwordError("short", "short"))
        assertNotNull(policy.passwordError("long-password", "different"))
        assertNull(policy.passwordError("Long-password1", "Long-password1"))
        val stronger = policy.copy(passwordRequirements = "abc:012")
        assertNotNull(stronger.passwordError("aaaaaaaa", "aaaaaaaa"))
        assertNull(stronger.passwordError("Aaaaaaa1", "Aaaaaaa1"))
    }
    @Test fun livePasswordChecksTrackTypingPastingAndDeleting() {
        val rules = policy.passwordRules()
        fun checks(value: String) = rules.map { it.isMet(value) }
        assertEquals(listOf(false, false, false, false), checks(""))
        assertEquals(listOf(false, false, true, false), checks("a"))
        assertEquals(listOf(false, true, true, false), checks("aB"))
        assertEquals(listOf(false, true, true, true), checks("aB3"))
        assertEquals(listOf(true, true, true, true), checks("aB345678"))
        assertEquals(listOf(false, true, true, true), checks("aB34567"))
        assertEquals(listOf(true, false, true, true), checks("abcdefgh1"))
        assertEquals(listOf(false, false, false, false), checks(""))
    }
    @Test fun fourRulesAndConfirmationMustAllPassBeforeSignup() {
        listOf("abcdefgh1", "ABCDEFGH1", "Abcdefgh", "Abcdef1", "Éabcdef1", "Abcdefg١").forEach {
            assertNotNull(policy.passwordError(it, it))
        }
        assertEquals("Passwords do not match.", policy.passwordError("Abcdefg1", "other"))
        assertNull(policy.passwordError("Abcdefg1", "Abcdefg1"))
    }
    @Test fun strongerConfiguredPasswordRulesRemainVisibleAndEnforced() {
        val stronger = policy.copy(minimumPasswordLength = 12,
            passwordRequirements = RegistrationPasswordRules.REQUIRED_CHARACTERS + ":!@\\:")
        assertEquals(5, stronger.passwordRules().size)
        assertEquals(12, stronger.passwordRules().first().minimumLength)
        assertNotNull(stronger.passwordError("Abcdefghijk1", "Abcdefghijk1"))
        assertNull(stronger.passwordError("Abcdefghijk1:", "Abcdefghijk1:"))
        assertEquals(listOf("!@:"), RegistrationPasswordRules.decodeGroups("!@\\:"))
        assertEquals(4, policy.copy(passwordRequirements = RegistrationPasswordRules.REQUIRED_CHARACTERS).passwordRules().size)
    }
    @Test fun studentProfileMatchesConfiguredAcademicDataAndIdentity() {
        val fields = mapOf("firstName" to " Ada ", "lastName" to "Lovelace", "studentId" to "123456", "college" to "Student supplied department",
            "course" to "Existing program", "yearLevel" to "1st Year")
        assertTrue(policy.profileErrors(fields, "s123456@campus.edu").isEmpty())
        assertTrue(policy.profileErrors(fields + ("firstName" to "  "), "s123456@campus.edu").containsKey("firstName"))
        assertTrue(policy.profileErrors(fields, "s999999@campus.edu").containsKey("studentId"))
        assertTrue(policy.profileErrors(fields + ("course" to "Invented program"), "s123456@campus.edu").containsKey("course"))
        assertTrue(policy.profileErrors(fields + ("yearLevel" to "5th Year"), "s123456@campus.edu").containsKey("yearLevel"))
        assertTrue(policy.copy(years = policy.years + "5th Year").profileErrors(fields + ("yearLevel" to "5th Year"), "s123456@campus.edu").isEmpty())
    }
    @Test fun onlySixAsciiDigitsAreAccepted() {
        assertTrue(VerificationCodePolicy.isValid("012345"))
        listOf("12345", "1234567", "1234567890", "12 345", "abcdef", "１２３４５６").forEach { assertFalse(VerificationCodePolicy.isValid(it)) }
    }
    @Test fun programsFollowTheirCollegeAndCannotBeMixed() {
        val ccis = "College of Computing and Information Sciences"
        val ctas = "College of Technology and Allied Sciences"
        val ccj = "College of Criminal Justice"
        val catalog = linkedMapOf(
            ccis to listOf("Bachelor of Science in Computer Science", "Bachelor of Science in Information Technology"),
            ctas to listOf("Bachelor of Science in Electrical Technology", "Bachelor of Science in Food Technology", "Bachelor of Science in Electronics Technology"),
            ccj to listOf("Bachelor of Science in Criminology")
        )
        val configured = policy.copy(colleges = catalog.keys.toList(), programs = catalog.values.flatten(), programsByCollege = catalog)
        val fields = mapOf("firstName" to "Test", "lastName" to "Student", "studentId" to "123456", "yearLevel" to "1st Year")
        assertEquals(3, configured.colleges.size)
        assertEquals(listOf(2, 3, 1), configured.colleges.map { configured.programsFor(it).size })
        assertTrue(configured.programsFor("").isEmpty())
        assertTrue(configured.programsFor("Unknown college").isEmpty())
        catalog.forEach { (college, programs) -> programs.forEach { program ->
            assertTrue(configured.profileErrors(fields + mapOf("college" to college, "course" to program), "s123456@campus.edu").isEmpty())
            assertTrue(configured.profileErrors(fields + mapOf("college" to college, "course" to "BSCS"), "s123456@campus.edu").containsKey("course"))
        } }
        assertTrue(configured.profileErrors(fields + mapOf("college" to ccj, "course" to catalog.getValue(ccis).first()), "s123456@campus.edu").containsKey("course"))
        val json = JSONObject().put("emailDomains", JSONArray(listOf("campus.edu"))).put("studentIdPattern", "^[0-9]+$")
            .put("minimumPasswordLength", 8).put("programs", JSONArray(configured.programs)).put("colleges", JSONArray(configured.colleges))
            .put("years", JSONArray(policy.years)).put("interests", JSONArray()).put("programsByCollege", JSONObject(catalog))
        assertEquals(catalog, RegistrationPolicy.fromJson(json).programsByCollege)
    }
}
