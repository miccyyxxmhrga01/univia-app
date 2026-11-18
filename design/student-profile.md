# Student Profile

Mode: Operate. Scope: student Profile, Settings, existing account actions and student tab navigation. The user supplied `branding/profile-design-reference.png` and `branding/settings-design-reference.png` as composition references, plus a separate campus photograph as shipping artwork. The photograph's encoded image data is unchanged in `drawable-nodpi/profile_campus.png`; embedded origin metadata changes the file hash. See [asset attribution](../branding/profile-assets.json).

## Direction contract

THESIS: A campus identity page: the supplied campus entrance leads into the student's own glass identity card and account information.

OWN-WORLD: Preserve the app's pearl/lavender glass, indigo Poppins type, blue/violet primary action, warm accent and current chatbot PNG. Use fine white edges, a gradient avatar ring, outlined icons and rounded account rows.

STORY: See identity, review account information, edit the existing profile, inspect memberships/applications and revisit saved campus posts. Keep organization access and sign-out available. Never insert the reference's sample account data.

FIRST VIEWPORT: Photo across the upper Profile region with a white text veil, bold Profile title and small introduction. An overlapping glass card holds avatar, name, Student badge, course, campus, Student ID and three compact actions. Account details and four shortcuts follow vertically.

FORM: User-pinned reference, built directly in native Kotlin/XML within the established visual system; no concept roll required. The supplied screen is a composition reference; the separate campus image is the shipping artwork.

SETTINGS: Retain the pinned brand header, back route, compact campus identity banner, grouped Account & Security / Preferences / Support & Information rows, colored outline icons and installed version. The November 6 correction puts Log out only in Settings, under a matching Session section heading. Student ID opens a popup; Log out opens a confirmation popup with Cancel. Other destinations retain their full pages. Route device preferences to Android controls and describe current capabilities accurately; do not invent account privacy or session-management switches. Keep the same campus photograph and chatbot dock.

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance

## Navigation motion

Feedback must start immediately and retarget on rapid taps. The glass indicator must move using native view transforms instead of redrawing its material on the UI thread. Avoid replaying whole-screen entrance effects on routine tab use, preserve system Back, and honor disabled system animations.

The finished dock uses a sibling selection-lens View behind fixed targets, with cached glass and a 260ms ease-out `(0.23, 1, 0.32, 1)` transform/opacity animation. A geometry guard prevents unrelated content layout from cancelling the lens. Existing 160ms icon press/hover/selected feedback remains. Selection chrome updates immediately; fragment changes follow two animation frames, cancel stale requests and use 180ms enter/100ms exit fades. Keyboard selection is immediate and disabled system animations skip motion. The current chatbot PNG and system Back behavior remain. See [navigation contract](student-navigation.md); these choices do not guarantee a frame rate.

## Finished behavior — 2026-11-05

The campus hero leads into an overlapping glass identity card with a gradient avatar ring, actual account name, Student badge, course, campus, Student ID and Edit profile / Student ID / My QR actions. Account details and Memberships / Applications / Saved Posts / Help & Support follow. The gear opens Settings. The user corrected the photo treatment to zoom **out**: an off-main Glide transformation draws it at 90% of cover scale with soft edge fill. Source pixels remain unchanged.

Native text uses the incumbent Poppins roles: Profile title 26sp, name 20sp, row title 14sp and value 13sp. Text remains scalable. On narrow phones with large fonts, avatar/text and all three quick actions stack vertically; only decorative initials autosize within the avatar ring. Panels and banners follow their text height, with scroll access to lower content and the shared floating dock.

Every Profile action opens a full page rather than an in-app dialog:

| Entry | Result |
| --- | --- |
| Edit profile; contact/year rows | Edit the owned name, course, year, contact and interests; an explicit Save submits changes. |
| Avatar camera | System image picker, preview and explicit Save through the existing Cloudinary integration. |
| Student ID; email row | Identity or account-details page. |
| My QR | Generate an identity QR or choose a QR image from the system picker. |
| Memberships / Applications | Server-backed loading, empty, error and result states; organization rows open their full Activity. |
| Saved Posts | Existing Explore page with its account-scoped saved filter. |
| Help & Support | Guidance with existing edit and membership routes. |
| Settings / Manage organization / Log out | Dedicated pages; management retains server permissions and sign-out requires the final button on its own page. |

Other-account and administrator previews retain their existing view-only semantics.

QR generation uses ZXing 3.5.4 and contains displayed name, Student ID and campus, without session tokens; it is not proof of enrollment. Upload uses `ACTION_OPEN_DOCUMENT` with `image/*`, downsamples off-main and validates a QR before replacing the previous image. An atomic app-private file keyed by a SHA-256 account UID keeps uploaded QR images isolated per account. Generated/uploaded mode persists locally; choosing Generate switches mode without a backend write. The page explicitly says uploads are saved on this device. No backend schema or migration was added.

## Settings

Settings follows the second supplied portrait reference: Univia/back header, rounded campus-photo identity banner, grouped Account & Security / Preferences / Support & Information, colored outline-icon tiles, Log out and the installed version. The banner opens account details. Its text and avatar reflow vertically at large font sizes on narrow phones.

Password & Security routes to existing recovery only after explicit user action and retains account, organization management and application routes. Privacy & Permissions opens account details and Android app permissions. Notifications, Appearance, Language and Accessibility describe the current capability and link to Android controls. Help and About retain their full pages. The separate Session group contains Log out, which now opens a native confirmation popup. Cancel, outside tap and Back preserve the session; only the positive Log out action clears authentication and returns to Welcome. Profile no longer repeats Log out. Student ID opens a lifecycle-restored popup that reads the signed-in user's owned profile and offers loading, retry and Close behavior. The app remains deliberately light and English; there are no invented theme, language, server-privacy or session-management switches. Other account actions remain full pages.

## Verification and limits

Recorded build evidence is in `build/profile-redesign/`: `settings-build.log` covers app/test assembly, lint and 87 passing JVM tests; `settings-final-build.log` passes assembly and lint with zero errors. `settings-native-tests.log` records 11 passing native tests (five Profile/QR/disabled-state, five navigation and one signed-in read-only tour); `settings-final-native-tests.log` records six passing Profile/tour checks after banner refinements. The final contrast-only change passed app/test assembly in `contrast-build.log` and the configured layout check in `contrast-native-tests.log`. The tour exercises 12 Profile actions and nine Settings rows as full pages; the QR picker launch is intercepted and cancelled.

Native View renders cover 360×800@1, 393×852@1, 360×640@1.3, 375×667@2, 800×1280@1 and 800×360@1.3 with night configuration. Edit, QR, Settings and Memberships pages cover 360×800@1, 375×667@2 and 800×1280@1. These are configured renders on a realme RMX2180/API 30, not a physical tablet test. Actual signed-in Window/adb captures and supplementary full-scroll captures are retained under `.impeccable/review/student-profile/`.

Final installed/local APK hashes match `1bd8812491c649d7d0ed4be1fab859ce49f08463a87e99b08731796a19f1587d` in `build/profile-redesign/installed-apk.json`. Verification did not submit real profile saves, Cloudinary uploads, password emails, sign-out or account-state changes. The final scoped review disposition is **SHIP**: all scored Profile, QR, navigation and Settings findings are resolved, including Log out label contrast at 5.71–5.81:1. See [review verdict](../.impeccable/review/student-profile/review-verdict.md). This is not a whole-codebase audit.
