# Student showcase

The user-approved reference is [student-showcase-reference.png](../branding/student-showcase-reference.png). It guides eight native student screens: Home, Explore Organizations, Organization Details, Applications, Campus Feed, Messages, Notifications and Profile. The implementation extends the existing Kotlin/XML application and lavender-glass design. Authentication and staff interfaces retain their existing design and permissions.

## Visual contract

Keep the reference's compact hierarchy: lavender canvas and diffuse color, translucent white panels, fine light rims, dark violet ink, Poppins and blue/violet actions. Current student tokens live in `student_premium.xml` and `student_home_reference.xml`; scoped components/resources use `StudentShowcaseUi.kt` and `student_showcase.xml`. Existing native surfaces and glass selection treatment are reused. This is not a new cross-app token system.

Observed source roles include 20sp page headings, 12sp body/row text, 11sp secondary copy and 8.5sp dock labels, with scalable Android text. Shared showcase panels use 14dp corners and 12dp padding. Icon actions and primary controls retain at least 48dp targets. Pages scroll with bottom clearance for the floating dock; profile identity stacks on narrow larger-text layouts. The dock hides while the keyboard is visible. Applications tools stack vertically at larger text sizes, and showcase title actions move above the heading to keep whole words readable.

## Five-tab navigation

Home → Orgs → Applications → Messages → Profile.

`StudentTabs` defines the same five routes, icons and visible labels for the dashboard and student full-page tools. Selection remains distinct from press feedback. Campus Feed uses Home selection; Notifications has no selected dock tab. Ordinary tab changes retain cached fragment content and scroll position. Back closes feed search or a detail page before returning to Home. The main content has an 840dp maximum measure, and the floating dock is capped at 520dp.

| Entry | Destination |
| --- | --- |
| Home Explore organizations, organization heading action, or Join more | Orgs directory. |
| Campus Updates / See all, or Announcements tools | Campus Feed. |
| Notifications bell | Current account's Notifications. The bell is a page/header action, not a sixth tab. |
| Profile → My Applications | Applications tab. |
| Profile → Help & Support, or Settings → Help | Help page, including Ask Univia and the existing assistant actions. |
| Profile → Settings → Account Security | Student ID popup, QR page and Saved feed, plus retained recovery/account routes. |
| Student conversation, events, recommendations and document pages | Existing page behavior with the same five student navigation destinations. |

## Eight screen behaviors

| Screen | Current behavior |
| --- | --- |
| Home | Campus greeting/photo, actual joined organizations, community-discovery photo, Forms/Membership/Announcements tools and real Campus Updates. Membership opens Orgs; Forms opens existing view-only requirements for an eligible joined organization. |
| Explore Organizations | Searchable organization directory, categories derived from published records, status filtering and real organization counts. Cards open details; joining retains the existing membership checks and application flow. |
| Organization Details | Published cover/avatar or existing fallback artwork, name/category/count when supplied, description, organization contact/email, campus and available upcoming activity. Approved members get chat/forms; pending membership is explicit; unavailable status offers Retry; other eligible users enter the existing join flow. Share, events and full organization profile routes remain available. |
| Applications | Forms/Membership/Announcements tools plus current-UID membership and organization requests. All/Pending/Approved/Denied filters use saved status and real dates. Unknown status remains “Status unavailable”. Membership records open organization details; organization requests open the existing organization application screen. Reference event registrations are not fabricated. |
| Campus Feed | All/BISU Updates/Organization Posts source choices, content-type filtering, search, existing post/event interactions and account-scoped device bookmarks. Reached from updates/announcements rather than a dock destination. |
| Messages | Organization conversations from approved memberships and existing messages. Search and unread filtering remain available; opening a room uses the existing conversation screen. No synthetic conversations or presence claims are shown in production. |
| Notifications | Current-UID records, timestamp grouping, unread/read state, filter menu and existing open/read/dismiss actions. The earlier horizontal category strip is hidden in this showcase composition. Writes keep their existing account-scoped authorization and server confirmation. |
| Profile | Real identity/photo/course/Student ID, joined-organization strip and Student Information / My Applications / Settings / Help & Support / About rows. Photo editing and account pages remain available. Student ID opens its native popup. |

Settings keeps the existing account, privacy, notification, appearance, language, accessibility, support, version and session routes. Log out remains under Settings → Session with confirmation. QR and Saved remain reachable from Account Security even though their old direct Profile shortcuts are hidden. Privately assigned organization-management actions retain their server checks.

## Data and implementation boundaries

Production uses authorized existing organizations, profiles, memberships, organization applications, posts/events, chats and notifications. The reference's sample people, organizations, counts, application dates, notifications and messages are visual examples only. No reference records are seeded, and a loading failure cannot masquerade as an empty successful response. Optional published fields do not become invented verification badges or activity claims.

The relevant implementation includes `StudentTabs`, `StudentDashboardActivity`, `StudentStandaloneNavigation`, `StudentShowcaseUi`, `StudentApplicationsFragment`, `StudentOrganizationDetailsFragment`, the current Home/directory/feed/chat/notification controllers, and `fragment_student_showcase_profile.xml` with existing profile/settings controllers. Membership limits, verified-account access, server roles and document authorization remain in force. This UI does not grant access from a local tab or presentation state.

## Validation status and evidence

The debug app and instrumentation APK build successfully. All 116 JVM tests pass. Android lint completes with zero errors; the repository still has warnings. All 18 selected connected-device tests pass, including 32 native showcase renders, floating-dock/keyboard behavior, Home shortcuts, feed search/actions/bookmarks/photo viewing, Notifications, Messages, and glass/hover/press/selection checks. Final source was installed on the connected RMX2180. Existing regressions were migrated to the five-tab layout, visible feed source choices and Notifications filter menu. Earlier scoped student/auth validation records describe their own revisions.

The source of `StudentShowcaseUiTest` covers all eight screens at 360 by 800dp with font scales 1.0 and 2.0, plus 320 by 640dp and 800 by 1280dp configurations, checking five visible navigation labels, minimum targets and the selected navigation surface. The test uses labeled, offscreen presentation fixtures; fragment loaders are not resumed for injected details/application fixtures, and the test submits no authentication or database writes. Fixture names, records, counts and dates in `build/student-showcase/complete-captures` do not represent live account data or physical device configuration changes.

Evidence inspected for this document: the approved reference; current navigation/routing, showcase widgets, Applications/details, Home/directory/feed/chat/notification and profile/settings sources; native layouts and student tokens; and selected current Home, Applications, Profile and Notifications captures. The final captures were visually reviewed, including the larger-text Applications layout and Profile rows. These are configured native presentation fixtures running on the connected phone, not physical tablet/font setting changes. Live signed-in membership, application, post and chat operations were not exercised; the current account still requires onboarding, which remains enforced. Email/OAuth delivery and backend writes were not retested by this layout revision. Existing historical design notes are retained; where old tab orders or assistant/feed placement conflict, this showcase contract is current. No `.impeccable/design.json` exists to refresh, and no sidecar or unrelated token/drift repair is introduced.

## Implementation files for this revision

New native implementation: `StudentTabs.kt`, `StudentShowcaseUi.kt`, `StudentApplicationsFragment.kt`, `StudentApplicationRecords.kt`, `StudentOrganizationDetailsFragment.kt`, `StudentOrganizationActivity.kt`, `fragment_student_showcase_profile.xml`, `student_showcase.xml`, `StudentShowcaseStateTest.kt` and `StudentShowcaseUiTest.kt`.

Updated student shell/navigation, Home content, organization directory/adapter/model, feed model/content, Messages and Notifications presentation, and Profile/settings routes reuse the existing Kotlin/XML architecture, dependencies and backend operations. The old member-view profile layout and shared staff navigation remain available to their existing callers. No database migration, authentication setting, email-template change or manual Supabase configuration is introduced by this layout revision.

| Area | Modified files |
| --- | --- |
| Student navigation | `StudentDashboard.kt`, `StudentFloatingNavigation.kt`, `StudentStandaloneNavigation.kt`, `StudentGlassNavigation.kt`, `StudentNavItem.kt`, `StudentPremiumUi.kt`, `view_student_floating_navigation.xml` |
| Home | `StudentDashboardFragment.kt`, `StudentHomeContent.kt`, `StudentApplicationCard.kt`, `view_student_home_header.xml`, `student_home_reference.xml` |
| Directory | `OrganizationModel.kt`, `BrowseOrgsFragment.kt`, `BrowseOrgAdapter.kt`, `fragment_browse_orgs.xml`, `item_browse_org.xml` |
| Campus Feed | `StudentExploreModel.kt`, `StudentExploreContent.kt`, `StudentExploreFragment.kt`, `view_student_explore_header.xml` |
| Messages | `view_student_chats_header.xml`, `item_student_chat_room.xml` |
| Notifications | `StudentNotificationsFragment.kt`, `fragment_student_notifications.xml` |
| Profile | `ProfileFragment.kt`, `StudentProfilePageActivity.kt` |
| Student palette | `student_premium.xml` |
| Existing UI regressions | `StudentFloatingNavigationUiTest.kt`, `StudentHomeReferenceUiTest.kt`, `StudentHomeUiTest.kt`, `StudentExploreUiTest.kt`, `StudentNotificationsUiTest.kt`, `StudentChatsUiTest.kt`, `StudentPremiumUiTest.kt` |
| Context | `PRODUCT.md`, `DESIGN.md` |

Final evidence: `build/student-showcase/final-validation.log` (debug/test APK builds and JVM tests), `final-device-results.log` (18 passing tests), `final-lint-results.log` (lint passed), and `final-reviewed-captures/` (32 configured native showcase captures). The student accent is `#6024E8`; it reaches 4.86:1 against the darker regression backdrop. Selected filter gradients use this shared color rather than a lighter violet endpoint.

Normal cold launch was checked after testing: `WelcomeActivity` resumed the current unfinished registration in `StudentSignUpActivity`. The onboarding gate was kept active for the existing account.

Home now adds the requested latest-post Campus Feed section below Campus Updates. Its current presentation and behavior are documented in [Home Campus Feed](home-campus-feed.md).
