# Student visual direction

The current brief is modern glassmorphism and minimalism, scoped to the student interface. Home keeps organizations and membership applications first. Explore, Alerts and Profile use the same material and typography. Authentication retains the supplied campus-photo composition.

Latest refinement: [minimal navigation](student-navigation.md) supersedes the labeled navigation and decorative supporting copy described below. The student dock/rail is now icon-only, with native hover/press feedback, no header profile shortcut, and a new chat glyph.

## Design guidance

Used [ui-ux-pro-max](C:/Users/caybi/.agents/skills/ui-ux-pro-max/SKILL.md). Its two full-system searches returned landing-page patterns that did not fit this native application; those generated systems were not applied or persisted. This is a manual synthesis of its verified Glassmorphism style and Android touch/safe-area guidance with the user's brief. Impeccable was not used for this revision.

- Pearl blue canvas with diffuse violet/cyan highlights makes transparency visible without putting busy imagery behind text.
- White glass panels use a 60–40% translucent tint, a fine reflective rim and a restrained shadow. Controls use a slightly stronger tint. The background is already diffuse; this does not perform live backdrop blur.
- Poppins remains the app typeface. Navy headings, darker slate supporting text and blue actions establish hierarchy without extra decoration.
- Blue gradient primary actions remain opaque enough for readable white labels. Membership statuses include words as well as semantic color.
- Home, Explore, Alerts and Profile retain four labeled destinations. Compact phones use a floating glass bottom bar; expanded widths use a navigation rail.
- Student controls retain 48dp minimum touch targets, natural text wrapping, scroll access and system-bar clearance. No decorative background animation is added. Student tab fades respect the Android animator-duration setting.
- Explore and Alerts distinguish loading, empty and connection-error states, with an inline retry action after a failed load.

## Implementation boundaries

`StudentPremiumUi` installs the student backdrop and material on the authenticated student root. Dynamically added organization/feed/notification rows receive the same student material. Shared manager/coordinator rendering is unchanged. The shared drawable only exposes its existing kind so the student renderer can retain primary-action semantics. Existing membership, organization, application and account actions retain their callbacks and permissions.

The implementation uses Kotlin/XML Views, cached native drawables, bundled fonts and existing vectors. It adds no UI framework or animation dependency. `StudentPremiumUiTest` exercises native configurations, glass transparency, interaction states and color contrast; `StudentHomeUiTest` retains the organization/application interaction checks.

## Validation — 2026-11-04

Debug and instrumentation APKs assemble. All 83 JVM tests pass. Android lint reports no errors and 1,457 existing/project warnings. The final five device tests pass on the realme RMX2180, Android 11/API 30. Logs are in `build/student-premium/finished-build.log` and `delivery-device-tests.log`.

Configured native renders cover 360×640dp at normal/130% text, 375×667dp at 200% text, 800×1280dp and 800×360dp at 130% text with a system-night configuration. Compact navigation labels fit their controls; Profile stacks its identity block at larger text sizes. Native fixtures also cover glass alpha, pressed/focused/disabled appearance, text contrast, long organization names, organization/application callbacks, feed positioning, loading, empty and cached-error states. Detached fixture captures dispatch pre-draw events so single-line text renders as it does in an attached window. Final captures are under `delivery-captures/` and `delivery-home/`.

The final APK is installed on the connected phone; its SHA-256 matches the built artifact: `205357215867af9979f031c4ace5dc65aa70ee3db2004c7856e06c47f5a5167a`. All four student tabs were opened and visually checked with the existing session. Explore and Profile both returned to Home with Android Back. The app was left on Home. Physical captures are `phone-home.png`, `phone-explore.png`, `phone-alerts.png` and `phone-profile.png` in the same review directory.

The tests do not submit credentials, applications, uploads or likes. Large-text/night renders use native resource configurations without changing the phone's global settings. The reduced-motion guard was reviewed in code; the phone's animation settings were not changed. Full account-data/approval workflows were not re-tested as part of this visual revision. Pre-revision hashes confirm the login and manager/coordinator dashboard layouts are unchanged.
