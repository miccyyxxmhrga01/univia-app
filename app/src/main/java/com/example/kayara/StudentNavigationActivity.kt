package com.example.kayara

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/** Carry student-shell presentation into nested tools without changing staff navigation. */
open class StudentNavigationActivity : AppCompatActivity() {
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        CoordinatorNavigation.carry(this.intent, intent)
        OrganizationWorkspaceNavigation.carry(this.intent,intent)
        OfficerWorkspaceNavigation.carry(this.intent,intent)
        if (this.intent.getBooleanExtra(StudentStandaloneNavigation.ENABLED, false))
            StudentStandaloneNavigation.mark(intent, this.intent.getStringExtra(StudentStandaloneNavigation.ORIGIN).orEmpty())
        super.startActivityForResult(intent, requestCode, options)
    }
}
