package com.example.kayara

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Signs a realistic sample document end to end on the device, without login or database writes: a drawn signature
 * from the real pad, encoded exactly as "Sign document" sends it, then the signed copy. Renders are saved under
 * files/signing-sample/ for review.
 */
@RunWith(AndroidJUnit4::class)
class DocumentSigningSampleTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val out get()=File(context.getExternalFilesDir(null),"signing-sample").apply {mkdirs()}

    /** Two A4 pages: an activity proposal with "Prepared by" and "Noted by" signature lines, then an annex. */
    private fun samplePdf(file:File){
        PDDocument().use {pdf->
            pdf.documentInformation.title="Sample Activity Proposal"
            fun text(content:PDPageContentStream,x:Float,y:Float,size:Float,value:String,bold:Boolean=false){
                content.beginText();content.setFont(if(bold)PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA,size);content.newLineAtOffset(x,y);content.showText(value);content.endText()
            }
            val first=PDPage(PDRectangle.A4);pdf.addPage(first)
            PDPageContentStream(pdf,first).use {c->
                text(c,72f,770f,18f,"Sample Activity Proposal",true)
                text(c,72f,748f,11f,"Univia signature test document - not an official record")
                listOf("Activity: Campus Clean-up Drive","Date: December 6, 2026","Venue: University Grounds","Budget: PHP 2,500.00 (organization funds)",
                    "Purpose: To test that drawn signatures are applied to submitted PDF documents.").forEachIndexed {i,line->text(c,72f,700f-i*20f,12f,line)}
                text(c,72f,240f,11f,"Prepared by:");text(c,330f,240f,11f,"Noted by:")
                c.moveTo(72f,180f);c.lineTo(262f,180f);c.moveTo(330f,180f);c.lineTo(520f,180f);c.stroke()
                text(c,72f,166f,10f,"Organization President");text(c,330f,166f,10f,"Campus Coordinator")
            }
            val second=PDPage(PDRectangle.A4);pdf.addPage(second)
            PDPageContentStream(pdf,second).use {c->text(c,72f,770f,14f,"Annex A - Program Flow",true);text(c,72f,740f,11f,"8:00 AM Assembly; 9:00 AM Clean-up; 11:00 AM Closing.")}
            pdf.save(file)
        }
    }
    /** A cursive-like stroke drawn through the real pad with touch events. */
    private fun drawnSignature(pad:CoordinatorSignaturePad){
        fun touch(action:Int,x:Float,y:Float){val e=MotionEvent.obtain(0,10,action,x,y,0);pad.onTouchEvent(e);e.recycle()}
        touch(MotionEvent.ACTION_DOWN,40f,120f)
        for(i in 1..60){val x=40f+i*8f;touch(MotionEvent.ACTION_MOVE,x,90f+50f*kotlin.math.sin(i/3.0).toFloat())}
        touch(MotionEvent.ACTION_UP,520f,100f)
        touch(MotionEvent.ACTION_DOWN,120f,150f);touch(MotionEvent.ACTION_MOVE,300f,140f);touch(MotionEvent.ACTION_MOVE,480f,150f);touch(MotionEvent.ACTION_UP,480f,150f)
    }
    private fun render(file:File,page:Int):Bitmap=PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)).use {renderer->
        renderer.openPage(page).use {p->Bitmap.createBitmap(p.width,p.height,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.WHITE);p.render(this,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)}}
    }
    private fun ink(image:Bitmap,left:Int,top:Int,right:Int,bottom:Int):Int {
        var count=0
        for(y in top.coerceAtLeast(0) until bottom.coerceAtMost(image.height))for(x in left.coerceAtLeast(0) until right.coerceAtMost(image.width)){
            val p=image.getPixel(x,y);if(Color.red(p)<140&&Color.blue(p)<160)count++
        }
        return count
    }
    private fun save(image:Bitmap,name:String)=File(out,name).outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)}

    @Test fun drawnSignatureIsAcceptedAndAppliedWhereThePreviewShowsIt() {
        val source=File(out,"Sample Activity Proposal.pdf");samplePdf(source)
        lateinit var png:ByteArray
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {activity->
            val pad=CoordinatorSignaturePad(activity)
            pad.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(180,View.MeasureSpec.EXACTLY));pad.layout(0,0,600,180)
            drawnSignature(pad);assertTrue(pad.hasSignature)
            // Exactly what CoordinatorDocumentActivity.recordSignature() sends.
            val drawing=pad.image();val bytes=ByteArrayOutputStream();drawing.compress(Bitmap.CompressFormat.PNG,100,bytes);drawing.recycle();png=bytes.toByteArray()
        }}
        // The server (bbco_org_workflow sign_document) accepts only a 720x180 PNG under 100,000 base64 characters.
        val encoded=Base64.encodeToString(png,Base64.NO_WRAP)
        assertTrue(encoded.startsWith("iVBORw0KGgo"));assertTrue("signature too large: ${encoded.length}",encoded.length<=100000)
        assertTrue(Regex("^iVBORw0KGgo[A-Za-z0-9+/=]+$").matches(encoded))
        assertEquals(720,((png[16].toInt() and 255) shl 24) or ((png[17].toInt() and 255) shl 16) or ((png[18].toInt() and 255) shl 8) or (png[19].toInt() and 255))
        assertEquals(180,((png[20].toInt() and 255) shl 24) or ((png[21].toInt() and 255) shl 16) or ((png[22].toInt() and 255) shl 8) or (png[23].toInt() and 255))
        val decoded=Base64.decode(encoded,Base64.DEFAULT).let {BitmapFactory.decodeByteArray(it,0,it.size)}!!
        // A recorded signature in the page footer (servers without placement), and one placed on the "Prepared by" line.
        val footer=File(out,"signed-footer.pdf");val placed=File(out,"signed-placed.pdf")
        val prepared=SignatureLayout.Spot(167f/595.28f,(841.89f-200f)/841.89f)
        try {
            footer.outputStream().use {CoordinatorPdfExport.signedCopy(source,listOf(CoordinatorPdfExport.Mark(decoded,0,null,"President · Nov 19, 2026")),it)}
            placed.outputStream().use {CoordinatorPdfExport.signedCopy(source,listOf(CoordinatorPdfExport.Mark(decoded,0,prepared,"President · Nov 19, 2026"),
                CoordinatorPdfExport.Mark(decoded,0,SignatureLayout.Spot(425f/595.28f,(841.89f-200f)/841.89f),"Coordinator · Nov 19, 2026")),it)}
        } finally {decoded.recycle()}
        // Original text survives, and the caption is real text in the PDF.
        val text=CoordinatorPdfExport.pageText(placed,0)
        assertTrue(text.contains("Sample Activity Proposal"));assertTrue(text.contains("Prepared by:"))
        assertTrue(text.contains("President · Nov 19, 2026"));assertTrue(text.contains("Coordinator · Nov 19, 2026"))
        // Captions must not land on the form's own printed names under the signature lines.
        assertTrue(text.contains("Organization President"));assertTrue(text.contains("Campus Coordinator"))
        assertEquals("Annex A - Program Flow",CoordinatorPdfExport.pageText(placed,1).lines().first().trim())

        val footerPage=render(footer,0);val placedPage=render(placed,0);val annex=render(placed,1)
        try {
            save(footerPage,"signed-footer-page1.png");save(placedPage,"signed-placed-page1.png")
            val w=footerPage.width.toFloat();val h=footerPage.height.toFloat()
            fun box(spots:List<SignatureLayout.Spot?>,index:Int)=SignatureLayout.boxes(w,h,spots)[index]
            val f=box(listOf(null),0)
            assertTrue("footer signature missing",ink(footerPage,f.left.toInt(),f.top.toInt(),(f.left+f.width).toInt(),(f.top+f.height).toInt())>150)
            val p=box(listOf(prepared,null),0)
            assertTrue("placed signature missing",ink(placedPage,p.left.toInt(),p.top.toInt(),(p.left+p.width).toInt(),(p.top+p.height).toInt())>150)
            // Placed signatures sit above the signature lines (y=180pt from the bottom), not in the footer.
            assertTrue(p.top+p.height<h-180f+6f)
            assertEquals("placed copy leaves the footer empty",0,ink(placedPage,f.left.toInt(),f.top.toInt(),(f.left+f.width).toInt(),(f.top+f.height).toInt()))
            assertEquals("page 2 is untouched",0,ink(annex,0,annex.height-80,annex.width,annex.height))
        } finally {footerPage.recycle();placedPage.recycle();annex.recycle()}
    }

    @Test fun previewDrawsRecordedAndPendingSignaturesInTheirBoxes() {
        val source=File(out,"Sample Activity Proposal.pdf");samplePdf(source)
        val page=render(source,0)
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {activity->
            val ui=CoordinatorDocumentUi.build(activity,{}, {}, {}, {}, {}, {})
            activity.setContentView(ui.root)
            val signature=Bitmap.createBitmap(720,180,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.TRANSPARENT);Canvas(this).drawRect(40f,60f,680f,120f,android.graphics.Paint().apply {color=Color.rgb(23,16,68)})}
            ui.preview.setImageBitmap(page)
            val width=1080;ui.root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
            ui.root.layout(0,0,width,ui.root.measuredHeight);ui.preview.reset()
            val w=page.width.toFloat();val h=page.height.toFloat()
            val spots=listOf(SignatureLayout.Spot(.28f,.76f),null)
            val boxes=SignatureLayout.boxes(w,h,spots)
            fun area(b:SignatureLayout.Box)=RectF(b.left/w,b.top/h,(b.left+b.width)/w,(b.top+b.height)/h)
            ui.preview.overlays=listOf(CoordinatorPdfPreview.Overlay(area(boxes[0]),signature,"President · Nov 19, 2026"),
                CoordinatorPdfPreview.Overlay(area(boxes[1]),null,"Coordinator",pending=true))
            val shot=Bitmap.createBitmap(ui.preview.width,ui.preview.height,Bitmap.Config.ARGB_8888);ui.preview.draw(Canvas(shot))
            save(shot,"preview-overlays.png")
            // The recorded signature is drawn inside its box on screen.
            val mapped=RectF(area(boxes[0]).left*w,area(boxes[0]).top*h,area(boxes[0]).right*w,area(boxes[0]).bottom*h);ui.preview.imageMatrix.mapRect(mapped)
            assertTrue(ink(shot,mapped.left.toInt(),mapped.top.toInt(),mapped.right.toInt(),mapped.bottom.toInt())>50)
            // Tapping the page reports the spot as page fractions (the signer's chosen placement).
            var tapped:Pair<Float,Float>?=null;ui.preview.onPlace={x,y->tapped=x to y}
            val target=floatArrayOf(.5f*w,.25f*h);ui.preview.imageMatrix.mapPoints(target)
            listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP).forEach {action->val e=MotionEvent.obtain(0,if(action==MotionEvent.ACTION_DOWN)0 else 40,action,target[0],target[1],0);ui.preview.onTouchEvent(e);e.recycle()}
            assertNotNull("tap was not reported",tapped);assertEquals(.5f,tapped!!.first,.01f);assertEquals(.25f,tapped!!.second,.01f)
            shot.recycle();signature.recycle()
        }}
    }

    @Test fun captionsWithNonLatinTextDoNotBreakTheSignedCopy() {
        val source=File(out,"Sample Activity Proposal.pdf");samplePdf(source)
        val output=File(out,"signed-unicode.pdf")
        val signature=Bitmap.createBitmap(720,180,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.BLACK)}
        try {
            output.outputStream().use {CoordinatorPdfExport.signedCopy(source,listOf(CoordinatorPdfExport.Mark(signature,0,null,"Kalihim 秘书 · Nob 19, 2026")),it)}
            assertTrue(CoordinatorPdfExport.pageText(output,0).contains("Kalihim"))
        } finally {signature.recycle()}
    }
}
