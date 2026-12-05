package com.example.kayara

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.View
import android.widget.*
import androidx.core.content.res.ResourcesCompat
import com.example.kayara.CoordinatorKit.Pill
import com.example.kayara.CoordinatorKit.Step
import com.example.kayara.CoordinatorKit.Style
import com.example.kayara.CoordinatorKit.Tone
import java.text.DateFormat
import java.util.Date
import com.example.kayara.CoordinatorKit as K

/**
 * President workspace in the approved redesign (same system as the Coordinator). Real organization data
 * and the existing command callbacks only; no reference or sample records enter production.
 */
internal object OrganizationWorkspaceScreens {
    private const val DAY = 86_400_000L
    private fun date(millis:Long)=if(millis>0)DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis)) else ""
    private fun days(ms:Long)=if(ms<=0)-1 else ((System.currentTimeMillis()-ms)/DAY).toInt().coerceAtLeast(0)
    private fun ago(ms:Long)=when(val d=days(ms)){-1->"";0->"today";1->"yesterday";else->"$d days ago"}
    private fun plural(n:Int,one:String,many:String=one+"s")="$n ${if(n==1)one else many}"
    private fun go(a:(OrganizationAction)->Unit,command:OrganizationCommand,id:String="",value:String=""):()->Unit={a(OrganizationAction(command,id,value))}

    /** Shared plain field (forms, document review, assignment dialog); unchanged by the redesign. */
    fun field(p:LinearLayout,id:Int,label:String,multiline:Boolean=false,value:String=""):EditText {
        val c=p.context
        val fieldLabel=CoordinatorUi.text(c,label,14f,true)
        CoordinatorUi.add(p,fieldLabel,4)
        return EditText(c).apply {
            this.id=id;fieldLabel.labelFor=id;hint=label;textSize=12f;setText(value);minimumHeight=CoordinatorUi.dp(c,48)
            setPadding(CoordinatorUi.dp(c,12),CoordinatorUi.dp(c,10),CoordinatorUi.dp(c,12),CoordinatorUi.dp(c,10))
            background=StudentHomeSurface.field(c)
            typeface=ResourcesCompat.getFont(c,R.font.poppins_regular)
            setTextColor(c.getColor(R.color.home_ink));setHintTextColor(c.getColor(R.color.home_secondary))
            inputType=android.text.InputType.TYPE_CLASS_TEXT or if(multiline)android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
            if(!multiline)setSingleLine() else minLines=3
            filters=arrayOf(android.text.InputFilter.LengthFilter(if(multiline)2000 else 100))
            CoordinatorUi.add(p,this)
        }
    }

    fun render(p:LinearLayout,page:OrganizationPage,d:OrganizationWorkspaceData,id:String,filter:Int,query:String,a:(OrganizationAction)->Unit,bar:LinearLayout?=null) {
        K.cancelSkeleton(p)
        p.removeAllViews()
        bar?.apply {removeAllViews();visibility=View.GONE}
        val required=OrganizationWorkspaceData.requiredSource(page)+"organization"
        if(required.any {it in d.failed}){
            K.revealIfWasLoading(p)
            K.state(p,R.drawable.co_ic_wifi_off,"Organization data couldn't load","Check your connection, then try again. Counts stay hidden until the data loads, so nothing shows a false zero.",
                "Try again" to go(a,OrganizationCommand.RETRY));return
        }
        if(required.any {it !in d.ready}){K.loading(p,"Loading organization workspace…",kind=PageSkeletons.president(page).kind);return}
        when(page){
            OrganizationPage.HOME->home(p,d,a)
            OrganizationPage.APPLICATIONS->applications(p,d,filter,query,a)
            OrganizationPage.APPLICATION->application(p,d,id,a=a,bar=bar)
            OrganizationPage.DOCUMENTS->documents(p,d,filter,query,a)
            OrganizationPage.OFFICERS->officers(p,d,a)
            OrganizationPage.ASSIGN->assign(p,d,id,query,a)
            OrganizationPage.RENEWAL->renewal(p,d,a)
            OrganizationPage.MESSAGES->messages(p,d,filter,a)
            OrganizationPage.PROFILE->profile(p,d,a)
            OrganizationPage.SETTINGS->settings(p,d)
        }
        K.revealIfWasLoading(p)
    }

    // ---------- shared ----------
    fun orgCode(d:OrganizationWorkspaceData)=d.organization?.text("shortCode").orEmpty().ifBlank {
        d.organization?.name.orEmpty().split(Regex("\\s+")).filter {it.isNotBlank()&&it.lowercase() !in setOf("of","and","the","&")}.take(4).joinToString("") {it.take(1)}.uppercase()
    }
    private fun applicantName(m:CoordinatorEntry)=m.text("fullName").ifBlank {m.text("studentName")}.ifBlank {"Student applicant"}
    private fun statusPill(c:Context,m:CoordinatorEntry)=when(m.status){
        "approved"->K.pill(c,"Approved",Pill.OK);"rejected"->K.pill(c,"Rejected",Pill.BAD);"revision"->K.pill(c,"Needs changes",Pill.VIOLET)
        else->if(m.text("approvalStage")=="coordinator")K.pill(c,"With the Coordinator",Pill.MUTED) else K.pill(c,"Pending",Pill.WARN)
    }
    /** The renewal requirements with the newest uploaded file for each, for the renewal academic year. */
    private fun renewalFiles(d:OrganizationWorkspaceData):List<Pair<FormDocument,CoordinatorEntry?>> {
        val target=d.renewalTerm
        val files=d.entries("renewalRequirements").filter {!it.flag("archived")&&it.text("academicYear")==target}
        return CoordinatorModel.renewalDocuments(d.renewal).mapIndexed {index,req->
            req to files.filter {(it.text("requirementId")==req.id||it.number("requirementNumber")==index+1L)&&it.text("fileUrl").isNotBlank()}.maxByOrNull {it.date}
        }
    }
    private fun renewalState(d:OrganizationWorkspaceData):Pair<String,Pill> {
        val r=d.renewal
        return when {
            r==null->"Not submitted" to Pill.WARN
            r.status=="approved"->"Approved" to Pill.OK
            CoordinatorModel.pending(r.status)->"In Coordinator review" to Pill.VIOLET
            r.status in setOf("rejected","revision","returned")->"Needs revision" to Pill.BAD
            else->"Not submitted" to Pill.WARN
        }
    }
    private fun renewalOpen(d:OrganizationWorkspaceData)=d.renewalTerm.isNotBlank()&&renewalState(d).first in setOf("Not submitted","Needs revision")
    private fun toSign(d:OrganizationWorkspaceData)=d.files.filter {DocumentSigning.needs(it.entry,d.uid)}
    private fun segment(c:Context,filled:Int,total:Int)=CoordinatorSegmentBar(c).apply {this.total=total;this.filled=filled}
    private fun signLabel(entry:CoordinatorEntry,uid:String)=DocumentSigning.label(entry,uid).let {if(it=="For Your Signature")"Your signature" else it}

    // ---------- Home ----------
    private fun home(p:LinearLayout,d:OrganizationWorkspaceData,a:(OrganizationAction)->Unit) {
        val c=p.context
        val wide=K.wide(c)&&!K.large(c)
        val left:LinearLayout;val right:LinearLayout
        if(wide){
            val columns=LinearLayout(c).apply {orientation=LinearLayout.HORIZONTAL}
            left=K.column(c);right=K.column(c)
            columns.addView(left,LinearLayout.LayoutParams(0,-2,1.05f).apply {marginEnd=K.dp(c,18)})
            columns.addView(right,LinearLayout.LayoutParams(0,-2,1f));K.add(p,columns,0)
        }else{left=p;right=p}
        val pending=d.pending.filter {it.text("approvalStage")!="coordinator"}
        val signatures=toSign(d)
        val packet=renewalFiles(d);val uploaded=packet.count {it.second!=null}
        val open=renewalOpen(d)
        val first=d.user?.text("firstName").orEmpty().ifBlank {d.user?.text("fullName").orEmpty().trim().substringBefore(' ')}.ifBlank {"President"}
        val parts=buildList {
            if(pending.isNotEmpty())add(plural(pending.size,"application"))
            if(signatures.isNotEmpty())add(plural(signatures.size,"signature"))
            if(open)add("your renewal packet")
        }
        val summary=if(parts.isEmpty())SpannableStringBuilder("Nothing needs you right now.") else SpannableStringBuilder("Waiting for you: ").apply {
            parts.forEachIndexed {i,part->
                if(i>0)append(if(i==parts.lastIndex)" and " else ", ")
                val start=length;append(part);if(!part.startsWith("your"))setSpan(StyleSpan(Typeface.BOLD),start,length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            };append(".")
        }
        // The shared greeting card (date, greeting, summary, campus photo on the right) is the same in every role
        // (user request 2026-11-18), so the President uses it too.
        K.hero(left,K.eyebrow(d.term),"${K.greeting(c)}, $first",summary)
        fun gem(res:Int,tone:Tone)=UniviaGlass.gem(c,res,UniviaGlass.Gem.of(tone),42)

        K.section(left,"Needs your action")
        if(parts.isEmpty())K.state(left,R.drawable.co_ic_check_circle,"You're all caught up","New applications, signature requests and renewal reminders appear here.",gap=20)
        else {
            val g=K.group(left,20)
            if(pending.isNotEmpty()){
                val waited=days(pending.minOf {it.number("dateApplied")?:it.date})
                val wait=when{waited<0->"";waited==0->"Arrived today";else->"Oldest waiting ${plural(waited,"day")}"}
                K.row(g,gem(R.drawable.co_ic_user_check,Tone.GREEN),"Membership applications",if(waited>=7)K.withIcon(c,R.drawable.co_ic_clock,c.getColor(R.color.co_warn),wait,12f) else wait,
                    K.count(c,pending.size),click=go(a,OrganizationCommand.APPLICATION,value="tab")).contentDescription="Membership applications, ${pending.size} waiting. $wait"
            }
            if(signatures.isNotEmpty()){
                val one=signatures.singleOrNull()
                K.row(g,gem(R.drawable.co_ic_pen,Tone.VIOLET),"Documents to sign",signatures.joinToString(", ") {it.entry.text("fileName").ifBlank {it.entry.text("requirementName")}},
                    K.count(c,signatures.size),click=if(one!=null)go(a,OrganizationCommand.DOCUMENT,one.path) else go(a,OrganizationCommand.DOCUMENT,value="tab")).contentDescription="Documents to sign, ${signatures.size}"
            }
            if(open)K.row(g,gem(R.drawable.co_ic_refresh,Tone.ORANGE),"Renewal packet","AY ${d.renewalTerm} · ${renewalState(d).first}",K.pill(c,"$uploaded of ${packet.size}",Pill.WARN),click=go(a,OrganizationCommand.RENEWAL))
        }

        // Tools hold places without a tab; Student Home keeps the President's own student access one tap away.
        // Glass tool cards (glossy icon, name, what it does) sit above the term figures, as in the approved mockup.
        K.section(right,"Tools",K.secondary(c,"Run your organization",11f))
        K.grid(right,listOf(
            UniviaGlass.tool(c,"Posts","Share updates",R.drawable.co_ic_megaphone,UniviaGlass.Gem.ORANGE,go(a,OrganizationCommand.POSTS)),
            UniviaGlass.tool(c,"Activities","Plan events",R.drawable.co_ic_calendar,UniviaGlass.Gem.ROSE,go(a,OrganizationCommand.EVENTS)),
            UniviaGlass.tool(c,"Membership form","Questions & files",R.drawable.co_ic_clipboard,UniviaGlass.Gem.VIOLET,go(a,OrganizationCommand.FORMS)),
            UniviaGlass.tool(c,"Org profile","Name, logo, cover",R.drawable.co_ic_sliders,UniviaGlass.Gem.BLUE,go(a,OrganizationCommand.ORGANIZATION_PROFILE),"Organization profile"),
            UniviaGlass.tool(c,"Files","Upload & sign",R.drawable.co_ic_folder,UniviaGlass.Gem.GREEN,go(a,OrganizationCommand.UPLOADS)),
            UniviaGlass.tool(c,"Student Home","Your student view",R.drawable.co_ic_home,UniviaGlass.Gem.TEAL,go(a,OrganizationCommand.STUDENT))
        ),if(K.large(c))2 else 3,bottom=20,equal=true)

        val approved=d.members.count {it.status=="approved"}
        val oldest=pending.maxOfOrNull {days(it.number("dateApplied")?:it.date)}?:0
        K.section(right,"This term",if(d.term.isBlank())null else K.secondary(c,"AY ${d.term}",11f))
        K.grid(right,listOf(
            K.metric(c,"Members",approved.toString(),"Approved members",R.drawable.co_ic_users,Tone.VIOLET,go(a,OrganizationCommand.MEMBERS)),
            K.metric(c,"Officers",d.officers.size.toString(),if(d.term.isBlank())"Current term" else "AY ${d.term}",R.drawable.co_ic_id_card,Tone.BLUE,go(a,OrganizationCommand.TAB,value="3")),
            K.metric(c,"Pending applications",pending.size.toString(),when{pending.isEmpty()->"None waiting";oldest>=7->"Oldest waiting $oldest days";else->"None older than a week"},R.drawable.co_ic_inbox,Tone.ORANGE,go(a,OrganizationCommand.APPLICATION,value="tab")),
            K.metric(c,"Renewal",if(d.renewalTerm.isBlank())"—" else "$uploaded/${packet.size}",if(d.renewalTerm.isBlank())"No renewal open" else renewalState(d).first,R.drawable.co_ic_refresh,Tone.GREEN,go(a,OrganizationCommand.RENEWAL))
        ),if(K.large(c))1 else 2,bottom=8)
    }

    // ---------- Requests (membership applications) ----------
    private fun applications(p:LinearLayout,d:OrganizationWorkspaceData,filter:Int,query:String,a:(OrganizationAction)->Unit) {
        val c=p.context
        val pendingView=filter==1
        val rows=d.applicants(filter,query).let {list->if(pendingView)list.sortedBy {it.number("dateApplied")?:it.date} else list}
        if(rows.isEmpty()){
            val narrowed=query.isNotBlank()||!pendingView
            K.state(p,R.drawable.co_ic_user_check,if(narrowed)"No requests match" else "No applications waiting",
                if(query.isNotBlank())"Nothing matches “${query.trim()}” in this view." else if(narrowed)"No requests match this filter or search." else "New membership applications from students appear here.",
                if(narrowed)"Show pending" to go(a,OrganizationCommand.FILTER,value="1") else null,gap=20)
        }else{
            K.add(p,K.secondary(c,plural(rows.size,"application")+if(pendingView)" · oldest first" else "",12f),8)
            val g=K.group(p,20)
            rows.forEach {m->
                val name=applicantName(m);val at=m.number("dateApplied")?:m.date;val waited=days(at)
                val age:CharSequence=if(m.status=="pending"&&waited>=7)K.withIcon(c,R.drawable.co_ic_clock,c.getColor(R.color.co_warn),"Waiting $waited days",12f) else ago(at).let {if(it.isBlank())"" else "Applied $it"}
                val hasFiles=parseSubmittedDocuments(m.values["submittedDocuments"]).isNotEmpty()
                val ageWithFiles=if(hasFiles){SpannableStringBuilder(age).apply {if(isNotEmpty())append(" · ");append("Files attached")}} else age
                val meta=SpannableStringBuilder(listOf(m.text("studentSchoolId"),m.text("course")).filter(String::isNotBlank).joinToString(" · ")).apply {if(ageWithFiles.isNotBlank()){if(isNotEmpty())append("\n");append(ageWithFiles)}}
                K.row(g,K.personAvatar(c,name,m.text("profileImageUrl")),name,meta,statusPill(c,m),below=true,click=go(a,OrganizationCommand.APPLICATION,m.id))
            }
        }
        K.section(p,"Application setup")
        val setup=K.group(p,8)
        K.row(setup,K.tile(c,R.drawable.co_ic_clipboard,Tone.SLATE),"Membership form","Questions and files applicants see",click=go(a,OrganizationCommand.FORMS))
        K.row(setup,K.tile(c,R.drawable.co_ic_file,Tone.SLATE),"Campus forms & documents","Published campus forms and templates",click=go(a,OrganizationCommand.CAMPUS_FORMS))
    }
    fun application(p:LinearLayout,d:OrganizationWorkspaceData,id:String,coordinator:Boolean=false,a:(OrganizationAction)->Unit,bar:LinearLayout?=null) {
        val c=p.context
        val m=d.members.firstOrNull {it.id==id}?:run {K.state(p,R.drawable.co_ic_info,"This application is unavailable","It may have been withdrawn or already decided. Go back to Requests.");return}
        val name=applicantName(m);val first=name.substringBefore(' ')
        val form=m.values["form"] as? Map<*,*>
        val settings=form?.get("settings") as? Map<*,*>
        val formTitle=listOf(form?.get("title")?.toString().orEmpty().ifBlank {"Membership Application"},(form?.get("version") as? Number)?.let {"version ${it.toInt()}"}.orEmpty()).filter(String::isNotBlank).joinToString(" · ")
        val awaitingCoordinator=m.text("approvalStage")=="coordinator"
        val needsCoordinator=settings?.get("requiresCoordinatorApproval")==true
        val at=m.number("dateApplied")?:m.date
        val card=K.card(p,20)
        K.identity(card,K.personAvatar(c,name,m.text("profileImageUrl"),48),name,listOf(m.text("studentSchoolId"),m.text("course"),m.text("yearLevel"),m.text("email")).filter(String::isNotBlank).joinToString(" · "))
        K.metaFlow(card,listOf(statusPill(c,m),K.fact(c,R.drawable.co_ic_clock,date(at).let {if(it.isBlank())"Applied" else "Applied $it"})),0)
        val reason=m.text("managerMessage").ifBlank {m.text("rejectionReason")}
        if(reason.isNotBlank()&&m.status in setOf("revision","rejected"))K.note(p,(if(m.status=="rejected")"Reason: " else "Requested changes: ")+reason,m.status=="rejected",20)

        m.text("applicationNote").takeIf(String::isNotBlank)?.let {K.section(p,"Applicant's note");K.prose(p,it,20)}
        // Answers are a server-made snapshot of the exact form version the student completed.
        val answers=(m.values["answerSummary"] as? List<*>)?.mapNotNull {it as? Map<*,*>}.orEmpty()
        if(answers.isNotEmpty()){
            K.section(p,"Answers",(form?.get("version") as? Number)?.let {K.secondary(c,"Version ${it.toInt()}",12f)})
            val g=K.group(p,20)
            answers.forEachIndexed {i,answer->
                if(i>0)g.addView(View(c).apply {setBackgroundColor(c.getColor(R.color.co_line))},LinearLayout.LayoutParams(-1,maxOf(1,K.dp(c,1))).apply {marginStart=K.dp(c,14);marginEnd=K.dp(c,14)})
                g.addView(K.column(c).apply {
                    setPadding(K.dp(c,16),K.dp(c,12),K.dp(c,16),K.dp(c,12))
                    addView(K.secondary(c,answer["label"]?.toString().orEmpty(),11f))
                    addView(K.text(c,answer["answer"]?.toString().orEmpty().ifBlank {"No answer"},13f),LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,3)})
                })
            }
        }
        val files=parseSubmittedDocuments(m.values["submittedDocuments"])
        val required=if(form!=null)emptyList() else parseRecruitmentRequirements(d.organization?.values?.get("recruitmentRequirements"))
        K.section(p,"Attachments")
        if(files.isEmpty()&&required.isEmpty())K.note(p,"No files are attached to this application.",true,20)
        else {
            val g=K.group(p,20)
            if(required.isNotEmpty())required.forEach {req->
                val file=files.firstOrNull {it.requirementId==req.id&&it.url.isNotBlank()}
                K.row(g,K.tile(c,R.drawable.co_ic_paperclip,Tone.SLATE),req.title,file?.fileName.orEmpty(),K.statusPill(c,if(file==null)"Missing" else "Uploaded"),
                    click=file?.let {go(a,OrganizationCommand.DOCUMENT,it.url,"attachment")})
            } else files.forEach {file->K.row(g,K.tile(c,R.drawable.co_ic_paperclip,Tone.SLATE),file.title,file.fileName,click=go(a,OrganizationCommand.DOCUMENT,file.url,"attachment"))}
        }
        val googleFormUrl=form?.get("googleFormUrl") as? String
        if(googleFormUrl!=null&&GoogleForms.valid(googleFormUrl)){
            K.section(p,"Google Form application")
            K.note(p,"The applicant reports submitting the Google Form. Check their response and match their university email or Student ID before approving.")
            val g=K.group(p,20)
            K.row(g,K.tile(c,R.drawable.co_ic_external,Tone.BLUE),"Open application form","The published form used for this request."){openUrl(c,googleFormUrl)}
            if(!coordinator)K.row(g,K.tile(c,R.drawable.co_ic_clipboard,Tone.SLATE),"Manage Google Forms","Open your form's Responses tab to review the submission."){openUrl(c,GoogleForms.HOME)}
        }

        K.section(p,"Progress")
        val steps=mutableListOf(Triple(Step.DONE,"Application sent",listOf(date(at),formTitle).filter(String::isNotBlank).joinToString(" · ")))
        when {
            awaitingCoordinator->{steps+=Triple(Step.DONE,"Approved by the President","");steps+=Triple(Step.NOW,"Coordinator decision","This form needs the Coordinator after the President.")}
            m.status=="pending"->steps+=Triple(Step.NOW,"Your review","Approve, reject or ask for changes below.")
            m.status=="revision"->steps+=Triple(Step.WARN,"Sent back for changes","Waiting for $first to resubmit.")
            m.status=="approved"->steps+=Triple(Step.DONE,"Approved","")
            else->steps+=Triple(Step.BAD,"Rejected","")
        }
        if(needsCoordinator&&!awaitingCoordinator&&m.status in setOf("pending","revision"))steps+=Triple(Step.TODO,"Coordinator decision","This form needs the Coordinator after your approval.")
        steps+=if(m.status=="approved")Triple(Step.DONE,"Member","$first can use the members chat and activities.") else Triple(Step.TODO,"Becomes a member",if(needsCoordinator)"After the Coordinator approves." else "After your approval.")
        K.steps(p,steps)
        // The existing decision and message handlers read this field; the reason sheets fill it first.
        val remarks=EditText(c).apply {this.id=R.id.orgWorkspaceRemarks;visibility=View.GONE}
        p.addView(remarks)
        if(!coordinator){
            K.add(p,K.button(c,"Message applicant",Style.SECONDARY,R.drawable.co_ic_message){
                K.reasonSheet(c,"Message $name","Your message goes to $first's private notifications.","Message","Write your remarks","Only this applicant sees it.","Send message",false){text->
                    remarks.setText(text);a(OrganizationAction(OrganizationCommand.MESSAGE_APPLICANT,id))}
            },8)
            K.fine(p,"Messages go to the student's private notifications.",8)
        }
        if(bar!=null&&m.status in setOf("pending","revision")&&(coordinator||!awaitingCoordinator)){
            fun sheet(command:OrganizationCommand,title:String,body:String,label:String,hint:String,destructive:Boolean)=K.reasonSheet(c,title,body,label,hint,"Shared with the applicant.","Continue",destructive){text->
                remarks.setText(text);a(OrganizationAction(command,id))}
            val buttons=mutableListOf(K.button(c,"Reject",Style.DANGER){sheet(OrganizationCommand.REJECT,"Reject $name?","$first is notified with your reason.","Reason for rejection","Explain why this application is rejected",true)})
            if(settings?.get("allowRevisions")!=false)buttons+=K.button(c,"Request changes",Style.SECONDARY){
                sheet(OrganizationCommand.REVISION,"Request changes?","$first can fix the form and resubmit with their earlier answers.","Requested changes","List what needs to change",false)}
            buttons+=K.button(c,"Approve",Style.PRIMARY,R.drawable.co_ic_check){remarks.setText("");a(OrganizationAction(OrganizationCommand.APPROVE,id))}
            bar.addView(K.decisionBar(c,buttons),LinearLayout.LayoutParams(-1,-2))
            bar.visibility=View.VISIBLE
        }
    }

    // ---------- Documents ----------
    private fun renewalCard(p:LinearLayout,d:OrganizationWorkspaceData,a:(OrganizationAction)->Unit) {
        if(d.renewalTerm.isBlank())return
        val c=p.context
        val packet=renewalFiles(d);val uploaded=packet.count {it.second!=null};val (label,tone)=renewalState(d)
        val card=K.card(p,20)
        K.identity(card,K.tile(c,R.drawable.co_ic_refresh,Tone.ORANGE),"AY ${d.renewalTerm} renewal","$uploaded of ${packet.size} uploaded",K.pill(c,label,tone),10)
        K.add(card,segment(c,uploaded,packet.size),14)
        K.add(card,K.button(c,"Open renewal packet",Style.SECONDARY,click=go(a,OrganizationCommand.RENEWAL)),0)
    }
    private fun documents(p:LinearLayout,d:OrganizationWorkspaceData,filter:Int,query:String,a:(OrganizationAction)->Unit) {
        val c=p.context
        if(filter==0&&query.isBlank())renewalCard(p,d,a)
        val files=d.documents(filter,query)
        if(files.isEmpty()){
            val narrowed=filter!=0||query.isNotBlank()
            K.state(p,R.drawable.co_ic_file,if(narrowed)"No documents match" else "No documents yet",if(narrowed)"Try another filter or search." else "Use Upload & manage files to add one.",
                if(narrowed)"Show all documents" to go(a,OrganizationCommand.FILTER,value="0") else null,gap=20)
        }else{
            K.add(p,K.secondary(c,plural(files.size,"document"),12f),8)
            val g=K.group(p,20)
            files.forEach {f->
                K.row(g,K.tile(c,R.drawable.co_ic_file,Tone.VIOLET),f.entry.text("fileName").ifBlank {f.entry.text("requirementName")}.ifBlank {"Submitted document"},
                    K.joinMeta(if(f.source=="renewalRequirements")"Renewal" else f.entry.text("documentCategory").ifBlank {"Organization document"},f.entry.text("academicYear"),date(f.entry.date)),
                    K.statusPill(c,signLabel(f.entry,d.uid)),below=true,click=go(a,OrganizationCommand.DOCUMENT,f.path))
            }
        }
        val tools=K.group(p,8)
        K.row(tools,K.tile(c,R.drawable.co_ic_folder,Tone.SLATE),"Upload & manage files","Upload files and request signatures",click=go(a,OrganizationCommand.UPLOADS))
        if((filter!=0||query.isNotBlank())&&d.renewalTerm.isNotBlank())K.row(tools,K.tile(c,R.drawable.co_ic_refresh,Tone.SLATE),"Renewal packet","AY ${d.renewalTerm}",click=go(a,OrganizationCommand.RENEWAL))
    }

    // ---------- Officers ----------
    private fun officers(p:LinearLayout,d:OrganizationWorkspaceData,a:(OrganizationAction)->Unit) {
        val c=p.context
        val list=d.officers.sortedBy {officerRank(it.text("position"),true)}
        K.section(p,"Current officers",K.link(c,"+ Assign") {a(OrganizationAction(OrganizationCommand.ASSIGN))})
        if(list.isEmpty())K.state(p,R.drawable.co_ic_users,"No officers yet","Assign approved members to positions for this academic year.","Assign officer" to go(a,OrganizationCommand.ASSIGN),gap=12)
        else {
            val g=K.group(p,12)
            list.forEach {m->
                val name=m.text("fullName").ifBlank {"Member"}
                val pos=m.text("position").ifBlank {"Officer"}
                K.row(g,K.personAvatar(c,name,m.text("profileImageUrl")),name+if(m.text("studentId")==d.uid)" (You)" else "",
                    m.text("officerTerm").let {if(it.isBlank())"Current term" else "AY $it"},K.pill(c,pos,Pill.VIOLET,false),click=go(a,OrganizationCommand.ASSIGN,m.id))
            }
        }
        K.fine(p,"The Coordinator assigns the President. Officers must be approved members; ending a term removes access to officer documents and the officers chat.",20)
        val history=d.members.flatMap {m->(m.values["officerHistory"] as? List<*>)?.mapNotNull {raw->(raw as? Map<*,*>)?.let {m to it}}.orEmpty()}
            .sortedByDescending {(it.second["assignedAt"] as? Number)?.toLong()?:0}
        K.section(p,"Change history")
        if(history.isEmpty())K.prose(p,"No officer changes recorded yet.",20)
        else {
            val g=K.group(p,20)
            history.take(12).forEach {(m,h)->
                val position=h["position"]?.toString().orEmpty()
                K.row(g,K.tile(c,R.drawable.co_ic_clock,Tone.SLATE),m.text("fullName").ifBlank {"Member"}+if(position.isBlank())" · position removed" else " · $position",
                    K.joinMeta(h["term"]?.toString()?.takeIf {it.isNotBlank()&&it!="null"}?.let {"AY $it"},date((h["assignedAt"] as? Number)?.toLong()?:0)))
            }
        }
        K.row(K.group(p,8),K.tile(c,R.drawable.co_ic_users,Tone.SLATE),"Members","Approved members and membership requests",click=go(a,OrganizationCommand.MEMBERS))
    }
    private fun assign(p:LinearLayout,d:OrganizationWorkspaceData,id:String,query:String,a:(OrganizationAction)->Unit) {
        val c=p.context
        val selected=d.members.firstOrNull {it.id==id&&it.status=="approved"}
        if(selected==null){
            val members=d.members.filter {it.status=="approved"&&d.matches(it,query)}.sortedBy {it.text("fullName").lowercase()}
            if(members.isEmpty())K.state(p,R.drawable.co_ic_search,"No approved members match","Only approved members can be officers. Try another name, school ID or email.",gap=20)
            else {
                K.add(p,K.secondary(c,"Choose an approved member · ${plural(members.size,"member")}",12f),8)
                val g=K.group(p,20)
                members.forEach {m->
                    val name=m.text("fullName").ifBlank {"Member"}
                    K.row(g,K.personAvatar(c,name,m.text("profileImageUrl")),name,K.joinMeta(m.text("studentSchoolId"),m.text("position").takeIf {m.text("role")=="officer"}),click=go(a,OrganizationCommand.ASSIGN,m.id))
                }
            }
            return
        }
        val name=selected.text("fullName").ifBlank {"Member"}
        val officer=selected.text("role")=="officer"
        val card=K.card(p,20)
        K.identity(card,K.personAvatar(c,name,selected.text("profileImageUrl"),48),name,K.joinMeta(selected.text("studentSchoolId"),selected.text("course")).toString(),
            K.pill(c,if(officer)selected.text("position").ifBlank {"Officer"} else "Approved member",if(officer)Pill.VIOLET else Pill.OK),0)
        val posChoices=listOf("Vice President","Secretary","Treasurer","Auditor","Public Information Officer","Business Manager","Representative","Committee Member")
        val posFlow=AccountScreens.Flow(c,K.dp(c,6),K.dp(c,6))
        val posChips=linkedMapOf<String,TextView>()
        val posEdit=K.inputField(p,R.id.orgWorkspacePosition,"Position",selected.text("position"),"e.g. Secretary",note="One person per position, except representatives and committee members.")
        fun paintPosChips(cur:String) {
            val norm=cur.trim().lowercase().replace("-"," ").replace(Regex("\\s+")," ")
            posChips.forEach {(opt,tv)->
                val on=opt.lowercase()==norm
                val taken=OfficerPositions.holder(d,opt,selected.id)!=null
                tv.text=if(taken)"$opt · taken" else opt
                tv.background=K.surface(c,if(on)CoordinatorSurface.SELECTED else CoordinatorSurface.RAISED,18f)
                tv.setTextColor(if(on)android.graphics.Color.WHITE else c.getColor(R.color.co_ink))
                tv.alpha=if(taken&&!on)0.55f else 1f
            }
        }
        posChoices.forEach {opt->
            val tv=K.text(c,opt,12f,1,c.getColor(R.color.co_ink)).apply {
                setPadding(K.dp(c,12),K.dp(c,7),K.dp(c,12),K.dp(c,7))
                isClickable=true;isFocusable=true
                setOnClickListener {posEdit.setText(opt);posEdit.setSelection(opt.length);paintPosChips(opt)}
                CoordinatorUi.interactive(this,18,choice=true)
            }
            posChips[opt]=tv;posFlow.addView(tv)
        }
        paintPosChips(posEdit.text.toString())
        val posIdx=p.indexOfChild(posEdit)
        if(posIdx>=0)p.addView(posFlow,posIdx,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=K.dp(c,8)})
        posEdit.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,d:Int)=Unit
            override fun onTextChanged(s:CharSequence?,a:Int,b:Int,d:Int)=Unit
            override fun afterTextChanged(s:android.text.Editable?)=paintPosChips(s?.toString().orEmpty())
        })
        val termEdit=K.inputField(p,R.id.orgWorkspaceTerm,"Academic year",selected.text("officerTerm").ifBlank {d.term},"YYYY-YYYY",note=if(d.term.isBlank())"Use the format 2026-2027." else "The current academic year is ${d.term}.")
        val termChoices=listOf(d.term,d.renewalTerm).filter {it.isNotBlank()&&OrganizationWorkspaceData.validTerm(OrganizationWorkspaceData.normalizedTerm(it))}.distinct()
        if(termChoices.isNotEmpty()){
            val termFlow=AccountScreens.Flow(c,K.dp(c,6),K.dp(c,6))
            val termChips=linkedMapOf<String,TextView>()
            fun paintTermChips(cur:String) {
                val n=OrganizationWorkspaceData.normalizedTerm(cur)
                termChips.forEach {(opt,tv)->
                    val on=OrganizationWorkspaceData.normalizedTerm(opt)==n
                    tv.background=K.surface(c,if(on)CoordinatorSurface.SELECTED else CoordinatorSurface.RAISED,18f)
                    tv.setTextColor(if(on)android.graphics.Color.WHITE else c.getColor(R.color.co_ink))
                }
            }
            termChoices.forEach {opt->
                val tv=K.text(c,"AY $opt",12f,1,c.getColor(R.color.co_ink)).apply {
                    setPadding(K.dp(c,12),K.dp(c,7),K.dp(c,12),K.dp(c,7))
                    isClickable=true;isFocusable=true
                    setOnClickListener {termEdit.setText(opt);termEdit.setSelection(opt.length);paintTermChips(opt)}
                    CoordinatorUi.interactive(this,18,choice=true)
                }
                termChips[opt]=tv;termFlow.addView(tv)
            }
            paintTermChips(termEdit.text.toString())
            val termIdx=p.indexOfChild(termEdit)
            if(termIdx>=0)p.addView(termFlow,termIdx,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=K.dp(c,8)})
            termEdit.addTextChangedListener(object:android.text.TextWatcher{
                override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,d:Int)=Unit
                override fun onTextChanged(s:CharSequence?,a:Int,b:Int,d:Int)=Unit
                override fun afterTextChanged(s:android.text.Editable?)=paintTermChips(s?.toString().orEmpty())
            })
        }
        K.note(p,"The position applies to this organization and academic year. The member is notified and can open the Officer workspace. President access is assigned separately by the Coordinator.",gap=16)
        K.add(p,K.button(c,if(officer)"Save position" else "Assign officer",Style.PRIMARY,R.drawable.co_ic_check,go(a,OrganizationCommand.SAVE_OFFICER,selected.id)),10)
        if(officer)K.add(p,K.button(c,"End term",Style.DANGER,click=go(a,OrganizationCommand.REMOVE_OFFICER,selected.id)),10)
    }

    // ---------- Renewal ----------
    private fun renewal(p:LinearLayout,d:OrganizationWorkspaceData,a:(OrganizationAction)->Unit) {
        val c=p.context
        if(d.renewalTerm.isBlank()){K.state(p,R.drawable.co_ic_refresh,"No renewal is open","The Coordinator opens renewals for each academic year.");return}
        val packet=renewalFiles(d);val uploadedFiles=packet.mapNotNull {it.second};val uploaded=uploadedFiles.size;val (label,tone)=renewalState(d)
        val unsigned=uploadedFiles.count {f->!DocumentSigning.cancelled(f)&&DocumentSigning.required(f).any {s->s.status!="signed"}}
        val signedCount=uploadedFiles.size-unsigned
        val card=K.card(p,20)
        K.identity(card,K.orgAvatar(c,d.organization,48),d.organization?.name.orEmpty(),"Renewing for AY ${d.renewalTerm}")
        val pills=mutableListOf<View>(K.pill(c,label,tone))
        if(uploadedFiles.isNotEmpty())pills+=K.pill(c,"$signedCount/${uploadedFiles.size} signed",if(unsigned==0)Pill.OK else Pill.VIOLET,false)
        K.metaFlow(card,pills,12)
        val head=K.hRow(c)
        head.addView(K.secondary(c,"Requirements uploaded",12f),LinearLayout.LayoutParams(0,-2,1f))
        head.addView(K.text(c,"$uploaded of ${packet.size}",12f,1,c.getColor(R.color.co_deep)))
        K.add(card,head,8);K.add(card,segment(c,uploaded,packet.size),0)
        d.renewal?.text("rejectionReason")?.takeIf(String::isNotBlank)?.let {K.note(p,"Review feedback: $it",true,20)}
        val missing=packet.filter {it.second==null&&it.first.required}
        val open=renewalOpen(d)
        K.section(p,"Requirements",if(open&&missing.isNotEmpty())K.secondary(c,"Tap missing row to upload",11.5f) else null)
        val g=K.group(p,20)
        packet.forEach {(req,file)->
            if(file==null)K.row(g,K.tile(c,R.drawable.co_ic_dashed,Tone.SLATE),req.title,if(req.required)"Not uploaded yet" else "Optional · not uploaded",K.pill(c,if(open)"Upload" else "Missing",if(req.required)Pill.WARN else Pill.MUTED),below=true,
                click=if(open)go(a,OrganizationCommand.RENEWAL,value="submit") else null)
            else K.row(g,K.tile(c,R.drawable.co_ic_check,Tone.GREEN),req.title,file.text("fileName"),K.statusPill(c,signLabel(file,d.uid)),below=true,
                click=go(a,OrganizationCommand.DOCUMENT,"renewalRequirements/${file.id}"))
        }
        if(open&&(missing.isNotEmpty()||unsigned>0))K.note(p,"Before submitting, "+listOfNotNull(missing.size.takeIf {it>0}?.let {"upload ${plural(it,"requirement")}"},unsigned.takeIf {it>0}?.let {"collect signatures on ${plural(it,"document")}"})
            .joinToString(" and ")+".",true,14)
        if(open)K.add(p,K.button(c,if(missing.isEmpty())"Submit renewal" else "Upload requirements",Style.PRIMARY,R.drawable.co_ic_check,go(a,OrganizationCommand.RENEWAL,value="submit")),10)
        else K.note(p,if(label=="Approved")"This renewal was approved." else "Submitted. The Coordinator reviews the packet and can ask for a revision.",gap=14)
        K.fine(p,"Submitting needs every required file and every requested organization signature. Signatures can be added in any order.",8)
    }

    // ---------- Messages ----------
    private fun messages(p:LinearLayout,d:OrganizationWorkspaceData,filter:Int,a:(OrganizationAction)->Unit) {
        val c=p.context
        val g=K.group(p,12)
        val name=d.organization?.name.orEmpty()
        if(filter==0||filter==1)K.row(g,K.orgAvatar(c,d.organization),"Members",listOf(name,"All approved members").filter(String::isNotBlank).joinToString(" · "),click=go(a,OrganizationCommand.CHAT))
        if(filter==0||filter==2)K.row(g,K.tile(c,R.drawable.co_ic_id_card,Tone.BLUE),"Officers & management","Current officers and the President",click=go(a,OrganizationCommand.CHAT,value="officers"))
        if(filter==0||filter==3)K.row(g,K.tile(c,R.drawable.co_ic_users,Tone.VIOLET),"Coordinator & Organization Managers","The Coordinator and every organization's President",click=go(a,OrganizationCommand.MANAGER_CHAT))
        K.fine(p,"Univia uses group conversations only: members, officers, and the Coordinator with organization managers.",8)
    }

    // ---------- Profile and settings (shared AccountScreens layout, the same in every role) ----------
    private fun profile(p:LinearLayout,d:OrganizationWorkspaceData,a:(OrganizationAction)->Unit) {
        val user=d.user
        val name=user?.text("fullName").orEmpty().ifBlank {"President"}
        val org=d.organization?.name.orEmpty()
        AccountScreens.identity(p,name,user?.text("profileImageUrl").orEmpty(),user?.text("studentId").orEmpty(),user?.text("email").orEmpty(),
            listOf("President" to Pill.VIOLET,orgCode(d).ifBlank {org} to Pill.OUTLINE),
            listOf(AccountScreens.Fact(R.drawable.co_ic_calendar,Tone.VIOLET,"Active term",d.term.ifBlank {"Not set"}),
                AccountScreens.Fact(R.drawable.co_ic_shield,Tone.BLUE,"Access level","Org manager"))) {AccountScreens.openPhoto(p.context)}
        AccountScreens.links(p,"Workspace",listOf(
            AccountScreens.switchLink(K.joinMeta(org,"President").toString(),go(a,OrganizationCommand.SWITCH)),
            AccountScreens.Link(R.drawable.co_ic_home,Tone.BLUE,"Student Home","Your own memberships and applications",action=go(a,OrganizationCommand.STUDENT)),
            AccountScreens.Link(R.drawable.co_ic_shield,Tone.GREEN,"Organization profile","Name, logo, cover photo and posts",action=go(a,OrganizationCommand.ORGANIZATION_PROFILE))))
        AccountScreens.footer(p,go(a,OrganizationCommand.SETTINGS),{
            AccountScreens.help(p.context,"Review membership applications in Requests, request and record signatures in Documents, assign officers in Officers, and submit the renewal packet from Documents. Organization access is assigned by the Coordinator.")
        },go(a,OrganizationCommand.LOGOUT),user?.text("email").orEmpty())
    }
    private fun settings(p:LinearLayout,d:OrganizationWorkspaceData)=AccountScreens.settings(p,d.user?.text("email").orEmpty())
}
