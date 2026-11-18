# Minimal student navigation — 2026-11-04

The latest floating-dock revision supersedes the earlier rail and Home-only assistant placement: bottom navigation is shared across student pages and expanded layouts, with Ask Univia in the center. The current contract is in [floating student navigation](student-floating-navigation.md).

The November 5 Explore revision changes the second destination from the organization directory to the campus feed. Home’s organization links still open the directory with a Back route. Explore gains a header search control; Notifications and Messages keep their existing positions. See [student Explore](student-explore.md).

The latest user request replaces visible navigation labels with icons and asks for a more minimal glass interface. The header profile button is removed; Profile remains a navigation destination. A rounded outline message bubble replaces the previous chat glyph. Repeated introductory subtitles are removed, page titles are shorter, and empty-state copy is reduced. Status, error recovery, form labels and organization/application information remain available.

The phone uses a slimmer translucent glass dock. Expanded layouts use a compact glass rail. Each destination retains a minimum 48dp target, spacing, a spoken accessibility name, focus treatment and selected-state semantics. Hidden label views retain compatibility with the existing shared navigation bindings; they occupy no layout space.

The current November 5 glass-and-motion revision keeps the floating dock across page sizes, with a translucent blue-white material, cached reflections and a fine white rim. `StudentGlassNavigation` moves a sibling native selection-lens View behind fixed targets over 260ms using ease-out `(0.23, 1, 0.32, 1)`, ViewPropertyAnimator and a temporary hardware layer. Cached glass needs no per-frame material redraw or blur. Rapid taps retarget from the current position; a geometry guard prevents unrelated content layout from cancelling travel. A small marker reinforces selection without relying on color alone. Header Notifications still clears dock selection; Messages retains its existing action.

The dashboard updates selected chrome immediately, then queues the fragment transaction after two animation frames with generation-based cancellation of stale requests. Tab content uses shorter 180ms enter/100ms exit fades. Keyboard selection is immediate and disabled system animations skip motion. System Back and the current chatbot PNG remain intact. The final Profile/Settings extension and its scoped verification are documented in [student Profile](student-profile.md); no frame-rate guarantee is implied.

`StudentNavItem` provides feedback and state indication for frequent navigation actions. Touch lifts the icon 7dp at scale 1.10; the selected icon settles at a 4dp lift and scale 1.04. Pointer hover lifts 5dp at scale 1.05, gated to mouse/stylus and excluded during touch exploration. Feedback uses 160ms and the existing welcome/logo ease-out curve `(0.23, 1, 0.32, 1)`. Only icon transforms, lens position and glass opacity animate; there are no idle loops, layout animations or per-frame blurs. Interrupted transitions retarget from their current position. Cancelled presses restore the correct resting/selected pose. Keyboard selection is immediate, and Android's disabled-animator setting keeps icons stationary while retaining glass selection and focus feedback.

The current floating-dock work follows ui-ux-pro-max’s native navigation guidance and retains the existing native motion. The implementation remains Kotlin/XML and adds no library.

## Notifications and Messages placement

The latest placement puts Notifications in the top-right header and Messages in the third dock/rail position. Each icon invokes its corresponding action. Notifications highlights the header bell and clears bottom selection; it does not select Messages. Messages retains the existing organization-chat entry, including membership eligibility and chat selection. Home/Explore/Profile, glass materials, icon-only accessibility names and navigation motion are preserved on both phone and expanded layouts.

Placement-swap verification: debug/test builds and lint pass with zero lint errors. All three StudentPremiumUiTest checks pass, including configured phone/tablet layouts and the existing hover/cancellation check. On the phone, the top bell opened Notifications with header selection and no selected bottom item. Messages was exercised, but the phone returned to sign-in; opening a live chat could not be verified with that session. No credentials or messages were submitted. Logs/captures are in `build/student-navigation-swap/`. Installed and local APK hashes match: `102b655f1441c2ebd3a4445ec0286c876f64f7cedec3745f867851175e2a4518`.

## Verification

Debug and instrumentation builds pass. All 83 JVM tests and six device tests pass on the realme RMX2180/API 30. Lint reports zero errors and 1,452 project warnings. The native checks cover phone/tablet/landscape, normal/130%/200% text, icon-only accessibility names and target sizes, home callbacks, transparent glass, hover feedback and cancelled presses. Captures and logs are under `build/student-navigation/`.

The phone was visually checked with its existing student session. Explore and Profile open from their icons; Android Back returns to Home. The header profile button and visible navigation labels are absent from the runtime UI hierarchy. Chat retains its existing action. No credentials, memberships, messages or uploads were submitted during verification. The app was left on Home.

Installed APK matches the local build, SHA-256 `66cd1dc3920efff6c5a18ea5c8bdbeeab906f0b37e1ca15e9ae632556bd3b4ae`. Login and other-role dashboard layout hashes remain unchanged. The reduced-motion guard was reviewed; the phone's global animation setting was not changed.
