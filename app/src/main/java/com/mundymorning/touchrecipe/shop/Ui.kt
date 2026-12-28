package com.mundymorning.touchrecipe.shop

import com.mundymorning.touchrecipe.R
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate

/** Small shared design kit so every screen uses the same spacing, shapes and light/dark colors. */
internal class Ui(val a:Activity) {
    private fun c(id:Int)=a.getColor(id)
    val paper=c(R.color.paper); val card=c(R.color.card); val ink=c(R.color.ink); val muted=c(R.color.muted)
    val line=c(R.color.line); val green=c(R.color.green); val onGreen=c(R.color.on_green); val soft=c(R.color.soft)
    val dark=c(R.color.dark); val onDark=c(R.color.on_dark); val onDarkMuted=c(R.color.on_dark_muted)
    val amber=c(R.color.amber); val danger=c(R.color.danger); val bar=c(R.color.bar)
    private val bodyFace=a.resources.getFont(R.font.source_sans_3)
    private val titleFace=a.resources.getFont(R.font.playfair_display)
    /** Touch Recipe's two typefaces; both are variable fonts, so weight is a variation setting. */
    fun TextView.face(bold:Boolean,title:Boolean=false) {
        typeface=if(title)titleFace else bodyFace
        fontVariationSettings=if(bold)"'wght' 700" else "'wght' 400"
    }

    fun dp(n:Int)=(a.resources.displayMetrics.density*n+0.5f).toInt()
    fun shape(fill:Int,radius:Int=14,border:Int?=null)=GradientDrawable().apply {
        setColor(fill);cornerRadius=dp(radius).toFloat();border?.let{setStroke(dp(1),it)}
    }
    fun ripple(fill:Int,radius:Int=14,border:Int?=null)=RippleDrawable(
        ColorStateList.valueOf(0x33808080),shape(fill,radius,border),shape(-1,radius))

    fun text(value:CharSequence,size:Float=15f,color:Int=ink,bold:Boolean=false)=TextView(a).apply {
        text=value;textSize=size;setTextColor(color)
        face(bold,bold&&size>=19f)
    }
    fun column()=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
    fun row()=LinearLayout(a).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    fun lp(width:Int=-1,height:Int=-2,weight:Float=0f,left:Int=0,top:Int=0,right:Int=0,bottom:Int=0)=
        LinearLayout.LayoutParams(width,height,weight).apply{setMargins(dp(left),dp(top),dp(right),dp(bottom))}

    fun button(value:String,primary:Boolean=false,onClick:()->Unit)=text(value,14f,if(primary)onGreen else green,true).apply {
        gravity=Gravity.CENTER;isFocusable=true;isClickable=true;minHeight=dp(48);minimumWidth=dp(48)
        setPadding(dp(14),dp(8),dp(14),dp(8))
        background=ripple(if(primary)green else card,24,if(primary)null else line)
        setOnClickListener{onClick()}
    }
    fun icon(res:Int,description:String,tint:Int=ink,fill:Int=0,onClick:()->Unit)=ImageView(a).apply {
        setImageResource(res);imageTintList=ColorStateList.valueOf(tint);scaleType=ImageView.ScaleType.CENTER
        contentDescription=description;tooltipText=description;isFocusable=true
        minimumWidth=dp(48);minimumHeight=dp(48);background=ripple(fill,24)
        setOnClickListener{onClick()}
    }
    /** Icon above caption, used by the bottom bar. */
    fun navItem(res:Int,caption:String,onClick:()->Unit)=column().apply {
        gravity=Gravity.CENTER;isFocusable=true;contentDescription=caption;minimumHeight=dp(58)
        background=ripple(0,16)
        addView(ImageView(a).apply{setImageResource(res);imageTintList=ColorStateList.valueOf(green)},lp(dp(24),dp(24)))
        addView(text(caption,12f,muted,true),lp(-2,-2,top=3))
        setOnClickListener{onClick()}
    }
    fun chip(value:String,onClick:()->Unit)=text(value,15f,ink).apply {
        gravity=Gravity.CENTER;isFocusable=true;minHeight=dp(40);setPadding(dp(14),dp(6),dp(14),dp(6))
        background=ripple(card,20,line);setOnClickListener{onClick()}
    }
    fun field(hintText:String,value:String="",type:Int=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)=EditText(a).apply {
        hint=hintText;contentDescription=hintText;inputType=type;setText(value);textSize=17f;face(false)
        setTextColor(ink);setHintTextColor(muted);minHeight=dp(48);setPadding(dp(14),dp(10),dp(14),dp(10))
        background=shape(paper,14,line)
    }
    fun dateField(hintText:String,value:String="")=field(hintText,value).apply {
        isFocusable=false;isCursorVisible=false
        setOnClickListener {
            val now=runCatching{LocalDate.parse(text.toString())}.getOrDefault(LocalDate.now())
            DatePickerDialog(a,{_,y,m,d->setText(LocalDate.of(y,m+1,d).toString());error=null},
                now.year,now.monthValue-1,now.dayOfMonth).apply {
                setButton(Dialog.BUTTON_NEUTRAL,"No date"){_,_->setText("")}
            }.show()
        }
    }

    class Item(val title:String,val detail:String?=null,val icon:Int=0,val danger:Boolean=false,val run:()->Unit)

    /** Bottom sheet: thumb-reachable replacement for long system list dialogs. */
    fun sheet(title:String,subtitle:String?=null,items:List<Item>,header:((LinearLayout,Dialog)->Unit)?=null):Dialog {
        val d=Dialog(a,R.style.Sheet)
        val box=column().apply {
            background=GradientDrawable().apply{
                setColor(card);val r=dp(28).toFloat();cornerRadii=floatArrayOf(r,r,r,r,0f,0f,0f,0f)
            }
            setPadding(dp(8),dp(10),dp(8),dp(16))
        }
        box.addView(View(a).apply{background=shape(line,3)},lp(dp(36),dp(5),bottom=8).apply{gravity=Gravity.CENTER_HORIZONTAL})
        box.addView(text(title,20f,ink,true).apply{setPadding(dp(16),dp(4),dp(16),0)})
        if(!subtitle.isNullOrBlank())box.addView(text(subtitle,14f,muted).apply{setPadding(dp(16),dp(4),dp(16),0)})
        header?.invoke(box,d)
        box.addView(View(a),lp(-1,dp(8)))
        for(item in items) {
            val r=row().apply{
                minimumHeight=dp(52);setPadding(dp(16),dp(6),dp(16),dp(6));isFocusable=true
                background=ripple(0,14);setOnClickListener{d.dismiss();item.run()}
            }
            val tint=if(item.danger)danger else ink
            if(item.icon!=0)r.addView(ImageView(a).apply{setImageResource(item.icon);imageTintList=ColorStateList.valueOf(if(item.danger)danger else green)},lp(dp(24),dp(24),right=16))
            r.addView(column().apply{
                addView(text(item.title,16f,tint))
                if(!item.detail.isNullOrBlank())addView(text(item.detail,13f,muted))
            },lp(0,-2,1f))
            box.addView(r)
        }
        val scroll=object:ScrollView(a) {
            override fun onMeasure(w:Int,h:Int) {
                val max=(a.resources.displayMetrics.heightPixels*0.85f).toInt()
                super.onMeasure(w,MeasureSpec.makeMeasureSpec(max,MeasureSpec.AT_MOST))
            }
        }.apply{addView(box);isVerticalScrollBarEnabled=false}
        d.setContentView(scroll)
        d.window?.apply{
            setGravity(Gravity.BOTTOM);setLayout(-1,-2)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        d.show()
        d.window?.setLayout(-1,-2)
        return d
    }

    /** A form dialog that keeps what was typed until Save succeeds or Cancel is tapped. */
    fun form(title:String,content:View,action:String,message:String?=null,neutral:String?=null,onNeutral:()->Unit={},save:(AlertDialog)->Boolean):AlertDialog {
        val wrapper=FrameLayout(a).apply{setPadding(dp(20),dp(8),dp(20),0);addView(content)}
        val d=AlertDialog.Builder(a).setTitle(title).apply{
            if(message!=null)setMessage(message)
            if(neutral!=null)setNeutralButton(neutral){_,_->onNeutral()}
        }.setView(ScrollView(a).apply{addView(wrapper)}).setNegativeButton("Cancel",null).setPositiveButton(action,null).create()
        d.setCanceledOnTouchOutside(false)
        d.setOnShowListener{d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{if(save(d))d.dismiss()}}
        d.show()
        return d
    }
    fun confirm(title:String,message:String,action:String,run:()->Unit) {
        AlertDialog.Builder(a).setTitle(title).setMessage(message)
            .setNegativeButton("Cancel",null).setPositiveButton(action){_,_->run()}.show()
    }
    fun info(title:String,message:String) {
        AlertDialog.Builder(a).setTitle(title).setMessage(message).setPositiveButton("Done",null).show()
    }

    private var snack:View?=null
    /** Brief message with an optional action (usually Undo), shown above the bottom controls. */
    fun snack(message:String,action:String?=null,bottomOffset:Int=16,run:()->Unit={}) {
        val host=a.findViewById<FrameLayout>(android.R.id.content) ?: return
        snack?.let{host.removeView(it)}
        val bar=row().apply {
            background=shape(c(R.color.snack),16);setPadding(dp(18),dp(4),dp(6),dp(4));elevation=dp(8).toFloat()
            minimumHeight=dp(52);accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        bar.addView(text(message,14f,-1),lp(0,-2,1f,top=8,bottom=8))
        if(action!=null)bar.addView(text(action,14f,0xff8fe0b5.toInt(),true).apply{
            gravity=Gravity.CENTER;minHeight=dp(48);setPadding(dp(14),0,dp(14),0);isFocusable=true
            background=ripple(0,12);setOnClickListener{host.removeView(bar);run()}
        })
        host.addView(bar,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply{setMargins(dp(12),0,dp(12),dp(bottomOffset))})
        snack=bar
        bar.postDelayed({if(bar.parent!=null)(bar.parent as ViewGroup).removeView(bar)},if(action!=null)5000L else 2800L)
    }
    fun tick(v:View) { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
}
