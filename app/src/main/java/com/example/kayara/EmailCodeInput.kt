package com.example.kayara

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.InputFilter
import android.text.InputType
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatEditText

/** One real editable field provides native paste, selection, delete, IME and TalkBack semantics. */
class EmailCodeInput @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : AppCompatEditText(context, attrs) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    init {
        inputType = InputType.TYPE_CLASS_NUMBER
        keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789")
        filters = arrayOf(InputFilter.LengthFilter(6))
        isSingleLine = true; isSaveEnabled = false; isCursorVisible = false
        if (android.os.Build.VERSION.SDK_INT >= 26) importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        background = null
        setWillNotDraw(false)
        setPadding(0, 0, 0, 0)
        contentDescription = context.getString(R.string.signup_code_accessibility)
        minHeight = (64 * resources.displayMetrics.density).toInt()
    }
    override fun onDraw(canvas: Canvas) {
        val saved = canvas.save()
        // TextView centers its internal line by scrolling; our cells belong to the viewport.
        canvas.translate(scrollX.toFloat(), scrollY.toFloat())
        ink.typeface = typeface
        val density = resources.displayMetrics.density
        val gap = 8 * density
        val box = (width - gap * 5) / 6f
        val code = text?.toString().orEmpty()
        for (i in 0..5) {
            val area = RectF(i * (box + gap), 4 * density, i * (box + gap) + box, height - 4 * density)
            ink.style = Paint.Style.FILL; ink.color = context.getColor(R.color.surface_card)
            canvas.drawRoundRect(area, 12 * density, 12 * density, ink)
            ink.style = Paint.Style.STROKE; ink.strokeWidth = if (hasFocus() && i == selectionStart.coerceAtMost(5)) 2 * density else density
            ink.color = context.getColor(if (hasFocus() && i == selectionStart.coerceAtMost(5)) R.color.action_blue else R.color.outline)
            canvas.drawRoundRect(area, 12 * density, 12 * density, ink)
            ink.style = Paint.Style.FILL; ink.color = context.getColor(R.color.text_primary)
            ink.textSize = 22 * resources.displayMetrics.scaledDensity; ink.textAlign = Paint.Align.CENTER
            canvas.drawText(code.getOrNull(i)?.toString().orEmpty(), area.centerX(), area.centerY() - (ink.ascent() + ink.descent()) / 2, ink)
        }
        canvas.restoreToCount(saved)
    }
    override fun onSelectionChanged(selStart: Int, selEnd: Int) { super.onSelectionChanged(selStart, selEnd); invalidate() }

    override fun onTextContextMenuItem(id: Int): Boolean {
        if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val value = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
            if (value != null && VerificationCodePolicy.isValid(value)) { replaceCode(value); return true }
        }
        return super.onTextContextMenuItem(id)
    }
    override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs) ?: return null
        return object : android.view.inputmethod.InputConnectionWrapper(connection, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val value = text?.toString()?.trim()
                if (value != null && VerificationCodePolicy.isValid(value)) { replaceCode(value); return true }
                return super.commitText(text, newCursorPosition)
            }
        }
    }
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        val handled = super.onTouchEvent(event)
        if (event.actionMasked == android.view.MotionEvent.ACTION_UP && isEnabled) {
            val gap = 8 * resources.displayMetrics.density
            val slot = ((event.x / ((width + gap) / 6f)).toInt()).coerceIn(0, 5)
            setSelection(slot.coerceAtMost(text?.length ?: 0))
        }
        return handled
    }
    private fun replaceCode(value: String) { setText(value); setSelection(value.length) }
}
