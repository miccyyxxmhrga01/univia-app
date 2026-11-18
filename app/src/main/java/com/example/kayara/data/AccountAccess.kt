package com.example.kayara.data

import org.json.JSONObject
import java.util.Locale

data class ManagedOrganization(val id: String, val name: String)
enum class AccountHome { COORDINATOR, PRESIDENT, OFFICER, STUDENT, VERIFICATION, ONBOARDING }
data class AccountLanding(val home: AccountHome, val organizationId: String = "")

/** Returned by the authenticated server. Local preferences never grant permissions. */
data class AccountAccess(val coordinator: Boolean, val hasProfile: Boolean, val organizations: List<ManagedOrganization>, val emailVerified: Boolean = false,
                         val profileComplete: Boolean = false, val onboardingComplete: Boolean = false,
                         val officerOrganizations: List<ManagedOrganization> = emptyList()) {
    fun landing(): AccountLanding {
        fun first(rows: List<ManagedOrganization>) = rows.filter { it.id.isNotBlank() && '/' !in it.id }
            .minWithOrNull(compareBy({ it.name.lowercase(Locale.ROOT) }, { it.id }))
        if (coordinator) return AccountLanding(AccountHome.COORDINATOR)
        if (!emailVerified) return AccountLanding(AccountHome.VERIFICATION)
        if (!onboardingComplete) return AccountLanding(AccountHome.ONBOARDING)
        first(organizations)?.let { return AccountLanding(AccountHome.PRESIDENT, it.id) }
        first(officerOrganizations)?.let { return AccountLanding(AccountHome.OFFICER, it.id) }
        return AccountLanding(AccountHome.STUDENT)
    }

    companion object {
        fun fromJson(value: JSONObject): AccountAccess {
            val rows = value.getJSONArray("organizations")
            return AccountAccess(value.getBoolean("coordinator"), value.getBoolean("hasProfile"),
                (0 until rows.length()).map { index ->
                    val row = rows.getJSONObject(index)
                    ManagedOrganization(row.getString("id"), row.getString("name"))
                }, value.opt("emailVerified") == true, value.opt("profileComplete") == true,
                value.opt("onboardingComplete") == true,
                value.optJSONArray("officerOrganizations")?.let { officers ->
                    (0 until officers.length()).map { index ->
                        val row = officers.getJSONObject(index)
                        ManagedOrganization(row.getString("id"), row.getString("name"))
                    }
                }.orEmpty())
        }
    }
}
