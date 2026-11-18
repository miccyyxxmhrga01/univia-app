# Univia App

The organization management workspace follows `branding/organization-workspace-reference.png`.
Assigned managers retain Student access and use Home, Applications, Documents,
Officers and Messages. Server-authorized reviews, revisions, officer terms,
renewal files and account signature attestations use existing records. See
[organization workspace](design/organization-workspace.md) for access and validation.

The Coordinator workspace follows the approved ten-screen montage, with Home,
Orgs, Requests, Reports and Profile tabs. Administratively provisioned accounts
use the existing common sign-in; server-confirmed private Coordinator access
opens the workspace automatically. Student registration and the Student shell
retain their current design and permissions. See [Coordinator workspace](design/coordinator-workspace.md)
for screens, data sources, document tools and verification boundaries.

Student navigation uses five labeled floating tabs: Home, Orgs, Applications, Messages and Profile. Student chats, events, recommendations and document pages reuse the same destinations. Home's Explore organizations and Join more actions open Orgs. Campus Updates and Announcements open Campus Feed; Ask Univia remains available through Help & Support. The notification bell opens Notifications. See [the student showcase](design/student-showcase.md).

Campus Feed provides campus and organization source filters, content-type filtering, search, existing post interactions and account-scoped device bookmarks. It remains empty until authorized real records are available; the reference supplies no production posts, organizations, applications, messages or notifications. Orgs provides the searchable organization directory. See [the current showcase behavior](design/student-showcase.md); [earlier feed behavior](design/student-explore.md) records the preceding revision.

<!-- impeccable:product-schema 1 -->

## Platform

android

## Product Purpose

Univia App supports BISU Balilihan campus organization discovery, membership applications, organization administration, document review, and academic year renewal.

## Users

Students discover and join organizations. Org Managers manage an organization and its members. Coordinators oversee applications, documents, and renewals. These are presentation names; existing authentication and database role identifiers remain compatible.

## Capabilities and Constraints

Existing native Kotlin/XML application with Supabase Authentication and Postgres through the bbco-data API, Cloudinary uploads, organization chat, events, announcements, and interest based organization recommendations. Preserve authentication, membership, document and approval workflows. The launch role chooser is intentionally replaced by an animated introduction and onboarding.

## Brand Commitments

The user requested a combination of neumorphism, glassmorphism and minimalism. Preserve the original campus-photo authentication design, violet/orange accents, lavender glass, Poppins, recessed fields and blue gradient primary buttons. Student registration retains the full-height `CampusGlassCard`; this is a flow and content extension. The registration reference supplies only the login action order: Sign In, OR, Continue with Google, Create a student account. It does not replace the incumbent styling. Student registration follows Account → Verify → Profile → Personalize → Success → Student Dashboard. Required student information follows verified authentication; photo, interests and notification preferences are optional. Completion keeps the user signed in and opens the dashboard through the success action. Preserve the branded welcome animation and first-use onboarding. Student remains the displayed student role. Source identity assets: `branding/bisu-logo.ico`, `app/src/main/res/drawable/bisu_logo.png`, and `univia_logo.png`. See [registration behavior](design/registration-onboarding.md).

## Student home priorities

The user-approved reference `branding/student-showcase-reference.png` covers Home, Explore Organizations, Organization Details, Applications, Campus Feed, Messages, Notifications and Profile. Home retains the entrance greeting, actual joined organizations, community-discovery artwork, Forms/Membership/Announcements tools and real campus updates. Preserve honest loading, empty and connection-error states; reference/demo records and counts must not become production data.

The current student direction uses lavender glass, translucent white rounded panels, dark violet text, blue/violet actions and compact Poppins. The five tabs show both icons and labels. Authentication retains its campus-photo/card design, and staff interfaces retain their existing workflows. The current visual and navigation contract is [student showcase](design/student-showcase.md); older scoped student design documents describe their original revisions.

Orgs opens published organization details and the existing membership application flow. Applications combines the current student's membership and organization requests with All/Pending/Approved/Denied status filters; it does not invent event registrations. Messages lists joined-organization conversations. Profile provides student information, memberships, Applications, Settings, Help and About. Student ID, QR and Saved remain available through Settings → Account Security; Ask Univia is in Help. Preserve existing membership limits, verified-account access and server permissions. Org Manager and Coordinator workflows remain outside this student showcase revision.

## App identity and access

Students request new organizations from Requests → New organization (name, description
and five required documents). The Coordinator approves or rejects them in Requests and has
no direct "create organization" action. Approving creates the organization and makes the
applicant its President through the audited President-access command, which opens the
President workspace. Server rule: `20261113150000_student_organization_requests` (decided
by the user on 2026-11-13, replacing the earlier Coordinator-only creation). Presidents keep
management of assigned organizations, and Student membership applications remain available.

The confirmed app and project name is Univia App. The sign-in header says Univia. Email or username and password share one sign-in for all accounts; there is no Organization team access link or role chooser. Organization access is assigned to an existing account and remains available within the authenticated app. Onboarding introduces organization discovery, membership applications and community updates. Onboarding completion is stored locally. Keep the existing Firebase application ID and deployed data-service identifiers compatible with installed accounts.


## Public account security

Password recovery is available from sign-in. Student registration begins with
creating credentials; existing-account errors direct users to sign-in for recovery.
A Supabase password reset link is sent only after the user requests it. Recovery preserves
the current form draft and uses a neutral confirmation that does not disclose
whether an email is registered. Access to an existing account requires its
current sign-in credentials; a duplicate email does not overwrite credentials.

Public accounts are Students. The campus configuration currently requires
`bal_<schoolID>@bisu.edu.ph`, matching the entered Student ID, and rejects personal
Gmail and lookalike domains. Administrators can configure authoritative domains,
academic options, Student ID rules and password requirements. Users verify a
six-digit native Supabase email code before completing their profile. Google
uses Android's native Google account chooser on login and signup, then exchanges
the Google ID token and nonce with Supabase; a confirmed provider identity still needs
the required campus profile and server-owned onboarding completion. Existing
authorized accounts retain their access. Pending registration resumes at Verify,
Profile or Personalize according to Auth and server state; local drafts never
grant access. The verification screen supports resend, refreshed status and an
explicit Change Email / Back path to sign-in. Password recovery keeps its
separate same-phone PKCE link and returns to sign-in after reset. Data access uses
Supabase Auth confirmation and private SQL authorization. Coordinator accounts
remain privately provisioned through the allowlist. Hosted deployment and real
email/OAuth/Storage verification remain outstanding; follow
[the registration deployment guide](supabase/REGISTRATION.md).

Forms & Requirements lets the Coordinator configure campus processes and each
President configure their organization's forms, with immutable published versions.
Signatures are drawn only, with no signing order. See [Forms & Requirements](design/forms-requirements.md).

Home now includes a compact Campus Feed preview directly after Campus Updates, with up to three real posts, post actions, Read more, See All and an Explore Campus Feed action. See [Home Campus Feed](design/home-campus-feed.md).

## Student, President and Officer redesign (2026-11-14)

The user approved `design/mockups/workspaces-redesign` and asked to implement it. The three
roles now share the Coordinator's system (glass panels, raised controls, recessed selection,
counted chips, status pills, the recessed violet dock tab). Workflows and server commands are
unchanged except where noted:
- President: Home summarizes applications, signatures and the renewal packet; Requests opens on
  Pending, oldest first; decisions sit in a fixed bar and Reject / Request changes need a reason;
  Documents shows the renewal card; Assign officer blocks a second holder of a single-holder
  position (President, Vice President, Secretary, Treasurer, Auditor, Public Information Officer,
  Business Manager); representatives and custom positions may repeat.
- Officer: task pages hold Approve / Request changes (recorded with the existing `review_document`
  command; changes need remarks) or Sign document (drawn only, opens the document screen); Sign out
  also appears in Profile.
- Student: Requests and Orgs offer "Start a new organization"; rejected organization requests can be
  edited and resubmitted; Home tools are Forms, Campus feed and "Start an organization" (Membership is
  the Orgs tab); Home shows "Coming up" (the next published activity of each joined organization) and
  one "Campus updates" section; the Home top bar reads Univia / Student with only the notification
  bell on the right. Organization details has a fixed action bar (Apply to join, Apply again, Update
  application, View my requests, Open organization chat). Messages uses glass rows (organization
  monogram, last message, unread count) under a recessed search, with no unread filter button.
  Campus feed opens as a page with a back arrow and All / Campus / Organizations chips. Profile has
  an Edit profile button on the identity card (no settings gear), My organizations as full-name
  rows, then Activity (My requests, Campus feed), Account & app, and Sign out on its own (it asks for
  confirmation). The membership, renewal and registration form uses the kit header, an organization
  card on membership applications, glass panels and one primary Submit.
- New accounts (user request 2026-11-14): after email verification, "Set Up Your Profile" takes an
  optional profile photo, name, Student ID, gender (Female, Male or Prefer not to say), college, course
  and year on one screen; interests and notifications follow and can be skipped without losing the
  photo. Photo, course, year and gender can be changed later in Profile; the Student ID stays tied to
  the university email (bal_ID@bisu.edu.ph), so it is not editable after registration.
- President Create post (user's prototype, 2026-11-16): Publish sits in the header; the organization,
  author and a "Campus feed · Everyone on Univia" audience (explained on tap) come first; Announcement,
  Event or Update sets the post's `category`, which the Student feed filters by; the writing card shows a
  tip for the type and a 2000-character counter; a dashed zone adds photos or flyers; the tool bar has
  Photo, Template (inserts labels like "Date and time:", never sample content) and Preview. Polls, links
  and scheduling from the prototype are left out until the feed supports them.
- President Organization posts (user's design, 2026-11-17): Posts opens the list first ("New post" opens
  the composer, and publishing returns to the list). A summary shows the organization with a verified
  check, "BISU Balilihan · N posts" and a Public Feed pill; counted chips filter All, Announcements,
  Events and Updates; pinned posts come first. Cards show the name with the check, "time · type" (and
  Pinned), photos in a rounded frame with Expand (full-screen viewer), and compact Like, Comment and
  Share. The author's "⋯" dropdown has Pin/Unpin announcement, Edit caption and Delete post (confirmed).
  Share opens one sheet: Univia chats (the chat opens with the post ready to send) and installed apps,
  Copy text and More apps. View counts are not shown: only likes and comments can be written by viewers,
  so counting views needs a server change.
- All roles (user request 2026-11-14): switching dock tabs fades the new page in with a short slide
  toward the tapped icon while the dock lens slides; "Remove animations" turns it off.
- All roles (user request 2026-11-14): a conversation opens full screen with no dock; the back arrow is
  its only navigation. Officer and Coordinator top bars show only the notification bell, because
  Profile is a dock tab. The President keeps the profile button, since the President dock has no
  Profile tab.
- Conversations (user's design, 2026-11-17): the header shows the organization (ringed avatar with a green
  dot when someone else is in the chat), "Group chat · N members" and "● N active", and Chat settings on
  the right. A pinned notice sits under the header; the list starts with a welcome card ("Official CSG
  Channel"), has day dividers, groups messages by sender (name and role once, avatar on the last), and my
  messages show the time with one check (sent) or two (seen) and "Seen by …" under the newest; tapping it
  lists who read it. Chat settings shows the members with who is active now and two privacy switches,
  Read receipts and Active status (kept on this phone). The President, officers and the Coordinator can
  long-press their own message to pin it as the notice; anyone can copy a message; members can hide a
  notice for themselves. Receipts and active status come from one record per member per chat,
  chats/{room}/readers/{uid}, holding only server times (migration 20261117090000): members write only their
  own, in chats they belong to. They show for members using this app version. The design's emoji button
  is left out (the keyboard has emoji).
- Chat photos (user request 2026-11-17, "add the + button for sending photos"): "+" in the composer opens the
  photo picker (up to 6). Chosen photos wait above the composer with a remove button and go out with the
  caption on Send. Photos are shrunk on the phone (longest side 1600 px) and stored privately for that
  conversation (migration 20261117110000): only people who can read the chat can upload to it or open them,
  through five-minute signed links. Bubbles show one wide photo or a grid of four with "+N"; tapping opens
  the full-screen viewer. A photo without a caption is saved with the text "Sent a photo", which older app
  versions and chat previews show; this version hides it.

## Officer workspace

Current approved officer assignments add Home, Tasks, Documents, Messages and
Profile within the existing account. Managers assign approved members a position
and academic-year term; Officers review their own assigned documents and sign
eligible requests after required reviews. Organization switching, real group
messages and Student access remain available. Account signatures are application
attestations. No public privileged role selection or reference records are added.
See [Officer workspace](design/officer-workspace.md) for access, behavior and
verification limits.
