package com.example.kayara

import android.content.res.Configuration
import android.graphics.*
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Isolated production-renderer fixtures. No accounts, assignments or files are written remotely. */
@RunWith(AndroidJUnit4::class)
class OfficerWorkspaceUiTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val uid="layout-officer"
    private val membership=CoordinatorEntry("layout-membership",mapOf("position" to "Secretary","officerTerm" to "2026-2027","role" to "officer","status" to "approved","studentId" to uid))
    private val signing=mapOf("requestedAt" to 1793491200000L,"dueAt" to 1794096000000L,"description" to "Review and sign the organization's renewal document.","required" to listOf(
        mapOf("kind" to "manager","userId" to "layout-manager","position" to "Organization Manager","status" to "signed","signedAt" to 1793501200000L),
        mapOf("kind" to "officer","userId" to uid,"position" to "Secretary","term" to "2026-2027","status" to "pending"),
        mapOf("kind" to "officer","userId" to "layout-treasurer","position" to "Treasurer","term" to "2026-2027","status" to "pending"),
        mapOf("kind" to "coordinator","position" to "Coordinator","status" to "pending")))
    private val fixture=OfficerWorkspaceData(uid=uid,organization=CoordinatorEntry("layout-org",mapOf("orgName" to "Computer Science Organization","currentAcademicYear" to "2026-2027")),
        membership=membership,profile=CoordinatorEntry(uid,mapOf("fullName" to "Layout Check Officer","firstName" to "Layout","email" to "layout@example.invalid","studentId" to "2024-12345")),
        ready=OfficerWorkspaceData.sources,files=listOf(
            OrganizationFile(CoordinatorEntry("layout-renewal",mapOf("fileName" to "Organization Renewal Packet.pdf","academicYear" to "2026-2027","signing" to signing)),"renewalRequirements"),
            OrganizationFile(CoordinatorEntry("layout-review",mapOf("fileName" to "Financial Statement.pdf","documentCategory" to "Reports","reviewing" to mapOf("requestedAt" to 1793491200000L,"description" to "Check the uploaded financial statement.","required" to listOf(mapOf("userId" to uid,"position" to "Secretary","term" to "2026-2027","status" to "pending"))))),"organizationDocuments"),
            OrganizationFile(CoordinatorEntry("layout-done",mapOf("fileName" to "Officer List.pdf","signing" to (signing+("required" to listOf(mapOf("kind" to "officer","userId" to uid,"position" to "Secretary","term" to "2026-2027","status" to "signed","signedAt" to 1793501200000L)))))),"organizationDocuments")))
    private fun texts(v:View):List<TextView> = buildList {if(v is TextView)add(v);if(v is ViewGroup)for(i in 0 until v.childCount)addAll(texts(v.getChildAt(i)))}
    private fun click(v:View,label:String){var t:View=texts(v).first {it.text.toString()==label};while(!t.isClickable)t=t.parent as View;assertTrue(t.performClick())}
    private fun layout(root:View,w:Int,h:Int){repeat(3){root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));root.layout(0,0,w,h);if(!OfficerWorkspaceNavigation.expanded(root))StudentFloatingNavigation.update(root)}}
    private fun capture(root:View,name:String){val image=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(image));val dir=File(instrumentation.targetContext.getExternalFilesDir(null),"officer-workspace").apply {mkdirs()};File(dir,"$name.png").outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()}
    @Test fun officerReferenceScreensRenderAtCompactLargeTextAndTabletSizes(){
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->
            lateinit var host:StudentLoginActivity;scenario.onActivity {host=it;it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)}
            for((width,height,scale) in listOf(Triple(360,800,1f),Triple(320,640,1f),Triple(360,800,2f),Triple(800,1280,1f))){
                for(name in OfficerPage.entries.map {it.name.lowercase()}+listOf("document","flow","review_flow","sign_draw")){
                    instrumentation.runOnMainSync {
                        val config=Configuration(host.resources.configuration).apply {screenWidthDp=width;screenHeightDp=height;fontScale=scale}
                        val c=ContextThemeWrapper(host,R.style.Theme_Univia).apply {applyOverrideConfiguration(config)};val inflater=host.layoutInflater.cloneInContext(c)
                        val tool=name in setOf("document","flow","review_flow","sign_draw")
                        val root=if(tool)FrameLayout(c) else inflater.inflate(R.layout.activity_officer_workspace,null) as ViewGroup;root.background=StudentBackdropDrawable(c.resources,true)
                        val frame=if(tool)root as FrameLayout else root.findViewById<FrameLayout>(R.id.fragmentContainer);var cleanup:(()->Unit)?=null;var selection=0
                        if(name in setOf("document","flow","review_flow","sign_draw")){
                            val ui=CoordinatorDocumentUi.build(c,{}, {}, {}, {}, {}, {},officer=true,flow=name in setOf("flow","review_flow"))
                            ui.status.text=if(name=="review_flow")"Financial Statement.pdf" else "Organization Renewal Packet.pdf";ui.page.text="1 / 2"
                            CoordinatorDocumentUi.signatures(ui.signers,fixture.files.first().entry,uid)
                            if(name=="review_flow"){ui.signers.removeAllViews();CoordinatorDocumentUi.reviews(ui.signers,fixture.files[1].entry,uid);CoordinatorDocumentUi.reviewActions(ui.signers,""){_,_->}}
                            val image=Bitmap.createBitmap(600,800,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.WHITE)}
                            Canvas(image).apply {drawText("UNIVIA — LAYOUT CHECK",40f,65f,Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.rgb(23,16,68);textSize=23f});val p=Paint().apply {color=Color.LTGRAY;strokeWidth=5f};repeat(14){i->drawLine(40f,120f+i*32,540f,120f+i*32,p)}}
                            ui.preview.setImageBitmap(image);ui.record.visibility=if(name=="review_flow")View.GONE else View.VISIBLE;frame.addView(ui.root,FrameLayout.LayoutParams(-1,-1));selection=1
                            OfficerWorkspaceNavigation.installInContainer(root as FrameLayout,1){}
                            // As the screen does once it knows: Proceed to sign shows only for a signer on the flow tab.
                            ui.root.findViewById<View>(R.id.officerProceedToSign).visibility=if(name=="flow")View.VISIBLE else View.GONE
                            ui.root.findViewById<TextView>(R.id.officerSigningPage).text="Selected page: "+ui.page.text
                            if(name.startsWith("sign_"))click(ui.root,"Sign this page")
                            ui.record.isEnabled=ui.signature.hasSignature;ui.record.alpha=if(ui.record.isEnabled)1f else .45f
                            ui.apply.isEnabled=ui.signature.hasSignature;ui.apply.alpha=ui.record.alpha
                            host.setContentView(root);val dp=c.resources.displayMetrics.density;layout(root,(width*dp).toInt(),(height*dp).toInt())
                            cleanup={ui.preview.setImageDrawable(null);image.recycle();ui.signature.clear()}
                        }else{
                            val page=OfficerPage.valueOf(name.uppercase());selection=page.tab
                            val fragment=OfficerWorkspaceFragment.create(page,if(page==OfficerPage.TASK)"renewalRequirements/layout-renewal" else "")
                            host.supportFragmentManager.beginTransaction().add(fragment,"officer-$name").setMaxLifecycle(fragment,Lifecycle.State.CREATED).commitNow()
                            val view=fragment.onCreateView(inflater,frame,null);frame.addView(view);fragment.refresh(fixture);host.setContentView(root)
                            cleanup={frame.removeView(view);fragment.onDestroyView();host.supportFragmentManager.beginTransaction().remove(fragment).commitNow()}
                        }
                        OfficerWorkspaceNavigation.select(root,selection);if(!tool)OfficerWorkspaceNavigation.setupRoot(root)
                        val dp=c.resources.displayMetrics.density;layout(root,(width*dp).toInt(),(height*dp).toInt())
                        OfficerWorkspaceNavigation.ids.forEach {id->val tab=root.findViewById<ViewGroup>(id);assertTrue(tab.height>=48*dp);assertFalse(tab.contentDescription.isNullOrBlank());assertEquals("Officer tab label must fit",1,(tab.getChildAt(1) as TextView).lineCount)}
                        if(width>=600){
                            val nav=root.findViewById<View>(R.id.customBottomNav);val surface=root.findViewById<View>(R.id.mainContentSurface)
                            assertTrue("Expanded tool content must reserve the rail",surface.left>=nav.right)
                            // Glass dock (2026-11-18): no sliding pill; the selected destination's icon becomes the violet orb.
                            val selectedIcon=root.findViewById<ViewGroup>(OfficerWorkspaceNavigation.ids[selection]).getChildAt(0)
                            assertTrue("Selected rail destination must show its glass orb",selectedIcon.background!=null&&selectedIcon.width>=48*dp)
                        }
                        capture(root,"$name-${width}x$height-$scale");cleanup?.invoke();host.setContentView(FrameLayout(host))
                    }
                }
            }
        }
    }
    @Test fun realTaskActionsFiltersAndFailureStatesStayConnected(){
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {host->
            val body=CoordinatorUi.column(host);val actions=mutableListOf<OfficerAction>()
            fun render(page:OfficerPage,filter:Int=0,query:String="",data:OfficerWorkspaceData=fixture){OfficerWorkspaceScreens.render(body,page,data,"renewalRequirements/layout-renewal",filter,query,actions::add)}
            fun text()=texts(body).joinToString("\n") {it.text}
            render(OfficerPage.TASKS,1);assertTrue(text().contains("Organization Renewal Packet"));assertFalse(text().contains("Financial Statement"));click(body,"Organization Renewal Packet.pdf");assertEquals(OfficerAction(OfficerCommand.TASK,"renewalRequirements/layout-renewal"),actions.removeAt(actions.lastIndex))
            render(OfficerPage.TASKS,2);assertTrue(text().contains("Financial Statement"));assertFalse(text().contains("Organization Renewal Packet"))
            render(OfficerPage.TASK);click(body,"Open document");assertEquals(OfficerCommand.OPEN,actions.removeAt(actions.lastIndex).command)
            // The signing task's fixed bar opens the drawn-signature screen (approved redesign).
            val bar=CoordinatorUi.column(host)
            OfficerWorkspaceScreens.render(body,OfficerPage.TASK,fixture,"renewalRequirements/layout-renewal",0,"",actions::add,bar)
            assertEquals(android.view.View.VISIBLE,bar.visibility);click(bar,"Sign document");assertEquals(OfficerAction(OfficerCommand.OPEN,"renewalRequirements/layout-renewal"),actions.removeAt(actions.lastIndex))
            OfficerWorkspaceScreens.render(body,OfficerPage.TASK,fixture,"organizationDocuments/layout-review",0,"",actions::add,bar)
            assertEquals(listOf("Request changes","Approve"),texts(bar).map {it.text.toString()})
            render(OfficerPage.MESSAGES,1);assertFalse(text().contains("Organization Members"));click(body,"Officers & management");assertEquals("officers",actions.removeAt(actions.lastIndex).value)
            render(OfficerPage.DOCUMENTS,query="missing");assertTrue(text().contains("No organization documents"))
            render(OfficerPage.HOME,data=fixture.copy(failed=setOf("memberships")));assertFalse(text().contains("Needs your action"));click(body,"Try again");assertEquals(OfficerCommand.RETRY,actions.removeAt(actions.lastIndex).command)
            render(OfficerPage.HOME,data=fixture.copy(organization=null,membership=null));click(body,"Go to Student Home");assertEquals(OfficerCommand.STUDENT,actions.removeAt(actions.lastIndex).command)
        }}
    }
    @Test fun drawnSignaturesAreTheOnlySigningMethodAndAreClearable(){
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {host->
            val ui=CoordinatorDocumentUi.build(host,{}, {}, {}, {}, {}, {},officer=true)
            assertEquals(null,ui.root.findViewById<View>(R.id.officerTypedSignature))
            val copy=texts(ui.root).joinToString(" ") {it.text};assertFalse(copy.contains("Upload"));assertFalse(copy.contains("Type your full name"))
            val pad=CoordinatorSignaturePad(host);pad.layout(0,0,720,180)
            fun touch(action:Int,x:Float,y:Float){val event=android.view.MotionEvent.obtain(0,0,action,x,y,0);pad.dispatchTouchEvent(event);event.recycle()}
            touch(android.view.MotionEvent.ACTION_DOWN,40f,140f);assertFalse(pad.hasSignature)
            touch(android.view.MotionEvent.ACTION_MOVE,360f,60f);touch(android.view.MotionEvent.ACTION_MOVE,660f,120f);touch(android.view.MotionEvent.ACTION_UP,660f,120f)
            assertTrue(pad.hasSignature)
            pad.image().let {assertEquals(720,it.width);assertEquals(180,it.height);val bytes=java.io.ByteArrayOutputStream();it.compress(Bitmap.CompressFormat.PNG,100,bytes);it.recycle();assertTrue(bytes.size()<75000)}
            pad.clear();assertFalse(pad.hasSignature)
        }}
    }
    @Test fun reviewControlsRequireARejectionReasonAndDispatchTheActualDecision(){
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {host->
            val body=CoordinatorUi.column(host);val decisions=mutableListOf<Pair<String,String>>()
            CoordinatorDocumentUi.reviewActions(body,""){decision,remarks->decisions+=decision to remarks}
            click(body,"Reject review");assertTrue(decisions.isEmpty());assertNotNull(body.findViewById<EditText>(R.id.officerReviewRemarks).error)
            body.findViewById<EditText>(R.id.officerReviewRemarks).setText(" Correct the totals. ");click(body,"Reject review");assertEquals("rejected" to "Correct the totals.",decisions.single())
            click(body,"Mark reviewed");assertEquals("reviewed" to "Correct the totals.",decisions.last())
        }}
    }
    @Test fun customActionsExposeNativeRolesWholeWordBadgesAndVisibleFeedback(){
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {host->
            val body=CoordinatorUi.column(host).apply {setPadding(28,20,28,20);background=StudentBackdropDrawable(resources,true)}
            CoordinatorUi.section(body,"Signature","Clear"){}
            val action=CoordinatorUi.button(host,"Mark Reviewed"){};CoordinatorUi.add(body,action)
            val choices=CoordinatorUi.column(host);CoordinatorUi.choices(choices,listOf("All","For Review"),0){};CoordinatorUi.add(body,choices)
            host.setContentView(body);val dp=host.resources.displayMetrics.density;layout(body,(360*dp).toInt(),(800*dp).toInt())
            val clear=texts(body).first {it.text=="Clear"};assertTrue(clear.width>=48*dp);assertTrue(clear.height>=48*dp)
            assertEquals("android.widget.Button",action.createAccessibilityNodeInfo().className.toString())
            val selected=texts(choices).first {it.text=="All"}.createAccessibilityNodeInfo();assertEquals("android.widget.RadioButton",selected.className.toString());assertTrue(selected.isCheckable&&selected.isChecked&&selected.isSelected)
            assertTrue(action.background is android.graphics.drawable.RippleDrawable)
            action.drawableHotspotChanged(action.width/2f,action.height/2f);action.isPressed=true;action.jumpDrawablesToCurrentState();capture(body,"interaction-pressed")
            action.isPressed=false;action.isFocusableInTouchMode=true;assertTrue(action.requestFocus());action.jumpDrawablesToCurrentState();capture(body,"interaction-focused");assertNotNull(action.foreground)
            val config=Configuration(host.resources.configuration).apply {fontScale=2f;screenWidthDp=360;screenHeightDp=800}
            val c=ContextThemeWrapper(host,R.style.Theme_Univia).apply {applyOverrideConfiguration(config)};val large=CoordinatorUi.column(c)
            CoordinatorUi.row(large,"Layout Officer",badge="Secretary")
            layout(large,(360*dp).toInt(),(800*dp).toInt())
            val badge=texts(large).first {it.text=="Secretary"};assertEquals(1,badge.lineCount)
            assertTrue(badge.width-badge.paddingLeft-badge.paddingRight+1>=badge.paint.measureText("Secretary"))
            host.setContentView(FrameLayout(host))
        }}
    }
}
