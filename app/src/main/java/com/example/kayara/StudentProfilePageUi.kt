package com.example.kayara

import android.content.Context
import android.content.res.ColorStateList
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.button.MaterialButton
import com.example.kayara.CoordinatorKit as K

/**
 * Account pages opened from every role's Profile. Settings is the shared AccountScreens page; workspace
 * switching is the shared Switch workspace sheet (AccountScreens.switchWorkspace), not a page here.
 */
enum class StudentProfilePage(val title: Int) {
    EDIT(R.string.student_premium_edit), QR(R.string.profile_qr), PHOTO(R.string.profile_photo), DETAILS(R.string.profile_details),
    MEMBERSHIPS(R.string.profile_memberships), SETTINGS(R.string.settings_title)
}

data class StudentProfileData(val name: String, val studentId: String, val course: String, val year: String,
    val email: String, val contact: String, val interests: String, val photoUrl: String, val gender: String = "") {
    /** False for a staff-only account (the Coordinator), which has no school ID, course or year level. */
    val student get() = studentId.isNotBlank() || course.isNotBlank() || year.isNotBlank()
}

/** Full-page account components in the shared CoordinatorKit style (the President's Profile look), also used by layout fixtures. */
class StudentProfilePageUi(val root: View, val page: StudentProfilePage) {
    val context: Context = root.context
    val content: LinearLayout = root.findViewById(R.id.profilePageContent)
    private val status = root.findViewById<TextView>(R.id.profilePageStatus)
    private val retry = root.findViewById<MaterialButton>(R.id.profilePageRetry)
    val fields = linkedMapOf<String, EditText>()
    val dp = context.resources.displayMetrics.density
    private var group: LinearLayout? = null
    private val showLoading = Runnable { message(context.getString(R.string.profile_loading)) }

    init {
        root.background = StudentBackdropDrawable(root.resources, true)
        // Same detail header as the President, Officer and Coordinator pages: flat back arrow and a 17sp title.
        root.findViewById<ImageView>(R.id.profilePageBack).apply {
            setImageResource(R.drawable.co_ic_back); imageTintList = ColorStateList.valueOf(context.getColor(R.color.co_deep))
            background = null; foreground = null; CoordinatorUi.interactive(this, 24)
        }
        root.findViewById<TextView>(R.id.profilePageTitle).apply {
            setText(page.title); textSize = 17f; setTextColor(context.getColor(R.color.co_deep))
            typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
            (layoutParams as? LinearLayout.LayoutParams)?.let { it.marginStart = K.dp(context, 2); layoutParams = it }
        }
        status.setTextColor(context.getColor(R.color.co_ink_secondary))
    }

    fun clear() { content.removeAllViews(); fields.clear(); group = null; message(null) }
    fun loading() {
        root.removeCallbacks(showLoading)
        if (content.childCount == 0) root.postDelayed(showLoading, 200)
    }
    fun message(value: String?, action: (() -> Unit)? = null) {
        root.removeCallbacks(showLoading)
        status.text = value.orEmpty(); status.visibility = if (value.isNullOrBlank()) View.GONE else View.VISIBLE
        retry.visibility = if (action == null) View.GONE else View.VISIBLE
        retry.setOnClickListener { action?.invoke() }
    }
    /** A heading ([title]) or a line of body text. */
    fun line(value: CharSequence, title: Boolean = false): TextView {
        group = null
        val view = if (title) K.text(context, value, 14f, 1, context.getColor(R.color.co_deep)) else K.text(context, value, 13f, 0, context.getColor(R.color.co_ink_secondary))
        view.setPadding(K.dp(context, 2), 0, K.dp(context, 2), 0)
        K.add(content, view, if (title) 4 else 12)
        return view
    }
    /** Primary actions are filled violet; [secondary] ones use the glass style, as on every workspace page. */
    fun button(label: Int, id: Int = View.NO_ID, secondary: Boolean = false, action: () -> Unit): Button {
        group = null
        val button = K.button(context, context.getString(label), if (secondary) K.Style.SECONDARY else K.Style.PRIMARY) { action() }.apply { this.id = id }
        K.add(content, button, 10)
        return button
    }
    /** Consecutive rows share one glass group with inset dividers. */
    fun row(title: String, hint: String, action: () -> Unit) {
        val target = group ?: K.group(content, 12).also { group = it }
        K.row(target, null, title, hint.takeIf(String::isNotBlank), click = action)
    }
    fun field(key: String, label: Int, value: String, id: Int, phone: Boolean = false) {
        group = null
        val edit = K.inputField(content, id, context.getString(label), value, max = if (key == "interest") 300 else 100)
        if (phone) edit.inputType = InputType.TYPE_CLASS_PHONE
        fields[key] = edit
    }
    fun preview(id: Int = R.id.profileQrPreview): ImageView = ImageView(context).apply {
        group = null
        this.id = id; scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = context.getString(if (page == StudentProfilePage.PHOTO) R.string.profile_picture_description else R.string.profile_qr_description)
        val side = (minOf(240, context.resources.configuration.screenWidthDp - 64) * dp).toInt()
        content.addView(this, LinearLayout.LayoutParams(-1, side).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = (8 * dp).toInt(); bottomMargin = (12 * dp).toInt() })
    }
    /** The Profile identity card (same avatar ring and ID chip), with the campus instead of the email. */
    fun identity(profile: StudentProfileData) {
        group = null
        AccountScreens.identity(content, profile.name, profile.photoUrl, profile.studentId, context.getString(R.string.profile_campus), emptyList(), emptyList(), null)
    }
    /** Label → value facts (Details page), in the shared key-value group. */
    fun facts(rows: List<Pair<String, String>>) { group = null; K.kv(content, rows, 16) }
}
