package com.hootywhooo86.bitlauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.inputmethodservice.InputMethodService
import android.inputmethodservice.InputMethodService.Insets
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.PopupWindow
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

// ======================================================================= layouts

/** What a key does. */
enum class KeyKind { CHAR, SHIFT, BACK, SYM, SYM2, ABC, SPACE, ENTER, GLOBE, GEAR, HIDE, SUGGEST, EMOJI, EMOJI_GRID, EMOJI_TAB, CLIP_LIST, CLEAR, GIF_GRID, GIF_SEARCH, SIDE, FULL, EMOJI_SEARCH, EDIT, GRIP, NONE }

/** One key: what it types, how wide it is (in key widths), and what holding it offers. */
class Key(val kind: KeyKind, val text: String = "", val w: Float = 1f, val alts: String = "") {
    /** Toolbar keys and spacers have no key cap. */
    val bare get() = kind == KeyKind.GEAR || kind == KeyKind.HIDE || kind == KeyKind.SUGGEST || kind == KeyKind.NONE ||
        kind == KeyKind.EMOJI_GRID || kind == KeyKind.EMOJI_TAB || kind == KeyKind.CLIP_LIST || kind == KeyKind.GIF_GRID ||
        kind == KeyKind.SIDE || kind == KeyKind.FULL || kind == KeyKind.GRIP
}

/** A row of keys; [inset] is empty room at each end, in key widths, and [h] its height in rows. */
/** [splitAt]: when the keys split, the first this-many go on the left half and the rest on the right. */
class KeyRow(val keys: List<Key>, val h: Float = 1f, val inset: Float = 0f, val splitAt: Int = 0)

object KeyLayouts {
    enum class Field { TEXT, EMAIL, URL, NUMBER, PHONE }
    enum class Mode { LETTERS, SYMBOLS, SYMBOLS2, NUMBERS, EMOJI, CLIPS, GIFS, EDIT }

    /** What sort of box is being typed into, from what the app says about it. */
    fun field(info: EditorInfo?): Field {
        val t = info?.inputType ?: return Field.TEXT
        return when (t and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_DATETIME -> Field.NUMBER
            InputType.TYPE_CLASS_PHONE -> Field.PHONE
            else -> when (t and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> Field.EMAIL
                InputType.TYPE_TEXT_VARIATION_URI -> Field.URL
                else -> Field.TEXT
            }
        }
    }

    /** Passwords: no key pop-ups and no click sounds, so nothing hints at what's typed. */
    fun password(info: EditorInfo?): Boolean {
        val t = info?.inputType ?: return false
        val v = t and InputType.TYPE_MASK_VARIATION
        return when (t and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> v == InputType.TYPE_TEXT_VARIATION_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> v == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /** Apps that want a plainer keyboard. */
    enum class App { NORMAL, PRIVATE, CODE }

    /** Password managers and authenticators: nothing learned, no suggestions, no pop-ups or clicks. */
    private val PRIVATE_APPS = setOf(
        "com.x8bit.bitwarden", "com.bitwarden.authenticator", "com.agilebits.onepassword", "com.lastpass.lpandroid",
        "com.dashlane", "keepass2android.keepass2android", "keepass2android.keepass2android_nonet",
        "com.kunzisoft.keepass.free", "com.kunzisoft.keepass.libre", "proton.android.pass",
        "com.callpod.android_apps.keeper", "io.enpass.app", "com.nordpass.android.app.password.manager",
        "com.google.android.apps.authenticator2", "com.authy.authy", "com.azure.authenticator",
        "com.duosecurity.duomobile", "com.beemdevelopment.aegis", "org.fedorahosted.freeotp",
    )

    /** Terminals and code editors: no autocorrect, no automatic capitals, no double-space full stop. */
    private val CODE_APPS = setOf(
        "com.termux", "com.server.auditor.ssh.client", "org.connectbot", "com.sonelli.juicessh",
        "jackpal.androidterm", "com.foxdebug.acode", "com.foxdebug.acodefree", "com.rhmsoft.code",
        "ru.iiec.pydroid3", "com.spck.mobile", "io.github.rosemoe.sora", "com.rhmsoft.edit",
    )

    fun appKind(pkg: String?): App = when (pkg) {
        null -> App.NORMAL
        in PRIVATE_APPS -> App.PRIVATE
        in CODE_APPS -> App.CODE
        else -> App.NORMAL
    }

    enum class Enter { NEWLINE, SEARCH, SEND, GO, NEXT, DONE }

    /** What the Enter key does here, which decides its picture. */
    fun enter(info: EditorInfo?): Enter {
        val o = info?.imeOptions ?: return Enter.NEWLINE
        if (o and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return Enter.NEWLINE
        return when (o and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> Enter.SEARCH
            EditorInfo.IME_ACTION_SEND -> Enter.SEND
            EditorInfo.IME_ACTION_GO -> Enter.GO
            EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_PREVIOUS -> Enter.NEXT
            EditorInfo.IME_ACTION_DONE -> Enter.DONE
            else -> Enter.NEWLINE
        }
    }

    private val ACCENTS = mapOf(
        'a' to "àáâäãåæ", 'e' to "èéêëē", 'i' to "ìíîï", 'o' to "òóôöõøœ", 'u' to "ùúûü",
        'n' to "ñ", 'c' to "ç", 's' to "ß", 'y' to "ýÿ",
        '1' to "¹½⅓¼", '2' to "²⅔", '3' to "³¾", '0' to "°∅",
    )

    private fun chars(s: String) = s.map { Key(KeyKind.CHAR, it.toString(), alts = ACCENTS[it] ?: "") }

    /** Without the number row, holding a top-row letter offers its digit first. */
    private val DIGIT_OF = "qwertyuiop".mapIndexed { i, c -> c to "1234567890"[i] }.toMap()
    private fun topChars(s: String, numbers: Boolean) =
        if (numbers) chars(s) else s.map { Key(KeyKind.CHAR, it.toString(), alts = (DIGIT_OF[it]?.toString() ?: "") + (ACCENTS[it] ?: "")) }

    private val toolbar = KeyRow(listOf(Key(KeyKind.GEAR), Key(KeyKind.SUGGEST, w = 8f), Key(KeyKind.HIDE)), h = 0.72f)
    private val digits = KeyRow(chars("1234567890"), h = 0.86f)

    private fun bottom(field: Field, first: Key, globe: Boolean): KeyRow {
        val comma = when (field) {
            Field.EMAIL -> Key(KeyKind.CHAR, "@")
            Field.URL -> Key(KeyKind.CHAR, "/")
            else -> Key(KeyKind.CHAR, ",")
        }
        // With the switch-keyboard key too, the ends slim down so space stays wide.
        val end = if (globe) 1.25f else 1.5f
        val keys = mutableListOf(Key(first.kind, first.text, w = end), comma, Key(KeyKind.EMOJI))
        if (globe) keys += Key(KeyKind.GLOBE)
        keys += Key(KeyKind.SPACE, " ", w = if (globe) 3.5f else 4f)
        keys += Key(KeyKind.CHAR, ".", alts = if (field == Field.URL || field == Field.EMAIL) "-_:?!" else "?!'\"-:;@")
        keys += Key(KeyKind.ENTER, w = end)
        return KeyRow(keys)
    }

    /**
     * The letters split like Gboard's on a Fold: five keys a side, with G and V on both halves so
     * either thumb reaches them.
     */
    private fun lettersSplit(field: Field, globe: Boolean, numbers: Boolean) = listOfNotNull(
        toolbar,
        if (numbers) KeyRow(chars("1234567890"), h = 0.86f, splitAt = 5) else null,
        KeyRow(topChars("qwertyuiop", numbers), splitAt = 5),
        KeyRow(chars("asdfgghjkl"), splitAt = 5),
        KeyRow(listOf(Key(KeyKind.SHIFT, w = 1.5f)) + chars("zxcvvbnm") + Key(KeyKind.BACK, w = 1.5f), splitAt = 5),
        bottom(field, Key(KeyKind.SYM, "?123", w = 1.5f), globe),
    )

    /** Every row for a mode, top to bottom. [globe] adds the switch-keyboard key; [repeat] the split letters with G and V twice. */
    fun rows(mode: Mode, field: Field, globe: Boolean, repeat: Boolean = false, numbers: Boolean = true): List<KeyRow> = when (mode) {
        Mode.LETTERS -> if (repeat) lettersSplit(field, globe, numbers) else listOfNotNull(
            toolbar, if (numbers) digits else null,
            KeyRow(topChars("qwertyuiop", numbers)),
            KeyRow(chars("asdfghjkl"), inset = 0.5f),
            KeyRow(listOf(Key(KeyKind.SHIFT, w = 1.5f)) + chars("zxcvbnm") + Key(KeyKind.BACK, w = 1.5f)),
            bottom(field, Key(KeyKind.SYM, "?123", w = 1.5f), globe),
        )
        Mode.SYMBOLS -> listOf(
            toolbar, digits,
            KeyRow(chars("@#\$_&-+()/")),
            KeyRow(chars("%^~|*\"':;!")),
            KeyRow(listOf(Key(KeyKind.SYM2, "=\\<", w = 1.5f)) + chars("<>[]{}?") + Key(KeyKind.BACK, w = 1.5f)),
            bottom(field, Key(KeyKind.ABC, "ABC", w = 1.5f), globe),
        )
        Mode.SYMBOLS2 -> listOf(
            toolbar, digits,
            KeyRow(chars("`•√π÷×¶∆§°")),
            KeyRow(chars("£¢€¥=\\©®™✓")),
            KeyRow(listOf(Key(KeyKind.SYM, "?123", w = 1.5f)) + chars("«»‹›…¿¡") + Key(KeyKind.BACK, w = 1.5f)),
            bottom(field, Key(KeyKind.ABC, "ABC", w = 1.5f), globe),
        )
        // The emoji and clipboard pages are as tall as the letters, so nothing jumps.
        Mode.EMOJI -> listOf(
            toolbar,
            KeyRow(listOf(Key(KeyKind.EMOJI_GRID, w = 10f)), h = 3.86f),
            KeyRow(listOf(Key(KeyKind.ABC, "ABC"), Key(KeyKind.EMOJI_SEARCH)) +
                Emoji.CATEGORIES.indices.map { Key(KeyKind.EMOJI_TAB, it.toString(), w = 7f / Emoji.CATEGORIES.size) } + Key(KeyKind.BACK)),
        )
        Mode.CLIPS -> listOf(
            toolbar,
            KeyRow(listOf(Key(KeyKind.CLIP_LIST, w = 10f)), h = 3.86f),
            KeyRow(listOf(Key(KeyKind.ABC, "ABC", w = 1.5f), Key(KeyKind.CLEAR, "CLEAR ALL", w = 7f), Key(KeyKind.BACK, w = 1.5f))),
        )
        Mode.GIFS -> listOf(
            toolbar,
            KeyRow(listOf(Key(KeyKind.GIF_GRID, w = 10f)), h = 3.86f),
            KeyRow(listOf(Key(KeyKind.ABC, "ABC", w = 1.5f), Key(KeyKind.GIF_SEARCH, "Search GIFs", w = 7f), Key(KeyKind.BACK, w = 1.5f))),
        )
        // Moving round the text: arrows, select, and copy and paste, for fixing long messages.
        Mode.EDIT -> {
            fun e(id: String, label: String, w: Float = 2.5f) = Key(KeyKind.EDIT, id, w = w, alts = label)
            val h = 4.86f / 5
            listOf(
                toolbar,
                KeyRow(listOf(e("home", "LINE START"), e("up", "", 5f), e("end", "LINE END")), h = h),
                KeyRow(listOf(e("left", ""), e("select", "SELECT", 5f), e("right", "")), h = h),
                KeyRow(listOf(e("top", "TOP"), e("down", "", 5f), e("bottom", "BOTTOM")), h = h),
                KeyRow(listOf(e("all", "ALL"), e("copy", "COPY"), e("cut", "CUT"), e("paste", "PASTE")), h = h),
                KeyRow(listOf(Key(KeyKind.ABC, "ABC", w = 2.5f), Key(KeyKind.SPACE, " ", w = 5f), Key(KeyKind.BACK, w = 2.5f)), h = h),
            )
        }
        Mode.NUMBERS -> {
            fun k(s: String, alts: String = "") = Key(KeyKind.CHAR, s, w = 2.5f, alts = alts)
            val phone = field == Field.PHONE
            listOf(
                toolbar,
                KeyRow(listOf(k("1"), k("2"), k("3"), k("-", "+()"))),
                KeyRow(listOf(k("4"), k("5"), k("6"), Key(KeyKind.SPACE, " ", w = 2.5f))),
                KeyRow(listOf(k("7"), k("8"), k("9"), Key(KeyKind.BACK, w = 2.5f))),
                KeyRow(listOf(if (phone) k("*", "(/") else k(","), k("0", if (phone) "+" else ""), if (phone) k("#", ");") else k("."), Key(KeyKind.ENTER, w = 2.5f))),
            )
        }
    }

    // Sprites for keys that show a picture, top row first.
    val SHIFT = arrayOf("....#....", "...#.#...", "..#...#..", ".#.....#.", "####.####", "...#.#...", "...#.#...", "...###...")
    val SHIFT_ON = arrayOf("....#....", "...###...", "..#####..", ".#######.", "#########", "...###...", "...###...", "...###...")
    val SHIFT_LOCK = SHIFT_ON + arrayOf(".........", "..#####..")
    val BACK = arrayOf("...########", "..#.......#", ".#..#...#.#", "#....#.#..#", "#.....#...#", "#....#.#..#", ".#..#...#.#", "..#.......#", "...########")
    val NEWLINE = arrayOf(".........#.", ".........#.", "...#.....#.", "..##.....#.", ".#########.", "..##.......", "...#.......")
    val SEARCH = arrayOf("..####...", ".#....#..", "#......#.", "#......#.", "#......#.", ".#....#..", "..#####..", "......##.", ".......##")
    val SEND = arrayOf("#........", "###......", "#####....", "#######..", "#########", "#######..", "#####....", "###......", "#........")
    val DONE = arrayOf("........#", ".......##", "......##.", "#....##..", "##..##...", ".####....", "..##.....")
    val NEXT = arrayOf(".....#...", ".....##..", "########.", "#########", "########.", ".....##..", ".....#...")
    val GLOBE = arrayOf("..#####..", ".#.#.#.#.", "#..#.#..#", "#########", "#..#.#..#", "#########", "#..#.#..#", ".#.#.#.#.", "..#####..")
    val GEAR = arrayOf("...#.#...", ".#.###.#.", "..#####..", "###...###", ".##...##.", "###...###", "..#####..", ".#.###.#.", "...#.#...")
    val GIF = arrayOf(".###.###.####", "#.....#..#...", "#.##..#..###.", "#..#..#..#...", ".###.###.#...")
    val CLOCK = arrayOf("..#####..", ".#..#..#.", "#...#...#", "#...#...#", "#...###.#", "#.......#", "#.......#", ".#.....#.", "..#####..")
    val SMILE = arrayOf("..#####..", ".#.....#.", "#..#.#..#", "#.......#", "#.#...#.#", "#..###..#", ".#.....#.", "..#####..")
    val ARROW_LEFT = arrayOf("...#", "..##", ".###", "####", ".###", "..##", "...#")
    val ARROW_RIGHT = arrayOf("#...", "##..", "###.", "####", "###.", "##..", "#...")
    val ARROW_UP = arrayOf("...#...", "..###..", ".#####.", "#######")
    val ARROW_DOWN = arrayOf("#######", ".#####.", "..###..", "...#...")
    val EDIT = arrayOf("...###...", "....#....", "....#....", "....#....", "....#....", "....#....", "....#....", "....#....", "...###...")
    val PIN = arrayOf(".#####.", ".#####.", "..###..", "#######", "...#...", "...#...", "...#...")
    val MIC = arrayOf("...###...", "..#####..", "..#####..", "..#####..", "#.#####.#", "#..###..#", ".#.....#.", "..#####..", "....#....")
    val CLIPBOARD = arrayOf("..##.##..", "####.####", "#.......#", "#.#####.#", "#.......#", "#.####..#", "#.......#", "#.#####.#", "#########")
    val HIDE = arrayOf("#.......#", "##.....##", ".##...##.", "..##.##..", "...###...", "....#....")
}

// ======================================================================= looks

object KeyboardLooks {
    class Palette(
        val bg: Int, val key: Int, val text: Int, val special: Int, val specialText: Int,
        val enter: Int, val enterText: Int, val shadow: Int, val border: Int = 0, val bevel: Int = 0,
    )

    data class Look(val key: String, val name: String, val about: String)

    val ALL = listOf(
        Look("classic", "Classic", "Like the keyboard you know, drawn in pixels, in your theme's colours."),
        Look("cartridge", "Cartridge", "Light grey plastic keys with a shine on top and a maroon Enter."),
        Look("lcd", "Pocket LCD", "Two-tone green, like an old handheld's screen."),
        Look("arcade", "Arcade", "Black panel, every key outlined and glowing in your accent."),
        Look("terminal", "Terminal", "Green phosphor on black, like an old computer screen."),
        Look("paper", "Paper", "Cream paper keys outlined in ink, like a sketch of a keyboard."),
        Look("candy", "Candy", "Pastel pink keys with a sky-blue Enter."),
        Look("ember", "Ember", "Glowing orange on charcoal, warm for night typing."),
        Look("wood", "Wooden", "Warm wooden keys with a lit top edge, like the wooden shelf dock."),
        Look("glass", "Glass", "Dark see-through panes with a bright rim, like the glass shelf dock."),
        Look("rail", "Railway", "Sleeper-brown keys on grey ballast, steel letters and a signal-red Enter."),
        Look("dock", "Match my dock", "Follows your dock style. Wooden, glass, railway and cartridge docks get their keyboard; the others get Classic."),
        Look("custom", "Your colours", "Pick the background, keys, letters, special keys and Enter yourself."),
    )

    /** The look to draw for the chosen [key]: "Match my dock" turns into the dock's own look. */
    fun resolve(key: String, dockStyle: String): String =
        if (key != "dock") key else when (dockStyle) {
            "wood", "glass", "rail", "cartridge" -> dockStyle
            else -> "classic"
        }

    /** The parts of the keyboard you can colour, in the order they're saved. */
    val PARTS = listOf("Background", "Keys", "Letters", "Special keys", "Enter and swipe trail")

    /** Starting colours for "Your colours": the Classic look in your theme. */
    fun defaults(accent: Int): IntArray = palette("classic", accent).let { intArrayOf(it.bg, it.key, it.text, it.special, it.enter) }

    fun look(key: String) = ALL.firstOrNull { it.key == key } ?: ALL[0]

    private fun onColour(c: Int) =
        if ((0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f > 0.55f) 0xFF15151C.toInt() else 0xFFF4F1FF.toInt()

    fun palette(key: String, accent: Int, custom: IntArray? = null): Palette = when (key) {
        "custom" -> (custom?.takeIf { it.size == 5 } ?: defaults(accent)).let { c ->
            Palette(c[0], c[1], c[2], c[3], c[2], c[4], onColour(c[4]), blend(c[0], 0xFF000000.toInt(), 0.45f))
        }
        "cartridge" -> Palette(0xFF8A8796.toInt(), 0xFFD8D6DE.toInt(), 0xFF2A2833.toInt(), 0xFF5C5A68.toInt(), 0xFFEDEBF2.toInt(),
            0xFFA4304E.toInt(), 0xFFFFFFFF.toInt(), 0xFF4A4856.toInt(), bevel = 0x8CFFFFFF.toInt())
        "lcd" -> Palette(0xFFB6C795.toInt(), 0xFFA3B583.toInt(), 0xFF26331C.toInt(), 0xFF8C9C6E.toInt(), 0xFF26331C.toInt(),
            0xFF26331C.toInt(), 0xFFB6C795.toInt(), 0xFF7A8A5E.toInt())
        "terminal" -> Palette(0xFF020A04.toInt(), 0xFF06160B.toInt(), 0xFF4DFF7A.toInt(), 0xFF041009.toInt(), 0xFF2FB052.toInt(),
            0xFF4DFF7A.toInt(), 0xFF02140A.toInt(), 0xFF000000.toInt(), border = 0xFF1F7A3A.toInt())
        "paper" -> Palette(0xFFEDE6D6.toInt(), 0xFFFBF8F0.toInt(), 0xFF22201C.toInt(), 0xFFDDD4C0.toInt(), 0xFF22201C.toInt(),
            0xFF22201C.toInt(), 0xFFFBF8F0.toInt(), 0xFFC4BAA4.toInt(), border = 0xFF22201C.toInt())
        "candy" -> Palette(0xFFFFD6E8.toInt(), 0xFFFFF4FA.toInt(), 0xFF7A2E5C.toInt(), 0xFFFFB3D4.toInt(), 0xFF7A2E5C.toInt(),
            0xFF5BC0E6.toInt(), 0xFFFFFFFF.toInt(), 0xFFE59CBF.toInt(), bevel = 0xB0FFFFFF.toInt())
        "ember" -> Palette(0xFF160906.toInt(), 0xFF2E1410.toInt(), 0xFFFFC07A.toInt(), 0xFF22100C.toInt(), 0xFFE08A4A.toInt(),
            0xFFFF6A2A.toInt(), 0xFF160906.toInt(), 0xFF000000.toInt(), bevel = 0x40FF9A5A.toInt())
        "wood" -> Palette(0xFF4A2E18.toInt(), 0xFF8A5A33.toInt(), 0xFFFBEBD0.toInt(), 0xFF6B4426.toInt(), 0xFFF0D9B5.toInt(),
            0xFFE8B84A.toInt(), 0xFF3A2410.toInt(), 0xFF2A1A0C.toInt(), bevel = 0x66FFE2B8)
        "glass" -> Palette(0xFF101826.toInt(), 0xFF1E2A3C.toInt(), 0xFFE6F0FF.toInt(), 0xFF172234.toInt(), 0xFFAFC4E0.toInt(),
            accent, onColour(accent), 0xFF060A12.toInt(), border = 0x80C8DCFF.toInt(), bevel = 0x40FFFFFF)
        "rail" -> Palette(0xFF3A3632.toInt(), 0xFF5E3B20.toInt(), 0xFFDCDAD4.toInt(), 0xFF4A3018.toInt(), 0xFFB4B2AC.toInt(),
            0xFFC0392B.toInt(), 0xFFFFFFFF.toInt(), 0xFF1E1C1A.toInt(), border = 0xFF8C8C94.toInt())
        "arcade" -> Palette(0xFF06060C.toInt(), 0xFF12121E.toInt(), accent, 0xFF0C0C16.toInt(), 0xFFB8B8D0.toInt(),
            accent, onColour(accent), 0xFF000000.toInt(), border = accent)
        else -> Palette(Pixel.BG, Pixel.PANEL, Pixel.INK, blend(Pixel.PANEL, Pixel.BG, 0.55f), Pixel.INK,
            accent, onColour(accent), withAlpha(Pixel.SHADOW, 200))
    }
}

// ======================================================================= sounds

/** Chiptune key clicks, made in code when first needed: four tiny square-wave blips. */
object KeyClicks {
    enum class Kind { KEY, SPACE, BACK, ENTER }

    private const val RATE = 22050
    private var tracks: Map<Kind, AudioTrack>? = null

    /** A 25% duty square wave through each (frequency, milliseconds) in turn, fading fast. */
    fun blip(parts: List<Pair<Float, Int>>, volume: Float = 0.5f): ShortArray {
        val total = parts.sumOf { it.second } * RATE / 1000
        val out = ShortArray(total)
        var i = 0
        var phase = 0f
        for ((freq, ms) in parts) {
            val n = ms * RATE / 1000
            for (j in 0 until n) {
                phase = (phase + freq / RATE) % 1f
                val attack = (i / (RATE * 0.001f)).coerceAtMost(1f)
                val env = attack * exp(-3.2f * i / total.toFloat())
                out[i] = ((if (phase < 0.25f) 1f else -1f) * env * volume * Short.MAX_VALUE).toInt().toShort()
                i++
            }
        }
        return out
    }

    private fun build(): Map<Kind, AudioTrack> {
        val sounds = mapOf(
            Kind.KEY to blip(listOf(1568f to 14)),
            Kind.SPACE to blip(listOf(784f to 22)),
            Kind.BACK to blip(listOf(1046f to 10, 698f to 12)),
            Kind.ENTER to blip(listOf(988f to 28, 1319f to 44)),
        )
        return sounds.mapValues { (_, pcm) ->
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build().apply { write(pcm, 0, pcm.size) }
        }
    }

    fun play(kind: Kind) {
        try {
            val t = (tracks ?: build().also { tracks = it })[kind] ?: return
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
            t.reloadStaticData()
            t.play()
        } catch (e: Exception) {
            // No audio right now: typing carries on silently.
        }
    }

    fun release() {
        tracks?.values?.forEach { try { it.release() } catch (e: Exception) {} }
        tracks = null
    }
}

// ======================================================================= typing

/** What the keyboard needs from whoever hosts it: the box being typed in, and a few phone actions. */
interface KeyHost {
    fun connection(): InputConnection?
    fun nextKeyboard() {}
    fun pickKeyboard() {}
    fun openSettings() {}
    fun hide() {}
    /** Hand over to the phone's voice typing. False if there isn't one turned on. */
    fun voice(): Boolean = false
    /** The floating keyboard was dragged by [dx], [dy] pixels; [done] once the finger lifts. */
    fun moveFloat(dx: Float, dy: Float, done: Boolean) {}
    /** Floating was switched on or off: the window changes shape. */
    fun shapeChanged() {}
}

/** The typing rules, separate from the drawing so they can be tested on a plain text box. */
class Typist(private val host: KeyHost) {
    enum class Shift { OFF, ONCE, LOCK }

    var editor: EditorInfo = EditorInfo()
    var shift = Shift.OFF
    var mode = KeyLayouts.Mode.LETTERS
    var autoCap = true
    var doubleSpace = true
    private var lastShiftTap = 0L
    private var lastSpace = 0L

    // Words: suggestions, autocorrect and swiping. All off until the word list has loaded.
    var words: WordList? = null
    /** A second language typed alongside: the keyboard follows whichever one your words are in. */
    var other: WordList? = null
    /** The language [words] is in, and [other]'s, as their own names. */
    var language = "English"
    var otherLanguage = ""

    private fun switchLanguage() {
        val w = words
        words = other
        other = w
        val n = language
        language = otherLanguage
        otherLanguage = n
    }

    /** Only the other language knows [typed]: that's the language you're typing now. */
    private fun follow(typed: String) {
        val o = other ?: return
        val w = words ?: return
        if (typed.length >= 2 && !w.known(typed) && o.known(typed)) switchLanguage()
    }

    /**
     * The fix for [typed], in whichever language fits. A slip that only the other language can
     * make sense of ("grasias") switches to it. With [peek], looks without switching.
     */
    private fun fixFor(typed: String, prev: String?, peek: Boolean): String? {
        val w = words ?: return null
        val o = other
        if (o != null && !w.known(typed) && o.known(typed)) {
            if (peek) return null
            switchLanguage()
            return words?.autocorrect(typed, prev)
        }
        val fix = w.autocorrect(typed, prev)
        if (fix == null && o != null && !w.known(typed)) {
            val alt = o.autocorrect(typed, null) ?: return null
            if (!peek) switchLanguage()
            return alt
        }
        return fix
    }

    private fun knownAny(typed: String) = words?.known(typed) == true || other?.known(typed) == true
    var suggest = true
    var correct = true
    var learn = true
    var predict = true
    /** After a correction, the strip offers what you typed, one tap to put it back. */
    var undoChip = true
    /** Offer an emoji for everyday words ("pizza" -> 🍕) in the strip's right-hand cell. */
    var emojiSuggest = true
    /** Text shortcuts, by the lower case of what you type: "omw" -> "On my way!". */
    var shortcuts: Map<String, String> = emptyMap()

    /** What [typed] expands to, capitalised to match when it starts a sentence. */
    private fun shortcutFor(typed: String): String? {
        val s = shortcuts[typed.lowercase()] ?: return null
        return if (typed[0].isUpperCase() && s[0].isLowerCase()) s.replaceFirstChar { it.uppercase() } else s
    }
    /** True while the strip has something better to show between words (a fresh copy to paste). */
    var stripBusy: () -> Boolean = { false }
    /** The word just finished, for learning which words you put together. Null after punctuation. */
    private var lastWord: String? = null
    /** Set when a new pair was learned and not yet saved. */
    var pairsChanged = false
    /** Called with each word you taught it, so it can be saved. */
    var onLearned: (() -> Unit)? = null

    /** The word being typed, shown underlined in the box until it's finished. */
    val word = StringBuilder()
    /** A swiped word waits for a space until you type or swipe the next one. */
    var phantomSpace = false
    /** A space we added after a picked word; punctuation pulls it back. */
    private var smartSpace = false
    /** The last autocorrection (what you typed, what it became, and what ended it), for undo. */
    private var undo: Triple<String, String, String>? = null
    private var swipeAlts: List<String> = emptyList()

    /** The suggestion strip: up to three words, best in the middle. */
    var bar: List<String> = emptyList()
        private set
    /** Which word in [bar] a space would put in, and whether that's a correction. */
    var barPick = -1
        private set
    var barFix = false
        private set
    /** The strip's first cell is an undo chip: what you typed before the last correction. */
    var barUndo = false
        private set
    /** The strip's last cell is an emoji for the word being typed: tapping adds it after the word. */
    var barEmoji = false
        private set

    val field get() = KeyLayouts.field(editor)

    /**
     * Private boxes (an incognito tab, or any app that asks) get word help but teach it nothing:
     * no new words, no pairs, no aim.
     */
    val incognito: Boolean
        get() = editor.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0 || app == KeyLayouts.App.PRIVATE

    /** What sort of app this is: password managers and terminals get a plainer keyboard. */
    var app = KeyLayouts.App.NORMAL

    /** Learning is on and this box allows it. */
    private val learning get() = learn && !incognito

    /** Does this box get word help? Not passwords, addresses, numbers, or boxes that ask for none. */
    val wordHelp: Boolean
        get() = words != null && suggest && this.field == KeyLayouts.Field.TEXT && !KeyLayouts.password(editor) && app == KeyLayouts.App.NORMAL &&
            editor.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0 &&
            (editor.inputType and InputType.TYPE_MASK_VARIATION) != InputType.TYPE_TEXT_VARIATION_FILTER

    fun start(info: EditorInfo) {
        editor = info
        lastWord = null
        wordBeforeLast = null
        shift = Shift.OFF
        word.clear()
        phantomSpace = false
        smartSpace = false
        undo = null
        swipeAlts = emptyList()
        mode = if (field == KeyLayouts.Field.NUMBER || field == KeyLayouts.Field.PHONE) KeyLayouts.Mode.NUMBERS else KeyLayouts.Mode.LETTERS
        refreshBar()
        recap()
    }

    /** Capital at the start of a sentence, if the box asks for it. */
    fun recap() {
        if (shift == Shift.LOCK || !autoCap || mode != KeyLayouts.Mode.LETTERS || word.isNotEmpty()) return
        if (app == KeyLayouts.App.CODE) { if (shift == Shift.ONCE) shift = Shift.OFF; return }
        val wants = editor.inputType and (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        if (wants == 0) return
        val caps = try { host.connection()?.getCursorCapsMode(editor.inputType) ?: 0 } catch (e: Exception) { 0 }
        shift = if (caps != 0) Shift.ONCE else Shift.OFF
    }

    fun shown(text: String) = if (shift != Shift.OFF && mode == KeyLayouts.Mode.LETTERS) text.uppercase() else text

    // A digit inside a word stays in it ("t9"), so a number-row slip can be fixed when it ends.
    private fun isWordChar(t: String) = t.length == 1 && (t[0].isLetter() ||
        ((t[0] == '\'' || t[0].isDigit()) && word.isNotEmpty() && word.any { it.isLetter() }))

    private val ENDERS = " .,!?;:\n"

    fun type(text: String, now: Long = SystemClock.uptimeMillis()) {
        val ic = host.connection() ?: return
        val t = shown(text)
        if (wordHelp && isWordChar(t)) {
            if (word.isEmpty()) {
                if (phantomSpace) ic.commitText(" ", 1)
                undo = null
            }
            phantomSpace = false
            smartSpace = false
            swipeAlts = emptyList()
            word.append(t)
            ic.setComposingText(word, 1)
            if (shift == Shift.ONCE) shift = Shift.OFF
            refreshBar()
            return
        }
        val ender = t.length == 1 && t[0] in ENDERS
        val hadWord = word.isNotEmpty()
        val fixed = finishWord(autocorrect = ender)
        phantomSpace = false
        if (smartSpace && t.length == 1 && t[0] in ".,!?;:") {
            // "word ," becomes "word, ".
            if (ic.getTextBeforeCursor(1, 0)?.toString() == " ") ic.deleteSurroundingText(1, 0)
            ic.commitText("$t ", 1)
            lastWord = null
            wordBeforeLast = null
            // "word!! " and "word... " keep hugging the word.
            smartSpace = t[0] in "!?."
            if (fixed != null) undo = Triple(fixed.first, fixed.second, "$t ")
            recap()
            refreshBar()
            return
        }
        smartSpace = false
        if (t == " " && doubleSpace && field == KeyLayouts.Field.TEXT && app != KeyLayouts.App.CODE && now - lastSpace < 700) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            if (before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                lastSpace = 0
                undo = null
                recap()
                refreshBar()
                return
            }
        }
        ic.commitText(t, 1)
        if (t != " ") { lastWord = null; wordBeforeLast = null }
        undo = if (fixed != null && ender) Triple(fixed.first, fixed.second, t) else null
        lastSpace = if (t == " ") now else 0
        // A space straight after a word: punctuation next tucks in against the word, like Gboard.
        smartSpace = t == " " && hadWord
        if (shift == Shift.ONCE) shift = Shift.OFF
        // A space in the symbols page drops back to letters, like most keyboards.
        if (t == " " && (mode == KeyLayouts.Mode.SYMBOLS || mode == KeyLayouts.Mode.SYMBOLS2)) mode = KeyLayouts.Mode.LETTERS
        recap()
        refreshBar()
    }

    /**
     * Put the word being typed into the box for good, corrected if [autocorrect] and it needs it.
     * Returns (typed, corrected) when it changed something.
     */
    fun finishWord(autocorrect: Boolean): Pair<String, String>? {
        val ic = host.connection() ?: return null
        if (word.isEmpty()) return null
        val typed = word.toString()
        val fromSwipe = swipeAlts.isNotEmpty()
        // A shortcut beats a spelling fix, and works with autocorrect off.
        val sc = if (autocorrect && !fromSwipe) shortcutFor(typed) else null
        if (!fromSwipe && !correct) follow(typed)
        val final = sc ?: if (autocorrect && correct && !fromSwipe) fixFor(typed, prevWord(), peek = false) ?: typed else typed
        // With this word in, a second look at the one before: "I cam here" -> "I can here".
        val last = lastWord
        val was = lastTyped
        val second = if (sc == null && autocorrect && correct && last != null && was != null) {
            // The word being finished is still in the box as composing text: look past it.
            val raw = textBefore(typed.length + last.length + 1 + 64)
            val before = if (raw != null && raw.endsWith(typed)) raw.dropLast(typed.length) else raw
            if (before != null && before.endsWith("$last ")) {
                words?.reconsider(contextOf(before.dropLast(last.length + 1), needGap = true), was, last, final.substringBefore(' '))
            } else null
        } else null
        if (second != null && last != null) {
            ic.beginBatchEdit()
            ic.setComposingText("", 1)
            ic.deleteSurroundingText(last.length + 1, 0)
            ic.commitText("$second $final", 1)
            ic.endBatchEdit()
            if (was == last) words?.unlearn(last)
            lastWord = second
        } else {
            ic.setComposingText(final, 1)
            ic.finishComposingText()
        }
        word.clear()
        swipeAlts = emptyList()
        if (final == typed && learning && !fromSwipe && words?.learn(typed) == true) onLearned?.invoke()
        // A run-together pair goes in as two words. A shortcut's text teaches nothing.
        if (sc != null) lastWord = null else final.split(' ').forEach { followed(it) }
        // What you typed for it, for a second look once the next word is in. Not for swipes or splits.
        lastTyped = if (sc == null && !fromSwipe && !final.contains(' ')) typed else null
        return when {
            second != null -> "$last $typed" to "$second $final"
            final != typed -> typed to final
            else -> null
        }
    }

    /** What was typed for [lastWord] (before any fix), so it can get a second look. */
    private var lastTyped: String? = null

    /** The word before [lastWord], for learning three-word phrases. */
    private var wordBeforeLast: String? = null

    /** [w] went in: remember the pair it makes with the word before. */
    private fun followed(w: String) {
        val prev = lastWord
        if (prev != null && learning && words?.learnPair(prev, w) == true) pairsChanged = true
        val first = wordBeforeLast
        if (first != null && prev != null && learning && words?.learnPhrase(first, prev, w) == true) pairsChanged = true
        wordBeforeLast = prev
        lastWord = w
        lastTyped = null
    }

    /**
     * Backspacing to the end of a word picks it back up, so fixing a letter fixes that word
     * (suggestions and all) rather than starting a new one.
     */
    private fun resumeWord(ic: InputConnection) {
        if (!wordHelp || word.isNotEmpty()) return
        val before = ic.getTextBeforeCursor(48, 0)?.toString() ?: return
        val after = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
        if (after.isNotEmpty() && (after[0].isLetterOrDigit() || after[0] == '\'')) return
        val m = Regex("[A-Za-z']+$").find(before)?.value ?: return
        // Not a word glued to a number or a web address.
        val ahead = before.dropLast(m.length).lastOrNull()
        if (ahead != null && !ahead.isWhitespace() && ahead !in "([{\"") return
        ic.beginBatchEdit()
        ic.deleteSurroundingText(m.length, 0)
        ic.setComposingText(m, 1)
        ic.endBatchEdit()
        word.append(m)
    }

    // Slide left from delete: whole words light up as selected, and go when you let go.
    private var wipeEnd = -1
    private var wipeText = ""
    var wiping = 0
        private set

    fun beginWordWipe() {
        val ic = host.connection() ?: return
        abandonWord()
        val et = try { ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) } catch (e: Exception) { null }
        wipeEnd = if (et != null && et.selectionStart == et.selectionEnd) et.startOffset + et.selectionEnd else -1
        wipeText = ic.getTextBeforeCursor(4000, 0)?.toString().orEmpty()
        wiping = 0
    }

    /** How many characters the last [n] words (and the spaces after them) take up. */
    private fun wordsBack(t: String, n: Int): Int {
        var i = t.length
        repeat(n) {
            while (i > 0 && t[i - 1].isWhitespace()) i--
            while (i > 0 && !t[i - 1].isWhitespace()) i--
        }
        return t.length - i
    }

    /** Select the last [n] words, so you can see what will go. */
    fun wipeWords(n: Int) {
        val ic = host.connection() ?: return
        val count = minOf(n, wipeText.split(Regex("\\s+")).count { it.isNotEmpty() })
        if (count == wiping) return
        wiping = count
        if (wipeEnd >= 0) ic.setSelection(wipeEnd - wordsBack(wipeText, count), wipeEnd)
    }

    /** Let go: the selected words go, or nothing does if you slid back. */
    fun endWordWipe(commit: Boolean) {
        val ic = host.connection() ?: return
        val n = wiping
        wiping = 0
        if (n > 0 && commit) {
            if (wipeEnd >= 0) ic.commitText("", 1)
            else ic.deleteSurroundingText(wordsBack(wipeText, n), 0)
        } else if (wipeEnd >= 0) ic.setSelection(wipeEnd, wipeEnd)
        wipeEnd = -1
        lastWord = null
        wordBeforeLast = null
        lastTyped = null
        undo = null
        recap()
        refreshBar()
    }

    /** Cursor moved by a tap in the box: leave the word as it is. */
    fun abandonWord() {
        if (word.isEmpty() && swipeAlts.isEmpty()) return
        host.connection()?.finishComposingText()
        word.clear()
        swipeAlts = emptyList()
        lastWord = null
        wordBeforeLast = null
        phantomSpace = false
        smartSpace = false
        undo = null
        refreshBar()
    }

    /** Delete one character, or the word before the cursor when [word]. Selected text goes first. */
    fun delete(word: Boolean = false) {
        val ic = host.connection() ?: return
        lastSpace = 0
        lastWord = null
        wordBeforeLast = null
        phantomSpace = false
        smartSpace = false
        if (this.word.isNotEmpty()) {
            if (word || swipeAlts.isNotEmpty()) this.word.clear() else this.word.deleteCharAt(this.word.length - 1)
            swipeAlts = emptyList()
            if (this.word.isEmpty()) ic.commitText("", 1) else ic.setComposingText(this.word, 1)
            refreshBar()
            recap()
            return
        }
        // Backspace straight after a correction puts back what you typed, and remembers it.
        if (undoFix(keepEnding = false)) return
        if (!ic.getSelectedText(0).isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            val before = ic.getTextBeforeCursor(48, 0)
            when {
                before == null -> key(ic, KeyEvent.KEYCODE_DEL) // a box that won't say what's in it
                before.isEmpty() -> key(ic, KeyEvent.KEYCODE_DEL)
                word -> {
                    val s = before.toString()
                    var i = s.length
                    while (i > 0 && s[i - 1] == ' ') i--
                    while (i > 0 && s[i - 1] != ' ') i--
                    ic.deleteSurroundingText(s.length - i, 0)
                }
                else -> {
                    // An emoji can be several characters; take the whole picture off at once.
                    val s = before.toString()
                    val last = s.last()
                    if (Character.isSurrogate(last) || last == '\uFE0F' || last == '\u200D' || last == '\u20E3') {
                        val it = android.icu.text.BreakIterator.getCharacterInstance()
                        it.setText(s)
                        val from = it.preceding(s.length).coerceAtLeast(0)
                        ic.deleteSurroundingText(s.length - from, 0)
                    } else ic.deleteSurroundingTextInCodePoints(1, 0)
                }
            }
            resumeWord(ic)
        }
        recap()
        refreshBar()
    }

    fun enter() {
        val ic = host.connection() ?: return
        lastSpace = 0
        finishWord(autocorrect = true)
        lastWord = null
        wordBeforeLast = null
        phantomSpace = false
        smartSpace = false
        undo = null
        val action = editor.imeOptions and EditorInfo.IME_MASK_ACTION
        if (KeyLayouts.enter(editor) != KeyLayouts.Enter.NEWLINE && action != EditorInfo.IME_ACTION_NONE) ic.performEditorAction(action)
        else if (editor.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0 || editor.inputType == 0) ic.commitText("\n", 1)
        else key(ic, KeyEvent.KEYCODE_ENTER)
        recap()
        refreshBar()
    }

    /**
     * Put back what you typed in place of the last correction. [keepEnding] keeps the space or
     * punctuation after it (the strip's undo chip); backspace drops it. False if there's nothing to undo.
     */
    private fun undoFix(keepEnding: Boolean): Boolean {
        val ic = host.connection() ?: return false
        val (typed, fixed, sep) = undo ?: return false
        undo = null
        if (ic.getTextBeforeCursor(fixed.length + sep.length, 0)?.toString() != fixed + sep) return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(fixed.length + sep.length, 0)
        ic.commitText(if (keepEnding) typed + sep else typed, 1)
        ic.endBatchEdit()
        // Putting back what you typed means you meant it: it's a word from now on.
        if (learning) {
            val kept = typed.split(' ').map { words?.keep(it) == true }
            if (kept.any { it }) onLearned?.invoke()
        }
        lastWord = null
        wordBeforeLast = null
        lastTyped = null
        refreshBar()
        return true
    }

    /** A word from the suggestion strip: in it goes, with a space after. */
    fun pick(i: Int) {
        val ic = host.connection() ?: return
        if (i == 0 && barUndo) { undoFix(keepEnding = true); return }
        if (i == bar.size - 1 && barEmoji) {
            // The word goes in as it would on space, then the emoji after it.
            val emoji = bar[i]
            finishWord(autocorrect = true)
            ic.commitText(" $emoji ", 1)
            undo = null
            lastWord = null
            wordBeforeLast = null
            lastTyped = null
            phantomSpace = false
            smartSpace = false
            recap()
            refreshBar()
            return
        }
        val choice = bar.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: return
        if (word.isEmpty() && swipeAlts.isEmpty() && phantomSpace) ic.commitText(" ", 1)
        val typed = word.toString()
        ic.setComposingText(choice, 1)
        ic.finishComposingText()
        // Picking exactly what you typed teaches it.
        if (choice == typed && learning && words?.learn(typed) == true) onLearned?.invoke()
        followed(choice)
        word.clear()
        swipeAlts = emptyList()
        undo = null
        ic.commitText(" ", 1)
        phantomSpace = false
        smartSpace = true
        if (shift == Shift.ONCE) shift = Shift.OFF
        recap()
        refreshBar()
    }

    /** Put in an emoji or a paste as it is: the word before it finishes untouched. */
    fun insert(text: String) {
        val ic = host.connection() ?: return
        finishWord(autocorrect = false)
        if (phantomSpace) ic.commitText(" ", 1)
        phantomSpace = false
        smartSpace = false
        swipeAlts = emptyList()
        undo = null
        lastWord = null
        wordBeforeLast = null
        ic.commitText(text, 1)
        if (shift == Shift.ONCE) shift = Shift.OFF
        recap()
        refreshBar()
    }

    /** A swipe traced these words, best first. The best goes in; the rest wait on the strip. */
    fun swiped(found: List<String>) {
        val ic = host.connection() ?: return
        if (found.isEmpty()) return
        finishWord(autocorrect = true)
        // A space before the word, unless it starts the box or follows a space or bracket.
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        if (phantomSpace || (before.isNotEmpty() && !before[0].isWhitespace() && before[0] !in "([{\"'/")) ic.commitText(" ", 1)
        val cased = found.map {
            when (shift) {
                Shift.LOCK -> it.uppercase()
                Shift.ONCE -> it.replaceFirstChar { c -> c.uppercase() }
                Shift.OFF -> it
            }
        }
        if (shift == Shift.ONCE) shift = Shift.OFF
        word.clear()
        word.append(cased[0])
        swipeAlts = cased
        ic.setComposingText(word, 1)
        phantomSpace = true
        smartSpace = false
        undo = null
        refreshBar()
    }

    fun refreshBar() {
        val w = words
        barUndo = false
        barEmoji = false
        if (!wordHelp || w == null) { bar = emptyList(); barPick = -1; barFix = false; return }
        if (swipeAlts.isNotEmpty()) {
            bar = arrange(swipeAlts.take(3))
            barPick = if (bar.size >= 2) 1 else 0
            barFix = false
            return
        }
        if (word.isEmpty()) {
            val fixed = undo
            bar = if (fixed != null && undoChip) {
                // Just corrected: offer what you typed first, then the usual next words.
                barUndo = true
                listOf(fixed.first) + arrange(predictions().take(2))
            } else arrange(predictions())
            barPick = -1
            barFix = false
            return
        }
        val typed = word.toString()
        val prev = prevWord()
        val fix = shortcutFor(typed) ?: if (correct) fixFor(typed, prev, peek = true) else null
        val list = ArrayList<String>()
        if (fix != null) { list += fix; list += typed }
        else if (knownAny(typed)) list += typed
        list += w.complete(typed, 3, prev).map { w.matchCase(typed, it) }
        other?.let { o -> list += o.complete(typed, 2).map { o.matchCase(typed, it) } }
        if (list.size < 3) list += w.corrections(typed, 3, prev).map { w.matchCase(typed, it.text) }
        if (list.isEmpty()) list += typed
        val top = list.distinct().take(3)
        // Only for a whole word: the fix that space would make, or a word you've finished typing.
        // A half-typed word keeps all three slots for finishing it.
        val whole = fix?.takeIf { it.length >= typed.length } ?: typed.takeIf { knownAny(it) }
        val emoji = if (emojiSuggest && whole != null) Emoji.forWord(whole) else null
        if (emoji != null) {
            // Two words and the emoji on the right; the best word stays in the middle.
            val two = arrange(top.take(2))
            bar = (if (two.size == 1) listOf("") + two else two) + emoji
            barPick = 1
            barEmoji = true
        } else {
            bar = arrange(top)
            barPick = if (bar.size >= 2) 1 else 0
        }
        barFix = fix != null
    }

    internal fun textBefore(n: Int): String? = host.connection()?.getTextBeforeCursor(n, 0)?.toString()

    /**
     * The word before the one being typed (or about to be): what the sentence so far says about it.
     * "." at the start of a sentence; null when there's nothing useful (after a comma, a number,
     * or straight after other text).
     */
    fun prevWord(): String? {
        val before = textBefore(64) ?: return null
        val t = if (word.isNotEmpty() && before.endsWith(word)) before.dropLast(word.length) else before
        return contextOf(t, needGap = true)
    }

    /** The word before [prev] in the box, when they're plain words with just a space between. */
    internal fun wordBefore(prev: String): String? {
        if (prev == ".") return null
        val before = textBefore(80) ?: return null
        val t = (if (word.isNotEmpty() && before.endsWith(word)) before.dropLast(word.length) else before).trimEnd()
        if (!t.endsWith(prev)) return null
        return Regex("([A-Za-z']+) $").find(t.dropLast(prev.length))?.groupValues?.get(1)
    }

    /** For a swipe: the word it comes after, counting a word still being typed or just swiped in. */
    fun prevForNewWord(): String? {
        if (word.isNotEmpty()) return word.toString()
        val before = textBefore(64) ?: return null
        return contextOf(before, needGap = !phantomSpace)
    }

    private fun contextOf(t: String, needGap: Boolean): String? {
        val trimmed = t.trimEnd()
        if (trimmed.isEmpty()) return "."
        if (needGap && trimmed.length == t.length) return null // glued to other text
        val last = trimmed.last()
        if (last in ".!?") return "."
        if (!last.isLetter() && last != '\'') return null
        return Regex("[A-Za-z']+$").find(trimmed)?.value
    }

    /** Between words: what usually comes after the word just before the cursor. */
    private fun predictions(): List<String> {
        val w = words ?: return emptyList()
        if (!predict || mode != KeyLayouts.Mode.LETTERS || stripBusy()) return emptyList()
        // An empty box keeps the strip's emoji, GIF and clipboard buttons.
        if (textBefore(1).isNullOrEmpty()) return emptyList()
        val prev = prevWord() ?: return emptyList()
        return w.predict(prev, 3, wordBefore(prev)).map {
            when (shift) {
                Shift.LOCK -> it.uppercase()
                Shift.ONCE -> it.replaceFirstChar { c -> c.uppercase() }
                Shift.OFF -> it
            }
        }
    }

    /** Best word in the middle, like most keyboards: [2nd, 1st, 3rd]. */
    private fun arrange(best: List<String>): List<String> = when (best.size) {
        0, 1 -> best
        2 -> listOf(best[1], best[0])
        else -> listOf(best[1], best[0], best[2])
    }

    fun tapShift(now: Long = SystemClock.uptimeMillis()) {
        shift = when (shift) {
            Shift.OFF -> Shift.ONCE
            Shift.ONCE -> if (now - lastShiftTap < 350) Shift.LOCK else Shift.OFF
            Shift.LOCK -> Shift.OFF
        }
        lastShiftTap = now
    }

    fun moveCursor(steps: Int) {
        val ic = host.connection() ?: return
        if (word.isNotEmpty()) finishWord(autocorrect = false)
        lastWord = null
        wordBeforeLast = null
        phantomSpace = false
        smartSpace = false
        undo = null
        val code = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(abs(steps)) { key(ic, code) }
        refreshBar()
    }

    private fun key(ic: InputConnection, code: Int, meta: Int = 0) {
        val t = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
    }

    // The editing page. While selecting, one end of the selection stays put and the other moves.
    private var selAnchor = -1
    private var selMoving = -1

    fun endSelect() {
        selAnchor = -1
        selMoving = -1
    }

    /** One key on the editing page. [select] stretches the selection instead of moving the cursor. */
    fun edit(id: String, select: Boolean) {
        val ic = host.connection() ?: return
        if (word.isNotEmpty()) finishWord(autocorrect = false)
        lastWord = null
        wordBeforeLast = null
        lastTyped = null
        phantomSpace = false
        smartSpace = false
        undo = null
        val ctrl = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        when (id) {
            "all" -> ic.performContextMenuAction(android.R.id.selectAll)
            "copy" -> ic.performContextMenuAction(android.R.id.copy)
            "cut" -> ic.performContextMenuAction(android.R.id.cut)
            "paste" -> ic.performContextMenuAction(android.R.id.paste)
            // Up, down and line ends follow the lines as the box wraps them, so plain moves there are
            // arrow keys; the rest (and anything while selecting) is worked out from the text.
            else -> if ((!select && id in setOf("up", "down", "home", "end")) || !moveByText(ic, id, select)) {
                val shiftOn = if (select) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
                when (id) {
                    "left" -> key(ic, KeyEvent.KEYCODE_DPAD_LEFT, shiftOn)
                    "right" -> key(ic, KeyEvent.KEYCODE_DPAD_RIGHT, shiftOn)
                    "up" -> key(ic, KeyEvent.KEYCODE_DPAD_UP, shiftOn)
                    "down" -> key(ic, KeyEvent.KEYCODE_DPAD_DOWN, shiftOn)
                    "home" -> key(ic, KeyEvent.KEYCODE_MOVE_HOME, shiftOn)
                    "end" -> key(ic, KeyEvent.KEYCODE_MOVE_END, shiftOn)
                    "top" -> key(ic, KeyEvent.KEYCODE_MOVE_HOME, shiftOn or ctrl)
                    "bottom" -> key(ic, KeyEvent.KEYCODE_MOVE_END, shiftOn or ctrl)
                }
            }
        }
        if (id == "copy" || id == "cut" || id == "paste") endSelect()
        recap()
        refreshBar()
    }

    /** Move the cursor (or the moving end of the selection) by reading the box's text. */
    private fun moveByText(ic: InputConnection, id: String, select: Boolean): Boolean {
        val et = try { ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) } catch (e: Exception) { null } ?: return false
        val text = et.text?.toString() ?: return false
        val off = et.startOffset
        val a = minOf(et.selectionStart, et.selectionEnd)
        val b = maxOf(et.selectionStart, et.selectionEnd)
        if (a < 0) return false
        // Picked up where we left off, unless the selection changed some other way.
        if (!(selAnchor >= 0 && minOf(selAnchor, selMoving) == a && maxOf(selAnchor, selMoving) == b)) { selAnchor = a; selMoving = b }
        fun lineStart(i: Int) = text.lastIndexOf('\n', i - 1) + 1
        fun lineEnd(i: Int) = text.indexOf('\n', i).let { if (it < 0) text.length else it }
        val m = selMoving
        val to = when (id) {
            "left" -> if (m >= 2 && Character.isLowSurrogate(text[m - 1])) m - 2 else m - 1
            "right" -> if (m + 1 < text.length && Character.isHighSurrogate(text[m])) m + 2 else m + 1
            "home" -> lineStart(m)
            "end" -> lineEnd(m)
            "top" -> 0
            "bottom" -> text.length
            "up" -> {
                val ls = lineStart(m)
                if (ls == 0) 0 else minOf(lineStart(ls - 1) + (m - ls), ls - 1)
            }
            "down" -> {
                val le = lineEnd(m)
                if (le >= text.length) text.length else minOf(le + 1 + (m - lineStart(m)), lineEnd(le + 1))
            }
            else -> m
        }.coerceIn(0, text.length)
        selMoving = to
        if (!select) selAnchor = to
        ic.setSelection(off + minOf(selAnchor, to), off + maxOf(selAnchor, to))
        return true
    }
}

// ======================================================================= the service

/** bitlauncher's pixel keyboard. Turn it on in Android's keyboard settings. Never goes online. */
class PixelKeyboard : InputMethodService(), KeyHost {
    private var board: KeyboardView? = null
    private val clipWatch = android.content.ClipboardManager.OnPrimaryClipChangedListener { Clips.read(this) }

    override fun onCreate() {
        super.onCreate()
        Pixel.load(this)
        try { getSystemService(android.content.ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipWatch) } catch (e: Exception) {}
    }

    private var frame: FloatFrame? = null

    override fun onCreateInputView(): View {
        Pixel.load(this)
        val b = KeyboardView(this, this).also { board = it }
        return FloatFrame(this, b).also { frame = it }
    }

    /**
     * Floating, the keyboard's window covers the whole screen but is see-through: the app keeps
     * all its room, and only the board itself takes touches. Otherwise it's the usual strip along the bottom.
     */
    private fun applyShape() {
        val f = frame ?: return
        val on = board?.floating == true
        f.floating = on
        try {
            val w = window?.window ?: return
            val h = if (on) android.view.ViewGroup.LayoutParams.MATCH_PARENT else android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, h)
            w.findViewById<View>(android.R.id.inputArea)?.let { a -> a.layoutParams?.let { lp -> lp.height = h; a.layoutParams = lp } }
            f.layoutParams?.let { lp -> lp.height = h; f.layoutParams = lp }
            f.requestLayout()
        } catch (e: Exception) {
            // A phone that won't let the window change shape: it stays at the bottom, still floating-sized.
        }
    }

    override fun shapeChanged() = applyShape()

    override fun moveFloat(dx: Float, dy: Float, done: Boolean) {
        frame?.move(dx, dy, done)
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val f = frame ?: return
        val b = board ?: return
        if (!f.floating) return
        val root = window?.window?.decorView ?: return
        if (root.height == 0) return
        // The app keeps the whole screen; touches only land on the board.
        outInsets.contentTopInsets = root.height
        outInsets.visibleTopInsets = root.height
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        val at = IntArray(2)
        b.getLocationInWindow(at)
        outInsets.touchableRegion.set(at[0], at[1], at[0] + b.width, at[1] + b.height)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        Pixel.load(this)
        val globe = Build.VERSION.SDK_INT >= 28 && shouldOfferSwitchingToNextInputMethod()
        // Copies made while another keyboard was up, or before this one started.
        Clips.read(this)
        board?.start(info, globe)
        applyShape()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        board?.stop()
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        board?.selectionMoved(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onDestroy() {
        try { getSystemService(android.content.ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipWatch) } catch (e: Exception) {}
        KeyClicks.release()
        super.onDestroy()
    }

    override fun connection(): InputConnection? = currentInputConnection

    override fun nextKeyboard() {
        if (Build.VERSION.SDK_INT >= 28) switchToNextInputMethod(false)
    }

    /**
     * Voice typing is another keyboard Android switches to (Google voice typing and the like),
     * so this finds one that's turned on and hands over; its own back button returns here.
     */
    override fun voice(): Boolean {
        val imm = getSystemService(InputMethodManager::class.java) ?: return false
        for (im in imm.enabledInputMethodList) {
            if (im.packageName == packageName) continue
            val sub = imm.getEnabledInputMethodSubtypeList(im, true).firstOrNull { it.mode == "voice" } ?: continue
            return try {
                if (Build.VERSION.SDK_INT >= 28) switchInputMethod(im.id, sub)
                else @Suppress("DEPRECATION") imm.setInputMethodAndSubtype(window?.window?.attributes?.token ?: return false, im.id, sub)
                true
            } catch (e: Exception) {
                false
            }
        }
        return false
    }

    override fun pickKeyboard() {
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }

    override fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_PAGE, KeyboardView.SETTINGS_PAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun hide() = requestHideSelf(0)
}

/**
 * What the keyboard service shows: the board along the bottom, or, floating, the board on its own
 * somewhere over a see-through screen, wherever you last dragged it.
 */
@SuppressLint("ViewConstructor")
class FloatFrame(context: Context, val board: KeyboardView) : android.widget.FrameLayout(context) {
    var floating = false
        set(v) {
            if (v && !field) { val p = Prefs(context); fx = p.kbFloatX; fy = p.kbFloatY }
            field = v
            requestLayout()
        }
    /** Where the floating board sits, as fractions of the room it can move in. */
    internal var fx = 0.5f
    internal var fy = 0.6f

    init {
        addView(board, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (!floating) { super.onMeasure(widthMeasureSpec, heightMeasureSpec); return }
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val bw = minOf(Pixel.dpi(context, 380), (w * 0.86f).toInt())
        board.measure(MeasureSpec.makeMeasureSpec(bw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) board.measuredHeight else MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, maxOf(h, board.measuredHeight))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (!floating) { super.onLayout(changed, l, t, r, b); return }
        val x = (fx * maxOf(0, width - board.measuredWidth)).toInt()
        val y = (fy * maxOf(0, height - board.measuredHeight)).toInt()
        board.layout(x, y, x + board.measuredWidth, y + board.measuredHeight)
    }

    /** Dragged by the bar: move, and remember where once the finger lifts. */
    fun move(dx: Float, dy: Float, done: Boolean) {
        val roomX = (width - board.width).toFloat()
        val roomY = (height - board.height).toFloat()
        if (roomX > 0) fx = ((fx * roomX + dx) / roomX).coerceIn(0f, 1f)
        if (roomY > 0) fy = ((fy * roomY + dy) / roomY).coerceIn(0f, 1f)
        requestLayout()
        if (done) Prefs(context).let { it.kbFloatX = fx; it.kbFloatY = fy }
    }
}

/** Android's "keyboard settings" button lands here and goes straight to the keyboard page. */
class KeyboardSettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, KeyboardView.SETTINGS_PAGE))
        finish()
    }
}

// ======================================================================= the view

/**
 * The keys, drawn as pixel art. Laid out like the keyboard most phones come with: a small
 * toolbar, the number row, three rows of letters and the space row.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val host: KeyHost) : View(context) {
    companion object {
        const val SETTINGS_PAGE = "KEYBOARD"
        private const val HOLD_MS = 380L
        private const val REPEAT_START_MS = 400L
        private const val REPEAT_MS = 50L
        private const val TOOL_CELLS = 7f
        private const val FAST_MS = 140L
        /** Stands in for a finger when a screen reader presses a key. */
        private const val SPOKEN = -2
        private val ARROWS = setOf("left", "right", "up", "down")
    }

    /** While you type a GIF search, the keys type into the search box, not the app. */
    internal var searching = false
    private val searchBox by lazy { android.view.inputmethod.BaseInputConnection(this, true) }
    internal fun searchText(): String = searchBox.editable?.toString().orEmpty()
    private var realEditor = EditorInfo()

    val typist = Typist(object : KeyHost by host {
        override fun connection(): InputConnection? = if (searching) searchBox else host.connection()
    })
    private var globe = false
    private var password = false
    private var look = "classic"
    private var haptic = "match"
    private var sounds = true
    private var popups = true
    private var height = 1
    private var accent = Pixel.ACCENTS[0]
    private var hapticStyle: Haptics.Style? = null
    private var motion = true
    private var swipe = true
    private var trail = true
    private var colours: IntArray? = null
    private var split = "auto"
    /** One-handed: "off", or the side the keys sit on ("left", "right"). */
    internal var oneHand = "off"
    private var numberRow = true
    private var voiceKey = true
    private var softFast = true
    private var smartApps = true
    /** Where you land on each key (read before init runs readPrefs). */
    internal var aim = KeyAim()
    private var learnAim = true
    private var splitRepeat = true
    private var clipboard = true
    private var pixelEmoji = true
    /** The emoji tab showing (-1: search results), and how far down its grid (or the clipboard list) is scrolled. */
    internal var emojiTab = 1
    /** Emoji search: what's being searched for (GIFs or emoji), and the results. */
    private var searchFor = "gif"
    internal var emojiHits: List<String> = emptyList()
    private var emojiQuery = ""
    private var liveFor: String? = null
    private var live: List<String> = emptyList()
    private var liveLeft = 0f
    private var liveCell = 1f
    /** The editing page's SELECT key: arrows stretch the selection while it's on. */
    internal var editSelect = false
    private var scroll = 0f
    private var recent: List<String> = emptyList()

    private class Placed(val key: Key, val draw: RectF, val hit: RectF)
    private var placed: List<Placed> = emptyList()
    private var builtFor = ""

    private val paint = Paint().apply { isAntiAlias = false }
    private val text = Paint().apply { isAntiAlias = true; typeface = Pixel.font(context); textAlign = Paint.Align.CENTER }
    private val b get() = maxOf(1, Pixel.block(context).roundToInt())

    init {
        isHapticFeedbackEnabled = true
        setOnApplyWindowInsetsListener { v, insets ->
            // Leave room for the gesture bar when the keyboard sits behind it.
            // Floating, it sits wherever you put it: no room needed.
            val bottom = if (floating) 0 else if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.navigationBars()).bottom else 0
            if (bottom != paddingBottom) { v.setPadding(0, 0, 0, bottom); requestLayout() }
            insets
        }
        readPrefs()
        loadWords()
        Clips.onChange = { post { typist.refreshBar(); invalidate() } }
        Clips.setPins(Prefs(context).kbPinnedClips)
        Clips.onPinsChanged = { Prefs(context).kbPinnedClips = it }
        typist.stripBusy = { clipboard && Clips.fresh() != null }
        typist.onLearned = {
            val list = typist.words
            if (list != null) Prefs(context).kbLearned = list.learnedWords()
        }
    }

    /** Which languages and names the word lists were loaded with. */
    private var wordsFor: String? = null

    private fun wordsWanted(): String {
        val p = Prefs(context)
        return "${p.kbSecondLang}|${p.kbContacts && Contacts.allowed(context)}"
    }

    /**
     * The word lists take a moment to read; typing works meanwhile, word help joins in after.
     * Read again when the second language or contact names are switched on or off.
     */
    private fun loadWords() {
        val want = wordsWanted()
        if (want == wordsFor) return
        wordsFor = want
        Thread {
            val prefs = Prefs(context)
            val base = WordList.get(context)
            if (base.learnedWords().isEmpty()) base.setLearned(prefs.kbLearned)
            if (base.learnedPairs().isEmpty()) base.setPairs(prefs.kbPairs)
            val names = if (prefs.kbContacts && Contacts.allowed(context)) Contacts.names(context) else emptyList()
            val list = if (names.isEmpty()) base else base.with(names.map { it to 12f })
            val lang = prefs.kbSecondLang
            val second = WordList.LANGUAGES[lang]?.let { WordList.get(context, lang).also { s -> s.shareLearning(base) } }
            post {
                if (want != wordsFor) return@post
                typist.words = list
                typist.other = second
                typist.language = "English"
                typist.otherLanguage = if (second != null) WordList.LANGUAGES[lang] ?: "" else ""
                typist.refreshBar()
                invalidate()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun palette() = KeyboardLooks.palette(look, accent, colours)

    private fun readPrefs() {
        val p = Prefs(context)
        look = KeyboardLooks.resolve(p.kbLook, p.dockStyle)
        haptic = p.kbHaptic
        sounds = p.kbSounds
        popups = p.kbPopups
        height = p.kbHeight
        accent = p.accent
        typist.autoCap = p.kbAutoCap
        typist.doubleSpace = p.kbDoubleSpace
        typist.suggest = p.kbSuggest
        typist.correct = p.kbAutocorrect
        typist.learn = p.kbLearn
        typist.predict = p.kbPredict
        typist.undoChip = p.kbUndoChip
        typist.emojiSuggest = p.kbEmojiSuggest
        typist.shortcuts = p.kbShortcuts.mapKeys { it.key.lowercase() }
        learnAim = p.kbTouchLearn
        // Reload unless there are taps not saved yet (saved each time the keyboard goes away).
        if (!aim.changed) aim = KeyAim.fromJson(if (learnAim) p.kbAim else "")
        swipe = p.kbSwipe
        trail = p.kbTrail
        colours = p.kbColors
        split = p.kbSplit
        clipboard = p.kbClipboard
        pixelEmoji = p.kbPixelEmoji
        recent = p.kbEmojiRecent
        val provider = Gifs.Provider.of(p.kbGifProvider)
        val newKey = (if (provider == Gifs.Provider.KLIPY) p.kbKlipyKey else p.kbGifKey).trim()
        gifProvider = provider
        gifKey = newKey
        if (provider == Gifs.Provider.KLIPY) klipyCustomer = p.kbKlipyCustomer
        splitRepeat = p.kbSplitRepeat
        oneHand = p.kbOneHand
        numberRow = p.kbNumberRow
        voiceKey = p.kbVoiceKey
        softFast = p.kbSoftFast
        smartApps = p.kbSmartApps
        hapticStyle = Haptics.style(if (haptic == "match") p.hapticStyle else haptic)
        motion = p.animations && android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }

    fun start(info: EditorInfo, offerGlobe: Boolean) {
        readPrefs()
        loadWords()
        realEditor = info
        searching = false
        globe = offerGlobe
        typist.app = if (smartApps) KeyLayouts.appKind(info.packageName) else KeyLayouts.App.NORMAL
        password = KeyLayouts.password(info) || typist.app == KeyLayouts.App.PRIVATE
        typist.start(info)
        builtFor = ""
        requestLayout()
        invalidate()
    }

    fun stop() {
        // Pairs you typed are saved when the keyboard goes away, not on every word.
        if (typist.pairsChanged) {
            typist.words?.let { Prefs(context).kbPairs = it.learnedPairs() }
            typist.pairsChanged = false
        }
        if (aim.changed) {
            Prefs(context).kbAim = aim.toJson()
            aim.changed = false
        }
        if (searching) { searching = false; typist.start(realEditor) }
        press?.let { cancelTimers() }
        press = null
        preview.close()
        typist.abandonWord()
        invalidate()
    }

    /**
     * The app moved the cursor or selection. If it wasn't us typing, let the word go. Some apps
     * report the word being typed oddly (or not at all), so this checks the text itself: as long as
     * the cursor still sits right after the word we're typing, nothing moved.
     */
    fun selectionMoved(selStart: Int = -1, selEnd: Int = -1, composeStart: Int = -1, composeEnd: Int = -1) {
        if (press != null) return
        val w = typist.word
        if (selStart >= 0 && w.isNotEmpty()) {
            val stillThere = selStart == selEnd && typist.textBefore(w.length) == w.toString()
            if (!stillThere) {
                typist.abandonWord()
                invalidate()
            }
        }
        val before = typist.shift
        typist.recap()
        if (before != typist.shift) invalidate()
    }

    private fun rows() = KeyLayouts.rows(typist.mode, typist.field, globe, splitRepeat && typist.mode == KeyLayouts.Mode.LETTERS && splitNow(), numberRow)

    private fun rowHeight() = Pixel.dpi(context, when (height) { 0 -> 44; 2 -> 58; else -> 51 })

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (rows().sumOf { it.h.toDouble() } * rowHeight() + gripH()).toInt() + Pixel.dpi(context, 8) + paddingBottom
        setMeasuredDimension(w, h)
    }

    /** Floating: a smaller keyboard you can drag anywhere over the app. */
    internal val floating get() = oneHand == "float"

    private fun gripH() = if (floating) rowHeight() * 0.42f else 0f

    internal fun switchOneHand(side: String) {
        val was = floating
        oneHand = side
        Prefs(context).kbOneHand = side
        builtFor = ""
        if (floating != was) {
            if (floating) setPadding(0, 0, 0, 0)
            requestApplyInsets()
            host.shapeChanged()
        }
        requestLayout()
        invalidate()
    }

    /** Split keys: on when asked, or by itself when the keyboard is wide (the Fold open, a phone on its side). */
    internal fun splitNow(): Boolean {
        if (floating) return false
        if (typist.mode != KeyLayouts.Mode.LETTERS && typist.mode != KeyLayouts.Mode.SYMBOLS && typist.mode != KeyLayouts.Mode.SYMBOLS2) return false
        return when (split) {
            "on" -> true
            "off" -> false
            else -> width >= Pixel.dpi(context, 600)
        }
    }

    /** Where every key goes. Rebuilt when the page, size or box changes. */
    private fun layoutKeys() {
        val splitting = splitNow()
        val sig = "${typist.mode}|${typist.field}|$globe|$width|$height|$paddingBottom|$splitting|$splitRepeat|$oneHand|$numberRow"
        if (sig == builtFor) return
        builtFor = sig
        val out = mutableListOf<Placed>()
        val maxW = Pixel.dpi(context, 760)
        // One-handed: a narrower board against one side, the spare strip holding the side buttons.
        val narrow = !splitting && (oneHand == "left" || oneHand == "right") && width >= Pixel.dpi(context, 280)
        val boardW = if (splitting) width else if (narrow) minOf((width * 0.82f).toInt(), maxW) else minOf(width, maxW)
        val left0 = if (narrow) (if (oneHand == "left") 0f else (width - boardW).toFloat()) else (width - boardW) / 2f
        var lettersTop = -1f
        val gapX = Pixel.dpi(context, 3).toFloat()
        val gapY = Pixel.dpi(context, 5).toFloat()
        var top = Pixel.dpi(context, 4).toFloat() + gripH()
        val unit = boardW / 10f
        // Split: each half of a row keeps its shape, with a gap down the middle for your thumbs.
        // Halves stop growing at a thumb's reach; on a wide screen the gap takes the rest.
        val half = minOf((boardW * 0.8f) / 2f, Pixel.dpi(context, 330).toFloat())
        val gap = boardW - half * 2
        for (row in rows()) {
            val rh = row.h * rowHeight()
            val starts = FloatArray(row.keys.size)
            var u = row.inset
            row.keys.forEachIndexed { i, k -> starts[i] = u; u += k.w }
            val splitRow = splitting && row.keys.size > 1 && row.keys.none { it.kind == KeyKind.SUGGEST }
            fun spans(i: Int) = row.keys[i].kind == KeyKind.SPACE && starts[i] < 5f && starts[i] + row.keys[i].w > 5f
            fun onLeft(i: Int) = if (splitting && row.splitAt > 0) i < row.splitAt else starts[i] + row.keys[i].w / 2 <= 5.001f
            var leftEnd = 5f
            var rightStart = 5f
            if (splitRow) for (i in row.keys.indices) when {
                spans(i) -> {}
                onLeft(i) -> leftEnd = maxOf(leftEnd, starts[i] + row.keys[i].w)
                else -> rightStart = minOf(rightStart, starts[i])
            }
            // Rows with set halves (G and V twice) fill each half with their own keys.
            val cut = if (splitRow && row.splitAt > 0) row.splitAt else 0
            val rowEnd = u
            if (cut > 0) { leftEnd = starts[cut]; rightStart = starts[cut] }
            val rightW = if (cut > 0) rowEnd - rightStart else 10f - rightStart
            fun mapL(v: Float) = left0 + v / leftEnd * half
            fun mapR(v: Float) = left0 + half + gap + (v - rightStart) / rightW * half
            row.keys.forEachIndexed { i, k ->
                val a = starts[i]
                val e = a + k.w
                val x1: Float
                val x2: Float
                when {
                    !splitRow -> { x1 = left0 + a * unit; x2 = left0 + e * unit }
                    spans(i) -> { x1 = mapL(a); x2 = mapR(e) }
                    onLeft(i) -> { x1 = mapL(a); x2 = mapL(e) }
                    else -> { x1 = mapR(a); x2 = mapR(e) }
                }
                val draw = RectF(x1 + gapX / 2, top + gapY / 2, x2 - gapX / 2, top + rh - gapY / 2)
                // Touch areas fill the gaps, and the end keys of an inset row reach the edges.
                val hit = RectF(if (i == 0) left0 else x1, top, if (i == row.keys.size - 1) left0 + boardW else x2, top + rh)
                if (i == 0 && left0 > 0 && !narrow) hit.left = 0f
                if (i == row.keys.size - 1 && left0 > 0 && !narrow) hit.right = width.toFloat()
                out += Placed(k, draw, hit)
            }
            if (lettersTop < 0 && row.keys.none { it.kind == KeyKind.SUGGEST }) lettersTop = top
            top += rh
        }
        if (floating) {
            // The bar to drag it by, and the way back to full width.
            val g = gripH()
            val pad = Pixel.dpi(context, 2).toFloat()
            val fullW = boardW * 0.15f
            out += Placed(Key(KeyKind.GRIP), RectF(left0 + fullW, pad, left0 + boardW - fullW, g), RectF(left0, 0f, left0 + boardW - fullW, g + pad))
            out += Placed(Key(KeyKind.FULL, "[ ]"), RectF(left0 + boardW - fullW, pad, left0 + boardW - pad, g), RectF(left0 + boardW - fullW, 0f, left0 + boardW, g + pad))
        }
        if (narrow && lettersTop >= 0) {
            // The spare strip: switch sides on top, back to full width below.
            val gx1 = if (oneHand == "left") left0 + boardW else 0f
            val gx2 = if (oneHand == "left") width.toFloat() else left0
            val mid = (lettersTop + top) / 2
            val pad = Pixel.dpi(context, 6).toFloat()
            out += Placed(Key(KeyKind.SIDE, if (oneHand == "left") ">" else "<"), RectF(gx1 + pad, lettersTop + pad, gx2 - pad, mid - pad), RectF(gx1, lettersTop, gx2, mid))
            out += Placed(Key(KeyKind.FULL, "[ ]"), RectF(gx1 + pad, mid + pad, gx2 - pad, top - pad), RectF(gx1, mid, gx2, top))
        }
        placed = out
    }

    // ------------------------------------------------------------------ aim

    /** Which board shape your aim is learned for: split or not, and how wide, in 50dp steps. */
    internal fun aimShape(): String = "${if (splitNow()) "split" else "one"}-${(width / resources.displayMetrics.density / 50).toInt() * 50}"

    private fun aimable(p: Placed) = p.key.kind == KeyKind.CHAR && p.key.text.length == 1 && p.key.text[0].isLetter() && typist.mode == KeyLayouts.Mode.LETTERS

    /**
     * The key a touch means: where it landed, unless your learned aim says a neighbouring letter's
     * middle is nearer to where you usually hit it.
     */
    private fun aimedHit(x: Float, y: Float): Placed? {
        val base = hit(x, y) ?: return null
        if (!learnAim || !aimable(base)) return base
        val shape = aimShape()
        var best = base
        var bestD = Float.MAX_VALUE
        var anyLearned = false
        for (p in placed) {
            if (!aimable(p)) continue
            val w = p.draw.width()
            val h = p.draw.height()
            if (x < p.hit.left - w || x > p.hit.right + w || y < p.hit.top - h || y > p.hit.bottom + h) continue
            val o = aim.offset(shape, p.key.text[0].lowercaseChar())
            if (o != null) anyLearned = true
            val cx = p.draw.centerX() + (o?.first ?: 0f) * w
            val cy = p.draw.centerY() + (o?.second ?: 0f) * h
            val d = ((x - cx) / w).let { it * it } + ((y - cy) / h).let { it * it }
            if (d < bestD) { bestD = d; best = p }
        }
        return if (anyLearned) best else base
    }

    /** A letter tapped (not slid to, held or swiped): note where on it the finger landed. */
    private fun noteAim(p: Press) {
        if (!learnAim || typist.incognito || p.placed !== p.start || !aimable(p.placed)) return
        val r = p.placed.draw
        aim.record(aimShape(), p.placed.key.text[0].lowercaseChar(), (p.downX - r.centerX()) / r.width(), (p.downY - r.centerY()) / r.height())
    }

    private fun hit(x: Float, y: Float): Placed? = placed.firstOrNull { it.key.kind != KeyKind.NONE && it.hit.contains(x, y) }
        ?: placed.filter { it.key.kind != KeyKind.NONE }.minByOrNull { val dx = it.hit.centerX() - x; val dy = it.hit.centerY() - y; dx * dx + dy * dy }

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        layoutKeys()
        val pal = palette()
        canvas.drawColor(pal.bg)
        if (floating) {
            // A pixel frame round the floating board.
            paint.color = withAlpha(pal.text, 120)
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRect(0f, 0f, w, b.toFloat(), paint)
            canvas.drawRect(0f, h - b, w, h, paint)
            canvas.drawRect(0f, 0f, b.toFloat(), h, paint)
            canvas.drawRect(w - b, 0f, w, h, paint)
        }
        for (p in placed) drawKey(canvas, p, pal)
        drawTrail(canvas, pal)
        drawDust(canvas, pal)
    }

    private fun special(k: Key) = k.kind != KeyKind.CHAR && k.kind != KeyKind.SPACE && k.kind != KeyKind.ENTER

    private fun drawKey(canvas: Canvas, p: Placed, pal: KeyboardLooks.Palette) {
        val k = p.key
        val down = press?.placed === p
        val r = p.draw
        val ink = when {
            k.kind == KeyKind.ENTER -> pal.enterText
            k.bare -> pal.specialText
            special(k) -> pal.specialText
            else -> pal.text
        }
        if (!k.bare) {
            val body = when {
                k.kind == KeyKind.ENTER -> pal.enter
                special(k) || (k.kind == KeyKind.SHIFT) -> if (k.kind == KeyKind.SHIFT && typist.shift != Typist.Shift.OFF) blend(pal.special, pal.text, 0.25f) else pal.special
                else -> pal.key
            }
            val sink = if (down) b.toFloat() else 0f
            // Shadow underneath, then the cap; a pressed key sinks onto its shadow.
            if (!down) cut(canvas, r.left, r.top + b, r.right, r.bottom + b, pal.shadow)
            val face = if (down) blend(body, if (pal.text == pal.enterText) Color.WHITE else pal.text, 0.18f) else body
            if (pal.border != 0) {
                cut(canvas, r.left, r.top + sink, r.right, r.bottom + sink, if (special(k)) withAlpha(pal.border, 110) else pal.border)
                cut(canvas, r.left + b, r.top + b + sink, r.right - b, r.bottom - b + sink, face)
            } else cut(canvas, r.left, r.top + sink, r.right, r.bottom + sink, face)
            if (pal.bevel != 0) {
                paint.color = pal.bevel
                canvas.drawRect(r.left + b * 2, r.top + b + sink, r.right - b * 2, r.top + b * 2 + sink, paint)
            }
            r.offset(0f, sink)
            drawLabel(canvas, k, r, ink, pal)
            r.offset(0f, -sink)
        } else drawLabel(canvas, k, r, if (down) pal.text else withAlpha(ink, 200), pal)
    }

    /** The suggestion strip: three words, the one a space would put in in the middle. */
    private fun drawBar(canvas: Canvas, r: RectF, pal: KeyboardLooks.Palette) {
        if (searching) { drawSearchLine(canvas, r, pal); return }
        val words = typist.bar
        if (words.isEmpty() || toolsMode()) { drawTools(canvas, r, pal); return }
        val cell = r.width() / 3f
        for ((i, w) in words.withIndex()) {
            val slot = if (words.size == 1) 1 else i
            val cx = r.left + cell * slot + cell / 2
            val pick = i == typist.barPick
            text.textSize = rowHeight() * 0.3f
            val undoCell = i == 0 && typist.barUndo
            var label = if (undoCell) "\u201C$w\u201D" else if (pick && typist.barFix) w else if (!pick && typist.barFix && w == typist.word.toString()) "\u201C$w\u201D" else w
            // Long words shrink a little before they lose letters.
            while (text.measureText(label) > cell - b * 6 && text.textSize > rowHeight() * 0.21f) text.textSize *= 0.92f
            while (text.measureText(label) > cell - b * 6 && label.length > 2) label = label.dropLast(2) + "\u2026"
            if (pick && words.size > 1) {
                paint.color = withAlpha(pal.enter, if (typist.barFix) 130 else 45)
                canvas.drawRect(r.left + cell * slot + b * 2, r.top + b, r.left + cell * (slot + 1) - b * 2, r.bottom - b, paint)
            }
            text.color = if (pick && typist.barFix) pal.text else withAlpha(pal.text, if (pick || undoCell) 255 else 190)
            val baseline = r.centerY() + text.textSize * 0.36f
            canvas.drawText(label, cx, baseline, text)
            // A fix waiting for your space, or one you can take back: a pixel underline marks it.
            if ((pick && typist.barFix) || undoCell) {
                val half = minOf(text.measureText(label), cell - b * 6) / 2
                paint.color = if (undoCell) withAlpha(pal.text, 170) else pal.enter
                canvas.drawRect(cx - half, baseline + b * 1.5f, cx + half, baseline + b * 2.5f, paint)
            }
        }
        // Pixel dividers between the cells.
        paint.color = withAlpha(pal.text, 60)
        for (i in 1..2) canvas.drawRect(r.left + cell * i - b / 2, r.top + r.height() * 0.3f, r.left + cell * i + b / 2f, r.bottom - r.height() * 0.3f, paint)
    }

    /** On the emoji, GIF and clipboard pages the strip always shows its tools. */
    private fun toolsMode() = typist.mode == KeyLayouts.Mode.EMOJI || typist.mode == KeyLayouts.Mode.CLIPS || typist.mode == KeyLayouts.Mode.GIFS ||
        typist.mode == KeyLayouts.Mode.EDIT

    /** Between words the strip offers emoji, your latest copy, and the clipboard. */
    private fun drawTools(canvas: Canvas, r: RectF, pal: KeyboardLooks.Palette) {
        // Seven cells: emoji, GIFs, the latest copy (two cells wide), voice, editing, the clipboard.
        val cell = r.width() / TOOL_CELLS
        val s = maxOf(1, (rowHeight() * 0.3f / 9).toInt())
        fun icon(slot: Int, sprite: Array<String>, on: Boolean) {
            val cx = r.left + cell * slot + cell / 2
            if (on) {
                paint.color = withAlpha(pal.enter, 70)
                canvas.drawRect(cx - minOf(cell / 2, rowHeight() * 0.5f), r.top + b, cx + minOf(cell / 2, rowHeight() * 0.5f), r.bottom - b, paint)
            }
            sprite(canvas, sprite, cx, r.centerY(), s, if (on) pal.text else withAlpha(pal.text, 190))
        }
        icon(0, KeyLayouts.SMILE, typist.mode == KeyLayouts.Mode.EMOJI)
        icon(1, KeyLayouts.GIF, typist.mode == KeyLayouts.Mode.GIFS)
        if (voiceKey) icon(4, KeyLayouts.MIC, false)
        icon(5, KeyLayouts.EDIT, typist.mode == KeyLayouts.Mode.EDIT)
        if (clipboard) icon(6, KeyLayouts.CLIPBOARD, typist.mode == KeyLayouts.Mode.CLIPS)
        val fresh = if (clipboard && typist.mode != KeyLayouts.Mode.CLIPS) Clips.fresh() else null
        if (fresh != null) {
            // The latest copy as a chip: tap it to paste.
            val l = r.left + cell * 2 + b * 2
            val rr = r.left + cell * 4 - b * 2
            cut(canvas, l, r.top + b * 2, rr, r.bottom - b * 2, pal.special)
            text.textSize = rowHeight() * 0.24f
            var label = Clips.preview(fresh, 40)
            while (text.measureText(label) > rr - l - b * 6 && label.length > 2) label = label.dropLast(2) + "\u2026"
            text.color = pal.specialText
            canvas.drawText(label, (l + rr) / 2, r.centerY() + text.textSize * 0.36f, text)
        }
    }

    /** Emoji that match the search so far, for the strip (your recent ones before you type). */
    private fun liveHits(q: String): List<String> {
        if (q != liveFor) {
            liveFor = q
            live = if (q.isBlank()) recent.take(16) else Emoji.search(Emoji.names(context), q, 24)
        }
        return live
    }

    /** While searching GIFs or emoji, the strip is the search box. Emoji matches show beside it as you type. */
    private fun drawSearchLine(canvas: Canvas, r: RectF, pal: KeyboardLooks.Palette) {
        val forEmoji = searchFor == "emoji"
        val full = r
        val r = if (forEmoji) RectF(full.left, full.top, full.left + full.width() * 0.42f, full.bottom) else full
        if (forEmoji) {
            liveLeft = r.right
            liveCell = full.height() * 1.15f
            var x = liveLeft + liveCell / 2
            for (e in liveHits(searchText())) {
                if (x + liveCell / 2 > full.right) break
                drawEmoji(canvas, e, x, full.centerY(), full.height() * 0.7f)
                x += liveCell
            }
        }
        cut(canvas, r.left + b * 2, r.top + b * 2, r.right - b * 2, r.bottom - b * 2, pal.key)
        val s = maxOf(1, (rowHeight() * 0.26f / 9).toInt())
        sprite(canvas, KeyLayouts.SEARCH, r.left + rowHeight() * 0.45f, r.centerY(), s, withAlpha(pal.text, 170))
        text.textAlign = Paint.Align.LEFT
        text.textSize = rowHeight() * 0.27f
        val q = searchText()
        val x = r.left + rowHeight() * 0.85f
        var shown = q
        while (shown.isNotEmpty() && text.measureText(shown) > r.width() - rowHeight() * 1.3f) shown = shown.drop(1)
        if (q.isEmpty()) {
            text.color = withAlpha(pal.text, 130)
            canvas.drawText(if (forEmoji) "Search emoji" else gifProvider.placeholder, x + b * 3, r.centerY() + text.textSize * 0.36f, text)
        } else {
            text.color = pal.text
            canvas.drawText(shown, x, r.centerY() + text.textSize * 0.36f, text)
        }
        // A blocky cursor.
        val cx = x + (if (q.isEmpty()) 0f else text.measureText(shown)) + b
        paint.color = pal.enter
        canvas.drawRect(cx, r.centerY() - text.textSize * 0.45f, cx + b * 2, r.centerY() + text.textSize * 0.45f, paint)
        text.textAlign = Paint.Align.CENTER
    }

    private val crisp = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val emojiPaint = Paint().apply { isAntiAlias = true; textAlign = Paint.Align.CENTER }

    private fun emojiList(): List<String> = when (emojiTab) {
        -1 -> emojiHits
        0 -> recent
        else -> Emoji.CATEGORIES.getOrElse(emojiTab) { Emoji.CATEGORIES[1] }.list
    }

    private fun drawEmoji(canvas: Canvas, e: String, cx: Float, cy: Float, size: Float) {
        if (pixelEmoji) {
            // Snap the size to whole blocks of the little drawing so every pixel is the same size.
            val bmp = Emoji.pixel(e)
            val k = maxOf(1, (size / bmp.width).toInt())
            val w = bmp.width * k / 2f
            canvas.drawBitmap(bmp, null, RectF(cx - w, cy - w, cx + w, cy + w), crisp)
        } else {
            emojiPaint.textSize = size * 0.86f
            val fm = emojiPaint.fontMetrics
            canvas.drawText(e, cx, cy - (fm.ascent + fm.descent) / 2f, emojiPaint)
        }
    }

    /** Emoji grid: how many across and how big each cell is. */
    private fun gridCells(r: RectF): Triple<Int, Float, Float> {
        val cellH = rowHeight() * 0.92f
        val cols = maxOf(7, (r.width() / cellH).toInt())
        return Triple(cols, r.width() / cols, cellH)
    }

    private fun maxScroll(r: RectF): Float = when (typist.mode) {
        KeyLayouts.Mode.EMOJI -> {
            val (cols, _, cellH) = gridCells(r)
            maxOf(0f, (emojiList().size + cols - 1) / cols * cellH - r.height())
        }
        KeyLayouts.Mode.CLIPS -> maxOf(0f, Clips.all().size * clipRowH() - r.height())
        KeyLayouts.Mode.GIFS -> {
            val (cols, _, cellH) = gifCells(r)
            maxOf(0f, (gifs.size + cols - 1) / cols * cellH + rowHeight() * 0.4f - r.height())
        }
        else -> 0f
    }

    private fun drawEmojiGrid(canvas: Canvas, r: RectF, pal: KeyboardLooks.Palette) {
        val list = emojiList()
        if (list.isEmpty()) {
            note(canvas, r, pal, if (emojiTab == -1) "No emoji found for \u201C$emojiQuery\u201D." else "Emoji you use show up here.")
            return
        }
        val (cols, cellW, cellH) = gridCells(r)
        canvas.save()
        canvas.clipRect(r)
        val size = minOf(cellW, cellH) * 0.7f
        val first = (scroll / cellH).toInt() * cols
        for (i in first until list.size) {
            val y = r.top + (i / cols) * cellH - scroll
            if (y > r.bottom) break
            drawEmoji(canvas, list[i], r.left + (i % cols) * cellW + cellW / 2, y + cellH / 2, size)
        }
        canvas.restore()
        drawScrollbar(canvas, r, pal)
    }

    private fun clipRowH() = rowHeight() * 0.95f

    private fun drawClips(canvas: Canvas, r: RectF, pal: KeyboardLooks.Palette) {
        val clips = Clips.all()
        if (!clipboard) { note(canvas, r, pal, "Clipboard is off in keyboard settings."); return }
        if (clips.isEmpty()) { note(canvas, r, pal, "Nothing copied yet. Copies show here until the phone restarts."); return }
        canvas.save()
        canvas.clipRect(r)
        val h = clipRowH()
        text.textAlign = Paint.Align.LEFT
        text.textSize = rowHeight() * 0.27f
        for ((i, c) in clips.withIndex()) {
            val t = r.top + i * h - scroll
            if (t > r.bottom) break
            if (t + h < r.top) continue
            cut(canvas, r.left + b * 3, t + b * 2, r.right - b * 3, t + h - b * 2, pal.key)
            val pinned = Clips.pinned(c)
            if (pinned) sprite(canvas, KeyLayouts.PIN, r.right - b * 3 - h * 0.4f, t + h / 2, maxOf(1, (rowHeight() * 0.34f / 7).toInt()), pal.enter)
            var label = Clips.preview(c, 80)
            val room = r.width() - b * 16 - (if (pinned) h * 0.7f else 0f)
            while (text.measureText(label) > room && label.length > 2) label = label.dropLast(2) + "\u2026"
            text.color = if (c.used) withAlpha(pal.text, 170) else pal.text
            canvas.drawText(label, r.left + b * 8, t + h / 2 + text.textSize * 0.36f, text)
        }
        text.textAlign = Paint.Align.CENTER
        // A hint under the list while there's room and nothing's pinned yet.
        val after = r.top + clips.size * h - scroll
        if (clips.none { Clips.pinned(it) } && after + h <= r.bottom) note(canvas, RectF(r.left, after, r.right, after + h), pal, "Hold a clip to pin it.")
        canvas.restore()
        drawScrollbar(canvas, r, pal)
    }

    private fun drawScrollbar(canvas: Canvas, r: RectF, pal: KeyboardLooks.Palette) {
        val max = maxScroll(r)
        if (max <= 0f) return
        val len = r.height() * r.height() / (r.height() + max)
        val y = r.top + (r.height() - len) * (scroll / max)
        paint.color = withAlpha(pal.text, 90)
        canvas.drawRect(r.right - b * 2, y, r.right, y + len, paint)
    }

    private fun note(canvas: Canvas, r: RectF, pal: KeyboardLooks.Palette, msg: String) {
        text.textSize = rowHeight() * 0.26f
        text.color = withAlpha(pal.text, 170)
        var line = msg
        while (text.measureText(line) > r.width() - b * 8 && line.length > 2) line = line.dropLast(2) + "\u2026"
        canvas.drawText(line, r.centerX(), r.centerY(), text)
    }

    /** The finger's path while swiping, as a fading line of pixels. */
    private fun drawTrail(canvas: Canvas, pal: KeyboardLooks.Palette) {
        val p = press ?: return
        if (!p.gesture || !trail) return
        val pts = p.path
        val n = pts.size
        val s = b * 2f
        val from = maxOf(0, n - 90)
        for (i in from until n) {
            val age = (n - i).toFloat() / (n - from)
            paint.color = withAlpha(pal.enter, (230 * (1 - age * 0.85f)).toInt())
            val (x, y) = pts[i]
            // Snap to the pixel grid so the trail looks drawn, not smeared.
            val gx = (x / s).toInt() * s
            val gy = (y / s).toInt() * s
            canvas.drawRect(gx - s, gy - s, gx + s, gy + s, paint)
        }
    }

    /** A box with its corners nipped off: the pixel way to round a key. */
    private fun cut(canvas: Canvas, l: Float, t: Float, r: Float, bt: Float, color: Int) {
        paint.color = color
        canvas.drawRect(l + b, t, r - b, bt, paint)
        canvas.drawRect(l, t + b, r, bt - b, paint)
    }

    private fun drawLabel(canvas: Canvas, k: Key, r: RectF, ink: Int, pal: KeyboardLooks.Palette) {
        when (k.kind) {
            KeyKind.SUGGEST -> { drawBar(canvas, r, pal); return }
            KeyKind.EMOJI_GRID -> { drawEmojiGrid(canvas, r, pal); return }
            KeyKind.CLIP_LIST -> { drawClips(canvas, r, pal); return }
            KeyKind.GIF_GRID -> { drawGifs(canvas, r, pal); return }
            KeyKind.GRIP -> {
                // Two rows of pixel dots: something to get hold of.
                paint.color = withAlpha(ink, 150)
                val s = b * 2f
                var x = r.centerX() - s * 9
                while (x <= r.centerX() + s * 8) {
                    canvas.drawRect(x, r.centerY() - s * 1.5f, x + s, r.centerY() - s * 0.5f, paint)
                    canvas.drawRect(x + s, r.centerY() + s * 0.5f, x + s * 2, r.centerY() + s * 1.5f, paint)
                    x += s * 2
                }
                return
            }
            KeyKind.EMOJI_SEARCH -> {
                if (emojiTab == -1) {
                    paint.color = withAlpha(pal.enter, 80)
                    canvas.drawRect(r.left + b, r.top + b, r.right - b, r.bottom - b, paint)
                }
                sprite(canvas, KeyLayouts.SEARCH, r.centerX(), r.centerY(), maxOf(1, (rowHeight() * 0.3f / 9).toInt()), ink)
                return
            }
            KeyKind.EDIT -> {
                if (k.text == "select" && editSelect) {
                    paint.color = withAlpha(pal.enter, 110)
                    canvas.drawRect(r.left + b * 2, r.top + b * 2, r.right - b * 2, r.bottom - b * 2, paint)
                }
                val arrow = when (k.text) {
                    "left" -> KeyLayouts.ARROW_LEFT
                    "right" -> KeyLayouts.ARROW_RIGHT
                    "up" -> KeyLayouts.ARROW_UP
                    "down" -> KeyLayouts.ARROW_DOWN
                    else -> null
                }
                if (arrow != null) { sprite(canvas, arrow, r.centerX(), r.centerY(), maxOf(1, (rowHeight() * 0.42f / 7).toInt()), ink); return }
                text.textSize = rowHeight() * 0.24f
                text.color = ink
                var label = k.alts
                while (text.measureText(label) > r.width() - b * 4 && label.length > 2) label = label.dropLast(2) + "\u2026"
                canvas.drawText(label, r.centerX(), r.centerY() + text.textSize * 0.36f, text)
                return
            }
            KeyKind.EMOJI_TAB -> {
                val i = k.text.toInt()
                if (i == emojiTab) {
                    paint.color = withAlpha(pal.enter, 80)
                    canvas.drawRect(r.left + b, r.top + b, r.right - b, r.bottom - b, paint)
                    paint.color = pal.enter
                    canvas.drawRect(r.left + b * 2, r.bottom - b * 2, r.right - b * 2, r.bottom - b, paint)
                }
                if (i == 0) sprite(canvas, KeyLayouts.CLOCK, r.centerX(), r.centerY(), maxOf(1, (rowHeight() * 0.3f / 9).toInt()), ink)
                else drawEmoji(canvas, Emoji.CATEGORIES[i].icon, r.centerX(), r.centerY(), minOf(r.width(), r.height()) * 0.55f)
                return
            }
            else -> {}
        }
        val sprite = when (k.kind) {
            KeyKind.SHIFT -> when (typist.shift) {
                Typist.Shift.OFF -> KeyLayouts.SHIFT
                Typist.Shift.ONCE -> KeyLayouts.SHIFT_ON
                Typist.Shift.LOCK -> KeyLayouts.SHIFT_LOCK
            }
            KeyKind.BACK -> KeyLayouts.BACK
            KeyKind.GLOBE -> KeyLayouts.GLOBE
            KeyKind.GEAR -> KeyLayouts.GEAR
            KeyKind.HIDE -> KeyLayouts.HIDE
            KeyKind.EMOJI -> KeyLayouts.SMILE
            KeyKind.ENTER -> when (KeyLayouts.enter(typist.editor)) {
                KeyLayouts.Enter.SEARCH -> KeyLayouts.SEARCH
                KeyLayouts.Enter.SEND -> KeyLayouts.SEND
                KeyLayouts.Enter.DONE -> KeyLayouts.DONE
                KeyLayouts.Enter.NEXT -> KeyLayouts.NEXT
                KeyLayouts.Enter.GO -> null
                KeyLayouts.Enter.NEWLINE -> KeyLayouts.NEWLINE
            }
            else -> null
        }
        if (sprite != null) {
            val s = maxOf(1, (rowHeight() * 0.36f / 9).toInt())
            sprite(canvas, sprite, r.centerX(), r.centerY(), s, ink)
            return
        }
        val label = when (k.kind) {
            KeyKind.ENTER -> "GO"
            KeyKind.SPACE -> if (typist.mode == KeyLayouts.Mode.NUMBERS) "" else typist.language
            KeyKind.GIF_SEARCH -> if (gifQuery.isEmpty()) "Search GIFs" else "\u201C$gifQuery\u201D"
            KeyKind.CHAR -> typist.shown(k.text)
            else -> k.text
        }
        if (label.isEmpty()) return
        val small = k.kind != KeyKind.CHAR || label.length > 1
        text.textSize = rowHeight() * (if (k.kind == KeyKind.SPACE) 0.22f else if (small) 0.27f else 0.4f)
        text.color = if (k.kind == KeyKind.SPACE) withAlpha(ink, 150) else ink
        canvas.drawText(label, r.centerX(), r.centerY() + text.textSize * 0.36f, text)
        // A small mark where holding a key offers more.
        if (k.alts.isNotEmpty() && k.kind == KeyKind.CHAR && k.w <= 1f) {
            paint.color = withAlpha(ink, 110)
            canvas.drawRect(r.right - b * 4, r.top + b * 3, r.right - b * 3, r.top + b * 4, paint)
        }
    }

    private fun sprite(canvas: Canvas, rows: Array<String>, cx: Float, cy: Float, s: Int, color: Int) {
        val w = rows.maxOf { it.length } * s
        val left = (cx - w / 2f).toInt()
        val top = (cy - rows.size * s / 2f).toInt()
        paint.color = color
        for ((ri, row) in rows.withIndex()) for ((ci, ch) in row.withIndex()) {
            if (ch != '#') continue
            canvas.drawRect((left + ci * s).toFloat(), (top + ri * s).toFloat(), (left + ci * s + s).toFloat(), (top + ri * s + s).toFloat(), paint)
        }
    }

    // A little pixel dust where a key was let go.
    private class Puff(val x: Float, val y: Float, val at: Long)
    private val puffs = ArrayList<Puff>()

    private fun drawDust(canvas: Canvas, pal: KeyboardLooks.Palette) {
        if (puffs.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        puffs.removeAll { now - it.at > 200 }
        val s = b * 2f
        for (p in puffs) {
            val t = (now - p.at) / 200f
            paint.color = withAlpha(pal.text, (160 * (1 - t)).toInt())
            for ((dx, dy) in listOf(-1f to -0.4f, 1f to -0.4f, -0.6f to -1f, 0.6f to -1f)) {
                val x = p.x + dx * t * s * 5
                val y = p.y + dy * t * s * 4
                canvas.drawRect(x, y, x + s, y + s, paint)
            }
        }
        if (puffs.isNotEmpty()) postInvalidateOnAnimation()
    }

    // ------------------------------------------------------------------ touch

    private class Press(val id: Int, var placed: Placed, val downX: Float, val downY: Float) {
        /** The key the finger first landed on, before any slide. */
        val start = placed
        var held = false
        /** Where the finger has been, when a swipe could start here. */
        var path = ArrayList<Pair<Float, Float>>()
        var gesture = false
        var dragging = false
        var anchorX = downX
        var altIndex = 0
        var repeats = 0
        /** Where the finger was on the screen, while dragging the floating keyboard. */
        var rawX = Float.NaN
        var rawY = Float.NaN
    }
    private var press: Press? = null
    private val preview = KeyPreview(context)

    private val holdTimer = Runnable { onHold() }
    private val repeatTimer = object : Runnable {
        override fun run() {
            val p = press ?: return
            p.repeats++
            typist.delete(word = p.repeats > 14) // after a while, a word at a time
            feedback(KeyKind.BACK)
            postDelayed(this, if (p.repeats > 14) REPEAT_MS * 3 else REPEAT_MS)
        }
    }

    /** Holding an arrow on the editing page keeps it going. */
    private val editRepeat = object : Runnable {
        override fun run() {
            val p = press ?: return
            typist.edit(p.placed.key.text, editSelect)
            feedback(KeyKind.NONE)
            invalidate()
            postDelayed(this, 70L)
        }
    }

    private fun cancelTimers() {
        removeCallbacks(holdTimer)
        removeCallbacks(repeatTimer)
        removeCallbacks(editRepeat)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger landing finishes the first key: fast two-thumb typing.
                press?.let { finish(it, true) }
                val i = e.actionIndex
                begin(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> press?.let { p ->
                val i = e.findPointerIndex(p.id)
                if (i >= 0 && p.placed.key.kind == KeyKind.GRIP) {
                    // The board moves under the finger, so go by where the finger is on the screen.
                    val rx = e.rawX
                    val ry = e.rawY
                    if (p.rawX.isNaN()) { p.rawX = rx; p.rawY = ry }
                    host.moveFloat(rx - p.rawX, ry - p.rawY, false)
                    p.rawX = rx
                    p.rawY = ry
                    p.dragging = true
                } else if (i >= 0) {
                    if (p.path.isNotEmpty()) for (h in 0 until e.historySize) p.path += e.getHistoricalX(i, h) to e.getHistoricalY(i, h)
                    move(p, e.getX(i), e.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id = e.getPointerId(e.actionIndex)
                press?.takeIf { it.id == id }?.let { finish(it, true) }
            }
            MotionEvent.ACTION_CANCEL -> press?.let { finish(it, false) }
        }
        return true
    }

    // ------------------------------------------------------------------ screen readers

    /** Something to touch, as a screen reader sees it. [lift]: letting go over it types it. */
    internal class Spot(val name: String, val at: RectF, val lift: Boolean)

    /** Every key with a name, the word strip, emoji and clips cut into the pieces you'd tap. */
    internal fun spots(): List<Spot> {
        layoutKeys()
        val out = mutableListOf<Spot>()
        for (p in placed) {
            val k = p.key
            val r = p.hit
            val name = when (k.kind) {
                KeyKind.NONE, KeyKind.GRIP -> continue
                KeyKind.CHAR -> KeyNames.of(typist.shown(k.text))
                KeyKind.SPACE -> "Space"
                KeyKind.BACK -> "Delete"
                KeyKind.SHIFT -> "Shift"
                KeyKind.ENTER -> "Enter"
                KeyKind.SYM -> "Symbols"
                KeyKind.SYM2 -> "More symbols"
                KeyKind.ABC -> "Letters"
                KeyKind.GLOBE -> "Next keyboard"
                KeyKind.GEAR -> "Keyboard settings"
                KeyKind.HIDE -> if (searching) "Close search" else "Hide keyboard"
                KeyKind.EMOJI -> "Emoji"
                KeyKind.EMOJI_SEARCH -> "Search emoji"
                KeyKind.GIF_SEARCH -> "Search GIFs"
                KeyKind.CLEAR -> "Clear clipboard"
                KeyKind.SIDE -> "Move keys to the other side"
                KeyKind.FULL -> "Full-size keyboard"
                KeyKind.EMOJI_TAB -> "Emoji group ${k.text.toInt() + 1}"
                KeyKind.EDIT -> KeyNames.edit(k.text)
                KeyKind.SUGGEST -> {
                    val words = typist.bar
                    if (searching) out += Spot("Close search", r, false)
                    else if (words.isEmpty() || toolsMode()) {
                        val w = r.width() / TOOL_CELLS
                        KeyNames.TOOLS.forEachIndexed { i, n -> out += Spot(n, RectF(r.left + i * w, r.top, r.left + (i + 1) * w, r.bottom), false) }
                    } else {
                        val w = r.width() / 3f
                        words.take(3).forEachIndexed { i, word ->
                            val slot = if (words.size == 1) 1 else i
                            out += Spot("$word, suggestion", RectF(r.left + slot * w, r.top, r.left + (slot + 1) * w, r.bottom), false)
                        }
                    }
                    continue
                }
                KeyKind.EMOJI_GRID -> {
                    val g = p.draw
                    val (cols, cellW, cellH) = gridCells(g)
                    emojiList().forEachIndexed { i, e -> cell(g, i, cols, cellW, cellH)?.let { out += Spot(e, it, false) } }
                    continue
                }
                KeyKind.GIF_GRID -> {
                    val g = p.draw
                    val (cols, cellW, cellH) = gifCells(g)
                    gifs.indices.forEach { i -> cell(g, i, cols, cellW, cellH)?.let { out += Spot("GIF ${i + 1}", it, false) } }
                    continue
                }
                KeyKind.CLIP_LIST -> {
                    val g = p.draw
                    Clips.all().forEachIndexed { i, c -> cell(g, i, 1, g.width(), clipRowH())?.let { out += Spot("Paste ${c.text.take(60)}", it, false) } }
                    continue
                }
            }
            val typing = k.kind in setOf(KeyKind.CHAR, KeyKind.SPACE, KeyKind.BACK, KeyKind.SHIFT, KeyKind.ENTER, KeyKind.SYM, KeyKind.SYM2, KeyKind.ABC)
            out += Spot(name, r, typing)
        }
        return out
    }

    /** Where item [i] of a scrolled grid is on screen; null if it's scrolled out of sight. */
    private fun cell(g: RectF, i: Int, cols: Int, w: Float, h: Float): RectF? {
        val top = g.top + (i / cols) * h - scroll
        if (top + h / 2 < g.top || top + h / 2 > g.bottom) return null
        val left = g.left + (i % cols) * w
        return RectF(left, maxOf(top, g.top), left + w, minOf(top + h, g.bottom))
    }

    /** Press whatever is at the middle of [s], as a finger would. */
    internal fun press(s: Spot) {
        press?.let { finish(it, false) }
        begin(SPOKEN, s.at.centerX(), s.at.centerY(), exact = true)
        press?.let { finish(it, true) }
        nodes.sendAccessibilityEventForChange()
    }

    private inner class Nodes : android.view.accessibility.AccessibilityNodeProvider() {
        var focused = -1

        override fun createAccessibilityNodeInfo(id: Int): android.view.accessibility.AccessibilityNodeInfo? {
            val me = this@KeyboardView
            val spots = spots()
            if (id == HOST_VIEW_ID) {
                @Suppress("DEPRECATION")
                val info = android.view.accessibility.AccessibilityNodeInfo.obtain(me)
                onInitializeAccessibilityNodeInfo(info)
                spots.indices.forEach { info.addChild(me, it) }
                return info
            }
            val s = spots.getOrNull(id) ?: return null
            @Suppress("DEPRECATION")
            val info = android.view.accessibility.AccessibilityNodeInfo.obtain(me, id)
            info.packageName = context.packageName
            info.className = "android.widget.Button"
            info.contentDescription = s.name
            info.setParent(me)
            val b = android.graphics.Rect().also { s.at.roundOut(it) }
            @Suppress("DEPRECATION")
            info.setBoundsInParent(b)
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            b.offset(loc[0], loc[1])
            info.setBoundsInScreen(b)
            info.isEnabled = true
            info.isClickable = true
            info.isVisibleToUser = isShown
            info.isAccessibilityFocused = focused == id
            info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            info.addAction(if (focused == id) android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                else android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)
            return info
        }

        override fun performAction(id: Int, action: Int, args: android.os.Bundle?): Boolean {
            if (id == HOST_VIEW_ID) return this@KeyboardView.performAccessibilityAction(action, args)
            val s = spots().getOrNull(id) ?: return false
            return when (action) {
                android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK -> { press(s); true }
                android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                    if (focused == id) return false
                    focused = id
                    tell(id, android.view.accessibility.AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED, s.name)
                    true
                }
                android.view.accessibility.AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                    if (focused != id) return false
                    focused = -1
                    tell(id, android.view.accessibility.AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED, s.name)
                    true
                }
                else -> false
            }
        }

        fun tell(id: Int, type: Int, name: String) {
            if (!listened()) return
            @Suppress("DEPRECATION")
            val e = android.view.accessibility.AccessibilityEvent.obtain(type)
            e.setSource(this@KeyboardView, id)
            e.packageName = context.packageName
            e.className = "android.widget.Button"
            e.contentDescription = name
            parent?.requestSendAccessibilityEvent(this@KeyboardView, e)
        }

        /** The keys changed (symbols, suggestions): have them read again. */
        fun sendAccessibilityEventForChange() {
            if (listened()) this@KeyboardView.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        }
    }

    private val nodes = Nodes()
    private val a11y by lazy { context.getSystemService(android.view.accessibility.AccessibilityManager::class.java) }
    private fun listened() = a11y?.isEnabled == true
    private var hovered = -1

    override fun getAccessibilityNodeProvider(): android.view.accessibility.AccessibilityNodeProvider = nodes

    /** Exploring by touch: each key is spoken as the finger reaches it, and lifting types it. */
    override fun onHoverEvent(e: MotionEvent): Boolean {
        if (a11y?.isTouchExplorationEnabled != true) return super.onHoverEvent(e)
        val spots = spots()
        val now = spots.indexOfFirst { it.at.contains(e.x, e.y) }
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> if (now != hovered) {
                spots.getOrNull(hovered)?.let { nodes.tell(hovered, android.view.accessibility.AccessibilityEvent.TYPE_VIEW_HOVER_EXIT, it.name) }
                hovered = now
                spots.getOrNull(now)?.let { nodes.tell(now, android.view.accessibility.AccessibilityEvent.TYPE_VIEW_HOVER_ENTER, it.name) }
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                val s = spots.getOrNull(hovered)
                if (s != null) nodes.tell(hovered, android.view.accessibility.AccessibilityEvent.TYPE_VIEW_HOVER_EXIT, s.name)
                hovered = -1
                if (s != null && s.lift && now >= 0 && spots[now] === s) press(s)
            }
        }
        return true
    }

    private fun begin(id: Int, x: Float, y: Float, exact: Boolean = false) {
        layoutKeys()
        val p = (if (exact) hit(x, y) else aimedHit(x, y)) ?: return
        val pr = Press(id, p, x, y)
        if (p.key.kind == KeyKind.CHAR && swipe && typist.mode == KeyLayouts.Mode.LETTERS && typist.wordHelp) pr.path += x to y
        press = pr
        val scrolls = p.key.kind == KeyKind.EMOJI_GRID || p.key.kind == KeyKind.CLIP_LIST || p.key.kind == KeyKind.GIF_GRID
        if (scrolls) pr.anchorX = scroll else feedback(p.key.kind)
        when (p.key.kind) {
            KeyKind.BACK -> {
                typist.delete()
                postDelayed(repeatTimer, REPEAT_START_MS)
            }
            KeyKind.SHIFT -> typist.tapShift()
            KeyKind.CHAR -> {
                showPreview(p)
                postDelayed(holdTimer, HOLD_MS)
            }
            KeyKind.SPACE -> postDelayed(holdTimer, HOLD_MS + 200)
            KeyKind.CLIP_LIST -> postDelayed(holdTimer, HOLD_MS + 100)
            KeyKind.EDIT -> if (p.key.text in ARROWS) {
                typist.edit(p.key.text, editSelect)
                postDelayed(editRepeat, REPEAT_START_MS)
            }
            else -> {}
        }
        invalidate()
    }

    private fun move(p: Press, x: Float, y: Float) {
        val k = p.placed.key
        if (k.kind == KeyKind.EMOJI_GRID || k.kind == KeyKind.CLIP_LIST || k.kind == KeyKind.GIF_GRID) {
            // Drag the grid or list up and down; anchorX holds where the scroll started.
            if (!p.dragging && abs(y - p.downY) > rowHeight() * 0.2f) { p.dragging = true; removeCallbacks(holdTimer) }
            if (p.dragging) {
                scroll = (p.anchorX - (y - p.downY)).coerceIn(0f, maxScroll(p.placed.draw))
                invalidate()
            }
            return
        }
        if (p.path.isNotEmpty()) {
            p.path += x to y
            if (!p.gesture && !p.held && kotlin.math.hypot(x - p.downX, y - p.downY) > p.placed.hit.width() * 0.8f) {
                // Far enough off the first key: this is a swipe, not a tap.
                p.gesture = true
                removeCallbacks(holdTimer)
                preview.dismiss()
            }
            if (p.gesture) { invalidate(); return }
        }
        if (k.kind == KeyKind.BACK) {
            val step = p.placed.hit.width() * 0.75f
            if (!p.dragging && p.downX - x > step * 0.6f) {
                p.dragging = true
                removeCallbacks(repeatTimer)
                typist.beginWordWipe()
            }
            if (p.dragging) {
                val n = ((p.downX - x) / step + 0.4f).toInt().coerceAtLeast(0)
                val was = typist.wiping
                typist.wipeWords(n)
                if (typist.wiping != was) feedback(KeyKind.NONE)
            }
            return
        }
        if (k.kind == KeyKind.SPACE) {
            val step = p.placed.hit.width() / 12f
            if (!p.dragging && abs(x - p.downX) > step * 1.5f) {
                p.dragging = true
                removeCallbacks(holdTimer)
                p.anchorX = x
            }
            if (p.dragging) {
                val steps = ((x - p.anchorX) / step).toInt()
                if (steps != 0) {
                    typist.moveCursor(steps)
                    p.anchorX += steps * step
                    feedback(KeyKind.NONE)
                }
            }
            return
        }
        if (p.held && preview.alts.isNotEmpty()) {
            val idx = preview.indexAt(x)
            if (idx != p.altIndex) {
                p.altIndex = idx
                preview.select(idx)
            }
            return
        }
        if (k.kind == KeyKind.CHAR && !p.held) {
            // Sliding onto a neighbour retargets, as long as it's another letter.
            val now = hit(x, y)
            if (now != null && now !== p.placed && now.key.kind == KeyKind.CHAR) {
                p.placed = now
                removeCallbacks(holdTimer)
                postDelayed(holdTimer, HOLD_MS)
                showPreview(now)
                invalidate()
            }
        }
    }

    private fun onHold() {
        val p = press ?: return
        val k = p.placed.key
        when {
            k.kind == KeyKind.CLIP_LIST && !p.dragging -> {
                // Hold a clip to pin it (or unpin it).
                p.held = true
                val i = ((p.downY - p.placed.draw.top + scroll) / clipRowH()).toInt()
                val c = Clips.all().getOrNull(i) ?: return
                if (Clips.togglePin(c)) feedback(KeyKind.CHAR)
                else Pixel.say(context, "Hidden copies, like passwords, can't be pinned.")
                invalidate()
            }
            k.kind == KeyKind.SPACE && !p.dragging -> {
                p.held = true
                host.pickKeyboard()
            }
            k.kind == KeyKind.CHAR && k.text == "," && typist.mode == KeyLayouts.Mode.LETTERS -> {
                p.held = true
                preview.dismiss()
                host.openSettings()
            }
            k.kind == KeyKind.CHAR && k.alts.isNotEmpty() -> {
                p.held = true
                feedback(KeyKind.NONE)
                val alts = k.alts.map { typist.shown(it.toString()) }
                showAlts(p.placed, alts)
            }
        }
    }

    private fun finish(p: Press, commit: Boolean) {
        cancelTimers()
        press = null
        val k = p.placed.key
        if (k.kind == KeyKind.GRIP) {
            host.moveFloat(0f, 0f, true)
            invalidate()
            return
        }
        if (k.kind == KeyKind.BACK && p.dragging) {
            typist.endWordWipe(commit)
            invalidate()
            return
        }
        if (commit && p.gesture) {
            swipeWord(p)
            preview.dismiss()
            invalidate()
            return
        }
        if (commit) when (k.kind) {
            KeyKind.CHAR -> when {
                p.held && preview.alts.isNotEmpty() -> typist.type(preview.alts[p.altIndex.coerceIn(0, preview.alts.size - 1)])
                !p.held -> { if (p.id != SPOKEN) noteAim(p); typist.type(k.text) }
            }
            KeyKind.SPACE -> if (!p.dragging && !p.held) typist.type(" ")
            KeyKind.ENTER -> if (searching) endSearch(true) else typist.enter()
            KeyKind.SYM -> { typist.mode = KeyLayouts.Mode.SYMBOLS; requestLayout() }
            KeyKind.SYM2 -> { typist.mode = KeyLayouts.Mode.SYMBOLS2; requestLayout() }
            KeyKind.ABC -> {
                typist.mode = KeyLayouts.Mode.LETTERS
                editSelect = false
                typist.endSelect()
                typist.recap()
                typist.refreshBar()
                requestLayout()
            }
            KeyKind.EMOJI_SEARCH -> beginSearch("emoji")
            KeyKind.EDIT -> when (k.text) {
                in ARROWS -> {} // done as the finger went down
                "select" -> { editSelect = !editSelect; if (!editSelect) typist.endSelect() }
                else -> {
                    typist.edit(k.text, editSelect)
                    if (k.text == "copy" || k.text == "cut" || k.text == "paste") editSelect = false
                    if (k.text == "copy") Pixel.say(context, "Copied.")
                }
            }
            KeyKind.GLOBE -> host.nextKeyboard()
            KeyKind.SIDE -> switchOneHand(if (oneHand == "left") "right" else "left")
            KeyKind.FULL -> switchOneHand("off")
            KeyKind.GRIP -> {}
            KeyKind.GEAR -> host.openSettings()
            KeyKind.HIDE -> { if (searching) endSearch(false); host.hide() }
            KeyKind.SUGGEST -> {
                val slot = ((p.downX - p.placed.hit.left) / (p.placed.hit.width() / 3f)).toInt().coerceIn(0, 2)
                val words = typist.bar
                if (searching && searchFor == "emoji" && p.downX >= liveLeft) {
                    live.getOrNull(((p.downX - liveLeft) / liveCell).toInt())?.let { useEmoji(it, intoApp = true) }
                }
                else if (searching) endSearch(false)
                else if (words.isEmpty() || toolsMode()) tool(((p.downX - p.placed.hit.left) / (p.placed.hit.width() / TOOL_CELLS)).toInt().coerceIn(0, TOOL_CELLS.toInt() - 1))
                else {
                    val i = if (words.size == 1) (if (slot == 1) 0 else -1) else slot
                    if (i in words.indices) typist.pick(i)
                }
            }
            KeyKind.EMOJI -> { if (searching) endSearch(false); openEmoji() }
            KeyKind.GIF_SEARCH -> beginSearch()
            KeyKind.GIF_GRID -> if (!p.dragging) {
                if (gifKey.isEmpty()) host.openSettings()
                else {
                    val r = p.placed.draw
                    val (cols, cellW, cellH) = gifCells(r)
                    val col = ((p.downX - r.left) / cellW).toInt()
                    val i = ((p.downY - r.top + scroll) / cellH).toInt() * cols + col
                    if (col in 0 until cols) gifs.getOrNull(i)?.let { sendGif(it) }
                }
            }
            KeyKind.EMOJI_TAB -> { emojiTab = k.text.toInt(); scroll = 0f }
            KeyKind.EMOJI_GRID -> if (!p.dragging) {
                val r = p.placed.draw
                val (cols, cellW, cellH) = gridCells(r)
                val col = ((p.downX - r.left) / cellW).toInt()
                val i = ((p.downY - r.top + scroll) / cellH).toInt() * cols + col
                emojiList().getOrNull(i)?.takeIf { col in 0 until cols }?.let { useEmoji(it, intoApp = false) }
            }
            KeyKind.CLIP_LIST -> if (!p.dragging && !p.held) {
                val i = ((p.downY - p.placed.draw.top + scroll) / clipRowH()).toInt()
                Clips.all().getOrNull(i)?.let { paste(it) }
            }
            KeyKind.CLEAR -> { Clips.clear(); scroll = 0f }
            else -> {}
        }
        preview.dismiss()
        if (commit && motion && !k.bare && k.kind != KeyKind.SHIFT) {
            puffs += Puff(p.placed.draw.centerX(), p.placed.draw.bottom - b * 3, SystemClock.uptimeMillis())
        }
        invalidate()
    }

    /** Put an emoji in. From the search strip it goes straight to the app, past the search box. */
    private fun useEmoji(e: String, intoApp: Boolean) {
        if (intoApp) host.connection()?.commitText(e, 1) else typist.insert(e)
        feedback(KeyKind.CHAR)
        if (!typist.incognito) {
            recent = Emoji.used(recent, e)
            Prefs(context).kbEmojiRecent = recent
        }
    }

    private fun openEmoji() {
        typist.mode = KeyLayouts.Mode.EMOJI
        emojiTab = if (recent.isEmpty()) 1 else 0
        scroll = 0f
        requestLayout()
    }

    private fun paste(c: Clips.Clip) {
        typist.insert(c.text)
        c.used = true
        feedback(KeyKind.CHAR)
        if (typist.mode == KeyLayouts.Mode.CLIPS) { typist.mode = KeyLayouts.Mode.LETTERS; typist.recap(); requestLayout() }
    }

    private fun openEdit() {
        typist.finishWord(autocorrect = false)
        typist.mode = KeyLayouts.Mode.EDIT
        editSelect = false
        typist.endSelect()
        typist.refreshBar()
        requestLayout()
    }

    /** The strip between words: emoji, GIFs, the latest copy, voice, editing, the clipboard. Tapping an open one closes it. */
    private fun tool(slot: Int) {
        val back = { typist.mode = KeyLayouts.Mode.LETTERS; typist.recap(); typist.refreshBar(); requestLayout() }
        when (slot) {
            0 -> if (typist.mode == KeyLayouts.Mode.EMOJI) back() else openEmoji()
            1 -> if (typist.mode == KeyLayouts.Mode.GIFS) back() else openGifs()
            2, 3 -> if (clipboard && typist.mode != KeyLayouts.Mode.CLIPS) Clips.fresh()?.let { paste(it) }
            4 -> if (voiceKey && !host.voice()) Pixel.say(context, "No voice typing is turned on. Add Google voice typing (or another) in Android's keyboard settings.")
            5 -> if (typist.mode == KeyLayouts.Mode.EDIT) back() else openEdit()
            6 -> if (!clipboard) Pixel.say(context, "The clipboard is off. Turn it on in keyboard settings.")
                else if (typist.mode == KeyLayouts.Mode.CLIPS) back()
                else { typist.mode = KeyLayouts.Mode.CLIPS; scroll = 0f; requestLayout() }
        }
        feedback(KeyKind.NONE)
    }

    // ------------------------------------------------------------------ GIFs

    private var gifKey = ""
    internal var gifProvider = Gifs.Provider.GIPHY
    private var klipyCustomer = ""
    /** Which service and key the GIFs on show came from, so a change starts afresh. */
    private var gifsFrom = ""
    private var gifs: List<Gifs.Gif> = emptyList()
    /** A sentence shown instead of GIFs: no key, no connection, nothing found. */
    private var gifNote: String? = null
    private var gifLoading = false
    internal var gifQuery = ""
    private val gifPics = HashMap<String, android.graphics.drawable.Drawable>()
    private val gifPending = HashSet<String>()
    private val gifPool by lazy { java.util.concurrent.Executors.newFixedThreadPool(3) { r -> Thread(r).apply { isDaemon = true } } }
    /** Moving GIFs ask for a redraw each frame through this. */
    private val gifRedraw = object : android.graphics.drawable.Drawable.Callback {
        override fun invalidateDrawable(who: android.graphics.drawable.Drawable) { if (typist.mode == KeyLayouts.Mode.GIFS) postInvalidateOnAnimation() }
        override fun scheduleDrawable(who: android.graphics.drawable.Drawable, what: Runnable, `when`: Long) { postDelayed(what, `when` - SystemClock.uptimeMillis()) }
        override fun unscheduleDrawable(who: android.graphics.drawable.Drawable, what: Runnable) { removeCallbacks(what) }
    }

    internal fun openGifs() {
        typist.mode = KeyLayouts.Mode.GIFS
        scroll = 0f
        requestLayout()
        val from = "${gifProvider.key}|$gifKey"
        if (from != gifsFrom) { gifsFrom = from; gifs = emptyList(); gifPics.clear(); gifPending.clear(); gifNote = null; gifQuery = "" }
        if (gifKey.isEmpty()) gifNote = "GIFs need a ${gifProvider.label} key. Tap here to add it in keyboard settings."
        else if (gifs.isEmpty() && !gifLoading) loadGifs(gifQuery)
    }

    private fun loadGifs(q: String) {
        gifLoading = true
        gifNote = null
        gifQuery = q.trim()
        gifs = emptyList()
        gifPics.clear()
        gifPending.clear()
        scroll = 0f
        invalidate()
        val key = gifKey
        val provider = gifProvider
        val customer = klipyCustomer
        val query = gifQuery
        gifPool.execute {
            val (list, note) = try {
                Gifs.search(provider, key, query, customer).let { it to (if (it.isEmpty()) "No GIFs found for \u201C$query\u201D." else null) }
            } catch (e: Gifs.GifError) {
                emptyList<Gifs.Gif>() to e.message
            } catch (e: Exception) {
                emptyList<Gifs.Gif>() to "No connection. GIFs need the internet."
            }
            post {
                if (query != gifQuery) return@post
                gifs = list
                gifNote = note
                gifLoading = false
                invalidate()
            }
        }
    }

    private fun beginSearch(kind: String = "gif") {
        if (kind == "gif" && gifKey.isEmpty()) { host.openSettings(); return }
        searchFor = kind
        liveFor = null
        searching = true
        searchBox.editable?.clear()
        typist.start(EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        })
        builtFor = ""
        requestLayout()
    }

    internal fun endSearch(run: Boolean) {
        val q = searchText()
        searching = false
        typist.start(realEditor)
        if (searchFor == "emoji") {
            typist.mode = KeyLayouts.Mode.EMOJI
            if (run && q.isNotBlank()) {
                emojiQuery = q.trim()
                emojiHits = Emoji.search(Emoji.names(context), q)
                emojiTab = -1
                scroll = 0f
            }
        } else typist.mode = KeyLayouts.Mode.GIFS
        builtFor = ""
        requestLayout()
        if (run && searchFor == "gif") loadGifs(q)
    }

    private fun gifCells(r: RectF): Triple<Int, Float, Float> {
        val cols = maxOf(2, (r.width() / Pixel.dpi(context, 130)).toInt())
        val w = r.width() / cols
        return Triple(cols, w, w * 0.72f)
    }

    private fun drawGifs(canvas: Canvas, r: RectF, pal: KeyboardLooks.Palette) {
        gifNote?.let { noteLines(canvas, r, pal, it); return }
        if (gifLoading) { note(canvas, r, pal, "Loading GIFs\u2026"); return }
        val (cols, cellW, cellH) = gifCells(r)
        canvas.save()
        canvas.clipRect(r)
        val first = (scroll / cellH).toInt() * cols
        for (i in first until gifs.size) {
            val g = gifs[i]
            val l = r.left + (i % cols) * cellW
            val t = r.top + (i / cols) * cellH - scroll
            if (t > r.bottom) break
            val cell = RectF(l + b, t + b, l + cellW - b, t + cellH - b)
            paint.color = pal.key
            canvas.drawRect(cell, paint)
            val d = gifPics[g.id]
            if (d == null) { loadThumb(g); continue }
            // Fill the cell, cropping the edges, like a photo grid.
            val iw = maxOf(1, d.intrinsicWidth).toFloat()
            val ih = maxOf(1, d.intrinsicHeight).toFloat()
            val k = maxOf(cell.width() / iw, cell.height() / ih)
            val w = iw * k
            val h = ih * k
            d.setBounds((cell.centerX() - w / 2).toInt(), (cell.centerY() - h / 2).toInt(), (cell.centerX() + w / 2).toInt(), (cell.centerY() + h / 2).toInt())
            canvas.save()
            canvas.clipRect(cell)
            d.draw(canvas)
            canvas.restore()
        }
        canvas.restore()
        // Both services ask for their name on anything using their search.
        text.textSize = rowHeight() * 0.18f
        val label = gifProvider.credit
        val lw = text.measureText(label) + b * 6
        paint.color = withAlpha(pal.bg, 220)
        canvas.drawRect(r.right - lw - b * 2, r.bottom - rowHeight() * 0.3f, r.right - b * 2, r.bottom, paint)
        text.color = withAlpha(pal.text, 200)
        canvas.drawText(label, r.right - lw / 2 - b * 2, r.bottom - rowHeight() * 0.1f, text)
        drawScrollbar(canvas, r, pal)
    }

    private fun loadThumb(g: Gifs.Gif) {
        if (!gifPending.add(g.id)) return
        gifPool.execute {
            val d = try { Gifs.drawable(context, Gifs.fetch(g.preview, 3 shl 20)) } catch (e: Exception) { null }
            post {
                if (d != null && gifs.any { it.id == g.id }) {
                    d.callback = gifRedraw
                    gifPics[g.id] = d
                    invalidate()
                }
            }
        }
    }

    /** Fetch the full GIF and hand it to the app, or its link where the box only takes text. */
    private fun sendGif(g: Gifs.Gif) {
        feedback(KeyKind.CHAR)
        Pixel.say(context, "Sending GIF\u2026")
        gifPool.execute {
            val result: Any = try {
                val bytes = Gifs.fetch(g.full)
                val f = java.io.File(Gifs.dir(context), g.id.filter { it.isLetterOrDigit() }.ifEmpty { "gif" } + ".gif")
                f.writeBytes(bytes)
                Gifs.tidy(context)
                f
            } catch (e: Gifs.GifError) {
                e.message ?: "Couldn't send that GIF."
            } catch (e: Exception) {
                "No connection. Couldn't download that GIF."
            }
            post {
                if (result is String) { Pixel.say(context, result); return@post }
                val ic = host.connection() ?: return@post
                typist.finishWord(autocorrect = false)
                var sent = false
                if (Build.VERSION.SDK_INT >= 25 && Gifs.accepted(realEditor.contentMimeTypes)) {
                    val info = android.view.inputmethod.InputContentInfo(Gifs.uri(context, result as java.io.File),
                        android.content.ClipDescription("GIF", arrayOf("image/gif")), android.net.Uri.parse(g.page))
                    sent = try { ic.commitContent(info, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null) } catch (e: Exception) { false }
                }
                if (!sent) {
                    typist.insert(g.page)
                    Pixel.say(context, "This box doesn't take GIFs, so the link went in instead.")
                }
            }
        }
    }

    private fun noteLines(canvas: Canvas, r: RectF, pal: KeyboardLooks.Palette, msg: String) {
        text.textSize = rowHeight() * 0.25f
        text.color = withAlpha(pal.text, 180)
        val lines = ArrayList<String>()
        var line = ""
        for (w in msg.split(' ')) {
            val t = if (line.isEmpty()) w else "$line $w"
            if (text.measureText(t) > r.width() - b * 16 && line.isNotEmpty()) { lines += line; line = w } else line = t
        }
        if (line.isNotEmpty()) lines += line
        val lh = text.textSize * 1.5f
        var y = r.centerY() - (lines.size - 1) * lh / 2 + text.textSize * 0.36f
        for (l in lines) { canvas.drawText(l, r.centerX(), y, text); y += lh }
    }

    private fun nearPath(path: List<Pair<Float, Float>>, c: Pair<Float, Float>) =
        path.minOf { kotlin.math.hypot(it.first - c.first, it.second - c.second) }

    /** Turn a finished swipe into words: where each letter key sits, then the word list does the rest. */
    private fun swipeWord(p: Press) {
        val list = typist.words ?: return
        val keys = HashMap<Char, Pair<Float, Float>>()
        var unit = 0f
        for (pl in placed) {
            val t = pl.key.text
            if (pl.key.kind == KeyKind.CHAR && t.length == 1 && t[0] in 'a'..'z') {
                val here = pl.draw.centerX() to pl.draw.centerY()
                // Split keys show G and V twice: use whichever copy the finger went nearer.
                val had = keys[t[0]]
                if (had == null || nearPath(p.path, here) < nearPath(p.path, had)) keys[t[0]] = here
                unit = pl.hit.width()
            }
        }
        val found = list.swipe(p.path, keys, unit, prev = typist.prevForNewWord())
        if (found.isEmpty()) {
            Pixel.say(context, "Couldn't make out that word. Try again a little slower.")
            return
        }
        typist.swiped(found)
        feedback(KeyKind.SPACE)
    }

    // ------------------------------------------------------------------ feedback

    /** When the last key buzzed, and whether that buzz was the light one (for tests). */
    private var lastBuzz = 0L
    internal var lastBuzzLight = false

    private fun feedback(kind: KeyKind, now: Long = SystemClock.uptimeMillis()) {
        // Typing fast (keys under 140 ms apart): a lighter buzz.
        val fast = softFast && now - lastBuzz < FAST_MS
        lastBuzz = now
        lastBuzzLight = fast && haptic != Haptics.OFF
        val style = hapticStyle?.let { if (fast) Haptics.light(it) else it }
        val tap = if (fast) HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.KEYBOARD_TAP
        when {
            haptic == Haptics.OFF -> {}
            style != null -> if (!Haptics.play(context, style)) performHapticFeedback(tap)
            else -> performHapticFeedback(tap)
        }
        if (!sounds || password || kind == KeyKind.NONE) return
        val am = context.getSystemService(AudioManager::class.java)
        if (am?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        if (!Toggles.on(Prefs(context), Toggles.SOUND)) return
        KeyClicks.play(when (kind) {
            KeyKind.SPACE -> KeyClicks.Kind.SPACE
            KeyKind.BACK -> KeyClicks.Kind.BACK
            KeyKind.ENTER -> KeyClicks.Kind.ENTER
            else -> KeyClicks.Kind.KEY
        })
    }

    private fun showPreview(p: Placed) {
        if (!popups || password) return
        val pal = palette()
        preview.show(this, p.draw, listOf(typist.shown(p.key.text)), pal, rowHeight())
    }

    private fun showAlts(p: Placed, alts: List<String>) {
        val pal = palette()
        preview.show(this, p.draw, alts, pal, rowHeight())
        press?.altIndex = 0
    }

    /** For tests: the middle of the first key that does [kind] (and types [text], if given). */
    internal fun centreOf(kind: KeyKind, text: String? = null): Pair<Float, Float>? {
        layoutKeys()
        val p = placed.firstOrNull { it.key.kind == kind && (text == null || it.key.text == text) } ?: return null
        return p.draw.centerX() to p.draw.centerY()
    }

    /** For tests: the middle of every key that does [kind] and types [text]. */
    internal fun centresOf(kind: KeyKind, text: String): List<Pair<Float, Float>> {
        layoutKeys()
        return placed.filter { it.key.kind == kind && it.key.text == text }.map { it.draw.centerX() to it.draw.centerY() }
    }

    /** For tests: the keys on show, by what they type or do. */
    internal fun keysShown(): List<Key> {
        layoutKeys()
        return placed.map { it.key }
    }
}

/** The pixel bubble above a pressed key, and the row of extra letters when a key is held. */
class KeyPreview(private val context: Context) {
    var alts: List<String> = emptyList()
        private set
    private var selected = 0
    private var keyW = 0f
    private var leftInBoard = 0f
    private var pal: KeyboardLooks.Palette? = null
    private var rowH = 0
    private var single = true
    private var shownX = 0
    private var shownY = 0

    private val view = object : View(context) {
        private val paint = Paint()
        private val text = Paint().apply { isAntiAlias = true; typeface = Pixel.font(context); textAlign = Paint.Align.CENTER }
        override fun onDraw(canvas: Canvas) {
            val p = pal ?: return
            if (alts.isEmpty()) return
            val b = maxOf(1, Pixel.block(context).roundToInt()).toFloat()
            val w = width.toFloat()
            val h = height.toFloat()
            fun cut(l: Float, t: Float, r: Float, bt: Float, c: Int) {
                paint.color = c
                canvas.drawRect(l + b, t, r - b, bt, paint)
                canvas.drawRect(l, t + b, r, bt - b, paint)
            }
            cut(0f, b, w, h, p.shadow)
            cut(0f, 0f, w, h - b, p.text)
            cut(b, b, w - b, h - b * 2, p.key)
            val cellW = (w - b * 2) / alts.size
            alts.forEachIndexed { i, s ->
                val cx = b + cellW * i + cellW / 2
                if (!single && i == selected) cut(b + cellW * i + b, b * 2, b + cellW * (i + 1) - b, h - b * 3, p.enter)
                text.color = if (!single && i == selected) p.enterText else p.text
                text.textSize = rowH * if (single) 0.62f else 0.42f
                canvas.drawText(s, cx, (h - b) / 2 + text.textSize * 0.36f, text)
            }
        }
    }
    private val popup = PopupWindow(view).apply {
        isClippingEnabled = false
        isTouchable = false
        setBackgroundDrawable(null)
        if (Build.VERSION.SDK_INT >= 23) enterTransition = null
        animationStyle = 0
    }

    fun show(board: View, key: RectF, options: List<String>, palette: KeyboardLooks.Palette, rowHeight: Int) {
        alts = options
        selected = 0
        single = options.size == 1
        pal = palette
        rowH = rowHeight
        keyW = key.width()
        val cell = if (single) key.width() * 1.25f else maxOf(key.width(), rowHeight * 0.8f)
        val w = (cell * options.size + Pixel.dpi(context, 6)).toInt()
        val h = (rowHeight * if (single) 1.45f else 1.05f).toInt()
        leftInBoard = (key.centerX() - (if (single) w / 2f else cell / 2f + Pixel.dpi(context, 3))).coerceIn(0f, (board.width - w).toFloat().coerceAtLeast(0f))
        val top = key.top - h + if (single) rowHeight * 0.3f else 0f
        val loc = IntArray(2)
        try {
            board.getLocationInWindow(loc)
            val x = loc[0] + leftInBoard.toInt()
            val y = loc[1] + top.toInt()
            if (popup.isShowing) {
                if (x != shownX || y != shownY || w != popup.width || h != popup.height) popup.update(x, y, w, h)
            }
            else {
                popup.width = w
                popup.height = h
                popup.showAtLocation(board, Gravity.NO_GRAVITY, x, y)
            }
            shownX = x
            shownY = y
            view.invalidate()
        } catch (e: Exception) {
            // No window to show it in (yet): typing works without it.
        }
    }

    /** Which extra letter is under the finger at [x] on the keyboard. */
    fun indexAt(x: Float): Int {
        if (alts.isEmpty()) return 0
        val cell = (popup.width - Pixel.dpi(context, 6)) / alts.size.toFloat()
        return ((x - leftInBoard - Pixel.dpi(context, 3)) / cell).toInt().coerceIn(0, alts.size - 1)
    }

    fun select(i: Int) {
        selected = i
        view.invalidate()
    }

    /**
     * Between presses the bubble's window stays up, just blank: adding and removing a window on
     * every key is what made fast typing stutter. It really goes after a moment of no typing.
     */
    fun dismiss() {
        if (alts.isEmpty()) return
        alts = emptyList()
        view.invalidate()
        view.removeCallbacks(closeLater)
        view.postDelayed(closeLater, LINGER_MS)
    }

    /** Take the bubble's window down now: the keyboard is going away. */
    fun close() {
        alts = emptyList()
        view.removeCallbacks(closeLater)
        try { if (popup.isShowing) popup.dismiss() } catch (e: Exception) {}
    }

    private val closeLater = Runnable { if (alts.isEmpty()) close() }

    companion object {
        const val LINGER_MS = 1500L
    }
}
