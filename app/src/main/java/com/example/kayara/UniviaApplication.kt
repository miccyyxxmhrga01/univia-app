package com.example.kayara

import android.app.Application
import com.cloudinary.android.MediaManager
import com.example.kayara.data.SupabaseDatabase

class UniviaApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(this)

        com.example.kayara.auth.SupabaseAuth.initialize(this)
        SupabaseDatabase.getInstance().initializeCache(this)
        // Reopens the last screen and unfinished forms after the app is closed or the phone restarts.
        SessionRestore.install(this)
        // Signing out forgets the recently confirmed access, so the next account always waits for the server.
        com.example.kayara.auth.SupabaseAuth.getInstance().addSignOutListener { AccountAccessGuard.forgetRecentAccess() }

        val config = hashMapOf(
            "cloud_name" to "hq6hiqhq"
        )

        MediaManager.init(this, config)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var startedActivities = 0
            override fun onActivityResumed(activity: android.app.Activity) {
                val values = activity.obtainStyledAttributes(intArrayOf(android.R.attr.windowIsFloating))
                val floating = values.getBoolean(0, false)
                values.recycle()
                if (!floating) UniviaInsets.apply(activity)
                StudentStandaloneNavigation.install(activity)
                CoordinatorNavigation.install(activity)
                OrganizationWorkspaceNavigation.install(activity)
                OfficerWorkspaceNavigation.install(activity)
                UniviaPressFeedback.install(activity.findViewById(android.R.id.content))
            }
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) = Unit
            override fun onActivityStarted(activity: android.app.Activity) {
                startedActivities++
                SupabaseDatabase.getInstance().setForeground(true)
            }
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivityStopped(activity: android.app.Activity) {
                startedActivities--
                SupabaseDatabase.getInstance().setForeground(startedActivities > 0)
            }
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
    }
}
