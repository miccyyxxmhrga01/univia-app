package com.example.kayara

import android.content.Intent
import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.example.kayara.data.AccountAccess
import com.example.kayara.data.AccountHome

object RegistrationNavigation {
    fun open(activity: AppCompatActivity, access: AccountAccess) {
        StartupDestinationCache.remember(activity, access)
        activity.startActivity(destinationIntent(activity, access))
        activity.finish()
    }

    internal fun destinationIntent(context: Context, access: AccountAccess): Intent {
        val landing = access.landing()
        val target = when (landing.home) {
            AccountHome.COORDINATOR -> SuperAdminDashboardActivity::class.java
            AccountHome.PRESIDENT -> AdminDashboardActivity::class.java
            AccountHome.OFFICER -> OfficerWorkspaceActivity::class.java
            AccountHome.VERIFICATION -> VerifyEmailActivity::class.java
            AccountHome.ONBOARDING -> StudentSignUpActivity::class.java
            AccountHome.STUDENT -> StudentDashboardActivity::class.java
        }
        return Intent(context, target).apply {
            if (landing.organizationId.isNotBlank()) putExtra("organizationId", landing.organizationId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
    }
    fun google(activity: AppCompatActivity, onBusy: (Boolean) -> Unit, onError: (String) -> Unit) =
        GoogleAccountSignIn.launch(activity, onBusy, onError)
}
