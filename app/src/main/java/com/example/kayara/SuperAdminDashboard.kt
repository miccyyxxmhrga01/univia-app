package com.example.kayara

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.fragment.app.Fragment
import com.example.kayara.auth.SupabaseAuth

/** Existing login destination; server-confirmed Coordinator access gates this workspace. */
class SuperAdminDashboardActivity : AppCompatActivity(), PageSkeletons.Source {
    private val repository=CoordinatorRepository { data ->
        findViewById<CoordinatorBadgeIcon>(R.id.coIconRequests)?.apply {
            count=if(setOf("adminApplications","organizationRenewals","events","memberships").all {it in data.ready&&it !in data.failed}) data.pendingApplications.size+data.pendingRenewals.size+data.activityRequests.size+data.pendingMemberships.size else 0
            contentDescription=if(count>0)"Requests, $count pending" else "Requests"
        }
        supportFragmentManager.fragments.filterIsInstance<CoordinatorWorkspaceFragment>().filter {it.isVisible}.forEach {it.refresh()}
    }
    internal val workspaceData get()=repository.data
    private var reviewingMembership=false
    private var authorized=false
    private var selected=0
    private var exportText=""
    private val exportReport=registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if(uri!=null)com.example.kayara.data.SupabaseDatabase.getInstance().accountAccess().addOnSuccessListener(this) {access->
            if(access.coordinator)runCatching {contentResolver.openOutputStream(uri)?.use {it.write(exportText.toByteArray(Charsets.UTF_8))}?:error("No output stream")}
                .onFailure {notice("Could not save the report. Please try again.")}
            else notice("Coordinator access is required to export.")
        }.addOnFailureListener(this) {notice("Could not confirm access. Please try again.")}
    }
    override fun onCreate(saved:Bundle?) {
        // After a restart, reopen the tab and pages this Coordinator left (see SessionRestore).
        val state=SessionRestore.state(this,saved)
        super.onCreate(state)
        setContentView(R.layout.activity_super_admin_dashboard)
        window.statusBarColor=getColor(R.color.page_background);window.navigationBarColor=getColor(R.color.page_background) // white pages (2026-11-19)
        WindowCompat.getInsetsController(window,window.decorView).apply {isAppearanceLightStatusBars=true;isAppearanceLightNavigationBars=true}
        findViewById<View>(R.id.rootDashboard).background=StudentBackdropDrawable(resources,true)
        UniviaInsets.apply(this);StudentFloatingNavigation.install(findViewById(R.id.rootDashboard))
        AccountAccessGuard.attach(this) {access ->
            authorized=access.coordinator
            if(authorized)repository.start() else repository.stop(true)
            authorized
        }
        CoordinatorUi.tabIds.zip(CoordinatorUi.tabPages).forEach {(id,page)->findViewById<View>(id).setOnClickListener {if(authorized)open(page)}}
        supportFragmentManager.addOnBackStackChangedListener {syncNavigation()}
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){
            override fun handleOnBackPressed() {
                if(supportFragmentManager.backStackEntryCount>0)supportFragmentManager.popBackStack()
                else if(selected!=0)open(CoordinatorPage.HOME)
                else {isEnabled=false;onBackPressedDispatcher.onBackPressed();isEnabled=true}
            }
        })
        selected=state?.getInt("coordinator.tab")?:0
        exportText=state?.getString("coordinator.export").orEmpty()
        if(state==null)open(CoordinatorUi.tabPages.getOrElse(selected){CoordinatorPage.HOME}) else syncNavigation()
    }
    private fun visible()=supportFragmentManager.fragments.lastOrNull {it.id==R.id.fragmentContainer&&it.isAdded&&!it.isHidden}
    /** The access cover draws the outline of the page that is open (Profile, Reports, Requests…), not always Home. */
    override fun loadingSkeleton()=when(val f=visible()){is CoordinatorWorkspaceFragment->PageSkeletons.coordinator(f.page);null->PageSkeletons.coordinator(CoordinatorUi.tabPages.getOrElse(selected){CoordinatorPage.HOME});else->PageSkeletons.Spec(PageSkeletons.Kind.LIST)}
    private fun open(page:CoordinatorPage,id:String="",filter:Int?=null,detail:Boolean=false) {
        if(supportFragmentManager.isStateSaved)return
        if(!detail)supportFragmentManager.popBackStackImmediate(null,androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
        val tag=if(detail)"coordinator.detail:${page.name}:$id" else "coordinator.tab:${page.name}"
        val fragment=if(detail)CoordinatorWorkspaceFragment.create(page,id,filter?:0) else supportFragmentManager.findFragmentByTag(tag)?:CoordinatorWorkspaceFragment.create(page,id,filter?:0)
        if(filter!=null)(fragment as? CoordinatorWorkspaceFragment)?.selectFilter(filter)
        if(!detail&&visible()===fragment)return
        val transaction=supportFragmentManager.beginTransaction().setReorderingAllowed(true)
        val outgoing = visible() as? CoordinatorWorkspaceFragment
        if (!detail && outgoing != null) {
            val tabs = CoordinatorUi.tabPages
            TabMotion.configure(transaction, outgoing.view, tabs.indexOf(outgoing.page), tabs.indexOf(page))
        }
        supportFragmentManager.fragments.filter {it.id==R.id.fragmentContainer&&it.isAdded&&!it.isHidden&&it!==fragment}.forEach {transaction.hide(it).setMaxLifecycle(it,androidx.lifecycle.Lifecycle.State.STARTED)}
        if(fragment.isAdded)transaction.show(fragment) else transaction.add(R.id.fragmentContainer,fragment,tag)
        transaction.setMaxLifecycle(fragment,androidx.lifecycle.Lifecycle.State.RESUMED)
        if(detail)transaction.addToBackStack(tag)
        transaction.commit();if(page.tab>=0)selected=page.tab
        updateCoordinatorChrome(page.tab)
    }
    private fun legacy(fragment:Fragment) {
        if(supportFragmentManager.isStateSaved)return
        supportFragmentManager.beginTransaction().replace(R.id.fragmentContainer,fragment).addToBackStack("coordinator.tool").commit()
    }
    /** A decision screen's fixed action bar replaces the phone dock while it shows; the tablet rail stays. */
    internal fun suppressDock(on:Boolean) {
        val root=findViewById<View>(R.id.rootDashboard)?:return
        val rail=findViewById<android.widget.LinearLayout>(R.id.navItemsContainer)?.orientation==android.widget.LinearLayout.VERTICAL
        val hide=on&&!rail
        if((root.getTag(R.id.coDockSuppressed)==true)==hide)return
        root.setTag(R.id.coDockSuppressed,hide)
        findViewById<View>(R.id.customBottomNav)?.visibility=if(hide)View.GONE else View.VISIBLE
        StudentFloatingNavigation.update(root)
    }
    internal fun updateCoordinatorChrome(position:Int) {
        if(position in CoordinatorUi.tabPages.indices)selected=position
        CoordinatorUi.selectNav(findViewById(R.id.rootDashboard),position)
    }
    // Legacy tools are not dock destinations: no tab is shown selected while one is open.
    private fun syncNavigation() {val f=visible();updateCoordinatorChrome(when(f){is CoordinatorWorkspaceFragment->f.page.tab.takeIf {it>=0}?:selected;null->selected;else->-1})}
    internal fun perform(action:CoordinatorAction) {
        if(!authorized)return
        val id=action.id
        when(action.command) {
            CoordinatorCommand.HOME->open(CoordinatorPage.HOME)
            CoordinatorCommand.ORGANIZATIONS->open(CoordinatorPage.ORGANIZATIONS)
            CoordinatorCommand.REQUESTS->open(CoordinatorPage.REQUESTS,filter=when(action.value){"application"->1;"renewal"->2;"activity"->3;"membership"->4;else->0})
            CoordinatorCommand.REPORTS->open(CoordinatorPage.REPORTS)
            CoordinatorCommand.PROFILE->open(CoordinatorPage.PROFILE)
            CoordinatorCommand.ORGANIZATION->open(CoordinatorPage.ORGANIZATION,id,detail=true)
            CoordinatorCommand.OFFICERS->open(CoordinatorPage.OFFICERS,detail=true)
            CoordinatorCommand.DOCUMENTS->open(CoordinatorPage.DOCUMENTS,id,detail=true)
            CoordinatorCommand.SETTINGS->open(CoordinatorPage.SETTINGS,detail=true)
            CoordinatorCommand.NOTIFICATIONS->legacy(NotificationsFragment())
            CoordinatorCommand.MEMBERSHIP->open(CoordinatorPage.MEMBERSHIP,id,detail=true)
            CoordinatorCommand.REVIEW_MEMBERSHIP->{
                if(reviewingMembership)return
                val field=(visible() as? CoordinatorWorkspaceFragment)?.remarks()
                val remarks=field?.text?.toString()?.trim().orEmpty()
                if(action.value!="approved"&&remarks.isBlank()){field?.error="Include a reason or requested corrections.";field?.requestFocus();return}
                val applicant=workspaceData.pendingMemberships.firstOrNull {it.id==id}?.text("fullName").orEmpty()
                DecisionConfirmation.show(this,DecisionConfirmation.kind(action.value),applicant,remarks){
                        reviewingMembership=true
                        com.example.kayara.data.SupabaseDatabase.getInstance().organizationWorkflow(org.json.JSONObject().put("command","review_application").put("membershipId",id).put("decision",action.value).put("remarks",remarks))
                            .addOnSuccessListener(this){notice("Membership decision saved.");repository.retry()}
                            .addOnFailureListener(this){notice("The decision wasn't saved. Check your connection and try again — your remarks are still here.")}
                            .addOnCompleteListener {reviewingMembership=false}
                    }
            }
            CoordinatorCommand.APPLICATION->legacy(SuperAdminApplicationReviewFragment.newInstance(id))
            CoordinatorCommand.RENEWAL->startActivity(Intent(this,RenewalReviewActivity::class.java).putExtra("renewalId",id))
            CoordinatorCommand.EVENTS->startActivity(Intent(this,EventsActivity::class.java).putExtra("organizationId",id).putExtra("organizationName",action.value))
            CoordinatorCommand.MANAGE_ACCESS->startActivity(Intent(this,ManageAdminsActivity::class.java).apply {if(id.isNotBlank())putExtra("organizationId",id)})
            CoordinatorCommand.FORMS->startActivity(FormsActivity.campus(this))
            // The same Edit profile page as every other role (name, contact number and photo for the Coordinator).
            CoordinatorCommand.PROFILE_EDITOR->startActivity(Intent(this,StudentProfilePageActivity::class.java).putExtra(StudentProfilePageActivity.PAGE,StudentProfilePage.EDIT.name))
            CoordinatorCommand.ANNOUNCEMENTS->legacy(DashboardFragment())
            CoordinatorCommand.ORGANIZATION_TOOLS->legacy(OrganizationProfileFragment().apply {arguments=Bundle().apply {putString("organizationId",id);putString("organizationName",workspaceData.organization(id)?.name.orEmpty())}})
            CoordinatorCommand.LEGACY_DOCUMENTS-> {
                if(id.isBlank())legacy(DocumentsFragment())
                else legacy(RequirementsFragment.newInstance(id,viewOnly=true,canDelete=true))
            }
            CoordinatorCommand.MESSAGES->when {
                action.value=="managers"->openAdminsGroupChat(this,true)
                id.isNotBlank()->startActivity(Intent(this,ChatActivity::class.java).putExtra(ChatActivity.EXTRA_ORG_ID,id).putExtra(ChatActivity.EXTRA_ORG_NAME,if(action.value=="officers")workspaceData.organization(id)?.name.orEmpty() else action.value).putExtra(ChatActivity.EXTRA_AS_SUPER_ADMIN,true).putExtra("organization.officersChat",action.value=="officers"))
                else->{repository.loadChatPreviews();open(CoordinatorPage.MESSAGES,detail=true)}
            }
            CoordinatorCommand.FILE->if(action.value=="attachment"){
                when {
                    id.startsWith("storage://univia-documents/")->PrivateFiles.open(this,id.removePrefix("storage://univia-documents/"))
                    id.startsWith("https://")->runCatching {startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(id)))}.onFailure {notice("No application can open this attachment.")}
                    else->notice("No secure attachment link is available.")
                }
            } else startActivity(CoordinatorDocumentActivity.intent(this,action.value,id))
            CoordinatorCommand.STUDENT_PROFILE->if(id.isNotBlank())legacy(ProfileFragment.newInstance(id,true))
            CoordinatorCommand.EXPORT-> {
                if(!setOf("organizations","memberships").all {it in workspaceData.ready && it !in workspaceData.failed}){notice("Load the organization data before exporting.");return}
                exportText=CoordinatorModel.csv(workspaceData);exportReport.launch("UNIVIA-organizations.csv")
            }
            CoordinatorCommand.SECURITY->CoordinatorKit.infoSheet(this,"Signature & security",
                "Open a submitted PDF in Documents to review required signers, record your requested signature, or export a signed copy. Account signatures are authenticated application attestations. Review decisions are saved separately.",
                "Open documents" to {open(CoordinatorPage.DOCUMENTS,detail=true)})
            CoordinatorCommand.FILTER,CoordinatorCommand.SORT,CoordinatorCommand.RESET_FILTERS->Unit
            CoordinatorCommand.LOGOUT->AccountScreens.confirmSignOut(this){repository.stop(true)}
            CoordinatorCommand.PLATFORM_NOTIFICATIONS->AccountScreens.notificationSettings(this)
            CoordinatorCommand.RETRY->repository.retry()
            // Organizations come from approved student requests; the Coordinator no longer creates them directly.
            CoordinatorCommand.REGISTER->open(CoordinatorPage.REQUESTS,filter=1)
        }
    }
    private fun notice(message:String)=android.widget.Toast.makeText(this,message,android.widget.Toast.LENGTH_LONG).show()
    @Suppress("DEPRECATION","OVERRIDE_DEPRECATION")
    override fun startActivityForResult(intent:Intent,requestCode:Int,options:Bundle?) {CoordinatorNavigation.mark(intent,selected);super.startActivityForResult(intent,requestCode,options)}
    override fun onNewIntent(intent:Intent) {super.onNewIntent(intent);setIntent(intent);val tab=intent.getIntExtra(CoordinatorNavigation.DESTINATION,-1);if(tab in CoordinatorUi.tabPages.indices)open(CoordinatorUi.tabPages[tab])}
    // Fetch workspace data while the access check runs, instead of after it: the server authorizes every read,
    // nothing shows until access is confirmed, and a refusal clears the data (repository.stop(true)).
    override fun onStart(){super.onStart();repository.start()}
    override fun onStop(){authorized=false;repository.stop();super.onStop()}
    override fun onSaveInstanceState(state:Bundle){state.putInt("coordinator.tab",selected);state.putString("coordinator.export",exportText);super.onSaveInstanceState(state)}
    override fun onDestroy(){repository.stop(true);super.onDestroy()}
}
