package com.mundymorning.touchrecipe.shop

import com.mundymorning.touchrecipe.R
import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.math.BigDecimal

class ScanActivity : ComponentActivity() {
    override fun attachBaseContext(base:android.content.Context)=super.attachBaseContext(ShopLook.themed(base))
    private lateinit var preview:PreviewView
    private lateinit var status:TextView
    private lateinit var confirm:TextView
    private lateinit var ui:Ui
    private lateinit var torch:ImageView
    private var torchOn=false
    /** A recognised product that isn't on the list yet, offered as a one-tap add. */
    private var addCode:String?=null
    private lateinit var core:GroceryCore
    private val planner by lazy {PlannerSession.open(this)}
    private var controller:LifecycleCameraController?=null
        private var receiptRequested=false
    private var reviewing=false
    private var busy=false
    private var ready=false
    private var last=0L
    private var found:Pair<String,String?>?=null
    private val capture=ProductCapture()
    private var productLabel=""
    private var productSize=""
    private var recentKnown:String?=null
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val scanner by lazy { BarcodeScanning.getClient(BarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_UPC_A,Barcode.FORMAT_EAN_8,Barcode.FORMAT_EAN_13,Barcode.FORMAT_ITF).build()) }
    private val receipt by lazy {intent.getBooleanExtra("receipt",false)}
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        core=try{GrocerySession.open(this)}catch(e:Exception){finish();return}
        ui=Ui(this)
        val base=ui.column().apply {setBackgroundColor(ui.paper)}
        val top=ui.row().apply {setBackgroundColor(ui.dark);setPadding(ui.dp(20),ui.dp(8),ui.dp(10),ui.dp(8))}
        top.addView(ui.text(if(receipt) "Receipt" else "Scan & check off",22f,ui.onDark,true),ui.lp(0,-2,1f))
        torch=ui.icon(R.drawable.ic_torch,"Flashlight",ui.onDark) {toggleTorch()}.apply{visibility=View.GONE}
        top.addView(torch)
        top.addView(ui.icon(R.drawable.ic_close,"Done",ui.onDark) {finish()})
        status=ui.text(if(receipt) "Fill the frame with the prices, then tap Read receipt. No photo is saved."
            else "Aim at a package barcode. For new products, show the label to get a suggestion.",16f).apply {
            setPadding(ui.dp(20),ui.dp(14),ui.dp(20),ui.dp(14));accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        preview=PreviewView(this).apply {scaleType=PreviewView.ScaleType.FILL_CENTER;implementationMode=PreviewView.ImplementationMode.COMPATIBLE}
        val frame=android.widget.FrameLayout(this).apply {setBackgroundColor(0xff000000.toInt());clipChildren=true}
        frame.addView(preview,android.widget.FrameLayout.LayoutParams(-1,-1))
        frame.addView(View(this).apply {background=ui.shape(0,18).apply{setStroke(ui.dp(3),0xccffffff.toInt())}},
            android.widget.FrameLayout.LayoutParams(ui.dp(280),ui.dp(if(receipt) 300 else 170),Gravity.CENTER))
        confirm=ui.text(if(receipt) "Read receipt" else "Choose item",16f,ui.onGreen,true).apply {
            gravity=Gravity.CENTER;minHeight=ui.dp(54);isFocusable=true;background=ui.ripple(ui.green,27)
            setPadding(ui.dp(16),ui.dp(8),ui.dp(16),ui.dp(8));maxLines=2
            setOnClickListener {
                if(receipt) {receiptRequested=true;status.text="Reading the next camera frame…"}
                else if(capture.pending!=null) reviewProduct()
                else if(addCode!=null) addKnown()
                else if(found!=null && !capture.blocked) {val (k,c)=found!!;doStrike(k,c)}
                else listPicker()
            }
        }
        val controls=ui.column().apply {setPadding(ui.dp(16),ui.dp(12),ui.dp(16),ui.dp(12));setBackgroundColor(ui.bar)}
        controls.addView(confirm,ui.lp())
        val more=ui.row();controls.addView(more,ui.lp(top=10))
        if(receipt) more.addView(ui.button("Enter purchase manually") {showReceipt(listOf(ReceiptLine("",0L,null)))},ui.lp(0,-2,1f))
        else {
            more.addView(ui.button("Skip") {
                capture.skip();addCode=null;found=null;productLabel="";productSize="";confirm.text="Choose item";status.text="Skipped. Tap Next product to resume scanning."
            },ui.lp(0,-2,1f))
            more.addView(ui.button("Next product") {
                capture.next();addCode=null;found=null;productLabel="";productSize="";recentKnown=null;confirm.text="Choose item";status.text="Aim at the next product’s barcode."
            },ui.lp(0,-2,1f,left=10))
        }
        controls.addView(ui.text("Camera processing stays on this phone.",12f,ui.muted).apply{gravity=Gravity.CENTER},ui.lp(top=8))
        base.addView(top);base.addView(status);base.addView(frame,ui.lp(-1,0,1f));base.addView(controls)
        setContentView(base);ShopLook.fitSystemBars(this)
        if(!receipt && savedInstanceState!=null){
            capture.restore(savedInstanceState.getString("pending_gtin"),savedInstanceState.getBoolean("pending_blocked"))
            if(capture.pending!=null){
                confirm.text="Review product"
                status.text=if(capture.blocked)"Review the original barcode or tap Next product." else "Turn the product to show its name."
            } else if(capture.blocked) status.text="Tap Next product to resume."
        }
        if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) startCamera()
        else requestPermissions(arrayOf(Manifest.permission.CAMERA),63)
    }
    override fun onSaveInstanceState(outState:Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("pending_gtin",capture.pending)
        outState.putBoolean("pending_blocked",capture.blocked)
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==63 && grantResults.firstOrNull()==PackageManager.PERMISSION_GRANTED) startCamera()
        else if(requestCode==63) {
            status.text="Camera permission is off. You can still edit and check off groceries by hand."
            confirm.isEnabled=!receipt
        }
    }
    @androidx.annotation.OptIn(markerClass=[androidx.camera.core.ExperimentalGetImage::class])
    private fun startCamera() {
        try {
            controller=LifecycleCameraController(this).apply {
                cameraSelector=CameraSelector.DEFAULT_BACK_CAMERA
                setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                setImageAnalysisAnalyzer(androidx.core.content.ContextCompat.getMainExecutor(this@ScanActivity),::analyze)
                bindToLifecycle(this@ScanActivity)
            }
            preview.controller=controller;ready=true
            controller?.initializationFuture?.addListener({
                if(!isFinishing && controller?.cameraInfo?.hasFlashUnit()==true) torch.visibility=View.VISIBLE
            },androidx.core.content.ContextCompat.getMainExecutor(this@ScanActivity))
        } catch(e:Exception) { status.text="No compatible rear camera is available on this device.";confirm.isEnabled=!receipt }
    }
    private fun toggleTorch() {
        torchOn=!torchOn
        controller?.enableTorch(torchOn)
        torch.background=ui.ripple(if(torchOn) 0x66ffffff else 0,24)
        torch.contentDescription=if(torchOn) "Flashlight on" else "Flashlight off"
    }
    private fun addKnown() {
        val code=addCode ?: return
        val product=planner.productForCode(code) ?: return
        try {
            val name=product.name
            core.add(listOf(Input(name,BigDecimal.ONE,UnitSize.EACH,name)),"Scan · "+System.currentTimeMillis())
            core.live().firstOrNull{!it.checked && Names.key(it.label)==Names.key(name)}?.let{core.assign(it.key,it.storeId,product.id)}
            status.text="Added $name to your list"
            status.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        } catch(e:Exception) { status.text="Couldn’t add that product." }
        addCode=null;confirm.text="Choose item"
    }
    @androidx.camera.core.ExperimentalGetImage
    private fun analyze(frame:ImageProxy) {
        val now=SystemClock.elapsedRealtime()
        if(!ready || busy || reviewing || isFinishing || (receipt && !receiptRequested) || now-last<350) {frame.close();return}
        val image=frame.image ?: run {frame.close();return}
        val input=InputImage.fromMediaImage(image,frame.imageInfo.rotationDegrees)
        last=now;busy=true
        if(receipt) {
            receiptRequested=false
            recognizer.process(input).addOnSuccessListener(this) { result ->
                if(!isFinishing) showReceipt(Smart.receiptLines(result.text))
            }.addOnFailureListener(this) {status.text="Couldn’t read that frame. Try again."}
                .addOnCompleteListener {finishFrame(frame)}
            return
        }
        val gen=capture.generation
        scanner.process(input).addOnCompleteListener { task ->
            if(!ready || isFinishing || capture.generation!=gen) {finishFrame(frame);return@addOnCompleteListener}
            val codes=if(task.isSuccessful) task.result.mapNotNull { Smart.productCode(it.rawValue) }.distinct() else emptyList()
            val code=codes.singleOrNull()
            if(capture.blocked) {finishFrame(frame);return@addOnCompleteListener}
            if(codes.size>1){
                if(capture.pending!=null) codes.firstOrNull{it!=capture.pending}?.let(capture::observe)
                productLabel="";productSize="";found=null
                status.text="More than one barcode is visible. Show just one product or tap Next product."
                finishFrame(frame);return@addOnCompleteListener
            }
            if(code!=null) {
                if(capture.pending!=null && capture.pending!=code) {
                    capture.observe(code);found=null;productLabel=""
                    confirm.text="Review original code"
                    status.text="Another barcode appeared. Tap Next product to start over, or manually review the original code."
                    finishFrame(frame);return@addOnCompleteListener
                }
                val key=knownIngredient(code)
                if(key!=null || knownProduct(code)) {
                    if(recentKnown!=code) {
                        recentKnown=code;addCode=null
                        val row=key?.let{core.state.lines[it]}
                        if(row!=null && !row.checked && !row.trashed) doStrike(row.key,null)
                        else if(row?.checked==true && !row.trashed) status.text="Already checked: ${row.label}"
                        else {
                            val product=planner.productForCode(code)
                            status.text="Known product. It isn’t on your list."
                            if(product!=null) {addCode=code;confirm.text="Add "+product.name+" to list"}
                        }
                    }
                    finishFrame(frame);return@addOnCompleteListener
                }
                val was=capture.pending
                capture.observe(code)
                if(was==null) {
                    found=null;productLabel="";addCode=null
                    status.text="Turn the product to show its name."
                    status.announceForAccessibility(status.text)
                    confirm.text="Review product"
                }
                // The package back often contains other brands and terms; wait for the front.
                finishFrame(frame);return@addOnCompleteListener
            }
            val pendingCode=capture.pending
            recognizer.process(input).addOnSuccessListener(this) { result ->
                if(!ready || isFinishing || reviewing || capture.blocked || capture.generation!=gen || pendingCode!=capture.pending) return@addOnSuccessListener
                val pending=core.live().filterNot {it.checked || it.allHave()}.groupBy {it.ingredientKey}
                val key=Smart.labelCandidate(result.text,pending.keys)?.let {pending[it]?.singleOrNull()?.key}
                if(pendingCode!=null) {
                    val text=result.text.lineSequence().map(String::trim).firstOrNull {line->line.length in 3..80 && line.any(Char::isLetter)}
                    if(text!=null) {
                        productLabel=text
                        productSize=readPackageSize(result.text).orEmpty()
                        found=key?.let{it to pendingCode}
                        confirm.text="Review product"
                        status.text="Label suggestion: "+text+". Review or correct it."
                    }
                } else if(key!=null) {
                    found=key to null
                    confirm.text="✓  ${core.state.lines[key]?.label ?: key}"
                    status.text="Label match. Tap to confirm; no barcode was read."
                }
            }.addOnCompleteListener { finishFrame(frame) }
        }
    }
    private fun finishFrame(frame:ImageProxy) {frame.close();busy=false}
    private fun doStrike(key:String,code:String?) {
        try {
            if(core.scan(key,code,System.currentTimeMillis())) {
                status.text="✓  ${core.state.lines[key]?.label ?: key} checked off"
                status.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                runCatching{android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION,60).let{t->
                    t.startTone(android.media.ToneGenerator.TONE_PROP_BEEP,120);status.postDelayed({t.release()},250)}}
            } else status.text="No change. Check that the item and barcode match."
        } catch(e:Exception) {status.text="Couldn’t save the checkoff."}
        found=null;confirm.text="Choose item"
    }
    private fun listPicker() {
        val candidates=core.live().filterNot {it.checked || it.allHave()}
        if(candidates.isEmpty()) {status.text="There are no unstruck groceries to match.";return}
        reviewing=true
        AlertDialog.Builder(this).setTitle("Check off an item")
            .setItems(candidates.map {it.label}.toTypedArray()) {_,i->doStrike(candidates[i].key,null)}
            .setNegativeButton("Cancel",null).create().apply {setOnDismissListener {reviewing=false};show()}
    }
    private fun knownProduct(code:String)=planner.productForCode(code)?.code==code || core.state.codes.containsKey(code)
    private fun knownIngredient(code:String):String? {
        val product=planner.productForCode(code)?.takeIf{it.code==code}
        val key=product?.ingredientKey ?: core.state.codes[code]?.key ?: return null
        val candidates=core.live().filter{!it.allHave() && it.ingredientKey==key}
        return candidates.filter{product!=null && it.productId==product.id}.singleOrNull()?.key
            ?: candidates.singleOrNull{it.productId==null}?.key
    }
    private fun field(hintText:String, initial:String="", number:Boolean=false)=ui.field(hintText,initial,
        if(number) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).apply{
        layoutParams=ui.lp(top=8);setSingleLine(true)
    }
    private fun spinner(options:List<String>)=Spinner(this).apply {
        adapter=ArrayAdapter(this@ScanActivity,android.R.layout.simple_spinner_dropdown_item,options)
        minimumHeight=(48*resources.displayMetrics.density).toInt()
    }
    private fun column()=LinearLayout(this).apply {
        orientation=LinearLayout.VERTICAL;setPadding(20,8,20,8)
    }
    private fun scroll(box:LinearLayout)=ScrollView(this).apply{addView(box)}
    private fun reviewProduct(){
        val code=capture.pending ?: return
        val groceries=core.live().filterNot{it.checked || it.allHave()}
        val panel=column()
        val item=spinner(listOf("Save product only (not on this plan)")+groceries.map {it.label})
        item.setSelection((groceries.indexOfFirst{it.key==found?.first}+1))
        panel.addView(item)
        val name=field("Product name",productLabel)
        val brand=field("Brand (optional)")
        val size=field("Package size (check suggestion)",productSize)
        val variant=field("Flavor or variant (optional)")
        listOf(name,brand,size,variant).forEach {panel.addView(it)}
        reviewing=true
        val dialog=AlertDialog.Builder(this).setTitle("Review product")
            .setMessage("Barcode: "+code+". Confirm the label or type it yourself. This does not save a price.")
            .setView(scroll(panel)).setPositiveButton("Confirm",null).setNegativeButton("Cancel"){_,_->capture.skip();found=null;productLabel="";productSize="";confirm.text="Choose item";status.text="Identification canceled. Tap Next product to resume."}
            .create()
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener {capture.skip();found=null;productLabel="";productSize="";confirm.text="Choose item";status.text="Identification canceled. Tap Next product to resume."}
        dialog.setOnDismissListener {reviewing=false}
        dialog.setOnShowListener {dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val row=groceries.getOrNull(item.selectedItemPosition-1)
            val display=name.text.toString().trim().ifBlank {row?.label.orEmpty()}.take(100)
            if(display.isEmpty()){name.error="Enter a product name or choose a grocery";return@setOnClickListener}
            try{
                planner.identifyProduct(code,display,optional(brand),optional(size),optional(variant),row?.ingredientKey)
                if(row!=null) doStrike(row.key,null) else status.text="Product saved for future trips."
                capture.next();recentKnown=code;found=null;productLabel="";productSize="";confirm.text="Choose item"
                dialog.dismiss()
            }catch(e:Exception){name.error="Could not save product"}
        }}
        dialog.show()
    }
    private fun optional(field:EditText)=field.text.toString().trim().take(100).ifBlank{null}
    private fun dollar(cents:Long)=BigDecimal.valueOf(cents,2).toPlainString()
    private fun cents(text:String):Long?=runCatching {
        val p=text.trim().removePrefix("$").toBigDecimal()
        require(p>=BigDecimal.ZERO && p<=BigDecimal("100000"))
        p.movePointRight(2).longValueExact()
    }.getOrNull()
    private data class Candidate(val scan:ReceiptLine,val picker:Spinner,val name:EditText,val price:EditText,
        val qty:EditText,val unit:Spinner,val brand:EditText,val size:EditText,val itemId:EditText,val discount:EditText,val useCode:CheckBox,val usePlannedProduct:CheckBox)
    private fun showReceipt(parsed:List<ReceiptLine>) {
        val groceries=core.live().filterNot {it.allHave()}
        if(parsed.isEmpty()) {
            status.text="No item-and-price lines read. Try a closer view, or enter a purchase manually."
            return
        }
        reviewing=true
        val container=column()
        val savedStores=planner.stores()
        val branch=spinner(listOf("Store branch (optional)")+savedStores.map {listOf(it.name,it.address).filter{v->!v.isNullOrBlank()}.joinToString(" · ")})
        val storeName=field("Other store name (optional)")
        val purchaseDate=ui.dateField("Purchase date (optional)").apply{layoutParams=ui.lp(top=8)}
        container.addView(branch);container.addView(storeName);container.addView(purchaseDate)
        val units=listOf(UnitSize.EACH,UnitSize.OZ,UnitSize.LB,UnitSize.G,UnitSize.CUP,UnitSize.PACK)
        val options=listOf("Skip this line","Save as an off-list purchase")+groceries.map {(if(it.checked) "✓ " else "")+it.label}
        val candidates=parsed.map { rec ->
            container.addView(TextView(this).apply {text=rec.name.ifEmpty{"Purchase details"};textSize=18f;setPadding(0,24,0,4)})
            val selector=spinner(options)
            val confirmedKey=rec.code?.let(::knownIngredient)
            val match=groceries.indexOfFirst { it.key==confirmedKey }
            selector.setSelection(if(match>=0)match+2 else if(rec.name.isBlank())1 else 0)
            val name=field("Product or receipt description",rec.name)
            val price=field("Actual paid line price",if(rec.name.isBlank()) "" else dollar(rec.cents),true)
            val qty=field("Purchased quantity (optional)","",true)
            val unit=spinner(listOf("Unit unknown")+units.map {it.label})
            val extra=column().apply{visibility=View.GONE;setPadding(0,0,0,0)}
            val brand=field("Brand (optional)")
            val size=field("Package size (optional)")
            val itemId=field("Store item number (not a UPC)")
            val discount=field("Identified discount (optional)","",true)
            val useCode=CheckBox(this).apply {
                text="Confirm UPC / GTIN: "+rec.code.orEmpty()
                isChecked=false
            }
            if(rec.code!=null)extra.addView(useCode)
            val usePlannedProduct=CheckBox(this).apply {text="This is the exact product selected on the plan"}
            extra.addView(usePlannedProduct)
            listOf(brand,size,itemId,discount).forEach{extra.addView(it)}
            listOf(selector,name,price,qty,unit).forEach{container.addView(it)}
            container.addView(ui.button("Optional product details"){extra.visibility=if(extra.visibility==View.VISIBLE)View.GONE else View.VISIBLE},ui.lp(top=8))
            container.addView(extra)
            Candidate(rec,selector,name,price,qty,unit,brand,size,itemId,discount,useCode,usePlannedProduct)
        }
        val dialog=AlertDialog.Builder(this).setTitle("Review actual purchases")
            .setMessage("Correct prices and choose what to save. Unknown quantity and store are fine. Only matched groceries are checked off. No receipt photo is saved.")
            .setView(scroll(container)).setPositiveButton("Save receipt",null).setNegativeButton("Cancel",null).create()
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnDismissListener {reviewing=false}
        dialog.setOnShowListener {dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val saved=savedStores.getOrNull(branch.selectedItemPosition-1)
            val store=saved?.name ?: optional(storeName)
            val date=optional(purchaseDate)?.let {raw->
                runCatching {java.time.LocalDate.parse(raw).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()}.getOrElse {
                    purchaseDate.error="Use YYYY-MM-DD or leave blank";return@setOnClickListener
                }
            }
            val matched=mutableListOf<PurchaseEntry>()
            for(c in candidates) {
                val j=c.picker.selectedItemPosition
                if(j==0) continue
                val row=groceries.getOrNull(j-2)
                val price=cents(c.price.text.toString())
                if(price==null){c.price.error="Enter a price in dollars and cents";return@setOnClickListener}
                val name=optional(c.name)
                if(name==null){c.name.error="Enter a description";return@setOnClickListener}
                val qtyText=optional(c.qty)
                val qty=qtyText?.toBigDecimalOrNull()
                if(qtyText!=null && (qty==null || qty<=BigDecimal.ZERO || qty>BigDecimal("1000000"))) {
                    c.qty.error="Enter a positive quantity or leave blank";return@setOnClickListener
                }
                val dealText=optional(c.discount)
                val deal=dealText?.let(::cents)
                if(dealText!=null && deal==null){c.discount.error="Enter a discount or leave blank";return@setOnClickListener}
                val code=c.scan.code?.takeIf{c.useCode.isChecked}
                val product=code?.let{planner.productForCode(it)}
                    ?: if(code==null && c.usePlannedProduct.isChecked)row?.productId?.let{planner.product(it)} else null
                matched+=PurchaseEntry(name=name,ingredientKey=row?.ingredientKey,code=code,productId=product?.id ?: code?.let{"gtin:"+it},
                    brand=optional(c.brand),size=optional(c.size),quantity=qty,unit=units.getOrNull(c.unit.selectedItemPosition-1),
                    cents=price,discountCents=deal,storeItemId=optional(c.itemId),lineKey=row?.key)
            }
            if(matched.isEmpty()) {dialog.setTitle("Choose at least one purchase to save");return@setOnClickListener}
            try {
                val fingerprint=receiptCaptureFingerprint(parsed,store,date,matched.map{it.name to it.cents})
                if(planner.recordReceipt(fingerprint,store,date,matched,saved?.id)) {
                    matched.filter{it.code!=null}.forEach { purchase ->
                        val code=purchase.code!!
                        val old=planner.productForCode(code)
                        runCatching{planner.identifyProduct(code,old?.name ?: purchase.name,
                            old?.brand ?: purchase.brand,old?.size ?: purchase.size,old?.variant,
                            old?.ingredientKey ?: purchase.ingredientKey)}
                    }
                    matched.mapNotNull{it.lineKey}.distinct().forEach{core.scan(it,null,System.currentTimeMillis())}
                    status.text="Saved ${matched.size} purchases · ${Smart.money(matched.sumOf {it.cents})} paid"
                    dialog.dismiss()
                } else dialog.setTitle("This receipt is already saved")
            } catch(e:Exception) {dialog.setTitle("Couldn’t save this receipt")}
        }}
        dialog.show()
    }
    override fun onDestroy() {
        ready=false
        controller?.clearImageAnalysisAnalyzer();controller?.unbind();preview.controller=null
        if(controller!=null) {scanner.close();recognizer.close()}
        super.onDestroy()
    }
}
