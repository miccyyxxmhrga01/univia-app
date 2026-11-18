package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.view.ContextThemeWrapper
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Isolated UI fixtures only. No Coordinator session, backend writes or sample production records. */
@RunWith(AndroidJUnit4::class)
class CoordinatorWorkspaceUiTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val fixture=CoordinatorData(rows=mapOf(
        "organizations" to listOf(CoordinatorEntry("layout-org",mapOf("orgName" to "Layout Check Organization","shortCode" to "ORG","category" to "normal","memberCount" to 12L,"currentAcademicYear" to "2026–2027")),CoordinatorEntry("layout-renew",mapOf("orgName" to "Layout Renewal Organization","category" to "normal"))),
        "organizationRenewals" to listOf(CoordinatorEntry("layout-renewal",mapOf("organizationId" to "layout-renew","organizationName" to "Layout Renewal Organization","academicYear" to "2026–2027","status" to "pending","submittedAt" to 1793491200000L))),
        "adminApplications" to listOf(CoordinatorEntry("layout-application",mapOf("orgName" to "Layout Application Organization","status" to "pending","submittedAt" to 1793491200000L))),
        "memberships" to listOf(CoordinatorEntry("layout-officer",mapOf("studentId" to "layout-student","organizationId" to "layout-org","fullName" to "Layout Check Officer","role" to "officer","position" to "President","status" to "approved"))),
        "organizationDocuments" to listOf(CoordinatorEntry("layout-file",mapOf("organizationId" to "layout-org","fileName" to "Layout Officer List.pdf","status" to "pending","fileUrl" to "https://example.invalid/fixture.pdf"))),
        "renewalRequirements" to CoordinatorModel.renewalRequirements.mapIndexed {i,name->CoordinatorEntry("layout-req-$i",mapOf("organizationId" to "layout-renew","academicYear" to "2026–2027","requirementNumber" to i+1,"requirementName" to name,"fileUrl" to "https://example.invalid/$i.pdf"))},
        "events" to emptyList()),ready=CoordinatorModel.sources.toSet(),profile=CoordinatorEntry("layout-coordinator",mapOf("fullName" to "Layout Check Coordinator","email" to "layout@example.invalid")))
    private fun layout(root:View,w:Int,h:Int) {
        repeat(3){root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));root.layout(0,0,w,h);StudentFloatingNavigation.update(root)}
    }
    private fun capture(root:View,name:String) {
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        val dir=File(instrumentation.targetContext.getExternalFilesDir(null),"coordinator-workspace").apply {mkdirs()}
        File(dir,"$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun allCoordinatorReferenceScreensRenderAtPhoneLargeTextAndTabletSizes() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->
            lateinit var host:StudentLoginActivity;scenario.onActivity {host=it}
            for((width,height,scale) in listOf(Triple(360,800,1f),Triple(320,640,1f),Triple(360,800,2f),Triple(800,1280,1f))) {
                for(name in listOf("home","organizations","organization","requests","renewal","officers","signature","reports","messages","profile","documents","settings")) {
                    instrumentation.runOnMainSync {
                        val config=Configuration(host.resources.configuration).apply {screenWidthDp=width;screenHeightDp=height;fontScale=scale}
                        val context=ContextThemeWrapper(host,R.style.Theme_Univia).apply {applyOverrideConfiguration(config)}
                        val inflater=host.layoutInflater.cloneInContext(context)
                        val root=inflater.inflate(R.layout.activity_super_admin_dashboard,null) as ViewGroup
                        root.background=StudentBackdropDrawable(context.resources,true)
                        val frame=root.findViewById<FrameLayout>(R.id.fragmentContainer)
                        var cleanup:(()->Unit)?=null
                        var page=CoordinatorPage.HOME
                        when(name) {
                            "renewal"->{
                                val view=CoordinatorReviewUi.build(host,context);frame.addView(view)
                                view.findViewById<TextView>(R.id.tvOrganizationName).text="Layout Renewal Organization"
                                view.findViewById<TextView>(R.id.tvOrganizationCode).text="ORG"
                                view.findViewById<TextView>(R.id.tvRenewingAcademicYear).text="2026–2027"
                                view.findViewById<TextView>(R.id.tvStatus).text="For Review"
                                view.findViewById<TextView>(R.id.coRenewalProgressText).text="6 of 6 requirements uploaded"
                                view.findViewById<CoordinatorSegmentBar>(R.id.coRenewalProgress).filled=6
                                CoordinatorModel.renewalRequirements.forEach {CoordinatorReviewUi.requirement(view.findViewById(R.id.layoutRenewalRequirements),it,true) {}}
                                page=CoordinatorPage.REQUESTS
                            }
                            "signature"->{
                                val ui=CoordinatorDocumentUi.build(context,{}, {}, {}, {}, {}, {})
                                ui.status.text="Layout Renewal Packet.pdf\nLayout Check Organization"
                                val bitmap=Bitmap.createBitmap(600,840,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.WHITE)}
                                Canvas(bitmap).apply {drawText("UNIVIA — LAYOUT CHECK",55f,65f,Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.rgb(23,16,68);textSize=23f});val p=Paint().apply {color=Color.LTGRAY;strokeWidth=5f};repeat(14){i->drawLine(55f,120f+i*34,520f,120f+i*34,p)}}
                                ui.preview.setImageBitmap(bitmap);ui.page.text="1 / 2";frame.addView(ui.root)
                                root.findViewById<View>(R.id.customBottomNav).visibility=View.GONE
                                cleanup={ui.preview.setImageDrawable(null);bitmap.recycle()}
                            }
                            else->{
                                page=CoordinatorPage.valueOf(name.uppercase())
                                val fragment=CoordinatorWorkspaceFragment.create(page,if(page==CoordinatorPage.ORGANIZATION||page==CoordinatorPage.DOCUMENTS)"layout-org" else "")
                                host.supportFragmentManager.beginTransaction().add(fragment,"layout-$name").setMaxLifecycle(fragment,Lifecycle.State.CREATED).commitNow()
                                val view=fragment.onCreateView(inflater,frame,null);frame.addView(view);fragment.refresh(fixture)
                                cleanup={frame.removeView(view);fragment.onDestroyView();host.supportFragmentManager.beginTransaction().remove(fragment).commitNow()}
                            }
                        }
                        host.setContentView(root)
                        CoordinatorUi.selectNav(root,page.tab)
                        StudentFloatingNavigation.install(root)
                        val dp=context.resources.displayMetrics.density
                        layout(root,(width*dp).toInt(),(height*dp).toInt())
                        assertEquals(5,root.findViewById<ViewGroup>(R.id.navItemsContainer).childCount)
                        if(name!="signature")CoordinatorUi.tabIds.forEach {id->
                            val tab=root.findViewById<ViewGroup>(id)
                            assertTrue(tab.height>=48*dp)
                            assertEquals("Navigation labels must fit without splitting words",1,(tab.getChildAt(1) as TextView).lineCount)
                        }
                        if(name=="home") {
                            assertTrue("The greeting stays compact",textViews(root).first {it.text.toString().startsWith("Good ")}.lineCount<=if(scale>=1.3f)3 else 2)
                            assertEquals("The organization metric label must fit at large text",1,textViews(root).first {it.text.toString()=="Organizations"}.lineCount)
                        }
                        if(name=="reports") {
                            val total=textViews(root).first {it.text.toString()=="Total organizations"}
                            assertTrue("The complete metric label must fit",total.lineCount<=2)
                        }
                        capture(root,"$name-${width}x$height-$scale")
                        cleanup?.invoke();host.setContentView(FrameLayout(host))
                    }
                }
            }
        }
    }
    private fun textViews(view:View):List<TextView> = buildList {
        if(view is TextView)add(view)
        if(view is ViewGroup)for(i in 0 until view.childCount)addAll(textViews(view.getChildAt(i)))
    }
    @Test fun searchFiltersAndFailureStatesKeepTheirActualActions() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {host->
            val body=CoordinatorUi.column(host)
            val actions=mutableListOf<CoordinatorAction>()
            fun lastAction()=actions.removeAt(actions.lastIndex)
            fun render(page:CoordinatorPage,data:CoordinatorData=fixture,filter:Int=0,query:String="") {
                CoordinatorScreens.render(body,page,data,"layout-org",filter,query,actions::add)
            }
            fun text()=textViews(body).joinToString("\n") {it.text}
            fun click(label:String) {
                var target:View=textViews(body).first {it.text.toString()==label}
                while(!target.isClickable)target=target.parent as View
                assertTrue(target.performClick())
            }
            render(CoordinatorPage.ORGANIZATIONS,filter=1)
            assertTrue(text().contains("Layout Check Organization"));assertFalse(text().contains("Layout Renewal Organization"))
            click("Layout Check Organization");assertEquals(CoordinatorAction(CoordinatorCommand.ORGANIZATION,"layout-org"),lastAction())
            render(CoordinatorPage.ORGANIZATION);click("Organization profile");assertEquals(CoordinatorAction(CoordinatorCommand.ORGANIZATION_TOOLS,"layout-org"),lastAction())
            render(CoordinatorPage.ORGANIZATIONS,filter=2)
            assertTrue(text().contains("Layout Renewal Organization"));assertFalse(text().contains("Layout Check Organization"))
            render(CoordinatorPage.ORGANIZATIONS,query="no matching organization")
            assertTrue(text().contains("No organizations match"))
            render(CoordinatorPage.REQUESTS,filter=2)
            assertTrue(text().contains("Renewal · AY 2026–2027"));assertFalse(text().contains("New organization application"))
            click("Layout Renewal Organization");assertEquals(CoordinatorAction(CoordinatorCommand.RENEWAL,"layout-renewal","Layout Renewal Organization"),lastAction())
            render(CoordinatorPage.REQUESTS,data=CoordinatorData())
            assertEquals("Loading workspace…",text())
            render(CoordinatorPage.REQUESTS,data=fixture.copy(failed=setOf("organizationRenewals")))
            assertFalse(text().contains("Organization Renewal"));assertFalse(text().contains("No pending requests"))
            assertTrue(text().contains("Workspace data couldn't load"))
            click("Try again");assertEquals(CoordinatorCommand.RETRY,lastAction().command)
            render(CoordinatorPage.DOCUMENTS)
            click("Layout Officer List.pdf");assertEquals(CoordinatorAction(CoordinatorCommand.FILE,"layout-file","organizationDocuments"),lastAction())
            render(CoordinatorPage.PROFILE)
            click("Sign out");assertEquals(CoordinatorCommand.LOGOUT,lastAction().command)
            render(CoordinatorPage.MESSAGES,filter=2)
            assertTrue(text().contains("Organization Managers"));assertFalse(text().contains("Layout Check Organization"))
            click("Organization Managers");assertEquals(CoordinatorAction(CoordinatorCommand.MESSAGES,value="managers"),lastAction())
        }}
    }
    @Test fun pdfExportKeepsPagesAndAppliesTheSignatureOnlyToTheChosenPage() {
        val dir=instrumentation.targetContext.cacheDir
        val input=File.createTempFile("coordinator-pdf-input-",".pdf",dir)
        val result=File.createTempFile("coordinator-pdf-output-",".pdf",dir)
        val pdf=PdfDocument()
        try {repeat(2){index->val page=pdf.startPage(PdfDocument.PageInfo.Builder(600,800,index+1).create());page.canvas.drawColor(Color.WHITE);page.canvas.drawText("Layout check page ${index+1}",40f,50f,Paint().apply {color=Color.BLACK;textSize=20f});pdf.finishPage(page)};input.outputStream().use {pdf.writeTo(it)}}finally{pdf.close()}
        val signature=Bitmap.createBitmap(720,180,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.rgb(23,16,68))}
        try {
            result.outputStream().use {CoordinatorPdfExport.signedCopy(input,signature,1,it)}
            PdfRenderer(ParcelFileDescriptor.open(result,ParcelFileDescriptor.MODE_READ_ONLY)).use {renderer->
                assertEquals(2,renderer.pageCount)
                repeat(2){index->renderer.openPage(index).use {page->
                    val image=Bitmap.createBitmap(600,800,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.WHITE)}
                    page.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    if(index==0)assertEquals(Color.WHITE,image.getPixel(300,750)) else assertTrue(Color.red(image.getPixel(300,750))<80)
                    image.recycle()
                }}
            }
        } finally {signature.recycle();input.delete();result.delete()}
    }
    @Test fun signaturePadRequiresDrawnInputAndClearRemovesIt() {
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {activity->
            val pad=CoordinatorSignaturePad(activity);pad.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(180,View.MeasureSpec.EXACTLY));pad.layout(0,0,600,180)
            assertFalse(pad.hasSignature)
            listOf(Triple(MotionEvent.ACTION_DOWN,20f,40f),Triple(MotionEvent.ACTION_MOVE,240f,120f),Triple(MotionEvent.ACTION_UP,240f,120f)).forEach {(action,x,y)->val event=MotionEvent.obtain(0,10,action,x,y,0);pad.onTouchEvent(event);event.recycle()}
            assertTrue(pad.hasSignature);val bitmap=pad.image();assertTrue(bitmap.width>0);bitmap.recycle()
            pad.clear();assertFalse(pad.hasSignature)
        }}
    }
}
