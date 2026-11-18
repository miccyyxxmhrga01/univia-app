# Organization profiles and President assignment alerts

Scope: refine the existing native Kotlin/XML surfaces. Keep UNIVIA's existing lavender, Poppins, rounded controls and navigation.

- President Home organization row, Organization Tools and My Profile link to the existing Organization Profile.
- Coordinator organization details expose the same Organization Profile. Current Coordinator or assigned President access is required before editing controls are enabled. The backend independently checks writes.
- Reuse EditOrgProfileActivity for name and existing details/recruitment settings. Save profileCategory without overwriting organization lifecycle category. Avoid redundant stale writes after returning, and resolve current organization names/logos on Student membership surfaces.
- Use the existing bounded, EXIF-aware Supabase JPEG uploader for logo and cover. Only report success after the organization URL is saved. Images remain public organization media; raw files and location metadata are not retained locally.
- Assignment alerts belong to the assigned Student's Notifications and Updates filter. They are excluded from President workspace alerts. Student Home shows an accessible unread count that excludes dismissed notifications.
- Opening an assignment alert checks current server access before entering the matching President workspace. Revoked assignments cannot grant access. Read and dismissal state are persisted.
- Supabase emits both seconds/nanoseconds and millisecond timestamps. The shared document decoder accepts both, preserving existing precision; mixed records no longer break the notifications list.
- No new Android dependencies, activities or privileged credentials. No OS push notification delivery was introduced.

Backend migration: supabase/migrations/20261109044534_president_assignment_notifications.sql. It updates the existing audited assignment command's directions, corrects old navigation hints without duplicating alerts, and reserves assignment-alert creation for that command. Recipients can change only their own read state. Existing role assignments remain unchanged.

Verification results and live-device evidence are in build/organization-profile/STATUS.md.

Follow-up validation: OrganizationMediaLiveTest is opt-in via `-e organizationMediaLive true`. It uses the existing verified session to upload an EXIF-oriented test image through the real app uploader, checks size/rotation/metadata and public loading, then deletes only its generated object. The live run passed and database metadata confirmed cleanup. It does not change the organization's profile or branding. Organization and Notifications native regression checks also passed.
