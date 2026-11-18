package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

class StudentShowcaseStateTest {
    @Test fun applicationStatusFiltersNeverPromoteUnknownRequests() {
        val pending = StudentApplicationRecord("p", "org", "Organization", " PENDING ", 1)
        val approved = pending.copy(id = "a", status = "approved", createdAt = 2)
        val rejected = pending.copy(id = "r", status = "rejected", createdAt = 3)
        val unknown = pending.copy(id = "u", status = "", createdAt = 4)
        val records = listOf(pending, approved, rejected, unknown)
        assertEquals(listOf("u", "r", "a", "p"), StudentApplicationRecord.visible(records, StudentRequestFilter.ALL).map { it.id })
        assertEquals(listOf("a"), StudentApplicationRecord.visible(records, StudentRequestFilter.APPROVED).map { it.id })
        assertEquals(listOf("r"), StudentApplicationRecord.visible(records, StudentRequestFilter.DENIED).map { it.id })
        assertNull(unknown.filter)
    }
    @Test fun campusAndOrganizationSourcesCombineWithExistingPrivacyAndTypeFilters() {
        val campus = StudentExploreItem("campus", ExploreCategory.UPDATE, 1, "Campus", "Coordinator", "", "Update", "Actual content", "SUPER_ADMIN")
        val organization = campus.copy(key = "org", role = "Organization Management", organizationId = "org-id", category = ExploreCategory.ANNOUNCEMENT)
        val records = listOf(campus, organization)
        assertEquals(listOf(campus), StudentExploreFilter.visible(records, ExploreCategory.ALL, "", false, StudentFeedSource.CAMPUS))
        assertEquals(listOf(organization), StudentExploreFilter.visible(records, ExploreCategory.ALL, "", false, StudentFeedSource.ORGANIZATIONS))
        assertTrue(StudentExploreFilter.visible(records, ExploreCategory.EVENT, "", false, StudentFeedSource.CAMPUS).isEmpty())
        assertTrue(StudentExploreFilter.visible(records, ExploreCategory.ALL, "", true, StudentFeedSource.ORGANIZATIONS).isEmpty())
    }
    @Test fun upcomingActivitiesUsePublishedDateAndTimeWithoutInventingFallbacks() {
        val a = StudentOrganizationActivity("a", "Activity", "November 07, 2099", "2:00 PM", "Campus")
        val b = a.copy(id = "b", time = "3:00 PM")
        val invalid = a.copy(id = "invalid", date = "Not announced")
        val now = a.startsAt()!! - 1
        assertNull(invalid.startsAt())
        assertEquals(a, StudentOrganizationActivity.upcoming(listOf(b, invalid, a), now))
        assertNull(StudentOrganizationActivity.upcoming(listOf(a, b), b.startsAt()!! + 1))
    }
    @Test fun fiveTabsUseTheReferenceOrderAndFeedStaysSeparate() {
        assertEquals(listOf("home", "orgs", "applications", "messages", "profile"), StudentTabs.routes)
        assertFalse(StudentTabs.routes.contains("feed"))
        assertEquals(StudentTabs.routes.size, StudentTabs.ids.distinct().size)
    }
}
