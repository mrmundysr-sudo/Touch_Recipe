package com.mundymorning.touchrecipe.shop

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.math.BigDecimal
import java.text.DateFormat
import java.util.Date
import java.util.UUID

internal class PlannerDialogs(val a:Activity,val core:GroceryCore,val repo:PlannerRepo,val refresh:()->Unit,val note:(String)->Unit) {
    private val ui=Ui(a)
    fun choose(title:String,items:List<String>,pick:(Int)->Unit){
        if(items.isEmpty()){note("Nothing saved yet.");return}
        ui.sheet(title,items=items.mapIndexed{i,label->Ui.Item(label){safe{pick(i)}}})
    }
    fun safe(doIt:()->Unit){try{doIt()}catch(e:Exception){note(e.message ?: "Couldn’t save this change.")}}
    fun form(title:String,items:List<Triple<String,String?,Int>>,action:String,instructions:String?=null,save:(List<String?>)->Unit){
        val box=ui.column()
        val fs=items.map{(label,value,type)->
            box.addView(ui.text(label,13f,ui.muted),ui.lp(top=8,bottom=4))
            ui.field(label,value.orEmpty(),type).also{box.addView(it,ui.lp())}
        }
        ui.form(title,box,action,instructions){
            try{save(fs.map{it.text.toString().trim().ifBlank{null}});true}
            catch(e:Exception){note(e.message ?: "Couldn’t save this change.");false}
        }
    }
    fun storeLabel(s:ShopStore)=listOfNotNull(s.name,s.address).joinToString(" · ")
    fun editStore(s:ShopStore?=null) {
        val text=android.text.InputType.TYPE_CLASS_TEXT
        form(if(s==null)"Add a store branch" else "Edit store branch",listOf(
            Triple("Store name",s?.name,text),Triple("Branch or street address",s?.address,text),
            Triple("Phone",s?.phone,android.text.InputType.TYPE_CLASS_PHONE),
            Triple("Website",s?.website,text or android.text.InputType.TYPE_TEXT_VARIATION_URI),
            Triple("Map location or coordinates",s?.mapLocation,text)
        ),"Save","Only the store name is required."){
            val name=it[0] ?: error("Enter a store name.")
            require(it[2]==null || ShopLinks.dial(it[2])!=null){"Check the phone number."}
            require(it[3]==null || ShopLinks.website(it[3])!=null){"Use a web address like https://example.com."}
            check(repo.saveStore(ShopStore(s?.id ?: UUID.randomUUID().toString(),name,it[1],it[2],it[3],it[4])))
            refresh()
        }
    }
    fun allStores(){
        val stores=repo.stores()
        choose("Store branches",listOf("Add a store branch")+stores.map(::storeLabel)){i->
            if(i==0)editStore() else {
                val s=stores[i-1]
                choose(storeLabel(s),listOf("Directions","Call (opens dialer)","Website","Browse in Grocery Planner","Edit branch","Delete branch")){j->
                    when(j){0->directions(s);1->call(s);2->website(s);3->browse(s);4->editStore(s);5->deleteStore(s)}
                }
            }
        }
    }
    fun deleteStore(s:ShopStore){
        ui.confirm("Delete "+s.name+"?","Items assigned here move to Any store. Receipts and prices are kept.","Delete"){
            safe{
                core.state.lines.values.filter{it.storeId==s.id}.forEach{core.assign(it.key,null,it.productId)}
                repo.deleteStore(s.id);refresh()
            }
        }
    }
    fun browse(s:ShopStore?=null){
        a.startActivity(Intent(a,ImportActivity::class.java).putExtra("virtual",true)
            .putExtra("storeUrl",s?.website).putExtra("storeId",s?.id))
    }
    fun directions(s:ShopStore){
        launch(Intent.ACTION_VIEW, ShopLinks.directions(s),"Save the branch address or map location first.","No maps app is available.")
    }
    fun call(s:ShopStore){
        launch(Intent.ACTION_DIAL, ShopLinks.dial(s.phone),"Save a phone number first.","No phone dialer is available.")
    }
    fun website(s:ShopStore){
        launch(Intent.ACTION_VIEW, ShopLinks.website(s.website),"Save the store website first.","No web browser is available.")
    }
    private fun launch(action:String,uri:android.net.Uri?,missing:String,unavailable:String){
        if(uri==null){note(missing);return}
        try {a.startActivity(Intent(action,uri))} catch(_:android.content.ActivityNotFoundException){note(unavailable)}
    }
    fun assign(line:Line,part:Portion?=null){
        val stores=repo.stores()
        choose(if(part==null)"Shop for "+line.label+" at…" else "Move this contribution to…",
            listOf("Unassigned")+stores.map(::storeLabel)+listOf("Add a store branch")){i->
            if(i==stores.size+1)editStore()
            else{
                val id=stores.getOrNull(i-1)?.id
                if(part==null)core.assign(line.key,id,line.productId) else core.allocatePortion(line.key,part.id,id,line.productId)
                refresh()
            }
        }
    }
    fun pickProduct(line:Line){
        val products=repo.products().filter{it.ingredientKey==null||it.ingredientKey==line.ingredientKey}
        choose("Product for "+line.label,listOf("Any compatible product")+products.map{listOfNotNull(it.name,it.brand,it.size).distinct().joinToString(" · ")}+listOf("Enter a specific product")){i->
            if(i<=products.size){
                core.assign(line.key,line.storeId,products.getOrNull(i-1)?.id);refresh()
            }else {
                val text=android.text.InputType.TYPE_CLASS_TEXT
                form("Specific product",listOf(Triple("Product name",line.label,text),Triple("Brand",null,text),
                    Triple("Package size",null,text),Triple("Variant",null,text)),"Save"){
                    val id=repo.saveProduct(Product("",it[0] ?: error("Enter the product name."),line.ingredientKey,brand=it[1],size=it[2],variant=it[3]))
                    core.assign(line.key,line.storeId,id);refresh()
                }
            }
        }
    }
    fun have(line:Line){
        if(line.checked){note("This item is already checked off. Uncheck it first to change Have.");return}
        val groups=line.quantities().groups
        choose("Already at home · "+line.label,listOf("Have all","Need all")+groups.map {"Enter amount in "+it.unit.label}){i->
            when(i){
                0,1->{core.setHaveAll(setOf(line.key),i==0);refresh()}
                else->{
                    val g=groups[i-2]
                    val saved=line.have[g.unit.basis]?.divide(g.unit.factor,18,java.math.RoundingMode.HALF_UP)
                    form("Have · "+line.label,listOf(Triple("Amount in "+g.unit.label,saved?.pretty(),
                        android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL)),"Save","This is separate from the item’s pantry count. The plan needs "+g.amount.pretty()+" "+g.unit.label+"."){
                        val n=it[0]?.toBigDecimalOrNull() ?: BigDecimal.ZERO
                        core.setHave(line.key,g.unit,n);refresh()
                    }
                }
            }
        }
    }
    fun price(line:Line){
        val current=repo.allQuotes()[line.priceScope]?.manual
        choose("Price for this plan",listOf("Set whole-line total","Set price per unit","Set price per package","Remove my plan price")){i->
            if(i==3){repo.removeManualOffer(line.key);refresh()}
            else if(i==1)choose("Quoted unit",UnitSize.entries.map{it.label}){j->priceInput(line,PriceBasis.UNIT,UnitSize.entries[j],current)}
            else priceInput(line,if(i==0)PriceBasis.LINE else PriceBasis.PACKAGE,null,current)
        }
    }
    private fun priceInput(line:Line,basis:PriceBasis,unit:UnitSize?,old:PlanOffer?){
        val x=old?.takeIf{it.basis==basis&&it.unit==unit}?.cents?.let{BigDecimal(it).movePointLeft(2).toPlainString()}
        form("Set price for this plan",listOf(Triple("Price in dollars",x,
            android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL)),"Save",
            if(basis==PriceBasis.PACKAGE)"Package quotes only price quantities entered in packs. No unit count is inferred." else "This does not change your receipt history."){
            val cost=it[0]?.toBigDecimalOrNull() ?: error("Enter a price.")
            require(cost.signum()>=0&&cost<=BigDecimal("100000")){"Check the price."}
            val n=cost.movePointRight(2).setScale(0,java.math.RoundingMode.HALF_UP).longValueExact()
            val single=line.needed().singleOrNull()
            check(repo.saveManualOffer(line.key,PlanOffer(line.label,cents=n,basis=basis,
                quantity=if(basis==PriceBasis.LINE)single?.amount else null,unit=if(basis==PriceBasis.LINE)single?.unit else unit,storeId=line.storeId)))
            refresh()
        }
    }
    fun purchaseBank(){
        val records=repo.purchases()
        val legacy=core.state.receipts
        val products=repo.products()
        choose("Purchase bank",listOf("Reviewed receipts ("+records.size+")","Earlier receipt history ("+legacy.size+")","Saved products ("+products.size+")")){i->
            when(i){
                0->choose("Reviewed receipts",records.map{ b ->
                    listOfNotNull(b.date?.let(::date),b.store ?: repo.store(b.storeId)?.name,Smart.money(b.lines.sumOf{it.cents})).joinToString(" · ")
                }){j->
                    val b=records[j]
                    choose(b.store ?: repo.store(b.storeId)?.name ?: "Receipt · store not saved",b.lines.map{
                        it.name+" · "+Smart.money(it.cents)+(if(it.quantity!=null&&it.unit!=null)" for "+it.quantity.pretty()+" "+it.unit.label else " · quantity unknown")
                    }){k->
                        val p=b.lines[k]
                        val msg=listOfNotNull(p.brand,p.size,p.code?.let{"UPC/GTIN: "+it},p.storeItemId?.let{"Store item: "+it},
                            p.discountCents?.let{"Reported discount: "+Smart.money(it)}).joinToString("\n")
                        AlertDialog.Builder(a).setTitle(p.name).setMessage(msg.ifBlank{"No additional details saved."}).setPositiveButton("Done",null).show()
                    }
                }
                1->choose("Earlier matched receipt prices",legacy.asReversed().take(60).map{date(it.time)+" · "+it.store+" · "+it.key+" · "+Smart.money(it.cents)}){}
                2->choose("Saved products",products.map{listOfNotNull(it.name,it.brand,it.size,it.variant).distinct().joinToString(" · ")}){j->
                    val p=products[j]
                    val text=android.text.InputType.TYPE_CLASS_TEXT
                    form(p.name,listOf(Triple("Name",p.name,text),Triple("Brand",p.brand,text),Triple("Package size",p.size,text),Triple("Variant",p.variant,text)),"Save"){
                        repo.saveProduct(p.copy(name=it[0] ?: error("Enter the product name."),brand=it[1],size=it[2],variant=it[3]));refresh()
                    }
                }
            }
        }
    }
    private fun date(t:Long)=DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t))
}
