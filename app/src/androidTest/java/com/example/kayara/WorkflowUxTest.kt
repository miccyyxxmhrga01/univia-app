package com.example.kayara

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Isolated fixtures: no login, database writes, uploads or real signature attestations. */
@RunWith(AndroidJUnit4::class)
class WorkflowUxTest {
    private fun descendants(view:View):List<View> = listOf(view)+(if(view is ViewGroup)(0 until view.childCount).flatMap {descendants(view.getChildAt(it))} else emptyList())
    @Test fun formDraftKeepsRawInputAndValidationHasLabelsAndInlineErrors() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {activity->
            val schema=FormSchema(fields=listOf(FormField("why",FormFieldType.PARAGRAPH,"Why join?"),
                FormField("number",FormFieldType.NUMBER,"Number",required=false),FormField("consent",FormFieldType.CONSENT,"I accept the rules")))
            val body=LinearLayout(activity).apply {orientation=LinearLayout.VERTICAL};activity.setContentView(body)
            val session=FormRenderer.render(body,"Application","",schema,false)
            val inputs=descendants(body).filterIsInstance<EditText>()
            inputs[1].setText("-")
            val saved=Bundle().apply {putString("draft",session.draftJson().toString())}
            assertEquals("-",JSONObject(saved.getString("draft")!!).getString("number"))
            assertEquals(3,session.problems().size)
            session.focusFirstProblem();assertTrue(inputs[0].hasFocus())
            assertTrue(inputs[0].error.isNotBlank())
            assertTrue(descendants(body).filterIsInstance<TextView>().any {it.labelFor==inputs[0].id})
            assertTrue(descendants(body).filterIsInstance<android.widget.CheckBox>().single().text.contains("I accept the rules"))
            val restored=FormRenderer.render(LinearLayout(activity),"Application","",schema,false,JSONObject(saved.getString("draft")!!))
            assertEquals("-",restored.draftJson().getString("number"))
            inputs[1].setText("1e309");assertTrue(session.problems().any {it.contains("enter a number")});assertFalse(session.answersJson().has("number"))
        }}
    }
    @Test fun signatureDrawingSurvivesHierarchyRestorationAndClear() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {activity->
            val parent=FrameLayout(activity);val pad=CoordinatorSignaturePad(activity);parent.addView(pad)
            pad.layout(0,0,600,180)
            listOf(Triple(MotionEvent.ACTION_DOWN,20f,40f),Triple(MotionEvent.ACTION_MOVE,220f,130f),Triple(MotionEvent.ACTION_UP,220f,130f)).forEach {(action,x,y)->
                val event=MotionEvent.obtain(0,10,action,x,y,0);pad.onTouchEvent(event);event.recycle()
            }
            assertTrue(pad.hasSignature)
            val state=SparseArray<android.os.Parcelable>();parent.saveHierarchyState(state)
            val replacement=CoordinatorSignaturePad(activity);val next=FrameLayout(activity);next.addView(replacement);replacement.layout(0,0,600,180);next.restoreHierarchyState(state)
            assertTrue(replacement.hasSignature)
            val original=pad.image();val restored=replacement.image();assertTrue(original.sameAs(restored));original.recycle();restored.recycle()
            replacement.clear();assertFalse(replacement.hasSignature)
        }}
    }
    @Test fun pdfExportPreservesTextPagesAndOriginalWithMultipleMarks() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val source=File.createTempFile("univia-text-",".pdf",context.cacheDir)
        val output=File.createTempFile("univia-signed-",".pdf",context.cacheDir)
        val signature=Bitmap.createBitmap(180,45,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.BLACK)}
        try {
            PDDocument().use {pdf->
                pdf.documentInformation.title="Original accessible text"
                repeat(2){index->
                    val page=PDPage();if(index==1)page.rotation=90;pdf.addPage(page)
                    PDPageContentStream(pdf,page).use {content->content.beginText();content.setFont(PDType1Font.HELVETICA,14f);content.newLineAtOffset(40f,700f);content.showText("Searchable page ${index+1}");content.endText()}
                };pdf.save(source)
            }
            val original=source.readBytes()
            output.outputStream().use {CoordinatorPdfExport.signedCopy(source,listOf(CoordinatorPdfExport.Mark(signature,0),CoordinatorPdfExport.Mark(signature,0),CoordinatorPdfExport.Mark(signature,1)),it)}
            assertArrayEquals(original,source.readBytes())
            assertTrue(CoordinatorPdfExport.pageText(output,0).contains("Searchable page 1"))
            assertTrue(CoordinatorPdfExport.pageText(output,1).contains("Searchable page 2"))
            PDDocument.load(output).use {pdf->
                assertEquals(2,pdf.numberOfPages);assertEquals(90,pdf.getPage(1).rotation)
                assertEquals("Original accessible text",pdf.documentInformation.title)
                assertEquals(2,pdf.getPage(0).resources.xObjectNames.count());assertEquals(1,pdf.getPage(1).resources.xObjectNames.count())
            }
        }finally{signature.recycle();source.delete();output.delete()}
    }
    @Test fun restoredDocumentSigningTabKeepsItsContext() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {activity->
            val ui=CoordinatorDocumentUi.build(activity,{}, {}, {}, {}, {}, {},officer=true,initialTab=2)
            assertEquals(2,ui.root.getTag(R.id.uiDocumentTab))
            assertEquals(View.VISIBLE,(ui.signature.parent as View).visibility)
        }}
    }
    @Test fun eventsControlsHaveNamesAndFortyEightDpBackTarget() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {activity->
            val root=activity.layoutInflater.inflate(R.layout.activity_events,null)
            val back=root.findViewById<View>(R.id.btnBackEvents)
            assertTrue(back.contentDescription.isNotBlank())
            assertTrue(back.layoutParams.width>=CoordinatorUi.dp(activity,48));assertTrue(back.layoutParams.height>=CoordinatorUi.dp(activity,48))
            assertTrue(root.findViewById<View>(R.id.fabAddEvent).contentDescription.isNotBlank())
        }}
    }
}
