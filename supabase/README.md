# Univia Supabase database and authentication

The Android source uses Supabase Auth for registration, password sign-in, email
confirmation, session refresh, logout and password recovery. Firebase AI and App
Check remain for the existing AI features; Cloudinary still stores files.

## Deployment status

Organization migrations `20261107101128_organization_workspace_workflow.sql`
and `20261107111327_protect_officer_application_fields.sql`
and current `bbco-data` were deployed on 2026-11-07. The service-only `org_workflow`
RPC supports application decisions/revisions, officer assignments/history, protected
signature requests/attestations and document archiving. Private officer chats use
current approved memberships/terms. Applicant forms cannot select officer roles
or forge review fields before approval. Existing data and Auth settings were preserved.
Sixteen live read-only API boundary checks pass. See
[organization workspace](../design/organization-workspace.md) and its rollback SQL
checks in `tests/organization-workspace.sql`. This introduces no new email template.

The four-step student onboarding update was deployed on 2026-11-06: migration
20261105162658, current bbco-data, six-digit signup OTP, minimum password length
8, signup confirmation template with {{ .Token }}, and the native callback
allowlist. Existing data, SMTP and Google settings were preserved. Fourteen
read-only live smoke checks pass, and the phone's returning session opens its
Student Dashboard. See [REGISTRATION.md](REGISTRATION.md) for configuration,
security findings and real-email/OAuth/Storage verification still needed.

A fresh start was deployed to cwruxuwcoxldpyseavbb on 2026-11-03 at the user's
request. The live bbco-data API is version 3 and validates native Supabase Auth
sessions. App documents and write receipts were cleared after saving a local
backup. No legacy Auth accounts or passwords were imported. New accounts
register through native Supabase Auth.

The temporary importer is closed (HTTP 410), and the temporary http extension
has been removed. The original deployment passed all 11 live smoke checks.
The email-code update passed 80 JVM tests and 3 Realme UI checks with zero lint
errors; its evidence is in build/supabase-email-code/STATUS.md.
See build/supabase-auth-migration/STATUS.md for the checkpoint, backup
location, migration history, APK hash and remaining phone verification.

Live Auth settings confirm email and signup enabled, with
mailer_autoconfirm=false. The user confirmed custom SMTP, redirect allowlist and
email templates are configured. Actual inbox delivery and same-phone links still
need a controlled BISU test.

The matching debug APK is app/build/outputs/apk/debug/app-debug.apk. It was
installed and launched successfully on the Realme RMX2180 at the sign-in screen.

## Identity and access

Coordinator-only organization creation was deployed with migration
`20261108161714_coordinator_only_organization_creation.sql`. Students, Presidents
and Officers cannot create organizations, create/resubmit `adminApplications`, or
use the configured campus registration submission route. Existing organizations,
President editing/assignment, membership applications and request history are
preserved. The mobile creation form opens President assignment after saving.
The focused SQL regression runs inside BEGIN/ROLLBACK; no fixtures are committed.
This deployment applies only this policy migration, without pending UI/UX migrations.

Application records use public.bbco_documents. Collection names, nested paths,
versions, reporting views, SQL authorization and RLS remain intact. Mobile roles
cannot directly access tables or protected RPCs. The bbco-data Edge Function
holds its server key internally and validates each signed-in user against this
project's /auth/v1/user endpoint before constructing an actor.

The Android application contains only the project URL and publishable client
key. New users receive native Supabase UUIDs. Compatibility for a server-owned
app_metadata.univia_uid remains in the source, but no legacy identity links were
created for this fresh start. User-editable metadata cannot choose identities,
verification state, roles or organization assignments.

## Coordinator setup

Coordinator authorization uses the existing private allowlist, bound to the
native Supabase Auth user ID. On 2026-11-07, the user-authorized Coordinator
account was created through Auth administration with its email confirmed and
without sending a confirmation code or invitation. Password sign-in and the
live app's verified Coordinator access response were checked successfully;
the temporary test session was signed out. Student email confirmation remains
enabled. Credentials were delivered privately and are not stored in the project.
The earlier legacy allowlist entry was preserved.

## Registration codes and recovery links

Public Student registration uses configurable campus email and Student ID rules,
currently preserving the existing BISU format. Password signup is followed by
email verification, required student information and optional personalization.
The app creates no profile before email ownership is confirmed; afterward the
user can create only their own Student profile. Backend completion gates access
to protected features for new accounts.

Signup emails display a Supabase-generated numeric code. The user enters it on
Univia's Verify email screen. Hosted Auth and the app now use six digits,
resend with type=signup, and verify with type=email before validating
the returned user and creating a profile. Codes are never saved in app state.
Supabase enforces expiry and single use; the app persists the resend timestamp
to avoid duplicate requests after a restart. See templates/README.md.

All six branded Auth email templates are prepared in templates/ and configured
locally in config.toml: confirmation, invite, magic_link, email_change, recovery
and reauthentication. Run python supabase/scripts/prepare-email-templates.py
to validate and package their HTML, subjects and Management API settings.
Preparation alone does not update hosted settings. The signup confirmation
subject/content was selectively applied and read back on 2026-11-06; other
hosted templates were retained. See templates/README.md for the dashboard mapping.

Password recovery links use PKCE, a random state and the requested email. The
callback is univia://auth/callback. The same phone must exchange the recovery
code. Unrequested links, stale state, token fragments and mismatched emails are
rejected.

Password recovery uses a separate temporary session. The user enters and
confirms the new password, and the app then clears recovery credentials and
returns to sign-in. Passwords are never persisted. Sessions and PKCE verifiers
use Android Keystore encryption in the no-backup directory.

Keep Confirm email enabled, configure custom SMTP, allow
univia://auth/callback** for recovery, and use {{ .Token }} in the Confirm signup
template. Keep {{ .ConfirmationURL }} in Password Recovery. The user confirmed
saving templates/confirmation-code.html in the hosted project's Confirm signup
template on 2026-11-04.

## Preparation and verification

    python supabase/scripts/prepare-auth-deployment.py

This prepares API files locally and makes no cloud changes. The optional legacy
account-import workflow is retained for other migration scenarios and is not
used by this fresh deployment. Do not run the retired account-import artifacts.

Local checks:

- Android: :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
- API/import tests: node --test supabase/functions/bbco-data/handler.test.ts supabase/migration-tools/auth-import/handler.test.ts
- Deno: deno check supabase/functions/bbco-data/index.ts supabase/migration-tools/auth-import/handler.ts
- Live API: python supabase/tests/smoke.py

The smoke test verifies the native provider header, confirmation requirement,
restricted public lookup and unauthorized-access boundaries. A controlled phone
test is still required for signup, email confirmation, login and recovery.

Earlier Firebase deployment notes are retained in history/firebase-auth-deployment.md.
Do not apply the obsolete email-OTP migration for this native Auth setup.

## Officer workspace setup

Applied and recorded on `cwruxuwcoxldpyseavbb` on 2026-11-07, in this order:

1. `migrations/20261107114811_officer_workspace_reviews.sql`
2. `migrations/20261107122514_officer_workflow_command_validation.sql`

For another environment, first apply the existing onboarding and organization
workflow migrations, including `20261107101128_organization_workspace_workflow.sql`
and `20261107111327_protect_officer_application_fields.sql`, then apply only the
two Officer migrations above in order and record their migration history. Do not
run a broad database push over unrelated pending migrations. The second migration
retains the missing-command guard so an absent command cannot assign reviews.

Keep the existing authenticated `bbco-data` `org_workflow` gateway. It verifies
native Supabase Auth and supplies the server actor to `public.bbco_org_workflow`.
The workflow RPC and its protected helpers remain service-only; do not grant
`anon` or `authenticated` direct RPC/table access or put a server key in Android.
The deployed gateway already routes this action, so Officer setup required no
Edge redeployment. Existing JSON documents are reused; no duplicate tables,
Auth/email changes, accounts or production assignments were created.

Sign in normally as the legitimate manager, open **Officers → Assign Officer**,
and select an approved member, officer position and current academic-year term.
The member uses the same sign-in, then **Profile → Settings → Password & Security
→ Officer Workspace** or **Organization Details → Open Officer Workspace**.
Multiple current assignments can be switched inside the workspace. Membership,
position and term determine access; user-editable role flags do not. Revocation
or an expired assignment removes access, including restricted chat and signing.

Managers/Coordinators request real reviews/signatures. The server validates own
assignment, current role/term, request/file binding and server time, requires a
reason for rejection and completion of the signer's required review, preserves
immutable decisions/history and supports idempotent retries. The existing six
renewal requirements remain. Signatures are application attestations; existing
Cloudinary public URLs retain their public-link behavior.

`tests/officer-workspace.sql` and `tests/organization-workspace.sql` passed on the
deployed database inside BEGIN/ROLLBACK; zero committed fixtures and both migration
history entries were verified. Thirteen Deno tests and 16 live API smoke checks
passed. Live assigned-Officer upload/review/signing and multi-account chat remain
unverified; the connected Student has no real Officer assignment. See
[Officer workspace](../design/officer-workspace.md) and
`build/officer-workspace/STATUS.md` for the precise evidence scope.


## Campus templates and process names (2026-11-09)

`migrations/20261109014546_form_templates_and_process_names.sql` is deployed and
recorded. In another environment, apply it after the existing forms, form-submission,
private-document-storage and Coordinator-only organization-creation migrations.
Apply this migration alone; other pending migrations are separate work.

It extends the existing schema validator, summary and service-only process/storage
RPCs. Campus templates use the existing private bucket under
`campus_template/campus/<coordinator-uid>/<uuid>.<extension>` and a registered
`campus_template` storage purpose. Only a verified Coordinator can issue uploads or
attach these resources. A finished uploaded object must exist before saving a
resource. Ordinary readers receive only an active published campus snapshot and
short-lived download links for its referenced files. All direct mobile RPC/table
permissions stay revoked. Existing membership uploads retain their authorization.

No new Edge deployment, table or Auth/email configuration is required for the linked
project. Run `tests/forms-requirements.sql`, `tests/private-documents.sql` and
`tests/form-templates.sql` together inside BEGIN/ROLLBACK. The final linked-database
run passed with no committed fixtures. See [Forms & Requirements](../design/forms-requirements.md)
and `build/forms-authoring/STATUS.md` for UI access and test limits.


## Google membership form links (2026-11-09)

`migrations/20261109031007_google_membership_forms.sql` is deployed/history-recorded.
Apply it after the existing form-submission, private-storage and
`20261109014546_form_templates_and_process_names.sql` migrations in another environment.
Apply only this targeted migration; unrelated pending migrations are separate work.

It allows a validated `googleFormUrl` in the versioned schema only for organization
membership applications authored by that organization's President. An automatically
included required CONSENT field records the applicant's declaration. Existing
server validation rejects missing/false declarations and creates pending requests
only. The server copies the published link into application metadata; clients
cannot choose a different link, role or approved status. Direct mobile RPC/table
access remains revoked. No tables, Auth/email settings, Google API credentials or
Edge deployment are added. Google responses are reviewed manually, not imported.

`tests/google-membership-forms.sql` passes with the existing forms, membership,
private-document and template suites inside BEGIN/ROLLBACK; no fixtures remain.
See [Google membership forms](../design/google-membership-forms.md) and
`build/google-membership/STATUS.md` for the exact validation scope.
