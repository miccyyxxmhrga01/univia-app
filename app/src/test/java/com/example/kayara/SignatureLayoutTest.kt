package com.example.kayara

import org.junit.Assert.*
import org.junit.Test

class SignatureLayoutTest {
    private val a4w=595.28f;private val a4h=841.89f

    @Test fun footerSignaturesKeepTheBottomMarginLayoutWithRoomForCaptions(){
        val boxes=SignatureLayout.boxes(a4w,a4h,listOf(null,null))
        assertEquals(2,boxes.size)
        boxes.forEach {b->
            // The image sits on the 12pt bottom margin; its caption band is above it, still in the margin area.
            assertEquals(a4h-12f,b.top+b.height,.01f);assertTrue(b.top-SignatureLayout.CAPTION>a4h-80f)
            assertTrue(b.left>=12f&&b.left+b.width<=a4w-12f)
        }
        assertEquals(boxes[0].top,boxes[1].top,.01f);assertTrue(boxes[0].left+boxes[0].width<=boxes[1].left)
    }
    @Test fun placedSignatureIsCentredOnItsSpotAndStaysOnThePage(){
        val placed=SignatureLayout.boxes(a4w,a4h,listOf(SignatureLayout.Spot(.5f,.5f)))[0]
        assertEquals(a4w/2,placed.left+placed.width/2,.01f);assertEquals(a4h/2,placed.top+placed.height/2,.01f)
        val corner=SignatureLayout.boxes(a4w,a4h,listOf(SignatureLayout.Spot(1f,1f)))[0]
        assertTrue(corner.left+corner.width<=a4w-4f);assertTrue(corner.top+corner.height<=a4h-4f)
        // At the top edge the caption above the signature must still fit on the page.
        val origin=SignatureLayout.boxes(a4w,a4h,listOf(SignatureLayout.Spot(0f,0f)))[0]
        assertTrue(origin.left>=4f&&origin.top-SignatureLayout.CAPTION>=4f)
    }
    @Test fun placedSignaturesDoNotTakeFooterSlots(){
        val mixed=SignatureLayout.boxes(a4w,a4h,listOf(SignatureLayout.Spot(.3f,.7f),null))
        val alone=SignatureLayout.boxes(a4w,a4h,listOf(null))
        assertEquals(alone[0],mixed[1])
    }
    @Test fun offPageSpotsFallBackToTheFooter(){
        assertFalse(SignatureLayout.valid(SignatureLayout.Spot(1.2f,.5f)));assertFalse(SignatureLayout.valid(null))
        assertEquals(SignatureLayout.boxes(a4w,a4h,listOf(null)),SignatureLayout.boxes(a4w,a4h,listOf(SignatureLayout.Spot(-.1f,.5f))))
    }
    @Test fun signerTitlesUseTheAppsNames(){
        assertEquals("President",DocumentSigning.title("manager","Organization Manager"))
        assertEquals("Treasurer",DocumentSigning.title("officer","Treasurer"))
        assertEquals("Coordinator",DocumentSigning.title("coordinator",""))
    }
    @Test fun oversizedScannedPagesScaleSignatureWidthProportionally(){
        val scanW=2550f;val scanH=3300f
        val placed=SignatureLayout.boxes(scanW,scanH,listOf(SignatureLayout.Spot(.5f,.5f)))[0]
        assertTrue("Expected signature width to scale above 180pt on oversized scans, got ${placed.width}",placed.width>500f)
        assertEquals(placed.width/4f,placed.height,.01f)
    }
    @Test fun shortPageClampsPlacedSignatureInsideVerticalBounds(){
        val shortH=55f
        val placed=SignatureLayout.boxes(a4w,shortH,listOf(SignatureLayout.Spot(.5f,.95f)))[0]
        assertTrue(placed.top>=0f)
        assertTrue("Expected bottom edge <= shortH ($shortH), got ${placed.top+placed.height}",placed.top+placed.height<=shortH)
    }
}
