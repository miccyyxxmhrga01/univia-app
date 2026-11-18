package com.example.kayara

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.View
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Offscreen fixtures only: never publishes a post or sends a chat message. */
@RunWith(AndroidJUnit4::class)
class PresidentPostingUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun composerFitsAndValidatesBlankTextPhotosAndPublishing() {
        instrumentation.runOnMainSync {
            for ((width, height, scale) in listOf(Triple(360, 800, 1f), Triple(360, 640, 1.3f), Triple(360, 800, 2f), Triple(800, 360, 1f), Triple(800, 1280, 1f))) {
                val context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_Univia).apply {
                    applyOverrideConfiguration(Configuration(instrumentation.targetContext.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale })
                }
                val ui = PresidentPostsUi(context, "Computer Science Society", {}, {})
                assertNull("The post editor has no painted field background", ui.input.background)
                ui.author.text = "Paolo Cruz · President"
                val density = context.resources.displayMetrics.density
                fun layout() {
                    ui.root.measure(View.MeasureSpec.makeMeasureSpec((width * density).toInt(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec((height * density).toInt(), View.MeasureSpec.EXACTLY))
                    ui.root.layout(0, 0, ui.root.measuredWidth, ui.root.measuredHeight)
                }
                fun capture(state: String) {
                    layout()
                    val bitmap = Bitmap.createBitmap(ui.root.width, ui.root.height, Bitmap.Config.ARGB_8888)
                    ui.root.draw(Canvas(bitmap))
                    val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "president-posting-review").apply { mkdirs() }
                    File(folder, "$width-$height-$scale-$state.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bitmap.recycle()
                }
                ui.updatePublishingState(0, false); assertFalse(ui.publish.isEnabled)
                // Redesign (2026-11-16): post type chips map to the Student feed's categories; the dashed zone adds photos.
                assertEquals("announcement", ui.category)
                ui.restoreCategory("event"); assertEquals("event", ui.category)
                ui.restoreCategory("not-a-type"); assertEquals("event", ui.category)
                ui.restoreCategory("announcement")
                assertEquals(R.id.btnAddPhoto, ui.addPhotos.id); assertTrue(ui.addPhotos.isClickable)
                ui.photos.visibility = View.GONE
                capture("empty")
                assertTrue("Footer is visible", ui.publish.getGlobalVisibleRect(android.graphics.Rect()))
                assertTrue(ui.publish.height >= 48 * density)
                ui.input.setText("  \n  "); ui.updatePublishingState(0, false); assertFalse(ui.publish.isEnabled)
                ui.updatePublishingState(1, false); assertTrue(ui.publish.isEnabled)
                ui.input.setText("Hello, CS Society!\n\nJoin us for our welcome workshop this Friday. Everyone is welcome.")
                ui.updatePublishingState(0, false); assertTrue(ui.publish.isEnabled)
                capture("ready")
                ui.photos.visibility = View.VISIBLE
                ui.previews.addView(android.widget.ImageView(context).apply {
                    setImageResource(R.drawable.campus_explore); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    contentDescription = "Test photo"
                }, android.widget.LinearLayout.LayoutParams(-1, CoordinatorKit.dp(context, 180)))
                ui.photoCount.text = "1 of 100 photos"
                capture("photo")
                ui.updatePublishingState(1, true)
                assertFalse(ui.publish.isEnabled); assertFalse(ui.addPhotos.isEnabled); assertFalse(ui.input.isEnabled)
                assertEquals("Publishing…", ui.publish.text.toString())
                ui.updatePublishingState(100, false); assertFalse(ui.addPhotos.isEnabled)
                ui.showComposer(false)
                assertEquals(View.GONE, ui.editor.visibility); assertEquals(View.GONE, (ui.publish.parent as View).visibility)
                ui.success.visibility = View.VISIBLE
                ui.status.text = "1 organization post"
                ui.feed.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
                ui.feed.adapter = FeedAdapter(mutableListOf(FeedPostModel(postId = "render-only", organizationId = "render-only", organizationName = "Computer Science Society",
                    posterName = "Paolo Cruz", posterRole = "admin", avatarInitials = "CS", timeAgo = "Just now", textContent = ui.input.text.toString())), {}, showOrganizationNames = true)
                capture("published")
                ui.feed.adapter = null
            }
        }
    }

    @Test fun phoneSharingAllowsEveryCompatibleAppAndChatsRecognizeOnlyValidLinks() {
        val direct = PostSharing.externalIntent("Organization\n\nUpdate")
        assertEquals(Intent.ACTION_SEND, direct.action); assertEquals("text/plain", direct.type)
        assertNull("The phone decides which compatible apps to show", direct.`package`)
        assertNull(direct.component)
        assertEquals("Organization\n\nUpdate", direct.getStringExtra(Intent.EXTRA_TEXT))
        instrumentation.runOnMainSync {
            val text = TextView(instrumentation.targetContext)
            PostSharing.bindMessage(text, "Open post in Univia:\nunivia://post/abc-123")
            assertEquals(text.currentTextColor, text.linkTextColors.defaultColor)
            assertEquals(1, (text.text as Spanned).getSpans(0, text.length(), ClickableSpan::class.java).size)
            PostSharing.bindMessage(text, "univia://post/../users")
            assertEquals(0, (text.text as Spanned).getSpans(0, text.length(), ClickableSpan::class.java).size)
        }
    }

    @Test fun redesignedCardsShowTheTypeARoseHeartAndAShareLabel() {
        instrumentation.runOnMainSync {
            val context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_Univia)
            for (layout in listOf(R.layout.item_feed_text_post, R.layout.item_feed_photo_post)) {
                val card = android.view.LayoutInflater.from(context).inflate(layout, null)
                PostCardStyle.apply(card); PostCardStyle.apply(card) // idempotent
                PostCardStyle.bind(card, FeedPostModel(postId = "render-only", organizationId = "render-only", posterRole = "admin", category = "event"))
                val badge = card.findViewById<TextView>(R.id.tvAudienceBadge) ?: card.findViewWithTag("post.card.badge")
                assertEquals("Event", badge.text.toString())
                PostCardStyle.bind(card, FeedPostModel(postId = "render-only", organizationId = "render-only", posterRole = "admin"))
                assertEquals("Older posts default to Announcement", "Announcement", badge.text.toString())
                assertEquals("Share", card.findViewById<TextView>(R.id.tvShareCount).text.toString())
                val heart = card.findViewById<android.widget.ImageView>(R.id.imgHeart)
                PostCardStyle.heart(heart, true)
                assertEquals(0xFFE11D48.toInt(), heart.imageTintList?.defaultColor)
                assertEquals("Unlike", heart.contentDescription.toString())
                PostCardStyle.heart(heart, false)
                assertEquals("Like", heart.contentDescription.toString())
            }
        }
    }

    @Test fun typeLabelIsNeverCutShortAndMovesToTheNextLineWhenTheRowIsFull() {
        instrumentation.runOnMainSync {
            val context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_Univia)
            val density = context.resources.displayMetrics.density
            // 300dp: small phones; 332dp: the card on the user's 360dp phone; 420dp: wide phones (all on one line).
            for (widthDp in listOf(300, 332, 420)) {
                val card = android.view.LayoutInflater.from(context).inflate(R.layout.item_feed_text_post, null)
                PostCardStyle.apply(card)
                PostCardStyle.bind(card, FeedPostModel(postId = "render-only", organizationId = "render-only", posterRole = "admin", pinned = true))
                val time = card.findViewById<TextView>(R.id.tvTimeAgo).apply { text = "1 day ago" }
                card.measure(View.MeasureSpec.makeMeasureSpec((widthDp * density).toInt(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                card.layout(0, 0, card.measuredWidth, card.measuredHeight)
                val meta = card.findViewWithTag<View>("post.card.meta")
                val badge = card.findViewWithTag<TextView>("post.card.badge")
                val separator = card.findViewWithTag<View>(MetaFlow.SEPARATOR)
                assertEquals("Announcement is shown in full at ${widthDp}dp", 0, badge.layout.getEllipsisCount(0))
                assertTrue("The label stays inside the row at ${widthDp}dp", badge.right <= meta.width)
                val sameLine = badge.top < time.bottom
                if (widthDp >= 420) assertTrue("Time and type share a line when there is room", sameLine)
                assertEquals("A \"·\" shows only between time and type on one line (${widthDp}dp)", sameLine, separator.width > 0)
            }
        }
    }

    @Test fun organizationAvatarLoadsUpdatesAndClearsWhenRemoved() {
        lateinit var ui: PresidentPostsUi
        val context = instrumentation.targetContext
        instrumentation.runOnMainSync {
            ui = PresidentPostsUi(ContextThemeWrapper(context, R.style.Theme_Univia), "Test organization", {}, {})
            ui.setOrganizationAvatar("android.resource://${context.packageName}/${R.drawable.campus_explore}")
        }
        fun awaitPhoto(previous: android.graphics.drawable.Drawable? = null) {
            val deadline = android.os.SystemClock.uptimeMillis() + 5000
            var loaded = false
            while (!loaded && android.os.SystemClock.uptimeMillis() < deadline) {
                instrumentation.runOnMainSync { loaded = ui.avatarPhoto.drawable != null && ui.avatarPhoto.drawable !== previous }
                if (!loaded) Thread.sleep(50)
            }
            assertTrue("The current organization image should load", loaded)
        }
        awaitPhoto()
        var previous: android.graphics.drawable.Drawable? = null
        instrumentation.runOnMainSync {
            previous = ui.avatarPhoto.drawable
            ui.setOrganizationAvatar("android.resource://${context.packageName}/${R.drawable.campus_entrance_sideview}")
        }
        awaitPhoto(previous)
        instrumentation.runOnMainSync {
            ui.setOrganizationAvatar("")
            assertNull("Removed photos must reveal the initials, not a stale image", ui.avatarPhoto.drawable)
        }
    }
}
