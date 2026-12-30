package com.mundymorning.touchrecipe.shop

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class ShopStore(val id:String,val name:String,val address:String?=null,val phone:String?=null,
                     val website:String?=null,val mapLocation:String?=null)
data class Product(val id:String,val name:String,val ingredientKey:String?=null,val code:String?=null,
                   val brand:String?=null,val size:String?=null,val variant:String?=null)
enum class PriceBasis { LINE, UNIT, PACKAGE }
data class PlanOffer(val name:String,val brand:String?=null,val variant:String?=null,val packageSize:String?=null,
                     val cents:Long?=null,val basis:PriceBasis=PriceBasis.LINE,val quantity:BigDecimal?=null,
                     val unit:UnitSize?=null,val storeId:String?=null,val url:String?=null,
                     val capturedAt:Long=System.currentTimeMillis(),val conditions:String?=null)
data class PurchaseEntry(val name:String,val ingredientKey:String?=null,val code:String?=null,val productId:String?=null,
                         val brand:String?=null,val size:String?=null,val quantity:BigDecimal?=null,val unit:UnitSize?=null,
                         val cents:Long,val discountCents:Long?=null,val storeItemId:String?=null,val lineKey:String?=null)
data class PurchaseBatch(val fingerprint:String,val store:String?,val date:Long?,val receivedAt:Long,
                         val lines:List<PurchaseEntry>,val storeId:String?=null)
data class PriceComponent(val quantity:Total,val cents:Long,val source:String,val at:Long?,val fromOtherStore:Boolean=false,
                          val sourceQty:BigDecimal?=null,val sourceUnit:UnitSize?=null,val sourceCents:Long?=null)
data class LinePrice(val components:List<PriceComponent>,val needed:Int){
    val cents get()=components.sumOf{it.cents}
    val priced get()=needed>0&&components.size==needed
}
data class PlanningTotals(val cost:Long,val priced:Int,val lines:Int,val remainingCost:Long,val remainingPriced:Int,val remainingLines:Int)
data class PlanQuotes(val manual:PlanOffer?=null,val browser:PlanOffer?=null)

fun Line.needed():List<Total> = quantities().groups.mapNotNull { q ->
    val base=q.amount*q.unit.factor
    val rest=(base-(have[q.unit.basis] ?: BigDecimal.ZERO)).max(BigDecimal.ZERO)
    if(rest.signum()==0)null else q.copy(amount=rest.divide(q.unit.factor,18,RoundingMode.HALF_UP))
}
fun Line.allHave()=portions.isNotEmpty() && needed().isEmpty()
/** How much of it is already in the house. */
fun Line.atHome()=quantities().groups.mapNotNull { q ->
    val base=have[q.unit.basis] ?: return@mapNotNull null
    if(base.signum()==0) null else Total(base.min(q.amount*q.unit.factor).divide(q.unit.factor,18,RoundingMode.HALF_UP),q.unit)
}
fun Line.haveSummary()=ShopPages.amounts(atHome())

object PlannerRules {
    private fun clean(s:String?)=s.orEmpty().lowercase(Locale.ROOT).trim().replace(Regex("\\s+")," ")
    private fun scale(cents:Long,target:BigDecimal,source:BigDecimal):Long? = if(source.signum()<=0)null else runCatching {
        BigDecimal(cents).multiply(target).divide(source,0,RoundingMode.HALF_UP).longValueExact()
    }.getOrNull()?.takeIf { it in 0..100_000_000_000L }
    private fun priceOffer(row:Line,remaining:List<Total>,q:PlanOffer,label:String):LinePrice {
        val cents=q.cents ?: return LinePrice(emptyList(),remaining.size)
        val single=remaining.singleOrNull()
        fun component(t:Total,n:Long)=PriceComponent(t,n,label,q.capturedAt)
        return when(q.basis) {
            PriceBasis.LINE -> {
                // A fixed line quote is tied to the requirements at acceptance. Don’t invent bundle pro-rating.
                if(q.quantity!=null && q.unit!=null &&
                    (single==null || q.unit.basis!=single.unit.basis || (q.quantity*q.unit.factor).compareTo(single.amount*single.unit.factor)!=0))
                    LinePrice(emptyList(),remaining.size)
                else if(single!=null) LinePrice(listOf(component(single,cents)),1)
                else if(remaining.isEmpty()) LinePrice(emptyList(),0)
                else LinePrice(listOf(component(remaining.first(),cents)),1) // explicit whole-line amount
            }
            PriceBasis.UNIT,PriceBasis.PACKAGE -> {
                val u=if(q.basis==PriceBasis.PACKAGE)UnitSize.PACK else q.unit
                val rc=remaining.mapNotNull{t->
                    if(u==null || u.basis!=t.unit.basis)null
                    else scale(cents,t.amount*t.unit.factor,u.factor)?.let {
                        PriceComponent(t,it,label,q.capturedAt,sourceQty=BigDecimal.ONE,sourceUnit=u,sourceCents=cents)
                    }
                }
                LinePrice(rc,remaining.size)
            }
        }
    }
    fun estimate(row:Line,stores:List<ShopStore>,products:List<Product>,purchases:List<PurchaseBatch>,
                 legacy:List<ReceiptObservation>,quotes:PlanQuotes):LinePrice {
        val remaining=row.needed()
        if(remaining.isEmpty() || row.trashed)return LinePrice(emptyList(),0)
        quotes.manual?.takeIf{it.cents!=null}?.let {return priceOffer(row,remaining,it,"Plan price")}
        val byStore=stores.associateBy{it.id}
        quotes.browser?.takeIf{it.cents!=null}?.let {
            val origin=byStore[it.storeId]?.name ?: "website"
            return priceOffer(row,remaining,it,"Browser · "+origin)
        }
        val product=products.find {it.id==row.productId}
        val assigned=byStore[row.storeId]
        data class Match(val entry:PurchaseEntry,val store:String?,val preferred:Boolean,val at:Long?,val recorded:Long)
        val matches=purchases.flatMap { batch ->
            val source=byStore[batch.storeId]?.let { (listOfNotNull(it.name,it.address)).joinToString(" · ") } ?: batch.store
            val preferred=assigned!=null && (batch.storeId==assigned.id ||
                (batch.storeId==null && clean(batch.store)==clean(assigned.name) && assigned.address.isNullOrBlank()))
            batch.lines.mapNotNull { entry ->
                val sameProduct=entry.productId!=null && entry.productId==row.productId ||
                    product?.code!=null && product.code==entry.code
                val sameSize=product?.size.isNullOrBlank() || entry.size.isNullOrBlank() || clean(product?.size)==clean(entry.size)
                val sameIngredient=entry.ingredientKey==row.ingredientKey && row.portions.none{ it.mealOrigin?.let{o->o.variant.isNotBlank()||o.packageLabel.isNotBlank()}==true }
                if(entry.quantity==null || entry.unit==null || !sameSize ||
                    if(row.productId!=null)!sameProduct else !sameIngredient) null
                else Match(entry,source,preferred,batch.date,batch.receivedAt)
            }
        } + legacy.mapNotNull {
            // v1 defaulted blank quantity to 1. Never pass that default off as a verified unit price.
            val quantityWasEntered=it.quantity.compareTo(BigDecimal.ONE)!=0
            val eligible=it.key==row.ingredientKey && row.portions.none{p->p.mealOrigin?.let{o->o.variant.isNotBlank()||o.packageLabel.isNotBlank()}==true} && (row.productId==null || (product?.code!=null&&it.code==product.code))
            if(!eligible||!quantityWasEntered)null else {
                Match(PurchaseEntry(row.label,it.key,it.code,quantity=it.quantity,unit=it.unit,cents=it.cents),
                    it.store,assigned!=null&&assigned.address.isNullOrBlank()&&clean(it.store)==clean(assigned.name),it.time,it.time)
            }
        }
        val priced=remaining.mapNotNull { t ->
            val m=matches.filter { it.entry.unit?.basis==t.unit.basis &&
                (t.unit.basis!=Basis.PACKAGE || row.productId!=null) }
                .maxWithOrNull(compareBy<Match>{it.preferred}.thenBy{it.at ?: it.recorded}.thenBy{it.recorded}) ?: return@mapNotNull null
            val u=m.entry.unit ?: return@mapNotNull null
            val q=m.entry.quantity ?: return@mapNotNull null
            scale(m.entry.cents,t.amount*t.unit.factor,q*u.factor)?.let {
                PriceComponent(t,it,m.store ?: "Receipt · store unknown",m.at,assigned!=null&&!m.preferred,q,u,m.entry.cents)
            }
        }
        return LinePrice(priced,remaining.size)
    }
    fun totals(lines:List<Line>,prices:Map<String,LinePrice>):PlanningTotals {
        val included=lines.filter { !it.trashed&&!it.allHave() }
        val rest=included.filterNot {it.checked}
        fun cost(rs:List<Line>)=rs.sumOf{prices[it.key]?.cents ?: 0}
        fun count(rs:List<Line>)=rs.count{prices[it.key]?.priced==true}
        return PlanningTotals(cost(included),count(included),included.size,cost(rest),count(rest),rest.size)
    }
    fun unitPrice(c:PriceComponent,unit:UnitSize):Long? {
        val u=c.sourceUnit ?: return null
        if(u.basis!=unit.basis)return null
        return scale(c.sourceCents ?: return null,unit.factor,(c.sourceQty ?: return null)*u.factor)
    }
}
