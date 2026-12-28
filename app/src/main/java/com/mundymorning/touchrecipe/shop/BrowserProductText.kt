package com.mundymorning.touchrecipe.shop

/** Interpret only reviewed snippets and price context near deliberately selected text. */
internal object BrowserProductText {
    private val chrome = Regex("""^(?:current(?:\s+price)?|price|was|now|add(?: to (?:cart|list))?|pickup|delivery|shipping|out of stock|sponsored|overall pick|online price|price when purchased online|(?:free )?\d+[- ]day returns|save(?:\s+now)?|\d+ reviews?)$""",RegexOption.IGNORE_CASE)
    private val prices = Regex("""\$\s*(\d{1,6})(?:\s*\.\s*(\d{2})\b|\s+(\d{2})(?![\d.])(?=\s|$))?(?![\d.])""")
    private val packageAtEnd = Regex("""(?:,\s*|\s+|\()((?:\d{1,5}(?:\.\d{1,3})?)\s*(?:fl\.?\s*oz|lbs?\.?|pounds?|oz\.?|ounces?|kg|g|grams?|ml|l|ct|count|packs?))\)?\s*$""",RegexOption.IGNORE_CASE)
    private val unitRate=Regex("""(?:/|\bper\s+)(?:lb|oz|g|kg|ml|unit|pack|each)\b""",RegexOption.IGNORE_CASE)
    private val unitOnly=Regex("""^\d+(?:\.\d+)?\s*(?:¢|cents?)\s*[/a-z ]*$""",RegexOption.IGNORE_CASE)
    data class Draft(val name:String="",val packageSize:String="",val price:String="")
    private fun line(s:String)=s.replace(Regex("\\s+")," ").trim()
    fun validName(s:String):Boolean {
        val t=line(s)
        return t.any(Char::isLetter)&&!chrome.matches(t)&&!unitOnly.matches(t)&&!t.startsWith("$")&&
            !t.startsWith("current price",true)&&!t.startsWith("price when purchased",true)
    }
    fun listLines(raw:String):List<Input> = raw.split(Regex("[\\n;]+")).map(String::trim).filter(::validName).mapNotNull(Parse::item)
    private fun amounts(texts:List<String>)=texts.flatMap { text ->
        if(unitRate.containsMatchIn(text) || Regex("""\b(?:was|save|discount|coupon|membership)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text)) emptyList()
        else prices.findAll(line(text)).mapNotNull { m ->
            val cents=m.groupValues[2].ifEmpty{m.groupValues[3]}
            // A naked multi-digit figure may be split retailer markup with no decimal.
            if(cents.isEmpty() && m.groupValues[1].length>2) null
            else (m.groupValues[1].toLongOrNull()?.toString() ?: return@mapNotNull null)+"."+cents.ifEmpty{"00"}
        }.toList()
    }.distinct()
    fun suggest(text:String,hints:List<String> = emptyList()):Draft {
        val rows=text.lineSequence().map(::line).filter(String::isNotBlank).take(30).toList()
        val rawName=rows.map { it.substringBefore("$").trim().trimEnd('·','–','—',':') }.firstOrNull(::validName).orEmpty()
        val pack=packageAtEnd.find(rawName)
        val name=if(pack==null)rawName else rawName.substring(0,pack.range.first).trim().trimEnd(',')
        val joined=rows.joinToString(" ")
        val labels=amounts(hints.take(8))
        val explicitly=amounts(rows)
        val combined=amounts(listOf(joined))
        val price=when {
            labels.isNotEmpty()->labels.singleOrNull()
            explicitly.distinct().size>1->null
            explicitly.any{!it.endsWith(".00")}->explicitly.singleOrNull()
            combined.isNotEmpty()->combined.singleOrNull()
            else->explicitly.singleOrNull()
        }.orEmpty()
        return Draft(name.take(160),pack?.groupValues?.get(1)?.trim().orEmpty(),price)
    }
}
