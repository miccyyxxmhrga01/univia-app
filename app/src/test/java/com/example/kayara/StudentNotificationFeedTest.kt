package com.example.kayara

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Notification rules shared by every role's Notifications page (NotificationScreens) and the President-access check. */
class StudentNotificationFeedTest {
    private val zone = TimeZone.getTimeZone("Asia/Manila")
    @Before fun englishDates() { Locale.setDefault(Locale.US) }
    private fun time(day: Int, hour: Int, minute: Int = 0): Long = Calendar.getInstance(zone).apply {
        clear(); set(2026, Calendar.NOVEMBER, day, hour, minute)
    }.timeInMillis

    @Test fun presidentAlertsRequireCurrentServerAssignmentToOpenWorkspace() {
        val alert = NotificationModel("assignment", type = "organization_access", organizationId = "org")
        assertEquals("org", StudentNotificationFeed.presidentOrganization(alert, setOf("org")))
        assertNull(StudentNotificationFeed.presidentOrganization(alert, emptySet()))
        assertNull(StudentNotificationFeed.presidentOrganization(alert, setOf("another-org")))
        assertNull(StudentNotificationFeed.presidentOrganization(alert.copy(type = "announcement"), setOf("org")))
        assertNull(StudentNotificationFeed.presidentOrganization(alert.copy(organizationId = ""), setOf("")))
        assertNull(StudentNotificationFeed.presidentOrganization(alert.copy(organizationId = "org/other"), setOf("org/other")))
        assertEquals(NotificationKind.APPROVALS, NotificationScreens.kind(alert.type))
    }

    @Test fun timesUseLocalDaysLikeTheMockup() {
        val now = time(17, 14)
        assertEquals("Just now", NotificationScreens.time(now - 20_000, now, zone))
        assertEquals("5m ago", NotificationScreens.time(now - 5 * 60_000, now, zone))
        assertEquals("3h ago", NotificationScreens.time(time(17, 11), now, zone))
        // Local midnight decides Yesterday, not 24 elapsed hours.
        assertEquals("Yesterday", NotificationScreens.time(time(16, 23, 59), now, zone))
        assertEquals("2d ago", NotificationScreens.time(time(15, 9), now, zone))
        assertEquals("Nov 09", NotificationScreens.time(time(9, 9), now, zone))
        assertEquals("", NotificationScreens.time(0, now, zone))
    }

    @Test fun groupsShowRecentThenEachEarlierDay() {
        val now = time(17, 14)
        val items = listOf(NotificationModel("a", createdAtMillis = time(16, 9)), NotificationModel("b", createdAtMillis = time(15, 9)),
            NotificationModel("c", createdAtMillis = time(9, 10)), NotificationModel("d", createdAtMillis = time(9, 8)), NotificationModel("e"))
        val groups = NotificationScreens.groups(items, now, zone)
        assertEquals(listOf("Recent", "Earlier · Nov 09, 2026", "Earlier"), groups.map { it.first })
        assertEquals(listOf(listOf("a", "b"), listOf("c", "d"), listOf("e")), groups.map { group -> group.second.map { it.notificationId } })
    }

    @Test fun kindsAndFiltersKeepUnknownTypesAsUpdates() {
        assertEquals(NotificationKind.POSTS, NotificationScreens.kind("announcement"))
        assertEquals(NotificationKind.POSTS, NotificationScreens.kind("post"))
        assertEquals(NotificationKind.CHAT, NotificationScreens.kind("chat"))
        assertEquals(NotificationKind.APPROVALS, NotificationScreens.kind("membership_application"))
        assertEquals(NotificationKind.DOCUMENTS, NotificationScreens.kind("document_signature"))
        assertEquals(NotificationKind.UPDATES, NotificationScreens.kind("account_security"))
        val items = listOf(NotificationModel("chat", type = "chat"), NotificationModel("read", type = "post", isRead = true), NotificationModel("other", type = "event"))
        assertEquals(listOf("chat", "other"), NotificationScreens.filtered(items, NotificationScreens.UNREAD).map { it.notificationId })
        assertEquals(listOf("chat"), NotificationScreens.filtered(items, NotificationKind.CHAT.name).map { it.notificationId })
        assertEquals(3, NotificationScreens.filtered(items, NotificationScreens.ALL).size)
    }
}
