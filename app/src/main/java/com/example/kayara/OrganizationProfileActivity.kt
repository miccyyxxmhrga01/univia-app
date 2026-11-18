package com.example.kayara

import android.os.Bundle
import android.widget.FrameLayout

/**
 * The organization profile opened from a post or the organization list. It shows the same page as the
 * President's Organization profile (OrganizationProfileFragment); it used to be a separate older layout that
 * also listed pending applicants and their notes to every viewer.
 */
class OrganizationProfileActivity : StudentNavigationActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val organizationId = intent.getStringExtra("organizationId")?.trim().orEmpty()
        if (organizationId.isBlank()) { finish(); return }
        setContentView(FrameLayout(this).apply { id = R.id.organizationProfileHost; background = StudentBackdropDrawable(resources, true) })
        if (savedInstanceState == null) supportFragmentManager.beginTransaction()
            .replace(R.id.organizationProfileHost, OrganizationProfileFragment.newInstance(organizationId, intent.getStringExtra("organizationName")?.trim().orEmpty()))
            .commit()
        UniviaInsets.apply(this, avoidKeyboard = false)
    }
}
