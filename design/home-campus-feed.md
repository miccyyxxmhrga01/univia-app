# Home Campus Feed

The user requested a Campus Feed preview after Campus Updates on Home, using the light lavender feed-card reference. Existing Home sections and the separate Campus Feed screen remain available.

Home shows up to three of its latest authorized post records. The section has a heading and See All action, compact author/role/time, published title and text, photos, real reaction/comment counts, a bookmark and Read more. The footer opens the full Campus Feed. Empty, loading and failed-read states are explicit; no example posts or counts are inserted into the app database.

The preview reuses `StudentExploreAdapter` with `item_student_home_feed_post.xml`; its default full-feed layout is unchanged. Home uses 32dp avatars, 12sp author text, 13sp titles, 11sp preview text, 144dp photo areas and at least 48dp interaction targets. Existing lavender surfaces, Poppins and blue/violet actions are retained. Larger text stacks the section action and keeps the footer clear of the floating dock.

Read more opens the real post in the existing full feed, resetting source/search/bookmark filters so that the target can be found. See All and Explore Campus Feed open the feed normally. Photos use the existing viewer; comments use the existing comment sheet; sharing uses Android sharing; bookmarks remain account-scoped device preferences. Reactions use the existing backend transaction, disable duplicate taps, require a successful status read, and retain server-confirmed counts. Failed reaction status reads can be retried from the post menu. No database schema, RLS policy or Supabase dashboard changes are required.

New files: `StudentHomeFeedPreview.kt`, `item_student_home_feed_post.xml`, `view_student_home_campus_feed_header.xml`, `view_student_home_campus_feed_footer.xml`, `student_home_feed.xml`, `StudentHomeFeedPreviewTest.kt` and `StudentHomeCampusFeedUiTest.kt`.

Updated files: `StudentDashboardFragment.kt`, `StudentHomeContent.kt`, `StudentExploreAdapter.kt`, `StudentExploreFragment.kt`, `StudentExplorePhotos.kt`, `StudentDashboard.kt`, and existing native Home/showcase/navigation presentation fixtures.

Validation evidence is under `build/home-campus-feed/`. Debug and instrumentation APK builds, all 120 JVM tests, and lint pass. The native UI test uses explicitly labeled local presentation fixtures at 320dp, 360dp, 2.0 font scale and tablet-sized configurations, without creating accounts or writing remote posts/reactions/comments. Live signed-in backend operations are not claimed by this UI validation.

The focused attached-view test passes after all four native configurations. Its cleanup detaches the preview window before ActivityScenario closes; this prevents its attached gallery views from delaying the test harness idle wait. Images are cropped only in Home previews; the full-screen photo viewer retains fit-to-screen behavior.

Final validation: 120 JVM tests, 11 selected connected-device tests, debug/test APK builds, and lint pass. The final APK is installed. Evidence: `verified-build.log`, `verified-lint.log`, `accepted-device.log` and `accepted-captures/` under `build/home-campus-feed/`. The test matrix includes attached native photo/card renders; fixture names and counts are not production data.
