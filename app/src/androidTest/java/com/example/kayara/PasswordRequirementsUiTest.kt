package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.appcompat.view.ContextThemeWrapper
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Invalid email only; typing fixtures never submit signup or send email. */
@RunWith(AndroidJUnit4::class)
class PasswordRequirementsUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val policy = RegistrationPolicy(emptyList(), ".*", "", 8, emptyList(), emptyList(), emptyList(), emptyList(), "", "")

    private fun capture(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "password-checklist").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun captureScreen(name: String) {
        instrumentation.waitForIdleSync()
        android.os.SystemClock.sleep(250)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "password-checklist").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun typingAndDeletingUpdatesEveryCheckAndNeverSavesPassword() {
        val preferences = instrumentation.targetContext.getSharedPreferences("registration_drafts", android.content.Context.MODE_PRIVATE)
        val draftKey = "profile.${com.example.kayara.auth.SupabaseAuth.getInstance().currentUser?.uid ?: "anonymous"}"
        val originalDraft = preferences.getString(draftKey, null)
        try {
            ActivityScenario.launch(StudentSignUpActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val model = ViewModelProvider(activity)[RegistrationModel::class.java]
                    RegistrationModel::class.java.getDeclaredField("acceptLoadResults").apply { isAccessible = true }.set(model, false)
                    RegistrationModel::class.java.getDeclaredField("policy").apply { isAccessible = true }.set(model, policy)
                    model.state.value = RegistrationUiState(loading = false)
                    val fields = activity.findViewById<ViewGroup>(R.id.signupFields)
                    val checklist = fields.findViewWithTag<PasswordRequirementsView>("passwordRequirements")
                    val password = fields.findViewWithTag<EditText>("password")
                    val confirmation = fields.findViewWithTag<EditText>("confirmation")
                    fun checks() = RegistrationPasswordRule.Kind.entries.take(4).map {
                        checklist.findViewWithTag<View>("passwordRequirement.${it.name}").isSelected
                    }
                    password.setText("")
                    assertEquals(listOf(false, false, false, false), checks())
                    password.setText("aB3")
                    assertEquals(listOf(false, true, true, true), checks())
                    password.setText("aB345678")
                    assertEquals(listOf(true, true, true, true), checks())
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val checklist = activity.findViewById<ViewGroup>(R.id.signupFields).findViewWithTag<PasswordRequirementsView>("passwordRequirements")
                    val scroll = activity.findViewById<androidx.core.widget.NestedScrollView>(R.id.signupScroll)
                    scroll.scrollTo(0, checklist.top)
                    assertTrue("Checklist is reachable by scrolling the form", scroll.scrollY > 0)
                }
                captureScreen("phone-checked")
                scenario.onActivity { activity ->
                    val fields = activity.findViewById<ViewGroup>(R.id.signupFields)
                    val checklist = fields.findViewWithTag<PasswordRequirementsView>("passwordRequirements")
                    val password = fields.findViewWithTag<EditText>("password")
                    val confirmation = fields.findViewWithTag<EditText>("confirmation")
                    fun checks() = RegistrationPasswordRule.Kind.entries.take(4).map {
                        checklist.findViewWithTag<View>("passwordRequirement.${it.name}").isSelected
                    }
                    password.text.delete(1, 2)
                    assertEquals(listOf(false, false, true, true), checks())
                    password.setText("abcdefgh1")
                    confirmation.setText("abcdefgh1")
                    fields.findViewWithTag<EditText>("email").setText("invalid")
                    activity.findViewById<View>(R.id.signupContinue).performClick()
                    assertNotNull((password.parent.parent as com.google.android.material.textfield.TextInputLayout).error)
                    val model = ViewModelProvider(activity)[RegistrationModel::class.java]
                    model.saveDraft(mapOf("password" to "NeverSaveThis1", "confirmation" to "NeverSaveThis1"))
                    assertFalse(model.draft().toString().contains("NeverSaveThis1"))
                    password.setText(""); confirmation.setText("")
                }
            }
        } finally {
            preferences.edit().apply { if (originalDraft == null) remove(draftKey) else putString(draftKey, originalDraft) }.commit()
        }
    }

    @Test fun checklistFitsSmallPhonesLargeTextLandscapeAndTablet() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(320, 640, 1f), Triple(360, 800, 1f), Triple(360, 800, 2f), Triple(800, 360, 1f), Triple(800, 1280, 1f))) {
                scenario.onActivity { activity ->
                    val config = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                    val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                    val checklist = PasswordRequirementsView(context, policy)
                    val pixels = ((width - 48) * context.resources.displayMetrics.density).toInt()
                    checklist.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                    checklist.layout(0, 0, pixels, checklist.measuredHeight)
                    for (index in 1 until checklist.childCount) {
                        val row = checklist.getChildAt(index) as ViewGroup
                        val label = row.getChildAt(1) as android.widget.TextView
                        assertTrue(label.layout.getEllipsisCount(label.lineCount - 1) == 0)
                        assertTrue(row.bottom <= checklist.height - checklist.paddingBottom)
                        assertNotNull(androidx.core.view.ViewCompat.getStateDescription(row))
                    }
                    capture(checklist, "${width}x${height}-${scale}-empty")
                    checklist.updatePassword("Abcdefg1")
                    capture(checklist, "${width}x${height}-${scale}-met")
                }
            }
        }
    }
}
