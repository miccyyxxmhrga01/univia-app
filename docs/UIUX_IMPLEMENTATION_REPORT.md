# UNIVIA UI/UX implementation and validation

Date: 8 November 2026. Native Android; no numerical design score assigned.

## Outcome and scope

Implemented the Critical approval-policy fix and the main High-severity form, profile, draft, document and accessibility improvements. Kept the existing Activity/Fragment architecture, database adapter, navigation destinations, role model, lavender glass surfaces, Poppins typography and neumorphic controls.

**41 source/configuration/test files changed, plus this report: 42 files total.** Changes are measured against the snapshot taken at the start of implementation, preserving the existing working tree. No production migration, real application submission, message, profile update or signature attestation was performed. Debug and test APKs were installed on the connected phone for isolated checks.

This handoff does not claim that every audit finding is closed or that UNIVIA meets WCAG 2.2 AA.

## Implemented priorities

| Audit issue | Result | Validation boundary |
|---|---|---|
| F01 Critical: approval settings ignored | Server reviews use the submitted version's immutable policy. President approval requiring a Coordinator keeps membership pending. Coordinator Requests exposes the handoff and final decision. Disabled revisions and generic-write bypasses are blocked. Legacy Members review uses the same command. | Local SQL actor, policy, immutable-version, stale-decision and bypass tests pass. Authenticated UI journey still needs staging validation. |
| F02 High: configured campus requirements unused | Existing registration/renewal destinations open the active configured form. Shared rendering collects answers/files; server validates version, window and requirements. Review and progress use the submitted schema. Optional documents no longer force six uploads. Legacy fallback remains where no active configured process exists. | Local registration, renewal, revision/resubmission and approval commands pass. JVM covers zero/two/seven requirements and legacy six. Real uploads and the document-folder copy transaction remain untested live. |
| F03 High: false-success staff editor | Compatibility route opens the existing persisted account-profile editor and carries workspace context. | Build/source route checked; no real profile edited. |
| F04 High: lost form/signing state | Retain raw answers, notes, picked URIs, uploaded references, pending requirement, editor/schema/preview/history, signing page/tab/remarks/strokes and active workspace cursor. Reload revalidates the latest version while retaining answers keyed by field ID. | Raw-input, drawing and tab fixtures pass. Full authenticated Activity/process-death recovery with storage providers remains unvalidated. |
| F05 High: chat draft cleared early | Clear only after persistence succeeds and only when the composer still matches the sent text. Preserve failed drafts; block duplicate send taps. | Build/source inspection; network failure not injected on device. |
| F06 High: incomplete legacy review | Load answer snapshots and feedback before enabling review; explain Coordinator handoff; require rejection reason through shared review command. | Backend review tests pass; live legacy dialog not exercised. |
| F07 High: non-PDF signing failure | Known Office/image/text files cannot receive signature requests. Open Original remains available. Legacy extensionless records retain their preview path; the PDF preview must load before signing. | Local PNG rejection and JVM format/legacy compatibility cases pass. |
| F08 High: image-only reading/raster export | Add selectable extracted page text. Append signature images to the PDF instead of rasterizing pages. Preserve original bytes and recheck the source URL before export. | Native tests preserve searchable text, page count, rotation, title and original bytes; selected-page pixel test passes. Scans still need text alternatives; no OCR or tagged-PDF compliance claim. |
| F09 High: registration progress contrast | Use existing darker login-secondary ink for caption/upcoming labels. | Source/token check and build; complete rendered contrast measurements not performed. |
| F10 High: labels/targets/validation | Named 48dp event Back action; named Create Event action; linked form labels, required/optional text, meaningful choice/consent names, selected date/dropdown names, inline errors, focus recovery and live file status. | Native label/target/error/focus fixtures pass. TalkBack and full switch/keyboard testing unperformed. |
| F11 High: ambiguous renewal decision | Separate Approve, Request Revision and Reject. Confirm approval, require corrections, enforce revision policy and reject stale decisions after approval. | Native review layout and local revision/approval/stale-decision tests pass; live archive transaction untested. |

Also addressed F12 through multi-signature PDF export, part of F14 through the existing 12sp metadata minimum and 14sp primary action text, F17 through accurate version/publication copy, and F21 through the implemented venue field with legacy location fallback. Renamed the Coordinator page to Officer Documents to reflect what it reviews.

## Shared design system

- Reused `ui_text_metadata`, Poppins, existing palette, glass surfaces and neumorphic controls.
- Reused `CoordinatorUi` native roles, focus/ripple treatment and 48dp controls in shared student/form components.
- Reused the form schema/renderer and server-made answer snapshots; shared application detail rendering between President and Coordinator.
- Kept authorization server-side. UI state and policy wording do not grant membership.
- Added PDFBox Android 2.0.27.0 for PDF append/text extraction, initialized once in the Application. See [upstream documentation](https://github.com/TomRoush/PdfBox-Android). It adds a dependency and does not provide OCR or cryptographic PDF certification.

## Verification

| Check | Final result | Scope |
|---|---|---|
| `:app:assembleDebug` | Pass | Debug app compiles/packages. |
| `:app:assembleDebugAndroidTest` | Pass | Native test APK compiles/packages. |
| `:app:testDebugUnitTest` | **151 passed; 0 failures/errors** | Existing regressions plus new requirement, queue, numeric draft and format cases. |
| `:app:lintDebug` | Pass; **0 errors, 1,791 warnings** | Warnings remain. This is neither a clean lint result nor accessibility certification. |
| Final APK instrumentation | **23 passed** | WorkflowUxTest 5; CoordinatorWorkspaceUiTest 4; OrganizationWorkspaceUiTest 2; OfficerWorkspaceUiTest 5; UiRefinementTest 7. |
| Applicable local SQL suites | **6 passed** | UI/UX integrity, form submissions, forms/requirements, organization workspace, officer workspace, registration/onboarding; BEGIN/ROLLBACK fixtures. |
| Older SQL fixtures | **5 fail on both baseline and changed schemas** | account-access, account-access-multi-org, database, email-verification and univia-catalog fixtures conflict with later onboarding guards. They are not reported as passing. |

The new SQL suite exercises coordinator handoff, immutable policy after republishing, prohibited revisions, unauthorized review, forged stages, generic bypasses, campus registration, stale/missing answers, renewal manager authorization, optional documents, actual approval commits, revision/resubmission, active signature protection, unchanged-file signing preservation, cancelled-file history archiving, stale review rejection and known non-PDF signing. Fixture application records are rolled back.

Device: realme RMX2180, Android 11/API 30, 720 x 1600 pixels at density 2. Native fixtures render 320 x 640dp, 360 x 800dp and 800 x 1280dp layouts, including 200% text. These are configured renders on one physical phone, not separate tablet hardware or multiple physical display densities. Portrait was exercised; real landscape/rotation and Android 15 edge-to-edge behavior were not verified.

Inspected rendered manager application detail at 200% text, compact Coordinator Requests and Officer review flow. They retain the established identity. Large-text wrapping and readable status labels are present in these fixtures; no claim is made that every screen received visual or user acceptance testing.

An initial refinement assertion targeted hidden compatibility chips. Updated it to the current named Filter action and actual size/label/layout contract. All seven refinement checks pass. Initial SQL ambiguities and test-copy mismatches were corrected before final passing runs.

Reproduce the build:

```powershell
$env:JAVA_HOME = 'C:/Program Files/Android/Android Studio/jbr'
$env:GRADLE_USER_HOME = 'C:/Users/caybi/.gradle'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest --offline --console=plain
```

Instrumentation used `adb shell am instrument -w -e class` with the five classes above and `com.example.kayara.test/androidx.test.runner.AndroidJUnitRunner`. SQL verification used isolated PostgreSQL 18 databases, minimal Auth/Storage schema stubs, existing migrations and rollback fixtures. It does not validate Supabase GoTrue, Storage, Edge Function transport or production schema drift.

## Every modified file

Line links point to a relevant implementation location. Fixture checks are distinguished from live authenticated workflow tests.

| File | Issue resolved / change | Verification result |
|---|---|---|
| [app/src/test/java/com/example/kayara/FormsModelTest.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/test/java/com/example/kayara/FormsModelTest.kt:111>) | Required-answer copy expectations updated for inline validation. | 151 JVM tests pass. |
| [app/src/main/res/layout/activity_events.xml](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/res/layout/activity_events.xml:23>) | F10: 48dp named Back control and named Create Event action. | Native target/label fixture passes; real event creation not submitted. |
| [app/src/main/java/com/example/kayara/AdminSignUpActivity.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/AdminSignUpActivity.kt:80>) | F02: Route to the active published campus registration form, retaining the legacy fallback. | Build passes; campus command tested locally; authenticated route not exercised. |
| [app/src/main/java/com/example/kayara/ApplicantDetailsDialog.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/ApplicantDetailsDialog.kt:182>) | F06: Load answer snapshots and review feedback; wait for loaded answers before allowing review; show coordinator handoff. | Build/source review; live legacy dialog not exercised. |
| [app/src/main/java/com/example/kayara/ChatActivity.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/ChatActivity.kt:568>) | F05: Keep composer text until send succeeds; preserve failed drafts and prevent duplicate send taps. | Build/source review; network failure not injected on device. |
| [app/src/main/java/com/example/kayara/CoordinatorDocumentActivity.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/CoordinatorDocumentActivity.kt:57>) | F04/F07/F08/F12: Restore page/tab/remarks, offer extracted page text, export recorded signatures, recheck current source URL before saving. | PDF/widget fixtures pass; authenticated download, SAF save and attestation not exercised. |
| [app/src/main/java/com/example/kayara/CoordinatorDocumentUi.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/CoordinatorDocumentUi.kt:44>) | F04/F08: Keep signing context on restore; add Read This Page as Text; clarify export behavior. | Native restored-tab and role-layout fixtures pass. |
| [app/src/main/java/com/example/kayara/CoordinatorDocumentViews.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/CoordinatorDocumentViews.kt:16>) | F04: Save and restore normalized signature strokes through view hierarchy state. | Native restoration compares drawing pixels and verifies Clear. |
| [app/src/main/java/com/example/kayara/CoordinatorModel.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/CoordinatorModel.kt:31>) | F01/F02: Add coordinator membership queue and version-specific renewal requirement parsing; exclude archived packet history. | JVM cases cover zero/two/seven requirements, legacy six, and queued membership. |
| [app/src/main/java/com/example/kayara/CoordinatorPdfExport.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/CoordinatorPdfExport.kt:12>) | F08/F12: Append signature images to the PDF, support multiple marks/pages and rotated crop geometry, expose page text extraction. | Native tests preserve searchable text, pages, rotation, title and source bytes; selected-page pixel check passes. |
| [app/src/main/java/com/example/kayara/CoordinatorReviewUi.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/CoordinatorReviewUi.kt:48>) | F11/F02: Separate Approve, Reject and Request Revision; show configurable progress totals. | Native compact/large-text/tablet review fixtures pass. |
| [app/src/main/java/com/example/kayara/CoordinatorScreens.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/CoordinatorScreens.kt:30>) | F01: Render membership handoff details and decisions in Requests; clarify Officer Documents label. | Native workspace/action fixtures and local decision commands pass; authenticated membership screen not exercised. |
| [app/src/main/java/com/example/kayara/CoordinatorUi.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/CoordinatorUi.kt:43>) | F10/F14: Use the existing 12sp metadata token as a minimum and 14sp primary action text. | Native role layouts, control roles and focus/feedback fixtures pass. |
| [app/src/main/java/com/example/kayara/CoordinatorWorkspaceFragment.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/CoordinatorWorkspaceFragment.kt:22>) | F01/F04: Add Membership filter/count, preserve remarks, keyboard focus and cursor across refresh/recreation. | Build and workspace fixtures; authenticated recreation not exercised. |
| [app/src/main/java/com/example/kayara/EditStudentProfileActivity.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/EditStudentProfileActivity.kt:8>) | F03: Replace false-success stub with the existing persisted account-profile editor. | Build/source route verified; no live profile update performed. |
| [app/src/main/java/com/example/kayara/FormRenderer.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/FormRenderer.kt:28>) | F04/F10: Preserve raw drafts, link labels, name choice/consent controls, announce file status, show inline errors and reject non-finite numbers. | JVM validation plus native raw-input, label, inline-error and focus fixtures pass. |
| [app/src/main/java/com/example/kayara/FormsActivity.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/FormsActivity.kt:82>) | F04/F17: Restore editor/schema/preview/version history and pending definition load; correct publication copy about unsent drafts. | Build and shared schema tests pass; full authenticated editor recreation not exercised. |
| [app/src/main/java/com/example/kayara/FormSubmissionActivity.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/FormSubmissionActivity.kt:84>) | F02/F04/F10: Shared campus/membership submissions; retain answers, notes, picked URIs and uploaded references; preserve draft on reload; show upload status. | Native renderer and local campus/membership command tests pass; actual uploads and picker recreation not exercised. |
| [app/src/main/java/com/example/kayara/MembersFragment.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/MembersFragment.kt:1611>) | F01/F06: Replace duplicate direct review writes with the shared authorized command and required rejection reason. | Local server review/permission regressions pass; live legacy review dialog not exercised. |
| [app/src/main/java/com/example/kayara/NotificationsFragment.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/NotificationsFragment.kt:186>) | F01/F02: Read Coordinator workflow notifications and route membership/registration/document notices to their actual detail screens. | Build/source mapping verified; live inbox delivery not exercised. |
| [app/src/main/java/com/example/kayara/OrganizationWorkspaceFragment.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/OrganizationWorkspaceFragment.kt:59>) | F04: Keep the active remarks/assignment input and cursor across data refresh. | Native organization draft/action fixture passes. |
| [app/src/main/java/com/example/kayara/OrganizationWorkspaceModel.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/OrganizationWorkspaceModel.kt:17>) | F07: Detect known non-PDF formats while retaining legacy nameless-file access. | JVM cases cover DOCX, PNG URL, PDF and legacy extensionless records. |
| [app/src/main/java/com/example/kayara/OrganizationWorkspaceNavigation.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/OrganizationWorkspaceNavigation.kt:19>) | F03: Keep organization navigation context on the real persisted profile editor. | Native role navigation fixtures pass; authenticated profile round trip not exercised. |
| [app/src/main/java/com/example/kayara/OrganizationWorkspaceScreens.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/OrganizationWorkspaceScreens.kt:88>) | F01/F02/F10: Explain coordinator handoff, honor revision setting, reuse detail rendering, label inputs, render submitted renewal requirements and feedback. | Native organization fixtures and local policy/renewal commands pass. |
| [app/src/main/java/com/example/kayara/RegistrationProgressView.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/RegistrationProgressView.kt:23>) | F09: Use the existing darker login-secondary ink for progress caption and upcoming step labels. | Build/source token check; no full contrast or TalkBack compliance claim. |
| [app/src/main/java/com/example/kayara/RenewalRequestActivity.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/RenewalRequestActivity.kt:177>) | F02: Open the configured campus renewal form through the existing destination, retaining legacy fallback. | Build and local renewal submission tests pass; live destination/upload not exercised. |
| [app/src/main/java/com/example/kayara/RenewalReviewActivity.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/RenewalReviewActivity.kt:96>) | F02/F04/F11: Read submitted schema, restore remarks, separate revision, confirm approval, ignore archived packet files and count configured documents. | Native review fixtures and local revision/approval commands pass; folder-copy UI transaction not exercised live. |
| [app/src/main/java/com/example/kayara/StudentApplicationRecords.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/StudentApplicationRecords.kt:6>) | F01: Label the coordinator handoff while keeping the request in Pending. | JVM queue/filter/label tests pass. |
| [app/src/main/java/com/example/kayara/StudentApplicationsFragment.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/StudentApplicationsFragment.kt:63>) | F01: Read approvalStage into application tracking records. | Build and model tests pass; live student tracking not exercised. |
| [app/src/main/java/com/example/kayara/StudentOrganizationDetailsFragment.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/StudentOrganizationDetailsFragment.kt:66>) | F21: Read the implemented event venue field, with legacy location fallback. | Build/source mapping verified; live event not created. |
| [app/src/main/java/com/example/kayara/StudentShowcaseUi.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/StudentShowcaseUi.kt:17>) | F10/F14: Apply metadata token minimum and shared native interaction roles/focus/ripple to reusable rows and organization chips. | Native student/layout/feedback fixtures pass. |
| [app/src/main/java/com/example/kayara/SuperAdminApplicationReviewFragment.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/SuperAdminApplicationReviewFragment.kt:343>) | F02/F06: Render the submitted registration schema, answer summary and configured attachments instead of fixed five slots for configured requests. | Build/source review and local registration persistence tests; authenticated reviewer not exercised. |
| [app/src/main/java/com/example/kayara/SuperAdminDashboard.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/SuperAdminDashboard.kt:100>) | F01: Add coordinator membership details/decision confirmation and queue badges; guard secure attachment launch failures. | Native workspace actions and local role/decision tests pass; live decision UI not exercised. |
| [app/src/main/java/com/example/kayara/UniviaApplication.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/java/com/example/kayara/UniviaApplication.kt:11>) | F08: Initialize PDFBox resource loader once in the existing Application. | App launches in native PDF tests. |
| [app/src/androidTest/java/com/example/kayara/UiRefinementTest.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/androidTest/java/com/example/kayara/UiRefinementTest.kt:133>) | Update stale directory assertion to the current named Filter action; retain actual target-size/label/layout checks. | Seven native refinement tests pass; no assertion against hidden compatibility chips. |
| [app/build.gradle.kts](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/build.gradle.kts:126>) | F08: Add PDFBox Android for structural PDF append and text extraction. | Debug app/test APKs assemble; native PDF regressions pass. |
| [app/src/test/java/com/example/kayara/WorkflowUiModelTest.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/test/java/com/example/kayara/WorkflowUiModelTest.kt:6>) | Add configured requirement, coordinator status, raw numeric draft and format-compatibility regressions. | Four new JVM tests pass within the 151-test suite. |
| [app/src/main/res/values/ui_workflow_strings.xml](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/main/res/values/ui_workflow_strings.xml:2>) | Add Create Event accessible name and stable workflow view IDs. | Android resources compile; event/restore fixtures pass. |
| [app/src/androidTest/java/com/example/kayara/WorkflowUxTest.kt](<C:/Users/caybi/AndroidStudioProjects/Univia App/app/src/androidTest/java/com/example/kayara/WorkflowUxTest.kt:29>) | Add isolated native form labels/errors/drafts, stroke restoration, PDF preservation, restored signing tab and event target tests. | Five new native tests pass. |
| [supabase/migrations/20261108050738_uiux_workflow_integrity.sql](<C:/Users/caybi/AndroidStudioProjects/Univia App/supabase/migrations/20261108050738_uiux_workflow_integrity.sql:2>) | F01/F02/F07/F11: Enforce submitted policy, coordinator handoff and revision eligibility; validate configured campus submissions; preserve packet history; reject stale renewal decisions and known non-PDF signing. | Six applicable local SQL suites pass; service-only grants checked; migration not deployed. |
| [supabase/tests/uiux-workflow-integrity.sql](<C:/Users/caybi/AndroidStudioProjects/Univia App/supabase/tests/uiux-workflow-integrity.sql:2>) | Add actor/permission, immutable policy, coordinator, campus form, stale version, optional document, revision/resubmission, archive/history and signing regressions. | Rollback-only suite passes; no application fixture rows committed. |
| [docs/UIUX_IMPLEMENTATION_REPORT.md](UIUX_IMPLEMENTATION_REPORT.md) | Implementation handoff, file inventory, results and remaining validation. | Inventory checked against baseline: 41 source/config/test files plus this report. |

## Deployment and release validation

1. Review/apply `20261108050738_uiux_workflow_integrity.sql` on staging before releasing this app. Publishing the APK alone does not enforce the server approval policy. No production deployment was attempted.
2. With staging test accounts, exercise Student submission/resubmission/tracking; President review; Coordinator decision; officer review/signing; configured registration/renewal; PDF download/export; notification deep links; and the existing renewal document-folder copy.
3. Validate staff profile persistence, failed chat sends, interrupted uploads, picker return after recreation and authenticated form-authoring recovery. Open modal editor drafts and upload-job continuation are not covered by the restoration tests.
4. Run TalkBack, switch/keyboard navigation, contrast measurements on photographic glass, reduced-motion, system bars/IME and real multi-device/large-text testing. No WCAG compliance claim follows from these fixture checks.

## Remaining audit work

The broader information architecture changes (F13), tablet/landscape adaptation (F15), wider loading/error/retry feedback including signup (F16), password-reset policy alignment (F18), remaining imperative UI duplication/hardcoded copy (F19), explicit officer-document classification metadata (F20), garbled legacy resource copy (F22) and dormant prototypes (F23) are not represented as completed. Related smaller changes above do not close those entire categories. Existing working screens were not broadly redesigned.

The changes are ready for targeted staging usability and release validation. Production readiness still depends on deploying the migration and validating the authenticated workflows/accessibility checks above.

## Evidence

Local artifacts are under `build/uiux-implementation/`: `baseline.json`, `changed-files.json`, `implementation.diff`, `completion-build.log`, `device-tests-verified.log`, `bootstrap-verified.log`, `test-*.sql.log` and baseline SQL comparison logs. Android build reports are under `app/build/reports/`.

Inspected images in the same implementation directory: `manager-application-large-text.png`, `coordinator-requests-small.png`, `officer-review.png`.
