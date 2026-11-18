package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

class PostShareContentTest {
    @Test fun photoPostsIncludeTheirCaptionAndPhotosWithAppLinksOnlyInChats() {
        val content = PostShareContent.from(FeedPostModel(postId = "post-123", organizationName = "Computer Science Society",
            caption = "Welcome to our workshop", imageUrls = listOf("https://example.com/photo.jpg", "javascript:bad")))
        assertEquals("Computer Science Society\n\nWelcome to our workshop\n\nhttps://example.com/photo.jpg", content.text)
        assertTrue(content.chatText.endsWith("univia://post/post-123"))
        assertFalse(content.text.contains("univia://"))
    }

    @Test fun textOnlyPostsAndNonPostItemsRemainReadable() {
        assertEquals("President\n\nAn update", PostShareContent.from(FeedPostModel(posterName = "President", textContent = "An update")).chatText)
        assertEquals("Event details", PostShareContent("Event details").chatText)
    }

    @Test fun onlyExactPostLinksCanBecomeDatabaseDocumentIds() {
        assertEquals("a_B-12", PostShareContent.postId("univia://post/a_B-12"))
        listOf("", "univia://post/", "univia://post/../users", "univia://post/a/b", "univia://post/a?admin=true",
            "https://post/a", "univia://post/%2f", "univia://post/${"a".repeat(129)}").forEach { assertNull(it, PostShareContent.postId(it)) }
    }
}
