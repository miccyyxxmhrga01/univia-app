# Automatic role home

Existing Kotlin/XML UI and dashboards are preserved. Users no longer need to open Profile > Workspaces & tools to reach their assigned role after sign-in or app launch.

The shared RegistrationNavigation route is used by password sign-in, the existing Google authentication/onboarding flow, email verification, registration completion and restored sessions. The existing verification and onboarding checks remain in front of protected homes.

Default home priority:
1. Trusted Coordinator account: Coordinator dashboard.
2. Unverified/incomplete registration: existing verification or onboarding screen.
3. Current assigned President: President interface for that organization.
4. Current approved Officer with a valid position/term: Officer interface for that organization.
5. Student without either assignment: Student Home.

If a user has both President and Officer assignments, President takes priority. Multiple assignments select the first organization by name, then ID, consistently; existing organization-switching controls remain available. Existing explicit Student Home, Notifications and organization-details navigation remains available without automatic redirection loops.

Supabase bbco_access now includes officerOrganizations using the existing bbco_private.active_officer predicate. Pending, revoked, expired and other students' assignments cannot grant an Officer landing. President authority remains organizations.adminUid. The Android app does not change the public profile role or grant permissions from intent extras or local preferences. Each destination independently checks current backend access before loading protected data.

Migration: supabase/migrations/20261109080424_automatic_workspace_landing.sql. It wraps the existing access response and retains verification, onboarding, President and Coordinator fields. Both RPC implementations remain executable only by service_role. No tables, public registrations, role assignments, new dependencies or screen designs are changed.

Implementation: data/AccountAccess.kt and RegistrationNavigation.kt. Tests: AccountLandingTest.kt, AutomaticWorkspaceNavigationUiTest.kt, supabase/tests/automatic-workspace-landing.sql. Verification logs: build/automatic-workspaces/.
