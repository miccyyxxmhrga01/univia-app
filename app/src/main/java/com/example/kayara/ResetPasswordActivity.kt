package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.core.widget.doAfterTextChanged
import com.example.kayara.data.SupabaseDatabase
import com.google.android.material.textfield.TextInputLayout
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskExecutors
import java.util.concurrent.Executor
import com.example.kayara.auth.SupabaseAuth

data class ResetPasswordState(val busy: Boolean = false, val email: String? = null,
    val message: Int = R.string.password_reset_description, val error: Boolean = false,
    val loading: Boolean = false, val policy: RegistrationPolicy? = null, val detail: String? = null)

interface ResetPasswordGateway {
    fun policy(): Task<RegistrationPolicy>
    fun save(password: String): Task<String>
}
class SupabaseResetPasswordGateway : ResetPasswordGateway {
    override fun policy(): Task<RegistrationPolicy> = SupabaseDatabase.getInstance().registrationConfig().continueWith { result ->
        RegistrationPolicy.fromJson(result.result)
    }
    override fun save(password: String): Task<String> = SupabaseAuth.getInstance().updateRecoveredPassword(password)
}
class ResetPasswordModel(
    private val gateway: ResetPasswordGateway = SupabaseResetPasswordGateway(),
    private val callbacks: Executor = TaskExecutors.MAIN_THREAD
) : ViewModel() {
    val state = MutableLiveData(ResetPasswordState())
    private var cleared = false
    fun load() {
        val current = state.value ?: return
        if (cleared || current.loading || current.busy || current.policy != null) return
        state.value = current.copy(loading = true, error = false, detail = null, message = R.string.reset_policy_loading)
        gateway.policy().addOnCompleteListener(callbacks) { result ->
            if (cleared) return@addOnCompleteListener
            state.value = if (result.isSuccessful) ResetPasswordState(policy = result.result)
            else ResetPasswordState(error = true, message = R.string.reset_policy_failed)
        }
    }
    fun save(password: String, confirmation: String) {
        val current = state.value ?: return
        val policy = current.policy ?: return
        if (cleared || current.busy || current.loading || current.email != null) return
        policy.passwordError(password, confirmation)?.let { error ->
            state.value = current.copy(error = true, detail = error)
            return
        }
        state.value = current.copy(busy = true, error = false, detail = null, message = R.string.password_reset_saving)
        gateway.save(password).addOnCompleteListener(callbacks) { result ->
            if (cleared) return@addOnCompleteListener
            state.value = if (result.isSuccessful) current.copy(email = result.result, error = false, detail = null)
            else current.copy(message = if (authenticationProblem(result.exception) == AuthProblem.NETWORK)
                R.string.auth_network_error else R.string.password_reset_failed, error = true, detail = null)
        }
    }
    override fun onCleared() { cleared = true; super.onCleared() }
}

/** Password reset, step 3 of 3 (redesign 2026-11-17): choose the new password after opening the email link. */
class ResetPasswordActivity : AppCompatActivity() {
    private val model: ResetPasswordModel by viewModels()
    private var navigating = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val recovery = SupabaseAuth.getInstance().recoveryUser
        if (recovery == null) { signIn(); return }
        setContentView(R.layout.activity_reset_password)
        UniviaInsets.apply(this)
        findViewById<RegistrationProgressView>(R.id.resetProgress).render(PasswordRecoveryActivity.STEPS, PasswordRecoveryActivity.STEPS,
            getString(R.string.password_recovery_progress_password))
        recovery.email.takeIf(String::isNotBlank)?.let { email ->
            findViewById<TextView>(R.id.resetAccount).apply { text = getString(R.string.password_reset_account, email); visibility = View.VISIBLE }
        }
        val password = findViewById<EditText>(R.id.resetPassword)
        val confirmation = findViewById<EditText>(R.id.resetConfirmation)
        eye(findViewById(R.id.resetPasswordBox), password)
        eye(findViewById(R.id.resetConfirmationBox), confirmation)
        val requirements = findViewById<android.widget.LinearLayout>(R.id.resetRequirements)
        var checklist: PasswordRequirementsView? = null
        var renderedPolicy: RegistrationPolicy? = null
        password.doAfterTextChanged { checklist?.updatePassword(it?.toString().orEmpty()) }
        val save = { model.save(password.text.toString(), confirmation.text.toString()) }
        findViewById<View>(R.id.resetRetry).setOnClickListener { model.load() }
        findViewById<View>(R.id.resetSave).setOnClickListener { save() }
        confirmation.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { save(); true } else false }
        findViewById<View>(R.id.resetBack).setOnClickListener { SupabaseAuth.getInstance().signOut(); signIn() }
        model.state.observe(this) { state ->
            findViewById<TextView>(R.id.resetStatus).apply {
                // The description is already the subtitle; this box only reports loading, saving and problems.
                visibility = if (state.error || state.detail != null || state.loading || state.busy) View.VISIBLE else View.GONE
                text = state.detail ?: getString(state.message)
                setTextColor(getColor(if (state.error) R.color.error else R.color.text_primary))
                setBackgroundResource(if (state.error) R.drawable.registration_error_bg else R.drawable.registration_card)
            }
            if (state.policy != null && state.policy != renderedPolicy) {
                renderedPolicy = state.policy; requirements.removeAllViews()
                checklist = PasswordRequirementsView(this, state.policy).also { requirements.addView(it); it.updatePassword(password.text) }
            }
            findViewById<View>(R.id.resetRetry).visibility = if (state.error && state.policy == null && !state.loading) View.VISIBLE else View.GONE
            for (id in listOf(R.id.resetPassword, R.id.resetConfirmation, R.id.resetBack)) findViewById<View>(id).isEnabled = !state.busy
            findViewById<TextView>(R.id.resetSave).apply {
                isEnabled = !state.busy && !state.loading && state.policy != null
                setText(if (state.busy) R.string.password_reset_saving else R.string.password_reset_save)
                alpha = if (isEnabled || state.busy) 1f else 0.6f
            }
            findViewById<View>(R.id.resetLoading).visibility = if (state.busy) View.VISIBLE else View.GONE
            if (state.email != null && !navigating) { navigating = true; signIn(state.email) }
        }
        model.load()
    }

    /** The same show/hide eye as account creation. */
    private fun eye(box: TextInputLayout, field: EditText) {
        box.setEndIconOnClickListener {
            val show = field.transformationMethod is PasswordTransformationMethod
            field.transformationMethod = if (show) null else PasswordTransformationMethod.getInstance()
            box.setEndIconDrawable(if (show) R.drawable.ic_eye_off else R.drawable.ic_eye)
            box.setEndIconContentDescription(if (show) R.string.ui_hide_password else R.string.ui_show_password)
            field.setSelection(field.text.length)
        }
    }
    private fun signIn(email: String? = null) {
        val next = Intent(this, StudentLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        email?.let { next.putExtra(StudentLoginActivity.PASSWORD_CHANGED_EMAIL, it) }
        startActivity(next); finish()
    }
}
