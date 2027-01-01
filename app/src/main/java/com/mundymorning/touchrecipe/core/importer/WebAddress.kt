package com.mundymorning.touchrecipe.core.importer

/** Web addresses the way people paste them and pages print them. */
object WebAddress {
    // every browser opens "…?ad=a|b" and "…/{id}", Java calls them no address at all
    private val refused = Regex("""["<>\[\]{}|\\^`]|%(?![0-9A-Fa-f]{2})""")
    /** The same address with such signs written the way they travel. */
    fun clean(url: String): String = refused.replace(url) { "%" + it.value[0].code.toString(16).uppercase().padStart(2, '0') }

    private val site = Regex("""^[a-z][a-z0-9+.-]*://(?:[^/?#@]*@)?([^/?#:@\s]+)""", RegexOption.IGNORE_CASE)
    /** "https://www.Example.com/cake" is on "example.com". */
    fun siteOf(url: String?): String? = url?.let { site.find(it) }?.groupValues?.get(1)?.lowercase()?.removePrefix("www.")?.ifEmpty { null }

    private val end = Regex("""[.,;\]>"'’”]+$"""); private val close = Regex("""[.,;\])>"'’”]+$""")
    /** An address that stood in a text, without the place on the page and without what only ends the sentence around it. */
    fun inText(found: String): String { val s = end.replace(found.substringBefore('#'), ""); return if (s.endsWith(")") && '(' !in s) close.replace(s, "") else s }
}
