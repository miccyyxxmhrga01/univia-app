package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import android.view.View
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.example.kayara.auth.AuthCallbackDestination
import com.example.kayara.auth.SupabaseAuth

data class AuthCallbackState(val destination: AuthCallbackDestination? = null, val failed: Boolean = false)
class AuthCallbackModel : ViewModel() {
    val state = MutableLiveData(AuthCallbackState())
    private var started = false
    fun start(url: String) {
        if (started) return
        started = true
        SupabaseAuth.getInstance().handleCallback(url).addOnSuccessListener {
            state.value = AuthCallbackState(destination = it)
        }.addOnFailureListener { state.value = AuthCallbackState(failed = true) }
    }
}

/** PKCE codes are exchanged only against the request stored on this phone. No tokens are accepted from URLs. */
class AuthCallbackActivity : AppCompatActivity() {
    private val model: AuthCallbackModel by viewModels()
    private var navigating = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_auth_callback)
        UniviaInsets.apply(this)
        findViewById<View>(R.id.authCallbackBack).setOnClickListener {
            startActivity(Intent(this, StudentLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
        }
        model.state.observe(this) { state ->
            if (state.failed) {
                findViewById<TextView>(R.id.authCallbackStatus).setText(R.string.auth_link_failed)
                findViewById<View>(R.id.authCallbackBack).visibility = View.VISIBLE
            } else if (state.destination != null && !navigating) {
                navigating = true
                val next = if (state.destination == AuthCallbackDestination.PASSWORD_RECOVERY)
                    Intent(this, ResetPasswordActivity::class.java)
                else Intent(this, StudentSignUpActivity::class.java)
                startActivity(next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }
        }
        model.start(intent.dataString.orEmpty())
    }
}
