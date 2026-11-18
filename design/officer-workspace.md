# Officer workspace

Mode: Operate. The user supplied `branding/officer-workspace-reference.png` on
2026-11-07. This is an ordinary native Kotlin/XML extension of the approved UNIVIA
campus-glass interface. [PRODUCT.md](../PRODUCT.md), [DESIGN.md](../DESIGN.md) and
existing native resources remain authoritative; this scope adds no visual world
or token system. Direction contract: `build/officer-workspace/BRIEF.md`.

## Screens and navigation

The five destinations are **Home, Tasks, Documents, Messages and Profile**.
Detail pages retain the relevant destination and use Android Back.

| Screen | Working contents and actions |
| --- | --- |
| Home | Campus greeting, current organization/position/term, actual task totals, pending assignments and document history |
| My Tasks | Search and All / To Sign / For Review / Done filters |
| Task Details | Actual document, description, organization, academic year, assigned position, optional due date, review remarks and document/flow entry points |
| Documents | Organization files, search, All / Renewal / Activity / Reports filters and document history |
| Document History | The account's assignment, signature and review events; All / Signed / Reviewed / Rejected filters |
| Review & Sign | Separate Document preview and Signature Flow tabs; actual reviews, signer roster, decisions and status |
| Sign Document | Drawn signature only (no typed or uploaded signatures), selected page, clear, account attestation and local signed-copy export; signers sign in any order after the required reviews |
| Messages | Search and All / Officers / Members filters for actual Officers & Management and Organization Members groups |
| My Profile / App Settings | Saved identity, current assignment, profile editor, Student Home, organization switching, history and notification settings; Sign Out only in Settings |

No reference people, portraits, files, counts, dates or unread badges become
production records. Loading, unavailable assignment, empty results and failed
reads have distinct states; failed reads offer Retry.

## Visual and interaction contract

Reuse Poppins, campus photography, lavender glass, translucent white panels, fine
white rims, violet/blue actions, orange accents and existing native icons. The
phone uses a labeled glass dock. At widths of at least 600dp, the same five
destinations use a scrollable glass rail with reserved space beside content;
content remains bounded at 840dp. The phone dock caps at 520dp. Shared document
tools follow this workspace shell when opened from Officer routes.

Text scales with Android settings. Large-text rows stack whole-word role/status
badges; navigation may display Docs and Chat while retaining full spoken labels.
Custom actions keep at least 48dp targets, button/radio and selected-state
semantics, bounded ripple and visible focus. The document preview and signing
editor remain separate screens; changing a preview tab must not reveal the editor.

## Access and data

Use the existing common sign-in. An organization manager assigns an **approved
member** through **Officers → Assign Officer**, choosing a position and current
academic-year term. The assigned user opens **Profile → Settings → Password &
Security → Officer Workspace**, or **Organization Details → Open Officer
Workspace**. Multiple current organization assignments can be switched inside
the workspace. There is no separate Officer account or password.

Approved membership, officer position and current-term eligibility authorize
access. Profile role flags, public signup metadata and navigation extras grant
no Officer, Manager or Coordinator privilege. Stale/revoked assignments lose
document, signing and restricted-room access. The repository fetches current own
memberships, organizations and profile before observing the selected organization's
`organizationDocuments` and `renewalRequirements`. Reads do not use cached access
hints; listeners stop in the background and generation/UID checks discard stale
callbacks and data from a previous organization.

## Reviews, signatures and messages

Managers/Coordinators assign reviews and signatures to real current approved
officers, with optional description, due date and document category. An officer
can record only their own assigned review; rejection requires a reason. Their
required review must be completed before signing. Server checks bind the verified
UID, current role/position/term, request ID, original file and server time. Repeated
identical decisions are idempotent; recorded decisions and originals cannot be
silently replaced. Cancellation/archive preserve history; changed content or
rosters require a new document version. The six existing renewal requirements
remain unchanged.

Signatures are drawn only (by the user's decision on 2026-11-08); typed names and
uploaded images are not offered. The drawing produces a normalized 720×180 PNG.
Signers have no required order. **Sign Document** records a requested account
attestation. **Save Signed Copy** exports a separate flattened local PDF for the
selected page. These are authenticated application attestations, not certified
digital signatures. Existing Cloudinary public links retain their public-link
behavior; database authorization does not make those URLs private.

Messages disclose the actual group recipients. Officers & Management includes
authorized current officers, the manager and Coordinator; Organization Members
uses the existing members room. No fabricated direct conversations, presence or
read receipts are introduced. Existing notification routes open assigned files.

## Implementation and deployment

Under `app/src/main/java/com/example/kayara/`, the shell, model, repository,
navigation and renderers are `OfficerWorkspaceActivity.kt`,
`OfficerWorkspaceFragment.kt`, `OfficerWorkspaceModel.kt`,
`OfficerWorkspaceRepository.kt`, `OfficerWorkspaceNavigation.kt` and
`OfficerWorkspaceScreens.kt`. Shared tools are `DocumentAssignmentDialog.kt`,
`CoordinatorDocumentActivity.kt`, `CoordinatorDocumentUi.kt`,
`CoordinatorDocumentViews.kt`, `CoordinatorUi.kt` and `CoordinatorScreens.kt`.
Layouts are `activity_officer_workspace.xml` and `view_officer_navigation.xml`,
including `layout-w600dp/` variants; strings/IDs are in `values/officer_workspace.xml`.
Organization, notification and navigation integrations retain existing workflows.

The two Officer migrations are deployed on `cwruxuwcoxldpyseavbb`. They reuse the
existing JSON document store and service-only `bbco_org_workflow` RPC through the
authenticated `bbco-data` `org_workflow` action. No Edge deployment, duplicate
tables, Auth/email changes, new accounts or production assignments were needed.
Exact migration order and assignment instructions: [Supabase setup](../supabase/README.md#officer-workspace-setup).

## Verification and limits

Exact results and logs: `build/officer-workspace/STATUS.md`.

- Debug/test APK builds, 137 JVM tests and lint passed; lint retains 1,786 warnings
  and zero errors.
- The 16-test native regression matrix passed; all six Officer UI/access tests
  passed again after the final rail change. Live Student denial of Officer access
  passed. The phone was restored to its normal Student Dashboard.
- Production renderers produced 56 required captures of 14 states across 360×800,
  320×640, 360×800 at 200% text and 800×1280, plus two interaction captures in
  `build/officer-workspace/final-captures/`. All four contact sheets were checked:
  [.impeccable/review/officer](../.impeccable/review/officer/).
- The [fresh UI verdict](../.impeccable/review/officer/VERDICT.md) is ship at the
  reviewed scope: whole-word badges, reserved/selected rail, document/editor
  separation and custom interaction treatment resolved all four original findings.
- Thirteen Deno tests and 16 live API smoke checks passed. Deployed Officer and
  Manager SQL regression suites passed inside BEGIN/ROLLBACK; migration history
  and zero committed fixtures were verified.

The captures use isolated native fixtures on one Realme RMX2180 running Android
11/API 30. They omit system bars and simulate the four configurations; they do
not establish separate tablet-hardware or live assigned-Officer coverage. The
returning Student account has no actual organization/Officer assignment. Real
account upload, review, signing and multi-account chat journeys, full TalkBack
traversal, keyboard/system bars and separate tablet hardware remain unverified.
