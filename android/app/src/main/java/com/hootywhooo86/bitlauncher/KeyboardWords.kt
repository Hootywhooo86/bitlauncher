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
    /** The list as given, so names can be added on top later. */
    private val source = entries
    class Word(val text: String, val score: Float) {
        /** Lower case with apostrophes dropped: "Don't" and "dont" share a key. */
        val key = keyOf(text)
    }

    companion object {
        /** Learned pairs and phrases kept, the least used dropped first. */
        const val MAX_LEARNED_PAIRS = 4000
        /** How many times you type a new word before it counts as one, unless you undo a fix. */
        const val KEEP = 3
        // Tuned on thousands of made-up typos of the 3000 commonest words (KeyboardWordsTest).
        /** A missed or extra letter, in key-slips. */
        @JvmField var INDEL = 0.8f
        /** How many points of commonness one step of distance is worth. */
        @JvmField var COST_W = 8f
        /** Names ("Mann", "Kay") count this much less when you typed in lower case. */
        @JvmField var NAME_PEN = 6f
        /** Words that can follow almost anything, so they can't vouch for the word before. */
        private val LOOSE = setOf("and", "or", "of", "in", "on", "at", "but", "so", "as", "with", "for", "by", "from", "than", "then")
        /** Word starts that are words on paper but never on their own: "resize" isn't "re size". */
        private val PREFIXES = setOf("re", "un", "de", "pre", "co", "ex", "non", "sub", "mis", "dis", "en", "em", "bi", "tri", "anti", "over", "under", "out", "up")
        /** The letter under each number-row key. */
        private val UNDER_DIGIT = mapOf('1' to 'q', '2' to 'w', '3' to 'e', '4' to 'r', '5' to 't', '6' to 'y', '7' to 'u', '8' to 'i', '9' to 'o', '0' to 'p')

        /** Lower case, no apostrophes, no accents: "Don't", "dont", "canción" and "cancion" share keys with their plain forms. */
        fun keyOf(s: String) = fold(s.lowercase()).replace("'", "").replace("’", "")

        /** Accents off: "mañana" -> "manana". Plain text comes straight back. */
        fun fold(s: String): String =
            if (s.all { it < '\u00C0' }) s
            else java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(MARKS, "")

        private val MARKS = Regex("\\p{Mn}+")
        private fun base(c: Char): Char = if (c < '\u00C0') c else fold(c.toString()).firstOrNull() ?: c

        @Volatile
        private var loaded: WordList? = null

        private val others = HashMap<String, WordList>()

        /** Languages beside English, by code, with their names as they call themselves. */
        val LANGUAGES = mapOf("es" to "Español")

        /** The bundled list, read once per process (about 68,000 words). */
        fun get(context: Context): WordList = loaded ?: synchronized(this) {
            loaded ?: load(context, "en").also { loaded = it }
        }

        /** Another language's list ("es"), read once per process. */
        fun get(context: Context, lang: String): WordList = if (lang == "en") get(context) else synchronized(this) {
            others.getOrPut(lang) { load(context, lang) }
        }

        fun peek(): WordList? = loaded

        private fun load(context: Context, lang: String): WordList {
            val out = ArrayList<Pair<String, Float>>(70_000)
            try {
                context.assets.open("keyboard/${lang}_words.txt").bufferedReader().useLines { lines ->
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
                context.assets.open("keyboard/${lang}_next.txt").bufferedReader().useLines { lines -> next.putAll(parseNext(lines)) }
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
            val p = POS[base(a)] ?: return false
            val q = POS[base(b)] ?: return false
            return abs(p.first - q.first) <= 1.01f && abs(p.second - q.second) <= 1.01f
        }

        /**
         * How far apart two keys are as typing mistakes: a neighbouring key is a small slip,
         * a swap of two letters or a missed letter a bit more, anything else a full step.
         */
        fun distance(a: String, b: String, limit: Float = 3f): Float {
            val n = a.length
            val m = b.length
            // Each letter of length difference costs at least a doubled letter's 0.3.
            if (abs(n - m) * 0.3f > limit) return Float.MAX_VALUE
            val d = Array(n + 1) { FloatArray(m + 1) }
            for (i in 0..n) d[i][0] = i * INDEL
            for (j in 0..m) d[0][j] = j * INDEL
            for (i in 1..n) {
                var rowMin = Float.MAX_VALUE
                for (j in 1..m) {
                    val ca = a[i - 1]
                    val cb = b[j - 1]
                    val sub = if (ca == cb) 0f else if (base(ca) == base(cb)) 0.1f else if (near(ca, cb)) 0.6f else 1f
                    var v = min(min(d[i - 1][j] + INDEL, d[i][j - 1] + INDEL), d[i - 1][j - 1] + sub)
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
    /** Each spelling's commonness. */
    private val scoreOf = HashMap<String, Float>()
    private val byKey = HashMap<String, Word>()
    /** Every spelling, by its lower case: "monday" -> ["Monday"]. */
    private val exact = HashMap<String, MutableList<String>>()
    private val sorted: List<Word>
    private val byFirst = HashMap<Char, MutableList<Word>>()
    private val byEnds = HashMap<String, MutableList<Word>>()
    /** Words by their second letter, for a missed first letter ("nd" for "and"). */
    private val bySecond = HashMap<Char, MutableList<Word>>()

    /** Words you've typed that the list didn't have, with how often. Shared between languages. */
    private var learned = HashMap<String, Int>()
    /** What usually comes next, from the bundled pairs, with how likely. */
    private val nextWords: Map<String, List<Pair<String, Float>>> = next
    /** Pairs you've typed, "word next" with how often. Two words only, never more. */
    private var pairs = HashMap<String, Int>()

    /** Use [other]'s learned words and pairs, so what you teach one language list counts in both. */
    fun shareLearning(other: WordList) {
        learned = other.learned
        pairs = other.pairs
    }

    /**
     * This list plus [extra] words (names from your contacts), as a new list that learns into the
     * same place. The extras are never saved: they're read fresh each time.
     */
    fun with(extra: Collection<Pair<String, Float>>): WordList =
        WordList(source + extra, nextWords).also { it.shareLearning(this) }

    init {
        words = entries.map { Word(it.first, it.second) }
        for (w in words) {
            exact.getOrPut(w.text.lowercase()) { ArrayList(1) } += w.text
            scoreOf[w.text] = maxOf(scoreOf[w.text] ?: 0f, w.score)
            // The most common spelling for a key wins: "its" and "it's" are both kept as words.
            val old = byKey[w.key]
            if (old == null || w.score > old.score) byKey[w.key] = w
        }
        sorted = byKey.values.sortedBy { it.key }
        for (w in byKey.values) {
            if (w.key.isEmpty()) continue
            byFirst.getOrPut(w.key.first()) { ArrayList() } += w
            byEnds.getOrPut("${w.key.first()}${w.key.last()}") { ArrayList() } += w
            if (w.key.length >= 2) bySecond.getOrPut(w.key[1]) { ArrayList() } += w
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

    /** You put back what you typed after a correction: that's a word you mean, keep it now. */
    fun keep(word: String): Boolean {
        val k = word.trim()
        if (k.length < 2 || k.any { !it.isLetter() && it != '\'' } || known(k)) return false
        synchronized(learned) { learned[k] = maxOf(KEEP, (learned[k] ?: 0) + 1) }
        return true
    }

    /** Take back one count of [word], when it turned out to be a slip after all. */
    fun unlearn(word: String) = synchronized(learned) {
        val c = learned[word] ?: return@synchronized
        if (c <= 1) learned.remove(word) else learned[word] = c - 1
    }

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
            if (pairs.size > MAX_LEARNED_PAIRS) pairs.entries.minByOrNull { it.value }?.let { pairs.remove(it.key) }
        }
        return true
    }

    /**
     * Learn a three-word run ("on my way"): after [first] [second], [next] came. Kept beside the
     * pairs (keyed "first|second next"), so it's saved, cleared and kept private with them.
     */
    fun learnPhrase(first: String, second: String, next: String): Boolean {
        if (first.isEmpty() || second.isEmpty() || next.isEmpty()) return false
        if ((first + second + next).any { !it.isLetter() && it != '\'' }) return false
        synchronized(pairs) {
            val k = keyOf(first) + "|" + keyOf(second) + " " + next
            pairs[k] = (pairs[k] ?: 0) + 1
            if (pairs.size > MAX_LEARNED_PAIRS) pairs.entries.minByOrNull { it.value }?.let { pairs.remove(it.key) }
        }
        return true
    }

    /** Words likely to come after [prev]: yours first once you've used a pair twice, then the usual ones. */
    fun predict(prev: String, n: Int = 3, before: String? = null): List<String> {
        val k = ctxKey(prev) ?: return emptyList()
        // Your own phrases first: after "on my", "way" if you've typed "on my way" twice.
        val phrase = if (before == null || k == ".") emptyList() else synchronized(pairs) {
            val pk = keyOf(before) + "|" + k + " "
            pairs.entries.filter { it.value >= 2 && it.key.startsWith(pk) }.sortedByDescending { it.value }.map { it.key.substringAfter(' ') }
        }
        val mine = synchronized(pairs) {
            pairs.entries.filter { it.value >= 2 && it.key.startsWith("$k ") }.sortedByDescending { it.value }.map { it.key.substringAfter(' ') }
        }
        return (phrase + mine + (nextWords[k]?.map { it.first } ?: emptyList())).distinctBy { keyOf(it) }.take(n)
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
        val plain = typed.replace('\u2019', '\'')
        // "phone's", "users'": a known word with its possessive is known too.
        if (plain.length > 2 && (plain.endsWith("'s") || plain.endsWith("'S"))) return known(plain.dropLast(2))
        if (plain.length > 2 && plain.endsWith("s'")) return known(plain.dropLast(1))
        val forms = exact[plain.lowercase()]
        // "monday" isn't known as typed: only "Monday" is. "Hello" is, as the start of a sentence.
        if (forms != null && (typed.any { it.isUpperCase() } || forms.any { it == it.lowercase() })) return true
        // A word you've typed once could be a slip; it's yours once you've used it a few times.
        return synchronized(learned) { learned.any { it.value >= KEEP && it.key.equals(typed, ignoreCase = true) } }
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
        val mine = synchronized(learned) { learned.filter { it.value >= 2 && keyOf(it.key).startsWith(p) }.map { Word(it.key, 8f + it.value) } }
        // What fits the sentence counts for up to six points of commonness. Worked out once per
        // word, not once per comparison: this runs on every key press and must stay quick.
        val fit = contextFor(prev)
        val top = ArrayList<Pair<Float, Word>>(n + 1)
        fun offer(w: Word) {
            val base = w.score - (w.key.length - p.length) * 0.15f
            // Can't beat the worst of a full list even with the most context: skip the lookups.
            if (top.size >= n && base + 6f <= top.last().first) return
            val s = base + 6f * fit(w)
            if (top.size >= n && s <= top.last().first) return
            var at = top.size
            while (at > 0 && top[at - 1].first < s) at--
            top.add(at, s to w)
            if (top.size > n) top.removeAt(top.size - 1)
        }
        var i = lo
        while (i < sorted.size && sorted[i].key.startsWith(p)) offer(sorted[i++])
        mine.forEach(::offer)
        return top.map { it.second.text }
    }

    /** [context] for one [prev] against many words, with the lookups for [prev] done once. */
    private fun contextFor(prev: String?): (Word) -> Float {
        val k = ctxKey(prev) ?: return { 0f }
        val likely = HashMap<String, Float>()
        nextWords[k]?.forEach { (w, p) -> likely.putIfAbsent(keyOf(w), p) }
        val counts = HashMap<String, Int>()
        val pk = "$k "
        synchronized(pairs) {
            for ((key, c) in pairs) if (key.startsWith(pk)) {
                val w = key.substring(pk.length)
                counts.merge(w, c, ::maxOf)
            }
        }
        return { word ->
            var best = 0f
            likely[word.key]?.let { p -> best = ((kotlin.math.log10(p) + 3f) / 2f).coerceIn(0f, 1f) }
            val c = counts[word.text] ?: counts[word.text.lowercase()] ?: 0
            if (c > 0) best = maxOf(best, 0.5f + 0.25f * minOf(c, 2))
            best
        }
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
        // A slip on the first key is as common as any other: look under its neighbours too.
        // And under the second letter, for the first two swapped ("ahve").
        val firsts = ("qwertyuiopasdfghjklzxcvbnm".filter { near(it, t.first()) } + t.first() + t.getOrElse(1) { t.first() }).toSet()
        val out = ArrayList<Fix>()
        // And words whose first letter you missed.
        val buckets = firsts.mapNotNull { byFirst[it] } + listOfNotNull(bySecond[t.first()]?.filter { it.key.length == t.length + 1 })
        for (bucket in buckets) {
            for (w in bucket) {
                if (abs(w.key.length - t.length) > 2) continue
                val d = distance(t, w.key, limit)
                if (d > limit) continue
                out += Fix(w.text, d, w.score)
            }
        }
        synchronized(learned) {
            for ((word, count) in learned) {
                if (count < KEEP) continue
                val d = distance(t, keyOf(word), limit)
                if (d <= limit) out += Fix(word, d, 9f + count)
            }
        }
        // Each step of distance is worth about four points of commonness.
        // and fitting the sentence up to five more.
        val lower = typed.none { it.isUpperCase() }
        return out.sortedBy {
            it.cost * COST_W - it.score - 5f * context(prev, it.text) + (if (lower && it.text[0].isUpperCase()) NAME_PEN else 0f)
        }.distinctBy { keyOf(it.text) }.take(n)
    }

    /** What to change [typed] to when you finish it, or null to leave it alone. */
    fun autocorrect(typed: String, prev: String? = null): String? {
        if (typed == "i") return "I"
        if (typed.length < 2) return null
        if (typed.any { it.isDigit() }) {
            // A number-row key hit instead of the letter under it: "t9" -> "to", "els3" -> "else".
            // Only when that makes a real word, so "mp3" and "dan86" stay as typed.
            if (typed.first().isDigit() || typed.none { it.isLetter() }) return null
            val mapped = typed.map { c -> UNDER_DIGIT[c] ?: c }.joinToString("")
            return if (known(mapped) || byKey[keyOf(mapped)]?.text?.contains('\'') == true) autocorrect(mapped, prev) ?: mapped else null
        }
        // Shouting and short names for things ("USDA", "JSON", "readDays") are left as typed.
        if (typed.length >= 2 && typed.all { !it.isLetter() || it.isUpperCase() }) return null
        if (typed.drop(1).any { it.isUpperCase() } && typed.any { it.isLowerCase() }) return null
        val k = keyOf(typed)
        exact[typed.lowercase()]?.let { forms ->
            if (typed == typed.lowercase() && forms.none { it == it.lowercase() }) {
                // "monday" -> "Monday", but "fromm" is "from", not "Fromm".
                val name = forms.first()
                val nameScore = scoreOf[name] ?: 0f
                val plain = if (nameScore >= 10f) null else corrections(typed, 3).firstOrNull { f ->
                    f.text[0].isLowerCase() && f.cost <= 0.6f && f.score >= nameScore + 3f
                }
                return plain?.text ?: name
            }
        }
        // Capitalised at the start of a sentence, but the word has its own capitals: "Iphone" -> "iPhone", "Nyc" -> "NYC".
        exact[typed.lowercase()]?.let { forms ->
            if (typed[0].isUpperCase() && typed.drop(1).none { it.isUpperCase() } &&
                forms.none { it == typed || it == it.lowercase() }) return forms.first()
        }
        // Missing apostrophe or accent: "dont" -> "don't", "im" -> "I'm", "cancion" -> "canción".
        // Only when that form is the commoner one, so "its", "were", "well" and "esta" stay.
        if ('\'' !in typed && '\u2019' !in typed) byKey[k]?.let { w ->
            val own = exact[typed.lowercase()]?.mapNotNull { f -> scoreOf[f] }?.maxOrNull() ?: 0f
            // An accent is only added to a word that isn't one without it ("esta" and "está" are both words).
            val accentOnly = '\'' !in w.text && '\u2019' !in w.text
            if (w.text.lowercase() != typed.lowercase() && w.score > own + 1f && !(accentOnly && own > 0f)) return matchCase(typed, w.text)
        }
        if (known(typed)) return realWordSlip(typed, prev)
        // A capital in the middle of a sentence is a name: "Kotlin", "Hevy". Leave it.
        if (typed[0].isUpperCase() && prev != null && prev != ".") return null
        // The likeliest fix we're fairly sure of: close, and a word people actually use. Further off
        // needs a commoner word: a long slip to a rare word is likelier a word we don't have.
        val best = corrections(typed, 5, prev).firstOrNull { f ->
            f.cost <= (if (k.length <= 3) 0.9f else if (k.length <= 5) 1.3f else 2.0f) &&
                !(f.score < 4f && f.cost > 0.7f) && !(f.cost > 1.3f && f.score < 10f) && !(f.cost > 1.0f && f.score < 8f)
        }
        val sure = best != null
        // Two words run together: "goingto", "usingntje" (space hit as N).
        val split = split(typed, prev)
        if (split != null && (!sure || split.second + 0.5f < best!!.cost || (best.cost >= 1.3f && split.second <= 0.6f))) return split.first
        return if (sure) matchCase(typed, best!!.text) else null
    }

    /**
     * A real but rare word that's one key off a common one the sentence wants: "cam" after "I"
     * is "can", "ti" after "want" is "to". Rare words you've used yourself are left alone.
     */
    private fun realWordSlip(typed: String, prev: String?): String? {
        val w = byKey[keyOf(typed)] ?: return null
        if (w.score >= 9f || prev == null) return null
        if (synchronized(learned) { learned.keys.any { it.equals(typed, ignoreCase = true) } }) return null
        val here = context(prev, typed)
        val alt = corrections(typed, 4, prev).firstOrNull { f ->
            keyOf(f.text) != w.key && f.cost <= 0.7f && f.score >= w.score + 6f &&
                context(prev, f.text) >= 0.5f && context(prev, f.text) > here + 0.3f
        } ?: return null
        return matchCase(typed, alt.text)
    }

    /**
     * Two words typed without a space, or with the space bar missed for a key just above it
     * (C, V, B, N, M). Both halves have to be common words. Returns the pair and its cost.
     */
    fun split(typed: String, prev: String? = null): Pair<String, Float>? {
        val t = typed
        if (t.length < 4 || t.any { !it.isLetter() }) return null
        var best: Pair<String, Float>? = null
        fun common(s: String) = s.length == 1 && s.lowercase() in setOf("a", "i") ||
            s.lowercase() !in PREFIXES && (byKey[keyOf(s)]?.score ?: 0f) >= 10f
        fun consider(left: String, right: String, base: Float) {
            if (left.isEmpty() || right.isEmpty() || !common(left)) return
            val r = if (common(right)) right to 0f else {
                if (right.length < 2) return
                val f = corrections(right, 1, left).firstOrNull() ?: return
                if (f.cost > 0.7f || f.score < 12f) return
                f.text to f.cost
            }
            // The two words have to make a pair people use: "going to", yes; "off line", no.
            val pair = context(left, r.first)
            // Or a little word that goes before almost anything ("the", "in", "a") and a common one.
            val glue = (byKey[keyOf(left)]?.score ?: 0f) >= 17f && r.first.length >= 3 && (byKey[keyOf(r.first)]?.score ?: 0f) >= 13f
            if (pair < 0.2f && !glue) return
            val cost = base + r.second - 0.3f * pair - 0.2f * context(prev, left)
            if (best == null || cost < best!!.second) {
                val l = if (left.lowercase() == "i") "I" else matchCase(left, left)
                best = "$l ${r.first}" to cost
            }
        }
        for (i in 1 until t.length) {
            consider(t.substring(0, i), t.substring(i), 0.5f)
            if (t[i].lowercaseChar() in "cvbnm" && i + 1 < t.length) consider(t.substring(0, i), t.substring(i + 1), 0.4f)
        }
        return best?.takeIf { it.second <= 1.2f }
    }

    /**
     * A second look at the word before, now the next one is in: "I cam here" -> "I can here",
     * "hiw are you" (fixed to "his") -> "how are you". Only when the next word makes it plain.
     * [typed] is what you typed for that word, [shown] what went in, [before] the word ahead of it,
     * [next] the one just typed. Returns what should have gone in, or null.
     */
    fun reconsider(before: String?, typed: String, shown: String, next: String): String? {
        if (typed.length < 2 || typed.any { !it.isLetter() && it != '\'' } || shown.contains(' ') || next.isEmpty()) return null
        if (synchronized(learned) { (learned[typed] ?: 0) >= KEEP }) return null
        if (context(shown, next) >= 0.2f) return null
        // Words that follow anything say nothing about the word before.
        if (keyOf(next) in LOOSE) return null
        val fixed = !typed.equals(shown, ignoreCase = true)
        val shownScore = byKey[keyOf(shown)]?.score ?: 0f
        val w = byKey[keyOf(typed)]
        if (!fixed && w != null && w.score >= 9f) return null
        val alt = corrections(typed, 5, before).firstOrNull { f ->
            keyOf(f.text) != keyOf(shown) && keyOf(f.text) != keyOf(typed) && f.cost <= 0.7f && context(f.text, next) >= 0.6f &&
                context(before, f.text) + 0.1f >= context(before, shown) &&
                if (fixed) f.score >= 8f && f.score >= shownScore - 3f
                // A real word needs both sides to agree; a non-word only the next one.
                else f.score >= (w?.score ?: 0f) + 4f && (w == null || context(before, f.text) >= 0.4f)
        } ?: return null
        return matchCase(typed, alt.text)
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
