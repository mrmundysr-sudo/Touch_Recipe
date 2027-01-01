package com.mundymorning.touchrecipe.core.importer

import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.quantity.Quantities

/** Turns pasted, typed, OCR'd or caption text into a draft recipe. Heuristic, so confidence is never HIGH. */
object TextRecipeParser {
    // a heading may carry a count or the scale buttons of a recipe card: "Ingredients (12)", "Ingredients 1x 2x 3x", "Ingredients: 10"
    private const val headTail = """(?:\s*\(?\d{1,3}\)?|(?:\s+\d(?:/\d)?\s?x)+|\s+(?:us customary|metric|scale|cook mode)(?:\s.*)?)?"""
    private val ingHeader = Regex("""^\W*(ingredients?|what you.?ll need|you will need|for the .*)\W*""" + headTail + """\W*$""", RegexOption.IGNORE_CASE)
    private val dirHeader = Regex("""^\W*(directions?|instructions?|method|preparation|steps?|procedure|how to make( it)?)\W*""" + headTail + """\W*$""", RegexOption.IGNORE_CASE)
    // the same, said in more words: "Cooking Instructions", "Ingredients needed", "Ingredients (US cup = 240 ml)"
    private val ingLonger = Regex("""^\W*(?:(?:the|recipe|all|your|our)\s+)?ingredients?(?:\s+(?:list|needed|required|(?:that\s+)?(?:you|we)(?:.?ll)?\s+need))?(?:\s*\([^()]{1,40}\))?\W*$""", RegexOption.IGNORE_CASE)
    private val dirLonger = Regex("""^\W*(?:(?:(?:the|cooking|recipe|baking|preparation|assembly|step[- ]by[- ]step)\s+){0,4}(?:directions?|instructions?|method|steps?)|step[- ]by[- ]step)(?:\s*\([^()]{1,40}\))?\W*$""", RegexOption.IGNORE_CASE)
    // what can be a heading as well, or a name: "Ingredients for banana bread", "How to make banana bread". It opens a part and never cuts one that is running
    private val ingMaybe = Regex("""^\W*(?:ingredients? (?:for|of)\s.{3,40}|(?:list of|main) ingredients|shopping list)\W*$""", RegexOption.IGNORE_CASE)
    private val dirMaybe = Regex("""^\W*(?:how (?:to|i|we) (?:make|cook|bake|prepare)\b.{0,50}|steps to make it|(?:let.?s )?make it|the process)\W*$""", RegexOption.IGNORE_CASE)
    private val noteHeader = Regex("""^\W*(?:(?:recipe|chef'?s?|cook'?s?|baker'?s?|expert|helpful|pro|top|my|our|kitchen|quick|extra|storage)\s+)?(notes?|tips?(?:\s+(?:and|&)\s+(?:tricks|notes))?(?:\s+from\s+(?:our|the)\s+\p{L}+)?|substitutions?|variations?|(?:the )?story(?: behind (?:it|(?:this|the) recipe))?)\W*:?\s*$""", RegexOption.IGNORE_CASE)
    // any leading marks (bullets, tick boxes, circled numbers, private-use glyphs) that are not text, a digit, a fraction or a bracket
    private val bullet = Regex("""^[^\p{L}\p{Nd}(\[¼½¾⅓⅔⅛⅜⅝⅞]+""")
    private val stepNum = Regex("""^\s*(?:step\s*)?\d{1,2}\s*[.):\-]\s+""", RegexOption.IGNORE_CASE)
    private val almostAmount = Regex("""^[Il]\d""")   // "l2 oz"
    private val qtyStart = Regex("""^\s*(?:\d|[¼½¾⅓⅔⅛⅜⅝⅞]|a\s+(?:pinch|dash|handful|few)|one\s|two\s|three\s|half\s)""", RegexOption.IGNORE_CASE)
    private val unitWord = Regex("""\b(cups?|tbsp|tsp|tablespoons?|teaspoons?|oz|ounces?|lbs?|pounds?|grams?|g|kg|ml|l|cloves?|cans?|pinch|dash|slices?|sticks?|packages?|bunch|sprigs?)\b""", RegexOption.IGNORE_CASE)

    // ---- browser print / PDF furniture that must never become part of a recipe ----
    /** [at]: for each line of [text] the number it had before. */
    data class CleanedText(val text: String, val sourceUrl: String?, val titleHint: String? = null, val at: List<Int> = emptyList())
    private val furniture = setOf("learn more", "print", "print recipe", "save", "save recipe", "share", "pin", "pin it", "pin recipe", "jump to recipe", "jump to video", "advertisement", "advertisement continue reading below", "ad", "skip to content", "menu", "cook mode", "prevent your screen from going dark",
        "cook mode prevent your screen from going dark", "scale", "units", "units scale", "us customary", "metric", "imperial", "us customary metric", "get recipe ingredients", "loading", "email", "tweet", "facebook", "pinterest")
    /** "1x 2x 3x", the buttons that make more of a recipe. */
    private val scales = Regex("""^(?:\d(?:/\d)?\s?x\s*){1,12}$""", RegexOption.IGNORE_CASE)
    private val word = Regex("""[\p{L}\p{N}]+""")
    private fun wordsOf(t: String): List<String> = word.findAll(t.lowercase()).map { it.value }.toList()
    private val urlOnly = Regex("""^(?:https?://|www\.)\S+$""", RegexOption.IGNORE_CASE)
    private val anyUrl = Regex("""https?://\S+""")
    private val stamp = Regex("""^\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}[,\s]+\d{1,2}[: ]\d{2}(?:\s*[AaPp]\.?[Mm]\.?)?$""")
    private val pageNo = Regex("""^page\s+\d+\s*(?:of|/)\s*\d+$""", RegexOption.IGNORE_CASE)
    private val loneMark = Regex("""^[^\p{L}\p{N}]{1,3}$""")
    private val inlineFooter = Regex("""\s*(?:https?://\S+\s+)?\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}[,\s]+\d{1,2}[: ]\d{2}(?:\s*[AaPp][Mm])?\b""")
    private val inlineUrlFragment = Regex("""\s*https?://\S*#\S*""")
    /** Chrome/Safari print header: "11/6/26, 3:04 PM  Page title". */
    private val stampedHeader = Regex("""^\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4},?\s+\d{1,2}[:\s\u2236]\d{2}(?:\s*[AaPp]\.?[Mm]\.?)?\s+\S.*$""")
    private val stampPrefix = Regex("""^\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4},?\s+\d{1,2}[:\s\u2236]\d{2}(?:\s*[AaPp]\.?[Mm]\.?)?\s+""")
    // what a page says around its recipe; a line made of nothing else is not the recipe's name
    private val pageWords = Regex("""(?<!\p{L})(?:home|search|menu|recipes?(?: (?:index|box))?|all recipes|shop|store|blog|about(?: (?:me|us))?|contact(?: (?:me|us))?|log ?(?:in|out)|sign (?:in|up|out)|register|(?:my )?account|cart|subscribe|newsletter|join(?: (?:now|us))?""" +
        """|(?:jump|skip|go|back|scroll) to (?:the )?(?:recipe|(?:main )?content|video|top|comments)|(?:print|pin|save|share|rate|tweet|email)(?: (?:this|the))?(?: (?:recipe|it|page))?|facebook|pinterest|instagram|twitter|tiktok|youtube|advertisements?|sponsored""" +
        """|desserts?|breakfasts?|brunch|lunch|dinners?|appetizers?|snacks|drinks|beverages|main (?:dish(?:es)?|courses?)|mains|side dishes|sides|soups|salads|breads""" +
        """|rated|out of|stars?|votes?|ratings?|reviews?|comments?|from|by|on|of|and|posted|published|updated|modified|last""" +
        """|jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?|(?:mon|tues|wednes|thurs|fri|satur|sun)day|\d+(?:st|nd|rd|th))(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val pageLine = Regex("""\b(?:affiliate links?|affiliate disclosure|all rights reserved|cookie (?:policy|settings))\b|^\W*(?:written |posted )?by\s.{2,40}?\W\s*(?:(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)\p{L}*\.?\s+\d{1,2},?\s+\d{4}|\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4})\W*$""", RegexOption.IGNORE_CASE)
    /** A line of the page around a recipe: "Home / Recipes / Dessert", "4.8 from 120 votes", "Posted on March 3, 2024", "★★★★★". */
    internal fun ofThePage(line: String) = pageLine.containsMatchIn(line) || pageWords.replace(line, " ").none { it.isLetter() }

    /** "Best Banana Bread Recipe - Site Name" -> "Best Banana Bread Recipe". */
    fun pageTitle(t: String): String? {
        val parts = t.trim().split(Regex("""\s+[|\-–—•·:]\s+"""))
        val best = (if (parts.size > 1 && parts.first().length >= 6) parts.first() else t.trim()).replace(Regex("""(?i)\s+recipe$"""), "").trim()
        return best.takeIf { it.length in 3..120 }
    }
    private val pageMark = Regex("""\s*\bpage\s+\d+\s*(?:of|/)\s*\d+\b\s*""", RegexOption.IGNORE_CASE)
    private val pageFraction = Regex("""\s+\d{1,3}/\d{1,3}$""")
    private val endHeader = Regex("""^\W*(?:nutrition(?:al)?(?: facts| information| info| values?| guide| data| disclaimers?)?(?: \(?per serving\)?)?|(?:\d+ )?(?:comments?|reviews?|ratings?|recipe reviews)(?: \(?\d+\)?)?|leave a (?:reply|comment|review|rating)(?: ?cancel reply)?""" +
        """|recipe ratings?|rate this(?: recipe)?|reviewed by .*|you (?:may|might)(?: also)? (?:like|enjoy|love)|you['’]?ll(?: also)? love|(?:related|similar|more) (?:recipes|articles|posts)|more (?:like this|from .{2,40})|recommended products""" +
        """|(?:did you (?:make|try|love)|(?:tried|try|love|loved|made|want to save) this|if you(?:['’]ve)? (?:make|made|try|tried) this)\b.*|save this recipe|get this recipe sent .*|(?:how-to |recipe |watch (?:the |our )?)?videos?|watch how to .*|share this(?: recipe)?""" +
        """|about (?:the author|me|us)|popular recipes|filed under.*|tags:?|(?:course|cuisine|keywords?|category)\s*:.*|last modified.*|where to buy|contact us|newsletter|keep reading|reader interactions|post navigation|discussion)\W*:?\s*$""", RegexOption.IGNORE_CASE)
    private val difficultyRe = Regex("""^di.{0,3}cult\w*\s*[:\-]\s*(\S.*)$""", RegexOption.IGNORE_CASE)
    private val bylineRe = Regex("""^by\s+(\S[^:]{1,40})$""", RegexOption.IGNORE_CASE)

    /** Removes page furniture (footers, stamps, page numbers, bare web addresses, lone punctuation, UI words) and reports the first page address. */
    fun cleanPageText(raw: String): CleanedText {
        var sourceUrl: String? = null
        var titleHint: String? = null
        val out = mutableListOf<String>(); val at = mutableListOf<Int>()
        for ((n, line0) in raw.replace("\r", "").split("\n").withIndex()) {
            var line = line0.trim()
            if (line.isEmpty()) { out += ""; at += n; continue }
            val first = anyUrl.find(line)?.value
            if (first != null && pageMark.containsMatchIn(line)) line = line.replace(pageMark, " ").trim()
            if (first != null && line.startsWith(first) ) line = line.replace(pageFraction, "")
            if (stampedHeader.matches(line) && first == null) {
                // the browser prints the page title beside the date: the best title a printed page has
                if (titleHint == null) titleHint = pageTitle(line.replace(stampPrefix, ""))
                continue
            }
            line = line.replace(inlineFooter, " ").replace(inlineUrlFragment, " ").trim()
            if (urlOnly.matches(line)) { if (sourceUrl == null) sourceUrl = WebAddress.inText(line); continue }
            if (line.isEmpty()) { if (first != null && sourceUrl == null) sourceUrl = WebAddress.inText(first); continue }
            if (stamp.matches(line) || pageNo.matches(line) || loneMark.matches(line) || scales.matches(line) || wordsOf(line).joinToString(" ") in furniture) continue
            out += line; at += n
        }
        return CleanedText(out.joinToString("\n"), sourceUrl, titleHint, at)
    }

    /** True when a PDF text layer looks damaged by web-font ligatures ("Di!iculty", an unmatched quote inside a word). */
    fun looksGarbled(text: String): Boolean {
        if (Regex("""[A-Za-z][!#%*][a-z]""").containsMatchIn(text) || text.contains('\uFFFD')) return true
        return text.lines().any { l -> l.count { it == '"' } % 2 == 1 && l.none { it == '\u201C' || it == '\u201D' } }
    }

    /** The lines under one heading; [head] and [at] are the numbers the heading and the lines have in the text. */
    private class Block(val order: Int, val head: Int) { val lines = ArrayList<String>(); val at = ArrayList<Int>() }
    /** A block the recipe is made of, with how many of its lines, and whether they are steps. */
    private class Used(val block: Block, val count: Int, val steps: Boolean) { val lines get() = block.lines.take(count) }
    /** What was read: the draft; the numbers of the lines it was made of, when both kinds of headings were there; and how many recipes stand under headings of their own. */
    private class Read(val draft: ImportDraft, val rows: List<Int>?, val recipes: Int)
    /** The parts of a text whose words a person picked (Markup.linesToText): each stands under the app's own heading, in this order. */
    private val pickedHeads = listOf("ing" to Regex("""^ingredients:?$""", RegexOption.IGNORE_CASE), "dir" to Regex("""^directions:?$""", RegexOption.IGNORE_CASE), "note" to Regex("""^notes:?$""", RegexOption.IGNORE_CASE))
    private val pickedTime = Regex("""^[^\p{L}\p{N}]*(?:\p{L}+\s+)?time\s*:""", RegexOption.IGNORE_CASE)
    private val saysBake = Regex("""^\W*bak""", RegexOption.IGNORE_CASE)

    /** [picked]: the words were picked on "Pick the words": every line belongs to the part it stands in, so there is nothing to look for and nothing to cut. */
    fun parse(raw: String, method: ImportMethod = ImportMethod.TEXT, sourceUrl: String? = null, titleHint: String? = null, picked: Boolean = false): ImportDraft =
        read(raw, method, sourceUrl, titleHint, picked).draft

    /** The number of the line with the recipe's name (-1: not found), and those of the rest. */
    class PageLines(val name: Int, val rows: List<Int>)
    /**
     * Which lines of a copied web page are its recipe. Null when the page has no list of ingredients and no steps under headings of their own, or
     * several recipes. "Pick the words" begins with these lines.
     */
    fun recipeLines(text: String): PageLines? {
        val r = read(text, ImportMethod.TEXT, null, null, false); val rows = r.rows ?: return null
        return if (r.recipes < 2) PageLines(nameOnPage(text.split("\n"), rows), rows) else null
    }

    private fun read(raw: String, method: ImportMethod, sourceUrl: String?, titleHint: String?, picked: Boolean): Read {
        val first = readWith(raw, method, sourceUrl, titleHint, picked, false); if (picked || first.rows != null) return first
        return readWith(raw, method, sourceUrl, titleHint, picked, true).takeIf { it.rows != null } ?: first
    }
    /** [wide]: also the less usual headings count: asked when the usual ones led to nothing. */
    private fun readWith(raw: String, method: ImportMethod, sourceUrl: String?, titleHint: String?, picked: Boolean, wide: Boolean): Read {
        val warnings = mutableListOf<ImportWarning>()
        val cleaned = cleanPageText(raw.replace('\u00a0', ' '))
        val pageUrl = sourceUrl ?: cleaned.sourceUrl
        val lines = cleaned.text.split("\n").map { it.trim() }.toMutableList()
        // a recipe card is often copied with the label on one line and its value on the next ("Cook Time:" / "1 hr 15 mins")
        val below = HashMap<Int, Int>()   // the line a value was taken from
        for (i in 0 until lines.size - 1) {
            if (lines[i].isEmpty()) continue
            var next = i + 1
            while (next < lines.size && lines[next].isEmpty()) next++
            Facts.factAcross(lines[i], lines.getOrNull(next))?.let { lines[i] = it; lines[next] = ""; below[i] = next }
        }
        val extras = mutableListOf<String>(); var author: String? = null
        val nonEmpty = lines.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) {
            return Read(ImportDraft(Recipe(sourceUrl = pageUrl, rawSource = raw), method, Confidence.LOW,
                listOf(ImportWarning("recipe", "No text was found to build a recipe from.", Severity.ERROR))), null, 0)
        }

        val known = HashMap<String, Int>(); var yieldRank = 0   // what the recipe says about itself: times and servings
        val sections = mapOf("pre" to mutableListOf<String>(), "ing" to mutableListOf(), "dir" to mutableListOf(), "note" to mutableListOf())
        var current = "pre"
        var sawIngHeader = false; var sawDirHeader = false
        val stepNumbers = mutableListOf<Int>()
        // every "Ingredients" / "Directions" heading starts its own block; the best block of each kind is chosen afterwards,
        // so a printed web page's menus and sidebars do not end up in the recipe
        val ingBlocks = ArrayList<Block>(); val dirBlocks = ArrayList<Block>(); val noteRows = ArrayList<Int>(); val factRows = ArrayList<Int>()
        var order = 0; var reached = -1; var row = 0
        fun open(kind: String) { current = kind; val b = Block(order, row); if (kind == "ing") { sawIngHeader = true; ingBlocks += b } else { sawDirHeader = true; dirBlocks += b } }
        /** Takes the times and the servings out of a line that holds nothing else. What its words say beyond the numbers goes to the notes. */
        fun takeFacts(line: String): Boolean {
            val facts = Facts.factsIn(line) ?: return false
            if (current != "pre" && current != "ing") { for (f in facts) if (f.key != "other") known.putIfAbsent(f.key, f.value); return false }   // among the steps and the notes the line stays where it is
            for (f in facts) {
                if (f.key == "servings") { if (f.rank >= yieldRank) { known["servings"] = f.value; yieldRank = f.rank } } else if (f.key != "other") known[f.key] = f.value
                if (f.more && f.text !in extras) extras += f.text
            }
            return true
        }

        for ((n, line) in lines.withIndex()) {
            if (line.isEmpty()) continue
            order++; row = cleaned.at[n]
            if (current == "pre") {
                val dm = difficultyRe.find(line)
                if (dm != null && line.length < 60) { extras += "Difficulty: ${dm.groupValues[1].trim()}"; continue }
                val bm = if (picked) null else bylineRe.find(line)
                if (bm != null && sections.getValue("pre").size <= 2 && line.none { it.isDigit() }) { author = bm.groupValues[1].trim(); continue }
            }
            if (current != "post" && (takeFacts(line) || (current == "pre" && Facts.loneLabel(line)))) { factRows += row; below[n]?.let { factRows += cleaned.at[it] }; continue }
            val own = if (picked) pickedHeads.indexOfFirst { it.second.containsMatchIn(line) } else -1
            if (own > reached) {
                reached = own; val kind = pickedHeads[own].first; if (kind == "note") current = "note" else open(kind)
                continue
            }
            // a step that wraps onto a line holding one word ("Combine first 6" / "ingredients.") is not a heading
            val wrapsStep = current == "dir" && line.endsWith(".") && dirBlocks.lastOrNull()?.lines?.lastOrNull()?.let { it.last() !in ".!?:;" } == true
            val more = wide || (picked && current != "pre")   // above the list "How to make banana bread" is a name
            val newIng = !wrapsStep && (ingHeader.matches(line) || (more && ingLonger.matches(line)) || (wide && current != "ing" && ingMaybe.matches(line))) && !line.startsWith("For the ", true)
            val newDir = !wrapsStep && (dirHeader.matches(line) || (more && dirLonger.matches(line)) || (wide && sawIngHeader && current != "dir" && dirMaybe.matches(line))) && !stepLabel.containsMatchIn(line)
            if (picked && current != "pre") { if (newIng || newDir) continue }   // the page's own heading, picked along with what stands under it
            else {
                if (newIng) { open("ing"); continue }
                if (newDir) { open("dir"); continue }
                if (!wrapsStep && noteHeader.matches(line)) { current = "note"; noteRows += row; continue }
                if ((sawIngHeader || sawDirHeader) && endHeader.matches(line)) { current = "post"; continue }
            }
            if (current == "post") continue   // page furniture after the recipe; the full text is still kept in rawSource
            val block = when (current) { "ing" -> ingBlocks.last(); "dir" -> dirBlocks.last(); else -> null }
            if (block != null) { block.lines += line; block.at += row } else { sections.getValue(current) += line; if (current == "note") noteRows += row }
        }
        val unplaced = mutableListOf<String>(); val used = ArrayList<Used>(); val recipes = recipesUnderHeadings(ingBlocks, dirBlocks)
        if (ingBlocks.isNotEmpty()) {
            val best = ingBlocks.maxBy { ingScore(it, dirBlocks) }
            var chosen: List<String> = best.lines
            if (sawDirHeader && !picked) {
                // cut the block where ingredient lines stop; what is cut is kept for review (of a whole printed page only what looks like an ingredient)
                var miss = 0; var cutAt = chosen.size
                for ((i, l) in chosen.withIndex()) { if (ingLike(l) || subHeader(l)) miss = 0 else if (l.length > 140 || ++miss == 5) { cutAt = i - (if (l.length > 140) 0 else 4); break } }
                if (cutAt < chosen.size && chosen.take(cutAt).count { ingLike(it) } >= 2) {
                    val rest = chosen.drop(cutAt); unplaced += if (rest.size <= 40) rest.filter { l -> l.any { it.isLetter() } } else rest.filter { ingLike(it) }.take(8); chosen = chosen.take(cutAt)
                }
                used += Used(best, if (best.lines.size - chosen.size <= REST) best.lines.size else chosen.size, steps = false)   // a few lines without amounts at the end still belong to the list
                // further blocks that are clearly ingredient lists (a recipe in parts), unless they repeat the chosen one
                val seen = chosen.toSet()
                ingBlocks.filter { b -> b !== best && b.lines.size >= 2 && b.lines.count { ingLike(it) } >= b.lines.size * 0.7 && b.lines.size <= 40 && b.lines.count { it in seen } < b.lines.size * 0.5 }
                    .sortedBy { it.order }.forEach { b -> used += Used(b, b.lines.size, steps = false); chosen = if (b.order < best.order) b.lines + chosen else chosen + b.lines }
            }
            sections.getValue("ing") += chosen
        }
        if (dirBlocks.isNotEmpty()) {
            val ingAt = ingBlocks.maxByOrNull { ingScore(it, dirBlocks) }?.order ?: 0
            val best = dirBlocks.firstOrNull { it.order > ingAt && stepChars(it.lines) > 0 } ?: dirBlocks.maxBy { stepChars(it.lines) }
            var chosen: List<String> = best.lines
            if (!picked) {
                // trailing menu-like lines (short, not sentences) after the last real step are page furniture
                val lastStep = chosen.indexOfLast { PageScan.stepLike(it) || stepNum.containsMatchIn(it) }
                if (lastStep >= 0 && chosen.size - lastStep > 4) chosen = chosen.take(lastStep + 1)
                // a long run of short lines in the middle is a menu or an advert block, not a step
                var run = 0; var cut = -1
                for ((i, l) in chosen.withIndex()) { if (l.length < 25 && !stepNum.containsMatchIn(l) && !subHeader(l) && l.last() !in ".!") { if (++run == 6) { cut = i - 5; break } } else run = 0 }
                if (cut > 0 && chosen.take(cut).any { PageScan.stepLike(it) }) chosen = chosen.take(cut)
            }
            used += Used(best, chosen.size, steps = true)
            chosen.forEach { l -> leadingStepNumber.find(l)?.groupValues?.get(1)?.toIntOrNull()?.let { stepNumbers += it } }
            sections.getValue("dir") += chosen
        }

        val pre = sections.getValue("pre")
        // lines of the page above the name
        val above = if (picked) 0 else pre.indexOfFirst { !ofThePage(it) }.coerceAtLeast(0)
        pre.subList(0, above).clear()
        // Headerless text: classify lines
        if (!picked && !sawIngHeader && !sawDirHeader) {
            val title = pre.firstOrNull { !looksLikeIngredient(it) && it.length < 100 }
            val body = pre.filter { it != title }
            pre.clear(); title?.let { pre += it }
            body.forEach { sections.getValue(if (looksLikeIngredient(it) && it.length < 120) "ing" else "dir") += it }
        } else if (sawIngHeader && !sawDirHeader && sections.getValue("dir").isEmpty()) {
            // Directions without a header: trailing long sentences in the ingredient block
            val ing = sections.getValue("ing")
            val split = ing.indexOfFirst { !looksLikeIngredient(it) && it.length > 40 }
            if (split > 0) { val tail = ing.subList(split, ing.size).toList(); repeat(tail.size) { ing.removeAt(ing.size - 1) }; sections.getValue("dir") += tail }
        }

        val bake = known["bake"]
        if (bake != null && known["cook"] != null && bake != known["cook"] && extras.none { saysBake.containsMatchIn(it) }) extras += "Bake time: $bake minutes"
        if (picked) { val name = pre.indexOfFirst { !pickedTime.containsMatchIn(it) }; val title = pre.getOrNull(name); extras += pre.filterIndexed { i, _ -> i != name }; pre.clear(); title?.let { pre += it } }
        // a line under the title that credits a person ("Carmen & Bill Biddle", "by Anna Lee") belongs in Notes, not in the description
        else if (method == ImportMethod.OCR && titleHint == null && pre.size >= 2 && PictureGuess.titleLike(pre[0]) && PictureGuess.looksLikeCredit(pre[1])) { extras += pre[1]; pre.removeAt(1) }
        val hint = titleHint ?: cleaned.titleHint
        val pagePrint = above + pre.size > 12   // a whole printed page: what precedes the recipe is mostly menus
        val rows = if (sawIngHeader && sawDirHeader && !picked) rowsOf(used, factRows, noteRows) else null
        val named = if (pagePrint && hint == null && rows != null) raw.split("\n").let { all -> all.getOrNull(nameOnPage(all, rows))?.trim() } else null
        val title = cleanTitle(hint ?: named ?: pre.firstOrNull { it.length < 120 }.orEmpty())
        val unbroken = lines.maxOf { it.length } > 120   // a text with such a line was never broken to fit a page
        val ingredients = ingredientsOf(sections.getValue("ing").flatMap(::apartFromHeading), unbroken).map { Ingredient(text = if (it.header) it.text.trimEnd(':').trim() else it.text, header = it.header) }
        val directions = mergeWrapped(sections.getValue("dir").filter { !loneStepLabel.matches(it) }.map { l -> Line(stepNum.replace(bullet.replace(l, ""), "").trim(), bullet.containsMatchIn(l) || stepNum.containsMatchIn(l)) }.filter { it.text.isNotEmpty() }, unbroken)
            .let { all -> val capitals = all.count { it == it.uppercase() } * 2 > all.size; all.map { it to (stepHeading(it) || namesAPart(it, capitals)) } }
            .map { (it, heading) -> if (heading) Direction(text = it.trimEnd(':', ' '), header = true) else Direction(text = Quantities.tidyAmounts(it), timerSeconds = Durations.timerSeconds(it)) }
        val host = WebAddress.siteOf(pageUrl)
        val notes = (listOfNotNull(author?.takeIf { pageUrl != null }?.let { "By $it" }) + extras + sections.getValue("note").map { bullet.replace(it, "").trim() }).joinToString("\n")
        val intro = (if (pagePrint) emptyList() else if (hint == null) pre.drop(1) else pre.filter { cleanTitle(it) != title }).joinToString(" ").trim()

        if (method == ImportMethod.OCR && !picked) {
            fun kindOf(l: String): String = when {
                l.isBlank() -> "blank"
                ingHeader.matches(l) || dirHeader.matches(l) || noteHeader.matches(l) -> "heading"
                Facts.factsIn(l) != null || Facts.isLabel(l) -> "meta"
                PageScan.stepLike(l) && !ingLike(l) -> "step"
                ingLike(l) -> "ingredient"
                else -> "other"
            }
            val starts = PictureGuess.recipeStarts(nonEmpty, ::kindOf)
            if (starts.size >= 2) warnings += ImportWarning("recipe", "This picture may hold more than one recipe (${starts.take(4).joinToString(", ") { "“${nonEmpty[it]}”" }}). Check that the title, ingredients and directions all belong to one recipe; the original picture is kept.")
        }
        if (title.isEmpty()) warnings += ImportWarning("title", "We couldn’t tell what this recipe is called. Please add a title.")
        if (ingredients.none { !it.header }) warnings += ImportWarning("ingredients", "No ingredients were recognized. Check the ingredients list.")
        if (directions.none { !it.header }) warnings += ImportWarning("directions", "No directions were recognized. Check the directions.")
        warnings += ImportWarning("recipe", if (method == ImportMethod.OCR) "Text was read from a photo or file and may contain mistakes. Please check quantities and steps." else "Recipe text was interpreted automatically. Please check each field.", Severity.INFO)

        // numbered steps that skip a number mean a step was lost on the way in
        val distinct = stepNumbers.distinct()
        if (distinct.size >= 3 && distinct == distinct.sorted() && distinct.first() == 1) {
            val missing = (1..distinct.last()).filter { it !in distinct }
            if (missing.isNotEmpty() && missing.size <= 5) warnings += ImportWarning("directions", "Step${if (missing.size == 1) "" else "s"} ${missing.joinToString(", ")} ${if (missing.size == 1) "seems" else "seem"} to be missing: the numbering jumps. Compare with the original.")
        }
        val confidence = when {
            title.isNotEmpty() && ingredients.isNotEmpty() && directions.isNotEmpty() && (sawIngHeader || sawDirHeader) && method != ImportMethod.OCR -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
        val recipe = Recipe(
            title = title, description = intro, notes = notes, sourceUrl = pageUrl, sourceName = host ?: author,
            prepMinutes = known["prep"], cookMinutes = known["cook"] ?: bake, totalMinutes = known["total"], servings = known["servings"],
            ingredients = ingredients, directions = directions, rawSource = raw,
        )
        return Read(ImportValidator.validate(ImportDraft(recipe, method, confidence, warnings, unplaced = unplaced.distinct())), rows, recipes)
    }

    private fun ingLike(l: String) = looksLikeIngredient(l) || PageScan.ingredientLike(bullet.replace(l, ""))
    private fun subHeader(l: String) = l.length < 50 && (l.endsWith(":") || (l.startsWith("For ", true) && l.split(' ').size <= 4 && l.none { it.isDigit() || it == ',' }))
    private fun stepChars(b: List<String>) = b.filter { PageScan.stepLike(it) }.sumOf { it.length }

    /** How convincing a block under an "Ingredients" heading is: many ingredient lines, few others, directions right after it. */
    private fun ingScore(b: Block, dirBlocks: List<Block>): Double {
        val n = b.lines.size; if (n == 0) return -1.0
        val head = b.lines.take(40); val l = head.count { ingLike(it) }
        val next = dirBlocks.map { it.order }.filter { it > b.order }.minOrNull()
        return l * Math.sqrt(l.toDouble() / head.size) + (if (next != null && next - b.order <= n + 2) 2.0 else 0.0)
    }

    private const val PARTS = "appetizers?|starters|snacks|beverages|drinks|breads|breakfasts?|brunch|lunch(?:es)?|dinners|soups|stews|salads|dressings|sandwiches|dish(?:es)?|courses?|entr[eé]es|meats?|poultry|seafood|fish|vegetables|sides|sauces|desserts?|cakes|cookies|pies|candies|sweets|holidays?|miscellaneous"
    /** A chapter of a cookbook, or the book itself: "Soups & Salads", "The Smith Family Cookbook". It is no name when one stands below it. */
    internal val CHAPTER = Regex("""^(?=.*\b(?:$PARTS)\b)\W*(?:(?:hearty|easy|quick|holiday|christmas|family|our|favorite|main|side|first|sweet|savory|homemade|other)\s+){0,6}(?:(?:$PARTS|rolls|biscuits|muffins|beef|pork|chicken|pasta|rice|eggs|cheese|casseroles|relishes|pickles|brownies|bars|pastries|puddings)(?:\s*(?:,|&|\band\b|/|\+|-)\s*|\W*$)){1,40}$|\b(?:cook\s?books?|recipes|recipe (?:book|box|collection))\W*$""", RegexOption.IGNORE_CASE)
    /** Words that tell a dish from a person: "Beef Stew" and "Rose Miller". */
    internal val DISH = Regex("""\b(?:soups?|stews?|salads?|sandwich(?:es)?|cakes?|cupcakes?|pies?|tarts?|breads?|rolls?|buns?|biscuits?|muffins?|pancakes?|waffles?|cookies|brownies|bars|fudge|candy|pudding|custard|cobbler|crisp|casseroles?|chili|curry|pasta|spaghetti|noodles|lasagna|pizza|tacos|rice|beans|potatoes|slaw|dip|sauce|gravy|dressing|jam|jelly|relish|pickles|punch|tea|chicken|turkey|beef|pork|ham|lamb|meat\s?loaf|meatballs|fish|salmon|shrimp|eggs?|omelet|cheese|roast|steaks?|ribs|squares|balls|bake)\b""", RegexOption.IGNORE_CASE)
    /** Lines of a page that are never the name of its recipe. */
    private val noName = Regex("""^\W*(?:home|search|menu|(?:skip|jump|scroll|back|go|join) to .*|print.*|pin\b.*|save.*|share.*|rate\b.*|follow.*|view all|notes?|about\b.*|equipment|ingredients?\b.*|instructions?|directions?|method|tips?\b.*|.*\?|.*\brecipes|recipe|by\b.*|written by\b.*|(?:last )?(?:updated|published|posted|modified)\b.*|categor.*|(?:gluten|dairy|nut|egg|grain|sugar)[ -]free|vegan|vegetarian|keto|paleo|whole30|low[ -]carb|(?:prep|cook|bake|total|active|chill|rest|additional)(?:ing)? ?(?:time)?|(?:course|cuisine|keywords?|author)\b.*|.*\b(?:comments?|reviews?|votes?|ratings?|newsletters?|cook ?books?|privacy|policy|contact|subscribe|log ?in|sign (?:in|up)|minutes?|mins?|hours?|servings?|calories|copyright|advertisement|disclosure|classes|facebook)\b.*)\W*$""", RegexOption.IGNORE_CASE)
    private val smallWords = "the a an and or of with in on for to from my your our best easy quick simple homemade recipe recipes how make made".split(' ').toSet()
    private val capitalStart = Regex("""^\P{L}*\P{Ll}"""); private val pluralEnd = Regex("""e?s$""")
    /**
     * The line of a copied web page that names its recipe, or -1. It stands above the list, mostly more than once (over the page and on the recipe card),
     * and its words come back among the ingredients and the steps.
     */
    private fun nameOnPage(lines: List<String>, rows: List<Int>): Int {
        val first = rows[0]; val used = rows.toSet(); val tokens = lines.take(3000).map { wordsOf(it) }; val all = tokens.map { it.joinToString(" ") }; val apart = all.map { " $it " }
        val said = rows.drop(1).flatMapTo(HashSet()) { tokens.getOrNull(it).orEmpty() }
        var best = -1; var most = Double.NEGATIVE_INFINITY
        for (i in 0 until minOf(first, all.size)) {
            val t = lines[i].trim(); val w = tokens[i]; val key = all[i]
            if (key.isEmpty() || i in used || t.length < 4 || t.length > 110 || w.size > 16 || (t.last() in ".!?" && t.length > 60) || t.last() in ":;," || !capitalStart.containsMatchIn(t) || noName.containsMatchIn(t) || CHAPTER.containsMatchIn(t) || looksLikeIngredient(t)) continue
            val core = w.filter { x -> x.length > 2 && x !in smallWords && !x.all { it in '0'..'9' } }; if (core.isEmpty()) continue
            var times = 0.0; for (n in all.indices) if (all[n] == key) times += 1 else if (w.size > 1 && all[n].length < 200 && apart[i] in apart[n]) times += 0.6
            val known = core.count { it in said || pluralEnd.replace(it, "") in said || "${it}s" in said }.toDouble() / core.size
            val score = 0.8 * minOf(4.0, times) + 2 * known + (if (first - i <= 15) 2.5 else if (first - i <= 45) 1.7 else 0.0) - 0.13 * maxOf(0, w.size - 8) - (if (core.size == 1) 2 else 0) + (if (DISH.containsMatchIn(t)) 1 else 0)
            if (score >= most) { most = score; best = i }
        }
        return best
    }

    /** So many lines without amounts may end a list of ingredients ("Fresh herbs", "Fried shallots"). */
    private const val REST = 10
    /** How many different recipes the text holds, each with a list of ingredients and steps under headings of their own. */
    private fun recipesUnderHeadings(ingBlocks: List<Block>, dirBlocks: List<Block>): Int {
        val lists = ingBlocks.filter { b -> b.lines.count { ingLike(it) } >= 3 }; val seen = HashSet<String>(); var n = 0
        lists.forEachIndexed { i, b ->
            val end = lists.getOrNull(i + 1)?.order ?: Int.MAX_VALUE; if (dirBlocks.none { it.order > b.order && it.order < end && stepChars(it.lines) >= 40 }) return@forEachIndexed
            if (b.lines.count { it in seen } >= b.lines.size * 0.5) return@forEachIndexed   // the same recipe once more
            n++; seen += b.lines
        }
        return n
    }
    /** The numbers of the lines the recipe is made of: its blocks with their headings, the times above or in them, and the notes right below. */
    private fun rowsOf(used: List<Used>, facts: List<Int>, notes: List<Int>): List<Int>? {
        val blocks = used.filter { it.count > 0 }
        if (blocks.none { u -> !u.steps && u.lines.count { ingLike(it) } >= 3 } || blocks.none { it.steps && stepChars(it.lines) >= 40 }) return null
        val rows = java.util.TreeSet<Int>(); for (u in blocks) { rows += u.block.head; rows += u.block.at.take(u.count) }
        val first = rows.first(); val last = rows.last()
        rows += facts.filter { it >= first - 30 && it <= last }
        val near = notes.indexOfFirst { it > last && it <= last + 12 }
        if (near >= 0) rows += notes.subList(near, minOf(notes.size, near + 9)).takeWhile { it <= notes[near] + 16 }
        return rows.toList()
    }

    /** "Step 1", "Step 2:" label a single step; they are not the Directions heading. */
    private val stepLabel = Regex("""^\W*steps?\s*\d""", RegexOption.IGNORE_CASE)
    private val leadingStepNumber = Regex("""^\s*(?:step\s*)?(\d{1,2})\s*[.):\-]\s+""", RegexOption.IGNORE_CASE)
    private fun cleanTitle(s: String) = bullet.replace(s, "").trim().trim('#', '*', ' ').trim()

    fun looksLikeIngredient(line: String): Boolean {
        val t = bullet.replace(line, "").trim()
        if (t.length > 120 || t.isEmpty()) return false
        if (stepNum.containsMatchIn(t) && !qtyStart.containsMatchIn(t.replace(stepNum, ""))) return false
        if (qtyStart.containsMatchIn(t) && (unitWord.containsMatchIn(t) || t.split(' ').size <= 6)) return !endsLikeSentence(t) || unitWord.containsMatchIn(t)
        return t.split(' ').size <= 4 && unitWord.containsMatchIn(t)
    }

    private fun endsLikeSentence(t: String) = t.endsWith(".") && t.split(' ').size > 8

    private val terminal = Regex("""[.!?:;]$""")
    private val continuation = Regex("""^[a-z(\[,;)]""")
    /** A line that is only a step label ("Step 2", "Step 2:") carries no instruction; the next line is that step. */
    private val loneStepLabel = Regex("""^\W*steps?\s*\d{1,2}\s*[.):\-]?\W*$""", RegexOption.IGNORE_CASE)
    private val forPart = Regex("""^(?:For|FOR) \p{L}""")
    private val headingAtTheEnd = Regex("""^(.*\S)\s+(FOR(?: THE)? [A-Z][A-Z '&-]{2,30}:?|For the [\p{L} '&-]{3,30}:)$""")
    private val notAllCapitals = Regex("""\p{Ll}.*\S""")

    /**
     * A line that names the part of the dish what follows belongs to: "FOR THE FRY MIX", "For the sauce", "Dressing:". It is a line of
     * its own, never the end of the line above. [capitals]: everything around it is in capitals too, so capitals say nothing. [open]: the
     * line above ends in a comma, so a single word in capitals ("DIVIDED") still belongs to it.
     */
    fun namesAPart(t: String, capitals: Boolean = false, open: Boolean = false): Boolean {
        val words = t.trim().split(Regex("""\s+""")).size
        if (t.length >= 50 || words > 7 || qtyStart.containsMatchIn(t) || t.none { it.isLetter() } || t.any { it.isDigit() || it == ',' }) return false
        if (t.endsWith(":")) return true
        if (t.length >= 40 || terminal.containsMatchIn(t)) return false
        return (forPart.containsMatchIn(t) && words <= 6) || (!capitals && t == t.uppercase() && !(open && words == 1))
    }
    /** "1 tsp salt FOR THE FRY MIX": two lines of a page read as one. */
    private fun apartFromHeading(line: String): List<String> {
        val cut = (line.length - 80).coerceAtLeast(0); val m = headingAtTheEnd.find(line.substring(cut)) ?: return listOf(line)   // only the end of a line: a whole page can come as a single one
        val front = line.substring(0, cut) + m.groupValues[1]; return if (notAllCapitals.containsMatchIn(front)) listOf(front, m.groupValues[2]) else listOf(line)
    }

    /** A short line ending in ":" ("Chill the dough:") heads the steps under it; it is not a step itself. */
    private fun stepHeading(t: String) = t.length < 50 && t.endsWith(":") && t.trim().split(Regex("""\s+""")).size <= 7
    /** A line that stops on one of these words continues on the next line, even when that line starts with a number. */
    private val dangling = Regex("""\b(?:at|to|for|in|on|of|and|or|the|a|an|with|until|about|into|than|by|from|over|under|every|each|around|between)$""", RegexOption.IGNORE_CASE)
    private val numberStart = Regex("""^[\d¼½¾⅐-⅞]""")
    /** "20 minutes more.", "350°F", "1/4 inch thick": how long, how hot or how thick is never the beginning of a step. */
    private val howLong = Regex("""^[\d¼½¾⅐-⅞][\d\s./⁄¼½¾⅐-⅞–—-]*(?:(?:to|or|more|full|additional)\s+[\d\s./⁄¼½¾⅐-⅞–—-]*){0,6}(?:[°º]|(?:degrees?|minutes?|mins?|hours?|hrs?|seconds?|secs?|days?|weeks?|inch(?:es)?|times)\b)""", RegexOption.IGNORE_CASE)
    /** Words no step ends on, whatever the next line starts with. */
    internal val stuck = Regex("""\b(?:the|a|an|and|or|of|with|at|into|from|than|until|between)$""", RegexOption.IGNORE_CASE)
    /** Is this line the rest of the one above it? A semicolon is a clause break, not the end of a step; nothing goes on across an empty line. */
    fun continues(prev: String, text: String): Boolean = prev.isNotEmpty() && text.isNotEmpty() && prev.last() !in ".!?:" && (continuation.containsMatchIn(text) ||
        if (prev.last() in ",;" || stuck.containsMatchIn(prev)) !namesAPart(text, open = true) else howLong.containsMatchIn(text) || (numberStart.containsMatchIn(text) && dangling.containsMatchIn(prev)))

    /** A line without its marks, and whether it had any. */
    private class Line(val text: String, val mark: Boolean)
    /**
     * Was the line above full? Text that was printed is broken where the next word had no room; a list somebody typed, or copied from a web page, is
     * broken where the next thing begins. Returns (above, line) -> true when the first word of the line would hardly have fitted above.
     * [unbroken]: the text has lines too long for any page, so none of its lines was broken for want of room.
     */
    private fun full(lines: List<Line>, unbroken: Boolean): (String, String) -> Boolean {
        val width = lines.maxOfOrNull { breadth(it.text) } ?: 0.0
        return { above, line -> !unbroken && breadth("$above ${line.substringBefore(' ')}") > width * 0.95 }
    }
    private const val NARROW = "iljtfrI.,:;'’!|()[]/- "; private const val WIDE = "mwMW@%"
    /** How much room a line takes in print, in letters of common width: an "l" is narrow, an "m" is wide. */
    private fun breadth(line: String): Double {
        var n = 0.0; for (c in line) if (!c.isLowSurrogate()) n += if (c in NARROW) 0.6 else if (c in WIDE) 1.65 else if (c.category == CharCategory.UPPERCASE_LETTER) 1.3 else 1.0
        return n
    }
    private fun small(t: String) = t.firstOrNull()?.category == CharCategory.LOWERCASE_LETTER

    /** Joins wrapped lines into steps. A line continues the previous one when that one has no sentence ending and either stops on a comma or a
     *  word no sentence ends on, or this one starts like a continuation; lines that carried their own bullet or number always start a new step. */
    private fun mergeWrapped(items: List<Line>, unbroken: Boolean): List<String> {
        val out = mutableListOf<String>(); val noRoom = full(items, unbroken)
        val careless = items.isNotEmpty() && !items[0].mark && small(items[0].text)   // "preheat the oven": whoever begins like this begins every step like this
        items.forEachIndexed { i, item ->
            val prev = out.lastOrNull(); val text = item.text
            if (!item.mark && prev != null && continues(prev, text) && !(careless && small(text) && prev.last() !in ",;(" && !stuck.containsMatchIn(prev) && !noRoom(items[i - 1].text, text)))
                out[out.lastIndex] = if (prev.endsWith("-") && text.first().isLowerCase()) prev.dropLast(1) + text else "$prev $text"
            else out += text
        }
        return out
    }

    /** "to taste", "or more", "at room temperature": words that go on with the ingredient above, and ones it cannot end on. */
    private val goesOn = Regex("""^(?:[,;)]|\((?!optional\)\s)|(?:and|or|plus|to|for|at|with|in|into|if|from|but|as|such|see|about|preferably|ideally|divided|softened|melted|optional)\b(?![^:]{0,25}:))""")
    private val hangs = Regex("""\b(?:and|or|plus|of|with|for|to|in|into|at|about|a|an|the)$""", RegexOption.IGNORE_CASE)
    /** What an ingredient never ends on when its line is full: "2 cups freshly grated" / "Parmesan cheese". */
    private val unfinished = Regex("""\b(?:freshly|finely|roughly|coarsely|thinly|lightly|ground|grated|shredded|unsalted|salted|fresh|dried|frozen|cooked|smoked|cold|hot|warm|large|medium|small|whole|extra|virgin|plain|light|dark|heavy|sweet|black|white|red|green|yellow|brown|golden|all-purpose|self-rising|granulated|powdered|unsweetened|skinless|boneless|baking|cooking|whipping|vanilla|cocoa|olive|vegetable|canola|coconut|almond|sesame|maple|soy|chili|cider|parmesan|cheddar|mozzarella|greek|italian|organic|low-sodium|reduced-sodium|kosher|sea|lemon|lime|chicken|beef|monk|gluten|free|gourmet|room|see|use|your|any|other|not|on|by|if|from|but|as)$""", RegexOption.IGNORE_CASE)
    /** What begins an ingredient of its own although no amount stands before it: "pinch of salt", "zest from 1 lemon". */
    private val begins = Regex("""^(?:(?:a |an |good |small |large |big |generous ){0,6}(?:pinch|handful|dash|splash|squeeze|drizzle|sprinkle|zest|juice|knob)|(?:sea |kosher |table |flaky )?salt|flaky|toasted|nutritional|edible|assorted|additional|extra|optional:|(?:non-?stick |cooking ){0,3}spray|olive oil|ice|honey|water)\b""", RegexOption.IGNORE_CASE)
    private val capitalEnd = Regex("""\s\p{Lu}[^\s]*$""")   // "2 Tablespoons Crushed Nilla": in such a list a capital does not begin anything
    /** An amount and nothing it is of: "3 tablespoons (21 grams)", "1 cup /". */
    private val amountAlone = Regex("""^[\d¼½¾⅐-⅞][\d\s./⁄¼½¾⅐-⅞–-]*(?:(?:to|or)\s[\d\s./⁄¼½¾⅐-⅞–-]+)?\s*(?:x\s)?(?:cups?|c\.?|tablespoons?|tbsps?\.?|tbs\.?|teaspoons?|tsps?\.?|grams?|g|kg|ml|l|lit(?:er|re)s?|ounces?|oz\.?|pounds?|lbs?\.?|fl\.? ?oz\.?|cans?|boxe?s?|packages?|packets?|pkgs?\.?|bottles?|jars?|bags?|sticks?|cloves?|large|medium|small)?\s*(?:\([^)]*\)\s*)?[/+]?$""", RegexOption.IGNORE_CASE)
    private val closes = Regex("""^[^(]*\)""")
    private val listName = Regex("""^(?=\p{Lu})(?:[Ii]ngredients? for .{2,40}|(?:[\p{L}'’&-]+\s+){1,3}[Ii]ngredients)$""")   // "Dry ingredients", "Ingredients for the filling": a part of the list
    private class Item(var text: String, val header: Boolean)
    /** The ingredients and the headings of a block of lines: "1 cup butter," and "softened" are one ingredient, "1 egg" and "pinch of salt" are two. */
    private fun ingredientsOf(block: List<String>, unbroken: Boolean): List<Item> {
        // first of all the misread ones: "l cup butter" would seem to be the rest of the line above, and "| cup" would lose its 1
        val items = block.map { Quantities.fixMisreadOne(it) }.map { Line(bullet.replace(it, "").trim(), bullet.containsMatchIn(it)) }.filter { it.text.isNotEmpty() }
        val noRoom = full(items, unbroken); val commas = items.count { it.text.endsWith(",") } > items.size / 2.0   // a comma behind every ingredient says nothing
        val out = ArrayList<Item>()
        items.forEachIndexed { i, item ->
            val t = item.text; val last = out.lastOrNull(); val above = last?.takeIf { !it.header }?.text; val comma = !commas && above?.endsWith(",") == true
            val open = above != null && above.count { it == '(' } > above.count { it == ')' }; val end = above?.takeLast(60).orEmpty()   // how the line above ends; it can grow long
            val part = namesAPart(t, capitals = last != null && last.text == last.text.uppercase(), open = comma) || (listName.containsMatchIn(t) && !comma && !open && !hangs.containsMatchIn(end))
            val rest = above != null && !part && !item.mark && !t.endsWith(":") && t.length < 80 && !almostAmount.containsMatchIn(t) &&
                if (qtyStart.containsMatchIn(t)) (open && closes.containsMatchIn(t)) || hangs.containsMatchIn(end)
                else comma || open || hangs.containsMatchIn(end) || goesOn.containsMatchIn(t) ||
                    (noRoom(items[i - 1].text, t) && (unfinished.containsMatchIn(end) || amountAlone.containsMatchIn(above) || ((small(t) || capitalEnd.containsMatchIn(end)) && !above.endsWith(")") && !begins.containsMatchIn(t))))
            if (rest) { last!!.text = "$above $t"; return@forEachIndexed }
            val header = part || t.endsWith(":") || (t.length < 40 && t.startsWith("For ", true) && t.split(' ').size <= 4 && t.none { it.isDigit() || it == ',' }) || (t.length < 40 && t == t.uppercase() && t.any { it.isLetter() } && !qtyStart.containsMatchIn(t))
            out += Item(t, header)
        }
        return out
    }
}
