package com.example.kayara

import android.content.Context
import com.example.kayara.data.AccountAccess
import com.example.kayara.auth.SupabaseAuth

/** A navigation hint only. Each dashboard still checks current access with the server. */
internal object StartupDestinationCache {
    private const val FILE = "startup_destination"

    fun remember(context: Context, access: AccountAccess) {
        val uid = SupabaseAuth.getInstance().currentUser?.uid ?: return
        if (!access.coordinator && (!access.hasProfile || !access.emailVerified || !access.onboardingComplete)) return
        val landing = access.landing()
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("user_id", uid).putBoolean("coordinator", access.coordinator).putBoolean("onboarding_complete", true)
            .putString("landing_home", landing.home.name).putString("landing_org", landing.organizationId).apply()
    }

    /**
     * The last server-confirmed home for this signed-in account, so a returning launch opens it
     * directly instead of first drawing the full registration scene to resolve state (~4.5s blank).
     * Still only a hint: the destination's AccountAccessGuard re-checks access and redirects.
     */
    fun landingIntent(context: Context): android.content.Intent? {
        if (destination(context) == null) return null
        val saved = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val home = runCatching { com.example.kayara.data.AccountHome.valueOf(saved.getString("landing_home", null) ?: return null) }.getOrNull() ?: return null
        val organizationId = saved.getString("landing_org", null).orEmpty()
        val target = when (home) {
            com.example.kayara.data.AccountHome.COORDINATOR -> SuperAdminDashboardActivity::class.java
            com.example.kayara.data.AccountHome.PRESIDENT -> AdminDashboardActivity::class.java
            com.example.kayara.data.AccountHome.OFFICER -> OfficerWorkspaceActivity::class.java
            com.example.kayara.data.AccountHome.STUDENT -> StudentDashboardActivity::class.java
            else -> return null
        }
        if (home in setOf(com.example.kayara.data.AccountHome.PRESIDENT, com.example.kayara.data.AccountHome.OFFICER) && organizationId.isBlank()) return null
        return android.content.Intent(context, target).apply {
            if (organizationId.isNotBlank()) putExtra("organizationId", organizationId)
        }
    }

    fun destination(context: Context): Class<*>? {
        val uid = SupabaseAuth.getInstance().currentUser?.uid ?: return null
        val saved = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (saved.getString("user_id", null) != uid) return null
        if (!saved.getBoolean("onboarding_complete", false)) return null
        return if (saved.getBoolean("coordinator", false)) SuperAdminDashboardActivity::class.java
            else StudentDashboardActivity::class.java
    }
}
