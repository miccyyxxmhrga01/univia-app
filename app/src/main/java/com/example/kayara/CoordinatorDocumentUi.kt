package com.example.kayara

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.widget.NestedScrollView
import com.example.kayara.CoordinatorKit as K

internal data class CoordinatorDocumentLayout(val root:FrameLayout,
    /** Set to "file name\nstatus"; the header shows the name and the status line under it. */
    val status:TextView,val preview:CoordinatorPdfPreview,
    val signature:CoordinatorSignaturePad,
    /** "Save copy" in the document bar (shown once there is something to export). */
    val apply:TextView,val page:TextView,
    val signers:LinearLayout,
    /** The signing panel's confirm button ("Sign page 1"). */
    val record:TextView,
    /** Above the page while signing: "Tap or drag the page where you want to sign". */
    val placement:TextView,
    /** Chip beside [placement] to return a placed signature to the bottom margin. */
    val resetSpot:TextView,
    /** In the signing panel: which page and spot the signature goes to. */
    val signingPage:TextView,
    /** The pad; hidden once this account has signed and has nothing left to sign. */
    val drawing:View,
    /** "Sign" in the document bar: opens the signing panel over the page. */
    val sign:TextView,
    /** Fills the document bar from the signing request: who has signed and who is next. */
    val progress:(CoordinatorEntry,String,Boolean)->Unit,
    /** Back while Signatures or the signing panel is open returns to the page. */
    val back:OnBackPressedCallback,
    val showTab:(Int)->Unit) {
    /** The view shown: 0 the page, 1 Signatures, 2 signing on the page. */
    val tab get()=root.getTag(R.id.uiDocumentTab) as? Int ?: 0
    /** Told after every switch, so the screen can update what depends on the view (the placement tip). */
    var onTab:((Int)->Unit)?=null
}

/**
 * The document screen (redesigned 2026-11-20, "redesign the signature, preview, sign"; the user chose signing on the
 * page and a signature timeline). The page fills the screen under a compact header; a bar under it shows who has
 * signed and holds Sign. Signing opens a panel over the bottom of the screen while the page stays in view with the
 * signature box on it. Signatures is a timeline with each recorded signature image.
 */
internal object CoordinatorDocumentUi {
    private enum class Mark { SIGNED, YOURS, WAITING }
    private const val GREEN=0xFF2E9E78.toInt()
    private fun mine(s:DocumentSigner,uid:String,coordinator:Boolean)=(s.kind=="coordinator"&&coordinator)||(uid.isNotBlank()&&s.userId==uid)
    private fun mark(s:DocumentSigner,uid:String,coordinator:Boolean)=when {
        s.status=="signed"->Mark.SIGNED
        mine(s,uid,coordinator)->Mark.YOURS
        else->Mark.WAITING
    }
    /** The raw signer records, in the same order as [DocumentSigning.required] (for page numbers and images). */
    private fun raw(record:CoordinatorEntry)=((record.values["signing"] as? Map<*,*>)?.get("required") as? List<*>)?.filterIsInstance<Map<*,*>>().orEmpty()
    /** "you", "you and Secretary", "Secretary, Treasurer and Auditor". */
    private fun waiting(required:List<DocumentSigner>,uid:String,coordinator:Boolean):String {
        val names=required.filter {it.status!="signed"}.map {if(mine(it,uid,coordinator))"you" else DocumentSigning.title(it.kind,it.position)}
        return if(names.size<2)names.joinToString("") else names.dropLast(1).joinToString(", ")+" and "+names.last()
    }
    private fun date(at:Long)=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT).format(java.util.Date(at))
    private fun signatureImage(entry:Map<*,*>?):Bitmap?=runCatching {
        val encoded=entry?.get("signaturePng") as? String ?: return null
        val bytes=android.util.Base64.decode(encoded,android.util.Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes,0,bytes.size)
    }.getOrNull()
    /** Two buttons share a row: keep each label on one line by shrinking it slightly (not below 11sp) instead of wrapping. */
    private fun oneLine(b:TextView){
        b.maxLines=1;b.setPadding(K.dp(b.context,12),b.paddingTop,K.dp(b.context,12),b.paddingBottom)
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(b,11,14,1,android.util.TypedValue.COMPLEX_UNIT_SP)
    }
    private fun asButton(view:View)=ViewCompat.setAccessibilityDelegate(view,object:AccessibilityDelegateCompat(){
        override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfoCompat){super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.Button"}
    })

    /** A scroll that is never taller than [cap] (the signing panel under the page). */
    private class Capped(c:Context):NestedScrollView(c) {
        var cap=Int.MAX_VALUE
        override fun onMeasure(w:Int,h:Int){
            val limit=if(MeasureSpec.getMode(h)==MeasureSpec.UNSPECIFIED)cap else minOf(cap,MeasureSpec.getSize(h))
            super.onMeasure(w,MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST))
        }
    }
    /** One segment per signer: green once signed, light violet for your turn, lavender while waiting. */
    private class Segments(c:Context,private val marks:List<Mark>):View(c) {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG);private val d=resources.displayMetrics.density
        init {contentDescription="${marks.count {it==Mark.SIGNED}} of ${marks.size} signatures recorded";importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES}
        override fun onDraw(canvas:Canvas){
            if(marks.isEmpty()||width==0)return
            val gap=4*d;val w=(width-gap*(marks.size-1))/marks.size;val r=height/2f
            marks.forEachIndexed {i,m->
                paint.color=when(m){Mark.SIGNED->GREEN;Mark.YOURS->0xFFC4A8F6.toInt();Mark.WAITING->0xFFE9E1F5.toInt()}
                canvas.drawRoundRect(i*(w+gap),0f,i*(w+gap)+w,height.toFloat(),r,r,paint)
            }
        }
    }
    /** The timeline's node and the line down to the next signer. */
    private class Rail(c:Context,private val mark:Mark,private val last:Boolean):View(c) {
        private val d=resources.displayMetrics.density
        private val fill=Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeWidth=2*d}
        private val line=Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeWidth=2*d;strokeCap=Paint.Cap.ROUND}
        private val check=c.getDrawable(R.drawable.co_ic_check)?.mutate()?.apply {setTint(Color.WHITE)}
        init {importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
        override fun onDraw(canvas:Canvas){
            val cx=width/2f;val r=11*d;val cy=r+d
            if(!last){line.color=if(mark==Mark.SIGNED)0xFFA8DCC8.toInt() else 0xFFE6DEF2.toInt();canvas.drawLine(cx,cy+r+4*d,cx,height-2*d,line)}
            when(mark){
                Mark.SIGNED->{fill.color=GREEN;canvas.drawCircle(cx,cy,r,fill);check?.apply {val s=(7*d).toInt();setBounds((cx-s).toInt(),(cy-s).toInt(),(cx+s).toInt(),(cy+s).toInt());draw(canvas)}}
                Mark.YOURS->{fill.color=Color.WHITE;canvas.drawCircle(cx,cy,r,fill);ring.color=0xFF7C3AED.toInt();canvas.drawCircle(cx,cy,r-d,ring);fill.color=0xFF7C3AED.toInt();canvas.drawCircle(cx,cy,4*d,fill)}
                Mark.WAITING->{fill.color=Color.WHITE;canvas.drawCircle(cx,cy,r,fill);ring.color=0xFFD3C5E6.toInt();canvas.drawCircle(cx,cy,r-d,ring)}
            }
        }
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

    /**
     * Signatures: where the request stands ("1 of 2 signed", who is still to sign, one bar segment per signer), then
     * a timeline of signers. A recorded signature shows its drawn image with the date and page it was applied to.
     */
    fun signatures(parent:LinearLayout,record:CoordinatorEntry,uid:String,coordinator:Boolean=false,
                   predecoded:Map<String,Bitmap>?=null,onJumpPage:((Int)->Unit)?=null){
        val c=parent.context
        val required=DocumentSigning.required(record);val marks=required.map {mark(it,uid,coordinator)}
        val done=marks.count {it==Mark.SIGNED};val cancelled=DocumentSigning.cancelled(record)
        val (title,body)=when {
            required.isEmpty()->"No signatures requested" to "When signatures are requested, each signer and their signature appear here."
            cancelled->"Request cancelled" to "Signatures recorded before the request was cancelled stay in its history."
            done==required.size->"Fully signed" to (if(required.size==1)"The signer has signed this document." else "All ${required.size} signers have signed this document.")
            else->"$done of ${required.size} signed" to "Waiting for "+waiting(required,uid,coordinator)+"."
        }
        K.add(parent,K.text(c,title,20f,1,c.getColor(R.color.co_deep)).apply {ViewCompat.setAccessibilityHeading(this,true)},4)
        val progress=required.isNotEmpty()&&!cancelled
        K.add(parent,K.secondary(c,body,13f),if(progress)10 else 14)
        val signing=record.values["signing"] as? Map<*,*>
        val desc=(signing?.get("description") as? String).orEmpty().trim()
        val dueAt=(signing?.get("dueAt") as? Number)?.toLong()?:0L
        if(required.isNotEmpty()&&(desc.isNotBlank()||dueAt>0L)){
            val info=listOf(if(dueAt>0L)"Due "+date(dueAt) else "",desc).filter(String::isNotBlank).joinToString(" · ")
            K.add(parent,K.secondary(c,info,12f),10)
        }
        if(progress)parent.addView(Segments(c,marks),LinearLayout.LayoutParams(-1,K.dp(c,8)).apply {bottomMargin=K.dp(c,18)})
        if(required.isEmpty())return
        val raws=raw(record)
        val timeline=K.column(c).apply {background=K.surface(c,CoordinatorSurface.GLASS,20f);setPadding(K.dp(c,14),K.dp(c,16),K.dp(c,16),K.dp(c,8))}
        required.forEachIndexed {i,s->
            val r=raws.getOrNull(i)
            val key=r?.get("signaturePng") as? String
            val img=(key?.let {predecoded?.get(it)})?:signatureImage(r)
            timeline.addView(entry(c,s,marks[i],r,img,mine(s,uid,coordinator),i==required.lastIndex,onJumpPage),LinearLayout.LayoutParams(-1,-2))
        }
        K.add(parent,timeline,14)
    }
    private fun entry(c:Context,s:DocumentSigner,mark:Mark,raw:Map<*,*>?,img:Bitmap?,you:Boolean,last:Boolean,onJumpPage:((Int)->Unit)?):View {
        val name=DocumentSigning.title(s.kind,s.position)
        val row=LinearLayout(c).apply {orientation=LinearLayout.HORIZONTAL;setPadding(0,0,0,K.dp(c,if(last)10 else 20))}
        row.addView(Rail(c,mark,last),LinearLayout.LayoutParams(K.dp(c,24),-1))
        val body=K.column(c)
        body.addView(K.hRow(c).apply {
            addView(K.text(c,name+if(you)" (You)" else "",14f,1,c.getColor(R.color.co_ink)),LinearLayout.LayoutParams(0,-2,1f))
            addView(when(mark){Mark.SIGNED->K.pill(c,"Signed",K.Pill.OK);Mark.YOURS->K.pill(c,"Your turn",K.Pill.VIOLET);Mark.WAITING->K.pill(c,"Waiting",K.Pill.MUTED)},
                LinearLayout.LayoutParams(-2,-2).apply {marginStart=K.dp(c,8)})
        }.apply {minimumHeight=K.dp(c,24)},LinearLayout.LayoutParams(-1,-2))
        if(mark==Mark.SIGNED)img?.takeIf {!it.isRecycled}?.let {image->
            body.addView(FrameLayout(c).apply {
                background=GradientDrawable().apply {cornerRadius=K.dp(c,12).toFloat();setColor(Color.WHITE);setStroke(maxOf(1,K.dp(c,1)),0xFFECE4F5.toInt())}
                addView(ImageView(c).apply {setImageBitmap(image);scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="Signature of $name"},
                    FrameLayout.LayoutParams(-1,-1).apply {setMargins(K.dp(c,10),K.dp(c,6),K.dp(c,10),K.dp(c,6))})
            },LinearLayout.LayoutParams(-1,K.dp(c,64)).apply {topMargin=K.dp(c,8)})
        }
        val page=(raw?.get("pageNumber") as? Number)?.toInt()
        val meta=when(mark){
            Mark.SIGNED->listOf(if(s.signedAt>0)date(s.signedAt) else "Signed").filter(String::isNotBlank)
            Mark.YOURS->listOf("Waiting for your signature",s.term)
            Mark.WAITING->listOf("Not signed yet",s.term)
        }.filter(String::isNotBlank).joinToString(" · ")
        val metaRow=K.hRow(c)
        metaRow.addView(K.secondary(c,meta,12f),LinearLayout.LayoutParams(0,-2,1f))
        if(mark==Mark.SIGNED&&page!=null&&page>0){
            val pageChip=K.text(c,"Page $page",12f,1,c.getColor(R.color.co_violet)).apply {
                setPadding(K.dp(c,8),K.dp(c,2),K.dp(c,8),K.dp(c,2))
                background=GradientDrawable().apply {cornerRadius=K.dp(c,10).toFloat();setColor(0xFFF3EDFE.toInt())}
                if(onJumpPage!=null){isClickable=true;isFocusable=true;contentDescription="Jump to page $page";setOnClickListener {onJumpPage(page-1)}}
            }
            metaRow.addView(pageChip,LinearLayout.LayoutParams(-2,-2).apply {marginStart=K.dp(c,8)})
        }
        body.addView(metaRow,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,if(mark==Mark.SIGNED)8 else 3)})
        row.addView(body,LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,12)})
        return row
    }
    fun reviews(parent:LinearLayout,record:CoordinatorEntry,uid:String){
        if(DocumentReviews.required(record).isEmpty()&&!DocumentReviews.cancelled(record))return
        val c=parent.context;K.section(parent,"Document reviews")
        val rev=record.values["reviewing"] as? Map<*,*>
        val revDesc=(rev?.get("description") as? String).orEmpty().trim()
        val revDue=(rev?.get("dueAt") as? Number)?.toLong()?:0L
        val revCat=(rev?.get("documentCategory") as? String).orEmpty().trim()
        if(revDesc.isNotBlank()||revDue>0L||revCat.isNotBlank()){
            val info=listOf(revCat,if(revDue>0L)"Due "+date(revDue) else "",revDesc).filter(String::isNotBlank).joinToString(" · ")
            K.fine(parent,info,8)
        }
        if(DocumentReviews.cancelled(record))K.fine(parent,"This review request was cancelled. Earlier decisions remain recorded.",10)
        if(DocumentReviews.required(record).isEmpty())return
        val group=K.group(parent)
        DocumentReviews.required(record).forEach {r->
            val (res,tone,pill)=when(r.status){
                "reviewed"->Triple(R.drawable.co_ic_check,K.Tone.GREEN,K.pill(c,"Reviewed",K.Pill.OK))
                "rejected"->Triple(R.drawable.co_ic_alert,K.Tone.ROSE,K.pill(c,"Rejected",K.Pill.BAD))
                else->Triple(R.drawable.co_ic_clipboard,K.Tone.ORANGE,K.pill(c,"For review",K.Pill.WARN))
            }
            K.row(group,K.tile(c,res,tone,40),r.position+if(r.userId==uid)" (You)" else "",
                listOf(r.term,r.remarks,if(r.respondedAt>0)date(r.respondedAt) else "").filter(String::isNotBlank).joinToString("\n"),pill,below=true)
        }
    }

    /** A 48dp tool in the viewer's control row (page and zoom). */
    private fun tool(c:Context,res:Int,description:String,flip:Boolean=false,click:()->Unit)=FrameLayout(c).apply {
        addView(K.icon(c,res,c.getColor(R.color.co_deep),20).apply {if(flip)rotation=180f},FrameLayout.LayoutParams(K.dp(c,20),K.dp(c,20),Gravity.CENTER))
        contentDescription=description;isClickable=true;isFocusable=true;setOnClickListener {click()}
        CoordinatorUi.interactive(this,24)
    }
    /** A signer in the bar: a check once signed, otherwise the first letter of their title (violet for you). */
    private fun dot(c:Context,label:String,mark:Mark)=FrameLayout(c).apply {
        background=GradientDrawable().apply {
            shape=GradientDrawable.OVAL;setStroke(K.dp(c,2),Color.WHITE)
            setColor(when(mark){Mark.SIGNED->GREEN;Mark.YOURS->0xFF7C3AED.toInt();Mark.WAITING->0xFFEEE7F8.toInt()})
        }
        if(mark==Mark.SIGNED)addView(K.icon(c,R.drawable.co_ic_check,Color.WHITE,14),FrameLayout.LayoutParams(K.dp(c,14),K.dp(c,14),Gravity.CENTER))
        else addView(K.text(c,label,11f,1,if(mark==Mark.YOURS)Color.WHITE else 0xFF5B476E.toInt()).apply {gravity=Gravity.CENTER},FrameLayout.LayoutParams(-2,-2,Gravity.CENTER))
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun build(c:Context,back:()->Unit,save:()->Unit,@Suppress("UNUSED_PARAMETER") open:()->Unit,previous:()->Unit,next:()->Unit,details:()->Unit,officer:Boolean=false,flow:Boolean=false,
              readText:()->Unit={},initialTab:Int?=null):CoordinatorDocumentLayout {
        val deep=c.getColor(R.color.co_deep)
        val root=FrameLayout(c).apply {id=R.id.uiDocumentRoot;background=StudentBackdropDrawable(resources,true)}
        val column=K.column(c);root.addView(column,FrameLayout.LayoutParams(-1,-1))
        var current=-1
        var layout:CoordinatorDocumentLayout?=null
        lateinit var show:(Int)->Unit

        // ---------- Header: back, the file name with its status line, the Univia orbit while working, page text, details ----------
        val status=TextView(c).apply {visibility=View.GONE;text="Loading submitted document…"}
        val title=K.text(c,"",15f,1,deep).apply {maxLines=2;ellipsize=TextUtils.TruncateAt.END;ViewCompat.setAccessibilityHeading(this,true)}
        val subtitle=K.secondary(c,"",12f).apply {maxLines=2;ellipsize=TextUtils.TruncateAt.END}
        val working=UniviaLoadingIndicator(c)
        fun header(){
            val raw=status.text?.toString().orEmpty();val name=raw.substringBefore('\n').trim()
            if(current==1){title.text="Signatures";subtitle.text=name}else{title.text=name;subtitle.text=raw.substringAfter('\n',"").trim()}
            subtitle.visibility=if(subtitle.text.isBlank())View.GONE else View.VISIBLE
            working.loading(raw.lines().any {it.trimEnd().endsWith("…")})
            // A long name wraps to a second line; measure again so that line isn't clipped under the status line.
            title.requestLayout()
        }
        status.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,d:Int)=Unit
            override fun onTextChanged(s:CharSequence?,a:Int,b:Int,d:Int)=Unit
            override fun afterTextChanged(s:android.text.Editable?)=header()
        })
        column.addView(K.hRow(c).apply {
            minimumHeight=K.dp(c,56);setPadding(K.dp(c,4),K.dp(c,4),K.dp(c,6),K.dp(c,8))
            addView(K.iconButton(c,R.drawable.co_ic_back,"Back",raised=false){if(current!=0)show(0) else back()},LinearLayout.LayoutParams(K.dp(c,48),K.dp(c,48)))
            addView(K.column(c).apply {addView(title);addView(subtitle,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,2)})},
                LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,4)})
            addView(working,LinearLayout.LayoutParams(K.dp(c,22),K.dp(c,22)).apply {marginStart=K.dp(c,8)})
            addView(K.iconButton(c,R.drawable.co_ic_clipboard,"Read page text",raised=false,click=readText),LinearLayout.LayoutParams(K.dp(c,44),K.dp(c,44)).apply {marginStart=K.dp(c,2)})
            addView(K.iconButton(c,R.drawable.co_ic_info,"Document details",raised=false,click=details),LinearLayout.LayoutParams(K.dp(c,44),K.dp(c,44)).apply {marginStart=K.dp(c,2)})
            addView(status)
        },LinearLayout.LayoutParams(-1,-2))
        val body=FrameLayout(c);column.addView(body,LinearLayout.LayoutParams(-1,0,1f))

        // ---------- The page: a lavender viewer with the placement banner above it and its controls along the bottom ----------
        // The signing panel takes at most 62% of the height and scrolls inside, so the page always keeps room above it.
        lateinit var panelHolder:Capped
        val document=object:LinearLayout(c){
            override fun onMeasure(w:Int,h:Int){if(MeasureSpec.getMode(h)!=MeasureSpec.UNSPECIFIED)panelHolder.cap=(MeasureSpec.getSize(h)*.62f).toInt();super.onMeasure(w,h)}
        }.apply {orientation=LinearLayout.VERTICAL}
        body.addView(document,FrameLayout.LayoutParams(-1,-1))
        val viewer=K.column(c).apply {
            background=GradientDrawable().apply {setColor(0xFFF2EEF8.toInt());cornerRadius=K.dp(c,22).toFloat()}
            outlineProvider=ViewOutlineProvider.BACKGROUND;clipToOutline=true
        }
        document.addView(viewer,LinearLayout.LayoutParams(-1,0,1f).apply {marginStart=K.dp(c,12);marginEnd=K.dp(c,12)})
        // Placed cleanly above the PDF stage instead of overlaying the top margin of the document page.
        val placementRow=K.hRow(c).apply {setPadding(K.dp(c,12),K.dp(c,8),K.dp(c,12),K.dp(c,2));visibility=View.GONE}
        val placement=K.text(c,"",12f,1,c.getColor(R.color.co_violet)).apply {
            id=R.id.coSignaturePlacement;accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE;gravity=Gravity.CENTER_VERTICAL
            c.getDrawable(R.drawable.co_ic_pin)?.mutate()?.apply {setTint(c.getColor(R.color.co_violet));setBounds(0,0,K.dp(c,14),K.dp(c,14))}
                ?.let {setCompoundDrawablesRelative(it,null,null,null);compoundDrawablePadding=K.dp(c,5)}
        }
        val resetSpot=K.text(c,"Use bottom margin",11f,1,deep).apply {
            visibility=View.GONE;gravity=Gravity.CENTER;minHeight=K.dp(c,30);setPadding(K.dp(c,10),K.dp(c,4),K.dp(c,10),K.dp(c,4))
            background=GradientDrawable().apply {cornerRadius=K.dp(c,12).toFloat();setColor(Color.WHITE);setStroke(maxOf(1,K.dp(c,1)),0xFFDED3F2.toInt())}
            contentDescription="Reset placement to bottom margin";isClickable=true;isFocusable=true
            CoordinatorUi.interactive(this,12)
        }
        placementRow.addView(placement,LinearLayout.LayoutParams(0,-2,1f))
        placementRow.addView(resetSpot,LinearLayout.LayoutParams(-2,-2).apply {marginStart=K.dp(c,8)})
        viewer.addView(placementRow,LinearLayout.LayoutParams(-1,-2))
        val stage=FrameLayout(c);viewer.addView(stage,LinearLayout.LayoutParams(-1,0,1f))
        val preview=CoordinatorPdfPreview(c);stage.addView(preview,FrameLayout.LayoutParams(-1,-1))
        val page=K.text(c,"—",13f,1,deep).apply {gravity=Gravity.CENTER;minWidth=K.dp(c,40);accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE}
        // "1 / 2" reads as "Page 1 of 2" to screen readers.
        page.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,d:Int)=Unit
            override fun onTextChanged(s:CharSequence?,a:Int,b:Int,d:Int)=Unit
            override fun afterTextChanged(s:android.text.Editable?){
                val m=Regex("(\\d+)\\s*/\\s*(\\d+)").find(s?.toString().orEmpty());page.contentDescription=m?.let {"Page ${it.groupValues[1]} of ${it.groupValues[2]}"}
            }
        })
        val zoom=K.text(c,"100%",12f,1,c.getColor(R.color.co_ink_secondary)).apply {
            id=R.id.coZoomLabel;gravity=Gravity.CENTER;minWidth=K.dp(c,42);accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE}
        preview.onZoom={val shown="${preview.zoomPercent}%";if(zoom.text.toString()!=shown)zoom.text=shown}
        val tools=K.hRow(c).apply {setPadding(K.dp(c,4),0,K.dp(c,4),K.dp(c,2))}
        fun square()=LinearLayout.LayoutParams(K.dp(c,48),K.dp(c,48))
        tools.addView(tool(c,R.drawable.co_ic_chevron,"Previous page",flip=true,click=previous),square())
        tools.addView(page,LinearLayout.LayoutParams(-2,-2))
        tools.addView(tool(c,R.drawable.co_ic_chevron,"Next page",click=next),square())
        tools.addView(View(c),LinearLayout.LayoutParams(0,1,1f))
        tools.addView(tool(c,R.drawable.co_ic_zoom_out,"Zoom out"){preview.zoom(.8f)},square())
        // With large text the percentage would crowd the row; pinch and the two buttons still zoom.
        if(!K.large(c))tools.addView(zoom,LinearLayout.LayoutParams(-2,-2))
        tools.addView(tool(c,R.drawable.co_ic_zoom_in,"Zoom in"){preview.zoom(1.25f)},square())
        viewer.addView(tools,LinearLayout.LayoutParams(-1,-2))

        // ---------- The bar under the page: who has signed (opens Signatures) and Sign or Save copy ----------
        val bar=K.hRow(c).apply {background=K.surface(c,CoordinatorSurface.GLASS,22f);setPadding(K.dp(c,12),K.dp(c,10),K.dp(c,10),K.dp(c,12))}
        val people=K.hRow(c)
        val barTitle=K.text(c,"Signatures",14f,1,deep).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END}
        val barDetail=K.secondary(c,"Checking signature status",12f).apply {maxLines=1;ellipsize=TextUtils.TruncateAt.END}
        val summary=K.hRow(c).apply {
            minimumHeight=K.dp(c,48);setPadding(K.dp(c,2),0,K.dp(c,4),0)
            addView(people,LinearLayout.LayoutParams(-2,-2))
            addView(K.column(c).apply {addView(barTitle);addView(barDetail,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,2)})},
                LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,10)})
            addView(K.icon(c,R.drawable.co_ic_chevron,c.getColor(R.color.co_chevron),16),LinearLayout.LayoutParams(K.dp(c,16),K.dp(c,16)).apply {marginStart=K.dp(c,4)})
            isClickable=true;isFocusable=true;setOnClickListener {show(1)};contentDescription="Signatures"
        }
        CoordinatorUi.interactive(summary,16);asButton(summary)
        val sign=K.button(c,"Sign",K.Style.PRIMARY,R.drawable.co_ic_pen){show(2)}.apply {id=R.id.officerStartSigning;contentDescription="Sign this page"}
        val apply=K.button(c,"Save copy",K.Style.SECONDARY,R.drawable.co_ic_download,save).apply {visibility=View.GONE;contentDescription="Save copy, a signed PDF";setPadding(K.dp(c,14),paddingTop,K.dp(c,16),paddingBottom)}
        bar.addView(summary,LinearLayout.LayoutParams(0,-2,1f))
        if(K.large(c)){
            bar.orientation=LinearLayout.VERTICAL;summary.layoutParams=LinearLayout.LayoutParams(-1,-2)
            bar.addView(sign,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,8)});bar.addView(apply,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,8)})
        }else{
            bar.addView(sign,LinearLayout.LayoutParams(-2,-2).apply {marginStart=K.dp(c,8)});bar.addView(apply,LinearLayout.LayoutParams(-2,-2).apply {marginStart=K.dp(c,8)})
        }
        document.addView(bar,LinearLayout.LayoutParams(-1,-2).apply {setMargins(K.dp(c,12),K.dp(c,10),K.dp(c,12),K.dp(c,12))})
        val progress:(CoordinatorEntry,String,Boolean)->Unit={record,uid,coordinator->
            val required=DocumentSigning.required(record);val marks=required.map {mark(it,uid,coordinator)}
            val done=marks.count {it==Mark.SIGNED};val cancelled=DocumentSigning.cancelled(record)
            val needs=DocumentSigning.needs(record,uid,coordinator)
            val reviews=DocumentReviews.required(record);val revCancelled=DocumentReviews.cancelled(record)
            val revDone=reviews.count {it.status=="reviewed"}
            val needsRev=!revCancelled&&reviews.any {it.userId==uid&&it.status=="pending"}
            val hasRejected=!revCancelled&&reviews.any {it.status=="rejected"}
            barTitle.text=when {
                required.isEmpty()&&needsRev->"Your review is needed"
                required.isEmpty()&&hasRejected->"Review rejected"
                required.isEmpty()&&reviews.isNotEmpty()&&!revCancelled->if(revDone==reviews.size)"All reviews recorded" else "$revDone of ${reviews.size} reviewed"
                required.isEmpty()->"No signatures requested"
                cancelled->"Signature request cancelled"
                needs->"Your signature is needed"
                done==required.size->"Fully signed"
                else->"$done of ${required.size} signed"
            }
            barDetail.text=when {
                required.isEmpty()&&needsRev->"Open to record your review"
                required.isEmpty()&&reviews.isNotEmpty()->"Tap to view review details"
                required.isEmpty()->"Status and document options"
                cancelled->"See the signature history"
                needs->"$done of ${required.size} signed"
                done==required.size->required.maxOf {it.signedAt}.takeIf {it>0}?.let {"Signed "+java.text.SimpleDateFormat("MMM d",java.util.Locale.getDefault()).format(java.util.Date(it))}?:"All signatures recorded"
                else->"Waiting for "+waiting(required,uid,coordinator)
            }
            summary.contentDescription="${barTitle.text}. ${barDetail.text}. Open signatures"
            people.removeAllViews()
            if(required.isEmpty()||cancelled)people.addView(K.tile(c,if(cancelled||hasRejected)R.drawable.co_ic_close else if(reviews.isNotEmpty()&&!revCancelled)R.drawable.co_ic_clipboard else R.drawable.co_ic_pen,K.Tone.SLATE,32))
            else {
                val shown=if(required.size>4)3 else required.size
                required.take(shown).forEachIndexed {i,s->
                    people.addView(dot(c,DocumentSigning.title(s.kind,s.position).take(1).uppercase(),marks[i]),LinearLayout.LayoutParams(K.dp(c,30),K.dp(c,30)).apply {if(i>0)marginStart=-K.dp(c,9)})
                }
                if(required.size>shown)people.addView(dot(c,"+${required.size-shown}",Mark.WAITING),LinearLayout.LayoutParams(K.dp(c,30),K.dp(c,30)).apply {marginStart=-K.dp(c,9)})
            }
        }
        people.addView(K.tile(c,R.drawable.co_ic_pen,K.Tone.SLATE,32))

        // ---------- Signing: a panel over the bottom of the screen; the page stays above it with the signature box ----------
        // Signatures are drawn by the signer; typed names and uploaded images are not accepted.
        val panel=K.column(c).apply {background=K.surface(c,CoordinatorSurface.GLASS,24f);setPadding(K.dp(c,16),K.dp(c,12),K.dp(c,14),K.dp(c,14));visibility=View.GONE}
        ViewCompat.setAccessibilityPaneTitle(panel,"Draw your signature")
        val signature=CoordinatorSignaturePad(c)
        val signingPage=K.secondary(c,"",12f).apply {id=R.id.officerSigningPage;accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE}
        val undo=K.text(c,"Undo",12f,1,c.getColor(R.color.co_ink_secondary)).apply {
            gravity=Gravity.CENTER_VERTICAL;minHeight=K.dp(c,36);setPadding(K.dp(c,10),K.dp(c,4),K.dp(c,10),K.dp(c,4))
            background=GradientDrawable().apply {cornerRadius=K.dp(c,12).toFloat();setColor(Color.WHITE);setStroke(maxOf(1,K.dp(c,1)),0xFFDED3F2.toInt())}
            contentDescription="Undo last stroke";isClickable=true;isFocusable=true;setOnClickListener {signature.undo()}
            CoordinatorUi.interactive(this,12);visibility=View.GONE
        }
        val clear=K.text(c,"Clear",12f,1,c.getColor(R.color.co_violet)).apply {
            gravity=Gravity.CENTER_VERTICAL;minHeight=K.dp(c,36);setPadding(K.dp(c,10),K.dp(c,4),K.dp(c,10),K.dp(c,4))
            background=GradientDrawable().apply {cornerRadius=K.dp(c,12).toFloat();setColor(0xFFF3EDFE.toInt())}
            contentDescription="Clear signature";isClickable=true;isFocusable=true;setOnClickListener {signature.clear()}
            CoordinatorUi.interactive(this,12);visibility=View.GONE
        }
        signature.onInk={inked->val v=if(inked)View.VISIBLE else View.GONE;undo.visibility=v;clear.visibility=v}
        val panelHead=K.hRow(c)
        panelHead.addView(K.text(c,"Draw your signature",15f,1,deep).apply {ViewCompat.setAccessibilityHeading(this,true)},LinearLayout.LayoutParams(0,-2,1f))
        panelHead.addView(undo,LinearLayout.LayoutParams(-2,-2))
        panelHead.addView(clear,LinearLayout.LayoutParams(-2,-2).apply {marginStart=K.dp(c,6)})
        panel.addView(panelHead,LinearLayout.LayoutParams(-1,-2))
        panel.addView(signingPage,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,2)})
        val drawing=FrameLayout(c).apply {id=R.id.coSignatureDrawing}
        val compact=c.resources.configuration.screenHeightDp<700
        drawing.addView(signature,FrameLayout.LayoutParams(-1,K.dp(c,if(compact)128 else 150)))
        panel.addView(drawing,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,10)})
        // Shown only while this account still has to sign (the screen sets it visible once that is known).
        val record=K.button(c,"Sign document",K.Style.PRIMARY,R.drawable.co_ic_pen){}.apply {id=R.id.orgDocumentRecordSignature;visibility=View.GONE}
        val cancel=K.button(c,"Cancel",K.Style.SECONDARY){show(0)}
        val actions=K.hRow(c)
        if(K.large(c)){
            actions.orientation=LinearLayout.VERTICAL
            actions.addView(record,LinearLayout.LayoutParams(-1,-2));actions.addView(cancel,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,8)})
        }else{
            actions.addView(cancel,LinearLayout.LayoutParams(0,-2,1f));actions.addView(record,LinearLayout.LayoutParams(0,-2,1.5f).apply {marginStart=K.dp(c,10)})
            oneLine(cancel);oneLine(record)
        }
        panel.addView(actions,LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,12)})
        panelHolder=Capped(c).apply {visibility=View.GONE;clipToPadding=false;setPadding(K.dp(c,12),K.dp(c,10),K.dp(c,12),K.dp(c,12));addView(panel.apply {visibility=View.VISIBLE})}
        document.addView(panelHolder,LinearLayout.LayoutParams(-1,-2))

        // ---------- Signatures: its own scrolling view, reached from the bar ----------
        val signaturesView=NestedScrollView(c).apply {visibility=View.GONE;isFillViewport=true}
        val signers=K.column(c).apply {id=R.id.orgDocumentSigners;setPadding(K.dp(c,16),K.dp(c,6),K.dp(c,16),K.dp(c,24))}
        signaturesView.addView(signers);body.addView(signaturesView,FrameLayout.LayoutParams(-1,-1))

        val backCallback=object:OnBackPressedCallback(false){override fun handleOnBackPressed(){show(0)}}
        fun tabs(selected:Int){
            // Signing opens and closes as one movement: the bar gives way to the panel while the page resizes above it.
            if(current>=0&&root.isAttachedToWindow){
                TransitionManager.endTransitions(column)
                TransitionManager.beginDelayedTransition(column,AutoTransition().apply {duration=180})
            }
            current=selected;root.setTag(R.id.uiDocumentTab,selected)
            document.visibility=if(selected==1)View.GONE else View.VISIBLE
            signaturesView.visibility=if(selected==1)View.VISIBLE else View.GONE
            bar.visibility=if(selected==0)View.VISIBLE else View.GONE
            panelHolder.visibility=if(selected==2)View.VISIBLE else View.GONE
            backCallback.isEnabled=selected!=0
            if(selected==1)signaturesView.scrollTo(0,0)
            header();layout?.onTab?.invoke(selected)
        }
        show={index->
            if(index!=current)tabs(index)
            if(index==0&&preview.zoomPercent<=101)preview.post {if(preview.zoomPercent<=101)preview.reset()}
        }
        tabs(initialTab?.takeIf {it in 0..2} ?: if(officer&&flow)1 else 0)
        return CoordinatorDocumentLayout(root,status,preview,signature,apply,page,signers,record,placement,resetSpot,signingPage,drawing,sign,progress,backCallback) {index->show(index)}
            .also {layout=it}
    }
}
