package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.BitmapFactory
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Native layout and local QR fixtures; no profile updates, uploads or memberships are submitted. */
@RunWith(AndroidJUnit4::class)
class StudentProfileUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun accountWindowsUseNativeDialogsAndCancellingKeepsTheSession() {
        val uid = com.example.kayara.auth.SupabaseAuth.getInstance().currentUser?.uid
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            lateinit var identity: androidx.appcompat.app.AlertDialog
            lateinit var confirmation: androidx.appcompat.app.AlertDialog
            scenario.onActivity { activity ->
                val preview = StudentAccountDialog.identityCard(activity, "Student preview", "2026-123456", "BS in Computer Science", "3rd Year")
                val scroll = android.widget.ScrollView(activity).apply { addView(preview) }
                identity = com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.profile_student_id).setView(scroll).setPositiveButton(android.R.string.ok, null).show()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertTrue(identity.findViewById<TextView>(R.id.studentIdentityNumber)?.text.toString().contains("2026-123456"))
                capture(identity.window!!.decorView, "student-id-popup-presentation-fixture")
                identity.dismiss()
                confirmation = AccountScreens.confirmSignOut(it)
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertTrue("Every role uses this one sign-out confirmation", confirmation.isShowing)
                capture(confirmation.window!!.decorView, "logout-popup")
                confirmation.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertFalse("Cancel closes the confirmation", confirmation.isShowing) }
            assertEquals("Opening and cancelling never signs the user out", uid, com.example.kayara.auth.SupabaseAuth.getInstance().currentUser?.uid)
        }
    }

    private fun measure(view: View, width: Int, height: Int? = null) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            if (height == null) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            else View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun capture(view: View, name: String) {
        fun preDraw(current: View) {
            current.viewTreeObserver.dispatchOnPreDraw()
            if (current is ViewGroup) for (index in 0 until current.childCount) preDraw(current.getChildAt(index))
        }
        preDraw(view)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { drawColor(view.context.getColor(R.color.home_canvas)); view.draw(this) }
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "student-profile-review").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    /** The Student Profile uses the shared AccountScreens layout (the President's): identity card, Workspace, Account & app, Sign out. */
    @Test fun sharedProfileLayoutKeepsFullDetailsReadableAcrossNativeSizes() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(360, 800, 1f), Triple(393, 852, 1f),
                Triple(360, 640, 1.3f), Triple(375, 667, 2f), Triple(800, 1280, 1f), Triple(800, 360, 1.3f))) {
                scenario.onActivity { activity ->
                    val config = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                    val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                    val name = if (scale >= 1.3f) "Alexandra Marie Dela Cruz Santos" else "Mica Santos"
                    val email = if (scale >= 1.3f) "bal_2026-123456-very-long-student-address@bisu.edu.ph" else "bal_2026-123456@bisu.edu.ph"
                    val (scroll, page) = ProfileFixtures.studentProfile(context, name, email)
                    scroll.background = StudentBackdropDrawable(context.resources, true)
                    val dp = context.resources.displayMetrics.density
                    measure(scroll, (width * dp).toInt(), (height * dp).toInt())
                    measure(page, scroll.width)
                    listOf(R.id.accountEditProfile, R.id.accountStudentId, R.id.accountSaved, R.id.accountSettings, R.id.accountHelp, R.id.accountSignOut).forEach { id ->
                        val target = page.findViewById<View>(id)
                        assertTrue("Profile actions are buttons", target.isClickable)
                        assertTrue("Profile actions retain a 48dp target", target.height >= 48 * dp)
                    }
                    fun texts(view: View): List<TextView> = when (view) { is TextView -> listOf(view); is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }; else -> emptyList() }
                    texts(page).filter { it.layout != null }.forEach { label ->
                        for (line in 0 until label.layout.lineCount) assertEquals("Account values are never ellipsized: ${label.text}", 0, label.layout.getEllipsisCount(line))
                    }
                    capture(scroll, "profile-${width}x$height-$scale")
                    capture(page, "full-profile-${width}x$height-$scale")
                }
            }
        }
    }

    private fun textsOf(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view); is ViewGroup -> (0 until view.childCount).flatMap { textsOf(view.getChildAt(it)) }; else -> emptyList()
    }

    /** The Organization profile and the Coordinator's public profile use My profile's header and identity card (user request 2026-11-17). */
    @Test fun organizationAndCoordinatorProfilesUseTheSharedProfileLayout() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(360, 800, 1f), Triple(360, 640, 1.3f), Triple(800, 1280, 1f))) {
                scenario.onActivity { activity ->
                    val config = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                    val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                    val (scroll, page) = StudentShowcaseUi.page(context, R.id.organizationProfilePage)
                    scroll.background = StudentBackdropDrawable(context.resources, true)
                    val dp = context.resources.displayMetrics.density
                    val members = listOf(OrganizationProfileMember("Mica Santos", "", "President", true, "BS in Computer Science · 3rd Year"),
                        OrganizationProfileMember("Juan Dela Cruz", "", "", false, "BS in Information Technology · 1st Year"))
                    // "Not" is what older editors saved for an empty year founded.
                    val state = OrganizationProfileState("Computer Science Guild", code = "CSG", category = "Academic organization",
                        description = "For Computer Science students.", founded = "Not", advisers = listOf("Prof. Ana Reyes", ""),
                        members = members, posts = 0, activities = 2, canEdit = true, loaded = true)
                    val noop = OrganizationProfileUi.Actions({}, {}, {}, {}, {}, {}, {})
                    OrganizationProfileUi.Tab.entries.forEach { tab ->
                        OrganizationProfileUi.render(page, state, tab, noop, null)
                        measure(scroll, (width * dp).toInt(), (height * dp).toInt())
                        measure(page, scroll.width)
                        val text = textsOf(page).joinToString("\n") { it.text }
                        assertTrue(text.contains("Organization profile"))
                        assertFalse("Placeholder years are hidden", text.contains("Founded Not"))
                        if (tab == OrganizationProfileUi.Tab.MEMBERS) assertTrue(text.contains("Officers · 1") && text.contains("Members · 1"))
                        listOf(R.id.accountEditProfile, R.id.accountChangeCover, R.id.accountChangePhoto).forEach { id ->
                            assertTrue("Profile controls retain a 48dp target", page.findViewById<View>(id).height >= 48 * dp)
                        }
                        capture(page, "organization-${tab.name.lowercase()}-${width}x$height-$scale")
                    }
                }
            }
        }
        // The Coordinator's public profile, opened as from a feed post. On your own profile Edit shows; Sign out never does.
        val uid = com.example.kayara.auth.SupabaseAuth.getInstance().currentUser?.uid ?: return
        val intent = android.content.Intent(instrumentation.targetContext, SuperAdminProfileActivity::class.java).putExtra("viewOnly", true).putExtra("superAdminUid", uid)
        ActivityScenario.launch<SuperAdminProfileActivity>(intent).use { scenario ->
            var loaded = false
            repeat(60) { if (!loaded) { Thread.sleep(250); scenario.onActivity { loaded = it.findViewById<View>(R.id.accountEditProfile) != null } } }
            assertTrue("The Coordinator profile loads", loaded)
            Thread.sleep(1500)
            scenario.onActivity { activity ->
                val page = activity.findViewById<View>(R.id.coordinatorProfilePage)
                val text = textsOf(page).joinToString("\n") { it.text }
                assertTrue(text.contains("Coordinator profile"))
                assertTrue(text.contains("Posts"))
                assertNull(activity.findViewById<View>(R.id.accountSignOut))
                capture(page, "coordinator-public-profile")
            }
        }
    }

    @Test fun profileQrDecodesToOnlyTheDisplayedIdentity() {
        val bitmap = StudentProfileQr.bitmap("Mica Santos", "2026-123456", "BISU Balilihan Campus", 480)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        val decoded = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source))).text
        assertEquals("Mica Santos\nStudent ID: 2026-123456\nBISU Balilihan Campus", decoded)
        bitmap.recycle()
    }

    @Test fun uploadedQrIsValidatedPersistedAndSeparatedByAccount() {
        val context = instrumentation.targetContext
        val namespace = "profile-qr-test-${System.nanoTime()}"
        val directory = File(context.cacheDir, namespace)
        val store = StudentProfileQrStore(context, "fixture-account-one", directory, namespace)
        val bitmap = StudentProfileQr.bitmap("Mica Santos", "2026-123456", "BISU Balilihan Campus", 320)
        val blank = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        try {
            store.import(bitmap)
            val saved = StudentProfileQrStore(context, "fixture-account-one", directory, namespace).uploaded()
            assertNotNull("An uploaded QR remains available after recreating the page", saved)
            assertNull("Another account cannot see this QR", StudentProfileQrStore(context, "fixture-account-two", directory, namespace).uploaded())
            val original = saved!!.readBytes()
            assertTrue("A photograph without a QR is rejected", runCatching { store.import(blank) }.isFailure)
            assertArrayEquals("Invalid images cannot replace an existing QR", original, saved.readBytes())
            val restored = BitmapFactory.decodeFile(saved.absolutePath)
            assertTrue(StudentProfileQrStore.decode(restored).contains("2026-123456"))
            restored.recycle()
            store.useGenerated()
            assertNull("Generating a new QR changes the saved choice", StudentProfileQrStore(context, "fixture-account-one", directory, namespace).uploaded())
        } finally {
            bitmap.recycle(); blank.recycle()
            check(directory.canonicalPath.startsWith(context.cacheDir.canonicalPath + File.separator))
            directory.deleteRecursively(); context.deleteSharedPreferences(namespace)
        }
    }

    @Test fun dedicatedProfilePagesFitPhoneTabletAndLargeText() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            for ((width, height, scale) in listOf(Triple(360, 800, 1f), Triple(375, 667, 2f), Triple(800, 1280, 1f))) {
                scenario.onActivity { activity ->
                    val config = Configuration(activity.resources.configuration).apply { screenWidthDp = width; screenHeightDp = height; fontScale = scale }
                    val context = ContextThemeWrapper(activity, R.style.Theme_Univia).apply { applyOverrideConfiguration(config) }
                    val inflater = activity.layoutInflater.cloneInContext(context)
                    val sample = StudentProfileData("Mica Santos", "2026-123456", "BS in Computer Science", "3rd Year", "bal_2026-123456@bisu.edu.ph", "", "", "")
                    for (page in listOf(StudentProfilePage.EDIT, StudentProfilePage.QR, StudentProfilePage.SETTINGS, StudentProfilePage.MEMBERSHIPS)) {
                        val root = inflater.inflate(R.layout.activity_student_profile_page, null)
                        root.layoutDirection = context.resources.configuration.layoutDirection
                        val ui = StudentProfilePageUi(root, page)
                        when (page) {
                            StudentProfilePage.EDIT -> {
                                ui.field("fullName", R.string.profile_full_name, sample.name, R.id.profileEditName)
                                ui.field("course", R.string.profile_course, sample.course, R.id.profileEditCourse)
                                ui.field("yearLevel", R.string.student_premium_year, sample.year, R.id.profileEditYear)
                                ui.field("contactNumber", R.string.student_premium_contact, "", R.id.profileEditContact, true)
                                ui.button(R.string.profile_save_changes, R.id.profilePageSave) {}
                            }
                            StudentProfilePage.QR -> {
                                ui.identity(sample)
                                ui.preview().setImageBitmap(StudentProfileQr.bitmap(sample.name, sample.studentId, context.getString(R.string.profile_campus), 480))
                                ui.line(context.getString(R.string.profile_qr_upload_note))
                                ui.button(R.string.profile_qr_generate, R.id.profileQrGenerate) {}
                                ui.button(R.string.profile_qr_upload, R.id.profileQrUpload) {}
                            }
                            StudentProfilePage.SETTINGS -> AccountScreens.settings(ui.content, sample.email)
                            else -> ui.line(context.getString(R.string.profile_no_memberships))
                        }
                        val dp = context.resources.displayMetrics.density
                        measure(root, (width * dp).toInt(), (height * dp).toInt())
                        if (page == StudentProfilePage.SETTINGS) listOf(R.id.accountNotifications, R.id.accountPassword).forEach { id ->
                            val row = root.findViewById<View>(id)
                            assertTrue(row.isClickable && row.isFocusable)
                            assertTrue(row.height >= 48 * dp)
                        }
                        val scroll = root.findViewById<ViewGroup>(R.id.profilePageScroll)
                        val body = scroll.getChildAt(0)
                        measure(body, root.width)
                        capture(root, "page-${page.name.lowercase()}-${width}x$height-$scale")
                        capture(body, "full-page-${page.name.lowercase()}-${width}x$height-$scale")
                        if (page == StudentProfilePage.QR) {
                            assertTrue(root.findViewById<View>(R.id.profileQrGenerate).height >= 48 * dp)
                            assertTrue(root.findViewById<View>(R.id.profileQrUpload).height >= 48 * dp)
                        }
                    }
                }
            }
        }
    }

    @Test fun unavailablePageActionsHaveADistinctDisabledAppearance() {
        instrumentation.runOnMainSync {
            val context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_Univia)
            val root = android.view.LayoutInflater.from(context).inflate(R.layout.activity_student_profile_page, null)
            // Shared CoordinatorKit button: the label dims and the stateful surface redraws when disabled.
            val button = StudentProfilePageUi(root, StudentProfilePage.PHOTO).button(R.string.profile_save_photo) {}
            val enabledText = button.currentTextColor
            assertTrue(button.background.isStateful)
            button.isEnabled = false
            assertNotEquals(enabledText, button.currentTextColor)
            assertNotEquals(context.getColor(R.color.white), button.currentTextColor)
        }
    }
}
