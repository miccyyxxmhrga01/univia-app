package com.example.kayara

/** External apps receive readable text and photo URLs; app-only links stay inside Univia. */
internal data class PostShareContent(val text: String, val postId: String = "") {
    val chatText: String get() = if (validId(postId)) "$text\n\nOpen post in Univia:\nunivia://post/$postId" else text

    companion object {
        private val idPattern = Regex("[A-Za-z0-9_-]{1,128}")
        fun validId(id: String) = idPattern.matches(id)
        fun postId(link: String): String? = link.removePrefix("univia://post/")
            .takeIf { link.startsWith("univia://post/") && validId(it) }
        fun from(post: FeedPostModel) = PostShareContent(
            (listOf(post.organizationName.ifBlank { post.posterName }, post.textContent.ifBlank { post.caption }) +
                post.imageUrls.filter { it.startsWith("https://") }).filter(String::isNotBlank).joinToString("\n\n"), post.postId)
    }
}
