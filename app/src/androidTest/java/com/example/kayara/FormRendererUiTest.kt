package com.example.kayara

import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Native rendering of configured forms; no backend records are read or written. */
@RunWith(AndroidJUnit4::class)
class FormRendererUiTest {
    @Test fun applicantGoogleFormChoiceTargetsTheSameOrganizationEditor() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = FormsActivity.googleMembership(context, "organization-a", "Organization A")
        assertEquals(FormsActivity::class.java.name, intent.component?.className)
        assertEquals("organization-a", intent.getStringExtra("forms.organizationId"))
        assertTrue(intent.getBooleanExtra("forms.googleMembership", false))
        assertFalse(FormsActivity.campus(context).hasExtra("forms.googleMembership"))
    }

    private val schema = FormSchema(
        instructions = "Answer every required question.",
        fields = listOf(
            FormField("question_1", FormFieldType.SHORT_TEXT, "Nickname"),
            FormField("question_2", FormFieldType.NUMBER, "GWA", required = false, min = 1.0, max = 5.0),
            FormField("question_3", FormFieldType.MULTIPLE_CHOICE, "Year level", options = listOf("1st", "2nd")),
            FormField("question_4", FormFieldType.CHECKBOXES, "Interests", required = false, options = listOf("Coding", "Design")),
            FormField("question_5", FormFieldType.CONSENT, "I follow the constitution."),
        ),
        documents = listOf(FormDocument("document_1", "Proof of enrollment", formats = listOf("pdf", "jpg"), signatories = listOf("President"))),
        settings = FormSettings(deadline = "2026-12-31"),
    )

    private fun views(root: View): List<View> = buildList { add(root); if (root is ViewGroup) for (i in 0 until root.childCount) addAll(views(root.getChildAt(i))) }
    private fun texts(root: View) = views(root).filterIsInstance<TextView>().joinToString("\n") { it.text }

    @Test fun startingAnswersFillWidgetsAndReturnInServerShape() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { host ->
                val parent = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
                val picked = mutableListOf<String>()
                val initial = JSONObject("""{"question_1":"Ana","question_2":1.75,"question_3":"2nd","question_4":["Design"],"question_5":true}""")
                val session = FormRenderer.render(parent, "Membership Application", "Join us", schema, preview = false, initial = initial) { picked += it.id }
                val copy = texts(parent)
                assertTrue(copy.contains("Membership Application")); assertTrue(copy.contains("Due Dec 31, 2026"))
                assertTrue(copy.contains("Nickname (required)")); assertTrue(copy.contains("GWA (optional)")); assertTrue(copy.contains("Must be signed by: President"))
                assertEquals("Ana", views(parent).filterIsInstance<EditText>().first().text.toString())
                assertTrue(views(parent).filterIsInstance<RadioButton>().first { it.text == "2nd" }.isChecked)
                assertTrue(views(parent).filterIsInstance<CheckBox>().first { it.text == "Design" }.isChecked)
                assertTrue(session.problems().isEmpty())
                val answers = session.answersJson()
                assertEquals("Ana", answers.getString("question_1")); assertEquals(1.75, answers.getDouble("question_2"), 0.0)
                assertEquals("2nd", answers.getString("question_3")); assertEquals("Design", answers.getJSONArray("question_4").getString(0))
                assertTrue(answers.getBoolean("question_5"))

                views(parent).filterIsInstance<TextView>().first { it.text == "Choose File" }.performClick()
                assertEquals(listOf("document_1"), picked)
                session.showFile("document_1", "Selected: cor.pdf")
                assertTrue(texts(parent).contains("Selected: cor.pdf"))
            }
        }
    }

    @Test fun missingAnswersAreReportedAndPreviewCannotUpload() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario ->
            scenario.onActivity { host ->
                val parent = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
                val session = FormRenderer.render(parent, "Preview", "", schema, preview = true)
                assertEquals(listOf("Nickname is required.", "Year level is required.", "I follow the constitution. is required."), session.problems())
                views(parent).filterIsInstance<EditText>()[1].setText("9")
                assertTrue(session.problems().contains("GWA (at most 5)"))
                val upload = views(parent).filterIsInstance<TextView>().first { it.text == "Choose File (preview)" }
                assertFalse(upload.isEnabled)
                assertFalse(texts(parent).contains("No file chosen"))
            }
        }
    }

    @Test fun processTypeSupportsTypingAndSuggestionsWithoutLosingCustomNames() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use { scenario -> scenario.onActivity {host->
            var changed=""
            val suggestions=FormProcessKind.forScope(true).map {it.label}+"Campus Clearance"
            val input=FormRenderer.processTypeInput(host,"",suggestions){changed=it}
            host.setContentView(input)
            assertEquals(1,input.threshold)
            assertTrue(input.adapter.count>=4)
            input.setText("Renewal")
            assertEquals("organization_renewal",FormProcessKind.resolve(changed,true))
            input.setText("Campus Clearance")
            assertEquals("Campus Clearance",changed)
            assertEquals("custom",FormProcessKind.resolve(changed,true))
            input.setText("")
            assertEquals("",changed)
            assertTrue(input.minimumHeight>=CoordinatorUi.dp(host,48))
        }}
    }

    @Test fun referenceOnlyPublicationShowsDownloadsWithoutAnswerOrUploadControls() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {host->
            val parent=LinearLayout(host).apply {orientation=LinearLayout.VERTICAL}
            val publication=FormSchema(processLabel="Campus Clearance",resources=listOf(FormResource("Clearance.pdf",
                "storage://univia-documents/campus_template/campus/coordinator/00000000-0000-4000-8000-000000000001.pdf")))
            val session=FormRenderer.render(parent,"Campus Documents","Download the template.",publication,preview=true)
            assertTrue(texts(parent).contains("Templates & Reference Documents"))
            assertTrue(texts(parent).contains("Clearance.pdf"))
            assertTrue(texts(parent).contains("Open or download document"))
            assertFalse(texts(parent).contains("Choose File"))
            assertTrue(views(parent).filterIsInstance<EditText>().isEmpty())
            assertTrue(session.problems().isEmpty())
        }}
    }

    @Test fun processAndDownloadComponentsRenderAtCompactAndLargeTextSizes() {
        val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {host->
            host.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            for((width,height,scale) in listOf(Triple(360,800,1f),Triple(320,640,1f),Triple(360,800,2f))){
                val config=android.content.res.Configuration(host.resources.configuration).apply {screenWidthDp=width;screenHeightDp=height;fontScale=scale}
                val c=androidx.appcompat.view.ContextThemeWrapper(host,R.style.Theme_Univia).apply {applyOverrideConfiguration(config)}
                val body=CoordinatorUi.column(c).apply {setPadding(CoordinatorUi.dp(c,14),CoordinatorUi.dp(c,14),CoordinatorUi.dp(c,14),CoordinatorUi.dp(c,24))}
                CoordinatorUi.section(body,"Process type")
                val input=FormRenderer.processTypeInput(c,"Renewal",FormProcessKind.forScope(true).map {it.label}){}
                CoordinatorUi.add(body,input)
                FormRenderer.render(body,"Campus Reference Documents","Download the template.",FormSchema(processLabel="Organization Registration",
                    resources=listOf(FormResource("Organization Registration Template 2026.pdf",
                        "storage://univia-documents/campus_template/campus/coordinator/00000000-0000-4000-8000-000000000001.pdf"))),preview=true)
                val root=androidx.core.widget.NestedScrollView(c).apply {isFillViewport=true;background=StudentBackdropDrawable(resources,true);addView(body)}
                host.setContentView(root);val density=c.resources.displayMetrics.density
                repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec((width*density).toInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((height*density).toInt(),View.MeasureSpec.EXACTLY));root.layout(0,0,root.measuredWidth,root.measuredHeight)}
                assertTrue(input.width<=root.width);assertTrue(input.height>=48*density)
                val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888);root.draw(android.graphics.Canvas(bitmap))
                val dir=java.io.File(instrumentation.targetContext.getExternalFilesDir(null),"forms-authoring").apply {mkdirs()}
                java.io.File(dir,"components-${width}x$height-$scale.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
            }
        }}
    }

    @Test fun googleApplicationOffersExternalFormAndKeepsConfirmationUnchecked() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {host->
            val body=CoordinatorUi.column(host).apply {setPadding(28,20,28,28);background=StudentBackdropDrawable(resources,true)}
            val schema=FormSchema().withGoogleForm("https://forms.gle/Fixture123")
            val session=FormRenderer.render(body,"Organization Membership","Complete the organization's requirements.",schema,preview=false)
            host.setContentView(body)
            assertTrue(texts(body).contains("President checks your response"))
            assertTrue(views(body).filterIsInstance<TextView>().first {it.text=="Open Google Form"}.isEnabled)
            val confirmation=views(body).filterIsInstance<CheckBox>().single()
            assertFalse(confirmation.isChecked);assertFalse(session.problems().isEmpty())
            val density=host.resources.displayMetrics.density
            body.measure(View.MeasureSpec.makeMeasureSpec((360*density).toInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((800*density).toInt(),View.MeasureSpec.EXACTLY));body.layout(0,0,body.measuredWidth,body.measuredHeight)
            val bitmap=android.graphics.Bitmap.createBitmap(body.width,body.height,android.graphics.Bitmap.Config.ARGB_8888);body.draw(android.graphics.Canvas(bitmap))
            val dir=java.io.File(host.getExternalFilesDir(null),"google-membership").apply {mkdirs()}
            java.io.File(dir,"google-form-application.png").outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
            confirmation.performClick();assertTrue(session.problems().isEmpty())
            assertTrue(session.answersJson().getBoolean(GoogleForms.CONFIRMATION_ID))
        }}
    }
}
