package com.example.kayara

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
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

/** Renderer fixtures stay in the test APK and never write accounts, organizations or documents. */
@RunWith(AndroidJUnit4::class)
class OrganizationWorkspaceUiTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val fixture=OrganizationWorkspaceData(
        organization=CoordinatorEntry("layout-org",mapOf("orgName" to "Computer Science Organization","adminUid" to "layout-manager","category" to "normal","currentAcademicYear" to "2026-2027")),
        user=CoordinatorEntry("layout-manager",mapOf("fullName" to "Layout Check Manager","firstName" to "Layout","email" to "layout@example.invalid")),
        uid="layout-manager",ready=OrganizationWorkspaceData.sources.toSet()+setOf("organization","user"),rows=mapOf(
            "memberships" to listOf(
                CoordinatorEntry("layout-pending",mapOf("fullName" to "Layout Check Applicant","studentId" to "layout-student","studentSchoolId" to "2026-12345","course" to "Configured Program","status" to "pending","dateApplied" to 1793491200000L)),
                CoordinatorEntry("layout-officer",mapOf("fullName" to "Layout Check Officer","studentId" to "layout-officer","studentSchoolId" to "2024-23456","course" to "Configured Program","status" to "approved","role" to "officer","position" to "Secretary","officerTerm" to "2026-2027"))),
            "organizationDocuments" to listOf(CoordinatorEntry("layout-file",mapOf("fileName" to "Organization Financial Report.pdf","createdAt" to 1793491200000L,"signing" to mapOf("required" to listOf(mapOf("kind" to "manager","userId" to "layout-manager","position" to "Organization Manager","status" to "pending")))))),
            "organizationRenewals" to listOf(CoordinatorEntry("layout-renewal",mapOf("status" to "draft","academicYear" to "2027-2028"))),
            "renewalRequirements" to CoordinatorModel.renewalRequirements.take(4).mapIndexed {i,title->CoordinatorEntry("layout-requirement-$i",mapOf("requirementName" to title,"requirementNumber" to i+1,"academicYear" to "2027-2028","fileUrl" to "https://example.invalid/fixture.pdf"))}))
    private fun texts(view:View):List<TextView> = buildList {
        if(view is TextView)add(view)
        if(view is ViewGroup)for(i in 0 until view.childCount)addAll(texts(view.getChildAt(i)))
    }
    private fun layout(root:View,w:Int,h:Int){repeat(3){root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));root.layout(0,0,w,h);StudentFloatingNavigation.update(root)}}
    private fun capture(root:View,name:String){
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        val dir=File(instrumentation.targetContext.getExternalFilesDir(null),"organization-workspace").apply {mkdirs()}
        File(dir,"$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun referenceScreensRenderWithAccessibleNavigationOnCompactLargeTextAndTabletLayouts(){
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->
            lateinit var host:StudentLoginActivity;scenario.onActivity {host=it}
            for((width,height,scale) in listOf(Triple(360,800,1f),Triple(320,640,1f),Triple(360,800,2f),Triple(800,1280,1f))){
                for(page in OrganizationPage.entries){instrumentation.runOnMainSync {
                    val config=Configuration(host.resources.configuration).apply {screenWidthDp=width;screenHeightDp=height;fontScale=scale}
                    val context=ContextThemeWrapper(host,R.style.Theme_Univia).apply {applyOverrideConfiguration(config)}
                    val inflater=host.layoutInflater.cloneInContext(context)
                    val root=inflater.inflate(R.layout.activity_admin_dashboard,null) as ViewGroup
                    root.background=StudentBackdropDrawable(context.resources,true)
                    val frame=root.findViewById<FrameLayout>(R.id.fragmentContainer)
                    val entity=when(page){OrganizationPage.APPLICATION->"layout-pending";OrganizationPage.ASSIGN->"layout-officer";else->""}
                    val fragment=OrganizationWorkspaceFragment.create(page,entity)
                    host.supportFragmentManager.beginTransaction().add(fragment,"layout-${page.name}").setMaxLifecycle(fragment,Lifecycle.State.CREATED).commitNow()
                    val view=fragment.onCreateView(inflater,frame,null);frame.addView(view);fragment.refresh(fixture)
                    host.setContentView(root);OrganizationWorkspaceNavigation.select(root,page.tab);StudentFloatingNavigation.install(root)
                    val dp=context.resources.displayMetrics.density;layout(root,(width*dp).toInt(),(height*dp).toInt())
                    assertEquals(5,root.findViewById<ViewGroup>(R.id.navItemsContainer).childCount)
                    OrganizationWorkspaceNavigation.ids.forEach {id->
                        val tab=root.findViewById<ViewGroup>(id)
                        assertTrue("Navigation touch targets must be at least 48dp",tab.height>=48*dp)
                        assertEquals("Navigation labels must fit",1,(tab.getChildAt(1) as TextView).lineCount)
                        assertFalse(tab.contentDescription.isNullOrBlank())
                    }
                    assertFalse(texts(view).any {it.text.toString().startsWith("Loading organization workspace")})
                    capture(root,"${page.name.lowercase()}-${width}x$height-$scale")
                    frame.removeView(view);fragment.onDestroyView();host.supportFragmentManager.beginTransaction().remove(fragment).commitNow();host.setContentView(FrameLayout(host))
                }}
            }
        }
    }
    @Test fun filtersActionsAndDraftsRemainConnectedToTheRealCommands(){
        ActivityScenario.launch(StudentLoginActivity::class.java).use {scenario->scenario.onActivity {host->
            // Organization profile (shared profile design): Edit and the photo buttons wait for current permission, then are 48dp targets.
            val profile=CoordinatorUi.column(host)
            val noop=OrganizationProfileUi.Actions(null,{},{},{},{},{},{})
            val organization=OrganizationProfileState("Layout Check Organization",code="LCO",loaded=true,members=emptyList(),posts=0,activities=0)
            OrganizationProfileUi.render(profile,organization,OrganizationProfileUi.Tab.POSTS,noop,null)
            listOf(R.id.accountChangeCover,R.id.accountChangePhoto,R.id.accountEditProfile).forEach {id->
                assertNull("Photo editing waits for current permission",profile.findViewById<View>(id))
            }
            OrganizationProfileUi.render(profile,organization.copy(canEdit=true),OrganizationProfileUi.Tab.POSTS,noop,null)
            listOf(R.id.accountChangeCover,R.id.accountChangePhoto).forEach {id->
                val control=profile.findViewById<View>(id)
                assertTrue("Photo controls have 48dp targets",control.layoutParams.width>=48*host.resources.displayMetrics.density)
            }
            assertNotNull(profile.findViewById<View>(R.id.accountEditProfile))
            val body=CoordinatorUi.column(host);val actions=mutableListOf<OrganizationAction>()
            fun text()=texts(body).joinToString("\n") {it.text}
            fun render(page:OrganizationPage,id:String="",filter:Int=0,query:String="",data:OrganizationWorkspaceData=fixture){OrganizationWorkspaceScreens.render(body,page,data,id,filter,query,actions::add)}
            fun click(label:String){var target:View=texts(body).first {it.text.toString()==label};while(!target.isClickable)target=target.parent as View;assertTrue(target.performClick())}
            // Glass Home tile (2026-11-18): visible label "Org profile", spoken name "Organization profile".
            render(OrganizationPage.HOME);click("Org profile");assertEquals(OrganizationCommand.ORGANIZATION_PROFILE,actions.removeAt(actions.lastIndex).command)
            render(OrganizationPage.PROFILE);click("Organization profile");assertEquals(OrganizationCommand.ORGANIZATION_PROFILE,actions.removeAt(actions.lastIndex).command)
            render(OrganizationPage.APPLICATIONS,filter=1);assertTrue(text().contains("Layout Check Applicant"));assertFalse(text().contains("Layout Check Officer"))
            click("Layout Check Applicant");assertEquals(OrganizationAction(OrganizationCommand.APPLICATION,"layout-pending"),actions.removeAt(actions.lastIndex))
            // Decisions live in the fixed bar (approved redesign); Reject and Request changes open a required-reason sheet first.
            val bar=CoordinatorUi.column(host)
            OrganizationWorkspaceScreens.render(body,OrganizationPage.APPLICATION,fixture,"layout-pending",0,"",actions::add,bar)
            assertEquals(View.VISIBLE,bar.visibility)
            assertEquals(listOf("Reject","Request changes","Approve"),texts(bar).map {it.text.toString()})
            var approve:View=texts(bar).first {it.text=="Approve"};while(!approve.isClickable)approve=approve.parent as View
            assertTrue(approve.performClick());assertEquals(OrganizationAction(OrganizationCommand.APPROVE,"layout-pending"),actions.removeAt(actions.lastIndex))
            assertTrue(text().contains("Message applicant"))
            render(OrganizationPage.OFFICERS);click("Layout Check Officer");assertEquals(OrganizationAction(OrganizationCommand.ASSIGN,"layout-officer"),actions.removeAt(actions.lastIndex))
            render(OrganizationPage.DOCUMENTS,filter=1);click("Organization Financial Report.pdf");assertEquals("organizationDocuments/layout-file",actions.removeAt(actions.lastIndex).id)
            render(OrganizationPage.MESSAGES,filter=2);assertFalse(text().contains("Coordinator & Organization Managers"));click("Officers & management");assertEquals("officers",actions.removeAt(actions.lastIndex).value)
            render(OrganizationPage.APPLICATIONS,query="unknown");assertTrue(text().contains("No requests match"))
            render(OrganizationPage.HOME,data=fixture.copy(failed=setOf("memberships")));assertFalse(text().contains("Membership applications"));click("Try again");assertEquals(OrganizationCommand.RETRY,actions.removeAt(actions.lastIndex).command)
            assertNull("Single-holder positions block a second Secretary",OfficerPositions.holder(fixture,"Secretary","layout-officer"))
            assertEquals("layout-officer",OfficerPositions.holder(fixture,"secretary","layout-pending")?.id)
            assertNull("Representatives may repeat",OfficerPositions.holder(fixture,"Year-level Representative","layout-pending"))
            val fragment=OrganizationWorkspaceFragment.create(OrganizationPage.APPLICATION,"layout-pending")
            host.supportFragmentManager.beginTransaction().add(fragment,"draft-check").setMaxLifecycle(fragment,Lifecycle.State.CREATED).commitNow()
            val view=fragment.onCreateView(host.layoutInflater,null,null);fragment.refresh(fixture)
            view.findViewById<EditText>(R.id.orgWorkspaceRemarks).setText("Please upload the missing form.")
            fragment.refresh(fixture)
            assertEquals("Please upload the missing form.",fragment.form(R.id.orgWorkspaceRemarks)?.text.toString())
            val saved=Bundle();fragment.onSaveInstanceState(saved);assertEquals("Please upload the missing form.",saved.getString("field:${R.id.orgWorkspaceRemarks}"))
            fragment.onDestroyView();host.supportFragmentManager.beginTransaction().remove(fragment).commitNow()
        }}
    }
}
