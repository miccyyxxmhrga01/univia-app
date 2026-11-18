package com.example.kayara

import com.example.kayara.data.AccountAccess
import org.json.JSONObject
import java.util.Locale

enum class RegistrationState(val step: Int) {
    NotStarted(1), AccountCreated(2), AwaitingEmailVerification(2), EmailVerified(3),
    ProfileIncomplete(3), ProfileComplete(4), Personalization(4), OnboardingComplete(4)
}

/** Gender choices for the student profile (requested 2026-11-14); "Prefer not to say" keeps it optional to disclose. */
object ProfileGender {
    val options = listOf("Female", "Male", "Prefer not to say")
}

/**
 * Screens of the account-creation flow (redesign 2026-11-17): one focused topic per screen.
 * Account and Verify create the identity; About you and Studies are the required profile (saved
 * together when Studies continues); Photo, Interests and Review are optional personalization that
 * the server confirms with complete_registration. Done is the welcome screen, not a numbered step.
 */
enum class RegistrationStep(val label: Int) {
    ACCOUNT(R.string.signup_step_account), VERIFY(R.string.signup_step_verify), ABOUT(R.string.signup_step_about),
    STUDIES(R.string.signup_step_studies), PHOTO(R.string.signup_step_photo), INTERESTS(R.string.signup_step_interests),
    REVIEW(R.string.signup_step_review), DONE(R.string.signup_step_done);
    /** 1-based position shown as "Step n of [COUNT]". */
    val number get() = ordinal + 1
    companion object {
        const val COUNT = 7
        val profile = listOf(ABOUT, STUDIES)
        val personalization = listOf(PHOTO, INTERESTS, REVIEW)
        /** Server state decides the phase; a saved local step only chooses a screen inside that phase. */
        fun resolve(state: RegistrationState, saved: RegistrationStep?): RegistrationStep = when (state) {
            RegistrationState.NotStarted -> ACCOUNT
            RegistrationState.AccountCreated, RegistrationState.AwaitingEmailVerification -> VERIFY
            RegistrationState.EmailVerified, RegistrationState.ProfileIncomplete -> saved?.takeIf { it in profile } ?: ABOUT
            RegistrationState.ProfileComplete, RegistrationState.Personalization ->
                saved?.takeIf { it in profile || it in personalization } ?: PHOTO
            RegistrationState.OnboardingComplete -> DONE
        }
        /** The previous screen, or null at the first screen of a phase (Account, About you). */
        fun previous(step: RegistrationStep): RegistrationStep? = when (step) {
            STUDIES -> ABOUT
            PHOTO -> STUDIES
            INTERESTS -> PHOTO
            REVIEW -> INTERESTS
            else -> null
        }
    }
}

/** Optional mobile number on the profile; the Edit profile page writes the same contactNumber field. */
object ContactNumber {
    private val allowed = Regex("^\\+?[0-9(][0-9 ()-]*$")
    fun error(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null
        val digits = trimmed.count(Char::isDigit)
        return if (!allowed.matches(trimmed) || digits !in 7..15 || trimmed.length > 20) "Enter a valid mobile number, like 0917 123 4567." else null
    }
}

/**
 * BISU Balilihan's fixed department → program choices (requested 2026-11-17), always shown in full, never
 * abbreviated. registration_config carries the same catalog (migration 20261115231526) and the server's copy
 * wins; this only fills in when the settings arrive without it, so the screen never falls back to free text.
 */
object CampusPrograms {
    const val CCIS = "College of Computing and Information Sciences"
    const val CTAS = "College of Technology and Allied Sciences"
    const val CCJ = "College of Criminal Justice"
    val byDepartment: Map<String, List<String>> = linkedMapOf(
        CCIS to listOf("Bachelor of Science in Computer Science", "Bachelor of Science in Information Technology"),
        CTAS to listOf("Bachelor of Science in Electrical Technology", "Bachelor of Science in Food Technology",
            "Bachelor of Science in Electronics Technology"),
        CCJ to listOf("Bachelor of Science in Criminology"))
}

/** Profile keys collected by the About you and Studies screens (all saved to users/{uid} together). */
object RegistrationFields {
    val about = listOf("firstName", "middleName", "lastName", "gender", "contactNumber")
    val studies = listOf("studentId", "college", "course", "yearLevel")
    val profile = about + studies
}

/** Navigation is a projection of authenticated identity and server-owned completion. */
object RegistrationRouter {
    fun resolve(signedIn: Boolean, verified: Boolean, pending: Boolean, access: AccountAccess?): RegistrationState = when {
        !signedIn -> if (pending) RegistrationState.AwaitingEmailVerification else RegistrationState.NotStarted
        !verified -> RegistrationState.AwaitingEmailVerification
        access == null -> RegistrationState.EmailVerified
        access.coordinator || access.onboardingComplete -> RegistrationState.OnboardingComplete
        access.profileComplete -> RegistrationState.Personalization
        else -> RegistrationState.ProfileIncomplete
    }
}

data class RegistrationPolicy(
    val domains: List<String>, val studentIdPattern: String, val emailStudentTemplate: String,
    val minimumPasswordLength: Int, val programs: List<String>, val colleges: List<String>,
    val years: List<String>, val interests: List<String>, val termsUrl: String, val privacyUrl: String,
    val passwordRequirements: String = "",
    val programsByCollege: Map<String, List<String>> = emptyMap()
) {
    fun programsFor(college: String): List<String> =
        if (programsByCollege.isEmpty()) programs else programsByCollege[college].orEmpty()
    fun emailError(value: String): String? {
        val email = value.trim().lowercase(Locale.ROOT)
        if (!email.matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) || email.length > 254) return "Enter a valid university email address."
        if (domains.isNotEmpty() && email.substringAfter('@') !in domains) return "Use your university email: ${domains.joinToString { "@$it" }}."
        return null
    }
    fun passwordRules(): List<RegistrationPasswordRule> = RegistrationPasswordRules.create(minimumPasswordLength, passwordRequirements)

    fun passwordError(password: String, confirmation: String): String? {
        val missing = passwordRules().firstOrNull { !it.isMet(password) }
        return when (missing?.kind) {
            RegistrationPasswordRule.Kind.LENGTH -> "Use at least ${missing.minimumLength} characters."
            RegistrationPasswordRule.Kind.UPPERCASE -> "Include at least one uppercase letter (A–Z)."
            RegistrationPasswordRule.Kind.LOWERCASE -> "Include at least one lowercase letter (a–z)."
            RegistrationPasswordRule.Kind.NUMBER -> "Include at least one number (0–9)."
            RegistrationPasswordRule.Kind.CONFIGURED -> "Include a character from each required group."
            null -> if (password != confirmation) "Passwords do not match." else null
        }
    }
    fun profileErrors(fields: Map<String, String>, email: String): Map<String, String> {
        val errors = mutableMapOf<String, String>()
        listOf("firstName", "lastName", "studentId", "college", "course", "yearLevel").forEach {
            if (fields[it].isNullOrBlank()) errors[it] = "This information is required."
            else if (fields.getValue(it).length > 160) errors[it] = "Use 160 characters or fewer."
        }
        val id = fields["studentId"].orEmpty().trim()
        if (id.isNotEmpty() && !Regex(studentIdPattern).matches(id)) errors["studentId"] = "Enter a valid university Student ID."
        if (id.isNotEmpty() && emailStudentTemplate.isNotBlank() &&
            email.lowercase(Locale.ROOT) != emailStudentTemplate.replace("{studentId}", id).lowercase(Locale.ROOT))
            errors["studentId"] = "Your Student ID must match your university email."
        if ((programs.isNotEmpty() || programsByCollege.isNotEmpty()) && fields["course"] !in programsFor(fields["college"].orEmpty()))
            errors["course"] = "Choose a program offered by your college."
        if (colleges.isNotEmpty() && fields["college"] !in colleges) errors["college"] = "Choose your college or department."
        if (fields["yearLevel"] !in years) errors["yearLevel"] = "Choose your year level."
        return errors
    }

    /**
     * The Student ID embedded in a university email (bal_{studentId}@bisu.edu.ph), or null when the
     * campus has no template or the email does not follow it. Signup shows it read-only, because the
     * server only accepts the ID that matches the verified email.
     */
    fun studentIdFromEmail(email: String): String? {
        val template = emailStudentTemplate.trim()
        val marker = "{studentId}"
        if (template.isBlank() || template.indexOf(marker) < 0) return null
        val prefix = template.substringBefore(marker)
        val suffix = template.substringAfter(marker)
        val value = email.trim()
        if (value.length <= prefix.length + suffix.length || !value.startsWith(prefix, ignoreCase = true) ||
            !value.endsWith(suffix, ignoreCase = true)) return null
        val id = value.substring(prefix.length, value.length - suffix.length)
        return id.takeIf { candidate -> runCatching { Regex(studentIdPattern).matches(candidate) }.getOrDefault(false) &&
            email.trim().lowercase(Locale.ROOT) == template.replace(marker, candidate).lowercase(Locale.ROOT) }
    }

    /** Everything signup validates before saving the profile: server-required fields plus gender and contact. */
    fun setupErrors(fields: Map<String, String>, email: String): Map<String, String> {
        val errors = profileErrors(fields, email).toMutableMap()
        if (fields["gender"] !in ProfileGender.options) errors["gender"] = "Choose an option. \"Prefer not to say\" is available."
        if (fields["middleName"].orEmpty().length > 160) errors["middleName"] = "Use 160 characters or fewer."
        ContactNumber.error(fields["contactNumber"].orEmpty())?.let { errors["contactNumber"] = it }
        return errors
    }

    /** Errors for one screen only, so About you never reports Studies fields that come next. */
    fun stepErrors(step: RegistrationStep, fields: Map<String, String>, email: String): Map<String, String> {
        val keys = if (step == RegistrationStep.ABOUT) RegistrationFields.about else RegistrationFields.profile
        return setupErrors(fields, email).filterKeys { it in keys }
    }
    companion object {
        fun fromJson(value: JSONObject): RegistrationPolicy {
            fun list(key: String): List<String> = value.getJSONArray(key).let { a -> (0 until a.length()).map { a.getString(it) } }
            Regex(value.getString("studentIdPattern"))
            val grouped = value.optJSONObject("programsByCollege")
            val configured = grouped?.keys()?.asSequence()?.associateWith { college ->
                grouped.getJSONArray(college).let { programs -> (0 until programs.length()).map(programs::getString) }
            }.orEmpty()
            // Departments are fixed choices: settings without a catalog use the campus one instead of free text.
            val programsByCollege = configured.ifEmpty { CampusPrograms.byDepartment }
            val colleges = list("colleges").ifEmpty { programsByCollege.keys.toList() }
            val programs = list("programs").ifEmpty { programsByCollege.values.flatten() }
            return RegistrationPolicy(list("emailDomains"), value.getString("studentIdPattern"), value.optString("emailStudentTemplate"),
                value.getInt("minimumPasswordLength").coerceAtLeast(8), programs, colleges, list("years"),
                list("interests"), value.optString("termsUrl"), value.optString("privacyUrl"), value.optString("passwordRequirements"), programsByCollege)
        }
    }
}
