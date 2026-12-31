package com.mundymorning.touchrecipe.shop

import org.json.JSONObject
import java.math.BigDecimal
import java.util.UUID

data class MealOrigin(val planId:String,val mealId:String,val mealName:String,val recipeId:String,
    val recipeSlotId:String,val recipeName:String,val servings:String,val ingredientId:String,val signature:String,
    val variant:String="",val packageLabel:String="",
    /** "Salt to taste": on the list, but with no amount to add up. */ val unmeasured:Boolean=false)

data class MealIngredient(val input:Input,val origin:MealOrigin) {
    val id get() = "meal:" + UUID.nameUUIDFromBytes(listOf(origin.planId,origin.mealId,
        origin.recipeSlotId,origin.ingredientId).joinToString("\u0000").toByteArray(Charsets.UTF_8))
    val label get() = listOf(input.raw,origin.variant,origin.packageLabel).filter(String::isNotBlank).joinToString(" · ")
    val key get() = Names.key(label)
    val source get() = origin.mealName+" · "+origin.recipeName+" ("+origin.servings+" servings)"
}

object MealImport {
    private fun field(o:JSONObject,k:String,max:Int=160,optional:Boolean=false):String {
        val v=if(optional && !o.has(k)) "" else o.getString(k).trim()
        require(v.length<=max && (optional || v.isNotBlank()) && v.none(Char::isISOControl)) { "Invalid "+k+"." }
        return v
    }
    private fun id(o:JSONObject,k:String)=field(o,k,100).also { require(Regex("[A-Za-z0-9_.:-]{1,100}").matches(it)) {"Invalid ID."} }
    private fun number(s:String):BigDecimal {
        require(Regex("[0-9]{1,7}(?:\\.[0-9]{1,8})?").matches(s)) { "Use a positive decimal quantity." }
        return BigDecimal(s).stripTrailingZeros().also { require(it>BigDecimal.ZERO && it<=BigDecimal("1000000")) }
    }
    fun parse(json:String):List<MealIngredient> {
        require(json.length in 1..200_000) { "Meal data is empty or too large." }
        val root=JSONObject(json)
        require(root.getString("format")=="touch-meal-groceries" && root.getInt("version")==1) { "Unsupported meal import format." }
        val plan=id(root,"planId"); val meals=root.getJSONArray("meals")
        require(meals.length() in 1..64)
        val result=mutableListOf<MealIngredient>(); val mealIds=mutableSetOf<String>()
        for(i in 0 until meals.length()) {
            val m=meals.getJSONObject(i);val mid=id(m,"id");val mn=field(m,"name")
            require(mealIds.add(mid)) {"Duplicate meal ID."}
            val rs=m.getJSONArray("recipes");val slots=mutableSetOf<String>()
            require(rs.length() in 1..24)
            for(j in 0 until rs.length()) {
                val r=rs.getJSONObject(j)
                val rid=id(r,"id");val slot=id(r,"slotId");val rn=field(r,"name")
                val servings=number(r.getString("servings")).toPlainString()
                require(slots.add(slot)) {"Duplicate recipe selection within a meal."}
                val parts=r.getJSONArray("ingredients");val used=mutableSetOf<String>()
                require(parts.length() in 1..250)
                for(k in 0 until parts.length()) {
                    val p=parts.getJSONObject(k);val iid=id(p,"id")
                    require(used.add(iid)) {"Duplicate ingredient ID."}
                    val name=field(p,"name",120);val amount=number(p.getString("quantity"))
                    val unit=runCatching{UnitSize.valueOf(p.getString("unit"))}.getOrElse { error("Unsupported unit. Try EACH, CUP or PACK.") }
                    val variant=field(p,"variant",70,true);val pack=field(p,"packageLabel",50,true)
                    val sig=UUID.nameUUIDFromBytes(listOf(rid,rn,mn,servings,name,amount.toPlainString(),unit.name,variant,pack)
                        .joinToString("\u0000").toByteArray(Charsets.UTF_8)).toString()
                    val origin=MealOrigin(plan,mid,mn,rid,slot,rn,servings,iid,sig,variant,pack)
                    val contribution=MealIngredient(Input(name,amount,unit,amount.toPlainString()+" "+unit.label+" "+name),origin)
                    require(contribution.key.isNotBlank()) { "Ingredient name is missing." }
                    result.add(contribution);require(result.size<=500) { "Import at most 500 ingredients at a time." }
                }
            }
        }
        return result
    }
    fun originJson(origin:MealOrigin?):JSONObject?=origin?.let {
        JSONObject().put("planId",it.planId).put("mealId",it.mealId).put("mealName",it.mealName).put("recipeId",it.recipeId)
            .put("recipeSlotId",it.recipeSlotId).put("recipeName",it.recipeName).put("servings",it.servings)
            .put("ingredientId",it.ingredientId).put("signature",it.signature).put("variant",it.variant).put("packageLabel",it.packageLabel).put("unmeasured",it.unmeasured)
    }
    fun readOrigin(o:JSONObject?):MealOrigin?=o?.let {
        MealOrigin(it.getString("planId"),it.getString("mealId"),it.getString("mealName"),it.getString("recipeId"),
            it.getString("recipeSlotId"),it.getString("recipeName"),it.getString("servings"),it.getString("ingredientId"),
            it.getString("signature"),it.optString("variant"),it.optString("packageLabel"),it.optBoolean("unmeasured"))
    }
    fun apply(state:GroceryState,input:List<MealIngredient>):GroceryState {
        require(input.size<=500 && input.map{it.id}.distinct().size==input.size) { "Duplicate or oversized meal import." }
        val rows=state.lines.toMutableMap()
        for(c in input) {
            val current=rows.values.firstOrNull { r->r.portions.any{it.id==c.id} }
            val previous=current?.portions?.firstOrNull{it.id==c.id}
            if(previous?.mealOrigin?.signature==c.origin.signature) continue
            if(current?.checked==true || current?.trashed==true) continue
            val ingredient=Names.key(c.input.raw)
            val dest=current?.takeIf{ previous!=null && Names.key(previous.raw)==ingredient &&
                previous.mealOrigin?.variant==c.origin.variant && previous.mealOrigin?.packageLabel==c.origin.packageLabel }?.key
                ?: rows.values.firstOrNull { !it.checked && !it.trashed && (it.ingredientKey==ingredient || it.ingredientKey==c.key) &&
                    it.storeId==null && it.productId==null && Names.key(it.label)==c.key }?.key
                ?: c.key.takeUnless(rows::containsKey)
                ?: c.id
            if(current!=null && current.key!=dest) {
                val keep=current.portions.filterNot{it.id==c.id}
                if(keep.isEmpty()) rows.remove(current.key) else rows[current.key]=current.copy(portions=keep)
            }
            val dst=rows[dest] ?: Line(dest,c.label,state.learnedAisles[dest] ?: state.learnedAisles[c.key] ?: Names.aisle(c.key,c.label),
                ingredientKey=Names.key(c.input.raw))
            val portion=Portion(c.id,c.source,c.input.raw,c.input.original,c.input.quantity*c.input.unit.factor,c.input.unit,c.origin)
            rows[dest]=dst.copy(portions=dst.portions.filterNot { it.id==c.id }+portion)
        }
        return state.copy(lines=rows)
    }
    fun review(s:GroceryState,input:List<MealIngredient>):String {
        val after=apply(s,input)
        val accepted=after.lines.values.flatMap{line->line.portions.map{it.id to (line to it)}}.toMap()
        val skipped=input.count{accepted[it.id]?.second?.mealOrigin?.signature!=it.origin.signature}
        val count=input.map{ Triple(it.origin.planId,it.origin.mealId,it.origin.recipeSlotId) }.distinct().size
        val lines=input.mapNotNull{accepted[it.id]?.first}.distinctBy{it.key}
        return input.size.toString()+" ingredient contributions from "+count+" recipe selections.\n"+
            (if(skipped>0) "\n"+skipped+" conflict with purchased or trashed items. Uncheck or restore those items to retry.\n" else "")+
            "\n"+lines.take(12).joinToString("\n"){ l-> val q=l.quantities();l.label+": "+ShopPages.amounts(q.groups)+if(q.incompatible)" (review mixed units)" else "" }+
            if(lines.size>12)"\n…and more." else ""
    }
}
fun GroceryCore.importMeals(payload:String)=importMeals(MealImport.parse(payload))
fun GroceryCore.importMeals(input:List<MealIngredient>)=update("Import meals"){ MealImport.apply(it,input) }
fun GroceryCore.removeMealIngredient(id:String)=update("Remove recipe ingredient"){ s->
    s.copy(lines=s.lines.mapValues { (_,row)->
        if(row.checked || row.trashed || row.portions.none { it.id==id && it.mealOrigin!=null }) row
        else row.portions.filterNot{it.id==id}.let { if(it.isEmpty()) row.copy(trashed=true) else row.copy(portions=it) }
    })
}
