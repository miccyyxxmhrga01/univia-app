package com.example.kayara

import java.util.Locale

enum class ExploreCategory(val label: Int, val icon: Int) {
    ALL(R.string.explore_all, R.drawable.ic_nav_orgs),
    ANNOUNCEMENT(R.string.explore_announcements, R.drawable.home_megaphone),
    EVENT(R.string.explore_events, R.drawable.home_calendar),
    UPDATE(R.string.explore_updates, R.drawable.home_layers)
}

enum class StudentFeedSource { ALL, CAMPUS, ORGANIZATIONS }

/** A visible server record. Bookmarks only store the key, never copies of private content. */
data class StudentExploreItem(
    val key: String,
    val category: ExploreCategory,
    val createdAt: Long,
    val author: String,
    val role: String,
    val time: String,
    val title: String,
    val body: String,
    val organizationId: String = "",
    val avatarUrl: String = "",
    val images: List<String> = emptyList(),
    val eventDetails: String = "",
    val post: FeedPostModel? = null,
    val saved: Boolean = false,
    val likeReady: Boolean = false,
    val likePending: Boolean = false
) {
    val shareText: String get() = listOf(author, title, body, eventDetails).filter { it.isNotBlank() }.joinToString("\n\n")
}

object StudentExploreFilter {
    fun category(explicit: String, role: String, organizationId: String): ExploreCategory = when (explicit.lowercase(Locale.ROOT)) {
        "event", "events" -> ExploreCategory.EVENT
        "update", "updates" -> ExploreCategory.UPDATE
        "announcement", "announcements" -> ExploreCategory.ANNOUNCEMENT
        else -> if (role.lowercase(Locale.ROOT) in setOf("superadmin", "super_admin", "coordinator") || organizationId == "SUPER_ADMIN")
            ExploreCategory.UPDATE else ExploreCategory.ANNOUNCEMENT
    }

    @JvmOverloads
    fun visible(items: List<StudentExploreItem>, category: ExploreCategory, query: String, savedOnly: Boolean, source: StudentFeedSource = StudentFeedSource.ALL): List<StudentExploreItem> {
        val words = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter(String::isNotBlank)
        return items.asSequence().filter { category == ExploreCategory.ALL || it.category == category }
            .filter { item ->
                val campus = item.organizationId == "SUPER_ADMIN" || item.role.lowercase(Locale.ROOT) in setOf("superadmin", "super_admin", "coordinator")
                when (source) { StudentFeedSource.ALL -> true; StudentFeedSource.CAMPUS -> campus; StudentFeedSource.ORGANIZATIONS -> !campus && item.organizationId.isNotBlank() }
            }
            .filter { !savedOnly || it.saved }
            .filter { item ->
                val searchable = listOf(item.author, item.title, item.body, item.eventDetails).joinToString(" ").lowercase(Locale.ROOT)
                words.all { it in searchable }
            }.sortedWith(compareByDescending<StudentExploreItem> { it.createdAt }.thenBy { it.key }).toList()
    }
}
