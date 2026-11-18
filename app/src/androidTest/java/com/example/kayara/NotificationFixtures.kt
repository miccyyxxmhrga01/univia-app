package com.example.kayara

import android.content.Context
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView

/** The shared Notifications page drawn from local fixtures (no network), as every role's Notifications shows it. */
internal object NotificationFixtures {
    val noop = NotificationScreens.Actions({}, {}, {}, {}, {}, {}, { emptyList() })

    fun page(c: Context, items: List<NotificationModel>?, actions: NotificationScreens.Actions = noop, now: Long = System.currentTimeMillis()): Pair<NestedScrollView, LinearLayout> {
        val page = StudentShowcaseUi.page(c, R.id.notificationsPage)
        NotificationScreens.render(page.second, NotificationScreens.State(items), actions, now)
        return page
    }

    /** The mockup's rows: two recent (one read), three from an earlier day, three unread in all. */
    fun sample(now: Long, name: String = "Computer Science Guild"): List<NotificationModel> = listOf(
        NotificationModel("post", "$name posted", "new logo of csg", type = "post", isRead = true, createdAtMillis = now - 26 * 3_600_000L),
        NotificationModel("chat", "New Group Chat Message", "Mic Dahryl: uejeu", type = "chat", createdAtMillis = now - 2 * 86_400_000L),
        NotificationModel("role", "Organization Position Update", "You have been assigned as President of $name.", type = "position", createdAtMillis = now - 8 * 86_400_000L),
        NotificationModel("update", "Application update", "Your membership application has been approved.", type = "membership_application",
            isRead = true, personal = true, createdAtMillis = now - 8 * 86_400_000L - 60_000),
        NotificationModel("applicant", "New Membership Application", "Mic Dahryl applied to join $name.", type = "membership_application",
            referenceId = "membership-1", createdAtMillis = now - 8 * 86_400_000L - 120_000))
}
