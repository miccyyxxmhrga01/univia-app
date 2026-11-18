# Rounded press feedback and Applications cards

Press feedback now uses an explicit rounded mask that follows the visible drawable outline. Native icon buttons with no surface use a circular mask; plain text controls use a rounded rectangle. The tint is a faint violet on light screens and white on the dark photo viewer. The app theme supplies the same soft highlight before runtime styling is applied.

`UniviaPressFeedback` runs on activity content and dynamically attached views. Student styling also applies it after replacing a surface. The photo dialog installs it on its own window content. Material buttons/cards, checkboxes and sliders retain their native shape and state handling. The correction changes drawables rather than touch or click listeners and leaves shadows free to extend beyond the surface.

Home’s organization icons, Join more face and Explore pill show feedback on their visible face while preserving the larger parent touch target. The duplicate-parent state keeps focus and press states in sync. The Ask Univia capsule, links, post actions and other generic native ripples use their own shape masks.

The four Applications tools retain Events, Forms, Membership and Announcements actions. They use solid pearl surfaces, a visible blue-gray border, a white upper-left highlight and a soft lower-right shadow. Holding a card replaces the raised finish with a clipped inset shadow. The latest refinement reduces their base size to 96×76dp, icons to 20dp and padding/gaps to 8dp. Equal card widths still grow to fit the longest label, which uses the same 12sp Poppins regular as organization names. Shadows are cached per size/state, with native elevation disabled to prevent dark silhouettes through translucent surfaces.

Hardware-window checks use local view fixtures, including deliberately black unmasked ripples, to confirm that held feedback changes pixels inside the control while leaving its rounded corners untouched. Other fixtures check all four tool callbacks and capture raised/pressed Applications cards. No posts, messages, memberships or authentication details are submitted.

Build, native test logs and captures are recorded in `build/student-press-feedback/`.

Validation, November 5: debug and test APKs build and lint has zero errors. All 15 targeted device checks pass, covering hardware press masks, the four tool actions, home/reference layouts, glass navigation, Explore/photo recreation and compact role dashboards. After the final card-padding adjustment, all three relevant press/reference checks pass again. Normal, 130% and 200% text and expanded layouts remain covered by the reference checks.

On the signed-in realme RMX2180/API 30, holding the actual round Ask Univia button shows a circular highlight without a black square. Releasing it opens its normal guide; the guide was closed without selecting an action. The four bordered Applications cards were visually checked, and Home was left showing them. `phone-assistant-held.png` and `phone-final.png` record those checks. The installed APK matches the local SHA-256 `bb0ec911eacda6b710a498462221e6d2e4e29254e8bf8c4f2cd39bdca4243f14`.
