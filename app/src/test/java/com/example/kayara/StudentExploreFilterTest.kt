package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

class StudentExploreFilterTest {
    private fun item(key: String, category: ExploreCategory, createdAt: Long, author: String = "", body: String = "", saved: Boolean = false) =
        StudentExploreItem(key, category, createdAt, author, "", "", "", body, saved = saved)

    @Test fun categoryAndSearchAndSavedFiltersCombineWithoutInventingRecords() {
        val data = listOf(item("post:a", ExploreCategory.ANNOUNCEMENT, 30, "CCIS Society", "Membership enrollment", true),
            item("event:a", ExploreCategory.EVENT, 40, "CCIS Society", "Game jam", true),
            item("post:b", ExploreCategory.UPDATE, 50, "CCIS Coordinator", "General assembly"))
        assertEquals(listOf("post:b", "event:a", "post:a"), StudentExploreFilter.visible(data, ExploreCategory.ALL, "", false).map { it.key })
        assertEquals(listOf("post:a"), StudentExploreFilter.visible(data, ExploreCategory.ANNOUNCEMENT, "  society  MEMBERSHIP ", true).map { it.key })
        assertTrue(StudentExploreFilter.visible(data, ExploreCategory.EVENT, "membership", false).isEmpty())
        assertTrue(StudentExploreFilter.visible(data, ExploreCategory.UPDATE, "", true).isEmpty())
        assertTrue(StudentExploreFilter.visible(emptyList(), ExploreCategory.ALL, "", false).isEmpty())
    }

    @Test fun explicitCategoriesTakePriorityAndCoordinatorPostsBecomeUpdates() {
        assertEquals(ExploreCategory.EVENT, StudentExploreFilter.category("EVENT", "superadmin", "SUPER_ADMIN"))
        assertEquals(ExploreCategory.ANNOUNCEMENT, StudentExploreFilter.category("announcement", "coordinator", ""))
        assertEquals(ExploreCategory.UPDATE, StudentExploreFilter.category("", "superadmin", "SUPER_ADMIN"))
        assertEquals(ExploreCategory.ANNOUNCEMENT, StudentExploreFilter.category("photo", "admin", "test-org"))
    }

    @Test fun savedKeysNeverRestoreAnUnavailablePrivateRecord() {
        val oldSaved = item("post:private", ExploreCategory.ANNOUNCEMENT, 1, saved = true)
        assertTrue(StudentExploreFilter.visible(emptyList(), ExploreCategory.ALL, "", true).isEmpty())
        assertEquals("post:private", oldSaved.key)
        val public = item("post:public", ExploreCategory.ANNOUNCEMENT, 2)
        assertTrue(StudentExploreFilter.visible(listOf(public), ExploreCategory.ALL, "", true).isEmpty())
    }

    @Test fun searchIncludesEventLocationAndShareUsesOnlyActualContent() {
        val event = item("event:1", ExploreCategory.EVENT, 20, "Game Dev Club", "A game jam").copy(title = "Game Jam", eventDetails = "Nov 14 · BISU Balilihan")
        assertEquals(listOf(event), StudentExploreFilter.visible(listOf(event), ExploreCategory.EVENT, "bisu jam", false))
        assertEquals("Game Dev Club\n\nGame Jam\n\nA game jam\n\nNov 14 · BISU Balilihan", event.shareText)
    }
}
