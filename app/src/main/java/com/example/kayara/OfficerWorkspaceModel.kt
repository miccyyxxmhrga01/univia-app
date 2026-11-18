package com.example.kayara

internal enum class OfficerPage(val title:String,val tab:Int) {
    // Tab titles match their dock labels exactly.
    HOME("Home",0),TASKS("Tasks",1),DOCUMENTS("Documents",2),MESSAGES("Messages",3),PROFILE("Profile",4),
    TASK("Task Details",1),HISTORY("Document History",2),SETTINGS("App Settings",4)
}
internal enum class OfficerCommand {TASK,OPEN,HISTORY,TASKS,DOCUMENTS,CHAT,PROFILE,EDIT,STUDENT,ORGANIZATION,SETTINGS,NOTIFICATIONS,SWITCH,RETRY,LOGOUT,
    /** Record the officer's own assigned review: id = file path, value = "reviewed" or "rejected", extra = remarks. */
    REVIEW,
    /** Page-local: switch the filter (value) and clear search. */
    FILTER}
internal data class OfficerAction(val command:OfficerCommand,val id:String="",val value:String="",val extra:String="")
internal data class OfficerReview(val userId:String,val position:String,val term:String,val status:String,val respondedAt:Long,val remarks:String)
internal object DocumentReviews {
    fun cancelled(entry:CoordinatorEntry)=(entry.values["reviewing"] as? Map<*,*>)?.get("cancelled")==true
    fun required(entry:CoordinatorEntry):List<OfficerReview> = ((entry.values["reviewing"] as? Map<*,*>)?.get("required") as? List<*>)?.mapNotNull {raw->
        val r=raw as? Map<*,*>?:return@mapNotNull null
        fun text(key:String)=(r[key] as? String).orEmpty()
        OfficerReview(text("userId"),text("position"),text("term"),text("status"),(r["respondedAt"] as? Number)?.toLong()?:0,text("remarks"))
    }.orEmpty()
}
internal data class OfficerTask(val file:OrganizationFile,val uid:String,val membership:CoordinatorEntry,val manager:Boolean=false) {
    val signing get()=file.entry.values["signing"] as? Map<*,*>
    val reviewing get()=file.entry.values["reviewing"] as? Map<*,*>
    val mine get()=DocumentSigning.required(file.entry).firstOrNull {it.userId==uid}
    val review get()=DocumentReviews.required(file.entry).firstOrNull {it.userId==uid}
    private fun active(position:String,term:String)=position==membership.text("position")&&OrganizationWorkspaceData.normalizedTerm(term)==OrganizationWorkspaceData.normalizedTerm(membership.text("officerTerm"))
    val toSign get()=!file.entry.flag("archived")&&!DocumentSigning.cancelled(file.entry)&&mine?.let {it.status!="signed"&&((it.kind=="manager"&&manager)||(it.kind=="officer"&&active(it.position,it.term)))}==true
    val forReview get()=!file.entry.flag("archived")&&!DocumentReviews.cancelled(file.entry)&&review?.let {it.status=="pending"&&active(it.position,it.term)}==true
    val completed get()=mine?.status=="signed"||review?.status in setOf("reviewed","rejected")
    /** Signing opens only after every required review is recorded as reviewed. */
    val blocked get()=toSign&&!DocumentReviews.cancelled(file.entry)&&DocumentReviews.required(file.entry).any {it.status!="reviewed"}
    val awaiting get()=completed&&!DocumentSigning.cancelled(file.entry)&&DocumentSigning.required(file.entry).any {it.status!="signed"}
    val label get()=when {forReview->"For Review";toSign->"To Sign";review?.status=="rejected"->"Review Rejected";awaiting->"Awaiting Others";completed->"Done";else->"Assignment Ended"}
    val title get()=file.entry.text("fileName").ifBlank {file.entry.text("requirementName")}.ifBlank {"Organization document"}
    private val metadata get()=if(review!=null&&(forReview||mine==null))reviewing else signing
    val dueAt get()=(metadata?.get("dueAt") as? Number)?.toLong()?:0L
    val description get()=(metadata?.get("description") as? String).orEmpty()
    val signatureAssignedAt get()=if(mine!=null)(signing?.get("requestedAt") as? Number)?.toLong()?:0L else 0L
    val reviewAssignedAt get()=if(review!=null)(reviewing?.get("requestedAt") as? Number)?.toLong()?:0L else 0L
    val assignedAt get()=maxOf(signatureAssignedAt,reviewAssignedAt)
    fun matches(query:String)=query.trim().split(Regex("\\s+")).filter(String::isNotBlank).all {word->listOf(title,description,file.entry.text("academicYear"),membership.text("position")).any {it.contains(word,true)}}
}
internal data class OfficerHistoryEvent(val at:Long,val title:String,val file:OrganizationFile,val detail:String,val status:String)
internal data class OfficerWorkspaceData(val uid:String="",val organization:CoordinatorEntry?=null,val membership:CoordinatorEntry?=null,
    val profile:CoordinatorEntry?=null,val assignments:List<Pair<CoordinatorEntry,CoordinatorEntry>> = emptyList(),
    val files:List<OrganizationFile> = emptyList(),val ready:Set<String> = emptySet(),val failed:Set<String> = emptySet()) {
    val tasks get()=membership?.let {m->files.map {OfficerTask(it,uid,m,organization?.text("adminUid")==uid)}.filter {it.mine!=null||it.review!=null}}.orEmpty()
    fun tasks(filter:Int,query:String)=tasks.filter {it.matches(query)&&when(filter){1->it.toSign;2->it.forReview;3->it.completed&&!it.toSign&&!it.forReview;else->true}}.sortedWith(compareBy<OfficerTask> {if(it.toSign||it.forReview)0 else 1}.thenBy {it.dueAt.takeIf {d->d>0}?:Long.MAX_VALUE}.thenByDescending {it.assignedAt})
    fun documents(filter:Int,query:String)=files.filter {f->!f.entry.flag("archived")&&when(filter){1->f.source=="renewalRequirements"||f.entry.text("documentCategory").equals("Renewal",true);2->f.entry.text("documentCategory").equals("Activity",true);3->f.entry.text("documentCategory").equals("Reports",true);else->true}}
        .filter {OfficerTask(it,uid,membership?:CoordinatorEntry("")).matches(query)}.sortedByDescending {it.entry.date}
    fun history(filter:Int,query:String):List<OfficerHistoryEvent> = tasks.flatMap {t->buildList {
        if(t.signatureAssignedAt>0)add(OfficerHistoryEvent(t.signatureAssignedAt,"Signature requested",t.file,t.title,"Assigned"))
        if(t.reviewAssignedAt>0)add(OfficerHistoryEvent(t.reviewAssignedAt,"Assigned for review",t.file,t.title,"Assigned"))
        t.mine?.takeIf {it.status=="signed"&&it.signedAt>0}?.let {add(OfficerHistoryEvent(it.signedAt,"You signed a document",t.file,t.title,"Signed"))}
        t.review?.takeIf {it.respondedAt>0}?.let {add(OfficerHistoryEvent(it.respondedAt,if(it.status=="rejected")"You rejected a review" else "You reviewed a document",t.file,listOf(t.title,it.remarks).filter(String::isNotBlank).joinToString("\n"),if(it.status=="rejected")"Rejected" else "Reviewed"))}
    }}.filter {(filter==0||it.status==listOf("","Signed","Reviewed","Rejected").getOrElse(filter){""})&&(it.title+it.detail).contains(query.trim(),true)}.sortedByDescending {it.at}
    companion object {
        val sources=setOf("memberships","organizations","organizationDocuments","renewalRequirements","profile")
        fun currentAssignments(members:List<CoordinatorEntry>,organizations:List<CoordinatorEntry>) = members
            .filter {it.status=="approved"&&it.text("role")=="officer"&&it.text("position").isNotBlank()}
            .mapNotNull {member->organizations.firstOrNull {it.id==member.text("organizationId")}?.takeIf {org->
                member.text("officerTerm").isBlank()||org.text("currentAcademicYear").isBlank()||
                    OrganizationWorkspaceData.normalizedTerm(member.text("officerTerm"))==OrganizationWorkspaceData.normalizedTerm(org.text("currentAcademicYear"))
            }?.let {it to member}}.sortedBy {it.first.name}
    }
}
