package com.example.kayara

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.TextView
import androidx.annotation.StringRes

/** Plain explanatory text with one native, accessible link instead of a whole-row button. */
internal fun TextView.bindAccountPrompt(@StringRes prompt: Int, @StringRes action: Int, onSelected: () -> Unit) {
    val label = context.getString(action)
    val content = SpannableString(context.getText(prompt))
    val start = content.toString().indexOf(label)
    require(start >= 0) { "Account link must be part of its prompt." }
    val end = start + label.length
    content.setSpan(object : ClickableSpan() {
        override fun onClick(widget: View) { if (widget.isEnabled) onSelected() }
        override fun updateDrawState(paint: TextPaint) {
            super.updateDrawState(paint)
            paint.color = context.getColor(R.color.action_blue_dark)
            paint.isUnderlineText = true
        }
    }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    content.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    text = content
    movementMethod = LinkMovementMethod.getInstance()
    highlightColor = context.getColor(R.color.action_blue_soft)
}
