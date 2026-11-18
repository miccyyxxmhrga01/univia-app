package com.example.kayara

/** Student notification rules that aren't presentation (the page itself is NotificationScreens). */
object StudentNotificationFeed {
    /** A President-access notification opens that workspace only for an organization the server still lists as yours. */
    fun presidentOrganization(item: NotificationModel, managedIds: Set<String>): String? =
        item.organizationId.takeIf { item.type == "organization_access" && it.isNotBlank() && '/' !in it && it in managedIds }
}
