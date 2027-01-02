package com.mundymorning.touchrecipe.shop

import android.content.ContentValues
import android.content.Context
import android.util.Base64
import com.mundymorning.touchrecipe.data.SafeFiles
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A single portable JSON file holding the list, history, stores, prices and coupons. */
internal object Backup {
    private const val FORMAT="touch-grocery-backup"
    private const val MAX_BYTES=96*1024*1024
    private val tables=mapOf("item" to listOf("k","trashed","body"),"receipt" to listOf("seq","body"),
        "meta" to listOf("k","body"),"planner" to listOf("kind","k","body"))

    fun write(context:Context,budgetCents:Long,out:java.io.OutputStream) {
        val helper=GroceryStore(context.applicationContext)
        val root=JSONObject().put("format",FORMAT).put("version",1).put("budgetCents",budgetCents)
        helper.whileOpen {
            for((table,columns) in tables) {
                val rows=JSONArray()
                it.readableDatabase.query(table,columns.toTypedArray(),null,null,null,null,null).use { c ->
                    while(c.moveToNext()) rows.put(JSONObject().apply { columns.forEachIndexed { i,n -> put(n,c.getString(i)) } })
                }
                root.put(table,rows)
            }
        }
        val wallet=CouponStore(context)
        root.put("coupons",JSONArray(wallet.read().map { coupon ->
            val image=wallet.image(coupon)
            wallet.json(coupon).put("image",if(image.isFile)Base64.encodeToString(image.readBytes(),Base64.NO_WRAP) else "")
        }))
        out.write(root.toString().toByteArray(Charsets.UTF_8))
        out.flush()
    }

    fun readBounded(input:java.io.InputStream):String {
        val bytes=java.io.ByteArrayOutputStream()
        val buf=ByteArray(16384)
        while(true) {
            val n=input.read(buf);if(n<0)break
            require(bytes.size()+n<=MAX_BYTES){"That file is too large to be a shopping-list backup."}
            bytes.write(buf,0,n)
        }
        return bytes.toString("UTF-8")
    }

    /**
     * Replaces the current data with a backup. The database swap is one transaction that is
     * only committed if the restored rows load, so a damaged file leaves existing data alone.
     * Returns the saved budget. The caller must reopen GrocerySession afterwards.
     */
    fun restore(context:Context,json:String):Long {
        val root=runCatching{JSONObject(json)}.getOrNull()
        require(root!=null && root.optString("format")==FORMAT && root.optInt("version")==1){"This isn’t a shopping-list backup file."}
        val coupons=root.getJSONArray("coupons")
        val wallet=CouponStore(context)
        val images=(0 until coupons.length()).map { i ->
            val o=coupons.getJSONObject(i)
            val coupon=wallet.parse(o)
            require(runCatching{UUID.fromString(coupon.id).toString()==coupon.id}.getOrDefault(false)){"The backup has a damaged coupon."}
            coupon to Base64.decode(o.optString("image"),Base64.DEFAULT)
        }
        // The pictures first: they are what a full phone has no room for, and then nothing else has been touched. What is here now goes last.
        val added=mutableListOf<java.io.File>()
        try {
            for((coupon,bytes) in images) {
                val f=wallet.image(coupon)
                if(bytes.isEmpty()||f.length()==bytes.size.toLong())continue
                if(!f.exists())added+=f
                SafeFiles.write(f,bytes)
            }
            GroceryStore(context.applicationContext).whileOpen { helper ->
                val db=helper.writableDatabase
                db.beginTransaction()
                try {
                    for((table,columns) in tables) {
                        db.delete(table,null,null)
                        val rows=root.getJSONArray(table)
                        for(i in 0 until rows.length()) {
                            val o=rows.getJSONObject(i)
                            check(db.insert(table,null,ContentValues().apply { columns.forEach { put(it,o.getString(it)) } })!=-1L)
                        }
                    }
                    helper.load()
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
            }
        } catch(e:Exception) { added.forEach{it.delete()};throw e }
        val old=runCatching{wallet.read()}.getOrDefault(emptyList())
        wallet.replace(images.map{it.first})
        val kept=images.mapTo(hashSetOf()){it.first.id}
        old.filterNot{it.id in kept}.forEach { runCatching{wallet.image(it).delete()} }
        return root.optLong("budgetCents",0L)
    }
}
