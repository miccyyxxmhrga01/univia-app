# Student registration and onboarding

Native Kotlin/XML extension to UNIVIA, using the existing Supabase GoTrue HTTP client, encrypted session store, document API and Material components. It replaces the earlier five-page student form without changing organization application registration. This is an ordinary extension of the incumbent design.

Account → Verify → Profile → Personalize → Success → Student Dashboard.

## Visual contract

Keep the original design. The campus photograph, full-height `CampusGlassCard`, frosted lavender material, recessed rounded fields, compact back row, Poppins and blue gradient footer actions remain authoritative. Verify uses the same campus scene and card. Sign-in retains its original styling; the reference image supplies only the order: Sign In, OR divider, Continue with Google, Create a student account.

Four non-clickable steps show completed checks, the current gradient circle, inactive upcoming steps and percentage completion. Progress follows verified Auth plus server completion. Forms scroll above the keyboard, with the original compact-header behavior and a visible step caption. Existing native colors, type and drawables remain the source of truth; this flow does not introduce a new token system.

The Account Google row matches sign-in using the existing official PNG at 20dp, a 10dp icon/label gap, 14sp Poppins and a 52dp minimum target. Its callback and busy handling are preserved, and the row is hidden in later stages. Native EditText hints read “Enter your BISU email”, “Create a password” and “Re-enter your password”. These are placeholders, never prefilled credentials; no Username field is added. Campus/card materials and shared tokens are unchanged.

The password helper is replaced by the user's lavender checklist reference: a 14dp rounded card, shield heading, Poppins labels and white status circles. Each row checks blue/white when met and clears on deletion. Minimum length (at least 8), ASCII uppercase, lowercase and number are the four signup rules; stronger configured minimums or character groups remain visible and required. `RegistrationPasswordRules` is shared by `RegistrationPolicy.passwordError` and `PasswordRequirementsView`. The checklist is read-only, exposes Met/Not met accessibility states, and receives current field text without retaining it. The form scroll keeps it reachable below Confirm Password.

## Step contents and routing

| Destination | Contents and transition |
| --- | --- |
| Account | University email, password, confirmation, configured password guidance and Google entry. Policy links appear only when valid HTTPS URLs are configured. Creating credentials opens Verify. |
| Verify | Masked pending email, six-cell code entry, status, Verify Email, email-app entry, resend countdown and Change Email / Back. Confirmed Auth advances to Profile. |
| Profile | First name, optional middle name, last name, Student ID, college/department, program/course and year. Required fields are validated on device and server. Saving a valid profile opens Personalize. |
| Personalize | Optional campus-visible photo, interests and announcement/event/update/activity preferences. Complete Registration or Skip Optional Personalization calls server completion. Interests do not create memberships. |
| Success | Welcome message and native check animation, with reduced motion respected. Continue to Dashboard keeps the authenticated session. |
| Student Dashboard | Available only after server-owned onboarding completion; existing authorized accounts retain their destination. |

Signed-out pending registrations resume Verify. Verified incomplete accounts resume Profile or Personalize according to server access. Completed students go to the dashboard; privately authorized coordinators keep their existing destination. A missing/failed backend response offers Retry and cannot grant access. `RegistrationState` and `RegistrationRouter` live in the existing `RegistrationFlow.kt`; the navigation and model use those shared types.

## Authentication and recovery

Email verification uses one native numeric EditText drawn as six boxes: typing, selection, paste and deletion use Android editing semantics. Supabase `/verify` receives `type=email`; `/resend` receives `type=signup`. A returned session is checked again with `/user` for the matching verified identity. Invalid, expired and rate-limited codes have recoverable status messages. The encrypted pending request and resend deadlines survive process death. Changing email abandons the pending request and returns to sign-in, where a new registration can be started.

Google uses the system browser, Supabase PKCE and a per-request stored verifier/state. Only Supabase's confirmed user response establishes email verification. There was no active Google implementation in the inspected checkout. Campus restrictions also apply to new OAuth accounts at profile creation/completion. Existing authorized accounts and coordinator/manager assignment rules are preserved. Duplicate signup never establishes account ownership or overwrites credentials; recovery remains an explicit sign-in action.

Passwords and OTPs do not enter instance state, preferences, logs or profile data. Permitted profile drafts are scoped to the authenticated UID and excluded from Android backup. Local drafts and optional selections never grant access. Busy state prevents repeated submissions; a network error keeps retry or exit available.

## Campus data and optional preferences

Current configuration requires `bisu.edu.ph`, numeric Student IDs and `bal_{studentId}@bisu.edu.ph`. The existing six-course list and 1st–4th Year seed academic configuration. No authoritative department list existed, so College / Department is a required text field until campus administrators configure approved options. Administrators can configure domains, ID/email coupling, academic choices, password requirements and official terms/privacy URLs without trusting mobile profile flags.

Supabase Storage stores re-encoded JPEG avatars under the authenticated Auth UUID, stripping EXIF metadata. Profile photos are explicitly described as campus-visible. The bucket is public for display, limited to JPEG/2 MiB, with owner-folder upload/select/delete policies. Failed uploads can be retried, replaced with the default avatar or skipped. Optional in-app notification types follow preferences; security and unclassified essential notifications remain visible. Android notification permission remains separate; no new push dispatcher is introduced.

## Server authority and deployment

The migration snapshots existing Student/manager profiles as legacy completed accounts. New completion records live in a private RLS-enabled table, writable only through the service-backed completion RPC after required information is checked. Student ID claims prevent new duplicates without deleting historical records. Profile flags cannot forge verification, role or completion. Protected document reads/writes require completion; direct RPC/table access remains revoked from mobile roles.

The final debug/instrumentation builds and lint pass with 0 errors and 1,661 project warnings; 98 unit tests, 12 Edge tests and the latest isolated SQL chain pass. All seven native UI checks pass in each of two unlocked-phone runs. Both runs actually used normal 360×800dp with font scale 1.0: Oppo denied the attempted size, font-scale and screen-timeout changes, so compact-height and 130% text coverage remain unverified. No device settings changed. Final captures under `build/registration-onboarding/final-phone` and `final-phone-verification` show the incumbent campus glass, visible six-digit cells and keyboard behavior. Independent review returned a 4/4 ship disposition for the four original fixes—OTP rendering, material preservation, error contrast and button semantics—at this normal configuration only; it does not approve the whole hosted flow.

Hosted migration, Edge deployment, email delivery, Google OAuth and real Storage integration have not been deployed or tested by this task. A successful advisor scan also remains outstanding. Older failed device/lifecycle runs are historical; the latest valid awake-phone runs pass.

The onboarding migration, Edge Function and six-digit signup Auth configuration/template were deployed on 2026-11-06. Both account prompts now use plain text with only “Create account” or “Sign in” linked; login spacing and its official Google logo preserve the original design. The latest build, 98 unit tests, 12 Edge tests, nine phone UI checks and fourteen live smoke checks pass. The returning phone session reaches its Student Dashboard. Follow [the configuration and manual verification guide](../supabase/REGISTRATION.md) for remaining inbox, Google consent, Storage and campus-policy checks. The [implementation report](registration-implementation.md) records file scope, evidence and limitations.

Signup Google/hints follow-up (2026-11-06): app/test assembly and lint pass with 0 errors (`build/signup-google-hints/build.log`, `test-build.log`). `device-checks.log` reports `OK (2 tests)` for validation/password persistence, Google row and hints, and no Username. The actual-phone capture is `build/signup-google-hints/account-placeholders.png`. These checks sent no Auth emails and submitted no OAuth flow; they do not establish live Google authentication.

Password checklist follow-up (2026-11-06): app/test assembly, 108 unit tests and lint pass (0 errors, 1,665 project warnings) in `build/password-checklist/final-build.log`. Three phone tests pass in `final-device-checks.log`; the additional scroll/typing capture test passes in `scroll-device-check.log`. Configured native renders cover 320dp, 360dp, 200% text, landscape and tablet; these do not change the physical phone's configuration. `phone-checked.png` shows the card in the actual scrolling form. Hosted Auth and public registration configuration were read back with all four rules. Migration `20261106085551_signup_password_requirements.sql` was applied and recorded; no accounts or email deliveries were exercised by these checks.
