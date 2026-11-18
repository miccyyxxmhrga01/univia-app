# Univia App campus glass interface

The organization management reference is `branding/organization-workspace-reference.png`.
Its scoped native workspace uses Home, Applications, Documents, Officers and
Messages, with profile/workspace switching in the header. It shares the existing
lavender/Poppins surfaces and displays actual review, officer, renewal and signature
states. See [organization workspace](design/organization-workspace.md).

The current Coordinator direction is the approved montage at
`branding/coordinator-workspace-reference.png`: compact Poppins, lavender glass,
white panels, violet/blue actions, real organization/review data and five labeled
tabs (Home, Orgs, Requests, Reports, Profile). It extends the existing native
system within the Coordinator workspace. See [Coordinator workspace](design/coordinator-workspace.md)
for all ten screens, staff-tool integration and current validation limits.

Cached student navigation preserves tab content and scroll position, restores account-scoped display snapshots before background refresh, and delays first-fetch progress by 200ms. Returning verified student screens do not replay a blocking access cover; privileged controls retain fresh access checks. See [loading and cached navigation](design/loading-cache.md).

The student shell uses a shared floating dock with five labeled destinations: Home, Orgs, Applications, Messages and Profile. Student full-page tools reuse this order. Home's organization actions open Orgs; Campus Updates and Announcements open Campus Feed. Ask Univia is available through Help. The current contract is [student showcase](design/student-showcase.md); [floating student navigation](design/student-floating-navigation.md) records the preceding dock revision.

Press feedback uses explicit surface masks to keep held highlights inside rounded controls. Student application tools retain the established native surface and press behavior. See [press feedback and tool cards](design/press-feedback.md) for the original component revision.

Native Android Views. Preserve the original campus-photo authentication layout and materials, including the earlier reference preserved in `branding/login-design-reference.png`. Violet/orange accents, lavender glass, Poppins, recessed fields and blue gradient primary buttons remain. The current registration reference supplies login action order only: Sign In, OR, Continue with Google, Create a student account. It does not supply replacement styling. Combine frosted glass, soft neumorphic depth and restrained composition. Preserve the existing BISU and Univia App artwork and native workflows.

## Current student direction

The user-approved eight-screen reference is `branding/student-showcase-reference.png`: Home, Explore Organizations, Organization Details, Applications, Campus Feed, Messages, Notifications and Profile. This student extension uses lavender glass, white translucent panels, fine rims, violet/blue actions and compact Poppins. Shared student resources in `student_premium.xml`, `student_home_reference.xml` and `student_showcase.xml`, plus the existing native surface classes, remain authoritative. Authentication and staff design/history are preserved. See [student showcase](design/student-showcase.md).

The floating dock now has five visible icon-and-label targets in this order: Home, Orgs, Applications, Messages and Profile. `StudentTabs` keeps shell and full-page destinations aligned. Campus Feed uses Home selection; Notifications clears dock selection. The dock uses the existing glass and cached selection treatment, retains scalable labels and hides for the keyboard. Content receives clearance above it. Ask Univia is reached through Help rather than a center dock orb.

The signup password helper is now a lavender Password Requirements card beneath Confirm Password. It retains Poppins, a shield icon and four read-only status circles: minimum eight characters, uppercase, lowercase and number. Circles fill blue with a white check as typing satisfies each rule and clear on deletion. Submit validation shares the same evaluator, retains stronger configured requirements, and stores no password. See [registration onboarding](design/registration-onboarding.md).

Profile now uses a compact identity panel, photo action, joined-organization strip and Student Information / My Applications / Settings / Help & Support / About rows. The current student's saved profile supplies its contents. Settings retains account, device-preference and session routes; Account Security provides Student ID, QR and Saved. Student ID remains a native popup, and Log out retains its Settings confirmation. Earlier [student Profile](design/student-profile.md) notes retain the prior composition and account-route history.

Home retains the campus greeting photo, joined-organization strip, community photo and three Forms / Membership / Announcements tools, followed by real campus updates. Orgs presents a searchable published directory with category/status filtering and compact organization cards. Organization Details shows published identity/contact information, an available upcoming activity and membership-dependent actions. Applications adds a dedicated tab for the current student's existing membership and organization requests, with explicit All/Pending/Approved/Denied status filters. Reference names, counts and records are never seeded.

Campus Feed remains available through Campus Updates and Announcements, with All / BISU Updates / Organization Posts source choices, type filtering, search, saved items and existing interactions. Messages presents joined-organization conversations from approved memberships and saved messages; existing chat screens remain in use. The notification bell opens the current account's Notifications, with its category filter in the page menu. No example feed, chat or notification records or presence claims are introduced.

The showcase implementation retains existing Auth, document APIs, account scoping, membership checks and server authorization. Loading, empty and error states remain distinct. The current source and offscreen layout captures are available under `build/student-showcase`; final build/test/review validation is ongoing, so earlier student-surface pass records are not approval of this revision.

Older [student visual direction](design/student-premium.md), [minimal navigation](design/student-navigation.md), [homepage reference](design/student-home-reference.md), [student chats](design/student-chats.md), [student Explore](design/student-explore.md) and [student Notifications](design/student-notifications.md) documents record earlier scoped revisions. Where their old tab order, icon-only navigation, photo headers or assistant placement differ, the current showcase contract takes precedence. This documentation does not regenerate the native token system or alter authentication/staff history.

## Palette

Tokens live in `app/src/main/res/values/colors.xml`.

| Role | Value | Use |
| --- | --- | --- |
| Deep violet | `#3B176A` | Identity and headings |
| Violet | `#7C3AED` | Brand accents and selection |
| Action blue | `#1558BB` | Primary buttons and registration progress |
| Orange | `#F97316` | Accent rules, waves and illustration highlights |
| Canvas | `#F1ECF8` | App background |
| Glass base | `#FAF7FF` | Shared translucent surfaces |
| Recess | `#E7DEF4` | Inputs and selection |
| Ink | `#36204F` | Main text |
| Secondary ink | `#665672` | Supporting copy |
| Login secondary ink | `#301B43` | Supporting copy over photo-backed glass |
| Hint | `#5B476E` | Placeholders |
| Outline | `#D8C8EA` | Dividers |
| On primary | `#FFFFFF` | Labels on filled actions |
| Success | `#276653` | Approved/successful states |
| Error | `#AC3C4E` | Errors and destructive actions |

The application uses a deliberate light scheme even when Android night mode is enabled. Organization-specific artwork and stored organization identity colors remain content.

## Physical surfaces

`CampusSurfaces` paints pale lavender translucent gradients, soft violet shadows and white edge highlights. Primary actions use a blue gradient (`#103E8C` → `#1558BB` → `#0875C1`) with white labels, plus darker pressed and muted disabled states. Orange remains an accent. `NeumorphicDrawable` caches native renders per size and interaction state; input and primary shapes are pills. Pressed, focused, selected and disabled states remain visible. No bitmap blur runs per animation frame. Legacy blue/gold resource names alias the violet/orange brand tokens for compatibility; action blue is separate.

`NeoCardView` extends MaterialCardView so existing view contracts remain compatible. Layouts, cards, forms, sheets, dialogs, list items, navigation and common action backgrounds share the new palette and drawables. Material behavior, system Back, native input, error semantics, and existing backend workflows are retained. Touch targets were enlarged while keeping small icon artwork inside padded hit areas.

## Type and composition

Locally bundled Poppins regular, semibold and bold supply the reference's rounded lettering. Use scalable sp units. Pale lavender canvases and deep violet text carry the shared app design. Dashboard content is flexible with compact top bars and consistent bottom navigation. Keep controls and factual content clear rather than adding decoration to operational screens.

## Launch and onboarding

`WelcomeActivity` shows the original Univia App artwork on a dimensional circular medallion, with the BISU seal and campus attribution below. `Logo3DView` composes a lavender face, violet beveled edge, independent artwork and light reflection over a stationary soft shadow. Native perspective rotation, small parallax offsets and scale produce a 520ms turn followed by a 200ms settle; text and BISU attribution enter in sequence. A 300ms hold makes the introduction 1.02 seconds at normal system speed. Only transforms and opacity animate; the artwork has a temporary hardware layer and no bitmap blur or layout runs per frame. Playback waits for the first committed GPU frame on Android 10 and newer, with a two-frame scheduling fallback on older or software-rendered devices, so initial texture uploads do not consume the turn. Android crossfades to the destination once its window is ready. Navigation follows animation completion. Disabled system animation skips motion and delay. Backgrounding cancels the animation without navigation; resuming continues directly, and recreation does not replay it. Returning users continue to skip the introduction and onboarding.

Shared sign-in uses the same dimensional Univia medallion beside the unchanged BISU seal, within the existing 90dp logo space. A smaller 400ms turn and 200ms settle run once per sign-in Activity, without delaying or disabling the form. Backgrounding cancels playback and restores the resting pose; returning or recreating the Activity does not replay it. Android's disabled-animation setting keeps the raised logo static. The original artwork and accessible logo description remain intact.

Logo motion verification (2026-11-03): debug and instrumentation APK builds pass, lint reports zero errors, and all five `BrandUiSmokeTest` checks pass on the realme RMX2180 (API 30). Native welcome and sign-in screenshots were reviewed, and the final APK is installed. A warm sign-in transition sample has a 12ms median frame time; initial window rendering still contains slower frames, so this is not a guarantee of uninterrupted 60fps. The first-frame commit gate keeps initial texture submission outside the animation clock. The phone denies adb changes to system animation settings and has no screenrecord binary; disabled-motion behavior was reviewed in source rather than toggled on hardware. Screenshots, frame timing samples, test results and build logs are retained under `build/logo-3d/` and `build/logo-3d-final-build.log`.

First use continues to `OnboardingActivity`: organization discovery, membership applications, and community announcements/events/chat. The same campus photograph, centered BISU/Univia App logo discs, orange/violet swoosh and translucent material carry through from login. One rounded glass panel contains the swipeable content and a fixed footer with progress and a blue-gradient Next/Get started pill. The page illustrations use the shared raised surfaces, violet icons and small orange accents; headings and copy are centered Poppins. Skip stays in the header. Native ViewPager2 supports swipe, Next, Skip and Get started. There is no visible Back button; Android system Back returns to the preceding page. Content scrolls independently of the footer on compact screens and with larger fonts. Height-specific resources resize the brand header and artwork. Page state survives recreation. Completion persists locally; later launches go to sign-in. Debug builds expose only the onboarding Activity for preview without clearing completion preferences; release routing is unchanged.

The confirmed app/project name is Univia App and the sign-in masthead reads Univia. One shared email-or-username/password form routes authenticated accounts according to their server permissions. The launch role chooser and Organization team access link are absent. Assigned organization management remains available after sign-in. The existing application ID, Firebase configuration, deployed API name and local onboarding preference key remain compatible with installed accounts.

The shared sign-in uses a full-bleed campus photo, centered BISU and Univia logo discs, white Univia wordmark, orange/violet swoosh and university attribution. The logo row now starts 20dp below the safe top edge, 8dp lower than before; the university line retains its 6dp top gap. The wordmark is 24sp Poppins semibold. A rounded frosted card contains the heading, subtitle, accent rule, credentials, password visibility and validation. Its actions follow Sign In, OR, Continue with Google, then plain “Don't have an account? Create account.” Only “Create account” is linked. Signup uses plain “Already have an account? Sign in.” with only “Sign in” linked. Both use native accessible clickable spans. The Google action includes the official multicolor G at 20dp. Normal spacing uses 4dp label-to-field gaps, 8dp action gaps, 52dp fields/Google action and a 48dp minimum registration-link target. The page has no scrolling container. `LoginPageLayout` measures the available height, compacts decorative branding and excess padding before reducing content space, and keeps text at the system font size. Large Sign in text receives additional button height. The keyboard temporarily hides decorative branding and alternate actions, leaving the credentials, recovery and submit controls above the IME; dismissal restores the full page. Original materials, colors, type and authentication remain. Native system Back remains available.

`CampusBackdropDrawable` reads the original campus image from `drawable/login_bg.jpg` without density rescaling. The photo fills the full scene, with a wider upper crop blended over it to keep the photographed BISU seal visible above the form. The caption is cropped. At the user's request, the white background fade is confined to the bottom 20% of the screen, beginning at 80% of its height. There is no full-screen color wash above that boundary. The fade reaches white at the top of an opaque system navigation bar, which continues white to the screen bottom; it must not finish hidden underneath that bar. Background and frosted caches share the same inset-adjusted endpoint. `CampusGlassCard` samples a more strongly blurred version of the backdrop at its current window position and clips its children to the rounded silhouette. `CampusLoginCard` is a compatibility subclass for existing login layouts. The lavender-white glaze uses 32–44% opacity with a subtle 13% reflection, a white perimeter and violet/orange waves. Dark supporting ink maintains readability. The sampled backdrop follows scrolling and keyboard changes; text and controls stay sharp. Both scene and frost are cached, with the frost scene at half resolution to reduce memory use. No blur runs per frame.

The user's follow-up crop is preserved in `branding/login-glass-detail-reference.png`. The background uses the original photo bytes (SHA-256 verified), renamed with an underscore for Android. Card scroll invalidation updates its sampled scene even when Android reuses hardware display lists. Follow-up validation: debug APK and lint passed with zero lint errors; credential validation and password visibility passed for all three logins on API 37. On a compact 360dp display with 130% text, the login and actual scroll/tap team-access checks both passed. A hardware-rendered scrolled frame was also visually checked. Captures and reports are under `build/glass-card/`; the final APK is `app/build/outputs/apk/debug/app-debug.apk`. The physical phone disconnected before the final follow-up reinstall.

Glass visibility correction: the full-height photographic layer and reduced tint now expose the backdrop throughout the panel. Supporting copy and the team link were darkened after sampling contrast in the rendered result. The debug/test APK builds and lint passed with zero errors; credential/password checks passed on all three login screens, including the compact 130% text configuration. The team-access tap check missed a tap during the dialog animation, then passed with test-window animations disabled. Current captures and reports are under `build/clear-glass/`. The corrected APK was installed and launched on the realme; its on-device SHA-256 matched the local build.

## Registration flow

The current native Profile step places the optional circular photo selector above student details, with confirmation, change/remove actions and a default-avatar recovery after upload failure. College and Program choices use full names and the linked three-college catalog described in [profile setup](design/profile-setup.md). These details supersede earlier photo-placement and manual-college descriptions below.

Student registration follows Account → Verify → Profile → Personalize → Success → Student Dashboard. Four non-clickable progress steps distinguish completed checks, the current blue gradient circle and upcoming steps, with an explicit caption and percentage. Account creates credentials; Verify confirms the six-digit Supabase email code; Profile collects required campus information; Personalize offers an optional photo, interests and notification preferences. Complete Registration and Skip Optional Personalization both require server confirmation before Success. Continue to Dashboard keeps the authenticated session. Returning sessions resume from verified Auth and server-owned completion rather than a locally selected step. Local profile flags cannot skip required work.

The student flow preserves the campus photograph, full-height `CampusGlassCard`, lavender frost, recessed labeled inputs, compact back/title row, Poppins and blue gradient footer actions. Verify uses this same scene and card. Account contains university email, password and confirmation, with native hints “Enter your BISU email”, “Create a password” and “Re-enter your password”; Username is omitted. Its Google action matches sign-in: the existing official 20dp PNG, a 10dp gap, 14sp Poppins label and 52dp minimum target, shown only at Account with the existing callback/busy behavior. The hints are placeholders, never prefilled credentials. Profile requires first/last name, Student ID, college/department, program/course and year; middle name is optional. Native forms scroll above the keyboard and with larger text. Keyboard editing compacts the decorative heading and progress row while retaining the step caption and actions. The new reference changes contents and order only.

Passwords and OTPs are excluded from instance state, preferences, logs and profile records. The encrypted pending Auth request and resend deadline survive process loss; permitted profile draft fields are scoped to the authenticated UID and excluded from Android backup. Authentication and server access reload before routing. Busy requests disable repeated submission; connection failures retain a recovery path. Photo upload re-encodes a JPEG and uses an owner-scoped Supabase Storage path. Interests do not create organization memberships, and essential security notifications remain enabled.

Account-creation redesign (2026-11-17): student registration is now Create account → Verify email → About you → Your studies → Profile photo → Interests → Review → Welcome, one topic per screen inside the same campus glass card. A back button sits beside a seven-segment progress bar ("Step 3 of 7 · About you"), with a phase eyebrow (Create your account / Set up your profile / Make it yours) above each title. About you collects first, middle (optional) and last name, gender chips and an optional mobile number (`contactNumber`). Your studies shows the Student ID read-only when the university email template fixes it, college and program as radio cards (programs follow the college) and year-level chips; Save and continue writes the required profile, so Student ID conflicts surface there. Profile photo shows a large circular preview with the student's name and initials fallback, Choose from gallery or Take a photo (FileProvider camera capture, no permission), a confirmation preview and Remove; the photo uploads (centre-square JPEG) when the student continues, with Retry or Continue without photo on failure, and replaced uploads are deleted best effort. Interests uses multi-select chips with a live count plus the four notification switches. Review lists every section with Edit links that return to Review (Back discards unsaved edits); Finish setup uploads any pending photo and calls complete_registration. Welcome shows the animated check, "Welcome, <first name>!" and a profile card. Back from About you offers to finish later (sign out); the step, interests, notification choices and uploaded photo survive process death. See `RegistrationStep`, `RegistrationViews` and `RegistrationFlowTest`.

Organization registration retains Organization, Account, Documents and Review, its paired centered logos and inset card, and completed-step editing. Review summarizes details and document labels without exposing passwords. Android Back and the visible arrow return through its steps. Organization files use the native OpenDocument picker with persisted read access when supported; selected URIs, labels and the current picker slot survive recreation. The existing Cloudinary upload begins only on final submission, with navigation disabled while busy.

This ordinary extension reuses the existing native token system; no new visual system or sidecar is introduced. Current implementation, evidence and pending hosted work are recorded in [registration onboarding](design/registration-onboarding.md) and [the implementation report](design/registration-implementation.md). Dated validation records elsewhere in this file describe their original revisions.

Registration onboarding validation (2026-11-06): final app/test APK builds, 98 unit tests, 12 Edge tests and the latest isolated SQL migration/state/security chain pass. Lint reports 0 errors and 1,661 project warnings. All seven native checks pass in each of two unlocked-phone runs at the actual normal 360×800dp/font scale 1.0 configuration. The phone rejected size/font-scale/screen-timeout changes, so compact-height and 130% text checks remain unverified and no settings changed. Final captures under `build/registration-onboarding/final-phone` and `final-phone-verification` show the original campus glass, six-digit cells and keyboard behavior. Independent review returned a 4/4 ship disposition for OTP rendering, material preservation, error contrast and button semantics at this normal configuration only; hosted-flow approval is outside that scope. Hosted integration and a successful advisor scan remain outstanding. See the implementation report for exact logs and limitations.

## Insets and accessibility

Shared inset handling keeps content clear of system bars and the keyboard. Login preserves its full viewport and card/field dimensions while typing, using native focus panning only when a field would be covered; keyboard Done dismisses the IME before showing validation. Login has transparent status bars and white icons over the photo; other screens use dark icons on the light surface. Both login and signup open Google's native account chooser through Credential Manager and verify its ID token and nonce with Supabase. Floating dialogs retain native window behavior. Labels accompany credentials, password controls remain accessible, errors use a live region, onboarding progress announces the current page and illustration views are decorative. System animation settings are honored.

## Asset provenance

The user-supplied BISU seal is preserved in `branding/bisu-logo.ico`, with its Android PNG at `drawable/bisu_logo.png`. `drawable/univia_logo.png` is the existing app artwork, also used for launcher derivatives. The supplied reference is `branding/login-design-reference.png`. The original campus photo is preserved in `branding/login-bg.jpg`, with a byte-identical Android copy at `drawable/login_bg.jpg`. Poppins comes from the official Google Fonts repository, with its OFL license and attribution in `branding/fonts/`. Waves, rules and outlined field icons are native vectors/Canvas geometry. No generated logo or university seal is introduced.

## Shared interface refinement (November 2026)

The established Poppins, violet/orange identity, lavender surfaces, blue action gradients, campus photograph and sampled authentication glass remain authoritative. Resting surfaces use a restrained upper-left light source: a 15% violet shadow, 4dp blur, 1.5dp horizontal and 3dp downward offset. Primary actions retain slightly stronger depth. Pressed and disabled controls release the raised shadow. Focus has a visible violet perimeter and is distinct from recessed selection. Surface, edge, pressed, disabled and focus colors resolve from shared resource tokens once per drawable; bitmap caching remains intact.

`NeoCardView` honors the radius declared by each existing layout and keeps runtime radius changes synchronized with its background. Reusable operational-screen typography and 4dp spacing tokens live in `ui_styles.xml` and `ui_dimens.xml`; authentication retains its reference-specific dimensions. Dashboard section titles, greetings and feed body copy use shared Poppins roles. Feed cards align with their host section gutters, protect content inside the 7dp painted-surface inset and distribute the three action targets evenly.

The three dashboard shells measure their masthead and bottom navigation from content with an 80dp minimum, then constrain content between them. Navigation labels can wrap with larger text without relying on a fixed 98dp content spacer. In windows shorter than 480dp, the noninteractive student greeting yields its space to task content; normal-height windows retain it. Each destination exposes one complete accessible label, selected tab/position semantics and native interaction feedback. Organization filters scroll horizontally on compact screens, keep 48dp targets and dark readable labels on pale selected surfaces. The Smart Match card stacks supporting copy and its action below the title so larger text retains a useful measure. Profile actions also have 48dp minimum targets. Sign-in exposes its button role, visible busy label, password visibility state and keyboard Done action while keeping the existing authentication path.

Current refinement verification: final debug and test APK builds passed; all 8 unit tests and all 13 native UI tests passed on API 37. Lint has zero errors and 1,450 project warnings. Exact scope, evidence and outstanding limits are recorded in `design/ui-refinement.md`; older verification paragraphs below describe earlier revisions.

## Student home and navigation (November 2026)

Student Home places My organizations and Applications before Campus updates. The compact Univia masthead has a chat action and a labeled profile-avatar target. A plain greeting replaces the large role/greeting card. Phone navigation is Home, Explore, Alerts and Profile; windows at least 600dp wide use a scrolling navigation rail. Operational content stays within an 840dp measure. Larger text wraps organization names instead of truncating them to tiny avatar captions.

Joined organizations and pending/rejected applications are full-width, tappable rows. Status is written explicitly as Member, Under review, Not approved or Check status, and color is supplementary. Rows open the existing organization profile. Explore remains available even at the membership limit; the existing application checks enforce the limit. Empty membership lists teach the next action through Explore organizations. Errors offer Try again and retain previously loaded rows; a loading response cannot become a false empty state.

`StudentDashboardFragment` keeps the existing student-scoped membership query used by discovery and includes all statuses so applications can appear on Home. No permission or schema changes are introduced. A single RecyclerView combines `StudentHomeContent`, the existing FeedAdapter and an optional feed-state footer. This removes the nested scrolling feed while retaining like/comment/share behavior. View adapters and data listeners are released when leaving Home. Tab selection survives recreation; Back returns through organization details and student tabs, while Home delegates normal exit behavior to Android.

The established Poppins, lavender surfaces, soft depth, violet identity and blue primary action remain. Authentication, organization management and coordinator interfaces were preserved. Scope, renders and verification are recorded in `design/student-home.md`.

## Verification and limits

Univia identity revision: the app label, project metadata, welcome text, dashboard branding, logo resource names, shared UI helpers and theme names now use Univia App. Sign-in shows Univia, with the logo row 12dp lower and an additional 6dp gap above the university subtitle. The removed team-access label is absent from app resources; shared sign-in and authenticated organization management remain intact. Debug and test APK builds, four unit checks, all seven interface checks and two compact/130%-text sign-in checks passed. Lint reported zero errors and 1,415 project warnings. The build was installed on the realme, its SHA-256 matched the local APK, and the login header was visually reviewed. Captures and reports are under `build/univia-rename/`. The project folder rename is awaiting release of Windows file locks from the open IDE/terminals.

Registration flow revision: debug APK and test APK builds passed; final lint reported zero errors (1,413 warnings across the project). Student and organization flow tests passed at 360×800dp with normal text and 360×640dp with 130% text. Checks cover per-step validation, password visibility, completed-step editing, native Back, review privacy, rotation and all five selected organization documents. The file picker was intercepted with harmless local fixtures; no accounts, uploads or applications were submitted. Existing login credential/password and introduction/completion regression checks passed. The actual Android keyboard was visually checked: branding recedes, scrollable fields remain usable and Continue stays above the keyboard. White labels have at least 4.86:1 contrast against every blue gradient stop. Final captures, build and test logs are under `build/registration-flow/`; the APK remains `app/build/outputs/apk/debug/app-debug.apk`. No physical phone was connected during this revision.

Violet/orange color trial: 43 theme source files were updated across shared resources, native gradients, vector accents, programmatic UI colors and default model colors. No old blue/gold UI hex literals remained in the source audit. Debug APK/test APK builds and lint passed with zero errors. All six UI checks passed individually; the initial team-access run did not find the dialog root and passed on its isolated retry. Login, onboarding and dashboard renders were visually reviewed. White action labels have at least 5.18:1 contrast against every gradient stop. The new APK was installed on the realme and its SHA-256 matched the local build. Current captures and reports are under `build/violet-orange/`; originals are retained under `build/violet-orange/before/` for this trial. Earlier screenshots document the previous blue/gold palette.

Login photo framing refinement: the login background uses a 0.76 framing scale around the campus seal, with a minimum coverage clamp to avoid empty edges. Onboarding retains its 1.0 framing. The clear and frosted layers share the same transform, while the white fade still begins at 80% of the screen height. The final debug build passed and was installed and visually reviewed on the realme. Captures and build reports for the successive framing adjustments are under `build/login-zoom/`, with the final phone capture at `build/login-zoom/final.png`.

Bottom-fade clarification: removed the remaining full-screen photographic tint. On the realme's 720×1600 screen, the white fade starts at y=1280, reaches white just above its navigation bar at y=1512 and continues white to y=1600. The upper 80% has no background color wash. Both the photo and frosted sampling cache respond to navigation-inset changes. Debug build and lint passed with zero errors. The installed APK hash matched the local build, and the unlocked phone's login screen was visually checked; before/after captures and the build report are under `build/login-bottom-fade/`.

Onboarding and white-fade revision: debug APK/test APK builds and lint passed with zero errors (existing project warnings remain). All six device checks passed on the taller API 37 configuration. The final compact 360dp configuration at 130% text passed onboarding completion/returning launch, Skip and the credential/password checks for all three logins. All three onboarding pages were visually reviewed; page copy scrolls independently when the font size needs more space, with the action footer always accessible. The background fade was checked from its 80% start through a pure white bottom edge. The debug preview export and private release Activity were verified in the merged manifests. Reports and captures are under `build/glass-onboarding/`. The final APK was installed on the realme using its connected wireless adb session, verified by matching its SHA-256, and onboarding was launched directly without resetting first-run preferences.

`BrandUiSmokeTest` covers introduction routing, onboarding completion and returning launch, Skip, team sign-in access, credential validation/password controls, and dashboard rendering/navigation. Native captures and reports for this reference revision are under `build/glass-reference/`. Signed-in Firestore approvals, memberships, uploads and production data require account-based end-to-end testing.

Finish review: build, template unit test, and lint passed with zero lint errors (warnings remain). All six device tests passed on API 37, including a 360dp phone configuration with 130% text, system night mode, and disabled animations. Welcome and onboarding were also installed, launched, and visually checked on the connected realme RMX2180 running API 30. Native screenshots are retained under `build/neumorphic/`. The subsequent login-card revision passed the build, lint, and all six device tests, and was visually checked on the realme; its captures are under `build/login-card/`. The logo-motion revision passed build/lint and the onboarding/returning-launch smoke test on the realme, with a reduced-motion path also checked during development. Its reports are under `build/logo-motion/`.

Reference revision finish review: the campus backdrop, paired logos, white campus lettering, outlined frosted card, pill fields, blue action and blue/gold waves follow the supplied composition. Height-specific resources preserve it on compact and taller phones. Registration and team access stay inside the card; the extra onboarding replay link was removed to match the reference. Shared typography, palette and glass surfaces carry through the app.

`completed-build.log` records successful debug/test APK builds, unit tests and lint with zero errors (1,441 warnings remain across the project). All six emulator checks passed on API 37, including a compact 360dp display with 130% text and the final taller 360dp configuration. The team-access test now scrolls and taps the actual control through Espresso so window focus is synchronized when returning from another login. Final captures are under `build/glass-reference/final-screenshots/`. The final APK was installed and launched on the realme API 30 device; its physical tap check was limited by a System UI window retaining focus during USB connection, while the equivalent emulator tap paths passed. The temporary physical test package was removed.


## Coordinator-assigned organization access

The shared sign-in keeps the current brand and native form styling. Every new
account is a Student; sign-in has no role selector or team access sheet. The server
routes provisioned coordinators to their dashboard. Students enter organization
management through a permission-controlled action on Profile, with Student view
available from the manager header.

Organizations > Manage organization access lets a coordinator choose an
organization, search by school ID or email, inspect the matching account, and
confirm assignment, replacement or removal. The screen includes loading, empty,
lookup ambiguity, connection failure, retry and stale-assignment states. It uses
native Material controls with 48dp minimum targets and a scrolling form. Manager
assignments are scoped to one organization; a person may manage several through
the same account. Privileged controls wait for server confirmation and close when
access is revoked. No local role preference can grant permission.

Since 2026-11-13 students request new organizations (Requests → New organization) and the
Coordinator approves or rejects them; the Coordinator has no create action. Approval makes
the applicant President automatically. The Coordinator workspace now follows the approved
redesign mockup (`design/mockups/coordinator-redesign/`); see
[Coordinator workspace](design/coordinator-workspace.md#redesign-2026-11-13).
Presidents keep management access to assigned organizations.


## Email verification

Password recovery is available from shared sign-in. Student registration has no
password recovery controls; existing-account errors direct users to sign-in for recovery.
Recovery opens a native scrolling form using
the shared Poppins type, lavender surface and Material controls.
The email is prefilled when known. Opening recovery never sends a request;
the user explicitly chooses Send reset link. The form shows busy, invalid-email,
network, rate-limit and generic completion states, with a 60-second resend limit.
Back returns to the preceding form and retains its draft. Supabase sends a PKCE
reset link that opens this app on the same phone. A separate temporary recovery
session opens the native password form; saving explicitly returns to sign-in.
Unknown email addresses receive the same completion wording as existing ones.

The campus registration configuration currently enforces the BISU domain and
Student ID/email match. Verify is step 2 of 4, between Account and Profile. One
native numeric EditText draws six cells while retaining Android typing, selection,
paste, deletion, keyboard Done and accessible field semantics. OTP text does not
enter instance state or autofill storage. Supabase `/verify` uses `type=email`,
then `/user` must confirm the matching verified identity; resend uses
`type=signup` without creating another account. A verified session proceeds to
the required profile or its server-authorized destination.

The verification screen retains the original campus scene, full-height
`CampusGlassCard`, Poppins, lavender material and blue gradient action. It shows
a masked email address, inbox instruction, six-cell entry, status, Verify Email,
email-app entry, resend countdown and Change Email / Back. That explicit exit
abandons the pending verification and returns to sign-in. The form scrolls with
larger text and compacts its heading/progress row for the keyboard. Returning from
email refreshes verification; persisted resend deadlines survive process restarts
and avoid duplicate initial signup sends. Invalid, expired and rate-limited codes
have distinct recovery instructions. No new raster identity assets were introduced.


Historical validation records for the earlier student signup revisions follow.

Student signup space refinement: the student form now fills the available screen, and Account and Password each have two text fields. Interests are configured later through Profile > Edit Profile. Native signup flow checks (validation, review privacy, completed-step editing and recreation) passed on the connected realme RMX2180 at 360dp with normal text. Actual keyboard captures show both Account and Password fields plus Continue above the keyboard without manual scrolling. All 37 unit tests passed, and the isolated lint rerun completed with zero errors after an initial internal lint-tool crash. The phone blocks adb font-scale changes, so 130% text was not verified in this revision; no emulator executable was available at the configured SDK path. Captures and logs are under `build/signup-fullscreen/` and `build/signup-fullscreen-*.log`.

Final shared-workspace validation: the app and test APKs assemble successfully. The final unit run includes concurrently added password-recovery/authentication tests: 47 of 52 pass; five RegistrationAuthenticationTest cases fail because TaskExecutors initializes the unmocked Android main looper. These separate authentication changes and tests were preserved. Signup keyboard evidence and the successful lint result remain as recorded above.

The isolated student signup check passed again against the latest installed APK (validation, password step, review, recreation and Back). The first combined rerun was interrupted while concurrent device tests were also active; no new app exception appeared in the device crash log.

Supabase Auth migration validation (2026-11-03): the current source builds the app
and instrumentation APKs, all 71 JVM tests pass, all 17 API/import tests pass, Deno
type checks pass, and Android lint completes with no errors. The older test counts
above describe previous revisions. This authentication migration is prepared
locally; the live API and existing account links still need deployment through a
working authenticated project connection. The new APK has not been installed on
the Realme, which is currently disconnected. Email delivery and the complete
signup/recovery flow still require the live sender and a controlled BISU inbox.

Home now includes a compact Campus Feed preview directly after Campus Updates, with up to three real posts, post actions, Read more, See All and an Explore Campus Feed action. See [Home Campus Feed](design/home-campus-feed.md).

## Officer workspace extension

The approved `branding/officer-workspace-reference.png` extends the existing native
lavender glass, Poppins, campus photography, white-rimmed panels and violet/blue
actions. Its five labeled destinations are Home, Tasks, Documents, Messages and
Profile. Phones use the glass dock; widths of at least 600dp reserve a scrollable
glass rail beside bounded content. Large-text badges retain whole words; custom
actions retain 48dp targets, native semantics, ripple and visible focus. Document
preview and the drawn-signature editor remain separate. This ordinary
extension preserves the existing visual system and token resources. See
[Officer workspace](design/officer-workspace.md) for its scoped contract and evidence.
