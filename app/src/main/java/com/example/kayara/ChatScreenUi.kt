package com.example.kayara

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import com.bumptech.glide.Glide
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.example.kayara.CoordinatorKit as K

/** Device-only chat choices, per account: what this phone shares in its reader record, and hidden notices. */
object ChatPrivacy {
    private fun prefs(c: Context) = c.getSharedPreferences("chat_privacy", Context.MODE_PRIVATE)
    fun receipts(c: Context, uid: String) = prefs(c).getBoolean("$uid/receipts", true)
    fun active(c: Context, uid: String) = prefs(c).getBoolean("$uid/active", true)
    fun setReceipts(c: Context, uid: String, on: Boolean) = prefs(c).edit().putBoolean("$uid/receipts", on).apply()
    fun setActive(c: Context, uid: String, on: Boolean) = prefs(c).edit().putBoolean("$uid/active", on).apply()
    /** A hidden pinned notice stays hidden until a different message (or a new pin) takes its place. */
    fun pinHidden(c: Context, uid: String, room: String, key: String) = prefs(c).getString("$uid/pin/$room", "") == key
    fun hidePin(c: Context, uid: String, room: String, key: String) = prefs(c).edit().putString("$uid/pin/$room", key).apply()
}

/** The welcome card at the top of a conversation. */
data class ChatIntro(val title: String, val badge: String, val body: String, val avatarUrl: String = "",
                     val monogram: String = "", val seed: String = "")

/** Colours and shapes of the conversation (user's design, 2026-11-17). */
internal object ChatStyle {
    val GREEN = 0xFF15803D.toInt()
    val ONLINE = 0xFF22C55E.toInt()
    val SEEN = 0xFFBFE3FF.toInt()
    val ORANGE = 0xFFC2410C.toInt()
    private val MINE = intArrayOf(0xFF8B5CF6.toInt(), 0xFF6D28D9.toInt())

    private fun radii(c: Context, tl: Int, tr: Int, br: Int, bl: Int): FloatArray {
        val corners = intArrayOf(tl, tl, tr, tr, br, br, bl, bl)
        return FloatArray(8) { K.dp(c, corners[it]).toFloat() }
    }

    /** Runs of messages from one sender share a straighter edge; the last one keeps the tail corner. */
    fun mineBubble(c: Context, first: Boolean, last: Boolean): Drawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, MINE).apply { cornerRadii = radii(c, 20, if (first) 20 else 8, if (last) 6 else 8, 20) }
    fun otherBubble(c: Context, first: Boolean, last: Boolean): Drawable = GradientDrawable().apply {
        setColor(Color.WHITE); setStroke(maxOf(1, K.dp(c, 1)), 0xFFEAE2F5.toInt())
        cornerRadii = radii(c, if (first) 20 else 8, 20, 20, if (last) 6 else 8)
    }
    fun dot(c: Context, color: Int, ring: Boolean = true) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL; setColor(color); if (ring) setStroke(K.dp(c, 2), Color.WHITE)
    }
    fun ring(c: Context) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(K.dp(c, 2), 0xFFC4B1F4.toInt()) }
    fun pill(view: TextView, bg: Int = K.Pill.VIOLET.bg, fg: Int = K.Pill.VIOLET.fg) {
        view.setTextColor(fg); view.background = GradientDrawable().apply { setColor(bg); cornerRadius = K.dp(view.context, 999).toFloat() }
    }
    /** "ADMIN" is how the President's messages are stored; members see the role, not the code. */
    fun roleLabel(role: String): String = when {
        role.equals("ADMIN", true) || role.equals("Org Manager", true) -> "President"
        else -> role.trim()
    }
    fun initials(name: String): String = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        .take(2).joinToString("") { it.take(1) }.uppercase().ifBlank { "M" }
    /** "● 3 active" in green. */
    fun activeLabel(c: Context, count: Int): CharSequence = K.withIcon(c, R.drawable.co_ic_dot, ONLINE, "$count active", 12f)

    /** Styles activity_chat: backdrop, raised header buttons, ringed avatar, pinned notice and composer. */
    fun styleScreen(root: View) {
        val c = root.context
        val deep = c.getColor(R.color.co_deep)
        val muted = c.getColor(R.color.co_ink_secondary)
        root.background = StudentBackdropDrawable(c.resources, true)
        listOf(R.id.btnChatBack, R.id.btnChatSettings).forEach { id ->
            root.findViewById<ImageView>(id).apply { imageTintList = ColorStateList.valueOf(deep); background = K.surface(c, CoordinatorSurface.RAISED, 22f) }
        }
        root.findViewById<View>(R.id.chatAvatarRing).background = ring(c)
        root.findViewById<View>(R.id.tvChatOrgAvatar).background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(K.Pill.VIOLET.fg) }
        root.findViewById<View>(R.id.chatOnlineDot).background = dot(c, ONLINE)
        root.findViewById<TextView>(R.id.tvChatTitle).apply {
            setTextColor(deep)
            // Long organization names shrink to 13sp before they are shortened with "…".
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 13, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        root.findViewById<TextView>(R.id.tvChatSubtitle).setTextColor(muted)
        root.findViewById<TextView>(R.id.tvChatActive).setTextColor(GREEN)
        root.findViewById<View>(R.id.chatHeaderLine).setBackgroundColor(c.getColor(R.color.co_line))

        root.findViewById<View>(R.id.chatPinned).background = K.surface(c, CoordinatorSurface.GLASS, 18f)
        root.findViewById<ImageView>(R.id.chatPinnedIcon).apply {
            imageTintList = ColorStateList.valueOf(ORANGE)
            background = GradientDrawable().apply { setColor(K.Tone.ORANGE.bg); cornerRadius = K.dp(c, 12).toFloat() }
        }
        root.findViewById<TextView>(R.id.chatPinnedLabel).setTextColor(ORANGE)
        root.findViewById<TextView>(R.id.chatPinnedText).setTextColor(deep)
        listOf(R.id.chatPinnedExpand, R.id.chatPinnedClose).forEach { root.findViewById<ImageView>(it).imageTintList = ColorStateList.valueOf(muted) }

        root.findViewById<View>(R.id.chatComposer).setBackgroundColor(0xF2F7F3FC.toInt())
        root.findViewById<View>(R.id.chatAttachTray).setBackgroundColor(0xF2F7F3FC.toInt())
        root.findViewById<TextView>(R.id.chatAttachStatus).setTextColor(muted)
        root.findViewById<ImageView>(R.id.btnChatAttach).apply {
            imageTintList = ColorStateList.valueOf(c.getColor(R.color.co_violet)); background = K.surface(c, CoordinatorSurface.RAISED, 22f)
        }
        root.findViewById<android.widget.EditText>(R.id.etChatMessage).apply {
            background = K.surface(c, CoordinatorSurface.RECESSED, 24f)
            setPadding(K.dp(c, 18), K.dp(c, 11), K.dp(c, 18), K.dp(c, 11))
            setTextColor(c.getColor(R.color.co_ink)); setHintTextColor(0xFF6B5B7D.toInt())
        }
        root.findViewById<ImageView>(R.id.btnChatSend).apply {
            // Violet like your own bubbles (it was the blue action gradient, the only blue on the screen).
            background = K.surface(c, CoordinatorSurface.SELECTED, 24f); imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
    }

    /** A round avatar (photo or monogram) in a soft violet ring. */
    fun ringedAvatar(c: Context, url: String, monogram: String, seed: String, sizeDp: Int): FrameLayout = FrameLayout(c).apply {
        background = ring(c); val pad = K.dp(c, 3); setPadding(pad, pad, pad, pad)
        addView(K.monogram(c, monogram.ifBlank { "ORG" }.take(3), K.orgColor(seed.ifBlank { monogram }), sizeDp - 6), FrameLayout.LayoutParams(-1, -1))
        if (url.isNotBlank()) addView(ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; Glide.with(this).load(url).circleCrop().into(this) }, FrameLayout.LayoutParams(-1, -1))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        layoutParams = LinearLayout.LayoutParams(K.dp(c, sizeDp), K.dp(c, sizeDp))
    }
}

/** The welcome card: avatar, "Official … Channel", "Welcome to …" and who the conversation is for. */
internal object ChatIntroCard {
    private const val TAG_AVATAR = "chat.intro.avatar"
    private const val TAG_BADGE = "chat.intro.badge"
    private const val TAG_TITLE = "chat.intro.title"
    private const val TAG_BODY = "chat.intro.body"
    const val TAG_EMPTY = "chat.intro.empty"

    fun create(parent: ViewGroup): View {
        val c = parent.context
        val card = K.column(c).apply {
            gravity = Gravity.CENTER_HORIZONTAL; background = K.surface(c, CoordinatorSurface.GLASS, 22f)
            setPadding(K.dp(c, 18), K.dp(c, 18), K.dp(c, 18), K.dp(c, 18))
            layoutParams = ViewGroup.MarginLayoutParams(-1, -2).apply { bottomMargin = K.dp(c, 6) }
        }
        card.addView(FrameLayout(c).apply { tag = TAG_AVATAR }, LinearLayout.LayoutParams(K.dp(c, 64), K.dp(c, 64)).apply { bottomMargin = K.dp(c, 10) })
        card.addView(K.text(c, "", 11.5f, 1).apply { tag = TAG_BADGE; setPadding(K.dp(c, 10), K.dp(c, 4), K.dp(c, 12), K.dp(c, 4)); ChatStyle.pill(this) },
            LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = K.dp(c, 10) })
        card.addView(K.text(c, "", 16f, 1, c.getColor(R.color.co_deep)).apply { tag = TAG_TITLE; gravity = Gravity.CENTER; ViewCompat.setAccessibilityHeading(this, true) },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = K.dp(c, 4) })
        card.addView(K.secondary(c, "", 13f).apply { tag = TAG_BODY; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2))
        card.addView(K.secondary(c, "No messages yet. Say hello!", 12.5f).apply { tag = TAG_EMPTY; gravity = Gravity.CENTER; visibility = View.GONE },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = K.dp(c, 12) })
        return card
    }

    fun bind(card: View, intro: ChatIntro, empty: Boolean) {
        val c = card.context
        card.findViewWithTag<FrameLayout>(TAG_AVATAR)?.let { holder ->
            val key = "${intro.avatarUrl}|${intro.monogram}"
            if (holder.getTag(R.id.chatIntroAvatarKey) != key) {
                holder.setTag(R.id.chatIntroAvatarKey, key); holder.removeAllViews()
                holder.addView(ChatStyle.ringedAvatar(c, intro.avatarUrl, intro.monogram, intro.seed, 64), FrameLayout.LayoutParams(-1, -1))
            }
        }
        card.findViewWithTag<TextView>(TAG_BADGE)?.text = K.withIcon(c, R.drawable.co_ic_shield, K.Pill.VIOLET.fg, intro.badge, 11.5f)
        card.findViewWithTag<TextView>(TAG_TITLE)?.text = intro.title
        card.findViewWithTag<TextView>(TAG_BODY)?.text = intro.body
        card.findViewWithTag<View>(TAG_EMPTY)?.visibility = if (empty) View.VISIBLE else View.GONE
    }

    /** "Nov 14" between days. */
    fun day(parent: ViewGroup): TextView {
        val c = parent.context
        return K.text(c, "", 12f, 1, c.getColor(R.color.co_ink_secondary)).apply {
            gravity = Gravity.CENTER; setPadding(K.dp(c, 14), K.dp(c, 5), K.dp(c, 14), K.dp(c, 5))
            background = GradientDrawable().apply { setColor(0xEBFFFFFF.toInt()); cornerRadius = K.dp(c, 999).toFloat(); setStroke(maxOf(1, K.dp(c, 1)), 0xFFE9E1F5.toInt()) }
            ViewCompat.setAccessibilityHeading(this, true)
        }
    }
}

/** Settings for one conversation: who is in it and who is active, and what this member shares. */
internal object ChatSettingsSheet {
    data class Model(val intro: ChatIntro, val subtitle: String, val members: List<ChatMember>, val membersNote: String,
                     val active: Set<String>, val me: String, val receipts: Boolean, val activeStatus: Boolean)

    fun show(activity: Activity, model: Model, onReceipts: (Boolean) -> Unit, onActive: (Boolean) -> Unit): BottomSheetDialog {
        val c: Context = activity
        return sheet(c) { content, _ ->
            K.add(content, K.text(c, "Chat settings", 17f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, 12)
            val card = K.card(content, 16)
            val active = model.active.size
            K.identity(card, ChatStyle.ringedAvatar(c, model.intro.avatarUrl, model.intro.monogram, model.intro.seed, 52), model.intro.title,
                model.subtitle, if (active > 0) K.text(c, ChatStyle.activeLabel(c, active), 12f, 1, ChatStyle.GREEN) else null)

            K.section(content, "Privacy")
            val privacy = K.group(content, 16)
            toggle(privacy, R.drawable.co_ic_check_circle, "Read receipts",
                "Members can see when you've read their messages.", model.receipts, R.id.chatSettingsReceipts, onReceipts)
            toggle(privacy, R.drawable.co_ic_users, "Active status",
                "Members can see when you have this chat open.", model.activeStatus, R.id.chatSettingsActive, onActive)

            if (model.members.isEmpty()) {
                if (model.membersNote.isNotBlank()) { K.section(content, "Members"); K.note(content, model.membersNote) }
                return@sheet
            }
            K.section(content, "Members (${model.members.size})")
            val list = K.group(content, 8)
            model.members.sortedWith(compareByDescending<ChatMember> { it.uid in model.active }
                .thenBy { if (it.role == "President") 0 else if (it.staff) 1 else 2 }.thenBy { it.name.lowercase() })
                .forEach { member ->
                    val lead = FrameLayout(c).apply {
                        addView(K.personAvatar(c, member.name, "", 40), FrameLayout.LayoutParams(-1, -1))
                        if (member.uid in model.active) addView(View(c).apply { background = ChatStyle.dot(c, ChatStyle.ONLINE) },
                            FrameLayout.LayoutParams(K.dp(c, 12), K.dp(c, 12), Gravity.BOTTOM or Gravity.END))
                        layoutParams = LinearLayout.LayoutParams(K.dp(c, 40), K.dp(c, 40))
                    }
                    val name = if (member.uid == model.me) "${member.name} (you)" else member.name
                    val status = if (member.uid in model.active) "Active now" else null
                    K.row(list, lead, name, K.joinMeta(member.role.ifBlank { "Member" }, status))
                }
            K.fine(content, "Active status and read receipts show for members using this version of Univia who share them.", 0)
        }.also { it.show() }
    }

    private fun toggle(group: LinearLayout, icon: Int, title: String, body: String, value: Boolean, id: Int, changed: (Boolean) -> Unit) {
        val c = group.context
        val switch = SwitchCompat(c).apply {
            this.id = id; isChecked = value; contentDescription = title
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(c.getColor(R.color.co_violet), Color.WHITE))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(0x806D28D9.toInt(), 0xFFD9D2E4.toInt()))
            setOnCheckedChangeListener { _, on -> changed(on) }
        }
        val row = K.row(group, K.tile(c, icon, K.Tone.VIOLET), title, body, switch)
        row.isClickable = true; row.setOnClickListener { switch.toggle() }
    }

    internal fun sheet(c: Context, build: (LinearLayout, BottomSheetDialog) -> Unit): BottomSheetDialog {
        val dialog = BottomSheetDialog(c)
        val content = K.column(c).apply { setPadding(K.dp(c, 20), K.dp(c, 10), K.dp(c, 20), K.dp(c, 24)) }
        content.addView(View(c).apply { background = GradientDrawable().apply { setColor(0xFFCFC2DF.toInt()); cornerRadius = K.dp(c, 2).toFloat() } },
            LinearLayout.LayoutParams(K.dp(c, 40), K.dp(c, 4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = K.dp(c, 16) })
        build(content, dialog)
        val scroll = NestedScrollView(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.WHITE, 0xFFF7F2FC.toInt())).apply {
                val r = K.dp(c, 28).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            addView(content, ViewGroup.LayoutParams(-1, -2))
        }
        dialog.setContentView(scroll)
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED; dialog.behavior.skipCollapsed = true
        }
        return dialog
    }
}

/** Who has read one of my messages, newest first. */
internal object ChatSeenSheet {
    fun show(c: Context, text: String, rows: List<Pair<String, Long>>, receiptsOn: Boolean): BottomSheetDialog {
        val dialog = ChatSettingsSheet.sheet(c) { content, _ ->
            K.add(content, K.text(c, "Seen by", 17f, 1, c.getColor(R.color.co_deep)).apply { ViewCompat.setAccessibilityHeading(this, true) }, 4)
            K.add(content, K.secondary(c, text.replace('\n', ' '), 13f).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }, 14)
            if (rows.isEmpty()) {
                K.note(content, "No one has read this message yet.")
            } else {
                val list = K.group(content, 12)
                rows.forEach { (name, at) -> K.row(list, K.personAvatar(c, name, "", 40), name, "Read ${ChatTimeline.dayLabel(at)}, ${ChatTimeline.time(at)}") }
            }
            K.fine(content, if (receiptsOn) "Only members who share read receipts appear here."
                else "You've turned off read receipts, so others don't see when you read. You can change this in Chat settings.", 0)
        }
        dialog.show()
        return dialog
    }
}
