package com.example.kayara.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountLandingTest {
    private val student = AccountAccess(false, true, emptyList(), true, true, true)
    private val president = ManagedOrganization("president-org", "President organization")
    private val officer = ManagedOrganization("officer-org", "Officer organization")

    @Test fun currentAssignmentsOpenTheMatchingHomeWithoutAWorkspacePicker() {
        assertEquals(AccountLanding(AccountHome.STUDENT), student.landing())
        assertEquals(AccountLanding(AccountHome.PRESIDENT, president.id), student.copy(organizations = listOf(president)).landing())
        assertEquals(AccountLanding(AccountHome.OFFICER, officer.id), student.copy(officerOrganizations = listOf(officer)).landing())
    }

    @Test fun verificationAndOnboardingStillTakePriorityOverOrganizationRoles() {
        val assigned = student.copy(organizations = listOf(president), officerOrganizations = listOf(officer))
        assertEquals(AccountHome.VERIFICATION, assigned.copy(emailVerified = false).landing().home)
        assertEquals(AccountHome.ONBOARDING, assigned.copy(onboardingComplete = false).landing().home)
    }

    @Test fun coordinatorThenPresidentTakePriorityWhenRolesOverlap() {
        val assigned = student.copy(organizations = listOf(president), officerOrganizations = listOf(officer))
        assertEquals(AccountHome.PRESIDENT, assigned.landing().home)
        assertEquals(AccountHome.COORDINATOR, assigned.copy(coordinator = true).landing().home)
    }

    @Test fun multipleOrganizationsChooseTheSameHomeRegardlessOfQueryOrder() {
        val first = ManagedOrganization("a-org", "Alpha")
        val last = ManagedOrganization("z-org", "Zeta")
        assertEquals(first.id, student.copy(organizations = listOf(last, first)).landing().organizationId)
        assertEquals(first.id, student.copy(officerOrganizations = listOf(last, first)).landing().organizationId)
        assertEquals("a-org", student.copy(organizations = listOf(ManagedOrganization("z-org", "Alpha"), first)).landing().organizationId)
    }

    @Test fun revokedAssignmentsAndInvalidOrganizationIdsDoNotOpenStaffHomes() {
        val invalid = listOf(ManagedOrganization("", "Missing"), ManagedOrganization("org/other", "Invalid"))
        assertEquals(AccountHome.STUDENT, student.copy(organizations = invalid, officerOrganizations = invalid).landing().home)
        val assigned = student.copy(organizations = listOf(president), officerOrganizations = listOf(officer))
        assertEquals(AccountHome.OFFICER, assigned.copy(organizations = emptyList()).landing().home)
        assertEquals(AccountHome.STUDENT, assigned.copy(organizations = emptyList(), officerOrganizations = emptyList()).landing().home)
    }

    @Test fun serverOfficerAssignmentsAreParsedWithBackwardCompatibility() {
        val json = JSONObject("""{"coordinator":false,"hasProfile":true,"emailVerified":true,"onboardingComplete":true,
            "organizations":[],"officerOrganizations":[{"id":"officer-org","name":"Officer organization"}]}""")
        assertEquals(AccountLanding(AccountHome.OFFICER, officer.id), AccountAccess.fromJson(json).landing())
        json.remove("officerOrganizations")
        assertEquals(AccountHome.STUDENT, AccountAccess.fromJson(json).landing().home)
    }
}
