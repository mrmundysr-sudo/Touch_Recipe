package com.mundymorning.touchrecipe.shop

import com.mundymorning.touchrecipe.MainActivity
import com.mundymorning.touchrecipe.R
import com.mundymorning.touchrecipe.TouchRecipeApplication
import com.mundymorning.touchrecipe.core.planner.Planner
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val MIC=32
private const val BACKUP=33
private const val RESTORE=34

class ShoppingActivity : Activity() {
    private val scope=MainScope()
    private val app get()=application as TouchRecipeApplication
    override fun attachBaseContext(base:Context)=super.attachBaseContext(ShopLook.themed(base))
    private lateinit var ui:Ui
    private lateinit var core: GroceryCore
    private lateinit var planner:PlannerRepo
    private lateinit var planning:PlannerDialogs
    private var rowPrices=emptyMap<String,LinePrice>()
    private var savedStores=emptyList<ShopStore>()
    private var savedProducts=emptyList<Product>()
    private var speech: android.speech.SpeechRecognizer?=null
    private lateinit var root: LinearLayout
    private lateinit var summary: LinearLayout
    private lateinit var header: View
    private lateinit var headline: TextView
    private lateinit var moneyLine: TextView
    private lateinit var progress: ProgressBar
    private lateinit var rows: LinearLayout
    private lateinit var list: BoxList
    private lateinit var rail: LinearLayout
    private lateinit var category: TextView
    private lateinit var undo: ImageView
    private lateinit var entry: EditText
    private lateinit var suggestionScroll: HorizontalScrollView
    private lateinit var suggestions: LinearLayout
    private lateinit var navigation: LinearLayout
    private var keyboardOpen=false
    private val selected=linkedSetOf<String>()
    private val rowViews=linkedMapOf<String,View>()
    private val actions=listOf("Check off","Move aisle","Mark staple","Last bought","Remove staple","Trash","Mark Have","Need again")
    private var action=0
    private val prefs get()=getSharedPreferences("shopping",MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui=Ui(this)
        app.container.shoppingOpen=true
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        try { core=GrocerySession.open(this) } catch(e:Exception) {
            setContentView(ui.text("Grocery couldn’t open your saved list. No data was reset.",18f).apply{setPadding(ui.dp(24),ui.dp(48),ui.dp(24),0)})
            return
        }
        planner=PlannerSession.open(this)
        planning=PlannerDialogs(this,core,planner,{render()},::say)
        savedInstanceState?.let {
            selected.addAll(it.getStringArrayList("selected").orEmpty())
            action=it.getInt("action").coerceIn(actions.indices)
        }
        build()
        ShopLook.fitSystemBars(this)
        savedInstanceState?.getString("draft")?.let { entry.setText(it) }
        render(false)
        // A weekly list made with an earlier version moves over the first time the list is opened.
        scope.launch { try { app.container.migrateEarlierList();render() } catch(e:Exception) { say("Couldn’t bring over your earlier list. It’s still saved.") } }
    }
    override fun onSaveInstanceState(outState:Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList("selected",ArrayList(selected))
        outState.putInt("action",action)
        if(::entry.isInitialized) outState.putString("draft",entry.text.toString())
    }
    @Deprecated("Activity result compatibility")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(resultCode!=RESULT_OK || data==null) return
        when(requestCode) {
            BACKUP -> data.data?.let(::writeBackup)
            RESTORE -> data.data?.let(::readBackup)
        }
    }
    override fun onResume() {
        super.onResume()
        if(::list.isInitialized) { keepAwake();render() }
    }
    override fun onDestroy() {
        speech?.destroy()
        scope.cancel()
        super.onDestroy()
    }
    private fun keepAwake() {
        if(prefs.getBoolean("keep_awake",false)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ---- Layout -----------------------------------------------------------------------------

    private fun build() {
        root=ui.column().apply { setBackgroundColor(ui.paper); isFocusableInTouchMode=true }
        setContentView(root)

        val night=ShopLook.night(this)
        root.setBackgroundColor(getColor(R.color.wood))
        buildHeader(night)

        list=BoxList(this).apply {isFillViewport=true;isVerticalScrollBarEnabled=false;clipToPadding=false}
        rows=ui.column().apply {setPadding(ui.dp(4),ui.dp(6),ui.dp(12),ui.dp(16))}
        list.addView(rows,FrameLayout.LayoutParams(-1,-2))
        // The open parchment of the grocery page sits behind the list.
        val sheet=FrameLayout(this)
        val parchment=if(night)null else ShopLook.art(this,14,437,826,1716)
        sheet.background=parchment?.let{ShopLook.Fill(it,false)} ?: ui.shape(ui.paper,18)
        sheet.clipToOutline=true
        sheet.addView(list,FrameLayout.LayoutParams(-1,-1))
        root.addView(sheet,LinearLayout.LayoutParams(-1,0,1f).apply{setMargins(ui.dp(5),ui.dp(3),ui.dp(5),ui.dp(5))})

        rail=ui.row().apply {setBackgroundColor(ui.soft);setPadding(ui.dp(4),ui.dp(6),ui.dp(4),ui.dp(6))}
        root.addView(rail)
        rail.addView(ui.icon(R.drawable.ic_left,"Previous action"){ flip(-1) })
        category=ui.button("",true) { applyAction() };rail.addView(category,ui.lp(0,-2,1f))
        gesture(category,follow=false) { dx -> flip(if(dx<0) 1 else -1) }
        rail.addView(ui.icon(R.drawable.ic_right,"Next action"){ flip(1) })
        rail.addView(ui.icon(R.drawable.ic_trash,"Delete selected",ui.danger){
            val keys=selected.toSet();selected.clear()
            mutate("Moved ${keys.size} to trash"){ core.trash(keys) }
        })
        rail.addView(ui.icon(R.drawable.ic_close,"Clear selection"){ selected.clear();render() })

        suggestionScroll=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;clipToPadding=false}
        suggestions=ui.row().apply{setPadding(ui.dp(12),ui.dp(6),ui.dp(12),0)}
        suggestionScroll.addView(suggestions)
        val dock=ui.column().apply{setBackgroundColor(ui.bar);elevation=ui.dp(10).toFloat()}
        root.addView(dock)
        dock.addView(suggestionScroll)

        val composer=ui.row().apply{setPadding(ui.dp(12),ui.dp(8),ui.dp(12),ui.dp(8))}
        dock.addView(composer)
        entry=ui.field("Add milk, eggs, 2 lbs chicken…").apply {
            setSingleLine(true);imeOptions=EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background=ui.shape(ui.paper,24,ui.line);setPadding(ui.dp(18),ui.dp(10),ui.dp(18),ui.dp(10))
            contentDescription="Add groceries"
            setOnEditorActionListener { _, id, _ -> if(id==EditorInfo.IME_ACTION_DONE) { if(text.isBlank()) closeKeyboard() else quickAdd();true } else false }
            addTextChangedListener(object:TextWatcher {
                override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int) {}
                override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int) {}
                override fun afterTextChanged(s:Editable?) { showSuggestions() }
            })
            setOnFocusChangeListener { _,_ -> showSuggestions() }
        }
        composer.addView(entry,ui.lp(0,-2,1f))
        composer.addView(ui.icon(R.drawable.ic_mic,"Voice",ui.green){ startVoice() },ui.lp(-2,-2,left=4))
        composer.addView(ui.icon(R.drawable.ic_add,"Add",ui.onGreen,ui.green){ quickAdd() },ui.lp(-2,-2,left=4))

        navigation=ui.row().apply{setPadding(ui.dp(4),0,ui.dp(4),ui.dp(2))}
        dock.addView(navigation)
        fun nav(icon:Int,caption:String,run:()->kotlin.Unit)=navigation.addView(ui.navItem(icon,caption,run),ui.lp(0,-2,1f))
        nav(R.drawable.ic_scan,"Scan"){ openScan(false) }
        nav(R.drawable.ic_receipt,"Receipt"){ openScan(true) }
        nav(R.drawable.ic_store,"Stores"){ storesMenu() }
        nav(R.drawable.ic_coupon,"Coupons"){ openCoupons() }
        nav(R.drawable.ic_list,"Paste list"){ paste() }

        // Give the list the room back while typing.
        root.viewTreeObserver.addOnGlobalLayoutListener {
            val visible=Rect();root.getWindowVisibleDisplayFrame(visible)
            val open=root.rootView.height-visible.bottom>root.rootView.height*0.18f
            if(open!=keyboardOpen) {
                keyboardOpen=open
                navigation.visibility=if(open) View.GONE else View.VISIBLE
                header.visibility=if(open) View.GONE else View.VISIBLE
                if(!open) entry.clearFocus()
                showSuggestions()
            }
        }
        root.requestFocus()
        keepAwake()
    }

    private fun buildHeader(night:Boolean) {
        val stage=ShopLook.Stage(this,841,410)
        header=stage
        root.addView(stage,LinearLayout.LayoutParams(-1,-2))
        ShopLook.art(this,0,0,841,410)?.let{stage.background=ShopLook.Fill(it,night)} ?: stage.setBackgroundColor(ui.dark)
        // The back arrow and the week box are painted in the artwork; the controls sit on top of them.
        stage.place(View(this).apply {
            contentDescription="Back to Touch Recipe";isFocusable=true;background=ui.ripple(0,40)
            setOnClickListener{leave()}
        },20,8,130,118)
        val cream=0xF2FDF8EC.toInt();val forest=0xFF1F4D3A.toInt()
        fun round(icon:Int,label:String,x:Int,run:()->kotlin.Unit)=ui.icon(icon,label,forest,cream,run).also{
            it.minimumWidth=0;it.minimumHeight=0;stage.place(it,x,16,x+100,116)
        }
        undo=round(R.drawable.ic_undo,"Undo",500){ undoLast() }
        round(R.drawable.ic_share,"Share list",612){ shareList() }
        round(R.drawable.ic_more,"More options",724){ mainMenu() }
        stage.place(View(this).apply {
            contentDescription="Add this week's planned meals";isFocusable=true;background=ui.ripple(0,12)
            setOnClickListener{addPlannedMeals()}
        },294,298,352,366)

        summary=ui.row().apply {
            gravity=Gravity.CENTER;isFocusable=true;background=ui.ripple(0,10)
            setOnClickListener { spendingMenu() }
        }
        headline=ui.text("",14f,0xFF2A2118.toInt(),true).apply {
            gravity=Gravity.CENTER;maxLines=1
            setAutoSizeTextTypeUniformWithConfiguration(8,15,1,android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        summary.addView(headline,LinearLayout.LayoutParams(-1,-1))
        stage.place(summary,46,303,293,361)
        progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
            max=1000
            progressTintList=ColorStateList.valueOf(forest)
            progressBackgroundTintList=ColorStateList.valueOf(0x66FDF8EC)
        }
        stage.place(progress,46,362,350,374)
        moneyLine=ui.text("",12f,0xFF2A2118.toInt(),true).apply {
            gravity=Gravity.CENTER;maxLines=1;background=ui.shape(cream,10)
            setAutoSizeTextTypeUniformWithConfiguration(7,13,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            setOnClickListener { spendingMenu() }
        }
        stage.place(moneyLine,46,374,500,410)
    }

    // ---- Touch Recipe -----------------------------------------------------------------------

    private fun leave() { app.container.shoppingOpen=false;finish() }
    @Deprecated("Deprecated in Java") override fun onBackPressed() {
        if(selected.isNotEmpty()) { selected.clear();render() } else leave()
    }
    /** Returns to a recipe screen. */
    private fun openRecipeApp(route:String) {
        app.container.shoppingOpen=false
        startActivity(Intent(this,MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE,route)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
    private fun addPlannedMeals() {
        val c=app.container
        val week=c.selectedWeek.value
        val range=Planner.rangeLabel(week)
        scope.launch {
            val meals=try { c.plannedMeals(week) } catch(e:Exception) { say("Couldn’t read the meal plan.");return@launch }
            if(meals.isEmpty()) {
                ui.sheet("No meals planned",range,listOf(Ui.Item("Open Meal Planner","Choose what to cook, then come back",R.drawable.ic_list){openRecipeApp("planner")}))
                return@launch
            }
            try {
                val r=RecipeShopping.syncWeek(core,week,meals)
                render()
                val parts=listOfNotNull(if(r.added>0)"${r.added} added" else null,if(r.removed>0)"${r.removed} removed" else null)
                if(parts.isEmpty()) say("The list already matches ${meals.size} planned "+(if(meals.size==1)"meal" else "meals"))
                else ui.snack("Meal plan: "+parts.joinToString(", "),"Undo",bottomOffset()) { undoLast() }
            } catch(e:Exception) { say("Couldn’t save the change. The list wasn’t changed.") }
        }
    }

    private fun showSuggestions() {
        if(!::suggestions.isInitialized) return
        suggestions.removeAllViews()
        val typed=entry.text.toString()
        val last=typed.substringAfterLast(',').trim()
        val found=if(entry.hasFocus()) Suggest.list(core.state,last) else emptyList()
        suggestionScroll.visibility=if(found.isEmpty()) View.GONE else View.VISIBLE
        found.forEach { name ->
            suggestions.addView(ui.chip(name){
                val kept=if(typed.contains(',')) typed.substringBeforeLast(',')+", " else ""
                entry.setText(kept+name);quickAdd()
            },ui.lp(-2,-2,right=8))
        }
    }
    private fun closeKeyboard() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(entry.windowToken,0)
        entry.clearFocus();root.requestFocus()
    }

    // ---- Changes ----------------------------------------------------------------------------

    private fun mutate(done:String?=null,block:()->Boolean) {
        try {
            if(block()) {
                render()
                if(done!=null) ui.snack(done,"Undo",bottomOffset()) { undoLast() }
            } else say("No change")
        } catch(e:Exception) { say("Couldn’t save the change. The list wasn’t changed.") }
    }
    private fun undoLast() {
        val what=core.latest
        if(what==null) { say("Nothing to undo yet");return }
        try { core.undo();render();say("Undid: "+what.lowercase()) }
        catch(e:Exception) { say("Couldn’t save the change. The list wasn’t changed.") }
    }
    private fun quickAdd() {
        val parsed=Parse.quick(entry.text.toString())
        if(parsed.isEmpty()) { say("Type an item first");return }
        val what=if(parsed.size==1) parsed[0].raw.replaceFirstChar{it.uppercase()} else "${parsed.size} items"
        mutate("Added $what") { core.add(parsed) }
        entry.text.clear()
    }
    private fun paste(prefill:String="",source:String="Batch") {
        val input=ui.field("2 cups flour\n3 tbsp flour\n6 eggs",prefill).apply {
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity=Gravity.TOP;minLines=5;maxLines=10
        }
        ui.form("Paste a list",input,"Add batch","One item per line. The whole batch can be removed later in Rescue.") {
            val lines=input.text.toString().split(Regex("[\\n;]+")).filter { it.isNotBlank() }
            val parsed=lines.mapNotNull(Parse::item)
            if(parsed.isEmpty() || parsed.size!=lines.size || parsed.size>250) {
                input.error="Check the quantities and keep the batch under 251 lines.";false
            } else {
                mutate("Added ${parsed.size} items") { core.add(parsed,"$source ${DateFormat.getDateTimeInstance().format(Date())} · ${System.currentTimeMillis()%100000}") }
                true
            }
        }
    }

    // ---- List -------------------------------------------------------------------------------

    private fun render(keep:Boolean=true) {
        val old=if(keep) list.scrollY else 0
        val all=core.live()
        val showHave=prefs.getBoolean("show_have",true)
        val live=if(showHave)all else all.filterNot{it.allHave()&&!it.checked}
        savedStores=planner.stores()
        savedProducts=planner.products()
        val purchases=planner.purchases()
        val quotes=planner.allQuotes()
        rowPrices=all.associate { r -> r.key to PlannerRules.estimate(r,savedStores,savedProducts,purchases,
            core.state.receipts,quotes[r.priceScope] ?: PlanQuotes()) }
        selected.retainAll(live.mapTo(hashSetOf()) { it.key })
        rowViews.clear();rows.removeAllViews()

        updateSummary(all,purchases)
        undo.imageAlpha=if(core.latest!=null) 255 else 90
        undo.contentDescription=core.latest?.let { "Undo $it" } ?: "Nothing to undo"

        val open=live.filterNot{it.checked}
        val done=live.filter{it.checked}
        val groups=open.groupBy{it.storeId}
        if(groups.size>1 || groups.keys.any{it!=null}) {
            for(id in groups.keys.sortedWith(compareBy<String?>{it!=null}.thenBy{
                savedStores.find{s->s.id==it}?.name.orEmpty()
            })){
                val branch=savedStores.find{it.id==id}
                rows.addView(ui.text(branch?.name ?: "Any store",19f,ui.ink,true),ui.lp(left=26,top=16))
                if(branch!=null){
                    branch.address?.let { rows.addView(ui.text(it,13f,ui.muted),ui.lp(left=26)) }
                    val header=ui.row();rows.addView(header,ui.lp(left=24,top=6))
                    header.addView(ui.button("Directions"){planning.directions(branch)},ui.lp(0,-2,1f))
                    header.addView(ui.button("Call"){planning.call(branch)},ui.lp(0,-2,1f,left=6))
                    header.addView(ui.button("Website"){planning.website(branch)},ui.lp(0,-2,1f,left=6))
                }
                showGroups(groups.getValue(id))
            }
        } else showGroups(open)

        if(open.isEmpty()) emptyState(done.isNotEmpty(),all.isEmpty())

        if(done.isNotEmpty()) {
            val head=ui.row();rows.addView(head,ui.lp(left=26,top=14))
            head.addView(ui.text("IN THE CART · ${done.size}",12f,ui.muted,true).apply{letterSpacing=.1f},ui.lp(0,-2,1f))
            head.addView(ui.text("Finish trip",13f,ui.green,true).apply {
                gravity=Gravity.CENTER;minHeight=ui.dp(48);setPadding(ui.dp(12),0,ui.dp(8),0);isFocusable=true
                background=ui.ripple(0,12);setOnClickListener{ finishTrip() }
            })
            done.sortedByDescending{core.state.dates[it.key] ?: 0L}.forEach(::showRow)
        }
        if(live.isNotEmpty()) rows.addView(ui.text("Swipe a name to select, or drag down the left edge.",12f,ui.muted).apply{gravity=Gravity.CENTER},ui.lp(top=12))

        rail.visibility=if(selected.isEmpty()) View.GONE else View.VISIBLE
        updateCategory()
        list.post {list.scrollTo(0,old)}
    }

    private fun updateSummary(all:List<Line>,purchases:List<PurchaseBatch>) {
        val toGet=all.count { !it.checked&&!it.allHave() }
        val inCart=all.count { it.checked }
        val atHome=all.count { !it.checked&&it.allHave() }
        headline.text=when {
            all.isEmpty() -> "Nothing yet"
            toGet==0 && inCart>0 -> "All in the cart"
            else -> listOfNotNull("$toGet to get",if(inCart>0)"$inCart in cart" else null,
                if(atHome>0&&inCart==0)"$atHome at home" else null).joinToString(" · ")
        }
        val total=toGet+inCart
        progress.visibility=if(inCart==0) View.GONE else View.VISIBLE
        progress.progress=if(total==0) 0 else inCart*1000/total

        val b=PlannerRules.totals(all,rowPrices)
        val cut=planner.tripStart()
        val spent=purchases.filter{it.receivedAt>=cut}.sumOf{batch->batch.lines.sumOf{it.cents}}+
            core.state.receipts.filter{it.time>=cut}.sumOf{it.cents}
        val budget=prefs.getLong("budget_cents",0L)
        val over=budget>0L && maxOf(b.cost,spent)>budget
        val parts=mutableListOf<String>()
        if(b.priced>0 || b.cost>0) parts+="Est. "+Smart.money(b.remainingCost)+" left (${b.remainingPriced} of ${b.remainingLines} priced)"
        if(spent>0) parts+="Spent "+Smart.money(spent)
        if(budget>0) parts+=(if(over) "Over budget " else "Budget ")+Smart.money(budget)
        moneyLine.text=if(parts.isEmpty()) "" else parts.joinToString("  ·  ")
        moneyLine.setTextColor(if(over) 0xFFB0321B.toInt() else 0xFF2A2118.toInt())
        moneyLine.visibility=if(parts.isEmpty()) View.GONE else View.VISIBLE
        summary.contentDescription=headline.text.toString()+". "+moneyLine.text+". Budget and spending."
    }

    private fun emptyState(shopped:Boolean,blank:Boolean) {
        val box=ui.column().apply{gravity=Gravity.CENTER_HORIZONTAL}
        rows.addView(box,ui.lp(left=24,top=if(shopped) 12 else 40,right=12))
        if(!shopped) box.addView(ImageView(this).apply{setImageResource(R.drawable.ic_cart);imageTintList=ColorStateList.valueOf(ui.green);alpha=.55f},ui.lp(ui.dp(72),ui.dp(72)))
        box.addView(ui.text(if(shopped) "That’s everything" else if(blank) "Your list is empty" else "Nothing to shop for here",21f,ui.ink,true).apply{gravity=Gravity.CENTER},ui.lp(top=12))
        box.addView(ui.text(if(shopped) "Finish the trip to clear the cart." else "Add ingredients from a recipe, or type, speak, scan or paste your own.",14f,ui.muted).apply{gravity=Gravity.CENTER},ui.lp(top=6))
        if(shopped) box.addView(ui.button("Finish trip",true){ finishTrip() },ui.lp(-2,-2,top=16))
        val staples=Suggest.missingStaples(core.state)
        if(staples.isNotEmpty()) box.addView(ui.button("Add my ${staples.size} staples",!shopped){ addStaples() },ui.lp(-2,-2,top=12))
        if(!shopped) box.addView(ui.button("Add this week’s meals"){ addPlannedMeals() },ui.lp(-2,-2,top=8))
        if(blank) box.addView(ui.button("Paste a list"){ paste() },ui.lp(-2,-2,top=8))
    }

    private fun showGroups(live:List<Line>){
        for((group,items) in live.groupBy { if(it.allHave()) "Have at home" else it.aisle }) {
            rows.addView(ui.text(group.uppercase()+" · "+items.size,12f,ui.muted,true).apply { letterSpacing=.1f },ui.lp(left=26,top=14,bottom=6))
            items.forEach(::showRow)
        }
    }

    private fun countText(r:Line):String {
        val q=r.quantities()
        val only=q.groups.singleOrNull()
        return if(only!=null && only.unit==UnitSize.EACH) {
            if(only.amount.compareTo(BigDecimal.ONE)==0) "" else "× "+only.amount.pretty()
        } else q.display()
    }

    private fun showRow(r:Line) {
        val active=r.key in selected
        val dim=r.checked||r.allHave()
        val outer=ui.row().apply { minimumHeight=ui.dp(60) }
        rowViews[r.key]=outer
        rows.addView(outer,ui.lp(bottom=6))
        val grip=ui.text("⋮",18f,if(active) ui.green else ui.muted,true).apply {gravity=Gravity.CENTER;contentDescription="Box selection edge";alpha=if(active) 1f else .45f}
        outer.addView(grip,ui.lp(ui.dp(22)))
        val card=ui.row().apply {
            background=ui.shape(if(active) ui.soft else ui.card,16,if(active) ui.green else ui.line)
        }
        outer.addView(card,ui.lp(0,-2,1f))
        val info=ui.column().apply { setPadding(ui.dp(14),ui.dp(10),ui.dp(6),ui.dp(10));isFocusable=true;gravity=Gravity.CENTER_VERTICAL;minimumHeight=ui.dp(58) }
        card.addView(info,ui.lp(0,-2,1f))
        val title=ui.text(r.label.replaceFirstChar { it.uppercase() },17f,if(dim) ui.muted else ui.ink,true)
        if(dim) title.paintFlags=title.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        info.addView(title)

        val q=r.quantities()
        val details=mutableListOf<String>()
        countText(r).takeIf{it.isNotEmpty()}?.let{details+=it}
        if(r.have.isNotEmpty()) details+="Have "+r.haveSummary()+(if(!r.allHave())" · need "+r.needed().joinToString(" + "){it.amount.pretty()+" "+it.unit.label} else "")
        if(q.incompatible) details+="Units need review" else if(q.override) details+="Mixed units"
        if(r.staple) details+="★ Staple"+core.state.dates[r.key]?.let { " · last "+date(it) }.orEmpty()
        val summaryText=details.joinToString("  ·  ")
        if(summaryText.isNotEmpty()) info.addView(ui.text(summaryText,13f,if(q.override) ui.amber else ui.muted),ui.lp(top=2))
        val recipes=r.portions.mapNotNull{it.mealOrigin?.recipeName}.distinct()
        if(recipes.isNotEmpty()) info.addView(ui.text("For "+recipes.take(2).joinToString(", ")+(if(recipes.size>2)" +${recipes.size-2} more" else ""),13f,ui.green),ui.lp(top=2))
        val product=savedProducts.find{it.id==r.productId}
        if(product!=null) info.addView(ui.text(listOfNotNull(product.name,product.brand,product.size).distinct().joinToString(" · "),12f,ui.muted),ui.lp(top=2))
        // Only show prices that exist: an unpriced list shouldn't shout "unknown" on every row.
        val estimate=rowPrices[r.key]
        if(!r.checked && estimate!=null&&estimate.components.isNotEmpty()){
            val first=estimate.components.first()
            val src=first.source+(first.at?.let{" · "+date(it)} ?: "")+(if(first.fromOtherStore)" (different/unknown branch)" else "")
            val oz=PlannerRules.unitPrice(first,UnitSize.OZ);val lb=PlannerRules.unitPrice(first,UnitSize.LB)
            val unit=if(oz!=null&&lb!=null) " · "+Smart.money(oz)+"/oz · "+Smart.money(lb)+"/lb"
                else first.sourceUnit?.let{u->PlannerRules.unitPrice(first,u)?.let{" · "+Smart.money(it)+"/"+u.label}}.orEmpty()
            info.addView(ui.text("~"+Smart.money(estimate.cents)+(if(!estimate.priced)" (partial)" else "")+" · "+src+unit,12f,ui.green),ui.lp(top=2))
        }
        info.contentDescription=listOf("${r.label}, ${q.display()}",summaryText,"Swipe right to select, left to deselect. Tap for details.").filter{it.isNotEmpty()}.joinToString(". ")
        info.setOnClickListener { details(r.key) }
        info.setOnLongClickListener { toggle(r.key);true }
        gesture(info,card,longPress=true) { dx ->
            if(dx>0) selected.add(r.key) else selected.remove(r.key)
            render()
        }

        val check=FrameLayout(this).apply {
            isFocusable=true;minimumHeight=ui.dp(58);background=ui.ripple(0,16)
            contentDescription=if(r.checked) "Uncheck ${r.label}" else "Check off ${r.label}. Swipe here or tap."
            setOnClickListener { check(r) }
        }
        check.addView(ImageView(this).apply {
            scaleType=ImageView.ScaleType.CENTER
            background=if(r.checked) ui.shape(ui.green,20) else ui.shape(0,20).apply{setStroke(ui.dp(2),ui.green)}
            if(r.checked) { setImageResource(R.drawable.ic_check);imageTintList=ColorStateList.valueOf(ui.onGreen) }
        },FrameLayout.LayoutParams(ui.dp(32),ui.dp(32),Gravity.CENTER))
        if(r.allHave()&&!r.checked) check.addView(ui.text("Have",10f,ui.green,true).apply{gravity=Gravity.CENTER},FrameLayout.LayoutParams(-1,-1))
        card.addView(check,LinearLayout.LayoutParams(ui.dp(60),-1))
        gesture(check,card) { check(r) }
    }

    private fun toggle(key:String) { if(!selected.add(key)) selected.remove(key);render() }

    private fun check(r:Line) {
        if(r.allHave()&&!r.checked) planning.have(r)
        else {
            ui.tick(list)
            val name=r.label.replaceFirstChar{it.uppercase()}
            mutate(if(r.checked) "$name back on the list" else "$name in the cart") {
                if(r.checked) core.unstrike(r.key) else core.strike(r.key,System.currentTimeMillis())
            }
        }
    }

    /** Horizontal swipes with visible travel; taps and long-presses still work and vertical drags scroll. */
    private fun gesture(view:View,moving:View=view,follow:Boolean=true,longPress:Boolean=false,horizontal:(Float)->kotlin.Unit) {
        var x=0f;var y=0f;var started=false;var vertical=false;var held=false
        val slop=ViewConfiguration.get(this).scaledTouchSlop
        val hold=Runnable { held=true;view.performLongClick() }
        view.setOnTouchListener { v,e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x=e.rawX;y=e.rawY;started=false;vertical=false;held=false;v.isPressed=true
                    if(longPress) v.postDelayed(hold,ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx=e.rawX-x;val dy=e.rawY-y
                    if(!started && !vertical && !held) {
                        if(abs(dx)>slop && abs(dx)>abs(dy)*1.25) {started=true; v.parent.requestDisallowInterceptTouchEvent(true)}
                        else if(abs(dy)>slop && abs(dy)>abs(dx)) vertical=true
                        if(started||vertical) { v.removeCallbacks(hold);v.isPressed=false }
                    }
                    if(started&&follow) moving.translationX=(dx*0.5f).coerceIn(-ui.dp(56).toFloat(),ui.dp(56).toFloat())
                }
                MotionEvent.ACTION_UP -> {
                    val dx=e.rawX-x
                    v.removeCallbacks(hold);v.isPressed=false
                    moving.animate().translationX(0f).setDuration(120).start()
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if(started && abs(dx)>=ui.dp(40)) horizontal(dx)
                    else if(!started && !vertical && !held) v.performClick()
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(hold);v.isPressed=false
                    moving.animate().translationX(0f).setDuration(120).start()
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            true
        }
    }

    private inner class BoxList(context:Context):ScrollView(context) {
        private var box=false
        private var x=0f;private var y=0f;private var ex=0f;private var ey=0f
        private val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=(ui.green and 0x00ffffff) or 0x33000000;style=Paint.Style.FILL}
        private val outline=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=ui.green;style=Paint.Style.STROKE;strokeWidth=ui.dp(2).toFloat()}
        private fun onGrip(e:MotionEvent):Boolean {
            if(e.x>=ui.dp(30)) return false
            val pos=IntArray(2);getLocationOnScreen(pos)
            val sx=(pos[0]+e.x).toInt();val sy=(pos[1]+e.y).toInt()
            val r=Rect()
            return rowViews.values.any { it.getGlobalVisibleRect(r) && r.contains(sx,sy) }
        }
        override fun onInterceptTouchEvent(e:MotionEvent):Boolean {
            if(e.actionMasked==MotionEvent.ACTION_DOWN && onGrip(e)) { start(e); return true }
            return if(box) true else super.onInterceptTouchEvent(e)
        }
        private fun start(e:MotionEvent) { box=true;x=e.x;y=e.y;ex=x;ey=y;parent.requestDisallowInterceptTouchEvent(true) }
        private fun rect()=RectF(min(x,ex),min(y,ey),max(x,ex),max(y,ey))
        override fun onTouchEvent(e:MotionEvent):Boolean {
            if(!box && e.actionMasked==MotionEvent.ACTION_DOWN && onGrip(e)) start(e)
            if(!box) return super.onTouchEvent(e)
            ex=e.x;ey=e.y
            when(e.actionMasked) {
                MotionEvent.ACTION_UP -> {
                    val b=rect(); val pos=IntArray(2);getLocationOnScreen(pos);b.offset(pos[0].toFloat(),pos[1].toFloat())
                    if(abs(ex-x)>=ui.dp(24) && abs(ey-y)>=ui.dp(14)) {
                        rowViews.forEach { (key,v) ->
                            val r=Rect()
                            if(v.getGlobalVisibleRect(r) && RectF.intersects(b,RectF(r))) selected.add(key)
                        }
                    }
                    box=false;parent.requestDisallowInterceptTouchEvent(false);render()
                }
                MotionEvent.ACTION_CANCEL -> {box=false;parent.requestDisallowInterceptTouchEvent(false)}
            }
            invalidate();return true
        }
        override fun dispatchDraw(canvas:Canvas) {
            super.dispatchDraw(canvas)
            if(box) {val b=rect();b.offset(scrollX.toFloat(),scrollY.toFloat());canvas.drawRect(b,fill);canvas.drawRect(b,outline)}
        }
    }

    private fun updateCategory() {category.text="${actions[action]} · ${selected.size}";category.contentDescription="${actions[action]} on ${selected.size} items. Swipe to cycle; tap to apply."}
    private fun flip(dir:Int) {action=Math.floorMod(action+dir,actions.size);updateCategory()}
    private fun applyAction() {
        val keys=selected.toSet()
        if(keys.isEmpty()) return
        val n=keys.size
        when(actions[action]){
            "Check off" -> {selected.clear();mutate("$n in the cart"){core.strikeAll(keys,System.currentTimeMillis())};render()}
            "Move aisle" -> moveAisle(keys)
            "Mark staple" -> mutate("Marked $n as staples") {core.staple(keys)}
            "Remove staple" -> mutate("Removed staple mark") {core.unStaple(keys)}
            "Trash" -> {selected.clear();mutate("Moved $n to trash") {core.trash(keys)}}
            "Mark Have" -> mutate("Marked $n as at home") {core.setHaveAll(keys,true)}
            "Need again" -> mutate("Back on the list") {core.setHaveAll(keys,false)}
            "Last bought" -> ui.info("Last bought",keys.joinToString("\n") { k ->
                "${core.state.lines[k]?.label ?: k}: ${core.state.dates[k]?.let(::date) ?: "not yet checked off"}"
            })
        }
    }
    private fun moveAisle(keys:Set<String>) {
        val aisles=(Names.standardAisles+core.live().map{it.aisle}).distinct()
        ui.sheet(if(keys.size==1) "Move to aisle" else "Move ${keys.size} items","The app remembers this for next time.",
            listOf(Ui.Item("Custom aisle…",icon=R.drawable.ic_add){
                val name=ui.field("e.g. Aisle 4")
                ui.form("Custom aisle",name,"Move") {
                    if(name.text.isBlank()) { name.error="Enter a name";false }
                    else { mutate("Moved to ${name.text.trim()}") { core.move(keys,name.text.toString()) };true }
                }
            })+aisles.map { a -> Ui.Item(a) { mutate("Moved to $a") { core.move(keys,a) } } })
    }
    private fun date(t:Long)=DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t))

    // ---- One item ---------------------------------------------------------------------------

    private fun details(key:String) {
        val r=core.state.lines[key] ?: return
        val q=r.quantities()
        val name=r.label.replaceFirstChar{it.uppercase()}
        val items=mutableListOf<Ui.Item>()
        if(r.checked) items+=Ui.Item("Put back on the list",icon=R.drawable.ic_undo){check(r)}
        else {
            items+=Ui.Item("Check off",icon=R.drawable.ic_check){ if(r.allHave()) say("Already at home. Choose Need all first.") else check(r) }
            items+=Ui.Item("Already have…","Mark all or part as at home",R.drawable.ic_store){planning.have(r)}
        }
        r.portions.mapNotNull{it.mealOrigin}.distinctBy{it.recipeId}.take(3).forEach { o ->
            items+=Ui.Item("Open "+o.recipeName,"Recipe",R.drawable.ic_book){openRecipeApp("detail/"+android.net.Uri.encode(o.recipeId))}
        }
        items+=Ui.Item("Rename…",icon=R.drawable.ic_edit){rename(r)}
        items+=Ui.Item("Move aisle…",r.aisle,R.drawable.ic_list){moveAisle(setOf(key))}
        items+=if(r.staple) Ui.Item("Remove staple","No longer a regular buy",R.drawable.ic_close){mutate("Removed staple mark"){core.unStaple(setOf(key))}}
            else Ui.Item("Make it a staple","Re-add all staples with one tap",R.drawable.ic_add){mutate("$name is a staple"){core.staple(setOf(key))}}
        items+=Ui.Item("Price, store and product…",null,R.drawable.ic_receipt){pricing(r)}
        items+=Ui.Item("More…","Units, pantry, split, select",R.drawable.ic_more){advanced(r)}
        items+=Ui.Item("Delete",icon=R.drawable.ic_trash,danger=true){selected.remove(key);mutate("$name moved to trash"){core.trash(setOf(key))}}
        ui.sheet(name,listOf(q.display(),r.aisle,core.state.dates[key]?.let{"last bought "+date(it)}).filterNotNull().joinToString(" · "),items) { box,dialog ->
            val only=q.groups.singleOrNull()
            if(only!=null && !r.checked) box.addView(stepper(key,only,dialog),ui.lp(left=12,top=12,right=12))
        }
    }

    private fun stepper(key:String,start:Total,dialog:android.app.Dialog):View {
        val bar=ui.row().apply{background=ui.shape(ui.paper,24,ui.line);gravity=Gravity.CENTER_VERTICAL}
        var total=start
        val value=ui.text("",18f,ui.ink,true).apply{gravity=Gravity.CENTER}
        fun show() { value.text=total.amount.pretty()+" "+total.unit.label }
        fun change(delta:Int) {
            val next=total.amount+BigDecimal(delta)
            if(next.signum()<=0) return
            try {
                if(core.replace(key,total.unit.basis,next,total.unit)) { total=total.copy(amount=next);show();render();ui.tick(value) }
            } catch(e:Exception) { say("Couldn’t save the change.") }
        }
        bar.addView(ui.text("−",26f,ui.green,true).apply{gravity=Gravity.CENTER;contentDescription="One less";isFocusable=true;background=ui.ripple(0,24);setOnClickListener{change(-1)}},ui.lp(ui.dp(64),ui.dp(52)))
        bar.addView(value,ui.lp(0,-2,1f))
        bar.addView(ui.text("+",24f,ui.green,true).apply{gravity=Gravity.CENTER;contentDescription="One more";isFocusable=true;background=ui.ripple(0,24);setOnClickListener{change(1)}},ui.lp(ui.dp(64),ui.dp(52)))
        value.setOnClickListener{dialog.dismiss();core.state.lines[key]?.let(::correctQuantity)}
        show()
        return bar
    }

    private fun rename(r:Line) {
        val name=ui.field("Item name",r.label)
        ui.form("Rename",name,"Save") {
            val text=name.text.toString().trim()
            when {
                text==r.label -> true
                core.rename(r.key,text) -> { selected.remove(r.key);render();true }
                else -> { name.error="Enter a name that isn’t already on your list.";false }
            }
        }
    }

    private fun pricing(r:Line) {
        val items=mutableListOf(
            Ui.Item("Set a plan price…",icon=R.drawable.ic_receipt){planning.price(r)},
            Ui.Item("Assign store…",planner.store(r.storeId)?.name ?: "Any store",R.drawable.ic_store){planning.assign(r)},
            Ui.Item("Choose specific product…","Brand and pack size",R.drawable.ic_scan){planning.pickProduct(r)},
            Ui.Item("Compare receipt prices",icon=R.drawable.ic_coupon){comparePrices(r)})
        if(planner.allQuotes()[r.priceScope]?.browser!=null) items+=Ui.Item("Saved browser product",icon=R.drawable.ic_share){browserProduct(r)}
        if(r.portions.size>1) items+=Ui.Item("Move one contribution to another store…"){
            planning.choose("Choose a contribution",r.portions.map{it.original+" · "+it.source}){planning.assign(r,r.portions[it])}
        }
        ui.sheet(r.label.replaceFirstChar{it.uppercase()},"Price, store and product",items)
    }

    private fun advanced(r:Line) {
        val q=r.quantities()
        val units=UnitSize.entries.filter { u -> q.groups.any { it.unit.basis == u.basis } }
        val items=mutableListOf(Ui.Item(if(r.key in selected) "Deselect" else "Select",icon=R.drawable.ic_check){toggle(r.key)})
        items+=Ui.Item("Correct quantity",q.display()){correctQuantity(r)}
        if(units.size>1) items+=Ui.Item("Display units"){
            planning.choose("Display units · ${q.display()}",units.map{it.label}){j->mutate { core.override(r.key,units[j]) }}
        }
        items+=Ui.Item("Pantry count",core.state.pantry[r.ingredientKey]?.let{it.pretty()+" at home"} ?: "Track how many you have"){pantry(r)}
        items+=Ui.Item("Split into another item","Separate one entry under a new name"){split(r)}
        if(r.previousAisle!=null) items+=Ui.Item("Restore previous aisle",r.previousAisle){mutate {core.restoreAisle(r.key)}}
        val meals=r.portions.filter{it.mealOrigin!=null}
        if(meals.isNotEmpty()) items+=Ui.Item("Remove one meal contribution…"){
            planning.choose("Remove a meal contribution",meals.map{it.original+" · "+it.source}){j->
                ui.confirm("Remove only this contribution?",meals[j].original,"Remove"){mutate{core.removeMealIngredient(meals[j].id)}}
            }
        }
        ui.sheet(r.label.replaceFirstChar{it.uppercase()},"More options",items)
    }

    private fun correctQuantity(r:Line) {
        val q=r.quantities()
        fun edit(g:Total) {
            val f=ui.field("Quantity",g.amount.pretty(),InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            ui.form("Quantity in ${g.unit.label}",f,"Save","This scales the unit group without removing its sources.") {
                val n=f.text.toString().toBigDecimalOrNull()
                if(n==null||n<=BigDecimal.ZERO||n>BigDecimal("1000000")) { f.error="Enter a quantity above zero.";false }
                else { mutate { core.replace(r.key,g.unit.basis,n,g.unit) };true }
            }
        }
        if(q.groups.size==1) edit(q.groups[0])
        else planning.choose("Which quantity?",q.groups.map { "${it.amount.pretty()} ${it.unit.label}" }){ edit(q.groups[it]) }
    }

    private fun split(r:Line) {
        fun ask(p:Portion) {
            val f=ui.field("Distinct name, e.g. sharp cheddar")
            ui.form("Give it a separate item name",f,"Separate",p.original) {
                if(core.split(r.key,p.id,f.text.toString())) { render();true }
                else { f.error="Use a different name.";false }
            }
        }
        if(r.portions.size==1) ask(r.portions[0])
        else planning.choose("Pick the original entry",r.portions.map{it.original+" · "+it.source}){ask(r.portions[it])}
    }

    private fun pantry(r:Line) {
        val edit=ui.field("Current home count",core.state.pantry[r.ingredientKey]?.pretty().orEmpty(),InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        ui.form("Pantry · "+r.label,edit,"Save","When a countable item is checked off, its amount is subtracted from this home count. Undo restores it.") {
            val n=edit.text.toString().toBigDecimalOrNull()
            if(n==null || n<BigDecimal.ZERO || n>BigDecimal("1000000")) { edit.error="Enter a count of zero or more.";false }
            else { mutate("Pantry updated") { core.setPantry(r.key,n) };true }
        }
    }

    private fun browserProduct(r:Line) {
        val o=planner.allQuotes()[r.priceScope]?.browser ?: return
        val branch=planner.store(o.storeId)
        ui.info(o.name,listOfNotNull(o.brand,o.variant,o.packageSize,branch?.let(planning::storeLabel),
            o.cents?.let{Smart.money(it)+" · "+when(o.basis){PriceBasis.LINE->"line total";PriceBasis.UNIT->"per "+(o.unit?.label ?: "unit");PriceBasis.PACKAGE->"per package"}},
            o.quantity?.let{"Quantity at capture: "+it.pretty()},date(o.capturedAt),o.conditions,o.url).joinToString("\n"))
    }

    private fun comparePrices(row:Line) {
        val reviewed=planner.purchases().flatMap { batch ->
            batch.lines.filter { (row.productId!=null && it.productId==row.productId) ||
                (row.productId==null && it.ingredientKey==row.ingredientKey) }.map { batch to it }
        }.take(20)
        val records=core.state.receipts.filter {it.key==row.ingredientKey}
        if(records.isEmpty() && reviewed.isEmpty()) {say("No receipt prices saved for this item yet");return}
        val sections=mutableListOf<String>()
        if(reviewed.isNotEmpty()) sections+="Your receipts\n"+reviewed.joinToString("\n"){ (b,p)->
            listOfNotNull(b.date?.let(::date),b.store ?: planner.store(b.storeId)?.name,p.name,
                Smart.money(p.cents)+(if(p.quantity!=null&&p.unit!=null)" for "+p.quantity.pretty()+" "+p.unit.label else " · quantity unknown")).joinToString(" · ")
        }
        if(records.isNotEmpty()) {
            sections+="By store\n"+records.groupBy {it.store}.entries.sortedBy {it.key}.joinToString("\n") { (store,prices) ->
                val cost=prices.groupBy {it.unit.basis}.values.mapNotNull { cohort ->
                    val unit=when(cohort.first().unit.basis) {
                        Basis.WEIGHT->UnitSize.LB; Basis.VOLUME->UnitSize.CUP; else->cohort.first().unit
                    }
                    Smart.estimateCents(Total(BigDecimal.ONE,unit),cohort)?.let {Smart.money(it)+"/"+unit.label}
                }
                store+": "+cost.joinToString(" · ")
            }
            sections+="Recent\n"+records.sortedByDescending {it.time}.take(8).joinToString("\n") {r->
                date(r.time)+" · "+r.store+" · "+Smart.money(r.cents)+" for "+r.quantity.pretty()+" "+r.unit.label
            }
        }
        ui.info(row.label+" · prices",sections.joinToString("\n\n"))
    }

    // ---- Menus ------------------------------------------------------------------------------

    private fun mainMenu() {
        val show=prefs.getBoolean("show_have",true)
        val awake=prefs.getBoolean("keep_awake",false)
        val staples=Suggest.missingStaples(core.state).size
        val items=mutableListOf<Ui.Item>()
        items+=Ui.Item("Add my staples",if(staples==0) "Mark items as staples to use this" else "$staples ready to add",R.drawable.ic_add){addStaples()}
        items+=Ui.Item("Add this week’s planned meals",Planner.rangeLabel(app.container.selectedWeek.value),R.drawable.ic_cart){addPlannedMeals()}
        items+=Ui.Item("Meal Planner","Plan the week’s cooking",R.drawable.ic_list){openRecipeApp("planner")}
        items+=Ui.Item("My recipes","Add ingredients from any recipe",R.drawable.ic_book){openRecipeApp("collection")}
        items+=Ui.Item("Budget and spending",null,R.drawable.ic_receipt){spendingMenu()}
        items+=Ui.Item("Rescue","Undo, trash, batches, barcodes",R.drawable.ic_undo){rescue()}
        items+=Ui.Item(if(awake) "Let the screen sleep" else "Keep screen on while shopping",null,R.drawable.ic_torch){
            prefs.edit().putBoolean("keep_awake",!awake).apply();keepAwake();say(if(awake) "Screen can sleep again" else "Screen will stay on")
        }
        items+=Ui.Item(if(show)"Hide items you have at home" else "Show items you have at home",null,R.drawable.ic_store){
            prefs.edit().putBoolean("show_have",!show).apply();render()
        }
        items+=Ui.Item("Back up to a file","List, history, prices and coupons",R.drawable.ic_share){startBackup()}
        items+=Ui.Item("Restore from a backup",null,R.drawable.ic_undo){startRestore()}
        ui.sheet("Shopping list","Version "+packageManager.getPackageInfo(packageName,0).versionName+" · works offline",items)
    }

    private fun storesMenu(){
        ui.sheet("Stores","Branches, directions and online shelves",listOf(
            Ui.Item("My store branches","Directions, call, website",R.drawable.ic_store){planning.allStores()},
            Ui.Item("Browse stores","Save products and prices from a website",R.drawable.ic_cart){
                val stores=planner.stores()
                if(stores.isEmpty()) planning.browse(null)
                else planning.choose("Browse which store?",listOf("Enter a website")+stores.map(planning::storeLabel)){j->planning.browse(stores.getOrNull(j-1))}
            },
            Ui.Item("Import a recipe","Save it, then add its ingredients",R.drawable.ic_book){openRecipeApp("import")}))
    }

    private fun spendingMenu(){
        val budget=prefs.getLong("budget_cents",0L)
        ui.sheet("Budget and spending",null,listOf(
            Ui.Item("Set trip budget",if(budget>0) Smart.money(budget) else "No limit",R.drawable.ic_coupon){budgetLimit()},
            Ui.Item("Purchase bank","Saved receipts and products",R.drawable.ic_receipt){planning.purchaseBank()},
            Ui.Item("Start a new trip","Clears the cart and restarts spending",R.drawable.ic_cart){finishTrip()}))
    }

    private fun addStaples() {
        val staples=Suggest.missingStaples(core.state)
        if(staples.isEmpty()) { say("No staples to add. Open an item and choose “Make it a staple”.");return }
        planning.choose("Add staples",listOf("Add all ${staples.size}")+staples.map{it.label.replaceFirstChar{c->c.uppercase()}}){i->
            val picked=if(i==0) staples else listOf(staples[i-1])
            mutate("Added ${picked.size} "+if(picked.size==1) "staple" else "staples") {
                core.add(picked.map{Input(it.label,BigDecimal.ONE,UnitSize.EACH,it.label)},"Staples · "+System.currentTimeMillis())
            }
        }
    }

    private fun finishTrip() {
        ui.confirm("Finish this trip?","Checked-off items move to Trash and spending restarts at zero. Unchecked groceries and price history stay.","Finish") {
            try {
                // Only offer Undo when the list itself changed; otherwise it would undo something unrelated.
                val moved=core.startNextTrip()
                planner.startTrip();render()
                if(moved) ui.snack("Trip finished","Undo",bottomOffset()) { undoLast() } else say("New trip started")
            } catch(e:Exception) { say("Couldn’t save the change. The list wasn’t changed.") }
        }
    }

    private fun shareList() {
        val open=core.live().filter{!it.checked&&!it.allHave()}
        if(open.isEmpty()) { say("Nothing to share yet");return }
        val send=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,Suggest.shareText(open))
        startActivity(Intent.createChooser(send,"Share grocery list"))
    }

    private fun budgetLimit() {
        val current=prefs.getLong("budget_cents",0L)
        val edit=ui.field("0 for no limit",if(current==0L) "" else BigDecimal(current).movePointLeft(2).toPlainString(),
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        ui.form("Trip budget in dollars",edit,"Save","Unpriced items aren’t counted until you add a price.") {
            val v=edit.text.toString().ifBlank{"0"}.toBigDecimalOrNull()
            if(v==null || v<BigDecimal.ZERO || v>BigDecimal("100000")) {edit.error="Enter a budget from 0 to 100000";false}
            else {
                prefs.edit().putLong("budget_cents",v.movePointRight(2).setScale(0,RoundingMode.HALF_UP).longValueExact()).apply()
                render();true
            }
        }
    }

    private fun rescue() {
        val sources=core.live().filterNot { it.checked }.flatMap { it.portions }.map { it.source }.distinct()
            .filter { it!="Manual" && it!="Manual correction" }
        val removed=core.state.lines.values.filter { it.trashed }
        ui.sheet("Rescue","Nothing is lost until you empty the trash.",listOf(
            Ui.Item("Undo",core.latest ?: "Nothing this session",R.drawable.ic_undo){undoLast()},
            Ui.Item("Restore from trash","${removed.size} items",R.drawable.ic_add){
                if(removed.isEmpty()) say("Trash is empty") else planning.choose("Tap an item to restore it",
                    removed.map { "${it.label} · ${it.quantities().display()}" }) { j -> mutate("Restored ${removed[j].label}") { core.restore(setOf(removed[j].key)) } }
            },
            Ui.Item("Remove an imported batch","${sources.size} batches",R.drawable.ic_close){
                if(sources.isEmpty()) say("No removable batches") else planning.choose("Remove contributions from",sources){ j -> mutate("Batch removed") { core.removeSource(sources[j]) } }
            },
            Ui.Item("Restock suggestions","Low pantry items",R.drawable.ic_cart){restock()},
            Ui.Item("Forget barcode matches",null,R.drawable.ic_scan){
                ui.confirm("Forget learned barcodes?","Your grocery items and receipt prices will stay.","Forget"){mutate {core.clearCodeMappings();planner.clearBarcodes();true};say("Barcodes forgotten")}
            },
            Ui.Item("Empty trash","Permanently removes ${removed.size} items",R.drawable.ic_trash,danger=true){
                if(removed.isEmpty()) say("Trash is empty") else ui.confirm("Empty trash permanently?",
                    "These ${removed.size} items and this session’s undo history will be removed.","Empty trash"){mutate {core.emptyTrash();true}}
            }))
    }

    private fun restock() {
        val now=System.currentTimeMillis()
        val soon=core.state.pantry.entries.filter { (k,v) -> v<=BigDecimal.ONE &&
            (core.state.dates[k]?.let {now-it>=7L*86400000L} ?: false) }
        val msg=if(soon.isEmpty()) "Nothing is low with a last-bought date at least a week old." else
            soon.joinToString("\n") { (k,v) -> (core.state.lines[k]?.label ?: k)+" · "+v.pretty()+" at home" }
        ui.info("Consider restocking",msg)
    }

    // ---- Backup -----------------------------------------------------------------------------

    private fun startBackup() {
        val day=java.time.LocalDate.now().toString()
        launchPicker(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE,"touch-recipe-shopping-$day.json"),BACKUP)
    }
    private fun startRestore() {
        launchPicker(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),RESTORE)
    }
    private fun launchPicker(intent:Intent,code:Int) {
        try { startActivityForResult(intent,code) }
        catch(_:android.content.ActivityNotFoundException) { say("No file picker is available on this device.") }
    }
    private fun writeBackup(uri:android.net.Uri) {
        try {
            requireNotNull(contentResolver.openOutputStream(uri,"wt")).use { Backup.write(this,prefs.getLong("budget_cents",0L),it) }
            say("Backup saved")
        } catch(e:Exception) { ui.info("Backup failed",e.message ?: "The file couldn’t be written.") }
    }
    private fun readBackup(uri:android.net.Uri) {
        ui.confirm("Replace everything with this backup?","Your current list, history, prices and coupons will be replaced.","Restore") {
            try {
                val json=requireNotNull(contentResolver.openInputStream(uri)).use(Backup::readBounded)
                val budget=Backup.restore(this,json)
                prefs.edit().putLong("budget_cents",budget).apply()
                GrocerySession.close();PlannerSession.reset()
                selected.clear()
                recreate()
                Toast.makeText(this,"Backup restored",Toast.LENGTH_SHORT).show()
            } catch(e:Exception) { ui.info("Restore failed",(e.message ?: "The file couldn’t be read.")+" Your current data wasn’t changed.") }
        }
    }

    // ---- Other screens ----------------------------------------------------------------------

    private fun openScan(receipt:Boolean) {
        startActivity(Intent(this,ScanActivity::class.java).putExtra("receipt",receipt))
    }
    private fun openCoupons(){
        val intent=Intent(this,CouponActivity::class.java)
            .putStringArrayListExtra(CouponActivity.STORE_OPTIONS,ArrayList(planner.stores().map(planning::storeLabel)))
            .putStringArrayListExtra(CouponActivity.ITEM_OPTIONS,ArrayList(core.live().map{it.label}))
        startActivity(intent)
    }

    // ---- Voice ------------------------------------------------------------------------------

    private fun noVoice(why:String) {
        ui.info("Voice adding",why+"\n\nTip: tap the add box and use the microphone on your keyboard instead. Separate items with commas.")
    }
    private fun startVoice() {
        if(android.os.Build.VERSION.SDK_INT<31 || !android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            noVoice("Offline speech recognition isn’t available on this phone.");return
        }
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO),MIC);return
        }
        speech?.destroy()
        try {
            speech=android.speech.SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            speech?.setRecognitionListener(object:android.speech.RecognitionListener {
                override fun onReadyForSpeech(p:Bundle?) {say("Listening for groceries…")}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(x:Float) {}
                override fun onBufferReceived(bytes:ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(i:Int) {
                    // 12/13 are the language-not-supported / not-downloaded errors added in API 31/33.
                    if(i==12||i==13) noVoice("The offline speech language isn’t downloaded on this phone.")
                    else say("Didn’t catch that. Tap the mic to try again.")
                }
                override fun onResults(b:Bundle?) {
                    val raw=b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    val inputs=Parse.speech(raw)
                    if(inputs.isEmpty()) return
                    paste(inputs.joinToString("\n") {it.original},"Voice")
                }
                override fun onPartialResults(b:Bundle?) {}
                override fun onEvent(i:Int,b:Bundle?) {}
            })
            speech?.startListening(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(android.speech.RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                .putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS,1))
        } catch(e:Exception) {noVoice("Couldn’t open offline voice recognition.")}
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode!=MIC) return
        if(grantResults.firstOrNull()==android.content.pm.PackageManager.PERMISSION_GRANTED) startVoice()
        else noVoice("Microphone permission is off. You can turn it on in Android settings.")
    }

    private fun bottomOffset():Int {
        // Keep the snackbar above the composer and navigation.
        val dock=(navigation.parent as View).height+(if(rail.visibility==View.VISIBLE) rail.height else 0)
        return (dock/resources.displayMetrics.density).toInt()+8
    }
    private fun say(s: String) { if(::navigation.isInitialized) ui.snack(s,bottomOffset=bottomOffset()) else Toast.makeText(this,s,Toast.LENGTH_SHORT).show() }
}
