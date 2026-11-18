package com.example.kayara

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.example.kayara.CoordinatorKit as K

internal data class CoordinatorDocumentLayout(val root:NestedScrollView,val status:TextView,val preview:CoordinatorPdfPreview,
    val signature:CoordinatorSignaturePad,val apply:TextView,val page:TextView,val original:TextView,
    val signers:LinearLayout,val record:TextView)

internal object CoordinatorDocumentUi {
    /** Two buttons share a row: keep each label on one line by shrinking it slightly (not below 11sp) instead of wrapping. */
    private fun oneLine(b:TextView){
        b.maxLines=1;b.setPadding(K.dp(b.context,12),b.paddingTop,K.dp(b.context,12),b.paddingBottom)
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(b,11,14,1,android.util.TypedValue.COMPLEX_UNIT_SP)
    }
    fun reviewActions(parent:LinearLayout,draft:String,onDecision:(String,String)->Unit){
        val c=parent.context
        // The hint used to repeat the label word for word; it now says when remarks are needed.
        val remarks=OrganizationWorkspaceScreens.field(parent,R.id.officerReviewRemarks,"Review remarks",true).apply {hint="Required if you reject this review";setText(draft)}
        fun submit(decision:String){
            val text=remarks.text.toString().trim()
            if(decision=="rejected"&&text.isBlank()){remarks.error="Add a reason for rejecting this review.";return}
            onDecision(decision,text)
        }
        // Approved glass kit: one primary decision and a quieter destructive one, side by side like other decisions.
        val row=K.hRow(c)
        row.addView(K.button(c,"Reject review",K.Style.DANGER){submit("rejected")},LinearLayout.LayoutParams(0,-2,1f))
        row.addView(K.button(c,"Mark reviewed",K.Style.PRIMARY,R.drawable.co_ic_check){submit("reviewed")},LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,10)})
        if(K.large(c)){row.orientation=LinearLayout.VERTICAL;for(i in 0 until row.childCount)row.getChildAt(i).layoutParams=LinearLayout.LayoutParams(-1,-2).apply {if(i>0)topMargin=K.dp(c,8)}}
        else for(i in 0 until row.childCount)oneLine(row.getChildAt(i) as TextView)
        K.add(parent,row,12)
    }
    fun signatures(parent:LinearLayout,record:CoordinatorEntry,uid:String,coordinator:Boolean=false){
        val c=parent.context;CoordinatorUi.section(parent,"Required signatures")
        val required=DocumentSigning.required(record)
        if(required.isEmpty())CoordinatorUi.add(parent,CoordinatorUi.text(c,"No signature request has been created for this document.",11f))
        if(DocumentSigning.cancelled(record))CoordinatorUi.add(parent,CoordinatorUi.text(c,"This request was cancelled. Its recorded signatures remain in the history.",11f))
        required.forEach {s->
            val mine=s.userId==uid||(s.kind=="coordinator"&&coordinator)
            CoordinatorUi.row(parent,s.position+if(mine)" (You)" else "",if(s.signedAt>0)java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT).format(java.util.Date(s.signedAt)) else s.term,
                R.drawable.home_member,if(s.status=="signed")"Signed" else if(mine)"Your signature" else "Pending")
        }
    }
    fun reviews(parent:LinearLayout,record:CoordinatorEntry,uid:String){
        if(DocumentReviews.required(record).isEmpty()&&!DocumentReviews.cancelled(record))return
        val c=parent.context;CoordinatorUi.section(parent,"Document reviews")
        if(DocumentReviews.cancelled(record))CoordinatorUi.add(parent,CoordinatorUi.text(c,"This review request was cancelled. Earlier decisions remain recorded.",11f))
        DocumentReviews.required(record).forEach {r->CoordinatorUi.row(parent,r.position+if(r.userId==uid)" (You)" else "",listOf(r.term,r.remarks,
            if(r.respondedAt>0)java.text.DateFormat.getDateTimeInstance().format(java.util.Date(r.respondedAt)) else "").filter(String::isNotBlank).joinToString("\n"),R.drawable.home_forms,
            when(r.status){"reviewed"->"Reviewed";"rejected"->"Rejected";else->"For review"})}
    }
    fun build(c:Context,back:()->Unit,save:()->Unit,open:()->Unit,previous:()->Unit,next:()->Unit,details:()->Unit,officer:Boolean=false,flow:Boolean=false,readText:()->Unit={},initialTab:Int?=null):CoordinatorDocumentLayout {
        val root=NestedScrollView(c).apply {id=R.id.uiDocumentRoot;isFillViewport=true;background=StudentBackdropDrawable(resources,true)}
        val content=CoordinatorUi.column(c).apply {setPadding(CoordinatorUi.dp(c,14),CoordinatorUi.dp(c,8),CoordinatorUi.dp(c,14),CoordinatorUi.dp(c,24))};root.addView(content)
        // Officers get the same glass document screen as the Coordinator. Their version used to be an older layout:
        // a flat preview, text zoom buttons and three stacked gradient buttons of equal weight. Only the title, the
        // tabs and the way into signing differ now (the officer reference has one primary action under the preview).
        if(officer)K.header(content,"Review & sign",back=back)
        else K.header(content,"Document",back=back,actions=listOf(K.iconButton(c,R.drawable.co_ic_info,"Document details",raised=false,click=details)))
        val headings=ArrayList<android.view.View>();content.findViewsWithText(headings,"Review & sign",android.view.View.FIND_VIEWS_WITH_TEXT)
        val officerTitle=if(officer)headings.filterIsInstance<TextView>().firstOrNull() else null
        val status=CoordinatorUi.text(c,"Loading submitted document…",12f,true)
        // While the status is an in-progress message (they all end in "…": loading, previewing, saving), the
        // Univia orbit turns beside it, the same loading motion as the rest of the app.
        val working=UniviaLoadingIndicator(c)
        fun syncWorking(text:CharSequence?)=working.loading((text ?: "").lines().any {it.trimEnd().endsWith("…")})
        status.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,d:Int)=Unit
            override fun onTextChanged(s:CharSequence?,a:Int,b:Int,d:Int)=Unit
            override fun afterTextChanged(s:android.text.Editable?)=syncWorking(s)
        })
        syncWorking(status.text)
        K.add(content,K.hRow(c).apply {
            background=K.surface(c,CoordinatorSurface.GLASS,20f);setPadding(K.dp(c,14),K.dp(c,12),K.dp(c,14),K.dp(c,14))
            addView(K.tile(c,R.drawable.co_ic_file,K.Tone.VIOLET))
            status.setTextColor(c.getColor(R.color.co_deep));status.textSize=13f
            addView(status,LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,12)})
            addView(working,LinearLayout.LayoutParams(K.dp(c,22),K.dp(c,22)).apply {marginStart=K.dp(c,10)})
        },14)
        var zoomText:TextView?=null
        val preview=CoordinatorPdfPreview(c);val signature=CoordinatorSignaturePad(c)
        val signers=CoordinatorUi.column(c).apply {id=R.id.orgDocumentSigners}
        val previewSection=CoordinatorUi.column(c);val editor=CoordinatorUi.column(c);val options=CoordinatorUi.column(c)
        val proceed=K.button(c,"Proceed to sign"){}.apply {id=R.id.officerProceedToSign}
        // Shown only while this account still has to sign (the screen sets it visible once that is known).
        val record=K.button(c,"Sign document",K.Style.PRIMARY,R.drawable.co_ic_pen){}.apply {id=R.id.orgDocumentRecordSignature;visibility=android.view.View.GONE}
        fun tabs(selected:Int){
            root.setTag(R.id.uiDocumentTab,selected)
            options.removeAllViews()
            // Coordinator: Preview, Signatures and Sign are separate views (they used to share one long page).
            // Officer: Document and Signature flow; signing opens from "Sign this page" or "Proceed to sign".
            val labels=if(officer)listOf("Document","Signature flow") else listOf("Preview","Signatures","Sign")
            if(selected<labels.size)K.segmented(options,labels,selected,gap=12){index->
                tabs(index);root.smoothScrollTo(0,0)
                if(index==0)preview.post {preview.reset();zoomText?.text="${preview.zoomPercent}%"}
            }
            options.visibility=if(selected<labels.size)android.view.View.VISIBLE else android.view.View.GONE
            previewSection.visibility=if(selected==0)android.view.View.VISIBLE else android.view.View.GONE
            (previewSection.tag as? android.view.View)?.visibility=previewSection.visibility
            signers.visibility=if(selected==1)android.view.View.VISIBLE else android.view.View.GONE
            editor.visibility=if(selected==2)android.view.View.VISIBLE else android.view.View.GONE
            // "Proceed to sign" only when there is something to sign; the tabs above already lead back to the document.
            proceed.visibility=if(officer&&selected==1&&record.visibility==android.view.View.VISIBLE)android.view.View.VISIBLE else android.view.View.GONE
            officerTitle?.text=if(selected==2)"Sign document" else "Review & sign"
        }
        CoordinatorUi.add(content,options);CoordinatorUi.add(content,previewSection)
        CoordinatorUi.add(previewSection,preview);preview.layoutParams=LinearLayout.LayoutParams(-1,CoordinatorUi.dp(c,320))
        val controls=LinearLayout(c).apply {gravity=Gravity.CENTER_VERTICAL}
        controls.addView(CoordinatorUi.icon(c,R.drawable.ic_chat_back,"Previous page",previous),LinearLayout.LayoutParams(CoordinatorUi.dp(c,48),CoordinatorUi.dp(c,48)))
        val page=CoordinatorUi.text(c,"—",11f).apply {gravity=Gravity.CENTER};controls.addView(page,LinearLayout.LayoutParams(0,-2,1f))
        controls.addView(CoordinatorUi.icon(c,R.drawable.ic_arrow_right,"Next page",next),LinearLayout.LayoutParams(CoordinatorUi.dp(c,48),CoordinatorUi.dp(c,48)))
        // Icon zoom with the current percentage, which also follows pinch zoom.
        controls.addView(android.view.View(c).apply {setBackgroundColor(c.getColor(R.color.co_line))},LinearLayout.LayoutParams(K.dp(c,1),K.dp(c,24)).apply {marginStart=K.dp(c,4);marginEnd=K.dp(c,2)})
        controls.addView(K.iconButton(c,R.drawable.co_ic_zoom_out,"Zoom out",raised=false){preview.zoom(.8f)})
        val zoom=K.secondary(c,"100%",12f).apply {id=R.id.coZoomLabel;gravity=Gravity.CENTER;minWidth=K.dp(c,44);accessibilityLiveRegion=android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE}
        zoomText=zoom;controls.addView(zoom)
        controls.addView(K.iconButton(c,R.drawable.co_ic_zoom_in,"Zoom in",raised=false){preview.zoom(1.25f)})
        preview.onZoom={zoom.text="${preview.zoomPercent}%"}
        previewSection.background=K.surface(c,CoordinatorSurface.GLASS,20f);previewSection.setPadding(K.dp(c,10),K.dp(c,10),K.dp(c,10),K.dp(c,12))
        preview.background=K.surface(c,CoordinatorSurface.RECESSED,14f)
        CoordinatorUi.add(previewSection,controls)
        CoordinatorUi.add(content,signers)
        CoordinatorUi.add(content,proceed)
        // Officers reach this view from a button, with the tabs hidden, so it starts with a way back.
        if(officer)K.add(editor,K.button(c,"Back to document",K.Style.GHOST,R.drawable.co_ic_back){tabs(0);root.smoothScrollTo(0,0)}.apply {
            gravity=Gravity.START or Gravity.CENTER_VERTICAL;setPadding(K.dp(c,4),0,K.dp(c,12),0)},4,ViewGroup.LayoutParams.WRAP_CONTENT)
        if(officer)K.add(editor,K.secondary(c,"",12f).apply {id=R.id.officerSigningPage},10)
        // Signatures are drawn by the signer; typed names and uploaded images are not accepted.
        K.section(editor,"Draw your signature",K.text(c,"Clear",12f,1,c.getColor(R.color.co_violet)).apply {
            minHeight=K.dp(c,44);gravity=Gravity.CENTER;setPadding(K.dp(c,10),0,K.dp(c,6),0);contentDescription="Clear signature"
            isClickable=true;isFocusable=true;setOnClickListener {signature.clear()};CoordinatorUi.interactive(this,12)})
        CoordinatorUi.add(editor,CoordinatorUi.text(c,"Sign with your finger or stylus inside the box.",10f).apply {setTextColor(c.getColor(R.color.home_secondary))},6)
        CoordinatorUi.add(editor,signature);signature.layoutParams=LinearLayout.LayoutParams(-1,CoordinatorUi.dp(c,110))
        CoordinatorUi.add(editor,record)
        proceed.setOnClickListener {tabs(if(record.visibility==android.view.View.VISIBLE)2 else 0);root.smoothScrollTo(0,0)}
        CoordinatorUi.add(editor,CoordinatorUi.text(c,"Sign document records a requested account signature on the selected page. By signing, you confirm you reviewed this file and intend to sign it. Save signed copy exports a separate PDF with recorded signatures and preserved document text.",10f))
        val apply:TextView=K.button(c,"Save signed copy",K.Style.SECONDARY,R.drawable.co_ic_download,save)
        CoordinatorUi.add(editor,apply)
        // Under the preview: Open original beside the one primary action, Sign this page (stacked with large text).
        val original:TextView=K.button(c,"Open original",K.Style.SECONDARY,R.drawable.co_ic_external,open)
        val sign=K.button(c,"Sign this page",K.Style.PRIMARY,R.drawable.co_ic_pen){tabs(2);root.smoothScrollTo(0,0)}.apply {if(officer)id=R.id.officerStartSigning}
        val row=K.hRow(c)
        if(K.large(c)){
            row.orientation=LinearLayout.VERTICAL
            row.addView(sign,LinearLayout.LayoutParams(-1,-2));row.addView(original,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,8)})
        }else{
            row.addView(original,LinearLayout.LayoutParams(0,-2,1f))
            row.addView(sign,LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,10)})
            oneLine(original);oneLine(sign)
        }
        content.addView(row,content.indexOfChild(previewSection)+1,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,4);bottomMargin=K.dp(c,12)})
        previewSection.tag=row
        CoordinatorUi.add(content,editor);tabs(initialTab?.takeIf {it in 0..2} ?: if(officer&&flow)1 else 0)
        return CoordinatorDocumentLayout(root,status,preview,signature,apply,page,original,signers,record)
    }
}
