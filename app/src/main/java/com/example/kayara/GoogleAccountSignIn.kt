package com.example.kayara

import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.kayara.auth.SupabaseAuth
import com.google.android.gms.tasks.Task
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Both account buttons use Google's own chooser; the server verifies its ID token and nonce. */
object GoogleAccountSignIn {
    private var inFlight = false

    fun launch(activity: AppCompatActivity, onBusy: (Boolean) -> Unit, onError: (String) -> Unit) {
        if (inFlight) return
        inFlight = true
        onBusy(true)
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).hide(WindowInsetsCompat.Type.ime())
        activity.lifecycleScope.launch {
            try {
                val nonce = UUID.randomUUID().toString()
                val hashedNonce = MessageDigest.getInstance("SHA-256").digest(nonce.toByteArray())
                    .joinToString("") { "%02x".format(it) }
                // The explicit button flow includes all device accounts and supports adding another.
                val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID)
                    .setNonce(hashedNonce).build()
                val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                val credential = CredentialManager.create(activity).getCredential(activity, request).credential
                check(credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
                val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
                SupabaseAuth.getInstance().signInWithGoogleIdToken(token, nonce).awaitResult()
                // Reload the existing registration router for campus policy, incomplete profiles and staff access.
                activity.startActivity(Intent(activity, StudentSignUpActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                activity.finish()
            } catch (_: GetCredentialCancellationException) {
                // Closing Google's chooser leaves the form and any draft intact.
            } catch (error: CancellationException) {
                throw error
            } catch (error: GetCredentialException) {
                android.util.Log.w("GoogleAccountSignIn", "Credential request failed: ${error.type}")
                onError(activity.getString(R.string.google_sign_in_unavailable))
            } catch (error: Exception) {
                onError(activity.getString(if (authenticationProblem(error) == AuthProblem.NETWORK)
                    R.string.auth_network_error else R.string.google_sign_in_failed))
            } finally {
                inFlight = false
                if (!activity.isDestroyed) onBusy(false)
            }
        }
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { if (continuation.isActive) continuation.resume(it) }
        addOnFailureListener { if (continuation.isActive) continuation.resumeWithException(it) }
        addOnCanceledListener { continuation.cancel() }
    }
}
