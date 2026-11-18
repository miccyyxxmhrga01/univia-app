package com.example.kayara

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRestoreModelTest {
    private val build = "1:100:fingerprint"
    private val t0 = 1_763_000_000_000L
    private fun home(token: String = "home-1", cls: String = "com.example.kayara.SuperAdminDashboardActivity") = SessionScreen(token, cls, "extras")
    private fun form(token: String = "form-1") = SessionScreen(token, "com.example.kayara.FormSubmissionActivity", "org=1")

    @Test fun homeThenFormRestoresBottomFirstWithLatestState() {
        val s = SessionSnapshot.empty("user-a", build)
            .resumed(home(), isHome = true, now = t0)
            .saved("home-1", "tab=requests", t0 + 1)
            .resumed(form(), isHome = false, now = t0 + 2)
            .saved("form-1", "answers=draft", t0 + 3)
        val screens = s.restorable("user-a", build, t0 + 10)
        assertEquals(listOf("home-1", "form-1"), screens.map { it.token })
        assertEquals("tab=requests", screens[0].state)
        assertEquals("answers=draft", screens[1].state)
    }

    @Test fun anotherAccountNeverSeesThisSession() {
        val s = SessionSnapshot.empty("user-a", build).resumed(home(), true, t0).saved("home-1", "secret", t0)
        assertTrue(s.restorable("user-b", build, t0 + 1).isEmpty())
    }

    @Test fun newAppOrOsBuildAndOldSessionsAreNotReplayed() {
        val s = SessionSnapshot.empty("user-a", build).resumed(home(), true, t0)
        assertTrue(s.restorable("user-a", "2:200:fingerprint", t0 + 1).isEmpty())
        assertTrue(s.restorable("user-a", build, t0 + SessionSnapshot.MAX_AGE_MILLIS).isEmpty())
        assertTrue(s.restorable("user-a", build, t0 - 1).isEmpty()) // clock moved backwards
        assertEquals(1, s.restorable("user-a", build, t0 + SessionSnapshot.MAX_AGE_MILLIS - 1).size)
    }

    @Test fun closingAFormOnPurposeForgetsItAndItsDraft() {
        val s = SessionSnapshot.empty("user-a", build).resumed(home(), true, t0)
            .resumed(form(), false, t0 + 1).saved("form-1", "draft", t0 + 2)
            .closed("form-1", t0 + 3)
        assertEquals(listOf("home-1"), s.restorable("user-a", build, t0 + 4).map { it.token })
    }

    @Test fun returningHomeClearsScreensAboveIt() {
        val s = SessionSnapshot.empty("user-a", build).resumed(home(), true, t0)
            .resumed(form(), false, t0 + 1)
            .resumed(home(), true, t0 + 2)
        assertTrue(s.stack.isEmpty())
    }

    @Test fun resumingTheSameScreenKeepsItsSavedStateAndPosition() {
        val s = SessionSnapshot.empty("user-a", build).resumed(home(), true, t0).saved("home-1", "tab=2", t0)
            .resumed(form("a"), false, t0 + 1).resumed(form("b"), false, t0 + 2).saved("a", "draft-a", t0 + 3)
            .resumed(form("a"), false, t0 + 4) // b closed without a pause-finish being seen
            .resumed(home(), true, t0 + 5).resumed(form("c"), false, t0 + 6)
        assertEquals("tab=2", s.home?.state)
        assertEquals(listOf("c"), s.stack.map { it.token })
        val reopened = SessionSnapshot.empty("user-a", build).resumed(form("a"), false, t0).saved("a", "draft-a", t0)
            .resumed(form("b"), false, t0 + 1).resumed(form("a"), false, t0 + 2)
        assertEquals(listOf("a"), reopened.stack.map { it.token })
        assertEquals("draft-a", reopened.stack.single().state)
    }

    @Test fun aNewHomeInstanceStartsWithoutTheOldState() {
        val s = SessionSnapshot.empty("user-a", build).resumed(home("old"), true, t0).saved("old", "tab=3", t0)
            .resumed(home("new", "com.example.kayara.StudentDashboardActivity"), true, t0 + 1)
        assertEquals("", s.home?.state)
        assertEquals("com.example.kayara.StudentDashboardActivity", s.home?.className)
    }

    @Test fun stackIsBoundedAndSavesForUnknownScreensAreIgnored() {
        var s = SessionSnapshot.empty("user-a", build).resumed(home(), true, t0)
        (1..5).forEach { s = s.resumed(form("f$it"), false, t0 + it) }
        assertEquals(listOf("f3", "f4", "f5"), s.stack.map { it.token })
        assertEquals(s, s.saved("gone", "x", t0 + 9))
        assertEquals(s, s.closed("gone", t0 + 9))
    }

    @Test fun repeatedUnhealthyRestoresStopReplaying() {
        val s = SessionSnapshot.empty("user-a", build).resumed(home(), true, t0)
        val once = s.attempting(t0 + 1)
        assertEquals(1, once.restorable("user-a", build, t0 + 2).size)
        assertEquals(0, once.healthy().attempts)
        val twice = once.attempting(t0 + 3)
        assertTrue(twice.restorable("user-a", build, t0 + 4).isEmpty())
    }

    @Test fun jsonRoundTripKeepsEverythingAndRejectsOtherVersions() {
        val s = SessionSnapshot.empty("user-a", build).resumed(home(), true, t0).saved("home-1", "s1", t0)
            .resumed(form(), false, t0 + 1).attempting(t0 + 2)
        assertEquals(s, SessionSnapshot.fromJson(s.toJson()))
        assertEquals(null, SessionSnapshot.fromJson(s.toJson().put("v", 99)))
        assertEquals(null, SessionSnapshot.fromJson(s.toJson().put("uid", "")))
        val noHome = SessionSnapshot.empty("user-a", build).resumed(form(), false, t0)
        assertEquals(noHome, SessionSnapshot.fromJson(noHome.toJson()))
    }
}
