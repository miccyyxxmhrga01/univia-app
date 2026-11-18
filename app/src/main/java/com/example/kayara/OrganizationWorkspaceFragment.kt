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
import androidx.fragment.app.Fragment
import com.example.kayara.CoordinatorKit as K

/** President workspace page in the approved redesign; every action still reaches AdminDashboardActivity.perform. */
internal class OrganizationWorkspaceFragment:Fragment() {
    companion object {fun create(page:OrganizationPage,id:String="")=OrganizationWorkspaceFragment().apply {arguments=Bundle().apply {putString("page",page.name);putString("entity",id)}}}
    val page get()=OrganizationPage.valueOf(arguments?.getString("page")?:OrganizationPage.HOME.name)
    private var entity="";private var filter=0;private var query=""
    private var body:LinearLayout?=null
    private var bar:LinearLayout?=null
    private var chips:LinearLayout?=null
    private var searchField:EditText?=null
    private var brandSub:TextView?=null
    /** The President's photo at the top right of each dock page (opens My profile). */
    private var avatar:View?=null
    private var data=OrganizationWorkspaceData()
    private val drafts=mutableMapOf<Int,String>()
    private val fieldIds=listOf(R.id.orgWorkspaceRemarks,R.id.orgWorkspacePosition,R.id.orgWorkspaceTerm)
    private val owner get()=activity as? AdminDashboardActivity
    /** Requests opens on Pending: the chips list model filters in display order. */
    private val requestOrder=listOf(1,3,2,4,0)
    override fun onCreate(state:Bundle?){
        super.onCreate(state);entity=state?.getString("entity")?:arguments?.getString("entity").orEmpty()
        filter=state?.getInt("filter")?:if(page==OrganizationPage.APPLICATIONS)1 else 0
        query=state?.getString("query").orEmpty();fieldIds.forEach {id->state?.getString("field:$id")?.let {drafts[id]=it}}
    }
    override fun onCreateView(inflater:LayoutInflater,container:ViewGroup?,state:Bundle?):View {
        val c=inflater.context
        val frame=FrameLayout(c)
        val scroll=NestedScrollView(c).apply {isFillViewport=true;isVerticalScrollBarEnabled=false;clipToPadding=false}
        val column=K.column(c).apply {setPadding(K.dp(c,16),K.dp(c,8),K.dp(c,16),K.dp(c,112))};scroll.addView(column)
        frame.addView(scroll,FrameLayout.LayoutParams(-1,-1))
        // Decisions sit in this fixed bar; the dock hides while it shows.
        bar=LinearLayout(c).apply {orientation=LinearLayout.VERTICAL;visibility=View.GONE}
        frame.addView(bar,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        header(column)
        if(page in setOf(OrganizationPage.APPLICATIONS,OrganizationPage.DOCUMENTS,OrganizationPage.ASSIGN)){
            val search=EditText(c).apply {
                id=R.id.orgWorkspaceSearch;hint=if(page==OrganizationPage.DOCUMENTS)"Search documents" else "Search name, school ID or email"
                setSingleLine();minimumHeight=K.dp(c,48);setText(query)
                setTextColor(c.getColor(R.color.co_ink));setHintTextColor(0xFF6B5B7D.toInt())
                typeface=androidx.core.content.res.ResourcesCompat.getFont(c,R.font.poppins_regular)
                if(android.os.Build.VERSION.SDK_INT>=26)importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
                doAfterTextChanged {query=it.toString();refresh()}
            }
            searchField=search
            K.add(column,CoordinatorUi.searchBox(search).apply {background=K.surface(c,CoordinatorSurface.RECESSED,24f);setPadding(K.dp(c,16),0,0,0)},12)
        }
        if(page in setOf(OrganizationPage.APPLICATIONS,OrganizationPage.DOCUMENTS,OrganizationPage.MESSAGES)){chips=K.column(c);column.addView(chips);drawChips()}
        body=K.column(c);column.addView(body);refresh();return frame
    }
    private fun header(column:LinearLayout){
        val c=column.context
        val back={requireActivity().onBackPressedDispatcher.onBackPressed()}
        // Unread count on the bell: this organization's notifications (same list as Notifications).
        fun bell()=K.iconButton(c,R.drawable.co_ic_bell,"Notifications"){perform(OrganizationAction(OrganizationCommand.NOTIFICATIONS))}
            .also {b->
                val uid=com.example.kayara.auth.SupabaseAuth.getInstance().currentUser?.uid
                val organization=(activity as? AdminDashboardActivity)?.organizationId.orEmpty()
                if(uid!=null&&organization.isNotBlank())NotificationBell.install(b,NotificationScope.Organization(organization,uid))
            }
        // Glass redesign (user request 2026-11-18): the President's own photo replaces the profile icon.
        fun photo()=UniviaGlass.avatarButton(c){perform(OrganizationAction(OrganizationCommand.PROFILE))}.also {avatar=it}
        when(page){
            OrganizationPage.HOME->{
                val brand=K.hRow(c)
                brand.addView(ImageView(c).apply {setImageResource(R.drawable.univia_logo);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(K.dp(c,38),K.dp(c,38)))
                val sub=K.secondary(c,"President workspace",11f);brandSub=sub
                // Becomes the "President · CSG ▾" role chip when the account has other roles (WorkspaceRoleSwitcher).
                WorkspaceRoleSwitcher.install(sub,requireActivity(),AccountScreens.Workspace.PRESIDENT){(activity as? AdminDashboardActivity)?.organizationId.orEmpty()}
                brand.addView(K.column(c).apply {
                    addView(K.text(c,"Univia",19f,2,c.getColor(R.color.co_deep)).apply {ViewCompat.setAccessibilityHeading(this,true)})
                    addView(sub,LinearLayout.LayoutParams(-2,-2).apply {topMargin=K.dp(c,2)})
                },LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,10)})
                brand.addView(bell())
                brand.addView(photo(),LinearLayout.LayoutParams(-2,-2).apply {marginStart=K.dp(c,6)})
                K.add(column,brand,16)
            }
            OrganizationPage.APPLICATIONS->K.header(column,"Requests",getString(R.string.president_requests_intro),actions=listOf(bell(),photo()))
            OrganizationPage.DOCUMENTS->K.header(column,"Documents","Files, signature requests and the renewal packet.",actions=listOf(
                K.iconButton(c,R.drawable.co_ic_plus,"Upload & manage files"){perform(OrganizationAction(OrganizationCommand.UPLOADS))},bell(),photo()))
            OrganizationPage.OFFICERS->K.header(column,"Officers","Assign approved members to positions for the academic year.",actions=listOf(
                K.iconButton(c,R.drawable.co_ic_plus,"Assign officer"){perform(OrganizationAction(OrganizationCommand.ASSIGN))},bell(),photo()))
            OrganizationPage.MESSAGES->K.header(column,"Messages","Members, officers, and the Coordinator with organization managers.",actions=listOf(bell(),photo()))
            OrganizationPage.APPLICATION->K.header(column,"Application",back=back)
            OrganizationPage.ASSIGN->K.header(column,"Assign officer",if(entity.isBlank())"Choose an approved member, then a position and academic year." else "",back)
            OrganizationPage.RENEWAL->K.header(column,"Renewal packet",back=back)
            OrganizationPage.PROFILE->AccountScreens.header(column,{perform(OrganizationAction(OrganizationCommand.EDIT_PROFILE))},back)
            OrganizationPage.SETTINGS->K.header(column,"Settings",back=back)
        }
    }
    private fun drawChips(){
        val host=chips?:return
        val ready=data.failed.isEmpty()&&OrganizationWorkspaceData.requiredSource(page).all {it in data.ready}
        host.removeAllViews()
        when(page){
            OrganizationPage.APPLICATIONS->{
                val labels=listOf("Pending","Needs changes","Approved","Rejected","All")
                val counts=requestOrder.map {f->if(ready)data.applicants(f,"").size else null}
                K.chips(host,labels.zip(counts),requestOrder.indexOf(filter).coerceAtLeast(0)){i->filter=requestOrder[i];refresh()}
            }
            OrganizationPage.DOCUMENTS->K.chips(host,listOf("All","To sign","Signed","Archived").mapIndexed {i,l->l to if(ready)data.documents(i,"").size else null},filter){filter=it;refresh()}
            OrganizationPage.MESSAGES->K.chips(host,listOf("All","Members","Officers","Coordinator").map {it to null},filter){filter=it;refresh()}
            else->Unit
        }
    }
    private fun saveDrafts(){fieldIds.forEach {id->body?.findViewById<EditText>(id)?.let {drafts[id]=it.text.toString()}}}
    fun selectMember(id:String){saveDrafts();entity=id;body?.removeAllViews();drafts.clear();refresh()}
    fun selectFilter(index:Int){filter=index;refresh()}
    fun form(id:Int)=body?.findViewById<EditText>(id)
    fun refresh(next:OrganizationWorkspaceData=owner?.workspaceData?:data){
        data=next;val target=body?:return;saveDrafts()
        brandSub?.text=data.organization?.let {"President · "+OrganizationWorkspaceScreens.orgCode(data).ifBlank {it.name}}?:"President workspace"
        avatar?.let {UniviaGlass.bindAvatar(it,data.user?.text("fullName").orEmpty(),data.user?.text("profileImageUrl").orEmpty())}
        drawChips()
        val focused=target.findFocus() as? EditText
        val focusId=focused?.id;val selection=focused?.selectionStart?:0
        OrganizationWorkspaceScreens.render(target,page,data,entity,filter,query,::perform,bar)
        drafts.forEach {(id,value)->target.findViewById<EditText>(id)?.setText(value)}
        focusId?.let {id->target.findViewById<EditText>(id)?.apply {requestFocus();setSelection(selection.coerceIn(0,length()))}}
        syncDock()
    }
    // Profile and Settings open full screen (user request 2026-11-18), like a page with a decision bar.
    private fun syncDock(){if(isResumed&&!isHidden)owner?.suppressDock(bar?.visibility==View.VISIBLE||page==OrganizationPage.PROFILE||page==OrganizationPage.SETTINGS)}
    private fun perform(action:OrganizationAction){
        if(action.command==OrganizationCommand.FILTER){filter=action.value.toIntOrNull()?:0;query="";searchField?.setText("");refresh();return}
        owner?.perform(action)
    }
    override fun onResume(){super.onResume();refresh();owner?.updateWorkspaceNavigation(page.tab);syncDock()}
    override fun onPause(){owner?.suppressDock(false);super.onPause()}
    override fun onHiddenChanged(hidden:Boolean){super.onHiddenChanged(hidden);if(hidden)owner?.suppressDock(false) else {syncDock();TabMotion.enter(view,TabMotion.step("president",page.tab))}}
    // Smooth tab changes (user request 2026-11-14): pages slide toward the tapped dock icon as they appear.
    override fun onViewCreated(view:View,state:Bundle?){super.onViewCreated(view,state);if(state==null)TabMotion.enter(view,TabMotion.step("president",page.tab))}
    override fun onSaveInstanceState(state:Bundle){saveDrafts();state.putString("entity",entity);state.putInt("filter",filter);state.putString("query",query);drafts.forEach {(id,value)->state.putString("field:$id",value)};super.onSaveInstanceState(state)}
    override fun onDestroyView(){saveDrafts();body=null;bar=null;chips=null;searchField=null;brandSub=null;avatar=null;super.onDestroyView()}
}
