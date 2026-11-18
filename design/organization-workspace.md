# Organization management workspace

Mode: Operate. Reference: `branding/organization-workspace-reference.png`, supplied
by the user on 2026-11-07. This extends the existing Kotlin/XML app and preserves
Student, Coordinator and authentication styling/workflows.

The existing guarded `AdminDashboardActivity` now has Home, Applications,
Documents, Officers and Messages tabs. Its avatar opens My Profile, Student Home,
organization switching and settings. Lavender glass, Poppins, campus artwork,
blue/violet actions, existing icons, scalable labels and 48dp targets are reused.
Content caps at 840dp and the floating dock at 520dp. Forms scroll above the keyboard.

| Screen | Functional data/actions |
| --- | --- |
| Home | Current organization/year/status, real application/file/signature/renewal totals, member/post/event tools |
| Applications | Membership records, status filters, name/school-ID/email search |
| Application Details | Submitted requirements/attachments, remarks, approve/reject/revision, private applicant notification |
| Documents | Search, own pending signatures, signed/archive filters, existing upload/folder tools |
| Renewal | Six existing requirements, upload progress, signature status, existing upload/submit route |
| Officers | Current academic-year officers, approved-member selection, position/term assignment/removal, change history |
| Sign Document | HTTPS PDF preview, pages/zoom, signer roster, authenticated signing, cancel/archive, local signed-copy export |
| Messages | Actual members group, restricted officers group, existing Coordinator/organization-manager group |
| My Profile | Saved identity/position, edit profile, Student Home, organization switching/settings/sign-out confirmation |

**Glass redesign (2026-11-18), now in every role.** The user-approved glassmorphism mockup (canvas "President
Workspace — Glassmorphism Redesign") was built for the President, then extended at the user's request to the
Student, Officer and Coordinator interfaces. `UniviaGlass` holds it:
- `CoordinatorKit.surface` maps GLASS/RAISED/RECESSED to FROST/FROST_RAISED/WELL (frosted panel, glass control,
  lavender-tinted input well) everywhere; `StudentBackdropDrawable` paints the same violet/blue/orange aura; Student
  glass panels use the same frost values (`student_glass_top/bottom`, `student_shadow`).
- Every dock (`UniviaGlass.dock`, used by Student, Officer, President and Coordinator navigation) keeps all labels; the
  selected tab rises 12dp as a white-ringed violet orb (`StudentGlassNavigation.raisedSelection`; the tablet rail keeps
  it in line). The dock's holder no longer clips the orb, and tool screens paint the aura behind the dock.
- `CoordinatorKit.tool` is the glass tool card with a glossy icon (Student, Officer, Coordinator and President Homes).
- The shared greeting card (`StudentCampusCard`: date, greeting, summary, campus photo on the right) is deliberately
  unchanged and is used in every role, including the President (user request).
- President only: the profile photo at the top right of each dock page (other roles have a Profile tab), the
  "President · CSG ▾" role chip, and captions on its Home tool cards.
- Files (`UniviaGlass.files`), Activities (`UniviaGlass.events`) and the folder-name dialog field were restyled for
  every role; the Files + button sits above any role's dock.

Nothing blurs per frame; drawables are cached per size. Checked on the realme RMX2180 (2026-11-18, an account that is
both President of CSG and a Student, data kept): all five President tabs, the role-switch dropdown, profile photo →
My profile, Assign officer, Files (+ above the dock, the New folder dialog), Activities, and all five Student tabs.
Debug build and 199/199 unit tests pass. Not exercised on a device: the Officer and Coordinator interfaces (this
account has neither role), tablet rail, large text, and screens that need pending records.

Activities permission (2026-11-18): "Add event" used the legacy `users.role == "admin"` field, which Presidents no
longer have, so they could not create events. `EventsActivity` now uses `accountAccess()`: the organization's
President creates and deletes events; the Coordinator can view and delete. This matches the server rule for event
writes (`bbco_private.manages`). Checked on the realme: the round + appears for the President and opens Create Event
(nothing saved). Create Event is on the aura; its two "glow" views had become solid navy blocks over the title
(`bg_admin_event_glow` is a soft violet oval again) and its header text block no longer clips the subtitle.

No reference records, counts, photos or unread badges are seeded. Loading, empty
and failure states remain distinct. Form drafts survive refresh and saved-state
restoration. Listeners start after current authorization, stop in the background
and discard stale callbacks. Mutations block duplicate taps and confirm decisions.

## Access

Sign in normally. Assigned managers open **Profile → Settings → Password & Security
→ Manage Organization**, then select their organization. A Coordinator assigns
the manager through Organizations → Organization Details → Manage President Access.
Since 2026-11-13, students request new organizations (Requests → New organization) and the
Coordinator approves or rejects them; approval creates the organization and assigns the requester
as President through the audited President-access command.
`organizations.adminUid` is authoritative. Officer positions, client roles,
metadata and navigation extras grant no manager/Coordinator privilege. This task
creates no production accounts, organizations, memberships or manager assignments.

The scoped repository reuses memberships, organizationDocuments,
renewalRequirements and organizationRenewals. Authorized applicant profiles
supply names/photos/school IDs; membership `studentId` remains the account UID.
The `org_workflow` API binds a verified Supabase Auth actor and server time.
Service-only SQL handles review/revision, officer history and signature records.
Generic writes cannot forge signing/archival/history fields. Applicant forms cannot preselect officer roles or invent staff review fields; corrected forms can be resubmitted through the existing commit API. Existing onboarding
and RLS protections remain, with no privileged Android key or duplicate tables.

## Signatures and communication

Managers/Coordinators request signatures on uploaded PDFs. The current manager
is required; approved current officers and optionally the Coordinator can be
selected. Requests bind the original URL, signer account, position and term.
Originals cannot silently change after a request. Upload a new version to change
the content or roster. Cancellation/archive retain the record and signature history.

The server checks signer identity, current role/term, request ID, PNG limits and
page number. These account signatures are application attestations, **not certified
digital signatures**. The separate Save Signed Copy action flattens the current
user's drawing onto the selected page of a local PDF; it does not certify the
original. Files retain the existing Cloudinary link/storage behavior; protected
database reads do not make previously public storage URLs private.

Requested officers find **Documents to Sign** in Settings → Password & Security, or
open their in-app request notification. Current officers open Officers Chat from
Organization Details. Server checks enforce membership/term on every room read/write;
removal revokes signing and room access. Coordinator renewal review shows actual
signer states. Renewal submission needs all six files and requested organization
signatures; approval requires all requested signatures, including the Coordinator.
Optional signature alerts respect application-update preferences.

Message Applicant sends remarks to the student's private notifications. Group
conversations remain the project's messaging model; no fake direct conversations,
presence, read receipts or external email sender are introduced.

## Deployment and checks

Migrations `20261107101128_organization_workspace_workflow.sql` and
`20261107111327_protect_officer_application_fields.sql`, plus updated
`bbco-data` were deployed to the linked project on 2026-11-07. The migration
reuses the existing JSON document store and preserves data/settings.
`supabase/tests/organization-workspace.sql` checks authorization, review/revision,
resubmission, officer history, private rooms, stale/revoked/expired-term signers,
immutable originals, cancellation/archive and full manager/officer/Coordinator
signing inside a rolled-back transaction. No fixtures/notifications are committed.

JVM tests cover signatures, filters and academic terms. Native production-renderer
fixtures cover 360×800, 320×640, 200% text and 800×1280 layouts on one real phone;
these are simulated configurations, not separate tablet hardware. Native tests
exercise actions, errors, search, drafts and Student denial of staff access.
Exact final results/captures: `build/organization-workspace/STATUS.md`.

Live manager reviews, uploads and multi-account conversations require a real
assigned organization and consenting test accounts; those flows are not claimed
as live phone tests. No certified-signature infrastructure is configured.

For another environment, apply both new migrations after the onboarding migrations,
deploy `bbco-data` with gateway JWT checking disabled (its handler verifies native
Auth itself), then assign a legitimate manager through Coordinator tools. Retain
server secrets. No Auth email-template change is required for this workspace.
