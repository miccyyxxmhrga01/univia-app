package com.example.kayara

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Presentation only; every organization tool still checks its current server permissions. */
internal object OrganizationWorkspaceNavigation {
    const val DESTINATION="organization.workspace.destination"
    private const val ENABLED="organization.workspace.navigation"
    private const val ORIGIN="organization.workspace.origin"
    val ids=listOf(R.id.mgrNavHome,R.id.mgrNavApplications,R.id.mgrNavDocuments,R.id.mgrNavOfficers,R.id.mgrNavMessages)
    val pages=listOf(OrganizationPage.HOME,OrganizationPage.APPLICATIONS,OrganizationPage.DOCUMENTS,OrganizationPage.OFFICERS,OrganizationPage.MESSAGES)
    // No ChatActivity (back arrow only), no profile pages (full screen, 2026-11-18) and no Documents folders (full screen,
    // 2026-11-20); a document opened from Documents carries FullScreenPage.EXTRA and skips the dock too.
    private val tools=setOf(RenewalRequestActivity::class.java.name,EventsActivity::class.java.name,CoordinatorDocumentActivity::class.java.name)
    fun mark(intent:Intent,org:String,origin:Int){if(intent.component?.className in tools&&!intent.getBooleanExtra(FullScreenPage.EXTRA,false))intent.putExtra(ENABLED,true).putExtra(ORIGIN,origin).putExtra("organizationId",org)}
    fun carry(from:Intent,to:Intent){if(from.getBooleanExtra(ENABLED,false))mark(to,from.getStringExtra("organizationId").orEmpty(),from.getIntExtra(ORIGIN,0))}
    fun select(root:View,index:Int){
        val tabs=ids.map {root.findViewById<LinearLayout>(it)?:return}
        val icons=tabs.map {it.getChildAt(0) as ImageView};val labels=tabs.map {it.getChildAt(1) as TextView}
        // Full names at every font size; UniviaNavigation shrinks a long label to fit its tab.
        labels[1].setText(R.string.nav_requests);labels[2].setText(R.string.nav_documents_full)
        labels[3].setText(R.string.nav_officers);labels[4].setText(R.string.nav_messages)
        // Glass redesign (user request 2026-11-18): the selected tab rises out of the dock as a white-ringed violet orb;
        // every tab keeps its label. On the tablet rail the orb stays in line. Same dock in every role.
        UniviaGlass.dock(root,icons,labels,index)
    }
    fun install(activity:Activity){
        if(!activity.intent.getBooleanExtra(ENABLED,false)||activity is AdminDashboardActivity||activity.isFinishing)return
        val container=activity.findViewById<FrameLayout>(android.R.id.content)
        if(container.childCount==0||container.findViewById<View>(R.id.mgrNavHome)!=null)return
        val content=container.getChildAt(0)
        // The selected tab's orb rises above the dock; the content frame must not clip it.
        container.clipChildren=false;container.clipToPadding=false
        val dock=activity.layoutInflater.inflate(R.layout.view_organization_navigation,container,false)
        val margin=CoordinatorUi.dp(activity,12);var inset=0
        container.addView(dock,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {leftMargin=margin;rightMargin=margin;bottomMargin=margin})
        select(dock,activity.intent.getIntExtra(ORIGIN,0))
        ids.forEachIndexed {i,id->dock.findViewById<View>(id).setOnClickListener {
            activity.startActivity(Intent(activity,AdminDashboardActivity::class.java).putExtra("organizationId",activity.intent.getStringExtra("organizationId"))
                .putExtra(DESTINATION,i).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }}
        val base=(content.layoutParams as FrameLayout.LayoutParams).bottomMargin
        fun update(){if(container.width==0)return;val width=minOf(container.width-margin*2,CoordinatorUi.dp(activity,520))
            (dock.layoutParams as FrameLayout.LayoutParams).let {lp->if(lp.width!=width||lp.bottomMargin!=margin+inset){lp.width=width;lp.bottomMargin=margin+inset;dock.layoutParams=lp}}
            val bottom=base+if(dock.visibility==View.VISIBLE)dock.height+margin*2+inset else 0
            (content.layoutParams as FrameLayout.LayoutParams).let {lp->if(lp.bottomMargin!=bottom){lp.bottomMargin=bottom;content.layoutParams=lp}}
        }
        ViewCompat.setOnApplyWindowInsetsListener(dock){_,value->inset=value.getInsets(WindowInsetsCompat.Type.systemBars()).bottom;dock.visibility=if(value.isVisible(WindowInsetsCompat.Type.ime()))View.GONE else View.VISIBLE;update();value}
        dock.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->update()};ViewCompat.requestApplyInsets(dock)
    }
}
