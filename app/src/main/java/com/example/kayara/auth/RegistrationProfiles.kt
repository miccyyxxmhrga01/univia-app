package com.example.kayara.auth

import com.example.kayara.RegistrationEmailPolicy
import com.example.kayara.data.SupabaseDatabase
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import org.json.JSONObject

/** Identity, email and role are assigned after verified sign-in; metadata contains form fields only. */
object RegistrationProfiles {
    fun data(user: SupabaseUser, draft: JSONObject): Map<String, Any?> {
        require(user.isEmailVerified) { "Verify your email before completing registration." }
        val studentId = draft.getString("studentId")
        require(RegistrationEmailPolicy.matchesStudentId(user.email, studentId)) { "The registration email does not match the Student ID." }
        val fields = listOf("fullName", "studentId", "course", "yearLevel", "username")
        val values = fields.associateWith { draft.getString(it).trim().also { value -> require(value.isNotEmpty()) { "Complete your Student details." } } }
        return values + mapOf("uid" to user.uid, "email" to user.email, "role" to "student", "createdAt" to System.currentTimeMillis())
    }

    fun ensureCurrentProfile(): Task<Unit> {
        val auth = SupabaseAuth.getInstance()
        val user = auth.currentUser ?: return Tasks.forException(SupabaseAuthException("session_missing", "Please sign in again."))
        val draft = auth.registrationDraft() ?: return Tasks.forResult(Unit)
        if (!draft.has("studentId")) return Tasks.forResult(Unit)
        val result = TaskCompletionSource<Unit>()
        val ref = SupabaseDatabase.getInstance().collection("users").document(user.uid)
        ref.get().addOnSuccessListener { existing ->
            if (auth.currentUser?.uid != user.uid) {
                result.setException(SupabaseAuthException("identity_changed", "Your account changed."))
            } else if (existing.exists()) {
                auth.clearRegistrationDraft(); result.setResult(Unit)
            } else {
                val payload = try { data(user, draft) } catch (error: Exception) { result.setException(error); return@addOnSuccessListener }
                ref.create(payload).addOnSuccessListener { auth.clearRegistrationDraft(); result.setResult(Unit) }
                    .addOnFailureListener { error ->
                        ref.get().addOnSuccessListener { current ->
                            if (current.exists()) { auth.clearRegistrationDraft(); result.setResult(Unit) }
                            else result.setException(error)
                        }.addOnFailureListener { result.setException(error) }
                    }
            }
        }.addOnFailureListener { result.setException(it) }
        return result.task
    }
}
