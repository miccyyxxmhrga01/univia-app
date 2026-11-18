package com.example.kayara

import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/**
 * Asks before system Back or an on-screen back control discards edits.
 *
 * Callers supply [state], a plain description of the editable values. [markClean] records the
 * saved/loaded state; any later difference is treated as unsaved work. Nothing is persisted.
 */
class UnsavedChangesGuard(
    private val activity: AppCompatActivity,
    private val state: () -> String
) {
    private var baseline: String? = null
    private var leaving = false
    private val callback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = requestExit()
    }

    init { activity.onBackPressedDispatcher.addCallback(activity, callback) }

    /** Call once the screen shows its saved values (after loading, and again after a successful save). */
    fun markClean() { baseline = state() }

    fun hasChanges(): Boolean = baseline != null && !leaving && state() != baseline

    /** Use for toolbar/back buttons so they behave exactly like system Back. */
    fun requestExit() {
        if (leaving || activity.isFinishing) return
        if (!hasChanges()) { leave(); return }
        AlertDialog.Builder(activity)
            .setTitle(R.string.ui_unsaved_title)
            .setMessage(R.string.ui_unsaved_message)
            .setNegativeButton(R.string.ui_unsaved_keep, null)
            .setPositiveButton(R.string.ui_unsaved_discard) { _, _ -> leave() }
            .show()
    }

    /** Leave without asking, e.g. after a successful save. */
    fun leave() {
        leaving = true
        callback.isEnabled = false
        activity.finish()
    }
}
