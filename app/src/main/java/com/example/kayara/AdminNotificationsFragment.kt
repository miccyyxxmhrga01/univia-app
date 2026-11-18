package com.example.kayara

import android.content.Intent
import android.os.Bundle
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase

/**
 * The President's notifications for one organization, in the shared Notifications design. A new membership
 * application still waiting for a decision shows Approve and Review on its card.
 */
internal class AdminNotificationsFragment : NotificationsPageFragment() {
    companion object {
        private const val ARG_ORGANIZATION_ID = "organizationId"
        private val APPLICATION_TYPES = setOf("membership", "membership_application", "signup", "document", "resubmission")
        fun newInstance(organizationId: String) = AdminNotificationsFragment().apply {
            arguments = Bundle().apply { putString(ARG_ORGANIZATION_ID, organizationId) }
        }
    }

    private val organizationId get() = arguments?.getString(ARG_ORGANIZATION_ID)?.trim().orEmpty()
    private val dashboard get() = activity as? AdminDashboardActivity
    private var pending = emptySet<String>()
    private var pendingListener: ListenerRegistration? = null

    override fun scope(): NotificationScope? {
        val uid = auth.currentUser?.uid ?: return null
        return organizationId.takeIf(String::isNotBlank)?.let { NotificationScope.Organization(it, uid) }
    }

    override fun onWatchStarted() {
        pendingListener = SupabaseDatabase.getInstance().collection("memberships").whereEqualTo("organizationId", organizationId).whereEqualTo("status", "pending")
            .addSnapshotListener(useCache = true) { snapshot, _ ->
                if (snapshot == null || view == null) return@addSnapshotListener
                pending = snapshot.documents.map { it.id }.toSet(); render()
            }
    }
    override fun onWatchStopped() { pendingListener?.remove(); pendingListener = null }

    private fun applicant(item: NotificationModel) = item.type.trim().lowercase() in APPLICATION_TYPES && !item.personal

    override fun inline(item: NotificationModel): List<NotificationScreens.Action> =
        if (applicant(item) && item.referenceId in pending) listOf(
            NotificationScreens.Action("Approve", true) { dashboard?.perform(OrganizationAction(OrganizationCommand.APPROVE, item.referenceId)) },
            NotificationScreens.Action("Review", false) { review(item) })
        else emptyList()

    private fun review(item: NotificationModel) {
        if (item.referenceId.isNotBlank()) dashboard?.perform(OrganizationAction(OrganizationCommand.APPLICATION, item.referenceId))
        else dashboard?.openMembersTab()
    }

    override fun open(item: NotificationModel) {
        val type = item.type.trim().lowercase()
        val organization = item.organizationId.ifBlank { organizationId }
        when {
            type in StudentNotificationsFragment.DOCUMENT_TYPES && item.referenceId.matches(StudentNotificationsFragment.DOCUMENT_PATH) ->
                startActivity(CoordinatorDocumentActivity.intent(requireContext(), item.referenceId.substringBefore('/'), item.referenceId.substringAfter('/')))
            applicant(item) -> review(item)
            type == "chat" -> startActivity(Intent(requireContext(), ChatActivity::class.java).putExtra(ChatActivity.EXTRA_ORG_ID, organization)
                .putExtra(ChatActivity.EXTRA_ORG_NAME, item.organizationName.ifBlank { "Organization" }).putExtra(ChatActivity.EXTRA_AS_ADMIN, true))
            type == "renewal" -> startActivity(Intent(requireContext(), RenewalRequestActivity::class.java).putExtra("organizationId", organization)
                .putExtra("organizationName", item.organizationName).putExtra("organizationShortCode", "").putExtra("adminUid", auth.currentUser?.uid.orEmpty()))
            type == "comment" || type == "post" -> parentFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, OrganizationProfileFragment.newInstance(organization, item.organizationName))
                .addToBackStack("admin_notification_org_profile").commit()
            type == "announcement" -> startActivity(Intent(requireContext(), OrganizationPostsActivity::class.java).putExtra("organizationId", organization).putExtra("showPosts", true))
            else -> info(item)
        }
    }
}
