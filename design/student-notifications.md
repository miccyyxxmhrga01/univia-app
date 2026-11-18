# Student Notifications

Mode: Operate. The user-pinned reference is [notifications-design-reference.png](../branding/notifications-design-reference.png). This ordinary extension keeps the existing native Kotlin/XML architecture, Poppins, student glass materials and genuine account data. The user's follow-up instructions require horizontal left/right category scrolling, no example notifications, and a chat icon/action in the bottom navigation.

The brand header has no settings gear or duplicate notification shortcut. Back and Notifications lead into All, Announcements, Messages and Updates pills. The selected pill uses a blue/violet gradient. The owned notification feed groups real timestamps into Today, Yesterday and Earlier, with colored type icons, unread dots, relative/absolute times and optional HTTPS thumbnails. Reference sample records and photos are never inserted into the production database or bundled as placeholder notifications.

Filters grow with Android text size and swipe left/right in a horizontal strip, as explicitly requested. Large-text cards place timestamps below the message. The feed is one RecyclerView; the separate empty/error scroll surface is visible only when needed and remains above the floating dock. The user's correction keeps the Messages chat icon and chat action in the bottom navigation; Notifications does not claim that chat tab's selected state. The assistant uses the reference's speech-bubble orb here, while the existing chatbot artwork remains on other screens.

Mark all as read operates on the current account's unread records across filters. Single notification opening also marks it read. Writes use the existing Supabase document API, in sequential batches of at most 500; read state changes after server confirmation and repeated submission is disabled while pending. Read-state updates retain the existing owner-scoped API/RLS authorization and may change only `read`; no schema, privilege or service-key change is needed. Long press retains Delete notification and Clear all through account-scoped dismissal records, also committed in confirmed chunks of at most 500 with confirmation and failure feedback. Original posts, messages and events are kept.

Filtering/grouping helpers are independent of Android rendering. The final native UI test uses empty/error states only. Earlier sample-preview records were removed from the phone and from that UI test at the user's request; they were never written to Supabase. Production starts with an empty list and displays only the signed-in user's returned notification records. The supplied reference is documentation, not shipping UI pixels; production thumbnails come from saved image URLs.

Implementation is scoped to `StudentNotificationsFragment.kt`, `StudentNotificationAdapter.kt`, `StudentNotificationFeed.kt` and `StudentNotificationsUi.kt`, with `fragment_student_notifications.xml`, `item_student_notification.xml` and `student_notifications.xml`. `StudentPremiumUi.kt` and `StudentDashboard.kt` integrate the existing student scene and chrome. Shared tokens, other-role notification screens and backend schema remain unchanged.

## Validation and limits (2026-11-06)

| Check | Final evidence |
| --- | --- |
| App and test APK assembly | Passed; `build/notification-reference/spacing-build.log`. |
| JVM tests | 101 passed, 0 failures/errors; `build/notification-reference/real-data-build.log` and unit-result XML. Includes three feed grouping/filter/unread-ID tests. |
| Lint | Passed with 0 errors and 1,661 project warnings; `build/notification-reference/final-lint.log`. |
| Native empty/error UI | `build/notification-reference/scroll-verified.log`: `OK (1 test)` covering all five configurations below, including horizontal overflow/scroll assertions on phone widths, category selection, 48dp targets and chat navigation semantics. |
| Final captures | Ten empty/error PNGs in [.impeccable/review/notifications-final](../.impeccable/review/notifications-final): 393×698/font 1.0, 360×800/1.0, 360×640/1.3, 360×800/2.0 and 800×1280/1.0. |
| Independent review | Fresh reviewer returned **SHIP**, with no material fixes, scoped to final empty/error UI and source. Populated rendering and TalkBack were excluded. |

The actual phone remained at normal 360×800dp. The other sizes/font scales are configured native renders; no physical device setting changes are implied. The final native test contains no example notifications and performs no authentication or database writes. Live authenticated loading, mark-read and dismissal writes still require account-based verification. Populated rendering and TalkBack behavior are not established by the final review. Existing tokens and materials were retained; no design-system regeneration or unrelated documentation repair was performed.
