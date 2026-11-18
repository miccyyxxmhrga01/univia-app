package com.example.kayara

import android.content.Context
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView

/** Offline Student Profile in the shared AccountScreens layout (same structure as StudentProfileFragment.render). */
internal object ProfileFixtures {
    fun studentProfile(context: Context, name: String = "Mica Santos", email: String = "bal_2026-123456@bisu.edu.ph"): Pair<NestedScrollView, LinearLayout> {
        val (scroll, page) = StudentShowcaseUi.page(context, R.id.studentProfilePage)
        AccountScreens.header(page, {})
        AccountScreens.identity(page, name, "", "2026-123456", email,
            listOf("Student" to CoordinatorKit.Pill.VIOLET, "Bachelor of Science in Computer Science" to CoordinatorKit.Pill.OUTLINE),
            listOf(AccountScreens.Fact(R.drawable.co_ic_calendar, CoordinatorKit.Tone.VIOLET, "Year level", "3rd Year"),
                AccountScreens.Fact(R.drawable.co_ic_users, CoordinatorKit.Tone.BLUE, "Organizations", "1 joined"))) {}
        CoordinatorKit.section(page, "My organizations")
        CoordinatorKit.row(CoordinatorKit.group(page, 20), CoordinatorKit.tile(context, R.drawable.co_ic_users, CoordinatorKit.Tone.VIOLET),
            "Student Technology and Community Innovation Society", "Member") {}
        AccountScreens.links(page, "Workspace", listOf(
            AccountScreens.Link(R.drawable.co_ic_id_card, CoordinatorKit.Tone.BLUE, "Student ID & details", "ID card, QR code and personal information", R.id.accountStudentId) {},
            AccountScreens.Link(R.drawable.co_ic_heart, CoordinatorKit.Tone.ORANGE, "Saved posts", "Posts you saved from the campus feed", R.id.accountSaved) {}))
        AccountScreens.footer(page, {}, {}, {})
        return scroll to page
    }
}
