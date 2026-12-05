package com.example.kayara

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import com.example.kayara.CoordinatorKit as K

internal class CoordinatorWorkspaceFragment : DockPageFragment() {
    companion object {
        fun create(page:CoordinatorPage,id:String="",initialFilter:Int=0)=CoordinatorWorkspaceFragment().apply {
            arguments=Bundle().apply {putString("page",page.name);putString("id",id);putInt("initialFilter",initialFilter)}
        }
    }
    val page get()=arguments?.getString("page")?.let {runCatching {CoordinatorPage.valueOf(it)}.getOrNull()}?:CoordinatorPage.HOME
    private val entity get()=arguments?.getString("id").orEmpty()
    private var filter=0
    private var query=""
    private var oldestFirst=false
    private var remarksDraft:String?=null
    fun remarks()=content?.findViewById<EditText>(R.id.orgWorkspaceRemarks)
    private fun saveRemarks(){remarks()?.let {remarksDraft=it.text.toString()}}
    private var content:LinearLayout?=null
    private var chips:LinearLayout?=null
    private var bar:LinearLayout?=null
    private var searchField:EditText?=null
    private var updateChoices:((CoordinatorData)->Unit)?=null
    private var snapshot=CoordinatorData()
    fun selectFilter(value:Int){filter=value;refresh()}
    private var scroll:NestedScrollView?=null
    private val owner get()=activity as? SuperAdminDashboardActivity
    override fun onCreate(state:Bundle?) {
        super.onCreate(state);remarksDraft=state?.getString("remarks");filter=state?.getInt("filter")?:arguments?.getInt("initialFilter")?:0
        query=state?.getString("query").orEmpty();oldestFirst=state?.getBoolean("oldestFirst")?:false
    }
    override fun onViewCreated(view: View, state: Bundle?) {
        super.onViewCreated(view, state)
        if (state == null && page !in CoordinatorUi.tabPages) TabMotion.enterDetail(view)
    }
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && page !in CoordinatorUi.tabPages) TabMotion.enterDetail(view)
    }
    override fun onCreateView(inflater:LayoutInflater,container:ViewGroup?,state:Bundle?):View {
        val c=inflater.context
        val frame=FrameLayout(c)
        val root=NestedScrollView(c).apply {id=R.id.coordinatorPage;isFillViewport=true;isVerticalScrollBarEnabled=false;clipToPadding=false}
        val column=K.column(c).apply {setPadding(K.dp(c,16),K.dp(c,8),K.dp(c,16),K.dp(c,112))}
        root.addView(column);scroll=root
        frame.addView(root,FrameLayout.LayoutParams(-1,-1))
        // Decision screens put their actions in this fixed bar; the dock hides while it shows.
        bar=LinearLayout(c).apply {orientation=LinearLayout.VERTICAL;visibility=View.GONE}
        frame.addView(bar,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        header(column)
        if(page in setOf(CoordinatorPage.ORGANIZATIONS,CoordinatorPage.REQUESTS,CoordinatorPage.MESSAGES,CoordinatorPage.OFFICERS,CoordinatorPage.DOCUMENTS)) {
            val field=EditText(c).apply {
                id=R.id.coordinatorQuery
                hint=when(page){CoordinatorPage.ORGANIZATIONS->"Search name or code";CoordinatorPage.REQUESTS->"Search organization or applicant";CoordinatorPage.MESSAGES->"Search conversations"
                    CoordinatorPage.OFFICERS->"Search organization or file";else->"Search file, organization or requirement"}
                setSingleLine();minimumHeight=K.dp(c,48)
                setTextColor(c.getColor(R.color.co_ink));setHintTextColor(0xFF6B5B7D.toInt());typeface=androidx.core.content.res.ResourcesCompat.getFont(c,R.font.poppins_regular)
                if(android.os.Build.VERSION.SDK_INT>=26)importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
                setText(query)
                doAfterTextChanged {query=it.toString();refresh()}
            }
            searchField=field
            val box=CoordinatorUi.searchBox(field).apply {background=K.surface(c,CoordinatorSurface.RECESSED,24f);setPadding(K.dp(c,16),0,0,0)}
            K.add(column,box,12)
        }
        val choices=when(page){
            CoordinatorPage.ORGANIZATIONS->listOf("All","Active","For renewal","Inactive")
            CoordinatorPage.REQUESTS->listOf("All","Applications","Renewals","Activities","Memberships")
            CoordinatorPage.OFFICERS->listOf("For review","Approved","History")
            CoordinatorPage.MESSAGES->listOf("All","Organizations","Managers")
            else->emptyList()
        }
        if(choices.isNotEmpty()) {
            chips=K.column(c);column.addView(chips)
            fun drawChoices(data:CoordinatorData) {
                val counts:List<Int> = if(data.failed.isNotEmpty()) emptyList() else when(page){
                    CoordinatorPage.ORGANIZATIONS->if("organizations" in data.ready&&"organizationRenewals" in data.ready)listOf(data.organizations.size,data.organizations.count {data.orgStatus(it)==CoordinatorOrgStatus.ACTIVE},data.organizations.count {data.orgStatus(it)==CoordinatorOrgStatus.RENEWAL},data.organizations.count {data.orgStatus(it)==CoordinatorOrgStatus.INACTIVE}) else emptyList()
                    CoordinatorPage.REQUESTS->if(listOf("adminApplications","organizationRenewals","events","memberships").all {it in data.ready})listOf(data.pendingApplications.size+data.pendingRenewals.size+data.activityRequests.size+data.pendingMemberships.size,data.pendingApplications.size,data.pendingRenewals.size,data.activityRequests.size,data.pendingMemberships.size) else emptyList()
                    CoordinatorPage.OFFICERS->if("organizationDocuments" in data.ready)listOf(data.officerFiles().count {CoordinatorModel.pending(it.status)},data.officerFiles().count {it.status=="approved"},data.officerFiles().count {!CoordinatorModel.pending(it.status)&&it.status!="approved"}) else emptyList()
                    else->emptyList()
                }
                chips?.removeAllViews()
                K.chips(chips!!,choices.mapIndexed {i,label->label to counts.getOrNull(i)},filter){filter=it;refresh()}
            }
            updateChoices=::drawChoices;drawChoices(snapshot)
        }
        content=K.column(c).apply {id=R.id.coordinatorBody};column.addView(content);refresh();return frame
    }
    private fun header(column:LinearLayout) {
        val c=column.context
        val back:(()->Unit)?=if(page in setOf(CoordinatorPage.MEMBERSHIP,CoordinatorPage.ORGANIZATION,CoordinatorPage.DOCUMENTS,CoordinatorPage.MESSAGES,CoordinatorPage.OFFICERS,CoordinatorPage.SETTINGS))
            ({requireActivity().onBackPressedDispatcher.onBackPressed()}) else null
        // Unread count on the bell (shared NotificationFeeds; same list as Notifications).
        fun bell()=K.iconButton(c,R.drawable.co_ic_bell,"Notifications"){perform(CoordinatorAction(CoordinatorCommand.NOTIFICATIONS))}
            .also {b->com.example.kayara.auth.SupabaseAuth.getInstance().currentUser?.uid?.let {NotificationBell.install(b,NotificationScope.Coordinator(it))}}
        when(page) {
            CoordinatorPage.HOME->{
                val brand=K.hRow(c)
                brand.addView(ImageView(c).apply {setImageResource(R.drawable.univia_logo);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(K.dp(c,38),K.dp(c,38)))
                brand.addView(K.column(c).apply {
                    addView(K.text(c,"Univia",19f,2,c.getColor(R.color.co_deep)).apply {ViewCompat.setAccessibilityHeading(this,true)})
                    val sub=K.secondary(c,"Coordinator workspace",11f)
                    addView(sub,LinearLayout.LayoutParams(-2,-2).apply {topMargin=K.dp(c,2)})
                    WorkspaceRoleSwitcher.install(sub,requireActivity(),AccountScreens.Workspace.COORDINATOR)
                },LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,10)})
                brand.addView(bell())
                // Profile is a dock tab, so the top bar carries only notifications (user request 2026-11-14).
                K.add(column,brand,16)
            }
            // Students request new organizations; the Coordinator approves them in Requests (no create action here).
            CoordinatorPage.ORGANIZATIONS->K.header(column,"Organizations","Manage, review and monitor campus organizations.",actions=listOf(bell()))
            CoordinatorPage.REQUESTS->K.header(column,"Requests","Review and act on organization, membership and activity requests.",actions=listOf(bell()))
            CoordinatorPage.REPORTS->K.header(column,"Reports","Monitor organizations, submissions and renewal status.",actions=listOf(bell())) // same bell as every tab
            CoordinatorPage.PROFILE->AccountScreens.header(column,{perform(CoordinatorAction(CoordinatorCommand.PROFILE_EDITOR))},{requireActivity().onBackPressedDispatcher.onBackPressed()})
            CoordinatorPage.ORGANIZATION->K.header(column,"Organization",back=back,actions=listOf(K.iconButton(c,R.drawable.co_ic_more,"More actions",raised=false){menu()}))
            CoordinatorPage.MEMBERSHIP->K.header(column,"Membership decision",back=back)
            CoordinatorPage.OFFICERS->K.header(column,"Officer documents","Review uploaded officer lists. An assigned position alone is not a submission.",back)
            CoordinatorPage.MESSAGES->K.header(column,"Messages","Communicate with organization managers and officers.",back)
            CoordinatorPage.DOCUMENTS->K.header(column,"Documents","Preview submissions, check signatures and export signed copies.",back)
            CoordinatorPage.SETTINGS->K.header(column,"Settings",back=back)
        }
    }
    /** Organization details ⋯: the same management tools as the Management section, one tap from the header. */
    private fun menu() {
        val c=context?:return
        val name=snapshot.organization(entity)?.name?:"Organization"
        K.menuSheet(c,name,listOf(
            Triple(R.drawable.co_ic_shield,"Manage President access"){perform(CoordinatorAction(CoordinatorCommand.MANAGE_ACCESS,entity))},
            Triple(R.drawable.co_ic_sliders,"Organization profile"){perform(CoordinatorAction(CoordinatorCommand.ORGANIZATION_TOOLS,entity))},
            Triple(R.drawable.co_ic_message,"Officers & management chat"){perform(CoordinatorAction(CoordinatorCommand.MESSAGES,entity,"officers"))},
            Triple(R.drawable.co_ic_folder,"Organization folders"){perform(CoordinatorAction(CoordinatorCommand.LEGACY_DOCUMENTS,entity))}))
    }
    fun refresh(data:CoordinatorData=owner?.workspaceData?:snapshot) {
        snapshot=data
        val body=content?:return
        updateChoices?.invoke(data)
        val focused=body.findFocus() as? EditText
        val focusId=focused?.id;val selection=focused?.selectionStart?:0
        saveRemarks()
        CoordinatorScreens.render(body,page,data,entity,filter,query,::perform,oldestFirst,bar)
        remarksDraft?.let {remarks()?.setText(it)}
        focusId?.let {id->body.findViewById<EditText>(id)?.apply {requestFocus();setSelection(selection.coerceIn(0,length()))}}
        syncDock()
    }
    // Profile and Settings open full screen (user request 2026-11-18), like a page with a decision bar.
    private fun syncDock(){if(isResumed&&!isHidden)owner?.suppressDock(bar?.visibility==View.VISIBLE||page==CoordinatorPage.PROFILE||page==CoordinatorPage.SETTINGS)}
    private fun perform(action:CoordinatorAction) {
        when(action.command) {
            CoordinatorCommand.FILTER->{filter=action.value.toIntOrNull()?:0;refresh()}
            CoordinatorCommand.SORT->{oldestFirst=!oldestFirst;refresh()}
            CoordinatorCommand.RESET_FILTERS->{filter=0;query="";searchField?.setText("");refresh()}
            else->owner?.perform(action)
        }
    }
    override fun onResume() {super.onResume();refresh();owner?.updateCoordinatorChrome(page.tab);syncDock()}
    override fun onPause() {owner?.suppressDock(false);super.onPause()}
    override fun onSaveInstanceState(state:Bundle) {saveRemarks();state.putString("remarks",remarksDraft);state.putInt("filter",filter);state.putString("query",query);state.putBoolean("oldestFirst",oldestFirst);super.onSaveInstanceState(state)}
    override fun onDestroyView() {saveRemarks();content=null;chips=null;bar=null;searchField=null;updateChoices=null;scroll=null;super.onDestroyView()}
}
