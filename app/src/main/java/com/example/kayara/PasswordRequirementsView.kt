package com.example.kayara

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat

/** Read-only live checklist. Status is derived from the current field, never saved as a password. */
class PasswordRequirementsView @JvmOverloads constructor(context: Context, policy: RegistrationPolicy? = null) : LinearLayout(context) {
    private val rules = policy?.passwordRules() ?: RegistrationPasswordRules.create()
    private val rows = mutableListOf<Pair<LinearLayout, ImageView>>()

    init {
        tag = "passwordRequirements"
        orientation = VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(context.getColor(R.color.signup_password_requirements_background))
        }
        val heading = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = context.getString(R.string.signup_password_requirements)
            ViewCompat.setAccessibilityHeading(this, true)
        }
        heading.addView(ImageView(context).apply {
            setImageResource(R.drawable.settings_shield)
            imageTintList = ColorStateList.valueOf(context.getColor(R.color.login_secondary))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(6) })
        heading.addView(TextView(context).apply {
            setText(R.string.signup_password_requirements)
            textSize = 13f
            typeface = ResourcesCompat.getFont(context, R.font.poppins_semibold)
            setTextColor(context.getColor(R.color.login_secondary))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(heading, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        rules.forEach { rule ->
            val label = label(rule)
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(25)
                tag = "passwordRequirement.${rule.kind.name}"
                contentDescription = label
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                isSaveEnabled = false
            }
            val icon = ImageView(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
            row.addView(icon, LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(8) })
            row.addView(TextView(context).apply {
                text = label
                textSize = 12f
                typeface = ResourcesCompat.getFont(context, R.font.poppins_regular)
                setTextColor(context.getColor(R.color.login_secondary))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            rows.add(row to icon)
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        updatePassword("")
    }

    fun updatePassword(password: CharSequence) {
        rules.forEachIndexed { index, rule ->
            val (row, icon) = rows[index]
            val met = rule.isMet(password)
            row.isSelected = met
            ViewCompat.setStateDescription(row, context.getString(if (met) R.string.signup_password_requirement_met else R.string.signup_password_requirement_not_met))
            icon.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (met) context.getColor(R.color.action_blue_dark) else Color.WHITE)
                if (!met) setStroke(dp(1), context.getColor(R.color.text_hint))
            }
            icon.setImageResource(if (met) R.drawable.ic_check else 0)
            icon.imageTintList = ColorStateList.valueOf(Color.WHITE)
            icon.setPadding(dp(2), dp(2), dp(2), dp(2))
        }
    }

    private fun label(rule: RegistrationPasswordRule): String = when (rule.kind) {
        RegistrationPasswordRule.Kind.LENGTH -> context.getString(R.string.signup_password_minimum, rule.minimumLength)
        RegistrationPasswordRule.Kind.UPPERCASE -> context.getString(R.string.signup_password_uppercase)
        RegistrationPasswordRule.Kind.LOWERCASE -> context.getString(R.string.signup_password_lowercase)
        RegistrationPasswordRule.Kind.NUMBER -> context.getString(R.string.signup_password_number)
        RegistrationPasswordRule.Kind.CONFIGURED -> context.getString(R.string.signup_password_configured, rule.characters)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
