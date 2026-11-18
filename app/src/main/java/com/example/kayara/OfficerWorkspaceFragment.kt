package com.example.kayara

import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import com.example.kayara.CoordinatorKit as K

/** Officer workspace page in the approved redesign; every action still reaches OfficerWorkspaceActivity.perform. */
internal class OfficerWorkspaceFragment:Fragment() {
    companion object {fun create(page:OfficerPage,id:String="",filter:Int=0)=OfficerWorkspaceFragment().apply {arguments=Bundle().apply {putString("page",page.name);putString("entity",id);putInt("filter",filter)}}}
    val page get()=OfficerPage.valueOf(arguments?.getString("page")?:"HOME")
    private var filter=0;private var query="";private var entity=""
    private var body:LinearLayout?=null;private var bar:LinearLayout?=null;private var chips:LinearLayout?=null
    private var searchField:EditText?=null;private var brandSub:TextView?=null
    private var data=OfficerWorkspaceData()
    private val owner get()=activity as? OfficerWorkspaceActivity
    override fun onCreate(state:Bundle?){super.onCreate(state);filter=state?.getInt("filter")?:arguments?.getInt("filter")?:0;query=state?.getString("query").orEmpty();entity=state?.getString("entity")?:arguments?.getString("entity").orEmpty()}
    override fun onCreateView(inflater:LayoutInflater,container:ViewGroup?,state:Bundle?):View {
        val c=inflater.context
        val frame=FrameLayout(c)
        val root=NestedScrollView(c).apply {isFillViewport=true;clipToPadding=false;isVerticalScrollBarEnabled=false}
        val column=K.column(c).apply {setPadding(K.dp(c,16),K.dp(c,8),K.dp(c,16),K.dp(c,112))};root.addView(column)
        frame.addView(root,FrameLayout.LayoutParams(-1,-1))
        // Review and signing decisions sit in this fixed bar; the dock hides while it shows.
        bar=LinearLayout(c).apply {orientation=LinearLayout.VERTICAL;visibility=View.GONE}
        frame.addView(bar,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        header(column)
        if(page in setOf(OfficerPage.TASKS,OfficerPage.DOCUMENTS,OfficerPage.HISTORY,OfficerPage.MESSAGES)){
            val search=EditText(c).apply {
                id=R.id.officerWorkspaceSearch;hint=when(page){OfficerPage.TASKS->"Search tasks";OfficerPage.HISTORY->"Search history";OfficerPage.MESSAGES->"Search conversations";else->"Search documents"}
                setSingleLine();minimumHeight=K.dp(c,48);setText(query)
                setTextColor(c.getColor(R.color.co_ink));setHintTextColor(0xFF6B5B7D.toInt())
                typeface=androidx.core.content.res.ResourcesCompat.getFont(c,R.font.poppins_regular)
                if(android.os.Build.VERSION.SDK_INT>=26)importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
                doAfterTextChanged {query=it.toString();refresh()}
            }
            searchField=search
            K.add(column,CoordinatorUi.searchBox(search).apply {background=K.surface(c,CoordinatorSurface.RECESSED,24f);setPadding(K.dp(c,16),0,0,0)},12)
            chips=K.column(c);column.addView(chips);drawChips()
        }
        body=K.column(c);column.addView(body);refresh();return frame
    }
    private fun header(column:LinearLayout){
        val c=column.context
        val back={requireActivity().onBackPressedDispatcher.onBackPressed()}
        // Unread count on the bell: officers' notifications are their own (the Student Notifications page).
        fun bell()=K.iconButton(c,R.drawable.co_ic_bell,"Notifications"){perform(OfficerAction(OfficerCommand.NOTIFICATIONS))}
            .also {b->com.example.kayara.auth.SupabaseAuth.getInstance().currentUser?.uid?.let {NotificationBell.install(b,NotificationScope.Personal(it))}}
        when(page){
            OfficerPage.HOME->{
                val brand=K.hRow(c)
                brand.addView(ImageView(c).apply {setImageResource(R.drawable.univia_logo);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(K.dp(c,38),K.dp(c,38)))
                val sub=K.secondary(c,"Officer workspace",11f);brandSub=sub
                // Becomes the "Senator · SSC ▾" role chip when the account has other roles (WorkspaceRoleSwitcher).
                WorkspaceRoleSwitcher.install(sub,requireActivity(),AccountScreens.Workspace.OFFICER){data.organization?.id.orEmpty()}
                brand.addView(K.column(c).apply {
                    addView(K.text(c,"Univia",19f,2,c.getColor(R.color.co_deep)).apply {ViewCompat.setAccessibilityHeading(this,true)})
                    addView(sub,LinearLayout.LayoutParams(-2,-2).apply {topMargin=K.dp(c,2)})
                },LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,10)})
                brand.addView(bell())
                // Profile is a dock tab, so the top bar carries only notifications (user request 2026-11-14).
                K.add(column,brand,16)
            }
            OfficerPage.TASKS->K.header(column,"My tasks","Reviews and signatures assigned to you.",actions=listOf(bell()))
            OfficerPage.DOCUMENTS->K.header(column,"Documents","Files your organization shares with officers.",actions=listOf(bell()))
            OfficerPage.MESSAGES->K.header(column,"Messages","Group chats for officers and members.",actions=listOf(bell()))
            OfficerPage.PROFILE->AccountScreens.header(column,{perform(OfficerAction(OfficerCommand.EDIT))},{requireActivity().onBackPressedDispatcher.onBackPressed()})
            OfficerPage.TASK->K.header(column,"Task",back=back)
            OfficerPage.HISTORY->K.header(column,"Document history","Your recorded reviews and signatures.",back)
            OfficerPage.SETTINGS->K.header(column,"Settings",back=back)
        }
    }
    private fun drawChips(){
        val host=chips?:return
        val ready=data.failed.isEmpty()&&data.membership!=null&&data.ready.containsAll(OfficerWorkspaceData.sources)
        host.removeAllViews()
        val items:List<Pair<String,Int?>> = when(page){
            OfficerPage.TASKS->listOf("All","To sign","For review","Done").mapIndexed {i,l->l to if(ready)data.tasks(i,"").size else null}
            OfficerPage.DOCUMENTS->listOf("All","Renewal","Activity","Reports").mapIndexed {i,l->l to if(ready)data.documents(i,"").size else null}
            OfficerPage.HISTORY->listOf("All","Signed","Reviewed","Rejected").mapIndexed {i,l->l to if(ready)data.history(i,"").size else null}
            OfficerPage.MESSAGES->listOf("All","Officers","Members").map {it to null}
            else->return
        }
        K.chips(host,items,filter){filter=it;refresh()}
    }
    fun refresh(next:OfficerWorkspaceData=owner?.workspaceData?:data){
        data=next;val target=body?:return
        brandSub?.text=data.membership?.let {m->listOf(m.text("position"),data.organization?.text("shortCode").orEmpty().ifBlank {data.organization?.name.orEmpty()}).filter(String::isNotBlank).joinToString(" · ")}?:"Officer workspace"
        drawChips()
        OfficerWorkspaceScreens.render(target,page,data,entity,filter,query,::perform,bar)
        syncDock()
    }
    // Profile and Settings open full screen (user request 2026-11-18), like a page with a decision bar.
    private fun syncDock(){if(isResumed&&!isHidden)owner?.suppressDock(bar?.visibility==View.VISIBLE||page==OfficerPage.PROFILE||page==OfficerPage.SETTINGS)}
    private fun perform(action:OfficerAction){
        if(action.command==OfficerCommand.FILTER){filter=action.value.toIntOrNull()?:0;query="";searchField?.setText("");refresh();return}
        owner?.perform(action)
    }
    override fun onResume(){super.onResume();refresh();owner?.updateNavigation(page.tab);syncDock()}
    override fun onPause(){owner?.suppressDock(false);super.onPause()}
    override fun onHiddenChanged(hidden:Boolean){super.onHiddenChanged(hidden);if(hidden)owner?.suppressDock(false) else {syncDock();TabMotion.enter(view,TabMotion.step("officer",page.tab))}}
    // Smooth tab changes (user request 2026-11-14): pages slide toward the tapped dock icon as they appear.
    override fun onViewCreated(view:View,state:Bundle?){super.onViewCreated(view,state);if(state==null)TabMotion.enter(view,TabMotion.step("officer",page.tab))}
    override fun onSaveInstanceState(state:Bundle){state.putInt("filter",filter);state.putString("query",query);state.putString("entity",entity);super.onSaveInstanceState(state)}
    override fun onDestroyView(){body=null;bar=null;chips=null;searchField=null;brandSub=null;super.onDestroyView()}
}
