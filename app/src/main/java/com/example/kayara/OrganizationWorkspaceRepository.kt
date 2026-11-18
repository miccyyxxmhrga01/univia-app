package com.example.kayara

import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.DocumentSnapshot
import com.example.kayara.data.ListenerRegistration
import com.example.kayara.data.SupabaseDatabase

/** Only the currently authorized organization's records are observed. */
internal class OrganizationWorkspaceRepository(private val changed:(OrganizationWorkspaceData)->Unit) {
    var data=OrganizationWorkspaceData();private set
    private val listeners=mutableListOf<ListenerRegistration>()
    private val people=mutableMapOf<String,CoordinatorEntry>()
    private val requested=mutableSetOf<String>()
    private var generation=0
    fun start(org:String) {
        if(listeners.isNotEmpty())return
        val uid=SupabaseAuth.getInstance().currentUser?.uid?:return
        if(data.organization?.id!=org||data.uid!=uid){people.clear();data=OrganizationWorkspaceData(uid=uid)}
        val ticket=++generation
        fun active()=ticket==generation&&SupabaseAuth.getInstance().currentUser?.uid==uid
        val db=SupabaseDatabase.getInstance()
        listeners+=db.collection("organizations").document(org).addSnapshotListener(useCache=false) {doc,error->
            if(active()){data=data.copy(organization=doc?.takeIf {it.exists()}?.let(::entry),ready=data.ready+"organization",
                failed=if(error!=null||doc?.exists()!=true)data.failed+"organization" else data.failed-"organization");changed(data)}
        }
        listeners+=db.collection("users").document(uid).addSnapshotListener(useCache=false) {doc,_->
            if(active()){data=data.copy(user=doc?.takeIf {it.exists()}?.let(::entry));changed(data)}
        }
        OrganizationWorkspaceData.sources.forEach {source->
            listeners+=db.collection(source).whereEqualTo("organizationId",org).addSnapshotListener(useCache=false) {rows,error->
                if(!active())return@addSnapshotListener
                data=data.copy(rows=data.rows+(source to if(error==null)rows?.documents?.map(::entry).orEmpty() else emptyList()),
                    ready=data.ready+source,failed=if(error!=null)data.failed+source else data.failed-source)
                if(source=="memberships"&&error==null){
                    enrich()
                    data.members.map {it.text("studentId")}.filter {it.isNotBlank()&&it !in people&&requested.add(it)}.distinct().forEach {id->
                        db.collection("users").document(id).get(useCache=false).addOnSuccessListener {person->
                            if(active()&&person.exists()){people[id]=entry(person);enrich();changed(data)}
                        }.addOnFailureListener {if(active())requested.remove(id)}
                    }
                }
                changed(data)
            }
        }
    }
    fun stop(clear:Boolean=false){generation++;listeners.forEach {it.remove()};listeners.clear();requested.clear();if(clear){people.clear();data=OrganizationWorkspaceData();changed(data)}}
    fun retry(org:String){stop();start(org)}
    private fun enrich(){data=data.copy(rows=data.rows+("memberships" to data.members.map {m->
        val p=people[m.text("studentId")]?:return@map m
        m.copy(values=m.values+mapOf("fullName" to p.text("fullName"),"email" to p.text("email"),"course" to p.text("course"),
            "studentSchoolId" to p.text("studentId"),"profileImageUrl" to p.text("profileImageUrl")))
    }))}
    private fun entry(doc:DocumentSnapshot):CoordinatorEntry {
        val values=doc.data.orEmpty().toMutableMap()
        listOf("dateApplied","createdAt","submittedAt","updatedAt").forEach {key->doc.getTimestamp(key)?.toDate()?.time?.let {values[key]=it}}
        return CoordinatorEntry(doc.id,values)
    }
}
