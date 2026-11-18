# Coordinator workspace

The subsequent [organization workspace](organization-workspace.md) revision adds
protected signature requests/attestations shared with managers and officers.
Coordinator document and renewal review screens now display these real states;
its service-only migration supersedes the original signature limitations below.

Mode: Operate. The user approved `branding/coordinator-workspace-reference.png`
and confirmed that an administrator will provision the Coordinator account.
The existing common sign-in opens this workspace after the server confirms
Coordinator access. Public signup remains Student-only.

## Layout and navigation

The native Kotlin/View implementation follows the ten-screen montage:

| Screen | Working contents and actions |
| --- | --- |
| Home | Campus greeting, live organization/request/renewal/officer counts, Needs Your Action, four quick tools, announcements and messages |
| Organizations | Search, status filters with real counts, identity/status rows, application review and manager assignment entry points |
| Organization Details | Overview, Documents, Officers and Activity; existing organization tools |
| Requests | All/Application/Renewal/Activity filters, search, actual pending submissions |
| Renewal Review | Actual renewal packet, six-document progress, previews, existing approval/rejection transactions |
| Officer Validation | Uploaded officer-list documents by saved review status, plus separately listed assigned officers |
| Sign Document | Submitted PDF preview, paging, pinch/pan/zoom, drawn signature, save signed PDF copy through Android's file picker |
| Reports & Analytics | Real status totals, donut, six-month submission trend, CSV export |
| Messages | Existing organization conversations and Coordinator/organization-manager group |
| My Profile | Actual account identity, existing profile editor, Coordinator tools, document security, reports, messages, settings and sign-out confirmation |

The five labeled floating tabs are Home, Orgs, Requests, Reports and Profile.
Organization details retain Orgs selection; renewal/officer review retains Requests.
Messages has no tab selection. Known existing staff tools carry the Coordinator
dock, with the same destinations. Tabs retain their search/filter/scroll state;
detail pages use Android Back. The keyboard hides the dock and scrolling content
receives bottom clearance.

Additional Documents and App Settings pages provide document search, real Android
notification settings, account editing, support text and sign-out confirmation.

## Visual contract

Reuse existing Poppins fonts, campus artwork, lavender backdrop, white glass
surfaces, violet/blue selection and orange accents. Inputs, status pills and
compact list rows follow the montage without replacing authentication or Student
styling. Primary controls and tabs have at least 48dp touch targets. Large text
stacks row badges, section actions and report metrics instead of squeezing them
into narrow columns. Main content caps at 840dp, and the dock caps at 520dp.
Native charts expose their actual values to accessibility services.
At large text sizes the dock displays Reqs/Stats while retaining the full spoken
Requests/Reports labels. Home and Reports use Total Orgs to avoid splitting a
long metric label. These adjustments preserve the requested text scaling.

Reference records, personal photos, counts, dates, unread badges and signature
statuses are not seeded. Missing organization status is explicitly unavailable.
Loading, empty and request-failure states are separate; failed required reads
offer Retry rather than displaying invented zero totals.

## Data and authorization

`CoordinatorRepository` reads the existing collections through the authenticated
`SupabaseDatabase` facade: organizations, memberships, organizationRenewals,
adminApplications, organizationDocuments, renewalRequirements and events.
The signed-in user's profile supplies identity. Officer names/photos are read
only for the relevant officer user IDs. Listeners start after current server
authorization and stop with the activity; generation and UID checks discard
stale callbacks. Staff reads do not opt into display-cache authorization hints.

`RegistrationNavigation` already routes server-confirmed Coordinators to
`SuperAdminDashboardActivity`. The private `bbco_private.coordinators` allowlist
is authoritative. Its legacy `firebase_uid` column binds the Supabase identity;
client `users.role`, user-editable metadata and navigation extras grant nothing.
The workspace, review activity and submitted-document viewer retain server
access guards. Export checks current server access again after the file picker.
Existing API authorization/RLS and approval workflows are retained.

No new database table, migration, privileged mobile key or public Coordinator
registration is introduced. Provision the legitimate account in Supabase Auth
administration, ensure its email/identity matches the existing private Coordinator
allowlist through the trusted administrator process, then use normal app sign-in.
Do not assign Coordinator access through a user profile role field. The UI work
does not provision an account or change the allowlist.

## Existing workflow boundaries

Renewals already require six files in this project, so the UI shows six rather
than the montage's illustrative five. The existing review handler owns approval
and rejection; the combined revision/rejection action records the existing
rejection reason rather than inventing a separate backend revision status.

The current backend has uploaded organization documents and assigned officer
memberships, but no separate officer-appointment validation transaction. The new
page reviews the available officer-list files and displays actual saved statuses;
it never treats an assigned position as a submitted appointment or invents an
Approve action. Existing organization folders remain available.

Signing exports a real flattened PDF copy with the drawn signature at the bottom
of the selected page. It does not upload a replacement, modify review status,
record council/coordinator signatures, or provide a certified digital signature.
The UI states these boundaries. PDF downloads use HTTPS, bounded redirects,
timeouts and a 25MB limit; export accepts at most 60 pages with bounded raster
dimensions. Unsupported documents retain Open Original. Temporary files are
removed when the viewer closes; signature strokes are not persisted.

CSV reports quote cells and neutralize spreadsheet formulas. Reports use actual
saved timestamps; missing/future timestamps do not become historical submissions.

## Implementation map

- Shell and routing: `SuperAdminDashboard.kt`, `CoordinatorWorkspaceFragment.kt`,
  `CoordinatorNavigation.kt`, `activity_super_admin_dashboard.xml`,
  `view_coordinator_navigation.xml`.
- Real data and rendering: `CoordinatorModel.kt`, `CoordinatorRepository.kt`,
  `CoordinatorScreens.kt`, `CoordinatorUi.kt`, `CoordinatorChart.kt`,
  `CoordinatorBadgeIcon.kt`, `values/coordinator_workspace.xml`.
- Review and PDF tools: `CoordinatorReviewUi.kt`, `RenewalReviewActivity.kt`,
  `CoordinatorDocumentActivity.kt`, `CoordinatorDocumentUi.kt`,
  `CoordinatorDocumentViews.kt`, `CoordinatorPdfExport.kt`.
- Integration: `UniviaApplication.kt`, `StudentNavigationActivity.kt`,
  `SuperAdminProfileActivity.kt`, `AndroidManifest.xml`.
- Checks: `CoordinatorModelTest.kt`, `CoordinatorWorkspaceUiTest.kt`,
  `CoordinatorAccessUiTest.kt`, `CachedNavigationUiTest.kt` and existing dashboard
  checks in `UiRefinementTest.kt`.

## Verification

Build/test logs are retained under `build/coordinator-workspace/`. Six focused JVM
tests cover real status/count behavior, six-requirement progress, search,
spreadsheet-safe CSV and six-month trends. Native tests prepare all ten montage
screens plus Documents/Settings at 320dp, 360dp, 200% text and tablet sizes, and
exercise real PDF export and signature clearing using isolated fixtures. The
fixtures never sign in as a Coordinator or write backend records.

Final local checks on 2026-11-07 passed: debug APK assembly, instrumentation APK
assembly, all 126 JVM tests, and Android lint with zero errors (1,741 warnings
remain across the project). The exact final command and output are in
`build/coordinator-workspace/tested-build.log`.

The phone reconnected for the follow-up test request. All seven device tests pass
on the Realme RMX2180 running Android 11/API 30: four Coordinator UI/PDF/signature
tests, the server-backed Student access-denial check, five-tab cached navigation,
and Campus Feed actions/footer behavior. All 48 Coordinator layouts were captured
with native Views at the four configurations above; representative captures were
visually inspected, including normal, compact, 200% text and tablet configurations.
Final captures are in `build/coordinator-workspace/verified-captures/`; per-suite
results are `final-coordinator-tests.log`, `final-access-tests.log`,
`final-navigation-tests.log` and `final-student-feed-tests.log` in the same build
directory. The updated APK was installed and normal launch restored the existing
Student Dashboard. The current session and account permissions were preserved.

In a later user-authorized setup on 2026-11-07, the Coordinator account was created
through Supabase Auth administration with email confirmed and no code/invitation
sent. Its native Auth ID was bound in the private Coordinator allowlist. Password
sign-in and the live app's verified Coordinator access response passed; the test
session was signed out. Credentials are not stored in the project. Student email
confirmation settings and existing accounts were preserved.

Coordinator phone UI sign-in, authorized review decisions, chat, submitted-file
downloads and Android file-picker export still require account-based UI checks.
No production fixture records, approval decisions or OAuth tests were performed.

## President access (2026-11-08)

Organizations → an organization → **Manage President Access** (or Home's Manage Access)
opens the existing assignment screen with that organization selected. Assign, replace and
remove now run through `bbco_organization_access`
(`supabase/migrations/20261108040000_organization_access.sql`): Coordinator-only, one
transaction per change, rejected if the screen is stale, limited to registered accounts
that finished verification, and audited in `bbco_private.audit_log`. The new and the
previous President receive in-app notifications; the screen lists the change history.
Generic writes can no longer change `adminUid` (new organizations may still start
without a President). Deployed with a passing live BEGIN/ROLLBACK run of
`supabase/tests/organization-access.sql` plus both forms suites, read-only checks and 16
passing smoke checks.

## Redesign (2026-11-13)

The user approved the interactive mockup in `design/mockups/coordinator-redesign/` and asked for
all of it to be implemented. Native building blocks live in `CoordinatorKit.kt` (glass panels,
raised controls, recessed selection, grouped rows, pills, counted filter chips, segmented view
switches, decision bar and reason sheets) with line icons `res/drawable/co_ic_*` and tokens
`co_*` in `values/coordinator_workspace.xml`. Organization and Officer workspaces keep
`CoordinatorUi` and are unchanged.

- Home leads with a compact greeting that states what is waiting, "Needs your action" queues
  with counts and oldest wait (7+ days flagged), Overview metrics and a Tools grid that no
  longer repeats the dock. Metrics stack at narrow widths and use one column at large text.
- Lists are grouped glass panels; status is always a text pill. Filter chips carry counts and
  fade at the edge; Organization details and the Reports trend use segmented view switches.
- Requests show type, age, files and signatures; Officer documents is a related queue.
- Renewal review and Membership decision keep Reject / Request revision / Approve in a fixed bar
  (the phone dock hides while it shows). Reject and revision require a reason in a sheet that
  feeds the existing handlers; approval keeps its existing confirmation.
- Document viewer (coordinator mode) separates Preview, Signatures and Sign, with icon zoom and a
  live percentage. The officer flow is unchanged.
- Messages show each conversation's latest message (one read per room, at most once a minute);
  unread counts are not shown because the chat stores no read receipts.
- The selected dock tab is recessed (`StudentGlassNavigation.recessedSelection`), Coordinator only.

Organization creation changed the same day at the user's request: students request
organizations and the Coordinator approves (applicant becomes President). The Coordinator's
New organization actions were removed; `REGISTER` now opens Requests → Applications.
Migration `20261113150000_student_organization_requests` passed
`supabase/tests/student-organization-requests.sql` inside BEGIN/ROLLBACK on production, was then
applied alone with its history row, and was verified read-only afterwards.

Verification: debug and test APKs build; 172 JVM tests pass. On the Realme, the Coordinator
render test passed every phone, compact and 200%-text screen it reached before the phone locked
during the tablet pass; the remaining tablet screens, the new student request screen and a live
approve-to-President run still need an unlocked phone. President access uses the redesign
surfaces through `CoordinatorKit.restyleAccess` (same ids and audited handlers). Not implemented:
Notifications Today/Earlier grouping and Mark all read (the merged notification model has no
timestamp and only workflow items store a read flag), and the Forms list restyle (the screen is
shared with Presidents, whose design was not part of this approval).
