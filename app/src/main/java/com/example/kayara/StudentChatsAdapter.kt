package com.example.kayara

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import java.util.Calendar

class StudentChatsAdapter(private val open: (StudentChatRoom) -> Unit, private val loadImages: Boolean = true) :
    ListAdapter<StudentChatRoom, StudentChatsAdapter.Holder>(object : DiffUtil.ItemCallback<StudentChatRoom>() {
        override fun areItemsTheSame(old: StudentChatRoom, new: StudentChatRoom) = old.id == new.id
        override fun areContentsTheSame(old: StudentChatRoom, new: StudentChatRoom) = old == new
    }) {
    class Holder(view: View) : RecyclerView.ViewHolder(view)
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_student_chat_room, parent, false))
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val room = getItem(position)
        val view = holder.itemView
        val context = view.context
        val dp = view.resources.displayMetrics.density
        // Approved redesign: glass rows like Organizations, the organization's color on its monogram,
        // the last message under the name and the unread count on the right.
        view.background = CoordinatorKit.surface(context, CoordinatorSurface.GLASS, 20f)
        val initials = view.findViewById<TextView>(R.id.studentChatInitials)
        initials.text = room.name.trim().split(Regex("\\s+")).filter { it.isNotBlank() && it.lowercase() !in setOf("of", "and", "the", "&") }.take(3).joinToString("") { it.take(1) }.uppercase()
        initials.setTextColor(Color.WHITE)
        initials.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(CoordinatorKit.orgColor(room.id)) }
        val avatar = view.findViewById<ImageView>(R.id.studentChatAvatar)
        if (loadImages) {
            Glide.with(view).clear(avatar)
            if (room.avatarUrl.startsWith("https://")) Glide.with(view).load(room.avatarUrl).circleCrop()
                .placeholder(ColorDrawable(Color.TRANSPARENT)).error(ColorDrawable(Color.TRANSPARENT)).into(avatar)
            else avatar.setImageDrawable(null)
        }
        view.findViewById<TextView>(R.id.studentChatName).text = room.name
        val time = view.findViewById<TextView>(R.id.studentChatTime)
        val timestamp = room.latest?.timeMillis ?: 0
        time.text = when {
            timestamp <= 0 -> ""
            DateUtils.isToday(timestamp) -> android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(timestamp))
            Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.let { yesterday ->
                val date = Calendar.getInstance().apply { timeInMillis = timestamp }
                yesterday.get(Calendar.YEAR) == date.get(Calendar.YEAR) && yesterday.get(Calendar.DAY_OF_YEAR) == date.get(Calendar.DAY_OF_YEAR)
            } -> context.getString(R.string.chats_yesterday)
            else -> DateUtils.formatDateTime(context, timestamp, DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_DATE)
        }
        time.visibility = if (timestamp > 0) View.VISIBLE else View.GONE
        val stacked = view.resources.configuration.fontScale >= 1.3f && view.resources.configuration.screenWidthDp < 600
        view.findViewById<LinearLayout>(R.id.studentChatNameRow).orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        view.findViewById<TextView>(R.id.studentChatName).layoutParams = LinearLayout.LayoutParams(
            if (stacked) ViewGroup.LayoutParams.MATCH_PARENT else 0, ViewGroup.LayoutParams.WRAP_CONTENT, if (stacked) 0f else 1f)
        val name = view.findViewById<TextView>(R.id.studentChatName)
        name.textSize = 14f; name.setTextColor(context.getColor(R.color.co_ink))
        name.typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.poppins_semibold)
        time.setTextColor(context.getColor(R.color.co_ink_secondary))
        val previewText = when {
            room.previewFailed -> context.getString(R.string.chats_preview_error)
            room.latest == null -> context.getString(R.string.chats_no_messages)
            else -> context.getString(R.string.chats_preview, room.latest.senderName.ifBlank { context.getString(R.string.chats_member) }, room.latest.text)
        }
        // The preview sits in the meta line beside the unread count; the separate "Organization Chat" label is gone.
        val preview = view.findViewById<TextView>(R.id.studentChatMeta)
        preview.text = previewText; preview.maxLines = 2; preview.ellipsize = android.text.TextUtils.TruncateAt.END
        preview.setCompoundDrawables(null, null, null, null)
        preview.setTextColor(context.getColor(if (room.hasUnread) R.color.co_ink else R.color.co_ink_secondary))
        view.findViewById<TextView>(R.id.studentChatPreview).visibility = View.GONE
        val badge = view.findViewById<TextView>(R.id.studentChatUnread)
        badge.visibility = if (room.hasUnread) View.VISIBLE else View.GONE
        badge.text = when { room.unreadCount >= 99 -> "99+"; room.unreadUnknown -> context.getString(R.string.chats_new); else -> room.unreadCount.toString() }
        badge.textSize = 11f
        badge.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF5B21B6.toInt(), 0xFF7C3AED.toInt())).apply { cornerRadius = 12 * dp }
        view.contentDescription = listOf(context.getString(R.string.chats_open, room.name), time.text, preview.text,
            if (room.hasUnread) context.getString(R.string.chats_unread_description) else "").filter { it.isNotBlank() }.joinToString(". ")
        view.setOnClickListener { open(room) }
    }
}

class StudentChatsHeaderAdapter(private val onQuery: (String) -> Unit, private val onFilter: (View) -> Unit, private val retry: () -> Unit) : RecyclerView.Adapter<StudentChatsAdapter.Holder>() {
    var query = ""
    var unreadOnly = false
    private var loading = true
    private var failed = false
    private var empty = false
    private var noMatches = false
    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StudentChatsAdapter.Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.view_student_chats_header, parent, false)
        view.findViewById<EditText>(R.id.studentChatsQuery).doAfterTextChanged {
            if (query != it.toString()) { query = it.toString(); onQuery(query) }
        }
        view.findViewById<EditText>(R.id.studentChatsQuery).setOnEditorActionListener { field, action, _ ->
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) false else {
                (field.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(field.windowToken, 0)
                field.clearFocus(); true
            }
        }
        view.findViewById<View>(R.id.studentChatsFilter).setOnClickListener(onFilter)
        // Approved redesign: recessed search and a raised filter button, as on Organizations.
        val c = parent.context
        (view.findViewById<View>(R.id.studentChatsQuery).parent as View).background = CoordinatorKit.surface(c, CoordinatorSurface.RECESSED, 24f)
        view.findViewById<View>(R.id.studentChatsFilter).background = CoordinatorKit.surface(c, CoordinatorSurface.RAISED, 24f)
        view.findViewById<View>(R.id.studentChatsRetry).setOnClickListener { retry() }
        return StudentChatsAdapter.Holder(view)
    }
    override fun onBindViewHolder(holder: StudentChatsAdapter.Holder, position: Int) {
        val view = holder.itemView
        view.findViewById<EditText>(R.id.studentChatsQuery).apply { if (text.toString() != query) setText(query) }
        view.findViewById<View>(R.id.studentChatsFilter).isSelected = unreadOnly
        androidx.core.view.ViewCompat.setStateDescription(view.findViewById(R.id.studentChatsFilter), view.context.getString(if (unreadOnly) R.string.chats_unread else R.string.chats_all))
        view.findViewById<PageSkeletonView>(R.id.studentChatsLoading).shape(PageSkeletons.Kind.MESSAGES, 4).describe(view.context.getString(R.string.chats_loading)).loading(loading)
        view.findViewById<View>(R.id.studentChatsState).visibility = if (!loading && (failed || empty)) View.VISIBLE else View.GONE
        view.findViewById<TextView>(R.id.studentChatsStateTitle).setText(when { failed -> R.string.chats_error; noMatches -> R.string.chats_no_results; else -> R.string.chats_empty })
        view.findViewById<TextView>(R.id.studentChatsStateBody).setText(when { failed -> R.string.chats_error_body; noMatches -> R.string.chats_no_results_body; else -> R.string.chats_empty_body })
        view.findViewById<View>(R.id.studentChatsRetry).visibility = if (failed) View.VISIBLE else View.GONE
    }
    fun render(loading: Boolean, failed: Boolean, empty: Boolean, noMatches: Boolean) {
        this.loading = loading; this.failed = failed; this.empty = empty; this.noMatches = noMatches
        notifyItemChanged(0)
    }
}

class StudentChatsNoticeAdapter : RecyclerView.Adapter<StudentChatsAdapter.Holder>() {
    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StudentChatsAdapter.Holder {
        val context = parent.context
        val dp = parent.resources.displayMetrics.density
        return StudentChatsAdapter.Holder(TextView(context).apply {
            layoutParams = RecyclerView.LayoutParams(-1, -2).apply { topMargin = (12 * dp).toInt() }
            // Approved redesign: plain fine print under the list, as in the mockup.
            setText(R.string.chats_notice); textSize = 11f
            typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.poppins_regular)
            setTextColor(context.getColor(R.color.co_ink_secondary))
            setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt())
        })
    }
    override fun onBindViewHolder(holder: StudentChatsAdapter.Holder, position: Int) = Unit
}
