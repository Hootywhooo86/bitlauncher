package com.hootywhooo86.bitlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class KeyboardWordsTest {
    companion object {
        val list: WordList by lazy {
            val f = File("src/main/assets/keyboard/en_words.txt")
            WordList(f.readLines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { l -> l.substringBefore(' ') to l.substringAfter(' ').toFloat() },
                WordList.parseNext(File("src/main/assets/keyboard/en_next.txt").readLines().asSequence()))
        }

        /** A plain QWERTY board, keys 100 wide and 120 tall. */
        val keys: Map<Char, Pair<Float, Float>> = buildMap {
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEachIndexed { r, row ->
                row.forEachIndexed { c, ch -> put(ch, (c + r * 0.5f) * 100 + 50 to r * 120f + 60) }
            }
        }

        /** A sloppy human swipe through a word: wobbly, with corners cut. */
        fun swipeOf(word: String, seed: Int = 1, wobble: Float = 1f): List<Pair<Float, Float>> {
            val rnd = Random(seed)
            val pts = word.map { keys[it]!! }.map { (x, y) -> x + (rnd.nextFloat() * 50 - 25) * wobble to y + (rnd.nextFloat() * 40 - 20) * wobble }
            val out = ArrayList<Pair<Float, Float>>()
            for (i in 0 until pts.size - 1) {
                val (ax, ay) = pts[i]
                val (bx, by) = pts[i + 1]
                for (s in 0 until 8) { val t = s / 8f; out += ax + (bx - ax) * t to ay + (by - ay) * t }
            }
            out += pts.last()
            return out
        }
    }

    @Test
    fun autocorrectFixesTyposAndLeavesRealWordsAlone() {
        assertTrue(list.size > 50_000)
        assertEquals("the", list.autocorrect("teh"))
        assertEquals("The", list.autocorrect("Teh"))
        assertEquals("don't", list.autocorrect("dont"))
        assertEquals("I'm", list.autocorrect("im"))
        assertEquals("I", list.autocorrect("i"))
        assertEquals("tomorrow", list.autocorrect("tomorow"))
        assertEquals("because", list.autocorrect("becuase"))
        assertEquals("keyboard", list.autocorrect("keybaord"))
        assertEquals("hello", list.autocorrect("hrllo"))
        assertEquals("Monday", list.autocorrect("monday"))
        for (w in listOf("its", "were", "well", "color", "colour", "hockey", "ok", "the", "cant")) assertNull(w, list.autocorrect(w))
        assertNull(list.autocorrect("xqzvk")) // nothing close: left alone
    }

    @Test
    fun learnedWordsStopBeingCorrected() {
        val l = WordList(listOf("hello" to 10f, "help" to 9f))
        assertEquals("hello", l.autocorrect("hwllo"))
        assertTrue(l.learn("Bitlauncher"))
        assertNull(l.autocorrect("Bitlauncher"))
        l.forget("Bitlauncher")
        assertTrue(!l.known("Bitlauncher"))
    }

    @Test
    fun completesFromThePrefix() {
        assertEquals("the", list.complete("th").first())
        assertTrue(list.complete("keyb").contains("keyboard"))
        assertTrue(list.complete("").isEmpty())
    }

    @Test
    fun swipesDecodeToTheWord() {
        val words = listOf("hello", "the", "keyboard", "great", "pixel", "thanks", "tomorrow", "about", "people", "where", "you", "and", "game", "tonight", "love")
        var right = 0
        val misses = ArrayList<String>()
        for (w in words) for (seed in 1..3) {
            val got = list.swipe(swipeOf(w, seed), keys, 100f)
            if (got.firstOrNull() == w) right++ else misses += "$w -> ${got.take(3)}"
        }
        println("swipe: $right / ${words.size * 3}  misses: $misses")
        assertTrue("$right right; $misses", right >= words.size * 3 * 0.85)
    }

    /** Phrases people swipe, as (word before, word swiped). */
    private val phrases = listOf("see" to "you", "going" to "to", "good" to "morning", "I" to "am", "thank" to "you", "on" to "my",
        "my" to "way", "I" to "think", "in" to "the", "of" to "the", "want" to "to", "love" to "you", "have" to "a", "how" to "are",
        "are" to "you", "what" to "time", "at" to "home", "good" to "night", "let" to "me", "call" to "me", "I" to "was", "it" to "was",
        "will" to "be", "can" to "you", "do" to "you", "for" to "the", "to" to "be", "on" to "the", "is" to "a", "." to "I",
        "." to "the", "talk" to "to", "be" to "there", "get" to "home", "so" to "much", "no" to "problem", "the" to "same", "how" to "about",
        "turn" to "on", "come" to "in", "sit" to "on", "tell" to "him", "it" to "is", "we" to "are", "I" to "will", "he" to "was",
        "on" to "it", "if" to "you", "you" to "know", "out" to "of", "all" to "the", "by" to "the", "as" to "a", "so" to "I")
        .filter { it.second.length > 1 }

    /** A rushed swipe: corners rounded off like a real thumb, by averaging nearby points. */
    private fun rushed(path: List<Pair<Float, Float>>, k: Int): List<Pair<Float, Float>> = path.indices.map { i ->
        // A thumb starts and ends on its keys; it's the corners in between that get cut.
        if (i == 0 || i == path.size - 1) return@map path[i]
        val a = maxOf(0, i - k)
        val b = minOf(path.size - 1, i + k)
        val sub = path.subList(a, b + 1)
        sub.sumOf { it.first.toDouble() }.toFloat() / sub.size to sub.sumOf { it.second.toDouble() }.toFloat() / sub.size
    }

    @Test
    fun rushedSwipesStillLandAndTheSentenceHelps() {
        fun rate(k: Int, wobble: Float, withContext: Boolean): Float {
            var hit = 0
            var n = 0
            for ((prev, w) in phrases) for (seed in 1..4) {
                val path = rushed(swipeOf(w.lowercase(), seed, wobble), k)
                if (list.swipe(path, keys, 100f, prev = if (withContext) prev else null).firstOrNull()?.equals(w, true) == true) hit++
                n++
            }
            return hit / n.toFloat()
        }
        val tidy = rate(0, 1f, true)
        val rushedPlain = rate(4, 1.4f, false)
        val rushedCtx = rate(4, 1.4f, true)
        val sloppy = rate(6, 1.4f, true)
        println("swipe accuracy: tidy $tidy, rushed $rushedPlain -> $rushedCtx with context, very rushed $sloppy")
        assertTrue("tidy $tidy", tidy >= 0.97f)
        assertTrue("rushed $rushedCtx", rushedCtx >= 0.9f)
        assertTrue("context should help: $rushedPlain -> $rushedCtx", rushedCtx > rushedPlain)
        assertTrue("very rushed $sloppy", sloppy >= 0.85f)
    }

    @Test
    fun theSentenceSoFarSteersWords() {
        assertTrue(list.context("see", "you") > 0.9f)
        assertTrue(list.context(".", "I") > 0.5f)
        assertEquals(0f, list.context("see", "elephant"), 0f)
        assertEquals(0f, list.context(null, "you"), 0f)
        assertEquals("you", list.complete("y", 3, "see").first())
        assertEquals("morning", list.complete("mo", 3, "good").first())
        assertEquals(listOf("I", "the", "he"), list.predict(".", 3))
        // Pairs you use count too.
        val l = WordList(listOf("hockey" to 10f, "tonight" to 9f, "today" to 9.5f))
        assertEquals("today", l.complete("to", 1, "hockey").single())
        l.learnPair("hockey", "tonight")
        assertEquals("tonight", l.complete("to", 1, "hockey").single())
    }
}
