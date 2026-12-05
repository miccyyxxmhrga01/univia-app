package com.example.kayara

import android.graphics.Bitmap
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.OutputStream

/**
 * Where each signature goes on a page. The preview and the exported copy both use this, so what the signer sees
 * on screen is where the signature lands in the PDF. Units are PDF points on the page as displayed (rotation
 * applied), measured from the top-left corner.
 */
internal object SignatureLayout {
    /** A signer-chosen spot: the centre of the signature as a fraction (0..1) of the displayed page. */
    data class Spot(val x:Float,val y:Float)
    /**
     * The signature image area. Its caption sits in the [CAPTION] band directly above, like a "signed by" stamp:
     * the space under a signature line usually holds the form's own printed name, which a caption would cover.
     */
    data class Box(val left:Float,val top:Float,val width:Float,val height:Float)
    const val CAPTION=9f
    /** Caption type size as a fraction of the signature height (6.5pt on a 45pt signature), shared with the preview. */
    const val CAPTION_SCALE=6.5f/45f
    private const val MARGIN=12f
    private const val MAX_WIDTH=180f
    fun valid(spot:Spot?)=spot!=null&&spot.x in 0f..1f&&spot.y in 0f..1f
    /**
     * Placed signatures are centred on their spot and kept inside the page. The others share the bottom margin
     * in up to three columns, in signing order (the layout signed copies have always used).
     */
    fun boxes(width:Float,height:Float,spots:List<Spot?>):List<Box> {
        require(width>0f&&height>0f)
        val placedCap=if(width>1200f)maxOf(MAX_WIDTH,width*.28f) else MAX_WIDTH
        val footer=spots.indices.filter {!valid(spots[it])}
        val columns=minOf(3,footer.size).coerceAtLeast(1);val cell=(width-MARGIN*2)/columns
        val footerWidth=minOf(placedCap,cell-4)
        val footerHeight=minOf(if(width>1200f)footerWidth/4 else 45f,cell/4)
        val rows=(footer.size+columns-1)/columns
        require(footer.isEmpty()||(cell>16&&rows*(footerHeight+CAPTION+8)+MARGIN*2<height)) {"Too many signatures for this page."}
        val placedWidth=minOf(placedCap,width*.32f);val placedHeight=placedWidth/4
        return spots.mapIndexed {index,spot->
            if(valid(spot)){
                val left=(spot!!.x*width-placedWidth/2).coerceIn(4f,maxOf(4f,width-placedWidth-4f))
                val minTop=minOf(4f+CAPTION,maxOf(0f,height-placedHeight))
                val top=(spot.y*height-placedHeight/2).coerceIn(minTop,maxOf(minTop,height-placedHeight-4f))
                Box(left,top,placedWidth,placedHeight)
            }else{
                val slot=footer.indexOf(index)
                val bottom=MARGIN+(slot/columns)*(footerHeight+CAPTION+8)
                Box(MARGIN+(slot%columns)*cell+(cell-footerWidth)/2,height-bottom-footerHeight,footerWidth,footerHeight)
            }
        }
    }
}

/** Append signature images without replacing the original text, links or page structure. */
internal object CoordinatorPdfExport {
    /** [caption] (for example "President · Nov 19, 2026") is printed small under the signature. */
    data class Mark(val image:Bitmap,val page:Int,val spot:SignatureLayout.Spot?=null,val caption:String="")
    fun signedCopy(source:File,signature:Bitmap,signedPage:Int,stream:OutputStream) = signedCopy(source,listOf(Mark(signature,signedPage)),stream)
    fun signedCopy(source:File,marks:List<Mark>,stream:OutputStream) {
        PDDocument.load(source).use {document->
            require(document.numberOfPages in 1..60) {"Signed copy export supports PDFs up to 60 pages."}
            require(marks.isNotEmpty()&&marks.size<=32) {"Signed copy export supports up to 32 signatures."}
            require(document.currentAccessPermission.canModify()) {"This PDF does not permit modification."}
            require(marks.all {it.page in 0 until document.numberOfPages})
            val font=PDType1Font.HELVETICA
            marks.groupBy {it.page}.forEach {(index,pageMarks)->
                val page=document.getPage(index);val crop=page.cropBox
                val rotation=((page.rotation%360)+360)%360
                val width=if(rotation%180==0)crop.width else crop.height
                val height=if(rotation%180==0)crop.height else crop.width
                val boxes=SignatureLayout.boxes(width,height,pageMarks.map {it.spot})
                PDPageContentStream(document,page,PDPageContentStream.AppendMode.APPEND,true,true).use {canvas->
                    canvas.transform(when(rotation){
                        90->Matrix(0f,1f,-1f,0f,crop.upperRightX,crop.lowerLeftY)
                        180->Matrix(-1f,0f,0f,-1f,crop.upperRightX,crop.upperRightY)
                        270->Matrix(0f,-1f,1f,0f,crop.lowerLeftX,crop.upperRightY)
                        else->Matrix.getTranslateInstance(crop.lowerLeftX,crop.lowerLeftY)
                    })
                    pageMarks.zip(boxes).forEach {(mark,box)->
                        val bottom=height-box.top-box.height
                        canvas.drawImage(LosslessFactory.createFromImage(document,mark.image),box.left,bottom,box.width,box.height)
                        val caption=printable(mark.caption,font)
                        if(caption.isNotBlank()){
                            var size=box.height*SignatureLayout.CAPTION_SCALE
                            while(size>4f&&font.getStringWidth(caption)/1000*size>box.width+40)size-=.5f
                            val textWidth=font.getStringWidth(caption)/1000*size
                            val captionY=minOf(bottom+box.height+1.5f,maxOf(2f,height-size-1f))
                            canvas.beginText();canvas.setFont(font,size)
                            canvas.setNonStrokingColor(0.29f,0.27f,0.4f)
                            canvas.newLineAtOffset((box.left+(box.width-textWidth)/2).coerceIn(2f,maxOf(2f,width-textWidth-2f)),captionY)
                            canvas.showText(caption);canvas.endText()
                        }
                    }
                }
            }
            document.save(stream)
        }
    }
    /** Standard PDF fonts only cover Latin text; anything else is dropped from the caption instead of failing the export. */
    private fun printable(text:String,font:PDType1Font):String = text.take(80).filter {char->runCatching {font.encode(char.toString())}.isSuccess}.trim()
    fun pageText(source:File,page:Int):String = PDDocument.load(source).use {document->
        require(page in 0 until document.numberOfPages)
        com.tom_roush.pdfbox.text.PDFTextStripper().apply {startPage=page+1;endPage=page+1;sortByPosition=true}.getText(document).trim()
    }
}
