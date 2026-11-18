package com.example.kayara

import android.os.Bundle
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase

/** The server returns only documents this officer, manager or Coordinator may read. */
class DocumentSignatureInboxActivity:StudentNavigationActivity() {
    private lateinit var body:LinearLayout
    private val listeners=mutableListOf<ListenerRegistration>()
    private val files=mutableMapOf<String,List<OrganizationFile>>()
    private val ready=mutableSetOf<String>();private val failed=mutableSetOf<String>()
    private var coordinator=false
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val root=NestedScrollView(this).apply {isFillViewport=true;background=StudentBackdropDrawable(resources,true)}
        val column=CoordinatorUi.column(this).apply {setPadding(CoordinatorUi.dp(context,14),CoordinatorUi.dp(context,8),CoordinatorUi.dp(context,14),CoordinatorUi.dp(context,112))};root.addView(column)
        CoordinatorUi.title(column,"Documents to Sign","Signatures requested for your verified account.",{finish()})
        body=CoordinatorUi.column(this);column.addView(body);setContentView(root)
        AccountAccessGuard.attach(this){access->coordinator=access.coordinator;if(listeners.isEmpty()&&(access.hasProfile||coordinator))load();access.hasProfile||coordinator}
    }
    private fun load(){
        val uid=SupabaseAuth.getInstance().currentUser?.uid?:return
        listOf("organizationDocuments","renewalRequirements").forEach {source->
            listeners+=SupabaseDatabase.getInstance().collection(source).addSnapshotListener(useCache=false){rows,error->
                if(isFinishing||isDestroyed||SupabaseAuth.getInstance().currentUser?.uid!=uid)return@addSnapshotListener
                ready+=source;if(error!=null)failed+=source else failed-=source
                files[source]=rows?.documents?.map {OrganizationFile(CoordinatorEntry(it.id,it.data.orEmpty()),source)}.orEmpty()
                render(uid)
            }
        };render(uid)
    }
    private fun render(uid:String){
        body.removeAllViews()
        if(failed.isNotEmpty()){CoordinatorUi.add(body,CoordinatorUi.button(this,"Documents couldn't load. Try again"){stop();ready.clear();failed.clear();load()});return}
        if(ready.size<2){CoordinatorKit.loading(body,"Loading signature requests…",4,PageSkeletons.Kind.DOCUMENTS);return}
        val pending=files.values.flatten().filter {!it.entry.flag("archived")&&DocumentSigning.needs(it.entry,uid,coordinator)}
        pending.forEach {file->CoordinatorUi.row(body,file.entry.text("fileName").ifBlank {file.entry.text("requirementName")},file.entry.text("academicYear"),R.drawable.home_forms,"For Your Signature"){
            startActivity(CoordinatorDocumentActivity.intent(this,file.source,file.entry.id))
        }}
        if(pending.isEmpty())CoordinatorUi.add(body,CoordinatorUi.text(this,"You have no pending document signatures.",12f))
    }
    private fun stop(){listeners.forEach {it.remove()};listeners.clear()}
    override fun onStop(){stop();super.onStop()}
    override fun onDestroy(){stop();super.onDestroy()}
}
