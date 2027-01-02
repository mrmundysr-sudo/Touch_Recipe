package com.mundymorning.touchrecipe.shop

import com.mundymorning.touchrecipe.R
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import com.mundymorning.touchrecipe.data.BackupManager
import com.mundymorning.touchrecipe.ui.art.PaperColors
import com.mundymorning.touchrecipe.ui.components.withoutSecondTaps
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.time.LocalDate

/**
 * What the shopping screens still build of Android views, on the same paper as the rest of Touch Recipe: its colours in
 * every theme, its two typefaces, painted buttons, sheets that come up from the bottom, and dialogs on a card.
 */
internal class Ui(val a:Activity) {
    private val p:PaperColors=ShopLook.paper(a)
    val night=p.dark
    val paper=p.page.toArgb(); val card=p.card.toArgb(); val lifted=p.lifted.toArgb(); val sage=p.sage.toArgb()
    val ink=p.ink.toArgb(); val muted=p.soft.toArgb(); val heading=p.heading.toArgb(); val line=p.line.toArgb(); val rule=p.rule.toArgb()
    val main=p.button.toArgb(); val onMain=p.onButton.toArgb(); val green=p.green.toArgb(); val onGreen=p.onGreen.toArgb(); val danger=p.error.toArgb()
    private val bodyFace=a.resources.getFont(R.font.source_sans_3)
    private val titleFace=a.resources.getFont(R.font.playfair_display)
    /** Touch Recipe's two typefaces; both are variable fonts, so weight is a variation setting. */
    fun TextView.face(weight:Int,title:Boolean=false) {
        typeface=if(title)titleFace else bodyFace
        fontVariationSettings="'wght' $weight"
        if(title) fontFeatureSettings="lnum"
    }

    fun dp(n:Int)=(a.resources.displayMetrics.density*n+0.5f).toInt()
    fun shape(fill:Int,radius:Int=14,border:Int?=null)=GradientDrawable().apply {
        setColor(fill);cornerRadius=dp(radius).toFloat();border?.let{setStroke(dp(1),it)}
    }
    private fun touched(look:Drawable?,mask:Drawable)=RippleDrawable(ColorStateList.valueOf(if(night)0x33FFFFFF else 0x24000000),look,mask)
    fun ripple(fill:Int,radius:Int=14,border:Int?=null)=touched(if(fill==0&&border==null)null else shape(fill,radius,border),shape(-1,radius))
    /** A piece of paper or paint with a hand-cut edge. */
    fun painted(fill:Int,radius:Int=14,border:Int=0,seed:Int=7,grain:Float=0.42f)=PaintedDrawable(a,fill,radius,seed,border,grain)

    fun text(value:CharSequence,size:Float=15f,color:Int=ink,bold:Boolean=false)=TextView(a).apply {
        text=value;textSize=size;setTextColor(color)
        face(if(bold)700 else 400,bold&&size>=19f)
        setLineSpacing(0f,if(bold&&size>=19f)1f else 1.08f)
    }
    /** A page's or a sheet's name, in the ink of headings. */
    fun title(value:CharSequence,size:Float=24f)=text(value,size,heading,true).apply{ViewCompat.setAccessibilityHeading(this,true)}
    fun column()=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
    fun row()=LinearLayout(a).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    fun lp(width:Int=-1,height:Int=-2,weight:Float=0f,left:Int=0,top:Int=0,right:Int=0,bottom:Int=0)=
        LinearLayout.LayoutParams(width,height,weight).apply{setMargins(dp(left),dp(top),dp(right),dp(bottom))}

    private fun View.isButton() { accessibilityDelegate=object:View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.Button" }
    } }
    /** A painted button: tomato for the one main action, paper with a brass edge for the others. */
    fun button(value:String,primary:Boolean=false,icon:Int=0,onClick:()->Unit):TextView {
        val color=if(primary)onMain else heading
        @android.annotation.SuppressLint("AppCompatCustomView")   // the app does without AppCompat; there is nothing for it to add here
        val view=object:TextView(a) { override fun setEnabled(on:Boolean) { super.setEnabled(on);alpha=if(on)1f else 0.45f } }.apply {
            text=value;textSize=16f;setTextColor(color);face(600)
            gravity=Gravity.CENTER;isFocusable=true;isClickable=true;minHeight=dp(50);minimumWidth=dp(50)
            setPadding(dp(14),dp(9),dp(14),dp(9))
            val seed=value.length*7+(if(primary)0 else 2)
            background=touched(if(primary)painted(main,14,seed=seed,grain=0.55f) else painted(lifted,14,rule,seed,0.4f),shape(-1,14))
            if(icon!=0) { setCompoundDrawablesRelativeWithIntrinsicBounds(sized(icon,color,20),null,null,null);compoundDrawablePadding=dp(8) }
            isButton();setOnClickListener{onClick()}
        }
        return view
    }
    private fun sized(res:Int,tint:Int,size:Int)=a.getDrawable(res)!!.mutate().apply{setTint(tint);setBounds(0,0,dp(size),dp(size))}.let{d->object:InsetDrawable(d,0){override fun getIntrinsicWidth()=dp(size);override fun getIntrinsicHeight()=dp(size)}}
    /** A round control on a paper seal, as on every other page. */
    fun icon(res:Int,description:String,tint:Int=heading,fill:Int=lifted,onClick:()->Unit)=ImageView(a).apply {
        setImageResource(res);imageTintList=ColorStateList.valueOf(tint);scaleType=ImageView.ScaleType.CENTER
        contentDescription=description;tooltipText=description;isFocusable=true
        minimumWidth=dp(48);minimumHeight=dp(48);background=if(fill==0)ripple(0,24) else touched(painted(fill,24,seed=description.length,grain=0.4f),shape(-1,24))
        isButton();setOnClickListener{onClick()}
    }
    fun chip(value:String,onClick:()->Unit)=text(value,15f,heading).apply {
        face(600);gravity=Gravity.CENTER;isFocusable=true;minHeight=dp(44);setPadding(dp(14),dp(6),dp(14),dp(6))
        background=touched(painted(sage,14,seed=value.length,grain=0.4f),shape(-1,14));isButton();setOnClickListener{onClick()}
    }
    fun field(hintText:String,value:String="",type:Int=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)=EditText(a).apply {
        hint=hintText;contentDescription=hintText;inputType=type;setText(value);textSize=17f;face(400)
        setTextColor(ink);setHintTextColor(muted);minHeight=dp(50);setPadding(dp(14),dp(11),dp(14),dp(11))
        background=shape(lifted,12,p.rule.copy(alpha=0.6f).toArgb())
        setOnFocusChangeListener{v,has->v.background=GradientDrawable().apply{setColor(lifted);cornerRadius=dp(12).toFloat();setStroke(dp(if(has)2 else 1),if(has)p.accent.toArgb() else p.rule.copy(alpha=0.6f).toArgb())}}
    }
    fun dateField(hintText:String,value:String="")=field(hintText,value).apply {
        isFocusable=false;isCursorVisible=false
        setOnClickListener {
            val now=runCatching{LocalDate.parse(text.toString())}.getOrDefault(LocalDate.now())
            DatePickerDialog(a,{_,y,m,d->setText(LocalDate.of(y,m+1,d).toString());error=null},
                now.year,now.monthValue-1,now.dayOfMonth).apply {
                setButton(Dialog.BUTTON_NEUTRAL,"No date"){_,_->setText("")};window?.withoutSecondTaps()
            }.show()
        }
    }
    /** One of several choices, in a box that looks like the fields beside it. */
    fun choice(options:List<String>,description:String?=null)=Spinner(a,Spinner.MODE_DROPDOWN).apply {
        fun styled(v:View)=v.apply{(this as? TextView)?.let{it.textSize=17f;it.face(400);it.setTextColor(ink);it.setPadding(dp(14),dp(12),dp(14),dp(12));it.isSingleLine=false;it.maxLines=3}}
        adapter=object:ArrayAdapter<String>(a,android.R.layout.simple_spinner_item,options) {
            override fun getView(i:Int,old:View?,parent:ViewGroup)=styled(super.getView(i,old,parent)).apply{setPadding(dp(14),dp(12),dp(40),dp(12))}
            override fun getDropDownView(i:Int,old:View?,parent:ViewGroup)=styled(super.getDropDownView(i,old,parent)).apply{minimumHeight=dp(48)}
        }
        background=LayerDrawable(arrayOf(shape(lifted,12,p.rule.copy(alpha=0.6f).toArgb()),a.getDrawable(R.drawable.ic_right)!!.mutate().apply{setTint(muted)})).apply{setLayerSize(1,dp(18),dp(18));setLayerGravity(1,Gravity.END or Gravity.CENTER_VERTICAL);setLayerInsetEnd(1,dp(12))}
        setPopupBackgroundDrawable(shape(lifted,12,line));minimumHeight=dp(50);contentDescription=description
    }
    fun check(title:String,value:Boolean=false)=CheckBox(a).apply {
        text=title;isChecked=value;textSize=16f;face(400);setTextColor(ink);minHeight=dp(48);setPadding(dp(8),dp(6),0,dp(6))
        buttonTintList=ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(if(night)heading else green,rule))
    }

    class Item(val title:String,val detail:String?=null,val icon:Int=0,val danger:Boolean=false,val aisle:String?=null,val run:()->Unit)

    /** A sheet of paper from the bottom edge, where the thumb is; every choice says what it does. */
    fun sheet(title:String,subtitle:String?=null,items:List<Item>,header:((LinearLayout,Dialog)->Unit)?=null):Dialog {
        val d=Dialog(a,R.style.Sheet)
        val box=column().apply{background=PaintedDrawable(a,card,22,title.length,wander=1.6f,topOnly=true);setPadding(dp(12),dp(10),dp(12),dp(14))}
        box.addView(View(a).apply{background=shape(line,3)},lp(dp(44),dp(5),bottom=8).apply{gravity=Gravity.CENTER_HORIZONTAL})
        box.addView(title(title,22f).apply{setPadding(dp(8),dp(4),dp(8),0)})
        if(!subtitle.isNullOrBlank())box.addView(text(subtitle,15f,muted).apply{setPadding(dp(8),dp(4),dp(8),0)})
        header?.invoke(box,d)
        box.addView(View(a),lp(-1,dp(6)))
        items.forEachIndexed { i,item ->
            val plain=item.icon==0 && item.aisle==null
            val r=row().apply{
                minimumHeight=dp(54);setPadding(dp(8),dp(6),dp(8),dp(6));isFocusable=true
                background=ripple(0,12);isButton();setOnClickListener{d.dismiss();item.run()}
            }
            val tint=if(item.danger)danger else heading
            if(item.aisle!=null) r.addView(View(a).apply{background=SignDrawable(a,Aisles.look(item.aisle),night)},lp(dp(38),dp(38),right=14))
            else if(item.icon!=0) r.addView(ImageView(a).apply{setImageResource(item.icon);imageTintList=ColorStateList.valueOf(tint);scaleType=ImageView.ScaleType.CENTER_INSIDE;setPadding(dp(9),dp(9),dp(9),dp(9));background=shape(sage,12)},lp(dp(40),dp(40),right=14))
            r.addView(column().apply{
                addView(text(item.title,17f,if(plain&&!item.danger)ink else tint).apply{face(if(plain)400 else 600)})
                if(!item.detail.isNullOrBlank())addView(text(item.detail,14f,muted))
            },lp(0,-2,1f))
            if(plain&&i>0)box.addView(View(a).apply{setBackgroundColor(line)},lp(-1,dp(1),left=8,right=8))
            box.addView(r)
        }
        d.setContentView(object:ScrollView(a) {
            override fun onMeasure(w:Int,h:Int)=super.onMeasure(w,MeasureSpec.makeMeasureSpec((a.resources.displayMetrics.heightPixels*0.86f).toInt(),MeasureSpec.AT_MOST))
        }.apply{addView(box);isVerticalScrollBarEnabled=false})
        fromBelow(d,box)
        return d
    }
    /** Shows [d] as a sheet that reaches down behind the gesture bar and stays clear of the keyboard. */
    fun fromBelow(d:Dialog,box:View) {
        d.window?.withoutSecondTaps()
        val wide=minOf(a.resources.displayMetrics.widthPixels,dp(640))
        d.window?.apply {
            setGravity(Gravity.BOTTOM);setDimAmount(0.45f)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setWindowAnimations(if(ShopLook.still(a))0 else R.style.SheetMotion)
            if(Build.VERSION.SDK_INT>=30) { WindowCompat.setDecorFitsSystemWindows(this,false);attributes=attributes.apply{fitInsetsTypes=0} }
        }
        val under=box.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(box) { v,insets ->
            v.setPadding(v.paddingLeft,v.paddingTop,v.paddingRight,under+insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()).bottom);insets
        }
        d.show()
        d.window?.setLayout(wide,-2)
    }

    /** Puts a system dialog on the app's paper: its title in the display face, its buttons painted and in ordinary letters. Call it before showing. */
    fun <D:AlertDialog> dress(d:D):D {
        d.create();d.window?.withoutSecondTaps()
        d.window?.setBackgroundDrawable(InsetDrawable(painted(card,18,seed=9),dp(14)))
        fun part(name:String)=d.findViewById<TextView>(a.resources.getIdentifier(name,"id","android"))
        part("alertTitle")?.apply{isSingleLine=false;maxLines=4;textSize=21f;setTextColor(heading);face(700,true);ellipsize=null}
        part("message")?.apply{textSize=16f;setTextColor(ink);face(400);setLineSpacing(0f,1.12f)}
        for(which in listOf(AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL)) d.getButton(which)?.takeIf{it.text.isNotEmpty()}?.apply {
            val first=which==AlertDialog.BUTTON_POSITIVE
            isAllCaps=false;textSize=16f;face(600);letterSpacing=0f;setTextColor(if(first)onMain else heading);minHeight=dp(48);minimumHeight=dp(48)
            background=if(first)touched(painted(main,13,seed=text.length,grain=0.55f),shape(-1,13)) else ripple(0,13)
            setPadding(dp(16),dp(8),dp(16),dp(8))
            (layoutParams as? ViewGroup.MarginLayoutParams)?.let{it.setMargins(dp(4),dp(4),dp(4),dp(8));layoutParams=it}
            // Lined up by their letters, buttons of another height than the system's are pushed over the edge of their row.
            (parent as? LinearLayout)?.isBaselineAligned=false
        }
        return d
    }
    /** A form dialog that keeps what was typed until Save succeeds or Cancel is tapped. */
    fun form(title:String,content:View,action:String,message:String?=null,neutral:String?=null,onNeutral:()->Unit={},save:(AlertDialog)->Boolean):AlertDialog {
        val wrapper=FrameLayout(a).apply{setPadding(dp(22),dp(8),dp(22),dp(6));addView(content)}
        val d=AlertDialog.Builder(a).setTitle(title).apply{
            if(message!=null)setMessage(message)
            if(neutral!=null)setNeutralButton(neutral){_,_->onNeutral()}
        }.setView(ScrollView(a).apply{addView(wrapper)}).setNegativeButton("Cancel",null).setPositiveButton(action,null).create()
        d.setCanceledOnTouchOutside(false)
        d.setOnShowListener{d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            // on a full phone the form stays open with what was typed
            if(try{save(d)}catch(e:Exception){if(!BackupManager.notWritten(e))throw e;Toast.makeText(a,"Couldn’t save the change. The phone may be full.",Toast.LENGTH_LONG).show();false})d.dismiss()
        }}
        dress(d).show()
        return d
    }
    fun confirm(title:String,message:String?,action:String,cancel:String="Cancel",run:()->Unit) {
        dress(AlertDialog.Builder(a).setTitle(title).setMessage(message).setNegativeButton(cancel,null).setPositiveButton(action){_,_->run()}.create()).show()
    }
    fun info(title:String,message:String) {
        dress(AlertDialog.Builder(a).setTitle(title).setMessage(message).setPositiveButton("Done",null).create()).show()
    }
    fun tick(v:View) { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
}
