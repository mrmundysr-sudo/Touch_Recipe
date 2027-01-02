import com.mundymorning.touchrecipe.shop.*
import java.math.BigDecimal
import kotlin.random.Random
/** Random changes to a grocery list: nothing may throw, no line may be nameless or hold less than nothing, and "Undo" has to bring back exactly what was there. */
fun main(a: Array<String>) {
    val r = Random(a[0].toInt()); val n = a[1].toInt(); val bits = listOf("milk", "eggs", "2", "1/2", "½", "1/0", "lbs", "cup", "cloves of", "garlic", "x", "x4", "dozen", "a", "half", "(14 oz)", "can", "tomatoes", ",", ";", "\n", "-", "•", "[ ]", "0", "999999999999", "🍋", "é", "'", "’s", ".", "of", "loaf of bread", "bunch", "and", "·", "3.5", "1 1/2", "salt", "pepper", "kg", "ml", "   ")
    fun text() = (0..r.nextInt(7)).joinToString(if (r.nextInt(4) == 0) "" else " ") { bits.random(r) }
    fun num() = listOf("0", "1", "2.5", "-3", "0.000000001", "12.345678901234567890", "999999", "1000000", "1000001", "3").random(r).toBigDecimal()
    val odd = LinkedHashMap<String, String>(); var core = GroceryCore(); var undone = 0; var said = 0
    repeat(n) { i ->
        if (i % 150 == 0) core = GroceryCore()
        val before = core.state; val keys = before.lines.keys.toList(); var what = ""
        fun k() = if (keys.isEmpty() || r.nextInt(40) == 0) "nothing" else keys.random(r)
        val line = before.lines[k()]
        try {
            what = when (r.nextInt(24)) {
                0, 1, 2 -> { val t = text(); core.add(Parse.quick(t)); "add “$t”" }
                3 -> { val t = text(); core.add(t.split(Regex("[\\n;]+")).mapNotNull(Parse::item), "Batch ${r.nextInt(4)}"); "paste “$t”" }
                4 -> { val t = text(); val key = k(); core.rename(key, t); "rename $key to “$t”" }
                5 -> { val t = text(); val key = line?.key ?: "x"; core.split(key, line?.portions?.randomOrNull(r)?.id ?: "x", t); "split $key into “$t”" }
                6 -> { core.strikeAll(setOf(k(), k()), i.toLong()); "strike" }
                7 -> { core.unstrike(k()); "unstrike" }
                8 -> { core.trash(setOf(k())); "trash" }
                9 -> { core.restore(setOf(k())); "restore" }
                10 -> { core.setPantry(k(), num()); "pantry" }
                11 -> { core.setHaveAll(setOf(k()), r.nextBoolean()); "have all" }
                12 -> { val u = UnitSize.entries.random(r); try { core.setHave(k(), u, num()) } catch (_: IllegalArgumentException) { }; "have" }
                13, 14 -> { val g = line?.quantities()?.groups?.randomOrNull(r); val q = num(); if (g != null) core.replace(line.key, g.unit.basis, q, g.unit); "amount $q" }
                15 -> { core.override(k(), UnitSize.entries.random(r)); "unit" }
                16 -> { core.move(setOf(k()), text()); "move" }
                17 -> { core.restoreAisle(k()); "aisle back" }
                18 -> { core.staple(setOf(k())); "staple" }
                19 -> { core.assign(k(), listOf(null, "s1", "s2").random(r), null); "assign" }
                20 -> { core.allocatePortion(line?.key ?: "x", line?.portions?.randomOrNull(r)?.id ?: "x", listOf(null, "s1").random(r)); "allocate" }
                21 -> { core.removeSource("Batch ${r.nextInt(4)}"); "remove batch" }
                22 -> { core.startNextTrip(); "next trip" }
                else -> { Parse.speech(text()); val t = text(); Suggest.list(core.state, t); Suggest.shareText(core.live().filter { !it.checked && !it.allHave() }); said++; "look" }
            }
            core.state.lines.values.firstOrNull { it.label.isBlank() || it.portions.isEmpty() || it.quantities().groups.any { g -> g.amount.signum() <= 0 } || it.have.values.any { h -> h.signum() < 0 } || it.key.isBlank() }?.let { odd.putIfAbsent("a line that cannot be: " + what.substringBefore(' '), "$what → $it") }
            core.state.pantry.entries.firstOrNull { it.value.signum() < 0 }?.let { odd.putIfAbsent("a home count below nothing: " + what.substringBefore(' '), "$what → $it") }
            core.live(); core.aisles(); core.state.placed(); core.live().forEach { l -> val w = ShopPages.say(l.label, l.portions.firstOrNull()?.original, l.quantities().groups).toString() + l.haveSummary(); if (w.contains("null") || w.contains("NaN") || w.contains("name=,")) odd.putIfAbsent("words", "$what → $w of $l") }
            if (core.state !== before && r.nextInt(3) == 0) { core.undo(); undone++; if (core.state != before) odd.putIfAbsent("Undo", what) }
        } catch (e: Throwable) { odd.putIfAbsent("error " + e.javaClass.simpleName + " at " + e.stackTrace.firstOrNull { "touchrecipe" in it.className }, "$what: $e") }
    }
    println("$n changes, $undone taken back; ${core.state.lines.size} lines at the end"); odd.forEach { (k, v) -> println("ODD $k :: ${v.take(500)}") }
}
