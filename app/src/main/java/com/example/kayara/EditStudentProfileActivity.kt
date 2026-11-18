package com.example.kayara

import android.content.Intent
import android.os.Bundle

/** Compatibility route: every role edits the same persisted account profile. */
class EditStudentProfileActivity : StudentNavigationActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, StudentProfilePageActivity::class.java).putExtras(intent)
            .putExtra(StudentProfilePageActivity.PAGE, StudentProfilePage.EDIT.name))
        finish()
    }
}
