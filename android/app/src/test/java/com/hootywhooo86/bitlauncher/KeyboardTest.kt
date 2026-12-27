package com.hootywhooo86.bitlauncher

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun info(type: Int, options: Int = 0) = EditorInfo().apply { inputType = type; imeOptions = options }

    /** A real text box in a real activity, with the keyboard typing into it. */
    private class Rig(val activity: Activity, val box: EditText, val board: KeyboardView, var info: EditorInfo)

    private fun rig(type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, options: Int = 0): Rig {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val box = EditText(activity).apply { inputType = type; imeOptions = options }
        var ic: InputConnection? = null
        val host = object : KeyHost {
            override fun connection() = ic
        }
        val board = KeyboardView(activity, host)
        val root = FrameLayout(activity)
        root.addView(box, FrameLayout.LayoutParams(-1, -2))
        root.addView(board, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM))
        activity.setContentView(root)
        val ei = info(type, options)
        ic = box.onCreateInputConnection(ei)
        board.start(ei, offerGlobe = true)
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1080, 2200)
        idle()
        return Rig(activity, box, board, ei)
    }

    private fun tap(board: KeyboardView, kind: KeyKind, text: String? = null) {
        val (x, y) = board.centreOf(kind, text) ?: error("no $kind $text on the keyboard")
        val t = SystemClock.uptimeMillis()
        board.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        board.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_UP, x, y, 0))
    }

    @Test
    fun aScreenReaderCanNameAndPressEveryKey() {
        val r = rig(options = EditorInfo.IME_ACTION_SEARCH)
        val nodes = r.board.accessibilityNodeProvider
        fun press(name: String) {
            val i = r.board.spots().indexOfFirst { it.name.equals(name, true) }
            assertTrue("no key called $name", i >= 0)
            assertEquals(r.board.spots()[i].name, nodes.createAccessibilityNodeInfo(i)!!.contentDescription)
            assertTrue(nodes.performAction(i, android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null))
            idle()
        }
        press("Capital H")
        press("i")
        press("Space")
        press("o")
        assertEquals("Hi o", r.box.text.toString())
        press("Delete")
        assertEquals("Hi ", r.box.text.toString())
        press("Symbols")
        press("Question mark")
        assertTrue(r.box.text.toString().endsWith("?"))
        assertTrue(r.board.spots().none { it.name.isBlank() })
    }

    @Test
    fun layoutIsTheFamiliarOneWithNumbersOnTop() {
        val rows = KeyLayouts.rows(KeyLayouts.Mode.LETTERS, KeyLayouts.Field.TEXT, globe = true)
        assertEquals("1234567890", rows[1].keys.joinToString("") { it.text })
        assertEquals("qwertyuiop", rows[2].keys.joinToString("") { it.text })
        assertEquals("asdfghjkl", rows[3].keys.joinToString("") { it.text })
        assertEquals(KeyKind.SHIFT, rows[4].keys.first().kind)
        assertEquals(KeyKind.BACK, rows[4].keys.last().kind)
        assertEquals(listOf(KeyKind.SYM, KeyKind.CHAR, KeyKind.EMOJI, KeyKind.GLOBE, KeyKind.SPACE, KeyKind.CHAR, KeyKind.ENTER), rows[5].keys.map { it.kind })
        // Every page is as tall as the letters, so switching never makes the keyboard jump.
        val tall = KeyLayouts.rows(KeyLayouts.Mode.LETTERS, KeyLayouts.Field.TEXT, true).sumOf { it.h.toDouble() }
        for (mode in listOf(KeyLayouts.Mode.EMOJI, KeyLayouts.Mode.CLIPS, KeyLayouts.Mode.SYMBOLS))
            assertEquals("$mode", tall, KeyLayouts.rows(mode, KeyLayouts.Field.TEXT, true).sumOf { it.h.toDouble() }, 0.001)
        // Every row of every page fills the width exactly, so nothing hangs off the edge.
        for (mode in KeyLayouts.Mode.values()) for (field in KeyLayouts.Field.values()) for (g in listOf(true, false))
            for (r in KeyLayouts.rows(mode, field, g)) assertEquals("$mode $field", 10f, r.keys.sumOf { it.w.toDouble() }.toFloat() + r.inset * 2, 0.001f)
        // The page a box gets.
        assertEquals("@", KeyLayouts.rows(KeyLayouts.Mode.LETTERS, KeyLayouts.Field.EMAIL, false)[5].keys[1].text)
        for (s in listOf(KeyLayouts.SHIFT, KeyLayouts.SHIFT_ON, KeyLayouts.BACK, KeyLayouts.NEWLINE, KeyLayouts.SEARCH, KeyLayouts.SEND, KeyLayouts.DONE, KeyLayouts.NEXT, KeyLayouts.GLOBE, KeyLayouts.GEAR, KeyLayouts.HIDE))
            assertEquals(1, s.map { it.length }.toSet().size)
    }

    @Test
    fun readsWhatSortOfBoxItIs() {
        assertEquals(KeyLayouts.Field.EMAIL, KeyLayouts.field(info(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)))
        assertEquals(KeyLayouts.Field.PHONE, KeyLayouts.field(info(InputType.TYPE_CLASS_PHONE)))
        assertEquals(KeyLayouts.Field.NUMBER, KeyLayouts.field(info(InputType.TYPE_CLASS_NUMBER)))
        assertTrue(KeyLayouts.password(info(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)))
        assertFalse(KeyLayouts.password(info(InputType.TYPE_CLASS_TEXT)))
        assertEquals(KeyLayouts.Enter.SEARCH, KeyLayouts.enter(info(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH)))
        assertEquals(KeyLayouts.Enter.NEWLINE, KeyLayouts.enter(info(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION)))
        assertEquals(KeyLayouts.Mode.NUMBERS, Typist(object : KeyHost { override fun connection() = null }).apply { start(info(InputType.TYPE_CLASS_PHONE)) }.mode)
    }

    @Test
    fun typesCapitalisesDeletesAndDoubleSpaces() {
        val r = rig()
        val t = r.board.typist
        assertEquals(Typist.Shift.ONCE, t.shift) // a new sentence
        t.type("h"); t.type("i")
        assertEquals("Hi", r.box.text.toString())
        t.type(" ", now = 1_000); t.type(" ", now = 1_200)
        assertEquals("Hi. ", r.box.text.toString())
        assertEquals(Typist.Shift.ONCE, t.shift)
        t.type("o"); t.type("k")
        t.delete()
        assertEquals("Hi. O", r.box.text.toString())
        t.type("k"); t.type(" "); t.type("t"); t.type("h"); t.type("e"); t.type("n")
        t.delete(word = true)
        assertEquals("Hi. Ok ", r.box.text.toString())
        t.tapShift(now = 5_000); t.tapShift(now = 5_100)
        assertEquals(Typist.Shift.LOCK, t.shift)
        t.type("a"); t.type("b")
        assertEquals("Hi. Ok AB", r.box.text.toString())
    }

    @Test
    fun tappingKeysTypesAndEnterDoesTheBoxsAction() {
        val r = rig(options = EditorInfo.IME_ACTION_SEARCH)
        var searched = false
        r.box.setOnEditorActionListener { _, action, _ -> searched = action == EditorInfo.IME_ACTION_SEARCH; true }
        tap(r.board, KeyKind.CHAR, "y")
        tap(r.board, KeyKind.CHAR, "o")
        tap(r.board, KeyKind.CHAR, "1")
        tap(r.board, KeyKind.SPACE)
        assertEquals("Yo1 ", r.box.text.toString())
        tap(r.board, KeyKind.BACK)
        assertEquals("Yo1", r.box.text.toString())
        tap(r.board, KeyKind.SYM)
        tap(r.board, KeyKind.CHAR, "@")
        assertEquals("Yo1@", r.box.text.toString())
        tap(r.board, KeyKind.ABC)
        tap(r.board, KeyKind.ENTER)
        idle()
        assertTrue(searched)
    }

    @Test
    fun holdingALetterOffersAccents() {
        val r = rig(type = InputType.TYPE_CLASS_TEXT)
        val (x, y) = r.board.centreOf(KeyKind.CHAR, "e")!!
        val t = SystemClock.uptimeMillis()
        r.board.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        r.board.dispatchTouchEvent(MotionEvent.obtain(t, t + 500, MotionEvent.ACTION_UP, x, y, 0))
        assertEquals("è", r.box.text.toString()) // the first accent, under the finger
    }

    @Test
    fun everyLookDrawsAndTheSheetIsSaved() {
        assertEquals(13, KeyboardLooks.ALL.size)
        // "Match my dock" follows the dock, falling back to Classic for docks with no keyboard.
        assertEquals("wood", KeyboardLooks.resolve("dock", "wood"))
        assertEquals("rail", KeyboardLooks.resolve("dock", "rail"))
        assertEquals("classic", KeyboardLooks.resolve("dock", "panel"))
        assertEquals("ember", KeyboardLooks.resolve("ember", "wood"))
        val prefs = Prefs(ctx)
        prefs.dockStyle = "glass"
        prefs.kbSplit = "off"
        prefs.kbColors = intArrayOf(0xFF102030.toInt(), 0xFF305070.toInt(), 0xFFFFEEDD.toInt(), 0xFF203040.toInt(), 0xFFFF8800.toInt())
        assertEquals(0xFFFF8800.toInt(), prefs.kbColors!![4])
        val mine = KeyboardLooks.palette("custom", 0, prefs.kbColors)
        assertEquals(0xFF102030.toInt(), mine.bg)
        assertEquals(0xFFFF8800.toInt(), mine.enter)
        val shots = KeyboardLooks.ALL.map { look ->
            prefs.kbLook = look.key
            val r = rig()
            val b = Bitmap.createBitmap(r.board.width, r.board.height, Bitmap.Config.ARGB_8888)
            r.board.draw(Canvas(b))
            assertTrue(look.name, r.board.height > Pixel.dpi(ctx, 250))
            b
        }
        val sheet = Bitmap.createBitmap(shots[0].width, shots.sumOf { it.height + 16 }, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)
        var y = 0f
        for (s in shots) { c.drawBitmap(s, 0f, y, null); y += s.height + 16 }
        System.getenv("SHOT_DIR")?.let { dir -> File(dir, "keyboards.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        prefs.kbLook = "classic"
        prefs.kbColors = null
        prefs.kbSplit = "auto"
        prefs.dockStyle = "panel"
    }

    /** A rig with the real word list already loaded, so word help is on from the first key. */
    private fun wordRig(): Rig {
        val r = rig()
        r.board.typist.words = WordList(File("src/main/assets/keyboard/en_words.txt").readLines()
            .filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.substringBefore(' ') to it.substringAfter(' ').toFloat() },
            WordList.parseNext(File("src/main/assets/keyboard/en_next.txt").readLines().asSequence()))
        return r
    }

    @Test
    fun autocorrectsOnSpaceAndBackspaceUndoesIt() {
        val r = wordRig()
        val t = r.board.typist
        for (c in "teh") t.type(c.toString())
        assertEquals("Teh", r.box.text.toString())
        assertTrue(t.bar.toString(), "The" in t.bar)
        t.type(" ")
        assertEquals("The ", r.box.text.toString())
        for (c in "becuase") t.type(c.toString())
        t.type(",")
        assertEquals("The because,", r.box.text.toString())
        // Backspace straight after puts back what was typed, and learns it.
        t.delete()
        assertEquals("The becuase", r.box.text.toString())
        assertTrue(t.words!!.known("becuase"))
        // Now it's learned, it stays as typed.
        for (c in " becuase ") t.type(c.toString())
        assertEquals("The becuase becuase ", r.box.text.toString())
        // Punctuation after a space tucks in against the word.
        for (c in "wow !!!") t.type(c.toString())
        assertEquals("The becuase becuase wow!!! ", r.box.text.toString())
        // A password box gets no word help at all.
        val pw = rig(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        pw.board.typist.words = r.board.typist.words
        for (c in "teh ") pw.board.typist.type(c.toString())
        assertEquals("teh ", pw.box.text.toString())
    }

    @Test
    fun predictsTheNextWordAndLearnsYourPairs() {
        Clips.clear()
        val r = wordRig()
        val t = r.board.typist
        for (c in "see ") t.type(c.toString())
        assertTrue(t.bar.toString(), "you" in t.bar)
        assertEquals(-1, t.barPick) // space never puts a prediction in by itself
        t.pick(t.bar.indexOf("you"))
        assertEquals("See you ", r.box.text.toString())
        // After a full stop: words that start sentences, capitalised.
        for (c in "soon. ") t.type(c.toString())
        assertTrue(t.bar.toString(), "I" in t.bar && "The" in t.bar)
        // Pairs you type twice come first.
        val w = t.words!!
        for (c in "hockey tonight. hockey tonight. hockey ") t.type(c.toString())
        assertEquals(t.bar.toString(), "tonight", w.predict("hockey", 1).single())
        assertTrue(t.bar.toString(), "tonight" in t.bar)
        assertTrue(t.pairsChanged)
        assertTrue(w.learnedPairs().keys.any { it == "hockey tonight" })
        // A fresh copy to paste wins the strip.
        Clips.add("paste me")
        t.refreshBar()
        assertTrue(t.bar.isEmpty())
        Clips.clear()
        // Off switch.
        t.predict = false
        for (c in "see ") t.type(c.toString())
        assertTrue(t.bar.isEmpty())
    }

    @Test
    fun gifPageNeedsAKeyThenSearches() {
        val prefs = Prefs(ctx)
        prefs.kbGifKey = ""
        val r = rig()
        r.board.openGifs()
        assertEquals(KeyLayouts.Mode.GIFS, r.board.typist.mode)
        shot(r, "gifs-nokey.png")
        prefs.kbGifKey = "test-key"
        val g = rig()
        g.box.setText("Hi ")
        g.box.setSelection(3)
        g.board.openGifs()
        tap(g.board, KeyKind.GIF_SEARCH)
        assertTrue(g.board.searching)
        tap(g.board, KeyKind.CHAR, "c"); tap(g.board, KeyKind.CHAR, "a"); tap(g.board, KeyKind.CHAR, "t")
        assertEquals("cat", g.board.searchText())
        assertEquals("Hi ", g.box.text.toString()) // the app's box is left alone
        shot(g, "gifs-search.png")
        tap(g.board, KeyKind.ENTER)
        assertFalse(g.board.searching)
        assertEquals("cat", g.board.gifQuery)
        assertEquals(KeyLayouts.Mode.GIFS, g.board.typist.mode)
        // Back to letters types into the app again.
        tap(g.board, KeyKind.ABC)
        tap(g.board, KeyKind.CHAR, "o")
        assertEquals("Hi o", g.box.text.toString().lowercase().replaceFirstChar { it.uppercase() })
        prefs.kbGifKey = ""
    }

    @Test
    fun readsGiphyAnswersAndOnlyHandsOutGifs() {
        val json = """{"data":[{"id":"abc123","url":"https://giphy.com/gifs/abc123","images":{
            "fixed_width_small":{"url":"https://media.giphy.com/a/100w.gif","width":"100","height":"80"},
            "fixed_width_small_still":{"url":"https://media.giphy.com/a/100w_s.gif"},
            "downsized":{"url":"https://media.giphy.com/a/giphy-downsized.gif"}}},
            {"id":"nopics"}],"pagination":{}}"""
        val list = Gifs.parse(json)
        assertEquals(1, list.size)
        assertEquals("https://media.giphy.com/a/giphy-downsized.gif", list[0].full)
        assertEquals("https://giphy.com/gifs/abc123", list[0].page)
        assertEquals(100, list[0].w)
        assertTrue(Gifs.accepted(arrayOf("image/png", "image/gif")))
        assertTrue(Gifs.accepted(arrayOf("image/*")))
        assertFalse(Gifs.accepted(arrayOf("image/png")))
        assertFalse(Gifs.accepted(null))
        val f = File(Gifs.dir(ctx), "abc123.gif").apply { writeBytes(byteArrayOf(71, 73, 70)) }
        val provider = GifProvider().apply { attachInfo(ctx, android.content.pm.ProviderInfo().apply { authority = ctx.packageName + ".gifs" }) }
        assertEquals("image/gif", provider.getType(Gifs.uri(ctx, f)))
        provider.openFile(Gifs.uri(ctx, f), "r").close()
        for (bad in listOf("../prefs.xml", "abc123.png")) {
            val thrown = try { provider.openFile(android.net.Uri.parse("content://${ctx.packageName}.gifs/$bad"), "r"); false } catch (e: Exception) { true }
            assertTrue(bad, thrown)
        }
        val writes = try { provider.openFile(Gifs.uri(ctx, f), "w"); false } catch (e: SecurityException) { true }
        assertTrue(writes)
    }

    @Test
    fun fixesFollowTheSentence() {
        val r = wordRig()
        val t = r.board.typist
        fun say(s: String) = s.forEach { t.type(it.toString()) }
        // A number-row slip, a missed space and a first-key slip, all as typed.
        say("I want t9 go ")
        assertEquals("I want to go ", r.box.text.toString())
        say("usingntje jt ")
        assertEquals("I want to go using the it ", r.box.text.toString())
        // A word fixed one way, then the next word says it was the other.
        r.box.setText("")
        val s = wordRig()
        val u = s.board.typist
        "og ".forEach { u.type(it.toString()) }
        assertEquals("Of ", s.box.text.toString())
        "to ".forEach { u.type(it.toString()) }
        assertEquals("Go to ", s.box.text.toString())
        // Backspace straight after puts back both words as they were.
        u.delete()
        assertEquals("Of to", s.box.text.toString())
        // A typo typed once isn't a word yet.
        s.box.setText("")
        val v = wordRig()
        "qzkxw ".forEach { v.board.typist.type(it.toString()) }
        assertFalse(v.board.typist.words!!.known("qzkxw"))
    }

    @Test
    fun undoChipPutsBackWhatYouTyped() {
        val r = wordRig()
        val t = r.board.typist
        "teh ".forEach { t.type(it.toString()) }
        assertEquals("The ", r.box.text.toString())
        assertTrue(t.barUndo)
        assertEquals("Teh", t.bar[0])
        shot(r, "undo-chip.png")
        t.pick(0)
        assertEquals("Teh ", r.box.text.toString())
        assertTrue(t.words!!.known("Teh"))
        assertFalse(t.barUndo)
        // Typing on moves past it.
        "hrllo".forEach { t.type(it.toString()) }
        assertFalse(t.barUndo)
        assertTrue(t.barFix) // the fix waits, marked, for your space
        shot(r, "fix-preview.png")
        t.words!!.forget("Teh")
    }

    @Test
    fun keysLeanTowardWhereYouActuallyTap() {
        val aim = KeyAim()
        repeat(30) { aim.record("one-400", 'h', -0.3f, 0.1f) }
        val (dx, dy) = aim.offset("one-400", 'h')!!
        assertEquals(-0.3f, dx, 0.02f)
        assertEquals(0.1f, dy, 0.02f)
        assertEquals(null, aim.offset("one-400", 'g')) // nothing learned yet
        assertEquals(null, aim.offset("split-800", 'h')) // the open Fold learns separately
        aim.record("one-400", 'h', 0.9f, 0f) // a slip onto the wrong key isn't aim
        assertEquals(-0.3f, aim.offset("one-400", 'h')!!.first, 0.02f)
        val back = KeyAim.fromJson(aim.toJson())
        assertEquals(-0.3f, back.offset("one-400", 'h')!!.first, 0.02f)
        assertTrue(KeyAim.fromJson("not json").taps() == 0)

        val r = wordRig()
        val (gx, gy) = r.board.centreOf(KeyKind.CHAR, "g")!!
        val (hx, _) = r.board.centreOf(KeyKind.CHAR, "h")!!
        val x = gx + (hx - gx) * 0.42f // on G, near its right edge
        fun tapAt(px: Float) {
            val tm = SystemClock.uptimeMillis()
            r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm, MotionEvent.ACTION_DOWN, px, gy, 0))
            r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm + 30, MotionEvent.ACTION_UP, px, gy, 0))
        }
        tapAt(x)
        assertEquals("g", r.box.text.toString().lowercase())
        // You always land left of H's middle: the same spot now means H.
        repeat(30) { r.board.aim.record(r.board.aimShape(), 'h', -0.33f, 0f) }
        tapAt(x)
        assertEquals("gh", r.box.text.toString().lowercase())
        // Taps are noted as you type.
        val before = r.board.aim.taps()
        tapAt(gx)
        assertTrue(r.board.aim.taps() > before)
        val prefs = Prefs(ctx)
        prefs.kbTouchLearn = false
        assertFalse(rig().board.aim.taps() > 0)
        prefs.kbTouchLearn = true
        prefs.kbAim = ""
    }

    @Test
    fun backspacingIntoAWordPicksItBackUp() {
        Clips.clear()
        val r = wordRig()
        val t = r.board.typist
        for (c in "hello ") t.type(c.toString())
        t.delete() // the space
        assertEquals("Hello", t.word.toString()) // the word again, not plain text
        t.delete()
        assertEquals("Hell", t.word.toString())
        t.type("p")
        assertEquals("Hellp", t.word.toString())
        assertEquals("Hellp", r.box.text.toString())
        // Some apps report the cursor without the word being typed; that's not the cursor moving.
        val end = r.box.text.length
        r.board.selectionMoved(end, end, -1, -1)
        assertEquals("Hellp", t.word.toString())
        // A real move elsewhere lets the word go.
        r.box.setSelection(0)
        r.board.selectionMoved(0, 0, -1, -1)
        assertEquals("", t.word.toString())
        // Typing a word after "see" puts "you" first.
        r.box.setText("")
        val fresh = wordRig()
        for (c in "see y") fresh.board.typist.type(c.toString())
        assertEquals(fresh.board.typist.bar.toString(), "you", fresh.board.typist.bar[1])
    }

    @Test
    fun tappingASuggestionPutsItIn() {
        val r = wordRig()
        val t = r.board.typist
        for (c in "keyb") t.type(c.toString())
        assertTrue(t.bar.toString(), t.bar.any { it.equals("keyboard", true) })
        t.pick(t.bar.indexOfFirst { it.equals("keyboard", true) })
        assertEquals("Keyboard ", r.box.text.toString())
    }

    @Test
    fun swipingThroughLettersTypesAWord() {
        val r = wordRig()
        r.board.typist.shift = Typist.Shift.OFF
        fun swipe(word: String) {
            val pts = word.map { r.board.centreOf(KeyKind.CHAR, it.toString()) ?: error("no $it") }
            val t0 = SystemClock.uptimeMillis()
            var t = t0
            r.board.dispatchTouchEvent(MotionEvent.obtain(t0, t, MotionEvent.ACTION_DOWN, pts[0].first, pts[0].second, 0))
            for (i in 1 until pts.size) for (s in 1..8) {
                val f = s / 8f
                t += 12
                r.board.dispatchTouchEvent(MotionEvent.obtain(t0, t, MotionEvent.ACTION_MOVE,
                    pts[i - 1].first + (pts[i].first - pts[i - 1].first) * f, pts[i - 1].second + (pts[i].second - pts[i - 1].second) * f, 0))
            }
            r.board.dispatchTouchEvent(MotionEvent.obtain(t0, t + 10, MotionEvent.ACTION_UP, pts.last().first, pts.last().second, 0))
            idle()
        }
        swipe("hello")
        swipe("world")
        assertEquals("hello world", r.box.text.toString())
        // The swipe trail and strip draw without trouble.
        val b = Bitmap.createBitmap(r.board.width, r.board.height, Bitmap.Config.ARGB_8888)
        r.board.draw(Canvas(b))
        for (c in " keyb") r.board.typist.type(c.toString())
        r.board.draw(Canvas(b))
        System.getenv("SHOT_DIR")?.let { dir -> File(dir, "suggest.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun shot(r: Rig, name: String) {
        val b = Bitmap.createBitmap(r.board.width, r.board.height, Bitmap.Config.ARGB_8888)
        r.board.draw(Canvas(b))
        System.getenv("SHOT_DIR")?.let { dir -> File(dir, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test
    fun emojiPageTypesEmojiAndRemembersThem() {
        val prefs = Prefs(ctx)
        prefs.kbEmojiRecent = emptyList()
        val r = rig()
        tap(r.board, KeyKind.CHAR, "h"); tap(r.board, KeyKind.CHAR, "i")
        tap(r.board, KeyKind.EMOJI)
        assertEquals(KeyLayouts.Mode.EMOJI, r.board.typist.mode)
        assertEquals(1, r.board.emojiTab) // nothing recent yet: smileys
        // The first emoji in the grid sits at its top left.
        val (gx, gy) = r.board.centreOf(KeyKind.EMOJI_GRID)!!
        val grid = r.board.keysShown().indexOfFirst { it.kind == KeyKind.EMOJI_GRID }
        assertTrue(grid >= 0)
        val t = SystemClock.uptimeMillis()
        val x = 20f
        val y = gy - (r.board.height * 0.3f)
        r.board.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        r.board.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_UP, x, y, 0))
        assertTrue(gx > 0)
        val typed = r.box.text.toString()
        assertTrue(typed, typed.startsWith("Hi") && typed.length > 2)
        val emoji = typed.substring(2)
        assertEquals(listOf(emoji), prefs.kbEmojiRecent)
        shot(r, "emoji.png")
        // Backspace takes the whole emoji off, not half of it.
        tap(r.board, KeyKind.BACK)
        assertEquals("Hi", r.box.text.toString())
        // Recents and the tabs.
        tap(r.board, KeyKind.EMOJI_TAB, "3")
        assertEquals(3, r.board.emojiTab)
        tap(r.board, KeyKind.ABC)
        assertEquals(KeyLayouts.Mode.LETTERS, r.board.typist.mode)
        tap(r.board, KeyKind.EMOJI)
        assertEquals(0, r.board.emojiTab)
        assertEquals(8, Emoji.CATEGORIES.size)
        for (c in Emoji.CATEGORIES.drop(1)) assertTrue(c.name, c.list.size > 50 && c.list.none { it.isBlank() })
        prefs.kbEmojiRecent = emptyList()
    }

    @Test
    fun clipboardStripPastesAndForgets() {
        Clips.clear()
        val r = rig()
        Clips.add("see you at 7", now = SystemClock.elapsedRealtime())
        assertNotNull(Clips.fresh())
        // The latest copy is the chip in the middle of the strip.
        val (sx, sy) = r.board.centreOf(KeyKind.SUGGEST)!!
        shot(r, "clipchip.png")
        val t = SystemClock.uptimeMillis()
        r.board.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, sx, sy, 0))
        r.board.dispatchTouchEvent(MotionEvent.obtain(t, t + 30, MotionEvent.ACTION_UP, sx, sy, 0))
        assertEquals("See you at 7".lowercase(), r.box.text.toString().lowercase())
        assertEquals(null, Clips.fresh()) // pasted: off the strip
        // The clipboard page lists every copy, newest first; secrets show as dots.
        Clips.add("12345678", sensitive = true)
        assertEquals("\u2022".repeat(8), Clips.preview(Clips.all().first()))
        Clips.add("second")
        assertEquals(listOf("second", "12345678", "see you at 7"), Clips.all().map { it.text })
        r.board.typist.mode = KeyLayouts.Mode.CLIPS
        r.board.requestLayout(); r.board.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.AT_MOST)); r.board.layout(0, r.board.top, 1080, r.board.top + r.board.measuredHeight)
        shot(r, "clips.png")
        tap(r.board, KeyKind.CLEAR)
        assertTrue(Clips.all().isEmpty())
        repeat(30) { Clips.add("clip $it") }
        assertEquals(Clips.MAX, Clips.all().size)
        Clips.clear()
    }

    @Test
    fun splitKeysWhenWide() {
        val prefs = Prefs(ctx)
        prefs.kbSplit = "on"
        val r = rig()
        assertTrue(r.board.splitNow())
        val t = r.board.centreOf(KeyKind.CHAR, "t")!!.first
        val y = r.board.centreOf(KeyKind.CHAR, "y")!!.first
        val q = r.board.centreOf(KeyKind.CHAR, "q")!!.first
        val w = r.board.centreOf(KeyKind.CHAR, "w")!!.first
        // A gap down the middle, much wider than the step between neighbours.
        assertTrue("t=$t y=$y", y - t > (w - q) * 2)
        // Typing still works on both halves.
        tap(r.board, KeyKind.CHAR, "t"); tap(r.board, KeyKind.CHAR, "y")
        assertEquals("Ty", r.box.text.toString())
        shot(r, "split.png")
        prefs.kbSplit = "off"
        assertFalse(rig().board.splitNow())
        prefs.kbSplit = "auto"
        val auto = rig()
        assertFalse(auto.board.splitNow()) // a phone held upright: one piece
        // Fold-open width: splits by itself.
        val wide = Pixel.dpi(ctx, 760)
        auto.board.measure(View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.AT_MOST))
        auto.board.layout(0, 0, wide, auto.board.measuredHeight)
        assertTrue(auto.board.splitNow())
        shot(auto, "split-fold.png")
    }

    @Test
    fun splitLikeGboardRepeatsGAndV() {
        val prefs = Prefs(ctx)
        prefs.kbSplit = "on"
        prefs.kbSplitRepeat = true
        val r = rig()
        val wide = Pixel.dpi(ctx, 840)
        r.board.measure(View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.AT_MOST))
        r.board.layout(0, 0, wide, r.board.measuredHeight)
        val gs = r.board.centresOf(KeyKind.CHAR, "g")
        val vs = r.board.centresOf(KeyKind.CHAR, "v")
        assertEquals(2, gs.size)
        assertEquals(2, vs.size)
        val mid = wide / 2f
        assertTrue(gs[0].first < mid && gs[1].first > mid)
        assertTrue(vs[0].first < mid && vs[1].first > mid)
        // Five letters a side on the top row.
        val qwert = "qwert".map { r.board.centreOf(KeyKind.CHAR, it.toString())!!.first }
        val yuiop = "yuiop".map { r.board.centreOf(KeyKind.CHAR, it.toString())!!.first }
        assertTrue(qwert.all { it < mid } && yuiop.all { it > mid })
        // Halves stop at a thumb's reach: on a wide screen the gap takes the rest.
        val t = r.board.centreOf(KeyKind.CHAR, "t")!!.first
        val y = r.board.centreOf(KeyKind.CHAR, "y")!!.first
        assertTrue("gap ${y - t}", y - t > Pixel.dpi(ctx, 160))
        // Both copies type.
        val tm = SystemClock.uptimeMillis()
        for ((x, yy) in listOf(gs[0], gs[1])) {
            r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm, MotionEvent.ACTION_DOWN, x, yy, 0))
            r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm + 30, MotionEvent.ACTION_UP, x, yy, 0))
        }
        assertEquals("gg", r.box.text.toString().lowercase())
        shot(r, "split-gboard.png")
        // Off: the usual rows, cut down the middle, one G.
        prefs.kbSplitRepeat = false
        val plain = rig()
        assertEquals(1, plain.board.centresOf(KeyKind.CHAR, "g").size)
        // Symbols never repeat.
        prefs.kbSplitRepeat = true
        val sym = rig()
        tap(sym.board, KeyKind.SYM)
        assertEquals(1, sym.board.centresOf(KeyKind.CHAR, "5").size)
        prefs.kbSplit = "auto"
    }

    @Test
    fun readsKlipyAnswersInEitherShape() {
        val native = """{"result":true,"data":{"data":[
            {"id":11,"slug":"happy-cat","type":"gif","file":{
              "hd":{"gif":{"url":"https://static.klipy.com/hd.gif","width":498,"height":300}},
              "md":{"gif":{"url":"https://static.klipy.com/md.gif","width":320,"height":192}},
              "sm":{"gif":{"url":"https://static.klipy.com/sm.gif","width":160,"height":96},"jpg":{"url":"https://static.klipy.com/sm.jpg"}}}},
            {"id":12,"slug":"an-ad","type":"ad"},
            {"id":13,"type":"gif","file":{}}],"current_page":1,"has_next":true}}"""
        val a = Gifs.parseKlipy(native)
        assertEquals(1, a.size)
        assertEquals("https://static.klipy.com/sm.gif", a[0].preview)
        assertEquals("https://static.klipy.com/md.gif", a[0].full)
        assertEquals("https://static.klipy.com/sm.jpg", a[0].still)
        assertEquals("https://klipy.com/gifs/happy-cat", a[0].page)
        assertEquals(160, a[0].w)
        val tenorish = """{"results":[{"id":"x1","itemurl":"https://klipy.com/gifs/x1","media_formats":{
            "gif":{"url":"https://static.klipy.com/x1.gif","dims":[400,300]},
            "tinygif":{"url":"https://static.klipy.com/x1-tiny.gif","dims":[200,150]}}}],"next":"2"}"""
        val b = Gifs.parseKlipy(tenorish)
        assertEquals(1, b.size)
        assertEquals("https://static.klipy.com/x1-tiny.gif", b[0].preview)
        assertEquals("https://static.klipy.com/x1.gif", b[0].full)
        assertEquals(200, b[0].w)
        assertEquals(150, b[0].h)
        assertTrue(Gifs.parseKlipy("""{"result":false}""").isEmpty())
        assertEquals(Gifs.Provider.KLIPY, Gifs.Provider.of("klipy"))
        assertEquals(Gifs.Provider.GIPHY, Gifs.Provider.of("nonsense"))
        assertEquals("Search KLIPY", Gifs.Provider.KLIPY.placeholder)
    }

    @Test
    fun klipyPageAsksForAKlipyKeyAndKeysStayOutOfBackups() {
        // Keys and learned words written by an older version move to the file backup skips.
        ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).edit()
            .putString("kbGifKey", "old-giphy").putString("kbLearned", "{\"blorp\":3}").commit()
        val prefs = Prefs(ctx)
        assertEquals("old-giphy", prefs.kbGifKey)
        assertEquals(3, prefs.kbLearned["blorp"])
        val main = ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
        assertFalse(main.contains("kbGifKey"))
        assertFalse(main.contains("kbLearned"))
        assertFalse(prefs.toJson().toString().contains("old-giphy"))
        prefs.kbKlipyKey = "k-key"
        assertFalse(prefs.toJson().toString().contains("k-key"))
        assertEquals(prefs.kbKlipyCustomer, prefs.kbKlipyCustomer) // made once, then kept
        prefs.kbGifProvider = "klipy"
        prefs.kbKlipyKey = ""
        val r = rig()
        r.board.openGifs()
        assertEquals(Gifs.Provider.KLIPY, r.board.gifProvider)
        shot(r, "gifs-klipy-nokey.png")
        prefs.kbGifProvider = "giphy"
        prefs.kbGifKey = ""
        prefs.kbLearned = emptyMap()
    }

    @Test
    fun theServiceMakesTheKeyboard() {
        val service = Robolectric.buildService(PixelKeyboard::class.java).create().get()
        assertNotNull(service.onCreateInputView())
        assertFalse(service.onEvaluateFullscreenMode())
    }

    @Test
    fun settingsHasAKeyboardPage() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java, Intent().putExtra(SettingsActivity.EXTRA_PAGE, "KEYBOARD")).setup().get()
        idle()
        fun texts(v: View, out: MutableList<String> = mutableListOf()): List<String> {
            if (v is android.widget.TextView) out.add(v.text.toString())
            if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
            return out
        }
        val shown = texts(a.window.decorView)
        for (l in KeyboardLooks.ALL) assertTrue(l.name, l.name.uppercase() in shown)
        for (h in Haptics.ALL) assertTrue(h.name, h.name.uppercase() in shown)
        assertTrue(shown.any { it.startsWith("MATCH MY HAPTICS") })
        assertTrue("1. TURN IT ON" in shown)
        for (t in listOf("VOICE TYPING KEY", "NUMBER ROW", "EMOJI SUGGESTIONS", "SHORTCUTS", "NAMES FROM MY CONTACTS", "+ ESPAÑOL", "FLOAT", "LIGHTER BUZZ WHEN TYPING FAST", "PLAIN KEYBOARD IN SOME APPS")) assertTrue(t, shown.any { it.startsWith(t) })
    }

    @Test
    fun privateBoxesTeachTheKeyboardNothing() {
        val words = wordRig().board.typist.words
        val r = rig(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        val t = r.board.typist
        t.words = words
        assertTrue(t.incognito)
        "teh ".forEach { t.type(it.toString()) }
        assertEquals("The ", r.box.text.toString()) // word help still works
        t.delete() // undo the fix: normally that keeps the word
        assertEquals("Teh", r.box.text.toString())
        assertFalse(t.words!!.known("Teh"))
        "zorbleflax zorbleflax zorbleflax zorbleflax ".forEach { t.type(it.toString()) }
        assertFalse(t.words!!.known("zorbleflax"))
    }

    @Test
    fun slidingLeftOffDeleteWipesWholeWords() {
        val r = rig()
        val t = r.board.typist
        "one two three ".forEach { t.type(it.toString()) }
        t.beginWordWipe()
        t.wipeWords(2)
        assertEquals(2, t.wiping)
        t.endWordWipe(commit = false) // slid back: nothing goes
        assertEquals("One two three ", r.box.text.toString())
        t.beginWordWipe()
        t.wipeWords(2)
        t.endWordWipe(commit = true)
        assertEquals("One ", r.box.text.toString())
        // A real slide on the delete key does the same.
        "four five ".forEach { t.type(it.toString()) }
        val (bx, by) = r.board.centreOf(KeyKind.BACK)!!
        val (qx, _) = r.board.centreOf(KeyKind.CHAR, "q")!!
        val tm = SystemClock.uptimeMillis()
        r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm, MotionEvent.ACTION_DOWN, bx, by, 0))
        for (i in 1..20) r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm + 20L * i, MotionEvent.ACTION_MOVE, bx - (bx - qx) * i / 20f, by, 0))
        r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm + 500, MotionEvent.ACTION_UP, qx, by, 0))
        assertTrue(r.box.text.toString(), r.box.text.length < "One four five ".length)
    }

    @Test
    fun emojiRidesAlongWithTheWord() {
        val r = wordRig()
        val t = r.board.typist
        "pizza".forEach { t.type(it.toString()) }
        assertTrue(t.bar.toString(), t.barEmoji)
        assertEquals("\uD83C\uDF55", t.bar.last())
        shot(r, "emoji-suggest.png")
        t.pick(t.bar.size - 1)
        assertEquals("Pizza \uD83C\uDF55 ", r.box.text.toString())
        val prefs = Prefs(ctx)
        prefs.kbEmojiSuggest = false
        val off = wordRig()
        "pizza".forEach { off.board.typist.type(it.toString()) }
        assertFalse(off.board.typist.barEmoji)
        prefs.kbEmojiSuggest = true
    }

    @Test
    fun oneHandedTucksTheKeysToASide() {
        val prefs = Prefs(ctx)
        prefs.kbSplit = "off" // the test screen is wide enough to split by itself
        val full = rig()
        val fullQ = full.board.centreOf(KeyKind.CHAR, "q")!!.first
        val fullP = full.board.centreOf(KeyKind.CHAR, "p")!!.first
        prefs.kbOneHand = "right"
        val r = rig()
        val q = r.board.centreOf(KeyKind.CHAR, "q")!!.first
        val p = r.board.centreOf(KeyKind.CHAR, "p")!!.first
        assertTrue("narrower", p - q < (fullP - fullQ) * 0.9f)
        assertTrue("on the right", q > fullQ)
        assertNotNull(r.board.centreOf(KeyKind.SIDE))
        assertNotNull(r.board.centreOf(KeyKind.FULL))
        tap(r.board, KeyKind.CHAR, "q")
        assertEquals("Q", r.box.text.toString())
        shot(r, "one-hand-right.png")
        tap(r.board, KeyKind.SIDE)
        assertEquals("left", prefs.kbOneHand)
        r.board.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.AT_MOST))
        r.board.layout(0, r.board.top, 1080, r.board.top + r.board.measuredHeight)
        assertTrue(r.board.centreOf(KeyKind.CHAR, "q")!!.first < q)
        tap(r.board, KeyKind.FULL)
        assertEquals("off", prefs.kbOneHand)
        prefs.kbSplit = "auto"
    }

    @Test
    fun theNumberRowCanGo() {
        val rows = KeyLayouts.rows(KeyLayouts.Mode.LETTERS, KeyLayouts.Field.TEXT, globe = true, numbers = false)
        assertFalse(rows.any { r -> r.keys.joinToString("") { it.text } == "1234567890" })
        val q = rows.flatMap { it.keys }.first { it.text == "q" }
        assertEquals('1', q.alts.first())
        assertEquals('0', rows.flatMap { it.keys }.first { it.text == "p" }.alts.first())
        val prefs = Prefs(ctx)
        prefs.kbNumberRow = false
        val r = rig()
        assertEquals(null, r.board.centreOf(KeyKind.CHAR, "1"))
        prefs.kbNumberRow = true
        assertNotNull(rig().board.centreOf(KeyKind.CHAR, "1"))
    }

    @Test
    fun theMicSaysSoWhenThereIsNoVoiceTyping() {
        val r = rig()
        val (sx, sy) = r.board.centreOf(KeyKind.SUGGEST)!!
        val strip = r.board.keysShown()
        assertTrue(strip.isNotEmpty())
        // Fifth of seven cells on the strip, between the gear and the hide button.
        val left = r.board.centreOf(KeyKind.GEAR)!!.first * 2
        val right = r.board.centreOf(KeyKind.HIDE)!!.first * 2 - r.board.width
        val x = left + (right - left) * 4.5f / 7f
        val tm = SystemClock.uptimeMillis()
        r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm, MotionEvent.ACTION_DOWN, x, sy, 0))
        r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm + 30, MotionEvent.ACTION_UP, x, sy, 0))
        idle()
        assertTrue(org.robolectric.shadows.ShadowToast.getTextOfLatestToast()?.toString().orEmpty().contains("voice typing"))
        assertEquals("", r.box.text.toString())
        assertTrue(sx > 0)
    }

    private fun relayout(r: Rig) {
        r.board.requestLayout()
        r.board.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.AT_MOST))
        r.board.layout(0, r.board.top, 1080, r.board.top + r.board.measuredHeight)
    }

    @Test
    fun emojiSearchFindsByName() {
        val names = Emoji.names(ctx)
        assertTrue(names.size > 1000)
        assertEquals("\uD83C\uDF55", Emoji.search(names, "pizza").first())
        assertEquals("\uD83D\uDE02", Emoji.search(names, "lol").first()) // the everyday word's own emoji first
        assertTrue(Emoji.search(names, "red heart").first().startsWith("\u2764"))
        assertTrue(Emoji.search(names, "pizz").any { it.startsWith("\uD83C\uDF55") }) // as you type
        assertTrue(Emoji.search(names, "zzqx").isEmpty())

        val r = rig()
        r.board.typist.mode = KeyLayouts.Mode.EMOJI
        relayout(r)
        tap(r.board, KeyKind.EMOJI_SEARCH)
        assertTrue(r.board.searching)
        relayout(r)
        "dog".forEach { tap(r.board, KeyKind.CHAR, it.toString()) }
        assertEquals("dog", r.board.searchText().lowercase())
        assertEquals("", r.box.text.toString()) // the letters go to the search, not the app
        shot(r, "emoji-search.png")
        tap(r.board, KeyKind.ENTER)
        assertFalse(r.board.searching)
        assertEquals(KeyLayouts.Mode.EMOJI, r.board.typist.mode)
        assertEquals(-1, r.board.emojiTab)
        assertEquals("\uD83D\uDC36", r.board.emojiHits.first())
    }

    @Test
    fun shortcutsExpandOnSpaceAndUndo() {
        val prefs = Prefs(ctx)
        prefs.kbShortcuts = mapOf("omw" to "On my way!", "addr" to "12 Pixel Lane")
        val r = wordRig()
        val t = r.board.typist
        "omw".forEach { t.type(it.toString()) }
        assertTrue(t.bar.toString(), "On my way!" in t.bar) // waiting in the middle
        t.type(" ")
        assertEquals("On my way! ", r.box.text.toString())
        t.delete() // straight after: your short word back
        assertEquals("Omw", r.box.text.toString())
        t.type(" ")
        "addr ".forEach { t.type(it.toString()) }
        assertTrue(r.box.text.toString(), r.box.text.toString().endsWith("12 Pixel Lane "))
        prefs.kbShortcuts = emptyMap()
    }

    @Test
    fun pinnedClipsStayPut() {
        Clips.clear()
        Clips.setPins(emptyList())
        val r = rig()
        Clips.add("my address")
        Clips.add("a code")
        r.board.typist.mode = KeyLayouts.Mode.CLIPS
        relayout(r)
        // Hold the second clip ("my address") to pin it.
        val (cx, cy) = r.board.centreOf(KeyKind.CLIP_LIST)!!
        assertEquals("a code", Clips.all()[0].text)
        val rowH = Pixel.dpi(ctx, 51).toFloat()
        val top = cy - (3.86f * rowH - Pixel.dpi(ctx, 5)) / 2
        val y = top + rowH * 0.95f * 1.5f
        val tm = SystemClock.uptimeMillis()
        r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm, MotionEvent.ACTION_DOWN, cx, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(700))
        r.board.dispatchTouchEvent(MotionEvent.obtain(tm, tm + 700, MotionEvent.ACTION_UP, cx, y, 0))
        assertEquals("", r.box.text.toString()) // held, not pasted
        assertEquals(listOf("my address"), Prefs(ctx).kbPinnedClips)
        assertEquals("my address", Clips.all().first().text)
        shot(r, "clips-pinned.png")
        // Clearing leaves pins; so does a pile of new copies.
        Clips.clear()
        repeat(30) { Clips.add("clip $it") }
        assertEquals("my address", Clips.all().first().text)
        assertEquals(Clips.MAX + 1, Clips.all().size)
        // And they're back after a restart.
        Clips.setPins(emptyList())
        rig()
        assertTrue(Clips.all().any { it.text == "my address" })
        assertTrue(Clips.togglePin(Clips.all().first { it.text == "my address" }))
        assertEquals(emptyList<String>(), Prefs(ctx).kbPinnedClips)
        Clips.add("secret", sensitive = true)
        assertFalse(Clips.togglePin(Clips.all().first { it.text == "secret" }))
        Clips.clear()
        assertTrue(top.isFinite())
    }

    @Test
    fun editingPageMovesSelectsAndCopies() {
        val r = rig()
        r.box.setText("hello world")
        r.box.setSelection(11)
        r.board.typist.mode = KeyLayouts.Mode.EDIT
        relayout(r)
        shot(r, "edit-page.png")
        tap(r.board, KeyKind.EDIT, "left")
        assertEquals(10, r.box.selectionStart)
        tap(r.board, KeyKind.EDIT, "top")
        assertEquals(0, r.box.selectionStart)
        tap(r.board, KeyKind.EDIT, "select")
        assertTrue(r.board.editSelect)
        repeat(5) { tap(r.board, KeyKind.EDIT, "right") }
        assertEquals("hello", r.box.text.substring(r.box.selectionStart, r.box.selectionEnd))
        tap(r.board, KeyKind.EDIT, "copy")
        assertFalse(r.board.editSelect)
        tap(r.board, KeyKind.EDIT, "bottom")
        assertEquals(11, r.box.selectionStart)
        tap(r.board, KeyKind.EDIT, "paste")
        assertEquals("hello worldhello", r.box.text.toString())
        tap(r.board, KeyKind.EDIT, "all")
        assertEquals(0, r.box.selectionStart)
        assertEquals(r.box.text.length, r.box.selectionEnd)
        tap(r.board, KeyKind.BACK) // delete takes the selection
        assertEquals("", r.box.text.toString())
        // Lines: up and down keep the column.
        r.box.setText("abc\ndefgh")
        r.box.setSelection(6)
        tap(r.board, KeyKind.EDIT, "select")
        tap(r.board, KeyKind.EDIT, "up")
        assertEquals(2, r.box.selectionStart)
        assertEquals(6, r.box.selectionEnd)
        tap(r.board, KeyKind.EDIT, "select")
        tap(r.board, KeyKind.SPACE)
        assertEquals(KeyLayouts.Mode.EDIT, r.board.typist.mode) // space doesn't leave the page
        tap(r.board, KeyKind.ABC)
        assertEquals(KeyLayouts.Mode.LETTERS, r.board.typist.mode)
    }

    @Test
    fun followsWhicheverLanguageYouType() {
        val r = wordRig()
        val t = r.board.typist
        t.other = KeyboardWordsTest.spanish
        t.otherLanguage = "Español"
        "hello ".forEach { t.type(it.toString()) }
        assertEquals("English", t.language)
        "gracias ".forEach { t.type(it.toString()) }
        assertEquals("Español", t.language) // only Spanish knows it
        "por la cancion ".forEach { t.type(it.toString()) }
        assertEquals("Hello gracias por la canción ", r.box.text.toString())
        shot(r, "spanish.png")
        "the ".forEach { t.type(it.toString()) }
        assertEquals("English", t.language) // and back
        // A Spanish slip English can't place: fixed, in Spanish.
        "muchas grasias ".forEach { t.type(it.toString()) }
        assertTrue(r.box.text.toString(), r.box.text.toString().endsWith("muchas gracias "))
    }

    @Test
    fun fastTypingBuzzesLighter() {
        val coin = Haptics.style("coin")!!
        val light = Haptics.light(coin)
        assertEquals(1, light.timings.size)
        assertTrue(light.timings[0] <= 10L)
        assertTrue(light.strengths[0] < coin.strengths.max())
        val r = rig()
        tap(r.board, KeyKind.CHAR, "a")
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        tap(r.board, KeyKind.CHAR, "b") // half a second later: a full buzz
        assertFalse(r.board.lastBuzzLight)
        tap(r.board, KeyKind.CHAR, "c") // straight after: a light one
        assertTrue(r.board.lastBuzzLight)
        val prefs = Prefs(ctx)
        prefs.kbSoftFast = false
        val off = rig()
        tap(off.board, KeyKind.CHAR, "a"); tap(off.board, KeyKind.CHAR, "b")
        assertFalse(off.board.lastBuzzLight)
        prefs.kbSoftFast = true
    }

    @Test
    fun passwordManagersAndTerminalsGetAPlainerKeyboard() {
        assertEquals(KeyLayouts.App.PRIVATE, KeyLayouts.appKind("com.x8bit.bitwarden"))
        assertEquals(KeyLayouts.App.CODE, KeyLayouts.appKind("com.termux"))
        assertEquals(KeyLayouts.App.NORMAL, KeyLayouts.appKind("com.whatsapp"))
        val words = wordRig().board.typist.words
        fun inApp(pkg: String): Rig {
            val r = rig()
            r.info.packageName = pkg
            r.board.start(r.info, offerGlobe = true)
            r.board.typist.words = words
            return r
        }
        val vault = inApp("com.x8bit.bitwarden")
        assertTrue(vault.board.typist.incognito)
        assertFalse(vault.board.typist.wordHelp)
        "teh ".forEach { vault.board.typist.type(it.toString()) }
        assertEquals("Teh ", vault.box.text.toString()) // nothing changed, nothing learned
        val term = inApp("com.termux")
        "teh. ls  ".forEach { term.board.typist.type(it.toString()) }
        assertEquals("teh. ls  ", term.box.text.toString()) // no capitals, no fixes, no double-space full stop
        val prefs = Prefs(ctx)
        prefs.kbSmartApps = false
        val plain = inApp("com.termux")
        "teh ".forEach { plain.board.typist.type(it.toString()) }
        assertEquals("The ", plain.box.text.toString())
        prefs.kbSmartApps = true
    }

    @Test
    fun floatingKeyboardDragsAndGoesBack() {
        val prefs = Prefs(ctx)
        prefs.kbOneHand = "float"
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val box = EditText(activity)
        var ic: InputConnection? = null
        var moved = 0f to 0f
        var lifted = false
        var shapes = 0
        lateinit var frame: FloatFrame
        val host = object : KeyHost {
            override fun connection() = ic
            override fun moveFloat(dx: Float, dy: Float, done: Boolean) {
                moved = moved.first + dx to moved.second + dy
                if (done) lifted = true
                frame.move(dx, dy, done)
            }
            override fun shapeChanged() { shapes++; frame.floating = frame.board.floating }
        }
        val board = KeyboardView(activity, host)
        frame = FloatFrame(activity, board)
        val root = FrameLayout(activity)
        root.addView(box, FrameLayout.LayoutParams(-1, -2))
        root.addView(frame, FrameLayout.LayoutParams(-1, -1))
        activity.setContentView(root)
        val ei = info(InputType.TYPE_CLASS_TEXT)
        ic = box.onCreateInputConnection(ei)
        board.start(ei, offerGlobe = true)
        frame.floating = board.floating
        fun lay() {
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1080, 2200)
        }
        lay()
        idle()
        assertTrue(board.floating)
        assertTrue("narrower than the screen", board.width < 1080)
        assertTrue(board.top > 0 && board.bottom < 2200)
        assertNotNull(board.centreOf(KeyKind.GRIP))
        assertFalse(board.splitNow())
        // Typing still works.
        tap(board, KeyKind.CHAR, "h")
        assertEquals("h", box.text.toString().lowercase())
        // Drag the bar up and left.
        val (gx, gy) = board.centreOf(KeyKind.GRIP)!!
        val top0 = board.top
        val tm = SystemClock.uptimeMillis()
        board.dispatchTouchEvent(MotionEvent.obtain(tm, tm, MotionEvent.ACTION_DOWN, gx, gy, 0))
        val mv = MotionEvent.obtain(tm, tm + 20, MotionEvent.ACTION_MOVE, gx, gy, 0)
        board.dispatchTouchEvent(mv)
        val mv2 = MotionEvent.obtain(tm, tm + 40, MotionEvent.ACTION_MOVE, gx - 100, gy - 300, 0)
        board.dispatchTouchEvent(mv2)
        board.dispatchTouchEvent(MotionEvent.obtain(tm, tm + 60, MotionEvent.ACTION_UP, gx - 100, gy - 300, 0))
        assertTrue(lifted)
        assertEquals(-300f, moved.second, 1f)
        lay()
        assertTrue("moved up: ${board.top} < $top0", board.top < top0)
        assertTrue(prefs.kbFloatY < 0.6f) // remembered
        val shotFile = System.getenv("SHOT_DIR")
        if (shotFile != null) {
            val bmp = Bitmap.createBitmap(1080, 2200, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            java.io.File(shotFile).mkdirs()
            java.io.File(shotFile, "floating.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // [ ] goes back to full width.
        tap(board, KeyKind.FULL)
        assertEquals("off", prefs.kbOneHand)
        assertFalse(frame.floating)
        assertTrue(shapes > 0)
        lay()
        assertEquals(1080, board.width)
        assertEquals(null, board.centreOf(KeyKind.GRIP))
        prefs.kbFloatX = 0.5f
        prefs.kbFloatY = 0.6f
    }

    /** How long one key press takes, start to finish, with both languages and a full learned list. */
    @Test
    fun keyPressesStayQuick() {
        val r = wordRig()
        val w = r.board.typist.words!!
        r.board.typist.other = KeyboardWordsTest.spanish.also { it.shareLearning(w) }
        r.board.typist.otherLanguage = "Español"
        // A heavy user: thousands of learned pairs and phrases.
        for (i in 0 until 3000) w.learnPair("word$i", "next${i % 50}")
        val text = "hello there i am on my way to the store and i will be there soon "
        fun keyFor(c: Char) = if (c == ' ') KeyKind.SPACE to null else KeyKind.CHAR to c.toString()
        val times = ArrayList<Long>()
        val draws = ArrayList<Long>()
        val bmp = android.graphics.Bitmap.createBitmap(r.board.width.coerceAtLeast(1), r.board.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        repeat(4) { round ->
            for (c in text) {
                val (kind, t) = keyFor(c)
                val t0 = System.nanoTime()
                tap(r.board, kind, t)
                val t1 = System.nanoTime()
                r.board.draw(canvas)
                val t2 = System.nanoTime()
                if (round > 0) { times += (t1 - t0) / 1000; draws += (t2 - t1) / 1000 }
            }
        }
        times.sort(); draws.sort()
        val report = "tap p50=${times[times.size / 2]}us p95=${times[times.size * 95 / 100]}us max=${times.last()}us; " +
            "draw p50=${draws[draws.size / 2]}us p95=${draws[draws.size * 95 / 100]}us max=${draws.last()}us"
        System.getenv("SHOT_DIR")?.let { File(it, "keytiming.txt").writeText(report) }
        // On a desktop JVM, with the test's text box doing more work than a real app's. Before the
        // suggestion fix this was over 100 ms; well under 20 ms keeps a phone inside a frame or two.
        assertTrue(report, times[times.size * 95 / 100] < 20_000)
    }
}
