package com.mundymorning.touchrecipe.shop

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class Coupon(
    val id:String=UUID.randomUUID().toString(), val title:String="", val terms:String="",
    val store:String="", val item:String="", val expires:String="", val link:String="",
    val paper:Boolean=false, val activated:Boolean=false, val used:Boolean=false
)
internal class CouponStore(context:Context) {
    private val directory=File(context.filesDir,"coupon-wallet").apply { mkdirs() }
    private val index=AtomicFile(File(directory,"index.json"))
    fun image(c:Coupon):File {
        require(runCatching { UUID.fromString(c.id).toString()==c.id }.getOrDefault(false))
        return File(directory,c.id+".image")
    }
    fun read():List<Coupon> {
        val raw=try { index.readFully().toString(Charsets.UTF_8) } catch(_:java.io.FileNotFoundException){return emptyList()}
        val a=JSONArray(raw)
        return (0 until a.length()).map { parse(a.getJSONObject(it)) }
    }
    fun parse(o:JSONObject)=Coupon(o.getString("id"),o.optString("title"),o.optString("terms"),o.optString("store"),o.optString("item"),
        o.optString("expires"),o.optString("link"),o.optBoolean("paper"),o.optBoolean("activated"),o.optBoolean("used"))
    fun json(c:Coupon):JSONObject=JSONObject().put("id",c.id).put("title",c.title).put("terms",c.terms)
        .put("store",c.store).put("item",c.item).put("expires",c.expires).put("link",c.link)
        .put("paper",c.paper).put("activated",c.activated).put("used",c.used)
    /** All of them at once. What needs room is done before [work]; they only take their place when [work] has come to its end. */
    fun replace(all:List<Coupon>,work:()->Unit)=write(all,work)
    fun save(c:Coupon) {
        val all=read()
        write(if (all.any { it.id==c.id }) all.map { if(it.id==c.id)c else it } else all+c)
    }
    fun delete(c:Coupon) { write(read().filterNot { it.id==c.id }); image(c).delete() }
    private fun write(c:List<Coupon>,work:()->Unit={}) {
        val a=JSONArray(c.map(::json))
        val out=index.startWrite()
        try {out.write(a.toString().toByteArray(Charsets.UTF_8));work();index.finishWrite(out)}
        catch(e:Exception){index.failWrite(out);throw e}
    }
}
