# Registration deployment and verification

Deployed to `cwruxuwcoxldpyseavbb` on 2026-11-06: onboarding migration `20261105162658`, updated `bbco-data`, and the registration Auth settings. The existing application records were backed up and retained. The configuration endpoint now returns HTTP 200, and the phone's returning session opens the Student Dashboard. Real signup email delivery, OTP exchange, Google consent and Storage uploads remain to be tested with controlled accounts.

Hosted Auth was read back after a selective update: Confirm email enabled, six-digit OTP, 3,600-second expiry, minimum password length 8, confirmation template containing `{{ .Token }}`, and `univia://auth/callback**` allowed. Existing custom SMTP, Google configuration and rate limits were preserved. Only the signup confirmation subject/content changed; recovery and other templates were retained.

The password-checklist follow-up also deployed migration `20261106085551_signup_password_requirements.sql` and selectively aligned hosted `password_required_characters` to `abcdefghijklmnopqrstuvwxyz:ABCDEFGHIJKLMNOPQRSTUVWXYZ:0123456789`. Auth and the public registration configuration were read back successfully. The four signup rules are at least 8 characters, uppercase, lowercase and a number. Existing stronger minimums/groups are retained; this changes requirements for newly chosen passwords and does not replace stored credentials. No signup or email was submitted during policy verification. The migration only updates the private registration configuration; it changes no user records, grants or RLS policies.

Hosted security checks confirm private-table RLS and no mobile-role grants on the completion/configuration RPCs. Management API advisors report no errors, one warning for existing disabled leaked-password protection, and three informational notices for intentionally policy-free private tables accessible only by the server role. The CLI advisor's temporary-login attempt failed; the Management API advisor scan completed successfully.

## Deploy

1. Back up the hosted database. Review `migrations/20261105162658_student_registration_onboarding.sql`. It keeps all application records, reuses `bbco_documents` profiles, and creates private completion/configuration/Student ID-claim tables. Existing Student and manager profiles are grandfathered once. Historical duplicate IDs are kept; their IDs cannot be claimed by new accounts. Resolve historical duplicates administratively when appropriate.
2. The onboarding migration is already applied and recorded on the linked project. For another environment, inspect its migration history and apply only the required onboarding migration after the current base/access/catalog migrations. Do not blindly push all pending files: `20261103011247_email_otp.sql` is an obsolete Firebase-era migration and is deliberately absent on the current native Supabase Auth project. Do not reset the hosted database. This deployment applied the reviewed onboarding SQL and its migration-history record in one transaction.
3. Deploy `functions/bbco-data` with `npx --yes supabase@2.81.2 functions deploy bbco-data --project-ref cwruxuwcoxldpyseavbb`. Keep `verify_jwt=false` as configured: the handler validates every bearer token through this project's Supabase Auth `/user` endpoint before constructing the actor. Existing server-only Supabase environment credentials stay on the Edge Function.
4. In Supabase Authentication → Providers → Email, enable email signup and **Confirm email**, set OTP length **6**, expiry **3600 seconds**, and minimum password length **8** or stronger. Keep anonymous sign-ins disabled. The local `config.toml` records these settings but does not apply them to the hosted dashboard.
5. In Authentication → Email Templates → Confirm signup, use subject `Your UNIVIA verification code` and copy `templates/confirmation-code.html`. Its code is `{{ .Token }}`. Keep reset-password and other templates configured independently. The existing template preparation scripts remain compatible. Configure a working custom SMTP provider for campus delivery; Supabase's built-in sender has restrictive delivery/rate limits. Do not increase limits merely to make tests pass.
6. In Authentication → URL Configuration, allow `univia://auth/callback**` (includes the per-request state query). Retain existing recovery redirects. For production, consider verified HTTPS Android App Links when an institution-owned domain is available; PKCE protects code exchange with the current custom scheme.
7. In Authentication → Providers → Google, enable Google and enter the authorized Google Cloud web client ID and secret. Keep the client secret **only in Supabase**. Login and signup use Android Credential Manager's explicit Google button flow; `BuildConfig.GOOGLE_WEB_CLIENT_ID` contains the same public web client ID. Google Cloud also requires an Android OAuth client in that project for package `com.example.kayara` and the signing certificate used by the installed app. The current debug SHA-1 from `:app:signingReport` is `A4:9E:09:24:E7:E2:05:FA:9C:3D:C8:BD:C5:DB:85:3B:52:E9:18:A1`. Configure the release certificate when signing a release. The browser PKCE callback remains supported for existing links; its Google redirect URI is `https://cwruxuwcoxldpyseavbb.supabase.co/auth/v1/callback`. Consent screen and allowed users/domains follow institutional policy. Nonce validation stays enabled: Google receives the SHA-256 nonce, and Supabase receives the original nonce with the ID token.
8. Check Storage → `univia-avatars`: public profile-photo bucket, JPEG only, 2 MiB limit, owner-folder INSERT/SELECT/DELETE policies from the migration. Public reads are intentional for campus profile display; users can skip photos. The app uploads unique files and never overwrites another user's objects. Orphaned uploads from abandoned registrations can be cleaned up with a reviewed server-side retention job.
9. Review campus configuration below, then release the new APK together with these backend changes. Until migration and Edge deployment are complete, registration fails closed with Retry; existing completed users remain supported after deployment.
10. Run the linked project's security advisors or the Management API security advisor endpoint and review new findings. The 2026-11-06 hosted Management API scan completed with the findings described above; local privilege, RLS and authorization SQL tests also passed independently. Review leaked-password protection in Authentication security settings if supported by the project's plan.

## Campus configuration

Only an authorized SQL administrator edits `bbco_private.registration_settings`. The Android app retrieves the safe public portion through `registration_config`; it cannot write configuration or completion records.

Current identity values remain `bisu.edu.ph`, numeric Student IDs, `bal_{studentId}@bisu.edu.ph`, and 1st–4th Year. Migration `20261115231526_registration_college_programs.sql` sets the three requested colleges and six full program names through `programsByCollege`. Android filters programs by college; server validation enforces the same mapping. Keep the flat `colleges` and `programs` arrays synchronized with the mapping. See [profile setup](../design/profile-setup.md) for the exact catalog and existing-account compatibility. Empty `emailDomains` permits valid addresses, and empty `emailStudentTemplate` disables ID/email coupling. Change these only when institutional policy warrants it. Use a Java/PostgreSQL-compatible anchored regular expression for `studentIdPattern`.

Example for real institutional configuration (replace the placeholders with approved values before running):

```sql
update bbco_private.registration_settings
set config = config || jsonb_build_object(
  'termsUrl', 'https://YOUR-INSTITUTION/terms',
  'privacyUrl', 'https://YOUR-INSTITUTION/privacy',
  'minimumPasswordLength', 8
)
where id;
```

Only configured HTTPS policy links appear. Supply official policy URLs before release. To support additional year levels, edit `years`. Configure programs and colleges from official university data, rather than adding an assumed catalog.

Keep `minimumPasswordLength` and `passwordRequirements` synchronized with hosted Auth. The Android signup baseline is 8 characters plus ASCII uppercase, lowercase and digit; stronger configured rules are added to its checklist and validation. `passwordRequirements` contains colon-separated character groups, matching Auth's required-character representation; an escaped colon can occur within a group. For another deployment, apply the new configuration migration and choose **lowercase, uppercase letters and digits** in Authentication password security settings (or a stronger policy), with a minimum of at least 8. Local `config.toml` uses `password_requirements = "lower_upper_letters_digits"`. Supabase makes the final password-policy decision. The client never writes credentials to the database. If using a different Supabase project/domain, update Android's publishable configuration and `avatarPublicBaseUrl` in the private settings together.

Notification preferences affect recognized optional in-app types: announcement/organization_post, event/upcoming_event/event_reminder, membership application status, and campus_activity. Security and unknown types remain enabled. No new FCM delivery service was introduced; a future push dispatcher must enforce the same optional preferences without suppressing security messages.

## Verification coverage

Run the Gradle wrapper with the project's configured JDK:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest
node --test supabase/functions/bbco-data/handler.test.ts
```

`tests/registration-bootstrap.sql` is a fixture for an isolated local PostgreSQL database, never a hosted migration. Apply the original base/access/email-verification migrations, the fixture, and the new onboarding migration there, then run `tests/registration-onboarding.sql` with `ON_ERROR_STOP=1`. The SQL suite rolls back all its test users and settings. It tests required profile state, private data boundaries, forged flags, role escalation, Student ID conflicts, skip/completion idempotency, and optional versus security notifications.

`RegistrationStateTest` covers routing, configurable domains, password policy, required fields, academic options and six-digit input. `AuthProtocolTest` exercises encrypted-store contracts through an in-memory test store, signup, process restart, OTP failure/expiry, resend cooldown, Google PKCE, trusted confirmation and identity mismatch. `EmailVerificationModelTest` covers repeated taps, loading, errors and rate limits. Native UI tests use explicitly labeled presentation fixtures and never submit real registrations or claim real authentication.

Before production release, use actual test university inboxes and a working Supabase project to verify all of these:

| Scenario | Automated/local coverage | Hosted test still needed |
| --- | --- | --- |
| Signup and six-digit verification | Protocol and state tests | Email delivery and real code exchange |
| Incorrect/expired code and resend | Protocol/model tests, persisted cooldown | Provider expiry and project rate limits |
| Restart during registration | Pending-flow restoration, draft/UI recreation | Process termination during each real network operation |
| Login before verification | Auth pending-state tests | Hosted unconfirmed account |
| Verified but incomplete login | Router and SQL guards | Real session + profile save |
| New/completed Google account | Native ID-token/nonce and PKCE tests; confirmed identity/routing; actual account list and Back cancellation on login and signup | Consent, token exchange and both account states with controlled accounts |
| Required profile and ID conflict | Validation and SQL constraints | Real institution's formats and duplicate records |
| Skip optional personalization | SQL completion and UI | Real authenticated completion |
| Offline and repeated taps | Error/state/model tests | Device airplane mode during every operation |
| Student versus manager/coordinator | SQL and server actor tests | Privately assigned real-role regression |
| Returning account destination | Router/completion tests | Real session refresh after app restart |
| Photo upload | Ownership policy/source checks and JPEG processing | Real Storage upload, failure, preview and public display |

Original build/native evidence is under `build/registration-onboarding`. Latest link/spacing build, nine phone UI checks, hosted deployment receipts, safe configuration readback, security checks and read-only live smoke results are under ignored `build/login-card-spacing`. The installable debug APK is `app/build/outputs/apk/debug/app-debug.apk`.
