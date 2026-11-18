package com.example.kayara

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat

/** Coordinator-scoped native surfaces inherit UNIVIA's existing lavender/Poppins system. */
internal object CoordinatorUi {
    val tabIds = listOf(R.id.coNavHome, R.id.coNavOrgs, R.id.coNavRequests, R.id.coNavReports, R.id.coNavProfile)
    val tabPages = listOf(CoordinatorPage.HOME, CoordinatorPage.ORGANIZATIONS, CoordinatorPage.REQUESTS, CoordinatorPage.REPORTS, CoordinatorPage.PROFILE)
    fun dp(c: Context, n: Int) = (n * c.resources.displayMetrics.density).toInt()
    fun interactive(view:View,radius:Int=14,choice:Boolean=false){
        val c=view.context
        view.minimumWidth=maxOf(view.minimumWidth,dp(c,48));view.minimumHeight=maxOf(view.minimumHeight,dp(c,48))
        val mask=GradientDrawable().apply {setColor(Color.WHITE);cornerRadius=dp(c,radius).toFloat()}
        if(view.background !is RippleDrawable)view.background=RippleDrawable(ColorStateList.valueOf(c.getColor(R.color.press_feedback)),view.background,mask)
        view.foreground=StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused),GradientDrawable().apply {setColor(Color.TRANSPARENT);cornerRadius=dp(c,radius).toFloat();setStroke(dp(c,2),if(view is TextView&&view.currentTextColor==Color.WHITE)Color.WHITE else c.getColor(R.color.home_violet))})
            addState(intArrayOf(),ColorDrawable(Color.TRANSPARENT))
        }
        ViewCompat.setAccessibilityDelegate(view,object:AccessibilityDelegateCompat(){
            override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfoCompat){
                super.onInitializeAccessibilityNodeInfo(host,info)
                info.className=if(choice)"android.widget.RadioButton" else "android.widget.Button"
                info.isSelected=host.isSelected
                if(choice){info.isCheckable=true;info.isChecked=host.isSelected}
            }
        })
    }
    fun text(c: Context, value: CharSequence, size: Float = 12f, bold: Boolean = false) = TextView(c).apply {
        text = value; textSize = maxOf(size,c.resources.getDimension(R.dimen.ui_text_metadata)/c.resources.displayMetrics.scaledDensity); setTextColor(c.getColor(R.color.home_ink)); includeFontPadding = false
        typeface = ResourcesCompat.getFont(c, if (bold) R.font.poppins_bold else R.font.poppins_regular)
    }
    fun column(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    fun panel(c: Context) = column(c).apply {
        setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10))
        background = StudentHomeSurface(c.resources.displayMetrics.density, intArrayOf(0xF5FFFFFF.toInt(), 0xE6F2EDFF.toInt()), 14f)
    }
    fun add(parent: LinearLayout, view: View, gap: Int = 8) = parent.addView(view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(parent.context, gap) })
    fun section(parent: LinearLayout, title: String, action: String? = null, click: (() -> Unit)? = null) {
        val c = parent.context
        val large=c.resources.configuration.fontScale>=1.3f
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL;orientation=if(large)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }
        row.addView(text(c, title, 15f, true).apply { ViewCompat.setAccessibilityHeading(this, true) }, if(large)LinearLayout.LayoutParams(-1,-2) else LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null) row.addView(text(c, action, 10f).apply {
            minimumHeight = dp(c, 48); gravity = Gravity.CENTER; setTextColor(c.getColor(R.color.home_violet))
            setPadding(dp(c, 8), 0, 0, 0); isClickable = true; isFocusable = true; setOnClickListener { click?.invoke() }
            interactive(this,12)
        })
        add(parent, row, 6)
    }
    fun title(parent: LinearLayout, title: String, intro: String, back: (() -> Unit)?, bell: (() -> Unit)? = null) {
        val c = parent.context
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        if (back != null) row.addView(icon(c, R.drawable.ic_chat_back, "Back", back), LinearLayout.LayoutParams(dp(c,48),dp(c,48)))
        val heading=text(c,title,20f,true).apply {ViewCompat.setAccessibilityHeading(this,true)}
        val large=c.resources.configuration.fontScale>=1.3f
        row.addView(if(large)View(c) else heading,LinearLayout.LayoutParams(0,-2,1f))
        if (bell != null) row.addView(icon(c,R.drawable.ic_bell,"Notifications",bell),LinearLayout.LayoutParams(dp(c,48),dp(c,48)))
        add(parent,row,4)
        if(large)add(parent,heading,6)
        if (intro.isNotBlank()) add(parent,text(c,intro,11f).apply { setTextColor(c.getColor(R.color.home_secondary)) },12)
    }
    fun icon(c: Context, resource: Int, description: String, click: () -> Unit) = ImageButton(c).apply {
        setImageResource(resource); imageTintList = ColorStateList.valueOf(c.getColor(R.color.home_violet))
        background = c.getDrawable(android.R.drawable.list_selector_background); contentDescription = description
        setPadding(dp(c,13),dp(c,13),dp(c,13),dp(c,13)); setOnClickListener { click() }
    }
    /**
     * The workspace search field: a search icon, the IME "Search" action (which closes the keyboard),
     * 14sp input text and a labelled 48dp clear button that appears only while there is a query.
     * Returns the row to add to the page; [field] keeps its id, so drafts and focus restore as before.
     */
    fun searchBox(field: android.widget.EditText): View {
        val c = field.context
        field.textSize = 14f
        field.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        field.inputType = android.text.InputType.TYPE_CLASS_TEXT
        field.background = null
        field.setPadding(dp(c, 4), dp(c, 8), dp(c, 4), dp(c, 8))
        field.setOnEditorActionListener { view, action, event ->
            // The soft keyboard sends IME_ACTION_SEARCH; a hardware keyboard sends Enter.
            val search = action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH ||
                (event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER && event.action == android.view.KeyEvent.ACTION_DOWN)
            if (!search) return@setOnEditorActionListener false
            androidx.core.view.WindowCompat.getInsetsController((view.context as? android.app.Activity)?.window ?: return@setOnEditorActionListener false, view)
                .hide(androidx.core.view.WindowInsetsCompat.Type.ime())
            true
        }
        val row = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(c, 48)
            setPadding(dp(c, 12), 0, 0, 0)
            background = StudentHomeSurface.field(c, radius = 22f)
            // The surface draws its violet focus ring while the field inside it has focus.
            setAddStatesFromChildren(true)
        }
        row.addView(ImageView(c).apply {
            setImageResource(R.drawable.ic_search); imageTintList = ColorStateList.valueOf(c.getColor(R.color.home_secondary))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(c, 20), dp(c, 20)))
        row.addView(field, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 6) })
        val clear = ImageButton(c).apply {
            setImageResource(R.drawable.ic_close); imageTintList = ColorStateList.valueOf(c.getColor(R.color.home_secondary))
            background = null; contentDescription = c.getString(R.string.ui_clear_search)
            setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 14))
            visibility = if (field.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            setOnClickListener { field.text?.clear(); field.requestFocus() }
        }
        interactive(clear, 24)
        row.addView(clear, LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)))
        field.doAfterTextChangedCompat { clear.visibility = if (it.isEmpty()) View.GONE else View.VISIBLE }
        return row
    }

    private fun android.widget.EditText.doAfterTextChangedCompat(block: (CharSequence) -> Unit) =
        addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = block(s ?: "")
        })

    /** Primary (gradient), [secondary] (glass, violet label) or [destructive] (glass, error label). */
    fun button(c: Context, label: String, destructive: Boolean = false, secondary: Boolean = false, click: () -> Unit) = text(c,label,14f,true).apply {
        minimumHeight = dp(c,48); gravity = Gravity.CENTER; setPadding(dp(c,12),dp(c,10),dp(c,12),dp(c,10))
        setTextColor(if (destructive) c.getColor(R.color.error) else if (secondary) c.getColor(R.color.home_violet) else Color.WHITE)
        background = if (destructive || secondary) StudentHomeSurface(c.resources.displayMetrics.density, radius=14f)
        else GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(0xFF3154D8.toInt(),0xFF6934DE.toInt())).apply { cornerRadius=dp(c,14).toFloat() }
        isClickable=true;isFocusable=true;setOnClickListener { click() }
        interactive(this)
    }
    fun row(parent: LinearLayout, title: String, subtitle: String = "", resource: Int = R.drawable.home_forms,
            badge: String = "", avatar: String = "", click: (() -> Unit)? = null): LinearLayout {
        val c=parent.context
        val row=panel(c).apply { orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(c,56) }
        if (avatar.isNotBlank()) row.addView(StudentShowcaseUi.avatar(c,title,avatar,36))
        else row.addView(ImageView(c).apply {
            setImageResource(resource);imageTintList=ColorStateList.valueOf(c.getColor(R.color.home_violet));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(dp(c,26),dp(c,26)))
        val copy=column(c).apply {
            addView(text(c,title,12f,true));if(subtitle.isNotBlank()) addView(text(c,subtitle,10f).apply { setTextColor(c.getColor(R.color.home_secondary)) },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(c,3) })
        }
        row.addView(copy,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(c,10) })
        if(badge.isNotBlank()) {
            if(c.resources.configuration.fontScale>=1.3f)copy.addView(status(c,badge).apply {maxWidth=Int.MAX_VALUE},LinearLayout.LayoutParams(-2,-2).apply {topMargin=dp(c,5)})
            else row.addView(status(c,badge),LinearLayout.LayoutParams(-2,-2).apply { marginStart=dp(c,5) })
        }
        if(click!=null) {
            row.addView(ImageView(c).apply { setImageResource(R.drawable.ic_arrow_right);imageTintList=ColorStateList.valueOf(c.getColor(R.color.home_ink));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO },LinearLayout.LayoutParams(dp(c,16),dp(c,16)))
            row.isClickable=true;row.isFocusable=true;row.setOnClickListener { click() }
            interactive(row)
        }
        add(parent,row,6);return row
    }
    fun status(c:Context,label:String)=text(c,label,9f,true).apply {
        val green=listOf("Active","Approved","Signed","Reviewed","Current Officer").any {it.equals(label,true)}
        val red=label.contains("Rejected",true)||label=="Missing"
        val orange=label.contains("Renewal",true)||label.contains("Review",true)||label.contains("Pending",true)
        setTextColor(if(red)c.getColor(R.color.error) else if(green)0xFF24644F.toInt() else if(orange)0xFF934309.toInt() else c.getColor(R.color.home_violet))
        background=GradientDrawable().apply { cornerRadius=dp(c,8).toFloat();setColor(if(red)0xFFFFE5E9.toInt() else if(green)0xFFE0F5E8.toInt() else if(orange)0xFFFFE9D5.toInt() else 0xFFECE3FF.toInt()) }
        setPadding(dp(c,7),dp(c,3),dp(c,7),dp(c,3));maxWidth=dp(c,116) // fits "Your signature" on one line
    }
    fun choices(parent:LinearLayout, labels:List<String>, selected:Int, choose:(Int)->Unit):LinearLayout {
        val c=parent.context
        val row=LinearLayout(c).apply { orientation=LinearLayout.HORIZONTAL }
        labels.forEachIndexed { i,label -> row.addView(text(c,label,10f,i==selected).apply {
            minimumHeight=dp(c,48);gravity=Gravity.CENTER;setPadding(dp(c,12),dp(c,7),dp(c,12),dp(c,7))
            background=if(i==selected) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(0xFF6A36DD.toInt(),0xFF4B32D3.toInt())).apply {cornerRadius=dp(c,22).toFloat()} else StudentHomeSurface(c.resources.displayMetrics.density,radius=22f)
            if(i==selected)setTextColor(Color.WHITE);isSelected=i==selected;isClickable=true;isFocusable=true;setOnClickListener {choose(i)}
            interactive(this,22,choice=true)
        },LinearLayout.LayoutParams(-2,-2).apply {marginEnd=dp(c,5)}) }
        add(parent,HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled=false;addView(row) },6)
        return row
    }
    fun selectNav(root:View,position:Int) {
        val tabs=tabIds.map {root.findViewById<LinearLayout>(it)?:return}
        val icons=tabs.map {it.getChildAt(0) as ImageView};val labels=tabs.map {it.getChildAt(1) as TextView}
        // Full names at every font size; UniviaNavigation shrinks a long label to fit its tab.
        labels[2].setText(R.string.co_requests)
        labels[3].setText(R.string.co_reports)
        // Glass in every role (user request 2026-11-18): the selected tab rises as a violet orb; labels stay.
        UniviaGlass.dock(root,icons,labels,position)
    }
}
