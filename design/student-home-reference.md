# Student homepage reference — 2026-11-05

Latest Campus tools refinement: Applications uses smaller cards in its native horizontal scrolling row. The base size is now 96dp wide and 76dp tall, with 20dp icons, 8dp padding/gaps and 4dp icon-to-label spacing. The common width grows to fit the longest complete label (about 116dp at normal text size). Labels explicitly match organization names in 12sp Poppins regular. Membership and Announcements stay whole, and swipe left/right still reaches every tool. Existing actions and bordered press states are preserved.

Compact revision verification: debug/test assembly and lint pass with zero errors in `build/compact-student-cards/build.log`; a fresh complete compilation also passes in `fresh-build.log`. Home artwork/tools, Explore search/filters, Chats layout and hardware pressed-state/action checks pass together in `passed-device-checks.log`. The native configurations cover normal, compact-height, enlarged text and tablet layouts; no device text-size settings or user records were changed. Current captures are under the same build directory.

The compact cards and supplied chatbot icon are installed on the connected realme. Debug and instrumentation builds pass, lint has zero errors, and the native reference check passes across phone/tablet sizes and normal/130%/200% text. It checks equal card sizes, complete labels, exact subtitle text-size matching, both scroll directions and all four tool callbacks. Final screenshots and logs are in `build/campus-tools-carousel/compact/`.

The user's supplied campus dashboard image governs this revision. The student Home now has a scrolling photo greeting, an organization strip, a second photo/Explore panel, four campus-tool tiles, a campus-update preview carousel and an Ask Univia entry. It keeps the existing icon-only glass navigation, Notifications at the top right and Messages in the third bottom position.

## Artwork and visual system

Both supplied image files are used directly. They were renamed to Android-compatible resource names, `campus_entrance_sideview.png` and `campus_explore.png`; their image bytes were preserved. Native photo surfaces crop the artwork and blend it into a white text area. No replacement artwork was generated. The original app logo remains in the header.

Latest photo refinement: both card photos render at 85% of their previous scale, around the same focal point. A low-resolution copy of the same photo softly fills the edges; a feathered sharp layer avoids white gaps. The static composite is cached per card size. Card dimensions, text and interactions remain unchanged. The entrance framing keeps the university sign toward the visible right-hand portion.

The homepage uses pearl-white glass, deep indigo text, bold Poppins headings, blue-violet actions and orange accents. Existing student materials remain on the other destinations. The Home navigation selection uses a blue-violet gradient and a white Home glyph. The native photo cards retain depth; transparent panels avoid native elevation because it cast a gray silhouette through their fills on the API 30 phone.

The page scrolls on smaller phones instead of forcing the entire reference into a single screen with tiny text. Campus tools scroll horizontally at every text size; section actions stack below their headings with larger text. Full organization names remain available through spoken labels and tooltips. System-bar clearance, icon-only destination names and the previous press/hover/reduced-motion behavior are preserved.

Guidance: ui-ux-pro-max's verified Glassmorphism material recommendations, Android touch targets, text scaling, focus and contrast guidance. The supplied reference takes precedence over generic generated page patterns. Impeccable was not used.

## Data and actions

- Greeting uses the student's existing profile name and local time of day.
- Organization tiles use actual approved memberships and organization avatars/initials. Join more and Explore open discovery. Empty/loading/error states remain explicit.
- Pending/rejected membership applications remain visible below the campus-tool tiles when present.
- Events and Forms choose an existing joined organization; students without one receive an Explore route. Forms opens the existing document library with `viewOnly = true` and `canDelete = false`.
- Membership opens Profile. Announcements/View all expands and scrolls to the existing full feed.
- The news preview uses up to three already visibility-filtered feed posts, their real text/time and supplied images. The entrance image is a decorative fallback thumbnail. Pager dots follow the current preview. Opening a preview reveals its corresponding full feed item, retaining existing post actions.
- Ask Univia is a native guide with links to the existing organization recommendation screen, membership and campus updates. It does not invent a new general-purpose chatbot or submit an AI request on opening. Its optional label appears near the update preview; the compact sparkle/message orb remains available elsewhere. The guide scrolls at larger text sizes.

No membership limits, authentication rules, server authorization, organization-management UI or backend schema was changed. Example organizations/posts exist only in the Android reference test fixture; production Home does not insert demo records.

## Review evidence

Native configured renders cover compact phones at normal/130%/200% text and expanded layouts. The reference fixture checks all four tool callbacks, organization and Join more actions, update preview/View all actions, readable dynamic data and the supplied artwork. Existing checks retain home recovery/adapter behavior, the other student destinations, navigation accessibility and interrupted hover/press behavior.

Logs and native screenshots are under `build/student-home-reference/`. The phone's actual signed-in homepage was visually checked with the student's real empty membership state. Ask Univia opened its guide and the existing recommendation screen without submitting a request; Back returned Home. Events provided the empty-membership Explore route, and Membership opened Profile. Asset hashes are recorded in `asset-hashes.json`.

Homepage validation passed all 83 JVM tests and seven device checks. Lint completed with no errors; project warnings remain. The subsequent photo-scale revision has its build/lint and native reference-render check under `build/student-card-zoom/`.

The final photo-scale reference check passed across the configured phone/tablet/text sizes. Both zoomed-out cards were visually checked on the signed-in realme, and the app was left on Home. Installed APK matches the local build: SHA-256 `3165fb1c941be3993aa04ec3e9e9dbec8fdbbe03bfd5027e5c749bb2329aa897`. Final physical capture: `build/student-card-zoom/phone-final.png`.
