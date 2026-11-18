package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.example.kayara.data.FieldValue
import com.example.kayara.data.SupabaseDatabase
import java.util.Locale
import java.util.UUID

/** Retains the legacy destination, now restricted to Coordinator organization creation. */
class AdminSignUpActivity : AppCompatActivity() {
    private var organizationId = UUID.randomUUID().toString()
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        organizationId = savedInstanceState?.getString("organizationId") ?: organizationId
        setContentView(R.layout.activity_create_organization)
        UniviaInsets.apply(this)
        for (id in intArrayOf(R.id.etOrgName, R.id.etDescription)) {
            val field = findViewById<EditText>(id)
            field.doAfterTextChanged { field.error = null }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (!busy) finish() }
        })
        findViewById<View>(R.id.btnBack).setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        findViewById<View>(R.id.btnSignUp).setOnClickListener { createOrganization() }
        AccountAccessGuard.attach(this) { it.coordinator }
    }

    private fun createOrganization() {
        if (busy) return
        val nameField = findViewById<EditText>(R.id.etOrgName)
        val descriptionField = findViewById<EditText>(R.id.etDescription)
        val name = nameField.text.toString().trim()
        val description = descriptionField.text.toString().trim()
        if (name.length !in 2..150) {
            nameField.error = getString(R.string.create_organization_name_error)
            nameField.requestFocus()
            return
        }
        if (description.length > 5000) {
            descriptionField.error = getString(R.string.create_organization_description_error)
            descriptionField.requestFocus()
            return
        }
        busy = true
        findViewById<View>(R.id.btnSignUp).isEnabled = false
        findViewById<View>(R.id.btnBack).isEnabled = false
        nameField.isEnabled = false
        descriptionField.isEnabled = false
        val status = findViewById<TextView>(R.id.tvError)
        status.setText(R.string.create_organization_saving)
        status.setTextColor(getColor(R.color.text_primary))
        status.visibility = View.VISIBLE
        val data = mapOf(
            "organizationId" to organizationId, "orgName" to name, "description" to description,
            "shortCode" to name.split(Regex("\\s+")).map { it.first() }.joinToString("").take(8).uppercase(Locale.ROOT),
            "adminUid" to "", "memberCount" to 0, "category" to "normal",
            "colorStart" to "#7C3AED", "colorEnd" to "#7C3AED",
            "createdAt" to FieldValue.serverTimestamp(), "updatedAt" to FieldValue.serverTimestamp()
        )
        SupabaseDatabase.getInstance().collection("organizations").document(organizationId).set(data)
            .addOnSuccessListener(this) {
                Toast.makeText(this, R.string.create_organization_success, Toast.LENGTH_LONG).show()
                startActivity(Intent(this, ManageAdminsActivity::class.java).putExtra("organizationId", organizationId))
                finish()
            }.addOnFailureListener(this) {
                busy = false
                findViewById<View>(R.id.btnSignUp).isEnabled = true
                findViewById<View>(R.id.btnBack).isEnabled = true
                nameField.isEnabled = true
                descriptionField.isEnabled = true
                status.text = it.message ?: getString(R.string.create_organization_failed)
                status.setTextColor(getColor(R.color.error))
            }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("organizationId", organizationId)
        super.onSaveInstanceState(outState)
    }
}
