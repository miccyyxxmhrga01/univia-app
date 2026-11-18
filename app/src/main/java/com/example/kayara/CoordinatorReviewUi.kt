package com.example.kayara

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.example.kayara.CoordinatorKit.Pill
import com.example.kayara.CoordinatorKit.Style
import com.example.kayara.CoordinatorKit.Tone
import com.example.kayara.CoordinatorKit as K

/**
 * Renewal review in the approved redesign: summary, one progress segment per requirement, documents,
 * per-document signatures and a fixed decision bar. RenewalReviewActivity keeps its existing transactions.
 */
internal object CoordinatorReviewUi {
    fun build(activity:Activity,c:android.content.Context=activity):View {
        val frame=FrameLayout(c).apply {background=StudentBackdropDrawable(resources,true)}
        val scroll=NestedScrollView(c).apply {isFillViewport=true;clipToPadding=false}
        val root=K.column(c).apply {setPadding(K.dp(c,16),K.dp(c,8),K.dp(c,16),K.dp(c,120))}
        scroll.addView(root)
        frame.addView(scroll,FrameLayout.LayoutParams(-1,-1))
        K.header(root,"Renewal review",back={activity.finish()})
        ((root.getChildAt(0) as? LinearLayout)?.getChildAt(0))?.id=R.id.btnBack

        val card=K.card(root,20).apply {id=R.id.coRenewalSummary}
        val identity=K.hRow(c)
        identity.addView(K.tile(c,R.drawable.co_ic_refresh,Tone.VIOLET,48))
        identity.addView(K.column(c).apply {
            addView(K.text(c,"",15f,1,c.getColor(R.color.co_deep)).apply {id=R.id.tvOrganizationName;ViewCompat.setAccessibilityHeading(this,true)})
            addView(K.hRow(c).apply {
                addView(K.secondary(c,"",12f).apply {id=R.id.tvOrganizationCode})
                addView(K.secondary(c," · Renewing for AY ",12f))
                addView(K.secondary(c,"",12f).apply {id=R.id.tvRenewingAcademicYear})
            },LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,3)})
        },LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,12)})
        K.add(card,identity,12)
        K.add(card,K.pill(c,"For review",Pill.VIOLET).apply {id=R.id.tvStatus},14,-2)
        val progressHead=K.hRow(c)
        progressHead.addView(K.secondary(c,"Requirements uploaded",12f),LinearLayout.LayoutParams(0,-2,1f))
        progressHead.addView(K.text(c,"Loading…",12f,1,c.getColor(R.color.co_deep)).apply {id=R.id.coRenewalProgressText})
        K.add(card,progressHead,8)
        K.add(card,CoordinatorSegmentBar(c).apply {id=R.id.coRenewalProgress},0)
        K.add(card,K.hRow(c).apply {id=R.id.coMissingNote;visibility=View.GONE},0)

        K.section(root,"Submitted documents")
        K.group(root,20).apply {id=R.id.layoutRenewalRequirements}
        K.section(root,"Organization signatures",K.secondary(c,"",12f).apply {id=R.id.coSignatureMeta})
        K.add(root,K.column(c).apply {id=R.id.orgRenewalSignatures
            // Replaced by signatures(): the Univia orbit beside the status, as on every loading line.
            addView(K.hRow(c).apply {
                addView(UniviaLoaderView(c),LinearLayout.LayoutParams(K.dp(c,18),K.dp(c,18)))
                addView(K.secondary(c,"Loading signature status…",12f),LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,8)})
            })},12)
        K.fine(root,"Signatures are drawn and can be added in any order. Your decision is saved separately from signatures.",0)
        // The existing handlers read these; the reason sheet fills the field before a rejection or revision.
        root.addView(K.column(c).apply {
            visibility=View.GONE
            addView(EditText(c).apply {id=R.id.etRejectionReason})
            addView(TextView(c).apply {id=R.id.tvPreviousAcademicYear})
            addView(TextView(c).apply {id=R.id.tvCurrentAcademicYear})
        })

        val bar=K.decisionBar(c,listOf(
            K.button(c,"Reject",Style.DANGER){}.apply {id=R.id.btnReject},
            K.button(c,"Request revision",Style.SECONDARY){}.apply {id=R.id.uiRenewalRevision},
            K.button(c,"Approve",Style.PRIMARY,R.drawable.co_ic_check){}.apply {id=R.id.btnApprove}))
        frame.addView(bar,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        val base=bar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(bar){v,insets->
            v.setPadding(v.paddingLeft,v.paddingTop,v.paddingRight,base+insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom);insets}
        return frame
    }
    /** "4 of 6", one segment per requirement, and a note naming how many are still missing. */
    fun progress(activity:Activity,count:Int,total:Int=CoordinatorModel.renewalRequirements.size) {
        val all=maxOf(1,total);val done=count.coerceIn(0,all)
        activity.findViewById<TextView>(R.id.coRenewalProgressText).text="$done of $all"
        activity.findViewById<CoordinatorSegmentBar>(R.id.coRenewalProgress)?.apply {this.total=all;filled=done}
        activity.findViewById<LinearLayout>(R.id.coMissingNote)?.let {note->
            note.removeAllViews()
            if(done>=all){note.visibility=View.GONE;return}
            note.visibility=View.VISIBLE
            val holder=K.column(activity)
            K.note(holder,"${all-done} of $all requirements are not uploaded yet. You can request a revision.",warn=true,gap=0)
            note.addView(holder,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(activity,12)})
        }
    }
    /** One requirement row in the documents group. */
    fun requirement(group:LinearLayout,title:String,uploaded:Boolean,click:(()->Unit)?) {
        val c=group.context
        if(uploaded)K.row(group,K.tile(c,R.drawable.co_ic_check,Tone.GREEN),title,"Submitted document",click=click)
        else K.row(group,K.tile(c,R.drawable.co_ic_dashed,Tone.SLATE),title,"Not uploaded yet",K.pill(c,"Missing",Pill.WARN))
    }
    /** The status pill and, once decided, no decision bar (the existing handlers also disable its buttons). */
    fun status(activity:Activity,status:String) {
        val s=status.lowercase()
        val (label,tone)=when(s){"pending"->"For review" to Pill.VIOLET;"approved"->"Approved" to Pill.OK;"rejected"->"Rejected" to Pill.BAD
            "revision"->"Revision requested" to Pill.WARN;else->s.replaceFirstChar {it.uppercase()}.ifBlank {"Status unavailable"} to Pill.MUTED}
        activity.findViewById<TextView>(R.id.tvStatus)?.apply {
            text=label;setTextColor(tone.fg)
            (background as? GradientDrawable)?.setColor(tone.bg)
            compoundDrawablesRelative[0]?.let {(it.mutate() as? GradientDrawable)?.setColor(tone.fg)}
        }
        activity.findViewById<View>(R.id.coDecisionBar)?.visibility=if(s=="pending")View.VISIBLE else View.GONE
    }
    fun signatures(activity:Activity,files:List<CoordinatorEntry>) {
        val c=activity
        val panel=activity.findViewById<LinearLayout>(R.id.orgRenewalSignatures)
        panel.removeAllViews()
        val requested=files.filter {DocumentSigning.required(it).isNotEmpty()}
        val all=requested.flatMap {DocumentSigning.required(it)}
        activity.findViewById<TextView>(R.id.coSignatureMeta)?.text=if(all.isEmpty())"" else "${all.count {it.status=="signed"}} of ${all.size} signed"
        if(requested.isEmpty()){K.prose(panel,"No signature requests are attached. Open a submitted PDF to request or record signatures.",0);return}
        requested.forEach {file->
            val card=K.column(c).apply {background=K.surface(c,CoordinatorSurface.GLASS,20f);setPadding(K.dp(c,6),K.dp(c,4),K.dp(c,6),K.dp(c,12))}
            val signers=DocumentSigning.required(file)
            val mineWaiting=signers.any {it.kind=="coordinator"&&it.status!="signed"}
            val name=file.text("requirementName").ifBlank {file.text("fileName")}.ifBlank {"Document"}
            card.addView(K.hRow(c).apply {
                minimumHeight=K.dp(c,48);setPadding(K.dp(c,10),K.dp(c,6),K.dp(c,8),K.dp(c,6))
                addView(K.text(c,name,14f,1),LinearLayout.LayoutParams(0,-2,1f))
                addView(K.icon(c,R.drawable.co_ic_chevron,c.getColor(R.color.co_chevron),18))
                contentDescription="$name, open to ${if(mineWaiting)"sign" else "view signatures"}"
                isClickable=true;isFocusable=true
                setOnClickListener {activity.startActivity(CoordinatorDocumentActivity.intent(activity,"renewalRequirements",file.id))}
                CoordinatorUi.interactive(this,14)
            })
            signers.chunked(if(K.large(c))1 else 2).forEach {pair->
                val line=LinearLayout(c).apply {orientation=LinearLayout.HORIZONTAL;setPadding(K.dp(c,8),0,K.dp(c,8),0)}
                pair.forEachIndexed {i,s->
                    val mine=s.kind=="coordinator"
                    val signed=s.status=="signed"
                    val chip=K.hRow(c).apply {
                        gravity=Gravity.TOP;setPadding(K.dp(c,10),K.dp(c,8),K.dp(c,10),K.dp(c,8))
                        background=GradientDrawable().apply {cornerRadius=K.dp(c,12).toFloat();setColor(if(mine&&!signed)0xFFF3ECFE.toInt() else 0xB3FFFFFF.toInt());setStroke(K.dp(c,1),if(mine&&!signed)0xFFC4B0F2.toInt() else c.getColor(R.color.co_line))}
                        addView(K.icon(c,if(signed)R.drawable.co_ic_check_circle else if(mine)R.drawable.co_ic_pen else R.drawable.co_ic_clock,
                            if(signed)c.getColor(R.color.co_ok) else if(mine)c.getColor(R.color.co_violet) else 0xFFB45309.toInt(),16))
                        addView(K.column(c).apply {
                            addView(K.text(c,s.position+if(mine)" (You)" else "",12f,1))
                            addView(K.secondary(c,if(signed)"Signed" else if(mine)"Waiting for you" else "Not signed yet",11f),LinearLayout.LayoutParams(-2,-2).apply {topMargin=K.dp(c,1)})
                        },LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,8)})
                        contentDescription="${s.position}${if(mine)", you" else ""}: ${if(signed)"signed" else "not signed yet"}";importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    }
                    line.addView(chip,LinearLayout.LayoutParams(0,-2,1f).apply {if(i==0&&pair.size>1)marginEnd=K.dp(c,8)})
                    if(pair.size==1&&!K.large(c))line.addView(View(c),LinearLayout.LayoutParams(0,1,1f).apply {marginStart=K.dp(c,8)})
                }
                card.addView(line,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,8)})
            }
            K.add(panel,card,10)
        }
    }
}
