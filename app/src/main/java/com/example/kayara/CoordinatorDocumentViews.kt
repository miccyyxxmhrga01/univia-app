package com.example.kayara

import android.content.Context
import android.graphics.*
import android.os.Build
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewOutlineProvider
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.res.ResourcesCompat

/**
 * The signing pad (redesigned 2026-11-20, "when you sign ... the ui is bad"): a white card with a dashed violet edge,
 * a signature line with an × and "Sign here" until the first stroke. Strokes are smoothed, and the exported image is
 * cropped to the ink so the signature fills its box on the document whatever part of the pad was used.
 */
internal class CoordinatorSignaturePad(context:Context):View(context) {
    private val points=mutableListOf<PointF>()
    var drawingEnabled=true
        set(value){field=value;invalidate()}
    var changed:(()->Unit)?=null
    /** Called when a stroke ends, the pad is cleared or restored (not on every move), for costlier updates. */
    var committed:(()->Unit)?=null
    val hasInk get()=points.any {it.x>=0f}
    val hasSignature get()=points.count {it.x>=0}>=2&&strokeLength()>=20f*d
    /** Told when the pad gains its first ink or is emptied (the screen shows Undo/Clear while there is ink). */
    var onInk:((Boolean)->Unit)?=null
    private var inked=false
    private var activePointer=MotionEvent.INVALID_POINTER_ID
    private var savedRatio=0f
    private fun strokeLength():Float {
        val w=if(width>0)width.toFloat() else 320f*d;val h=if(height>0)height.toFloat() else 120f*d
        var total=0f;var prev:PointF?=null
        for(p in points){
            if(p.x<0f){prev=null;continue}
            prev?.let {a->total+=Math.hypot(((p.x-a.x)*w).toDouble(),((p.y-a.y)*h).toDouble()).toFloat()}
            prev=p
        }
        return total
    }
    private fun inkChanged(){val now=hasInk;if(now!=inked){inked=now;onInk?.invoke(now)}}
    private val d=resources.displayMetrics.density
    private val sp=resources.displayMetrics.scaledDensity
    private val dashedEdge=DashPathEffect(floatArrayOf(7*d,5*d),0f)
    private val edge=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeWidth=1.5f*d}
    private val card=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.WHITE}
    private val line=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0xFFD9CDEF.toInt();strokeWidth=maxOf(1f,d)}
    private val hint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0xFF6E5D8A.toInt();textAlign=Paint.Align.CENTER;typeface=ResourcesCompat.getFont(context,R.font.poppins_regular)}
    private val mark=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0xFFB3A3CF.toInt();strokeWidth=1.8f*d;strokeCap=Paint.Cap.ROUND}
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=INK;strokeWidth=2.6f*d;style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private val box=RectF()
    init {
        id=R.id.coordinatorSignaturePad;minimumHeight=CoordinatorUi.dp(context,120)
        contentDescription="Signature pad. Draw your signature with your finger or a stylus; use Undo or Clear to adjust.";isFocusable=true
        outlineProvider=object:ViewOutlineProvider(){override fun getOutline(view:View,outline:Outline){outline.setRoundRect(0,0,view.width,view.height,RADIUS*d)}}
        clipToOutline=true
    }
    override fun onSaveInstanceState():android.os.Parcelable = android.os.Bundle().apply {
        putParcelable("parent",super.onSaveInstanceState());putFloatArray("points",points.flatMap {listOf(it.x,it.y)}.toFloatArray())
        if(width>0&&height>0)putFloat("savedRatio",width.toFloat()/height)
    }
    override fun onRestoreInstanceState(state:android.os.Parcelable?){
        if(state !is android.os.Bundle){super.onRestoreInstanceState(state);return}
        super.onRestoreInstanceState(state.getParcelable("parent"));points.clear()
        savedRatio=state.getFloat("savedRatio",0f)
        state.getFloatArray("points")?.take(40000)?.chunked(2)?.filter {it.size==2}?.forEach {points.add(PointF(it[0],it[1]))}
        invalidate();inkChanged();changed?.invoke();committed?.invoke()
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        if(savedRatio>0f&&w>0&&h>0&&points.isNotEmpty()){
            val currentRatio=w.toFloat()/h
            if(Math.abs(savedRatio-currentRatio)>0.05f){
                val scaleX=minOf(1f,savedRatio/currentRatio);val scaleY=minOf(1f,currentRatio/savedRatio)
                points.forEach {p->if(p.x>=0f){p.x=(0.5f+(p.x-0.5f)*scaleX).coerceIn(0f,1f);p.y=(0.5f+(p.y-0.5f)*scaleY).coerceIn(0f,1f)}}
            }
            savedRatio=0f;invalidate()
        }
    }
    /** Each stroke as a smooth curve through the midpoints of its samples (raw samples looked jagged). */
    private fun path(w:Float,h:Float):Path=Path().apply {
        var stroke=ArrayList<PointF>()
        fun flush(){
            if(stroke.isEmpty())return
            val first=stroke[0];moveTo(first.x*w,first.y*h)
            if(stroke.size==1)lineTo(first.x*w+.1f,first.y*h)
            for(i in 1 until stroke.size){
                val a=stroke[i-1];val b=stroke[i]
                if(i==stroke.size-1)quadTo(a.x*w,a.y*h,b.x*w,b.y*h) else quadTo(a.x*w,a.y*h,(a.x+b.x)/2*w,(a.y+b.y)/2*h)
            }
            stroke=ArrayList()
        }
        points.forEach {point->if(point.x<0)flush() else stroke.add(point)}
        flush()
    }
    private fun baseline()=height*.72f
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        val w=width.toFloat();val h=height.toFloat()
        box.set(edge.strokeWidth/2,edge.strokeWidth/2,w-edge.strokeWidth/2,h-edge.strokeWidth/2)
        canvas.drawRoundRect(box,RADIUS*d,RADIUS*d,card)
        val signed=hasInk
        edge.color=if(isFocused||signed)0xFFB49CEB.toInt() else 0xFFCDBDF0.toInt()
        edge.pathEffect=if(signed)null else dashedEdge
        canvas.drawRoundRect(box,RADIUS*d,RADIUS*d,edge)
        // The signature line with an × at its start, like a paper form.
        val y=baseline();val left=22*d;val right=w-22*d
        canvas.drawLine(left+20*d,y,right,y,line)
        val x=left+6*d;val s=4.5f*d
        canvas.drawLine(x-s,y-8*d-s,x+s,y-8*d+s,mark);canvas.drawLine(x-s,y-8*d+s,x+s,y-8*d-s,mark)
        if(!signed){
            // Hints shrink to the pad's width with large text instead of running off its edges.
            fun fit(text:String,size:Float){hint.textSize=size;val room=w-44*d;val wide=hint.measureText(text);if(wide>room)hint.textSize=size*room/wide}
            val label=if(drawingEnabled)"Sign here" else "Your signature preview"
            fit(label,16*sp);hint.color=0xFF6E5D8A.toInt()
            canvas.drawText(label,w/2,y-14*d,hint)
            val tip="Use your finger or a stylus above the line"
            fit(tip,11*sp);hint.color=0xFF6E5D8A.toInt()
            if(drawingEnabled&&h-y>hint.textSize+12*d)canvas.drawText(tip,w/2,y+8*d+hint.textSize,hint)
        }
        canvas.drawPath(path(w,h),ink)
    }
    override fun onTouchEvent(event:MotionEvent):Boolean {
        if(!drawingEnabled)return false
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN->{
                activePointer=event.getPointerId(0);parent?.requestDisallowInterceptTouchEvent(true)
                add(event.x,event.y);invalidate();inkChanged();changed?.invoke();return true
            }
            MotionEvent.ACTION_MOVE->{
                val idx=event.findPointerIndex(activePointer);if(idx<0)return true
                parent?.requestDisallowInterceptTouchEvent(true)
                for(i in 0 until event.historySize)add(event.getHistoricalX(idx,i),event.getHistoricalY(idx,i))
                add(event.getX(idx),event.getY(idx))
                invalidate();inkChanged();changed?.invoke();return true
            }
            MotionEvent.ACTION_POINTER_UP->{
                if(event.getPointerId(event.actionIndex)==activePointer){
                    points.add(PointF(-1f,-1f));activePointer=MotionEvent.INVALID_POINTER_ID
                    parent?.requestDisallowInterceptTouchEvent(false);invalidate();inkChanged();changed?.invoke();committed?.invoke()
                }
                return true
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                if(activePointer!=MotionEvent.INVALID_POINTER_ID){
                    points.add(PointF(-1f,-1f));activePointer=MotionEvent.INVALID_POINTER_ID
                    parent?.requestDisallowInterceptTouchEvent(false);performClick();invalidate();inkChanged();changed?.invoke();committed?.invoke()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
    private fun add(x:Float,y:Float){if(points.size<20000&&width>0&&height>0)points.add(PointF((x/width).coerceIn(0f,1f),(y/height).coerceIn(0f,1f)))}
    override fun performClick():Boolean {super.performClick();return true}
    fun undo(){
        while(points.isNotEmpty()&&points.last().x<0f)points.removeAt(points.lastIndex)
        while(points.isNotEmpty()&&points.last().x>=0f)points.removeAt(points.lastIndex)
        invalidate();inkChanged();changed?.invoke();committed?.invoke()
    }
    fun clear(){activePointer=MotionEvent.INVALID_POINTER_ID;points.clear();invalidate();inkChanged();changed?.invoke();committed?.invoke()}
    /**
     * The signature as a 720×180 image (transparent, dark ink), cropped to the drawn strokes and centred, so it fills
     * its box on the page. A small scribble is enlarged at most 2.2× beyond the whole-pad fit, so it stays natural.
     */
    fun image():Bitmap=Bitmap.createBitmap(OUT_W,OUT_H,Bitmap.Config.ARGB_8888).also {bitmap->
        if(!hasSignature)return@also
        val w=if(width>0)width.toFloat() else OUT_W.toFloat();val h=if(height>0)height.toFloat() else OUT_H.toFloat()
        val strokes=path(w,h);val bounds=RectF();strokes.computeBounds(bounds,true)
        val margin=6*d;bounds.inset(-margin,-margin)
        val fit=minOf(OUT_W/w,OUT_H/h)
        val scale=minOf(OUT_W/maxOf(8f*d,bounds.width()),OUT_H/maxOf(8f*d,bounds.height()),fit*2.2f).coerceAtLeast(.05f)
        Canvas(bitmap).apply {
            translate(OUT_W/2f-bounds.centerX()*scale,OUT_H/2f-bounds.centerY()*scale);scale(scale,scale)
            drawPath(strokes,Paint(Paint.ANTI_ALIAS_FLAG).apply {color=INK;strokeWidth=4f/scale;style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND})
        }
    }
    private companion object {
        const val OUT_W=720;const val OUT_H=180;const val RADIUS=18f
        val INK=Color.rgb(30,22,64)
    }
}

/**
 * A PDF page on a soft grey desk (redesigned 2026-11-20): the page sits with a margin and a soft shadow, sized to the
 * page's own shape so the whole page shows at 100%. Pinch or the zoom controls zoom; a single tap places the signature.
 */
internal class CoordinatorPdfPreview(context:Context):AppCompatImageView(context) {
    /**
     * A signature drawn over the page, with [box] as fractions of the page (0..1). Recorded signatures show their
     * image; the pending one is outlined ("Sign here") and shows the current drawing when there is one.
     */
    data class Overlay(val box:RectF,val image:Bitmap?,val caption:String,val pending:Boolean=false)
    private val transform=Matrix()
    private var scale=1f
    /** Current zoom as a whole percentage, and a callback for the visible zoom label (buttons and pinch). */
    val zoomPercent get()=Math.round(scale*100)
    var onZoom:(()->Unit)?=null
    /** Set while the signer may choose where the signature goes; receives the tapped spot as page fractions. */
    var onPlace:((Float,Float)->Unit)?=null
    var overlays:List<Overlay> = emptyList()
        set(value){field=value;invalidate()}
    private var lastX=0f;private var lastY=0f
    private var activePointer=MotionEvent.INVALID_POINTER_ID
    private var pinchActive=false
    private var draggingPending=false
    private val density=resources.displayMetrics.density
    /** Room around the page at 100%, so its edges and shadow stay visible on the desk. */
    private val margin=12*density
    private val outline=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeWidth=1.6f*density;color=context.getColor(R.color.co_violet);pathEffect=DashPathEffect(floatArrayOf(6*density,4*density),0f)}
    private val wash=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.argb(30,109,40,217)}
    private val label=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=context.getColor(R.color.co_violet);textAlign=Paint.Align.CENTER;typeface=ResourcesCompat.getFont(context,R.font.poppins_semibold)}
    private val caption=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.rgb(74,69,102);textAlign=Paint.Align.CENTER}
    private val ink=Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val sheet=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.WHITE;if(Build.VERSION.SDK_INT>=28)setShadowLayer(7*density,0f,2.5f*density,0x2E2A1B4A)}
    private val rim=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeWidth=maxOf(1f,density*.8f);color=0xFFE4DDEE.toInt()}
    private val bar=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0xFFEDE8F4.toInt()}
    private val page=RectF()
    private val pinch=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScaleBegin(detector:ScaleGestureDetector):Boolean {pinchActive=true;draggingPending=false;return true}
        override fun onScale(detector:ScaleGestureDetector):Boolean {zoom(detector.scaleFactor,detector.focusX,detector.focusY);return true}
    })
    private fun pageFraction(vx:Float,vy:Float):Pair<Float,Float>?{
        val image=drawable?:return null
        val inverse=Matrix();if(!imageMatrix.invert(inverse))return null
        val point=floatArrayOf(vx,vy);inverse.mapPoints(point)
        val x=point[0]/image.intrinsicWidth;val y=point[1]/image.intrinsicHeight
        return if(x.isFinite()&&y.isFinite())x to y else null
    }
    // A single tap (not a drag or pinch) chooses the signature spot; double-tap zooms while browsing.
    private val taps=GestureDetector(context,object:GestureDetector.SimpleOnGestureListener(){
        override fun onDown(e:MotionEvent)=true
        override fun onDoubleTap(e:MotionEvent):Boolean {
            if(onPlace!=null)return false
            if(scale>1.05f)reset() else zoom(2f,e.x,e.y)
            return true
        }
        override fun onSingleTapUp(e:MotionEvent):Boolean {
            if(pinchActive)return false
            val place=onPlace?:return false
            val (x,y)=pageFraction(e.x,e.y)?:return false
            if(x !in 0f..1f||y !in 0f..1f)return false
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            place(x,y);return true
        }
    })
    init {
        // The lavender viewer around it (CoordinatorDocumentUi) is the desk and clips the zoomed page to its corners.
        scaleType=ScaleType.MATRIX
        contentDescription="PDF page preview. Pinch or use the zoom controls, and drag to pan."
        isFocusable=true
    }
    /** Tall enough for the whole page at full width (A4 shape until the page loads), within 68% of the screen. */
    override fun onMeasure(widthSpec:Int,heightSpec:Int){
        if(MeasureSpec.getMode(heightSpec)==MeasureSpec.EXACTLY||MeasureSpec.getMode(widthSpec)==MeasureSpec.UNSPECIFIED){super.onMeasure(widthSpec,heightSpec);return}
        val w=MeasureSpec.getSize(widthSpec)
        val image=drawable
        val ratio=if(image!=null&&image.intrinsicWidth>0&&image.intrinsicHeight>0)image.intrinsicHeight.toFloat()/image.intrinsicWidth else 1.294f
        val floor=(240*density).toInt()
        var h=((w-2*margin)*ratio+2*margin).toInt().coerceIn(floor,maxOf(floor,(resources.displayMetrics.heightPixels*.68f).toInt()))
        if(MeasureSpec.getMode(heightSpec)==MeasureSpec.AT_MOST)h=minOf(h,MeasureSpec.getSize(heightSpec))
        setMeasuredDimension(w,h)
    }
    /** Fits the whole page (it also runs whenever the viewer resizes, as when the signing panel opens or closes). */
    fun reset(){
        scale=1f;transform.reset();onZoom?.invoke();val image=drawable?:return
        if(width==0||height==0||image.intrinsicWidth<=0||image.intrinsicHeight<=0)return
        val factor=minOf((width-2*margin)/image.intrinsicWidth,(height-2*margin)/image.intrinsicHeight).coerceAtLeast(.01f)
        transform.postScale(factor,factor);transform.postTranslate((width-image.intrinsicWidth*factor)/2,(height-image.intrinsicHeight*factor)/2);imageMatrix=transform
    }
    fun zoom(factor:Float,x:Float=width/2f,y:Float=height/2f){val next=(scale*factor).coerceIn(1f,4f);transform.postScale(next/scale,next/scale,x,y);scale=next;clamp();imageMatrix=transform;onZoom?.invoke()}
    /** Keeps the page in view: centred along an axis where it fits, otherwise its edges can't be dragged past the frame. */
    private fun clamp(){
        val image=drawable?:return
        val page=RectF(0f,0f,image.intrinsicWidth.toFloat(),image.intrinsicHeight.toFloat());transform.mapRect(page)
        fun shift(start:Float,end:Float,size:Float)=when {
            end-start<=size->(size-(end-start))/2-start
            start>0->-start
            end<size->size-end
            else->0f
        }
        transform.postTranslate(shift(page.left,page.right,width.toFloat()),shift(page.top,page.bottom,height.toFloat()))
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        if(oldw>0&&oldh>0&&scale>1.01f&&w>0&&h>0){
            val image=drawable
            if(image!=null&&image.intrinsicWidth>0&&image.intrinsicHeight>0){
                val inverse=Matrix()
                if(imageMatrix.invert(inverse)){
                    val center=floatArrayOf(oldw/2f,oldh/2f);inverse.mapPoints(center)
                    val base=minOf((w-2*margin)/image.intrinsicWidth,(h-2*margin)/image.intrinsicHeight).coerceAtLeast(.01f)
                    val total=base*scale
                    transform.reset();transform.postScale(total,total)
                    transform.postTranslate(w/2f-center[0]*total,h/2f-center[1]*total)
                    clamp();imageMatrix=transform;onZoom?.invoke()
                    return
                }
            }
        }
        reset()
    }
    override fun onDraw(canvas:Canvas){
        val image=drawable
        if(image==null){skeleton(canvas);return}
        // The sheet under the page: white with a soft shadow (a hairline rim where shadows aren't drawn).
        page.set(0f,0f,image.intrinsicWidth.toFloat(),image.intrinsicHeight.toFloat());imageMatrix.mapRect(page)
        canvas.drawRect(page,sheet);if(Build.VERSION.SDK_INT<28)canvas.drawRect(page,rim)
        super.onDraw(canvas)
        overlays.forEach {overlay->
            val area=RectF(overlay.box.left*image.intrinsicWidth,overlay.box.top*image.intrinsicHeight,overlay.box.right*image.intrinsicWidth,overlay.box.bottom*image.intrinsicHeight)
            imageMatrix.mapRect(area)
            if(overlay.pending){
                val r=5*density
                canvas.drawRoundRect(area,r,r,wash);canvas.drawRoundRect(area,r,r,outline)
                if(overlay.image==null){label.textSize=(area.height()*.34f).coerceIn(8*density,14*density);canvas.drawText("Sign here",area.centerX(),area.centerY()+label.textSize/3,label)}
            }
            overlay.image?.takeIf {!it.isRecycled}?.let {canvas.drawBitmap(it,null,area,ink)}
            // Same size and place as the printed caption (above the signature), so the preview matches the PDF.
            if(overlay.caption.isNotBlank()){
                var size=maxOf(5*density,area.height()*SignatureLayout.CAPTION_SCALE)
                caption.textSize=size
                val maxWidth=area.width()+24*density
                while(size>5*density&&caption.measureText(overlay.caption)>maxWidth){size-=0.5f*density;caption.textSize=size}
                val half=caption.measureText(overlay.caption)/2f
                val cx=area.centerX().coerceIn(page.left+half+4*density,maxOf(page.left+half+4*density,page.right-half-4*density))
                val cy=(area.top-area.height()*(1.5f/45f)).coerceAtLeast(page.top+size+2*density)
                canvas.drawText(overlay.caption,cx,cy,caption)
            }
        }
    }
    /** Until the page renders: a blank sheet with grey text bars where the document will appear. */
    private fun skeleton(canvas:Canvas){
        if(width==0||height==0)return
        val h=height-2*margin;val w=minOf(width-2*margin,h/1.294f)
        page.set((width-w)/2,margin,(width+w)/2,margin+h)
        canvas.drawRect(page,sheet);if(Build.VERSION.SDK_INT<28)canvas.drawRect(page,rim)
        val inset=w*.1f;val thick=maxOf(3*density,h*.012f);var y=page.top+h*.1f
        listOf(.55f,.9f,.8f,.86f,.6f,0f,.9f,.75f,.82f).forEach {fraction->
            if(fraction>0f)canvas.drawRoundRect(page.left+inset,y,page.left+inset+(w-2*inset)*fraction,y+thick,thick/2,thick/2,bar)
            y+=thick*2.6f
        }
    }
    private fun hitsPendingBox(vx:Float,vy:Float):Boolean {
        val image=drawable?:return false
        val pending=overlays.firstOrNull {it.pending}?:return false
        val area=RectF(pending.box.left*image.intrinsicWidth,pending.box.top*image.intrinsicHeight,pending.box.right*image.intrinsicWidth,pending.box.bottom*image.intrinsicHeight)
        imageMatrix.mapRect(area);area.inset(-12*density,-12*density)
        return area.contains(vx,vy)
    }
    override fun onTouchEvent(event:MotionEvent):Boolean {
        taps.onTouchEvent(event)
        pinch.onTouchEvent(event)
        when(event.actionMasked){
            // At 100% the whole page is visible, so a drag scrolls/browses; dragging inside the pending box moves it.
            MotionEvent.ACTION_DOWN->{
                pinchActive=false;activePointer=event.getPointerId(0);lastX=event.x;lastY=event.y
                draggingPending=onPlace!=null&&hitsPendingBox(event.x,event.y)
                parent?.requestDisallowInterceptTouchEvent(scale>1f||draggingPending)
            }
            MotionEvent.ACTION_POINTER_DOWN->{draggingPending=false;parent?.requestDisallowInterceptTouchEvent(true)}
            MotionEvent.ACTION_POINTER_UP->{
                val idx=event.actionIndex
                if(event.getPointerId(idx)==activePointer&&event.pointerCount>1){
                    val next=if(idx==0)1 else 0
                    activePointer=event.getPointerId(next);lastX=event.getX(next);lastY=event.getY(next)
                }
            }
            MotionEvent.ACTION_MOVE->if(!pinch.isInProgress){
                val idx=event.findPointerIndex(activePointer);if(idx<0)return true
                val cx=event.getX(idx);val cy=event.getY(idx)
                if(draggingPending){
                    pageFraction(cx,cy)?.let {(nx,ny)->onPlace?.invoke(nx.coerceIn(0f,1f),ny.coerceIn(0f,1f))}
                }else if(scale>1f){
                    transform.postTranslate(cx-lastX,cy-lastY);clamp();imageMatrix=transform
                }
                lastX=cx;lastY=cy
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{draggingPending=false;activePointer=MotionEvent.INVALID_POINTER_ID;parent?.requestDisallowInterceptTouchEvent(false);performClick()}
        }
        return true
    }
    override fun performClick():Boolean {super.performClick();return true}
}
