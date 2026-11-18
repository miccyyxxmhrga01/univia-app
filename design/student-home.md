# Student home revision

Mode: Operate. User priority: My organizations and applications. Scope: student Home, its masthead and navigation. The user explicitly deferred Org Manager and Coordinator interface work.

## What changed

- Replaced the large greeting card with a compact greeting and useful header actions.
- Replaced the icon-only organization strip with readable rows that open organization profiles.
- Surfaced the student's pending/rejected membership applications separately from approved memberships.
- Added distinct loading, empty and connection-error states with Explore and Try again actions.
- Relabeled student discovery as Explore, retained Alerts/Profile and implemented Back-to-Home behavior and saved tab selection.
- Added an expanded-width navigation rail and kept controls clear of navigation at larger text sizes.
- Combined home sections and the unchanged FeedAdapter into one scrolling RecyclerView, with proper adapter/listener cleanup.

## Data and scope

The memberships read is scoped to the signed-in student's UID and uses the same all-status query as BrowseOrgsFragment. Server authorization, organization limits, application submission, approvals, role assignment, authentication and backend deployment were not changed. Coordinator/Org Manager activity source and layout hashes match their pre-task snapshots. Existing changes in the shared project were retained.

## Evidence

The build, unit and lint logs are under `build/student-home/`. All 83 project JVM tests passed, including three new home-section checks. Lint reported zero errors and 1,476 project warnings. Debug and Android test APKs assembled.

StudentHomeUiTest passed on the connected realme API 30 device. Native fixtures cover populated memberships/applications, long names, tap callbacks, empty/loading/error recovery, retained cached rows, and a real FeedAdapter row after the home header. The post-like callback resolves to the correct post without writing a like. Configured native renders cover 360×640dp at normal/130% text, 800×1280dp and 800×360dp at 130% text. They do not change the phone's system font setting.

Final student captures are in `build/student-home/final-captures/`. Sample organization/post data is confined to the Android test fixtures; it is not in release UI. These checks do not claim production-account approval, upload or membership end-to-end coverage.

The feed-row regression passed. The older twelve-screen navigation matrix initially blocked the device UI thread long enough to trigger a focus-event ANR. Its test runner now yields between individual renders; the isolated retry passed in 14.979 seconds, retaining every assertion. The passing retry is recorded in `build/student-home/navigation-regression.log`; the initial interruption remains in `final-ui-tests.log`.

Final lint rerun passed after the test-runner change (`build/student-home/final-lint.log`). The installed APK SHA-256 matches the local student-home build: `EA9C41037BA72A9B149E94727F85A7C27B5DD511535D66F64A771726F659CE3A`. The app was relaunched on the phone after testing. Final verification consists of the two student-home checks, the feed-row check and the separately passing navigation-matrix retry.

The signed-in student Home was also visually reviewed on the real phone (`build/student-home/phone-home.png`). This account displayed the genuine empty-membership/application state. A physical tap opened Explore, and Android Back returned to Home, confirmed through the native view hierarchy. No membership or application was submitted.
