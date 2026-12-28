package com.mundymorning.touchrecipe.shop

import org.junit.Assert.*
import org.junit.Test

class ProductCaptureTest {
    @Test fun pendingNeverExpiresAndOtherCodeCannotOverwrite() {
        val f=ProductCapture()
        f.observe("A")
        repeat(1000){f.observe(null)}
        assertEquals("A",f.pending)
        f.observe("B")
        assertEquals("A",f.pending)
        assertTrue(f.blocked)
        f.next();f.observe("B")
        assertEquals("B",f.pending)
        assertFalse(f.blocked)
        f.skip()
        assertNull(f.pending)
        assertTrue(f.blocked)
    }
    @Test fun duplicateReceiptDoesNotDependOnPriceCorrectionsOrOrder() {
        val a=listOf(ReceiptLine("Egg",301,null),ReceiptLine("Milk",299,null))
        assertEquals(receiptCaptureFingerprint(a,"Store",null,listOf("Egg" to 320L)),
            receiptCaptureFingerprint(a.reversed(),"  store ",null,listOf("Egg" to 300L)))
        assertNotEquals(receiptCaptureFingerprint(a,"Store",0L,emptyList()),
            receiptCaptureFingerprint(a,"Store",86400000L,emptyList()))
    }
}
