package com.example.kayara

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.bumptech.glide.Glide
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.switchmaterial.SwitchMaterial

/** Small native building blocks for the signup screens, drawn in the campus-glass registration style. */
internal object RegistrationViews {
    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()
    private fun font(context: Context, bold: Boolean) = ResourcesCompat.getFont(context, if (bold) R.font.poppins_semibold else R.font.poppins_regular)
    private fun asButton(view: View, className: String = "android.widget.Button") {
        view.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info); info.className = className
            }
        }
    }

    fun label(parent: LinearLayout, text: CharSequence, top: Int = 16): TextView = TextView(parent.context).apply {
        this.text = text; textSize = 13f; typeface = font(context, true); includeFontPadding = false
        setTextColor(context.getColor(R.color.login_secondary))
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, top); bottomMargin = dp(context, 7) })
    }

    fun body(parent: LinearLayout, text: CharSequence, top: Int = 12, size: Float = 12f): TextView = TextView(parent.context).apply {
        this.text = text; textSize = size; typeface = font(context, false); setLineSpacing(dp(context, 2).toFloat(), 1f)
        setTextColor(context.getColor(R.color.login_secondary))
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, top) })
    }

    fun heading(parent: LinearLayout, text: CharSequence, top: Int = 22): TextView = TextView(parent.context).apply {
        this.text = text; textSize = 16f; typeface = font(context, true); includeFontPadding = false
        setTextColor(context.getColor(R.color.text_primary)); androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, top) })
    }

    /** Inline message under a chip group or card list; hidden until validation reports a problem. */
    fun inlineError(parent: LinearLayout): TextView = TextView(parent.context).apply {
        textSize = 12f; typeface = font(context, false); visibility = View.GONE
        setTextColor(context.getColor(R.color.error)); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 6) })
    }

    /** Pill chips. [single] behaves like radio buttons; otherwise each chip toggles independently. */
    fun chips(parent: LinearLayout, tag: String, options: List<String>, selected: Set<String>, single: Boolean,
              onChange: (String, Boolean) -> Unit): ChipGroup {
        val context = parent.context
        val checked = intArrayOf(android.R.attr.state_checked)
        val group = ChipGroup(context).apply {
            this.tag = tag; isSingleSelection = single; isSelectionRequired = single && selected.isNotEmpty()
            chipSpacingHorizontal = dp(context, 8); chipSpacingVertical = dp(context, 2)
        }
        options.forEach { option ->
            group.addView(Chip(context).apply {
                id = View.generateViewId()
                text = option; isCheckable = true; isChecked = option in selected
                typeface = font(context, true); textSize = 13f
                chipMinHeight = dp(context, 40).toFloat()
                chipBackgroundColor = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(context.getColor(R.color.action_blue), 0xD9FFFFFF.toInt()))
                chipStrokeWidth = dp(context, 1).toFloat()
                chipStrokeColor = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(context.getColor(R.color.action_blue), context.getColor(R.color.outline)))
                setTextColor(ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(context.getColor(R.color.white), context.getColor(R.color.text_primary))))
                // The theme's default chip style draws a plain dot; a checkmark reads as "selected".
                checkedIcon = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_check)
                isCheckedIconVisible = true
                checkedIconTint = ColorStateList.valueOf(context.getColor(R.color.white))
                setOnCheckedChangeListener { _, isChecked ->
                    // A single choice cannot be cleared once made, matching a required radio group.
                    if (single && isChecked) group.isSelectionRequired = true
                    onChange(option, isChecked)
                }
            })
        }
        parent.addView(group, LinearLayout.LayoutParams(-1, -2))
        return group
    }

    /** Radio-style card list for long labels (colleges, programs). The container is tagged for tests and errors. */
    fun cards(parent: LinearLayout, tag: String, options: List<String>, selected: String, onSelect: (String) -> Unit): LinearLayout {
        val context = parent.context
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; this.tag = tag }
        options.forEachIndexed { index, option ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(context, 56); setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                setBackgroundResource(R.drawable.registration_choice_bg)
                isClickable = true; isFocusable = true
                contentDescription = option
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = "android.widget.RadioButton"; info.isCheckable = true; info.isChecked = host.isSelected
                    }
                }
            }
            card.addView(View(context).apply { setBackgroundResource(R.drawable.registration_radio); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
                LinearLayout.LayoutParams(dp(context, 20), dp(context, 20)))
            card.addView(TextView(context).apply {
                text = option; textSize = 13f; typeface = font(context, true)
                setTextColor(context.getColor(R.color.text_primary)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(context, 12) })
            // setSelected on a ViewGroup also selects its children, so the radio dot follows the card.
            card.isSelected = option == selected
            card.setOnClickListener {
                if (!card.isEnabled || card.isSelected) return@setOnClickListener
                for (i in 0 until list.childCount) list.getChildAt(i).let { it.isSelected = it === card }
                onSelect(option)
            }
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { if (index > 0) topMargin = dp(context, 8) })
        }
        parent.addView(list, LinearLayout.LayoutParams(-1, -2))
        return list
    }

    fun card(parent: LinearLayout, top: Int = 14): LinearLayout = LinearLayout(parent.context).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundResource(R.drawable.registration_card)
        setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, top) })
    }

    /** A read-only value with a lock icon (the Student ID derived from the university email). */
    fun locked(parent: LinearLayout, value: String, note: String, description: String): View {
        val context = parent.context
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundResource(R.drawable.registration_card)
            setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12)); minimumHeight = dp(context, 56)
            contentDescription = description; isFocusable = true; tag = "studentId"
        }
        row.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(TextView(context).apply { text = value; textSize = 16f; typeface = font(context, true); setTextColor(context.getColor(R.color.text_primary)) })
            addView(TextView(context).apply { text = note; textSize = 11f; typeface = font(context, false); setTextColor(context.getColor(R.color.login_secondary)) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_lock); imageTintList = ColorStateList.valueOf(context.getColor(R.color.action_blue_dark))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(context, 20), dp(context, 20)))
        parent.addView(row, LinearLayout.LayoutParams(-1, -2))
        return row
    }

    fun switchRow(parent: LinearLayout, title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit): SwitchMaterial {
        val context = parent.context
        val toggle = SwitchMaterial(context).apply {
            text = title; isChecked = checked; minHeight = dp(context, 48); typeface = font(context, true); textSize = 13f
            setTextColor(context.getColor(R.color.text_primary)); contentDescription = "$title. $hint"
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(context.getColor(R.color.action_blue), context.getColor(R.color.white)))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(0x661558BB, context.getColor(R.color.outline)))
            setOnCheckedChangeListener { _, value -> onChange(value) }
        }
        parent.addView(toggle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 4) })
        parent.addView(TextView(context).apply {
            text = hint; textSize = 11f; typeface = font(context, false); setTextColor(context.getColor(R.color.login_secondary))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -dp(context, 8); bottomMargin = dp(context, 4) })
        return toggle
    }

    /** Review section: a title with an Edit link, then label/value rows. */
    fun section(parent: LinearLayout, title: String, rows: List<Pair<String, String>>, editDescription: String, onEdit: () -> Unit): LinearLayout {
        val context = parent.context
        val box = card(parent, 12)
        val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(context).apply {
            text = title; textSize = 14f; typeface = font(context, true); setTextColor(context.getColor(R.color.text_primary)); androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(editLink(context, editDescription, onEdit))
        box.addView(header, LinearLayout.LayoutParams(-1, -2))
        rows.forEach { (label, value) ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; isFocusable = true; contentDescription = "$label: $value" }
            row.addView(TextView(context).apply {
                text = label; textSize = 11f; typeface = font(context, false); setTextColor(context.getColor(R.color.login_secondary))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            row.addView(TextView(context).apply {
                text = value; textSize = 13f; typeface = font(context, true); setTextColor(context.getColor(R.color.text_primary))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 10) })
        }
        return box
    }

    fun editLink(context: Context, description: String, onEdit: () -> Unit): TextView = TextView(context).apply {
        setText(R.string.signup_review_edit); textSize = 13f; typeface = font(context, true); gravity = Gravity.CENTER
        setTextColor(context.getColor(R.color.action_blue_dark)); minWidth = dp(context, 48); minHeight = dp(context, 48)
        setPadding(dp(context, 10), 0, dp(context, 4), 0); contentDescription = description
        val ripple = android.util.TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        setBackgroundResource(ripple.resourceId); isClickable = true; isFocusable = true
        setOnClickListener { if (isEnabled) onEdit() }
        asButton(this)
    }

    /** Circular avatar: the chosen photo, or the student's initials on a lavender disc. */
    fun avatar(context: Context, size: Int, photo: Any?, initials: String): FrameLayout {
        val frame = FrameLayout(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(context.getColor(R.color.surface_muted)); setStroke(dp(context, 3), context.getColor(R.color.white)) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        frame.addView(TextView(context).apply {
            text = initials; gravity = Gravity.CENTER; typeface = ResourcesCompat.getFont(context, R.font.poppins_bold)
            textSize = size / 3.4f; setTextColor(context.getColor(R.color.home_violet)); includeFontPadding = false
        }, FrameLayout.LayoutParams(-1, -1))
        if (photo != null) {
            val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            frame.addView(image, FrameLayout.LayoutParams(-1, -1).apply { val inset = dp(context, 3); setMargins(inset, inset, inset, inset) })
            Glide.with(context).load(photo).circleCrop().into(image)
        }
        frame.layoutParams = ViewGroup.LayoutParams(dp(context, size), dp(context, size))
        return frame
    }

    fun initials(first: String, last: String, email: String): String {
        val letters = listOf(first, last).mapNotNull { name -> name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() }
        return letters.joinToString("").ifBlank { email.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString().orEmpty() }
    }
}
