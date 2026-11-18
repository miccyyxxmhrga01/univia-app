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
import androidx.core.widget.NestedScrollView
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
    private lateinit var originalButton:TextView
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
    private fun recordedSignatures()=((currentRecord.values["signing"] as? Map<*,*>)?.get("required") as? List<*>)?.mapNotNull {it as? Map<*,*>}?.filter {it["status"]=="signed"}.orEmpty()
    private fun canExport()=signature.hasSignature||recordedSignatures().isNotEmpty()
    private val save=registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {uri->
        if(uri!=null)SupabaseDatabase.getInstance().organizationWorkflow(workflow("document_info")).addOnSuccessListener(this) {
            if(active()){
                val record=it.getJSONObject("document")
                val latest=record.optString("fileUrl").ifBlank {record.optString("documentUrl")}
                if(latest!=originalUrl){signature.clear();load();notice("The original document changed. Review it again before exporting.")}
                else {showInfo(it);export(uri)}
            }
        }.addOnFailureListener(this) {notice("Could not confirm access. Please try again.")}
    }
    override fun onCreate(saved:Bundle?) {
        val state=SessionRestore.state(this,saved) // Page and review remarks survive a restart.
        super.onCreate(state)
        userId=SupabaseAuth.getInstance().currentUser?.uid.orEmpty()
        if(state?.getString("uid")==userId){page=state.getInt("page");reviewDraft=state.getString("reviewDraft").orEmpty()}
        val ui=CoordinatorDocumentUi.build(this,{finish()}, {
            if(!busy&&file!=null&&canExport())save.launch(filename.substringBeforeLast('.')+"-signed.pdf")
        }, {
            if(originalUrl.startsWith("https://"))runCatching {startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(originalUrl)))}.onFailure {notice("No application can open this file.")}
        }, {if(!busy&&page>0){page--;renderPage()}}, {if(!busy&&page+1<pages){page++;renderPage()}}, {
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle(filename)
                .setMessage("${pages.takeIf {it>0}?.let {"$it pages\n"}.orEmpty()}Exports a PDF copy with all recorded signatures and any new drawing. Original document text is retained. Review status is unchanged.")
                .setPositiveButton("Close",null).show()
        },officer=intent.getBooleanExtra("officer.document",false),flow=intent.getBooleanExtra("officer.document.flow",false),readText=::readPageText,initialTab=state?.takeIf {it.getString("uid")==userId}?.getInt("tab",0))
        preview=ui.preview;signature=ui.signature;apply=ui.apply;status=ui.status;pageLabel=ui.page;originalButton=ui.original
        signers=ui.signers;recordButton=ui.record
        recordButton.setOnClickListener {
            if(!busy&&file!=null&&signature.hasSignature){
                androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Sign this document?")
                    .setMessage("Your signature will be recorded against this document and your verified account.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Sign document"){_,_->recordSignature()}.show()
            }
        }
        setContentView(ui.root);signature.changed={updateButton()};updateButton()
        AccountAccessGuard.attach(this) {access->
            coordinator=access.coordinator
            val allowed=access.coordinator||access.hasProfile
            if(allowed&&!requested){requested=true;load()};allowed
        }
        UniviaInsets.apply(this)
    }
    private fun updateButton(){
        if(::originalButton.isInitialized)originalButton.isEnabled=originalUrl.startsWith("https://")
        if(::apply.isInitialized){apply.isEnabled=!busy&&file!=null&&canExport();apply.alpha=if(apply.isEnabled)1f else .45f}
        if(::recordButton.isInitialized){recordButton.visibility=if(maySign&&DocumentSigning.needs(currentRecord,userId,coordinator))View.VISIBLE else View.GONE
            recordButton.isEnabled=!busy&&file!=null&&signature.hasSignature;recordButton.alpha=if(recordButton.isEnabled)1f else .45f}
        // Officer flow tab: "Proceed to sign" only while this account still has to sign (no duplicate "Back to document").
        findViewById<TextView>(R.id.officerProceedToSign)?.visibility=if(intent.getBooleanExtra("officer.document",false)&&::signers.isInitialized&&signers.visibility==View.VISIBLE&&
            maySign&&DocumentSigning.needs(currentRecord,userId,coordinator))View.VISIBLE else View.GONE
        // Officers with nothing to sign (review-only tasks) see just Open original under the preview.
        findViewById<TextView>(R.id.officerStartSigning)?.apply {val needs=maySign&&DocumentSigning.needs(currentRecord,userId,coordinator)
            visibility=if(needs)View.VISIBLE else View.GONE;isEnabled=needs&&!busy&&file!=null}
        findViewById<TextView>(R.id.officerSigningPage)?.text="Selected page: "+if(::pageLabel.isInitialized)pageLabel.text else "Loading…"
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
        signers.removeAllViews()
        CoordinatorDocumentUi.signatures(signers,currentRecord,userId,coordinator)
        val required=DocumentSigning.required(currentRecord)
        if(mayManage&&required.isEmpty()&&!currentRecord.flag("archived")&&DocumentSigning.supportsSigning(currentRecord))CoordinatorUi.add(signers,CoordinatorUi.button(this,"Request Signatures"){if(!busy&&file!=null)requestSignatures() else notice("Signatures require a PDF. Open the original to review other file types, or upload a PDF for signing.")})
        if(!DocumentSigning.supportsSigning(currentRecord))CoordinatorUi.add(signers,CoordinatorUi.text(this,"This file can be reviewed in its original app. Upload a PDF to use digital signing.",14f))
        if(mayManage&&required.isNotEmpty()&&!DocumentSigning.signed(currentRecord)&&!DocumentSigning.cancelled(currentRecord))
            CoordinatorUi.add(signers,CoordinatorUi.button(this,"Cancel Signature Request",true){confirmWorkflow("cancel_signatures","Cancel the incomplete signature request?")})
        if(mayManage&&intent.getStringExtra("source")=="organizationDocuments"&&!currentRecord.flag("archived"))
            CoordinatorUi.add(signers,CoordinatorUi.button(this,"Archive Document",true){confirmWorkflow("archive_document","Archive this document?")})
        showReviews()
        if(mayManage&&intent.getStringExtra("source")=="organizationDocuments"&&!currentRecord.flag("archived")) {
            val purposes=arrayOf(getString(R.string.document_purpose_officers),getString(R.string.document_purpose_general))
            val current=when(currentRecord.text("documentPurpose")){"officer_list"->0;"general"->1;else->-1}
            CoordinatorUi.row(signers,getString(R.string.document_purpose),if(current<0)getString(R.string.document_purpose_unclassified) else purposes[current]) {
                if(!busy)androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.document_purpose)
                    .setSingleChoiceItems(purposes,current){dialog,index->
                        dialog.dismiss();saveWorkflow(workflow("classify_document").put("purpose",if(index==0)"officer_list" else "general"))
                    }.setNegativeButton(android.R.string.cancel,null).show()
            }
        }
        CoordinatorUi.row(signers,"Refresh Signature Status",resource=R.drawable.ic_nav_documents){refreshInfo()}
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
            if(originalUrl.isNotBlank()&&currentUrl!=originalUrl){file?.delete();file=null;preview.setImageDrawable(null);bitmap?.recycle();bitmap=null;load()}
        }}.addOnFailureListener(this){
            maySign=false;mayReview=false;updateButton();signers.removeAllViews()
            CoordinatorUi.add(signers,CoordinatorUi.text(this,"Document access couldn't be confirmed. Recheck your connection and current officer assignment.",11f))
            CoordinatorUi.add(signers,CoordinatorUi.button(this,"Retry Document Access"){refreshInfo()})
        }
    }
    private fun confirmWorkflow(command:String,title:String){if(busy)return;androidx.appcompat.app.AlertDialog.Builder(this).setTitle(title).setMessage("The original file and recorded signatures will be retained.").setNegativeButton("Cancel",null).setPositiveButton("Confirm"){_,_->saveWorkflow(workflow(command))}.show()}
    private fun recordSignature(){
        if(busy||file==null||!signature.hasSignature)return
        val drawing=signature.image();val bytes=ByteArrayOutputStream()
        try{drawing.compress(Bitmap.CompressFormat.PNG,100,bytes)}finally{drawing.recycle()}
        val requestId=(currentRecord.values["signing"] as? Map<*,*>)?.get("requestId") as? String?:return
        saveWorkflow(workflow("sign_document").put("requestId",requestId).put("pageNumber",page+1).put("signaturePng",android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP)))
    }
    private fun requestSignatures(reviews:Boolean=false){
        val org=currentRecord.text("organizationId")
        SupabaseDatabase.getInstance().collection("memberships").whereEqualTo("organizationId",org).whereEqualTo("status","approved").whereEqualTo("role","officer").get(useCache=false)
            .addOnSuccessListener(this){snapshot->
                val officers=snapshot.documents.filter {officer->
                    val term=officer.getString("officerTerm").orEmpty()
                    term.isBlank()||currentOfficerTerm.isBlank()||OrganizationWorkspaceData.normalizedTerm(term)==OrganizationWorkspaceData.normalizedTerm(currentOfficerTerm)
                }
                DocumentAssignmentDialog.show(this,officers,reviews,intent.getStringExtra("source")=="renewalRequirements"){body->
                    saveWorkflow(body.put("path",workflow("document_info").getString("path")))
                }
            }.addOnFailureListener(this){notice("Could not load assigned officers. Please try again.")}
    }
    private fun saveWorkflow(body:JSONObject){
        if(busy)return;busy=true;status.text=filename+"\nSaving document update…";updateButton()
        SupabaseDatabase.getInstance().organizationWorkflow(body).addOnSuccessListener {
            busy=false;if(active()){signature.clear();status.text=filename;notice("Document updated successfully.");refreshInfo();updateButton()}
        }.addOnFailureListener {busy=false;if(active()){status.text=filename;updateButton();notice(it.message?:"Could not update the document. Please try again.")}}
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
        if(mayManage&&reviews.isEmpty()&&!currentRecord.flag("archived"))CoordinatorUi.add(signers,CoordinatorUi.button(this,"Assign Document Review"){if(!busy)requestSignatures(true)})
        if(mayManage&&reviews.any {it.status=="pending"}&&!DocumentReviews.cancelled(currentRecord))CoordinatorUi.add(signers,CoordinatorUi.button(this,"Cancel Review Request",true){confirmWorkflow("cancel_reviews","Cancel the incomplete review request?")})
        if(maySign.not()&&DocumentSigning.needs(currentRecord,userId,coordinator)&&mine?.status=="pending")CoordinatorUi.add(signers,CoordinatorUi.text(this,"Complete your assigned review before signing this document.",11f))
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
                        val image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);image.eraseColor(Color.WHITE);pdf.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);image to count
                    }
                }
            }.onSuccess {(image,count)->runOnUiThread {if(active()){bitmap?.recycle();bitmap=image;pages=count;page=page.coerceIn(0,count-1);preview.setImageBitmap(image);preview.reset();status.text=filename;pageLabel.text="${page+1} / $pages";busy=false;updateButton()}else image.recycle()}}
                .onFailure {runOnUiThread {if(active()){busy=false;file?.delete();file=null;status.text=filename+"\nThis file cannot be previewed as a PDF. Open the original instead.";updateButton()}}}
        }
    }
    private fun export(uri:Uri) {
        val source=file?:run {notice("Preview is still loading. Please try exporting again.");return};if(busy||!canExport()){notice("Record or draw a signature after the preview finishes loading.");return}
        val marks=mutableListOf<CoordinatorPdfExport.Mark>()
        try {
            recordedSignatures().forEach {entry->
                val bytes=android.util.Base64.decode(entry["signaturePng"] as? String?:error("Missing signature"),android.util.Base64.DEFAULT)
                val image=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size)?:error("Unreadable signature")
                marks.add(CoordinatorPdfExport.Mark(image,((entry["pageNumber"] as? Number)?.toInt()?:1)-1))
            }
            if(signature.hasSignature)marks.add(CoordinatorPdfExport.Mark(signature.image(),page))
        } catch(error:Exception){marks.forEach {it.image.recycle()};notice("A recorded signature could not be loaded. Refresh signature status before exporting.");return}
        busy=true;updateButton()
        worker.execute {
            val result=runCatching {
                contentResolver.openOutputStream(uri)?.use {stream->CoordinatorPdfExport.signedCopy(source,marks,stream)}?:error("No output stream")
            }
            marks.forEach {it.image.recycle()};runOnUiThread {if(active()){busy=false;updateButton();notice(if(result.isSuccess)"Signed PDF copy saved. The original review status is unchanged." else "Could not save the signed copy. Check the chosen location and PDF, then try again.")}}
        }
    }
    private fun notice(text:String)=Toast.makeText(this,text,Toast.LENGTH_LONG).show()
    override fun onRestoreInstanceState(savedInstanceState:Bundle){
        super.onRestoreInstanceState(savedInstanceState)
        if(savedInstanceState.getString("uid")!=userId)signature.clear()
    }
    override fun onSaveInstanceState(state:Bundle){
        signers.findViewById<EditText>(R.id.officerReviewRemarks)?.let {reviewDraft=it.text.toString()}
        state.putInt("tab",findViewById<View>(R.id.uiDocumentRoot).getTag(R.id.uiDocumentTab) as? Int?:0);state.putString("uid",userId);state.putInt("page",page);state.putString("reviewDraft",reviewDraft);super.onSaveInstanceState(state)
    }
    override fun onResume(){super.onResume();if(requested&&::signers.isInitialized)refreshInfo()}
    override fun onDestroy(){worker.shutdown();if(::signature.isInitialized)signature.clear();bitmap?.recycle();file?.delete();super.onDestroy()}
}
