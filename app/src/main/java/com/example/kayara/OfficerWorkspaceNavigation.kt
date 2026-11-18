package com.example.kayara

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Presentation only; every organization tool still checks its current server permissions. */
internal object OfficerWorkspaceNavigation {
    const val DESTINATION="officer.workspace.destination"
    private const val ENABLED="officer.workspace.navigation"
    private const val ORIGIN="officer.workspace.origin"
    val ids=listOf(R.id.offNavHome,R.id.offNavTasks,R.id.offNavDocuments,R.id.offNavMessages,R.id.offNavProfile)
    val pages=listOf(OfficerPage.HOME,OfficerPage.TASKS,OfficerPage.DOCUMENTS,OfficerPage.MESSAGES,OfficerPage.PROFILE)
    // Conversations are full-screen with only a back arrow, so ChatActivity gets no dock.
    // Profile pages are full screen too (user request 2026-11-18).
    private val tools=setOf(CoordinatorDocumentActivity::class.java.name)
    fun mark(intent:Intent,org:String,origin:Int){if(intent.component?.className in tools)intent.putExtra(ENABLED,true).putExtra(ORIGIN,origin).putExtra("organizationId",org)}
    fun carry(from:Intent,to:Intent){if(from.getBooleanExtra(ENABLED,false))mark(to,from.getStringExtra("organizationId").orEmpty(),from.getIntExtra(ORIGIN,0))}
    fun select(root:View,index:Int){
        val tabs=ids.map {root.findViewById<LinearLayout>(it)?:return}
        val icons=tabs.map {it.getChildAt(0) as ImageView};val labels=tabs.map {it.getChildAt(1) as TextView}
        // Full names at every font size; UniviaNavigation shrinks a long label to fit its tab.
        labels[1].text="Tasks";labels[2].setText(R.string.nav_documents_full)
        labels[3].setText(R.string.nav_messages);labels[4].text="Profile"
        // Glass in every role (user request 2026-11-18): the selected tab rises as a violet orb; labels stay.
        UniviaGlass.dock(root,icons,labels,index)
    }
    fun expanded(root:View)=root.resources.configuration.screenWidthDp>=600
    fun setupRoot(root:View){if(!expanded(root))StudentFloatingNavigation.install(root)}
    fun install(activity:Activity){
        if(!activity.intent.getBooleanExtra(ENABLED,false)||activity is OfficerWorkspaceActivity||activity.isFinishing)return
        val container=activity.findViewById<FrameLayout>(android.R.id.content)
        if(container.childCount==0||container.findViewById<View>(R.id.offNavHome)!=null)return
        installInContainer(container,activity.intent.getIntExtra(ORIGIN,0)){i->
            activity.startActivity(Intent(activity,OfficerWorkspaceActivity::class.java).putExtra("organizationId",activity.intent.getStringExtra("organizationId"))
                .putExtra(DESTINATION,i).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }
    internal fun installInContainer(container:FrameLayout,origin:Int,open:(Int)->Unit){
        if(container.childCount==0||container.findViewById<View>(R.id.offNavHome)!=null)return
        val activity=container.context
        val content=container.getChildAt(0);val rail=expanded(container)
        if(rail){
            // Reuse the constrained workspace shell: tool content reserves the same rail
            // space before its first measure, without a deferred layout-listener update.
            val shell=android.view.LayoutInflater.from(activity).inflate(R.layout.activity_officer_workspace,container,false)
            val slot=shell.findViewById<FrameLayout>(R.id.fragmentContainer)
            container.removeView(content);slot.addView(content,FrameLayout.LayoutParams(-1,-1))
            container.addView(shell,FrameLayout.LayoutParams(-1,-1));select(shell,origin)
            ids.forEachIndexed {i,id->shell.findViewById<View>(id).setOnClickListener {open(i)}}
            return
        }
        val dock=android.view.LayoutInflater.from(activity).inflate(R.layout.view_officer_navigation,container,false)
        val margin=CoordinatorUi.dp(activity,12);var inset=0
        container.addView(dock,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            marginStart=margin;marginEnd=margin;bottomMargin=margin
        })
        select(dock,origin)
        ids.forEachIndexed {i,id->dock.findViewById<View>(id).setOnClickListener {open(i)}}
        val original=FrameLayout.LayoutParams(content.layoutParams as FrameLayout.LayoutParams)
        fun update(){
            if(container.width==0)return
            val width=minOf(container.width-margin*2,CoordinatorUi.dp(activity,520))
            (dock.layoutParams as FrameLayout.LayoutParams).let {lp->if(lp.width!=width||lp.bottomMargin!=margin+inset){lp.width=width;lp.bottomMargin=margin+inset;dock.layoutParams=lp}}
            val bottom=original.bottomMargin+if(dock.visibility==View.VISIBLE)dock.height+margin*2+inset else 0
            (content.layoutParams as FrameLayout.LayoutParams).let {lp->if(lp.bottomMargin!=bottom){lp.bottomMargin=bottom;content.layoutParams=lp}}
        }
        ViewCompat.setOnApplyWindowInsetsListener(dock){_,value->inset=value.getInsets(WindowInsetsCompat.Type.systemBars()).bottom;dock.visibility=if(value.isVisible(WindowInsetsCompat.Type.ime()))View.GONE else View.VISIBLE;update();value}
        dock.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->update()};container.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->update()};ViewCompat.requestApplyInsets(dock)
    }
}
