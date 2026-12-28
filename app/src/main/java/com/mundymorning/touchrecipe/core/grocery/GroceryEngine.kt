package com.mundymorning.touchrecipe.core.grocery

import com.mundymorning.touchrecipe.core.quantity.Quantities

data class ParsedIngredient(val quantity: Double?, val unit: Unit?, val unitText: String, val name: String)

object GroceryEngine {
    private val prepWords = Regex(
        """\b(fresh|freshly|large|small|medium|big|extra|ripe|raw|chopped|minced|diced|sliced|grated|shredded|peeled|""" +
            """softened|melted|divided|packed|optional|finely|roughly|thinly|boneless|skinless|cold|warm|hot|room temperature|to taste|""" +
            """for serving|for garnish|plus more|about|approximately|cut into[^,]*)\b""", RegexOption.IGNORE_CASE)

    fun parse(line: String): ParsedIngredient {
        val text = line.trim()
        val q = Quantities.parseLeading(text)
        if (q == null) return ParsedIngredient(null, null, "", text)
        var rest = text.substring(q.endIndex).trim()
        val amount = q.high ?: q.low
        // optional "(14 oz)" size note directly after the amount: keep it in the name, e.g. "1 (14 oz) can tomatoes"
        val paren = Regex("""^\(([^)]*)\)\s*""").find(rest)
        var sizeNote = ""
        if (paren != null) { sizeNote = paren.groupValues[1]; rest = rest.substring(paren.range.last + 1) }
        val tokenMatch = Regex("""^([A-Za-z.]+(?:\s?oz)?)\b""").find(rest)
        var unit: Unit? = null
        var unitText = ""
        if (tokenMatch != null) {
            val tok = tokenMatch.groupValues[1]
            val two = Regex("""^(fl\.?\s?oz|fluid ounces?)""", RegexOption.IGNORE_CASE).find(rest)
            val u = if (two != null) Units.byCanonical("fl oz") else Units.lookup(tok)
            when {
                u != null -> { unit = u; unitText = u.name; rest = rest.substring(two?.value?.length ?: tok.length).trim().removePrefix("of ").trim() }
                Units.isCountUnit(tok) -> { unitText = tok.lowercase().trimEnd('.').let(::singularUnit); rest = rest.substring(tok.length).trim().removePrefix("of ").trim() }
            }
        }
        if (sizeNote.isNotEmpty() && unit == null && unitText.isEmpty()) rest = "$rest ($sizeNote)"
        else if (sizeNote.isNotEmpty()) rest = "$rest ($sizeNote)"
        return ParsedIngredient(amount * 1.0, unit, unitText, rest.trim())
    }

    private fun singularUnit(u: String) = when {
        u == "pinches" -> "pinch"; u == "dashes" -> "dash"; u == "bunches" -> "bunch"; u == "loaves" -> "loaf"
        u.endsWith("es") && u.length > 4 && (u.endsWith("ches") || u.endsWith("xes")) -> u.dropLast(2)
        u.endsWith("s") -> u.dropLast(1)
        else -> u
    }

    fun displayName(raw: String): String {
        val noParen = raw.replace(Regex("""\([^)]*\)"""), " ")
        val head = noParen.substringBefore(",")
        val cleaned = head.replace(Regex("""\s+"""), " ").trim().trim('-', '–', ' ')
            .replace(Regex("""^((large|small|medium|big|extra|ripe|fresh|freshly)\s+)+""", RegexOption.IGNORE_CASE), "")
        return cleaned.ifEmpty { raw.trim() }
    }

    fun normalizeKey(name: String): String {
        var s = displayName(name).lowercase()
        s = s.replace(prepWords, " ").replace(Regex("""[^a-z\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
        s = s.split(' ').filter { it.isNotEmpty() && it !in setOf("of", "and", "or", "the", "a") }.joinToString(" ") { singular(it) }
        return s
    }

    private fun singular(w: String): String = when {
        w.length <= 3 -> w
        w.endsWith("ies") -> w.dropLast(3) + "y"
        w.endsWith("oes") -> w.dropLast(2)
        w.endsWith("ches") || w.endsWith("shes") || w.endsWith("sses") -> w.dropLast(2)
        w.endsWith("ss") || w.endsWith("us") -> w
        w.endsWith("s") -> w.dropLast(1)
        else -> w
    }
}
