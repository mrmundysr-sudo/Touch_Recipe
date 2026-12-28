package com.mundymorning.touchrecipe.shop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolishTest {
    private fun read(s:String)=Parse.item(s)!!.let{Triple(it.raw,it.quantity.pretty(),it.unit)}

    @Test fun shorthandQuantities() {
        assertEquals(Triple("chicken","2",UnitSize.LB),read("2lbs chicken"))
        assertEquals(Triple("milk","3",UnitSize.EACH),read("3x milk"))
        assertEquals(Triple("yogurt","4",UnitSize.EACH),read("yogurt x4"))
        assertEquals(Triple("eggs","12",UnitSize.EACH),read("a dozen eggs"))
        assertEquals(Triple("eggs","24",UnitSize.EACH),read("2 dozen eggs"))
        assertEquals(Triple("rolls","6",UnitSize.EACH),read("half dozen rolls"))
    }
    @Test fun quickAddSplitsListsButNotPackSizes() {
        assertEquals(listOf("milk","eggs","bread"),Parse.quick("milk, eggs, bread").map{it.raw})
        assertEquals(listOf("Great Value Sugar, 4 lbs"),Parse.quick("Great Value Sugar, 4 lbs").map{it.raw})
    }
    @Test fun speechSplitsItemsButKeepsCompoundNames() {
        assertEquals(listOf("milk","eggs","half and half","mac and cheese"),Parse.speech("milk and eggs, half and half and mac and cheese").map{it.raw})
    }
    @Test fun pluralsAndAisles() {
        assertEquals("cookie",Names.key("cookies"))
        assertEquals("brownie",Names.key("Brownies"))
        mapOf("peanut butter" to "Pantry","coconut milk" to "Pantry","ice cream" to "Frozen","black pepper" to "Pantry",
            "egg" to "Dairy","milk" to "Dairy","strawberry" to "Produce","paper towel" to "Household",
            "toothpaste" to "Personal care","coffee" to "Beverages","chicken" to "Meat & seafood",
            "sourdough bread" to "Bakery","almond milk" to "Dairy","oat milk" to "Dairy","coffee creamer" to "Dairy","green beans" to "Produce","cream of tartar" to "Pantry","chicken broth" to "Pantry","pure granulated sugar" to "Pantry","banana" to "Produce").forEach{(k,v)->
            assertEquals(k,v,Names.aisle(Names.key(k)))
        }
    }
    @Test fun renameMovesTheRowSoLaterAddsMerge() {
        val c=GroceryCore();c.add(Parse.lines("2 chese"))
        assertTrue(c.rename("chese","cheese"))
        c.add(Parse.lines("cheese"))
        assertEquals("3 each",c.live().single().quantities().display())
        c.add(Parse.lines("milk"))
        assertFalse(c.rename("milk","Cheese"))
        assertTrue(c.rename("milk","Milk"))
        assertEquals("Milk",c.state.lines.getValue("milk").label)
    }
    @Test fun suggestionsSkipWhatIsAlreadyListed() {
        val c=GroceryCore();c.add(Parse.lines("milk\nmango juice"));c.strike("mango juice",5)
        assertTrue(Suggest.list(c.state,"m").contains("Mango juice"))
        assertFalse(Suggest.list(c.state,"m").contains("Milk"))
        assertEquals(listOf("Mango juice"),Suggest.list(c.state,""))
        c.staple(setOf("mango juice"))
        assertEquals(listOf("mango juice"),Suggest.missingStaples(c.state).map{it.label})
    }
}
