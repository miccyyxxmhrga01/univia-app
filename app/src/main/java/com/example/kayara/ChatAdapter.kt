package com.example.kayara

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.CoordinatorKit as K

/**
 * The conversation (user's design, 2026-11-17): a welcome card, day dividers, runs of messages grouped by
 * sender, and on my messages the time with a read receipt (one check sent, two checks seen) plus
 * "Seen by …" under my newest message. Rows come from [ChatTimeline.rows].
 */
class ChatAdapter(
    private val currentUid: String
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_MINE = 1
        private const val TYPE_OTHER = 2
        private const val TYPE_INTRO = 3
        private const val TYPE_DAY = 4
        private val MINE_TIME = 0xD9FFFFFF.toInt()
    }

    private var rows: List<ChatRow> = listOf(ChatRow.Intro)
    private var intro = ChatIntro("Organization", "Official channel", "")
    private var loaded = false

    /** The name shown in "Seen by …" for a member's uid. */
    var nameOf: (String) -> String = { "Member" }
    var onSeenClick: ((ChatMessageModel, List<ChatReader>) -> Unit)? = null
    var onLongPress: ((View, ChatMessageModel) -> Unit)? = null

    private val db = SupabaseDatabase.getInstance()

    // senderId -> karon nga profile picture
    private val avatarCache = mutableMapOf<String, String>()
    private val requested = mutableSetOf<String>()

    inner class MineViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val bubble: View = itemView.findViewById(R.id.chatBubble)
        val photos: android.widget.LinearLayout = itemView.findViewById(R.id.chatPhotos)
        val tvText: TextView = itemView.findViewById(R.id.tvChatText)
        val tvTime: TextView = itemView.findViewById(R.id.tvChatTime)
        val receipt: ImageView = itemView.findViewById(R.id.imgChatReceipt)
        val seen: TextView = itemView.findViewById(R.id.tvChatSeen)
    }

    inner class OtherViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val avatar: View = itemView.findViewById(R.id.chatAvatar)
        val tvAvatar: TextView = itemView.findViewById(R.id.tvChatAvatar)
        val imgAvatar: ImageView = itemView.findViewById(R.id.imgChatAvatar)
        val senderRow: View = itemView.findViewById(R.id.chatSenderRow)
        val tvSender: TextView = itemView.findViewById(R.id.tvChatSender)
        val tvRole: TextView = itemView.findViewById(R.id.tvChatRole)
        val bubble: View = itemView.findViewById(R.id.chatBubble)
        val photos: android.widget.LinearLayout = itemView.findViewById(R.id.chatPhotos)
        val tvText: TextView = itemView.findViewById(R.id.tvChatText)
        val tvTime: TextView = itemView.findViewById(R.id.tvChatTime)
    }

    private class Holder(itemView: View) : RecyclerView.ViewHolder(itemView)

    override fun getItemViewType(position: Int): Int = when (val row = rows[position]) {
        ChatRow.Intro -> TYPE_INTRO
        is ChatRow.Day -> TYPE_DAY
        is ChatRow.Message -> if (row.mine) TYPE_MINE else TYPE_OTHER
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val inflater = LayoutInflater.from(c)
        return when (viewType) {
            TYPE_INTRO -> Holder(ChatIntroCard.create(parent))
            TYPE_DAY -> Holder(FrameLayout(c).apply {
                layoutParams = RecyclerView.LayoutParams(-1, -2)
                setPadding(0, K.dp(c, 14), 0, K.dp(c, 4))
                addView(ChatIntroCard.day(this), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL))
            })
            TYPE_MINE -> MineViewHolder(inflater.inflate(R.layout.item_chat_mine, parent, false)).apply {
                tvTime.setTextColor(MINE_TIME)
                seen.setTextColor(c.getColor(R.color.co_ink_secondary))
            }
            else -> OtherViewHolder(inflater.inflate(R.layout.item_chat_other, parent, false)).apply {
                tvSender.setTextColor(c.getColor(R.color.co_deep))
                ChatStyle.pill(tvRole)
                tvTime.setTextColor(c.getColor(R.color.co_ink_secondary))
                tvAvatar.setTextColor(K.Pill.VIOLET.fg)
                tvAvatar.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFEDE6FB.toInt()) }
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = rows[position]
        val c = holder.itemView.context
        when {
            row is ChatRow.Intro -> ChatIntroCard.bind(holder.itemView, intro, empty = loaded && rows.none { it is ChatRow.Message })
            row is ChatRow.Day -> ((holder.itemView as FrameLayout).getChildAt(0) as TextView).text = row.label
            row is ChatRow.Message && holder is MineViewHolder -> bindMine(holder, row)
            row is ChatRow.Message && holder is OtherViewHolder -> bindOther(holder, row)
        }
        // Runs of one sender sit close together; a new sender starts with more space.
        if (row is ChatRow.Message) holder.itemView.setPadding(holder.itemView.paddingLeft, K.dp(c, if (row.first) 10 else 3),
            holder.itemView.paddingRight, 0)
    }

    private fun bindMine(holder: MineViewHolder, row: ChatRow.Message) {
        val c = holder.itemView.context
        val message = row.message
        holder.bubble.background = ChatStyle.mineBubble(c, row.first, row.last)
        holder.tvText.setTextColor(android.graphics.Color.WHITE)
        bindBody(holder.photos, holder.tvText, message)
        holder.tvTime.text = time(c, message, MINE_TIME)
        val seen = row.seen.isNotEmpty()
        holder.receipt.setImageResource(if (seen) R.drawable.co_ic_check_double else R.drawable.co_ic_check)
        holder.receipt.imageTintList = ColorStateList.valueOf(if (seen) ChatStyle.SEEN else 0xCCFFFFFF.toInt())
        holder.receipt.contentDescription = if (seen) "Seen" else "Sent"
        if (row.showSeen && seen) {
            holder.seen.visibility = View.VISIBLE
            holder.seen.text = ChatReceipts.seenLabel(row.seen.map { ChatReceipts.firstName(nameOf(it.uid)) })
            holder.seen.setOnClickListener { onSeenClick?.invoke(message, row.seen) }
        } else {
            holder.seen.visibility = View.GONE
            holder.seen.setOnClickListener(null)
        }
        holder.bubble.setOnLongClickListener { view -> onLongPress?.let { it(view, message); true } ?: false }
    }

    private fun bindOther(holder: OtherViewHolder, row: ChatRow.Message) {
        val c = holder.itemView.context
        val message = row.message
        holder.bubble.background = ChatStyle.otherBubble(c, row.first, row.last)
        holder.tvText.setTextColor(c.getColor(R.color.co_ink))
        bindBody(holder.photos, holder.tvText, message)
        holder.tvTime.text = time(c, message, c.getColor(R.color.co_ink_secondary))
        holder.senderRow.visibility = if (row.first) View.VISIBLE else View.GONE
        holder.tvSender.text = message.senderName
        val role = ChatStyle.roleLabel(message.senderRole)
        holder.tvRole.visibility = if (role.isNotBlank()) View.VISIBLE else View.GONE
        holder.tvRole.text = role
        // The avatar marks the end of a run; earlier messages keep its space so bubbles line up.
        holder.avatar.visibility = if (row.last) View.VISIBLE else View.INVISIBLE
        holder.tvAvatar.text = ChatStyle.initials(message.senderName)
        val url = avatarCache[message.senderId] ?: message.senderPhotoUrl
        if (url.isNotBlank()) {
            holder.imgAvatar.visibility = View.VISIBLE
            holder.tvAvatar.visibility = View.GONE
            Glide.with(holder.imgAvatar.context).load(url).circleCrop().into(holder.imgAvatar)
        } else {
            Glide.with(holder.imgAvatar.context).clear(holder.imgAvatar)
            holder.imgAvatar.setImageDrawable(null)
            holder.imgAvatar.visibility = View.GONE
            holder.tvAvatar.visibility = View.VISIBLE
        }
        loadAvatar(message.senderId, message.senderRole)
        holder.bubble.setOnLongClickListener { view -> onLongPress?.let { it(view, message); true } ?: false }
    }

    /** Photos (tap to open full screen) above the caption; a photo with no caption shows no text. */
    private fun bindBody(photos: android.widget.LinearLayout, text: TextView, message: ChatMessageModel) {
        ChatPhotos.bind(photos, message.imageRefs) { index -> ChatPhotos.view(photos.context, message.imageRefs, index) }
        val caption = !(message.photoOnly && message.imageRefs.isNotEmpty())
        text.visibility = if (caption) View.VISIBLE else View.GONE
        (photos.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin = K.dp(photos.context, if (caption) 8 else 4)
        if (caption) PostSharing.bindMessage(text, message.text)
    }

    /** "4:21 PM", or "Pinned · 4:21 PM" with a pin when the message is the pinned notice. */
    private fun time(c: android.content.Context, message: ChatMessageModel, color: Int): CharSequence {
        val label = ChatTimeline.time(message.timeMillis)
        return if (message.pinned) K.withIcon(c, R.drawable.co_ic_pin, color, "Pinned · $label", 11f) else label
    }

    override fun getItemCount(): Int = rows.size

    fun submit(rows: List<ChatRow>, loaded: Boolean = true) {
        this.rows = rows
        this.loaded = loaded
        notifyDataSetChanged()
    }

    fun setIntro(intro: ChatIntro) {
        if (intro == this.intro) return
        this.intro = intro
        notifyItemChanged(0)
    }

    // =========================================================
    // CURRENT PROFILE PICTURE
    // 1. Personal nga picture sa user (profileImageUrl)
    // 2. Admin nga walay personal: picture sa iyang organization
    // =========================================================

    private fun loadAvatar(senderId: String, role: String) {
        if (senderId.isBlank() || !requested.add(senderId)) return
        db.collection("users").document(senderId).get()
            .addOnSuccessListener { user ->
                val own = user.getString("profileImageUrl")?.takeIf { it.isNotBlank() }
                    ?: user.getString("avatarUrl")?.takeIf { it.isNotBlank() }
                if (own != null) {
                    avatarCache[senderId] = own
                    notifyDataSetChanged()
                    return@addOnSuccessListener
                }
                if (!role.equals("Admin", ignoreCase = true)) return@addOnSuccessListener
                val orgId = user.getString("organizationId") ?: ""
                if (orgId.isBlank()) return@addOnSuccessListener
                db.collection("organizations").document(orgId).get()
                    .addOnSuccessListener { org ->
                        val orgAvatar = org.getString("avatarUrl") ?: ""
                        if (orgAvatar.isNotBlank()) {
                            avatarCache[senderId] = orgAvatar
                            notifyDataSetChanged()
                        }
                    }
            }
            // Ayaw i-cache ang failure, para makasulay balik
            .addOnFailureListener { requested.remove(senderId) }
    }
}
