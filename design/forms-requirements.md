# Forms & Requirements

Authorized users configure application forms and document requirements in the app
instead of in source code. Decisions confirmed by the user on 2026-11-08:

- The Coordinator configures campus requirements (registration, renewal, official
  submissions) in the app. There is no fixed institutional list.
- Organization Presidents assign officers; no Coordinator validation step.
- Signatories sign independently, in any order, with drawn signatures only.

## Ownership

| Scope | Process types | Editor | Viewers |
| --- | --- | --- | --- |
| Campus | Organization Registration, Organization Renewal, Official Document Submission, Other | Coordinator | Everyone sees the active published version |
| Organization | Membership Application, Officer Application, Other | That organization's President (`organizations.adminUid`) | Coordinator (read-only oversight); applicants see the active published version |

## Lifecycle

Draft → Publish (creates immutable version N, status Active) → Deactivate / Activate →
Archive / Restore. Editing a published form changes only its draft; applicants keep
the current version until the next publish. Only one form per process type and owner
can be active (custom forms excepted). Process type is fixed after the first publish.
Stale saves from another device are rejected.

## Form contents

- Questions: short answer, paragraph, number (min/max), date, dropdown, multiple choice,
  checkboxes, acknowledgment; each required or optional with optional help text.
- Document requirements: title, description, required, accepted formats (PDF, DOC,
  DOCX, XLS, XLSX, PPT, PPTX, JPG, PNG, TXT) and required signatory positions.
- Settings: opening date, deadline, revision requests allowed, and (organization forms)
  Coordinator approval after the President.

## Implementation

- Database: `supabase/migrations/20261107151000_forms_and_requirements.sql` adds
  `bbco_private.process_definitions`, immutable `process_versions` and append-only
  `audit_log`, plus the service-only `public.bbco_process` RPC. Version 1 of the campus
  renewal is seeded from the six existing requirements.
- API: `bbco-data` accepts the `process` action with the verified actor.
- Android: `FormsActivity` (list, builder, preview, versions), `FormRenderer`
  (applicant view, reused for filling forms next), `FormsModel` (schema and rules
  mirroring server validation). Entry points: Coordinator Home Quick Actions and
  Organizations page; President Applications tab.
- Tests: `supabase/tests/forms-requirements.sql`, `FormsModelTest`, `handler.test.ts`.

## Deployment

Deployed to the linked project on 2026-11-08 with the user's approval: the migration
was applied alone in one transaction with its migration-history row (the obsolete
`20261103011247_email_otp` remains intentionally unapplied, so do not use `db push`),
and `bbco-data` was redeployed with gateway JWT checking off. Before that, the migration
plus `supabase/tests/forms-requirements.sql` passed against the live database inside
BEGIN/ROLLBACK. Afterwards, read-only checks confirmed the history row, RLS, service-only
RPC privileges, the seeded renewal version 1 (six documents) and no test rows; the
function returns 401 for unauthenticated `process` calls; all 16 smoke checks pass.
Phone UI checks still require a connected device and a rebuilt APK.

## Membership submissions

`20261107173000_form_submissions.sql` adds `membership_form` and `submit_membership` to
`bbco_process`. When an organization has an active membership form, Join opens
`FormSubmissionActivity`; organizations without one keep the existing join dialog.

- The server validates every answer (type, options, limits, required, consent) and every
  file (requirement, accepted extension, upload-service URL), the opening date and
  deadline (Asia/Manila), and all existing membership rules (recruitment open, member
  limit, three-organization limit, revision resubmission).
- The membership record stores raw `answers`, a reviewer-readable `answerSummary`, the
  canonical `submittedDocuments` and `form` {definitionId, version, title}. Publishing a
  new version never changes existing submissions.
- Generic writes cannot create a student application for an organization with an active
  form, and nobody can alter `answers`, `answerSummary` or `form` outside the command.
- Revisions reopen the form with the previous answers, note and files (kept per
  requirement unless replaced) and show the President's requested changes.
- The President's application details show the answers and the form version.
- Tests: `supabase/tests/form-submissions.sql`, `FormsModelTest`.

Deployed on 2026-11-08 with the user's approval, alone and with its migration-history
row, after a passing live BEGIN/ROLLBACK run of both forms test files. Read-only checks
confirmed the commands, write rules, service-only RPC privileges and no test rows; the
unauthenticated `membership_form` probe returns 401 and all 16 smoke checks pass. No
organization had an active membership form at deployment time. Install the updated APK
before Presidents publish membership forms: older apps cannot submit to organizations
whose form is active.

## Campus submissions (separate work)

Registration and renewal submissions (`campus_form` / `submit_campus`) are being added
in `20261108050738_uiux_workflow_integrity.sql`, which builds on the migrations above.
It was not part of this deployment. Before it is applied, note that the seeded campus
renewal form is already active, so its generic-write rule would route renewal packets
through the new submission path.

## Private documents (2026-11-08)

`20261108045000_private_documents.sql` adds the private `univia-documents` bucket (25 MB,
the ten accepted formats, no mobile storage policies) and `bbco_storage`. Membership form
files now upload through a signed upload link and are stored as
`storage://univia-documents/membership/<org>/<uid>/<uuid>.<ext>` references. Opening one
requests a five-minute signed link; only the uploader, that organization's President and
the Coordinator are authorized, based on the issued-path record rather than any record that
mentions the path. Submissions accept a private reference only when the applicant owns it
for that organization. `PrivateFiles` (Android) handles upload and opening; `openUrl` and
the President's attachment view use it, and older Cloudinary links still open directly.

Deployed after a passing live BEGIN/ROLLBACK run of `supabase/tests/private-documents.sql`
with all earlier suites; read-only checks, a private public-URL probe (400), an empty
anonymous listing and 16 smoke checks passed. The first real upload and download on a
signed-in phone is the remaining end-to-end check. Organization documents, renewal files
and registration attachments still use Cloudinary.

## Device check (2026-11-08, Realme RMX2180, Android 11)

The current build was installed with `adb install -r`, preserving the signed-in session;
normal launch opened the Student Dashboard with no crashes. `FormRendererUiTest` (2/2) and
the drawn-only signing test passed. The officer, organization and Coordinator workspace
render tests still fail only their "navigation labels must fit" checks, after the shared
navigation and dock layouts were changed at 14:37 by separate, unfinished navigation work
(`UniviaNavigation.kt`, `view_*_navigation.xml`); the forms, access and storage changes do
not touch navigation.


## Coordinator create/upload choice and typed process names (2026-11-09)

Forms & Requirements now offers **Create New Form** and **Upload Documents**.
Upload Documents starts a versioned package of blank templates/reference files;
completed documents remain in their existing submission/review workflows. The same
builder can add questions and required submissions when needed. No published
institutional requirements or production forms were changed by this update.

Process Type is a native editable autocomplete field. It suggests the existing
scope's process types and saved process names. Renewal and Org Registration map to
the existing campus workflows; other names use the custom-form kind. Process labels
and reference-file lists are part of the immutable published schema. The existing
rule fixing the process kind after first publication remains.

Coordinators may upload up to ten reference files per form, using the existing
accepted formats and private 25 MB-per-file bucket. Uploads stay private until an
active version references them. Readers see the current published snapshot, never
the author's draft. Replacing/deactivating a publication blocks new download links
for files it no longer shares; already issued links expire after five minutes.
Removing a file from a draft preserves historical versions and storage objects.

Organization managers open **Applications ? Campus Forms & Documents** to view
published campus forms and open/download their templates. They cannot edit campus
forms or upload campus templates. Existing organization-owned builders remain.

Migration `20261109014546_form_templates_and_process_names.sql` was applied alone
and recorded on the linked project. Existing process/storage RPC authorization,
private bucket, versioning and upload gateway are reused. No new table, dependency,
Auth/email setting, service key in Android or Edge redeployment was needed. Other
pending migrations were left untouched.

Final checks: 153 JVM tests, 5 native form tests, 17 gateway tests and 20 live
read-only API checks passed; debug/test APKs assemble and lint has zero errors.
Forms/private-storage/template SQL suites passed before and after deployment inside
BEGIN/ROLLBACK, with zero committed fixtures. Native component captures cover
360?800, 320?640 and 200% text on the connected Android 11 phone; they are isolated
renderer evidence, not a complete live Coordinator file-picker/upload journey.
Logs and exact scope: `build/forms-authoring/STATUS.md`.


The signed-in Coordinator phone also confirmed the live create/upload choices,
?Ren? ? Organization Renewal suggestions and selection, document-picker launch,
cancellation and local draft discard without saving/publishing. The final upload
entry uses the normal document row rather than the destructive button style.
Actual file transfer/publication remains unverified. Live UI captures are included
under `build/forms-authoring/captures/`.


## Organization Google Forms (2026-11-09)

Presidents can choose Add Google Form for membership applications, create/manage
the questionnaire in their own Google account, and attach its published responder
link. Students complete it externally, then return to send a pending UNIVIA request
with a required self-reported confirmation. Presidents check Google responses
before approving. The server protects ownership, confirmation requirements and the
version-pinned link. Native questions/requirements and campus templates remain.
See [Google membership forms](google-membership-forms.md) for setup and test limits.
