package com.example.kayara

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The redesigned conversation (user's design, 2026-11-17), rendered with in-test messages only: nothing is
 * read from or written to the database.
 */
@RunWith(AndroidJUnit4::class)
class ChatScreenUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val now = System.currentTimeMillis()
    private val messages = listOf(
        ChatMessageModel("p1", "pres", "Computer Science Guild", "ADMIN", "", "Reminder: bring your shirt size to Friday's assembly.", now - 3_600_000),
        ChatMessageModel("a1", "ana", "Ana Cruz", "VP Internal", "", "Hi everyone!", now - 3_000_000),
        ChatMessageModel("a2", "ana", "Ana Cruz", "VP Internal", "", "We meet in CS Lab 1 at 4 PM.", now - 2_950_000),
        ChatMessageModel("m1", "me", "Me", "", "", "Noted!", now - 2_000_000),
        ChatMessageModel("m2", "me", "Me", "", "", "Let's also finalize the committee roster after the sizing check.", now - 60_000))
    private val names = mapOf("ana" to "Ana Cruz", "ben" to "Ben Reyes")

    private fun capture(root: View, name: String) {
        // With the screen off nothing is laid out; lay the screen out at phone size so the image still renders.
        if (root.width == 0 || root.height == 0) {
            val metrics = root.resources.displayMetrics
            root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        }
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "chat-redesign").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    /** Creates and binds one row the way the list would, so every row can be checked regardless of screen height. */
    private fun bind(adapter: ChatAdapter, parent: RecyclerView, position: Int): RecyclerView.ViewHolder =
        adapter.onCreateViewHolder(parent, adapter.getItemViewType(position)).also { adapter.onBindViewHolder(it, position) }

    @Test fun photosShowInBubblesAndPhotoOnlyMessagesHideTheirFallbackText() {
        // https links on a reserved domain: nothing is uploaded or downloaded.
        val photo = { i: Int -> "https://example.invalid/photo-$i.jpg" }
        val photoMessages = listOf(
            ChatMessageModel("ph1", "ana", "Ana Cruz", "", "", "Sent a photo", now - 120_000, imageRefs = listOf(photo(1)), photoOnly = true),
            ChatMessageModel("ph2", "me", "Me", "", "", "Shirt sizes from today", now - 60_000, imageRefs = (1..5).map(photo)))
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.layoutInflater.inflate(R.layout.activity_chat, null)
                activity.setContentView(root)
                ChatStyle.styleScreen(root)
                root.findViewById<View>(R.id.btnChatAttach).let {
                    assertEquals(View.VISIBLE, it.visibility); assertEquals("Add photos", it.contentDescription)
                }
                val list = root.findViewById<RecyclerView>(R.id.rvChat).apply { layoutManager = LinearLayoutManager(activity) }
                val adapter = ChatAdapter("me").also { list.adapter = it }
                val rows = ChatTimeline.rows(photoMessages, "me", emptyList(), now)
                adapter.submit(rows)
                fun position(id: String) = rows.indexOfFirst { it is ChatRow.Message && it.message.id == id }

                val single = bind(adapter, list, position("ph1")).itemView
                val singlePhotos = single.findViewById<ViewGroup>(R.id.chatPhotos)
                assertEquals(View.VISIBLE, singlePhotos.visibility)
                assertEquals("One photo is one tile", 1, singlePhotos.childCount)
                assertEquals("\"Sent a photo\" is only for older apps", View.GONE, single.findViewById<View>(R.id.tvChatText).visibility)

                val grid = bind(adapter, list, position("ph2")).itemView
                val gridPhotos = grid.findViewById<ViewGroup>(R.id.chatPhotos)
                assertEquals("Five photos show as two rows of two", 2, gridPhotos.childCount)
                assertEquals("Photo 4, and 1 more", (gridPhotos.getChildAt(1) as ViewGroup).getChildAt(1).contentDescription)
                assertEquals("The caption stays", View.VISIBLE, grid.findViewById<View>(R.id.tvChatText).visibility)
                assertEquals("Shirt sizes from today", grid.findViewById<TextView>(R.id.tvChatText).text.toString())
                capture(root, "photos-composer")
            }
        }
    }

    @Test fun conversationShowsReceiptsRolesGroupsAndSettings() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var root: View
            lateinit var adapter: ChatAdapter
            val readers = listOf(ChatReader("ana", readAt = now - 30_000, activeAt = now - 10_000), ChatReader("ben", readAt = now - 2_500_000))
            scenario.onActivity { activity ->
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                root = activity.layoutInflater.inflate(R.layout.activity_chat, null)
                activity.setContentView(root); UniviaInsets.apply(activity)
                ChatStyle.styleScreen(root)
                root.findViewById<TextView>(R.id.tvChatTitle).text = "Computer Science Guild"
                root.findViewById<TextView>(R.id.tvChatSubtitle).text = "24 members"
                root.findViewById<TextView>(R.id.tvChatActive).apply { visibility = View.VISIBLE; text = ChatStyle.activeLabel(activity, 1) }
                root.findViewById<View>(R.id.chatOnlineDot).visibility = View.VISIBLE
                root.findViewById<TextView>(R.id.tvChatOrgAvatar).text = "CSG"
                root.findViewById<View>(R.id.chatPinned).visibility = View.VISIBLE
                root.findViewById<TextView>(R.id.chatPinnedLabel).text = "PINNED NOTICE · President"
                root.findViewById<TextView>(R.id.chatPinnedText).text = "General Assembly and uniform sizing on Friday"
                adapter = ChatAdapter("me").apply { nameOf = { names[it] ?: "Member" } }
                root.findViewById<RecyclerView>(R.id.rvChat).apply {
                    layoutManager = LinearLayoutManager(activity).apply { stackFromEnd = true }
                    this.adapter = adapter
                }
                adapter.setIntro(ChatIntro("Welcome to Computer Science Guild", "Official CSG Channel",
                    "Official space for BISU Balilihan CSG members & officers.", monogram = "CSG", seed = "csg"))
                adapter.submit(ChatTimeline.rows(messages, "me", readers, now))
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val list = root.findViewById<RecyclerView>(R.id.rvChat)
                val rows = ChatTimeline.rows(messages, "me", readers, now)
                fun position(id: String) = rows.indexOfFirst { it is ChatRow.Message && it.message.id == id }

                // Header: Chat settings replaces the old icon; one other member is active.
                root.findViewById<View>(R.id.btnChatSettings).let {
                    assertEquals(View.VISIBLE, it.visibility); assertEquals("Chat settings", it.contentDescription)
                }
                assertTrue(root.findViewById<TextView>(R.id.tvChatActive).text.toString().endsWith("1 active"))

                // Welcome card and day divider.
                assertTrue(rows.first() is ChatRow.Intro)
                val intro = bind(adapter, list, 0).itemView
                assertEquals("Welcome to Computer Science Guild", intro.findViewWithTag<TextView>("chat.intro.title").text.toString())
                assertEquals(View.GONE, intro.findViewWithTag<View>(ChatIntroCard.TAG_EMPTY).visibility)
                assertEquals("Today", ((bind(adapter, list, 1).itemView as ViewGroup).getChildAt(0) as TextView).text.toString())

                // Others: the President's stored "ADMIN" reads as a role; a run shows the name once and the avatar last.
                val president = bind(adapter, list, position("p1")).itemView
                assertEquals("President", president.findViewById<TextView>(R.id.tvChatRole).text.toString())
                val firstOfRun = bind(adapter, list, position("a1")).itemView
                val lastOfRun = bind(adapter, list, position("a2")).itemView
                assertEquals(View.VISIBLE, firstOfRun.findViewById<View>(R.id.chatSenderRow).visibility)
                assertEquals(View.INVISIBLE, firstOfRun.findViewById<View>(R.id.chatAvatar).visibility)
                assertEquals(View.GONE, lastOfRun.findViewById<View>(R.id.chatSenderRow).visibility)
                assertEquals(View.VISIBLE, lastOfRun.findViewById<View>(R.id.chatAvatar).visibility)
                assertEquals("VP Internal", firstOfRun.findViewById<TextView>(R.id.tvChatRole).text.toString())

                // Mine: two checks when read, "Seen by" only under the newest.
                val older = bind(adapter, list, position("m1")).itemView
                val newest = bind(adapter, list, position("m2")).itemView
                assertEquals("Seen", older.findViewById<ImageView>(R.id.imgChatReceipt).contentDescription)
                assertEquals(View.GONE, older.findViewById<View>(R.id.tvChatSeen).visibility)
                assertEquals("Seen", newest.findViewById<ImageView>(R.id.imgChatReceipt).contentDescription)
                assertEquals("Seen by Ana", newest.findViewById<TextView>(R.id.tvChatSeen).text.toString())
                capture(root, "conversation")

                // Nobody has read it yet: one check, no "Seen by".
                val unread = ChatAdapter("me")
                unread.submit(ChatTimeline.rows(messages, "me", emptyList(), now))
                val sent = bind(unread, list, position("m2")).itemView
                assertEquals("Sent", sent.findViewById<ImageView>(R.id.imgChatReceipt).contentDescription)
                assertEquals(View.GONE, sent.findViewById<View>(R.id.tvChatSeen).visibility)

                // Chat settings: privacy switches reflect and change this member's choices.
                var receipts: Boolean? = null
                val dialog = ChatSettingsSheet.show(activity, ChatSettingsSheet.Model(
                    ChatIntro("Computer Science Guild", "Official CSG Channel", "", monogram = "CSG", seed = "csg"), "Group chat · 3 members",
                    listOf(ChatMember("me", "Me", "Member"), ChatMember("ana", "Ana Cruz", "VP Internal", true), ChatMember("pres", "CSG President", "President", true)),
                    "", setOf("ana"), "me", receipts = true, activeStatus = false), onReceipts = { receipts = it }, onActive = {})
                val receiptSwitch = dialog.findViewById<SwitchCompat>(R.id.chatSettingsReceipts)!!
                assertTrue(receiptSwitch.isChecked)
                assertFalse(dialog.findViewById<SwitchCompat>(R.id.chatSettingsActive)!!.isChecked)
                capture((dialog.findViewById<View>(R.id.chatSettingsReceipts)!!.rootView), "settings")
                receiptSwitch.performClick()
                assertEquals(false, receipts)
                dialog.dismiss()
            }
        }
    }
}
