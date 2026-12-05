package com.example.kayara

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Presentation marker only. Server guards continue to authorize every staff tool. */
internal object CoordinatorNavigation {
    private const val ENABLED="coordinator.navigation.enabled"
    private const val ORIGIN="coordinator.navigation.origin"
    const val DESTINATION="coordinator.navigation.destination"
    // Profile pages are full screen (user request 2026-11-18) and conversations show only a back arrow, like every role.
    // Documents folders are full screen too (user request 2026-11-20): back arrow, no dock.
    private val pages=setOf(RenewalReviewActivity::class.java.name,ManageAdminsActivity::class.java.name,EventsActivity::class.java.name)
    fun mark(intent:Intent,origin:Int) {
        if(intent.component?.className in pages&&!intent.getBooleanExtra(FullScreenPage.EXTRA,false))intent.putExtra(ENABLED,true).putExtra(ORIGIN,origin)
    }
    fun carry(from:Intent,to:Intent) {if(from.getBooleanExtra(ENABLED,false))mark(to,from.getIntExtra(ORIGIN,0))}
    fun install(activity:Activity) {
        if(!activity.intent.getBooleanExtra(ENABLED,false)||activity is SuperAdminDashboardActivity||activity.isFinishing)return
        val container=activity.findViewById<FrameLayout>(android.R.id.content)
        if(container.findViewById<View>(R.id.coNavHome)!=null||container.childCount==0)return
        val content=container.getChildAt(0)
        val dock=activity.layoutInflater.inflate(R.layout.view_coordinator_navigation,container,false)
        val margin=CoordinatorUi.dp(activity,12)
        container.addView(dock,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {leftMargin=margin;rightMargin=margin;bottomMargin=margin})
        CoordinatorUi.selectNav(dock,activity.intent.getIntExtra(ORIGIN,0))
        CoordinatorUi.tabIds.forEachIndexed {i,id->dock.findViewById<View>(id).setOnClickListener {
            activity.startActivity(Intent(activity,SuperAdminDashboardActivity::class.java).putExtra(DESTINATION,i).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }}
        var inset=0
        val baseBottom=(content.layoutParams as FrameLayout.LayoutParams).bottomMargin
        fun update() {
            if(container.width==0)return
            val width=minOf(container.width-margin*2,CoordinatorUi.dp(activity,520))
            (dock.layoutParams as FrameLayout.LayoutParams).let {lp->if(lp.width!=width||lp.bottomMargin!=margin+inset){lp.width=width;lp.bottomMargin=margin+inset;dock.layoutParams=lp}}
            val extra=if(dock.visibility==View.VISIBLE)dock.height+margin*2+inset else 0
            (content.layoutParams as FrameLayout.LayoutParams).let {lp->if(lp.bottomMargin!=baseBottom+extra){lp.bottomMargin=baseBottom+extra;content.layoutParams=lp}}
        }
        ViewCompat.setOnApplyWindowInsetsListener(dock) {_,insets->
            inset=insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            dock.visibility=if(insets.isVisible(WindowInsetsCompat.Type.ime()))View.GONE else View.VISIBLE;update();insets
        }
        dock.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->update()};ViewCompat.requestApplyInsets(dock)
    }
}
