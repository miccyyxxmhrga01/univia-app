package com.example.kayara

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.example.kayara.CoordinatorKit.Pill
import com.example.kayara.CoordinatorKit.Style
import com.example.kayara.CoordinatorKit.Tone
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.example.kayara.CoordinatorKit as K

internal enum class CoordinatorCommand {
    HOME, ORGANIZATIONS, REQUESTS, REPORTS, PROFILE, ORGANIZATION, OFFICERS, MESSAGES, DOCUMENTS, SETTINGS,
    NOTIFICATIONS, APPLICATION, RENEWAL, EVENTS, MANAGE_ACCESS, PROFILE_EDITOR, ANNOUNCEMENTS, LEGACY_DOCUMENTS,
    FILE, STUDENT_PROFILE, EXPORT, SECURITY, LOGOUT, RETRY, REGISTER, PLATFORM_NOTIFICATIONS, ORGANIZATION_TOOLS, FORMS, MEMBERSHIP, REVIEW_MEMBERSHIP,
    /** Page-local: switch the view or filter, flip the sort order, or clear search and filters. */
    FILTER, SORT, RESET_FILTERS
}
internal data class CoordinatorAction(val command: CoordinatorCommand, val id: String = "", val value: String = "")

/**
 * Coordinator workspace pages in the approved redesign. The live workspace and the isolated layout
 * checks use the same renderers; every action still reaches the existing activities and transactions.
 */
internal object CoordinatorScreens {
    private const val DAY = 86_400_000L
    private const val LOADING = "Loading workspace…"

    fun render(parent: LinearLayout, page: CoordinatorPage, data: CoordinatorData, entity: String, filter: Int, query: String,
               action: (CoordinatorAction) -> Unit, oldestFirst: Boolean = false, bar: LinearLayout? = null) {
        parent.removeAllViews()
        bar?.apply { removeAllViews(); visibility = View.GONE }
        val required = when (page) {
            CoordinatorPage.ORGANIZATIONS -> setOf("organizations", "memberships", "organizationRenewals")
            CoordinatorPage.ORGANIZATION -> setOf("organizations", "memberships", "organizationRenewals") + when (filter) {
                1 -> setOf("organizationDocuments", "renewalRequirements")
                3 -> setOf("events")
                else -> emptySet()
            }
            CoordinatorPage.HOME -> setOf("organizations", "organizationRenewals", "adminApplications", "memberships", "events", "organizationDocuments", "renewalRequirements")
            CoordinatorPage.REQUESTS -> setOf("adminApplications", "organizationRenewals", "events", "memberships", "renewalRequirements")
            CoordinatorPage.MEMBERSHIP -> setOf("memberships", "organizations")
            CoordinatorPage.OFFICERS -> setOf("organizationDocuments", "memberships")
            CoordinatorPage.DOCUMENTS -> setOf("organizationDocuments", "renewalRequirements")
            CoordinatorPage.MESSAGES -> setOf("organizations")
            CoordinatorPage.PROFILE, CoordinatorPage.SETTINGS -> emptySet()
            else -> setOf("organizations", "organizationRenewals", "adminApplications", "memberships", "events")
        }
        if (required.any { it in data.failed }) {
            K.state(parent, R.drawable.co_ic_wifi_off, "Workspace data couldn't load", "Check your connection, then try again. Totals stay hidden until the data loads, so nothing shows a false zero.",
                "Try again" to { action(CoordinatorAction(CoordinatorCommand.RETRY)) })
            return
        }
        if (required.any { it !in data.ready }) { K.loading(parent, LOADING, kind = PageSkeletons.coordinator(page).kind); return }
        when (page) {
            CoordinatorPage.HOME -> home(parent, data, action)
            CoordinatorPage.ORGANIZATIONS -> organizations(parent, data, filter, query, action)
            CoordinatorPage.ORGANIZATION -> organization(parent, data, entity, filter, action)
            CoordinatorPage.REQUESTS -> requests(parent, data, filter, query, oldestFirst, action)
            CoordinatorPage.MEMBERSHIP -> membership(parent, data, entity, action, bar)
            CoordinatorPage.REPORTS -> reports(parent, data, filter, action)
            CoordinatorPage.PROFILE -> profile(parent, data, action)
            CoordinatorPage.OFFICERS -> officers(parent, data, filter, query, action)
            CoordinatorPage.MESSAGES -> messages(parent, data, filter, query, action)
            CoordinatorPage.DOCUMENTS -> documents(parent, data, entity, query, action)
            CoordinatorPage.SETTINGS -> settings(parent, data, action)
        }
    }

    // ---------- shared helpers ----------
    private fun now() = System.currentTimeMillis()
    private fun days(ms: Long) = if (ms <= 0) -1 else ((now() - ms) / DAY).toInt().coerceAtLeast(0)
    private fun ago(ms: Long) = when (val d = days(ms)) { -1 -> ""; 0 -> "Today"; 1 -> "Yesterday"; else -> "$d days ago" }
    private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
    private fun date(ms: Long) = if (ms > 0) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms)) else ""
    private fun monthYear(ms: Long) = if (ms > 0) SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(Date(ms)) else ""
    private fun warn(c: Context) = c.getColor(R.color.co_warn)
    /** "Waiting 9 days" in amber with a clock once something has waited a week; otherwise a plain relative date. */
    private fun age(c: Context, ms: Long): CharSequence { val d = days(ms); return if (d >= 7) K.withIcon(c, R.drawable.co_ic_clock, warn(c), "Waiting $d days", 12f) else ago(ms) }
    private fun go(a: (CoordinatorAction) -> Unit, command: CoordinatorCommand, id: String = "", value: String = ""): () -> Unit = { a(CoordinatorAction(command, id, value)) }
    private fun divider(c: Context, start: Int) = View(c).apply { setBackgroundColor(c.getColor(R.color.co_line)) } to
        LinearLayout.LayoutParams(-1, maxOf(1, K.dp(c, 1))).apply { marginStart = K.dp(c, start); marginEnd = K.dp(c, 14) }
    private fun matchesText(query: String, vararg values: String) = query.trim().split(Regex("\\s+")).filter(String::isNotBlank).all { w -> values.any { it.contains(w, true) } }
    private fun orgName(d: CoordinatorData, row: CoordinatorEntry) = d.organization(row.text("organizationId"))?.name ?: row.name
    private fun president(d: CoordinatorData, orgId: String) = d.officers.firstOrNull { it.text("organizationId") == orgId && it.text("position").equals("President", true) }
        ?.let { it.text("fullName").ifBlank { it.text("studentName") } }.orEmpty()
    private fun academicYear(d: CoordinatorData) = d.organizations.map { it.text("currentAcademicYear") }.filter(String::isNotBlank).groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
    private fun packetProgress(d: CoordinatorData, renewal: CoordinatorEntry): Pair<Int, Int> {
        val files = CoordinatorModel.packetFiles(d, renewal)
        val total = CoordinatorModel.renewalDocuments(renewal).size.coerceAtLeast(1)
        return CoordinatorModel.submittedCount(files).coerceAtMost(total) to total
    }

    // ---------- Home ----------
    private class Queue(val title: String, val rows: List<Long>, val icon: Int, val tone: Tone, val meta: String, val open: () -> Unit)
    private fun queues(d: CoordinatorData, a: (CoordinatorAction) -> Unit) = listOf(
        Queue("Renewal packets", d.pendingRenewals.map { it.date }, R.drawable.co_ic_refresh, Tone.VIOLET, "", go(a, CoordinatorCommand.REQUESTS, value = "renewal")),
        Queue("Membership decisions", d.pendingMemberships.map { it.date }, R.drawable.co_ic_user_check, Tone.GREEN, "Approved by Presidents, waiting for you", go(a, CoordinatorCommand.REQUESTS, value = "membership")),
        Queue("Officer lists", d.officerFiles().filter { CoordinatorModel.pending(it.status) }.map { it.date }, R.drawable.co_ic_id_card, Tone.BLUE, "", go(a, CoordinatorCommand.OFFICERS)),
        Queue("Organization applications", d.pendingApplications.map { it.date }, R.drawable.co_ic_flag, Tone.ORANGE, "", go(a, CoordinatorCommand.REQUESTS, value = "application")),
        Queue("Activity proposals", d.activityRequests.map { it.date }, R.drawable.co_ic_calendar, Tone.ROSE, "", go(a, CoordinatorCommand.REQUESTS, value = "activity"))
    ).filter { it.rows.isNotEmpty() }
    private fun greeting(c: Context) = c.getString(when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) { in 0..11 -> R.string.home_morning; in 12..17 -> R.string.home_afternoon; else -> R.string.home_evening })
    private fun home(p: LinearLayout, d: CoordinatorData, a: (CoordinatorAction) -> Unit) {
        val c = p.context
        val wide = K.wide(c) && !K.large(c)
        val left: LinearLayout; val right: LinearLayout
        if (wide) {
            val columns = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            left = K.column(c); right = K.column(c)
            columns.addView(left, LinearLayout.LayoutParams(0, -2, 1.05f).apply { marginEnd = K.dp(c, 18) })
            columns.addView(right, LinearLayout.LayoutParams(0, -2, 1f))
            K.add(p, columns, 0)
        } else { left = p; right = p }
        val queues = queues(d, a)
        val total = queues.sumOf { it.rows.size }
        val oldest = queues.flatMap { it.rows }.filter { it > 0 }.minOrNull() ?: 0L

        // Greeting: half its old height, and it says what is waiting.
        val hero = StudentCampusCard(c)
        val copy = K.column(c).apply { setPadding(K.dp(c, 16), K.dp(c, 16), K.dp(c, 8), K.dp(c, 18)) }
        val year = academicYear(d)
        // Shared eyebrow: keeps "AY 2026‑2027" on one line (it used to split as "AY / 2026–2027").
        copy.addView(K.text(c, K.eyebrow(year), 11f, 1, c.getColor(R.color.co_violet)))
        val first = d.profile?.text("fullName").orEmpty().trim().split(Regex("\\s+")).firstOrNull().orEmpty().ifBlank { "Coordinator" }
        copy.addView(K.text(c, "${greeting(c)}, $first", 19f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 4) })
        val summary = if (total == 0) SpannableStringBuilder("Nothing is waiting for you right now.") else SpannableStringBuilder().apply {
            val lead = plural(total, "item"); append(lead)
            setSpan(StyleSpan(Typeface.BOLD), 0, lead.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(if (total == 1) " needs your decision." else " need your decision.")
            if (oldest > 0) append(" The oldest has waited ${plural(days(oldest), "day")}.")
        }
        copy.addView(K.text(c, summary, 12f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 6) })
        hero.addView(copy, FrameLayout.LayoutParams(-1, -2))
        K.add(left, hero, 20)

        K.section(left, "Needs your action", if (total > 0) K.count(c, total) else null)
        if (queues.isEmpty()) K.state(left, R.drawable.co_ic_check_circle, "You're all caught up", "New renewals, applications and officer lists will appear here.", gap = 20)
        else {
            val g = K.group(left, 20)
            queues.forEach { q ->
                val waited = days(q.rows.filter { it > 0 }.minOrNull() ?: 0L)
                val wait = when { waited < 0 -> ""; waited == 0 -> "Arrived today"; else -> "Oldest waiting ${plural(waited, "day")}" }
                val meta: CharSequence = if (waited >= 7) K.withIcon(c, R.drawable.co_ic_clock, warn(c), wait, 12f) else q.meta.ifBlank { wait }
                K.row(g, K.tile(c, q.icon, q.tone), q.title, meta, K.count(c, q.rows.size), click = q.open).contentDescription = "${q.title}, ${q.rows.size} waiting. $wait"
            }
        }

        val orgs = d.organizations
        val status = { s: CoordinatorOrgStatus -> orgs.count { d.orgStatus(it) == s } }
        val pending = d.pendingApplications + d.pendingRenewals + d.activityRequests + d.pendingMemberships
        val aged = pending.count { days(it.date) >= 7 }
        val complete = d.pendingRenewals.count { packetProgress(d, it).let { (up, all) -> up >= all } }
        K.section(right, "Overview", K.link(c, "Reports", go(a, CoordinatorCommand.REPORTS)))
        K.grid(right, listOf(
            K.metric(c, "Organizations", orgs.size.toString(), "${status(CoordinatorOrgStatus.ACTIVE)} active · ${status(CoordinatorOrgStatus.RENEWAL)} for renewal", R.drawable.co_ic_building, Tone.VIOLET, go(a, CoordinatorCommand.ORGANIZATIONS)),
            K.metric(c, "Pending requests", pending.size.toString(), if (aged > 0) "$aged waiting 7+ days" else "None older than a week", R.drawable.co_ic_inbox, Tone.ORANGE, go(a, CoordinatorCommand.REQUESTS)),
            K.metric(c, "Renewals in review", d.pendingRenewals.size.toString(), if (d.pendingRenewals.isEmpty()) "No packets waiting" else "$complete complete · ${d.pendingRenewals.size - complete} incomplete", R.drawable.co_ic_refresh, Tone.BLUE, go(a, CoordinatorCommand.REQUESTS, value = "renewal")),
            K.metric(c, "Active officers", d.officers.size.toString(), "Across ${plural(d.officers.map { it.text("organizationId") }.distinct().size, "organization")}", R.drawable.co_ic_users, Tone.GREEN, go(a, CoordinatorCommand.OFFICERS))
        ), if (K.large(c)) 1 else 2, bottom = 20)

        // Tools holds only places without a tab (the old Quick Actions repeated the dock).
        K.section(right, "Tools")
        // Two wide columns with a caption each (user request 2026-11-18: the tools needed work). In three narrow
        // columns "Announcements" split mid-word and "Forms & requirements" shrank below its neighbours.
        K.grid(right, listOf(
            UniviaGlass.tool(c, "Forms & requirements", "Registration, renewal and submissions", R.drawable.co_ic_clipboard, UniviaGlass.Gem.VIOLET, go(a, CoordinatorCommand.FORMS)),
            UniviaGlass.tool(c, "President access", "Assign or replace Presidents", R.drawable.co_ic_shield, UniviaGlass.Gem.BLUE, go(a, CoordinatorCommand.MANAGE_ACCESS)),
            UniviaGlass.tool(c, "Officer documents", "Review officer lists", R.drawable.co_ic_id_card, UniviaGlass.Gem.of(Tone.GREEN), go(a, CoordinatorCommand.OFFICERS)),
            UniviaGlass.tool(c, "Announcements", "Post to the campus feed", R.drawable.co_ic_megaphone, UniviaGlass.Gem.ORANGE, go(a, CoordinatorCommand.ANNOUNCEMENTS)),
            UniviaGlass.tool(c, "Messages", "Managers and officers", R.drawable.co_ic_message, UniviaGlass.Gem.VIOLET, go(a, CoordinatorCommand.MESSAGES)),
            UniviaGlass.tool(c, "Documents", "Submitted files and signatures", R.drawable.co_ic_file, UniviaGlass.Gem.BLUE, go(a, CoordinatorCommand.DOCUMENTS))
        ), 2, bottom = 8, equal = true)
    }

    // ---------- Organizations ----------
    private fun organizations(p: LinearLayout, d: CoordinatorData, filter: Int, query: String, a: (CoordinatorAction) -> Unit) {
        val c = p.context
        val wanted = listOf(null, CoordinatorOrgStatus.ACTIVE, CoordinatorOrgStatus.RENEWAL, CoordinatorOrgStatus.INACTIVE).getOrNull(filter)
        val rows = d.organizations.filter { CoordinatorModel.matches(it, query) && (wanted == null || d.orgStatus(it) == wanted) }.sortedBy { it.name.lowercase() }
        if (rows.isEmpty()) {
            val narrowed = filter != 0 || query.isNotBlank()
            K.state(p, R.drawable.co_ic_search, "No organizations match", if (query.isNotBlank()) "Nothing matches “${query.trim()}” in this view."
                else "There are no organizations in this view yet. Students request new organizations, and you approve them in Requests.",
                if (narrowed) "Clear search and filter" to go(a, CoordinatorCommand.RESET_FILTERS) else "Open requests" to go(a, CoordinatorCommand.REQUESTS, value = "application"))
        } else {
            K.add(p, K.secondary(c, "${plural(rows.size, "organization")} · A to Z", 12f), 8)
            val g = K.group(p)
            rows.forEach { org ->
                // The stored memberCount can lag behind approvals; never show fewer than the live approved count.
                val count = CoordinatorModel.memberCount(d, org).toInt()
                K.row(g, K.orgAvatar(c, org), org.name, listOf(org.text("shortCode"), plural(count, "member")).filter(String::isNotBlank).joinToString("  ·  "),
                    K.orgStatusPill(c, d.orgStatus(org)), click = go(a, CoordinatorCommand.ORGANIZATION, org.id))
            }
        }
        K.row(K.group(p, 0), K.tile(c, R.drawable.co_ic_clipboard, Tone.SLATE), "Forms & requirements", "Configure registration, renewal and submission requirements.", click = go(a, CoordinatorCommand.FORMS))
    }
    private fun officerRows(p: LinearLayout, rows: List<CoordinatorEntry>, a: (CoordinatorAction) -> Unit) {
        val c = p.context
        if (rows.isEmpty()) { K.state(p, R.drawable.co_ic_users, "No assigned officers", "Officers appear here after the President assigns them.", gap = 20); return }
        val g = K.group(p, 20)
        rows.forEach { m ->
            val name = m.text("fullName").ifBlank { m.text("studentName") }.ifBlank { "Officer" }
            K.row(g, K.personAvatar(c, name, m.text("profileImageUrl")), name, m.text("position").ifBlank { "Assigned officer" }, click = go(a, CoordinatorCommand.STUDENT_PROFILE, m.text("studentId")))
        }
    }
    private fun organization(p: LinearLayout, d: CoordinatorData, id: String, filter: Int, a: (CoordinatorAction) -> Unit) {
        val c = p.context
        val org = d.organization(id) ?: run { K.state(p, R.drawable.co_ic_info, "This organization is unavailable", "It may have been removed. Go back to the list."); return }
        val officers = d.officers.filter { it.text("organizationId") == id }
        val card = K.card(p)
        K.identity(card, K.orgAvatar(c, org, 56), org.name, listOf(org.text("shortCode"), org.text("currentAcademicYear").takeIf(String::isNotBlank)?.let { "AY $it" }.orEmpty()).filter(String::isNotBlank).joinToString(" · "))
        val head = president(d, id)
        val presidentFact: View = when {
            head.isNotBlank() -> K.fact(c, R.drawable.co_ic_shield, "President: $head")
            org.text("adminUid").isNotBlank() -> K.fact(c, R.drawable.co_ic_shield, "President assigned")
            else -> K.secondary(c, K.withIcon(c, R.drawable.co_ic_alert, warn(c), "No President assigned", 12f), 12f)
        }
        K.metaFlow(card, listOf(K.orgStatusPill(c, d.orgStatus(org)), presidentFact))
        val renewal = d.renewals.filter { it.text("organizationId") == id && it.status == "approved" }.maxByOrNull { it.date }
        K.facts(card, listOf(CoordinatorModel.memberCount(d, org).toString() to "Members", officers.size.toString() to "Officers",
            monthYear(org.number("createdAt") ?: 0L).ifBlank { "—" } to "Registered",
            monthYear(renewal?.let { it.number("approvedAt") ?: it.date } ?: 0L).ifBlank { "None" } to "Last renewal"))
        K.segmented(p, listOf("Overview", "Documents", "Officers", "Activity"), filter) { a(CoordinatorAction(CoordinatorCommand.FILTER, value = it.toString())) }
        when (filter) {
            0 -> {
                val description = org.text("description").ifBlank { org.text("organizationDescription") }.ifBlank { org.text("recruitmentInfo") }
                if (description.isNotBlank()) { K.section(p, "About"); K.prose(p, description, 20) }
                val year = org.text("currentAcademicYear")
                K.section(p, if (year.isBlank()) "Officer council" else "Officer council · AY $year",
                    if (officers.size > 3) K.link(c, "See all ${officers.size}") { a(CoordinatorAction(CoordinatorCommand.FILTER, value = "2")) } else null)
                officerRows(p, officers.take(3), a)
                K.section(p, "Management")
                val g = K.group(p, 0)
                K.row(g, K.tile(c, R.drawable.co_ic_shield, Tone.BLUE), "Manage President access", "Assign, replace or remove this organization's President.", click = go(a, CoordinatorCommand.MANAGE_ACCESS, id))
                K.row(g, K.tile(c, R.drawable.co_ic_sliders, Tone.VIOLET), "Organization profile", "Edit the name, logo and cover photo; view posts and members.", click = go(a, CoordinatorCommand.ORGANIZATION_TOOLS, id))
                K.row(g, K.tile(c, R.drawable.co_ic_message, Tone.GREEN), "Officers & management chat", "Open the current officers' group conversation.", click = go(a, CoordinatorCommand.MESSAGES, id, "officers"))
            }
            1 -> documents(p, d, id, "", a)
            2 -> officerRows(p, officers, a)
            else -> {
                val events = d.entries("events").filter { it.text("organizationId") == id }
                if (events.isEmpty()) K.state(p, R.drawable.co_ic_calendar, "No published activities yet", "Activities this organization publishes will appear here.", gap = 0)
                else {
                    val g = K.group(p, 0)
                    events.forEach { e -> K.row(g, K.tile(c, R.drawable.co_ic_calendar, Tone.ROSE), e.text("title").ifBlank { "Activity" },
                        listOf(e.text("date"), e.text("time"), e.text("location").ifBlank { e.text("venue") }).filter(String::isNotBlank).joinToString(" · "),
                        click = go(a, CoordinatorCommand.EVENTS, id, org.name)) }
                }
            }
        }
    }

    // ---------- Requests ----------
    private class Request(val row: CoordinatorEntry, val title: String, val icon: Int, val tone: Tone, val detail: String, val extra: String, val open: () -> Unit)
    private fun requestRows(d: CoordinatorData, filter: Int, a: (CoordinatorAction) -> Unit) = buildList {
        if (filter == 0 || filter == 1) d.pendingApplications.forEach {
            add(Request(it, it.name, R.drawable.co_ic_flag, Tone.ORANGE, "New organization application",
                it.text("fullName").ifBlank { it.text("applicantName") }.takeIf(String::isNotBlank)?.let { by -> "By $by" }.orEmpty(), go(a, CoordinatorCommand.APPLICATION, it.id, it.name)))
        }
        if (filter == 0 || filter == 2) d.pendingRenewals.forEach {
            val (up, total) = packetProgress(d, it)
            add(Request(it, it.name, R.drawable.co_ic_refresh, Tone.VIOLET, listOf("Renewal", it.text("academicYear").takeIf(String::isNotBlank)?.let { y -> "AY $y" }.orEmpty()).filter(String::isNotBlank).joinToString(" · "),
                "$up/$total files", go(a, CoordinatorCommand.RENEWAL, it.id, it.name)))
        }
        if (filter == 0 || filter == 3) d.activityRequests.forEach {
            val org = orgName(d, it)
            add(Request(it, org, R.drawable.co_ic_calendar, Tone.ROSE, "Activity · ${it.text("title").ifBlank { "Proposal" }}", it.text("date"),
                go(a, CoordinatorCommand.EVENTS, it.text("organizationId"), org)))
        }
        if (filter == 0 || filter == 4) d.pendingMemberships.forEach {
            add(Request(it, it.text("fullName").ifBlank { it.text("studentName") }.ifBlank { "Student applicant" }, R.drawable.co_ic_user_check, Tone.GREEN,
                "Membership · ${orgName(d, it)}", "President approved", go(a, CoordinatorCommand.MEMBERSHIP, it.id, it.name)))
        }
    }
    private fun requests(p: LinearLayout, d: CoordinatorData, filter: Int, query: String, oldestFirst: Boolean, a: (CoordinatorAction) -> Unit) {
        val c = p.context
        val rows = requestRows(d, filter, a).filter { CoordinatorModel.matches(it.row, query) || matchesText(query, it.title, it.detail) }
            .let { list -> if (oldestFirst) list.sortedBy { it.row.date } else list.sortedByDescending { it.row.date } }
        if (rows.isEmpty()) {
            val plain = filter == 0 && query.isBlank()
            K.state(p, R.drawable.co_ic_inbox, if (plain) "No requests are waiting for you" else "No requests match",
                if (plain) "New applications, renewals and proposals will appear here." else "No requests match this filter or search.",
                if (plain) null else "Show all requests" to go(a, CoordinatorCommand.RESET_FILTERS), gap = 20)
        } else {
            val tools = K.hRow(c)
            tools.addView(K.secondary(c, plural(rows.size, "request"), 12f), LinearLayout.LayoutParams(0, -2, 1f))
            tools.addView(K.text(c, K.withIcon(c, R.drawable.co_ic_sort, c.getColor(R.color.co_violet), if (oldestFirst) "Oldest first" else "Newest first", 12f), 12f, 1, c.getColor(R.color.co_violet)).apply {
                minHeight = K.dp(c, 44); gravity = Gravity.CENTER_VERTICAL; setPadding(K.dp(c, 8), 0, K.dp(c, 4), 0)
                contentDescription = "Sorted ${if (oldestFirst) "oldest" else "newest"} first. Double-tap to change."
                isClickable = true; isFocusable = true; setOnClickListener { a(CoordinatorAction(CoordinatorCommand.SORT)) }; CoordinatorUi.interactive(this, 12)
            })
            K.add(p, tools, 4)
            val g = K.group(p, 20)
            rows.forEach { r ->
                val meta = SpannableStringBuilder(r.detail).append("\n").append(K.joinMeta(age(c, r.row.date), r.extra))
                K.row(g, K.tile(c, r.icon, r.tone), r.title, meta, click = r.open)
            }
        }
        val off = d.officerFiles().count { CoordinatorModel.pending(it.status) }
        K.section(p, "Related queue")
        K.row(K.group(p, 0), K.tile(c, R.drawable.co_ic_id_card, Tone.BLUE), "Officer documents",
            if (off > 0) "${plural(off, "officer list")} waiting for review" else "No officer lists waiting", if (off > 0) K.count(c, off) else null, click = go(a, CoordinatorCommand.OFFICERS))
    }

    // ---------- Membership decision ----------
    private fun step(c: Context, done: Boolean, title: String, detail: String) = K.hRow(c).apply {
        gravity = Gravity.TOP
        addView(FrameLayout(c).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (done) 0xFFDCEFE5.toInt() else 0xFFEFE7FD.toInt()) }
            addView(K.icon(c, if (done) R.drawable.co_ic_check else R.drawable.co_ic_clock, if (done) 0xFF276653.toInt() else 0xFF6D28D9.toInt(), 14), FrameLayout.LayoutParams(K.dp(c, 14), K.dp(c, 14), Gravity.CENTER))
        }, LinearLayout.LayoutParams(K.dp(c, 26), K.dp(c, 26)))
        addView(K.column(c).apply {
            addView(K.text(c, title, 12f, 1))
            if (detail.isNotBlank()) addView(K.secondary(c, detail, 12f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 2) })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = K.dp(c, 12); topMargin = K.dp(c, 3) })
    }
    private fun membership(p: LinearLayout, d: CoordinatorData, id: String, a: (CoordinatorAction) -> Unit, bar: LinearLayout?) {
        val c = p.context
        val m = d.members.firstOrNull { it.id == id } ?: run { K.state(p, R.drawable.co_ic_info, "This application is unavailable", "It may have been withdrawn or already decided."); return }
        val org = d.organization(m.text("organizationId"))
        val name = m.text("fullName").ifBlank { m.text("studentName") }.ifBlank { "Student applicant" }
        val awaiting = m.text("approvalStage") == "coordinator" && m.status == "pending"
        val form = m.values["form"] as? Map<*, *>
        val formTitle = listOf(form?.get("title")?.toString().orEmpty().ifBlank { "Membership Application" }, (form?.get("version") as? Number)?.let { "version ${it.toInt()}" }.orEmpty())
            .filter(String::isNotBlank).joinToString(" · ")
        val card = K.card(p, 20)
        K.identity(card, K.personAvatar(c, name, m.text("profileImageUrl"), 48), name, listOf(m.text("studentSchoolId"), m.text("course")).filter(String::isNotBlank).joinToString(" · "))
        K.metaFlow(card, listOf(if (awaiting) K.pill(c, "Your decision", Pill.VIOLET) else K.statusPill(c, m.status.replaceFirstChar { it.uppercase() }),
            K.fact(c, R.drawable.co_ic_building, org?.name ?: m.name)), 0)
        K.section(p, "Progress")
        val steps = K.card(p, 20)
        steps.addView(step(c, true, "Submitted", listOf(date(m.number("dateApplied") ?: m.date), formTitle).filter(String::isNotBlank).joinToString(" · ")))
        if (m.text("approvalStage") == "coordinator") steps.addView(step(c, true, "Approved by the President", ""), LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 12) })
        val code = org?.text("shortCode").orEmpty().ifBlank { "This organization" }
        steps.addView(step(c, false, if (awaiting) "Your decision" else "Decision", if (awaiting) "$code's membership form requires Coordinator approval after the President." else "Status: ${m.status}"),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 12) })
        val googleFormUrl = form?.get("googleFormUrl") as? String
        if (googleFormUrl != null && GoogleForms.valid(googleFormUrl)) {
            K.section(p, "Google Form application")
            K.note(p, "The applicant reports submitting the Google Form. Check their response and match their university email or Student ID before approving.")
            K.row(K.group(p, 20), K.tile(c, R.drawable.co_ic_external, Tone.BLUE), "Open application form", "The published form used for this request.") { openUrl(c, googleFormUrl) }
        }
        m.text("applicationNote").takeIf(String::isNotBlank)?.let { K.section(p, "Applicant's note"); K.prose(p, it, 20) }
        val answers = (m.values["answerSummary"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
        if (answers.isNotEmpty()) {
            K.section(p, "Answers", (form?.get("version") as? Number)?.let { K.secondary(c, "Version ${it.toInt()}", 12f) })
            val g = K.group(p, 20)
            answers.forEachIndexed { i, answer ->
                if (i > 0) divider(c, 14).let { (v, lp) -> g.addView(v, lp) }
                g.addView(K.column(c).apply {
                    setPadding(K.dp(c, 16), K.dp(c, 12), K.dp(c, 16), K.dp(c, 12))
                    addView(K.secondary(c, answer["label"]?.toString().orEmpty(), 11f))
                    addView(K.text(c, answer["answer"]?.toString().orEmpty().ifBlank { "No answer" }, 13f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 3) })
                })
            }
        }
        val files = parseSubmittedDocuments(m.values["submittedDocuments"])
        val required = if (form != null) emptyList() else parseRecruitmentRequirements(org?.values?.get("recruitmentRequirements"))
        K.section(p, "Attachments")
        if (files.isEmpty() && required.isEmpty()) K.state(p, R.drawable.co_ic_paperclip, "No attachments", "No uploaded requirements are attached to this application.", gap = 20)
        else {
            val g = K.group(p, 20)
            if (required.isNotEmpty()) required.forEach { req ->
                val file = files.firstOrNull { it.requirementId == req.id && it.url.isNotBlank() }
                K.row(g, K.tile(c, R.drawable.co_ic_paperclip, Tone.SLATE), req.title, file?.fileName.orEmpty(), K.statusPill(c, if (file == null) "Missing" else "Uploaded"),
                    click = file?.let { go(a, CoordinatorCommand.FILE, it.url, "attachment") })
            } else files.forEach { file -> K.row(g, K.tile(c, R.drawable.co_ic_paperclip, Tone.SLATE), file.title, file.fileName, click = go(a, CoordinatorCommand.FILE, file.url, "attachment")) }
        }
        val earlier = m.text("managerMessage").ifBlank { m.text("rejectionReason") }
        if (earlier.isNotBlank()) { K.section(p, "Earlier remarks"); K.prose(p, earlier, 20) }
        // The existing decision handler reads this field; the reason sheet fills it before a reject or revision.
        val remarks = EditText(c).apply { this.id = R.id.orgWorkspaceRemarks; visibility = View.GONE }
        p.addView(remarks)
        if (bar != null && m.status in setOf("pending", "revision") && m.text("approvalStage") != "president") {
            val settings = form?.get("settings") as? Map<*, *>
            fun reason(decision: String, title: String, body: String, label: String) = K.reasonSheet(c, title, body, label,
                if (decision == "rejected") "Explain why this application is rejected" else "List what needs to change", "Shared with the applicant.", "Continue", decision == "rejected") { text ->
                remarks.setText(text); a(CoordinatorAction(CoordinatorCommand.REVIEW_MEMBERSHIP, id, decision))
            }
            val buttons = mutableListOf(K.button(c, "Reject", Style.DANGER) { reason("rejected", "Reject $name?", "The applicant is notified with your reason.", "Reason for rejection") })
            if (settings?.get("allowRevisions") != false) buttons += K.button(c, "Request revision", Style.SECONDARY) {
                reason("revision", "Request changes?", "$name can resubmit the form with your requested changes and their earlier answers.", "Requested changes")
            }
            buttons += K.button(c, "Approve", Style.PRIMARY, R.drawable.co_ic_check) { remarks.setText(""); a(CoordinatorAction(CoordinatorCommand.REVIEW_MEMBERSHIP, id, "approved")) }
            bar.addView(K.decisionBar(c, buttons), LinearLayout.LayoutParams(-1, -2))
            bar.visibility = View.VISIBLE
        }
    }

    // ---------- Officer documents ----------
    private fun officers(p: LinearLayout, d: CoordinatorData, filter: Int, query: String, a: (CoordinatorAction) -> Unit) {
        val c = p.context
        val rows = d.officerFiles().filter { CoordinatorModel.matches(it, query) && when (filter) { 0 -> CoordinatorModel.pending(it.status); 1 -> it.status == "approved"; else -> !CoordinatorModel.pending(it.status) && it.status != "approved" } }
        if (rows.isEmpty()) K.state(p, R.drawable.co_ic_id_card, "Nothing in this view", "No officer-list documents in this view. Reviews use uploaded organization documents; an assigned position alone is not a validation submission.", gap = 20)
        else {
            val g = K.group(p, 20)
            rows.forEach { file ->
                val org = d.organization(file.text("organizationId"))
                val classified = file.text("documentPurpose").isNotBlank()
                val meta = SpannableStringBuilder(listOf(file.text("fileName").ifBlank { "Officer list" }, date(file.date)).filter(String::isNotBlank).joinToString(" · ")).append("\n")
                    .append(if (classified) "Classified as an officer list" else K.withIcon(c, R.drawable.co_ic_alert, warn(c), "Matched by filename. Confirm the purpose in details.", 12f))
                val pill = when {
                    CoordinatorModel.pending(file.status) -> K.pill(c, "For review", Pill.VIOLET)
                    file.status == "approved" -> K.pill(c, "Approved", Pill.OK)
                    else -> K.statusPill(c, file.status.replaceFirstChar { it.uppercase() }.ifBlank { "Reviewed" })
                }
                K.row(g, K.orgAvatar(c, org), org?.name ?: file.name, meta, pill, below = true, click = go(a, CoordinatorCommand.FILE, file.id, "organizationDocuments"))
            }
        }
        val assigned = d.officers.filter { CoordinatorModel.matches(it, query) }
        K.section(p, "Assigned officers", K.secondary(c, assigned.size.toString(), 12f))
        if (assigned.isEmpty()) K.state(p, R.drawable.co_ic_users, "No assigned officers", "Officers appear after Presidents assign them.", gap = 0)
        else {
            val g = K.group(p, 0)
            assigned.take(40).forEach { m ->
                val name = m.text("fullName").ifBlank { m.text("studentName") }.ifBlank { "Officer" }
                K.row(g, K.personAvatar(c, name, m.text("profileImageUrl")), name, listOf(m.text("position").ifBlank { "Assigned officer" }, d.organization(m.text("organizationId"))?.text("shortCode").orEmpty())
                    .filter(String::isNotBlank).joinToString(" · "), click = go(a, CoordinatorCommand.STUDENT_PROFILE, m.text("studentId")))
            }
        }
    }

    // ---------- Reports ----------
    private fun kpi(c: Context, value: Int, label: String, sub: String) = K.column(c).apply {
        background = K.surface(c, CoordinatorSurface.RAISED, 18f); setPadding(K.dp(c, 16), K.dp(c, 14), K.dp(c, 14), K.dp(c, 16))
        addView(K.text(c, value.toString(), 26f, 1, c.getColor(R.color.co_deep)).apply { fontFeatureSettings = "tnum" })
        addView(K.text(c, label, 12f, 1), LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 4) })
        addView(K.secondary(c, sub, 11f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 2) })
        contentDescription = "$label, $value. $sub"; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    private fun pct(n: Int, total: Int) = if (total == 0) 0 else Math.round(n * 100f / total)
    private fun reports(p: LinearLayout, d: CoordinatorData, filter: Int, a: (CoordinatorAction) -> Unit) {
        val c = p.context
        val n = d.organizations.size
        val counts = CoordinatorOrgStatus.entries.associateWith { s -> d.organizations.count { d.orgStatus(it) == s } }
        fun count(s: CoordinatorOrgStatus) = counts.getValue(s)
        K.grid(p, listOf(
            kpi(c, n, "Total organizations", "All statuses"),
            kpi(c, count(CoordinatorOrgStatus.ACTIVE), "Active", "${pct(count(CoordinatorOrgStatus.ACTIVE), n)}% of total"),
            kpi(c, count(CoordinatorOrgStatus.RENEWAL), "For renewal", "${pct(count(CoordinatorOrgStatus.RENEWAL), n)}% of total"),
            kpi(c, count(CoordinatorOrgStatus.INACTIVE), "Inactive", "${pct(count(CoordinatorOrgStatus.INACTIVE), n)}% of total")
        ), 2, bottom = 16)

        val donutCard = K.card(p, 16)
        val head = K.hRow(c)
        head.addView(K.text(c, "Renewal status", 15f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(K.secondary(c, plural(n, "organization"), 12f))
        K.add(donutCard, head, 12)
        val body = if (K.large(c)) K.column(c).apply { gravity = Gravity.CENTER_HORIZONTAL } else K.hRow(c)
        val labels = listOf("Active", "For renewal", "Inactive", "Status unavailable")
        body.addView(CoordinatorChart(c, CoordinatorChart.Kind.DONUT).apply {
            id = R.id.coordinatorChart
            values = CoordinatorOrgStatus.entries.map { count(it) }
            names = labels
        }, LinearLayout.LayoutParams(K.dp(c, 132), K.dp(c, 132)))
        val legend = K.column(c)
        CoordinatorOrgStatus.entries.forEachIndexed { i, s ->
            val row = K.hRow(c).apply { minimumHeight = K.dp(c, 28) }
            row.addView(View(c).apply { background = GradientDrawable().apply { cornerRadius = K.dp(c, 3).toFloat(); if (i == 3) setStroke(K.dp(c, 2), CoordinatorChart.COLORS[i]) else setColor(CoordinatorChart.COLORS[i]) } },
                LinearLayout.LayoutParams(K.dp(c, 10), K.dp(c, 10)))
            row.addView(K.text(c, labels[i], 12f), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = K.dp(c, 8) })
            row.addView(K.text(c, count(s).toString(), 12f, 1, c.getColor(R.color.co_deep)).apply { fontFeatureSettings = "tnum" })
            row.addView(K.secondary(c, "${pct(count(s), n)}%", 12f).apply { gravity = Gravity.END; fontFeatureSettings = "tnum" }, LinearLayout.LayoutParams(K.dp(c, 44), -2))
            row.contentDescription = "${labels[i]}: ${count(s)}, ${pct(count(s), n)} percent"; row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            legend.addView(row)
        }
        body.addView(legend, if (K.large(c)) LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 12) } else LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = K.dp(c, 18) })
        donutCard.addView(body)

        val trendCard = K.card(p, 16)
        K.add(trendCard, K.text(c, "Submissions, last 6 months", 15f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, 10)
        // The filter only ever changed this chart, so it now lives inside it.
        K.segmented(trendCard, listOf("Overview", "Applications", "Renewals", "Activities"), filter, small = true, gap = 12) { a(CoordinatorAction(CoordinatorCommand.FILTER, value = it.toString())) }
        val trend = when (filter) { 1 -> d.applications; 2 -> d.renewals; 3 -> d.entries("events"); else -> d.applications + d.renewals }
        val values = CoordinatorModel.monthlyCounts(trend, now())
        val months = (5 downTo 0).map { back -> Calendar.getInstance().apply { add(Calendar.MONTH, -back) }.let { SimpleDateFormat("MMM", Locale.getDefault()).format(it.time) } }
        trendCard.addView(CoordinatorChart(c, CoordinatorChart.Kind.LINE).apply { this.values = values; names = months }, LinearLayout.LayoutParams(-1, -2))
        val total = values.sum(); val peak = values.maxOrNull() ?: 0
        val what = listOf("applications and renewals", "organization applications", "renewal packets", "activity proposals").getOrElse(filter) { "submissions" }
        val sentence = if (total == 0) "No submissions in the last 6 months." else "$total $what since ${months.first()}. Peak: ${months[values.indexOf(peak)]} ($peak)."
        K.add(trendCard, K.secondary(c, sentence + if (filter == 0 && total > 0) " Overview counts applications and renewals." else "", 12f).apply { setPadding(0, K.dp(c, 8), 0, 0) }, 0)

        val export = K.card(p, 8)
        K.identity(export, K.tile(c, R.drawable.co_ic_download, Tone.BLUE), "Organization report", "CSV · ${plural(n, "organization")} · name, code, status, members, academic year")
        K.add(export, K.button(c, "Generate report", Style.PRIMARY) { a(CoordinatorAction(CoordinatorCommand.EXPORT)) }.apply {
            isEnabled = "organizations" in d.ready && "organizations" !in d.failed && "memberships" !in d.failed
        }, 0)
    }

    // ---------- Messages ----------
    private fun preview(d: CoordinatorData, room: String) = d.entries("chatPreviews").firstOrNull { it.id == room }
    private fun previewTime(ms: Long): String {
        if (ms <= 0) return ""
        val then = Calendar.getInstance().apply { timeInMillis = ms }; val today = Calendar.getInstance()
        return when {
            then.get(Calendar.YEAR) == today.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) -> DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))
            days(ms) <= 1 -> "Yesterday"
            else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(ms))
        }
    }
    private fun previewText(entry: CoordinatorEntry?, fallback: String): String {
        entry ?: return fallback
        val message = entry.text("text").ifBlank { return fallback }
        val sender = entry.text("senderName").split(Regex("\\s+")).firstOrNull().orEmpty()
        return if (sender.isBlank()) message else "$sender: $message"
    }
    private fun timeLabel(c: Context, entry: CoordinatorEntry?) = entry?.number("createdAt")?.let(::previewTime)?.takeIf(String::isNotBlank)?.let { K.secondary(c, it, 11f) }
    private fun messages(p: LinearLayout, d: CoordinatorData, filter: Int, query: String, a: (CoordinatorAction) -> Unit) {
        val c = p.context
        if (filter != 1 && matchesText(query, "Organization Managers")) {
            val last = preview(d, ChatActivity.ADMINS_ROOM_ID)
            K.section(p, "Pinned")
            K.row(K.group(p, 20), K.tile(c, R.drawable.co_ic_users, Tone.VIOLET), "Organization Managers", previewText(last, "Existing Coordinator and organization-manager group."),
                timeLabel(c, last), click = go(a, CoordinatorCommand.MESSAGES, value = "managers"))
        }
        if (filter != 2) {
            val orgs = d.organizations.filter { CoordinatorModel.matches(it, query) }
                .sortedWith(compareByDescending<CoordinatorEntry> { preview(d, it.id)?.number("createdAt") ?: 0L }.thenBy { it.name.lowercase() })
            if (orgs.isEmpty()) { if (filter == 1 || query.isNotBlank()) K.state(p, R.drawable.co_ic_message, "No conversations match", "Try another name or code.", gap = 0); return }
            K.section(p, "Organizations")
            val g = K.group(p, 0)
            orgs.forEach { org ->
                val last = preview(d, org.id)
                K.row(g, K.orgAvatar(c, org), org.name, previewText(last, "Organization conversation"), timeLabel(c, last), click = go(a, CoordinatorCommand.MESSAGES, org.id, org.name))
            }
        }
    }

    // ---------- Profile and settings (shared AccountScreens layout, the same in every role) ----------
    private fun profile(p: LinearLayout, d: CoordinatorData, a: (CoordinatorAction) -> Unit) {
        val profile = d.profile
        val name = profile?.text("fullName").orEmpty().ifBlank { "Coordinator" }
        AccountScreens.identity(p, name, profile?.text("profileImageUrl").orEmpty(), "", profile?.text("email").orEmpty(),
            listOf("Coordinator" to Pill.VIOLET),
            listOf(AccountScreens.Fact(R.drawable.co_ic_building, Tone.VIOLET, "Campus", p.context.getString(R.string.profile_campus)),
                AccountScreens.Fact(R.drawable.co_ic_shield, Tone.BLUE, "Access level", "All organizations"))) { AccountScreens.openPhoto(p.context) }
        // Organizations, Requests and Reports are dock tabs, so they are not repeated here.
        val switchSlot = LinearLayout(p.context).apply { orientation = LinearLayout.VERTICAL }
        p.addView(switchSlot, LinearLayout.LayoutParams(-1, -2))
        (p.context as? android.app.Activity)?.let { act ->
            WorkspaceRoleSwitcher.load(act, { roles ->
                val hasOther = roles.any { !WorkspaceRoleSwitcher.isCurrent(it, AccountScreens.Workspace.COORDINATOR, "") }
                if (hasOther && switchSlot.isAttachedToWindow) {
                    switchSlot.removeAllViews()
                    AccountScreens.links(switchSlot, "Switch", listOf(
                        AccountScreens.switchLink("Coordinator workspace") { AccountScreens.switchWorkspace(act, AccountScreens.Workspace.COORDINATOR) }))
                }
            }, {})
        }
        AccountScreens.links(p, "Workspace", listOf(
            AccountScreens.Link(R.drawable.co_ic_file, Tone.BLUE, "Documents", "Search submitted files and their signatures.", action = go(a, CoordinatorCommand.DOCUMENTS)),
            AccountScreens.Link(R.drawable.co_ic_message, Tone.VIOLET, "Messages", "Organization managers and officer conversations.", action = go(a, CoordinatorCommand.MESSAGES))))
        AccountScreens.footer(p, go(a, CoordinatorCommand.SETTINGS), {
            AccountScreens.help(p.context, "Organization applications and renewals are reviewed in Requests. Use Documents to preview submissions and export signed PDF copies. Organization access is assigned by authorized administrators.")
        }, go(a, CoordinatorCommand.LOGOUT), profile?.text("email").orEmpty())
    }
    private fun settings(p: LinearLayout, d: CoordinatorData, a: (CoordinatorAction) -> Unit) =
        AccountScreens.settings(p, d.profile?.text("email").orEmpty(), listOf(
            AccountScreens.Link(R.drawable.co_ic_pen, Tone.SLATE, "Signature & security", "How signing and signed copies work", action = go(a, CoordinatorCommand.SECURITY))))

    // ---------- Documents ----------
    private fun documents(p: LinearLayout, d: CoordinatorData, id: String, query: String, a: (CoordinatorAction) -> Unit) {
        val c = p.context
        val rows = (d.files.map { it to "organizationDocuments" } + d.entries("renewalRequirements").map { it to "renewalRequirements" })
            .filter { (r, _) -> (id.isBlank() || r.text("organizationId") == id) && CoordinatorModel.matches(r, query) }
        if (rows.isEmpty()) K.state(p, R.drawable.co_ic_file, "No documents here", if (query.isBlank()) "Files organizations upload will appear here." else "No submitted documents match this search.", gap = 16)
        else {
            if (id.isBlank()) K.add(p, K.secondary(c, plural(rows.size, "document"), 12f), 8)
            val g = K.group(p, 16)
            rows.forEach { (file, source) ->
                val label = DocumentSigning.label(file, coordinator = true)
                K.row(g, K.tile(c, R.drawable.co_ic_file, Tone.VIOLET), file.text("fileName").ifBlank { file.text("requirementName") }.ifBlank { "Document" },
                    listOf(if (id.isBlank()) orgName(d, file) else file.text("requirementName"), file.text("academicYear")).filter(String::isNotBlank).joinToString(" · "),
                    label.takeIf(String::isNotBlank)?.let { K.statusPill(c, it) }, below = true, click = go(a, CoordinatorCommand.FILE, file.id, source))
            }
        }
        if (id.isNotBlank()) K.add(p, K.button(c, "Open organization folders", Style.SECONDARY, R.drawable.co_ic_folder, go(a, CoordinatorCommand.LEGACY_DOCUMENTS, id)), 0)
    }
}
