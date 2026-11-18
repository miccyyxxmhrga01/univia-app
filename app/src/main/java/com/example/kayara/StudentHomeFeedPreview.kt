package com.example.kayara

/** Home shows a small preview of the same authorized posts available in Campus Feed. */
internal object StudentHomeFeedPreview {
    const val LIMIT = 3

    fun item(post: FeedPostModel, publishedTitle: String = "", createdAt: Long = 0L): StudentExploreItem {
        val copy = post.textContent.ifBlank { post.caption }.trim()
        val firstLine = copy.substringBefore('\n')
        val title = publishedTitle.trim().ifBlank { if ('\n' in copy && firstLine.length <= 160) firstLine else "" }
        val body = if (title.isNotBlank() && copy.startsWith(title)) copy.removePrefix(title).trim() else copy
        val role = when (post.posterRole.trim().lowercase(java.util.Locale.ROOT)) {
            "superadmin", "super_admin", "coordinator" -> "Official campus announcement"
            "admin", "org_manager", "organization manager" -> "Organization announcement"
            else -> post.posterRole
        }
        return StudentExploreItem("post:${post.postId}", StudentExploreFilter.category(post.postType, post.posterRole, post.organizationId), createdAt,
            post.organizationName.ifBlank { post.posterName }.ifBlank { "UNIVIA" }, role, post.timeAgo, title, body,
            post.organizationId, images = post.imageUrls.filter(String::isNotBlank), post = post)
    }
}
