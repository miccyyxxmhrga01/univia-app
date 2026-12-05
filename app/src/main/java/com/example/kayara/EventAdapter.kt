package com.example.kayara

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.example.kayara.CoordinatorKit as K

class EventAdapter(
    private val events: MutableList<EventModel>,
    private val onLongClick: (EventModel) -> Unit,
    private val onDeleteClick: (EventModel) -> Unit = onLongClick
) : RecyclerView.Adapter<EventAdapter.EventViewHolder>() {

    var canManage = false
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    class EventViewHolder(
        val card: LinearLayout,
        val monthView: TextView,
        val dayView: TextView,
        val dateBadge: LinearLayout,
        val titleView: TextView,
        val statusHost: LinearLayout,
        val timeView: TextView,
        val venueView: TextView,
        val descView: TextView,
        val deleteButton: View
    ) : RecyclerView.ViewHolder(card)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EventViewHolder {
        val c = parent.context
        val dp = { v: Number -> K.dp(c, v) }
        val card = K.column(c).apply {
            background = K.surface(c, CoordinatorSurface.GLASS, 20f)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = RecyclerView.LayoutParams(-1, -2).apply {
                setMargins(dp(2), dp(6), dp(2), dp(6))
            }
        }

        val topRow = K.hRow(c).apply { gravity = Gravity.TOP }
        val dateBadge = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(8), dp(6), dp(8))
        }
        val monthView = TextView(c).apply {
            textSize = 10f
            typeface = ResourcesCompat.getFont(c, R.font.poppins_semibold)
            gravity = Gravity.CENTER
        }
        val dayView = TextView(c).apply {
            textSize = 17f
            typeface = ResourcesCompat.getFont(c, R.font.poppins_bold)
            gravity = Gravity.CENTER
        }
        dateBadge.addView(monthView)
        dateBadge.addView(dayView)
        topRow.addView(dateBadge, LinearLayout.LayoutParams(dp(48), dp(52)))

        val centerCol = K.column(c)
        val titleRow = K.hRow(c).apply { gravity = Gravity.CENTER_VERTICAL }
        val titleView = K.text(c, "", 15.5f, 1, c.getColor(R.color.co_deep))
        titleRow.addView(titleView, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        val statusHost = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        titleRow.addView(statusHost)
        centerCol.addView(titleRow)

        val timeView = TextView(c).apply {
            textSize = 12f
            typeface = ResourcesCompat.getFont(c, R.font.poppins_regular)
            setTextColor(c.getColor(R.color.co_ink_secondary))
        }
        val venueView = TextView(c).apply {
            textSize = 12f
            typeface = ResourcesCompat.getFont(c, R.font.poppins_regular)
            setTextColor(c.getColor(R.color.co_ink_secondary))
        }
        centerCol.addView(timeView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        centerCol.addView(venueView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        topRow.addView(centerCol, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12); marginEnd = dp(4) })

        val deleteButton = K.iconButton(c, R.drawable.co_ic_trash, "Delete event", raised = false) {}.apply {
            (getChildAt(0) as? ImageView)?.imageTintList = android.content.res.ColorStateList.valueOf(c.getColor(R.color.co_bad))
            visibility = View.GONE
        }
        topRow.addView(deleteButton)
        card.addView(topRow)

        val descView = K.text(c, "", 13f, 0, c.getColor(R.color.co_ink)).apply {
            setPadding(0, dp(10), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        card.addView(descView)

        return EventViewHolder(
            card = card,
            monthView = monthView,
            dayView = dayView,
            dateBadge = dateBadge,
            titleView = titleView,
            statusHost = statusHost,
            timeView = timeView,
            venueView = venueView,
            descView = descView,
            deleteButton = deleteButton
        )
    }

    override fun onBindViewHolder(holder: EventViewHolder, position: Int) {
        val c = holder.card.context
        val event = events[position]
        val parsed = parseDate(event.date)

        holder.monthView.text = parsed.month
        holder.dayView.text = parsed.day
        holder.dateBadge.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (parsed.past) intArrayOf(0xFFEFE8F8.toInt(), 0xFFE6DCF3.toInt())
            else intArrayOf(0xFF7C3AED.toInt(), 0xFF5B21B6.toInt())
        ).apply { cornerRadius = K.dp(c, 14).toFloat() }
        holder.monthView.setTextColor(if (parsed.past) c.getColor(R.color.co_ink_secondary) else Color.WHITE)
        holder.dayView.setTextColor(if (parsed.past) c.getColor(R.color.co_deep) else Color.WHITE)

        holder.titleView.text = event.title.ifBlank { "Untitled event" }
        holder.statusHost.removeAllViews()
        holder.statusHost.addView(
            K.pill(c, if (parsed.past) "Past" else "Upcoming", if (parsed.past) K.Pill.MUTED else K.Pill.OK, false)
        )

        val timeText = listOf(event.date, event.time).filter { it.isNotBlank() }.joinToString(" · ")
        holder.timeView.text = K.withIcon(c, R.drawable.co_ic_clock, c.getColor(R.color.co_violet), timeText.ifBlank { "Date TBA" }, 12f)
        val venueText = event.venue.trim().ifBlank { "No venue specified" }
        holder.venueView.text = K.withIcon(c, R.drawable.co_ic_pin, c.getColor(R.color.co_violet), venueText, 12f)

        val desc = event.description.trim()
        holder.descView.text = desc
        holder.descView.visibility = if (desc.isEmpty()) View.GONE else View.VISIBLE

        holder.deleteButton.visibility = if (canManage) View.VISIBLE else View.GONE
        holder.deleteButton.contentDescription = "Delete ${event.title}"
        holder.deleteButton.setOnClickListener { onDeleteClick(event) }

        holder.card.setOnLongClickListener {
            onLongClick(event)
            true
        }
    }

    override fun getItemCount(): Int = events.size

    fun updateEvents(newEvents: List<EventModel>) {
        events.clear()
        events.addAll(newEvents)
        notifyDataSetChanged()
    }

    companion object {
        data class ParsedDate(val month: String, val day: String, val timeMs: Long, val past: Boolean)

        fun parseDate(raw: String): ParsedDate {
            val clean = raw.trim()
            if (clean.isEmpty()) return ParsedDate("EVT", "--", 0L, false)
            val formats = listOf("MMMM dd, yyyy", "MMM dd, yyyy", "yyyy-MM-dd", "MM/dd/yyyy")
            var date: Date? = null
            for (pattern in formats) {
                date = runCatching {
                    SimpleDateFormat(pattern, Locale.US).apply { isLenient = true }.parse(clean)
                }.getOrNull()
                if (date != null) break
            }
            if (date == null) return ParsedDate("EVT", "--", 0L, false)
            val cal = Calendar.getInstance().apply {
                time = date
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
            }
            val endMs = cal.timeInMillis
            val month = SimpleDateFormat("MMM", Locale.US).format(date).uppercase(Locale.US)
            val day = String.format(Locale.US, "%02d", cal.get(Calendar.DAY_OF_MONTH))
            return ParsedDate(month, day, endMs, endMs < System.currentTimeMillis())
        }
    }
}
