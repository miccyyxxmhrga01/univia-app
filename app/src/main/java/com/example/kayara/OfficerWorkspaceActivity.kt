package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.example.kayara.auth.SupabaseAuth

/** A current approved officer assignment selects access; no intent or profile role grants it. */
class OfficerWorkspaceActivity:AppCompatActivity(),PageSkeletons.Source {
    internal val workspaceData get()=repository.data
    private var selected=0;private var authorized=false;private var leaving=false;private var organizationId="";private var reviewing=false
    private val repository=OfficerWorkspaceRepository {data->
        if(!leaving&&data.ready.containsAll(setOf("memberships","organizations"))&&data.failed.intersect(setOf("memberships","organizations")).isEmpty()&&data.assignments.isEmpty()){
            leaving=true;notice("A current approved officer assignment is required.");studentHome()
        }else supportFragmentManager.fragments.filterIsInstance<OfficerWorkspaceFragment>().filter {it.isVisible}.forEach {it.refresh(data)}
    }
    override fun onCreate(saved:Bundle?){
        val state=SessionRestore.state(this,saved) // Restores the Officer's tab and pages after a restart.
        super.onCreate(state);setContentView(R.layout.activity_officer_workspace)
        organizationId=state?.getString("officer.organization")?:intent.getStringExtra("organizationId").orEmpty()
        selected=state?.getInt("officer.tab")?:0
        findViewById<View>(R.id.rootDashboard).background=StudentBackdropDrawable(resources,true)
        UniviaInsets.apply(this);OfficerWorkspaceNavigation.setupRoot(findViewById(R.id.rootDashboard))
        AccountAccessGuard.attach(this){access->authorized=access.hasProfile;if(authorized&&!leaving)repository.start(organizationId) else repository.stop(true);authorized}
        OfficerWorkspaceNavigation.ids.zip(OfficerWorkspaceNavigation.pages).forEach {(id,page)->findViewById<View>(id).setOnClickListener {if(authorized)open(page)}}
        supportFragmentManager.addOnBackStackChangedListener {updateNavigation((current() as? OfficerWorkspaceFragment)?.page?.tab?:selected)}
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){override fun handleOnBackPressed(){
            if(supportFragmentManager.backStackEntryCount>0)supportFragmentManager.popBackStack()
            else if(selected!=0)open(OfficerPage.HOME) else {isEnabled=false;onBackPressedDispatcher.onBackPressed();isEnabled=true}
        }})
        if(state==null)open(OfficerPage.HOME) else updateNavigation(selected)
    }
    private fun current()=supportFragmentManager.fragments.lastOrNull {it.id==R.id.fragmentContainer&&it.isAdded&&!it.isHidden}
    /** The access cover draws the outline of the open page (Tasks, Documents, Profile…), not always Home. */
    override fun loadingSkeleton()=when(val f=current()){is OfficerWorkspaceFragment->PageSkeletons.officer(f.page);null->PageSkeletons.officer(OfficerWorkspaceNavigation.pages.getOrElse(selected){OfficerPage.HOME});else->PageSkeletons.Spec(PageSkeletons.Kind.LIST)}
    private fun open(page:OfficerPage,id:String="",filter:Int=0,detail:Boolean=false){
        if(supportFragmentManager.isStateSaved)return
        if(!detail)supportFragmentManager.popBackStackImmediate(null,androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
        val tag="officer.${if(detail)"detail" else "tab"}:${page.name}:$id:$filter"
        val fragment=supportFragmentManager.findFragmentByTag(tag)?:OfficerWorkspaceFragment.create(page,id,filter)
        if(current()===fragment)return
        val transaction=supportFragmentManager.beginTransaction().setReorderingAllowed(true)
        val outgoing = current() as? OfficerWorkspaceFragment
        if (!detail && outgoing != null) {
            val tabs = OfficerWorkspaceNavigation.pages
            TabMotion.configure(transaction, outgoing.view, tabs.indexOf(outgoing.page), tabs.indexOf(page))
        }
        supportFragmentManager.fragments.filter {it.id==R.id.fragmentContainer&&it.isAdded&&!it.isHidden&&it!==fragment}.forEach {transaction.hide(it).setMaxLifecycle(it,androidx.lifecycle.Lifecycle.State.STARTED)}
        if(fragment.isAdded)transaction.show(fragment) else transaction.add(R.id.fragmentContainer,fragment,tag)
        transaction.setMaxLifecycle(fragment,androidx.lifecycle.Lifecycle.State.RESUMED);if(detail)transaction.addToBackStack(tag);transaction.commit();updateNavigation(page.tab)
    }
    internal fun updateNavigation(tab:Int){selected=tab;OfficerWorkspaceNavigation.select(findViewById(R.id.rootDashboard),tab)}
    internal fun perform(action:OfficerAction){
        if(action.command==OfficerCommand.STUDENT){studentHome();return}
        if(action.command==OfficerCommand.RETRY){repository.retry();return}
        val data=workspaceData
        if(!authorized||data.membership==null||data.failed.isNotEmpty()||!data.ready.containsAll(OfficerWorkspaceData.sources))return
        organizationId=data.organization!!.id
        when(action.command){
            OfficerCommand.TASK->open(OfficerPage.TASK,action.id,detail=true)
            OfficerCommand.TASKS->open(OfficerPage.TASKS,filter=action.value.toIntOrNull()?:0)
            OfficerCommand.DOCUMENTS->open(OfficerPage.DOCUMENTS)
            OfficerCommand.HISTORY->open(OfficerPage.HISTORY,detail=true)
            OfficerCommand.PROFILE->open(OfficerPage.PROFILE)
            OfficerCommand.OPEN->{val file=data.files.firstOrNull {it.path==action.id}?:return;startActivity(CoordinatorDocumentActivity.intent(this,file.source,file.entry.id).putExtra("officer.document",true).putExtra("officer.document.flow",action.value=="flow"))}
            OfficerCommand.CHAT->startActivity(Intent(this,ChatActivity::class.java).putExtra(ChatActivity.EXTRA_ORG_ID,organizationId).putExtra(ChatActivity.EXTRA_ORG_NAME,data.organization.name).putExtra("organization.officersChat",action.value=="officers"))
            OfficerCommand.EDIT->startActivity(Intent(this,EditStudentProfileActivity::class.java))
            OfficerCommand.SETTINGS->open(OfficerPage.SETTINGS,detail=true)
            OfficerCommand.NOTIFICATIONS->startActivity(Intent(this,StudentDashboardActivity::class.java).putExtra(StudentStandaloneNavigation.DESTINATION,"notifications").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            OfficerCommand.ORGANIZATION->startActivity(Intent(this,StudentDashboardActivity::class.java).putExtra(StudentStandaloneNavigation.DESTINATION,"organization").putExtra("organizationId",organizationId).putExtra("organizationName",data.organization.name).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            OfficerCommand.SWITCH->AccountScreens.switchWorkspace(this,AccountScreens.Workspace.OFFICER,organizationId)
            OfficerCommand.LOGOUT->AccountScreens.confirmSignOut(this){leaving=true;repository.stop(true)}
            OfficerCommand.REVIEW->review(action)
            OfficerCommand.STUDENT,OfficerCommand.RETRY,OfficerCommand.FILTER->Unit
        }
    }
    /** The officer's own assigned review, through the same review_document command the document screen uses; the server checks the assignment. */
    private fun review(action:OfficerAction){
        if(reviewing)return
        val file=workspaceData.files.firstOrNull {it.path==action.id}?:return
        val request=(file.entry.values["reviewing"] as? Map<*,*>)?.get("requestId") as? String?:run {notice("This review request is no longer active.");return}
        if(action.value=="rejected"&&action.extra.isBlank())return
        reviewing=true;notice("Saving your review…")
        val uid=SupabaseAuth.getInstance().currentUser?.uid
        com.example.kayara.data.SupabaseDatabase.getInstance().organizationWorkflow(org.json.JSONObject().put("command","review_document").put("path",file.path)
            .put("requestId",request).put("decision",action.value).put("remarks",action.extra)).addOnSuccessListener {
            reviewing=false;if(isDestroyed||SupabaseAuth.getInstance().currentUser?.uid!=uid)return@addOnSuccessListener
            notice(if(action.value=="reviewed")"Review recorded." else "Changes requested. The President is notified.");repository.retry()
        }.addOnFailureListener {reviewing=false;if(!isDestroyed)notice(it.message?:"Could not save your review. Please try again.")}
    }
    /** A page's fixed decision bar replaces the phone dock while it shows (the tablet rail stays). */
    internal fun suppressDock(on:Boolean){
        val root=findViewById<View>(R.id.rootDashboard)?:return
        val hide=on&&!OfficerWorkspaceNavigation.expanded(root)
        if((root.getTag(R.id.coDockSuppressed)==true)==hide)return
        root.setTag(R.id.coDockSuppressed,hide)
        findViewById<View>(R.id.customBottomNav)?.visibility=if(hide)View.GONE else View.VISIBLE
        StudentFloatingNavigation.update(root)
    }
    private fun studentHome(){startActivity(Intent(this,StudentDashboardActivity::class.java).putExtra(StudentStandaloneNavigation.DESTINATION,"home").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP));finish()}
    private fun notice(text:String)=android.widget.Toast.makeText(this,text,android.widget.Toast.LENGTH_LONG).show()
    @Suppress("DEPRECATION","OVERRIDE_DEPRECATION") override fun startActivityForResult(intent:Intent,requestCode:Int,options:Bundle?){OfficerWorkspaceNavigation.mark(intent,workspaceData.organization?.id.orEmpty(),selected);super.startActivityForResult(intent,requestCode,options)}
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);intent.getStringExtra("organizationId")?.takeIf(String::isNotBlank)?.let {organizationId=it;repository.choose(it)};open(OfficerWorkspaceNavigation.pages.getOrElse(intent.getIntExtra(OfficerWorkspaceNavigation.DESTINATION,0)){OfficerPage.HOME})}
    // Fetch workspace data while the access check runs, instead of after it: the server authorizes every read,
    // nothing shows until access is confirmed, and a refusal clears the data (repository.stop(true)).
    override fun onStart(){super.onStart();if(!leaving)repository.start(organizationId)}
    override fun onStop(){authorized=false;repository.stop();super.onStop()}
    override fun onDestroy(){leaving=true;repository.stop(true);super.onDestroy()}
    override fun onSaveInstanceState(state:Bundle){state.putInt("officer.tab",selected);state.putString("officer.organization",workspaceData.organization?.id?:organizationId);super.onSaveInstanceState(state)}
}
