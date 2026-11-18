package com.example.kayara

import android.content.Intent
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.example.kayara.data.AccountAccess
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.DatabaseException
import com.example.kayara.auth.SupabaseAuth

/** Block privileged controls until the server confirms access, and react to revocation. */
object AccountAccessGuard {
    /**
     * How long a server-confirmed access answer lets screens open, or come back after Back, without the
     * loading cover (user report 2026-11-18: "just pressing the back button requires a loading animation").
     * The server is still asked again in the background every time; a revoked role still covers the screen
     * and redirects, and every privileged action is still authorized by the server itself.
     */
    private const val RECENT_MILLIS = 5 * 60 * 1000L
    private class Confirmed(val uid: String, val access: AccountAccess, val at: Long)
    @Volatile private var confirmed: Confirmed? = null

    /** The last access the server confirmed for [uid], if recent. Memory only; another account never matches. */
    internal fun recentAccess(uid: String): AccountAccess? =
        confirmed?.takeIf { it.uid == uid && SystemClock.elapsedRealtime() - it.at in 0 until RECENT_MILLIS }?.access

    /** Forget the remembered answer (sign-out, tests): the next screen waits for the server again. */
    internal fun forgetRecentAccess() { confirmed = null }

    fun attach(activity: AppCompatActivity, displayCachedContent: Boolean = false, allowed: (AccountAccess) -> Boolean) {
        // Only student display surfaces opt in. This is a presentation hint, never an access grant.
        // Staff controls and every server-side authorization check still wait for current access.
        val uid = SupabaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            activity.startActivity(Intent(activity, StudentLoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            activity.finish()
            return
        }
        fun canDisplaySavedContent() = displayCachedContent && uid != null &&
            SupabaseAuth.getInstance().currentUser?.let { it.uid == uid && it.isEmailVerified } == true &&
            StartupDestinationCache.destination(activity) != null
        // Access the server confirmed moments ago (this screen or another) still allows this screen: show it now.
        // Note: [allowed] may start the screen's loading; every screen's callback is safe to repeat.
        fun recentlyAllowed(): Boolean {
            if (SupabaseAuth.getInstance().currentUser?.uid != uid) return false
            val recent = recentAccess(uid) ?: return false
            if (!recent.coordinator && (!recent.emailVerified || !recent.onboardingComplete)) return false
            return allowed(recent)
        }
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        // Animated skeleton of the page being opened (its own layout, see PageSkeletons) + status capsule;
        // opaque at once so privileged controls never show early.
        val cover = AccountLoadingView(activity)
        if (canDisplaySavedContent()) cover.hideNow() else cover.prepare()
        content.addView(cover, FrameLayout.LayoutParams(-1, -1))
        var listener: ListenerRegistration? = null
        var leaving = false
        var watching = false
        val sessionListener: (SupabaseAuth) -> Unit = { auth ->
            if (watching && uid != null && auth.currentUser?.uid != uid && !leaving &&
                !activity.isFinishing && !activity.isDestroyed) {
                leaving = true
                forgetRecentAccess()
                cover.checking(PageSkeletons.forActivity(activity))
                activity.startActivity(Intent(activity, StudentLoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                activity.finish()
            }
        }
        fun watch() {
            listener?.remove()
            // Returning with Back, or opening another screen soon after, needs no loading cover: the content
            // shows at once and the check below runs silently. Only a first or long-delayed check is covered.
            if (canDisplaySavedContent() || recentlyAllowed()) cover.hideNow() else cover.checking(PageSkeletons.forActivity(activity))
            listener = SupabaseDatabase.getInstance().watchAccountAccess { access, error ->
                if (activity.isFinishing || activity.isDestroyed || leaving) return@watchAccountAccess
                if (access != null && error == null) confirmed = Confirmed(uid, access, SystemClock.elapsedRealtime())
                if (error != null || access == null) {
                    // A dropped connection doesn't hide content that was just confirmed; a refusal still would.
                    if ((canDisplaySavedContent() || recentAccess(uid) != null) && error is DatabaseException && error.code in
                        setOf(DatabaseException.Code.UNAVAILABLE, DatabaseException.Code.DEADLINE_EXCEEDED)) return@watchAccountAccess
                    cover.failed(activity.getString(R.string.access_load_failed)) { watch() }
                } else if (!access.coordinator && !access.emailVerified) {
                    leaving = true
                    activity.startActivity(Intent(activity, VerifyEmailActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    activity.finish()
                } else if (!access.coordinator && !access.onboardingComplete) {
                    leaving = true
                    activity.startActivity(Intent(activity, StudentSignUpActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    activity.finish()
                } else if (allowed(access)) {
                    StartupDestinationCache.remember(activity, access)
                    cover.dismiss()
                } else {
                    leaving = true
                    Toast.makeText(activity, if (access.hasProfile) R.string.manager_access_missing
                        else R.string.verification_profile_missing, Toast.LENGTH_LONG).show()
                    activity.startActivity(Intent(activity, if (access.hasProfile) StudentDashboardActivity::class.java
                        else StudentLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    activity.finish()
                }
            }
        }
        cover.setOnClickListener { if (!cover.isChecking()) watch() }
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                watching = true
                SupabaseAuth.getInstance().addAuthStateListener(sessionListener)
                watch()
            }
            override fun onStop(owner: LifecycleOwner) {
                watching = false
                SupabaseAuth.getInstance().removeAuthStateListener(sessionListener)
                listener?.remove(); listener = null
                // Covered again only if the confirmation is old; onStart decides with the same rule.
                if (canDisplaySavedContent() || recentAccess(uid) != null) cover.hideNow() else cover.checking(PageSkeletons.forActivity(activity))
            }
            override fun onDestroy(owner: LifecycleOwner) {
                listener?.remove()
                SupabaseAuth.getInstance().removeAuthStateListener(sessionListener)
            }
        })
    }
}
