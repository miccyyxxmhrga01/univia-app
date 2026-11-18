package com.example.kayara.auth

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

class AuthProtocolTest {
    private val id = "11111111-1111-4111-8111-111111111111"
    private val email = "bal_123456@bisu.edu.ph"
    private fun user(address: String = email, confirmed: Boolean = true) = JSONObject()
        .put("id", id).put("email", address).put("app_metadata", JSONObject())
        .put("user_metadata", JSONObject())
        .put("email_confirmed_at", if (confirmed) "2026-11-03T00:00:00Z" else JSONObject.NULL)
    private fun session(value: JSONObject = user(), expires: Long = 3600) = JSONObject()
        .put("access_token", "test-access").put("refresh_token", "test-refresh")
        .put("expires_in", expires).put("user", value)

    private class MemoryStore : AuthStore {
        var saved = JSONObject()
        override fun read() = JSONObject(saved.toString())
        override fun write(value: JSONObject) { saved = JSONObject(value.toString()) }
    }
    private data class Call(val method: String, val path: String, val body: JSONObject?, val token: String?)
    private class FakeTransport : AuthTransport {
        val calls = mutableListOf<Call>()
        var reply: (Call) -> JSONObject = { error("Unexpected request: ${it.path}") }
        override fun request(method: String, path: String, body: JSONObject?, token: String?): JSONObject {
            val call = Call(method, path, body?.let { JSONObject(it.toString()) }, token)
            calls += call
            return reply(call)
        }
    }
    private val storage = MemoryStore()
    private val transport = FakeTransport()
    private var time = 1_800_000_000_000L
    private var sequence = 0
    private val protocol = AuthProtocol(transport, storage, { time }, { "fixture-secret-${++sequence}" })

    private fun prepareRecovery(): String {
        transport.reply = { JSONObject() }
        protocol.requestRecovery(email)
        return storage.saved.getJSONObject("pending").getString("state")
    }
    private fun callback(state: String) = "univia://auth/callback?state=$state&code=test-code"

    @Test fun pkceUsesTheRfc7636S256Vector() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            AuthProtocol.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }

    @Test fun signupUsesEmailCodesAndKeepsPasswordsOutOfPersistedState() {
        transport.reply = { user(confirmed = false).put("identities", org.json.JSONArray().put(JSONObject())) }
        protocol.signUp(" BAL_123456@BISU.EDU.PH ", "secret-password", JSONObject().put("fullName", "Student"))
        val call = transport.calls.single()
        assertEquals("/signup", call.path)
        assertEquals(email, call.body!!.getString("email"))
        assertFalse(call.body.has("code_challenge"))
        assertTrue(protocol.verificationCodeSent)
        assertEquals(60, protocol.verificationRetryAfterSeconds)
        assertFalse(storage.saved.toString().contains("secret-password"))
        assertNull(protocol.currentUser)
        assertEquals(email, protocol.verificationEmail)
        protocol.resendVerification()
        assertEquals("Signup must not send the first email twice", 1, transport.calls.size)
    }

    @Test fun signupCannotSilentlySkipEmailConfirmation() {
        transport.reply = { session() }
        try { protocol.signUp(email, "secret-password", JSONObject()); fail() }
        catch (error: SupabaseAuthException) { assertEquals("confirmation_disabled", error.errorCode) }
        assertNull(protocol.currentUser)
    }

    @Test fun resendingVerificationUsesTheExistingSignupAndPreservesCooldownAfterRestart() {
        transport.reply = { user(confirmed = false).put("identities", org.json.JSONArray().put(JSONObject())) }
        protocol.signUp(email, "password", JSONObject())
        val restored = AuthProtocol(transport, storage, { time })
        assertEquals(60, restored.verificationRetryAfterSeconds)
        restored.resendVerification()
        assertEquals(1, transport.calls.size)
        time += 60_000
        transport.reply = { JSONObject() }
        protocol.resendVerification()
        val call = transport.calls.last()
        assertEquals("/resend", call.path)
        assertEquals("signup", call.body!!.getString("type"))
        assertEquals(email, call.body.getString("email"))
        assertFalse(call.body.has("code_challenge"))
        assertEquals(60, protocol.verificationRetryAfterSeconds)
    }

    private fun prepareSignup() {
        transport.reply = { user(confirmed = false).put("identities", org.json.JSONArray().put(JSONObject())) }
        protocol.signUp(email, "password", JSONObject().put("studentId", "123456"))
    }

    @Test fun googlePkceRestoresOnlyAConfirmedServerIdentity() {
        val url = protocol.beginGoogle("https://project.supabase.co")
        assertTrue(url.startsWith("https://project.supabase.co/auth/v1/authorize?provider=google&"))
        assertTrue(url.contains("code_challenge_method=s256"))
        assertFalse(url.contains(storage.saved.getJSONObject("pending").getString("verifier")))
        val state = storage.saved.getJSONObject("pending").getString("state")
        val restored = AuthProtocol(transport, storage, { time })
        transport.reply = { if (it.path == "/user") user() else session() }
        assertEquals(AuthCallbackDestination.REGISTRATION, restored.handleCallback(callback(state)))
        assertEquals(email, restored.currentUser!!.email)
        assertTrue(restored.currentUser!!.isEmailVerified)
    }

    @Test fun nativeGoogleExchangesTokenAndNonceThenLoadsTheServerIdentity() {
        transport.reply = { if (it.path == "/user") user() else session() }
        assertEquals(email, protocol.signInWithGoogleIdToken("google-id-token", "raw-nonce").user.email)
        val exchange = transport.calls.first()
        assertEquals("/token?grant_type=id_token", exchange.path)
        assertEquals("google", exchange.body!!.getString("provider"))
        assertEquals("google-id-token", exchange.body.getString("id_token"))
        assertEquals("raw-nonce", exchange.body.getString("nonce"))
        assertEquals("/user", transport.calls.last().path)
        assertEquals("test-access", transport.calls.last().token)
        assertTrue(protocol.currentUser!!.isEmailVerified)
        assertFalse(storage.saved.toString().contains("google-id-token"))
        assertFalse(storage.saved.toString().contains("raw-nonce"))
    }

    @Test fun nativeGoogleRejectsUnconfirmedAndMismatchedServerIdentities() {
        for (serverUser in listOf(user(confirmed = false), user().put("id", "22222222-2222-4222-8222-222222222222"))) {
            transport.reply = { if (it.path == "/user") serverUser else session() }
            try { protocol.signInWithGoogleIdToken("google-id-token", "raw-nonce"); fail() }
            catch (error: SupabaseAuthException) { assertEquals("identity_changed", error.errorCode) }
            assertNull(protocol.currentUser)
        }
    }

    @Test fun nativeGoogleCannotRestoreASessionAfterSignOutDuringTheExchange() {
        transport.reply = {
            if (it.path == "/user") { protocol.signOut(); user() } else session()
        }
        try { protocol.signInWithGoogleIdToken("google-id-token", "raw-nonce"); fail() }
        catch (error: SupabaseAuthException) { assertEquals("session_changed", error.errorCode) }
        assertNull(protocol.currentUser)
    }

    @Test fun nativeGoogleServerRejectionDoesNotSaveCredentialsOrASession() {
        transport.reply = { throw SupabaseAuthException("bad_oauth_state", "Invalid Google token or nonce.") }
        try { protocol.signInWithGoogleIdToken("rejected-token", "raw-nonce"); fail() }
        catch (error: SupabaseAuthException) { assertEquals("bad_oauth_state", error.errorCode) }
        assertNull(protocol.currentUser)
        assertFalse(storage.saved.toString().contains("rejected-token"))
    }

    @Test fun googleCallbackCannotAcceptUnverifiedIdentityOrWrongState() {
        protocol.beginGoogle("https://project.supabase.co")
        val state = storage.saved.getJSONObject("pending").getString("state")
        try { protocol.handleCallback(callback("unrelated")); fail() }
        catch (error: SupabaseAuthException) { assertEquals("invalid_link", error.errorCode) }
        assertTrue(transport.calls.isEmpty())
        transport.reply = { if (it.path == "/user") user(confirmed = false) else session(user(confirmed = false)) }
        try { protocol.handleCallback(callback(state)); fail() }
        catch (error: SupabaseAuthException) { assertEquals("identity_changed", error.errorCode) }
        assertNull(protocol.currentUser)
    }

    @Test fun resendServerRateLimitSurvivesProcessRestart() {
        prepareSignup(); time += 60_000
        transport.reply = { throw SupabaseAuthException("over_email_send_rate_limit", "Wait", 429, 300) }
        try { protocol.resendVerification(); fail() } catch (_: SupabaseAuthException) { }
        val restored = AuthProtocol(transport, storage, { time })
        assertEquals(300, restored.verificationRetryAfterSeconds)
        val calls = transport.calls.size
        restored.resendVerification()
        assertEquals(calls, transport.calls.size)
        assertNull(restored.currentUser)
    }

    @Test fun emailCodeCreatesASessionOnlyForTheConfirmedRequestedEmailAndPreservesTheDraft() {
        prepareSignup()
        transport.reply = { if (it.path == "/user") user() else session() }
        assertTrue(protocol.verifyEmailCode("021067").isEmailVerified)
        val verify = transport.calls.first { it.path == "/verify" }
        assertEquals("POST", verify.method)
        assertEquals("email", verify.body!!.getString("type"))
        assertEquals("021067", verify.body.getString("token"))
        assertEquals(email, verify.body.getString("email"))
        assertEquals("test-access", transport.calls.last().token)
        assertEquals(id, protocol.currentUser!!.authId)
        assertEquals("123456", protocol.registrationDraft()!!.getString("studentId"))
        assertFalse(storage.saved.has("pending"))
        assertFalse(storage.saved.toString().contains("021067"))
        val calls = transport.calls.size
        try { protocol.verifyEmailCode("021067"); fail() }
        catch (error: SupabaseAuthException) { assertEquals("session_missing", error.errorCode) }
        assertEquals(calls, transport.calls.size)
    }

    @Test fun sixDigitEmailCodeWorksAfterProcessRestart() {
        prepareSignup()
        val restored = AuthProtocol(transport, storage, { time })
        transport.reply = { if (it.path == "/user") user() else session() }
        assertEquals(email, restored.verifyEmailCode("021067").email)
        assertFalse(storage.saved.toString().contains("021067"))
    }

    @Test fun invalidFormatAndMissingPendingIdentityNeverReachVerification() {
        for (code in listOf("", "12345", "12345678901", "12 3456", "abcdef", "１２３４５６")) {
            try { protocol.verifyEmailCode(code); fail(code) }
            catch (error: SupabaseAuthException) { assertEquals("otp_code_format", error.errorCode) }
        }
        try { protocol.verifyEmailCode("021067"); fail() }
        catch (error: SupabaseAuthException) { assertEquals("session_missing", error.errorCode) }
        assertTrue(transport.calls.isEmpty())
    }

    @Test fun invalidOrExpiredCodeCannotCreateASessionOrLoseThePendingDraft() {
        prepareSignup()
        transport.reply = { throw SupabaseAuthException("otp_expired", "Invalid or expired", 403) }
        try { protocol.verifyEmailCode("021067"); fail() }
        catch (error: SupabaseAuthException) { assertEquals("otp_expired", error.errorCode) }
        assertNull(protocol.currentUser)
        assertEquals("123456", storage.saved.getJSONObject("pending").getJSONObject("draft").getString("studentId"))
        assertFalse(storage.saved.has("session"))
    }

    @Test fun emailCodeRejectsAnUnconfirmedOrDifferentAccountBeforeSavingCredentials() {
        prepareSignup()
        for (value in listOf(user(confirmed = false), user(address = "another@bisu.edu.ph"))) {
            transport.reply = { session(value) }
            try { protocol.verifyEmailCode("021067"); fail() }
            catch (error: SupabaseAuthException) { assertEquals("identity_changed", error.errorCode) }
            assertNull(protocol.currentUser)
            assertTrue(storage.saved.has("pending"))
        }
        transport.reply = { if (it.path == "/user") user(address = "another@bisu.edu.ph") else session() }
        try { protocol.verifyEmailCode("021067"); fail() }
        catch (error: SupabaseAuthException) { assertEquals("identity_changed", error.errorCode) }
        assertNull(protocol.currentUser)
    }

    @Test fun aLateEmailCodeResponseCannotUndoLogout() {
        prepareSignup()
        transport.reply = {
            if (it.path == "/user") user()
            else { protocol.signOut(); session() }
        }
        try { protocol.verifyEmailCode("021067"); fail() }
        catch (error: SupabaseAuthException) { assertEquals("session_changed", error.errorCode) }
        assertNull(protocol.currentUser)
        assertFalse(storage.saved.has("session"))
    }

    @Test fun invalidServerMetadataCannotSelectAnotherDocumentPath() {
        for (value in listOf<Any>("", "users/coordinator", 123, JSONObject.NULL)) {
            val account = user().put("app_metadata", JSONObject().put("univia_uid", value))
            try { SupabaseUser.parse(account); fail(value.toString()) } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun verificationRequiresARealConfirmationTimestamp() {
        for (value in listOf<Any>(true, false, 1, "true", "not-a-date", JSONObject.NULL)) {
            assertFalse(SupabaseUser.parse(user().put("email_confirmed_at", value)).isEmailVerified)
        }
        assertEquals(email, SupabaseUser.parse(user(address = email.uppercase())).email)
    }

    @Test fun malformedSavedCredentialsCannotAuthenticateOrCrashStartup() {
        storage.saved = JSONObject().put("session", JSONObject().put("user", user()))
        val restored = AuthProtocol(transport, storage)
        assertNull(restored.currentUser)
        assertFalse(storage.saved.has("session"))
        assertTrue(transport.calls.isEmpty())
    }

    @Test fun clientMetadataCannotSelectAnExistingIdentity() {
        val value = user().put("user_metadata", JSONObject().put("univia_uid", "coordinator").put("role", "superadmin"))
        transport.reply = { session(value) }
        protocol.signIn(email, "password")
        assertEquals(id, protocol.currentUser!!.uid)
        value.getJSONObject("app_metadata").put("univia_uid", "existing-firebase-id")
        protocol.signOut()
        protocol.signIn(email, "password")
        assertEquals("existing-firebase-id", protocol.currentUser!!.uid)
    }

    @Test fun persistedSessionRestoresAndRefreshesWithoutStoringPassword() {
        transport.reply = { session() }
        protocol.signIn(email, "never-persist-me")
        assertEquals(id, AuthProtocol(transport, storage).currentUser!!.uid)
        assertEquals("test-access", protocol.accessToken())
        assertEquals(1, transport.calls.size)
        time += 3_600_000L
        protocol.accessToken()
        assertEquals("/token?grant_type=refresh_token", transport.calls.last().path)
        assertEquals("test-refresh", transport.calls.last().body!!.getString("refresh_token"))
        assertFalse(storage.saved.toString().contains("never-persist-me"))
    }

    @Test fun aLateRefreshCannotUndoLogout() {
        transport.reply = { session(expires = 1) }
        protocol.signIn(email, "password")
        time += 1000
        transport.reply = { protocol.signOut(); session() }
        try { protocol.accessToken(); fail() }
        catch (error: SupabaseAuthException) { assertEquals("session_changed", error.errorCode) }
        assertNull(protocol.currentUser)
        assertFalse(storage.saved.has("session"))
    }

    @Test fun invalidRefreshClearsTheSessionButNetworkFailureAllowsRetry() {
        transport.reply = { session(expires = 1) }
        protocol.signIn(email, "password")
        time += 1000
        transport.reply = { throw SupabaseAuthException("network_error", "Offline") }
        try { protocol.accessToken(); fail() } catch (_: SupabaseAuthException) { }
        assertNotNull(protocol.currentUser)
        transport.reply = { throw SupabaseAuthException("refresh_token_not_found", "Expired", 400) }
        try { protocol.accessToken(); fail() } catch (_: SupabaseAuthException) { }
        assertNull(protocol.currentUser)
    }

    @Test fun unsolicitedLinksAndTokenFragmentsNeverReachTheNetwork() {
        val state = prepareRecovery()
        val count = transport.calls.size
        for (url in listOf(callback("wrong-state"), "https://attacker.test/auth/callback?state=$state&code=test-code",
            "univia://auth/callback?state=$state#access_token=attacker")) {
            try { protocol.handleCallback(url); fail(url) } catch (_: SupabaseAuthException) { }
        }
        assertEquals(count, transport.calls.size)
        assertNull(protocol.currentUser)
        assertNull(protocol.recoveryUser)
    }

    @Test fun callbackMustMatchTheRequestedEmailBeforeSavingAnySession() {
        val state = prepareRecovery()
        transport.reply = { if (it.path == "/user") user("another@bisu.edu.ph") else session() }
        try { protocol.handleCallback(callback(state)); fail() }
        catch (error: SupabaseAuthException) { assertEquals("identity_changed", error.errorCode) }
        assertNull(protocol.currentUser)
        assertNull(protocol.recoveryUser)
    }

    @Test fun recoveryCreatesOnlyATemporarySessionAndRequiresAnExplicitPasswordChange() {
        val state = prepareRecovery()
        transport.reply = { if (it.path == "/user" && it.method == "GET") user() else session() }
        assertEquals(AuthCallbackDestination.PASSWORD_RECOVERY, protocol.handleCallback(callback(state)))
        assertNull(protocol.currentUser)
        assertEquals(email, protocol.recoveryUser!!.email)
        assertFalse(transport.calls.any { it.method == "PUT" })
        val result = protocol.updateRecoveredPassword("new-password")
        assertEquals(email, result)
        assertNull(protocol.recoveryUser)
        val write = transport.calls.first { it.method == "PUT" }
        assertEquals("test-access", write.token)
        assertEquals("new-password", write.body!!.getString("password"))
        assertFalse(storage.saved.toString().contains("new-password"))
    }

    @Test fun noPasswordCanBeChangedWithoutAnAcceptedRecoveryLink() {
        try { protocol.updateRecoveredPassword("new-password"); fail() }
        catch (error: SupabaseAuthException) { assertEquals("session_missing", error.errorCode) }
        assertTrue(transport.calls.isEmpty())
    }

    @Test fun verificationCompletesOnlyAfterAConfirmedSupabaseUserIsReturned() {
        transport.reply = { user(confirmed = false).put("identities", org.json.JSONArray().put(JSONObject())) }
        protocol.signUp(email, "password", JSONObject().put("studentId", "123456"))
        val state = storage.saved.getJSONObject("pending").getString("state")
        transport.reply = { if (it.path == "/user") user() else session() }
        assertEquals(AuthCallbackDestination.REGISTRATION, protocol.handleCallback(callback(state)))
        assertEquals(id, protocol.currentUser!!.uid)
        assertEquals("123456", protocol.registrationDraft()!!.getString("studentId"))
        try { protocol.handleCallback(callback(state)); fail() } catch (_: SupabaseAuthException) { }
    }
}
