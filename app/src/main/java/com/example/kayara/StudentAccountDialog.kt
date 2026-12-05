package com.example.kayara

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.example.kayara.CoordinatorKit as K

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
                fun raw(key: String) = document.getString(key).orEmpty()
                fun value(key: String) = raw(key).ifBlank { getString(R.string.student_premium_not_set) }
                body?.addView(
                    identityCard(requireContext(), value("fullName"), value("studentId"), value("course"), value("yearLevel"), raw("profileImageUrl")),
                    LinearLayout.LayoutParams(-1, -2)
                )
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
        internal fun identityCard(context: Context, name: String, studentId: String, course: String, year: String, photoUrl: String = ""): View {
            val wrapper = K.column(context)
            val card = LinearLayout(context).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xFF240E4D.toInt(), 0xFF4C1D95.toInt(), 0xFF1558BB.toInt())
                ).apply {
                    cornerRadius = K.dp(context, 22).toFloat()
                    setStroke(K.dp(context, 1), 0x45FFFFFF)
                }
                orientation = LinearLayout.VERTICAL
                val inset = K.dp(context, 18); setPadding(inset, inset, inset, inset)
            }
            val top = K.hRow(context)
            top.addView(K.text(context, context.getString(R.string.profile_campus), 11.5f, 1, 0xE6FFFFFF.toInt()),
                LinearLayout.LayoutParams(0, -2, 1f))
            top.addView(K.text(context, "OFFICIAL STUDENT ID", 9.5f, 1, Color.WHITE).apply {
                setPadding(K.dp(context, 8), K.dp(context, 3), K.dp(context, 8), K.dp(context, 3))
                background = GradientDrawable().apply { setColor(0x28FFFFFF); cornerRadius = K.dp(context, 99).toFloat() }
            })
            card.addView(top)

            val main = K.hRow(context).apply { setPadding(0, K.dp(context, 14), 0, K.dp(context, 14)) }
            main.addView(StudentShowcaseUi.avatar(context, name, photoUrl, 48), LinearLayout.LayoutParams(K.dp(context, 48), K.dp(context, 48)).apply {
                marginEnd = K.dp(context, 12)
            })
            val copy = K.column(context)
            copy.addView(K.text(context, name, 17f, 2, Color.WHITE).apply { ViewCompat.setAccessibilityHeading(this, true) })
            val metaText = listOf(course, year).filter { it.isNotBlank() && it != "Not set" }.joinToString(" · ")
            if (metaText.isNotBlank()) {
                copy.addView(K.text(context, metaText, 11.5f, 0, 0xD9FFFFFF.toInt()).apply { setPadding(0, K.dp(context, 3), 0, 0) })
            }
            main.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(main)

            card.addView(View(context).apply { setBackgroundColor(0x30FFFFFF) },
                LinearLayout.LayoutParams(-1, maxOf(1, K.dp(context, 1))).apply { bottomMargin = K.dp(context, 12) })

            val foot = K.column(context).apply {
                setPadding(K.dp(context, 10), K.dp(context, 7), K.dp(context, 10), K.dp(context, 7))
                background = GradientDrawable().apply { setColor(0x20FFFFFF); cornerRadius = K.dp(context, 12).toFloat() }
            }
            foot.addView(K.text(context, "STUDENT ID", 9.5f, 1, 0xCCFFFFFF.toInt()))
            foot.addView(K.text(context, studentId, 14f, 2, Color.WHITE).apply { id = R.id.studentIdentityNumber })
            card.addView(foot)
            wrapper.addView(card)

            val qrSide = K.dp(context, 172)
            val qrBmp = runCatching {
                StudentProfileQr.bitmap(name, studentId, context.getString(R.string.profile_campus), qrSide, course, year)
            }.getOrNull()
            if (qrBmp != null) {
                val qrFrame = FrameLayout(context).apply {
                    background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = K.dp(context, 18).toFloat(); setStroke(K.dp(context, 1), 0xFFECE4FA.toInt()) }
                    setPadding(K.dp(context, 10), K.dp(context, 10), K.dp(context, 10), K.dp(context, 10))
                    addView(ImageView(context).apply {
                        setImageBitmap(qrBmp); scaleType = ImageView.ScaleType.FIT_CENTER
                        contentDescription = context.getString(R.string.profile_qr_description)
                    }, FrameLayout.LayoutParams(qrSide, qrSide, Gravity.CENTER))
                }
                wrapper.addView(qrFrame, LinearLayout.LayoutParams(-2, -2).apply {
                    gravity = Gravity.CENTER_HORIZONTAL; topMargin = K.dp(context, 14)
                })
                wrapper.addView(K.secondary(context, "Scan to view pass or open Univia", 11.5f).apply {
                    gravity = Gravity.CENTER; setPadding(0, K.dp(context, 6), 0, 0)
                })
            }
            return wrapper
        }
        /** The Student ID window. Sign out uses the shared AccountScreens confirmation in every role. */
        fun show(manager: FragmentManager) {
            if (manager.isStateSaved || manager.findFragmentByTag(ID_TAG) != null) return
            StudentAccountDialog().showNow(manager, ID_TAG)
        }
    }
}
