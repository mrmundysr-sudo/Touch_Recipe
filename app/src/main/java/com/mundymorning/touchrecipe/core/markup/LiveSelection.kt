package com.mundymorning.touchrecipe.core.markup

import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import com.mundymorning.touchrecipe.core.importer.WebAddress
import com.mundymorning.touchrecipe.core.model.*
import kotlinx.serialization.json.*

/** What the person selected on a live web page in the in-app browser: one line per block of the page, each with its category. */
class LiveResult(val url: String, val title: String, val lines: List<CatLine>, val count: Int)

object LiveSelection {
    /** Reads what the page script returns (`window.__trLive.result()` as JSON). Null when it is not a selection. */
    fun parse(json: String?): LiveResult? {
        if (json.isNullOrBlank() || json == "null") return null
        return runCatching {
            val o = Json.parseToJsonElement(json).jsonObject
            val lines = o["lines"]?.jsonArray.orEmpty().mapNotNull { e -> val l = e.jsonObject; val cat = l["cat"]?.jsonPrimitive?.contentOrNull; val text = l["text"]?.jsonPrimitive?.contentOrNull
                if (cat != null && cat in Cats.SEQUENCE && !text.isNullOrBlank()) CatLine(cat, text) else null }
            LiveResult(o["url"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(), lines, o["count"]?.jsonPrimitive?.intOrNull ?: 0)
        }.getOrNull()
    }

    private fun host(u: String?) = WebAddress.siteOf(u).orEmpty()

    /**
     * The draft made from the selected words (the same parser as every import). [base] is the draft found while checking the page for recipe data: its
     * pictures and details are kept when the person stayed on that site. The page's address is kept as the source.
     */
    fun toDraft(r: LiveResult, base: ImportDraft?, now: Long): ImportDraft? {
        val text = Markup.linesToText(r.lines); if (text.isBlank()) return null
        val url = r.url.takeIf { it.isNotBlank() } ?: base?.recipe?.sourceUrl
        val made = TextRecipeParser.parse(text, ImportMethod.HTML, url, picked = true).withTidyAmounts()
        val same = base != null && host(url).isNotEmpty() && host(url) == host(base.recipe.sourceUrl ?: base.source.url)
        val recipe = made.recipe.copy(sourceUrl = url ?: made.recipe.sourceUrl, sourceName = host(url).ifEmpty { null } ?: made.recipe.sourceName,
            title = made.recipe.title.ifBlank { base?.recipe?.title.takeIf { same }.orEmpty().ifBlank { r.title } })
        return made.copy(recipe = recipe, method = ImportMethod.HTML, imageCandidates = if (same) base!!.imageCandidates else emptyList(),
            suggestedPhoto = if (same) base!!.suggestedPhoto else null, source = OriginalSource(SourceKind.WEB, url, base?.source?.files.orEmpty().takeIf { same } ?: emptyList(), text, now),
            // the page's own title stands in for one that was not picked, and then none is missing
            warnings = made.warnings.filter { it.field != "recipe" && (it.field != "title" || recipe.title.isBlank()) } + (if (same) base!!.warnings.filter { it.field == "photo" } else emptyList()) +
                ImportWarning("recipe", "Made from the words you picked on the page. Please check quantities and steps.", Severity.INFO))
    }
}
