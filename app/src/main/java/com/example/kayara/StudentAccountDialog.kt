package com.example.kayara

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Lifecycle-restored Student ID window. Opening or cancelling never changes the session. */
class StudentAccountDialog : DialogFragment() {
    private var body: LinearLayout? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val dp = resources.displayMetrics.density
        body = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt())
        }
        val scroll = ScrollView(requireContext()).apply { addView(body) }
        return builder.setTitle(R.string.profile_student_id).setView(scroll)
            .setPositiveButton(android.R.string.ok, null).create()
    }

    override fun onStart() {
        super.onStart()
        loadIdentity()
    }

    private fun loadIdentity() {
        val uid = SupabaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) { dismiss(); return }
        message(getString(R.string.profile_loading))
        SupabaseDatabase.getInstance().collection("users").document(uid).get(useCache = true)
            .addOnSuccessListener { document ->
                if (!isAdded || body == null || SupabaseAuth.getInstance().currentUser?.uid != uid) return@addOnSuccessListener
                if (!document.exists()) { showError(); return@addOnSuccessListener }
                body?.removeAllViews()
                fun value(key: String) = document.getString(key).orEmpty().ifBlank { getString(R.string.student_premium_not_set) }
                body?.addView(identityCard(requireContext(), value("fullName"), value("studentId"), value("course"), value("yearLevel")), LinearLayout.LayoutParams(-1, -2))
            }.addOnFailureListener { if (isAdded && body != null) showError() }
    }

    private fun message(text: String) {
        body?.removeAllViews()
        body?.addView(TextView(requireContext()).apply {
            this.text = text; setTextAppearance(R.style.TextAppearance_Home_Body)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
    }

    private fun showError() {
        message(getString(R.string.profile_load_error))
        body?.addView(com.google.android.material.button.MaterialButton(requireContext()).apply {
            setText(R.string.explore_retry); isAllCaps = false; setOnClickListener { loadIdentity() }
        })
    }

    override fun onDestroyView() { body = null; super.onDestroyView() }

    companion object {
        const val ID_TAG = "studentIdentityWindow"
        internal fun identityCard(context: Context, name: String, studentId: String, course: String, year: String): View {
            val dp = context.resources.displayMetrics.density
            val card = LinearLayout(context).apply {
                background = CoordinatorKit.surface(context, CoordinatorSurface.GLASS, 20f)
                orientation = LinearLayout.VERTICAL
                val inset = (16 * dp).toInt(); setPadding(inset, inset, inset, inset)
            }
            fun line(text: String, title: Boolean = false): TextView = TextView(context).apply {
                this.text = text
                setTextAppearance(if (title) R.style.TextAppearance_Profile_Name else R.style.TextAppearance_Home_Body)
                setPadding(0, (4 * dp).toInt(), 0, (4 * dp).toInt())
                if (title) ViewCompat.setAccessibilityHeading(this, true)
            }.also { card.addView(it) }
            line(name, true)
            line(context.getString(R.string.profile_id_value, studentId)).id = R.id.studentIdentityNumber
            line(course); line(year); line(context.getString(R.string.profile_campus))
            return card
        }
        /** The Student ID window. Sign out uses the shared AccountScreens confirmation in every role. */
        fun show(manager: FragmentManager) {
            if (manager.isStateSaved || manager.findFragmentByTag(ID_TAG) != null) return
            StudentAccountDialog().showNow(manager, ID_TAG)
        }
    }
}
