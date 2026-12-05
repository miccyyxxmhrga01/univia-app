package com.example.kayara

import android.view.View
import android.widget.LinearLayout
import com.example.kayara.CoordinatorKit as K

/** Everything the Organization profile shows. Null lists and counts are still loading. */
internal data class OrganizationProfileState(
    val name: String,
    val code: String = "",
    val category: String = "",
    val description: String = "",
    val founded: String = "",
    val logoUrl: String = "",
    val coverUrl: String = "",
    val advisers: List<String> = emptyList(),
    val recruitmentOpen: Boolean = true,
    val recruitmentInfo: String = "",
    val members: List<OrganizationProfileMember>? = null,
    val posts: Int? = null,
    val activities: Int? = null,
    val canEdit: Boolean = false,
    val uploading: Boolean = false,
    val loaded: Boolean = false,
    val failed: Boolean = false
)

internal data class OrganizationProfileMember(val name: String, val photoUrl: String, val position: String, val officer: Boolean, val info: String)

/**
 * Officer order on member lists: President, Vice President, Secretary, Treasurer, Auditor, PIO, Business
 * Manager, Peace Officer, other positions, then members. Vice President is matched before President.
 */
fun officerRank(position: String, isOfficer: Boolean): Int {
    if (!isOfficer) return 100
    val p = position.trim().lowercase()
    return when {
        p.contains("vice") -> 1
        p.contains("president") -> 0
        p.contains("secretary") -> 2
        p.contains("treasurer") -> 3
        p.contains("auditor") -> 4
        p.contains("pio") || p.contains("public information") -> 5
        p.contains("business") -> 6
        p.contains("sergeant") || p.contains("peace officer") -> 7
        else -> 8
    }
}

/**
 * The organization profile in the shared profile design (user request 2026-11-17: "match the design"): the
 * same header and identity card as My profile, with the cover photo and logo, then Posts, About and Members.
 * One page for everyone; the President and the Coordinator also get Edit and the photo buttons.
 */
internal object OrganizationProfileUi {
    enum class Tab(val label: String) { POSTS("Posts"), ABOUT("About"), MEMBERS("Members") }

    class Actions(
        val back: (() -> Unit)?,
        val edit: () -> Unit,
        val logo: () -> Unit,
        val cover: () -> Unit,
        val tab: (Tab) -> Unit,
        val activities: () -> Unit,
        val retry: () -> Unit
    )

    /** Placeholders older versions saved instead of leaving the field empty. */
    private val NOT_SET = setOf("not specified", "not set", "none", "n/a")
    fun real(value: String) = value.trim().takeUnless { it.lowercase() in NOT_SET }.orEmpty()

    fun render(p: LinearLayout, s: OrganizationProfileState, tab: Tab, a: Actions, posts: View?) {
        K.cancelSkeleton(p)
        p.removeAllViews()
        val editing = s.canEdit && s.loaded && !s.uploading
        AccountScreens.header(p, if (editing) a.edit else null, a.back, "Organization profile", "Edit organization profile")
        if (!s.loaded) {
            if (s.failed) {
                K.revealIfWasLoading(p)
                K.state(p, R.drawable.co_ic_wifi_off, "This organization couldn't load", "Check your connection and try again.", "Try again" to a.retry)
            } else {
                K.loading(p, "Loading organization…", 3, PageSkeletons.Kind.DETAIL)
            }
            return
        }
        // A year only: older editors saved words such as "Not" (from "Not specified") here.
        val founded = s.founded.trim().takeIf { Regex("\\d{4}").matches(it) }.orEmpty()
        val members = s.members
        AccountScreens.organizationIdentity(p, s.name.ifBlank { "Organization" }, s.logoUrl, s.code,
            K.joinMeta(real(s.category).ifBlank { "Student organization" }, founded.takeIf(String::isNotBlank)?.let { "Founded $it" }).toString(),
            listOf(s.code to K.Pill.VIOLET, (if (s.recruitmentOpen) "Open for members" else "Not recruiting") to (if (s.recruitmentOpen) K.Pill.OK else K.Pill.MUTED)),
            real(s.description),
            listOf(AccountScreens.Fact(R.drawable.co_ic_users, K.Tone.VIOLET, "Members", count(members?.size, "member", "No members yet")),
                AccountScreens.Fact(R.drawable.co_ic_calendar, K.Tone.ORANGE, "Activities", count(s.activities, "activity", "None yet", "activities"))),
            AccountScreens.Cover(s.coverUrl, if (editing) a.cover else null), if (editing) a.logo else null)
        if (s.uploading) K.note(p, "Saving the new photo…", gap = 16)

        K.segmented(p, Tab.entries.map { it.label }, tab.ordinal, gap = 16) { a.tab(Tab.entries[it]) }
        when (tab) {
            Tab.POSTS -> when {
                s.posts == null -> K.loading(p, "Loading posts…", 2, PageSkeletons.Kind.EXPLORE)
                s.posts == 0 || posts == null -> K.state(p, R.drawable.co_ic_megaphone, "No posts yet",
                    if (s.canEdit) "Posts you publish to the Campus feed appear here." else "This organization's posts appear here.")
                else -> {
                    (posts.parent as? android.view.ViewGroup)?.removeView(posts)
                    p.addView(posts, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                }
            }
            Tab.ABOUT -> about(p, s, founded, a)
            Tab.MEMBERS -> members(p, members)
        }
        K.revealIfWasLoading(p)
    }

    private fun count(n: Int?, one: String, none: String, many: String = one + "s") = when (n) {
        null -> "…"; 0 -> none; 1 -> "1 $one"; else -> "$n $many"
    }

    private fun about(p: LinearLayout, s: OrganizationProfileState, founded: String, a: Actions) {
        val c = p.context
        K.section(p, "Details")
        K.kv(p, listOfNotNull("Category" to real(s.category).ifBlank { "Student organization" },
            founded.takeIf(String::isNotBlank)?.let { "Founded" to it },
            "Campus" to c.getString(R.string.profile_campus),
            "Membership" to if (s.recruitmentOpen) "Open for new members" else "Not accepting new members"), 20)

        K.section(p, "Advisers")
        val advisers = K.group(p, 20)
        val names = s.advisers.map(::real).filter(String::isNotBlank)
        if (names.isEmpty()) K.row(advisers, K.tile(c, R.drawable.co_ic_user, K.Tone.SLATE), "No adviser listed", if (s.canEdit) "Add advisers with Edit" else null)
        else names.forEachIndexed { i, name -> K.row(advisers, K.tile(c, R.drawable.co_ic_user, K.Tone.SLATE), name, if (names.size > 1) "Adviser ${i + 1}" else "Adviser") }

        real(s.recruitmentInfo).takeIf(String::isNotBlank)?.let {
            K.section(p, "How to join")
            K.prose(p, it, 20)
        }

        K.section(p, "Activities")
        K.row(K.group(p, 8), K.tile(c, R.drawable.co_ic_calendar, K.Tone.ORANGE), "Activities calendar",
            count(s.activities, "activity", "No activities yet", "activities"), click = a.activities)
    }

    private fun members(p: LinearLayout, members: List<OrganizationProfileMember>?) {
        val c = p.context
        if (members == null) { K.loading(p, "Loading members…", 3, PageSkeletons.Kind.LIST); return }
        if (members.isEmpty()) { K.state(p, R.drawable.co_ic_users, "No members yet", "Approved members appear here."); return }
        val officers = members.filter { it.officer }.sortedWith(compareBy<OrganizationProfileMember> { officerRank(it.position, true) }.thenBy { it.name.lowercase() })
        val regular = members.filterNot { it.officer }.sortedBy { it.name.lowercase() }
        if (officers.isNotEmpty()) {
            K.section(p, "Officers · ${officers.size}")
            val group = K.group(p, 20)
            officers.forEach { K.row(group, K.personAvatar(c, it.name, it.photoUrl), it.name, K.joinMeta(it.position.ifBlank { "Officer" }, it.info)) }
        }
        if (regular.isNotEmpty()) {
            K.section(p, "Members · ${regular.size}")
            val group = K.group(p, 8)
            regular.forEach { K.row(group, K.personAvatar(c, it.name, it.photoUrl), it.name, it.info.ifBlank { "Member" }) }
        }
    }
}
