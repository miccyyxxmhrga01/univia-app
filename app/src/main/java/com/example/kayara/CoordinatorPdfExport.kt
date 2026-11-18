package com.example.kayara

import android.graphics.Bitmap
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.OutputStream

/** Append signature images without replacing the original text, links or page structure. */
internal object CoordinatorPdfExport {
    data class Mark(val image:Bitmap,val page:Int)
    fun signedCopy(source:File,signature:Bitmap,signedPage:Int,stream:OutputStream) = signedCopy(source,listOf(Mark(signature,signedPage)),stream)
    fun signedCopy(source:File,marks:List<Mark>,stream:OutputStream) {
        PDDocument.load(source).use {document->
            require(document.numberOfPages in 1..60 && marks.isNotEmpty() && marks.size<=32)
            require(document.currentAccessPermission.canModify()) {"This PDF does not permit modification."}
            require(marks.all {it.page in 0 until document.numberOfPages})
            marks.groupBy {it.page}.forEach {(index,pageMarks)->
                val page=document.getPage(index);val crop=page.cropBox
                val rotation=((page.rotation%360)+360)%360
                val width=if(rotation%180==0)crop.width else crop.height
                val height=if(rotation%180==0)crop.height else crop.width
                val columns=minOf(3,pageMarks.size);val rows=(pageMarks.size+columns-1)/columns
                val cell=(width-24)/columns;val markHeight=minOf(45f,cell/4)
                require(cell>16 && rows*(markHeight+8)+24<height)
                PDPageContentStream(document,page,PDPageContentStream.AppendMode.APPEND,true,true).use {canvas->
                    canvas.transform(when(rotation){
                        90->Matrix(0f,1f,-1f,0f,crop.upperRightX,crop.lowerLeftY)
                        180->Matrix(-1f,0f,0f,-1f,crop.upperRightX,crop.upperRightY)
                        270->Matrix(0f,-1f,1f,0f,crop.lowerLeftX,crop.upperRightY)
                        else->Matrix.getTranslateInstance(crop.lowerLeftX,crop.lowerLeftY)
                    })
                    pageMarks.forEachIndexed {slot,mark->
                        canvas.drawImage(LosslessFactory.createFromImage(document,mark.image),12f+(slot%columns)*cell+(cell-minOf(180f,cell-4))/2,
                            12f+(slot/columns)*(markHeight+8),minOf(180f,cell-4),markHeight)
                    }
                }
            }
            document.save(stream)
        }
    }
    fun pageText(source:File,page:Int):String = PDDocument.load(source).use {document->
        require(page in 0 until document.numberOfPages)
        com.tom_roush.pdfbox.text.PDFTextStripper().apply {startPage=page+1;endPage=page+1;sortByPosition=true}.getText(document).trim()
    }
}
