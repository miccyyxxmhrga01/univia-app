package com.example.kayara

import android.os.Bundle
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity

class OrganizationPostsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val orgId = intent.getStringExtra("organizationId").orEmpty()
        val root = FrameLayout(this).apply { id = R.id.fragmentContainer; background = StudentBackdropDrawable(resources, true) }
        setContentView(root)
        UniviaInsets.apply(this)
        AccountAccessGuard.attach(this) { access ->
            val org = access.organizations.find { it.id == orgId }
            if (org != null && supportFragmentManager.findFragmentById(root.id) == null && !supportFragmentManager.isStateSaved) {
                supportFragmentManager.beginTransaction().replace(root.id, AdminDashboardFragment.newInstance(org.id, org.name)).commit()
            }
            org != null
        }
    }
}
