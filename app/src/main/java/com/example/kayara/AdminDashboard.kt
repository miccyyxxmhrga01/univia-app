package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import org.json.JSONObject

/** Existing manager destination; current server assignment gates the organization workspace. */
class AdminDashboardActivity:AppCompatActivity(),PageSkeletons.Source {
    internal var organizationId="";private set
    internal val workspaceData get()=repository.data
    private var authorized=false
    private var busy=false
    private var selected=0
    private val repository=OrganizationWorkspaceRepository {data->
        supportFragmentManager.fragments.filterIsInstance<OrganizationWorkspaceFragment>().filter {it.isVisible}.forEach {it.refresh(data)}
    }
    override fun onCreate(saved:Bundle?){
        val state=SessionRestore.state(this,saved) // Restores the President's tab and pages after a restart.
        super.onCreate(state);setContentView(R.layout.activity_admin_dashboard)
        organizationId=intent.getStringExtra("organizationId").orEmpty().trim()
        if(organizationId.isBlank()){notice("Choose an organization to manage.");finish();return}
        // Glass redesign: a lavender aura with soft brand lights shows through the frosted President panels.
        findViewById<View>(R.id.rootDashboard).background=UniviaGlass.AuraDrawable(resources)
        UniviaInsets.apply(this);StudentFloatingNavigation.install(findViewById(R.id.rootDashboard))
        AccountAccessGuard.attach(this){access->authorized=access.organizations.any {it.id==organizationId};if(authorized)repository.start(organizationId) else repository.stop(true);authorized}
        OrganizationWorkspaceNavigation.ids.zip(OrganizationWorkspaceNavigation.pages).forEach {(id,page)->findViewById<View>(id).setOnClickListener {if(authorized)open(page)}}
        selected=state?.getInt("manager.tab")?:0
        // Legacy tools (notifications, posts, members…) are not dock destinations: clear the
        // selection while one is open; it returns when Back pops back to a workspace page.
        supportFragmentManager.addOnBackStackChangedListener {val f=current();updateWorkspaceNavigation(when(f){is OrganizationWorkspaceFragment->f.page.tab.takeIf {it>=0}?:selected;null->selected;else->-1})}
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){override fun handleOnBackPressed(){
            if(supportFragmentManager.backStackEntryCount>0)supportFragmentManager.popBackStack()
            else if(selected!=0)open(OrganizationPage.HOME)
            else {isEnabled=false;onBackPressedDispatcher.onBackPressed();isEnabled=true}
        }})
        if(state==null)open(OrganizationPage.HOME) else updateWorkspaceNavigation(selected)
    }
    private fun current()=supportFragmentManager.fragments.lastOrNull {it.id==R.id.fragmentContainer&&it.isAdded&&!it.isHidden}
    /** The access cover draws the outline of the open page (Documents, Officers, Messages…), not always Home. */
    override fun loadingSkeleton()=when(val f=current()){is OrganizationWorkspaceFragment->PageSkeletons.president(f.page);null->PageSkeletons.president(OrganizationWorkspaceNavigation.pages.getOrElse(selected){OrganizationPage.HOME});else->PageSkeletons.Spec(PageSkeletons.Kind.LIST)}
    private fun open(page:OrganizationPage,id:String="",detail:Boolean=false){
        if(supportFragmentManager.isStateSaved)return
        if(!detail)supportFragmentManager.popBackStackImmediate(null,androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
        val tag=if(detail)"manager.detail:${page.name}:$id" else "manager.tab:${page.name}"
        val fragment=if(detail)OrganizationWorkspaceFragment.create(page,id) else supportFragmentManager.findFragmentByTag(tag)?:OrganizationWorkspaceFragment.create(page,id)
        if(current()===fragment)return
        val transaction=supportFragmentManager.beginTransaction().setReorderingAllowed(true)
        val outgoing = current() as? OrganizationWorkspaceFragment
        if (!detail && outgoing != null) {
            val tabs = OrganizationWorkspaceNavigation.pages
            TabMotion.configure(transaction, outgoing.view, tabs.indexOf(outgoing.page), tabs.indexOf(page))
        }
        supportFragmentManager.fragments.filter {it.id==R.id.fragmentContainer&&it.isAdded&&!it.isHidden&&it!==fragment}.forEach {transaction.hide(it).setMaxLifecycle(it,androidx.lifecycle.Lifecycle.State.STARTED)}
        if(fragment.isAdded)transaction.show(fragment) else transaction.add(R.id.fragmentContainer,fragment,tag)
        transaction.setMaxLifecycle(fragment,androidx.lifecycle.Lifecycle.State.RESUMED)
        if(detail)transaction.addToBackStack(tag)
        transaction.commit();updateWorkspaceNavigation(page.tab)
    }
    private fun legacy(fragment:Fragment){
        if(supportFragmentManager.isStateSaved)return
        val tx = supportFragmentManager.beginTransaction().setReorderingAllowed(true)
        supportFragmentManager.fragments.filter { it.id == R.id.fragmentContainer && it.isAdded && !it.isHidden }.forEach { tx.hide(it) }
        tx.add(R.id.fragmentContainer, fragment)
            .setTransition(androidx.fragment.app.FragmentTransaction.TRANSIT_FRAGMENT_OPEN)
            .addToBackStack("manager.tool")
            .commit()
    }
    @Suppress("DEPRECATION")
    private fun launchPage(intent: Intent) {
        startActivity(intent)
        if (StudentPremiumUi.motionEnabled(this)) {
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
    }
    internal fun updateWorkspaceNavigation(tab:Int){if(tab>=0)selected=tab;OrganizationWorkspaceNavigation.select(findViewById(R.id.rootDashboard),tab)}
    /** A page's fixed decision bar replaces the phone dock while it shows (the tablet rail stays). */
    internal fun suppressDock(on:Boolean){
        val root=findViewById<View>(R.id.rootDashboard)?:return
        val rail=findViewById<android.widget.LinearLayout>(R.id.navItemsContainer)?.orientation==android.widget.LinearLayout.VERTICAL
        val hide=on&&!rail
        if((root.getTag(R.id.coDockSuppressed)==true)==hide)return
        root.setTag(R.id.coDockSuppressed,hide)
        findViewById<View>(R.id.customBottomNav)?.visibility=if(hide)View.GONE else View.VISIBLE
        StudentFloatingNavigation.update(root)
    }
    fun openMembersTab(filter:String="pending"){if(authorized)open(OrganizationPage.APPLICATIONS)}
    internal fun perform(action:OrganizationAction){
        if(!authorized||busy)return
        val id=action.id;val d=workspaceData
        when(action.command){
            OrganizationCommand.APPLICATION->if(action.value=="tab")open(OrganizationPage.APPLICATIONS) else open(OrganizationPage.APPLICATION,id,true)
            OrganizationCommand.DOCUMENT->when{
                action.value=="tab"->open(OrganizationPage.DOCUMENTS)
                action.value=="attachment"->PrivateFiles.open(this,id)
                '/' in id->{val source=id.substringBefore('/');if(source in setOf("organizationDocuments","renewalRequirements"))startActivity(CoordinatorDocumentActivity.intent(this,source,id.substringAfter('/')))}
            }
            OrganizationCommand.ASSIGN->{val active=current() as? OrganizationWorkspaceFragment;if(active?.page==OrganizationPage.ASSIGN&&id.isNotBlank())active.selectMember(id) else open(OrganizationPage.ASSIGN,id,true)}
            OrganizationCommand.RENEWAL->if(action.value=="submit")launchPage(Intent(this,RenewalRequestActivity::class.java).putExtra("organizationId",organizationId).putExtra("organizationName",d.organization?.name.orEmpty())) else open(OrganizationPage.RENEWAL,detail=true)
            OrganizationCommand.PROFILE->open(OrganizationPage.PROFILE,detail=true)
            OrganizationCommand.SETTINGS->open(OrganizationPage.SETTINGS,detail=true)
            OrganizationCommand.STUDENT->{startActivity(Intent(this,StudentDashboardActivity::class.java).putExtra(StudentStandaloneNavigation.DESTINATION,"home").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP));finish()}
            OrganizationCommand.MEMBERS->legacy(MembersFragment.newInstance(organizationId))
            OrganizationCommand.UPLOADS->legacy(RequirementsFragment.newInstance(organizationId))
            OrganizationCommand.POSTS->launchPage(Intent(this, OrganizationPostsActivity::class.java).putExtra("organizationId", organizationId))
            OrganizationCommand.EVENTS->launchPage(Intent(this,EventsActivity::class.java).putExtra("organizationId",organizationId).putExtra("organizationName",d.organization?.name.orEmpty()))
            OrganizationCommand.CHAT->startActivity(Intent(this,ChatActivity::class.java).putExtra(ChatActivity.EXTRA_ORG_ID,organizationId).putExtra(ChatActivity.EXTRA_ORG_NAME,d.organization?.name.orEmpty()).putExtra(ChatActivity.EXTRA_AS_ADMIN,true).putExtra("organization.officersChat",action.value=="officers"))
            OrganizationCommand.MANAGER_CHAT->openAdminsGroupChat(this,false)
            OrganizationCommand.EDIT_PROFILE->startActivity(Intent(this,EditStudentProfileActivity::class.java))
            OrganizationCommand.ORGANIZATION_PROFILE->legacy(OrganizationProfileFragment.newInstance(organizationId,d.organization?.name.orEmpty()))
            OrganizationCommand.SWITCH->AccountScreens.switchWorkspace(this,AccountScreens.Workspace.PRESIDENT,organizationId)
            OrganizationCommand.NOTIFICATIONS->legacy(AdminNotificationsFragment.newInstance(organizationId))
            OrganizationCommand.RETRY->repository.retry(organizationId)
            OrganizationCommand.NOTIFICATION_SETTINGS->AccountScreens.notificationSettings(this)
            OrganizationCommand.LOGOUT->AccountScreens.confirmSignOut(this){repository.stop(true)}
            OrganizationCommand.APPROVE,OrganizationCommand.REJECT,OrganizationCommand.REVISION,OrganizationCommand.MESSAGE_APPLICANT->{
                val remarks=(current() as? OrganizationWorkspaceFragment)?.form(R.id.orgWorkspaceRemarks)?.text?.toString().orEmpty().trim()
                if(action.command!=OrganizationCommand.APPROVE&&remarks.isBlank()){(current() as? OrganizationWorkspaceFragment)?.form(R.id.orgWorkspaceRemarks)?.error="Add a reason or message.";return}
                val decision=when(action.command){OrganizationCommand.APPROVE->"approved";OrganizationCommand.REJECT->"rejected";else->"revision"}
                val body=JSONObject().put("command",if(action.command==OrganizationCommand.MESSAGE_APPLICANT)"message_applicant" else "review_application").put("membershipId",id).put("remarks",remarks).put("decision",decision)
                if(action.command==OrganizationCommand.APPROVE){
                    val applicant=d.members.firstOrNull {it.id==id}?.text("fullName").orEmpty()
                    DecisionConfirmation.show(this,DecisionConfirmation.Kind.APPROVE,applicant,remarks){save(body)}
                } else {
                    save(body)
                }
            }
            OrganizationCommand.SAVE_OFFICER,OrganizationCommand.REMOVE_OFFICER->{
                val fragment=current() as? OrganizationWorkspaceFragment?:return
                val position=if(action.command==OrganizationCommand.REMOVE_OFFICER)"" else fragment.form(R.id.orgWorkspacePosition)?.text?.toString().orEmpty().trim()
                val term=OrganizationWorkspaceData.normalizedTerm(fragment.form(R.id.orgWorkspaceTerm)?.text?.toString().orEmpty())
                if(action.command==OrganizationCommand.SAVE_OFFICER&&(position.isBlank()||position.length>80)){fragment.form(R.id.orgWorkspacePosition)?.error="Enter an officer position (up to 80 characters).";return}
                if(position.isNotBlank()&&!OrganizationWorkspaceData.validTerm(term)){fragment.form(R.id.orgWorkspaceTerm)?.error="Enter an academic year such as 2026-2027.";return}
                // Single-holder positions (approved redesign): one current officer each; representatives and committee members may repeat.
                val holder=OfficerPositions.holder(d,position,id)
                if(holder!=null){fragment.form(R.id.orgWorkspacePosition)?.error="${holder.text("fullName").ifBlank {"Another member"}} already holds this position. End their term first.";return}
                AlertDialog.Builder(this).setTitle(if(position.isBlank())"Remove this officer position?" else "Assign $position?")
                    .setMessage("This changes the member's officer position for this organization. Manager permissions are unchanged.").setNegativeButton("Cancel",null)
                    .setPositiveButton("Confirm"){_,_->save(JSONObject().put("command","assign_officer").put("membershipId",id).put("position",position).put("term",term))}.show()
            }
            OrganizationCommand.ARCHIVE,OrganizationCommand.FILTER->Unit
            OrganizationCommand.TAB->OrganizationWorkspaceNavigation.pages.getOrNull(action.value.toIntOrNull()?:-1)?.let {open(it)}
            OrganizationCommand.FORMS->launchPage(FormsActivity.organization(this,organizationId,d.organization?.name.orEmpty()))
            OrganizationCommand.CAMPUS_FORMS->launchPage(FormsActivity.campus(this,reference=true))
        }
    }
    private fun save(body:JSONObject){
        if(busy||!authorized)return;busy=true
        val uid=SupabaseAuth.getInstance().currentUser?.uid
        notice("Saving changes…")
        SupabaseDatabase.getInstance().organizationWorkflow(body.put("organizationId",organizationId)).addOnSuccessListener {
            busy=false;if(isDestroyed||SupabaseAuth.getInstance().currentUser?.uid!=uid)return@addOnSuccessListener
            notice("Saved successfully.");if(authorized)repository.retry(organizationId)
        }.addOnFailureListener {busy=false;if(!isDestroyed&&SupabaseAuth.getInstance().currentUser?.uid==uid)notice(it.message?:"Could not save. Please try again.")}
    }
    private fun notice(message:String)=android.widget.Toast.makeText(this,message,android.widget.Toast.LENGTH_LONG).show()
    @Suppress("DEPRECATION","OVERRIDE_DEPRECATION") override fun startActivityForResult(intent:Intent,requestCode:Int,options:Bundle?){OrganizationWorkspaceNavigation.mark(intent,organizationId,selected);super.startActivityForResult(intent,requestCode,options)}
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent);setIntent(intent)
        val nextOrg=intent.getStringExtra("organizationId").orEmpty()
        if(nextOrg.isNotBlank()&&nextOrg!=organizationId){startActivity(Intent(this,AdminDashboardActivity::class.java).putExtras(intent));finish();return}
        val tab=intent.getIntExtra(OrganizationWorkspaceNavigation.DESTINATION,0);open(OrganizationWorkspaceNavigation.pages.getOrElse(tab){OrganizationPage.HOME})
    }
    // Fetch workspace data while the access check runs, instead of after it: the server authorizes every read,
    // nothing shows until access is confirmed, and a refusal clears the data (repository.stop(true)).
    override fun onStart(){super.onStart();if(organizationId.isNotBlank())repository.start(organizationId)}
    override fun onStop(){authorized=false;repository.stop();super.onStop()}
    override fun onDestroy(){repository.stop(true);super.onDestroy()}
    override fun onSaveInstanceState(state:Bundle){state.putInt("manager.tab",selected);super.onSaveInstanceState(state)}
}
