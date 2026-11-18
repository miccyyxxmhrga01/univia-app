# UNIVIA — UI/UX Remediation and Interaction Validation

**Date:** 13 November 2026 (work started 9 November) · **Inputs:** `docs/UIUX_AUDIT_REPORT_2026-11-09.md`, `docs/UIUX_IMPLEMENTATION_REPORT.md`, `docs/uiux-audit-2026-11-09-element-inventory.csv` · **Skill:** UI UX Pro Max (re-loaded for this work; its touch-target, contrast, form-feedback, loading, navigation and glass/neumorphism rules guided each change).

**Testing boundaries:** runtime checks ran on the connected realme RMX2180 (Android 11 / API 30, 360×800 dp, font scale 1.0) using the President, Coordinator and (rejected) Student credentials the user supplied. No approvals, rejections, submissions, uploads, messages, signatures or profile edits were made against production data. The phone was left signed in to the President account on the President workspace. No database migration was written or deployed.

> **Corrections to the 9 November audit.** (1) **D2 was a false positive:** `UniviaApplication.kt:27` applies `UniviaInsets.apply()` to every non-floating activity on resume, so the five "uncovered" screens already handle system bars and the keyboard. Only `adjustResize` was missing (now added). (2) **D13 overstated the Coordinator profile editor:** edits happen in a dialog, so leaving the activity loses nothing; the real risk was an outside tap dismissing that dialog (now prevented).

---

## 1. Implementation Summary

| Area | What changed | Why |
|---|---|---|
| Join organization (D1) | Eligibility (3-organization limit, already-member, already-pending) is checked against current server records **before** any form opens, with an explanatory dialog and a "View my requests" route. Server-side re-checks on submit now show **inline** errors and **keep the sheet open** with the message and picked files. Cancel, Back and outside taps ask before discarding. If recruitment details fail to load, Submit becomes "Try again" instead of submitting blind. Missing required documents are flagged on their own upload slot. Success uses an anchored Snackbar with an action. | The audit showed students could fill in and upload, then lose everything. |
| Unsaved changes (D13) | New shared `UnsavedChangesGuard` (data snapshot plus Back/Up handling) applied to Edit Organization Profile, Create Event and Renewal Request (while uploading). Verify Email asks before system Back abandons verification. The Coordinator Edit Account dialog no longer closes on an outside tap. | Long editors discarded work silently. |
| Decision confirmations (D3) | New shared `DecisionConfirmation`: the title names the decision and the applicant ("Approve ⟨applicant⟩'s application?", "Reject …?", "Ask … to revise …?"), the body restates the remarks, the button is the verb, and Reject is styled destructive. Used by President and Coordinator. | "Save this application decision? / Confirm" didn't say what was being saved. |
| Touch targets | Remove-photo badge 20→48 dp (badge kept at 24 dp via an inset drawable). "✕" text glyphs replaced by labelled 48 dp icon buttons. Glyph "‹" back buttons replaced by labelled 48 dp icons. Create Event back 40→48 dp. Renewal UPLOAD 38→48 dp, sentence case, and white text (5.70:1) instead of #665672 on violet. Smart Match close 42→48 dp. Upload slots and "Remove all" have a 48 dp minimum. | Android 48 dp minimum; skill rule `touch-target-size`. |
| Floating dock (D5) | A tap-absorbing backdrop now sits under the dock. It fades in 16 dp above the dock and is about 85–96% canvas below it, so near-miss taps no longer open hidden content and text no longer shows through the glass behind the labels. Scroll clearance raised to overlap + 24 dp. The glass dock itself is unchanged. | Runtime-confirmed near-miss taps and legibility problem. |
| Navigation vocabulary (D10, user decision) | Dock labels and page titles now match: Student Home·Orgs·**Requests**·**Messages**·Profile; President Home·**Requests**·**Documents**·**Officers**·**Messages**; Officer Home·**Tasks**·**Documents**·**Messages**·**Profile**; Coordinator Home·Orgs·Requests·**Reports**·**Profile**. All abbreviation code (Apps/Docs/Team/Chat/Roles/Reqs/Stats/Me) was removed. Labels fit on one line inside the selection pill: measured with the label's own paint, never below 10 dp, with slightly tighter tracking. Each tab's spoken name starts with its visible label (WCAG 2.5.3). The Student Requests tab lost its stray back arrow. | The user chose "Requests + full names". |
| Status vocabulary (D9) | New shared `StudentStatusLabels`: Member / Under review / Awaiting Coordinator / Needs revision / Not approved (Approved only for organization registrations). Used by Home, the Orgs badges (no more ALL-CAPS JOINED/PENDING/FULL/CLOSED/JOIN) and Requests filters and badges. Reviewers keep decision words (Approved/Rejected). | The same membership was "Member", "JOINED" and "Approved" on three screens. |
| Typography (D6) | `TextAppearance.Home.Meta` 11→12 sp (35 uses) and `Home.Tool` 10→12 sp; alert filter 11→12 sp. All 8–11 sp text in Student chat, feed, notification, profile and directory rows is now 12 sp; Home hero and explore body copy 10→12 sp; the notification badge 11→12 sp. | Readable-size rule; lint SmallSp. |
| Contrast (D7) | Organization initials faces darkened within the same hue families: white text now ≥4.99:1 (was 1.62–2.57:1). | WCAG 1.4.3. |
| Notifications (D8) | President/Coordinator list: unread titles are semibold, the spoken label starts with "New.", a state description says Read/Unread, and the item has a button role. | Unread was a colour-only, unannounced dot. |
| Keyboard access | Create Event date/time fields are focusable and open on Enter, D-pad centre or Space, with no IME; XML updated to match. | WCAG 2.1.1; lint KeyboardInaccessibleWidget. |
| Search (P2) | Shared `CoordinatorUi.searchBox` for all workspaces: search icon, IME Search (hardware Enter too), 14 sp input, labelled 48 dp clear button, and a focus ring kept via `addStatesFromChildren`. Empty states distinguish "nothing yet" from "nothing matches this filter or search". | Placeholder-only fields, no clear control, misleading "match this view" copy. |
| Button hierarchy | `CoordinatorUi.button(secondary = true)`: glass with violet label. "Request Revision" is secondary, so Approve is the single primary action. President and Coordinator home metric tiles now have button role, ripple, focus ring and a spoken "label, count". | Skill: distinguish primary and secondary actions. |
| IA and settings (D15, D16) | Account Security now holds only security items (reset password, Student ID, QR, details, Workspaces & tools); role tools live in Workspaces & tools, which shows them only when the account has access. Misleading settings hints were clarified ("Light campus theme · Android display settings"). Home's "Applications" tools heading became "Quick tools". "See All →" under My organizations now opens the student's Memberships page instead of the directory. Requests tools became full-width rows, so "Announcements" no longer breaks mid-word. | Duplicate destinations and misleading labels. |
| Profile (new runtime defect) | The student's own Profile never loaded "My Organizations": the listeners only started for the staff view-only profile. They now always start; loading and error-with-retry states are inline; a member is no longer told "not a member" while organizations load. | Runtime-confirmed empty section. |
| Member counts (D19) | The Student directory and Coordinator lists/CSV never show fewer members than the live approved count, and pluralise correctly ("1 member"). | "0 members" vs "1 Members" for the same organization. |
| Copy and brand | Garbled "Membership ? Coordinator decision" fixed to "·". User-facing "UNIVIA" became "Univia" (sign-out dialogs, settings, registration). All-caps logo labels are now decorative, so TalkBack no longer spells them letter by letter. | Consistency and screen-reader quality. |

### 1b. Round 2 — continued fixes (13 Nov, afternoon, after "continue to fix the ui")

| Area | What changed | Verified |
|---|---|---|
| Legacy tools in workspaces (D12, partial) | President and Coordinator **Notifications** now have the workspace header: a labelled 48 dp back control and a 20 sp heading (`legacyToolBack`). While **any** legacy tool (notifications, members, posts, requirements, organization tools, documents, student profile) is open, **no dock tab is shown selected**. The selection returns when Back pops to a workspace page. | **Device:** the President bell opens Notifications with every dock tab `selected=false` and the glass pill faded out. The back arrow returns to Home, and Home is re-selected. |
| Coordinator Profile | Profile is a dock destination, so its stray back arrow was removed, as on Organizations/Requests/Reports. System Back still returns to Home. | Compile and code review only. **Device check not done:** it would need the shared phone signed out of President and into Coordinator. |
| President Requests hierarchy | The applicant queue now comes **first**. "Forms & Requirements" and "Campus Forms & Documents" moved below it, under an "Application setup" heading. | **Device:** the Mic Dahryl row is first, and setup follows. |
| Field boundaries (D14) | New `field_outline` (#7D7598) token. Every text field, picker, search and upload target gets a 1 dp resting outline: a new `neoStyle="field"` for the neumorphic input drawables (`neo_inset`, `bg_edittext`, `bg_search`, `bg_*input*`, `*textarea*`), and `StudentHomeSurface.field()` for the code-built workspace, form-renderer and review fields. Focus keeps the 2 dp violet ring. Chips, toggles, role pills and nav selection are unchanged. | **Device pixel sample** on the President search: the rendered outline is #7D7598, **3.97:1** against the page and **4.25:1** against the field fill. Computed ≥3.45:1 against white, `surface` and the lavender page tone. |
| Create Event feedback (D17, partial) | Toasts became **inline** `TextInputLayout` errors. Every missing field (title, date, time, venue) is marked at once. The first one takes focus; picker fields scroll into view instead. Each error clears when its field changes. A failed save keeps the form and offers **Try again** in a Snackbar instead of a raw exception toast. | **New instrumentation test** `CreateEventValidationUiTest` passes on the device. The form is never completed, so nothing is written. |
| Cold start | A signed-in, server-confirmed account now opens its cached home **directly**: the first version of the shortcut never fired, because `verificationEmail` falls back to the session email. The access guard on that screen still re-checks with the server. The launcher's starting window now shows the brand mark (a 336 px copy, so the system never decodes the 1080 px logo) instead of an empty lavender screen. | **Device:** launch goes straight to `AdminDashboardActivity` (before, `StudentSignUpActivity` came first, then the dashboard). Time to first dashboard frame: **4.2–4.4 s** (5.0–5.5 s before). A screenshot 1.2 s into launch shows the brand mark. The live, read-only `AutomaticWorkspaceNavigationUiTest` (explicit opt-in) passed: launch opens the President home with authorized data loaded. Timing logs (added temporarily, then removed) show Univia's own start-up code takes ~140 ms. The other ~2.4 s passes before `Application.onCreate` in this debuggable build (process, dex and library initializers). |
| 320 dp dock labels | Fixed by the **parallel dock session** (water-filled tab widths only when equal tabs can't fit the full names at the 10 dp floor; pill radius 12 dp). | That session reports 29 passing tests. This session's run of the Organization, Officer and Coordinator workspace suites, which include the 320×640 fixture, also passed. |

## 2. Resolved Issues (with sources)

| Audit ID | Status | Key sources |
|---|---|---|
| D1 join data loss | **Resolved** (runtime: limit/pending dialogs not reachable with current data; logic unit-tested) | `MembershipEligibility.kt`, `BrowseOrgsFragment.kt` (`showJoinDialog`, `openApplication`, `explainJoinBlocked`, `confirmSent`, `submitJoinRequest`), `JoinOrgDialog.kt`, `dialog_join_org.xml`, `item_recruite_upload.xml` |
| D2 insets | **False positive**; `adjustResize` added for Create Event and Renewal Request | `AndroidManifest.xml` |
| D3 decision dialogs | **Resolved** (unit-tested; runtime UNVERIFIED because no pending applications exist) | `DecisionConfirmation.kt`, `AdminDashboard.kt:86-93`, `SuperAdminDashboard.kt:100-113` |
| D4 + C3 touch targets | **Resolved** | `item_photo_thumb.xml`, `bg_remove_badge_target.xml`, `item_recruit_file.xml`, `item_recruite_requirement.xml`, `activity_organization_profile.xml`, `fragment_super_admin_application_review.xml`, `activity_create_event.xml`, `activity_renewal_request.xml`, `activity_smart_match.xml`, `fragment_admin_dashboard.xml`, `fragment_dashboard.xml` |
| D5 dock adjacency and legibility | **Resolved and runtime-verified** | `StudentFloatingNavigation.kt` |
| D6 small text | **Resolved for Student UI** (3 SmallSp remain: the login caption exception and two dormant layouts) | `student_home_reference.xml`, `student_notifications.xml`, `view_student_home_header.xml`, `item_browse_org.xml`, `item_student_*`, `fragment_student_showcase_profile.xml`, `StudentHomeContent.kt`, `activity_student_dashboard.xml` |
| D7 initials contrast | **Resolved** | `StudentHomeContent.kt` |
| D8 unread indicator | **Resolved and runtime-verified** | `NotificationAdapter.kt`, `ui_remediation_strings.xml` |
| D9 status vocabulary | **Resolved and runtime-verified** | `StudentStatusLabels.kt`, `StudentApplicationRecords.kt`, `BrowseOrgAdapter.kt`, `StudentHomeContent.kt` |
| D10 nav labels | **Resolved and runtime-verified at 360 dp**; **320 dp resolved in round 2** by the parallel dock session (its tests, plus this session's workspace-suite run) | `UniviaNavigation.kt`, `OrganizationWorkspaceNavigation.kt`, `OfficerWorkspaceNavigation.kt`, `CoordinatorUi.kt`, `*WorkspaceModel.kt`, `CoordinatorModel.kt`, string values |
| D13 unsaved changes | **Resolved** | `UnsavedChangesGuard.kt`, `EditOrgProfileActivity.kt`, `CreateEventActivity.kt`, `RenewalRequestActivity.kt`, `VerifyEmailActivity.kt`, `SuperAdminProfileActivity.kt` |
| D15 Security page / settings | **Resolved** | `StudentProfilePageActivity.kt`, `student_settings.xml` |
| D16 Requests tools wrap | **Resolved and runtime-verified** | `StudentApplicationsFragment.kt` |
| D19 member counts | **Resolved** (Student runtime-verified; Coordinator fixed after the run) | `BrowseOrgsFragment.kt`, `BrowseOrgAdapter.kt`, `CoordinatorModel.kt`, `CoordinatorScreens.kt` |
| Search / empty states / metric tiles / button hierarchy | **Resolved** | `CoordinatorUi.kt`, `*WorkspaceFragment.kt`, `OrganizationWorkspaceScreens.kt`, `CoordinatorScreens.kt` |
| Glyph and garbled copy, brand casing | **Resolved** | `CoordinatorScreens.kt`, `SuperAdminDashboard.kt`, `OfficerWorkspaceActivity.kt`, `AdminDashboard.kt`, string files |
| D14 input boundaries (round 2) | **Resolved and measured on the device** (3.97:1 / 4.25:1) | `ui_remediation_colors.xml`, `neo_attrs.xml`, `NeumorphicDrawable.kt`, `CampusGlass.kt`, `StudentHomeArtwork.kt`, 13 input drawables, `OrganizationWorkspaceScreens.kt`, `CoordinatorReviewUi.kt`, `FormRenderer.kt`, `CoordinatorUi.kt` |
| D12 legacy tools (round 2) | **Partial**: dock deselection on all legacy tools and the Notifications back header are runtime-verified; six other legacy screens still rely on system Back (§3) | `AdminDashboard.kt`, `SuperAdminDashboard.kt`, `fragment_admin_notifications.xml`, `fragment_notifications.xml`, `AdminNotificationsFragment.kt`, `NotificationsFragment.kt` |
| Cold start (round 2) | **Improved and runtime-verified** (direct landing and branded starting window); still ~4.2 s to the first frame in the debug build | `MainActivity.kt` (`WelcomeActivity`), `StartupDestinationCache.kt`, `launch_background.xml`, `univia_launch_mark.png`, `ui_remediation_themes.xml`, `AndroidManifest.xml` |

## 3. Remaining Issues (not fully resolved)

| Issue | Status / reason |
|---|---|
| ~~320 dp phones: "Documents" doesn't fit one line~~ | **Resolved in round 2** by the parallel dock session (§1b). |
| **President cannot create events** (new, functional). `EventsActivity` shows its add button only when the legacy `users.role == "admin"` and `users.organizationId` equals the organization. The President account's workspace comes from the current access model, so the button is hidden, and Events shows only "No events yet." | **Not changed:** this is authorization logic, not UI, and verifying a fix would mean writing an event to production. Recommended fix: base `canCreate` on `accountAccess()` presidency of this organization (the server still enforces writes), then test with staging data. |
| Cold start still takes **~4.2 s to the first dashboard frame** on this phone (debug build). | **Improved, not solved** (§1b): direct landing, branded starting window, ~1 s faster. The remaining time is process start before `Application.onCreate` in a debuggable 51 MB build. A release build with R8 and a baseline profile should be measured before further work. |
| Legacy tools (D12): Members, Requirements, Posts (`AdminDashboardFragment`), Organization tools (`OrganizationProfileFragment`), Coordinator Announcements (`DashboardFragment`), `DocumentsFragment` and the staff view of `ProfileFragment` still have **no on-screen back control** (system Back works, and the dock no longer claims Home). | **Partial.** Several of these fragments are also root tabs elsewhere, so a back arrow needs a host-supplied flag rather than a layout change. |
| Workspace dock tabs measure **64–65 × 42 dp** (66 × 44 dp on Events) in the uiautomator dump, below the 48 dp target height. | **Open; reported to the parallel dock session**, which owns those files. |
| Toast-only feedback (D17): 267 `Toast.makeText` calls remain (counted 13 Nov, after round 2), mostly in legacy screens. | Partially done (join flow, profile, workspace search, Create Event). |
| Coordinator Profile back-arrow removal | **Runtime UNVERIFIED** (see §1b); code- and compile-verified. |
| Three organization-detail screens (D11); Org Details "Join" detours via the directory. | Not done. |
| Portrait locks on large screens (D18), landscape, tablets, Android 15+/16. | Not verified: no emulator available; the phone is API 30. Tablet layout is covered only by the 800×1280 instrumentation fixtures. |
| Student-only account | **UNVERIFIED:** the supplied Student credentials were rejected by the server; Student surfaces were exercised through the President account's Student interface. |
| Join eligibility dialogs, decision dialogs, Coordinator membership decision | **Runtime UNVERIFIED:** no eligible organization or pending application exists, and none were created. Covered by unit tests and code review. |
| Login university caption (8 sp) | Intentional exception: a decorative lockup inside the measured login composition (DESIGN.md). |
| Drawn-only signatures (motor accessibility) | Product decision recorded in memory; unchanged. |
| Dormant code (unused activities and layouts) | Not deleted (user asked not to delete without verified references; P3). |
| WCAG 2.2 AA | **Not claimed.** No TalkBack or switch-access pass and no font-scale change on the device. |

## 4. Interaction Testing Results

**Inventory:** 645 interactive elements discovered (405 XML, 240 code-built call sites) per the audit CSV.

**Runtime checks executed this round (on device):** 48 distinct elements or states across Student, President, Officer and Coordinator, plus sign-in, recovery and registration.

| Outcome | Count | Examples |
|---|---|---|
| PASS on the build under test | 41 | All dock tabs for each role open the right page, with matching titles and spoken names. Near-dock taps (y=1490/1500) are absorbed; the dock tap at 1478 still navigates. Requests/Documents/Officers/Messages titles match. Search typing, filtering and clear work. Filter-aware empty states. Unread spoken as "New." with a bold title. Sign-out dialog and confirm. Student Quick tools; See All → Memberships; Member/Under review badges; "1 member". Requests page rows and filters. Settings hints; Password & Security contents. Sign-in invalid-email inline error with focus; password toggle; recovery prefill and Back; registration inline validation; invalid-credential error. Coordinator and President sign-in routing; Coordinator tiles and tabs; Officer workspace tabs and titles. |
| FAIL → fixed and re-verified on device | 2 | Profile "My Organizations" never loaded; selected "Documents" label clipped by the pill. |
| FAIL → fixed, **not** re-verified on device | 5 | Search focus ring (the row now inherits focus); hardware Enter for Search; double period in notification speech; Coordinator "0 members"; "Sign out of UNIVIA?" in the Coordinator and Officer dialogs. |
| Open (found, not fixed) | 1 | ~~Cold-start blank screen~~: improved in round 2 (§1b). |
| UNVERIFIED | — | Student-only account; join and decision dialogs; font-scale changes on hardware; TalkBack; landscape; Android 15+. |
| **Round 2, on the device** | 9 checks: **9 pass** | Notifications back header; dock deselection on a legacy tool; Back re-selects Home; Requests order; search outline contrast (pixel-measured); direct cold-start landing (×3 launches); branded starting window; Events screen reached (found the add-button finding, §3); President home restored. |
| Round 2, open | 2 | President can't create events (§3); dock tab height 42 dp (§3). |

**Coverage change:** the audit runtime-tested 29 elements, all on Student and President. This round adds Coordinator, Officer and the auth screens, for 48 runtime checks plus 37 instrumentation tests covering workspace, navigation, form and Student surfaces at 320/360/800 dp and 1×/2× text.

## 5. Before-and-After Evaluation (UI UX Pro Max criteria)

| # | Area | Before | After | Evidence for the change (and what holds it back) |
|---|---|---|---|---|
| 1 | Overall visual design | 7 | **7** | Dock legible, larger type; legacy screens unchanged. |
| 2 | Design system consistency | 4 | **5** | Shared status vocabulary, search box, decision dialog and secondary button; three palettes and three input styles remain. |
| 3 | User-friendliness | 6 | **7** | Eligibility first, accurate See All, clear Requests tab, honest settings. |
| 4 | Navigation usability | 6 | **8** (r1: 7) | Labels equal titles equal spoken names; near-miss taps fixed; 320 dp fit fixed (parallel session); legacy tools no longer claim a tab, and Notifications has a back control. Six legacy screens still lack one; dock tabs are 42 dp tall. |
| 5 | Button and interaction clarity | 6 | **7** | 48 dp targets, labelled icons, tile semantics, explicit decision verbs, primary/secondary. |
| 6 | Form usability | 5 | **7** (r1: 6) | Join data preserved, unsaved guards, keyboard pickers, inline join and Create Event errors, visible field boundaries everywhere; many legacy Toasts remain. |
| 7 | Accessibility | 4 | **6** (r1: 5) | 12 sp floor, initials contrast, unread announced, keyboard pickers, field boundaries ≥3:1 (device-measured); no TalkBack audit. |
| 8 | Responsiveness | 5 | **6** (r1: 5) | Insets OK; 320 dp labels fixed; cold start lands directly behind a branded window, though still ~4.2 s in debug; landscape and Android 15+ unverified. |
| 9 | Visual hierarchy | 6 | **7** (r1: 6) | Single primary on decisions; the President Requests queue now precedes setup. |
| 10 | Component consistency | 4 | **5** | Shared builders reused across roles; legacy fragments unchanged. |
| 11 | Workflow efficiency | 6 | **6** | Fewer dead ends, but the Org Details → Join detour remains. |
| 12 | Professional design quality | 6 | **6** | Cleaner copy and brand casing; legacy UI and 619 hard-coded strings remain. |

## 6. Regression Test Results

| Check | Result |
|---|---|
| Baseline before changes | Build OK; **166/166** unit tests pass. |
| `:app:assembleDebug`, `:app:assembleDebugAndroidTest` | **Pass** (final runs 13 Nov). |
| `:app:testDebugUnitTest` | **172/172 pass** (166 existing plus 6 new in `UiuxRemediationModelTest`). One existing assertion updated for the intentional "Needs revision" casing. |
| `:app:lintDebug` | **0 errors**, 1,774 warnings (1,795 at audit). SmallSp 18→3, KeyboardInaccessibleWidget 3→1, HardcodedText 626→619. A first run caught 3 new `UseAppTint` errors from this work; they were fixed. |
| Instrumentation run 1 (10 suites, 37 tests) | 32 pass, 5 fail: 4 nav-label regressions introduced by this work (labels wrapping at 2× text) and 1 assertion on intentionally renamed copy. |
| Run 2 after fixes (37 tests) | 34 pass, 3 fail (a measurement artifact of re-sizing during a manual layout pass). |
| Run 3 after fix (4 navigation suites, 18 tests) | **16 pass, 2 fail**: the 320×640 dp fixture (§3, open). WorkflowUx, FormRenderer, StudentFloatingNavigation, StudentHome, StudentNotifications and StudentShowcase passed in run 2. |
| Not run (by design) | `BrandUiSmokeTest`, `CoordinatorOrganizationLiveTest`, `OrganizationMediaLiveTest`, `StudentProfileUiTest`: they touch auth state, onboarding prefs or live data. |
| Auth and role routing | Runtime-verified: President → President workspace, Coordinator → Coordinator workspace, invalid credentials → inline error; sign-out → sign-in. |
| Document and signature workflows | No code paths changed; covered by the existing `WorkflowUxTest` (passed). |
| Supabase compatibility | No schema, RPC or query changes; reads unchanged. The eligibility check reuses the existing `memberships` query shape. |
| **Round 2:** `:app:testDebugUnitTest` | **172/172 pass.** |
| **Round 2:** `:app:lintDebug` | **0 errors**, 1,772 warnings (1,774 after round 1). New warnings in round-2 files are only `UnusedAttribute` (`accessibilityHeading`, ignored below API 28) and `Overdraw` on the two notification roots. |
| **Round 2:** instrumentation on the device (`am instrument`, no uninstall) | **35/35 pass:** `CreateEventValidationUiTest` (new), `OrganizationWorkspaceUiTest`, `CoordinatorWorkspaceUiTest`, `OfficerWorkspaceUiTest` (all including the 320×640 fixtures), `UiRefinementTest`, `FormRendererUiTest`, `WorkflowUxTest`, `StudentNotificationsUiTest`, `CachedNavigationUiTest`, `AutomaticWorkspaceNavigationUiTest` (with the live, read-only opt-in; its screenshot timestamp confirms it ran rather than being skipped). |
| Round 2: production data | Only reads. Create Event was exercised with empty fields only; no event, approval or message was written. |

Logs: `build/uiux-remediation/{baseline-build-unit,final-build-3,instrumentation,instrumentation-2,instrumentation-3}.log`; round 2: `build/uiux-remediation/{final-build-round2,final-build-round2b,instrumentation-round2}.log`. Screenshots: `build/uiux-remediation/runtime/` and `build/uiux-remediation/runtime-round2/`.

## 7. Final UI/UX Verdict — **CONDITIONAL PASS**

The confirmed high-severity usability defects from the audit (join data loss, ambiguous decisions, sub-48 dp targets, near-miss dock taps, colour-only unread, sub-12 sp Student text, low-contrast initials, inconsistent labels and statuses, and the newly found empty Profile organizations) are fixed. Most are verified on the device, and unit, lint and most instrumentation checks pass.

**After round 2** the 320 dp label fit (parallel session), field boundary contrast and the Requests hierarchy are resolved. Legacy-tool dock selection and the cold-start landing are fixed on the device. Every instrumentation suite in this session's run passes.

It's still not a PASS because:
- Presidents can't reach Create Event (an authorization gate on the legacy role; §3);
- six legacy tool screens lack an on-screen back control, and dock tabs are 42 dp tall;
- cold start still takes ~4.2 s to the first frame in the debug build (now behind a branded window);
- WCAG 2.2 AA is not verified (no TalkBack, font-scale or Android 15+ testing).

**To reach PASS:**
1. ~~Fix the 320 dp label fit~~ (done).
2. Measure cold start on a release build with R8 and a baseline profile; ~~add a branded or progress state~~ (done).
3. ~~Give fields a ≥3:1 boundary~~ (done).
4. Add a host-supplied back header to the six remaining legacy tools (~~dock selection~~ and Notifications are done).
5. Decide the Events permission (base it on current presidency) and test it with staging data.
6. Raise dock tab hit areas to 48 dp tall (parallel session's files).
7. Run TalkBack and 1.3×/2× font passes plus an Android 15+ emulator pass.
8. Test the join and decision dialogs with disposable staging data and a working Student account.

## 8. Modified Files

**New:** `UnsavedChangesGuard.kt`, `MembershipEligibility.kt`, `DecisionConfirmation.kt`, `StudentStatusLabels.kt`, `res/values/ui_remediation_strings.xml`, `res/drawable/bg_remove_badge_target.xml`, `test/…/UiuxRemediationModelTest.kt`.

**Kotlin:** `AdminDashboard.kt` (decision dialog, sign-out copy), `SuperAdminDashboard.kt` (decision dialog, sign-out copy), `OfficerWorkspaceActivity.kt` (sign-out copy), `BrowseOrgsFragment.kt` / `JoinOrgDialog.kt` (eligibility, inline errors, discard guard), `BrowseOrgAdapter.kt` (badges, counts), `StudentHomeContent.kt` / `StudentDashboardFragment.kt` (See All, 12 sp, contrast), `StudentApplicationsFragment.kt` / `StudentApplicationRecords.kt` (Requests page, vocabulary), `ProfileFragment.kt` (organizations load and states), `StudentProfilePageActivity.kt` (Security page), `NotificationAdapter.kt` (unread semantics), `EditOrgProfileActivity.kt` / `CreateEventActivity.kt` / `RenewalRequestActivity.kt` / `VerifyEmailActivity.kt` / `SuperAdminProfileActivity.kt` (unsaved guards, pickers), `StudentFloatingNavigation.kt` (dock backdrop), `UniviaNavigation.kt` (full labels, fitting, spoken names; **later also edited by the parallel dock-restyle session**), `OrganizationWorkspaceNavigation.kt` / `OfficerWorkspaceNavigation.kt` / `CoordinatorUi.kt` (labels, search box, secondary button), `OrganizationWorkspaceModel.kt` / `OfficerWorkspaceModel.kt` / `CoordinatorModel.kt` (titles, member count), `OrganizationWorkspaceScreens.kt` / `CoordinatorScreens.kt` (tiles, empty states, copy), `OrganizationWorkspaceFragment.kt` / `OfficerWorkspaceFragment.kt` / `CoordinatorWorkspaceFragment.kt` (search box, logo a11y), `OrganizationProfileActivity.kt` / `SuperAdminApplicationReviewFragment.kt` (icon back).

**Layouts and values:** `AndroidManifest.xml`; the layouts listed in §2; `student_home_strings.xml`, `organization_workspace.xml`, `student_profile.xml`, `student_settings.xml`, `signup_strings.xml`, `student_home_reference.xml`, `student_notifications.xml`.

**Tests:** `OrganizationWorkspaceModelTest.kt` (casing), `androidTest/…/OrganizationWorkspaceUiTest.kt` (renamed empty-state copy).

**Round 2:** New: `res/values/ui_remediation_colors.xml`, `res/values/ui_remediation_themes.xml`, `res/drawable/launch_background.xml`, `res/drawable-nodpi/univia_launch_mark.png` (a 336 px copy of the existing logo), `androidTest/…/CreateEventValidationUiTest.kt`. Edited: `AdminDashboard.kt` / `SuperAdminDashboard.kt` (legacy-tool dock deselection), `CoordinatorWorkspaceFragment.kt` (Profile back arrow), `OrganizationWorkspaceScreens.kt` (Requests order, field surface), `CreateEventActivity.kt` (inline errors, retry), `MainActivity.kt` (`WelcomeActivity` direct landing), `StartupDestinationCache.kt` (landing hint), `NeumorphicDrawable.kt` / `CampusGlass.kt` / `neo_attrs.xml` (field style), `StudentHomeArtwork.kt` (`StudentHomeSurface` edge and `field()`), `CoordinatorUi.kt` / `CoordinatorReviewUi.kt` / `FormRenderer.kt` (outlined fields), `AdminNotificationsFragment.kt` / `NotificationsFragment.kt` plus their layouts (back header), 13 input drawables (`neoStyle="field"`), `ui_remediation_strings.xml` (event errors; the unused `profile_my_requests` was removed after a reference check), `AndroidManifest.xml` (launch theme).

**Not this session's work (parallel dock restyle, same working tree):** `StudentGlassNavigation.kt`, `StudentNavItem.kt`, `StudentPremiumUi.kt`, `student_premium.xml`, `ui_dimens.xml`, `GlassDockMotionUiTest.kt`, and their portion of `UniviaNavigation.kt` (including the 320 dp variable-width tabs and the 12 dp pill radius).
