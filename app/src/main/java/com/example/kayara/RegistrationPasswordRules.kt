package com.example.kayara

/** Shared by the live checklist and submit validation. No password is retained. */
data class RegistrationPasswordRule(
    val kind: Kind,
    val minimumLength: Int = 0,
    val characters: String = ""
) {
    enum class Kind { LENGTH, UPPERCASE, LOWERCASE, NUMBER, CONFIGURED }

    fun isMet(password: CharSequence): Boolean = when (kind) {
        Kind.LENGTH -> password.length >= minimumLength
        else -> password.any { it in characters }
    }
}

object RegistrationPasswordRules {
    const val UPPERCASE = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    const val LOWERCASE = "abcdefghijklmnopqrstuvwxyz"
    const val NUMBERS = "0123456789"
    const val REQUIRED_CHARACTERS = "$LOWERCASE:$UPPERCASE:$NUMBERS"

    fun create(minimumLength: Int = 8, configuredCharacters: String = ""): List<RegistrationPasswordRule> {
        val base = listOf(
            RegistrationPasswordRule(RegistrationPasswordRule.Kind.LENGTH, minimumLength.coerceAtLeast(8)),
            RegistrationPasswordRule(RegistrationPasswordRule.Kind.UPPERCASE, characters = UPPERCASE),
            RegistrationPasswordRule(RegistrationPasswordRule.Kind.LOWERCASE, characters = LOWERCASE),
            RegistrationPasswordRule(RegistrationPasswordRule.Kind.NUMBER, characters = NUMBERS)
        )
        // Keep stronger hosted rules, but don't repeat groups already guaranteed by the four rows.
        val additional = decodeGroups(configuredCharacters).distinct().filter { group ->
            base.drop(1).none { rule -> rule.characters.all { it in group } }
        }.map { RegistrationPasswordRule(RegistrationPasswordRule.Kind.CONFIGURED, characters = it) }
        return base + additional
    }

    /** Supabase Auth uses colon-separated groups and permits an escaped colon within a group. */
    internal fun decodeGroups(value: String): List<String> {
        val parts = value.split(':').toMutableList()
        for (index in 0 until parts.lastIndex) {
            if (parts[index].endsWith('\\')) {
                parts[index] = parts[index].dropLast(1) + ":" + parts[index + 1]
                parts[index + 1] = ""
            }
        }
        return parts.filter { it.isNotEmpty() }
    }
}
