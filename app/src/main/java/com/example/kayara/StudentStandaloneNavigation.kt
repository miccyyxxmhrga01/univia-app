package com.example.kayara

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** The same student dock on full-page chat, events, recommendations and document screens. */
object StudentStandaloneNavigation {
    const val ENABLED = "student.navigation.enabled"
    const val ORIGIN = "student.navigation.origin"
    const val DESTINATION = "student.navigation.destination"
    const val CHAT_FOOTER = "student.navigation.chatFooter"
    // Conversations are full-screen: no dock, only their own back arrow (user request 2026-11-14).
    // Documents folders are full screen too (user request 2026-11-20): back arrow, no dock.
    // Smart Match is a bottom sheet (2026-11-21): the dock covered its Find button, so it opens without one.
    private val pages = setOf(EventsActivity::class.java.name,
        OrganizationProfileActivity::class.java.name) // Profile pages are full screen (user request 2026-11-18)

    fun mark(intent: Intent, origin: String) {
        val page = intent.component?.className ?: return
        if (page !in pages || intent.getBooleanExtra(FullScreenPage.EXTRA, false)) return
        intent.putExtra(ENABLED, true).putExtra(ORIGIN, origin)
    }

    fun install(activity: Activity) {
        if (activity !is AppCompatActivity || activity is StudentDashboardActivity || activity.isFinishing ||
            !activity.intent.getBooleanExtra(ENABLED, false)) return
        val container = activity.findViewById<FrameLayout>(android.R.id.content)
        if (container.getTag(R.id.studentStandaloneDockInstalled) == true) return
        val content = container.getChildAt(0) ?: return
        container.setTag(R.id.studentStandaloneDockInstalled, true)
        val dock = activity.layoutInflater.inflate(R.layout.view_student_floating_navigation, container, false)
        val dp = activity.resources.displayMetrics.density
        val margin = (16 * dp).toInt()
        container.addView(dock, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            leftMargin = margin; rightMargin = margin; bottomMargin = margin
        })
        StudentPremiumUi.apply(dock)
        val chat = activity.intent.getBooleanExtra(CHAT_FOOTER, false)
        val origin = activity.intent.getStringExtra(ORIGIN).orEmpty()
        StudentTabs.update(dock, if (chat) "messages" else origin.ifBlank { "home" })
        StudentPremiumUi.apply(dock)
        fun route(destination: String) {
            activity.startActivity(Intent(activity, StudentDashboardActivity::class.java)
                .putExtra(DESTINATION, destination).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        StudentTabs.ids.zip(StudentTabs.routes).forEach { (id, destination) ->
            dock.findViewById<View>(id).setOnClickListener { route(destination) }
        }
        activity.supportFragmentManager.setFragmentResultListener(StudentAssistantSheet.RESULT, activity) { _, result ->
            when (result.getString("action")) {
                StudentAssistantAction.MATCH.name -> if (activity !is SmartMatchActivity) route("match")
                StudentAssistantAction.ORGANIZATIONS.name -> route("organizations")
                StudentAssistantAction.MEMBERSHIP.name -> route("profile")
                StudentAssistantAction.UPDATES.name -> route("feed")
            }
        }
        var leftInset = 0; var rightInset = 0; var bottomInset = 0
        val rootMargin = (content.layoutParams as FrameLayout.LayoutParams).bottomMargin
        fun update() {
            if (container.width == 0) return
            val width = minOf(container.width - 2 * margin - leftInset - rightInset, (520 * dp).toInt())
            val params = dock.layoutParams as FrameLayout.LayoutParams
            val bottom = margin + bottomInset
            if (params.width != width || params.bottomMargin != bottom || params.leftMargin != margin + leftInset || params.rightMargin != margin + rightInset) {
                params.width = width; params.bottomMargin = bottom
                params.leftMargin = margin + leftInset; params.rightMargin = margin + rightInset; dock.layoutParams = params
            }
            if (dock.visibility == View.VISIBLE && (!dock.isLaidOut || dock.height == 0)) return
            val clearance = if (dock.visibility == View.VISIBLE)
                (container.height - rootMargin - content.paddingBottom - dock.top + (12 * dp).toInt()).coerceAtLeast(0) else 0
            // Tool pages can have fixed save/join/composer controls outside their scrolling list.
            val rootParams = content.layoutParams as FrameLayout.LayoutParams
            if (rootParams.bottomMargin != rootMargin + clearance) {
                rootParams.bottomMargin = rootMargin + clearance; content.layoutParams = rootParams
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(container) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            leftInset = bars.left; rightInset = bars.right; bottomInset = bars.bottom
            dock.visibility = if (insets.isVisible(WindowInsetsCompat.Type.ime())) View.GONE else View.VISIBLE
            update(); insets
        }
        val observer = ViewTreeObserver.OnGlobalLayoutListener { update() }
        container.viewTreeObserver.addOnGlobalLayoutListener(observer)
        container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnGlobalLayoutListener(observer)
            }
        })
        ViewCompat.requestApplyInsets(container)
    }
}
