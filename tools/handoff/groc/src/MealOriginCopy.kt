package com.mundymorning.touchrecipe.shop
data class MealOrigin(val planId:String,val mealId:String,val mealName:String,val recipeId:String,
    val recipeSlotId:String,val recipeName:String,val servings:String,val ingredientId:String,val signature:String,
    val variant:String="",val packageLabel:String="",
    /** "Salt to taste": on the list, but with no amount to add up. */ val unmeasured:Boolean=false)
