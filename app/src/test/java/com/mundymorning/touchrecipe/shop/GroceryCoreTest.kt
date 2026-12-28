package com.mundymorning.touchrecipe.shop

import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class GroceryCoreTest {
    private fun core()=GroceryCore()
    @Test fun namesAndRaw() {
        assertEquals("egg",Names.key("  EGGS "))
        assertEquals("green onion",Names.key("scallions"))
        assertEquals("chickpea",Names.key("Garbanzo beans"))
        assertEquals("red bell pepper",Names.key("  RÉD-bell peppers  "))
        assertEquals("swiss",Names.key("Swiss"))
        assertNotEquals(Names.key("swiss cheese"),Names.key("cream cheese"))
        assertEquals("2 cups Flour",Parse.item("2 cups Flour")?.original)
        assertNull(Parse.item("1/0 eggs"))
        assertNull(Parse.item("0 eggs"))
        assertNull(Parse.item("2 tbsp"))
        assertEquals("bread",Parse.item("a loaf of bread")?.raw)
        assertEquals(listOf("avocado","bread"),Parse.speech("two avocados and a loaf of bread").map { Names.key(it.raw) })
    }
    @Test fun countAndIndependentSources() {
        val c=core();c.add(Parse.lines("2 eggs"),"A");c.add(Parse.lines("3 egg"),"B")
        assertEquals(1,c.live().size)
        assertEquals("5 each",c.live().single().quantities().display())
        assertEquals(2,c.live().single().portions.size)
        c.removeSource("B");assertEquals("2 each",c.live().single().quantities().display())
        c.undo();assertEquals("5 each",c.live().single().quantities().display())
        c.removeSource("A");c.removeSource("B")
        assertTrue(c.live().isEmpty());assertTrue(c.state.lines.getValue("egg").trashed)
    }
    @Test fun baseAndDominantConversion() {
        val c=core();c.add(Parse.lines("2 cups flour\n3 tbsp flour\n1 tsp flour"))
        val r=c.live().single()
        assertTrue(r.quantities().override);assertFalse(r.quantities().incompatible)
        assertEquals("2.208 cup",r.quantities().display())
        assertEquals("106",r.portions.fold(BigDecimal.ZERO) { a,p -> a+p.base }.pretty())
        c.override("flour",UnitSize.TBSP);assertEquals("35.333 tbsp",c.live().single().quantities().display())
        c.add(Parse.lines("9 g flour"));assertEquals(1,c.live().size)
        assertTrue(c.live().single().quantities().incompatible)
        assertEquals("35.333 tbsp + 9 g",c.live().single().quantities().display())
        assertFalse(c.override("flour",UnitSize.LB))
    }
    @Test fun smallQuantityDisplayAndWeight() {
        val c=core();c.add(Parse.lines("1½ cups oats\n1/2 cup oats\n1 lb chicken\n4 oz chicken"))
        assertEquals("2 cup",c.state.lines.getValue("oats").quantities().display())
        assertEquals("1.25 lb",c.state.lines.getValue("chicken").quantities().display())
        c.replace("chicken",Basis.WEIGHT,BigDecimal("3"),UnitSize.OZ)
        assertEquals("3 oz",c.state.lines.getValue("chicken").quantities().display())
        c.undo();assertEquals("1.25 lb",c.state.lines.getValue("chicken").quantities().display())
    }
    @Test fun undoShoppingAndRestartBoundary() {
        var disk=GroceryState();val c=GroceryCore(disk){disk=it}
        c.add(Parse.lines("eggs\navocados"));c.move(setOf("egg"),"Aisle 7")
        c.strikeAll(setOf("egg","avocado"),100L)
        assertEquals(mapOf("egg" to 100L,"avocado" to 100L),c.state.dates)
        assertFalse(c.strike("egg",200L))
        c.undo();assertTrue(c.state.dates.isEmpty())
        c.strike("egg",300L);c.trash(setOf("egg"))
        val reopened=GroceryCore(disk){disk=it};assertFalse(reopened.undo())
        assertEquals(300L,reopened.state.dates["egg"])
        assertTrue(reopened.live().none { it.key=="egg" })
        reopened.restore(setOf("egg"));assertTrue(reopened.state.lines.getValue("egg").checked)
        assertEquals("Aisle 7",reopened.state.lines.getValue("egg").aisle)
        reopened.add(Parse.lines("4 eggs"));assertEquals("4 each",reopened.state.lines.getValue("egg").quantities().display())
        assertFalse(reopened.state.lines.getValue("egg").checked)
        reopened.trash(setOf("egg"));reopened.emptyTrash()
        assertFalse(reopened.state.lines.containsKey("egg"));assertEquals(300L,reopened.state.dates["egg"]);assertFalse(reopened.undo())
    }
    @Test fun splitRescuesContributionAndPreventsDuplicateKey() {
        val c=core();c.add(Parse.lines("2 cheeses\n1 cheese"))
        val r=c.live().single();val p=r.portions.last()
        assertFalse(c.split(r.key,p.id,"cheeses"))
        assertTrue(c.split(r.key,p.id,"smoked cheese"))
        assertEquals(setOf("cheese","smoked cheese"),c.live().map { it.key }.toSet())
        assertEquals("2 each",c.state.lines.getValue("cheese").quantities().display())
        assertEquals("1 each",c.state.lines.getValue("smoked cheese").quantities().display())
        assertEquals("1 cheese",c.state.lines.getValue("smoked cheese").portions.single().original)
        c.undo();assertEquals("3 each",c.live().single().quantities().display())
    }
    @Test fun persistenceFailureDoesNotMutateMemory() {
        val c=GroceryCore { error("no storage") }
        assertThrows(IllegalStateException::class.java) {c.add(Parse.lines("egg"))}
        assertTrue(c.state.lines.isEmpty());assertNull(c.latest)
    }
}
