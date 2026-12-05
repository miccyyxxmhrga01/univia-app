package com.example.kayara

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Profile and Notifications open full screen in every role (user request 2026-11-18): the phone dock hides while
 * they show and their own back arrow leads out. A tablet rail stays, because it never covers the page.
 * Uses the same switch as the staff decision bars (suppressDock), so the two never fight over the dock.
 */
internal object FullScreenPage {
    /**
     * Put on an intent to open a dock page (for example the document page) without the dock: Documents opens files
     * this way so the whole file browser stays full screen (user request 2026-11-20).
     */
    const val EXTRA = "univia.page.fullScreen"

    fun dock(activity: Activity?, hidden: Boolean) {
        when (activity) {
            null -> return
            is AdminDashboardActivity -> activity.suppressDock(hidden)
            is SuperAdminDashboardActivity -> activity.suppressDock(hidden)
            is OfficerWorkspaceActivity -> activity.suppressDock(hidden)
            else -> {
                val root = activity.findViewById<View>(R.id.rootDashboard) ?: return
                val rail = activity.findViewById<LinearLayout>(R.id.navItemsContainer)?.orientation == LinearLayout.VERTICAL
                val hide = hidden && !rail
                if ((root.getTag(R.id.coDockSuppressed) == true) == hide) return
                root.setTag(R.id.coDockSuppressed, hide)
                activity.findViewById<View>(R.id.customBottomNav)?.visibility = if (hide) View.GONE else View.VISIBLE
                StudentFloatingNavigation.update(root)
            }
        }
    }

    /**
     * Staff shells open Notifications as its own page (replace + back stack): hide the dock while it is resumed.
     * The Student shell switches tabs by hide/show, so it decides centrally from its current tab instead.
     */
    fun attach(fragment: Fragment) {
        fragment.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) { if (fragment.activity !is StudentDashboardActivity) dock(fragment.activity, true) }
            override fun onPause(owner: LifecycleOwner) { if (fragment.activity !is StudentDashboardActivity) dock(fragment.activity, false) }
        })
    }
}
