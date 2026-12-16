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

        val spanish: WordList by lazy {
            WordList(File("src/main/assets/keyboard/es_words.txt").readLines().filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { l -> l.substringBefore(' ') to l.substringAfter(' ').toFloat() })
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
        assertEquals("can't", list.autocorrect("cant"))
        for (w in listOf("its", "were", "well", "color", "colour", "hockey", "ok", "the", "apps", "it's", "that's", "phone's", "users'")) assertNull(w, list.autocorrect(w))
        assertNull(list.autocorrect("xqzvk")) // nothing close: left alone
    }

    @Test
    fun learnedWordsStopBeingCorrected() {
        val l = WordList(listOf("hello" to 10f, "help" to 9f))
        assertEquals("hello", l.autocorrect("hwllo"))
        // Once could be a slip; a few times and it's yours.
        assertTrue(l.learn("Hwllo"))
        assertTrue(!l.known("Hwllo"))
        repeat(WordList.KEEP - 1) { l.learn("Hwllo") }
        assertTrue(l.known("Hwllo"))
        // Putting back what you typed after a fix keeps it straight away.
        assertTrue(l.keep("Bitlauncher"))
        assertNull(l.autocorrect("Bitlauncher"))
        l.forget("Bitlauncher")
        assertTrue(!l.known("Bitlauncher"))
    }

    /** Typos from real messages typed on this keyboard, with the word before them. */
    @Test
    fun fixesTheSlipsPeopleActuallyMake() {
        val cases = listOf(
            // First key off by one: these could never be fixed before.
            "using" to "jt" to "it", "is" to "jn" to "in", "in" to "rhe" to "the", "." to "yhe" to "the", "to" to "fo" to "do",
            "." to "ehat" to "what", "i" to "ahve" to "have",
            // The number row is right above the letters.
            "." to "t9" to "to", "." to "els3" to "else",
            // Space bar missed, or hit as N.
            "am" to "usingntje" to "using the", "is" to "goingto" to "going to", "of" to "thebest" to "the best", "and" to "thenthe" to "then the",
            // A real but rare word the sentence doesn't want.
            "I" to "cam" to "can", "want" to "ti" to "to", "going" to "ti" to "to",
            "i" to "wnat" to "want", "." to "wherr" to "where", "." to "auro" to "auto", "." to "Shouldnt" to "Shouldn't",
            "." to "lets" to "let's", "." to "whats" to "what's", "on" to "mt" to "my", "thanks" to "fot" to "for",
        )
        val wrong = cases.filter { (pw, want) -> (list.autocorrect(pw.second, pw.first) ?: pw.second) != want }
            .map { (pw, want) -> "${pw.second} -> ${list.autocorrect(pw.second, pw.first)} (want $want)" }
        assertTrue(wrong.joinToString(), wrong.isEmpty())
    }

    @Test
    fun leavesNamesNumbersAndRealWordsAlone() {
        val text = "Hey are you coming over tonight? I can bring some food if you want. We should watch the game at my place. " +
            "I think the keyboard is working better now. Let me know when you get home, I am going to the store first. " +
            "My mom said she would pick us up at five. Did you see the new movie yet? It was so good and it's on Netflix. " +
            "The car is in the shop again. I got a new phone last week. That's what's great about the apps on my phone's home screen. " +
            "Thanks for the help today. Talk to you soon. What time is the meeting tomorrow? We use Kotlin and JSON at work. " +
            "Send it to dan86 and grab the mp3. I opt in. Put it in the slot to the left."
        val changed = ArrayList<String>()
        for (sentence in text.split(Regex("[.!?]+"))) {
            val ws = Regex("[A-Za-z0-9']+").findAll(sentence).map { it.value }.toList()
            var prev: String? = "."
            for ((i, w) in ws.withIndex()) {
                list.autocorrect(w, prev)?.takeIf { it != w }?.let { changed += "$prev $w -> $it" }
                if (i + 1 < ws.size) list.reconsider(prev, w, w, ws[i + 1])?.let { changed += "second look $prev $w ${ws[i + 1]} -> $it" }
                prev = w
            }
        }
        assertTrue(changed.joinToString(), changed.isEmpty())
    }

    @Test
    fun aSecondLookOnceTheNextWordIsIn() {
        // Left as typed, then the next word settles it.
        assertEquals("can", list.reconsider("I", "cam", "cam", "do"))
        assertEquals("in", list.reconsider("it", "jn", "jn", "the"))
        // Fixed to the wrong word, then the next word says which.
        assertEquals("how", list.reconsider(".", "hiw", "his", "are"))
        assertEquals("go", list.reconsider(".", "og", "of", "to"))
        assertEquals("get", list.reconsider(".", "ger", "her", "the"))
        // "and", "of" and friends follow anything: no evidence. A much rarer word never wins.
        assertNull(list.reconsider(".", "geg", "get", "and"))
        assertEquals("got", list.reconsider(".", "fot", "for", "to")) // "got to", not "foot to"
        // Nothing to change when the pair is fine.
        assertNull(list.reconsider("the", "car", "car", "is"))
        assertNull(list.reconsider("a", "lot", "lot", "of"))
        assertNull(list.reconsider("thanks", "fot", "for", "it"))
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
        assertEquals(listOf("I", "the", "it"), list.predict(".", 3))
        // Pairs you use count too.
        val l = WordList(listOf("hockey" to 10f, "tonight" to 9f, "today" to 9.5f))
        assertEquals("today", l.complete("to", 1, "hockey").single())
        l.learnPair("hockey", "tonight")
        assertEquals("tonight", l.complete("to", 1, "hockey").single())
    }

    @Test
    fun namesAndBrandsKeepTheirCapitals() {
        assertEquals("iPhone", list.autocorrect("iphone"))
        assertEquals("iPhone", list.autocorrect("Iphone")) // the start of a sentence
        assertEquals("NYC", list.autocorrect("nyc"))
        assertEquals("YouTube", list.autocorrect("youtube"))
        assertEquals("McDonald's", list.autocorrect("mcdonalds"))
        assertNull(list.autocorrect("Hello"))
        assertNull(list.autocorrect("Monday"))
        // Contact names: a list with them added learns into the same place.
        val withNames = list.with(Contacts.words("Kaylee-Ann O'Brien (work)").map { it to 12f })
        assertEquals(listOf("Kaylee", "Ann", "O'Brien"), Contacts.words("Kaylee-Ann O'Brien (work)"))
        assertEquals("Kaylee", withNames.autocorrect("kaylee"))
        assertNull(withNames.autocorrect("Kaylee"))
        assertTrue(list.autocorrect("kaylee") != "Kaylee")
        withNames.learn("zorpleton")
        assertTrue(list.learnedWords().containsKey("zorpleton"))
        list.forget("zorpleton")
    }

    @Test
    fun spanishGetsItsAccentsAndFixes() {
        val es = spanish
        assertTrue(es.size > 40_000)
        assertTrue(es.known("gracias"))
        assertTrue(!es.known("the")) // English in Spanish subtitles stays English
        assertEquals("canción", es.autocorrect("cancion"))
        assertEquals("mañana", es.autocorrect("manana"))
        assertNull(es.autocorrect("esta")) // a word of its own, beside "está"
        assertEquals("gracias", es.autocorrect("grasias"))
        assertEquals("manana", WordList.fold("mañana"))
        assertEquals("cancion", WordList.keyOf("Canción"))
        assertTrue(WordList.distance("cancion", "canción") < 0.2f)
    }
}
