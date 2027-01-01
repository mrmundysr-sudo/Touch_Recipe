package com.mundymorning.touchrecipe.shop

import androidx.activity.ComponentActivity
import com.mundymorning.touchrecipe.R
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.view.MotionEvent
import android.net.Uri
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import com.mundymorning.touchrecipe.ui.components.withoutSecondTaps
import org.json.JSONObject

/** Untrusted HTTPS pages never get a native JS bridge or direct access to the list database. */
class ImportActivity : ComponentActivity() {
    override fun attachBaseContext(base:android.content.Context)=super.attachBaseContext(ShopLook.themed(base))
    internal var activeProductReview:AlertDialog?=null
        private set
    private lateinit var web: WebView
    private lateinit var address: EditText
    private lateinit var info: TextView
    private val virtual get() = intent.getBooleanExtra("virtual",false)
    private val selectedStore get() = intent.getStringExtra("storeId")
    private var loaded=false
    private var mode="browse"
    private var command=0
    private lateinit var ui: Ui
    private lateinit var boxButton: TextView
    private var markButton: TextView?=null
    private var generation=0
    private val selection by lazy { assets.open("recipe-livepage.js").bufferedReader().use { it.readText() } }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);window.withoutSecondTaps()
        ShopLook.onBack(this) { back() }
        ui=Ui(this)
        val box=ui.column()
        address=ui.field(if(virtual) "Paste a store website URL" else "Paste a recipe or grocery page URL",type=17).apply {
            setSingleLine(true);imeOptions=EditorInfo.IME_ACTION_GO;setSelectAllOnFocus(true)
            setOnEditorActionListener { _, id, _ -> if(id==EditorInfo.IME_ACTION_GO) { go();true } else false }
        }
        info=ui.text("",14f,ui.muted).apply {setPadding(ui.dp(16),ui.dp(7),ui.dp(16),ui.dp(8))}
        val top=ui.row().apply{setPadding(ui.dp(10),ui.dp(8),ui.dp(10),ui.dp(6))}
        top.addView(ui.icon(R.drawable.ic_left,"Back"){ back() })
        top.addView(address,ui.lp(0,-2,1f,left=8))
        top.addView(ui.button("Go") { go() },ui.lp(-2,-2,left=8))
        val tools=ui.row().apply{setPadding(ui.dp(7),0,ui.dp(7),0)}
        fun tool(button:TextView,width:Float=1f) {
            button.setPadding(ui.dp(6),ui.dp(8),ui.dp(6),ui.dp(8));button.textSize=15f
            tools.addView(button,ui.lp(0,-1,width,left=3,right=3))
        }
        boxButton=ui.button("Box text") { if(mode=="box") browse() else captureMode("box") }
        tool(boxButton)
        if(!virtual) {markButton=ui.button("Mark text") {if(mode=="mark") browse() else captureMode("mark")};tool(markButton!!)}
        tool(ui.button("Review item",true) { review() },1.25f)
        tool(ui.button("More") {
            ui.sheet("This page",web.url?.let{Uri.parse(it).host},listOf(
                Ui.Item("Undo selection","Take back the last box or mark",R.drawable.ic_undo){if(loaded) web.evaluateJavascript("window.__trLive?.undo()",null)},
                Ui.Item("Import a list of grocery lines","Several items at once, one on each line",R.drawable.ic_list){review(batchMode=true)},
                Ui.Item("Back to browsing",null,R.drawable.ic_check){browse()},
                Ui.Item("Reload page",null,R.drawable.ic_clock){web.reload()},
                Ui.Item("Open in phone browser",null,R.drawable.ic_share){openExternally()},
                Ui.Item("Close","Back to the shopping list",R.drawable.ic_close){finish()}))
        },0.8f)
        val progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=100;visibility=android.view.View.INVISIBLE;progressTintList=android.content.res.ColorStateList.valueOf(ui.main)}
        box.addView(top);box.addView(tools);box.addView(info);box.addView(progress,ui.lp(-1,ui.dp(3)))
        showMode("browse")
        web=WebView(this).apply {
            settings.javaScriptEnabled=true
            settings.allowFileAccess=false
            settings.allowContentAccess=false
            settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.javaScriptCanOpenWindowsAutomatically=false
            settings.setSupportMultipleWindows(false)
            // Retailer menu scripts can require storage. Do not add a JS bridge, relax mixed content,
            // or allow third-party cookies; these are still untrusted pages.
            settings.domStorageEnabled=true
            CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
            webChromeClient=object:android.webkit.WebChromeClient() {
                override fun onProgressChanged(v:WebView,p:Int) {
                    progress.progress=p;progress.visibility=if(p in 1..99) android.view.View.VISIBLE else android.view.View.INVISIBLE
                }
            }
            webViewClient=object:WebViewClient() {
                override fun shouldOverrideUrlLoading(v:WebView,req:WebResourceRequest):Boolean {
                    if(req.url.scheme=="https") return false
                    // Upgrade plain links rather than silently ignoring the tap; other schemes stay blocked.
                    if(req.url.scheme=="http" && req.isForMainFrame) v.loadUrl(req.url.buildUpon().scheme("https").build().toString())
                    return true
                }
                // A crashed page engine must not take the whole app down with it.
                override fun onRenderProcessGone(v:WebView,detail:android.webkit.RenderProcessGoneDetail):Boolean {
                    Toast.makeText(this@ImportActivity,"That page stopped working. Open it again, or use the phone browser.",Toast.LENGTH_LONG).show()
                    finish();return true
                }
                override fun onPageStarted(v:WebView,u:String?,icon:android.graphics.Bitmap?) {loaded=false;generation++;command++;showMode("browse")}
                override fun onPageFinished(v:WebView,u:String?) {
                    if(u?.startsWith("https://")!=true) return
                    address.setText(u)
                    // Ordinary pages get no Grocery Planner script until an explicit capture action.
                    loaded=true
                }
            }
        }
        web.setOnTouchListener { _, event ->
            if ((event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL) && mode=="box") {
                // Observe the one-shot state after WebView handles the touch. Never consume it.
                val pageTurn=generation
                val requested=command
                web.postDelayed({
                    if(!isFinishing && !isDestroyed && mode=="box" && pageTurn==generation && requested==command)
                        web.evaluateJavascript("window.__trLive?.mode ?? 'browse'") { raw ->
                            if(!isFinishing && !isDestroyed && pageTurn==generation && requested==command && raw=="\"browse\"")
                                showMode("browse")
                        }
                },85)
            }
            false
        }
        box.addView(web,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(box);ShopLook.fitSystemBars(this);box.isFocusableInTouchMode=true;box.requestFocus()
        if(savedInstanceState!=null) web.restoreState(savedInstanceState)
        else if(virtual) intent.getStringExtra("storeUrl")?.takeIf{it.isNotBlank()}?.let{address.setText(it);go()}
    }
    private fun showMode(next:String) {
        mode=next
        boxButton.text=if(next=="box") "Cancel Box" else "Box text"
        markButton?.text=if(next=="mark") "Done marking" else "Mark text"
        info.text=when(next) {
            "box" -> "Drag a box around text. One box, then back to browsing."
            "mark" -> "Swipe right to select text, left to deselect. Tap Done marking to browse."
            else -> if(virtual) "Browse normally. Select product text, then tap Review item."
                else "Browse normally. Use Box text, Mark text, or long press, then Review item."
        }
    }
    private fun browse() {
        command++
        if(loaded) web.evaluateJavascript("window.__trLive?.setMode('browse')",null)
        showMode("browse")
    }
    private fun captureMode(next:String) {
        if(!loaded) {info.text="Open a page first.";return}
        val pageTurn=generation
        val requested=++command
        web.evaluateJavascript("$selection\nwindow.__trLive?.setMode('$next', $virtual) ?? 'browse'") { raw ->
            if(!isFinishing && !isDestroyed && pageTurn==generation && requested==command) {
                showMode(if(raw=="\"$next\"") next else "browse")
                if(mode=="browse") info.text="No selectable page text. Try long press or enter it manually."
            }
        }
    }
    private fun openExternally() {
        val url=web.url?.let(Uri::parse)
        if(url==null || url.scheme!="https" || url.userInfo!=null) { info.text="Open a store page first.";return }
        browse()
        try {startActivity(Intent(Intent.ACTION_VIEW,url))}
        catch(_:android.content.ActivityNotFoundException) { info.text="No phone browser found." }
    }
    private fun go() {
        val raw=address.text.toString().trim()
        val full=when {
            raw.startsWith("http://",true) -> "https://"+raw.substring(7)
            "://" in raw -> raw
            else -> "https://$raw"
        }
        val url=Uri.parse(full)
        if(url.scheme!="https" || url.host?.contains('.')!=true || url.userInfo!=null) {
            address.error="Enter an HTTPS web address.";return
        }
        web.loadUrl(url.toString())
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(address.windowToken,0)
        address.clearFocus()
    }
    private fun back() {
        if(mode!="browse") browse() else if(web.canGoBack()) web.goBack() else finish()
    }
    private fun review(batchMode:Boolean=false) {
        val u=web.url
        if(!loaded) {if(!batchMode) product("",emptyList(),u) else batch("",u);return}
        val token=generation
        web.evaluateJavascript("""(() => {const c=window.__trLive?.result(); return JSON.stringify({ lines:(c?.lines??[]).slice(0,250), hints:(c?.priceHints??[]).slice(0,8), selection:String(window.getSelection?.()??'').slice(0,12000) });})()""") {raw ->
            if(token!=generation || isFinishing || isDestroyed || web.url!=u) return@evaluateJavascript
            val j=runCatching{JSONObject(org.json.JSONTokener(raw).nextValue() as String)}.getOrNull()
            val lines=j?.optJSONArray("lines")
            val boxed=(0 until (lines?.length()?:0)).mapNotNull {lines?.optJSONObject(it)?.optString("text")?.take(250)}.joinToString("\n")
            val labels=j?.optJSONArray("hints")
            val hints=(0 until (labels?.length()?:0)).mapNotNull{labels?.optString(it)?.take(105)}
            val text=boxed.ifBlank{j?.optString("selection").orEmpty()}
            browse()
            if(batchMode) batch(text,u) else product(text,hints,u)
        }
    }
    private fun batch(text:String,page:String?) {
        val edit=ui.field("One grocery per line",BrowserProductText.listLines(text).joinToString("\n"){it.original},
            android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply {maxLines=10;minLines=3;gravity=android.view.Gravity.TOP}
        val frame=FrameLayout(this).apply{setPadding(ui.dp(22),ui.dp(8),ui.dp(22),ui.dp(6));addView(edit)}
        val dialog=AlertDialog.Builder(this).setTitle("Add a grocery list")
            .setMessage("Review one ingredient or item per line. For a product and its price, use Review item instead.")
            .setView(frame).setNegativeButton("Cancel",null).setPositiveButton("Add & keep browsing",null).create()
        dialog.setOnShowListener {dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val textNow=edit.text.toString()
            val clean=BrowserProductText.listLines(textNow)
            val expected=textNow.split(Regex("[\n;]+")).count{it.isNotBlank()}
            if(expected !in 1..250 || textNow.length>30000 || clean.size!=expected){edit.error="Enter item names, not standalone prices or page labels.";return@setOnClickListener}
            val host=page?.let{Uri.parse(it).host}.orEmpty().take(70)
            runCatching {check(GrocerySession.open(this).add(clean,"Web · $host · ${System.currentTimeMillis()}"))}
                .onSuccess {dialog.dismiss();clearCapture("Added ${clean.size} grocery lines. Keep browsing.") }
                .onFailure {edit.error="Could not add the list. Please try again."}
        }}
        dialog.setCanceledOnTouchOutside(false)
        ui.dress(dialog).show()
    }
    private fun clearCapture(message:String) {
        if(loaded)web.evaluateJavascript("(function(){const tl=window.__trLive; if(tl) for(let n=Math.min(250,tl.actions?.length??0); n>0; --n) tl.undo(); window.getSelection?.()?.removeAllRanges();})()",null)
        info.text=message
    }
    private fun product(text:String,hints:List<String>,page:String?) {
        if(activeProductReview?.isShowing==true) return
        val core=GrocerySession.open(this)
        val planner=PlannerSession.open(this)
        val safeUrl=page?.takeIf{it.length<=2048&&it.startsWith("https://")&&Uri.parse(it).userInfo==null}
        val all=core.live().filterNot{it.checked}
        val quotes=planner.allQuotes()
        val rows=all.map {
            val branch=planner.store(it.storeId)?.name
            CaptureRow(it.key,it.label,if(branch.isNullOrBlank())it.label else it.label+" · "+branch,it.aisle,quotes[it.priceScope]?.browser?.packageSize,it.storeId)
        }
        val aisles=(Names.standardAisles+all.map{it.aisle}).distinct()
        activeProductReview=BrowserOfferReview.show(this,text,hints,safeUrl,rows,aisles,selectedStore) { draft ->
            val previous=draft.target?.let(core.state.lines::get)
            val store=selectedStore?:previous?.storeId
            val name=draft.name.ifBlank{previous?.label.orEmpty()}
            val unit=when(draft.basis) {
                OfferBasis.PACK->UnitSize.PACK; OfferBasis.OZ->UnitSize.OZ; OfferBasis.LB->UnitSize.LB
                OfferBasis.G->UnitSize.G; OfferBasis.EACH->UnitSize.EACH; OfferBasis.TOTAL->null
            }
            val basis=when(draft.basis) {
                OfferBasis.PACK->PriceBasis.PACKAGE; OfferBasis.TOTAL->PriceBasis.LINE; else->PriceBasis.UNIT
            }
            val amount=draft.desiredQuantity?:java.math.BigDecimal.ONE
            val host=safeUrl?.let{Uri.parse(it).host}.orEmpty().take(70)
            val original=listOfNotNull(name,draft.packageText).joinToString(", ")
            val key=draft.target?:core.addAllocation(Input(name,amount,unit?:UnitSize.EACH,original),store,null,draft.aisle,"Web · $host")
            require(key.isNotBlank()) {"Could not add that item."}
            try {
                check(planner.saveBrowserOffer(key,PlanOffer(name,draft.brand,draft.variant,draft.packageText,draft.cents,basis,draft.desiredQuantity,unit,store,draft.url,draft.capturedAt,draft.conditions))){"Could not save the price. Check the amount."}
            } catch(e:Exception) {
                if(draft.target==null)core.undo()
                throw e
            }
            if(previous!=null&&previous.aisle!=draft.aisle) core.move(setOf(key),draft.aisle)
            clearCapture("Saved to ${draft.aisle}. Keep browsing.")
        }
    }
    override fun onSaveInstanceState(out:Bundle) { super.onSaveInstanceState(out);web.saveState(out) }
    override fun onDestroy() {
        activeProductReview?.dismiss();activeProductReview=null
        if(::web.isInitialized) {web.stopLoading();(web.parent as? android.view.ViewGroup)?.removeView(web);web.destroy()}
        super.onDestroy()
    }
}
