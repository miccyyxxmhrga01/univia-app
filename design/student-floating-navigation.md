# Floating student navigation

The student navigation is one shared floating bottom dock on phone and expanded layouts. It overlays page content with 16dp outer clearance and a maximum width of 520dp. A stronger translucent white material keeps icons readable over scrolled cards and photos. Existing glass-lens selection and native icon feedback remain.

The order is Home, Explore, Ask Univia, Messages, Profile. Ask Univia is a raised circular action in the middle, with a spoken button label. It opens the existing assistant routes for organization recommendations, organization browsing, membership and campus updates. It does not select a page or move the current selection marker. The former Home-only assistant bubble is removed.

The supplied chatbot PNG replaces the old assistant glyph in the shared dock. Its bytes and original colors are preserved as `drawable/chatbot_icon.png` (renamed from `chatbot-icon.png` for Android resource compatibility). The image supplies its own colored bubble, so the old gradient circle and glyph padding are removed. The existing button target, spoken label and assistant action remain.

Home’s top Explore link and Explore organizations banner button both open the new Explore feed. Join more retains the organization directory. The assistant also provides Browse organizations. Notifications remains in the header. The feed inserts no sample posts.

All student fragment pages retain the dock, including Profile, Notifications, organization profiles and forms. Full-page chats, events, organization recommendations and document/subfolder screens launched from the student shell reuse the same dock layout. Shared staff activities retain their existing navigation. The internal student-navigation marker controls presentation only; no authentication or server authorization rules are changed. Signed-out, onboarding and system-owned screens do not receive the student dock.

Vertical scroll content reserves only enough trailing space for its final controls to clear the floating dock. Chat reserves room for its composer as well. The dock hides while the keyboard is visible and returns when it closes. Smaller phones retain at least 48dp targets, and the assistant circle adapts to its available width. All pages use bottom placement rather than switching to a side rail.

`StudentFloatingNavigation` handles the main shell’s geometry, keyboard state and scrolling clearance. `StudentStandaloneNavigation` reuses the dock on full-page student tools, preserves native content insets and routes navigation back to the student shell. Folder screens propagate this presentation mode into their subfolders. `UniviaNavigation` maps destination selection to the actual child position so the center action cannot shift the glass indicator onto the wrong icon.

Validation: debug and instrumentation APKs build, lint has zero errors, and all 87 JVM tests pass. New native fixtures cover five controls at 320dp through tablet/landscape and large text, separate Explore/Join more callbacks, assistant actions, and chat composer/keyboard clearance. Existing student navigation fixtures were updated for the separate center action. On-device execution and installation are pending because the paired phone disconnected from ADB. Evidence and the prepared APK are in `build/student-floating-dock/`.
