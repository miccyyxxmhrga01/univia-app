package com.example.kayara

import android.app.DatePickerDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.widget.NestedScrollView
import com.example.kayara.CoordinatorKit as K
import com.example.kayara.data.DocumentSnapshot
import com.google.android.material.checkbox.MaterialCheckBox
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Calendar

/**
 * The organization manager chooses actual current officers and optional assignment metadata. Redesigned 2026-11-20
 * with the pop-up refresh: people are rows (initials, name, position, a violet check) in one outlined list, the due
 * date is a single button that shows the chosen date, and a missing choice is explained in the dialog, not a toast.
 */
internal object DocumentAssignmentDialog {
    private const val MAX_OFFICERS=12
    /** One person row: tapping anywhere toggles the check; read out as a checkbox. */
    private fun person(c:Context,list:LinearLayout,name:String,meta:String,checked:Boolean,toggle:(Boolean)->Boolean){
        if(list.childCount>0)list.addView(View(c).apply {setBackgroundColor(c.getColor(R.color.co_line));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},
            LinearLayout.LayoutParams(-1,maxOf(1,K.dp(c,1))).apply {marginStart=K.dp(c,60);marginEnd=K.dp(c,12)})
        val initials=name.split(Regex("\\s+")).filter {it.isNotBlank()}.take(2).joinToString("") {it.take(1).uppercase()}.ifBlank {"?"}
        val box=MaterialCheckBox(c).apply {
            isChecked=checked;buttonTintList=ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(c.getColor(R.color.co_violet),0xFF9C8DB5.toInt()))
            isClickable=false;isFocusable=false;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val row=K.hRow(c).apply {
            minimumHeight=K.dp(c,60);setPadding(K.dp(c,12),K.dp(c,8),K.dp(c,6),K.dp(c,8))
            addView(K.monogram(c,initials,K.orgColor(name),36))
            addView(K.column(c).apply {
                addView(K.text(c,name,14f,1,c.getColor(R.color.co_ink)))
                if(meta.isNotBlank())addView(K.secondary(c,meta,12f),LinearLayout.LayoutParams(-1,-2).apply {topMargin=K.dp(c,2)})
            },LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=K.dp(c,12)})
            addView(box)
            contentDescription=if(meta.isBlank())name else "$name, $meta";isClickable=true;isFocusable=true
            setOnClickListener {val next=!box.isChecked;if(toggle(next))box.isChecked=next}
        }
        CoordinatorUi.interactive(row,14)
        ViewCompat.setAccessibilityDelegate(row,object:AccessibilityDelegateCompat(){
            override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfoCompat){
                super.onInitializeAccessibilityNodeInfo(host,info)
                info.className="android.widget.CheckBox";info.isCheckable=true;info.isChecked=box.isChecked
            }
        })
        list.addView(row,LinearLayout.LayoutParams(-1,-2))
    }
    private fun label(c:Context,parent:LinearLayout,text:String,gap:Int=6)=K.add(parent,K.text(c,text,12f,1,c.getColor(R.color.co_deep)),gap)

    fun show(c:Context,officers:List<DocumentSnapshot>,reviews:Boolean,renewal:Boolean,save:(JSONObject)->Unit){
        val body=K.column(c).apply {setPadding(K.dp(c,24),K.dp(c,4),K.dp(c,24),K.dp(c,8))}
        val selected=mutableSetOf<String>()
        K.note(body,if(reviews)"Choose the current officers who should review this document."
            else "The President always signs. Choose anyone else who also needs to sign.",gap=14)
        label(c,body,if(reviews)"Reviewers" else "Also signing")
        val list=K.column(c).apply {
            background=GradientDrawable().apply {cornerRadius=K.dp(c,16).toFloat();setColor(0xFFFFFFFF.toInt());setStroke(maxOf(1,K.dp(c,1)),c.getColor(R.color.co_line))}
            setPadding(0,K.dp(c,2),0,K.dp(c,2))
        }
        val error=K.text(c,K.withIcon(c,R.drawable.co_ic_alert,c.getColor(R.color.co_bad),"Select at least one current officer.",12f),12f,0,c.getColor(R.color.co_bad)).apply {
            visibility=View.GONE;accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE}
        fun showError(msg:String){error.text=K.withIcon(c,R.drawable.co_ic_alert,c.getColor(R.color.co_bad),msg,12f);error.visibility=View.VISIBLE}
        officers.forEach {officer->
            person(c,list,officer.getString("fullName").orEmpty().ifBlank {"Officer"},officer.getString("position").orEmpty(),false) {on->
                if(on&&selected.size>=MAX_OFFICERS){showError("Select up to $MAX_OFFICERS officers.");return@person false}
                if(on)selected+=officer.id else selected-=officer.id
                error.visibility=View.GONE
                true
            }
        }
        var includeCoordinator=renewal
        if(!reviews)person(c,list,"Coordinator","Campus coordinator",renewal) {on->includeCoordinator=on;true}
        if(list.childCount>0)K.add(body,list,8)
        if(officers.isEmpty())K.fine(body,"No current officers are assigned to this organization.",8)
        K.add(body,error,6)
        label(c,body,"Description (optional)")
        val description=K.field(c,if(reviews)"What should reviewers check?" else "Add context or instructions for signers","",3).apply {
            id=R.id.orgWorkspaceRemarks;contentDescription="Description (optional)";filters=arrayOf(android.text.InputFilter.LengthFilter(1000))}
        K.add(body,description,12)
        var dueAt=0L
        label(c,body,"Due date",6)
        val dueRow=K.hRow(c)
        val due=K.button(c,"Set due date (optional)",K.Style.SECONDARY,R.drawable.co_ic_calendar){}
        val clear=K.link(c,"Clear"){}.apply {visibility=View.GONE;contentDescription="Clear due date"}
        due.setOnClickListener {
            val initial=Calendar.getInstance().apply {if(dueAt>0)timeInMillis=dueAt}
            DatePickerDialog(c,{_,y,m,d->
                dueAt=Calendar.getInstance().apply {set(y,m,d,23,59,59);set(Calendar.MILLISECOND,999)}.timeInMillis
                due.text="Due "+DateFormat.getDateInstance(DateFormat.MEDIUM).format(java.util.Date(dueAt));clear.visibility=View.VISIBLE
            },initial.get(Calendar.YEAR),initial.get(Calendar.MONTH),initial.get(Calendar.DAY_OF_MONTH)).apply {
                datePicker.minDate=System.currentTimeMillis()-60_000L
            }.show()
        }
        clear.setOnClickListener {dueAt=0;due.text="Set due date (optional)";clear.visibility=View.GONE}
        dueRow.addView(due,LinearLayout.LayoutParams(0,-2,1f));dueRow.addView(clear,LinearLayout.LayoutParams(-2,-2).apply {marginStart=K.dp(c,6)})
        K.add(body,dueRow,12)
        val category=AutoCompleteTextView(c).apply {
            hint="Document category";setSingleLine();minimumHeight=K.dp(c,48);textSize=14f
            typeface=androidx.core.content.res.ResourcesCompat.getFont(c,R.font.poppins_regular)
            setTextColor(c.getColor(R.color.co_ink));background=K.surface(c,CoordinatorSurface.RECESSED,16f)
            setPadding(K.dp(c,14),K.dp(c,10),K.dp(c,14),K.dp(c,10))
            c.getDrawable(R.drawable.co_ic_chevron_down)?.mutate()?.apply {setTint(c.getColor(R.color.co_ink_secondary));setBounds(0,0,K.dp(c,18),K.dp(c,18))}
                ?.let {setCompoundDrawablesRelative(null,null,it,null)}
            setAdapter(ArrayAdapter(c,android.R.layout.simple_dropdown_item_1line,listOf("Organization","Renewal","Activity","Reports")));setText(if(renewal)"Renewal" else "Organization",false)
            inputType=android.text.InputType.TYPE_NULL;keyListener=null;isFocusable=false;isCursorVisible=false;setOnClickListener {showDropDown()};isEnabled=!renewal
        }
        if(reviews){label(c,body,"Document category");K.add(body,category,4)}
        val scroll=NestedScrollView(c).apply {addView(body)}
        val dialog=AlertDialog.Builder(c).setTitle(if(reviews)"Assign a review" else "Request signatures").setView(scroll)
            .setNegativeButton("Cancel",null).setPositiveButton(if(reviews)"Assign" else "Send request",null).create()
        dialog.setOnShowListener {
            // Long officer lists scroll inside the dialog instead of pushing the actions off screen.
            scroll.post {
                val cap=(c.resources.displayMetrics.heightPixels*.6f).toInt()
                if(scroll.height>cap)scroll.layoutParams=scroll.layoutParams.apply {height=cap}
            }
            val positive=dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            if(reviews&&officers.isEmpty())positive.isEnabled=false
            positive.setOnClickListener {
                if(reviews&&selected.isEmpty()){showError("Select at least one current officer.");scroll.smoothScrollTo(0,error.top);return@setOnClickListener}
                save(JSONObject().put("command",if(reviews)"request_reviews" else "request_signatures").put("officerIds",JSONArray(selected.toList()))
                    .put("includeCoordinator",includeCoordinator).put("description",description.text.toString().trim()).put("dueAt",dueAt).put("documentCategory",category.text.toString()))
                dialog.dismiss()
            }
        };dialog.show()
    }
}
