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
            WordList(f.readLines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { l -> l.substringBefore(' ') to l.substringAfter(' ').toFloat() })
        }

        /** A plain QWERTY board, keys 100 wide and 120 tall. */
        val keys: Map<Char, Pair<Float, Float>> = buildMap {
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEachIndexed { r, row ->
                row.forEachIndexed { c, ch -> put(ch, (c + r * 0.5f) * 100 + 50 to r * 120f + 60) }
            }
        }

        /** A sloppy human swipe through a word: wobbly, with corners cut. */
        fun swipeOf(word: String, seed: Int = 1): List<Pair<Float, Float>> {
            val rnd = Random(seed)
            val pts = word.map { keys[it]!! }.map { (x, y) -> x + rnd.nextFloat() * 50 - 25 to y + rnd.nextFloat() * 40 - 20 }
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
}
