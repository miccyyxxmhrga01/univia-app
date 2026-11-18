package com.example.kayara

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Abli ang group chat sa usa ka organization.
 */
fun openOrganizationChat(
    context: Context,
    organizationId: String,
    organizationName: String,
    asAdmin: Boolean
) {

    val intent = Intent(context, ChatActivity::class.java)

    intent.putExtra(ChatActivity.EXTRA_ORG_ID, organizationId)
    intent.putExtra(ChatActivity.EXTRA_ORG_NAME, organizationName)
    intent.putExtra(ChatActivity.EXTRA_AS_ADMIN, asAdmin)

    context.startActivity(intent)
}

/**
 * Abli ang group chat sa Super Admin + tanang organization admins.
 */
fun openAdminsGroupChat(
    context: Context,
    asSuperAdmin: Boolean
) {

    val intent = Intent(context, ChatActivity::class.java)

    intent.putExtra(ChatActivity.EXTRA_ORG_ID, ChatActivity.ADMINS_ROOM_ID)
    intent.putExtra(ChatActivity.EXTRA_ORG_NAME, "Org Managers Group Chat")
    intent.putExtra(ChatActivity.EXTRA_AS_ADMIN, true)
    intent.putExtra(ChatActivity.EXTRA_AS_SUPER_ADMIN, asSuperAdmin)

    context.startActivity(intent)
}

// =========================================================
// CHAT CHOOSER HELPERS
// =========================================================

private fun Context.dpPx(value: Int): Int =
    (value * resources.displayMetrics.density).toInt()

private fun safeColor(value: String, fallback: String): Int {
    return try {
        Color.parseColor(value)
    } catch (e: Exception) {
        Color.parseColor(fallback)
    }
}

private fun roundedBg(
    color: Int,
    radius: Float,
    topOnly: Boolean = false
): GradientDrawable {

    val drawable = GradientDrawable()
    drawable.setColor(color)

    if (topOnly) {
        drawable.cornerRadii = floatArrayOf(
            radius, radius, radius, radius, 0f, 0f, 0f, 0f
        )
    } else {
        drawable.cornerRadius = radius
    }

    return drawable
}

/** Open the joined-organization inbox in the existing student shell. */
fun openStudentChat(activity: Activity) {
    if (activity is StudentDashboardActivity) activity.navigateToChatsTab()
    else activity.startActivity(Intent(activity, StudentDashboardActivity::class.java)
        .putExtra(StudentStandaloneNavigation.DESTINATION, "messages")
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
}

// =========================================================
// ADMIN CHAT CHOOSER
// Admin: org members chat O admins group chat
// =========================================================

private fun chooserRow(
    activity: Activity,
    titleText: String,
    subText: String,
    onClick: () -> Unit
): LinearLayout {

    val row = LinearLayout(activity)
    row.orientation = LinearLayout.VERTICAL
    row.background =
        roundedBg(Color.parseColor("#F1ECF8"), activity.dpPx(16).toFloat())
    row.setPadding(
        activity.dpPx(16), activity.dpPx(14),
        activity.dpPx(16), activity.dpPx(14)
    )
    row.isClickable = true
    row.isFocusable = true

    val params = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )
    params.bottomMargin = activity.dpPx(10)
    row.layoutParams = params

    val t = TextView(activity)
    t.text = titleText
    t.setTextColor(Color.parseColor("#3B176A"))
    t.textSize = 14f
    t.maxLines = 1
    t.ellipsize = android.text.TextUtils.TruncateAt.END
    t.setTypeface(null, Typeface.BOLD)

    val s = TextView(activity)
    s.text = subText
    s.setTextColor(Color.parseColor("#6B5C7B"))
    s.textSize = 11f

    row.addView(t)
    row.addView(s)
    row.setOnClickListener { onClick() }

    return row
}

/**
 * Para sa admin: pilia kung org members chat o admins group chat.
 */
fun showAdminChatChooser(
    activity: Activity,
    organizationId: String,
    organizationName: String
) {

    val dialog = BottomSheetDialog(activity)

    val root = LinearLayout(activity)
    root.orientation = LinearLayout.VERTICAL
    root.background =
        roundedBg(Color.WHITE, activity.dpPx(24).toFloat(), true)
    root.setPadding(
        activity.dpPx(16), activity.dpPx(20),
        activity.dpPx(16), activity.dpPx(20)
    )

    val title = TextView(activity)
    title.text = "Choose a group chat"
    title.setTextColor(Color.parseColor("#3B176A"))
    title.textSize = 17f
    title.setTypeface(null, Typeface.BOLD)
    title.setPadding(activity.dpPx(4), 0, 0, activity.dpPx(12))
    root.addView(title)

    root.addView(
        chooserRow(
            activity,
            organizationName.ifBlank { "My Organization" },
            "Group chat · Your members"
        ) {
            dialog.dismiss()
            openOrganizationChat(
                activity,
                organizationId,
                organizationName,
                true
            )
        }
    )

    root.addView(
        chooserRow(
            activity,
            "Org Managers Group Chat",
            "Coordinator + all organization admins"
        ) {
            dialog.dismiss()
            openAdminsGroupChat(activity, false)
        }
    )

    dialog.setOnShowListener {

        val sheet =
            dialog.findViewById<View>(
                com.google.android.material.R.id.design_bottom_sheet
            ) ?: return@setOnShowListener

        sheet.setBackgroundColor(Color.TRANSPARENT)

        val behavior = BottomSheetBehavior.from(sheet)
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true
    }

    dialog.setContentView(root)
    dialog.show()
}
