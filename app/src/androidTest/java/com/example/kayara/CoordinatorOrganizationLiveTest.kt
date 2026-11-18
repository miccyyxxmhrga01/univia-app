package com.example.kayara

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.kayara.auth.KeystoreAuthStore
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.google.android.gms.tasks.Tasks
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Opt-in live journey. The runner provisions/removes fixtures and supplies a private device file. */
@RunWith(AndroidJUnit4::class)
class CoordinatorOrganizationLiveTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val monitor = ActivityLifecycleMonitorRegistry.getInstance()

    private fun <T> main(work: () -> T): T {
        val value = AtomicReference<T>()
        instrumentation.runOnMainSync { value.set(work()) }
        return value.get()
    }
    private fun waitFor(label: String, check: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 45_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (check()) return
            SystemClock.sleep(150)
        }
        fail("Timed out: $label")
    }
    private fun <T : Activity> current(type: Class<T>): T? = main {
        monitor.getActivitiesInStage(Stage.RESUMED).firstOrNull { type.isInstance(it) }?.let(type::cast)
    }
    private fun <T : Activity> activity(type: Class<T>): T {
        waitFor(type.simpleName) { current(type) != null }
        return current(type)!!
    }
    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun closeActivities() = main {
        listOf(Stage.RESUMED, Stage.STARTED, Stage.PAUSED, Stage.STOPPED, Stage.CREATED)
            .flatMap { monitor.getActivitiesInStage(it).toList() }.distinct().forEach { it.finish() }
    }
    private fun capture(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val directory = File(context.getExternalFilesDir(null), "coordinator-live-test").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun coordinatorSignsInCreatesOrganizationAndAssignsPresident() {
        val fixtureFile = File(context.cacheDir, "coordinator-live-test.json")
        assumeTrue("Requires an explicitly provisioned temporary test Coordinator", fixtureFile.exists())
        val fixture = JSONObject(fixtureFile.readText())
        require(fixture.getString("run").matches(Regex("[a-f0-9]{12}")))
        require(fixture.getString("email").startsWith("coordinator-ui-test-"))
        require(fixture.getString("email").endsWith("@univia.example"))
        val auth = SupabaseAuth.getInstance()
        val store = KeystoreAuthStore(context)
        closeActivities()
        instrumentation.waitForIdleSync()
        if (auth.currentUser != null) auth.accessToken()
        val original = store.read() ?: JSONObject()
        val originalUid = auth.currentUser?.uid
        val sessionFile = File(context.noBackupFilesDir, "supabase-auth-v1.bin")
        val backup = File(context.noBackupFilesDir, "coordinator-live-auth-backup.bin")
        if (sessionFile.exists()) sessionFile.copyTo(backup, overwrite = false)
        val preferences = context.getSharedPreferences("startup_destination", 0)
        val originalPreferences = preferences.all.toMap()
        val checks = JSONArray()
        val receipt = JSONObject().put("run", fixture.getString("run")).put("checks", checks)
        val receiptFile = File(context.filesDir, "coordinator-live-receipt.json")
        val db = SupabaseDatabase.getInstance()
        try {
            // Replace the local session through real password authentication without revoking the original session.
            Tasks.await(auth.signInWithEmailAndPassword(fixture.getString("email"), fixture.getString("password")), 45, TimeUnit.SECONDS)
            assertEquals(fixture.getString("uid"), auth.currentUser?.uid)
            assertTrue(Tasks.await(db.accountAccess(), 30, TimeUnit.SECONDS).coordinator)
            context.startActivity(Intent(context, StudentLoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            val login = activity(StudentLoginActivity::class.java)
            main {
                login.findViewById<EditText>(R.id.etUsername).setText(fixture.getString("email"))
                login.findViewById<EditText>(R.id.etPassword).setText(fixture.getString("password"))
                login.findViewById<View>(R.id.btnLogin).performClick()
            }
            val dashboard = activity(SuperAdminDashboardActivity::class.java)
            waitFor("Coordinator organizations loaded") { main { "organizations" in dashboard.workspaceData.ready } }
            checks.put("real shared sign-in opens Coordinator workspace")
            main { dashboard.findViewById<View>(R.id.coNavOrgs).performClick() }
            waitFor("Create organization action") {
                main { views(dashboard.window.decorView).filterIsInstance<TextView>().any { it.isShown && it.text.toString() == context.getString(R.string.create_organization) } }
            }
            main { views(dashboard.window.decorView).filterIsInstance<TextView>().first { it.isShown && it.text.toString() == context.getString(R.string.create_organization) }.performClick() }
            var form = activity(AdminSignUpActivity::class.java)
            waitFor("Creation access confirmed") { main { !views(form.window.decorView).filterIsInstance<TextView>().any { it.isShown && it.text.toString().startsWith("Checking account access") } } }
            main { form.findViewById<View>(R.id.btnSignUp).performClick() }
            assertNotNull(main { form.findViewById<EditText>(R.id.etOrgName).error })
            checks.put("blank organization name is rejected")
            main {
                form.findViewById<EditText>(R.id.etOrgName).setText(fixture.getString("organizationName"))
                assertNull("Editing a corrected name must clear its validation error", form.findViewById<EditText>(R.id.etOrgName).error)
                form.findViewById<EditText>(R.id.etDescription).setText("Temporary automated Coordinator test. Removed after verification.")
                form.recreate()
            }
            val previous = form
            waitFor("Creation form recreation") { current(AdminSignUpActivity::class.java)?.let { it !== previous } == true }
            form = activity(AdminSignUpActivity::class.java)
            waitFor("Recreated form access confirmed") { main { !views(form.window.decorView).filterIsInstance<TextView>().any { it.isShown && it.text.toString().startsWith("Checking account access") } } }
            assertEquals(fixture.getString("organizationName"), main { form.findViewById<EditText>(R.id.etOrgName).text.toString() })
            assertNull("Recreation must not restore a cleared error", main { form.findViewById<EditText>(R.id.etOrgName).error })
            checks.put("corrected validation error stays cleared after recreation")
            checks.put("form draft survives recreation")
            capture("creation-form")
            main {
                form.findViewById<View>(R.id.btnSignUp).performClick()
                form.findViewById<View>(R.id.btnSignUp).performClick()
            }
            val access = activity(ManageAdminsActivity::class.java)
            val org = access.intent.getStringExtra("organizationId")!!
            receipt.put("organizationId", org)
            receiptFile.writeText(receipt.toString())
            val created = Tasks.await(db.collection("organizations").whereEqualTo("orgName", fixture.getString("organizationName")).get(), 30, TimeUnit.SECONDS)
            assertEquals("Duplicate submissions must create exactly one organization", 1, created.documents.size)
            assertEquals(org, created.documents.single().id)
            assertEquals("", created.documents.single().getString("adminUid"))
            checks.put("double submission creates exactly one unassigned organization")
            waitFor("New organization selected for President assignment") {
                main { access.findViewById<Spinner>(R.id.organizationSpinner).selectedItem?.toString() == fixture.getString("organizationName") && access.findViewById<TextView>(R.id.currentManager).text.toString() == context.getString(R.string.no_manager) }
            }
            main {
                access.findViewById<EditText>(R.id.managerSearch).setText("no-such-account-${fixture.getString("run")}@univia.example")
                access.findViewById<View>(R.id.btnFindManager).performClick()
            }
            waitFor("Missing President account is rejected") { main { access.findViewById<TextView>(R.id.accessError).text.toString().startsWith("No registered account matches") } }
            checks.put("unknown President account is rejected")
            main {
                access.findViewById<EditText>(R.id.managerSearch).setText(fixture.getString("presidentEmail"))
                access.findViewById<View>(R.id.btnFindManager).performClick()
            }
            waitFor("Verified President account found") { main { access.findViewById<View>(R.id.btnAssignManager).let { it.isShown && it.isEnabled } } }
            main { access.findViewById<View>(R.id.btnAssignManager).performClick() }
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            waitFor("President assignment saved") { main { access.findViewById<TextView>(R.id.currentManager).text.toString().contains("Demo President") && access.findViewById<View>(R.id.btnRemoveManager).isShown } }
            val assigned = Tasks.await(db.collection("organizations").document(org).get(), 30, TimeUnit.SECONDS)
            assertEquals(fixture.getString("presidentUid"), assigned.getString("adminUid"))
            checks.put("confirmed President assignment is persisted by the live server")
            capture("president-assigned")
            main { access.findViewById<View>(R.id.btnRemoveManager).performClick() }
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            waitFor("Test President assignment removed") { main { access.findViewById<TextView>(R.id.currentManager).text.toString() == context.getString(R.string.no_manager) } }
            assertEquals("", Tasks.await(db.collection("organizations").document(org).get(), 30, TimeUnit.SECONDS).getString("adminUid"))
            checks.put("confirmed removal revokes the test assignment")
            val history = Tasks.await(db.organizationAccess(JSONObject().put("command", "history").put("organizationId", org)), 30, TimeUnit.SECONDS)
            assertEquals(2, history.getJSONArray("history").length())
            checks.put("assignment and removal are recorded in audit history")
        } finally {
            closeActivities()
            instrumentation.waitForIdleSync()
            if (auth.currentUser?.uid == fixture.getString("uid")) auth.signOut()
            instrumentation.waitForIdleSync()
            store.write(original)
            val edit = preferences.edit().clear()
            originalPreferences.forEach { (key, value) ->
                when (value) { is String -> edit.putString(key, value); is Boolean -> edit.putBoolean(key, value) }
            }
            edit.commit()
            assertEquals(originalUid, store.read()?.optJSONObject("session")?.optJSONObject("user")?.optJSONObject("app_metadata")?.optString("univia_uid")?.takeIf { it.isNotBlank() }
                ?: store.read()?.optJSONObject("session")?.optJSONObject("user")?.optString("id"))
            receipt.put("originalSessionRestored", true)
            receiptFile.writeText(receipt.toString())
            fixtureFile.delete()
        }
    }
}
