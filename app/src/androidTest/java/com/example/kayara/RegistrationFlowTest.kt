package com.example.kayara

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Presentation fixtures for the redesigned account creation (2026-11-17). These tests never
 * authenticate, submit signup, upload a photo or bypass a backend guard; saved drafts are restored.
 */
@RunWith(AndroidJUnit4::class)
class RegistrationFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val drafts get() = instrumentation.targetContext.getSharedPreferences("registration_drafts", Context.MODE_PRIVATE)
    private var savedDrafts: Map<String, *> = emptyMap<String, Any>()
    // The live registration_config carries the same fixed department → program catalog (checked 2026-11-17).
    private val policy = RegistrationPolicy(listOf("bisu.edu.ph"), "^[0-9]+$", "bal_{studentId}@bisu.edu.ph", 8,
        CampusPrograms.byDepartment.values.flatten(), CampusPrograms.byDepartment.keys.toList(),
        listOf("1st Year", "2nd Year", "3rd Year", "4th Year"),
        listOf("Technology", "Academics", "Sports", "Music", "Arts & Culture", "Leadership", "Volunteering", "Gaming"), "", "",
        programsByCollege = CampusPrograms.byDepartment)
    /** A profile as Studies saves it, so the Photo, Review and Welcome screens show realistic data. */
    private val saved = mapOf("firstName" to "Ada", "middleName" to "", "lastName" to "Lovelace", "gender" to "Female",
        "contactNumber" to "0917 123 4567", "studentId" to "123456", "college" to CampusPrograms.CCIS,
        "course" to "Bachelor of Science in Information Technology", "yearLevel" to "2nd Year")

    @Before fun keepDrafts() { savedDrafts = HashMap(drafts.all) }
    @After fun restoreDrafts() {
        val editor = drafts.edit().clear()
        savedDrafts.forEach { (key, value) -> if (value is String) editor.putString(key, value) }
        editor.commit()
    }

    private fun fixture(activity: StudentSignUpActivity, stage: RegistrationState, step: RegistrationStep = RegistrationStep.resolve(stage, null),
                        profile: Map<String, String>? = null): RegistrationModel {
        val model = ViewModelProvider(activity)[RegistrationModel::class.java]
        // Presentation fixtures are independent of the hosted backend's deployment state.
        RegistrationModel::class.java.getDeclaredField("acceptLoadResults").apply { isAccessible = true }.set(model, false)
        RegistrationModel::class.java.getDeclaredField("policy").apply { isAccessible = true }.set(model, policy)
        if (profile != null) RegistrationModel::class.java.getDeclaredField("savedProfile").apply { isAccessible = true }.set(model, profile)
        model.state.value = RegistrationUiState(stage, loading = false, step = step)
        return model
    }
    private fun model(activity: StudentSignUpActivity) = ViewModelProvider(activity)[RegistrationModel::class.java]
    private fun fields(activity: Activity): ViewGroup = activity.findViewById(R.id.signupFields)
    private fun field(activity: Activity, tag: String): EditText = fields(activity).findViewWithTag(tag)
    private fun <T : View> tagged(activity: Activity, tag: String): T = fields(activity).findViewWithTag(tag)
    private fun text(activity: Activity, id: Int) = activity.findViewById<TextView>(id).text.toString()
    private fun allText(view: View): String = when (view) {
        is TextView -> view.text.toString()
        is ViewGroup -> (0 until view.childCount).joinToString("\n") { allText(view.getChildAt(it)) }
        else -> ""
    }
    private fun box(edit: View): com.google.android.material.textfield.TextInputLayout {
        var view = edit.parent
        while (view !is com.google.android.material.textfield.TextInputLayout) view = (view as View).parent
        return view
    }
    private fun cardLabels(list: ViewGroup) = (0 until list.childCount).map { allText(list.getChildAt(it)).trim() }
    private fun chip(group: ChipGroup, label: String): Chip =
        (0 until group.childCount).map { group.getChildAt(it) as Chip }.first { it.text.toString() == label }
    private fun capture(activity: Activity, name: String) {
        instrumentation.waitForIdleSync(); SystemClock.sleep(400)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val directory = File(activity.getExternalFilesDir(null), "registration-onboarding").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun accountUsesSevenStepsInlineValidationAndNoSavedSecrets() {
        ActivityScenario.launch(StudentSignUpActivity::class.java).use { scenario ->
            lateinit var activity: StudentSignUpActivity
            scenario.onActivity {
                activity = it; fixture(it, RegistrationState.NotStarted)
                field(it, "email").setText("")
                assertEquals(it.getString(R.string.signup_email_hint), field(it, "email").hint.toString())
                assertEquals(it.getString(R.string.signup_password_hint), field(it, "password").hint.toString())
                assertEquals(it.getString(R.string.registration_confirm_hint), field(it, "confirmation").hint.toString())
                assertTrue(field(it, "password").text.isEmpty())
                assertNull(fields(it).findViewWithTag<View>("username"))
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.signupGoogle).visibility)
                assertNotNull(it.findViewById<android.widget.ImageView>(R.id.signupGoogleLogo).drawable)
                assertEquals("Create account", text(it, R.id.signupContinue))
                assertTrue(allText(it.window.decorView).contains("Step 1 of 7 · Create account"))
            }
            capture(activity, "account-placeholders")
            scenario.onActivity {
                field(it, "email").setText("invalid")
                field(it, "password").setText("short")
                field(it, "confirmation").setText("different")
                assertTrue(field(it, "password").transformationMethod is android.text.method.PasswordTransformationMethod)
                it.findViewById<View>(R.id.signupContinue).performClick()
                assertTrue(allText(it.window.decorView).contains("Enter a valid university email"))
                assertTrue(box(field(it, "email")).isErrorEnabled)
                assertFalse(field(it, "password").isSaveEnabled)
                field(it, "email").setText("bal_123456@bisu.edu.ph")
                assertFalse("A corrected field closes its error row instead of leaving a gap", box(field(it, "email")).isErrorEnabled)
                assertEquals("bal_123456@bisu.edu.ph", model(it).draft().optString("email"))
                assertFalse("Passwords never reach the draft", model(it).draft().has("password"))
            }
            capture(activity, "account")
            scenario.recreate()
            scenario.onActivity {
                fixture(it, RegistrationState.NotStarted)
                assertEquals("", field(it, "password").text.toString())
                assertEquals("bal_123456@bisu.edu.ph", field(it, "email").text.toString())
            }
        }
    }

    @Test fun aboutYouValidatesItsOwnFieldsThenOpensStudies() {
        drafts.edit().clear().commit()
        ActivityScenario.launch(StudentSignUpActivity::class.java).use { scenario ->
            lateinit var activity: StudentSignUpActivity
            scenario.onActivity {
                activity = it; fixture(it, RegistrationState.ProfileIncomplete)
                val text = allText(it.window.decorView)
                assertTrue(text.contains("Tell us about you")); assertTrue(text.contains("Step 3 of 7 · About you"))
                assertTrue(text.contains("Mobile number (optional)"))
                assertNotNull(tagged<ChipGroup>(it, "gender"))
                assertEquals(View.GONE, it.findViewById<View>(R.id.signupGoogle).visibility)
                assertEquals(View.GONE, it.findViewById<View>(R.id.signupLogin).visibility)
                it.findViewById<View>(R.id.signupContinue).performClick()
                val errors = allText(it.window.decorView)
                assertTrue(errors.contains("Complete the highlighted details."))
                assertTrue(errors.contains("This information is required."))
                assertTrue(errors.contains("Choose an option"))
                assertEquals(RegistrationStep.ABOUT, model(it).state.value!!.step)
            }
            capture(activity, "about-errors")
            scenario.onActivity {
                field(it, "firstName").setText("Ada")
                field(it, "lastName").setText("Lovelace")
                field(it, "contactNumber").setText("abc")
                chip(tagged(it, "gender"), "Female").performClick()
                it.findViewById<View>(R.id.signupContinue).performClick()
                assertTrue(allText(it.window.decorView).contains("Enter a valid mobile number"))
                field(it, "contactNumber").setText("0917 123 4567")
                it.findViewById<View>(R.id.signupContinue).performClick()
                assertEquals(RegistrationStep.STUDIES, model(it).state.value!!.step)
                assertEquals("Female", model(it).draft().optString("gender"))
                assertEquals("0917 123 4567", model(it).draft().optString("contactNumber"))
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertTrue(allText(it.window.decorView).contains("Your studies"))
                assertEquals("Save and continue", text(it, R.id.signupContinue))
                // Back returns to About you with the typed details intact.
                it.findViewById<View>(R.id.signupBack).performClick()
                assertEquals(RegistrationStep.ABOUT, model(it).state.value!!.step)
                assertEquals("Ada", field(it, "firstName").text.toString())
                assertTrue(chip(tagged(it, "gender"), "Female").isChecked)
            }
        }
    }

    @Test fun studiesCardsKeepProgramsInsideTheirCollege() {
        drafts.edit().clear().commit()
        ActivityScenario.launch(StudentSignUpActivity::class.java).use { scenario ->
            lateinit var activity: StudentSignUpActivity
            scenario.onActivity {
                activity = it; fixture(it, RegistrationState.ProfileIncomplete, RegistrationStep.STUDIES)
                // The Student ID is either locked to the signed-in university email or typed.
                assertNotNull(fields(it).findViewWithTag<View>("studentId"))
                val colleges = tagged<ViewGroup>(it, "college")
                assertEquals(CampusPrograms.byDepartment.keys.toList(), cardLabels(colleges))
                val screen = allText(it.window.decorView)
                assertTrue(screen.contains("Department")); assertTrue(screen.contains("Choose your department to see its programs."))
                assertEquals(4, tagged<ChipGroup>(it, "yearLevel").childCount)
                // Each department offers only its own programs, written out in full.
                CampusPrograms.byDepartment.entries.forEachIndexed { index, (department, programs) ->
                    colleges.getChildAt(index).performClick()
                    assertEquals(department, programs, cardLabels(tagged(it, "course")))
                }
                assertEquals(listOf("Bachelor of Science in Computer Science", "Bachelor of Science in Information Technology"),
                    CampusPrograms.byDepartment.getValue(CampusPrograms.CCIS))
                assertEquals(listOf("Bachelor of Science in Criminology"), CampusPrograms.byDepartment.getValue(CampusPrograms.CCJ))
                assertEquals(3, CampusPrograms.byDepartment.getValue(CampusPrograms.CTAS).size)
                colleges.getChildAt(0).performClick()
                val ccis = tagged<ViewGroup>(it, "course")
                assertEquals(2, ccis.childCount)
                ccis.getChildAt(1).performClick()
                assertEquals("Bachelor of Science in Information Technology", model(it).draft().optString("course"))
                colleges.getChildAt(2).performClick()
                assertEquals(1, tagged<ViewGroup>(it, "course").childCount)
                assertEquals("A program from another college is cleared", "", model(it).draft().optString("course"))
                tagged<ViewGroup>(it, "course").getChildAt(0).performClick()
                chip(tagged(it, "yearLevel"), "2nd Year").performClick()
                assertTrue(colleges.getChildAt(2).isSelected); assertFalse(colleges.getChildAt(0).isSelected)
            }
            capture(activity, "studies")
            scenario.recreate()
            scenario.onActivity {
                fixture(it, RegistrationState.ProfileIncomplete, RegistrationStep.STUDIES)
                assertTrue(tagged<ViewGroup>(it, "college").getChildAt(2).isSelected)
                assertTrue(tagged<ViewGroup>(it, "course").getChildAt(0).isSelected)
                assertTrue(chip(tagged(it, "yearLevel"), "2nd Year").isChecked)
            }
        }
    }

    @Test fun photoInterestsReviewAndWelcomeRenderTheirOwnActions() {
        drafts.edit().clear().commit()
        ActivityScenario.launch(StudentSignUpActivity::class.java).use { scenario ->
            lateinit var activity: StudentSignUpActivity
            fun preview(): androidx.appcompat.app.AlertDialog =
                (activity.supportFragmentManager.findFragmentByTag(RegistrationPhotoDialog.RESULT) as RegistrationPhotoDialog).dialog as androidx.appcompat.app.AlertDialog
            scenario.onActivity {
                activity = it; fixture(it, RegistrationState.Personalization, profile = saved)
                val text = allText(it.window.decorView)
                assertTrue(text.contains("Add a profile photo")); assertTrue(text.contains("Step 5 of 7 · Profile photo"))
                assertEquals("Ada Lovelace", text(it, R.id.signupPhotoName))
                assertEquals("AL", text(it, R.id.signupPhotoInitials))
                assertEquals("Bachelor of Science in Information Technology · 2nd Year", text(it, R.id.signupPhotoMeta))
                assertTrue(text.contains("Choose from gallery")); assertTrue(text.contains("Take a photo"))
                assertEquals("Choose a photo", text(it, R.id.signupContinue))
                assertEquals("Skip for now", text(it, R.id.signupSecondary))
                assertEquals(View.GONE, it.findViewById<View>(R.id.signupPhotoRemove).visibility)
            }
            capture(activity, "photo-default")
            scenario.onActivity {
                RegistrationPhotoDialog.create(android.net.Uri.parse("android.resource://${it.packageName}/${R.drawable.profile_campus}"))
                    .showNow(it.supportFragmentManager, RegistrationPhotoDialog.RESULT)
            }
            var ready = false
            repeat(100) {
                if (!ready) {
                    scenario.onActivity { ready = preview().getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled }
                    if (!ready) SystemClock.sleep(50)
                }
            }
            assertTrue("Readable image enables confirmation", ready)
            capture(activity, "photo-confirmation")
            scenario.onActivity { preview().getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick() }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertNotNull(model(it).photo)
                assertEquals("Continue", text(it, R.id.signupContinue))
                assertEquals(View.GONE, it.findViewById<View>(R.id.signupSecondary).visibility)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.signupPhotoRemove).visibility)
            }
            capture(activity, "photo-selected")
            scenario.onActivity {
                it.findViewById<View>(R.id.signupPhotoRemove).performClick()
                assertNull(model(it).photo)
                assertEquals("Choose a photo", text(it, R.id.signupContinue))
                model(it).goTo(RegistrationStep.INTERESTS)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                // Interests: skipping is allowed; choosing one switches the action to Continue.
                assertTrue(allText(it.window.decorView).contains("What are you into?"))
                assertEquals("Skip for now", text(it, R.id.signupContinue))
                chip(tagged(it, "interests"), "Technology").performClick()
                assertNotNull("Selected chips show a checkmark", chip(tagged(it, "interests"), "Technology").checkedIcon)
                assertEquals("Continue", text(it, R.id.signupContinue))
                assertTrue(allText(it.window.decorView).contains("1 selected"))
                assertTrue(allText(it.window.decorView).contains("security messages are always sent"))
                assertFalse("The photo has its own screen", allText(it.window.decorView).contains("Choose from gallery"))
            }
            capture(activity, "interests")
            scenario.onActivity {
                it.findViewById<View>(R.id.signupContinue).performClick()
                assertEquals(RegistrationStep.REVIEW, model(it).state.value!!.step)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                val text = allText(it.window.decorView)
                assertTrue(text.contains("Review your profile")); assertTrue(text.contains("Your studies")); assertTrue(text.contains("Technology"))
                assertTrue(text.contains("Ada Lovelace")); assertTrue(text.contains(CampusPrograms.CCIS))
                assertTrue(text.contains("Bachelor of Science in Information Technology"))
                assertEquals("Finish setup", text(it, R.id.signupContinue))
            }
            capture(activity, "review")
            scenario.onActivity {
                // Edit opens the section and Back returns to Review.
                model(it).goTo(RegistrationStep.ABOUT, reviewing = true)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertTrue(model(it).state.value!!.reviewing)
                assertEquals("Save and continue", text(it, R.id.signupContinue))
                it.findViewById<View>(R.id.signupBack).performClick()
                assertEquals(RegistrationStep.REVIEW, model(it).state.value!!.step)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                val model = model(it)
                model.state.value = model.state.value!!.copy(photoUploadFailed = true, error = it.getString(R.string.signup_photo_attach_failed))
                assertEquals("Retry upload", text(it, R.id.signupContinue))
                assertEquals("Continue without photo", text(it, R.id.signupSecondary))
                model.firstName = "Ada"
                model.state.value = RegistrationUiState(RegistrationState.OnboardingComplete, loading = false, success = true, step = RegistrationStep.DONE)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertTrue(allText(it.window.decorView).contains("Welcome, Ada!"))
                assertTrue("Welcome shows the saved profile card",
                    allText(it.window.decorView).contains("Bachelor of Science in Information Technology · 2nd Year"))
                assertEquals("Go to my dashboard", text(it, R.id.signupContinue))
                assertEquals(View.GONE, it.findViewById<View>(R.id.signupLogin).visibility)
                assertEquals(View.GONE, it.findViewById<View>(R.id.signupBack).visibility)
            }
            capture(activity, "welcome")
        }
    }

    @Test fun coordinatorOrganizationCreationUsesExistingAccountsWithoutCredentialFields() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.setContentView(R.layout.activity_create_organization)
                assertNull(it.findViewById<View>(R.id.etPassword)); assertNull(it.findViewById<View>(R.id.etEmail))
                assertNotNull(it.findViewById<View>(R.id.etOrgName))
                assertNull(it.findViewById<View>(R.id.applicationDocumentButtons))
                assertTrue(allText(it.window.decorView).contains("assign its President from an existing account"))
            }
        }
    }

    @Test fun sharedSignInRetainsDesignAndUsesReferenceButtonOrder() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var activity: StudentLoginActivity
            scenario.onActivity {
                activity = it
                assertTrue(it.findViewById<View>(R.id.loginScene).background is CampusBackdropDrawable)
                val form = it.findViewById<ViewGroup>(R.id.loginForm)
                assertTrue(form.indexOfChild(it.findViewById(R.id.btnLogin)) < form.indexOfChild(it.findViewById(R.id.loginGoogle)))
                assertTrue(form.indexOfChild(it.findViewById(R.id.loginGoogle)) < form.indexOfChild(it.findViewById(R.id.tvGoToSignUp)))
                var ancestor: android.view.ViewParent? = form.parent
                while (ancestor != null && ancestor !is androidx.core.widget.NestedScrollView) ancestor = ancestor.parent
                (ancestor as? androidx.core.widget.NestedScrollView)?.fullScroll(View.FOCUS_DOWN)
            }
            capture(activity, "login-layout")
        }
    }
}
