package com.example.kayara

import java.util.Locale

internal enum class OrganizationPage(val title:String,val tab:Int=-1) {
    // Tab titles match their dock labels exactly.
    HOME("Home",0), APPLICATIONS("Requests",1), DOCUMENTS("Documents",2), OFFICERS("Officers",3),
    MESSAGES("Messages",4), APPLICATION("Application Details",1), ASSIGN("Assign Officer",3),
    RENEWAL("Organization Renewal",2), PROFILE("My Profile"), SETTINGS("App Settings")
}
internal enum class OrganizationCommand { APPLICATION, DOCUMENT, ASSIGN, RENEWAL, PROFILE, SETTINGS, STUDENT,
    MEMBERS, UPLOADS, POSTS, EVENTS, CHAT, MANAGER_CHAT, EDIT_PROFILE, ORGANIZATION_PROFILE, LOGOUT, RETRY, NOTIFICATIONS, SWITCH,
    APPROVE, REJECT, REVISION, MESSAGE_APPLICANT, SAVE_OFFICER, REMOVE_OFFICER, ARCHIVE, NOTIFICATION_SETTINGS, FORMS, CAMPUS_FORMS,
    /** Open a dock destination by index (value); FILTER is page-local and handled by the fragment. */
    TAB, FILTER }
internal data class OrganizationAction(val command:OrganizationCommand,val id:String="",val value:String="")
/**
 * Single-holder officer positions (approved redesign, 2026-11-14): one current holder each, checked before
 * the assign_officer command. Representatives, committee members and other custom positions may repeat.
 */
internal object OfficerPositions {
    private val single=setOf("president","vice president","secretary","treasurer","auditor","public information officer","business manager")
    private fun normal(position:String)=position.trim().lowercase().replace('-',' ').replace(Regex("\\s+")," ")
    fun singleHolder(position:String)=normal(position) in single
    fun holder(d:OrganizationWorkspaceData,position:String,membershipId:String)=
        if(!singleHolder(position))null else d.officers.firstOrNull {it.id!=membershipId&&normal(it.text("position"))==normal(position)}
}
internal data class OrganizationFile(val entry:CoordinatorEntry,val source:String) { val path get()="$source/${entry.id}" }
internal data class DocumentSigner(val kind:String,val userId:String,val position:String,val term:String,val status:String,val signedAt:Long)
internal object DocumentSigning {
    fun supportsSigning(entry:CoordinatorEntry):Boolean {
        val unsupported=Regex("[.](docx?|xlsx?|pptx?|jpe?g|png|txt)$",RegexOption.IGNORE_CASE)
        return !unsupported.containsMatchIn(entry.text("fileName"))&&!unsupported.containsMatchIn(entry.text("fileUrl").ifBlank {entry.text("documentUrl")}.substringBefore('?').substringBefore('#'))
    }
    fun cancelled(entry:CoordinatorEntry)=(entry.values["signing"] as? Map<*,*>)?.get("cancelled")==true
    /** The server records the organization's manager as "Organization Manager"; everywhere else the app calls them President. */
    fun title(kind:String?,position:String?)=if(kind=="manager")"President" else position.orEmpty().ifBlank {if(kind=="coordinator")"Coordinator" else "Officer"}
    fun required(entry:CoordinatorEntry):List<DocumentSigner> {
        val signing=entry.values["signing"] as? Map<*,*> ?: return emptyList()
        return (signing["required"] as? List<*>)?.mapNotNull {raw->
            val s=raw as? Map<*,*>?:return@mapNotNull null
            fun text(key:String)=(s[key] as? String).orEmpty()
            DocumentSigner(text("kind"),text("userId"),text("position"),text("term"),text("status"),(s["signedAt"] as? Number)?.toLong()?:0)
        }.orEmpty()
    }
    fun signed(entry:CoordinatorEntry)=!cancelled(entry)&&required(entry).let {it.isNotEmpty()&&it.all {s->s.status=="signed"}}
    fun needs(entry:CoordinatorEntry,uid:String,coordinator:Boolean=false)=!entry.flag("archived")&&!cancelled(entry)&&required(entry).any {
        it.status!="signed"&&((it.kind=="coordinator"&&coordinator)||(uid.isNotBlank()&&it.userId==uid))
    }
    fun label(entry:CoordinatorEntry,uid:String="",coordinator:Boolean=false)=when {
        entry.flag("archived")->"Archived"
        cancelled(entry)->"Request Cancelled"
        !DocumentReviews.cancelled(entry)&&DocumentReviews.required(entry).any {it.status=="rejected"}->"Review Rejected"
        !DocumentReviews.cancelled(entry)&&DocumentReviews.required(entry).any {uid.isNotBlank()&&it.userId==uid&&it.status=="pending"}->"For Review"
        signed(entry)->"Signed"
        needs(entry,uid,coordinator)->"For Your Signature"
        required(entry).isNotEmpty()->"Awaiting Signatures"
        !DocumentReviews.cancelled(entry)&&DocumentReviews.required(entry).any {it.status=="pending"}->"For Review"
        !DocumentReviews.cancelled(entry)&&DocumentReviews.required(entry).let {it.isNotEmpty()&&it.all {r->r.status=="reviewed"}}->"Reviewed"
        // Uploaded organization files are saved as "approved" without anyone reviewing them; only a renewal
        // requirement's approved status comes from an actual review.
        entry.status=="approved"&&(entry.text("requirementId").isNotBlank()||entry.values["requirementNumber"]!=null)->"Reviewed"
        else->"Uploaded"
    }
}
internal data class OrganizationWorkspaceData(val organization:CoordinatorEntry?=null,val user:CoordinatorEntry?=null,
    val rows:Map<String,List<CoordinatorEntry>> = emptyMap(),val ready:Set<String> = emptySet(),val failed:Set<String> = emptySet(),val uid:String="") {
    fun entries(key:String)=rows[key].orEmpty()
    val members get()=entries("memberships")
    val pending get()=members.filter {it.status=="pending"}
    val officers get()=members.filter {it.status=="approved"&&it.text("role")=="officer"&&
        (it.text("officerTerm").isBlank()||term.isBlank()||normalizedTerm(it.text("officerTerm"))==normalizedTerm(term))}
    val files get()=entries("organizationDocuments").map {OrganizationFile(it,"organizationDocuments")}+
        entries("renewalRequirements").map {OrganizationFile(it,"renewalRequirements")}
    val term get()=organization?.text("currentAcademicYear").orEmpty()
    val renewal get()=entries("organizationRenewals").maxByOrNull {it.date}
    val renewalTerm get()=renewal?.takeIf {it.status!="approved"}?.text("academicYear").orEmpty().ifBlank {normalizedTerm(term).takeIf {it.matches(Regex("\\d{4}-\\d{4}"))}?.let {"${it.take(4).toInt()+1}-${it.takeLast(4).toInt()+1}"}.orEmpty()}
    val ownPosition get()=officers.firstOrNull {it.text("studentId")==uid}?.text("position").orEmpty()
    fun applicants(filter:Int,query:String)=members.filter {row->
        (filter==0||row.status==listOf("","pending","approved","revision","rejected").getOrElse(filter){""})&&matches(row,query)
    }.sortedByDescending {it.number("dateApplied")?:it.date}
    fun documents(filter:Int,query:String)=files.filter {file->
        val r=file.entry
        (if(filter==3)r.flag("archived") else !r.flag("archived"))&&
            (filter!=1||DocumentSigning.needs(r,uid))&&(filter!=2||DocumentSigning.signed(r))&&matches(r,query)
    }.sortedByDescending {it.entry.date}
    fun matches(row:CoordinatorEntry,query:String)=query.trim().split(Regex("\\s+")).filter(String::isNotBlank).all {word->
        listOf(row.text("fullName"),row.text("email"),row.text("studentSchoolId"),row.text("fileName"),row.text("requirementName"),row.text("position"),row.name).any {it.contains(word,true)}
    }
    companion object {
        val sources=listOf("memberships","organizationDocuments","renewalRequirements","organizationRenewals")
        fun validTerm(value:String)=value.matches(Regex("\\d{4}-\\d{4}"))&&value.takeLast(4).toInt()==value.take(4).toInt()+1
        fun normalizedTerm(value:String)=value.trim().replace('–','-').replace('—','-').replace(" ","")
        fun requiredSource(page:OrganizationPage)=when(page){
            OrganizationPage.APPLICATIONS,OrganizationPage.APPLICATION,OrganizationPage.OFFICERS,OrganizationPage.ASSIGN->setOf("memberships")
            OrganizationPage.DOCUMENTS->setOf("organizationDocuments","renewalRequirements")
            OrganizationPage.RENEWAL->setOf("organizationRenewals","renewalRequirements")
            OrganizationPage.HOME->sources.toSet()
            else->emptySet()
        }
    }
}
