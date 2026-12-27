package com.hootywhooo86.bitlauncher

import java.util.concurrent.Executors

/** Slow reads and writes that must not hold up a tap: calendar, backups. One at a time, in order. */
object Work {
    val io = Executors.newSingleThreadExecutor()
}

/**
 * Finding an app from a few letters. Best first: the name itself, a name that starts with what
 * you typed, a word in the name, its initials ("gm" is Google Maps), then letters anywhere inside.
 * Only when none of those match does it allow for a slip of the finger. Apps that match equally
 * well are ordered by how often you open them.
 */
object AppSearch {
    const val EXACT = 0
    const val START = 1
    const val WORD = 2
    const val INITIALS = 3
    const val INSIDE = 4
    const val TYPO = 5
    const val NONE = 99

    /** A name made ready for searching, once per app rather than on every letter typed. */
    class Index(label: String) {
        val name = searchable(label).trim()
        val words = name.split(SPLIT).filter { it.isNotEmpty() }
        val joined = words.joinToString("")
        /** First letters, counting a capital inside a word: YouTube is "yt". */
        val initials = searchable(
            label.split(SPLIT).filter { it.isNotEmpty() }.joinToString("") { w ->
                w.filterIndexed { i, c -> i == 0 || (c.isUpperCase() && !w[i - 1].isUpperCase()) }
            },
        )
        /** Where it goes on the A-Z strip. */
        val letter: Char = name.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#'
    }

    private val SPLIT = Regex("[^\\p{L}\\p{N}]+")

    /** How well [query] (already through [searchable]) matches; lower is better, [NONE] is no match. */
    fun score(ix: Index, query: String): Int {
        val q = query.trim()
        if (q.isEmpty()) return NONE
        val parts = q.split(SPLIT).filter { it.isNotEmpty() }
        val tight = parts.joinToString("")
        return when {
            ix.name == q || (tight.isNotEmpty() && ix.joined == tight) -> EXACT
            ix.name.startsWith(q) || (tight.isNotEmpty() && ix.joined.startsWith(tight)) -> START
            parts.isNotEmpty() && wordsInOrder(ix.words, parts) -> WORD
            q.length >= 2 && ix.initials.length >= 2 && ix.initials.startsWith(q) -> INITIALS
            ix.name.contains(q) || (tight.length >= 2 && ix.joined.contains(tight)) -> INSIDE
            slip(ix, tight) -> TYPO
            else -> NONE
        }
    }

    /** Each part starts a word, left to right: "goo ma" finds Google Maps. */
    private fun wordsInOrder(words: List<String>, parts: List<String>): Boolean {
        var i = 0
        for (p in parts) {
            while (i < words.size && !words[i].startsWith(p)) i++
            if (i == words.size) return false
            i++
        }
        return true
    }

    /** One slip in a short word, two in a long one. Under four letters everything would match. */
    private fun slip(ix: Index, q: String): Boolean {
        if (q.length < 4) return false
        val allowed = if (q.length >= 7) 2 else 1
        return (ix.words + ix.joined).any { it.length >= q.length - allowed && startDistance(q, it) <= allowed }
    }

    /** Fewest slips (wrong, missing, extra or swapped letters) to turn [q] into the start of [word]. */
    fun startDistance(q: String, word: String): Int {
        val w = word.take(q.length + 2)
        var before = IntArray(w.length + 1)
        var last = IntArray(w.length + 1) { it }
        for (i in 1..q.length) {
            val now = IntArray(w.length + 1)
            now[0] = i
            for (j in 1..w.length) {
                var d = minOf(last[j] + 1, now[j - 1] + 1, last[j - 1] + if (q[i - 1] == w[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && q[i - 1] == w[j - 2] && q[i - 2] == w[j - 1]) d = minOf(d, before[j - 2] + 1)
                now[j] = d
            }
            before = last
            last = now
        }
        return last.min()
    }

    /** The apps matching [typed], best first. [apps] is A-Z, and stays so between equals. */
    fun find(apps: List<AppEntry>, typed: String, opened: (AppEntry) -> Int = { 0 }): List<AppEntry> {
        val q = searchable(typed.trim())
        if (q.isEmpty()) return apps
        val scored = apps.map { it to score(it.index, q) }.filter { it.second != NONE }
        val sure = scored.filter { it.second != TYPO }
        return sure.ifEmpty { scored }
            .map { Triple(it.first, it.second, opened(it.first)) }
            .sortedWith(compareBy({ it.second }, { -it.third }))
            .map { it.first }
    }

    /** Whether Go should open [entry] for [typed], rather than search the web. */
    fun sure(entry: AppEntry, typed: String): Boolean = score(entry.index, searchable(typed.trim())) <= INITIALS
}
