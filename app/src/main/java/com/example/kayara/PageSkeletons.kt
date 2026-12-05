package com.example.kayara

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.example.kayara.CoordinatorKit as K

/**
 * Loading placeholders shaped like the page that is about to appear (user request 2026-11-17: Settings
 * must not show a Home outline). Each [Kind] mirrors its real layout from the CoordinatorKit pieces:
 * the same header, search field, chips, glass groups, rows, tiles and cards, at the same sizes, so the
 * page "fills in" instead of jumping. Every shape shares [SkeletonDrawable]'s shimmer clock.
 */
object PageSkeletons {
    enum class Kind {
        /** Workspace home: greeting, "needs your action" card, overview tiles. */
        HOME,
        /** Requests, organizations, officers, tasks: search, chips, rows with a status pill. */
        LIST,
        /** Files: search, chips, file rows and the manage-files row. */
        DOCUMENTS,
        /** Conversation list: search, round avatars, preview line, time and unread dot. */
        MESSAGES,
        /** Profile tab: identity card, organizations, account rows, sign out. */
        PROFILE,
        /** App settings: grouped rows with switches. */
        SETTINGS,
        /** Reports: period chips, metric tiles, bar chart card, breakdown list. */
        REPORTS,
        /** Applications, renewals and edits: intro card, labelled fields, attachments, one primary button. */
        FORM,
        /** Application, organization or task details: identity card, facts, notes, decision buttons. */
        DETAIL,
        /** One open chat: header with avatar, alternating bubbles, composer. */
        CONVERSATION,
        /** Document viewer: page sheet with text lines, page indicator, actions. */
        DOCUMENT,
        /** Explore and campus feed: search, chips, cards with media. */
        EXPLORE,
        /** Notifications: chips, rows with icon, message and time. */
        NOTIFICATIONS
    }

    /** What to draw: the page kind, whether a workspace dock sits at the bottom, and the page's name ("Opening Documents"). */
    data class Spec(val kind: Kind, val dock: Boolean = false, val label: String = "")

    /** Screens that know their current page (dashboards with tabs, multi-page activities). */
    interface Source { fun loadingSkeleton(): Spec }

    private val byScreen = mapOf(
        "ChatActivity" to (Kind.CONVERSATION to "conversation"),
        "CoordinatorDocumentActivity" to (Kind.DOCUMENT to "document"),
        "DocumentSignatureInboxActivity" to (Kind.DOCUMENTS to "signature requests"), "FolderDocumentsActivity" to (Kind.DOCUMENTS to "folder"),
        "ReviewDocumentsActivity" to (Kind.DOCUMENTS to "documents"),
        "FormSubmissionActivity" to (Kind.FORM to "application"), "OrganizationApplicationActivity" to (Kind.FORM to "organization request"),
        "RenewalRequestActivity" to (Kind.FORM to "renewal"), "AdminResubmitActivity" to (Kind.FORM to "resubmission"),
        "AdminSignUpActivity" to (Kind.FORM to "organization registration"), "EditOrgProfileActivity" to (Kind.FORM to "organization profile"),
        "EditStudentProfileActivity" to (Kind.FORM to "profile editor"), "CreateEventActivity" to (Kind.FORM to "event form"),
        "PostAnnouncementActivity" to (Kind.FORM to "announcement"), "EmailSenderActivity" to (Kind.FORM to "email sender"),
        "RenewalReviewActivity" to (Kind.DETAIL to "renewal review"), "OrganizationProfileActivity" to (Kind.DETAIL to "organization"),
        "SuperAdminProfileActivity" to (Kind.PROFILE to "profile"), "AdminProfileActivity" to (Kind.PROFILE to "profile"),
        "NotificationsActivity" to (Kind.NOTIFICATIONS to "notifications"), "AdminNotificationsActivity" to (Kind.NOTIFICATIONS to "notifications"),
        "FormsActivity" to (Kind.LIST to "forms"), "ManageAdminsActivity" to (Kind.LIST to "organization access"), "EventsActivity" to (Kind.LIST to "events"),
        "SmartMatchActivity" to (Kind.LIST to "organization match"), "StudentProfilePageActivity" to (Kind.SETTINGS to "settings")
    )

    internal fun forActivity(activity: Activity): Spec = runCatching { (activity as? Source)?.loadingSkeleton() }.getOrNull()
        ?: byScreen[activity.javaClass.simpleName]?.let { (kind, label) -> Spec(kind, label = label) } ?: Spec(Kind.LIST)

    internal fun coordinator(page: CoordinatorPage) = Spec(when (page) {
        CoordinatorPage.HOME -> Kind.HOME
        CoordinatorPage.ORGANIZATIONS, CoordinatorPage.REQUESTS -> Kind.LIST
        CoordinatorPage.REPORTS -> Kind.REPORTS
        CoordinatorPage.PROFILE -> Kind.PROFILE
        CoordinatorPage.SETTINGS -> Kind.SETTINGS
        CoordinatorPage.MESSAGES -> Kind.MESSAGES
        CoordinatorPage.DOCUMENTS, CoordinatorPage.OFFICERS -> Kind.DOCUMENTS
        CoordinatorPage.ORGANIZATION, CoordinatorPage.MEMBERSHIP -> Kind.DETAIL
    }, dock = page in CoordinatorUi.tabPages, label = if (page == CoordinatorPage.HOME) "" else page.title)

    internal fun president(page: OrganizationPage) = Spec(when (page) {
        OrganizationPage.HOME -> Kind.HOME
        OrganizationPage.APPLICATIONS, OrganizationPage.OFFICERS -> Kind.LIST
        OrganizationPage.DOCUMENTS -> Kind.DOCUMENTS
        OrganizationPage.MESSAGES -> Kind.MESSAGES
        OrganizationPage.APPLICATION, OrganizationPage.RENEWAL -> Kind.DETAIL
        OrganizationPage.ASSIGN -> Kind.FORM
        OrganizationPage.PROFILE -> Kind.PROFILE
        OrganizationPage.SETTINGS -> Kind.SETTINGS
    }, dock = page in OrganizationWorkspaceNavigation.pages, label = if (page == OrganizationPage.HOME) "" else page.title)

    internal fun officer(page: OfficerPage) = Spec(when (page) {
        OfficerPage.HOME -> Kind.HOME
        OfficerPage.TASKS, OfficerPage.HISTORY -> Kind.LIST
        OfficerPage.DOCUMENTS -> Kind.DOCUMENTS
        OfficerPage.MESSAGES -> Kind.MESSAGES
        OfficerPage.PROFILE -> Kind.PROFILE
        OfficerPage.TASK -> Kind.DETAIL
        OfficerPage.SETTINGS -> Kind.SETTINGS
    }, dock = page in OfficerWorkspaceNavigation.pages, label = if (page == OfficerPage.HOME) "" else page.title)

    /** Student dashboard routes ("home", "orgs", "applications", "feed", "notifications", "messages", "profile"). */
    fun student(tab: String, detailOpen: Boolean) = if (detailOpen) Spec(Kind.DETAIL, label = "organization") else when (tab) {
        "orgs" -> Spec(Kind.EXPLORE, true, "Organizations")
        "feed" -> Spec(Kind.EXPLORE, true, "Campus Feed")
        "applications" -> Spec(Kind.LIST, true, "Requests")
        "notifications" -> Spec(Kind.NOTIFICATIONS, true, "Notifications")
        "messages" -> Spec(Kind.MESSAGES, true, "Messages")
        "profile" -> Spec(Kind.PROFILE, true, "Profile")
        else -> Spec(Kind.HOME, true)
    }

    fun profilePage(page: StudentProfilePage) = when (page) {
        StudentProfilePage.EDIT -> Spec(Kind.FORM, label = "profile editor")
        StudentProfilePage.MEMBERSHIPS -> Spec(Kind.LIST, label = "memberships")
        StudentProfilePage.SETTINGS -> Spec(Kind.SETTINGS, label = "settings")
        StudentProfilePage.QR -> Spec(Kind.DETAIL, label = "QR code")
        StudentProfilePage.PHOTO -> Spec(Kind.DETAIL, label = "profile photo")
        StudentProfilePage.DETAILS -> Spec(Kind.DETAIL, label = "profile details")
    }

    // ---------------------------------------------------------------------------------------------
    // Full screen (access cover): header + content + bottom chrome.

    /** Bottom space the status capsule must clear (dp): the dock or the chat composer. */
    fun bottomChrome(spec: Spec) = when {
        spec.kind == Kind.CONVERSATION -> 76
        spec.dock -> 104
        else -> 0
    }

    fun page(c: Context, spec: Spec): View {
        val frame = FrameLayout(c).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        val col = K.column(c).apply { setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 16)) }
        top(col, spec.kind)
        content(col, spec.kind)
        frame.addView(col, FrameLayout.LayoutParams(-1, -1))
        when {
            spec.kind == Kind.CONVERSATION -> frame.addView(composer(c), FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
                leftMargin = dp(c, 12); rightMargin = dp(c, 12); bottomMargin = dp(c, 12) })
            spec.dock -> frame.addView(dock(c), FrameLayout.LayoutParams(-1, dp(c, 64), Gravity.BOTTOM).apply {
                leftMargin = dp(c, 14); rightMargin = dp(c, 14); bottomMargin = dp(c, 12) })
        }
        return frame
    }

    /** The page's own header: title row, then the search field and filter chips where the page has them. */
    private fun top(col: LinearLayout, kind: Kind) {
        val c = col.context
        when (kind) {
            Kind.HOME -> {
                val row = K.hRow(c)
                row.addView(circle(c, 44))
                row.addView(K.column(c).apply {
                    addView(bar(c, 84, 16, 6))
                    addView(bar(c, 120, 11, 5).below(c, 7))
                }, weighted(c, 12))
                row.addView(circle(c, 48)); row.addView(circle(c, 48), LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)).apply { marginStart = dp(c, 8) })
                add(col, row, 22)
            }
            Kind.CONVERSATION -> {
                val row = K.hRow(c)
                row.addView(circle(c, 36))
                row.addView(circle(c, 40), LinearLayout.LayoutParams(dp(c, 40), dp(c, 40)).apply { marginStart = dp(c, 10) })
                row.addView(K.column(c).apply {
                    addView(bar(c, 130, 14, 6))
                    addView(bar(c, 64, 10, 5).below(c, 6))
                }, weighted(c, 12))
                row.addView(circle(c, 36))
                add(col, row, 18)
            }
            Kind.SETTINGS, Kind.FORM, Kind.DETAIL, Kind.DOCUMENT -> {
                val row = K.hRow(c)
                row.addView(circle(c, 36))
                row.addView(bar(c, if (kind == Kind.SETTINGS) 130 else 170, 16, 7), LinearLayout.LayoutParams(dp(c, if (kind == Kind.SETTINGS) 130 else 170), dp(c, 16)).apply { marginStart = dp(c, 12) })
                if (kind == Kind.DOCUMENT) { row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f)); row.addView(circle(c, 40)) }
                add(col, row, if (kind == Kind.FORM) 6 else 16)
                if (kind == Kind.FORM) add(col, bar(c, 210, 11, 5), 16)
            }
            // Notifications (shared page): back, title with the unread pill, Mark all read, then the filter chips.
            Kind.NOTIFICATIONS -> {
                val row = K.hRow(c)
                row.addView(circle(c, 40))
                row.addView(bar(c, 128, 18, 7), LinearLayout.LayoutParams(dp(c, 128), dp(c, 18)).apply { marginStart = dp(c, 10) })
                row.addView(bar(c, 62, 22, 11), LinearLayout.LayoutParams(dp(c, 62), dp(c, 22)).apply { marginStart = dp(c, 8) })
                row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
                row.addView(bar(c, 104, 36, 18), LinearLayout.LayoutParams(dp(c, 104), dp(c, 36)))
                add(col, row, 16)
                add(col, chips(c, listOf(70, 92, 62, 56, 112)), 16)
            }
            Kind.PROFILE -> {
                val row = K.hRow(c)
                row.addView(bar(c, 100, 22, 8), LinearLayout.LayoutParams(dp(c, 100), dp(c, 22)))
                row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
                row.addView(circle(c, 48))
                add(col, row, 16)
            }
            else -> {
                val row = K.hRow(c)
                row.addView(K.column(c).apply {
                    addView(bar(c, if (kind == Kind.MESSAGES) 130 else 150, 22, 8))
                    addView(bar(c, 220, 11, 5).below(c, 10))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (kind == Kind.DOCUMENTS || kind == Kind.REPORTS) row.addView(circle(c, 48))
                row.addView(circle(c, 48), LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)).apply { marginStart = dp(c, 8) })
                add(col, row, 16)
                if (kind != Kind.REPORTS && kind != Kind.NOTIFICATIONS) add(col, pill(c, -1, 50), 14)
                if (kind != Kind.MESSAGES) add(col, chips(c, if (kind == Kind.REPORTS) listOf(72, 72, 88) else listOf(60, 96, 84, 92)), 16)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Content only: used inside pages whose header is already on screen (CoordinatorKit.loading).

    internal fun content(col: LinearLayout, kind: Kind, rows: Int = 4) {
        val c = col.context
        when (kind) {
            Kind.HOME -> {
                add(col, bar(c, 150, 11, 5), 10)
                add(col, bar(c, 230, 26, 9), 8)
                add(col, bar(c, 170, 26, 9), 10)
                add(col, bar(c, 200, 12, 5), 22)
                add(col, bar(c, 140, 14, 6), 10)
                add(col, glass(c).apply { addView(row(c, Lead.TILE, Trail.PILL)) }, 22)
                add(col, bar(c, 100, 14, 6), 10)
                repeat(2) { r ->
                    add(col, K.hRow(c).apply {
                        repeat(2) { i -> addView(tile(c, 108), LinearLayout.LayoutParams(0, dp(c, 108), 1f).apply { if (i > 0) marginStart = dp(c, 12) }) }
                    }, if (r == 0) 12 else 0)
                }
            }
            Kind.LIST -> add(col, group(c, rows) { row(c, Lead.TILE, Trail.PILL, it) }, 0)
            Kind.DOCUMENTS -> {
                add(col, group(c, rows) { row(c, Lead.FILE, Trail.CHEVRON, it) }, 14)
                add(col, glass(c).apply { addView(row(c, Lead.TILE, Trail.CHEVRON)) }, 0)
            }
            Kind.MESSAGES -> add(col, group(c, rows + 1) { row(c, Lead.AVATAR, Trail.TIME, it) }, 0)
            // Section label with its count, then one card per notification (icon tile, title and time, message).
            Kind.NOTIFICATIONS -> listOf(2, maxOf(1, rows - 2)).forEachIndexed { g, n ->
                add(col, K.hRow(c).apply {
                    addView(bar(c, if (g == 0) 64 else 150, 10, 5), LinearLayout.LayoutParams(dp(c, if (g == 0) 64 else 150), dp(c, 10)))
                    addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
                    addView(bar(c, 44, 10, 5), LinearLayout.LayoutParams(dp(c, 44), dp(c, 10)))
                }, 10)
                repeat(n) { i -> add(col, glass(c).apply { addView(row(c, Lead.TILE, Trail.TIME, i, lines = 2)) }, 10) }
            }
            Kind.PROFILE -> {
                add(col, glass(c).apply {
                    setPadding(dp(c, 16), dp(c, 18), dp(c, 16), dp(c, 18))
                    addView(K.hRow(c).apply {
                        addView(circle(c, 64))
                        addView(K.column(c).apply {
                            addView(bar(c, 150, 18, 7))
                            addView(bar(c, 86, 22, 11).below(c, 8))
                            addView(bar(c, 170, 10, 5).below(c, 8))
                        }, weighted(c, 14))
                    })
                }, 20)
                add(col, bar(c, 130, 14, 6), 10)
                add(col, group(c, 2) { row(c, Lead.TILE, Trail.CHEVRON, it) }, 20)
                add(col, bar(c, 110, 14, 6), 10)
                add(col, group(c, 3) { row(c, Lead.SMALL_ICON, Trail.CHEVRON, it, lines = 1) }, 20)
                add(col, pill(c, 150, 48).also { (it.layoutParams as? LinearLayout.LayoutParams)?.gravity = Gravity.CENTER_HORIZONTAL }, 0)
            }
            Kind.SETTINGS -> listOf(3, 2, 2).forEachIndexed { i, n ->
                add(col, bar(c, if (i == 0) 120 else 96, 13, 6), 10)
                add(col, group(c, n) { row(c, Lead.SMALL_ICON, Trail.SWITCH, it) }, 20)
            }
            Kind.REPORTS -> {
                repeat(2) { _ ->
                    add(col, K.hRow(c).apply {
                        repeat(2) { i -> addView(tile(c, 92), LinearLayout.LayoutParams(0, dp(c, 92), 1f).apply { if (i > 0) marginStart = dp(c, 12) }) }
                    }, 12)
                }
                add(col, glass(c).apply {
                    setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16))
                    addView(bar(c, 130, 13, 6))
                    addView(K.hRow(c).apply {
                        gravity = Gravity.BOTTOM
                        listOf(48, 92, 70, 120, 84, 104).forEachIndexed { i, h ->
                            addView(bar(c, 22, h, 6), LinearLayout.LayoutParams(0, dp(c, h), 1f).apply { if (i > 0) marginStart = dp(c, 12) })
                        }
                    }, LinearLayout.LayoutParams(-1, dp(c, 128)).apply { topMargin = dp(c, 14) })
                    addView(bar(c, -1, 2, 1), LinearLayout.LayoutParams(-1, dp(c, 2)).apply { topMargin = dp(c, 6) })
                }, 18)
                add(col, group(c, 2) { row(c, Lead.TILE, Trail.PILL, it) }, 0)
            }
            Kind.FORM -> {
                add(col, glass(c).apply {
                    setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16))
                    addView(bar(c, 180, 14, 6))
                    addView(bar(c, -1, 10, 5), LinearLayout.LayoutParams(-1, dp(c, 10)).apply { topMargin = dp(c, 10) })
                    addView(bar(c, 210, 10, 5).below(c, 8))
                }, 18)
                repeat(maxOf(2, rows)) { i ->
                    add(col, bar(c, if (i % 2 == 0) 120 else 150, 12, 5), 8)
                    add(col, field(c, if (i == 1) 108 else 50), 16)
                }
                add(col, group(c, 2) { row(c, Lead.TILE, Trail.BUTTON, it) }, 20)
                add(col, pill(c, -1, 52), 0)
            }
            Kind.DETAIL -> {
                add(col, glass(c).apply {
                    setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16))
                    addView(K.hRow(c).apply {
                        addView(tile(c, 52), LinearLayout.LayoutParams(dp(c, 52), dp(c, 52)))
                        addView(K.column(c).apply {
                            addView(bar(c, 170, 16, 7))
                            addView(bar(c, 120, 11, 5).below(c, 8))
                        }, weighted(c, 12))
                        addView(bar(c, 70, 24, 12), LinearLayout.LayoutParams(dp(c, 70), dp(c, 24)))
                    })
                }, 18)
                add(col, bar(c, 110, 13, 6), 10)
                add(col, group(c, maxOf(3, rows)) { fact(c) }, 18)
                add(col, bar(c, 90, 13, 6), 10)
                add(col, glass(c).apply {
                    setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
                    listOf(-1, -1, 200).forEachIndexed { i, w -> addView(bar(c, w, 10, 5), LinearLayout.LayoutParams(if (w < 0) -1 else dp(c, w), dp(c, 10)).apply { if (i > 0) topMargin = dp(c, 9) }) }
                }, 20)
                add(col, K.hRow(c).apply {
                    addView(pill(c, -1, 48), LinearLayout.LayoutParams(0, dp(c, 48), 1f))
                    addView(pill(c, -1, 48), LinearLayout.LayoutParams(0, dp(c, 48), 1f).apply { marginStart = dp(c, 12) })
                }, 0)
            }
            Kind.CONVERSATION -> {
                add(col, bar(c, 90, 20, 10).also { (it.layoutParams as? LinearLayout.LayoutParams)?.gravity = Gravity.CENTER_HORIZONTAL }, 16)
                listOf(true to 210, true to 150, false to 230, true to 180, false to 140, false to 200, true to 160).forEach { (theirs, w) ->
                    add(col, bar(c, w, if (w > 190) 58 else 42, 18).also {
                        (it.layoutParams as? LinearLayout.LayoutParams)?.gravity = if (theirs) Gravity.START else Gravity.END
                    }, 10)
                }
            }
            // The document screen (2026-11-20): the page on its lavender viewer with the page and zoom controls under
            // it, then the bar with the signers and Sign.
            Kind.DOCUMENT -> {
                add(col, K.column(c).apply {
                    background = android.graphics.drawable.GradientDrawable().apply { setColor(0xFFF2EEF8.toInt()); cornerRadius = dp(c, 22).toFloat() }
                    setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 8))
                    addView(K.column(c).apply {
                        setBackgroundColor(android.graphics.Color.WHITE); setPadding(dp(c, 20), dp(c, 24), dp(c, 20), dp(c, 34))
                        addView(bar(c, 150, 14, 6))
                        listOf(-1, -1, 210, -1, 180, -1, -1, 160, -1, 190, -1).forEachIndexed { i, w ->
                            addView(bar(c, w, 8, 4), LinearLayout.LayoutParams(if (w < 0) -1 else dp(c, w), dp(c, 8)).apply { topMargin = dp(c, if (i == 0) 20 else if (i == 5) 18 else 10) })
                        }
                    }, LinearLayout.LayoutParams(-1, -2))
                    addView(K.hRow(c).apply {
                        setPadding(0, dp(c, 14), 0, dp(c, 6))
                        addView(bar(c, 84, 14, 7))
                        addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
                        addView(bar(c, 96, 14, 7))
                    }, LinearLayout.LayoutParams(-1, -2))
                }, 12)
                add(col, glass(c).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(c, 14), dp(c, 12), dp(c, 12), dp(c, 14))
                    addView(circle(c, 30)); addView(circle(c, 30).apply { (layoutParams as LinearLayout.LayoutParams).marginStart = -dp(c, 9) })
                    addView(K.column(c).apply { addView(bar(c, 130, 12, 6)); addView(bar(c, 90, 9, 4).below(c, 7)) }, weighted(c, 10))
                    addView(pill(c, 92, 44))
                }, 0)
            }
            Kind.EXPLORE -> repeat(2) { i ->
                add(col, glass(c).apply {
                    setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 14))
                    addView(K.hRow(c).apply {
                        addView(circle(c, 40))
                        addView(K.column(c).apply {
                            addView(bar(c, 140, 13, 6))
                            addView(bar(c, 90, 10, 5).below(c, 7))
                        }, weighted(c, 12))
                    })
                    addView(bar(c, -1, 10, 5), LinearLayout.LayoutParams(-1, dp(c, 10)).apply { topMargin = dp(c, 14) })
                    addView(bar(c, 220, 10, 5).below(c, 8))
                    addView(bar(c, -1, if (i == 0) 170 else 120, 18), LinearLayout.LayoutParams(-1, dp(c, if (i == 0) 170 else 120)).apply { topMargin = dp(c, 14) })
                }, 14)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Pieces, sized like their CoordinatorKit counterparts.

    private enum class Lead { TILE, FILE, AVATAR, ROUND_ICON, SMALL_ICON }
    private enum class Trail { PILL, CHEVRON, TIME, SWITCH, BUTTON, NONE }

    private fun row(c: Context, lead: Lead, trail: Trail, index: Int = 0, lines: Int = 2): View {
        val row = K.hRow(c).apply { setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12)) }
        val leadSize = when (lead) { Lead.AVATAR -> 48; Lead.SMALL_ICON -> 32; else -> 40 }
        row.addView(when (lead) {
            Lead.AVATAR, Lead.ROUND_ICON -> circle(c, leadSize)
            Lead.FILE -> bar(c, 36, 44, 9)
            else -> bar(c, leadSize, leadSize, 12)
        }, LinearLayout.LayoutParams(dp(c, if (lead == Lead.FILE) 36 else leadSize), dp(c, if (lead == Lead.FILE) 44 else leadSize)))
        val long = index % 2 == 0
        row.addView(K.column(c).apply {
            addView(bar(c, if (long) 168 else 136, 12, 6))
            if (lines >= 2) addView(bar(c, if (long) 112 else 150, 10, 5).below(c, 8))
            if (lines >= 3) addView(bar(c, 60, 9, 4).below(c, 8))
        }, weighted(c, 12))
        when (trail) {
            Trail.PILL -> row.addView(bar(c, 64, 24, 12), LinearLayout.LayoutParams(dp(c, 64), dp(c, 24)).apply { marginStart = dp(c, 8) })
            Trail.CHEVRON -> row.addView(bar(c, 8, 14, 3), LinearLayout.LayoutParams(dp(c, 8), dp(c, 14)).apply { marginStart = dp(c, 8) })
            Trail.SWITCH -> row.addView(bar(c, 44, 26, 13), LinearLayout.LayoutParams(dp(c, 44), dp(c, 26)).apply { marginStart = dp(c, 8) })
            Trail.BUTTON -> row.addView(bar(c, 84, 36, 18), LinearLayout.LayoutParams(dp(c, 84), dp(c, 36)).apply { marginStart = dp(c, 8) })
            Trail.TIME -> row.addView(K.column(c).apply {
                gravity = Gravity.END
                addView(bar(c, 34, 9, 4))
                if (index < 2) addView(circle(c, 18), LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)).apply { topMargin = dp(c, 8); gravity = Gravity.END })
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(c, 8) })
            Trail.NONE -> Unit
        }
        return row
    }

    private fun fact(c: Context): View = K.hRow(c).apply {
        setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 14))
        addView(bar(c, 90, 10, 5), LinearLayout.LayoutParams(dp(c, 90), dp(c, 10)))
        addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        addView(bar(c, 120, 12, 6), LinearLayout.LayoutParams(dp(c, 120), dp(c, 12)))
    }

    private fun group(c: Context, rows: Int, build: (Int) -> View) = glass(c).apply {
        repeat(rows) { i ->
            if (i > 0) addView(View(c).apply { setBackgroundColor(c.getColor(R.color.co_line)) },
                LinearLayout.LayoutParams(-1, maxOf(1, dp(c, 1))).apply { marginStart = dp(c, 64); marginEnd = dp(c, 14) })
            addView(build(i))
        }
    }

    private fun glass(c: Context) = K.column(c).apply { background = K.surface(c, CoordinatorSurface.GLASS, 20f) }

    private fun chips(c: Context, widths: List<Int>) = K.hRow(c).apply {
        widths.forEachIndexed { i, w -> addView(pill(c, w, 40), LinearLayout.LayoutParams(dp(c, w), dp(c, 40)).apply { if (i > 0) marginStart = dp(c, 10) }) }
    }

    private fun field(c: Context, height: Int) = bar(c, -1, height, 16)
    private fun tile(c: Context, height: Int) = bar(c, -1, height, 22)
    private fun pill(c: Context, width: Int, height: Int) = bar(c, width, height, height / 2)
    private fun circle(c: Context, size: Int) = bar(c, size, size, size / 2)

    private fun dock(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = K.surface(c, CoordinatorSurface.GLASS, 32f)
        setPadding(dp(c, 10), 0, dp(c, 10), 0)
        repeat(5) {
            addView(K.column(c).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(circle(c, 24))
                addView(bar(c, 40, 8, 4).below(c, 6))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun composer(c: Context) = K.hRow(c).apply {
        addView(circle(c, 44))
        addView(pill(c, -1, 48), LinearLayout.LayoutParams(0, dp(c, 48), 1f).apply { marginStart = dp(c, 10); marginEnd = dp(c, 10) })
        addView(circle(c, 48))
    }

    /** One shimmering shape; width -1 fills the row. Its LayoutParams are set so [add] can reuse them. */
    private fun bar(c: Context, width: Int, height: Int, radius: Int): View = skeletonBar(c, radius).apply {
        layoutParams = LinearLayout.LayoutParams(if (width < 0) -1 else dp(c, width), dp(c, height))
    }

    private fun add(col: LinearLayout, view: View, gapBelow: Int) {
        val params = (view.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(-1, -2)
        params.bottomMargin = dp(col.context, gapBelow)
        col.addView(view, params)
    }

    /** Adds a top gap without replacing the shape's own size. */
    private fun View.below(c: Context, gap: Int) = apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(c, gap) }
    private fun weighted(c: Context, start: Int) = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, start) }
    private fun dp(c: Context, n: Int) = K.dp(c, n)
}

/**
 * A page-shaped loading placeholder for XML and RecyclerView screens, replacing first-load spinners: the
 * Univia orbit with a short label ("Loading your chats…"), then the page's outline shimmering below.
 * Same rule as [UniviaLoadingIndicator]: it appears only after 200 ms, so cached content never flashes it.
 */
class PageSkeletonView @JvmOverloads constructor(context: Context, attrs: android.util.AttributeSet? = null) : FrameLayout(context, attrs) {
    private val column = K.column(context)
    private val status = K.hRow(context).apply { visibility = View.GONE }
    private val label = K.secondary(context, "", 12f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    private val shapes = K.column(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
    private var kind: PageSkeletons.Kind? = null
    private var rows = 0
    private var pending = false
    private val motion = Logo3DView.motionEnabled(context)
    private val reveal = Runnable {
        pending = false
        visibility = VISIBLE
        if (motion) { alpha = 0f; animate().alpha(1f).setDuration(180L).start() } else alpha = 1f
    }

    init {
        status.addView(UniviaLoaderView(context), LinearLayout.LayoutParams(K.dp(context, 18), K.dp(context, 18)))
        status.addView(label, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = K.dp(context, 8) })
        column.addView(status, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = K.dp(context, 10) })
        column.addView(shapes, LinearLayout.LayoutParams(-1, -2))
        addView(column, LayoutParams(-1, -2))
        visibility = GONE
    }

    /** Draw [kind]'s content outline (rows, cards, conversations…); rebuilt only when it changes. */
    fun shape(kind: PageSkeletons.Kind, rows: Int = 3) = apply {
        if (kind == this.kind && rows == this.rows) return@apply
        this.kind = kind; this.rows = rows
        shapes.removeAllViews()
        PageSkeletons.content(shapes, kind, rows)
    }

    /** The short status shown beside the orbit and read by screen readers; blank hides the line. */
    fun describe(text: CharSequence) = apply {
        label.text = text
        status.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
    }

    fun label(): CharSequence = label.text

    /** Repeated calls (adapters rebind often) keep the pending reveal instead of restarting its delay. */
    fun loading(value: Boolean, delayMillis: Long = 200L) {
        if (value) { if (visibility != VISIBLE && !pending) { pending = true; postDelayed(reveal, delayMillis) } }
        else { pending = false; removeCallbacks(reveal); animate().cancel(); visibility = GONE; alpha = 1f }
    }

    override fun onDetachedFromWindow() { pending = false; removeCallbacks(reveal); super.onDetachedFromWindow() }
}
