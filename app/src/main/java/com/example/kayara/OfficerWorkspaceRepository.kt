package com.example.kayara

import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase

/** Reads current own assignments before observing an organization's officer documents. */
internal class OfficerWorkspaceRepository(private val changed:(OfficerWorkspaceData)->Unit) {
    var data=OfficerWorkspaceData();private set
    private val listeners=mutableListOf<ListenerRegistration>();private val documents=mutableListOf<ListenerRegistration>()
    private var members=emptyList<CoordinatorEntry>();private var organizations=emptyList<CoordinatorEntry>()
    private var preferred="";private var bound="";private var generation=0;private var documentGeneration=0
    private val db get()=SupabaseDatabase.getInstance()
    fun start(organizationId:String="") {
        if(listeners.isNotEmpty())return
        val uid=SupabaseAuth.getInstance().currentUser?.uid?:return
        preferred=organizationId.ifBlank {preferred};val ticket=++generation
        if(data.uid!=uid){data=OfficerWorkspaceData(uid=uid);members=emptyList();organizations=emptyList()}
        data=data.copy(ready=emptySet(),failed=emptySet(),files=emptyList());changed(data)
        fun active()=generation==ticket&&SupabaseAuth.getInstance().currentUser?.uid==uid
        listeners+=db.collection("memberships").whereEqualTo("studentId",uid).addSnapshotListener(useCache=false){snapshot,error->
            if(!active())return@addSnapshotListener
            members=if(error==null)snapshot?.documents?.map(::entry).orEmpty() else emptyList();result("memberships",error!=null);select()
        }
        listeners+=db.collection("organizations").addSnapshotListener(useCache=false){snapshot,error->
            if(!active())return@addSnapshotListener
            organizations=if(error==null)snapshot?.documents?.map(::entry).orEmpty() else emptyList();result("organizations",error!=null);select()
        }
        listeners+=db.collection("users").document(uid).addSnapshotListener(useCache=false){snapshot,error->
            if(!active())return@addSnapshotListener
            data=data.copy(profile=snapshot?.takeIf {it.exists()}?.let(::entry));result("profile",error!=null||snapshot?.exists()!=true);changed(data)
        }
    }
    private fun result(source:String,failed:Boolean){data=data.copy(ready=data.ready+source,failed=if(failed)data.failed+source else data.failed-source)}
    fun choose(org:String){preferred=org;select()}
    private fun select(){
        if(!data.ready.containsAll(setOf("memberships","organizations")))return
        val assignments=OfficerWorkspaceData.currentAssignments(members,organizations)
        val selected=assignments.firstOrNull {it.first.id==preferred}?:assignments.firstOrNull()
        data=data.copy(assignments=assignments,organization=selected?.first,membership=selected?.second)
        val org=selected?.first?.id.orEmpty()
        if(bound!=org){
            documentGeneration++;documents.forEach {it.remove()};documents.clear();bound=org
            data=data.copy(files=emptyList(),ready=data.ready-setOf("organizationDocuments","renewalRequirements"),failed=data.failed-setOf("organizationDocuments","renewalRequirements"))
            if(org.isNotBlank()){
                val ticket=generation;val docTicket=documentGeneration;val uid=data.uid
                listOf("organizationDocuments","renewalRequirements").forEach {source->documents+=db.collection(source).whereEqualTo("organizationId",org).addSnapshotListener(useCache=false){snapshot,error->
                    if(ticket!=generation||docTicket!=documentGeneration||SupabaseAuth.getInstance().currentUser?.uid!=uid)return@addSnapshotListener
                    data=data.copy(files=data.files.filter {it.source!=source}+(if(error==null)snapshot?.documents?.map {OrganizationFile(entry(it),source)}.orEmpty() else emptyList()))
                    result(source,error!=null);changed(data)
                }}
            }
        };changed(data)
    }
    fun stop(clear:Boolean=false){generation++;documentGeneration++;listeners.forEach {it.remove()};documents.forEach {it.remove()};listeners.clear();documents.clear();bound="";if(clear){data=OfficerWorkspaceData();members=emptyList();organizations=emptyList();changed(data)}}
    fun retry(){stop();start(preferred)}
    private fun entry(snapshot:DocumentSnapshot):CoordinatorEntry {
        val fields=snapshot.data.orEmpty().toMutableMap();listOf("createdAt","submittedAt","updatedAt").forEach {key->snapshot.getTimestamp(key)?.toDate()?.time?.let {fields[key]=it}}
        return CoordinatorEntry(snapshot.id,fields)
    }
}
