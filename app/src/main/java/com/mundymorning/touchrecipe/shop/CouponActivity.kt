package com.mundymorning.touchrecipe.shop

import com.mundymorning.touchrecipe.R
import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.mundymorning.touchrecipe.ui.components.withoutSecondTaps
import com.mundymorning.touchrecipe.ui.screens.dayText
import java.io.File
import java.time.LocalDate
import kotlin.math.abs

/** "Expires January 31, 2028", "Expires today", "Expired December 31, 2026": with the year, because a coupon can outlive it. */
internal fun lastDay(expires:String,today:LocalDate=LocalDate.now()):String {
    val over=runCatching{LocalDate.parse(expires)<today}.getOrDefault(false);val day=dayText(expires,today)
    return (if(over)"Expired " else "Expires ")+if(day=="Today"||day=="Yesterday")day.lowercase() else day
}

class CouponActivity:ComponentActivity() {
    override fun attachBaseContext(base:android.content.Context)=super.attachBaseContext(ShopLook.themed(base))
    companion object {
        const val STORE_OPTIONS="coupon_store_options"
        const val ITEM_OPTIONS="coupon_item_options"
        const val REMINDER="Not all coupons can be redeemed from a phone screen. Keep original paper coupons as backup and follow the coupon’s terms."
    }
    private lateinit var db:CouponStore
    private lateinit var root:LinearLayout
    private var filter=0
    private var position=0
    private var startupBrightness=-1f
    private var bright=false
    private var camera:ProcessCameraProvider?=null
    private var pageToken=0
    private var picture:Bitmap?=null
    private var grab=0f
    private val ui by lazy{Ui(this)}
    private fun base()=ui.column().apply{setPadding(dp(12),dp(6),dp(12),dp(8))}
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun text(s:String,size:Float=16f)=ui.text(s,size).apply{setPadding(dp(4),dp(5),dp(4),dp(5))}
    private fun button(s:String,fire:()->Unit)=ui.button(s){guard(fire)}.apply{layoutParams=ui.lp(top=4,bottom=4)}
    private fun row(vararg actions:Pair<String,()->Unit>){
        val line=LinearLayout(this)
        actions.forEachIndexed{i,(s,a)->line.addView(button(s,a),ui.lp(0,-2,1f,left=if(i==0)0 else 8,top=4,bottom=4))}
        root.addView(line)
    }
    private fun guard(action:()->Unit) { try{action()}catch(e:Exception){ ui.info("Couldn’t finish",e.message ?: "Please try again.") } }
    override fun onCreate(b:Bundle?) {
        super.onCreate(b);window.withoutSecondTaps();ShopLook.onBack(this){if(camera!=null){camera?.unbindAll();camera=null;guard{show()}}else finish()};db=CouponStore(this);startupBrightness=window.attributes.screenBrightness
        filter=b?.getInt("filter") ?: 0;position=b?.getInt("position") ?: 0
        guard{show()}
    }
    override fun onSaveInstanceState(out:Bundle){super.onSaveInstanceState(out);out.putInt("filter",filter);out.putInt("position",position)}
    override fun onPause(){brightness(false);super.onPause()}
    override fun onDestroy(){brightness(false);camera?.unbindAll();super.onDestroy()}
    private fun brightness(enabled:Boolean){
        bright=enabled;window.attributes=window.attributes.apply{screenBrightness=if(enabled)1f else startupBrightness}
    }
    private fun show(){
        camera?.unbindAll();camera=null;pageToken++;picture=null
        root=base();setContentView(root);ShopLook.fitSystemBars(this)
        val head=ui.row()
        head.addView(ui.icon(R.drawable.ic_left,"Back to the shopping list"){finish()})
        head.addView(ui.title("Coupon wallet",24f),ui.lp(0,-2,1f,left=12))
        root.addView(head,ui.lp(bottom=6))
        row("Photo coupon" to ::cameraPermission,"Import image" to ::chooseImage)
        val tabs=ui.row().apply{background=ui.painted(ui.sage,14);setPadding(dp(4),dp(4),dp(4),dp(4))}
        listOf("Active","Used","Expired").forEachIndexed{i,label->
            tabs.addView(ui.text(label,15f,if(i==filter)ui.onGreen else ui.heading,true).apply{
                gravity=android.view.Gravity.CENTER;minHeight=dp(44);isFocusable=true;isSelected=i==filter
                background=if(i==filter)ui.painted(ui.green,12,seed=i) else ui.ripple(0,12);setOnClickListener{guard{change(i)}}
            },ui.lp(0,-2,1f))
        }
        root.addView(tabs,ui.lp(top=6,bottom=6))
        val all=db.read().filter { c->
            val expired=runCatching { LocalDate.parse(c.expires)<LocalDate.now() }.getOrDefault(false)
            when(filter){1->c.used;2->!c.used && expired;else->!c.used && !expired}
        }.asReversed()
        val group=listOf("Active","Used","Expired")[filter]
        if(all.isEmpty()){root.addView(text("No "+group.lowercase()+" coupons."));root.addView(text(REMINDER));return}
        position=position.coerceIn(all.indices);val c=all[position]
        val scroll=ScrollView(this).apply{isVerticalScrollBarEnabled=false};val body=ui.column().apply{background=ui.painted(ui.card,16,seed=c.title.length);setPadding(dp(14),dp(12),dp(14),dp(14))}
        scroll.addView(body);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        body.addView(text(group+" · "+(position+1)+" of "+all.size,14f))
        body.addView(ui.title(c.title.ifBlank{"Coupon"},22f).apply{setPadding(dp(4),0,dp(4),dp(8))})
        val art=runCatching{decode(db.image(c))}.getOrNull();picture=art
        if(art==null) {
            body.addView(text("The image for this coupon is missing or damaged."))
            body.addView(button("Delete this coupon"){ui.confirm("Delete this coupon?","Its saved details are removed.","Delete"){guard{db.delete(c);position=0;show()}}})
            return
        }
        body.addView(ImageView(this).apply{
            setImageBitmap(art);adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER
            contentDescription="Original coupon. Swipe left or right for more coupons."
            setOnTouchListener { _,e-> when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{grab=e.x;true}
                MotionEvent.ACTION_UP->{val dx=e.x-grab
                    if(abs(dx)>dp(45)){position=(position+(if(dx<0)1 else -1)).coerceIn(all.indices);guard{show()}}else guard{barcode(art)}
                    true}
                else->true
            } }
        },LinearLayout.LayoutParams(-1,dp(250)))
        if(c.store.isNotBlank())body.addView(text("Store: "+c.store))
        if(c.item.isNotBlank())body.addView(text("Planned item: "+c.item))
        if(c.expires.isNotBlank())body.addView(text(lastDay(c.expires)))
        if(c.terms.isNotBlank())body.addView(text(c.terms))
        if(c.paper)body.addView(text("Paper original required."))
        if(c.link.isNotBlank())body.addView(button(if(c.activated)"Offer marked activated" else "Open activation link"){openLink(c.link)})
        body.addView(text(REMINDER,14f))
        body.addView(button(if(c.used)"Mark active" else "Mark used (personal tracking)"){db.save(c.copy(used=!c.used));position=0;show()})
        body.addView(button("Edit details"){edit(c,false)})
        row("Previous" to {position=(position-1).coerceAtLeast(0);show()},"Barcode" to {barcode(art)},"Next" to {position=(position+1).coerceAtMost(all.lastIndex);show()})
        row("Brightness on / off" to {brightness(!bright)})
    }
    private fun change(i:Int){filter=i;position=0;show()}
    private fun openLink(s:String){val u=Uri.parse(s);require(u.scheme=="https" && !u.host.isNullOrBlank()){"Use an https:// link."};startActivity(Intent(Intent.ACTION_VIEW,u))}
    private fun chooseImage(){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="image/*";addCategory(Intent.CATEGORY_OPENABLE)},40)}
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data)
        if(request!=40 || result!=RESULT_OK)return
        guard{
            val uri=data?.data ?: return@guard
            addImage{out->requireNotNull(contentResolver.openInputStream(uri)).use { src->
                val buf=ByteArray(8192);var total=0L
                while(true){val n=src.read(buf);if(n<0)break;total+=n;require(total<=24L*1024*1024){"Choose an image smaller than 24 MB."};out.write(buf,0,n)}
            } }
        }
    }
    private fun addImage(copy:(java.io.OutputStream)->Unit){
        val c=Coupon();val f=db.image(c)
        try{f.outputStream().use(copy);decode(f);edit(c,true)}
        catch(e:Exception){f.delete();throw e}
    }
    private fun decode(f:File):Bitmap{
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeFile(f.path,bounds)
        require(bounds.outWidth>0 && bounds.outHeight>0){"This isn’t a supported image."}
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>3000)sample*=2
        val original=requireNotNull(BitmapFactory.decodeFile(f.path,BitmapFactory.Options().apply{inSampleSize=sample})){"Couldn’t read coupon image."}
        val orient=runCatching{ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION,1)}.getOrDefault(1)
        val matrix=Matrix()
        when(orient){2->matrix.setScale(-1f,1f);3->matrix.setRotate(180f);4->matrix.setScale(1f,-1f)
            5->{matrix.setRotate(90f);matrix.postScale(-1f,1f)};6->matrix.setRotate(90f)
            7->{matrix.setRotate(270f);matrix.postScale(-1f,1f)};8->matrix.setRotate(270f)}
        return if(matrix.isIdentity)original else Bitmap.createBitmap(original,0,0,original.width,original.height,matrix,true)
    }
    private fun barcode(original:Bitmap){
        val scanner=BarcodeScanning.getClient()
        val art=ImageView(this).apply{setBackgroundColor(android.graphics.Color.WHITE);setImageBitmap(original);setPadding(dp(18),dp(18),dp(18),dp(18));adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER}
        val box=base();box.addView(text("The original barcode is shown. If it isn’t detected, turn the phone sideways or use the original paper coupon.",14f));box.addView(art,LinearLayout.LayoutParams(-1,dp(250)))
        val dlg=ui.dress(AlertDialog.Builder(this).setTitle("Coupon barcode").setView(box).setPositiveButton("Done",null).create()).apply{show()}
        if(bright)dlg.window?.let{w->w.attributes=w.attributes.apply{screenBrightness=1f}}
        dlg.setOnDismissListener{brightness(false)}
        box.addView(button("Brightness on / off"){
            brightness(!bright)
            dlg.window?.let{w->w.attributes=w.attributes.apply{screenBrightness=if(bright)1f else startupBrightness}}
        })
        var showingCrop=false
        fun showCrop(index:Int,crops:List<android.graphics.Rect>){
            val b=crops[index]
            val margin=maxOf(b.width()/7,b.height()/6,12)
            val l=(b.left-margin).coerceIn(0,original.width-1)
            val t=(b.top-margin).coerceIn(0,original.height-1)
            val r=(b.right+margin).coerceIn(l+1,original.width)
            val d=(b.bottom+margin).coerceIn(t+1,original.height)
            art.setImageBitmap(Bitmap.createBitmap(original,l,t,r-l,d-t))
            showingCrop=true
        }
        var codes=listOf<android.graphics.Rect>()
        art.setOnClickListener{
            if(showingCrop){art.setImageBitmap(original);showingCrop=false}
            else if(codes.size==1)showCrop(0,codes)
            else if(codes.size>1)ui.sheet("Choose the printed barcode",null,codes.indices.map{i->Ui.Item("Barcode "+(i+1)+" (top to bottom)"){showCrop(i,codes)}})
        }
        scanner.process(InputImage.fromBitmap(original,0)).addOnSuccessListener{ found->
            if(!dlg.isShowing)return@addOnSuccessListener
            codes=found.mapNotNull{it.boundingBox}.filter{it.width()>0 && it.height()>0}.sortedWith(compareBy({it.top},{it.left}))
            if(codes.size==1)showCrop(0,codes)
            if(codes.size>1)box.addView(text("Multiple codes found. Tap the image to choose one.",14f))
        }.addOnCompleteListener{scanner.close()}
    }
    private fun edit(c:Coupon,fresh:Boolean){
        val body=ui.column().apply{setPadding(dp(22),dp(4),dp(22),dp(8))};val scroll=ScrollView(this);scroll.addView(body)
        fun field(label:String,value:String):EditText{
            body.addView(text(label,14f))
            return ui.field(label,value,android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE).also{body.addView(it,ui.lp(bottom=4))}
        }
        val name=field("Coupon name (optional)",c.title);val terms=field("Terms as printed",c.terms)
        body.addView(button("Read visible terms from image"){
            val recognizer=com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(InputImage.fromBitmap(decode(db.image(c)),0)).addOnSuccessListener{ result->
                if(result.text.isNotBlank() && terms.text.isBlank())terms.setText(result.text.take(4000))
            }.addOnCompleteListener{recognizer.close()}
        })
        val store=field("Store (optional)",c.store)
        choices(body,store,intent.getStringArrayListExtra(STORE_OPTIONS),"Choose a saved store")
        val item=field("Grocery item (optional)",c.item)
        choices(body,item,intent.getStringArrayListExtra(ITEM_OPTIONS),"Choose a planned item")
        body.addView(text("Expires (optional)",14f))
        val expires=ui.dateField("Expires (optional)",c.expires);body.addView(expires,ui.lp(bottom=4))
        val link=field("Offer activation link (optional)",c.link)
        fun check(title:String,value:Boolean)=ui.check(title,value).also{body.addView(it)}
        val paper=check("Paper original required",c.paper)
        val active=check("I activated this in the store account",c.activated)
        body.addView(text(REMINDER,14f))
        var saved=false
        val b=AlertDialog.Builder(this).setTitle(if(fresh)"Save coupon" else "Edit coupon").setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Save",null)
        if(!fresh)b.setNeutralButton("Delete"){_,_->ui.confirm("Delete this coupon?","Its picture is deleted too.","Delete","Keep"){guard{db.delete(c);show()}}}
        val dlg=b.create()
        dlg.setCanceledOnTouchOutside(false)
        dlg.setOnDismissListener{if(fresh&&!saved)db.image(c).delete()}
        dlg.setOnShowListener{dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{guard{
            val date=expires.text.toString().trim()
            if(date.isNotEmpty())require(runCatching{LocalDate.parse(date)}.isSuccess){"Enter a date like 2027-01-31, or leave it blank."}
            val url=link.text.toString().trim()
            if(url.isNotEmpty())require(Uri.parse(url).scheme=="https" && !Uri.parse(url).host.isNullOrBlank()){"Use an https:// link, or leave it blank."}
            db.save(c.copy(title=name.text.toString().take(160),terms=terms.text.toString().take(4000),store=store.text.toString().take(200),item=item.text.toString().take(200),expires=date,link=url.take(2048),paper=paper.isChecked,activated=active.isChecked))
            saved=true;dlg.dismiss();show()
        }}}
        ui.dress(dlg).show()
    }
    private fun choices(body:LinearLayout,field:EditText,options:ArrayList<String>?,prompt:String){
        val values=options?.filter{it.isNotBlank()}?.distinct()?.take(200)?.toTypedArray() ?: return
        if(values.isNotEmpty())body.addView(button(prompt){ui.sheet(prompt,null,values.map{v->Ui.Item(v){field.setText(v)}})})
    }
    private fun cameraPermission(){
        if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)photo() else requestPermissions(arrayOf(Manifest.permission.CAMERA),42)
    }
    override fun onRequestPermissionsResult(request:Int,permissions:Array<String>,results:IntArray){
        super.onRequestPermissionsResult(request,permissions,results)
        if(request==42 && results.firstOrNull()==PackageManager.PERMISSION_GRANTED)guard{photo()}
    }
    private fun photo(){
        val token=++pageToken
        val preview=PreviewView(this)
        val capture=ImageCapture.Builder().build()
        root=base();setContentView(root);ShopLook.fitSystemBars(this);root.addView(ui.title("Photograph the whole coupon",22f),ui.lp(bottom=8))
        root.addView(preview,LinearLayout.LayoutParams(-1,0,1f))
        val shot=button("Take photo"){}
        shot.isEnabled=false
        root.addView(shot);root.addView(button("Cancel"){show()})
        val future=ProcessCameraProvider.getInstance(this)
        val executor=ContextCompat.getMainExecutor(this)
        future.addListener({
            if(token!=pageToken || isFinishing || isDestroyed)return@addListener
            guard{
                val provider=future.get();camera=provider;provider.unbindAll()
                val p=Preview.Builder().build();p.setSurfaceProvider(preview.surfaceProvider)
                provider.bindToLifecycle(this,CameraSelector.DEFAULT_BACK_CAMERA,p,capture)
                shot.isEnabled=true
                shot.setOnClickListener{guard{
                    shot.isEnabled=false
                    val f=File.createTempFile("coupon-", ".jpg",cacheDir)
                    capture.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(),executor,object:ImageCapture.OnImageSavedCallback{
                        override fun onError(e:ImageCaptureException){f.delete();shot.isEnabled=true;guard{error("Couldn’t take the photo. Try again or import an image.")}}
                        override fun onImageSaved(result:ImageCapture.OutputFileResults){
                            try{if(token==pageToken && !isFinishing && !isDestroyed)guard{show();addImage{out->f.inputStream().use{it.copyTo(out)}}}}finally{f.delete()}
                        }
                    })
                }}
            }
        },executor)
    }
}
