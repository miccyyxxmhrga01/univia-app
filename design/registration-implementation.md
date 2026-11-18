# Registration implementation report

The native student registration flow now follows Account → Verify → Profile → Personalize → Success → Student Dashboard. It keeps the original campus-photo design, full-height `CampusGlassCard`, lavender frost, Poppins, recessed fields and blue gradient actions. The reference image supplies only the sign-in action order: Sign In → OR → Continue with Google → account prompt. Both account prompts are plain text, with only “Create account” or “Sign in” clickable. The login Google action uses the official multicolor G.

The latest native build, 98 unit tests, 12 Edge tests, local SQL chain and nine phone UI checks pass. On 2026-11-06 the onboarding migration and updated Edge Function were deployed to the linked project, and signup Auth settings/template were aligned with six-digit OTP. Fourteen read-only live smoke checks pass, and the returning phone session opens the Student Dashboard. Actual email delivery/OTP exchange, Google consent, real Storage uploads, compact-height and larger-text verification remain outstanding.

## Created files

Paths below are relative to the project root; bare filenames in a row share the preceding file's directory. This list describes files introduced by this registration task, rather than all untracked files in the shared checkout.

| Area | New files |
| --- | --- |
| Native flow | `app/src/main/java/com/example/kayara/RegistrationModel.kt`, `RegistrationNavigation.kt`, `RegistrationProgressView.kt`, `RegistrationSuccessView.kt`, `EmailCodeInput.kt` |
| Account links and Google logo | `app/src/main/java/com/example/kayara/AccountPromptLink.kt`, `app/src/main/res/values/login_card_strings.xml`, `app/src/main/res/drawable-nodpi/google_signin_logo.png` |
| Avatar processing | `app/src/main/java/com/example/kayara/data/RegistrationAvatar.kt` |
| Native resources | `app/src/main/res/values/signup_strings.xml` |
| Unit coverage | `app/src/test/java/com/example/kayara/RegistrationStateTest.kt` |
| Database | `supabase/migrations/20261105162658_student_registration_onboarding.sql` |
| Isolated SQL fixtures/tests | `supabase/tests/registration-bootstrap.sql`, `supabase/tests/registration-onboarding.sql` |
| Guides/reports | `supabase/REGISTRATION.md`, `design/registration-onboarding.md`, `design/registration-implementation.md` |

`RegistrationState` and `RegistrationRouter` are in the existing `RegistrationFlow.kt`. There is no new `RegistrationState.kt` or `activity_registration.xml`; the flow extends the original signup layout.

## Modified files

These are the existing files extended for this flow. Auth infrastructure that was already untracked before the task is classified as modified here.

| Area | Existing files changed |
| --- | --- |
| Registration and entry points | `app/src/main/java/com/example/kayara/StudentSignUpActivity.kt`, `StudentLoginActivity.kt`, `VerifyEmailActivity.kt`, `RegistrationFlow.kt`, `MainActivity.kt` |
| Access and startup routing | `app/src/main/java/com/example/kayara/AccountAccessGuard.kt`, `StartupDestinationCache.kt`, `data/AccountAccess.kt`, `data/SupabaseDatabase.kt` |
| Existing Auth infrastructure | `app/src/main/java/com/example/kayara/auth/AuthProtocol.kt`, `SupabaseAuth.kt`, `app/src/main/java/com/example/kayara/AuthCallbackActivity.kt` |
| Verification state and policy | `app/src/main/java/com/example/kayara/EmailVerificationModel.kt`, `VerificationCodePolicy.kt` |
| Original layouts | `app/src/main/res/layout/activity_student_sign_up.xml`, `activity_student_login.xml`, `activity_verify_email.xml` |
| Login spacing and branding | `app/src/main/res/values/login_dimens.xml`, `app/src/main/res/values-h700dp/login_dimens.xml`, `branding/README.md` |
| Existing strings and backup rules | `app/src/main/res/values/verification_strings.xml`, `supabase_auth_strings.xml`, `app/src/main/res/xml/backup_rules.xml`, `data_extraction_rules.xml` |
| Supabase configuration/Edge API | `supabase/config.toml`, `supabase/functions/bbco-data/handler.ts`, `handler.test.ts` |
| Existing test coverage | `app/src/test/java/com/example/kayara/auth/AuthProtocolTest.kt`, `app/src/androidTest/java/com/example/kayara/RegistrationFlowTest.kt`, `EmailVerificationUiTest.kt` |
| Product/design documentation | `PRODUCT.md`, `DESIGN.md` |

Other workspace changes predate this task or belong to unrelated work and are outside this report. The confirmation template is reused from `supabase/templates/confirmation-code.html`.

## Navigation and user-visible changes

The four progress steps are Account, Verify, Profile and Personalize. Success follows completion and provides Continue to Dashboard. Progress is non-clickable, names the current step and percentage, and uses completed checks, a current gradient circle and inactive upcoming steps. Native editing, keyboard scrolling, compact headers, error messages and repeat-tap protection remain available.

Account collects university email, password and confirmation. Verify accepts six digits through one native editable field drawn as six cells. Profile requires first/last name, Student ID, college/department, program/course and year; middle name is optional. Personalize offers a photo, interests and optional notification preferences. Skip Optional Personalization still calls server completion. Success retains the session and enters the dashboard.

Pending signed-out accounts resume Verify; verified accounts resume Profile or Personalize according to server access; completed students enter the dashboard. Coordinator/manager assignment and existing authorized-account access remain compatible. Failed configuration or account-access calls show Retry and fail closed. Change Email / Back explicitly abandons pending verification and returns to sign-in. Password reset retains its independent return-to-sign-in behavior.

## Authentication changes

Email signup uses Supabase Auth. Verification sends `type=email` to `/verify`, checks `/user` for the matching confirmed identity, and uses `type=signup` for resend. Pending requests and resend deadlines survive process loss in the existing encrypted store. Passwords and codes are excluded from saved state, preferences, logs and profile records. Permitted profile drafts are UID-scoped and excluded from Android backup.

Google sign-in opens the system browser through Supabase OAuth with PKCE and per-request verifier/state. New confirmed Google accounts still require the campus profile and server-owned completion; provider metadata and client flags cannot grant access. No Google client secret is embedded in Android. Duplicate signup does not overwrite credentials or establish ownership. Existing recovery and privileged-role rules are retained.

## Required migration and RLS

`supabase/migrations/20261105162658_student_registration_onboarding.sql` and updated `bbco-data` are deployed to `cwruxuwcoxldpyseavbb`. The migration reuses `bbco_documents`, creates private RLS-enabled registration settings, onboarding-completion and Student ID-claim tables, and adds service-only configuration/completion RPCs. Mobile roles have no direct access to these tables or RPCs, verified against the hosted database. The Edge handler validates bearer identity with Supabase Auth before constructing its server actor. Existing application data was backed up and retained; the obsolete Firebase email-OTP migration was not applied.

Required profile checks, Student ID/email coupling and server completion gate protected document reads/writes. Forged verification/completion flags and role escalation are rejected. Existing Student/manager profiles are grandfathered once. Historical duplicate Student IDs remain intact, with claims preventing new duplicates. Completion is idempotent. Optional notification preferences do not suppress security or unclassified essential messages.

The migration also creates the public `univia-avatars` bucket for campus-visible JPEG profile photos, limited to 2 MiB. Authenticated users upload/select/delete only within their Auth UUID folder. The app re-encodes JPEGs, strips EXIF and uses unique object names; server completion checks object ownership. Real Storage-service behavior still needs hosted verification. `registration-bootstrap.sql` provides local fixtures only and must never be applied as a hosted migration.

## Email template and manual settings

Use the existing [confirmation-code template](../supabase/templates/confirmation-code.html) for Supabase Authentication → Email Templates → Confirm signup, with subject `Your UNIVIA verification code`. The six-digit code comes from `{{ .Token }}`. Keep reset-password templates separate.

Hosted Email settings now have signup and Confirm email enabled, OTP length 6, expiry 3600 seconds and minimum password length 8, verified by Management API readback. The signup confirmation template contains `{{ .Token }}` and `univia://auth/callback**` is allowed. Existing custom SMTP, enabled Google provider and rate limits were preserved. Keep private registration password configuration synchronized with hosted Auth. Real campus delivery and Google callback/consent still require controlled-account tests. Provide official HTTPS terms/privacy URLs and approved academic options before release.

Exact commands, project targeting, callback URI, provider fields and the hosted test matrix are in [supabase/REGISTRATION.md](../supabase/REGISTRATION.md). That is the manual deployment guide for this implementation.

## Build and test evidence

| Check | Status and limits |
| --- | --- |
| JVM unit tests | 98 passed in the final local run. Includes registration routing/validation and Auth protocol/model coverage. |
| Edge handler tests | 12 passed; `build/registration-onboarding/edge-tests.log`. Covers trusted identity construction, verification and completion boundaries. |
| Migration/state/security SQL | Passed in isolated PostgreSQL after applying the migration chain including catalog and legacy OTP migrations, using fixture Storage/Vault objects. `sql.log` and `sql-release.log` are local evidence, not hosted integration results. |
| Debug APK, instrumentation APK and lint | Latest post-link run passed: `build/login-card-spacing/both-links-build.log`, `BUILD SUCCESSFUL in 2m 28s`. Lint reports 0 errors and 1,658 project warnings. |
| Native device tests | Latest nine checks passed: `build/login-card-spacing/both-links-device-tests.log`. Includes login link hit testing, registration screens and OTP cells/keyboard. Earlier seven-check runs also passed. All used normal 360×800dp and font scale 1.0. Presentation fixtures do not authenticate real users. |
| Compact height / larger text | Unverified. Oppo rejected `wm size` with `WRITE_SECURE_SETTINGS` and font-scale/screen-timeout changes with `WRITE_SETTINGS`. No settings changed. The name `device-compact.log` does not establish compact or 130% text coverage. |
| Visual evidence | Final campus-design account, login, profile, personalization and success captures are under `build/registration-onboarding/final-phone`; verification and keyboard captures, including visible six-digit cells, are under `final-phone-verification`. |
| Independent review | Ship disposition, 4/4 for the four original fixes: OTP rendering, material preservation, error contrast and button semantics. This verdict is scoped to 360×800dp/font scale 1.0 and does not approve the whole hosted flow. |
| Hosted security and API | Fourteen live smoke checks passed. Private table/RPC grants and Storage policies were verified. Management API advisors: no errors; one pre-existing leaked-password-protection warning; three informational notices for intentionally inaccessible private tables without mobile RLS policies. The CLI advisor failed temporary-role authentication; the API scan succeeded. |

The build artifacts and logs are under `build/registration-onboarding`. The final debug APK is `app/build/outputs/apk/debug/app-debug.apk`. Older failing device logs reflect interrupted/lost-lifecycle runs; the two latest valid awake-phone runs pass all seven checks.

## Documenter evidence and pre-existing drift

This ordinary extension used the Impeccable documenter scan workflow. Evidence checked includes native `colors.xml`, bundled Poppins resources, the original signup/login/verification layouts, `RegistrationProgressView`, `EmailCodeInput`, `RegistrationSuccessView`, routing/model/Auth sources, the migration, the deployment guide, final build/device logs, restored account/login/personalization screenshots and final verification-cell/keyboard captures. The final verification captures show six visible digits within the incumbent campus scene/card, with keyboard editing retaining the step caption and action. A web design detector does not apply to this native Android interface. The independent review's 4/4 ship disposition covers the four original visual/semantic fixes at the tested normal configuration only.

The existing native tokens remain authoritative. No source tokens, color system or component material were regenerated. Existing `DESIGN.md` is a prose catalogue without the newer machine-readable frontmatter, and `.impeccable/design.json` is absent in this checkout. Historical validation paragraphs also describe superseded signup and student-navigation revisions. These pre-existing documentation gaps are recorded rather than repaired by this flow extension. Current signup descriptions were updated; explicitly historical validation and unrelated product notes remain intact.

## Deployment and remaining verification

The migration, Edge Function, signup confirmation template, six-digit setting, password minimum and callback allowlist are deployed. Evidence and local backups are in ignored `build/login-card-spacing`; [the registration guide](../supabase/REGISTRATION.md) records exact configuration and migration ordering. Existing SMTP and Google credentials/settings were retained. The phone's real returning session reaches the Student Dashboard.

Release verification still requires real university inbox delivery/code exchange, resend/expiry/rate-limit behavior, Google consent/cancellation and new/completed-account routing, avatar upload/failure/public display, real account refresh/restart/offline tests, and privileged-role regression checks. Official policy links and campus academic configuration must be supplied by the institution. A future push dispatcher must respect optional preferences while retaining security delivery. Compact-height and larger-text device coverage remain unverified. No end-to-end signup or OAuth success is inferred from local tests or the hosted configuration/access checks.
