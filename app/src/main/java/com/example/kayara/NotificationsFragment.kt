package com.example.kayara

import android.content.Intent

/**
 * The Coordinator's notifications, in the shared Notifications design: workflow alerts, new posts, group
 * messages and pending renewals. Applications and renewals that still need a look show Review on the card.
 */
internal class NotificationsFragment : NotificationsPageFragment() {
    private val dashboard get() = activity as? SuperAdminDashboardActivity

    override fun scope() = auth.currentUser?.uid?.let { NotificationScope.Coordinator(it) }

    override fun inline(item: NotificationModel): List<NotificationScreens.Action> =
        if (!item.isRead && item.type in setOf("membership_application", "organization_application", "renewal"))
            listOf(NotificationScreens.Action("Review", true) { open(item) })
        else emptyList()

    override fun open(item: NotificationModel) {
        when (item.type) {
            "membership_application" -> dashboard?.perform(CoordinatorAction(CoordinatorCommand.MEMBERSHIP, item.referenceId))
            "organization_application" -> dashboard?.perform(CoordinatorAction(CoordinatorCommand.APPLICATION, item.referenceId))
            in StudentNotificationsFragment.DOCUMENT_TYPES -> if (item.referenceId.matches(StudentNotificationsFragment.DOCUMENT_PATH))
                startActivity(CoordinatorDocumentActivity.intent(requireContext(), item.referenceId.substringBefore('/'), item.referenceId.substringAfter('/')))
            "renewal" -> startActivity(Intent(requireContext(), RenewalReviewActivity::class.java).putExtra("renewalId", item.referenceId.ifBlank { item.notificationId }))
            "chat" -> if (item.organizationId.isNotBlank()) startActivity(Intent(requireContext(), ChatActivity::class.java)
                .putExtra(ChatActivity.EXTRA_ORG_ID, item.organizationId).putExtra(ChatActivity.EXTRA_ORG_NAME, item.organizationName)
                .putExtra(ChatActivity.EXTRA_AS_ADMIN, true).putExtra(ChatActivity.EXTRA_AS_SUPER_ADMIN, true))
            "post" -> if (item.organizationId.isNotBlank() && item.organizationId != "SUPER_ADMIN") startActivity(Intent(requireContext(), OrganizationProfileActivity::class.java)
                .putExtra("organizationId", item.organizationId).putExtra("organizationName", item.organizationName))
            else -> info(item)
        }
    }
}
