package com.mundymorning.touchrecipe.shop

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.util.UUID

object PlannerSession {
    @Volatile private var planner:PlannerRepo?=null
    fun open(context:Context):PlannerRepo=planner ?: synchronized(this){
        planner ?: PlannerRepo(context.applicationContext).also{planner=it}
    }
    fun reset(){synchronized(this){planner=null}}
}

object ShopLinks {
    fun website(value:String?):Uri? {
        val s=value?.trim()?.takeIf{it.isNotEmpty()&&it.length<=2048} ?: return null
        val u=Uri.parse(if(s.contains("://"))s else "https://"+s)
        return u.takeIf{it.scheme in setOf("https","http") && !it.host.isNullOrBlank() && it.userInfo==null &&
            it.host!!.contains('.') && s.none{c->c.isWhitespace()||c=='\\'}}
    }
    fun dial(phone:String?):Uri? {
        val n=phone?.trim()?.takeIf{it.length in 3..45 && it.all{c->c.isDigit()||c in "+ -()."}} ?: return null
        return Uri.fromParts("tel",n,null)
    }
    fun directions(s:ShopStore):Uri? {
        val q=s.mapLocation?.trim()?.takeIf{it.isNotBlank()} ?: s.address?.trim()?.takeIf{it.isNotBlank()}?.let{s.name+" "+it} ?: return null
        return Uri.parse("geo:0,0?q="+Uri.encode(q))
    }
}

class PlannerRepo(private val context:Context){
    private val helper=GroceryStore(context)
    private fun opt(o:JSONObject,k:String)=o.optString(k,"").trim().ifBlank{null}
    private fun optLong(o:JSONObject,k:String)=if(o.has(k)&&!o.isNull(k))o.getLong(k) else null
    private fun qty(o:JSONObject,k:String)=opt(o,k)?.toBigDecimalOrNull()
    private fun unit(o:JSONObject,k:String)=opt(o,k)?.let{runCatching{UnitSize.valueOf(it)}.getOrNull()}
    private fun get(kind:String,key:String):JSONObject? =
        helper.readableDatabase.query("planner",arrayOf("body"),"kind=? AND k=?",arrayOf(kind,key),null,null,null).use{
            if(it.moveToFirst())JSONObject(it.getString(0)) else null
        }
    private fun all(kind:String):List<Pair<String,JSONObject>> =
        helper.readableDatabase.query("planner",arrayOf("k","body"),"kind=?",arrayOf(kind),null,null,null).use{
            buildList {while(it.moveToNext())add(it.getString(0) to JSONObject(it.getString(1)))}
        }
    private fun put(kind:String,key:String,body:JSONObject,replace:Boolean=true):Boolean=
        helper.writableDatabase.insertWithOnConflict("planner",null,ContentValues().apply {
            put("kind",kind);put("k",key);put("body",body.toString())
        },if(replace)SQLiteDatabase.CONFLICT_REPLACE else SQLiteDatabase.CONFLICT_IGNORE)!=-1L
    private fun bounded(s:String?,max:Int=200)= s?.trim()?.ifBlank{null}?.take(max)
    private fun readStore(k:String,o:JSONObject)=ShopStore(k,o.getString("name"),opt(o,"address"),opt(o,"phone"),opt(o,"website"),opt(o,"map"))
    fun store(id:String?):ShopStore?=id?.let{k->get("store",k)?.let{readStore(k,it)}}
    fun stores()=all("store").map{(k,v)->readStore(k,v)}.sortedBy{it.name.lowercase()+" "+it.address.orEmpty()}
    fun saveStore(value:ShopStore):Boolean {
        val name=bounded(value.name,90) ?: return false
        return put("store",value.id,JSONObject().put("name",name).put("address",bounded(value.address))
            .put("phone",bounded(value.phone,45)).put("website",ShopLinks.website(value.website)?.toString())
            .put("map",bounded(value.mapLocation,180)))
    }
    fun deleteStore(id:String)=helper.writableDatabase.delete("planner","kind=? AND k=?",arrayOf("store",id))>0
    private fun readProduct(k:String,o:JSONObject)=Product(k,o.getString("name"),opt(o,"ingredient"),opt(o,"code"),opt(o,"brand"),opt(o,"size"),opt(o,"variant"))
    fun products()=all("product").map{(k,v)->readProduct(k,v)}.sortedBy{it.name.lowercase()}
    fun product(id:String?):Product?=id?.let{k->get("product",k)?.let{readProduct(k,it)}}
    fun productForCode(code:String)=Smart.productCode(code)?.let{raw->product("gtin:"+raw)?.takeIf{it.code==raw}}
    fun identifyProduct(code:String,name:String,brand:String?,size:String?,variant:String?,ingredientKey:String?):String {
        val identity=Smart.productCode(code) ?: error("This code is not a validated product barcode.")
        val id="gtin:"+identity
        val old=product(id)
        return saveProduct(Product(id,bounded(name) ?: old?.name ?: error("Enter the product name."),
            bounded(ingredientKey) ?: old?.ingredientKey,identity,bounded(brand) ?: old?.brand,
            bounded(size) ?: old?.size,bounded(variant) ?: old?.variant))
    }
    fun saveProduct(p:Product):String {
        val id=p.id.ifBlank{UUID.randomUUID().toString()}
        require(bounded(p.name)!=null){"Enter the product name."}
        check(put("product",id,JSONObject().put("name",bounded(p.name)).put("ingredient",bounded(p.ingredientKey))
            .put("code",Smart.productCode(p.code)).put("brand",bounded(p.brand)).put("size",bounded(p.size)).put("variant",bounded(p.variant))))
        return id
    }
    fun clearBarcodes() {
        // Keep product IDs and purchase associations; remove only scanner bindings. A subsequent confirmation can restore it.
        for(p in products().filter{it.code!=null})saveProduct(p.copy(code=null))
    }
    private fun offer(o:JSONObject)=PlanOffer(o.getString("name"),opt(o,"brand"),opt(o,"variant"),opt(o,"size"),optLong(o,"cents"),
        PriceBasis.valueOf(o.getString("basis")),qty(o,"qty"),unit(o,"unit"),opt(o,"storeId"),opt(o,"url"),o.getLong("at"),opt(o,"conditions"))
    fun allQuotes():Map<String,PlanQuotes> {
        val browser=all("browser").associate{(k,v)->k to offer(v)}
        val manual=all("manual").associate{(k,v)->k to offer(v)}
        return (browser.keys+manual.keys).associateWith {PlanQuotes(manual[it],browser[it])}
    }
    private fun lineScope(key:String)=GrocerySession.open(context).state.lines[key]?.priceScope ?: key
    fun saveBrowserOffer(lineKey:String,offer:PlanOffer):Boolean {
        val existing=get("browser",lineScope(lineKey))?.let(::offer)
        val brief=if(offer.cents==null && existing?.cents!=null &&
            existing.name.equals(offer.name,true)&&existing.storeId==offer.storeId&&existing.packageSize==offer.packageSize)
            offer.copy(cents=existing.cents,basis=existing.basis,quantity=existing.quantity,unit=existing.unit,capturedAt=existing.capturedAt)
            else offer
        val line=GrocerySession.open(context).state.lines[lineKey]
        val one=line?.needed()?.singleOrNull()
        val scoped=if(brief.basis==PriceBasis.LINE&&one!=null)
            brief.copy(quantity=brief.quantity ?: one.amount,unit=brief.unit ?: one.unit) else brief
        return saveOffer("browser",lineKey,scoped)
    }
    fun saveManualOffer(lineKey:String,offer:PlanOffer):Boolean = saveOffer("manual",lineKey,offer)
    fun removeManualOffer(lineKey:String)=helper.writableDatabase.delete("planner","kind=? AND k=?",arrayOf("manual",lineScope(lineKey)))>0
    private fun saveOffer(kind:String,key:String,o:PlanOffer):Boolean {
        if(o.cents!=null && o.cents !in 0..10_000_000L)return false
        return put(kind,lineScope(key),JSONObject().put("name",bounded(o.name) ?: "Planned item")
            .put("brand",bounded(o.brand)).put("variant",bounded(o.variant)).put("size",bounded(o.packageSize))
            .put("cents",o.cents).put("basis",o.basis.name).put("qty",o.quantity?.toPlainString())
            .put("unit",o.unit?.name).put("storeId",bounded(o.storeId)).put("url",ShopLinks.website(o.url)?.toString())
            .put("at",o.capturedAt).put("conditions",bounded(o.conditions,600)))
    }
    fun receiptKnown(fingerprint:String)=get("purchase",fingerprint)!=null
    fun recordReceipt(fingerprint:String,store:String?,date:Long?,lines:List<PurchaseEntry>,storeId:String?=null):Boolean {
        if(fingerprint.isBlank() || fingerprint.length>160 || lines.isEmpty() || lines.size>100 || lines.any{it.name.isBlank()||it.cents !in 0..10_000_000L ||
            (it.quantity!=null && (it.quantity.signum()<=0 || it.quantity>BigDecimal("1000000"))) })return false
        val saved=JSONObject().put("store",bounded(store)).put("storeId",bounded(storeId)).put("date",date).put("recorded",System.currentTimeMillis())
            .put("lines",JSONArray(lines.map{r->JSONObject().put("name",bounded(r.name)).put("ingredient",bounded(r.ingredientKey) ?: Names.key(r.name))
                .put("code",Smart.productCode(r.code)).put("product",bounded(r.productId)).put("brand",bounded(r.brand))
                .put("size",bounded(r.size)).put("qty",r.quantity?.toPlainString()).put("unit",r.unit?.name)
                .put("cents",r.cents).put("discount",r.discountCents?.takeIf{it in 0..10_000_000L})
                .put("storeItem",r.storeItemId?.trim()?.takeIf{it.length in 1..32&&it.all{c->c.isLetterOrDigit()||c=='-' }})
                .put("lineKey",bounded(r.lineKey))}))
        return put("purchase",fingerprint,saved,replace=false)
    }
    fun purchases()=all("purchase").map{(k,o)->
        val data=o.getJSONArray("lines")
        PurchaseBatch(k,opt(o,"store"),optLong(o,"date"),o.getLong("recorded"),(0 until data.length()).map{i->
            val r=data.getJSONObject(i)
            PurchaseEntry(r.getString("name"),opt(r,"ingredient"),opt(r,"code"),opt(r,"product"),opt(r,"brand"),
                opt(r,"size"),qty(r,"qty"),unit(r,"unit"),r.getLong("cents"),optLong(r,"discount"),opt(r,"storeItem"),opt(r,"lineKey"))
        },opt(o,"storeId"))
    }.sortedByDescending{it.date ?: it.receivedAt}
    fun tripStart()=get("settings","trip")?.optLong("at",0L) ?: java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    fun startTrip()=put("settings","trip",JSONObject().put("at",System.currentTimeMillis()))
}
