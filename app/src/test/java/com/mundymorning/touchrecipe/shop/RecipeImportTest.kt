package com.mundymorning.touchrecipe.shop

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class RecipeImportTest {
    private fun contribution(slot:String,name:String,amount:String,unit:UnitSize=UnitSize.EACH,variant:String="", sig:String=amount)=
        MealIngredient(Input(name,BigDecimal(amount),unit),MealOrigin("plan","meal","Dinner",slot,slot,slot,"4","ingredient",sig,variant))
    @Test fun mergedRecipesRetryAndRemovalKeepManualContribution() {
        val c=GroceryCore()
        c.add(listOf(Input("egg",BigDecimal.ONE,UnitSize.EACH)))
        val main=contribution("main","Eggs","6")
        val side=contribution("side","Egg","1")
        assertTrue(c.importMeals(listOf(main,side)))
        assertEquals("8 each",c.state.lines.getValue("egg").quantities().display())
        assertFalse(c.importMeals(listOf(main,side)))
        assertTrue(c.importMeals(listOf(contribution("main","Eggs","8"))))
        assertEquals("10 each",c.state.lines.getValue("egg").quantities().display())
        assertTrue(c.removeMealIngredient(side.id))
        assertEquals("9 each",c.state.lines.getValue("egg").quantities().display())
        assertTrue(c.undo())
        assertEquals("10 each",c.state.lines.getValue("egg").quantities().display())
    }
    @Test fun variantAndIncompatibleQuantitiesStayDistinctAndPurchasedIsNotOverwritten() {
        val c=GroceryCore()
        val main=contribution("main","Milk","2",UnitSize.CUP)
        val side=contribution("side","Milk","1",UnitSize.PACK)
        val variant=contribution("dessert","Milk","1",UnitSize.PACK,"Soy")
        assertTrue(c.importMeals(listOf(main,side,variant)))
        assertTrue(c.state.lines.getValue("milk").quantities().incompatible)
        assertEquals(2,c.live().size)
        assertTrue(c.strike("milk",10L))
        assertFalse(c.importMeals(listOf(contribution("main","Milk","3",UnitSize.CUP))))
        assertTrue(c.state.lines.getValue("milk").checked)
    }
}
