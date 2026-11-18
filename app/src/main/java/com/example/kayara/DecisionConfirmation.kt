package com.example.kayara

import android.content.Context
import android.content.DialogInterface
import androidx.appcompat.app.AlertDialog

/**
 * One confirmation for every application decision (President and Coordinator), restating the
 * decision, the applicant and the remarks so reviewers can verify exactly what they are saving.
 */
internal object DecisionConfirmation {
    enum class Kind { APPROVE, REJECT, REVISION, MESSAGE }

    fun kind(decision: String): Kind = when (decision.trim().lowercase()) {
        "approved", "approve" -> Kind.APPROVE
        "rejected", "reject" -> Kind.REJECT
        "message" -> Kind.MESSAGE
        else -> Kind.REVISION
    }

    fun title(context: Context, kind: Kind, applicant: String): String {
        val name = applicant.trim().ifBlank { context.getString(R.string.decision_applicant_fallback) }
        return context.getString(when (kind) {
            Kind.APPROVE -> R.string.decision_approve_title
            Kind.REJECT -> R.string.decision_reject_title
            Kind.REVISION -> R.string.decision_revision_title
            Kind.MESSAGE -> R.string.decision_message_title
        }, name)
    }

    fun action(kind: Kind) = when (kind) {
        Kind.APPROVE -> R.string.decision_approve_action
        Kind.REJECT -> R.string.decision_reject_action
        Kind.REVISION -> R.string.decision_revision_action
        Kind.MESSAGE -> R.string.decision_message_action
    }

    fun show(context: Context, kind: Kind, applicant: String, remarks: String, onConfirm: () -> Unit) {
        val message = buildString {
            append(context.getString(R.string.decision_notify_message))
            if (remarks.isNotBlank()) append("\n\n").append(context.getString(R.string.decision_remarks_preview, remarks.trim().take(280)))
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle(title(context, kind, applicant))
            .setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(action(kind)) { _, _ -> onConfirm() }
            .create()
        if (kind == Kind.REJECT) dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setTextColor(context.getColor(R.color.error))
        }
        dialog.show()
    }
}
