package com.example.kayara

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView

/** Student dock styling while Notifications is open (the page itself is NotificationScreens). */
object StudentNotificationsUi {
    fun gradient(dp: Float) = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
        intArrayOf(0xFF087FC0.toInt(), 0xFF7040EE.toInt(), 0xFF9A32DA.toInt())).apply { cornerRadius = 28 * dp }
    fun chrome(root: View, active: Boolean) {
        val icon = root.findViewById<ImageView>(R.id.iconMessages) ?: return
        if (icon.getTag(R.id.studentAlertDockMode) != active) {
            icon.setTag(R.id.studentAlertDockMode, active)
            icon.setImageResource(R.drawable.student_messages)
            icon.contentDescription = root.context.getString(R.string.student_home_messages)
            root.findViewById<View>(R.id.navMessages).contentDescription = icon.contentDescription
            root.findViewById<TextView>(R.id.labelMessages).text = icon.contentDescription
            root.findViewById<ImageView>(R.id.studentHomeAskOrb)?.apply {
                setImageResource(if (active) R.drawable.student_assistant else R.drawable.chatbot_icon)
                val inset = if (active) (12 * resources.displayMetrics.density).toInt() else 0
                setPadding(inset, inset, inset, inset)
                background = if (active) gradient(resources.displayMetrics.density).apply { setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1), Color.WHITE) } else null
            }
        }
    }
}
