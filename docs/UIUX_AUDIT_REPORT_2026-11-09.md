# UNIVIA — Comprehensive UI/UX Audit

**Date:** 9 November 2026 · **Scope:** entire native Android app (`app/src/main`) · **Mode:** audit only — no application code, resources or data were changed.

**Method and honesty boundaries**

| Item | Detail |
|---|---|
| Skill | The installed **UI UX Pro Max** skill (`.claude/skills/ui-ux-pro-max`) was loaded and used: `--design-system` generation for the product, `--domain style` (glassmorphism / neumorphism / minimalism), `--domain ux` (touch, contrast, forms, navigation, feedback, motion, confirmation). Its database is web-oriented (Tailwind/CSS examples; the closest native stack is Jetpack Compose), so rules were translated to Android Views (44px → 48dp Android minimum, `cursor-pointer` → ripple/press state, `aria-label` → `contentDescription`, `prefers-reduced-motion` → animator scale). Its auto-generated "App Store landing / EB Garamond" recommendation does not fit a native operational app and was **not** adopted; the brand's Poppins/lavender system was preserved as instructed. |
| Static inspection | 204 Kotlin files (52,800 lines), 112 + 7 (`layout-w600dp`) XML layouts, all `values*` resources, the manifest and Gradle config. An automated inventory extracted every interactive XML element and every code-built control call site, then cross-checked labels, sizes, input configuration and listener wiring. |
| Runtime testing | Performed on the connected **realme RMX2180, Android 11 / API 30, 720×1600 px, density 2.0 (360×800 dp), font scale 1.0**, using adb taps, screenshots and UI-hierarchy dumps. Another session had been running instrumentation on the same phone; testing started only after its test process ended. Only non-destructive navigation was executed (tab taps, Back, opening detail screens, typing a throw-away search query that was then cleared). **No approvals, submissions, uploads, messages, profile edits, signatures or sign-outs were performed.** The phone was returned to the President workspace it started on. |
| Not runtime-tested | Sign-in, registration, verification, password recovery, onboarding (would require signing the account out); Coordinator and Officer-only interfaces (no Coordinator credentials; Officer workspace not opened); large font scales, landscape, tablets, Android 15+ edge-to-edge, TalkBack. These are labelled **static inspection only**. |
| Evidence | Screenshots, UI dumps, contrast script and output: `build/uiux-audit-2026-11-09/`. Full element inventory: [`docs/uiux-audit-2026-11-09-element-inventory.csv`](uiux-audit-2026-11-09-element-inventory.csv). Lint figures are from the existing `app/build/reports/lint-results-debug.xml` (generated 16:44 today by another session; not re-run by this audit). |

> **Correction made during testing.** A first runtime probe suggested that taps "pass through" the glass dock. Enlarging the screenshot (`01_president_current_dockcrop.png`) showed the dock's painted edge ends at y≈1482 px and the probe taps (y=1490/1500) landed on content visible **below** the floating dock. The confirmed defect is therefore *adjacent tappable content with zero spacing under the dock*, not pass-through. It is reported that way below.

---

## A. Executive Summary

UNIVIA has a **recognisable, mostly cohesive visual identity** — lavender glass panels, Poppins, violet/blue actions, campus photography — and the newest surfaces (Student showcase, President/Officer/Coordinator workspaces) are built on shared native helpers (`CoordinatorUi`, `StudentShowcaseUi`) that enforce 48 dp targets, ripple + focus rings, button/tab semantics and a 12 sp text floor. Destructive actions are consistently confirmed (72 confirmation dialogs), text colour contrast is AA almost everywhere (most body/label pairs 5–16:1), role routing is server-driven, and loading/empty/error states exist on most new screens.

The application is **not yet consistent or accessible enough to be called professionally finished**:

1. **Two generations of UI coexist.** New workspaces open legacy fragments (posts, members, notifications, org profile, requirements, application review) with different headers, typography, badges and feedback. There are three different organization-detail screens, two officer-management surfaces, and four primary-button gradients.
2. **Information architecture and vocabulary drift.** The same membership is "Member" (Home), "JOINED" (Orgs) and "Approved" (Applications); "Under review" / "PENDING" / "Pending"; "Denied" vs "Rejected". Dock labels are compacted to "Apps", "Docs", "Team", "Chat" while page titles say Applications/Documents/Officers/Messages, and the student Messages tab label switches between "Messages" and "Chat" between screens (runtime-confirmed).
3. **Form robustness gaps in older flows.** The legacy join dialog checks the 3-organization limit *after* the student fills it in and uploads files, then discards everything; several long editors (Edit Organization Profile, Create Event, Coordinator profile, renewal) close on Back with no unsaved-changes warning; errors are communicated through 285 transient Toasts and no Snackbar/undo is used anywhere.
4. **Accessibility debt.** Student metadata uses 11 sp (35 uses), with 10 sp, 9 sp and 8 sp text in places; white initials on the orange/lilac/cyan organization faces fail contrast (1.6–2.6:1); unread notifications are a colour-only dot that screen readers do not announce; neumorphic inputs and panels have 1.1–1.5:1 boundaries; lint reports 27 `LabelFor`, 37 `Autofill`, 18 `SmallSp`, 3 `KeyboardInaccessibleWidget` issues.
5. **Responsiveness risk on modern Android.** `targetSdk = 37` makes edge-to-edge mandatory on Android 15+, but five live screens apply no inset handling; most activities are portrait-locked, which Android 16+ ignores on large screens for this target.

**Verdict: CONDITIONAL PASS** (see J). No release-blocking defect was confirmed at runtime, but the P1 items in section I must be resolved before the app can be called a PASS against the requested criteria, and **WCAG 2.2 AA conformance is not currently met**.

---

## B. Complete Screen Inventory

Roles in code: `AccountHome { COORDINATOR, PRESIDENT, OFFICER, STUDENT, VERIFICATION, ONBOARDING }` (`data/AccountAccess.kt`). **There is no separate Super Administrator interface:** the provisioned super-admin account is the *Coordinator* (`StudentLoginActivity.kt:141` resolves the `superadmin` alias; `RegistrationNavigation.kt` routes `COORDINATOR → SuperAdminDashboardActivity`). Super-administrator workflows are therefore audited as Coordinator workflows.

Legend — **R** = runtime-visited in this audit, **S** = static only, **D** = dormant (no inbound navigation found).

### B1. Entry, authentication and account (all users)

| # | Screen | Source | Entry | Status |
|---|---|---|---|---|
| 1 | Welcome / brand reveal | `MainActivity.kt` (`WelcomeActivity`), `activity_main.xml` | Launcher | S |
| 2 | Onboarding (3 pages, ViewPager2) | `OnboardingActivity.kt` | First launch | S |
| 3 | Shared sign-in | `StudentLoginActivity.kt`, `activity_student_login.xml` | After onboarding / sign-out | S |
| 4 | Google account chooser (system Credential Manager) | `GoogleAccountSignIn.kt` | Sign-in / Account step | S |
| 5 | Password recovery | `PasswordRecoveryActivity.kt` | "Forgot password" | S |
| 6 | Reset password (PKCE link) | `ResetPasswordActivity.kt` | Email link via `AuthCallbackActivity` | S |
| 7 | Auth deep-link handler | `AuthCallbackActivity.kt` (`univia://auth/callback`) | Email link | S |
| 8 | Student registration — Account → Profile → Personalize → Success | `StudentSignUpActivity.kt`, `RegistrationFlow.kt` | "Create account" | S |
| 9 | Email verification (6-cell OTP) | `VerifyEmailActivity.kt`, `EmailCodeInput.kt` | Registration / unverified sign-in | S |
| 10 | Access-check cover ("Checking account access…" / "Tap to retry") | `AccountAccessGuard.kt:40-72` | Every guarded screen | S |

### B2. Student

| # | Screen | Source | Entry | Status |
|---|---|---|---|---|
| 11 | Student shell + floating dock (Home, Orgs, Applications, Messages, Profile) | `StudentDashboard.kt`, `activity_student_dashboard.xml`, `view_student_floating_navigation.xml` | Student landing | R |
| 12 | Home | `StudentDashboardFragment.kt`, `StudentHomeContent.kt`, `view_student_home_header.xml` | Dock | R |
| 13 | Explore Organizations (directory, search, filter) | `BrowseOrgsFragment.kt`, `BrowseOrgAdapter.kt` | Dock "Orgs", Home actions | R |
| 14 | Applications (tools + All/Pending/Approved/Denied) | `StudentApplicationsFragment.kt` | Dock "Apps" | R |
| 15 | Messages (org chat list) | `StudentChatsFragment.kt` | Dock | R |
| 16 | Profile | `ProfileFragment.kt`, `fragment_student_showcase_profile.xml` | Dock | R |
| 17 | Campus Feed (all / saved-only) | `StudentExploreFragment.kt` | Home "See All", "Explore Campus Feed", Announcements | S |
| 18 | Notifications | `StudentNotificationsFragment.kt` | Home bell | S |
| 19 | Organization Details | `StudentOrganizationDetailsFragment.kt` | Home rows, Orgs | R |
| 20 | Organization Profile (posts/about/members) — fragment | `OrganizationProfileFragment.kt` | Org Details "posts and members" | S |
| 21 | Organization Profile — legacy activity | `OrganizationProfileActivity.kt` | `BrowseOrgAdapter.kt:365`, `FeedAdapter.kt:892`, `ProfileFragment.kt:648` | S |
| 22 | Forms & requirements (view-only) | `RequirementsFragment.kt` | Org Details (members) | S |
| 23 | Join organization dialog (legacy) | `JoinOrgDialog.kt`, `dialog_join_org.xml` | Join when no published form | S |
| 24 | Configured membership/campus form | `FormSubmissionActivity.kt`, `FormRenderer.kt` | Join when a form is published | S |
| 25 | Smart Match ("Find an organization for me") | `SmartMatchActivity.kt` (sheet theme) | Orgs link, Ask Univia | S |
| 26 | Ask Univia bottom sheet | `StudentAssistantSheet.kt` | Help & Support | S |
| 27 | Student ID / sign-out dialog | `StudentAccountDialog.kt` | Settings | S |
| 28 | Organization chat | `ChatActivity.kt`, `ChatAdapter.kt` | Messages, Org Details | S |
| 29 | Events list | `EventsActivity.kt` | Org Details "Events and activities" | S |
| 30 | Document signature inbox | `DocumentSignatureInboxActivity.kt` | Workspaces & tools | S |
| 31 | Folder documents | `FolderDocumentsActivity.kt` | Documents tools | S |
| 32–50 | Profile pages (19): Edit, Student ID, QR, Photo, Details, Memberships, Applications, Help, Settings, Account Security, Privacy, Notifications, Appearance, Language, Accessibility, About, Manage organization, Workspaces & tools (R), Sign out | `StudentProfilePageActivity.kt`, `StudentProfilePageUi.kt`, `StudentSettingsUi.kt` | Profile rows / Settings | Workspaces R; others S |
| 51 | Explore photo viewer dialog | `StudentExplorePhotos.kt`, `dialog_student_explore_photos.xml` | Feed photos | S |
| 52 | Post comments/share interactions | `PostInteractions.kt` | Feed cards | S |

### B3. Organization Officer

| # | Screen | Source | Status |
|---|---|---|---|
| 53 | Officer workspace shell (Home, Tasks, Documents, Messages, Profile; rail ≥600dp) | `OfficerWorkspaceActivity.kt`, `OfficerWorkspaceNavigation.kt`, `view_officer_navigation.xml` | S |
| 54–58 | Officer Home / Tasks / Documents / Messages / Profile | `OfficerWorkspaceScreens.kt`, `OfficerWorkspaceFragment.kt` | S |
| 59 | Document review & drawn signature (preview / reviews / sign tabs) | `CoordinatorDocumentActivity.kt`, `CoordinatorDocumentUi.kt`, `CoordinatorDocumentViews.kt` | S |

### B4. Organization Manager / President

| # | Screen | Source | Status |
|---|---|---|---|
| 60 | President shell + dock (Home, Applications, Documents, Officers, Messages) | `AdminDashboard.kt` (`AdminDashboardActivity`), `view_organization_navigation.xml` | R |
| 61 | Home (overview metrics, needs attention, tools) | `OrganizationWorkspaceScreens.kt:49-82` | R |
| 62 | Applications list | `OrganizationWorkspaceScreens.kt:83-89` | R |
| 63 | Application detail + decisions (Approve / Reject / Revision / Message) | `OrganizationWorkspaceScreens.kt:90+`, `AdminDashboard.kt:86-93` | S |
| 64 | Documents | `OrganizationWorkspaceScreens` `documents()` | R |
| 65 | Officers (Officers / Assign / History) + Assign officer | `officers()`, `assign()` | R (list) |
| 66 | Messages (All / Members / Officers / Coordinator) | `messages()` | R |
| 67 | My Profile / Settings | `profile()`, `settings()` | R |
| 68 | Renewal progress | `renewal()` | S |
| 69 | Notifications (legacy) | `AdminNotificationsFragment.kt` | R |
| 70 | Organization Profile (legacy, editable) | `OrganizationProfileFragment.kt` | R (reached by tap) |
| 71 | Edit organization profile | `EditOrgProfileActivity.kt` | S |
| 72 | Members & Officers (legacy) | `MembersFragment.kt`, `MemberAdapter.kt`, `ApplicantDetailsDialog.kt` | S |
| 73 | Announcements & Posts composer (legacy) | `AdminDashboardFragment.kt` | S |
| 74 | Upload & Manage Files (legacy requirements) | `RequirementsFragment.kt` | S |
| 75 | Forms & Requirements builder (org / campus) | `FormsActivity.kt` | S |
| 76 | Renewal request | `RenewalRequestActivity.kt` | S |
| 77 | Create event | `CreateEventActivity.kt` | S |
| 78 | Switch organization dialog | `OrganizationAccess.kt` | S |
| 79 | Document assignment dialog | `DocumentAssignmentDialog.kt` | S |
| 80 | Managers group chat | `ChatLauncher.kt` | S |

### B5. Coordinator (also the super-administrator account)

| # | Screen | Source | Status |
|---|---|---|---|
| 81 | Coordinator shell + dock (Home, Orgs, Requests, Reports, Profile) | `SuperAdminDashboard.kt`, `CoordinatorUi.kt` | S |
| 82–86 | Home / Orgs / Requests / Reports / Profile | `CoordinatorScreens.kt`, `CoordinatorWorkspaceFragment.kt` | S |
| 87–92 | Details: Organization, Officers, Documents (Officer Documents), Settings, Membership, Messages | `CoordinatorScreens.kt` | S |
| 93 | Organization application review (legacy) | `SuperAdminApplicationReviewFragment.kt` | S |
| 94 | Renewal review (Approve / Request Revision / Reject) | `RenewalReviewActivity.kt`, `CoordinatorReviewUi.kt` | S |
| 95 | Manage President access | `ManageAdmins.kt`, `activity_manage_org_access.xml` | S |
| 96 | Create organization | `AdminSignUpActivity.kt`, `activity_create_organization.xml` | S |
| 97 | Campus forms builder | `FormsActivity.kt` | S |
| 98 | Coordinator profile editor | `SuperAdminProfileActivity.kt` | S |
| 99 | Campus announcements (legacy) | `DashboardFragment.kt` | S |
| 100 | Notifications (legacy) | `NotificationsFragment.kt` | S |
| 101 | Documents / academic year (legacy) | `DocumentsFragment.kt`, `AcademicYearFragment.kt` | S |
| 102 | Student profile viewer | `ProfileFragment.newInstance(id, true)` | S |
| 103 | CSV report export (system Create Document) | `SuperAdminDashboard.kt` `EXPORT` | S |
| 104 | Dialogs: membership decision, Signature & Security, sign-out | `SuperAdminDashboard.kt:99-148` | S |

### B6. Dormant / unreachable (no inbound navigation found)

`AdminLoginActivity`, `SuperAdminLoginActivity`, `AdminProfileActivity` (its "Log out" only restarts the app **without** calling sign-out — `AdminProfileActivity.kt`), `AdminResubmitActivity`, `NotificationsActivity`, compatibility redirects `AdminNotificationsActivity` / `ReviewDocumentsActivity` / `PostAnnouncementActivity`, `EmailSenderActivity` (**not declared in the manifest — would crash if ever launched**), `OrganizationsFragment` (1,478 lines), `SuperAdminApplicationsFragment`, `AnnouncementsFragment`, `AdminAnnouncementsFragment`, `StudentAnnouncementsFragment`, `Animated*HeroCirclesView` (3 classes, unused). Unused layouts: `activity_admin_login`, `activity_admin_sign_up`, `activity_edit_student_profile`, `activity_manage_admins`, `activity_notifications`, `activity_organization_application`, `activity_post_announcement`, `activity_renewal_review`, `activity_review_documents`, `activity_super_admin_login`, `item_file_chip`, `spinner_item`, `spinner_dropdown_item`. Hidden controls: `studentSearchButton` is always `GONE` and `studentProfileSettingsButton` lives in a header that is hidden on Profile (`StudentDashboard.kt` `syncStudentChrome`).

**Totals:** 104 live screens, pages, dialogs and sheets plus about 25 dormant classes and layouts. Of the live ones, 16 were runtime-visited (15 distinct screens plus the keyboard/search state).

---

## C. Interaction Audit

### C1. Coverage summary

| Measure | Count |
|---|---|
| Interactive XML elements discovered (buttons, clickable views, inputs, action-like IDs) | **405** (329 in live layouts, 76 in dormant layouts) |
| Code-built control call sites (`CoordinatorUi`, `StudentShowcaseUi`, profile-page and workspace builders; many render multiple elements in loops) | **240** |
| `setOnClickListener` registrations traced | 314 |
| Programmatic text inputs | 15 (plus 58 XML inputs) |
| **Elements exercised at runtime** | **29** distinct elements / states (27 matrix rows; one row covers 3 tabs) |
| Runtime **PASS** | 13 |
| Runtime **FAIL** | 5 |
| Runtime **NEEDS IMPROVEMENT** | 10 |
| Runtime **UNVERIFIED** (observed, cause not isolated) | 1 |
| Static-only rows flagged **NEEDS IMPROVEMENT** in the inventory | 30 XML rows with concrete defects (size, glyph icon, missing input type/label, <12 sp) + 99 XML rows carrying at least one static flag |
| **UNVERIFIED** (static only, wiring traced or reachable) | 610 inventory rows |
| **NOT IMPLEMENTED** | 0 primary flows; see C4 for pass-through settings pages and dormant code |

The complete per-element list (all 645 inventory rows with layout, ID, type, label, declared size, input type, static flags and result) is in [`uiux-audit-2026-11-09-element-inventory.csv`](uiux-audit-2026-11-09-element-inventory.csv).

### C2. Runtime-verified interaction matrix

| Screen | Element | Expected | Observed (runtime) | Result | Severity |
|---|---|---|---|---|---|
| President Home | Dock **Home** | Show Home, selected | Selected pill and Home content | PASS | — |
| President shell | Dock **Apps** (Applications) | Open Applications | Opens; label "Apps" is ambiguous (accessible name "Applications") | NEEDS IMPROVEMENT | Low |
| President shell | Dock **Docs** | Open Documents | Opens Documents | PASS | — |
| President shell | Dock **Team** (Officers) | Open Officers | Opens; visible "Team" ≠ title/accessible name "Officers" | NEEDS IMPROVEMENT | Low |
| President shell | Dock **Chat** (Messages) | Open Messages | Opens; visible "Chat" ≠ page title "Messages" | NEEDS IMPROVEMENT | Low |
| President shell | Lower edge of the dock / content beneath | A tap just below the dock does nothing (or there is a clear gap) | Taps at y=1490/1500 px (≈4–9 dp below the dock edge) opened **Organization Profile**: the content row continues under and below the floating dock with 0 dp separation. Reproduced 3×; also on Student (opened Organization Details) | FAIL | Medium |
| President shell | Dock glass legibility | Labels readable over scrolled content | Text behind the dock ("Organization Profile… cover photo", "Session") is clearly legible under the tab labels (`01_president_current_dockcrop.png`, `15_pres_profile.png`) | NEEDS IMPROVEMENT | Medium |
| President Home | Header **Notifications** | Open notifications | Opens legacy Notifications list | PASS | — |
| President Home | Header **My Profile** | Open profile | Opens My Profile | PASS | — |
| President Home | "Organization Profile" row | Open org profile | Opens legacy Organization Profile | PASS | — |
| President Home | Overview metric tiles (Applications/Documents/Pending Signatures/Renewal Review) | Recognisable as buttons | Exposed as plain `LinearLayout` (no Button role), no chevron, no ripple (`OrganizationWorkspaceScreens.kt:67-71`) | NEEDS IMPROVEMENT | Medium |
| President shell | System **Back** from legacy Org Profile / tabs | Return to previous / Home | Returned to Home each time | PASS | — |
| President Applications | Search field | Focus, keyboard, filter | Violet focus ring, dock hides with IME, filters live; no clear (×) control, IME action is "Done" not "Search", empty text doesn't name the query | NEEDS IMPROVEMENT | Low |
| President Documents | Empty state | Explain that there are no documents and give the next step | "No documents match this view." shown for **All** with zero documents | NEEDS IMPROVEMENT | Low |
| President Notifications | Unread indicator | Unread announced and visible | Violet dot only; accessible text has no "unread" (`14_pres_notifications.xml`) | FAIL | Medium (WCAG 1.3.1 / 1.4.1) |
| President Profile | "Student Home" row | Switch to Student interface | Switched to Student Home | PASS | — |
| Student shell | Dock **Home / Orgs / Profile** | Open destination | Opened; selection pill correct | PASS (3) | — |
| Student shell | Dock **Apps** | Open Applications | Opens; "Apps" ambiguous | NEEDS IMPROVEMENT | Low |
| Student shell | Dock **Messages** | Consistent label | Label reads **"Messages"** on Home but **"Chat"** on Orgs/Applications/Messages/Profile (`20_`, `23_`–`26_*.png`) | FAIL | Low |
| Student Home | Application row (Univia Demo Organization) | Open org details | Opened Organization Details (reached via the dock-edge probe above) | PASS | — |
| Student Applications | "Announcements" tool card | Label fits | Breaks mid-word: "Announcemen / ts" at default font size (`24_student_apps.png`) | FAIL | Medium |
| Student Orgs | Member count | Matches the organization | "0 members" for Computer Science Guild while the President view shows "1 Members" (`23_`, `02_*.png`) | FAIL | Medium |
| Student Orgs / Home / Applications | Status badges | One vocabulary | "JOINED" / "Member" / "Approved"; "PENDING" / "Under review" / "Pending"; filter "Denied" vs President "Rejected" | NEEDS IMPROVEMENT | Medium |
| Student Profile | "My Organizations" + "See All →" | Shows joined organizations, or a loading/empty message | Heading followed immediately by "Student Information"; no organization strip and no loading/empty text in the capture taken ≈2.5 s after opening (`26_student_profile.png`) | NEEDS IMPROVEMENT | Medium |
| Student Profile | "Workspaces & tools" | Open workspace list | Opened; two rows both titled "Computer Science Guild" (management vs officer) | PASS (with copy issue) | Low |
| Workspaces & tools | "Organization management" row | Open President workspace | Opened `AdminDashboardActivity` | PASS | — |
| Student Home | UI-automation idle | Screen becomes idle | `uiautomator` repeatedly reported "could not get idle state" on Student Home, so a continuous UI update is running (source not isolated). Affects automated accessibility testing and battery | UNVERIFIED (cause) | Low |

PASS tally: Home (President), Docs, Notifications bell, My Profile, Org Profile row, Back, Student Home row, Student Home/Orgs/Profile tabs (3), application row, Workspaces row, Organization management row = **13**.

### C3. Static interaction findings (code-traced)

| Screen | Element | Expected | Actual (static) | Result | Severity | Reference |
|---|---|---|---|---|---|---|
| Legacy post composer | Remove-photo badge | ≥48 dp target | 20×20 dp | NEEDS IMPROVEMENT | High (touch) | `item_photo_thumb.xml:15-24` |
| Join dialog / Edit org profile | Remove file / requirement "✕" | Labelled 48 dp icon, undo | 28 dp wide text glyph, no `contentDescription`, removes immediately | NEEDS IMPROVEMENT | Medium | `item_recruit_file.xml:36`, `item_recruite_requirement.xml:37`, `EditOrgProfileActivity.kt:532,660` |
| Legacy org profile activity | Back "‹" | Labelled 48 dp back | 45 dp text glyph, no label | NEEDS IMPROVEMENT | Medium | `activity_organization_profile.xml:18`, `OrganizationProfileActivity.kt:51` |
| Coordinator application review | Back "‹" | Labelled 48 dp back | 40 dp text glyph, no label | NEEDS IMPROVEMENT | Medium | `fragment_super_admin_application_review.xml:38` |
| Create event | Back | 48 dp | 40 dp wide; no discard warning | NEEDS IMPROVEMENT | Medium | `activity_create_event.xml:62-68`, `CreateEventActivity.kt:113` |
| Renewal request | UPLOAD 1–6 | ≥48 dp, sentence case | 38 dp tall, all caps | NEEDS IMPROVEMENT | Medium | `activity_renewal_request.xml:398+` |
| Smart Match | Close | 48 dp | 42 dp | NEEDS IMPROVEMENT | Low | `activity_smart_match.xml` (`smartmatchBack`) |
| Create event | Date / Time fields | Keyboard- and switch-reachable picker | `focusable="false"` + click-only; validation via Toast | NEEDS IMPROVEMENT | Medium (WCAG 2.1.1) | `activity_create_event.xml:269,302` |
| Academic year | Start / End date | Date picker | Free text "Example: August 1, 2027" | NEEDS IMPROVEMENT | Medium | `fragment_academic_year.xml` |
| Student Edit Profile | Course / Year level | Same pickers as registration | Free-text fields (registration uses spinners) | NEEDS IMPROVEMENT | Medium | `StudentProfilePageActivity.kt:102-111` |
| Workspace forms | Remarks / position / term inputs | ≥14 sp input text | 12 sp | NEEDS IMPROVEMENT | Low | `OrganizationWorkspaceScreens.kt:20` |
| Legacy join dialog | Submit | Limit checked before effort; inline errors | Limit (3) checked only on submit, then dialog dismissed and inputs lost; missing documents reported by Toast | FAIL (data loss) | High | `BrowseOrgsFragment.kt:688-716`, `JoinOrgDialog.kt:313-326` |
| Legacy join dialog | Load failure | Explain failure, keep submit disabled | On recruitment-details failure the Submit button is **enabled** with no requirements shown | FAIL | Medium | `JoinOrgDialog.kt:260-275` |
| Legacy join dialog | Dismiss | Confirm before discarding | Cancel / outside tap / Back discard the message and picked files (the configured-form path does confirm, `FormSubmissionActivity.kt:135`) | NEEDS IMPROVEMENT | Medium | `JoinOrgDialog.kt:148-153` |
| Org Details → Join | Join Organization | Open the application | Replaces Details with the Orgs directory and then opens the dialog over it, with no visible progress while the form-type lookup runs | NEEDS IMPROVEMENT | Medium | `StudentOrganizationDetailsFragment.kt:132-139`, `BrowseOrgsFragment.kt:598-614` |
| Org Details | Re-render | Stable content while data arrives | Whole page `removeAllViews()` on every listener update (3 listeners), so TalkBack focus and scroll position reset | NEEDS IMPROVEMENT | Medium | `StudentOrganizationDetailsFragment.kt:72` |
| President application decision | Confirm dialog | States the decision | "Save this application decision?" / "Confirm" regardless of Approve / Reject / Revision | NEEDS IMPROVEMENT | High (consequential) | `AdminDashboard.kt:91-92` |
| Coordinator membership decision | Confirm dialog | Human wording | "Save approved for this applicant?" (raw status in copy) | NEEDS IMPROVEMENT | Low | `SuperAdminDashboard.kt:106` |
| Workspace saves | Progress | Disabled control + inline result | Toast "Saving changes…" → "Saved successfully."; raw `exception.message` on failure | NEEDS IMPROVEMENT | Medium | `AdminDashboard.kt` `save()` |
| Email verification | System Back | Confirm before abandoning | Back immediately signs out and abandons verification | NEEDS IMPROVEMENT | Medium | `VerifyEmailActivity.kt:61-62,118-125` |
| Edit org profile / Coordinator profile / Create event / Renewal request | Back with edits | Unsaved-changes guard | `finish()` with no check | NEEDS IMPROVEMENT | Medium | `EditOrgProfileActivity.kt:148`, `SuperAdminProfileActivity.kt:320`, `CreateEventActivity.kt:113` |
| Signature editor | Clear | Undo or confirm | Clears the drawn signature immediately | NEEDS IMPROVEMENT | Low | `CoordinatorDocumentUi.kt:90` |
| Access cover | Retry | Visible retry button | Whole-screen text "…Tap to retry." (hard-coded, no button, no spinner) | NEEDS IMPROVEMENT | Low | `AccountAccessGuard.kt:51-72` |
| Sign-in | Error messages | Friendly, consistent | Some raw backend messages (`it.message`) and hard-coded strings | NEEDS IMPROVEMENT | Low | `StudentLoginActivity.kt:133-185,201` |
| Dormant `AdminProfileActivity` | Log out | Sign out | Restarts the app without signing out (unreachable today) | FAIL (dormant) | Low | `AdminProfileActivity.kt` |
| Dormant `EmailSenderActivity` | Launch | Declared activity | Not in manifest | FAIL (dormant) | Low | `AndroidManifest.xml` |

### C4. Not implemented / pass-through

- **Settings → Notifications, Appearance, Language, Accessibility, Privacy** (`StudentProfilePageActivity.kt:157-182`): each opens an intermediate page containing one sentence and a button to Android system settings. There are no in-app preferences. "Appearance" implies theming that doesn't exist (the app forces a light scheme). Result: **NOT IMPLEMENTED (in-app)** / NEEDS IMPROVEMENT.
- `OrganizationCommand.ARCHIVE -> Unit` (`AdminDashboard.kt`) is a no-op command, but no screen emits it, so there is no user-facing dead button.
- No event-registration flow (documented as intentional in PRODUCT.md, so not counted as a defect).

---

## D. Critical UX/UI Problems

Severity order: **High → Medium**. No runtime-confirmed release blocker (P0) was found.

| ID | Severity | Screen(s) | Source | Problem | Recommended fix |
|---|---|---|---|---|---|
| D1 | High | Join organization (legacy path) | `BrowseOrgsFragment.kt:688-716`, `JoinOrgDialog.kt` | The 3-organization limit is enforced only after the student writes a message and picks/uploads files. The dialog is then dismissed and all input is lost. Missing documents are reported by Toast. | Check eligibility **before** opening the dialog (disable Join with an explanation on Org Details/Orgs when 3 approved+pending exist). Keep the dialog open on errors and show inline errors on the specific upload slot. Guard dismissal when inputs exist. |
| D2 | High | Android 15+ devices: Create Event, Edit Org Profile, Renewal Request, Coordinator Profile, Folder Documents | `build.gradle.kts:21` (`targetSdk = 37`); those activities have no `UniviaInsets.apply`, `fitsSystemWindows` or inset listener | Edge-to-edge is enforced on API 35+. Headers/back buttons can sit under the status bar and bottom actions under the gesture bar; `CreateEventActivity`/`RenewalRequestActivity` also lack `adjustResize`. **Static only** (test phone is API 30). | Apply `UniviaInsets.apply(this)` (or an equivalent inset listener) in all five. Verify on an API 35/36 emulator with gesture navigation and the keyboard open. |
| D3 | High | President application review | `AdminDashboard.kt:86-93` | The confirmation reads "Save this application decision?" with a generic "Confirm", so the reviewer can't verify whether they're approving or rejecting. | Title per decision ("Approve ⟨applicant⟩'s application?", "Reject application?"), include the remarks preview, and use destructive styling for Reject. |
| D4 | High | Legacy post composer | `item_photo_thumb.xml:15-24` | Remove-photo target is 20×20 dp. | Make it a 48 dp touch area (visual badge can stay small via padding/TouchDelegate). |
| D5 | Medium | All docks (Student, President, likely Officer and Coordinator) | `StudentFloatingNavigation.kt:14-49`, `StudentGlassNavigation.kt`, `activity_student_dashboard.xml:22` | (a) Scrolling content continues under **and below** the floating dock with 0 dp separation, so near-miss taps open other screens (runtime-confirmed 3× on President, 1× on Student). (b) The glass is translucent enough that body text behind it remains legible under the labels. | Mask the content area below the dock (opaque/blurred band to the system bar, or inset the scroll container to the dock's top, so nothing tappable sits under/below the dock). Raise the dock fill opacity to ≥80–90% or add real blur (the skill's glass guidance: `bg-white/80`+ in light mode). |
| D6 | Medium | Student Home / Profile / Orgs / Notifications | `student_home_reference.xml:18,24`, `view_student_home_header.xml:6,35`, `item_browse_org.xml:10`, `StudentHomeContent.kt:164,170`, `activity_student_login.xml:15` | Metadata text 11 sp (35 uses), body copy 10 sp, category chip 9 sp, campus caption 8 sp, org-chip names 10 sp. This bypasses the shared 12 sp floor that `StudentShowcaseUi.text()` enforces. | Raise `TextAppearance.Home.Meta` to 12 sp and remove ad-hoc 8–10 sp sizes; route code-set sizes through the existing `ui_text_metadata` floor. |
| D7 | Medium | Student Home "My organizations" | `StudentHomeContent.kt:135-157` | White 15 sp initials on organization faces: cyan start `#46C7FE` 1.93:1, lilac `#BB8CF5` 2.57:1, orange `#FFBF77`→`#FF8C48` 1.62–2.31:1 (fails WCAG 1.4.3). | Use darker gradient stops (≥4.5:1 with white) or dark ink on light faces. |
| D8 | Medium | Notifications (President legacy; check Student/Coordinator equivalents) | `AdminNotificationsFragment.kt` | Unread is a colour-only dot that isn't announced. | Add "Unread" to the card's content description/state description and a non-colour cue (bold title or "New" label). |
| D9 | Medium | Status vocabulary across Student/President/Coordinator | `BrowseOrgAdapter.kt:218,247`, `StudentHomeContent.kt:170`, `StudentApplicationRecords.kt`, `CoordinatorUi.kt status()` | Same state, different words and casing (JOINED/Member/Approved; PENDING/Under review/Pending; Denied/Rejected). | Define one status map (label, colour, icon) and reuse it in all adapters and builders; use sentence case. |
| D10 | Medium | Navigation labels | `UniviaNavigation.kt:66-80`, `strings` `nav_compact_*` | On phones (<600 dp) labels compact to Apps/Docs/Team/Chat, which differ from page titles. The student Messages label also flips between "Messages" and "Chat" (runtime). | Use the full noun where it fits (Messages fits in 64 dp at 1.0×); otherwise make page titles match the dock nouns. Apply the compaction rule consistently on every render path. |
| D11 | Medium | Org Details, Org Profile fragment, Org Profile activity | `StudentOrganizationDetailsFragment.kt`, `OrganizationProfileFragment.kt`, `OrganizationProfileActivity.kt` | Three different screens present an organization, with different headers, back controls and actions. Entry point decides which one you get. | Converge on Organization Details as the single student entry. Route `BrowseOrgAdapter.kt:365`, `FeedAdapter.kt:892` and `ProfileFragment.kt:648` there, with posts/members as sections. |
| D12 | Medium | Legacy tools inside new workspaces | `AdminDashboard.kt` `legacy()`, `SuperAdminDashboard.kt` `legacy()` | Members, Posts, Notifications, Org Profile, Requirements, Application Review and Announcements open older fragments with different title styles (e.g. violet regular "Notifications" vs bold "Applications"), Toast-only feedback, and no back arrow. The dock then highlights the wrong tab ("Home" on Notifications). | Wrap legacy tools in the workspace `title()` header with back and notification affordances, and progressively port them to `CoordinatorUi` primitives. Clear dock selection on non-tab pages, as the student shell already does. |
| D13 | Medium | Long editors | `EditOrgProfileActivity.kt:148`, `SuperAdminProfileActivity.kt:320`, `CreateEventActivity.kt:113`, `RenewalRequestActivity.kt`, `VerifyEmailActivity.kt:61` | Back discards edits with no warning; Verify's system Back abandons the registration silently. | Add a dirty-state `OnBackPressedCallback` with "Discard changes?" (reuse `FormSubmissionActivity.kt:135`). Confirm before abandoning verification. |
| D14 | Medium | Inputs and panels (neumorphism) | `colors.xml` `surface_*`, `outline` | Non-text contrast: recessed input vs card 1.23:1, outline 1.35–1.48:1, panel vs canvas ≈1.10:1. Fields rely on placeholder text to be recognised (WCAG 1.4.11). | Add a ≥3:1 boundary on inputs (e.g. `#8C7AA6` 1 dp stroke) and in the focus/error states. Keep the soft shadow as decoration only. |
| D15 | Medium | Student Settings → Account Security | `StudentProfilePageActivity.kt:144-156` | Eight equally weighted primary buttons mix Student ID, QR, document signatures, officer workspace, saved posts, password reset, details and manage organization under "Security". Officer/Manage buttons appear for every student. | Keep security items (password, sessions); move Saved, Signatures and Workspaces to Profile → Workspaces & tools (which already exists). Show role tools only when access exists, and use secondary styling for non-primary actions. |
| D16 | Medium | Student Applications tools | `StudentApplicationsFragment.kt:71-80` | Tool titles in three equal columns: "Announcements" breaks mid-word at 1.0× (runtime). The same tools appear on Home under an "Applications" heading. | Stack the tools or use a 2-column grid with `breakStrategy`/hyphenation. Rename the Home section "Quick tools" (it contains Announcements). |
| D17 | Medium | Feedback model | 285 `Toast.makeText`, 0 `Snackbar` | Errors and successes are transient, unanchored and unavailable later; no undo exists for any removal. | Inline errors for forms, Snackbar with action (Retry/Undo) for list operations, persistent banners for load failures. |
| D18 | Medium | Portrait lock | `AndroidManifest.xml` (most activities `screenOrientation="portrait"`) | With targetSdk 36+, Android 16 ignores orientation locks on large screens (sw ≥600 dp), so landscape layouts will appear unplanned. | Remove locks and verify landscape/split-screen (w600dp layouts already exist for the shells), or accept and test the large-screen override. |
| D19 | Medium | Org member counts | Orgs list vs President profile | "0 members" vs "1 Members" for the same organization (runtime). | Derive counts from the same query or update `memberCount` server-side on approval; fix the "1 Members" pluralisation. |

---

## E. Screen-by-Screen Evaluation

Ratings: Appearance / Function / Accessibility / Navigation / Ease, each Good (G) / Fair (F) / Poor (P). R = runtime, S = static.

| Screen | A | Fn | Ax | Nav | Ease | Evidence and notes |
|---|---|---|---|---|---|---|
| Welcome & onboarding (S) | G | G | G | G | G | Motion respects the animator scale and skips for returning users. Skip/Next/Get started are clear, and progress is announced. |
| Sign-in (S) | G | G | F | G | G | Labelled fields, password visibility with state description, busy label, Done → submit. Weak points: 8 sp university caption over the photo, mixed raw/hard-coded errors, `superadmin` alias hidden behaviour. |
| Registration + Verify (S) | G | G | F | F | G | Progress steps, password checklist, six-cell OTP with paste support, resend countdown. System Back on Verify silently abandons the flow. |
| Password recovery / reset (S) | G | G | G | G | G | Neutral wording, a 60 s resend limit, and reset shares the server password policy (`ResetPasswordActivity.kt:99`). |
| Student Home (R) | G | F | F | F | F | Strong hero and clear sections. Weak points: "See All →" under My organizations opens the directory (same as Join more and Explore organizations), 10/11 sp copy, low-contrast initials, the "Applications" heading holds Forms/Membership/Announcements, and the UI never idles. |
| Explore Organizations (R) | G | G | F | G | G | Search, filter and "Find an organization for me". Weak points: a lone "All" chip, ALL-CAPS JOINED/PENDING, a "0 members" mismatch, and a regular-weight "All Organizations (2)" heading inconsistent with other bold headings. |
| Organization Details (R) | G | F | F | F | F | Clear identity and contact. Weak points: up to three stacked primary buttons (Chat/Officer Workspace/Officers Chat), system icons (`ic_menu_share`, `ic_dialog_email`), full re-render on updates, and the rejection reason is hidden for "rejected". |
| Student Applications (R) | G | G | F | F | G | Clear rows with text status. Weak points: a back arrow on a top-level tab (Orgs/Messages have none), the "Announcemen-ts" break, faint chevrons, and "Denied" wording. |
| Messages (R) | G | G | G | F | G | Clear explanatory empty/info card; page title "Messages" vs dock "Chat". |
| Profile (R) | G | F | G | F | F | Identity card and rows. Weak points: an empty "My Organizations" section in the capture, "About UNIVIA" casing vs "Univia", and a duplicate settings gear plus "Settings" row. |
| Profile pages / Settings (S + Workspaces R) | F | F | G | F | F | All actions are filled primary buttons (flat hierarchy). Weak points: pass-through settings pages, an overloaded Security page, duplicate "Computer Science Guild" rows, and intro copy mentioning removed "registration". |
| Campus Feed (S) | G | G | F | G | G | Source/type filters, saved items and search. Weak point: 10 sp like/comment/read-more labels (`item_student_home_feed_post.xml`). |
| Join dialog (S) | F | P | F | F | P | See D1. The configured `FormSubmissionActivity` path is much better (inline errors, retained drafts, leave confirmation). |
| Chat (S) | G | G | F | G | G | Draft retained until send succeeds, duplicate-send guard (`ChatActivity.kt:568`). |
| Events / Create Event (S) | F | F | P | F | F | Pickers not keyboard-focusable, Toast validation for date/time, no insets on API 35+, no discard guard. |
| Officer workspace (S) | G | G | G | G | F | Shared builders, 48 dp, named roles. Document review and signing are split into three tabs, with zoom buttons as a pinch alternative. Drag-only signing is inherent to drawn-only signatures (see G). |
| President workspace (R) | G | G | F | F | F | Strong overview and action rows. Weak points: metric tiles lack button semantics and affordance, setup rows precede the review queue in Applications, legacy tools break visual continuity, decision dialogs are generic, and dock labels differ from titles. |
| President legacy Notifications / Org Profile (R) | F | G | F | P | F | Different header style, no back arrow, Home tab highlighted while on Notifications, colour-only unread. |
| Coordinator workspace (S) | G | G | G | G | F | Consistent `CoordinatorUi`, five labelled tabs, request badges with a counted description, confirmed decisions and sign-out. Weak points: legacy fragments for announcements/applications/documents, "UNIVIA" casing, and the raw-status decision copy. |
| Renewal review (S) | G | G | G | G | G | Separate Approve / Request Revision / Reject with confirmation and required remarks. |
| Forms builder (S) | G | G | G | F | F | Confirms removal of questions/requirements. Archive is confirmed with a clear consequence. Deep editor; filter chips. |
| Legacy members / folders / renewal request (S) | F | F | P | F | F | Heaviest Toast use (`FolderDocumentsActivity` 27, `MembersFragment` 26, `RenewalRequestActivity` 16), 38 dp all-caps uploads, no insets. |

---

## F. Design Consistency Findings

Evaluated with the skill's style rules (glassmorphism: translucent surfaces need a vibrant backdrop and 4.5:1 text; neumorphism: low-contrast warning, prefer "Soft UI Evolution" with ≥3:1 boundaries and visible focus; minimalism: restrained elements, one accent, strong hierarchy).

| Area | Finding | Evidence |
|---|---|---|
| Colour tokens | Three parallel palettes: core (`text_primary #36204F`, `surface #F1ECF8`, `brand_violet #7C3AED`, `action_blue #1558BB`), student/home (`#171044`, `#6024E8`, `#2956CC`, `#F5F2FF`), plus hard-coded hex in builders (`#3154D8→#6934DE`, `#6A36DD→#4B32D3`, `#086BCF→#7842CF`, status fills). 60+ legacy alias names (teal/amber/coral/renewal_*) all map to brand tokens. | `values/colors.xml`, `student_premium.xml`, `student_home_reference.xml`, `CoordinatorUi.kt`, `StudentHomeContent.kt:61,67` |
| Primary buttons | Four primary gradients and three heights: auth blue `#103E8C→#1558BB→#0875C1` (theme `minHeight 64dp`), student `#2956CC→#3A65D6` (48 dp, 13 sp), workspace blue→violet `#3154D8→#6934DE` (48 dp, 14 sp bold), home pills `#086BCF→#7842CF`. | `themes.xml`, `StudentProfilePageUi.kt:76-82`, `CoordinatorUi.kt` `button()` |
| Inputs | Three styles: neumorphic recessed pill (`neo_inset`, 16 sp) in auth/forms, Material outlined `TextInputLayout` in Edit Profile, raised white `StudentHomeSurface` at 12 sp in workspaces. | `themes.xml` `Widget.Univia.Input`, `StudentProfilePageUi.kt:101-107`, `OrganizationWorkspaceScreens.kt:15-29` |
| Back controls | Four styles: violet arrow `ImageButton` (workspaces), neumorphic tile with chevron (profile pages), text glyph "‹" (legacy activity/review), and none (legacy fragments, President Notifications). | Screenshots `15_`, `22_`, `27_`; layouts in C3 |
| Typography | Poppins throughout (good). Scale drift: 22/18/14/12 sp tokens vs student Home Meta 11 sp, 10 sp body, 9 sp chips, 8 sp caption; headings mix bold and regular weights ("All Organizations (2)"). | `ui_dimens.xml`, `student_home_reference.xml:18,24` |
| Status badges | Different casing and words per screen; colour pairs are AA (5–6.5:1) and always paired with text (good). | D9 |
| Icons | Mostly one outlined in-house set, with exceptions: `android.R.drawable.ic_menu_share`, `ic_dialog_email` (Org Details), text glyphs ‹ ✕ as icons (the skill's "no emoji/glyph icons" rule). | `StudentOrganizationDetailsFragment.kt:76,93` |
| Corner radii | Tokens 16/12/22 dp, but code uses 8, 10, 12, 14, 16, 20, 22, 24, 30 dp ad hoc. | `ui_dimens.xml` vs builders |
| Loading indicators | `UniviaLoadingIndicator` on only three screens; elsewhere text ("Loading organization…", "Checking account access…") without a spinner. | 13 indicator references |
| Glass / neumorphism / minimalism balance | The **student and workspace** surfaces balance well: soft single-direction shadows, white rims, lavender canvas and restrained accents. Two imbalances: (1) the dock glass is too transparent over text (legibility); (2) neumorphic recess on inputs carries no ≥3:1 boundary. Decorative motion is limited to brand reveals (good); the three unused infinite "hero circles" views should be deleted rather than reintroduced. | D5, D14 |
| Brand naming | "Univia" (wordmark), "UNIVIA" (About row, Coordinator sign-out dialog), "Univia App" (docs). | `26_student_profile.png`, `SuperAdminDashboard.kt` logout |

---

## G. First-Time User Experience

**Student (most users): mostly self-explanatory.** Onboarding explains discovery, applications and community; sign-in has a single path with Google; registration shows its steps and password rules live. On Home the next action ("Explore organizations", "Join more") is obvious, and the dock has icons **and** labels. Points of confusion a first-timer will hit:

- "Applications" appears as a Home section (with Forms/Membership/Announcements), as a dock tab ("Apps") and as a Profile row ("My Applications"), each with different contents.
- Three buttons on Home go to the same directory, and "See All" under *My* organizations isn't about *my* organizations.
- After applying, status words change between screens (Under review / PENDING / Pending).
- Settings rows (Appearance, Language, Accessibility) lead to a page that only sends you to Android settings.
- Hitting the organization limit after filling the legacy join form loses the work (D1).

**President:** understandable thanks to the Overview and "Needs Your Attention" rows. Applications puts setup rows above the queue; "Members & Officers" (legacy) and the "Officers" tab overlap; and decision confirmations don't restate the decision (D3).

**Officer (static):** task-oriented Home ("Needs Your Action") and a guided Review → Sign tab flow are clear. Drawn-only signatures (a product decision recorded for this project) need a pointer path; users with motor impairments or without fine finger control have no alternative route in-app. Recommend documenting an assisted/offline alternative rather than changing the decision.

**Coordinator (static):** the clearest staff workspace, with labelled tabs, request badges, filters and confirmed decisions. Legacy fragments inside it (Announcements, Application Review, Documents) are visually and behaviourally different.

**Conclusion:** a first-time Student or President can complete core tasks without instruction. Vocabulary and duplicated destinations will cause hesitation and some errors, and the legacy join path can lose work.

---

## H. Positive Design Decisions to Preserve

1. **Shared native primitives** (`CoordinatorUi.interactive`, `StudentShowcaseUi`) that guarantee 48 dp targets, ripple, a visible 2 dp focus ring, Button/RadioButton roles and a 12 sp floor. Runtime dumps confirmed 48 dp filter chips and search fields across President tabs.
2. **Labelled five-tab docks** with selected state, tab semantics (`UniviaNavigation.kt` collection info and role description) and IME-aware hiding (runtime-confirmed).
3. **Predictable Back**: non-Home tab → Home → exit, and detail → previous (runtime-confirmed in President, code-confirmed in Student/Coordinator).
4. **Consistent confirmation of destructive actions** (72 dialogs: delete post/file/folder/event, remove member/question/requirement, archive form/document, sign-out).
5. **Honest states**: loading/empty/error separated, cached tab content and scroll preserved, delayed spinners to avoid flashes, and no seeded demo records in production UI.
6. **Text contrast**: nearly all text pairs AA (`text_primary` on surface 12.3:1, `home_secondary` 6.9:1, status chips 5.0–6.5:1, white on action blues 4.86–10.05:1).
7. **Modern form patterns** in `FormRenderer`/`FormSubmissionActivity`: linked labels, required/optional text, inline errors with focus recovery, retained drafts and a leave confirmation. These are the model for fixing the legacy forms.
8. **Accessible authentication**: password visibility state descriptions, a live error region, a busy label, a paste-friendly OTP and native Google chooser.
9. **Motion restraint**: brand reveals only, respecting the system animator scale; no per-frame blur.
10. **Responsive groundwork**: `layout-w600dp` shells with navigation rails, an 840 dp content measure, and font-scale branches (≥1.3× stacks headings/actions; ≥1.6× compact labels).

---

## I. Prioritized Improvement Plan

**P0 — release blockers (runtime-confirmed):** none found.

**P1 — fix before calling the release PASS**

1. Join flow data loss and eligibility: D1.
2. Edge-to-edge insets on the five uncovered activities, verified on API 35/36: D2.
3. Decision-specific confirmation copy for President (D3) and Coordinator (`SuperAdminDashboard.kt:106`).
4. Touch targets below 48 dp: remove-photo 20 dp, ✕ 28 dp, glyph backs 40–45 dp, uploads 38 dp, Create Event back 40 dp, Smart Match close 42 dp (C3).
5. Text below 12 sp in Student UI (D6) and initials contrast (D7).
6. Unread state announced and not colour-only (D8).
7. Unsaved-changes guards on long editors and the Verify Back (D13).
8. Dock adjacency and legibility (D5).

**P2 — consistency and IA**

9. One status vocabulary (D9) and consistent dock/page labels (D10).
10. Consolidate organization detail screens (D11); wrap or port legacy tools (D12).
11. Restructure Account Security and hide role tools for non-role users (D15); replace pass-through settings pages with direct system-settings rows, or build real preferences.
12. Home section naming and duplicate destinations; fix "See All" under My organizations; Applications tool layout (D16).
13. Input boundary ≥3:1 and a unified input style (D14, F).
14. Unify primary buttons, back controls, radii and the icon set (F).
15. Feedback model: inline errors and Snackbar with Retry/Undo instead of Toasts (D17).
16. Member-count accuracy and pluralisation (D19).

**P3 — polish and hygiene**

17. Remove dormant activities/layouts/hero views; register or delete `EmailSenderActivity`; delete hidden `studentSearchButton`/`studentProfileSettingsButton`.
18. Replace system drawables and text glyphs with the in-house icon set.
19. Searches: IME action Search, clear (×) button, query-aware empty text; Documents empty state copy.
20. Resolve lint: 626 `HardcodedText`, 27 `LabelFor`, 37 `Autofill`, 3 `KeyboardInaccessibleWidget`, 328 `UnusedResources`.
21. Identify the continuous update that prevents UI-automation idle on Student Home.
22. Decide on orientation locks (D18) and run large-font, landscape, tablet and TalkBack passes.

---

## J. Final Verdict — **CONDITIONAL PASS**

**Why not FAIL:** every role's primary workflow is implemented and reachable. The runtime-tested navigation (15 distinct screens across Student and President) behaved predictably. Destructive actions are confirmed, text contrast is largely AA, the newest workspaces meet 48 dp and semantic-role requirements, and no crash or dead primary control was observed.

**Why not PASS:** the app currently fails several of the requested criteria:
- **Accessibility:** WCAG 2.2 AA is **not met** (1.4.3 initials contrast, 1.4.11 input boundaries, 1.3.1/1.4.1 unread state, 2.1.1 keyboard-inaccessible pickers, sub-48 dp targets, pervasive 8–11 sp text).
- **Consistency:** two UI generations, four primary-button styles, three input styles, four back styles, and inconsistent status and navigation vocabulary.
- **Form robustness:** data loss in the legacy join path and on long editors.
- **Responsiveness:** unverified and statically at risk on Android 15+ and large screens.

**To reach PASS:** complete all P1 items, then re-test with runtime evidence on (a) the current phone at 1.0×, 1.3× and 2.0× font scale, (b) an API 35/36 emulator with gesture navigation and the keyboard open, (c) TalkBack across one full flow per role (Student apply → track; President review → decide; Officer review → sign; Coordinator request → decide), and (d) a large-screen/landscape configuration. Re-score afterwards.

### Scores (0–10)

| # | Area | Score | Evidence |
|---|---|---|---|
| 1 | Overall visual design | **7** | Cohesive lavender glass, Poppins and campus imagery across new surfaces (runtime screenshots); held back by dock legibility, legacy screens and small type. |
| 2 | Design system consistency | **4** | Three palettes, four primary gradients, three input styles, four back styles, ad-hoc radii (section F). |
| 3 | User-friendliness | **6** | Clear core tasks and labelled navigation; duplicated destinations, vocabulary drift, pass-through settings. |
| 4 | Navigation usability | **6** | Predictable Back and labelled tabs (runtime); label mismatches, three org-detail screens, mislabelled "See All", legacy pages highlighting the wrong tab. |
| 5 | Button and interaction clarity | **6** | 48 dp, ripple and focus in new code; metric tiles without affordance or role, flat button hierarchy on profile pages, glyph icons, sub-48 dp legacy targets, near-miss strip under the dock. |
| 6 | Form usability | **5** | Excellent auth and configured forms; legacy join data loss, Toast validation, free-text dates/course, no unsaved-changes guards, 12 sp workspace inputs. |
| 7 | Accessibility | **4** | Strong labels and semantics in new code, but multiple AA failures (J) and lint counts. |
| 8 | Responsiveness | **5** | w600dp rails, font-scale branches and IME handling (runtime); five screens without insets on API 35+, portrait locks, a mid-word break at 1.0×, large-font/landscape unverified. |
| 9 | Visual hierarchy | **6** | Good section headings and hero; equal-weight button stacks, setup rows above queues, multiple primaries on Org Details. |
| 10 | Component consistency | **4** | Same concepts rendered by different components (status, back, input, org detail, notifications). |
| 11 | Workflow efficiency | **6** | Short paths to apply, review and decide; extra hops (Join → directory → dialog, Settings pass-through pages, duplicate officer surfaces). |
| 12 | Professional design quality | **6** | The new surfaces look polished; residual legacy UI, hard-coded copy (626 lint items) and naming inconsistencies lower the finish. |
