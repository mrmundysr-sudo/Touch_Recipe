package com.mundymorning.touchrecipe.core.speech

/** Cook Mode read-aloud helpers that need no device: time amounts in a direction, display pieces for highlighting, and the wake-word command reader. */
object VoiceCommands {
    // ---------- time amounts ("5 minutes", "15-20 minutes", "1 ½ hours", "half an hour") ----------
    private const val AMT = "(?:\\d+(?:[.,]\\d+)?(?:\\s+\\d+/\\d+|\\s*[¼½¾⅐-⅞])?|\\d+/\\d+|[¼½¾⅐-⅞])"
    private const val UNIT = "(?:seconds?|secs?|minutes?|mins?|hours?|hrs?)"
    private val TIME_RE = Regex("$AMT(?:\\s*(?:-|–|—|to|or)\\s*$AMT)?\\s*-?\\s*$UNIT\\b|\\b(?:half\\s+an?|an?)\\s+(?:hour|minute)\\b", RegexOption.IGNORE_CASE)

    data class Span(val start: Int, val end: Int)
    data class Piece(val text: String, val time: Boolean, val spoken: Boolean)

    fun timeSpans(text: String): List<Span> = TIME_RE.findAll(text).map { Span(it.range.first, it.range.last + 1) }.toList()

    /**
     * The same letters, but a number stays on one line with its "minutes": the spaces between them don't let a line end there. Only "15 to 20 minutes" may
     * end after "to". As long as before, so a place in the one is the same place in the other.
     */
    fun together(text: String): String {
        val spans = timeSpans(text); if (spans.isEmpty()) return text
        val out = StringBuilder(text)
        for (s in spans) { val may = FIRST_PART.find(text.substring(s.start, s.end))?.let { s.start + it.range.last } ?: -1; for (i in s.start until s.end) if (out[i] == ' ' && i != may) out[i] = '\u00A0' }
        return out.toString()
    }
    private val FIRST_PART = Regex("^.*\\s(?:to|or|-|–|—)\\s", RegexOption.IGNORE_CASE)

    /** Cuts the text into consecutive pieces; joining them gives back the text. [hl] = (start, length) of the word being read. */
    fun segments(text: String, hl: Spoken.Range? = null): List<Piece> {
        if (text.isEmpty()) return emptyList()
        val spans = timeSpans(text)
        val cuts = sortedSetOf(0, text.length)
        for (s in spans) { cuts.add(s.start); cuts.add(s.end) }
        var h0 = -1; var h1 = -1
        if (hl != null && hl.length > 0) { h0 = hl.start.coerceIn(0, text.length); h1 = maxOf(h0, (hl.start + hl.length).coerceIn(0, text.length)); cuts.add(h0); cuts.add(h1) }
        val pts = cuts.toList(); val out = ArrayList<Piece>()
        for (i in 0 until pts.size - 1) {
            val a = pts[i]; val b = pts[i + 1]
            if (b <= a) continue
            out.add(Piece(text.substring(a, b), spans.any { a >= it.start && b <= it.end }, h1 > h0 && a >= h0 && b <= h1))
        }
        return out
    }

    // ---------- wake word + commands ----------
    const val WAKE_WORD = "recipe"
    private val ALIASES = mapOf(
        "next" to listOf("next", "nex"), "step" to listOf("step", "steps", "stepp", "stap"), "previous" to listOf("previous", "previews", "preview", "prior"),
        "repeat" to listOf("repeat", "repeated", "repeats", "repeating"), "that" to listOf("that", "it"), "the" to listOf("the", "this"), "stop" to listOf("stop", "stopped", "stops"),
    )
    data class Command(val say: List<String>, val cmd: String, val label: String)
    val COMMANDS = listOf(
        Command(listOf("next", "step"), "next", "Next step"), Command(listOf("previous", "step"), "previous", "Previous step"),
        Command(listOf("repeat", "that"), "repeat", "Repeat"), Command(listOf("repeat", "the", "step"), "repeat", "Repeat"),
        Command(listOf("stop"), "stop", "Stop"),
    )
    fun commandLabel(cmd: String) = COMMANDS.firstOrNull { it.cmd == cmd }?.label ?: cmd
    fun words(s: String): List<String> = s.lowercase().replace("’", "").replace("'", "").split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    private fun lev(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        return d[a.length][b.length]
    }
    /** "Recipe", plus the ways speech recognition commonly writes it: recipes, receipe, recipie, resipe, receipt. */
    fun isWake(w: String) = w == WAKE_WORD || w == "receipt" || (w.length in 5..8 && lev(w, WAKE_WORD) <= 1)
    private fun same(heard: String, want: String) = heard == want || (ALIASES[want] ?: emptyList()).contains(heard)
    private fun matchWords(rest: List<String>, c: Command) = c.say.size <= rest.size && c.say.indices.all { same(rest[it], c.say[it]) }
    private fun isPrefix(rest: List<String>, c: Command) = rest.size < c.say.size && rest.indices.all { same(rest[it], c.say[it]) }

    data class Feed(val command: String?, val event: String?, val heard: String)

    /**
     * Reads the recognizer's running transcript and finds "Recipe" followed by a command (same rules as the iPhone app):
     *  - a command is never returned unless the wake word came first;
     *  - each spoken command fires once (what was handled is remembered by word number, which is pulled back when the transcript gets shorter);
     *  - "Recipe" heard alone, or with the start of a phrase, is *armed*: the next words, even in a new recognition request, complete it.
     *    An armed wake word that gets no command expires after [windowMs];
     *  - newSession() is called when a fresh recognition request starts; an armed wake word survives it.
     * event is 'command' | 'armed' | 'rejected' | null (only on a change, so feedback is shown once).
     */
    class Parser(private val windowMs: Long = 8000) {
        private class Tok(val w: String, val pos: Double)
        private var base: List<Tok> = emptyList()
        private var floorPos = Double.NEGATIVE_INFINITY
        private var armedAt: Long? = null
        private var armKey: String? = null
        private var rejectedKey: String? = null
        private var last: List<Tok> = emptyList()
        private var armIdx: Int? = null

        private fun keyOf(t: Tok) = Math.round(t.pos * 2).toString()
        private fun text(toks: List<Tok>) = toks.joinToString(" ") { it.w }
        private fun out(command: String?, event: String?, heard: String = "") = Feed(command, event, heard)

        fun reset() { base = emptyList(); floorPos = Double.NEGATIVE_INFINITY; armedAt = null; armKey = null; rejectedKey = null; last = emptyList(); armIdx = null }

        /** A new recognition request started: keep an armed "Recipe" (and anything said after it), forget everything else. */
        fun newSession() {
            val ai = armIdx
            base = if (ai != null && armedAt != null) last.drop(ai).mapIndexed { k, t -> Tok(t.w, -1000.0 + k) } else emptyList()
            floorPos = Double.NEGATIVE_INFINITY; armIdx = if (base.isNotEmpty()) 0 else null; rejectedKey = null; last = base
            if (base.isNotEmpty()) armKey = keyOf(base[0]) else { armedAt = null; armKey = null }
        }

        fun feed(transcript: String, now: Long): Feed {
            val w = base + words(transcript).mapIndexed { i, s -> Tok(s, i.toDouble()) }
            last = w
            if (floorPos.isFinite() && floorPos > w.size - 1) floorPos = (w.size - 1).toDouble()   // a shorter transcript pulls the marker back
            var pending: Int? = null; var rejected: Pair<Int, String>? = null
            for (i in w.indices) {
                if (w[i].pos <= floorPos || !isWake(w[i].w)) continue
                val rest = w.drop(i + 1).map { it.w }
                val at = armedAt
                if (at != null && armKey == keyOf(w[i]) && now - at > windowMs) { floorPos = w[i].pos; armedAt = null; armKey = null; armIdx = null; continue }   // this "Recipe" waited too long
                val hit = COMMANDS.filter { matchWords(rest, it) }.maxByOrNull { it.say.size }
                if (hit != null) {
                    val endTok = w[i + hit.say.size]; floorPos = endTok.pos; armedAt = null; armKey = null; armIdx = null; rejectedKey = null
                    return out(hit.cmd, "command", text(w.subList(i, i + 1 + hit.say.size)))
                }
                if (rest.isEmpty() || COMMANDS.any { isPrefix(rest, it) }) { if (pending == null) pending = i }
                else if (rejected == null) rejected = i to rest[0]
                // anything else after "Recipe": not for us; keep looking for a later wake word
            }
            val p = pending
            if (p != null) {
                val key = keyOf(w[p]); armIdx = p
                if (armKey != key) { armKey = key; armedAt = now; rejectedKey = null; return out(null, "armed", text(w.drop(p))) }
                if (now - (armedAt ?: now) > windowMs) { floorPos = w[p].pos; armedAt = null; armKey = null; armIdx = null }
                return out(null, null, text(w.drop(p)))
            }
            armedAt = null; armKey = null; armIdx = null
            val rj = rejected
            if (rj != null && rj.second != rejectedKey) { rejectedKey = rj.second; return out(null, "rejected", "recipe ${rj.second}") }
            return out(null, null, "")
        }

        /** Drops a wake word that has waited too long. Returns true when it just expired (so the screen can say so). */
        fun tick(now: Long): Boolean {
            val at = armedAt
            if (at != null && now - at > windowMs) { armIdx?.let { i -> last.getOrNull(i)?.let { floorPos = it.pos } }; armedAt = null; armKey = null; armIdx = null; return true }
            return false
        }
        val armed: Boolean get() = armedAt != null
        /** Number of words in the transcript being read (so the screen can restart recognition before it gets long). */
        val size: Int get() = last.size
    }
}
