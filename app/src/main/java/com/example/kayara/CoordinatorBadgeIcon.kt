package com.example.kayara

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView

internal class CoordinatorBadgeIcon @JvmOverloads constructor(context:Context,attrs:AttributeSet?=null):AppCompatImageView(context,attrs) {
    var count=0;set(value){field=value.coerceAtLeast(0);invalidate()}
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas);if(count==0)return
        val d=resources.displayMetrics.density;val radius=7*d
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0xFFD82643.toInt()}
        val x=width-radius;val y=radius
        canvas.drawCircle(x,y,radius,p)
        p.color=Color.WHITE;p.textAlign=Paint.Align.CENTER;p.textSize=8*d;p.typeface=android.graphics.Typeface.DEFAULT_BOLD
        canvas.drawText(if(count>99)"99+" else count.toString(),x,y-(p.ascent()+p.descent())/2,p)
    }
}
