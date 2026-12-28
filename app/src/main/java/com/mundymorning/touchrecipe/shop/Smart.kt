package com.mundymorning.touchrecipe.shop

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class CodeLink(val key:String,val receiptVerified:Boolean=false)
data class ReceiptObservation(val key:String,val store:String,val cents:Long,val quantity:BigDecimal,
                              val unit:UnitSize,val time:Long,val code:String?=null)
data class ReceiptLine(val name:String,val cents:Long,val code:String?)
data class Budget(val cents:Long,val fullyPriced:Int,val total:Int)

object Smart {
    fun productCode(raw:String?):String? {
        val s=raw?.trim() ?: return null
        if(s.length !in setOf(8,12,13,14) || !s.all { it in '0'..'9' } || s.all {it=='0'}) return null
        val sum=s.reversed().mapIndexed { i,c -> c.digitToInt() * if(i%2==0) 1 else 3 }.sum()
        return s.padStart(14,'0').takeIf {sum%10==0}
    }
    private val skip=Regex("""\b(total|subtotal|tax|visa|mastercard|amex|cash|card|debit|credit|change|balance|loyalty|tender|receipt|phone|account|coupon|discount|savings|approved|auth|register|member|signature)\b""",RegexOption.IGNORE_CASE)
    private val price=Regex("""^(.+?)\s+[$]?\s*(\d{1,5})[.](\d{2})\s*[A-Z]?\s*$""")
    private val code=Regex("""\b\d{8,14}\b""")
    fun receiptLines(text:String):List<ReceiptLine> = text.lineSequence().mapNotNull { line ->
        if(skip.containsMatchIn(line) || Regex("\\b\\d{15,}\\b").containsMatchIn(line)) return@mapNotNull null
        val m=price.matchEntire(line.trim()) ?: return@mapNotNull null
        val value=m.groupValues[1]
        val codes=code.findAll(value).mapNotNull { productCode(it.value) }.distinct().toList()
        val name=value.replace(code,"").trim()
        if(name.length !in 2..100 || name.none(Char::isLetter)) return@mapNotNull null
        val cents=m.groupValues[2].toLong()*100+m.groupValues[3].toLong()
        ReceiptLine(name,cents,codes.singleOrNull()).takeIf {cents>0}
    }.take(100).toList()
    /** Exact names win: no fuzzy first-scan guesses when two items are plausible. */
    fun labelCandidate(text:String,keys:Set<String>):String? {
        val found=text.lineSequence().map(Names::key).filter { it in keys }.toSet()
        if(found.isNotEmpty()) return found.singleOrNull()
        val whole=" "+Names.key(text)+" "
        return keys.filter { it.length>=3 && whole.contains(" $it ") }.singleOrNull()
    }
    fun estimateCents(q:Total, history:List<ReceiptObservation>):Long? {
        val same=history.filter { it.unit.basis==q.unit.basis && it.quantity>BigDecimal.ZERO }
        if(same.isEmpty()) return null
        val total=same.fold(BigDecimal.ZERO) { sum,p -> sum+p.quantity*p.unit.factor }
        val cents=same.fold(BigDecimal.ZERO) { sum,p -> sum+BigDecimal(p.cents) }
        return (cents*q.amount*q.unit.factor).divide(total,0,RoundingMode.HALF_UP).longValueExact()
    }
    fun budget(lines:List<Line>, receipts:List<ReceiptObservation>):Budget {
        var cents=0L;var covered=0
        val byKey=receipts.groupBy { it.key }
        for(r in lines.filterNot { it.trashed }) {
            val p=r.quantities().groups.map { estimateCents(it, byKey[r.key].orEmpty()) }
            if(p.isNotEmpty() && p.all { it!=null }) covered++
            cents+=p.filterNotNull().sum()
        }
        return Budget(cents,covered,lines.count { !it.trashed })
    }
    fun money(cents:Long) = java.text.NumberFormat.getCurrencyInstance(Locale.US).format(BigDecimal(cents).movePointLeft(2))
}
