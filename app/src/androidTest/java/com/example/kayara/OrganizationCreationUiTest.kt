package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.kayara.data.AccountAccess
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Native layout fixtures only; no sign-in, organization creation or role changes. */
@RunWith(AndroidJUnit4::class)
class OrganizationCreationUiTest {
    @Test fun creationFormFitsAndStudentWorkspacesHaveNoCreationAction() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { host ->
                for ((width, height, scale) in listOf(Triple(360, 800, 1f), Triple(320, 640, 1f),
                    Triple(360, 800, 2f), Triple(800, 1280, 1f))) {
                    val configuration = Configuration(host.resources.configuration).apply {
                        screenWidthDp = width; screenHeightDp = height; fontScale = scale
                    }
                    val context = ContextThemeWrapper(host, R.style.Theme_Univia).apply { applyOverrideConfiguration(configuration) }
                    val root = android.view.LayoutInflater.from(context).inflate(R.layout.activity_create_organization, null)
                    val name = root.findViewById<EditText>(R.id.etOrgName)
                    name.setText("Campus Science and Technology Organization")
                    root.findViewById<EditText>(R.id.etDescription).setText("Students discover and join campus organizations.")
                    val density = context.resources.displayMetrics.density
                    val w = (width * density).toInt(); val h = (height * density).toInt()
                    root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                    root.layout(0, 0, w, h)
                    assertTrue(name.height >= 48 * density)
                    assertTrue(root.findViewById<View>(R.id.btnSignUp).height >= 48 * density)
                    assertNull(root.findViewById<View>(R.id.applicationDocumentButtons))
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    root.draw(Canvas(bitmap))
                    val directory = File(host.getExternalFilesDir(null), "organization-creation").apply { mkdirs() }
                    File(directory, "creation-${width}x$height-$scale.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bitmap.recycle()
                }
                // The shared Profile (Workspace section) never offers creating or applying for an organization.
                val root = ProfileFixtures.studentProfile(host).first
                fun texts(view: View): List<String> = (if (view is TextView) listOf(view.text.toString()) else emptyList()) +
                    (if (view is android.view.ViewGroup) (0 until view.childCount).flatMap { texts(view.getChildAt(it)) } else emptyList())
                assertFalse(texts(root).contains(host.getString(R.string.organization_application)))
                assertFalse(texts(root).contains(host.getString(R.string.create_organization)))
            }
        }
    }
}
