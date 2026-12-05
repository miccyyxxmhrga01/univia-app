package com.example.kayara

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.kayara.auth.SupabaseAuth
import com.example.kayara.data.SupabaseDatabase
import com.example.kayara.data.DocumentJson
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Authorized document preview, requested account signatures and local signed-copy export. */
class CoordinatorDocumentActivity:AppCompatActivity() {
    companion object {
        fun intent(c:Context,source:String,id:String)=Intent(c,CoordinatorDocumentActivity::class.java).putExtra("source",source).putExtra("record",id)
    }
    private val worker=Executors.newSingleThreadExecutor()
    private lateinit var preview:CoordinatorPdfPreview
    private lateinit var signature:CoordinatorSignaturePad
    private lateinit var apply:TextView
    private lateinit var status:TextView
    private lateinit var pageLabel:TextView
    private lateinit var layout:CoordinatorDocumentLayout
    private lateinit var signers:LinearLayout
    private lateinit var recordButton:TextView
    private var currentRecord=CoordinatorEntry("")
    private var mayManage=false
    private var maySign=false
    private var mayReview=false
    private var coordinator=false
    private var currentOfficerTerm=""
    private var file:File?=null
    private var bitmap:Bitmap?=null
    private var page=0
    private var pages=0
    private var busy=false
    private var requested=false
    private var filename="Document.pdf"
    private var originalUrl=""
    private var userId=""
    private var reviewDraft=""
    private lateinit var placementHint:TextView
    private lateinit var resetSpotChip:TextView
    private lateinit var signingPageText:TextView
    private lateinit var drawingArea:View
    private var showTab:(Int)->Unit={}
    /** The current page in points as displayed (rotation applied), for laying signatures out like the export. */
    private var pageSize:Pair<Float,Float>?=null
    /** Where this signer tapped to place the signature, and on which page (only used on that page). */
    private var spot:SignatureLayout.Spot?=null
    private var spotPage=-1
    /** The server keeps a chosen spot only after the signature-placement update; before it, signatures go to the page footer. */
    private var placementSupported=false
    private var recordedImages:Map<Int,Bitmap> = emptyMap()
    private var pendingImage:Bitmap?=null
    private var pendingDirty=true
    private var assigningOfficers=false
    private fun recordedSignatures()=((currentRecord.values["signing"] as? Map<*,*>)?.get("required") as? List<*>)?.mapNotNull {it as? Map<*,*>}?.filter {it["status"]=="signed"}.orEmpty()
    private fun canExport()=signature.hasSignature||recordedSignatures().isNotEmpty()
    private fun signingHere()=maySign&&DocumentSigning.needs(currentRecord,userId,coordinator)
    private fun pendingSpot()=spot.takeIf {spotPage==page&&placementSupported}
    private fun recordedPage(entry:Map<*,*>)=((entry["pageNumber"] as? Number)?.toInt()?:1)-1
    private fun spotOf(entry:Map<*,*>):SignatureLayout.Spot? {
        val place=entry["placement"] as? Map<*,*> ?: return null
        val x=(place["x"] as? Number)?.toFloat()?:return null;val y=(place["y"] as? Number)?.toFloat()?:return null
        return SignatureLayout.Spot(x,y).takeIf {SignatureLayout.valid(it)}
    }
    /** "President · Nov 19, 2026": printed under the signature in the preview and the signed copy. */
    private fun captionOf(entry:Map<*,*>):String {
        val at=(entry["signedAt"] as? Number)?.toLong()?:0L
        return listOf(DocumentSigning.title(entry["kind"] as? String,entry["position"] as? String),
            if(at>0)java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(at)) else "").filter(String::isNotBlank).joinToString(" · ")
    }
    private fun myTitle()=DocumentSigning.required(currentRecord).firstOrNull {it.status!="signed"&&((it.kind=="coordinator"&&coordinator)||(userId.isNotBlank()&&it.userId==userId))}
        ?.let {DocumentSigning.title(it.kind,it.position)}.orEmpty()
    private val save=registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {uri->
        if(uri!=null)SupabaseDatabase.getInstance().organizationWorkflow(workflow("document_info")).addOnSuccessListener(this) {
            if(active()){
                val record=it.getJSONObject("document")
                val latest=record.optString("fileUrl").ifBlank {record.optString("documentUrl")}
                if(latest!=originalUrl){
                    val oldFile=file;file=null;preview.setImageDrawable(null);bitmap?.recycle();bitmap=null
                    pages=0;page=0;pageSize=null;spot=null;spotPage=-1;signature.clear()
                    worker.execute {oldFile?.delete()}
                    load()
                    notice("The original document changed. Review it again before exporting.")
                }
                else {showInfo(it);export(uri)}
            }
        }.addOnFailureListener(this) {notice("Could not confirm access. Please try again.")}
    }
    override fun onCreate(saved:Bundle?) {
        val state=SessionRestore.state(this,saved) // Page and review remarks survive a restart.
        super.onCreate(state)
        userId=SupabaseAuth.getInstance().currentUser?.uid.orEmpty()
        if(state?.getString("uid")==userId){page=state.getInt("page");reviewDraft=state.getString("reviewDraft").orEmpty()
            state.getFloatArray("spot")?.takeIf {it.size==3}?.let {spotPage=it[0].toInt();spot=SignatureLayout.Spot(it[1],it[2]).takeIf(SignatureLayout::valid)}}
        val ui=CoordinatorDocumentUi.build(this,{finish()}, {
            if(!busy&&file!=null&&canExport())save.launch(filename.substringBeforeLast('.')+"-signed.pdf")
        }, {
            if(originalUrl.startsWith("https://"))runCatching {startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(originalUrl)))}.onFailure {notice("No application can open this file.")}
        }, {if(!busy&&page>0){page--;renderPage()}}, {if(!busy&&page+1<pages){page++;renderPage()}}, {
            // Document details as the kit's info sheet, with the original one tap away.
            CoordinatorKit.infoSheet(this,filename,summary()+"\n\nSave signed copy downloads a separate PDF with every recorded signature, its signer and date. "+
                "The original file and its review status don't change.",
                if(originalUrl.startsWith("https://"))"Open original" to {runCatching {startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(originalUrl)))}.onFailure {notice("No application can open this file.")};Unit} else null)
        },officer=intent.getBooleanExtra("officer.document",false),flow=intent.getBooleanExtra("officer.document.flow",false),readText=::readPageText,initialTab=state?.takeIf {it.getString("uid")==userId}?.getInt("tab",0))
        layout=ui;preview=ui.preview;signature=ui.signature;apply=ui.apply;status=ui.status;pageLabel=ui.page
        signers=ui.signers;recordButton=ui.record;placementHint=ui.placement;resetSpotChip=ui.resetSpot;signingPageText=ui.signingPage;drawingArea=ui.drawing;showTab=ui.showTab
        signature.committed={pendingDirty=true;refreshOverlays()}
        resetSpotChip.setOnClickListener {spot=null;spotPage=-1;refreshOverlays();updateButton()}
        // The signature spot is chosen while signing (the panel is open), so browsing the page never moves it.
        preview.onPlace={x,y->
            if(!busy&&ui.tab==2&&placementSupported&&signingHere()){spot=SignatureLayout.Spot(x,y);spotPage=page;refreshOverlays();updateButton()}
        }
        ui.onTab={describePlacement();refreshOverlays()}
        onBackPressedDispatcher.addCallback(this,ui.back)
        recordButton.setOnClickListener {
            if(!busy&&file!=null&&signature.hasSignature&&page<60){
                // The confirmation shows the signature exactly as it will be applied, and where.
                val drawn=signature.image()
                val shown=android.widget.ImageView(this).apply {
                    setImageBitmap(drawn);scaleType=android.widget.ImageView.ScaleType.FIT_CENTER;contentDescription="Your drawn signature"
                    background=android.graphics.drawable.GradientDrawable().apply {cornerRadius=CoordinatorKit.dp(this@CoordinatorDocumentActivity,16).toFloat()
                        setColor(0xFFFAF7FF.toInt());setStroke(CoordinatorKit.dp(this@CoordinatorDocumentActivity,1),0xFFE6DCF2.toInt())}
                    val p=CoordinatorKit.dp(this@CoordinatorDocumentActivity,10);setPadding(p,p,p,p)
                }
                val frame=FrameLayout(this).apply {
                    val side=CoordinatorKit.dp(this@CoordinatorDocumentActivity,24)
                    setPadding(side,CoordinatorKit.dp(this@CoordinatorDocumentActivity,4),side,CoordinatorKit.dp(this@CoordinatorDocumentActivity,8))
                    addView(shown,FrameLayout.LayoutParams(-1,CoordinatorKit.dp(this@CoordinatorDocumentActivity,92)))
                }
                val signerRole=myTitle().ifBlank {"Authorized signer"}
                androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Sign page ${page+1}?")
                    .setMessage("Signing as $signerRole. "+
                        (if(pendingSpot()!=null)"Your signature goes where you placed it. " else "Your signature goes at the bottom of the page. ")+
                        "By signing, you confirm you reviewed this document. Once recorded, your signature is permanent.")
                    .setView(frame)
                    .setNegativeButton("Cancel",null).setPositiveButton("Sign"){_,_->recordSignature()}
                    .setOnDismissListener {shown.setImageDrawable(null);drawn.recycle()}
                    .show()
            }else if(page>=60){
                notice("Signing is supported on pages 1–60.")
            }
        }
        setContentView(ui.root);signature.changed={pendingDirty=true;updateButton()};updateButton()
        AccountAccessGuard.attach(this) {access->
            coordinator=access.coordinator
            val allowed=access.coordinator||access.hasProfile
            if(allowed&&!requested){requested=true;load()};allowed
        }
        UniviaInsets.apply(this)
        // The page no longer scrolls, so the bottom inset shows: the dock (when shown) already clears the navigation
        // bar, and padding for it again left an empty band between the Sign bar and the dock.
        var bottom=0
        fun docked()=((ui.root.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.bottomMargin?:0)>0
        fun padBottom(){val want=if(docked())0 else bottom;if(ui.root.paddingBottom!=want)ui.root.setPadding(ui.root.paddingLeft,ui.root.paddingTop,ui.root.paddingRight,want)}
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(ui.root){view,insets->
            val bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            bottom=maxOf(bars.bottom,insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom)
            view.setPadding(bars.left,bars.top,bars.right,view.paddingBottom);padBottom();insets
        }
        ui.root.addOnLayoutChangeListener {view,_,_,_,_,_,_,_,_->if(view.paddingBottom!=(if(docked())0 else bottom))view.post {padBottom()}}
        androidx.core.view.ViewCompat.requestApplyInsets(ui.root)
    }
    private fun updateButton(){
        if(!::layout.isInitialized)return
        val needs=signingHere()
        // The bar holds Sign while this account still has to sign, otherwise Save copy once there is something to export.
        layout.sign.visibility=if(needs)View.VISIBLE else View.GONE;layout.sign.isEnabled=needs&&!busy&&file!=null
        apply.visibility=if(!needs&&file!=null&&canExport())View.VISIBLE else View.GONE;apply.isEnabled=!busy&&file!=null&&canExport()
        recordButton.visibility=if(needs)View.VISIBLE else View.GONE
        recordButton.isEnabled=!busy&&file!=null&&signature.hasSignature&&page<60
        describePlacement()
    }
    /** Tells the signer where "Sign document" puts the signature: the spot they tapped, or the page footer. */
    private fun describePlacement(){
        if(!::placementHint.isInitialized)return
        val placed=pendingSpot()!=null
        val placedElsewhere=spot!=null&&spotPage>=0&&spotPage!=page&&placementSupported&&signingHere()
        val pageText=if(pages>0)"Page ${page+1} of $pages" else "Loading page…"
        // Once this account has signed (and has nothing left to sign), the Sign view shows that instead of an empty pad.
        val mine=recordedSignatures().firstOrNull {(it["kind"]=="coordinator"&&coordinator)||(userId.isNotBlank()&&it["userId"]==userId&&it["kind"]!="coordinator")}
        val done=mine!=null&&!signingHere()&&!signature.hasSignature
        drawingArea.visibility=if(done)View.GONE else View.VISIBLE
        signingPageText.text=when {
            done->"You signed page ${recordedPage(mine!!)+1}"+((mine["signedAt"] as? Number)?.toLong()?.takeIf {it>0}
                ?.let {" on "+java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(it))}.orEmpty())+"."
            page>=60->"Signing is limited to pages 1–60."
            placedElsewhere->"$pageText · signature placed on page ${spotPage+1} (Tap to jump)"
            !signingHere()&&!signature.hasSignature->pageText
            placed->"$pageText · where you placed it"
            else->"$pageText · bottom of the page"
        }
        if(placedElsewhere){
            signingPageText.setTextColor(getColor(R.color.co_violet))
            signingPageText.isClickable=true;signingPageText.isFocusable=true
            signingPageText.setOnClickListener {if(!busy&&pages>0){page=spotPage.coerceIn(0,pages-1);renderPage()}}
        }else{
            signingPageText.setTextColor(getColor(R.color.co_ink_secondary))
            signingPageText.isClickable=false;signingPageText.setOnClickListener(null)
        }
        recordButton.text=if(pages>0)"Sign page ${page+1}" else "Sign document"
        // Above the stage while signing: where to tap or drag (never covers top of the page).
        val showBanner=file!=null&&signingHere()&&placementSupported&&layout.tab==2
        (placementHint.parent as? View)?.visibility=if(showBanner)View.VISIBLE else View.GONE
        placementHint.visibility=if(showBanner)View.VISIBLE else View.GONE
        placementHint.text=if(placed)"Drag box or tap to move signature" else "Tap the page where you want to sign"
        resetSpotChip.visibility=if(showBanner&&placed)View.VISIBLE else View.GONE
    }
    /** Draws recorded signatures (and this signer's pending one) on the preview, laid out exactly as the signed copy. */
    private fun refreshOverlays(){
        if(!::preview.isInitialized)return
        val (width,height)=pageSize?:run {preview.overlays=emptyList();return}
        val recorded=recordedSignatures().withIndex().filter {recordedPage(it.value)==page}
        val showGuide=layout.tab==2||pendingSpot()!=null
        val pending=signature.hasSignature||(signingHere()&&showGuide)
        val spots=recorded.map {spotOf(it.value)}+if(pending)listOf(pendingSpot()) else emptyList()
        val boxes=runCatching {SignatureLayout.boxes(width,height,spots)}.getOrNull()
        var recycleAfter:Bitmap?=null
        if(pending&&signature.hasSignature){
            if(pendingDirty||pendingImage==null){
                recycleAfter=pendingImage
                pendingImage=signature.image()
                pendingDirty=false
            }
        }else{
            recycleAfter=pendingImage
            pendingImage=null
            pendingDirty=true
        }
        preview.overlays=if(boxes==null)emptyList() else boxes.mapIndexed {index,box->
            val area=android.graphics.RectF(box.left/width,box.top/height,(box.left+box.width)/width,(box.top+box.height)/height)
            if(index<recorded.size)CoordinatorPdfPreview.Overlay(area,recordedImages[recorded[index].index],captionOf(recorded[index].value))
            else CoordinatorPdfPreview.Overlay(area,pendingImage,myTitle(),pending=true)
        }
        recycleAfter?.takeIf {it!==pendingImage}?.recycle()
        describePlacement()
    }
    private fun active()=!isFinishing&&!isDestroyed&&SupabaseAuth.getInstance().currentUser?.uid==userId
    private fun load() {
        val source=intent.getStringExtra("source").orEmpty();val id=intent.getStringExtra("record").orEmpty()
        if(source !in setOf("organizationDocuments","renewalRequirements")||id.isBlank()||'/' in id){status.text="This submitted document is unavailable.";return}
        SupabaseDatabase.getInstance().organizationWorkflow(workflow("document_info")).addOnSuccessListener(this) {info->
            if(!active())return@addOnSuccessListener
            showInfo(info)
            filename=currentRecord.text("fileName").ifBlank {currentRecord.text("requirementName").ifBlank {"Submitted document"}}.replace(Regex("[\\\\/:*?\"<>|]"),"_").take(120)
            originalUrl=currentRecord.text("fileUrl").ifBlank {currentRecord.text("documentUrl")}
            if(!originalUrl.startsWith("https://")){status.text="No secure document link is available.";return@addOnSuccessListener}
            busy=true;updateButton();status.text=filename+"\nLoading PDF preview…"
            worker.execute {
                runCatching {download(originalUrl)}.onSuccess {downloaded->runOnUiThread {if(active()){file=downloaded;renderPage()}else downloaded.delete()}}
                    .onFailure {runOnUiThread {if(active()){busy=false;status.text=filename+"\nPDF preview could not be loaded. Open the original file to view it.";updateButton()}}}
            }
        }.addOnFailureListener(this) {status.text="Could not load this document. Reopen it from Documents to retry."}
    }
    private fun workflow(command:String)=JSONObject().put("command",command).put("path",intent.getStringExtra("source").orEmpty()+"/"+intent.getStringExtra("record").orEmpty())
    @Suppress("UNCHECKED_CAST") private fun showInfo(info:JSONObject){
        currentRecord=CoordinatorEntry(intent.getStringExtra("record").orEmpty(),DocumentJson.decode(info.getJSONObject("document")) as Map<String,Any?>)
        mayManage=info.optBoolean("mayManage")
        maySign=info.optBoolean("maySign");mayReview=info.optBoolean("mayReview")
        currentOfficerTerm=info.optString("currentOfficerTerm")
        placementSupported=info.optBoolean("signaturePlacement")
        val previousImages=recordedImages
        recordedImages=recordedSignatures().withIndex().mapNotNull {(index,entry)->runCatching {
            val bytes=android.util.Base64.decode(entry["signaturePng"] as String,android.util.Base64.DEFAULT)
            android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size)
        }.getOrNull()?.let {index to it}}.toMap()
        refreshOverlays()
        signers.removeAllViews()
        val byPng=recordedSignatures().withIndex().mapNotNull {(i,entry)->
            (entry["signaturePng"] as? String)?.let {png->recordedImages[i]?.let {bmp->png to bmp}}
        }.toMap()
        CoordinatorDocumentUi.signatures(signers,currentRecord,userId,coordinator,byPng){target->
            if(!busy&&pages>0){page=target.coerceIn(0,pages-1);showTab(0);renderPage()}
        }
        previousImages.values.forEach {it.recycle()}
        layout.progress(currentRecord,userId,coordinator)
        // Sign straight from the timeline: it opens the page with the signing panel, where the signer places and draws.
        if(signingHere())CoordinatorKit.add(signers,CoordinatorKit.button(this,"Sign now",CoordinatorKit.Style.PRIMARY,R.drawable.co_ic_pen){showTab(2)},14)
        // Nothing left to sign here (signed elsewhere, or a restored signing view): show the page instead of an empty panel.
        else if(layout.tab==2&&!signature.hasSignature)showTab(0)
        val required=DocumentSigning.required(currentRecord)
        // Same button kit and sentence case as the rest of the document screen; the destructive Archive comes last.
        if(mayManage&&required.isEmpty()&&!currentRecord.flag("archived")&&DocumentSigning.supportsSigning(currentRecord))
            CoordinatorKit.add(signers,CoordinatorKit.button(this,"Request signatures",CoordinatorKit.Style.PRIMARY,R.drawable.co_ic_pen){
                if(!busy&&file!=null)requestSignatures() else notice("Signatures require a PDF. Open the original to review other file types, or upload a PDF for signing.")},10)
        if(!DocumentSigning.supportsSigning(currentRecord))CoordinatorKit.note(signers,"This file can be reviewed in its original app. Upload a PDF to use digital signing.",gap=10)
        if(mayManage&&required.isNotEmpty()&&!DocumentSigning.signed(currentRecord)&&!DocumentSigning.cancelled(currentRecord))
            CoordinatorKit.add(signers,CoordinatorKit.button(this,"Cancel signature request",CoordinatorKit.Style.DANGER){confirmWorkflow("cancel_signatures","Cancel the incomplete signature request?")},10)
        showReviews()
        // Managing the file (classify, refresh, archive) sits in its own section below the signing work.
        val manage=mayManage&&intent.getStringExtra("source")=="organizationDocuments"&&!currentRecord.flag("archived")
        CoordinatorKit.section(signers,if(manage)"Manage document" else "Status",CoordinatorKit.link(this,"Refresh"){refreshInfo()}.apply {contentDescription="Refresh status"})
        if(manage) {
            val purposes=arrayOf(getString(R.string.document_purpose_officers),getString(R.string.document_purpose_general))
            val current=when(currentRecord.text("documentPurpose")){"officer_list"->0;"general"->1;else->-1}
            CoordinatorKit.row(CoordinatorKit.group(signers),CoordinatorKit.tile(this,R.drawable.co_ic_clipboard,CoordinatorKit.Tone.VIOLET,40),getString(R.string.document_purpose),
                if(current<0)getString(R.string.document_purpose_unclassified) else purposes[current]) {
                if(!busy)androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.document_purpose)
                    .setSingleChoiceItems(purposes,current){dialog,index->
                        dialog.dismiss();saveWorkflow(workflow("classify_document").put("purpose",if(index==0)"officer_list" else "general"))
                    }.setNegativeButton(android.R.string.cancel,null).show()
            }
            CoordinatorKit.add(signers,CoordinatorKit.button(this,"Archive document",CoordinatorKit.Style.DANGER){confirmWorkflow("archive_document","Archive this document?")},10)
        } else CoordinatorKit.fine(signers,"Signatures and reviews update here as people act. Use Refresh to check now.",10)
        updateButton()
    }
    private fun readPageText(){
            val source=file
            if(source==null||busy){notice("Wait for the PDF preview to finish loading.");return}
            val selectedPage=page;busy=true;updateButton()
            worker.execute {
                val extracted=runCatching {CoordinatorPdfExport.pageText(source,selectedPage)}
                runOnUiThread {if(active()){
                    busy=false;updateButton()
                    val readable=CoordinatorUi.text(this,"",16f).apply {setTextColor(getColor(R.color.home_ink));setPadding(24,16,24,16);setTextIsSelectable(true)
                        text=extracted.getOrNull()?.ifBlank {"This page has no extractable text. Scanned images need a text alternative from the document owner."}?:"Text could not be extracted. Open the original document to continue."}
                    androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Page ${selectedPage+1} - Document text").setView(ScrollView(this).apply {addView(readable)}).setPositiveButton("Close",null).show()
                }}
            }
    }
    private fun refreshInfo(){
        signers.findViewById<EditText>(R.id.officerReviewRemarks)?.let {reviewDraft=it.text.toString()}
        maySign=false;mayReview=false;updateButton()
        SupabaseDatabase.getInstance().organizationWorkflow(workflow("document_info")).addOnSuccessListener(this){if(active()){
            showInfo(it)
            val currentUrl=currentRecord.text("fileUrl").ifBlank {currentRecord.text("documentUrl")}
            if(originalUrl.isNotBlank()&&currentUrl!=originalUrl){
                val oldFile=file;file=null;preview.setImageDrawable(null);bitmap?.recycle();bitmap=null
                pages=0;page=0;pageSize=null;spot=null;spotPage=-1;signature.clear()
                worker.execute {oldFile?.delete()}
                load()
            }
        }}.addOnFailureListener(this){
            if(!active())return@addOnFailureListener
            maySign=false;mayReview=false;updateButton();signers.removeAllViews()
            CoordinatorKit.note(signers,"Document access couldn't be confirmed. Recheck your connection and current officer assignment.",warn=true,gap=10)
            CoordinatorKit.add(signers,CoordinatorKit.button(this,"Retry",CoordinatorKit.Style.PRIMARY,R.drawable.co_ic_refresh){refreshInfo()},10)
            if(layout.tab!=1)notice("Could not refresh document status. Open Signatures to retry.")
        }
    }
    private fun confirmWorkflow(command:String,title:String){if(busy)return;androidx.appcompat.app.AlertDialog.Builder(this).setTitle(title).setMessage("The original file and recorded signatures will be retained.").setNegativeButton("Cancel",null).setPositiveButton("Confirm"){_,_->saveWorkflow(workflow(command))}.show()}
    private fun recordSignature(){
        if(busy||file==null||!signature.hasSignature||page>=60)return
        val drawing=signature.image();val bytes=ByteArrayOutputStream()
        try{drawing.compress(Bitmap.CompressFormat.PNG,100,bytes)}finally{drawing.recycle()}
        val requestId=(currentRecord.values["signing"] as? Map<*,*>)?.get("requestId") as? String?:return
        val request=workflow("sign_document").put("requestId",requestId).put("pageNumber",page+1).put("signaturePng",android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP))
        pendingSpot()?.let {request.put("placement",JSONObject().put("x",it.x.toDouble()).put("y",it.y.toDouble()))}
        saveWorkflow(request)
    }
    private fun requestSignatures(reviews:Boolean=false){
        if(busy||assigningOfficers)return
        assigningOfficers=true
        val org=currentRecord.text("organizationId")
        SupabaseDatabase.getInstance().collection("memberships").whereEqualTo("organizationId",org).whereEqualTo("status","approved").whereEqualTo("role","officer").get(useCache=false)
            .addOnSuccessListener(this){snapshot->
                assigningOfficers=false
                if(!active())return@addOnSuccessListener
                val coordinatorUid=(currentRecord.values["coordinatorId"] as? String).orEmpty()
                // The President is always a required signer; skip blank positions and skip coordinator when requesting signers.
                val officers=snapshot.documents.filter {officer->
                    val sid=officer.getString("studentId").orEmpty()
                    if(userId.isNotBlank()&&sid==userId)return@filter false
                    if(!reviews&&coordinatorUid.isNotBlank()&&sid==coordinatorUid)return@filter false
                    if(officer.getString("position").orEmpty().isBlank())return@filter false
                    val term=officer.getString("officerTerm").orEmpty()
                    term.isBlank()||currentOfficerTerm.isBlank()||OrganizationWorkspaceData.normalizedTerm(term)==OrganizationWorkspaceData.normalizedTerm(currentOfficerTerm)
                }
                DocumentAssignmentDialog.show(this,officers,reviews,intent.getStringExtra("source")=="renewalRequirements"){body->
                    saveWorkflow(body.put("path",workflow("document_info").getString("path")))
                }
            }.addOnFailureListener(this){assigningOfficers=false;if(active())notice("Could not load assigned officers. Please try again.")}
    }
    private fun saveWorkflow(body:JSONObject){
        if(busy)return;busy=true;status.text=filename+"\nSaving document update…";updateButton()
        val signed=body.optString("command")=="sign_document";val signedPage=body.optInt("pageNumber",page+1)
        SupabaseDatabase.getInstance().organizationWorkflow(body).addOnSuccessListener {result->
            busy=false;if(active()){
                // After signing, return to the page so the signer sees the signature where it was applied.
                signature.clear()
                if(signed){spot=null;spotPage=-1;showTab(0);if(page!=signedPage-1&&file!=null){page=(signedPage-1).coerceIn(0,maxOf(0,pages-1));renderPage()}}
                if(result.has("document")){showInfo(result)} else refreshInfo()
                status.text=filename+"\n"+summary()
                notice(if(signed)"Signature recorded on page $signedPage. It now appears on the document." else "Document updated successfully.")
                updateButton()
            }
        }.addOnFailureListener {busy=false;if(active()){status.text=filename+"\n"+summary();updateButton();notice(it.message?:"Could not update the document. Please try again.")}}
    }
    private fun showReviews(){
        CoordinatorDocumentUi.reviews(signers,currentRecord,userId)
        val reviews=DocumentReviews.required(currentRecord)
        val mine=reviews.firstOrNull {it.userId==userId}
        if(mayReview&&mine?.status=="pending"&&!currentRecord.flag("archived")&&!DocumentReviews.cancelled(currentRecord)){
            CoordinatorDocumentUi.reviewActions(signers,reviewDraft) reviewDecision@{decision,message->
                if(busy)return@reviewDecision
                androidx.appcompat.app.AlertDialog.Builder(this).setTitle(if(decision=="reviewed")"Record your completed review?" else "Reject this document review?")
                    .setMessage("Your decision and remarks will be recorded against your account. This does not approve the organization's renewal.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Confirm"){_,_->
                        val request=(currentRecord.values["reviewing"] as? Map<*,*>)?.get("requestId") as? String?:return@setPositiveButton
                        saveWorkflow(workflow("review_document").put("requestId",request).put("decision",decision).put("remarks",message))
                    }.show()
            }
        }
        if(mayManage&&reviews.isEmpty()&&!currentRecord.flag("archived"))CoordinatorKit.add(signers,CoordinatorKit.button(this,"Assign a review",CoordinatorKit.Style.SECONDARY,R.drawable.co_ic_clipboard){if(!busy)requestSignatures(true)},10)
        if(mayManage&&reviews.any {it.status=="pending"}&&!DocumentReviews.cancelled(currentRecord))CoordinatorKit.add(signers,CoordinatorKit.button(this,"Cancel review request",CoordinatorKit.Style.DANGER){confirmWorkflow("cancel_reviews","Cancel the incomplete review request?")},10)
        if(maySign.not()&&DocumentSigning.needs(currentRecord,userId,coordinator)&&mine?.status=="pending")CoordinatorKit.note(signers,"Complete your assigned review before signing this document.",gap=10)
    }
    private fun download(address:String):File {
        var current=URL(address)
        repeat(5) {
            require(current.protocol=="https")
            val connection=current.openConnection() as HttpURLConnection
            connection.connectTimeout=15000;connection.readTimeout=15000;connection.instanceFollowRedirects=false
            try {
                if(connection.responseCode in 300..399){current=URL(current,connection.getHeaderField("Location")?:error("Missing location"));return@repeat}
                require(connection.responseCode in 200..299)
                val result=File.createTempFile("coordinator-document-",".pdf",cacheDir)
                try {connection.inputStream.use {input->result.outputStream().use {output->val bytes=ByteArray(8192);var total=0;while(true){val count=input.read(bytes);if(count<0)break;total+=count;require(total<=25*1024*1024);output.write(bytes,0,count)}}};return result}
                catch(error:Throwable){result.delete();throw error}
            } finally {connection.disconnect()}
        }
        error("Too many redirects")
    }
    private fun renderPage() {
        val source=file?:return
        busy=true;updateButton();val current=page
        worker.execute {
            runCatching {
                PdfRenderer(ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY)).use {renderer->
                    val count=renderer.pageCount
                    renderer.openPage(current.coerceIn(0,count-1)).use {pdf->
                        val width=1000;val height=(pdf.height.toFloat()/pdf.width*width).toInt().coerceIn(1,4000)
                        val image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);image.eraseColor(Color.WHITE);pdf.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        Triple(image,count,pdf.width.toFloat() to pdf.height.toFloat())
                    }
                }
            }.onSuccess {(image,count,size)->runOnUiThread {if(active()){
                val oldBitmap=bitmap;bitmap=image;pages=count;page=page.coerceIn(0,count-1);pageSize=size
                preview.setImageBitmap(image);oldBitmap?.recycle();preview.reset();status.text=filename+"\n"+summary();pageLabel.text="${page+1} / $pages";busy=false;refreshOverlays();updateButton()
            }else image.recycle()}}
                .onFailure {runOnUiThread {if(active()){busy=false;val badFile=file;file=null;worker.execute {badFile?.delete()};status.text=filename+"\nThis file cannot be previewed as a PDF. Open the original instead.";updateButton()}}}
        }
    }
    private fun export(uri:Uri) {
        val source=file?:run {notice("Preview is still loading. Please try exporting again.");return};if(busy||!canExport()){notice("Record or draw a signature after the preview finishes loading.");return}
        val marks=mutableListOf<CoordinatorPdfExport.Mark>()
        try {
            recordedSignatures().forEach {entry->
                val bytes=android.util.Base64.decode(entry["signaturePng"] as? String?:error("Missing signature"),android.util.Base64.DEFAULT)
                val image=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size)?:error("Unreadable signature")
                marks.add(CoordinatorPdfExport.Mark(image,recordedPage(entry),spotOf(entry),captionOf(entry)))
            }
            // An unrecorded drawing is labelled with the signer's role only: it has no recorded date.
            if(signature.hasSignature&&page<60)marks.add(CoordinatorPdfExport.Mark(signature.image(),page,pendingSpot(),myTitle()))
        } catch(error:Exception){marks.forEach {it.image.recycle()};notice("A recorded signature could not be loaded. Refresh signature status before exporting.");return}
        busy=true;updateButton()
        worker.execute {
            val result=runCatching {
                contentResolver.openOutputStream(uri)?.use {stream->CoordinatorPdfExport.signedCopy(source,marks,stream)}?:error("No output stream")
            }
            marks.forEach {it.image.recycle()};runOnUiThread {if(active()){busy=false;updateButton();notice(if(result.isSuccess)"Signed PDF copy saved. The original review status is unchanged." else "Could not save the signed copy. Check the chosen location and PDF, then try again.")}}
        }
    }
    /** "PDF · 2 pages · 1 of 2 signed": the line under the file name once the page is shown. */
    private fun summary():String {
        val required=DocumentSigning.required(currentRecord)
        val signing=when {
            required.isEmpty()->""
            DocumentSigning.cancelled(currentRecord)->"Request cancelled"
            DocumentSigning.signed(currentRecord)->"Fully signed"
            else->"${required.count {it.status=="signed"}} of ${required.size} signed"
        }
        return listOf("PDF",if(pages>0)"$pages page"+(if(pages==1)"" else "s") else "",signing).filter(String::isNotBlank).joinToString(" · ")
    }
    /** Messages show as a snackbar above the dock (they used to be toasts at the bottom edge, under the dock). */
    private fun notice(text:String){
        val host=findViewById<View>(android.R.id.content)?:return
        com.google.android.material.snackbar.Snackbar.make(host,text,com.google.android.material.snackbar.Snackbar.LENGTH_LONG).apply {
            findViewById<View>(R.id.customBottomNav)?.takeIf {it.isShown}?.let {anchorView=it}
            setTextMaxLines(4)
        }.show()
    }
    override fun onRestoreInstanceState(savedInstanceState:Bundle){
        super.onRestoreInstanceState(savedInstanceState)
        if(savedInstanceState.getString("uid")!=userId)signature.clear()
    }
    override fun onSaveInstanceState(state:Bundle){
        if(::signers.isInitialized)signers.findViewById<EditText>(R.id.officerReviewRemarks)?.let {reviewDraft=it.text.toString()}
        state.putInt("tab",findViewById<View>(R.id.uiDocumentRoot)?.getTag(R.id.uiDocumentTab) as? Int?:0);state.putString("uid",userId);state.putInt("page",page);state.putString("reviewDraft",reviewDraft)
        spot?.let {state.putFloatArray("spot",floatArrayOf(spotPage.toFloat(),it.x,it.y))}
        super.onSaveInstanceState(state)
    }
    override fun onResume(){super.onResume();if(requested&&::signers.isInitialized)refreshInfo()}
    override fun onDestroy(){
        if(::preview.isInitialized){preview.overlays=emptyList();preview.setImageDrawable(null)}
        if(::signature.isInitialized){signature.committed=null;signature.clear()}
        recordedImages.values.forEach {it.recycle()};recordedImages=emptyMap();pendingImage?.recycle();pendingImage=null
        bitmap?.recycle();bitmap=null
        val oldFile=file;file=null
        worker.execute {oldFile?.delete()}
        worker.shutdown()
        super.onDestroy()
    }
}
