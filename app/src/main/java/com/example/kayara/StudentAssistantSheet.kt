package com.example.kayara

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/** The existing Ask Univia routes, available from every student destination. */
class StudentAssistantSheet : BottomSheetDialogFragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.dialog_student_assistant, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        androidx.core.view.ViewCompat.setAccessibilityHeading(view.findViewById(R.id.studentAssistantTitle), true)
        view.background = StudentHomeSurface(resources.displayMetrics.density)
        UniviaPressFeedback.install(view)
        view.findViewById<View>(R.id.studentAssistantClose).setOnClickListener { dismiss() }
        StudentAssistantAction.entries.forEach { action ->
            view.findViewById<View>(action.viewId).apply {
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(context.getColor(R.color.press_feedback)),
                    StudentHomeSurface(resources.displayMetrics.density), null)
                setOnClickListener {
                    parentFragmentManager.setFragmentResult(RESULT, Bundle().apply { putString("action", action.name) })
                    dismiss()
                }
            }
        }
    }

    companion object {
        const val TAG = "student.assistant"
        const val RESULT = "student.assistant.action"
    }
}

enum class StudentAssistantAction(val viewId: Int) {
    MATCH(R.id.studentAssistantMatch), ORGANIZATIONS(R.id.studentAssistantOrganizations),
    MEMBERSHIP(R.id.studentAssistantMembership), UPDATES(R.id.studentAssistantUpdates)
}
