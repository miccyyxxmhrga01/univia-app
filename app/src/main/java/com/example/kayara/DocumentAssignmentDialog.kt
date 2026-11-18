package com.example.kayara

import android.app.DatePickerDialog
import android.content.Context
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.NestedScrollView
import com.example.kayara.data.DocumentSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Calendar

/** The organization manager chooses actual current officers and optional assignment metadata. */
internal object DocumentAssignmentDialog {
    fun show(c:Context,officers:List<DocumentSnapshot>,reviews:Boolean,renewal:Boolean,save:(JSONObject)->Unit){
        val body=CoordinatorUi.column(c).apply {setPadding(CoordinatorUi.dp(c,16),CoordinatorUi.dp(c,8),CoordinatorUi.dp(c,16),CoordinatorUi.dp(c,12))}
        val selected=mutableSetOf<String>()
        if(!reviews)CoordinatorUi.add(body,CoordinatorUi.text(c,"The currently assigned organization manager is a required signer.",11f))
        officers.forEach {officer->CoordinatorUi.add(body,CheckBox(c).apply {
            text=officer.getString("fullName").orEmpty().ifBlank {"Officer"}+" · "+officer.getString("position").orEmpty();textSize=12f;minimumHeight=CoordinatorUi.dp(c,48)
            setTextColor(c.getColor(R.color.home_ink));setOnCheckedChangeListener {_,checked->if(checked)selected+=officer.id else selected-=officer.id}
        },0)}
        if(officers.isEmpty())CoordinatorUi.add(body,CoordinatorUi.text(c,"No current officers are assigned to this organization.",11f))
        val coordinator=CheckBox(c).apply {text="Coordinator";textSize=12f;minimumHeight=CoordinatorUi.dp(c,48);isChecked=renewal;setTextColor(c.getColor(R.color.home_ink))}
        if(!reviews)CoordinatorUi.add(body,coordinator)
        val description=OrganizationWorkspaceScreens.field(body,R.id.orgWorkspaceRemarks,"Assignment description (optional)",true).apply {filters=arrayOf(android.text.InputFilter.LengthFilter(1000))}
        var dueAt=0L
        val due=CoordinatorUi.button(c,"Set Due Date (Optional)"){}
        due.setOnClickListener {
            val initial=Calendar.getInstance().apply {if(dueAt>0)timeInMillis=dueAt}
            DatePickerDialog(c,{_,y,m,d->
                dueAt=Calendar.getInstance().apply {set(y,m,d,23,59,59);set(Calendar.MILLISECOND,999)}.timeInMillis
                due.text="Due: "+DateFormat.getDateInstance(DateFormat.MEDIUM).format(java.util.Date(dueAt))
            },initial.get(Calendar.YEAR),initial.get(Calendar.MONTH),initial.get(Calendar.DAY_OF_MONTH)).show()
        };CoordinatorUi.add(body,due)
        CoordinatorUi.row(body,"Clear Due Date",resource=R.drawable.home_calendar){dueAt=0;due.text="Set Due Date (Optional)"}
        val category=AutoCompleteTextView(c).apply {
            hint="Document category";setSingleLine();minimumHeight=CoordinatorUi.dp(c,48);textSize=12f
            setTextColor(c.getColor(R.color.home_ink));background=StudentHomeSurface(resources.displayMetrics.density,radius=14f)
            setPadding(CoordinatorUi.dp(c,12),CoordinatorUi.dp(c,10),CoordinatorUi.dp(c,12),CoordinatorUi.dp(c,10))
            setAdapter(ArrayAdapter(c,android.R.layout.simple_dropdown_item_1line,listOf("Organization","Renewal","Activity","Reports")));setText(if(renewal)"Renewal" else "Organization",false)
            inputType=android.text.InputType.TYPE_NULL;setOnClickListener {showDropDown()};isEnabled=!renewal
        }
        if(reviews){CoordinatorUi.add(body,CoordinatorUi.text(c,"Document Category",11f,true));CoordinatorUi.add(body,category)}
        val scroll=NestedScrollView(c).apply {addView(body)}
        val dialog=AlertDialog.Builder(c).setTitle(if(reviews)"Assign Document Review" else "Request Signatures").setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Assign",null).create()
        dialog.setOnShowListener {
            scroll.layoutParams=scroll.layoutParams.apply {height=(c.resources.displayMetrics.heightPixels*.65f).toInt()}
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if(reviews&&selected.isEmpty()){Toast.makeText(c,"Select at least one current officer.",Toast.LENGTH_SHORT).show();return@setOnClickListener}
                save(JSONObject().put("command",if(reviews)"request_reviews" else "request_signatures").put("officerIds",JSONArray(selected.toList()))
                    .put("includeCoordinator",coordinator.isChecked).put("description",description.text.toString().trim()).put("dueAt",dueAt).put("documentCategory",category.text.toString()))
                dialog.dismiss()
            }
        };dialog.show()
    }
}
