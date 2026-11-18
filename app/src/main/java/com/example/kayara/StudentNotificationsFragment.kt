package com.example.kayara

import android.content.Intent
import android.widget.Toast
import com.example.kayara.data.SupabaseDatabase

/** Student and officer notifications: records addressed to your account, in the shared Notifications design. */
internal class StudentNotificationsFragment : NotificationsPageFragment() {
    private var openingAccess = false

    override fun scope() = auth.currentUser?.uid?.let { NotificationScope.Personal(it) }

    override fun open(item: NotificationModel) {
        val type = item.type.trim().lowercase()
        when {
            type == "organization_access" -> openPresidentAssignment(item)
            type in DOCUMENT_TYPES && item.referenceId.matches(DOCUMENT_PATH) ->
                startActivity(CoordinatorDocumentActivity.intent(requireContext(), item.referenceId.substringBefore('/'), item.referenceId.substringAfter('/'))
                    .putExtra("officer.document", type == "document_review"))
            NotificationScreens.kind(type) == NotificationKind.CHAT && item.organizationId.isNotBlank() ->
                openOrganizationChat(requireContext(), item.organizationId, item.organizationName, asAdmin = false)
            else -> info(item)
        }
    }

    /** "You're now President" opens that workspace only while the server still grants it. */
    private fun openPresidentAssignment(item: NotificationModel) {
        if (openingAccess) return
        val uid = auth.currentUser?.uid ?: return
        openingAccess = true
        SupabaseDatabase.getInstance().accountAccess().addOnSuccessListener { access ->
            openingAccess = false
            if (!isResumed || auth.currentUser?.uid != uid) return@addOnSuccessListener
            val organization = StudentNotificationFeed.presidentOrganization(item, access.organizations.map { it.id }.toSet())
            if (organization != null) startActivity(Intent(requireContext(), AdminDashboardActivity::class.java).putExtra("organizationId", organization))
            else info(item.copy(message = getString(R.string.alerts_president_access_ended)))
        }.addOnFailureListener {
            openingAccess = false
            context?.let { Toast.makeText(it, R.string.alerts_access_failed, Toast.LENGTH_LONG).show() }
        }
    }

    internal companion object {
        val DOCUMENT_TYPES = setOf("document_signature", "document_review", "document_review_result")
        val DOCUMENT_PATH = Regex("^(organizationDocuments|renewalRequirements)/[^/]+$")
    }
}
