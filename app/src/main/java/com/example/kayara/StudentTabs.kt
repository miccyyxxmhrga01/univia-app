package com.example.kayara

import android.view.View
import android.widget.ImageView
import android.widget.TextView

/** Shared student destinations keep the dashboard and full-page tools in the same order. */
internal object StudentTabs {
    val routes = listOf("home", "orgs", "applications", "messages", "profile")
    val ids = listOf(R.id.navHome, R.id.navOrgs, R.id.navApplications, R.id.navMessages, R.id.navProfile)
    val icons = listOf(R.id.iconHome, R.id.iconOrgs, R.id.iconApplications, R.id.iconMessages, R.id.iconProfile)
    val labels = listOf(R.id.labelHome, R.id.labelOrgs, R.id.labelApplications, R.id.labelMessages, R.id.labelProfile)

    fun update(root: View, route: String) {
        val iconViews = icons.map { root.findViewById<ImageView>(it) ?: return }
        val labelViews = labels.map { root.findViewById<TextView>(it) ?: return }
        val destination = when (route) { "feed" -> "home"; "organizations" -> "orgs"; else -> route }
        // Glass in every role (user request 2026-11-18): the selected tab rises as a violet orb; labels stay.
        UniviaGlass.dock(root, iconViews, labelViews, routes.indexOf(destination))
    }
}
