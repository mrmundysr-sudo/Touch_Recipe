package com.mundymorning.touchrecipe.shop

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.view.WindowCompat
import com.mundymorning.touchrecipe.MainActivity
import com.mundymorning.touchrecipe.R
import com.mundymorning.touchrecipe.TouchRecipeApplication
import com.mundymorning.touchrecipe.core.planner.Planner
import com.mundymorning.touchrecipe.data.BackupManager
import com.mundymorning.touchrecipe.data.MotionPref
import com.mundymorning.touchrecipe.ui.screens.AWAKE_MS
import com.mundymorning.touchrecipe.ui.art.LocalArt
import com.mundymorning.touchrecipe.ui.components.LocalSnack
import com.mundymorning.touchrecipe.ui.components.say
import com.mundymorning.touchrecipe.ui.components.sendWindow
import com.mundymorning.touchrecipe.ui.components.undoable
import com.mundymorning.touchrecipe.ui.components.withoutSecondTaps
import com.mundymorning.touchrecipe.ui.systemReducedMotion
import com.mundymorning.touchrecipe.ui.theme.TouchRecipeTheme
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MIC=32
private const val BACKUP=33
private const val RESTORE=34

/** The shopping list. What it shows is drawn by [ShopScreen]; this keeps the list and answers every tap on it. */
class ShoppingActivity : ComponentActivity() {
    private val scope=MainScope()
    private val app get()=application as TouchRecipeApplication
    override fun attachBaseContext(base:Context)=super.attachBaseContext(ShopLook.themed(base))
    private lateinit var ui:Ui
    private lateinit var core: GroceryCore
    private lateinit var planner:PlannerRepo
    private lateinit var planning:PlannerDialogs
    private var voice: VoiceAdd?=null
    private val prefs get()=getSharedPreferences("shopping",MODE_PRIVATE)

    // What the page shows. All of it is worked out again from the saved list, except the words still being typed and what is picked.
    private var page by mutableStateOf(ShopPage())
    private var plan by mutableStateOf<WeekPlan?>(null)
    private var draft by mutableStateOf(TextFieldValue())
    private val selected=linkedSetOf<String>()
    /** Ticked off a moment ago and still in their place, see [ShopPages.page]. */
    private val settling=linkedSetOf<String>()
    private var settle:Job?=null
    /** Lines that were just added or changed; they light up for a moment so the eye finds them. */
    private var fresh by mutableStateOf(emptySet<String>())
    private var calm:Job?=null
    /** All aisles in their order, while the sheet for changing it is open. */
    private var ordering by mutableStateOf<List<String>?>(null)
    private val messages=SnackbarHostState()
    private val list=LazyListState()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);window.withoutSecondTaps()
        ShopLook.onBack(this) { if(selected.isNotEmpty() && ::core.isInitialized) { selected.clear();render() } else leave() }
        ui=Ui(this)
        app.container.shoppingOpen=true
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        try { core=GrocerySession.open(this) } catch(e:Exception) {
            setContentView(ui.text("Grocery couldn’t open your saved list. No data was reset.",18f).apply{setPadding(ui.dp(24),ui.dp(48),ui.dp(24),0)})
            ShopLook.fitSystemBars(this)
            return
        }
        planner=PlannerSession.open(this)
        planning=PlannerDialogs(this,core,planner,{render()},::say)
        savedInstanceState?.getStringArrayList("selected")?.let(selected::addAll)
        savedInstanceState?.getString("draft")?.let { draft=TextFieldValue(it,TextRange(it.length)) }
        render()
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            val c=app.container
            val theme by c.prefs.theme.collectAsState()
            val motion by c.prefs.motion.collectAsState()
            val glow by c.prefs.glowGuide.collectAsState()
            TouchRecipeTheme(theme,motion==MotionPref.REDUCED||systemReducedMotion(this),glow) {
                CompositionLocalProvider(LocalArt provides c.art,LocalSnack provides messages) {
                    ShopScreen(page,plan,draft,{draft=it},{ Suggest.list(core.state,it.substringAfterLast(',').trim()) },fresh,messages,actions,list)
                    ordering?.let { AisleOrder(it,{ordering=null},::placeAisle,{ mutate{core.usualOrder()};ordering=core.aisles() }) }
                }
            }
        }
        keepAwake()
        // A weekly list made with an earlier version moves over the first time the list is opened.
        scope.launch { try { app.container.migrateEarlierList();render() } catch(e:Exception) { say("Couldn’t bring over your earlier list. It’s still saved.") } }
    }
    override fun onSaveInstanceState(outState:Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList("selected",ArrayList(selected))
        outState.putString("draft",draft.text)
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
        if(::planning.isInitialized) { keepAwake();render();readPlan() }
    }
    override fun onStop() {
        voice?.pause()
        super.onStop()
    }
    override fun onDestroy() {
        voice?.close()
        scope.cancel()
        super.onDestroy()
    }
    private val letSleep=Runnable { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    private var touchedAt=0L
    /** As in Cook Mode: a list forgotten on the counter lets the phone sleep an hour after the last touch. */
    private fun keepAwake() {
        window.decorView.removeCallbacks(letSleep)
        if(prefs.getBoolean("keep_awake",false)) { window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);window.decorView.postDelayed(letSleep,AWAKE_MS) } else letSleep.run()
    }
    override fun onUserInteraction() {
        super.onUserInteraction()
        val now=android.os.SystemClock.elapsedRealtime()
        if(now-touchedAt>20_000) { touchedAt=now;keepAwake() }
    }

    // ---- What the page asks for -------------------------------------------------------------

    private val actions=object:ShopActions {
        override fun back() = leave()
        override fun undo() = undoLast()
        override fun share() = shareList()
        override fun menu() = mainMenu()
        override fun money() = spendingMenu()
        override fun week() = addPlannedMeals()
        override fun planner() = openRecipeApp("planner")
        override fun recipes() = openRecipeApp("collection")
        override fun open(key:String) = details(key)
        override fun check(key:String) { core.state.lines[key]?.takeUnless{it.trashed}?.let(::tickOff) }
        override fun select(keys:Set<String>,on:Boolean) { if(on) selected.addAll(keys) else selected.removeAll(keys);render() }
        override fun clearSelection() { selected.clear();render() }
        override fun apply(action:String) = applyAction(ShopAction.valueOf(action))
        override fun add() = quickAdd()
        override fun suggestion(name:String) {
            val kept=if(draft.text.contains(',')) draft.text.substringBeforeLast(',')+", " else ""
            draft=TextFieldValue(kept+name);quickAdd()
        }
        override fun voice() = startVoice()
        override fun scan() = openScan(false)
        override fun receipt() = openScan(true)
        override fun stores() = storesMenu()
        override fun coupons() = openCoupons()
        override fun paste() = pasteList()
        override fun clearChecked() = finishTrip()
        override fun staples() = addStaples()
        override fun directions(store:String) { this@ShoppingActivity.planner.store(store)?.let(planning::directions) }
        override fun call(store:String) { this@ShoppingActivity.planner.store(store)?.let(planning::call) }
        override fun website(store:String) { this@ShoppingActivity.planner.store(store)?.let(planning::website) }
    }

    // ---- Touch Recipe -----------------------------------------------------------------------

    private fun leave() { app.container.shoppingOpen=false;finish() }
    /** Returns to a recipe screen. */
    private fun openRecipeApp(route:String) {
        app.container.shoppingOpen=false
        startActivity(Intent(this,MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE,route)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
    /** Whether this week's planned meals are on the list yet, for the line under the title. */
    private fun readPlan() { scope.launch { plan=try { ShopPages.week(app.container.repo,app.container.prefs,app.container.selectedWeek.value) } catch(e:Exception) { null } } }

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
                val before=core.state
                val r=c.shopWeek(week)
                lightUp(before);render();readPlan()
                val parts=listOfNotNull(if(r.added>0)"${r.added} added" else null,if(r.removed>0)"${r.removed} removed" else null)
                if(parts.isEmpty()) say("The list already matches ${meals.size} planned "+(if(meals.size==1)"meal" else "meals"))
                else undoable("Meal plan: "+parts.joinToString(", "))
            } catch(e:Exception) { say("Couldn’t save the change. The list wasn’t changed.") }
        }
    }
    private fun closeKeyboard() {
        currentFocus?.let { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it.windowToken,0) }
    }

    // ---- Changes ----------------------------------------------------------------------------

    private fun mutate(done:String?=null,show:Boolean=false,block:()->Boolean):Boolean {
        val before=core.state
        try {
            if(block()) {
                if(show) lightUp(before)
                render()
                if(done!=null) undoable(done)
                return true
            }
            say("No change")
        } catch(e:Exception) { say("Couldn’t save the change. The list wasn’t changed.") }
        return false
    }
    private fun undoLast() {
        val what=core.latest
        if(what==null) { say("Nothing to undo yet");return }
        try {
            settling.clear()
            core.undo()
            // The planner keeps note of what it has sent here. Taken back, the week's meals are waiting to be added again.
            if(what=="Add planned meals") { app.container.prefs.setShoppedPlan(app.container.selectedWeek.value.toString(),null);readPlan() }
            render();say("Undid: "+what.lowercase())
        } catch(e:Exception) { say("Couldn’t save the change. The list wasn’t changed.") }
    }
    private fun lightUp(before:GroceryState) {
        fresh=core.state.lines.filter{(key,line)->!line.trashed && !line.checked && line!=before.lines[key]}.keys.toSet()
        calm?.cancel();calm=scope.launch{delay(2600);fresh=emptySet()}
    }
    private fun quickAdd() {
        val parsed=Parse.quick(draft.text)
        if(parsed.isEmpty()) { say("Type an item first");return }
        val what=if(parsed.size==1) ShopPages.say(parsed[0].raw,parsed[0].original,listOf(Total(parsed[0].quantity,parsed[0].unit))).name.replaceFirstChar{it.uppercase()} else "${parsed.size} items"
        if(mutate("Added $what",show=true) { core.add(parsed) }) draft=TextFieldValue()
    }
    private fun pasteList(prefill:String="",source:String="Batch") {
        val input=ui.field("2 cups flour\n3 tbsp flour\n6 eggs",prefill).apply {
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity=Gravity.TOP;minLines=5;maxLines=10
        }
        ui.form("Paste a list",input,"Add batch","One item per line. The whole batch can be removed later in Rescue.") {
            val lines=input.text.toString().split(Regex("[\\n;]+")).filter { it.isNotBlank() }
            val parsed=lines.mapNotNull(Parse::item)
            if(parsed.isEmpty() || parsed.size!=lines.size || parsed.size>250) {
                input.error="Check the quantities and keep the batch under 251 lines.";false
            } else mutate("Added ${parsed.size} items",show=true) { core.add(parsed,"$source ${DateFormat.getDateTimeInstance().format(Date())} · ${System.currentTimeMillis()%100000}") }   // not written down: the list stays in the form
        }
    }

    // ---- List -------------------------------------------------------------------------------

    private fun render() {
        val all=core.live()
        val savedStores=planner.stores()
        val savedProducts=planner.products()
        val purchases=planner.purchases()
        val quotes=planner.allQuotes()
        val prices=all.associate { r -> r.key to PlannerRules.estimate(r,savedStores,savedProducts,purchases,
            core.state.receipts,quotes[r.priceScope] ?: PlanQuotes()) }
        val showHave=prefs.getBoolean("show_have",true)
        selected.retainAll(all.filter{showHave||!it.allHave()||it.checked}.mapTo(hashSetOf()) { it.key })
        settling.retainAll(all.filter{it.checked}.mapTo(hashSetOf()) { it.key })
        val since=planner.tripStart()
        val spent=purchases.filter{it.receivedAt>=since}.sumOf{batch->batch.lines.sumOf{it.cents}}+
            core.state.receipts.filter{it.time>=since}.sumOf{it.cents}
        page=ShopPages.page(core,savedStores,savedProducts,prices,selected,settling,showHave,spent,prefs.getLong("budget_cents",0L))
    }

    private fun tickOff(r:Line) {
        if(r.allHave()&&!r.checked) { planning.have(r);return }
        ui.tick(window.decorView)
        val name=r.label.replaceFirstChar{it.uppercase()}
        if(r.checked) { settling.remove(r.key);mutate("$name back on the list") { core.unstrike(r.key) };return }
        settling+=r.key
        if(!mutate("$name in the cart") { core.strike(r.key,System.currentTimeMillis()) }) { settling.remove(r.key);render();return }
        settle?.cancel()
        settle=scope.launch { delay(SETTLE);settling.clear();render() }
    }

    private fun applyAction(action:ShopAction) {
        val keys=selected.toSet()
        if(keys.isEmpty()) return
        val n=keys.size
        when(action){
            ShopAction.CHECK -> {selected.clear();mutate("$n in the cart"){core.strikeAll(keys,System.currentTimeMillis())};render()}
            ShopAction.AISLE -> moveAisle(keys)
            ShopAction.STAPLE -> mutate("Marked $n as staples") {core.staple(keys)}
            ShopAction.UNSTAPLE -> mutate("Removed staple mark") {core.unStaple(keys)}
            ShopAction.TRASH -> {selected.clear();mutate("Moved $n to trash") {core.trash(keys)}}
            ShopAction.HAVE -> mutate("Marked $n as at home") {core.setHaveAll(keys,true)}
            ShopAction.NEED -> mutate("Back on the list") {core.setHaveAll(keys,false)}
            ShopAction.BOUGHT -> ui.info("Last bought",keys.joinToString("\n") { k ->
                "${core.state.lines[k]?.label ?: k}: ${core.state.dates[k]?.let(::date) ?: "not yet checked off"}"
            })
        }
    }
    private fun placeAisle(name:String,by:Int) {
        val all=core.aisles().toMutableList();val from=all.indexOf(name);val to=from+by
        if(from<0 || to !in all.indices) return
        all.add(to,all.removeAt(from))
        mutate{core.orderAisles(all)};ordering=core.aisles()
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
            })+aisles.map { a -> Ui.Item(Aisles.title(a),aisle=a) { mutate("Moved to ${Aisles.title(a)}") { core.move(keys,a) } } })
    }
    private fun date(t:Long)=ShopPages.date(t)

    // ---- One item ---------------------------------------------------------------------------

    private fun details(key:String) {
        val r=core.state.lines[key] ?: return
        val q=r.quantities()
        val name=ShopPages.say(r.label,r.portions.firstOrNull()?.original,q.groups).name.replaceFirstChar{it.uppercase()}
        val items=mutableListOf<Ui.Item>()
        if(r.checked) items+=Ui.Item("Put back on the list",icon=R.drawable.ic_undo){tickOff(r)}
        else {
            items+=Ui.Item("Check off",icon=R.drawable.ic_check){ if(r.allHave()) say("Already at home. Choose Need all first.") else tickOff(r) }
            items+=Ui.Item("Already have…","Mark all or part as at home",R.drawable.ic_home){planning.have(r)}
        }
        r.portions.mapNotNull{it.mealOrigin}.distinctBy{it.recipeId}.take(3).forEach { o ->
            items+=Ui.Item("Open "+o.recipeName,"Recipe",R.drawable.ic_book){openRecipeApp("detail/"+android.net.Uri.encode(o.recipeId))}
        }
        items+=Ui.Item("Rename…",icon=R.drawable.ic_edit){rename(r)}
        items+=Ui.Item("Move aisle…",Aisles.title(r.aisle),R.drawable.ic_sign){moveAisle(setOf(key))}
        items+=if(r.staple) Ui.Item("Remove staple","No longer a regular buy",R.drawable.ic_star){mutate("Removed staple mark"){core.unStaple(setOf(key))}}
            else Ui.Item("Make it a staple","Re-add all staples with one tap",R.drawable.ic_star){mutate("$name is a staple"){core.staple(setOf(key))}}
        items+=Ui.Item("Price, store and product…",null,R.drawable.ic_coin){pricing(r)}
        items+=Ui.Item("More…","Units, pantry, split, select",R.drawable.ic_more){advanced(r)}
        items+=Ui.Item("Delete",icon=R.drawable.ic_trash,danger=true){selected.remove(key);mutate("$name moved to trash"){core.trash(setOf(key))}}
        val only=q.groups.singleOrNull()?.takeIf{!r.checked}
        ui.sheet(name,listOf(if(only==null) ShopPages.amounts(q.groups) else null,Aisles.title(r.aisle),core.state.dates[key]?.let{"last bought "+date(it)}).filterNotNull().joinToString(" · "),items) { box,dialog ->
            if(only!=null) box.addView(stepper(r,only,dialog),ui.lp(left=8,top=12,right=8,bottom=2))
        }
    }

    private fun stepper(r:Line,start:Total,dialog:android.app.Dialog):View {
        val key=r.key
        val bar=ui.row().apply{background=ui.painted(ui.sage,16,seed=4);setPadding(ui.dp(6),ui.dp(5),ui.dp(6),ui.dp(5))}
        var total=start
        val value=ui.text("",20f,ui.heading,true).apply{gravity=Gravity.CENTER;accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE;tooltipText="Type the amount"}
        fun show() { value.text=ShopPages.say(r.label,r.portions.firstOrNull()?.original,listOf(total)).amount.ifEmpty{"1"} }
        fun change(delta:Int) {
            val next=total.amount+BigDecimal(delta)
            if(next.signum()<=0) return
            try {
                if(core.replace(key,total.unit.basis,next,total.unit)) { total=total.copy(amount=next);show();render();ui.tick(value) }
            } catch(e:Exception) { say("Couldn’t save the change.") }
        }
        bar.addView(ui.icon(R.drawable.ic_minus,"One less"){change(-1)},ui.lp(ui.dp(52),ui.dp(52)))
        bar.addView(value,ui.lp(0,-1,1f))
        bar.addView(ui.icon(R.drawable.ic_add,"One more"){change(1)},ui.lp(ui.dp(52),ui.dp(52)))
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
        val items=mutableListOf(Ui.Item(if(r.key in selected) "Leave out" else "Pick","Do something with several items at once",R.drawable.ic_check){actions.select(setOf(r.key),r.key !in selected)})
        items+=Ui.Item("Correct quantity",ShopPages.amounts(q.groups)){correctQuantity(r)}
        if(units.size>1) items+=Ui.Item("Display units"){
            planning.choose("Display units · ${ShopPages.amounts(q.groups)}",units.map{it.label}){j->mutate { core.override(r.key,units[j]) }}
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
        items+=Ui.Item("Meal Planner","Plan the week’s cooking",R.drawable.ic_calendar){openRecipeApp("planner")}
        items+=Ui.Item("My recipes","Add ingredients from any recipe",R.drawable.ic_book){openRecipeApp("collection")}
        items+=Ui.Item("Order of the aisles","The way your store has them",R.drawable.ic_sign){ordering=core.aisles()}
        items+=Ui.Item("Budget and spending",null,R.drawable.ic_coin){spendingMenu()}
        items+=Ui.Item("Rescue","Undo, trash, batches, barcodes",R.drawable.ic_undo){rescue()}
        items+=Ui.Item(if(awake) "Let the screen sleep" else "Keep screen on while shopping",null,R.drawable.ic_torch){
            prefs.edit().putBoolean("keep_awake",!awake).apply();keepAwake();say(if(awake) "Screen can sleep again" else "Screen will stay on")
        }
        items+=Ui.Item(if(show)"Hide items you have at home" else "Show items you have at home",null,R.drawable.ic_home){
            prefs.edit().putBoolean("show_have",!show).apply();render()
        }
        items+=Ui.Item("Back up to a file","List, history, prices and coupons",R.drawable.ic_share){startBackup()}
        items+=Ui.Item("Restore from a backup",null,R.drawable.ic_clock){startRestore()}
        ui.sheet("Shopping list",null,items)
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
            mutate("Added ${picked.size} "+(if(picked.size==1) "staple" else "staples"),show=true) {
                core.add(picked.map{Input(it.label,BigDecimal.ONE,UnitSize.EACH,it.label)},"Staples · "+System.currentTimeMillis())
            }
        }
    }

    private fun finishTrip() {
        val n=core.live().count{it.checked}
        ui.confirm("Clear what’s in the cart?",(if(n==0)"Nothing is checked off yet; " else "The $n checked-off "+(if(n==1)"item moves" else "items move")+" to Trash and ")+
            "spending starts again at zero. What you still need and your price history stay.","Clear") {
            try {
                settling.clear()
                // Only offer Undo when the list itself changed; otherwise it would undo something unrelated.
                val moved=core.startNextTrip()
                planner.startTrip();render()
                if(moved) undoable("Trip finished") else say("New trip started")
            } catch(e:Exception) { say("Couldn’t save the change. The list wasn’t changed.") }
        }
    }

    private fun shareList() {
        val open=core.live().filter{!it.checked&&!it.allHave()}
        if(open.isEmpty()) { say("Nothing to share yet");return }
        val send=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,Suggest.shareText(open))
        startActivity(sendWindow(this,send,"Share grocery list"))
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
                    removed.map { "${it.label} · ${ShopPages.amounts(it.quantities().groups)}" }) { j -> mutate("Restored ${removed[j].label}") { core.restore(setOf(removed[j].key)) } }
            },
            Ui.Item("Remove an imported batch","${sources.size} batches",R.drawable.ic_close){
                if(sources.isEmpty()) say("No removable batches") else planning.choose("Remove contributions from",sources){ j -> mutate("Batch removed") { core.removeSource(sources[j]) } }
            },
            Ui.Item("Restock suggestions","Low pantry items",R.drawable.ic_cart){restock()},
            Ui.Item("Forget barcode matches",null,R.drawable.ic_scan){
                ui.confirm("Forget learned barcodes?","Your grocery items and receipt prices will stay.","Forget"){if(mutate {core.clearCodeMappings();planner.clearBarcodes();true}) say("Barcodes forgotten")}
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
        } catch(e:Exception) { ui.info("Backup failed",if(BackupManager.outOfSpace(e)) "There isn’t enough free space for this file." else "The file couldn’t be written.") }
    }
    private fun readBackup(uri:android.net.Uri) {
        ui.confirm("Replace everything with this backup?","Your current list, history, prices and coupons will be replaced.","Restore") {
            try {
                val json=requireNotNull(contentResolver.openInputStream(uri)){"The file couldn’t be read."}.use(Backup::readBounded)
                val budget=Backup.restore(this,json)
                prefs.edit().putLong("budget_cents",budget).apply()
                GrocerySession.close();PlannerSession.reset()
                selected.clear()
                recreate()
                Toast.makeText(this,"Backup restored",Toast.LENGTH_SHORT).show()
            } catch(e:Exception) { ui.info("Restore failed",(when { BackupManager.outOfSpace(e)->"There isn’t enough free space on this phone.";e is IllegalArgumentException->e.message;else->"The file couldn’t be read." })+" Your current data wasn’t changed.") }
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
        voice?.close()
        voice=VoiceAdd(this,ui,
            review={ found -> pasteList(found.joinToString("\n") {it.original},"Voice") },
            nothing={ say("Didn’t catch any items.") },
            unavailable=::noVoice).also { it.show() }
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode!=MIC) return
        if(grantResults.firstOrNull()==android.content.pm.PackageManager.PERMISSION_GRANTED) startVoice()
        else noVoice("Microphone permission is off. You can turn it on in Android settings.")
    }

    private fun say(text:String) { scope.launch { messages.say(text) } }
    private fun undoable(text:String) { scope.launch { messages.undoable(text) { undoLast() } } }

    private companion object {
        /** How long something ticked off keeps its place after the last tick. */
        const val SETTLE=1100L
    }
}
