# Loading and cached navigation

Previously visited student tabs retain their views and scroll positions while the
dashboard is open. Switching tabs does not replay a page entrance animation.
Home, Explore, notifications, profiles, organization pages, and other document
listeners restore account-scoped snapshots before refreshing from the server.

The shared snapshot cache has a 7-day display lifetime, a 32 MiB / 256-entry disk
limit, and a 4 MiB / 64-entry memory limit. Android may reclaim its cache directory.
Disk reads use a separate executor so slow network requests cannot hold up local
content. Collection results also prime up to 32 document detail snapshots.
Successful writes invalidate affected documents and collection queries; other
screens remain cached. Account changes clear snapshots. Network responses started
before invalidation cannot repopulate stale cache entries.

Display-only one-shot reads explicitly request `get(useCache = true)` and refresh
their snapshots in the background. Ordinary `get()` and transaction reads still
require server data. Listeners use cached display data by default, suppress
unchanged server results, and retain saved content during connection failures.
Permission failures still invalidate cached data and surface an error.

Returning verified students can view cached content while account access refreshes.
This is a presentation hint, scoped to the signed-in account. Manager/coordinator
controls continue to wait for current server access. A changed or ended session
immediately covers the previous account's content and returns to sign-in.

Cold loads use the native Material circular progress indicator and a 200 ms show
delay; quick cache reads cancel it. Home and profile loading text also waits 200 ms.
Progress does not cover already displayed content. The indicator follows Android's
animation settings. New content, expired/evicted cache entries, permission checks,
uploads, and writes can still require network access.

## Verification (2026-11-06)

The debug app and instrumentation APKs build successfully. All 90 JVM tests and all
14 native checks pass. Android lint reports no errors; 1,578 project warnings
remain. Tests cover cache expiry, account/query isolation, process restart,
selective invalidation, bounded storage, occupied HTTP workers, offline refresh,
spinner cancellation, retained tab views, header selection, and the existing Home,
Explore and Profile layouts and actions.

Native checks ran on the connected realme RMX2180, Android 11 / API 30, at
720 × 1600 pixels. The layout fixtures also exercise larger widths and font scales.
The installed APK SHA-256 matches the generated APK. Screenshots and logs are in
`build/loading-cache-*`; final results are `loading-cache-verified-build.log` and
`loading-cache-verified-device-tests.log`. The lifecycle-based navigation test
avoids requiring the live dashboard's message queue to become idle.

Five persisted snapshots survived a forced process stop, and the dashboard
restored without the account-access loading cover. Starting and drawing the app's
first window still took about 4.7 seconds on this phone during that cold launch;
caching removes the network wait for saved data, not Android's process startup.

## Session restoration (2026-11-14)

`SessionRestore` reopens the screen an account was on after the app is swiped away,
killed or the phone restarts: the workspace and its tab or detail page, plus up to three
screens above it (forms, conversations, documents). It persists the same state each
screen already saves for Android's process-death recreation (tabs, fragments, form
answers, chosen files, review remarks), so a restored screen behaves exactly like one
Android recreated. Screens opt in with `SessionRestore.state(this, saved)` before
`super.onCreate`: the four role dashboards, application/renewal forms (FormSubmission), the
new-organization request, the form builder, the document viewer, renewal review and the
Student profile pages (Edit profile, photo). Other screens reopen with their intent and typed text.

- Capture happens in `onActivityPostSaveInstanceState` (API 29+) or after the save on
  older versions. `onActivitySaveInstanceState` runs before AndroidX adds fragment state.
- Leaving a screen on purpose (Back, Submit) forgets it. Swiping the app away does not.
- Stored AES-GCM encrypted with a non-exportable Keystore key, bound to a hash of the
  account id, in no-backup storage. Each account has its own file. Sign-out deletes it.
  Snapshots expire after 14 days and are discarded when the app or OS build changes.
  Two unhealthy restores in a row stop replaying.
- Restoring never grants access: every reopened screen runs `AccountAccessGuard` and
  reloads from the server. Forms reconcile drafts with the current form version.

## Page-specific loading skeletons (2026-11-17)

The access cover (`AccountLoadingView`) and in-page loading (`CoordinatorKit.loading`)
draw an outline of the page that is loading, from `PageSkeletons`: Home, List, Documents,
Messages, Profile, Settings, Reports, Form, Detail, Conversation, Document viewer, Explore
and Notifications. Each one uses the kit's real header, search, chips, rows, tiles and
cards at their real sizes. Dashboards report their open tab or detail page through
`PageSkeletons.Source`. Other screens are matched by class. Every shape shares one
shimmer clock (`SkeletonDrawable`), the status capsule rises above a dock or composer,
and system animation settings are respected. The cover is opaque at once and draws its
outline only on start, so it never flashes a different page first.

Screens built from XML and RecyclerViews use `PageSkeletonView` (same 200 ms rule as the
old spinner, so cached loads never flash it; adapter rebinds don't restart the delay):
Student Messages (conversation rows), Notifications (alert rows), Explore feed (post
cards), Browse organizations (organization rows), and Student Home (membership rows and a
campus-update card). Signature requests and the Forms builder now use `CoordinatorKit.loading`
with the Documents, List and Form shapes. Spinners remain only for busy actions over
content that is already shown (marking alerts read, opening an alert, uploads).

Verification (2026-11-17, realme RMX2180 / API 30): `PageSkeletonsUiTest` (each page kind
has a distinct outline, role pages map correctly, the cover follows the open page),
`SessionRestoreUiTest` (real background → destroy → launcher cold start restores the
Requests tab with its saved fragments and an unfinished organization request), and 11
existing read-only suites pass. 199 JVM tests pass. A real force-stop and relaunch of the
President Documents tab showed the Documents outline, then the restored page.

## Univia loader (2026-11-17)

Loading has its own branded animation, not only skeletons (user request: "a loading animation
that suits the app interface"). `UniviaLoaderView` draws the welcome screen's medallion (the
Univia logo) on a raised glass disc that breathes gently. A violet comet with a bright head
orbits it, and a soft pulse ripples out from the disc while the app checks or fetches. It is
drawn with cached shaders and one cached logo bitmap, holds still with system animations off,
and is hidden from screen readers (the status text speaks).

- Access cover: the page outline sits at 50% behind a soft white glow. A solid, violet-shadowed
  card holds the 104dp medallion, "Opening <page>" (dock name, e.g. "Opening Documents";
  "Opening your workspace" for Home) and "Checking account access…". It enters with a
  120 ms delay and a 280 ms scale-up, lifts slightly as it fades out, and turns into the
  retry card on failure.
- In-page loading (`CoordinatorKit.loading`, `PageSkeletonView`): an 18dp orbit beside
  the status line, above the page's outline.
- Busy actions over content that is already shown use `UniviaLoadingIndicator`, now the
  compact orbit instead of the Material spinner (same 200 ms delay). Smart Match's progress bar,
  the document viewer's status row (turning while a status ends in "…": loading, previewing,
  saving) and the renewal review's signature placeholder use it too. The sign-up and password
  screens still have their own small indicators (owned by the sign-up work).

Verification (2026-11-17, realme RMX2180 / API 30): LoadingFeedback, StudentNotifications,
StudentHome, CoordinatorWorkspace, OfficerWorkspace, PageSkeletons (including the document-status
orbit) and SessionRestore: 24 device tests passed. 199 JVM tests pass.

## No loading cover on Back or quick navigation (2026-11-18)

User report: pressing Back to a screen that was already open replayed the loading animation,
so caching seemed useless. Cause: `AccountAccessGuard` covered every staff screen and form
when it went to the background, then waited for a fresh server access answer before showing
it again. The cached data was already in memory, but hidden behind the cover.

Now the guard remembers the last server-confirmed access answer for 5 minutes (memory only,
per account, cleared at sign-out). Within that window, opening another screen or returning
with Back shows content at once, and the server is asked again silently in the background.
A revoked role still covers the screen and redirects, and a dropped connection doesn't hide
content that was just confirmed. Every privileged action is still authorized by the server.
The loading cover remains for the first check, after a long absence, and on cold start.
Workspace lists keep their data while in the background, so they also return without
skeletons and refresh in place.

Staff data stays fresh-only (decided 2026-11-18): staff workspaces don't show saved copies, so
decisions are always made on live data. The startup wait is shorter instead: the Coordinator,
President and Officer dashboards start fetching their workspace data in `onStart`, alongside
the access check, rather than after it. The server authorizes every read, nothing shows until
access is confirmed, and a refusal clears the data. On the realme (heavily loaded, 16-day uptime)
the President cold start went straight from the loader card to the fully loaded Home, with no
second skeleton stage. Device tests: SessionRestore (7), Coordinator/Officer/OrganizationAccess,
AutomaticWorkspaceNavigation, CachedNavigation and OrganizationWorkspace all pass (16 tests,
3 skipped by account-role assumptions).
