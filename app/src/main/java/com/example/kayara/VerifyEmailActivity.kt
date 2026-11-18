package com.example.kayara

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.widget.EditText
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.auth.SupabaseAuth

class VerifyEmailActivity : AppCompatActivity() {
    private val model: EmailVerificationModel by viewModels()
    private val handler = Handler(Looper.getMainLooper())
    private var navigating = false
    private val countdown = object : Runnable {
        override fun run() { renderButtons(); handler.postDelayed(this, 1000L) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val address = SupabaseAuth.getInstance().verificationEmail
        if (address == null) { signOut(); return }
        setContentView(R.layout.activity_verify_email)
        UniviaInsets.apply(this)
        installKeyboardLayout(this)
        findViewById<TextView>(R.id.verificationEmail).text = address.take(2) + "•••@" + address.substringAfter('@')
        findViewById<RegistrationProgressView>(R.id.verificationStepProgress).render(RegistrationStep.VERIFY)
        findViewById<TextView>(R.id.verificationTitle).text = "Verify Your Email"
        val code = findViewById<EditText>(R.id.verificationCode)
        fun submit() {
            code.clearFocus()
            androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).hide(androidx.core.view.WindowInsetsCompat.Type.ime())
            model.verify(code.text.toString().trim())
        }
        findViewById<View>(R.id.checkVerification).setOnClickListener { submit() }
        code.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { submit(); true } else false
        }
        findViewById<View>(R.id.resendVerification).setOnClickListener { code.text.clear(); model.resend() }
        findViewById<View>(R.id.verificationSignOut).setOnClickListener { signOut() }
        findViewById<View>(R.id.verificationBack).setOnClickListener { signOut() }
        listOf(R.id.checkVerification, R.id.openVerificationEmail, R.id.resendVerification, R.id.verificationSignOut).forEach { id ->
            findViewById<View>(id).accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info); info.className = "android.widget.Button"
                }
            }
        }
        findViewById<View>(R.id.openVerificationEmail).setOnClickListener {
            try { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)) }
            catch (_: ActivityNotFoundException) { Toast.makeText(this, R.string.verification_mail_missing, Toast.LENGTH_LONG).show() }
        }
        // System Back is easy to trigger by accident (gesture navigation); confirm before abandoning
        // the pending verification. The labelled Change Email / Back control remains a direct exit.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                androidx.appcompat.app.AlertDialog.Builder(this@VerifyEmailActivity)
                    .setTitle(R.string.ui_verify_leave_title)
                    .setMessage(getString(R.string.ui_verify_leave_message, address))
                    .setNegativeButton(R.string.ui_unsaved_keep, null)
                    .setPositiveButton(R.string.ui_verify_leave_confirm) { _, _ -> signOut() }
                    .show()
            }
        })
        model.state.observe(this) { state ->
            val useCode = state.method == EmailVerificationMethod.CODE
            findViewById<View>(R.id.verificationCodeLabel).visibility = if (useCode) View.VISIBLE else View.GONE
            code.visibility = if (useCode) View.VISIBLE else View.GONE
            findViewById<TextView>(R.id.verificationInstruction).text =
                if (useCode) "We’ve sent a 6-digit verification code to your university email." else getString(R.string.verification_link_instruction)
            findViewById<TextView>(R.id.checkVerification).setText(
                if (useCode) R.string.verification_check else R.string.verification_link_check)
            findViewById<TextView>(R.id.verificationStatus).apply {
                setText(state.message)
                setTextColor(getColor(if (state.error) R.color.error else R.color.text_primary))
                setBackgroundColor(if (state.error) getColor(R.color.error_soft) else android.graphics.Color.TRANSPARENT)
            }
            renderButtons()
            if (state.verified && !navigating) openAccount()
        }
        // A restored screen resumes the pending verification; only fresh signup sends automatically.
        model.initialize(savedInstanceState == null && intent.getBooleanExtra(SEND_ON_OPEN, false))
    }

    override fun onStart() { super.onStart(); if (!isFinishing) handler.post(countdown) }
    override fun onResume() {
        super.onResume()
        if (!isFinishing) {
            if (model.state.value?.verified == true && !navigating) openAccount() else model.check()
        }
    }
    override fun onStop() { handler.removeCallbacks(countdown); navigating = false; super.onStop() }

    private fun renderButtons() {
        val resend = findViewById<TextView>(R.id.resendVerification) ?: return
        val busy = model.state.value?.busy == true || navigating
        val remaining = model.remainingSeconds
        resend.isEnabled = !busy && remaining == 0
        resend.text = if (remaining > 0) getString(R.string.verification_resend_wait, remaining)
            else getString(if (model.state.value?.method == EmailVerificationMethod.CODE)
                R.string.verification_resend else R.string.verification_link_resend)
        findViewById<View>(R.id.checkVerification).isEnabled = !busy
        findViewById<View>(R.id.verificationCode).isEnabled = !busy
    }

    private fun openAccount() {
        navigating = true
        SupabaseDatabase.getInstance().accountAccess().addOnSuccessListener(this) { access ->
            if (!access.coordinator && !access.emailVerified) {
                navigating = false; model.report(R.string.verification_network_error); return@addOnSuccessListener
            }
            RegistrationNavigation.open(this, access)
        }.addOnFailureListener(this) {
            navigating = false
            model.report(R.string.verification_network_error)
        }
    }

    private fun signOut() {
        if (model.state.value?.busy == true) return
        SupabaseAuth.getInstance().signOut()
        SupabaseAuth.getInstance().abandonVerification()
        startActivity(Intent(this, StudentLoginActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    companion object {
        const val SEND_ON_OPEN = "verification.sendOnOpen"
        const val FROM_REGISTRATION = "verification.fromRegistration"
        fun installKeyboardLayout(activity: AppCompatActivity) {
            val root = (activity.findViewById<android.view.ViewGroup>(android.R.id.content)).getChildAt(0)
            root.viewTreeObserver.addOnGlobalLayoutListener {
                val editing = androidx.core.view.ViewCompat.getRootWindowInsets(root)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
                activity.findViewById<RegistrationProgressView>(R.id.verificationStepProgress)?.setCompact(editing)
                listOf(R.id.verificationHeader, R.id.verificationMailIcon, R.id.verificationTitle, R.id.verificationInstruction, R.id.openVerificationEmail).forEach { id ->
                    activity.findViewById<View>(id)?.visibility = if (editing) View.GONE else View.VISIBLE
                }
            }
        }
    }
}
