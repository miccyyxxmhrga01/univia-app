# Organization Google Form membership applications

This extends the existing native Kotlin/XML form builder and keeps the current
UNIVIA visual system. The user confirmed a link-based flow: each President creates
their Google Form, attaches its published responder link, and reviews responses
before approving membership in UNIVIA.

## President setup

1. Open Organization Profile > Edit > Files for Applicants > Add file or Google Form,
   then choose Google Form. Upload file remains available in the same menu.
   Applications > Forms & Requirements is also available.
2. The Google Form choice opens the same membership editor directly. The organization's
   active membership form is reused, followed by its newest draft or inactive form;
   an empty Google Form draft is opened only when no reusable membership form exists.
   Existing questions and requirements are retained. Archived, campus and other
   organizations' forms are excluded. The existing Add Google Form action uses this
   same selection so it does not create a duplicate membership form.
3. Use Create or Manage Google Forms to create the questionnaire in the President's
   Google account. Configure the questions, required answers and uploads there.
   Include university email and Student ID so responses can be matched to applicants.
4. Publish the Google Form, configure who may respond, and copy the responder link.
   Paste that link into Published Google Form link and use Open Google Form to check
   it. Editor and response-edit links are rejected.
5. Save Draft, preview and publish the UNIVIA version. Only one active membership
   form per organization is allowed. Edit the current form or deactivate it before
   publishing a replacement; earlier applications retain their recorded version.

Google sharing instructions: https://support.google.com/docs/answer/2839588

## Student and review flow

Join Organization uses the existing published-membership-form route. The student
opens the organization's Google Form in the browser, completes it and returns to
UNIVIA. An unchecked required confirmation records the student's declaration.
Submitting creates only a pending membership request. Existing limits, deadlines,
private document uploads, revision rules and authorized approval still apply.
Additional existing UNIVIA questions and document requirements are preserved.

The President's application details show the Google Form used for that request and
provide a Manage Google Forms shortcut. The President opens their form's Responses
tab, matches the response to the student and approves/rejects in UNIVIA. The legacy
applicant dialog receives the same context. This integration does not import Google
responses or automatically verify completion. A confirmation is not a Google receipt.

The published URL is stored in the versioned schema and copied into membership
metadata by the server. Later link changes cannot rewrite an earlier application's
link. Google Form contents/access can still be changed in Google; UNIVIA versions
cannot freeze the external questionnaire. A changed UNIVIA version or URL resets
an unsent confirmation. Form lookup failures offer retry instead of a legacy bypass.

## Permissions and implementation

The existing organization President assignment (`organizations.adminUid`) authorizes
configuration. Public users, students, other organizations and an officer title alone
do not grant edit rights. Google Form configuration is limited to organization
membership forms. The existing CONSENT field and membership submission/approval
flow enforce the required declaration; no new submission endpoint or table is added.
Only HTTPS responder links on forms.gle and docs.google.com/forms are accepted.

Migration `20261109031007_google_membership_forms.sql` is deployed and recorded on
`cwruxuwcoxldpyseavbb`. It extends the existing schema validator, scope authorization
and server-made submission metadata. No Edge redeployment, Google API credentials,
new Google OAuth scopes, Supabase Auth settings or role assignments are required.
Other pending migrations and existing production forms were left unchanged.

Code: FormsActivity.kt, FormsModel.kt, FormRenderer.kt, FormSubmissionActivity.kt,
OrganizationWorkspaceScreens.kt, ApplicantDetailsDialog.kt and BrowseOrgsFragment.kt.
Tests: FormsModelTest.kt, FormRendererUiTest.kt and
supabase/tests/google-membership-forms.sql.

## Verification and limits

Exact results, logs and APK hash: build/google-membership/STATUS.md.
The new native screenshot is a production-renderer validation-state fixture; it is
not a real Google response. No real Google Form URL was supplied, and no form or
response was created/submitted to Google. A complete real President/student journey
through Google remains a manual check. Google responses must be reviewed manually.

Edit-profile integration: the profile attachment menu and Google Form shortcut reuse FormsActivity and the existing published-link validator. Google Form membership changes are saved/published in that editor; normal profile-file attachments retain their original Save changes flow. Back returns to Edit Organization Profile, with a discard prompt for unsaved form changes. The shortcut and pending load state survive recreation. No database migration or additional permissions were introduced.
