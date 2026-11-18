package com.example.kayara

import android.app.Dialog
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** A selection is committed only after its readable, circular preview is confirmed. */
class RegistrationPhotoDialog : DialogFragment() {
    private var preview: ImageView? = null
    private var error: TextView? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val inset = (24 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(inset, inset / 2, inset, inset / 2)
        }
        content.addView(TextView(context).apply {
            setText(R.string.signup_photo_preview_hint); setTextAppearance(R.style.RegistrationBody)
            gravity = Gravity.CENTER
        })
        preview = ImageView(context).apply {
            contentDescription = getString(R.string.signup_photo_preview)
            background = context.getDrawable(R.drawable.registration_avatar_ring)
            val rim = (5 * resources.displayMetrics.density).toInt()
            setPadding(rim, rim, rim, rim)
        }.also {
            val size = (176 * resources.displayMetrics.density).toInt()
            content.addView(it, LinearLayout.LayoutParams(size, size).apply { topMargin = inset; bottomMargin = inset })
        }
        error = TextView(context).apply {
            setText(R.string.signup_photo_unreadable); setTextColor(context.getColor(R.color.error))
            textSize = 13f; gravity = Gravity.CENTER; visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }.also(content::addView)
        return MaterialAlertDialogBuilder(context)
            .setTitle(R.string.signup_photo_preview)
            .setView(ScrollView(context).apply { addView(content) })
            .setPositiveButton(R.string.signup_photo_use) { _, _ ->
                parentFragmentManager.setFragmentResult(RESULT, bundleOf(URI to requireArguments().getString(URI)))
            }
            .setNeutralButton(R.string.signup_photo_another) { _, _ -> parentFragmentManager.setFragmentResult(RESULT, bundleOf(CHOOSE to true)) }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        val use = (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE)
        use.isEnabled = false
        Glide.with(this).load(Uri.parse(requireArguments().getString(URI))).circleCrop()
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean): Boolean {
                    error?.visibility = View.VISIBLE
                    return false
                }
                override fun onResourceReady(resource: Drawable, model: Any, target: Target<Drawable>?, source: DataSource, first: Boolean): Boolean {
                    use.isEnabled = true
                    return false
                }
            }).into(checkNotNull(preview))
    }

    override fun onDestroyView() { preview = null; error = null; super.onDestroyView() }

    companion object {
        const val RESULT = "registrationPhoto"
        const val URI = "uri"
        const val CHOOSE = "choose"
        fun create(uri: Uri) = RegistrationPhotoDialog().apply { arguments = bundleOf(URI to uri.toString()) }
    }
}
