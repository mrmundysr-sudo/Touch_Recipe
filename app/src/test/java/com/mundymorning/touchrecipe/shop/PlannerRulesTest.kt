package com.mundymorning.touchrecipe.shop

import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class PlannerRulesTest {
    private fun n(s:String)=BigDecimal(s)
    private val a=ShopStore("east","Market","100 East")
    private val b=ShopStore("west","Market","200 West")
    private val p=Product("whole","Whole A","milk",brand="A",size="16 oz")
    private val other=Product("skim","Skim A","milk",brand="A",size="32 oz")
    private fun batch(at:Long,store:String?,id:String?,qty:String?,unit:UnitSize?,cents:Long,size:String?="16 oz")=
        PurchaseBatch(at.toString(),null,at,at,listOf(PurchaseEntry("Milk","milk",productId=id,
            quantity=qty?.let(::n),unit=unit,cents=cents,size=size)),store)
    private fun row(input:String="2 lb milk"):Pair<GroceryCore,Line> = GroceryCore().let{c->
        c.add(Parse.lines(input));c to c.live().single()
    }
    @Test fun priceChoosesSelectedProductBranchAndLatestCompatibleQuantity(){
        val (c,r)=row()
        assertTrue(c.assign(r.key,a.id,p.id))
        val v=c.live().single()
        val purchases=listOf(batch(2,a.id,p.id,"16",UnitSize.OZ,400),
            batch(1,a.id,p.id,"16",UnitSize.OZ,600),batch(3,b.id,p.id,"16",UnitSize.OZ,200),
            batch(4,a.id,other.id,"1",UnitSize.LB,100),batch(5,a.id,p.id,null,null,300),
            batch(6,a.id,p.id,"2",UnitSize.PACK,99),batch(7,a.id,p.id,"1",UnitSize.LB,50,"32 oz"))
        val estimate=PlannerRules.estimate(v,listOf(a,b),listOf(p,other),purchases,emptyList(),PlanQuotes())
        assertEquals(800L,estimate.cents)
        assertEquals("Market · 100 East",estimate.components.single().source)
        assertEquals(2L,estimate.components.single().at)
        assertEquals(400L,PlannerRules.unitPrice(estimate.components.single(),UnitSize.LB))
        assertNull(PlannerRules.unitPrice(estimate.components.single(),UnitSize.PACK))
        val elsewhere=PlannerRules.estimate(v,listOf(a,b),listOf(p),listOf(purchases[2]),emptyList(),PlanQuotes())
        assertTrue(elsewhere.components.single().fromOtherStore)
    }
    @Test fun pricePrecedenceAndUnknownQuantity(){
        val (_,r)=row("2 milk")
        val purchase=batch(1,null,null,"1",UnitSize.EACH,199,null)
        val web=PlanOffer("Milk",cents=150,basis=PriceBasis.UNIT,unit=UnitSize.EACH)
        val manual=PlanOffer("Milk",cents=310,basis=PriceBasis.LINE,quantity=n("2.00"),unit=UnitSize.EACH)
        fun total(q:PlanQuotes)=PlannerRules.estimate(r,emptyList(),emptyList(),listOf(purchase),emptyList(),q)
        assertEquals(398L,total(PlanQuotes()).cents)
        assertEquals(300L,total(PlanQuotes(browser=web)).cents)
        assertEquals(310L,total(PlanQuotes(manual,web)).cents)
        assertFalse(total(PlanQuotes(browser=web.copy(basis=PriceBasis.PACKAGE))).priced)
        assertFalse(PlannerRules.estimate(r,emptyList(),emptyList(),listOf(batch(2,null,null,null,null,180)),emptyList(),PlanQuotes()).priced)
    }
    @Test fun haveAndPurchasedAreSeparateAndBudgetDoesNotShrinkOnCheck(){
        val (c,r)=row("2 milk")
        assertTrue(c.setHave(r.key,UnitSize.EACH,n("1")))
        val v=c.live().single()
        assertEquals(n("1"),v.needed().single().amount.stripTrailingZeros())
        assertFalse(v.checked)
        assertTrue(c.strike(r.key,18))
        val purchased=c.live().single()
        assertTrue(purchased.checked)
        assertEquals(n("1"),purchased.have.getValue(Basis.COUNT))
        val price=LinePrice(listOf(PriceComponent(v.needed().single(),400,"Fixture",null)),1)
        assertEquals(PlanningTotals(400,1,1,0,0,0),PlannerRules.totals(c.live(),mapOf(r.key to price)))
        c.unstrike(r.key);c.setHaveAll(setOf(r.key),true)
        assertTrue(c.live().single().allHave())
        assertFalse(c.strike(r.key,20))
        assertEquals(PlanningTotals(0,0,0,0,0,0),PlannerRules.totals(c.live(),mapOf(r.key to price)))
    }
    @Test fun identicalIngredientsKeepTheirOwnShoppingAllocations(){
        val (c,r)=row("milk")
        c.assign(r.key,a.id,p.id)
        val alternative=c.addAllocation(Parse.item("2 milk")!!,b.id,other.id)
        c.add(Parse.lines("milk"))
        c.add(Parse.lines("milk"))
        assertEquals(3,c.live().size)
        assertEquals(1,c.live().map{it.ingredientKey}.distinct().size)
        assertEquals(b.id,c.state.lines.getValue(alternative).storeId)
        assertEquals(n("2"),c.live().single{it.storeId==null}.quantities().groups.single().amount.stripTrailingZeros())
    }
}
