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
    fun layoutIsTheFamiliarOneWithNumbersOnTop() {
        val rows = KeyLayouts.rows(KeyLayouts.Mode.LETTERS, KeyLayouts.Field.TEXT, globe = true)
        assertEquals("1234567890", rows[1].keys.joinToString("") { it.text })
        assertEquals("qwertyuiop", rows[2].keys.joinToString("") { it.text })
        assertEquals("asdfghjkl", rows[3].keys.joinToString("") { it.text })
        assertEquals(KeyKind.SHIFT, rows[4].keys.first().kind)
        assertEquals(KeyKind.BACK, rows[4].keys.last().kind)
        assertEquals(listOf(KeyKind.SYM, KeyKind.CHAR, KeyKind.GLOBE, KeyKind.SPACE, KeyKind.CHAR, KeyKind.ENTER), rows[5].keys.map { it.kind })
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
        assertEquals(4, KeyboardLooks.ALL.size)
        val prefs = Prefs(ctx)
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
    }
}
