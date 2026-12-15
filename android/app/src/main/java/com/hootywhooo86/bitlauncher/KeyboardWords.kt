package com.hootywhooo86.bitlauncher

import android.content.Context
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * The keyboard's words: the bundled list (assets/keyboard/en_words.txt) plus words you've taught
 * it. Finds completions, spelling fixes and the word a swipe traced. Everything stays on the phone.
 */
class WordList(entries: List<Pair<String, Float>>, next: Map<String, List<Pair<String, Float>>> = emptyMap()) {
    class Word(val text: String, val score: Float) {
        /** Lower case with apostrophes dropped: "Don't" and "dont" share a key. */
        val key = keyOf(text)
    }

    companion object {
        fun keyOf(s: String) = s.lowercase().replace("'", "").replace("’", "")

        @Volatile
        private var loaded: WordList? = null

        /** The bundled list, read once per process (about 68,000 words). */
        fun get(context: Context): WordList = loaded ?: synchronized(this) {
            loaded ?: load(context).also { loaded = it }
        }

        fun peek(): WordList? = loaded

        private fun load(context: Context): WordList {
            val out = ArrayList<Pair<String, Float>>(70_000)
            try {
                context.assets.open("keyboard/en_words.txt").bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (line.isEmpty() || line[0] == '#') continue
                        val sp = line.indexOf(' ')
                        if (sp <= 0) continue
                        out += line.substring(0, sp) to (line.substring(sp + 1).toFloatOrNull() ?: 0f)
                    }
                }
            } catch (e: Exception) {
                // No list: the keyboard still types, without suggestions.
            }
            val next = HashMap<String, List<Pair<String, Float>>>(10_000)
            try {
                context.assets.open("keyboard/en_next.txt").bufferedReader().useLines { lines -> next.putAll(parseNext(lines)) }
            } catch (e: Exception) {
                // No predictions: suggestions still work while typing.
            }
            return WordList(out, next)
        }

        /**
         * "word total next:count ..." lines, as a map from the word's key to each next word and how
         * likely it is. "." is the start of a sentence.
         */
        fun parseNext(lines: Sequence<String>): Map<String, List<Pair<String, Float>>> {
            val out = HashMap<String, List<Pair<String, Float>>>()
            for (line in lines) {
                if (line.isEmpty() || line[0] == '#') continue
                val parts = line.split(' ').filter { it.isNotEmpty() }
                if (parts.size < 3) continue
                val total = parts[1].toFloatOrNull()?.takeIf { it > 0f } ?: continue
                out[if (parts[0] == ".") "." else keyOf(parts[0])] = parts.drop(2).mapNotNull { t ->
                    val c = t.lastIndexOf(':')
                    if (c <= 0) null else t.substring(0, c) to ((t.substring(c + 1).toFloatOrNull() ?: 0f) / total)
                }
            }
            return out
        }

        /** Keys next to each other on the letter rows, for cheaper "fat finger" mistakes. */
        private val ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        private val POS: Map<Char, Pair<Float, Float>> = buildMap {
            ROWS.forEachIndexed { r, row -> row.forEachIndexed { c, ch -> put(ch, c + r * 0.5f to r.toFloat()) } }
        }

        fun near(a: Char, b: Char): Boolean {
            val p = POS[a] ?: return false
            val q = POS[b] ?: return false
            return abs(p.first - q.first) <= 1.01f && abs(p.second - q.second) <= 1.01f
        }

        /**
         * How far apart two keys are as typing mistakes: a neighbouring key is a small slip,
         * a swap of two letters or a missed letter a bit more, anything else a full step.
         */
        fun distance(a: String, b: String, limit: Float = 3f): Float {
            val n = a.length
            val m = b.length
            if (abs(n - m) > limit) return Float.MAX_VALUE
            val d = Array(n + 1) { FloatArray(m + 1) }
            for (i in 0..n) d[i][0] = i * 0.9f
            for (j in 0..m) d[0][j] = j * 0.9f
            for (i in 1..n) {
                var rowMin = Float.MAX_VALUE
                for (j in 1..m) {
                    val ca = a[i - 1]
                    val cb = b[j - 1]
                    val sub = if (ca == cb) 0f else if (near(ca, cb)) 0.6f else 1f
                    var v = min(min(d[i - 1][j] + 0.9f, d[i][j - 1] + 0.9f), d[i - 1][j - 1] + sub)
                    // A doubled or missing double letter ("tomorow") is hardly a mistake.
                    if (i > 1 && ca == a[i - 2] && ca == cb) v = min(v, d[i - 1][j] + 0.3f)
                    if (j > 1 && cb == b[j - 2] && ca == cb) v = min(v, d[i][j - 1] + 0.3f)
                    if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) v = min(v, d[i - 2][j - 2] + 0.7f)
                    d[i][j] = v
                    if (v < rowMin) rowMin = v
                }
                if (rowMin > limit) return Float.MAX_VALUE
            }
            return d[n][m]
        }
    }

    private val words: List<Word>
    private val byKey = HashMap<String, Word>()
    /** Every spelling, by its lower case: "monday" -> ["Monday"]. */
    private val exact = HashMap<String, MutableList<String>>()
    private val sorted: List<Word>
    private val byFirst = HashMap<Char, MutableList<Word>>()
    private val byEnds = HashMap<String, MutableList<Word>>()

    /** Words you've typed that the list didn't have, with how often. */
    private val learned = HashMap<String, Int>()
    /** What usually comes next, from the bundled pairs, with how likely. */
    private val nextWords: Map<String, List<Pair<String, Float>>> = next
    /** Pairs you've typed, "word next" with how often. Two words only, never more. */
    private val pairs = HashMap<String, Int>()

    init {
        words = entries.map { Word(it.first, it.second) }
        for (w in words) {
            exact.getOrPut(w.text.lowercase()) { ArrayList(1) } += w.text
            // The most common spelling for a key wins: "its" and "it's" are both kept as words.
            val old = byKey[w.key]
            if (old == null || w.score > old.score) byKey[w.key] = w
        }
        sorted = byKey.values.sortedBy { it.key }
        for (w in byKey.values) {
            if (w.key.isEmpty()) continue
            byFirst.getOrPut(w.key.first()) { ArrayList() } += w
            byEnds.getOrPut("${w.key.first()}${w.key.last()}") { ArrayList() } += w
        }
    }

    val size get() = byKey.size

    fun learnedWords(): Map<String, Int> = synchronized(learned) { HashMap(learned) }

    fun setLearned(words: Map<String, Int>) = synchronized(learned) {
        learned.clear()
        learned.putAll(words)
    }

    /** Count a word you typed; true if it's new to the list (so worth saving). */
    fun learn(word: String): Boolean {
        val k = word.trim()
        if (k.length < 2 || k.any { !it.isLetter() && it != '\'' } || known(k)) return false
        synchronized(learned) {
            learned[k] = (learned[k] ?: 0) + 1
            if (learned.size > 3000) learned.entries.minByOrNull { it.value }?.let { learned.remove(it.key) }
        }
        return true
    }

    fun forget(word: String) = synchronized(learned) { learned.remove(word) }

    fun learnedPairs(): Map<String, Int> = synchronized(pairs) { HashMap(pairs) }

    fun setPairs(p: Map<String, Int>) = synchronized(pairs) {
        pairs.clear()
        pairs.putAll(p)
    }

    /** Count that you typed [next] straight after [prev]. */
    fun learnPair(prev: String, next: String): Boolean {
        if (prev.isEmpty() || next.length < 1 || (prev + next).any { !it.isLetter() && it != '\'' }) return false
        synchronized(pairs) {
            val k = keyOf(prev) + " " + next
            pairs[k] = (pairs[k] ?: 0) + 1
            if (pairs.size > 2000) pairs.entries.minByOrNull { it.value }?.let { pairs.remove(it.key) }
        }
        return true
    }

    /** Words likely to come after [prev]: yours first once you've used a pair twice, then the usual ones. */
    fun predict(prev: String, n: Int = 3): List<String> {
        val k = ctxKey(prev) ?: return emptyList()
        val mine = synchronized(pairs) {
            pairs.entries.filter { it.value >= 2 && it.key.startsWith("$k ") }.sortedByDescending { it.value }.map { it.key.substringAfter(' ') }
        }
        return (mine + (nextWords[k]?.map { it.first } ?: emptyList())).distinctBy { keyOf(it) }.take(n)
    }

    private fun ctxKey(prev: String?): String? = when {
        prev == null -> null
        prev == "." -> "."
        else -> keyOf(prev).takeIf { it.isNotEmpty() }
    }

    /**
     * How well [word] fits after [prev], from 0 (no idea) to 1 (very likely). [prev] is the word
     * before, "." at the start of a sentence, or null when there's nothing to go on.
     */
    fun context(prev: String?, word: String): Float {
        val k = ctxKey(prev) ?: return 0f
        val wk = keyOf(word)
        var best = 0f
        nextWords[k]?.firstOrNull { keyOf(it.first) == wk }?.let { (_, p) ->
            // 1 in 10 or likelier counts fully, 1 in 1000 hardly at all.
            best = ((kotlin.math.log10(p) + 3f) / 2f).coerceIn(0f, 1f)
        }
        val c = synchronized(pairs) { pairs["$k $word"] ?: pairs["$k ${word.lowercase()}"] ?: 0 }
        if (c > 0) best = maxOf(best, 0.5f + 0.25f * minOf(c, 2))
        return best
    }

    /** Is this a real word, from the list or one you've taught it? */
    fun known(typed: String): Boolean {
        val forms = exact[typed.lowercase().replace('\u2019', '\'')]
        // "monday" isn't known as typed: only "Monday" is. "Hello" is, as the start of a sentence.
        if (forms != null && (typed.any { it.isUpperCase() } || forms.any { it == it.lowercase() })) return true
        return synchronized(learned) { learned.keys.any { it.equals(typed, ignoreCase = true) } }
    }

    fun word(key: String): Word? = byKey[key]

    /** Words starting with [prefix], most common first. */
    fun complete(prefix: String, n: Int = 3, prev: String? = null): List<String> {
        val p = keyOf(prefix)
        if (p.isEmpty()) return emptyList()
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (sorted[mid].key < p) lo = mid + 1 else hi = mid
        }
        val found = ArrayList<Word>()
        var i = lo
        while (i < sorted.size && sorted[i].key.startsWith(p)) { found += sorted[i]; i++ }
        val mine = synchronized(learned) { learned.filter { it.value >= 2 && keyOf(it.key).startsWith(p) }.map { Word(it.key, 8f + it.value) } }
        // What fits the sentence counts for up to six points of commonness.
        return (found + mine).sortedByDescending { it.score - (it.key.length - p.length) * 0.15f + 6f * context(prev, it.text) }.take(n).map { it.text }
    }

    class Fix(val text: String, val cost: Float, val score: Float)

    /** The likeliest words you meant by [typed], best first. */
    fun corrections(typed: String, n: Int = 3, prev: String? = null): List<Fix> {
        val t = keyOf(typed)
        if (t.isEmpty()) return emptyList()
        val limit = when {
            t.length <= 2 -> 0.9f
            t.length <= 4 -> 1.3f
            else -> 2.0f
        }
        val firsts = setOf(t.first()) + "qwertyuiopasdfghjklzxcvbnm".filter { near(it, t.first()) }
        val out = ArrayList<Fix>()
        for (f in firsts) {
            val bucket = byFirst[f] ?: continue
            for (w in bucket) {
                if (abs(w.key.length - t.length) > 2) continue
                val d = distance(t, w.key, limit)
                if (d > limit) continue
                out += Fix(w.text, d, w.score)
            }
        }
        synchronized(learned) {
            for ((word, count) in learned) {
                val d = distance(t, keyOf(word), limit)
                if (d <= limit) out += Fix(word, d, 9f + count)
            }
        }
        // Each step of distance is worth about four points of commonness.
        // and fitting the sentence up to five more.
        return out.sortedBy { it.cost * 4f - it.score - 5f * context(prev, it.text) }.distinctBy { keyOf(it.text) }.take(n)
    }

    /** What to change [typed] to when you finish it, or null to leave it alone. */
    fun autocorrect(typed: String, prev: String? = null): String? {
        if (typed == "i") return "I"
        if (typed.any { it.isDigit() } || typed.length < 2) return null
        val k = keyOf(typed)
        exact[typed.lowercase()]?.let { forms ->
            if (typed == typed.lowercase() && forms.none { it == it.lowercase() }) return forms.first()
        }
        if (known(typed)) return null
        // Missing apostrophe: "dont" -> "don't", "im" -> "I'm".
        byKey[k]?.let { w -> if (w.text.contains('\'')) return matchCase(typed, w.text) }
        val best = corrections(typed, 2, prev).firstOrNull() ?: return null
        // Only when we're fairly sure: close, and a word people actually use.
        if (best.cost > (if (k.length <= 3) 0.9f else if (k.length <= 5) 1.3f else 2.0f)) return null
        if (best.score < 4f && best.cost > 0.7f) return null
        return matchCase(typed, best.text)
    }

    /** Keep your capitals: "Teh" -> "The", "TEH" -> "THE", but "monday" -> "Monday". */
    fun matchCase(typed: String, word: String): String = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
        typed.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    // ------------------------------------------------------------------ swiping

    /**
     * The words a swipe traced. [path] is the finger's points, [keys] where each letter's key
     * sits, and [unit] one key's width. Best first; empty if nothing fits.
     */
    fun swipe(path: List<Pair<Float, Float>>, keys: Map<Char, Pair<Float, Float>>, unit: Float, n: Int = 4, prev: String? = null): List<String> {
        if (path.size < 2 || keys.isEmpty()) return emptyList()
        fun nearest(p: Pair<Float, Float>, k: Int) = keys.entries
            .map { it.key to hypot(it.value.first - p.first, it.value.second - p.second) }
            .filter { it.second < unit * 1.3f }.sortedBy { it.second }.take(k).map { it.first }
        val starts = nearest(path.first(), 3)
        val ends = nearest(path.last(), 3)
        val userLen = length(path)
        val sampled = resample(path, 32)
        val dense = resample(path, 48)
        data class Scored(val text: String, val cost: Float)
        val out = ArrayList<Scored>()
        val mine = synchronized(learned) { learned.keys.map { Word(it, 9f + (learned[it] ?: 0)) } }
        for (s in starts) for (e in ends) {
            val bucket = (byEnds["$s$e"] ?: emptyList<Word>()) + mine.filter { it.key.isNotEmpty() && it.key.first() == s && it.key.last() == e }
            for (w in bucket) {
                // Abbreviations like "kW" or "dB" are typed, not swiped.
                if (w.text.drop(1).any { it.isUpperCase() }) continue
                val letters = w.key.toList().fold(ArrayList<Char>()) { acc, c -> if (acc.lastOrNull() != c) acc += c; acc }
                if (letters.size < 2) continue
                val ideal = letters.mapNotNull { keys[it] }
                if (ideal.size != letters.size) continue
                val idealLen = length(ideal)
                if (userLen < idealLen * 0.45f - unit * 0.5f || userLen > idealLen * 2.2f + unit * 1.5f) continue
                // Line the letters up with the path, in order, as closely as the path allows: rushed
                // thumbs round corners, so a key passed a little wide still counts, just costs more.
                val miss = align(ideal, dense) / ideal.size
                if (miss > unit * 0.95f) continue
                val shape = mean(sampled, resample(ideal, 32)) / unit
                // The shape decides; how common the word is and how well it fits the sentence break close calls.
                // Names cost a little extra unless the sentence is just starting.
                val name = if (w.text[0].isUpperCase() && w.text != "I" && !w.text.startsWith("I'") && prev != ".") 0.25f else 0f
                val cost = shape + (miss / unit) * 0.8f - w.score / 22f * 0.9f - 0.6f * context(prev, w.text) + name
                out += Scored(w.text, cost)
            }
        }
        return out.sortedBy { it.cost }.map { it.text }.distinct().take(n)
    }

    /**
     * The smallest total distance from each key in [ideal] to a point of [path], taking the keys
     * in order along the path (each key at or after the one before). The first key sits at the
     * start of the path and the last at its end.
     */
    private fun align(ideal: List<Pair<Float, Float>>, path: List<Pair<Float, Float>>): Float {
        val n = path.size
        var prev = FloatArray(n) { Float.MAX_VALUE }
        var cur = FloatArray(n)
        val (x0, y0) = ideal[0]
        prev[0] = hypot(path[0].first - x0, path[0].second - y0)
        for (j in 1 until ideal.size) {
            val (cx, cy) = ideal[j]
            var best = Float.MAX_VALUE
            for (i in 0 until n) {
                if (prev[i] < best) best = prev[i]
                cur[i] = if (best == Float.MAX_VALUE) Float.MAX_VALUE else best + hypot(path[i].first - cx, path[i].second - cy)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[n - 1]
    }

    private fun length(p: List<Pair<Float, Float>>): Float {
        var l = 0f
        for (i in 1 until p.size) l += hypot(p[i].first - p[i - 1].first, p[i].second - p[i - 1].second)
        return l
    }

    private fun mean(a: List<Pair<Float, Float>>, b: List<Pair<Float, Float>>): Float {
        var s = 0f
        for (i in a.indices) s += hypot(a[i].first - b[i].first, a[i].second - b[i].second)
        return s / a.size
    }

    /** [n] points evenly spaced along a path. */
    fun resample(p: List<Pair<Float, Float>>, n: Int): List<Pair<Float, Float>> {
        if (p.size == 1) return List(n) { p[0] }
        val total = length(p)
        if (total <= 0f) return List(n) { p[0] }
        val step = total / (n - 1)
        val out = ArrayList<Pair<Float, Float>>(n)
        out += p[0]
        var need = step
        var i = 1
        var prev = p[0]
        var acc = 0f
        while (i < p.size && out.size < n) {
            val cur = p[i]
            val seg = hypot(cur.first - prev.first, cur.second - prev.second)
            if (acc + seg >= need && seg > 0f) {
                val t = (need - acc) / seg
                val q = prev.first + (cur.first - prev.first) * t to prev.second + (cur.second - prev.second) * t
                out += q
                acc = 0f
                need = step
                prev = q
            } else {
                acc += seg
                prev = cur
                i++
            }
        }
        while (out.size < n) out += p.last()
        return out
    }
}
