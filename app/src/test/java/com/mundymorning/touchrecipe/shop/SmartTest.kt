package com.mundymorning.touchrecipe.shop

import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class SmartTest {
    @Test fun gtinAndConservativeFallback() {
        assertEquals("00036000291452",Smart.productCode("036000291452"))
        assertNull(Smart.productCode("036000291453"))
        assertNull(Smart.productCode("000000000000"))
        assertEquals("egg",Smart.labelCandidate("Fresh\nEGGS\n12 count",setOf("egg","milk")))
        assertNull(Smart.labelCandidate("Butter and eggs",setOf("egg","butter")))
        assertNull(Smart.labelCandidate("milk",setOf("egg")))
    }
    @Test fun localScanPersistsUntilClearedAndIsIdempotent() {
        var disk=GroceryState()
        val c=GroceryCore(disk){disk=it}
        c.add(Parse.lines("3 eggs\nmilk"))
        c.setPantry("egg",BigDecimal("8"))
        assertTrue(c.scan("egg","036000291452",1))
        assertEquals("5",c.state.pantry["egg"]?.pretty())
        assertFalse(c.scan("egg","036000291452",2))
        assertFalse(c.scan("milk","036000291452",3))
        val code=Smart.productCode("036000291452")!!
        assertEquals(CodeLink("egg"),GroceryCore(disk).state.codes[code])
        c.undo()
        assertEquals("8",c.state.pantry["egg"]?.pretty())
        assertFalse(c.state.codes.containsKey(code))
        assertFalse(c.state.lines.getValue("egg").checked)
    }
    @Test fun uncheckReversesTheRecordedPantryDebit() {
        val c=GroceryCore();c.add(Parse.lines("6 eggs"));c.setPantry("egg",BigDecimal("2"))
        c.strike("egg",31);assertEquals("0",c.state.pantry.getValue("egg").pretty())
        val restarted=GroceryCore(c.state)
        assertTrue(restarted.unstrike("egg"));assertEquals("2",restarted.state.pantry.getValue("egg").pretty())
        assertFalse(restarted.state.dates.containsKey("egg"))
    }
    @Test fun receiptFiltersPaymentAndHardensOnlyExactCode() {
        val parsed=Smart.receiptLines("EGGS 036000291452 2.49 A\nWHOLE MILK 6.17\nSUBTOTAL 8.66\nCARD VISA 8.66\nTAX 0.00\nCARD 1111222233334444 8.66")
        assertEquals(2,parsed.size)
        assertEquals(249L,parsed.first().cents)
        assertEquals("00036000291452",parsed.first().code)
        val c=GroceryCore();c.add(Parse.lines("egg\nwhole milk"));c.scan("egg","036000291452",5)
        val key=parsed.first().code!!
        val r=ReceiptObservation("egg","Store",249,BigDecimal("1"),UnitSize.EACH,6,null)
        assertTrue(c.reconcile(listOf(r),6));assertFalse(c.state.codes.getValue(key).receiptVerified)
        assertFalse(c.reconcile(listOf(r),6))
        assertTrue(c.reconcile(listOf(r.copy(time=7,code=key), ReceiptObservation("whole milk","Store",617,BigDecimal.ONE,UnitSize.EACH,7)),7))
        assertTrue(c.state.codes.getValue(key).receiptVerified)
        assertTrue(c.state.lines.getValue("whole milk").checked)
        assertEquals(7L,c.state.dates["whole milk"])
    }
    @Test fun estimatesUsePersonalPricesAndHonestCoverage() {
        val c=GroceryCore();c.add(Parse.lines("2 lb chicken\nflour"))
        val history=listOf(ReceiptObservation("chicken","A",640,BigDecimal("2"),UnitSize.LB,1),
            ReceiptObservation("chicken","B",320,BigDecimal("16"),UnitSize.OZ,2),
            ReceiptObservation("chicken","C",900,BigDecimal("1"),UnitSize.PACK,3))
        assertEquals(20L,Smart.estimateCents(Total(BigDecimal.ONE,UnitSize.OZ),history))
        assertEquals(Budget(640,1,2),Smart.budget(c.live(),history))
        assertEquals(Budget(0,0,2),Smart.budget(c.live(),emptyList()))
    }

    @Test fun tripBudgetIncludesCheckedAndScannedItemsUntilTheyLeaveTrip() {
        val c=GroceryCore();c.add(Parse.lines("eggs\nmilk\napples"))
        val history=listOf(ReceiptObservation("egg","A",300,BigDecimal.ONE,UnitSize.EACH,1),
            ReceiptObservation("milk","A",400,BigDecimal.ONE,UnitSize.EACH,1))
        fun estimate()=Smart.budget(c.state.lines.values.toList(),history)
        assertEquals(Budget(700,2,3),estimate())
        assertTrue(c.strike("egg",2))
        assertEquals(Budget(700,2,3),estimate())
        assertTrue(c.scan("milk","036000291452",3))
        assertEquals(Budget(700,2,3),estimate())
        assertTrue(estimate().cents>500L)
        assertTrue(c.trash(setOf("milk")))
        assertEquals(Budget(300,1,2),estimate())
        assertTrue(c.startNextTrip())
        assertEquals(Budget(0,0,1),estimate())
    }
}
