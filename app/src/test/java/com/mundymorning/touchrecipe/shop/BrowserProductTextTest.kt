package com.mundymorning.touchrecipe.shop

import org.junit.Assert.*
import org.junit.Test

class BrowserProductTextTest {
    @Test fun sugarAndSplitPriceBecomeOneProduct() {
        val r=BrowserProductText.suggest("Great Value Pure Granulated Sugar, 4 lbs\nCurrent\n$\n2\n97")
        assertEquals("Great Value Pure Granulated Sugar",r.name)
        assertEquals("4 lbs",r.packageSize)
        assertEquals("2.97",r.price)
        assertEquals("Pantry",Names.aisle(Names.key(r.name)))
    }
    @Test fun selectedPriceLabelCanResolveSplitMarkupButNotCompetingPrices() {
        assertEquals("2.97",BrowserProductText.suggest("Sugar\nCurrent\n$",listOf("Current price $2.97")).price)
        assertEquals("",BrowserProductText.suggest("Sugar\n$2.97\n$5.44").price)
        assertEquals("",BrowserProductText.suggest("Sugar\n74.3 ¢/lb\n$297").price)
    }
    @Test fun priceAndPageDetailsAreNotShoppingItems() {
        val r=BrowserProductText.listLines("2 eggs\nCurrent\n$2.97\n$\nPrice when purchased online\n74.3¢/lb")
        assertEquals(listOf("eggs"),r.map{it.raw})
        assertFalse(BrowserProductText.validName("Current price $2.97"))
        assertTrue(BrowserProductText.validName("Milk"))
    }
}
