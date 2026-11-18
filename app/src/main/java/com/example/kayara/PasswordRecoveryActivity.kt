package com.example.kayara

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.TextViewCompat
import androidx.core.widget.doAfterTextChanged

/**
 * Password reset, step 1 of 3 (redesign 2026-11-17): request the email link. From Profile → Settings the
 * signed-in account's email is locked, because the link can only reset that account; from sign-in it is editable.
 */
class PasswordRecoveryActivity : AppCompatActivity() {
    private val model: PasswordRecoveryModel by viewModels()
    private val handler = Handler(Looper.getMainLooper())
    private var locked = false
    private val countdown = object : Runnable {
        override fun run() { renderControls(); handler.postDelayed(this, 1000L) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_password_recovery)
        UniviaInsets.apply(this)
        val prefilled = intent.getStringExtra(EMAIL).orEmpty()
        val fromSettings = intent.getBooleanExtra(FROM_SETTINGS, false)
        locked = fromSettings && prefilled.isNotBlank()
        val email = findViewById<EditText>(R.id.recoveryEmail)
        if (savedInstanceState == null || locked) email.setText(prefilled)
        findViewById<TextView>(R.id.recoveryEyebrow).setText(if (fromSettings) R.string.password_change_eyebrow else R.string.password_recovery_eyebrow)
        findViewById<TextView>(R.id.recoveryTitle).setText(if (fromSettings) R.string.password_change_title else R.string.password_recovery_title)
        findViewById<TextView>(R.id.recoverySubtitle).setText(if (fromSettings) R.string.password_change_subtitle else R.string.password_recovery_subtitle)
        findViewById<View>(R.id.recoveryEmailLock).visibility = if (locked) View.VISIBLE else View.GONE
        findViewById<View>(R.id.recoveryEmailNote).visibility = if (locked) View.VISIBLE else View.GONE
        if (locked) {
            email.isFocusable = false; email.isLongClickable = false; email.isCursorVisible = false
            email.setPaddingRelative(email.paddingStart, email.paddingTop, (48 * resources.displayMetrics.density).toInt(), email.paddingBottom)
            email.contentDescription = "${getString(R.string.password_recovery_email)}: $prefilled. ${getString(R.string.password_recovery_locked_note)}"
        }
        email.doAfterTextChanged { model.editEmail(it.toString()) }
        findViewById<View>(R.id.recoverySend).setOnClickListener { model.send(email.text.toString()) }
        email.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { model.send(email.text.toString()); true } else false
        }
        findViewById<View>(R.id.recoveryBack).setOnClickListener { finish() }
        findViewById<View>(R.id.recoveryOpenEmail).setOnClickListener {
            try { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)) }
            catch (_: ActivityNotFoundException) { Toast.makeText(this, R.string.verification_mail_missing, Toast.LENGTH_LONG).show() }
        }
        model.state.observe(this) { state ->
            findViewById<RegistrationProgressView>(R.id.recoveryProgress).render(if (state.sent) 2 else 1, STEPS,
                getString(if (state.sent) R.string.password_recovery_progress_email else R.string.password_recovery_progress_request))
            findViewById<TextView>(R.id.recoveryStatus).apply {
                // The default explanation is already the subtitle and the steps card; the box reports what happened.
                visibility = if (state.busy || state.sent || state.error) View.VISIBLE else View.GONE
                setText(state.message)
                val tone = when { state.error -> R.color.error; state.sent -> R.color.success; else -> R.color.text_primary }
                setTextColor(getColor(tone))
                background = when {
                    state.error -> getDrawable(R.drawable.registration_error_bg)
                    state.sent -> GradientDrawable().apply { cornerRadius = 14 * resources.displayMetrics.density; setColor(getColor(R.color.success_soft)) }
                    else -> getDrawable(R.drawable.registration_card)
                }
                setCompoundDrawablesRelativeWithIntrinsicBounds(if (state.sent) R.drawable.ic_check_circle_filled else 0, 0, 0, 0)
                TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(getColor(tone)))
            }
            findViewById<View>(R.id.recoveryOpenEmail).visibility = if (state.sent) View.VISIBLE else View.GONE
            renderControls()
        }
    }

    private fun renderControls() {
        val state = model.state.value ?: return
        val remaining = model.remainingSeconds
        findViewById<TextView>(R.id.recoverySend).apply {
            isEnabled = !state.busy && remaining == 0
            text = when {
                state.busy -> getString(R.string.password_recovery_sending)
                remaining > 0 -> getString(R.string.password_recovery_wait, remaining)
                state.sent -> getString(R.string.password_recovery_resend)
                else -> getString(R.string.password_recovery_send)
            }
            // After the link is sent, "Open email app" becomes the main action and resending steps back.
            val primary = !state.sent
            setBackgroundResource(if (primary) R.drawable.neo_primary else R.drawable.neo_raised)
            setTextColor(getColor(if (primary) R.color.white else R.color.action_blue_dark))
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, if (primary && !state.busy) R.drawable.glass_arrow_forward else 0, 0)
            alpha = if (isEnabled || state.busy) 1f else 0.6f
        }
        findViewById<View>(R.id.recoveryLoading).visibility = if (state.busy) View.VISIBLE else View.GONE
        findViewById<View>(R.id.recoveryEmail).isEnabled = !state.busy
    }

    override fun onStart() { super.onStart(); handler.post(countdown) }
    override fun onStop() { handler.removeCallbacks(countdown); super.onStop() }

    companion object {
        private const val EMAIL = "recovery.email"
        private const val FROM_SETTINGS = "recovery.fromSettings"
        /** Request link → Check your email → New password. */
        const val STEPS = 3
        fun intent(context: Context, email: String, fromSettings: Boolean = false) = Intent(context, PasswordRecoveryActivity::class.java)
            .putExtra(EMAIL, email.trim().takeIf { '@' in it }.orEmpty())
            .putExtra(FROM_SETTINGS, fromSettings)
    }
}
