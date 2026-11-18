package com.example.kayara.auth

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RegistrationProfilesTest {
    private val user = SupabaseUser("native-uid", "11111111-1111-4111-8111-111111111111", "bal_123456@bisu.edu.ph", true, null, null)
    private fun draft() = JSONObject("""{"studentId":"123456","fullName":"Sample Student","course":"BSCS","yearLevel":"1st Year","username":"sample","uid":"forged","email":"attacker@example.com","role":"superadmin"}""")

    @Test fun clientMetadataCannotChooseTheIdentityEmailOrRole() {
        val data = RegistrationProfiles.data(user, draft())
        assertEquals(user.uid, data["uid"])
        assertEquals(user.email, data["email"])
        assertEquals("student", data["role"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun anUnverifiedAccountCannotCreateItsApplicationProfile() {
        RegistrationProfiles.data(user.copy(isEmailVerified = false), draft())
    }

    @Test(expected = IllegalArgumentException::class)
    fun theVerifiedEmailMustStillMatchTheStudentId() {
        RegistrationProfiles.data(user.copy(email = "bal_999999@bisu.edu.ph"), draft())
    }
}
