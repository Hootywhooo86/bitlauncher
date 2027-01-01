package com.hootywhooo86.bitlauncher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** User settings. Small and flat, so a backup is one JSON object. */
class Prefs(context: Context) {
    companion object {
        const val PRIVATE_FILE = "keyboardPrivate"
        val PRIVATE_KEYS = listOf("kbLearned", "kbPairs", "kbGifKey", "kbKlipyKey", "kbKlipyCustomer", "kbAim", "kbShortcuts", "kbPinnedClips")
    }

    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /**
     * What you typed and your own keys live in their own file, which Android's cloud backup is
     * told to skip (res/xml/backup_rules.xml and data_extraction_rules.xml).
     */
    private val mine = context.getSharedPreferences(PRIVATE_FILE, Context.MODE_PRIVATE).also { m ->
        // Older versions kept these in the main settings file: move them across once.
        val moving = PRIVATE_KEYS.filter { sp.contains(it) }
        if (moving.isNotEmpty()) {
            val e = m.edit()
            for (k in moving) if (!m.contains(k)) e.putString(k, sp.getString(k, ""))
            e.apply()
            sp.edit().apply { moving.forEach { remove(it) } }.apply()
        }
    }

    var grid: GridSize
        get() = GridSize.fromKey(sp.getString("grid", null))
        set(v) = sp.edit().putString("grid", v.key).apply()

    /** 0 small, 1 medium, 2 large. */
    var iconSize: Int
        get() = sp.getInt("iconSize", 1)
        set(v) = sp.edit().putInt("iconSize", v.coerceIn(0, 2)).apply()

    var labels: Boolean
        get() = sp.getBoolean("labels", true)
        set(v) = sp.edit().putBoolean("labels", v).apply()

    /** The accent to draw with: the one picked, made deeper on a light theme so it can be read. */
    var accent: Int
        get() = Pixel.fit(accentPicked)
        set(v) = sp.edit().putInt("accent", v).apply()

    /** The accent exactly as picked. */
    val accentPicked: Int get() = sp.getInt("accent", Pixel.ACCENTS[0])

    /** Open the keyboard as soon as the app drawer opens. */
    var drawerKeyboard: Boolean
        get() = sp.getBoolean("drawerKeyboard", false)
        set(v) = sp.edit().putBoolean("drawerKeyboard", v).apply()

    /** Animations. The phone's own "remove animations" turns them off too. */
    var animations: Boolean
        get() = sp.getBoolean("animations", true)
        set(v) = sp.edit().putBoolean("animations", v).apply()

    /** The pixel clock above the home grid. */
    var homeClock: Boolean
        get() = sp.getBoolean("homeClock", true)
        set(v) = sp.edit().putBoolean("homeClock", v).apply()

    /** Notification dots on home icons (needs notification access). */
    var dots: Boolean
        get() = sp.getBoolean("dots", true)
        set(v) = sp.edit().putBoolean("dots", v).apply()

    /** The pixel lock screen, shown in front of the system one. Off until the user turns it on. */
    var lockScreen: Boolean
        get() = sp.getBoolean("lockScreen", false)
        set(v) = sp.edit().putBoolean("lockScreen", v).apply()

    /**
     * Google's lock screen became the default in 0.47. Phones that had the pixel one on are moved
     * over once; turning it back on afterwards sticks.
     */
    fun moveToGoogleLockOnce() {
        if (sp.getBoolean("googleLockDefault", false)) return
        sp.edit().putBoolean("googleLockDefault", true).putBoolean("lockScreen", false).apply()
    }

    /** Seconds the pixel lock screen stays lit with nothing touched before the screen goes off. */
    var lockTimeout: Int
        get() = sp.getInt("lockTimeout", 10)
        set(v) = sp.edit().putInt("lockTimeout", v).apply()

    /** Keep the pixel lock screen lit while the phone is plugged in, like a bedside clock. */
    /** While the screen is off: "off" (dark, or Android's own always-on display) or "pixel" (a black-and-white pixel clock). */
    var lockAod: String
        get() = sp.getString("lockAod", "off") ?: "off"
        set(v) = sp.edit().putString("lockAod", v).apply()

    var lockAwakeCharging: Boolean
        get() = sp.getBoolean("lockAwakeCharging", false)
        set(v) = sp.edit().putBoolean("lockAwakeCharging", v).apply()

    /** What notifications show on the lock screen: 0 app names only, 1 titles, 2 full text. */
    var lockDetail: Int
        get() = sp.getInt("lockDetail", 0)
        set(v) = sp.edit().putInt("lockDetail", v.coerceIn(0, 2)).apply()

    /** Set when the phone stopped the lock screen from opening, so Settings can say so. */
    var lockBlocked: Boolean
        get() = sp.getBoolean("lockBlocked", false)
        set(v) = sp.edit().putBoolean("lockBlocked", v).apply()

    /** Drawer search also looks through contacts (needs the contacts permission). */
    var searchContacts: Boolean
        get() = sp.getBoolean("searchContacts", false)
        set(v) = sp.edit().putBoolean("searchContacts", v).apply()

    /** Double-tap empty home space to lock (needs the accessibility service turned on). */
    var doubleTapLock: Boolean
        get() = sp.getBoolean("doubleTapLock", false)
        set(v) = sp.edit().putBoolean("doubleTapLock", v).apply()

        /** Colour theme key (see Pixel.THEMES). */
    var theme: String
        get() = sp.getString("theme", "default")!!
        set(v) = sp.edit().putString("theme", v).apply()

    /** Follow the phone's dark mode: one theme by day, another by night. */
    var themeAuto: Boolean
        get() = sp.getBoolean("themeAuto", false)
        set(v) = sp.edit().putBoolean("themeAuto", v).apply()
    var themeDay: String
        get() = sp.getString("themeDay", "paper")!!
        set(v) = sp.edit().putString("themeDay", v).apply()
    var themeNight: String
        get() = sp.getString("themeNight", null) ?: theme.takeUnless { Pixel.isLight(Pixel.themeFor(this, it).bg) } ?: "default"
        set(v) = sp.edit().putString("themeNight", v).apply()

    /** Look once a day for a newer version. */
    var updateCheck: Boolean
        get() = sp.getBoolean("updateCheck", true)
        set(v) = sp.edit().putBoolean("updateCheck", v).apply()

    /** Money questions in search ("20 usd in cad") may fetch the day's exchange rates. */
    var searchMoney: Boolean
        get() = sp.getBoolean("searchMoney", true)
        set(v) = sp.edit().putBoolean("searchMoney", v).apply()

    /** Apps ("package/user") that never show a notification dot. */
    var dotsMuted: Set<String>
        get() = sp.getStringSet("dotsMuted", null)?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("dotsMuted", v).apply()

    /** Package of the icon pack in use, or empty for the apps' own icons. */
    var iconPack: String
        get() = sp.getString("iconPack", "")!!
        set(v) = sp.edit().putString("iconPack", v).apply()

    /** Names you gave apps, by app id. */
    var renamed: Map<String, String>
        get() = try {
            val o = JSONObject(sp.getString("renamed", "{}")!!)
            o.keys().asSequence().associateWith { o.getString(it) }
        } catch (e: Exception) {
            emptyMap()
        }
        set(v) = sp.edit().putString("renamed", JSONObject(v as Map<*, *>).toString()).apply()

        /** Pixel scene behind home (see SceneView.SCENES); "none" shows the phone's wallpaper. */
    var scene: String
        get() = still("scene", "none", "railway", "prairie")
        set(v) = sp.edit().putString("scene", v).apply()

    /** "auto" follows the clock, or a held time of day (see Light.TIMES). */
    var sceneTime: String
        get() = sp.getString("sceneTime", "auto")!!
        set(v) = sp.edit().putString("sceneTime", v).apply()

    /** Leaves in autumn, snow on the dock in winter, blossom in spring, New Year fireworks. */
    var sceneSeasons: Boolean
        get() = sp.getBoolean("sceneSeasons", true)
        set(v) = sp.edit().putBoolean("sceneSeasons", v).apply()

    /** Rare visitors: a shooting star, a plane at night, a deer at dawn. */
    var sceneVisitors: Boolean
        get() = sp.getBoolean("sceneVisitors", true)
        set(v) = sp.edit().putBoolean("sceneVisitors", v).apply()

    /** Live weather (Open-Meteo, rough location). Off until turned on. */
    var weather: Boolean
        get() = sp.getBoolean("weather", false)
        set(v) = sp.edit().putBoolean("weather", v).apply()

    var fahrenheit: Boolean
        get() = sp.getBoolean("fahrenheit", WeatherCodes.usesFahrenheit())
        set(v) = sp.edit().putBoolean("fahrenheit", v).apply()

        /** Widgets on the Today page, top to bottom: id, provider, height in dp. */
    var todayWidgets: List<Triple<Int, String, Int>>
        get() = try {
            val a = JSONArray(sp.getString("todayWidgets", "[]"))
            (0 until a.length()).map { i -> a.getJSONObject(i).let { Triple(it.getInt("id"), it.getString("provider"), it.getInt("h")) } }
        } catch (e: Exception) {
            emptyList()
        }
        set(v) = sp.edit().putString("todayWidgets", JSONArray().also { a ->
            v.forEach { (id, provider, h) -> a.put(JSONObject().put("id", id).put("provider", provider).put("h", h)) }
        }.toString()).apply()

        /** Which layout is showing: "home" or "work". */
    var mode: String
        get() = sp.getString("mode", Shift.HOME)!!
        set(v) = sp.edit().putString("mode", v).apply()

    /** A hand (or family app) switch holds until this time; then the schedule decides again. */
    var modeHeldUntil: Long
        get() = sp.getLong("modeHeldUntil", 0L)
        set(v) = sp.edit().putLong("modeHeldUntil", v).apply()

    var shiftSchedule: Boolean
        get() = sp.getBoolean("shiftSchedule", false)
        set(v) = sp.edit().putBoolean("shiftSchedule", v).apply()

    /** Work days, as Calendar.SUNDAY..SATURDAY. Monday to Friday until changed. */
    var shiftDays: Set<Int>
        get() = sp.getStringSet("shiftDays", setOf("2", "3", "4", "5", "6"))!!.mapNotNull { it.toIntOrNull() }.toSet()
        set(v) = sp.edit().putStringSet("shiftDays", v.map { it.toString() }.toSet()).apply()

    /** Minutes after midnight. */
    var shiftStart: Int
        get() = sp.getInt("shiftStart", 9 * 60)
        set(v) = sp.edit().putInt("shiftStart", v).apply()

    var shiftEnd: Int
        get() = sp.getInt("shiftEnd", 17 * 60)
        set(v) = sp.edit().putInt("shiftEnd", v).apply()

        /** Set when something outside home (a pinned shortcut) changed the saved layout. */
    var layoutChanged: Long
        get() = sp.getLong("layoutChanged", 0L)
        set(v) = sp.edit().putLong("layoutChanged", v).apply()

        /** When bitlauncher first ran: apps installed before this never count as "new". */
    val firstSeen: Long
        get() = sp.getLong("firstSeen", 0L).takeIf { it > 0 } ?: System.currentTimeMillis().also { sp.edit().putLong("firstSeen", it).apply() }

        /** Back up to the 128bit account automatically (when signed in). */
    var autoBackup: Boolean
        get() = sp.getBoolean("autoBackup", true)
        set(v) = sp.edit().putBoolean("autoBackup", v).apply()

        /** Nothing on home can be moved, removed or added while this is on. */
    var layoutLocked: Boolean
        get() = sp.getBoolean("layoutLocked", false)
        set(v) = sp.edit().putBoolean("layoutLocked", v).apply()

        /** Charging animation on the lock screen: "off" or one of ChargeView.STYLES. */
    /** What swiping down on home opens: "pixel" (bitlauncher's own) or "shade" (the phone's). */
    var swipeDown: String
        get() = sp.getString("swipeDown", "pixel")!!
        set(v) = sp.edit().putString("swipeDown", v).apply()

    /** Pixel pop-ups for new notifications: "off", "home" or "everywhere" (see NoteCards.POPUPS). */
    var popups: String
        get() = sp.getString("popups", "home")!!
        set(v) = sp.edit().putString("popups", v).apply()

    /** One colour of the custom theme ("bg", "panel", "ink", "muted"), or [fallback] if unset. */
    fun customColor(role: String, fallback: Int): Int = sp.getInt("custom_$role", fallback)

    fun setCustomColor(role: String, color: Int) = sp.edit().putInt("custom_$role", color).apply()

    /** The lock screen's own accent, or 0 to use the home accent. */
    var lockAccent: Int
        get() = sp.getInt("lockAccent", 0)
        set(v) = sp.edit().putInt("lockAccent", v).apply()

    val lockAccentOrHome: Int get() = lockAccent.takeIf { it != 0 } ?: accent

    /** One colour for every icon tile (blocks, coins, cartridges), or 0 for each app's own. */
    var iconTile: Int
        get() = sp.getInt("iconTile", 0)
        set(v) = sp.edit().putInt("iconTile", v).apply()

    /** Bitter Searcher: bar style, position, app row size, history, web engine, home bar. */
    var searchBar: String
        get() = sp.getString("searchBar", "panel")!!
        set(v) = sp.edit().putString("searchBar", v).apply()
    var searchPosition: String
        get() = sp.getString("searchPosition", "top")!!
        set(v) = sp.edit().putString("searchPosition", v).apply()
    var searchApps: Int
        get() = sp.getInt("searchApps", 5)
        set(v) = sp.edit().putInt("searchApps", v).apply()
    var searchHistory: Boolean
        get() = sp.getBoolean("searchHistory", true)
        set(v) = sp.edit().putBoolean("searchHistory", v).apply()
    /** Live suggestions from the search engine as you type (each letter goes to it). Off by default. */
    /** What plays when the launcher starts fresh (see Startup.ALL), or "off". */
    var startupAnim: String
        get() = sp.getString("startupAnim", "boot")!!
        set(v) = sp.edit().putString("startupAnim", v).apply()

    /** The vibration pattern for page snaps, the drawer and long-presses (see [Haptics]). */
    var hapticStyle: String
        get() = sp.getString("hapticStyle", Haptics.OFF)!!
        set(v) = sp.edit().putString("hapticStyle", v).apply()

    // The pixel keyboard.
    var kbLook: String
        get() = still("kbLook", "classic", "rail", "classic")
        set(v) = sp.edit().putString("kbLook", v).apply()
    /** "match" follows [hapticStyle]; "android" is Android's own light tap; or one style; or off. */
    var kbHaptic: String
        get() = sp.getString("kbHaptic", "match")!!
        set(v) = sp.edit().putString("kbHaptic", v).apply()
    var kbSounds: Boolean
        get() = sp.getBoolean("kbSounds", true)
        set(v) = sp.edit().putBoolean("kbSounds", v).apply()
    var kbPopups: Boolean
        get() = sp.getBoolean("kbPopups", true)
        set(v) = sp.edit().putBoolean("kbPopups", v).apply()
    /** 0 short, 1 normal, 2 tall. */
    var kbHeight: Int
        get() = sp.getInt("kbHeight", 1)
        set(v) = sp.edit().putInt("kbHeight", v).apply()
    var kbAutoCap: Boolean
        get() = sp.getBoolean("kbAutoCap", true)
        set(v) = sp.edit().putBoolean("kbAutoCap", v).apply()
    var kbDoubleSpace: Boolean
        get() = sp.getBoolean("kbDoubleSpace", true)
        set(v) = sp.edit().putBoolean("kbDoubleSpace", v).apply()
    var kbSuggest: Boolean
        get() = sp.getBoolean("kbSuggest", true)
        set(v) = sp.edit().putBoolean("kbSuggest", v).apply()
    var kbAutocorrect: Boolean
        get() = sp.getBoolean("kbAutocorrect", true)
        set(v) = sp.edit().putBoolean("kbAutocorrect", v).apply()
    var kbLearn: Boolean
        get() = sp.getBoolean("kbLearn", true)
        set(v) = sp.edit().putBoolean("kbLearn", v).apply()
    var kbSwipe: Boolean
        get() = sp.getBoolean("kbSwipe", true)
        set(v) = sp.edit().putBoolean("kbSwipe", v).apply()
    var kbTrail: Boolean
        get() = sp.getBoolean("kbTrail", true)
        set(v) = sp.edit().putBoolean("kbTrail", v).apply()
    /** After a correction, the strip shows what you typed, one tap to put it back. */
    var kbUndoChip: Boolean
        get() = sp.getBoolean("kbUndoChip", true)
        set(v) = sp.edit().putBoolean("kbUndoChip", v).apply()
    /** Where your thumbs land on each key (see KeyAim). Phone only, out of backups. */
    /** Text shortcuts: a word you type ("omw") and what it becomes ("On my way!"). Phone only, no backups. */
    var kbShortcuts: Map<String, String>
        get() = try {
            val o = org.json.JSONObject(mine.getString("kbShortcuts", "{}")!!)
            o.keys().asSequence().associateWith { o.optString(it) }.filterValues { it.isNotEmpty() }
        } catch (e: Exception) {
            emptyMap()
        }
        set(v) = mine.edit().putString("kbShortcuts", org.json.JSONObject(v as Map<*, *>).toString()).apply()
    /** Clips you pinned on the clipboard page, kept until you unpin them. Phone only, no backups. */
    var kbPinnedClips: List<String>
        get() = try {
            val a = org.json.JSONArray(mine.getString("kbPinnedClips", "[]")!!)
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }
        } catch (e: Exception) {
            emptyList()
        }
        set(v) = mine.edit().putString("kbPinnedClips", org.json.JSONArray(v).toString()).apply()
    /** Names from your contacts count as words, so they're never "fixed". Needs contacts permission. */
    var kbContacts: Boolean
        get() = sp.getBoolean("kbContacts", false)
        set(v) = sp.edit().putBoolean("kbContacts", v).apply()
    /** A second language typed alongside English: "" for none, or "es". */
    var kbSecondLang: String
        get() = sp.getString("kbSecondLang", "") ?: ""
        set(v) = sp.edit().putString("kbSecondLang", v).apply()
    /** Where the floating keyboard sits, as fractions of the screen. */
    var kbFloatX: Float
        get() = sp.getFloat("kbFloatX", 0.5f)
        set(v) = sp.edit().putFloat("kbFloatX", v).apply()
    var kbFloatY: Float
        get() = sp.getFloat("kbFloatY", 0.6f)
        set(v) = sp.edit().putFloat("kbFloatY", v).apply()
    /** Apps known to need it (password managers, terminals) get a plainer keyboard. */
    var kbSmartApps: Boolean
        get() = sp.getBoolean("kbSmartApps", true)
        set(v) = sp.edit().putBoolean("kbSmartApps", v).apply()
    /** Buzz lighter while you type fast, so quick typing doesn't feel like a rattle. */
    var kbSoftFast: Boolean
        get() = sp.getBoolean("kbSoftFast", true)
        set(v) = sp.edit().putBoolean("kbSoftFast", v).apply()

    /** The inner screen (an unfolded Fold) keeps its own home layout. */
    var innerLayout: Boolean
        get() = sp.getBoolean("innerLayout", false)
        set(v) = sp.edit().putBoolean("innerLayout", v).apply()

    /** Unfolded, the dock gets a few extra slots. */
    var bigDockUnfolded: Boolean
        get() = sp.getBoolean("bigDockUnfolded", true)
        set(v) = sp.edit().putBoolean("bigDockUnfolded", v).apply()

    /** Unfolded, the drawer shows categories down the left and apps on the right. */
    var twoPaneDrawer: Boolean
        get() = sp.getBoolean("twoPaneDrawer", true)
        set(v) = sp.edit().putBoolean("twoPaneDrawer", v).apply()

    /** Half-folded like a laptop, home becomes a desk clock on top and apps below. */
    var tabletop: Boolean
        get() = sp.getBoolean("tabletop", true)
        set(v) = sp.edit().putBoolean("tabletop", v).apply()

    /** The last two apps opened side by side, "pkg/cls/user|pkg/cls/user". */
    var lastPair: String
        get() = sp.getString("lastPair", "") ?: ""
        set(v) = sp.edit().putString("lastPair", v).apply()

    /** Unfolded, keep Android's taskbar tucked away while home is showing. */
    var hideTaskbar: Boolean
        get() = sp.getBoolean("hideTaskbar", true)
        set(v) = sp.edit().putBoolean("hideTaskbar", v).apply()
    var kbAim: String
        get() = mine.getString("kbAim", "") ?: ""
        set(v) = mine.edit().putString("kbAim", v).apply()
    /** Offer a matching emoji on the strip as you type everyday words. */
    var kbEmojiSuggest: Boolean
        get() = sp.getBoolean("kbEmojiSuggest", true)
        set(v) = sp.edit().putBoolean("kbEmojiSuggest", v).apply()
    /** One-handed keyboard: "off", "left" or "right". */
    var kbOneHand: String
        get() = sp.getString("kbOneHand", "off") ?: "off"
        set(v) = sp.edit().putString("kbOneHand", v).apply()
    /** Show the 1-0 number row above the letters. */
    var kbNumberRow: Boolean
        get() = sp.getBoolean("kbNumberRow", true)
        set(v) = sp.edit().putBoolean("kbNumberRow", v).apply()
    /** A mic on the strip that hands over to the phone's voice typing. */
    var kbVoiceKey: Boolean
        get() = sp.getBoolean("kbVoiceKey", true)
        set(v) = sp.edit().putBoolean("kbVoiceKey", v).apply()
    /** Learn where your thumbs land on each key and move the keys' touch areas to match. */
    var kbTouchLearn: Boolean
        get() = sp.getBoolean("kbTouchLearn", true)
        set(v) = sp.edit().putBoolean("kbTouchLearn", v).apply()
    var kbPredict: Boolean
        get() = sp.getBoolean("kbPredict", true)
        set(v) = sp.edit().putBoolean("kbPredict", v).apply()
    /** Word pairs you've typed ("see you"), with counts. Phone only, left out of backups like [kbLearned]. */
    var kbPairs: Map<String, Int>
        get() = try {
            val o = org.json.JSONObject(mine.getString("kbPairs", "{}")!!)
            o.keys().asSequence().associateWith { o.optInt(it, 1) }
        } catch (e: Exception) {
            emptyMap()
        }
        set(v) = mine.edit().putString("kbPairs", org.json.JSONObject(v as Map<*, *>).toString()).apply()
    /** Which GIF service the GIF page uses: "giphy" or "klipy". */
    var kbGifProvider: String
        get() = sp.getString("kbGifProvider", "giphy") ?: "giphy"
        set(v) = sp.edit().putString("kbGifProvider", v).apply()
    /** Your KLIPY key. Phone only, out of backups, like the GIPHY one. */
    var kbKlipyKey: String
        get() = mine.getString("kbKlipyKey", "") ?: ""
        set(v) = mine.edit().putString("kbKlipyKey", v.trim()).apply()
    /** A random code KLIPY uses to tell one install from another. Made here; says nothing about you. */
    val kbKlipyCustomer: String
        get() = mine.getString("kbKlipyCustomer", null) ?: java.util.UUID.randomUUID().toString().also { mine.edit().putString("kbKlipyCustomer", it).apply() }
    /** Split keys repeat G and V on both halves, like Gboard's split layout. */
    var kbSplitRepeat: Boolean
        get() = sp.getBoolean("kbSplitRepeat", true)
        set(v) = sp.edit().putBoolean("kbSplitRepeat", v).apply()
    /** Your GIPHY key for the GIF page. Stays on the phone and out of backups: it's yours. */
    var kbGifKey: String
        get() = mine.getString("kbGifKey", "") ?: ""
        set(v) = mine.edit().putString("kbGifKey", v.trim()).apply()
    var kbClipboard: Boolean
        get() = sp.getBoolean("kbClipboard", true)
        set(v) = sp.edit().putBoolean("kbClipboard", v).apply()
    var kbPixelEmoji: Boolean
        get() = sp.getBoolean("kbPixelEmoji", true)
        set(v) = sp.edit().putBoolean("kbPixelEmoji", v).apply()
    /** "auto" splits the keys when the keyboard is wide; "on" always; "off" never. */
    var kbSplit: String
        get() = sp.getString("kbSplit", "auto") ?: "auto"
        set(v) = sp.edit().putString("kbSplit", v).apply()
    var kbEmojiRecent: List<String>
        get() = sp.getString("kbEmojiRecent", "")!!.split(' ').filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("kbEmojiRecent", v.joinToString(" ")).apply()
    /** "Your colours": background, keys, letters, special keys, Enter. Null until you pick. */
    var kbColors: IntArray?
        get() = sp.getString("kbColors", null)?.split(',')?.mapNotNull { it.toLongOrNull()?.toInt() }?.takeIf { it.size == 5 }?.toIntArray()
        set(v) = sp.edit().putString("kbColors", v?.joinToString(",") { (it.toLong() and 0xFFFFFFFFL).toString() }).apply()
    /**
     * Words the keyboard learned from you, with counts. Kept on this phone only and left out of
     * backups on purpose: it's a list of things you typed.
     */
    var kbLearned: Map<String, Int>
        get() = try {
            val o = org.json.JSONObject(mine.getString("kbLearned", "{}")!!)
            o.keys().asSequence().associateWith { o.optInt(it, 1) }
        } catch (e: Exception) {
            emptyMap()
        }
        set(v) = mine.edit().putString("kbLearned", org.json.JSONObject(v as Map<*, *>).toString()).apply()

    var searchSuggest: Boolean
        get() = sp.getBoolean("searchSuggest", false)
        set(v) = sp.edit().putBoolean("searchSuggest", v).apply()

    var searchEngine: String
        get() = sp.getString("searchEngine", "bit")!!
        set(v) = sp.edit().putString("searchEngine", v).apply()
    var homeSearchBar: Boolean
        get() = sp.getBoolean("homeSearchBar", false)
        set(v) = sp.edit().putBoolean("homeSearchBar", v).apply()

    /** Today's cards in your order (see TodayOrder.CARDS), and the ones you've hidden. */
    var todayOrder: List<String>
        get() = sp.getString("todayOrder", "")!!.split(',').filter { it.isNotBlank() }
        set(v) = sp.edit().putString("todayOrder", v.joinToString(",")).apply()
    var todayHidden: Set<String>
        get() = sp.getStringSet("todayHidden", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("todayHidden", v).apply()

    /** Where you work, for directions from the shift card. Empty if not set. */
    var workAddress: String
        get() = sp.getString("workAddress", "")!!
        set(v) = sp.edit().putString("workAddress", v).apply()

    /** Dock style (see DockStyles.ALL). */
    var dockStyle: String
        get() = still("dockStyle", "panel", "rail", "panel")
        set(v) = sp.edit().putString("dockStyle", v).apply()

    /** How home pages change (see PageTransitions.ALL). */
    var pageTransition: String
        get() = sp.getString("pageTransition", "slide")!!
        set(v) = sp.edit().putString("pageTransition", v).apply()

    /** Animated icons (see IconMotion.ALL). Off until chosen. */
    var iconMotion: String
        get() = sp.getString("iconMotion", "off")!!
        set(v) = sp.edit().putString("iconMotion", v).apply()

    /** "fine" (64-pixel sprites), "ultra" (128-pixel) or "chunky" (32-pixel, the original). */
    var pixelDetail: String
        get() = sp.getString("pixelDetail", "fine")!!
        set(v) = sp.edit().putString("pixelDetail", v).apply()

    /** Lock screen corners: "torch", "camera", "off" or "app:pkg|cls|user" (see Corners). */
    var lockLeft: String
        get() = sp.getString("lockLeft", Corners.TORCH)!!
        set(v) = sp.edit().putString("lockLeft", v).apply()
    var lockRight: String
        get() = sp.getString("lockRight", Corners.CAMERA)!!
        set(v) = sp.edit().putString("lockRight", v).apply()

    /** Numbers on notification dots instead of plain dots. */
    var dotNumbers: Boolean
        get() = sp.getBoolean("dotNumbers", true)
        set(v) = sp.edit().putBoolean("dotNumbers", v).apply()

    /** Home gestures (see Gestures.ACTIONS or an "app:" choice). */
    var gestureDown: String
        get() = sp.getString("gestureDown", Gestures.NOTIFICATIONS)!!
        set(v) = sp.edit().putString("gestureDown", v).apply()
    var gestureDouble: String
        get() = sp.getString("gestureDouble", if (doubleTapLock) Gestures.LOCK else Gestures.NONE)!!
        set(v) = sp.edit().putString("gestureDouble", v).apply()
    var gesturePinch: String
        get() = sp.getString("gesturePinch", Gestures.PAGES)!!
        set(v) = sp.edit().putString("gesturePinch", v).apply()

    /** Search your photos, videos and music by name in Bitter Searcher. Off until allowed. */
    var searchFiles: Boolean
        get() = sp.getBoolean("searchFiles", false)
        set(v) = sp.edit().putBoolean("searchFiles", v).apply()

    /** How app icons look (see IconStyles.ALL). */
    var iconStyle: String
        get() = sp.getString("iconStyle", "sprite")!!
        set(v) = sp.edit().putString("iconStyle", v).apply()

    /** Clock digit style, home and lock screen (see ClockFonts.ALL). */
    var clockFont: String
        get() = sp.getString("clockFont", "blocks")!!
        set(v) = sp.edit().putString("clockFont", v).apply()

    /** Put the pixel scene on the phone's own lock screen wallpaper too. */
    var lockWallpaper: Boolean
        get() = sp.getBoolean("lockWallpaper", false)
        set(v) = sp.edit().putBoolean("lockWallpaper", v).apply()

    /** How the lock screen looks (see LockLooks.ALL). */
    var lockStyle: String
        get() = still("lockStyle", "classic", "departures", "classic")
        set(v) = sp.edit().putString("lockStyle", v).apply()

    var chargeStyle: String
        get() = still("chargeStyle", "battery", "train", "battery")
        set(v) = sp.edit().putString("chargeStyle", v).apply()

        /** App ids hidden from the drawer. */
    var hidden: Set<String>
        get() = sp.getStringSet("hidden", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("hidden", v).apply()

    /** Bumped on every change so home knows to redraw when you come back from Settings. */
    val version: Int get() = sp.getInt("version", 0)

    fun touch() = sp.edit().putInt("version", version + 1).apply()

    /** Icon size in dp for the setting. */
    fun iconDp(): Int = when (iconSize) {
        0 -> 40
        2 -> 60
        else -> 50
    }

    // ---------------------------------------------------------------- fun: toggles, trophies, stats

    /** An on/off switch from [Toggles], stored as t_<key>. */
    fun toggle(key: String, default: Boolean): Boolean = sp.getBoolean("t_$key", default)
    fun setToggle(key: String, on: Boolean) = sp.edit().putBoolean("t_$key", on).apply()

    var trophies: Set<String>
        get() = sp.getStringSet("trophies", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("trophies", v).apply()

    /** Apps opened from home at least once, for the Explorer trophy. */
    var appsOpened: Set<String>
        get() = sp.getStringSet("appsOpened", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("appsOpened", v).apply()

    /** A saved choice, or its stand-in if it was the one look that's [gone] (0.51 took the railway ones out). */
    private fun still(key: String, default: String, gone: String, now: String): String =
        (sp.getString(key, default) ?: default).let { if (it == gone) now else it }

    fun stat(name: String): Int = sp.getInt("stat_$name", 0)
    fun setStat(name: String, v: Int) = sp.edit().putInt("stat_$name", v).apply()

    /** Which pet (Pets.ALL key) and which coat. */
    var petKind: String
        get() = sp.getString("petKind", "cat") ?: "cat"
        set(v) = sp.edit().putString("petKind", v).apply()
    var petCoat: String
        get() = sp.getString("petCoat", "") ?: ""
        set(v) = sp.edit().putString("petCoat", v).apply()

    /** The cheat code's prize: a solid gold pet. */
    var goldPet: Boolean
        get() = sp.getBoolean("goldPet", false)
        set(v) = sp.edit().putBoolean("goldPet", v).apply()

    /** The last day (yyyyDDD) a daily surprise showed. */
    var surpriseDay: Int
        get() = sp.getInt("surpriseDay", 0)
        set(v) = sp.edit().putInt("surpriseDay", v).apply()

    private fun funJson() = JSONObject().apply {
        put("toggles", JSONObject().apply { for (t in Toggles.ALL) put(t.key, toggle(t.key, t.default)) })
        put("trophies", JSONArray(trophies.toList()))
        put("stats", JSONObject().apply { for (k in sp.all.keys) if (k.startsWith("stat_")) put(k.removePrefix("stat_"), sp.getInt(k, 0)) })
        put("goldPet", goldPet)
        put("petKind", petKind)
        put("petCoat", petCoat)
    }

    private fun restoreFun(o: JSONObject) {
        o.optJSONObject("toggles")?.let { t -> for (k in t.keys()) setToggle(k, t.getBoolean(k)) }
        o.optJSONArray("trophies")?.let { a -> trophies = (0 until a.length()).map { a.getString(it) }.toSet() }
        o.optJSONObject("stats")?.let { st -> for (k in st.keys()) setStat(k, st.getInt(k)) }
        goldPet = o.optBoolean("goldPet", goldPet)
        petKind = o.optString("petKind", petKind)
        petCoat = o.optString("petCoat", petCoat)
    }

    fun toJson(): JSONObject = JSONObject()
        .put("fun", funJson())
        .put("iconSize", iconSize)
        .put("labels", labels)
        .put("accent", accentPicked)
        .put("drawerKeyboard", drawerKeyboard)
        .put("animations", animations)
        .put("homeClock", homeClock)
        .put("dots", dots)
        .put("lockScreen", lockScreen)
        .put("lockTimeout", lockTimeout)
        .put("lockAwakeCharging", lockAwakeCharging)
        .put("lockAod", lockAod)
        .put("lockDetail", lockDetail)
        .put("hidden", JSONArray(hidden.toList()))
        .put("theme", theme)
        .put("themeAuto", themeAuto)
        .put("themeDay", themeDay)
        .put("themeNight", themeNight)
        .put("updateCheck", updateCheck)
        .put("searchMoney", searchMoney)
        .put("dotsMuted", JSONArray(dotsMuted.toList()))
        .put("chargeStyle", chargeStyle)
        .put("lockStyle", lockStyle)
        .put("lockWallpaper", lockWallpaper)
        .put("clockFont", clockFont)
        .put("iconStyle", iconStyle)
        .put("dotNumbers", dotNumbers)
        .put("gestureDown", gestureDown)
        .put("gestureDouble", gestureDouble)
        .put("gesturePinch", gesturePinch)
        .put("searchFiles", searchFiles)
        .put("lockLeft", lockLeft)
        .put("lockRight", lockRight)
        .put("pixelDetail", pixelDetail)
        .put("dockStyle", dockStyle)
        .put("todayOrder", todayOrder.joinToString(","))
        .put("todayHidden", JSONArray(todayHidden.toList()))
        .put("workAddress", workAddress)
        .put("searchBar", searchBar)
        .put("searchPosition", searchPosition)
        .put("searchApps", searchApps)
        .put("searchHistory", searchHistory)
        .put("searchEngine", searchEngine)
        .put("searchSuggest", searchSuggest)
        .put("startupAnim", startupAnim)
        .put("hapticStyle", hapticStyle)
        .put("kbLook", kbLook)
        .put("kbHaptic", kbHaptic)
        .put("kbSounds", kbSounds)
        .put("kbPopups", kbPopups)
        .put("kbHeight", kbHeight)
        .put("kbAutoCap", kbAutoCap)
        .put("kbDoubleSpace", kbDoubleSpace)
        .put("kbSuggest", kbSuggest)
        .put("kbAutocorrect", kbAutocorrect)
        .put("kbLearn", kbLearn)
        .put("kbSwipe", kbSwipe)
        .put("kbTrail", kbTrail)
        .put("kbPredict", kbPredict)
        .put("kbClipboard", kbClipboard)
        .put("kbPixelEmoji", kbPixelEmoji)
        .put("kbSplit", kbSplit)
        .put("kbSplitRepeat", kbSplitRepeat)
        .put("kbUndoChip", kbUndoChip)
        .put("kbOneHand", kbOneHand)
        .put("kbNumberRow", kbNumberRow)
        .put("kbVoiceKey", kbVoiceKey)
        .put("kbContacts", kbContacts)
        .put("kbSecondLang", kbSecondLang)
        .put("kbSmartApps", kbSmartApps)
        .put("kbSoftFast", kbSoftFast)
        .put("hideTaskbar", hideTaskbar)
        .put("innerLayout", innerLayout)
        .put("bigDockUnfolded", bigDockUnfolded)
        .put("twoPaneDrawer", twoPaneDrawer)
        .put("tabletop", tabletop)
        .put("kbEmojiSuggest", kbEmojiSuggest)
        .put("kbTouchLearn", kbTouchLearn)
        .put("kbGifProvider", kbGifProvider)
        .put("kbColors", kbColors?.joinToString(",") { (it.toLong() and 0xFFFFFFFFL).toString() } ?: "")
        .put("homeSearchBar", homeSearchBar)
        .put("pageTransition", pageTransition)
        .put("iconMotion", iconMotion)
        .put("lockAccent", lockAccent)
        .put("iconTile", iconTile)
        .put("customTheme", JSONObject().apply {
            for (r in listOf("bg", "panel", "ink", "muted")) if (sp.contains("custom_$r")) put(r, sp.getInt("custom_$r", 0))
        })
        .put("swipeDown", swipeDown)
        .put("popups", popups)
        .put("layoutLocked", layoutLocked)
        .put("shiftSchedule", shiftSchedule)
        .put("shiftDays", JSONArray(shiftDays.toList()))
        .put("shiftStart", shiftStart)
        .put("shiftEnd", shiftEnd)
        .put("scene", scene)
        .put("sceneTime", sceneTime)
        .put("sceneSeasons", sceneSeasons)
        .put("sceneVisitors", sceneVisitors)
        .put("weather", weather)
        .put("fahrenheit", fahrenheit)
        .put("iconPack", iconPack)
        .put("renamed", JSONObject(renamed as Map<*, *>))

    fun restore(o: JSONObject) {
        iconSize = o.optInt("iconSize", iconSize)
        labels = o.optBoolean("labels", labels)
        accent = o.optInt("accent", accentPicked)
        drawerKeyboard = o.optBoolean("drawerKeyboard", drawerKeyboard)
        animations = o.optBoolean("animations", animations)
        homeClock = o.optBoolean("homeClock", homeClock)
        dots = o.optBoolean("dots", dots)
        lockScreen = o.optBoolean("lockScreen", lockScreen)
        lockTimeout = o.optInt("lockTimeout", lockTimeout)
        lockAwakeCharging = o.optBoolean("lockAwakeCharging", lockAwakeCharging)
        lockAod = o.optString("lockAod", lockAod)
        lockDetail = o.optInt("lockDetail", lockDetail)
        theme = o.optString("theme", theme)
        themeAuto = o.optBoolean("themeAuto", themeAuto)
        themeDay = o.optString("themeDay", themeDay)
        themeNight = o.optString("themeNight", themeNight)
        updateCheck = o.optBoolean("updateCheck", updateCheck)
        searchMoney = o.optBoolean("searchMoney", searchMoney)
        o.optJSONArray("dotsMuted")?.let { a -> dotsMuted = (0 until a.length()).map { a.getString(it) }.toSet() }
        chargeStyle = o.optString("chargeStyle", chargeStyle)
        lockStyle = o.optString("lockStyle", lockStyle)
        lockWallpaper = o.optBoolean("lockWallpaper", lockWallpaper)
        clockFont = o.optString("clockFont", clockFont)
        iconStyle = o.optString("iconStyle", iconStyle)
        dotNumbers = o.optBoolean("dotNumbers", dotNumbers)
        gestureDown = o.optString("gestureDown", gestureDown)
        gestureDouble = o.optString("gestureDouble", gestureDouble)
        gesturePinch = o.optString("gesturePinch", gesturePinch)
        searchFiles = o.optBoolean("searchFiles", searchFiles)
        lockLeft = o.optString("lockLeft", lockLeft)
        lockRight = o.optString("lockRight", lockRight)
        pixelDetail = o.optString("pixelDetail", pixelDetail)
        dockStyle = o.optString("dockStyle", dockStyle)
        o.optString("todayOrder", "").takeIf { it.isNotBlank() }?.let { todayOrder = it.split(',') }
        o.optJSONArray("todayHidden")?.let { a -> todayHidden = (0 until a.length()).map { a.getString(it) }.toSet() }
        workAddress = o.optString("workAddress", workAddress)
        searchBar = o.optString("searchBar", searchBar)
        searchPosition = o.optString("searchPosition", searchPosition)
        searchApps = o.optInt("searchApps", searchApps)
        searchHistory = o.optBoolean("searchHistory", searchHistory)
        searchEngine = o.optString("searchEngine", searchEngine)
        searchSuggest = o.optBoolean("searchSuggest", searchSuggest)
        startupAnim = o.optString("startupAnim", startupAnim)
        hapticStyle = o.optString("hapticStyle", hapticStyle)
        kbLook = o.optString("kbLook", kbLook)
        kbHaptic = o.optString("kbHaptic", kbHaptic)
        kbSounds = o.optBoolean("kbSounds", kbSounds)
        kbPopups = o.optBoolean("kbPopups", kbPopups)
        kbHeight = o.optInt("kbHeight", kbHeight)
        kbAutoCap = o.optBoolean("kbAutoCap", kbAutoCap)
        kbDoubleSpace = o.optBoolean("kbDoubleSpace", kbDoubleSpace)
        kbSuggest = o.optBoolean("kbSuggest", kbSuggest)
        kbAutocorrect = o.optBoolean("kbAutocorrect", kbAutocorrect)
        kbLearn = o.optBoolean("kbLearn", kbLearn)
        kbSwipe = o.optBoolean("kbSwipe", kbSwipe)
        kbTrail = o.optBoolean("kbTrail", kbTrail)
        kbPredict = o.optBoolean("kbPredict", kbPredict)
        kbClipboard = o.optBoolean("kbClipboard", kbClipboard)
        kbPixelEmoji = o.optBoolean("kbPixelEmoji", kbPixelEmoji)
        kbSplit = o.optString("kbSplit", kbSplit)
        kbSplitRepeat = o.optBoolean("kbSplitRepeat", kbSplitRepeat)
        kbUndoChip = o.optBoolean("kbUndoChip", kbUndoChip)
        kbOneHand = o.optString("kbOneHand", kbOneHand)
        kbNumberRow = o.optBoolean("kbNumberRow", kbNumberRow)
        kbVoiceKey = o.optBoolean("kbVoiceKey", kbVoiceKey)
        kbContacts = o.optBoolean("kbContacts", kbContacts)
        kbSecondLang = o.optString("kbSecondLang", kbSecondLang)
        kbSmartApps = o.optBoolean("kbSmartApps", kbSmartApps)
        kbSoftFast = o.optBoolean("kbSoftFast", kbSoftFast)
        hideTaskbar = o.optBoolean("hideTaskbar", hideTaskbar)
        innerLayout = o.optBoolean("innerLayout", innerLayout)
        bigDockUnfolded = o.optBoolean("bigDockUnfolded", bigDockUnfolded)
        twoPaneDrawer = o.optBoolean("twoPaneDrawer", twoPaneDrawer)
        tabletop = o.optBoolean("tabletop", tabletop)
        kbEmojiSuggest = o.optBoolean("kbEmojiSuggest", kbEmojiSuggest)
        kbTouchLearn = o.optBoolean("kbTouchLearn", kbTouchLearn)
        kbGifProvider = o.optString("kbGifProvider", kbGifProvider)
        o.optString("kbColors", "").split(',').mapNotNull { it.toLongOrNull()?.toInt() }.takeIf { it.size == 5 }?.let { kbColors = it.toIntArray() }
        homeSearchBar = o.optBoolean("homeSearchBar", homeSearchBar)
        pageTransition = o.optString("pageTransition", pageTransition)
        iconMotion = o.optString("iconMotion", iconMotion)
        lockAccent = o.optInt("lockAccent", lockAccent)
        iconTile = o.optInt("iconTile", iconTile)
        o.optJSONObject("customTheme")?.let { c -> for (r in c.keys()) setCustomColor(r, c.getInt(r)) }
        swipeDown = o.optString("swipeDown", swipeDown)
        popups = o.optString("popups", popups)
        layoutLocked = o.optBoolean("layoutLocked", layoutLocked)
        shiftSchedule = o.optBoolean("shiftSchedule", shiftSchedule)
        o.optJSONArray("shiftDays")?.let { a -> shiftDays = (0 until a.length()).map { a.getInt(it) }.toSet() }
        shiftStart = o.optInt("shiftStart", shiftStart)
        shiftEnd = o.optInt("shiftEnd", shiftEnd)
        scene = o.optString("scene", scene)
        sceneTime = o.optString("sceneTime", sceneTime)
        sceneSeasons = o.optBoolean("sceneSeasons", sceneSeasons)
        sceneVisitors = o.optBoolean("sceneVisitors", sceneVisitors)
        weather = o.optBoolean("weather", weather)
        fahrenheit = o.optBoolean("fahrenheit", fahrenheit)
        iconPack = o.optString("iconPack", iconPack)
        o.optJSONObject("renamed")?.let { r -> renamed = r.keys().asSequence().associateWith { r.getString(it) } }
        o.optJSONArray("hidden")?.let { a -> hidden = (0 until a.length()).map { a.getString(it) }.toSet() }
        o.optJSONObject("fun")?.let { restoreFun(it) }
        touch()
    }
}
