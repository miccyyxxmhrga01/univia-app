package com.example.kayara

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.View
import android.widget.*
import com.example.kayara.CoordinatorKit.Pill
import com.example.kayara.CoordinatorKit.Style
import com.example.kayara.CoordinatorKit.Tone
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.kayara.CoordinatorKit as K

/** Officer workspace in the approved redesign (same system as the Coordinator and President). Real assignments only. */
internal object OfficerWorkspaceScreens {
    private const val DAY = 86_400_000L
    private fun date(value:Long)=if(value>0)DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(value)) else ""
    private fun short(value:Long)=if(value>0)SimpleDateFormat("MMM d",Locale.getDefault()).format(Date(value)) else ""
    private fun plural(n:Int,one:String,many:String=one+"s")="$n ${if(n==1)one else many}"
    private fun go(a:(OfficerAction)->Unit,command:OfficerCommand,id:String="",value:String=""):()->Unit={a(OfficerAction(command,id,value))}
    /** Whole days until a due date (negative when overdue), by calendar day. */
    private fun daysUntil(due:Long):Int {
        val start=java.util.Calendar.getInstance().apply {set(java.util.Calendar.HOUR_OF_DAY,0);set(java.util.Calendar.MINUTE,0);set(java.util.Calendar.SECOND,0);set(java.util.Calendar.MILLISECOND,0)}.timeInMillis
        return Math.floorDiv(due-start,DAY).toInt()
    }

    fun render(p:LinearLayout,page:OfficerPage,d:OfficerWorkspaceData,id:String,filter:Int,query:String,a:(OfficerAction)->Unit,bar:LinearLayout?=null){
        p.removeAllViews()
        bar?.apply {removeAllViews();visibility=View.GONE}
        if(d.failed.isNotEmpty()){K.state(p,R.drawable.co_ic_wifi_off,"Officer data couldn't load","Check your connection, then try again. Counts stay hidden until the data loads, so nothing shows a false zero.","Try again" to go(a,OfficerCommand.RETRY));return}
        if(!d.ready.containsAll(setOf("memberships","organizations"))){K.loading(p,"Checking your officer assignments…",3,PageSkeletons.officer(page).kind);return}
        if(d.organization==null||d.membership==null){
            K.state(p,R.drawable.co_ic_id_card,"No current officer assignment","Your organization's President can assign you a position and academic year. Your Student access is unchanged.","Go to Student Home" to go(a,OfficerCommand.STUDENT));return
        }
        if(!d.ready.containsAll(OfficerWorkspaceData.sources)){K.loading(p,"Loading officer workspace…",kind=PageSkeletons.officer(page).kind);return}
        when(page){
            OfficerPage.HOME->home(p,d,a)
            OfficerPage.TASKS->tasks(p,d,filter,query,a)
            OfficerPage.TASK->task(p,d,id,a,bar)
            OfficerPage.DOCUMENTS->documents(p,d,filter,query,a)
            OfficerPage.HISTORY->history(p,d,filter,query,a)
            OfficerPage.MESSAGES->messages(p,d,filter,query,a)
            OfficerPage.PROFILE->profile(p,d,a)
            OfficerPage.SETTINGS->settings(p,d)
        }
    }

    // ---------- shared ----------
    private fun term(d:OfficerWorkspaceData)=d.membership!!.text("officerTerm").ifBlank {d.organization!!.text("currentAcademicYear")}
    private fun code(d:OfficerWorkspaceData)=d.organization!!.text("shortCode").ifBlank {
        d.organization.name.split(Regex("\\s+")).filter {it.isNotBlank()&&it.lowercase() !in setOf("of","and","the","&")}.take(4).joinToString("") {it.take(1)}.uppercase()
    }
    private fun lead(c:Context,t:OfficerTask)=when {
        t.completed&&!t.toSign&&!t.forReview->K.tile(c,R.drawable.co_ic_check,Tone.GREEN)
        t.forReview->K.tile(c,R.drawable.co_ic_clipboard,Tone.BLUE)
        t.toSign->K.tile(c,R.drawable.co_ic_pen,Tone.VIOLET)
        else->K.tile(c,R.drawable.co_ic_file,Tone.SLATE)
    }
    private fun duePill(c:Context,t:OfficerTask):TextView {
        if(!(t.toSign||t.forReview))return K.statusPill(c,if(t.label=="Done")(if(t.mine?.status=="signed")"Signed" else "Reviewed") else t.label)
        if(t.blocked)return K.pill(c,"After reviews",Pill.WARN)
        if(t.dueAt<=0)return K.pill(c,if(t.forReview)"For review" else "To sign",Pill.VIOLET)
        val n=daysUntil(t.dueAt)
        return when {
            n<0->K.pill(c,"Overdue",Pill.BAD)
            n==0->K.pill(c,"Due today",Pill.WARN)
            n==1->K.pill(c,"Due tomorrow",Pill.WARN)
            else->K.pill(c,"Due ${short(t.dueAt)}",Pill.OUTLINE)
        }
    }
    private fun taskRow(g:LinearLayout,t:OfficerTask,a:(OfficerAction)->Unit){
        val c=g.context
        K.row(g,lead(c,t),t.title,K.joinMeta(if(t.forReview)"Review" else if(t.toSign)"Sign" else t.label,t.file.entry.text("academicYear").let {if(it.isBlank())"" else "AY $it"}),
            duePill(c,t),below=true,click=go(a,OfficerCommand.TASK,t.file.path))
    }
    private fun result(t:OfficerTask):String {
        val mine=t.mine;val review=t.review
        fun quoted(r:OfficerReview)=r.remarks.takeIf(String::isNotBlank)?.let {" “$it”"}.orEmpty()
        return when {
            mine?.status=="signed"->"You signed on ${date(mine.signedAt).ifBlank {"a recorded date"}}."
            review?.status=="reviewed"->"You marked this reviewed on ${date(review.respondedAt).ifBlank {"a recorded date"}}."+quoted(review)
            review?.status=="rejected"->"You requested changes on ${date(review.respondedAt).ifBlank {"a recorded date"}}."+quoted(review)
            else->""
        }
    }

    // ---------- Home ----------
    private fun home(p:LinearLayout,d:OfficerWorkspaceData,a:(OfficerAction)->Unit){
        val c=p.context
        val wide=K.wide(c)&&!K.large(c)
        val left:LinearLayout;val right:LinearLayout
        if(wide){
            val columns=LinearLayout(c).apply {orientation=LinearLayout.HORIZONTAL}
            left=K.column(c);right=K.column(c)
            columns.addView(left,LinearLayout.LayoutParams(0,-2,1.05f).apply {marginEnd=K.dp(c,18)})
            columns.addView(right,LinearLayout.LayoutParams(0,-2,1f));K.add(p,columns,0)
        }else{left=p;right=p}
        val pending=d.tasks.filter {it.toSign||it.forReview}.sortedBy {it.dueAt.takeIf {due->due>0}?:Long.MAX_VALUE}
        val first=d.profile?.text("firstName").orEmpty().ifBlank {d.profile?.text("fullName").orEmpty().trim().substringBefore(' ')}.ifBlank {"Officer"}
        val nearest=pending.firstOrNull {it.dueAt>0}
        val summary=if(pending.isEmpty())SpannableStringBuilder("You're all caught up on reviews and signatures.") else SpannableStringBuilder().apply {
            val lead=plural(pending.size,"task");append(lead);setSpan(StyleSpan(Typeface.BOLD),0,lead.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(if(pending.size==1)" needs you." else " need you.")
            nearest?.let {append(" The nearest is due ${when(daysUntil(it.dueAt)){0->"today";1->"tomorrow";else->short(it.dueAt)}}.")}
        }
        K.hero(left,K.eyebrow(term(d)),"${K.greeting(c)}, $first",summary)
        K.section(left,"Your assignment")
        K.row(K.group(left,20),K.orgAvatar(c,d.organization),d.organization!!.name,K.joinMeta(d.membership!!.text("position"),term(d).let {if(it.isBlank())"" else "AY $it"}),
            K.pill(c,"Current",Pill.OK),click=go(a,OfficerCommand.ORGANIZATION))
        K.section(left,"Needs your action",if(pending.isNotEmpty())K.count(c,pending.size) else null)
        if(pending.isEmpty())K.state(left,R.drawable.co_ic_check_circle,"You're all caught up","Reviews and signatures assigned to you appear here.",gap=20)
        else {val g=K.group(left,20);pending.forEach {taskRow(g,it,a)}}

        K.section(right,"Tools")
        K.grid(right,listOf(
            K.tool(c,"Documents",R.drawable.co_ic_file,Tone.VIOLET,go(a,OfficerCommand.DOCUMENTS)),
            K.tool(c,"Officers chat",R.drawable.co_ic_message,Tone.BLUE,go(a,OfficerCommand.CHAT,value="officers")),
            K.tool(c,"Student Home",R.drawable.co_ic_home,Tone.GREEN,go(a,OfficerCommand.STUDENT))
        ),if(K.large(c))2 else 3,bottom=20,equal=true)
        val recent=d.history(0,"").take(3)
        K.section(right,"Recent activity",K.link(c,"Document history",go(a,OfficerCommand.HISTORY)))
        if(recent.isEmpty())K.prose(right,"Your recorded reviews and signatures appear here.",8)
        else {
            val g=K.group(right,8)
            recent.forEach {e->K.row(g,K.tile(c,when(e.status){"Signed"->R.drawable.co_ic_pen;"Assigned"->R.drawable.co_ic_clock;"Rejected"->R.drawable.co_ic_alert;else->R.drawable.co_ic_check},
                when(e.status){"Rejected"->Tone.ROSE;"Assigned"->Tone.SLATE;else->Tone.GREEN}),e.title,K.joinMeta(e.detail.substringBefore('\n'),short(e.at)),click=go(a,OfficerCommand.OPEN,e.file.path))}
        }
    }

    // ---------- Tasks ----------
    private fun tasks(p:LinearLayout,d:OfficerWorkspaceData,filter:Int,query:String,a:(OfficerAction)->Unit){
        val c=p.context
        val list=d.tasks(filter,query)
        if(list.isEmpty()){
            val narrowed=filter!=0||query.isNotBlank()
            K.state(p,R.drawable.co_ic_clipboard,if(narrowed)"No tasks match" else "No tasks yet",if(narrowed)"No tasks match this view." else "Reviews and signatures assigned to you appear here.",
                if(narrowed)"Show all tasks" to go(a,OfficerCommand.FILTER,value="0") else null,gap=20);return
        }
        if(filter==0){
            val todo=list.filter {it.toSign||it.forReview};val done=list.filterNot {it.toSign||it.forReview}
            if(todo.isNotEmpty()){K.section(p,"To do",K.count(c,todo.size));val g=K.group(p,20);todo.forEach {taskRow(g,it,a)}}
            if(done.isNotEmpty()){K.section(p,"Done");val g=K.group(p,20);done.forEach {taskRow(g,it,a)}}
        }else{
            K.add(p,K.secondary(c,plural(list.size,"task"),12f),8)
            val g=K.group(p,20);list.forEach {taskRow(g,it,a)}
        }
    }
    private fun task(p:LinearLayout,d:OfficerWorkspaceData,id:String,a:(OfficerAction)->Unit,bar:LinearLayout?){
        val c=p.context
        val t=d.tasks.firstOrNull {it.file.path==id}?:run {K.state(p,R.drawable.co_ic_info,"This task is unavailable","It may have been cancelled or reassigned. Go back to My tasks to check your assignments.");return}
        val card=K.card(p,20)
        K.identity(card,lead(c,t),t.title,K.joinMeta(code(d),t.file.entry.text("academicYear").ifBlank {term(d)}.let {if(it.isBlank())"" else "AY $it"},d.membership!!.text("position")).toString())
        K.metaFlow(card,listOfNotNull(duePill(c,t),t.dueAt.takeIf {it>0}?.let {K.fact(c,R.drawable.co_ic_calendar,"Due ${date(it)}")}),12)
        K.add(card,K.text(c,t.description.ifBlank {"Your organization requested your "+if(t.forReview)"review of this document." else "signature on this document."},13f).apply {setLineSpacing(K.dp(c,3).toFloat(),1f)},0)
        val done=result(t)
        if(done.isNotBlank()&&!t.toSign&&!t.forReview)K.note(p,done,false,20)
        else if(t.blocked)K.note(p,"You can sign after the required reviews are recorded. Signatures can then be added in any order.",true,20)
        K.section(p,"Document")
        val g=K.group(p,20)
        K.row(g,K.tile(c,R.drawable.co_ic_file,Tone.VIOLET),"Open document","Preview the pages"+if(t.toSign&&!t.blocked)", then draw your signature" else "",click=go(a,OfficerCommand.OPEN,id))
        K.row(g,K.tile(c,R.drawable.co_ic_users,Tone.BLUE),"Signature flow","Reviewers, signers and their status",click=go(a,OfficerCommand.OPEN,id,"flow"))
        K.section(p,"Details")
        K.kv(p,listOf("Organization" to d.organization!!.name,"Academic year" to t.file.entry.text("academicYear").ifBlank {term(d)}.ifBlank {"Not set"},
            "Your position" to d.membership.text("position"),"Due date" to date(t.dueAt).ifBlank {"No due date"}),20)
        t.review?.remarks?.takeIf(String::isNotBlank)?.let {K.section(p,"Your review remarks");K.prose(p,it,20)}
        K.fine(p,"Reviews come first. After that, signatures can be added in any order. Decisions are recorded against your verified account.",8)
        if(bar==null)return
        val buttons=when {
            t.forReview->listOf(
                K.button(c,"Request changes",Style.DANGER){
                    K.reasonSheet(c,"Request changes?","The President sees your remarks. Signing stays closed until a new version is uploaded.","What needs to change","Explain what to fix","Visible to everyone on this document.","Request changes",true){text->
                        a(OfficerAction(OfficerCommand.REVIEW,id,"rejected",text))}
                },
                K.button(c,"Approve",Style.PRIMARY,R.drawable.co_ic_check){
                    K.infoSheet(c,"Mark this document reviewed?","Your review is recorded against your account. Signing opens once every review is recorded.","Mark reviewed" to {a(OfficerAction(OfficerCommand.REVIEW,id,"reviewed"))})
                })
            t.toSign->listOf(K.button(c,"Sign document",Style.PRIMARY,R.drawable.co_ic_pen,go(a,OfficerCommand.OPEN,id)).apply {isEnabled=!t.blocked})
            else->emptyList()
        }
        if(buttons.isNotEmpty()){bar.addView(K.decisionBar(c,buttons),LinearLayout.LayoutParams(-1,-2));bar.visibility=View.VISIBLE}
    }

    // ---------- Documents and history ----------
    private fun documents(p:LinearLayout,d:OfficerWorkspaceData,filter:Int,query:String,a:(OfficerAction)->Unit){
        val c=p.context
        val files=d.documents(filter,query)
        if(files.isEmpty()){
            val narrowed=filter!=0||query.isNotBlank()
            K.state(p,R.drawable.co_ic_file,if(narrowed)"No documents match" else "No documents yet",if(narrowed)"No organization documents match this filter or search." else "No organization documents are shared with officers yet.",
                if(narrowed)"Show all documents" to go(a,OfficerCommand.FILTER,value="0") else null,gap=20)
        }else{
            K.add(p,K.secondary(c,plural(files.size,"document"),12f),8)
            val g=K.group(p,20)
            files.forEach {f->
                val review=DocumentReviews.required(f.entry).firstOrNull {it.userId==d.uid}
                val label=when {review?.status=="pending"&&!DocumentReviews.cancelled(f.entry)->"Your review";review?.status=="rejected"->"Review rejected";else->DocumentSigning.label(f.entry,d.uid).let {if(it=="For Your Signature")"Your signature" else it}}
                K.row(g,K.tile(c,R.drawable.co_ic_file,Tone.VIOLET),f.entry.text("fileName").ifBlank {f.entry.text("requirementName")}.ifBlank {"Organization document"},
                    K.joinMeta(if(f.source=="renewalRequirements")"Renewal" else f.entry.text("documentCategory"),f.entry.text("academicYear").let {if(it.isBlank())"" else "AY $it"}),
                    K.statusPill(c,label),below=true,click=go(a,OfficerCommand.OPEN,f.path))
            }
        }
        K.row(K.group(p,8),K.tile(c,R.drawable.co_ic_clock,Tone.SLATE),"Document history","Your recorded reviews and signatures",click=go(a,OfficerCommand.HISTORY))
    }
    private fun history(p:LinearLayout,d:OfficerWorkspaceData,filter:Int,query:String,a:(OfficerAction)->Unit){
        val c=p.context
        val events=d.history(filter,query)
        if(events.isEmpty()){K.state(p,R.drawable.co_ic_clock,"No activity in this view","Your recorded reviews and signatures appear here.",if(filter!=0||query.isNotBlank())"Show all" to go(a,OfficerCommand.FILTER,value="0") else null);return}
        val g=K.group(p,20)
        events.forEach {e->
            K.row(g,K.tile(c,when(e.status){"Signed"->R.drawable.co_ic_pen;"Assigned"->R.drawable.co_ic_clock;"Rejected"->R.drawable.co_ic_alert;else->R.drawable.co_ic_check},
                when(e.status){"Rejected"->Tone.ROSE;"Assigned"->Tone.SLATE;else->Tone.GREEN}),e.title,K.joinMeta(e.detail.replace('\n',' '),date(e.at)),
                K.statusPill(c,e.status),below=true,click=go(a,OfficerCommand.OPEN,e.file.path))
        }
    }

    // ---------- Messages ----------
    private fun messages(p:LinearLayout,d:OfficerWorkspaceData,filter:Int,query:String,a:(OfficerAction)->Unit){
        val c=p.context
        val org=d.organization!!.name
        val rows=listOf(Triple("Officers & management","$org · current officers and the President",true),Triple("Members","$org · all approved members",false))
            .filter {(title,sub,officers)->(filter==0||(filter==1)==officers)&&"$title $sub".contains(query.trim(),true)}
        if(rows.isEmpty())K.state(p,R.drawable.co_ic_message,"No conversations match","Try another name.",gap=12)
        else {
            val g=K.group(p,12)
            rows.forEach {(title,sub,officers)->K.row(g,if(officers)K.tile(c,R.drawable.co_ic_id_card,Tone.BLUE) else K.orgAvatar(c,d.organization),title,sub,click=go(a,OfficerCommand.CHAT,value=if(officers)"officers" else "members"))}
        }
        K.fine(p,"These are organization group conversations. Everyone authorized for the group can read its messages.",8)
    }

    // ---------- Profile and settings (shared AccountScreens layout, the same in every role) ----------
    private fun profile(p:LinearLayout,d:OfficerWorkspaceData,a:(OfficerAction)->Unit){
        val user=d.profile;val name=user?.text("fullName").orEmpty().ifBlank {"Organization officer"}
        // The assignment (organization, position, academic year) is shown once: pills, the Active term tile and Switch workspace.
        val position=d.membership!!.text("position").ifBlank {"Officer"}
        AccountScreens.identity(p,name,user?.text("profileImageUrl").orEmpty(),user?.text("studentId").orEmpty(),user?.text("email").orEmpty(),
            listOf(position to Pill.VIOLET,code(d).ifBlank {d.organization!!.name} to Pill.OUTLINE),
            listOf(AccountScreens.Fact(R.drawable.co_ic_calendar,Tone.VIOLET,"Active term",term(d).ifBlank {"Not set"}),
                AccountScreens.Fact(R.drawable.co_ic_shield,Tone.BLUE,"Access level","Officer"))) {AccountScreens.openPhoto(p.context)}
        AccountScreens.links(p,"Workspace",listOf(
            AccountScreens.switchLink(K.joinMeta(d.organization!!.name,position).toString(),go(a,OfficerCommand.SWITCH)),
            AccountScreens.Link(R.drawable.co_ic_home,Tone.BLUE,"Student Home","Your own memberships and applications",action=go(a,OfficerCommand.STUDENT)),
            AccountScreens.Link(R.drawable.co_ic_clock,Tone.GREEN,"Document history","Your recorded reviews and signatures",action=go(a,OfficerCommand.HISTORY))))
        AccountScreens.footer(p,go(a,OfficerCommand.SETTINGS),{
            AccountScreens.help(p.context,"Your position and academic year are assigned by your organization's President. Reviews and signatures are recorded against your verified account; signatures are drawn and can be added in any order after the required reviews.")
        },go(a,OfficerCommand.LOGOUT),user?.text("email").orEmpty())
    }
    private fun settings(p:LinearLayout,d:OfficerWorkspaceData)=AccountScreens.settings(p,d.profile?.text("email").orEmpty())
}
