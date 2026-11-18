package com.example.kayara

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.appcompat.widget.AppCompatImageView

internal class CoordinatorSignaturePad(context:Context):View(context) {
    private val points=mutableListOf<PointF>()
    var drawingEnabled=true
    var changed:(()->Unit)?=null
    val hasSignature get()=points.count {it.x>=0}>=2
    init {id=R.id.coordinatorSignaturePad;minimumHeight=CoordinatorUi.dp(context,100);background=StudentHomeSurface(resources.displayMetrics.density,radius=14f);contentDescription="Draw your signature. Use Clear to start again.";isFocusable=true}
    override fun onSaveInstanceState():android.os.Parcelable = android.os.Bundle().apply {
        putParcelable("parent",super.onSaveInstanceState());putFloatArray("points",points.flatMap {listOf(it.x,it.y)}.toFloatArray())
    }
    override fun onRestoreInstanceState(state:android.os.Parcelable?){
        if(state !is android.os.Bundle){super.onRestoreInstanceState(state);return}
        super.onRestoreInstanceState(state.getParcelable("parent"));points.clear()
        state.getFloatArray("points")?.take(40000)?.chunked(2)?.filter {it.size==2}?.forEach {points.add(PointF(it[0],it[1]))}
        invalidate();changed?.invoke()
    }
    private fun path(w:Float,h:Float):Path=Path().apply {
        var first=true
        points.forEach {point->if(point.x<0)first=true else if(first){moveTo(point.x*w,point.y*h);first=false}else lineTo(point.x*w,point.y*h)}
    }
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=context.getColor(R.color.home_ink);strokeWidth=2.5f*resources.displayMetrics.density;style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
        canvas.drawPath(path(width.toFloat(),height.toFloat()),paint)
        if(!hasSignature){paint.style=Paint.Style.FILL;paint.color=context.getColor(R.color.home_secondary);paint.textSize=12*resources.displayMetrics.scaledDensity;canvas.drawText(if(drawingEnabled)"Draw your signature" else "Your signature preview",CoordinatorUi.dp(context,14).toFloat(),height/2f,paint)}
    }
    override fun onTouchEvent(event:MotionEvent):Boolean {
        if(!drawingEnabled)return false
        if(event.actionMasked==MotionEvent.ACTION_DOWN||event.actionMasked==MotionEvent.ACTION_MOVE){
            parent?.requestDisallowInterceptTouchEvent(true)
            if(points.size<20000)points.add(PointF((event.x/width).coerceIn(0f,1f),(event.y/height).coerceIn(0f,1f)))
            invalidate();changed?.invoke();return true
        }
        if(event.actionMasked==MotionEvent.ACTION_UP||event.actionMasked==MotionEvent.ACTION_CANCEL){points.add(PointF(-1f,-1f));parent?.requestDisallowInterceptTouchEvent(false);performClick();return true}
        return super.onTouchEvent(event)
    }
    override fun performClick():Boolean {super.performClick();return true}
    fun clear(){points.clear();invalidate();changed?.invoke()}
    fun image():Bitmap=Bitmap.createBitmap(720,180,Bitmap.Config.ARGB_8888).also {bitmap->
        val scale=if(width>0&&height>0)minOf(720f/width,180f/height) else 1f
        val w=if(width>0)width*scale else 720f;val h=if(height>0)height*scale else 180f
        Canvas(bitmap).apply {translate((720-w)/2,(180-h)/2);drawPath(path(w,h),Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.rgb(23,16,68);strokeWidth=3f;style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND})}
    }
}

internal class CoordinatorPdfPreview(context:Context):AppCompatImageView(context) {
    private val transform=Matrix()
    private var scale=1f
    /** Current zoom as a whole percentage, and a callback for the visible zoom label (buttons and pinch). */
    val zoomPercent get()=Math.round(scale*100)
    var onZoom:(()->Unit)?=null
    private var lastX=0f;private var lastY=0f
    private val pinch=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(detector:ScaleGestureDetector):Boolean {zoom(detector.scaleFactor,detector.focusX,detector.focusY);return true}
    })
    init {scaleType=ScaleType.MATRIX;setBackgroundColor(Color.WHITE);contentDescription="PDF page preview. Pinch or use the zoom controls, and drag to pan.";isFocusable=true}
    fun reset(){scale=1f;transform.reset();val image=drawable?:return;val factor=minOf(width.toFloat()/image.intrinsicWidth,height.toFloat()/image.intrinsicHeight);transform.postScale(factor,factor);transform.postTranslate((width-image.intrinsicWidth*factor)/2,(height-image.intrinsicHeight*factor)/2);imageMatrix=transform}
    fun zoom(factor:Float,x:Float=width/2f,y:Float=height/2f){val next=(scale*factor).coerceIn(1f,4f);transform.postScale(next/scale,next/scale,x,y);scale=next;imageMatrix=transform;onZoom?.invoke()}
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);reset()}
    override fun onTouchEvent(event:MotionEvent):Boolean {
        pinch.onTouchEvent(event)
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN->{lastX=event.x;lastY=event.y;parent?.requestDisallowInterceptTouchEvent(true)}
            MotionEvent.ACTION_MOVE->if(!pinch.isInProgress){transform.postTranslate(event.x-lastX,event.y-lastY);lastX=event.x;lastY=event.y;imageMatrix=transform}
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{parent?.requestDisallowInterceptTouchEvent(false);performClick()}
        }
        return true
    }
    override fun performClick():Boolean {super.performClick();return true}
}
