package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

class StudentHomeFeedPreviewTest {
    @Test fun publishedTitleAndRealCountersArePreserved() {
        val post = FeedPostModel(postId = "p", posterRole = "coordinator", organizationName = "Campus", textContent = "Enrollment\nPublished details", likeCount = 12, commentCount = 3)
        val item = StudentHomeFeedPreview.item(post, "Enrollment", 42L)
        assertEquals("Enrollment", item.title); assertEquals("Published details", item.body)
        assertEquals("post:p", item.key); assertEquals(42L, item.createdAt)
        assertEquals("Official campus announcement", item.role); assertSame(post, item.post)
        assertEquals(12, item.post!!.likeCount); assertEquals(3, item.post!!.commentCount)
    }

    @Test fun captionFallbackKeepsTheWholeDescriptionAndOnlyValidImageEntries() {
        val item = StudentHomeFeedPreview.item(FeedPostModel(postId = "photo", posterName = "Published author", caption = "One line caption", imageUrls = listOf("", "https://example.org/photo.png")))
        assertEquals("", item.title); assertEquals("One line caption", item.body)
        assertEquals("Published author", item.author); assertEquals(listOf("https://example.org/photo.png"), item.images)
        assertFalse(item.likeReady); assertFalse(item.saved)
    }

    @Test fun anUnrelatedPublishedTitleDoesNotTruncateTheBody() {
        val item = StudentHomeFeedPreview.item(FeedPostModel(textContent = "Full body", organizationName = "Org", posterRole = "org_manager"), "Separate title")
        assertEquals("Separate title", item.title); assertEquals("Full body", item.body)
        assertEquals("Org", item.author); assertEquals("Organization announcement", item.role)
    }

    @Test fun firstShortLineBecomesTitleWithoutInventingMissingDatesOrImages() {
        val item = StudentHomeFeedPreview.item(FeedPostModel(textContent = "Workshop\nActual event details"))
        assertEquals("Workshop", item.title); assertEquals("Actual event details", item.body)
        assertEquals(0L, item.createdAt); assertTrue(item.images.isEmpty()); assertEquals("", item.time)
    }
}
