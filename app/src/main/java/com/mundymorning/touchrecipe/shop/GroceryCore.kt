package com.mundymorning.touchrecipe.shop

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

private fun bd(n: String) = BigDecimal(n)
fun BigDecimal.pretty(): String = setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
enum class Basis { COUNT, VOLUME, WEIGHT, GRAM, METRIC, PACKAGE }
enum class UnitSize(val label: String, val basis: Basis, val factor: BigDecimal, val tokens: String) {
    EACH("each", Basis.COUNT, bd("1"), "each|count|ct"), CUP("cup", Basis.VOLUME, bd("48"), "cups?|c"),
    TBSP("tbsp", Basis.VOLUME, bd("3"), "tbsp|tbsps|tablespoons?"), TSP("tsp", Basis.VOLUME, bd("1"), "tsp|tsps|teaspoons?"),
    OZ("oz", Basis.WEIGHT, bd("1"), "oz|ounces?"), LB("lb", Basis.WEIGHT, bd("16"), "lbs?|pounds?"),
    G("g", Basis.GRAM, bd("1"), "g|grams?"), KG("kg", Basis.GRAM, bd("1000"), "kg|kilos?|kilograms?"),
    ML("ml", Basis.METRIC, bd("1"), "ml|milliliters?|millilitres?"), L("l", Basis.METRIC, bd("1000"), "l|liters?|litres?"), PACK("pack", Basis.PACKAGE, bd("1"), "packs?|packages?");
    companion object {
        fun of(token: String) = entries.firstOrNull { Regex("^(?:${it.tokens})$", RegexOption.IGNORE_CASE).matches(token) }
    }
}
object Names {
    private val aliases = mapOf("scallion" to "green onion", "spring onion" to "green onion",
        "garbanzo bean" to "chickpea", "confectioner sugar" to "powdered sugar",
        "icing sugar" to "powdered sugar", "bell pepper red" to "red bell pepper",
        "all purpose flour" to "flour", "extra virgin olive oil" to "extra virgin olive oil",
        "clove of garlic" to "garlic clove", "loaf of bread" to "bread")
    private val irregular = mapOf("potatoes" to "potato","tomatoes" to "tomato","leaves" to "leaf",
        "loaves" to "loaf","berries" to "berry","strawberries" to "strawberry",
        "blueberries" to "blueberry","cherries" to "cherry","peaches" to "peach",
        "eggs" to "egg","avocados" to "avocado","olives" to "olive", "bunches" to "bunch",
        "cookies" to "cookie","brownies" to "brownie","smoothies" to "smoothie","veggies" to "veggie","pies" to "pie")
    private val keep = setOf("asparagus","hummus","couscous","molasses","citrus","srirachas","oats","grits","greens","sprinkles","molasses","oat bran","swiss","glass","grass")
    private fun singular(s: String): String = irregular[s] ?: when {
        s in keep || s.length < 4 || s.endsWith("ss") || s.endsWith("us") || s.endsWith("is") -> s
        s.endsWith("ies") && s.length > 4 -> s.dropLast(3) + "y"
        listOf("ches","shes","xes","zzes").any(s::endsWith) -> s.dropLast(2)
        s.endsWith("s") -> s.dropLast(1)
        else -> s
    }
    fun key(raw: String): String {
        val clean = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
            .replace(Regex("\\p{M}+"), "").replace(Regex("['’]"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        if (clean.isEmpty()) return ""
        val words = clean.split(' ').toMutableList()
        words[words.lastIndex] = singular(words.last())
        val normalized = words.joinToString(" ")
        return aliases[normalized] ?: normalized
    }
    /** Also the default store-walk order until the shopper's own order has been learned. */
    val standardAisles = listOf("Produce", "Bakery", "Deli", "Meat & seafood", "Dairy", "Frozen", "Pantry",
        "Snacks", "Beverages", "Household", "Personal care", "Baby & pet", "Other")
    private fun words(vararg w:String)=Regex("\\b(?:"+w.joinToString("|")+")(?:s|es)?\\b")
    // First match wins, so compound names ("peanut butter", "ice cream") come before their parts.
    private val aisleRules = listOf(
        "Dairy" to words("almond milk","oat milk","soy milk","rice milk","chocolate milk","creamer"),
        "Produce" to words("green bean","snap pea"),
        "Frozen" to words("frozen","ice cream","popsicle","waffle","pizza","sorbet","ice"),
        "Household" to words("paper towel","toilet paper","trash bag","garbage bag","dish soap","detergent","bleach","sponge","foil","plastic wrap","napkin","cleaner","battery","batteries","light bulb","zip ?loc","sandwich bag","dryer sheet","fabric softener"),
        "Personal care" to words("shampoo","conditioner","toothpaste","toothbrush","deodorant","lotion","body wash","hand soap","soap","razor","floss","mouthwash","sunscreen","tampon","bandage","vitamin","ibuprofen","tylenol","medicine","q ?tip","cotton swab"),
        "Baby & pet" to words("diaper","wipe","formula","baby food","dog food","cat food","cat litter","litter","pet food","dog treat","cat treat"),
        "Pantry" to words("peanut butter","almond butter","apple butter","coconut milk","condensed milk","evaporated milk","almond flour","cream of \\w+","tomato sauce","tomato paste","pasta sauce","broth","stock","soup","sauce","canned \\w*","can","jar","dried \\w+","black pepper","peppercorn","garlic powder","onion powder","chili powder","seasoning","spice","vinegar","ketchup","mustard","mayonnaise","mayo","dressing","salsa","jam","jelly","honey","syrup","bean","lentil","chickpea","cereal","oatmeal","oat","granola","flour","oil","rice","pasta","spaghetti","noodle","sugar","salt","baking soda","baking powder","yeast","vanilla","cinnamon","tuna","mac and cheese"),
        "Beverages" to words("water","juice","soda","cola","coffee","tea","beer","wine","lemonade","seltzer","sparkling","kombucha","gatorade","drink"),
        "Snacks" to words("chip","cracker","cookie","pretzel","popcorn","candy","chocolate","nut","almond","cashew","peanut","trail mix","granola bar","protein bar","snack","gum"),
        "Deli" to words("deli","salami","prosciutto","lunch meat","rotisserie","hummus","sliced turkey","sliced ham"),
        "Dairy" to words("egg","milk","yogurt","butter","cheese","cream","half and half","margarine","cottage cheese","cheddar","mozzarella","parmesan","feta","creamer"),
        "Bakery" to words("bread","bagel","tortilla","bun","roll","muffin","croissant","cake","pie","donut","doughnut","pita","naan","baguette","loaf"),
        "Meat & seafood" to words("chicken","beef","pork","steak","turkey","salmon","shrimp","fish","bacon","sausage","ham","lamb","crab","lobster","tilapia","cod","meatball","hot dog","ground meat","rib","wing"),
        "Produce" to words("apple","avocado","onion","garlic","banana","tomato","tomatoe","lettuce","potato","potatoe","lemon","lime","berry","strawberry","strawberries","blueberry","blueberries","raspberry","raspberries","blackberry","blackberries","cherry","cherries","broccoli","carrot","pepper","orange","spinach","cilantro","parsley","basil","ginger","celery","cucumber","zucchini","squash","mushroom","grape","melon","watermelon","cantaloupe","pineapple","mango","peach","pear","plum","kiwi","kale","cabbage","cauliflower","corn","asparagus","green bean","salad","fruit","vegetable","herb","radish","beet","eggplant","jalapeno","shallot","leek","scallion"),
    )
    fun aisle(key: String) = aisleRules.firstOrNull { it.second.containsMatchIn(key) }?.first ?: "Other"
}
data class Input(val raw: String, val quantity: BigDecimal, val unit: UnitSize, val original: String = raw)
object Parse {
    private val words = mapOf("a" to "1", "an" to "1", "one" to "1", "two" to "2",
        "three" to "3", "four" to "4", "five" to "5", "six" to "6", "seven" to "7","eight" to "8","nine" to "9","ten" to "10","dozen" to "12")
    private val vulgar = mapOf('¼' to "1/4",'½' to "1/2",'¾' to "3/4",'⅓' to "1/3",'⅔' to "2/3",'⅛' to "1/8",'⅜' to "3/8",'⅝' to "5/8",'⅞' to "7/8")
    private val start = Regex("""^(?:(\d+\s+\d+/\d+|\d+/\d+|\d+(?:\.\d+)?|\.\d+|${words.keys.joinToString("|")})\s+)(.*)$""",RegexOption.IGNORE_CASE)
    private fun value(s: String): BigDecimal? = runCatching {
        (words[s.lowercase(Locale.ROOT)] ?: s).trim().split(Regex("\\s+")).fold(BigDecimal.ZERO) { acc, part ->
            val f = part.split('/')
            acc + if(f.size == 2) bd(f[0]).divide(bd(f[1]), 18, RoundingMode.HALF_UP) else bd(part)
        }
    }.getOrNull()
    private val bullet = Regex("""^(?:[-*•]\s+|\[\s*[xX]?\s*\]\s*)""")
    private val halfDozen = Regex("""^(?:a\s+)?half\s+(?:a\s+)?dozen\s+(?:of\s+)?""",RegexOption.IGNORE_CASE)
    private val dozens = Regex("""^(?:(\d{1,4}|a|an|one|two|three|four|five|six)\s+)?dozen\s+(?:of\s+)?""",RegexOption.IGNORE_CASE)
    private val attached = Regex("""^(\d+(?:\.\d+)?)(lbs?|oz|g)\b""",RegexOption.IGNORE_CASE)
    private val times = Regex("""^(\d{1,4})\s*[x×]\s+""",RegexOption.IGNORE_CASE)
    private val trailingTimes = Regex("""\s+[x×]\s?(\d{1,4})$""",RegexOption.IGNORE_CASE)
    private val counted = Regex("""^(cloves?|bunch(?:es)?|heads?|stalks?|sprigs?|slices?|sticks?(?= (?:of )?(?:un)?(?:salted )?(?:butter|margarine|cinnamon|celery))) (?:of )?(?!and |& )(\S.*)$""",RegexOption.IGNORE_CASE)
    /** Shorthand shoppers actually type: "2lbs chicken", "3x milk", "yogurt x4", "a dozen eggs". */
    private fun shorthand(s:String):String {
        var t=halfDozen.replace(s,"6 ")
        dozens.find(t)?.let { m ->
            val count=m.groupValues[1].lowercase(Locale.ROOT).let { it.toIntOrNull() ?: words[it]?.toInt() ?: 1 }
            t="${count*12} "+t.substring(m.range.last+1)
        }
        t=attached.replace(t,"$1 $2")
        t=times.replace(t,"$1 ")
        if(t.firstOrNull()?.isDigit()!=true) trailingTimes.find(t)?.let { t=it.groupValues[1]+" "+t.substring(0,it.range.first) }
        return t
    }
    /** Quick-add: "milk, eggs, bread" is three items, but "Sugar, 4 lbs" stays one. */
    fun quick(s:String):List<Input> = s.split(Regex("[\\n;]+")).flatMap { row ->
        val parts=row.split(',').filter { it.isNotBlank() }
        val each=parts.map(::item)
        if(parts.size>1 && each.all { it!=null }) each.filterNotNull() else listOfNotNull(item(row))
    }
    fun item(line: String): Input? {
        val raw = line.trim().replaceFirst(bullet,"").trim()
        if (raw.isEmpty() || raw.length > 250) return null
        val expanded = buildString {
            for (c in raw) if (c in vulgar) { if(lastOrNull()?.isDigit()==true) append(' '); append(vulgar.getValue(c)); append(' ') } else append(c)
        }.replace(Regex("\\s+")," ").trim().let(::shorthand)
        val m = start.matchEntire(expanded)
        if (m == null) return if(Names.key(raw).isNotEmpty()) Input(raw, BigDecimal.ONE, UnitSize.EACH, line.trim()) else null
        val q = value(m.groupValues[1])?.takeIf { it > BigDecimal.ZERO && it <= bd("1000000") } ?: return null
        var rest = m.groupValues[2].trim()
        val first = rest.substringBefore(' ').trimEnd('.')
        val unit = UnitSize.of(first)
        if (unit != null) rest = rest.substringAfter(' ', "").removePrefix("of ").trim()
        if (rest.startsWith("loaf of ")) rest = rest.removePrefix("loaf of ")
        // "2 cloves garlic" is the garlic a recipe asks for, counted in cloves: one line on the list, not two.
        if (unit == null) counted.matchEntire(rest)?.let { rest = it.groupValues[2] + " · " + Names.key(it.groupValues[1]) }
        if (Names.key(rest).isBlank()) return null
        return Input(rest,q,unit ?: UnitSize.EACH,line.trim())
    }
    fun lines(s: String) = s.split(Regex("[\\n;]+")).mapNotNull(::item)
    private val compounds = Regex("""\b(half|mac|macaroni|salt|sweet|cookies|peanut butter|pork|oil) and (half|cheese|pepper|sour|cream|jelly|beans|vinegar)\b""",RegexOption.IGNORE_CASE)
    /** "milk and eggs" is two items; "half and half" is one. Voice results are reviewed before saving. */
    fun speech(s: String):List<Input> {
        val kept=compounds.replace(s){ it.groupValues[1]+"\u0000"+it.groupValues[2] }
        return kept.split(Regex(",\\s*|\\s+and\\s+",RegexOption.IGNORE_CASE)).flatMap{ lines(it.replace("\u0000"," and ")) }
    }
}
data class Portion(val id: String, val source: String, val raw: String, val original: String, val base: BigDecimal, val unit: UnitSize, val mealOrigin:MealOrigin?=null)
data class Line(val key: String, val label: String, val aisle: String, val staple: Boolean = false,
                val checked: Boolean = false, val trashed: Boolean = false, val portions: List<Portion> = emptyList(),
                val preferred: Map<Basis, UnitSize> = emptyMap(),
                val previousBought: Long? = null, val pantryDebit: BigDecimal = BigDecimal.ZERO, val previousAisle: String? = null,
                val ingredientKey:String=key, val storeId:String?=null, val productId:String?=null,
                val have:Map<Basis,BigDecimal> = emptyMap(), val priceScope:String=key)
data class GroceryState(val lines: Map<String, Line> = emptyMap(), val dates: Map<String, Long> = emptyMap(),
                        val learnedAisles: Map<String, String> = emptyMap(), val aisleRank: Map<String, Long> = emptyMap(),
                        val codes: Map<String,CodeLink> = emptyMap(), val receipts: List<ReceiptObservation> = emptyList(),
                        val pantry: Map<String,BigDecimal> = emptyMap())
data class Total(val amount: BigDecimal, val unit: UnitSize)
data class Quanta(val groups: List<Total>, val override: Boolean, val incompatible: Boolean) {
    fun display() = groups.joinToString(" + ") { "${it.amount.pretty()} ${it.unit.label}" }
}
fun Line.quantities(): Quanta {
    // An ingredient with no amount ("salt to taste") adds nothing to measured amounts of the same thing.
    val counted = portions.filterNot { it.mealOrigin?.unmeasured == true }.ifEmpty { portions.take(1) }
    val groups = counted.groupBy { it.unit.basis }.map { (basis, group) ->
        val perUnit = group.groupBy { it.unit }.mapValues { it.value.fold(BigDecimal.ZERO) { sum, p -> sum + p.base } }
        val dominant = preferred[basis]?.takeIf { it.basis == basis } ?: perUnit.maxBy { it.value }.key
        val total = perUnit.values.fold(BigDecimal.ZERO, BigDecimal::add)
        Total(total.divide(dominant.factor, 18, RoundingMode.HALF_UP), dominant)
    }
    return Quanta(groups, counted.map { it.unit }.distinct().size > 1, groups.size > 1)
}
class GroceryCore(initial: GroceryState = GroceryState(), private val save: (GroceryState) -> kotlin.Unit = {}) {
    var state = initial
        private set
    private val undoStack = ArrayDeque<Pair<String,GroceryState>>()
    val latest: String? get() = undoStack.lastOrNull()?.first
    private fun change(label: String, next: GroceryState): Boolean {
        if (next == state) return false
        save(next)
        undoStack.addLast(label to state)
        if (undoStack.size > 80) undoStack.removeFirst()
        state = next
        return true
    }
    fun update(description:String,transform:(GroceryState)->GroceryState) = change(description,transform(state))
    /** The shopper's own order of the aisles, the way their store has them. An aisle that turns up later goes to the end. */
    fun orderAisles(names:List<String>)=update("Order of the aisles"){it.copy(aisleRank=names.withIndex().associate{(i,n)->n to i.toLong()})}
    /** Back to the usual order; from then on it is learned again from the way things are ticked off. */
    fun usualOrder()=update("Order of the aisles"){it.copy(aisleRank=emptyMap())}
    /** Every aisle there is, in the order of the list. */
    fun aisles()=(Names.standardAisles+state.lines.values.filterNot{it.trashed}.map{it.aisle}+state.aisleRank.keys).distinct().let{all->
        all.sortedWith(compareBy<String>{state.aisleRank[it] ?: Long.MAX_VALUE}.thenBy{Names.standardAisles.indexOf(it).let{i->if(i<0)Names.standardAisles.size else i}}.thenBy{it})}
    fun undo(): Boolean {
        val prev = undoStack.lastOrNull() ?: return false
        save(prev.second)
        state = prev.second
        undoStack.removeLast()
        return true
    }
    fun live() = state.lines.values.filterNot { it.trashed }.sortedWith(compareBy<Line> { it.checked }
        .thenBy { state.aisleRank[it.aisle] ?: Long.MAX_VALUE }
        .thenBy { Names.standardAisles.indexOf(it.aisle).let { i -> if(i<0) Names.standardAisles.size else i } }
        .thenBy { it.aisle }.thenBy { it.label.lowercase(Locale.ROOT) })
    fun add(inputs: List<Input>, source: String = "Manual") : Boolean {
        val rows = state.lines.toMutableMap()
        for (input in inputs) {
            val key = Names.key(input.raw)
            if (key.isBlank() || input.quantity <= BigDecimal.ZERO || input.quantity > bd("1000000")) continue
            val default = rows[key]
            val previousKey=if(default!=null&&(default.storeId!=null||default.productId!=null))
                rows.values.firstOrNull{it.ingredientKey==key&&Names.key(it.label)==key&&it.storeId==null&&it.productId==null&&!it.trashed&&!it.checked}?.key ?: UUID.randomUUID().toString()
                else key
            val prev=rows[previousKey]
            val p = Portion(UUID.randomUUID().toString(),source,input.raw,input.original,input.quantity*input.unit.factor,input.unit)
            val existing = if(prev?.trashed == false && !prev.checked) prev.portions else emptyList()
            rows[previousKey] = (prev ?: Line(previousKey,input.raw,state.learnedAisles[key] ?: Names.aisle(key),ingredientKey=key))
                .copy(checked=false,trashed=false,portions=existing+p,previousBought=null,pantryDebit=BigDecimal.ZERO,
                    have=if(existing.isEmpty())emptyMap() else prev?.have.orEmpty(),
                    priceScope=if(prev?.checked==true||prev?.trashed==true)UUID.randomUUID().toString() else prev?.priceScope ?: previousKey)
        }
        return change("Add / merge",state.copy(lines=rows))
    }
    fun addAllocation(input:Input,storeId:String?=null,productId:String?=null,aisle:String?=null,source:String="Shopping allocation"):String {
        val ingredient=Names.key(input.raw)
        require(ingredient.isNotBlank() && input.quantity>BigDecimal.ZERO && input.quantity<=bd("1000000"))
        val key=UUID.randomUUID().toString()
        val portion=Portion(UUID.randomUUID().toString(),source,input.raw,input.original,input.quantity*input.unit.factor,input.unit)
        val line=Line(key,input.raw,aisle?.trim()?.take(45)?.ifBlank{null} ?: state.learnedAisles[ingredient] ?: Names.aisle(ingredient),portions=listOf(portion),
            ingredientKey=ingredient,storeId=storeId,productId=productId)
        change("Add shopping allocation",state.copy(lines=state.lines+(key to line)))
        return key
    }
    fun assign(key:String,storeId:String?,productId:String?)=edit("Assign grocery",setOf(key)) {
        if(it.storeId==storeId&&it.productId==productId)it else it.copy(storeId=storeId,productId=productId,priceScope=UUID.randomUUID().toString())
    }
    fun setHave(key:String,unit:UnitSize,qty:BigDecimal):Boolean {
        val line=state.lines[key]?.takeUnless{it.checked||it.trashed} ?: return false
        val total=line.quantities().groups.firstOrNull{it.unit.basis==unit.basis} ?: return false
        require(qty>=BigDecimal.ZERO&&qty*unit.factor<=total.amount*total.unit.factor){"Enter a quantity between zero and the amount planned."}
        return edit("Set Have",setOf(key)){r->r.copy(have=if(qty.signum()==0)r.have-unit.basis else r.have+(unit.basis to qty*unit.factor))}
    }
    fun setHaveAll(keys:Set<String>,have:Boolean)=edit(if(have)"Mark Have" else "Need again",keys){r->
        if(r.checked||r.trashed)r else r.copy(have=if(have)r.quantities().groups.associate{it.unit.basis to it.amount*it.unit.factor} else emptyMap())
    }
    fun allocatePortion(key:String,portionId:String,storeId:String?,productId:String?=null):Boolean {
        val from=state.lines[key]?.takeUnless{it.checked||it.trashed} ?: return false
        val part=from.portions.find{it.id==portionId} ?: return false
        if(from.portions.size==1)return assign(key,storeId,productId)
        val id=UUID.randomUUID().toString()
        val kept=from.portions.filterNot{it.id==portionId}
        val shifted=(from.have[part.unit.basis] ?: BigDecimal.ZERO).subtract(kept.filter{it.unit.basis==part.unit.basis}.fold(BigDecimal.ZERO){a,p->a+p.base}).max(BigDecimal.ZERO).min(part.base)
        val haveOrigin=(from.have[part.unit.basis] ?: BigDecimal.ZERO)-shifted
        val to=from.copy(key=id,storeId=storeId,productId=productId,portions=listOf(part),have=if(shifted.signum()==0)emptyMap() else mapOf(part.unit.basis to shifted),priceScope=id)
        val old=from.copy(portions=kept,have=if(haveOrigin.signum()==0)from.have-part.unit.basis else from.have+(part.unit.basis to haveOrigin),priceScope=UUID.randomUUID().toString())
        return change("Split shopping allocation",state.copy(lines=state.lines+(key to old)+(id to to)))
    }
    private fun edit(label: String, keys: Set<String>, tx: (Line) -> Line): Boolean {
        val rows=state.lines.mapValues { if(it.key in keys) tx(it.value) else it.value }
        return change(label,state.copy(lines=rows))
    }
    private fun struck(previous:GroceryState, keys:Set<String>, at:Long):GroceryState {
        val checked = keys.mapNotNull { previous.lines[it]?.takeUnless { r -> r.checked || r.trashed || r.allHave() } }
        if(checked.isEmpty()) return previous
        val rank=previous.aisleRank.toMutableMap()
        val pantry=previous.pantry.toMutableMap()
        val updates=checked.associate { row ->
            if(row.aisle!="Other") rank.putIfAbsent(row.aisle,at)
            val count=row.needed().firstOrNull { it.unit==UnitSize.EACH }?.amount
            val stock=pantry[row.ingredientKey]
            val debit=if(count!=null && stock!=null) count.min(stock) else BigDecimal.ZERO
            if(stock!=null) pantry[row.ingredientKey]=stock-debit
            row.key to row.copy(checked=true,previousBought=previous.dates[row.key],pantryDebit=debit)
        }
        return previous.copy(lines=previous.lines + updates,
            dates=previous.dates+checked.associate { it.key to at },aisleRank=rank,pantry=pantry)
    }
    fun strike(key: String, at: Long) = strikeAll(setOf(key),at)
    fun strikeAll(keys: Set<String>, at: Long):Boolean = change("Check off",struck(state,keys,at))
    fun scan(key:String, rawCode:String?, at:Long):Boolean {
        val line=state.lines[key]?.takeUnless {it.trashed || it.checked || it.allHave()} ?: return false
        val code=Smart.productCode(rawCode)
        val current=code?.let { state.codes[it] }
        if(current!=null && current.key!=key) return false
        val next=struck(state,setOf(line.key),at)
        return change("Scan / check off",if(code!=null && current==null) next.copy(codes=next.codes+(code to CodeLink(key))) else next)
    }
    fun reconcile(prices:List<ReceiptObservation>, at:Long):Boolean {
        if(prices.isEmpty() || prices.size>100 || prices.any { it.key !in state.lines ||
            state.lines.getValue(it.key).trashed || it.cents !in 1..10000000 || it.quantity<BigDecimal("0.001") ||
            it.quantity>BigDecimal("1000000") || it.store.isBlank() }) return false
        if(prices.any { it.time!=at } || state.receipts.any { it.time==at }) return false
        val next=struck(state,prices.mapTo(hashSetOf()) {it.key},at)
        val codes=next.codes.toMutableMap()
        for (o in prices) {
            val gtin=Smart.productCode(o.code) ?: continue
            if(codes[gtin]?.key==o.key) codes[gtin]=CodeLink(o.key,true)
        }
        return change("Record receipt",next.copy(codes=codes,receipts=(next.receipts+prices).takeLast(15000)))
    }
    fun setPantry(key:String,value:BigDecimal):Boolean {
        if(key !in state.lines || value<BigDecimal.ZERO || value>BigDecimal("1000000")) return false
        val ingredient=state.lines.getValue(key).ingredientKey
        return change("Update pantry",state.copy(pantry=state.pantry+(ingredient to value)))
    }
    fun startNextTrip():Boolean = trash(state.lines.values.filter { it.checked && !it.trashed }.mapTo(hashSetOf()) {it.key})
    fun clearCodeMappings() = change("Clear barcode mappings",state.copy(codes=emptyMap()))
    fun unstrike(key: String):Boolean {
        val r=state.lines[key]?.takeIf {it.checked && !it.trashed} ?: return false
        val dates=r.previousBought?.let {state.dates+(key to it)} ?: (state.dates-key)
        val pantry=state.pantry[r.ingredientKey]?.let {state.pantry+(r.ingredientKey to (it+r.pantryDebit))} ?: state.pantry
        return change("Uncheck",state.copy(lines=state.lines+(key to r.copy(checked=false,previousBought=null,pantryDebit=BigDecimal.ZERO)),
            dates=dates,pantry=pantry))
    }
    fun trash(keys: Set<String>) = edit("Move to trash",keys) { it.copy(trashed=true) }
    fun restore(keys: Set<String>) = edit("Restore",keys) { it.copy(trashed=false) }
    fun emptyTrash() {
        val next = state.copy(lines=state.lines.filterValues { !it.trashed })
        save(next); state=next; undoStack.clear()
    }
    fun staple(keys: Set<String>) = edit("Mark as staple",keys) { it.copy(staple=true) }
    fun unStaple(keys: Set<String>) = edit("Remove staple",keys) { it.copy(staple=false) }
    fun move(keys: Set<String>, aisle: String): Boolean {
        val to = aisle.trim().take(45)
        val liveKeys = keys.filter { state.lines[it]?.trashed == false }.toSet()
        if(to.isBlank() || liveKeys.isEmpty()) return false
        return change("Move aisle",state.copy(lines=state.lines.mapValues { if(it.key in liveKeys && it.value.aisle!=to) it.value.copy(aisle=to,previousAisle=it.value.aisle) else it.value },
            learnedAisles=state.learnedAisles+liveKeys.associateWith { to }))
    }
    fun restoreAisle(key:String):Boolean {
        val row=state.lines[key]?.takeUnless {it.trashed} ?: return false
        val from=row.previousAisle ?: return false
        return change("Restore aisle",state.copy(lines=state.lines+(key to row.copy(aisle=from,previousAisle=null)),
            learnedAisles=state.learnedAisles+(key to from)))
    }
    fun override(key:String, unit: UnitSize) = edit("Change displayed unit",setOf(key)) { row ->
        if (row.portions.none { it.unit.basis==unit.basis }) row else row.copy(preferred=row.preferred+(unit.basis to unit))
    }
    fun replace(key:String, basis:Basis, amount:BigDecimal, unit:UnitSize): Boolean {
        if(amount<=BigDecimal.ZERO || amount>bd("1000000") || unit.basis!=basis) return false
        return edit("Change quantity",setOf(key)) { row ->
            val group=row.portions.filter { it.unit.basis==basis && it.mealOrigin?.unmeasured!=true }
            if(group.isEmpty()) row else {
                val before=group.fold(BigDecimal.ZERO) {sum,p->sum+p.base}
                val wanted=amount*unit.factor
                var unassigned=wanted
                val scaled=group.mapIndexed { i,p ->
                    val base=if(i==group.lastIndex) unassigned else (p.base*wanted).divide(before,18,RoundingMode.DOWN)
                    unassigned-=base;p.copy(base=base)
                }
                row.copy(portions=row.portions.filterNot { it.unit.basis==basis }+scaled,
                    preferred=row.preferred+(basis to unit))
            }
        }
    }
    /** Renames a grocery. Ordinary rows move to the new name's key so later adds merge into it. */
    fun rename(key:String,name:String):Boolean {
        val row=state.lines[key]?.takeUnless{it.trashed} ?: return false
        val label=name.trim().take(180)
        val newKey=Names.key(label)
        if(newKey.isBlank() || label==row.label) return false
        val ordinary=row.key==row.ingredientKey
        if(!ordinary || newKey==key) return edit("Rename",setOf(key)) {
            it.copy(label=label,ingredientKey=if(ordinary) it.ingredientKey else newKey)
        }
        val other=state.lines[newKey]
        // Never silently overwrite or merge with another row the shopper can still see.
        if(other!=null && !other.trashed) return false
        val renamed=row.copy(key=newKey,label=label,ingredientKey=newKey,staple=row.staple||other?.staple==true)
        val dates=state.dates[key]?.let{state.dates-key+(newKey to it)} ?: state.dates
        return change("Rename",state.copy(lines=state.lines-key+(newKey to renamed),dates=dates))
    }
    fun removeSource(source: String): Boolean {
        if(source=="Manual" || source=="Manual correction") return false
        return edit("Remove import",state.lines.keys) { row ->
            if (row.trashed || row.checked) row else {
                val keep=row.portions.filterNot { it.source==source }
                if(keep.isEmpty()) row.copy(trashed=true) else row.copy(portions=keep)
            }
        }
    }
    fun split(key: String, portionId: String, correctedName: String): Boolean {
        val row=state.lines[key]?.takeUnless { it.checked || it.trashed } ?: return false
        val p=row.portions.firstOrNull { it.id==portionId } ?: return false
        val newKey=Names.key(correctedName)
        if(newKey.isBlank() || newKey==key || correctedName.length>180 || state.lines[newKey]?.trashed==true) return false
        val dst=state.lines[newKey] ?: Line(newKey,correctedName.trim(),state.learnedAisles[newKey]?:row.aisle)
        val ps = row.portions.filterNot { it.id==portionId }
        val updated=if(ps.isEmpty()) row.copy(trashed=true) else row.copy(portions=ps)
        return change("Split / rename",state.copy(lines=state.lines+(key to updated)+(newKey to dst.copy(checked=false,portions=(if(dst.checked) emptyList() else dst.portions)+p))))
    }
}
