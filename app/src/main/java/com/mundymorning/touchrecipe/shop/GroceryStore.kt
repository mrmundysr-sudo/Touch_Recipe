package com.mundymorning.touchrecipe.shop

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

private fun <T> JSONObject.objectMap(f:(String)->T): Map<String,T> = keys().asSequence().associateWith(f)
/** Uses the store and closes it. Never Kotlin's "use" here: a database helper only became closeable that way in Android 10, and on 8 and 9 it fails when run. */
internal inline fun <T> GroceryStore.whileOpen(work: (GroceryStore) -> T): T = try { work(this) } finally { close() }

class GroceryStore(context: Context) : SQLiteOpenHelper(context,"grocery.db",null,2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE item(k TEXT PRIMARY KEY, trashed INTEGER NOT NULL CHECK(trashed IN (0,1)), body TEXT NOT NULL)")
        db.execSQL("CREATE TABLE receipt(seq INTEGER PRIMARY KEY, body TEXT NOT NULL)")
        db.execSQL("CREATE TABLE meta(k TEXT PRIMARY KEY, body TEXT NOT NULL)")
        createPlannerTables(db)
    }
    private fun createPlannerTables(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE IF NOT EXISTS planner(kind TEXT NOT NULL, k TEXT NOT NULL, body TEXT NOT NULL, PRIMARY KEY(kind,k))")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if(oldVersion<2 && newVersion>=2)createPlannerTables(db)
        check(newVersion==2){"Unsupported Grocery schema upgrade."}
    }
    fun load(): GroceryState {
        val db=readableDatabase
        val rows=linkedMapOf<String, Line>()
        val metadata=mutableMapOf<String,JSONObject>()
        db.query("item",arrayOf("k","trashed","body"),null,null,null,null,null).use { c ->
            while(c.moveToNext()) {
                val k=c.getString(0); val o=JSONObject(c.getString(2)); val ps=o.getJSONArray("parts"); val pref=o.getJSONObject("pref")
                rows[k]=Line(k,o.getString("label"),o.getString("aisle"),o.getBoolean("staple"),o.getBoolean("checked"),c.getInt(1)==1,
                    (0 until ps.length()).map { i -> ps.getJSONObject(i).let {
                        Portion(it.getString("id"),it.getString("src"),it.getString("raw"),it.getString("original"),
                            BigDecimal(it.getString("base")),UnitSize.valueOf(it.getString("unit")),MealImport.readOrigin(it.optJSONObject("mealOrigin")))
                    }},pref.objectMap { UnitSize.valueOf(pref.getString(it)) }.mapKeys { Basis.valueOf(it.key) },
                    if(o.has("previousBought")) o.getLong("previousBought") else null,BigDecimal(o.optString("pantryDebit","0")),o.optString("previousAisle").ifBlank { null },
                    o.optString("ingredientKey",k),o.optString("storeId").ifBlank { null },o.optString("productId").ifBlank { null },
                    o.optJSONObject("have")?.let{h->h.objectMap { BigDecimal(h.getString(it)) }.mapKeys{Basis.valueOf(it.key)}}.orEmpty(),
                    o.optString("priceScope",k))
            }
        }
        db.query("meta",arrayOf("k","body"),null,null,null,null,null).use { while(it.moveToNext()) metadata[it.getString(0)]=JSONObject(it.getString(1)) }
        val dates=metadata["dates"]?.let { o -> o.objectMap(o::getLong) }.orEmpty()
        val aisles=metadata["aisles"]?.let { o -> o.objectMap(o::getString) }.orEmpty()
        val rank=metadata["rank"]?.let { o -> o.objectMap(o::getLong) }.orEmpty()
        val codes=metadata["codes"]?.let { o -> o.objectMap { k -> o.getJSONObject(k).let {
            CodeLink(it.getString("key"),it.getBoolean("verified"))
        } } }.orEmpty()
        val pantry=metadata["pantry"]?.let { o -> o.objectMap { BigDecimal(o.getString(it)) } }.orEmpty()
        val receipts=mutableListOf<ReceiptObservation>()
        db.query("receipt",arrayOf("body"),null,null,null,null,"seq").use { c ->
            while(c.moveToNext()) JSONObject(c.getString(0)).let {
                receipts+=ReceiptObservation(it.getString("key"),it.getString("store"),it.getLong("cents"),BigDecimal(it.getString("qty")),
                    UnitSize.valueOf(it.getString("unit")),it.getLong("time"),it.optString("code").ifBlank { null })
            }
        }
        return GroceryState(rows,dates,aisles,rank,codes,receipts,pantry)
    }
    fun store(s: GroceryState) {
        val db=writableDatabase
        db.beginTransaction()
        try {
            val previous=linkedMapOf<String,Pair<Int,String>>()
            db.query("item",arrayOf("k","trashed","body"),null,null,null,null,null).use { c ->
                while(c.moveToNext()) previous[c.getString(0)] = c.getInt(1) to c.getString(2)
            }
            for(k in previous.keys - s.lines.keys) db.delete("item","k=?",arrayOf(k))
            for((k,r) in s.lines) {
                val j=JSONObject().put("label",r.label).put("aisle",r.aisle).put("staple",r.staple).put("checked",r.checked)
                    .put("pref",JSONObject(r.preferred.mapKeys { it.key.name }.mapValues { it.value.name }))
                    .put("previousBought",r.previousBought).put("pantryDebit",r.pantryDebit.toPlainString()).put("previousAisle",r.previousAisle)
                    .put("ingredientKey",r.ingredientKey).put("storeId",r.storeId).put("productId",r.productId).put("priceScope",r.priceScope)
                    .put("have",JSONObject(r.have.mapKeys{it.key.name}.mapValues{it.value.toPlainString()}))
                    .put("parts",JSONArray(r.portions.map { JSONObject().put("id",it.id).put("src",it.source)
                        .put("raw",it.raw).put("original",it.original).put("base",it.base.toPlainString()).put("unit",it.unit.name).put("mealOrigin",MealImport.originJson(it.mealOrigin)) })).toString()
                val tombstone=if(r.trashed) 1 else 0
                if(previous[k] == (tombstone to j)) continue
                check(db.insertWithOnConflict("item",null,ContentValues().apply { put("k",k);put("trashed",tombstone);put("body",j) },SQLiteDatabase.CONFLICT_REPLACE)!=-1L)
            }
            val extras=mapOf(
                "codes" to JSONObject(s.codes.mapValues { JSONObject().put("key",it.value.key).put("verified",it.value.receiptVerified) }),
                "pantry" to JSONObject(s.pantry.mapValues { it.value.toPlainString() }))
            for((k,v) in mapOf("dates" to JSONObject(s.dates), "aisles" to JSONObject(s.learnedAisles), "rank" to JSONObject(s.aisleRank)) + extras) {
                check(db.insertWithOnConflict("meta",null,ContentValues().apply { put("k",k);put("body",v.toString()) },SQLiteDatabase.CONFLICT_REPLACE)!=-1L)
            }
            val oldReceipts=mutableMapOf<Int,String>()
            db.query("receipt",arrayOf("seq","body"),null,null,null,null,null).use { c ->
                while(c.moveToNext()) oldReceipts[c.getInt(0)]=c.getString(1)
            }
            if(oldReceipts.size>s.receipts.size) db.delete("receipt","seq>=?",arrayOf(s.receipts.size.toString()))
            s.receipts.forEachIndexed { i,r ->
                val body=JSONObject().put("key",r.key).put("store",r.store).put("cents",r.cents).put("qty",r.quantity.toPlainString())
                    .put("unit",r.unit.name).put("time",r.time).put("code",r.code.orEmpty()).toString()
                if(oldReceipts[i]!=body) check(db.insertWithOnConflict("receipt",null,ContentValues().apply {
                    put("seq",i);put("body",body)
                },SQLiteDatabase.CONFLICT_REPLACE)!=-1L)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}



/** One process-local session shared by the shopping and camera surfaces. Never serialized. */
object GrocerySession {
    /** Deletes everything on the list, its history and prices (used by "Delete everything"). Nobody may open the list in between: they would keep the old one, and write to a file that is gone. */
    @Synchronized fun erase(context:Context) {
        close();context.deleteDatabase("grocery.db")
    }

    private var db:GroceryStore?=null
    private var core:GroceryCore?=null
    @Synchronized fun open(context:Context):GroceryCore {
        core?.let {return it}
        val store=GroceryStore(context.applicationContext)
        return try { GroceryCore(store.load().placed(),store::store).also { db=store;core=it } }
        catch(e:Exception) {store.close();throw e}
    }
    @Synchronized fun close() {core=null;db?.close();db=null}
}
