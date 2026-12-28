package com.hootywhooo86.bitlauncher

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.os.UserManager
import android.provider.CalendarContract
import android.text.format.DateUtils
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.provider.AlarmClock
import android.view.View
import com.hootywhooo86.bitlauncher.DrawerView.Group
import android.widget.FrameLayout
import android.widget.RemoteViews

/**
 * Bitter Searcher: one box that finds apps and everything else on the phone. Each source is
 * local and only reads what you've allowed; the web is only ever a link you tap.
 *
 * Answers, best first: a sum or conversion, then whatever what you typed plainly is (a web
 * address opens, a number calls or texts, an email writes). Then the web search, contacts,
 * YouTube, Maps and the Play Store. Then the phone itself: app shortcuts, notifications, calendar,
 * files, settings. Optional live web suggestions come from your search engine as you type.
 */
class BitterSearch(private val context: Context, private val done: () -> Unit) {
    private val prefs = Prefs(context)
    private fun say(s: String) = Pixel.say(context, s)

    /** Suggestions arrived for what's typed now: show them. */
    var onMore: (() -> Unit)? = null

    private fun start(intent: Intent, what: String, then: () -> Unit = {}) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            then()
            done()
        } catch (e: Exception) {
            say("No app on this phone can open $what.")
        }
    }

    fun answers(q: String, appMatches: Int): List<DrawerView.Answer> {
        val query = q.trim()
        if (query.isEmpty()) return emptyList()
        val out = mutableListOf<DrawerView.Answer>()
        val is24 = android.text.format.DateFormat.is24HourFormat(context)
        Search.calculate(query)?.let { out += DrawerView.Answer("= $it", "Calculator  ·  tap to copy", Group.ANSWER, "sum", big = "COPY") { copy(it) } }
        Search.convert(query)?.let { out += DrawerView.Answer("= $it", "Conversion  ·  tap to copy", Group.ANSWER, "swap", big = "COPY") { copy(it.substringBefore(' ')) } }
        if (out.isEmpty()) Ask.money(query)?.let { m -> out += money(m) }
        Ask.timer(query)?.let { s ->
            out += DrawerView.Answer(Ask.length(s), "Timer  ·  in your clock app", Group.ANSWER, "timer", big = "START") {
                start(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, s).putExtra(AlarmClock.EXTRA_SKIP_UI, true), "a timer") {
                    say("${Ask.length(s)} timer sent to your clock app.")
                }
            }
        }
        Ask.alarm(query)?.let { (h, min) ->
            val at = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, min) }.time
            val text = android.text.format.DateFormat.getTimeFormat(context).format(at)
            out += DrawerView.Answer(text, "Alarm  ·  in your clock app", Group.ANSWER, "alarm", big = "SET") {
                start(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, min).putExtra(AlarmClock.EXTRA_SKIP_UI, true), "an alarm") {
                    say("Alarm for $text sent to your clock app.")
                }
            }
        }
        // Those are the whole answer. The ones below might not be all you wanted.
        val answered = out.any { it.group == Group.ANSWER && it.big != null }
        Search.worldTime(query, is24 = is24)?.let { out += DrawerView.Answer(it, "World clock  ·  tap to copy", Group.ANSWER, "history", big = "COPY") { copy(it) } }
        // The whole word means you want it; the start of one might still be a web search.
        val now = rightNow(query)
        val asked = query.lowercase() in setOf("flashlight", "torch", "battery", "weather", "forecast", "temperature")
        if (asked) out += now
        out += direct(query)
        if (!answered) {
            out += web(query)
            out += suggestions(query).map { s -> webAnswer(s, "Suggestion") }
        }
        if (!asked) out += now
        val found = lookUp(query)
        out += found.contacts
        if (!answered) {
            out += DrawerView.Answer("\"$query\" on YouTube", "YouTube", Group.ELSEWHERE, "play") {
                val yt = Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", query)
                if (yt.resolveActivity(context.packageManager) != null) start(yt, "YouTube")
                else start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query))), "YouTube")
            }
        }
        if (query.length >= 2) {
            out += found.shortcuts
            out += notifications(query)
            out += found.events
            out += found.files
        }
        for (page in Search.settings(query)) out += DrawerView.Answer(page.label, "Phone settings", Group.SETTINGS, "gear") {
            start(Intent(page.action), "the ${page.label} settings")
        }
        out += launcherSettings(query)
        if (query.length >= 2 && !answered) {
            out += DrawerView.Answer("\"$query\" on a map", "Maps", Group.ELSEWHERE, "map") {
                start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(query))), "a map")
            }
            out += DrawerView.Answer("\"$query\" in the Play Store", "Apps to install", Group.ELSEWHERE, "store") {
                start(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(query))), "the Play Store")
            }
            out += DrawerView.Answer("\"$query\" on Wikipedia", "Wikipedia", Group.ELSEWHERE, "wiki") {
                start(Intent(Intent.ACTION_VIEW, Uri.parse("https://en.wikipedia.org/w/index.php?search=" + Uri.encode(query))), "Wikipedia")
            }
        }
        return out
    }

    /** Money, from the day's rates. Says so plainly when there are none to go by. */
    private fun money(m: Ask.Money): DrawerView.Answer {
        val asked = "${amount(m.amount, m.from)} ${m.from} in ${m.to}"
        if (!prefs.searchMoney) return DrawerView.Answer(asked, "Money conversions are off  ·  tap to turn on", Group.ANSWER, "money") {
            prefs.searchMoney = true
            onMore?.invoke()
        }
        Rates.refresh(context) { onMore?.invoke() }
        val rates = Rates.cached(context)
        val v = rates?.convert(m) ?: return DrawerView.Answer(asked,
            if (Rates.failed) "No exchange rates: check your connection  ·  tap to retry" else "Getting today's rates...", Group.ANSWER, "money") { onMore?.invoke() }
        val one = rates.convert(Ask.Money(1.0, m.from, m.to)) ?: 0.0
        val day = try {
            java.time.LocalDate.parse(rates.date).format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))
        } catch (e: Exception) {
            rates.date
        }
        val text = amount(v, m.to)
        return DrawerView.Answer("= $text ${m.to}", "1 ${m.from} = ${Search.format(java.math.BigDecimal(one).round(java.math.MathContext(4)).toDouble())} ${m.to}  ·  ECB rate, $day",
            Group.ANSWER, "money", big = "COPY") { copy(text) }
    }

    /** "1,240.50" with as many decimals as that money has; more for tiny amounts. */
    private fun amount(v: Double, code: String): String {
        val digits = try { java.util.Currency.getInstance(code).defaultFractionDigits.coerceAtLeast(0) } catch (e: Exception) { 2 }
        return if (v != 0.0 && v < 0.01) Search.format(java.math.BigDecimal(v).round(java.math.MathContext(3)).toDouble())
        else String.format(java.util.Locale.US, "%,.${digits}f", v)
    }

    private var torch: Torch? = null

    /** Let go of the flashlight watcher when the screen closes. */
    fun close() {
        torch?.stop()
        torch = null
    }

    /** What the phone can tell or do on the spot: the flashlight, the battery, the weather. */
    private fun rightNow(q: String): List<DrawerView.Answer> {
        fun asks(vararg words: String) = q.length >= 4 && words.any { it.startsWith(q, true) }
        val out = mutableListOf<DrawerView.Answer>()
        if (asks("flashlight", "torch", "light on", "light off")) {
            val t = torch ?: Torch(context, ::say) { onMore?.invoke() }.also { torch = it; it.start() }
            out += DrawerView.Answer(if (t.on) "Turn the flashlight off" else "Turn the flashlight on", "Flashlight", Group.PHONE, "torch") { t.toggle() }
        }
        if (asks("battery", "charge")) {
            val (level, plugged) = PixelWidgets.battery(context)
            out += DrawerView.Answer("Battery $level%" + if (plugged) ", charging" else "", "Battery  ·  tap for usage", Group.PHONE, "battery") {
                start(Intent(Intent.ACTION_POWER_USAGE_SUMMARY), "battery usage")
            }
        }
        if (asks("weather", "forecast", "temperature")) WeatherClient(context).takeIf { it.enabled() }?.cached()?.let { w ->
            val at = android.text.format.DateUtils.getRelativeTimeSpanString(w.fetchedAt)
            out += DrawerView.Answer("${WeatherCodes.temp(w.tempC, prefs.fahrenheit)}, ${WeatherCodes.describe(w.code).lowercase()}",
                listOfNotNull("Weather", w.place, "$at").joinToString("  ·  "), Group.PHONE, "sun") { webAnswer("weather", null).action() }
        }
        return out
    }

    // ---------------------------------------------------------------- the slower sources

    /** What other apps on the phone had to be asked for: contacts, shortcuts, events, files. */
    private class Found(
        val query: String,
        val contacts: List<DrawerView.Answer> = emptyList(),
        val shortcuts: List<DrawerView.Answer> = emptyList(),
        val events: List<DrawerView.Answer> = emptyList(),
        val files: List<DrawerView.Answer> = emptyList(),
        val at: Long = SystemClock.elapsedRealtime(),
    ) {
        /** While the new letters are looked up, whatever still fits them stays put. */
        fun narrowed(q: String): Found {
            fun keep(l: List<DrawerView.Answer>) = l.filter { it.title.contains(q, true) }
            return Found(query, keep(contacts), keep(shortcuts), keep(events), keep(files), at)
        }
    }

    private var last = Found("")
    /** The text being looked up right now; anything older gives up as soon as it notices. */
    @Volatile
    private var wanted = ""
    private val main = Handler(Looper.getMainLooper())

    /**
     * Asking other apps can take a while, and the pixel keyboard shares this app's screen thread,
     * so it never happens there: this answers at once with what it has and calls [onMore] when
     * the rest arrives.
     */
    private fun lookUp(q: String): Found {
        if (q.length < 2) {
            wanted = ""
            return Found("")
        }
        if (last.query == q && SystemClock.elapsedRealtime() - last.at < 30_000) return last
        if (wanted != q) {
            wanted = q
            LOOKUPS.execute {
                if (wanted != q) return@execute
                val people = contacts(q)
                if (wanted != q) return@execute
                val cuts = shortcuts(q)
                if (wanted != q) return@execute
                val dates = events(q)
                if (wanted != q) return@execute
                val files = FileSearch.find(context, q, prefs.searchFiles).map { f ->
                    DrawerView.Answer(f.name, "${f.kind}  ·  on this phone", Group.PHONE, when (f.kind) { "Photo" -> "photo"; "Video" -> "video"; else -> "music" }) {
                        start(Intent(Intent.ACTION_VIEW).setDataAndType(f.uri, f.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), f.name)
                    }
                }
                val found = Found(q, people, cuts, dates, files)
                main.post {
                    if (wanted != q) return@post
                    wanted = ""
                    val news = people.isNotEmpty() || cuts.isNotEmpty() || dates.isNotEmpty() || files.isNotEmpty() || last.query.isNotEmpty()
                    last = found
                    if (news) onMore?.invoke()
                }
            }
        }
        return if (last.query.isNotEmpty() && q.startsWith(last.query, true)) last.narrowed(q) else Found("")
    }

    /** What the text plainly is: a web address, a phone number, an email address. */
    private fun direct(q: String): List<DrawerView.Answer> {
        val out = mutableListOf<DrawerView.Answer>()
        Search.webAddress(q)?.let { url ->
            out += DrawerView.Answer("Open ${url.removePrefix("https://")}", "Website", Group.WEB, "web") { start(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "that website") }
        }
        Search.phoneNumber(q)?.let { n ->
            out += DrawerView.Answer("Call $n", "Phone", Group.PEOPLE, "phone") { start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(n))), "the phone") }
            out += DrawerView.Answer("Text $n", "Messages", Group.PEOPLE, "message") { start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(n))), "messages") }
        }
        if (Search.isEmail(q)) out += DrawerView.Answer("Email $q", "Email", Group.PEOPLE, "mail") { start(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$q")), "email") }
        return out
    }

    /** Live suggestions: off unless chosen, since every letter goes to the search engine. */
    private fun suggestions(q: String): List<String> {
        if (!prefs.searchSuggest || q.length < 2 || q.length > 80) return emptyList()
        val engine = if (prefs.searchEngine == "google") "google" else "duck"
        Suggest.cached(engine, q)?.let { return it.filter { !it.equals(q, true) }.take(3) }
        Suggest.fetch(engine, q) { onMore?.invoke() }
        return emptyList()
    }

    private fun copy(text: String) {
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Bitter Searcher", text))
        say("Copied $text")
    }

    /** Things apps offer to jump straight to ("New message", "Scan"). Android only shares them with the home app. */
    private fun shortcuts(q: String): List<DrawerView.Answer> {
        val la = context.getSystemService(LauncherApps::class.java)
        if (!la.hasShortcutHostPermission()) return emptyList()
        val users = context.getSystemService(UserManager::class.java)
        val out = mutableListOf<DrawerView.Answer>()
        try {
            val query = LauncherApps.ShortcutQuery().setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
            )
            for (user in users.userProfiles) {
                val list = la.getShortcuts(query, user) ?: continue
                for (s in list) {
                    val label = (s.shortLabel ?: s.longLabel ?: continue).toString()
                    if (!label.contains(q, ignoreCase = true) || out.size >= 4) continue
                    val app = try {
                        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(s.`package`, 0)).toString()
                    } catch (e: Exception) {
                        s.`package`
                    }
                    out += DrawerView.Answer(label, "Shortcut  ·  $app", pkg = s.`package`) {
                        try {
                            la.startShortcut(s, null, null)
                            done()
                        } catch (e: Exception) {
                            say("$app no longer offers that shortcut.")
                        }
                    }
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun contacts(q: String): List<DrawerView.Answer> {
        if (!prefs.searchContacts) return emptyList()
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val out = mutableListOf<DrawerView.Answer>()
        try {
            val uri = Uri.withAppendedPath(android.provider.ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(q))
            val cols = arrayOf(
                android.provider.ContactsContract.Contacts._ID,
                android.provider.ContactsContract.Contacts.LOOKUP_KEY,
                android.provider.ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                android.provider.ContactsContract.Contacts.HAS_PHONE_NUMBER,
            )
            context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                while (c.moveToNext() && out.size < 3) {
                    val lookup = android.provider.ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1))
                    val name = c.getString(2) ?: continue
                    val number = if (c.getInt(3) > 0) numberOf(c.getLong(0)) else null
                    out += DrawerView.Answer(name, if (number != null) "Contact  ·  $number" else "Contact", Group.PEOPLE, "person", more = if (number == null) emptyList() else listOf(
                        "CALL" to { start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))), "the phone") },
                        "TEXT" to { start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))), "messages") },
                    )) { start(Intent(Intent.ACTION_VIEW, lookup), name) }
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

    /** A contact's main number, or their first. */
    private fun numberOf(id: Long): String? = try {
        val p = android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        context.contentResolver.query(p, arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${android.provider.ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?", arrayOf("$id"),
            "${android.provider.ContactsContract.Data.IS_SUPER_PRIMARY} DESC, ${android.provider.ContactsContract.Data.IS_PRIMARY} DESC")
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) {
        null
    }

    /** Your notifications that mention it. Nothing is stored; this is what's on the phone right now. */
    private fun notifications(q: String): List<DrawerView.Answer> =
        NotificationHub.snapshot().filter { NotePrivacy.countable(it) && (it.title.contains(q, true) || it.text.contains(q, true)) }
            .sortedByDescending { it.posted }
            .take(3)
            .map { n ->
                DrawerView.Answer(n.title.ifBlank { n.text }, "Notification  ·  ${NoteCards.appName(context, n.pkg)}", art = "bell", pkg = n.pkg) {
                    val pi = n.intent
                    if (pi == null) {
                        context.packageManager.getLaunchIntentForPackage(n.pkg)?.let { start(it, NoteCards.appName(context, n.pkg)) }
                    } else try {
                        openNotification(pi)
                        done()
                    } catch (e: Exception) {
                        say("That notification can't be opened any more.")
                    }
                }
            }

    /** Calendar events in the next two months whose title matches. Only with calendar access. */
    private fun events(q: String): List<DrawerView.Answer> {
        if (!CalendarSource.hasPermission(context)) return emptyList()
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - DateUtils.DAY_IN_MILLIS)
            ContentUris.appendId(it, now + 60 * DateUtils.DAY_IN_MILLIS)
        }.build()
        val out = mutableListOf<DrawerView.Answer>()
        try {
            context.contentResolver.query(
                uri,
                arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY),
                "${CalendarContract.Instances.VISIBLE} = 1 AND ${CalendarContract.Instances.TITLE} LIKE ?",
                arrayOf("%$q%"),
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                while (c.moveToNext() && out.size < 3) {
                    val e = UpcomingEvent(c.getLong(0), c.getString(1) ?: continue, c.getLong(2), c.getLong(3), c.getInt(4) == 1)
                    if (e.end < now) continue
                    out += DrawerView.Answer(e.title, "Calendar  ·  ${CalendarSource.whenText(context, e)}", art = "calendar") {
                        start(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id))
                            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin)
                            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end), "that event")
                    }
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

    /** bitlauncher's own settings: "dock", "accent", "lock screen"... */
    private fun launcherSettings(q: String): List<DrawerView.Answer> {
        if (q.length < 3) return emptyList()
        return LAUNCHER_SETTINGS.filter { s -> s.name.contains(q, true) || s.words.any { it.startsWith(q, true) } }
            // "dock" means Dock style before Bigger dock.
            .sortedBy { if (it.name.startsWith(q, true)) 0 else 1 }
            .take(3)
            .map { s ->
                DrawerView.Answer(s.name, "bitlauncher settings", Group.SETTINGS, "gear") {
                    start(Intent(context, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, s.page).putExtra(SettingsActivity.EXTRA_SECTION, s.section), "settings")
                }
            }
    }

    private fun web(q: String): DrawerView.Answer = webAnswer(q, null)

    private val installed = HashMap<String, Pair<Boolean, Long>>()

    /** Is [pkg] on the phone? Remembered for a minute, not asked again on every letter. */
    private fun hasPackage(pkg: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        installed[pkg]?.let { (has, at) -> if (now - at < 60_000) return has }
        val has = try {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (e: Exception) {
            false
        }
        installed[pkg] = has to now
        return has
    }

    /** Search the web for [q] with the chosen engine; Bit Browser if chosen and installed. */
    private fun webAnswer(q: String, kind: String?): DrawerView.Answer {
        val bitBrowser = "com.pixelbrowser.app"
        val pm = context.packageManager
        val engine = prefs.searchEngine
        val hasBit = engine == "bit" && hasPackage(bitBrowser)
        val useBit = engine == "bit" && hasBit
        val label = when {
            useBit -> "Bit Browser"
            engine == "google" -> "Google"
            engine == "duck" -> "DuckDuckGo"
            else -> "Web"
        }
        return DrawerView.Answer(if (kind == null) "Search \"$q\"" else q, if (kind == null) label else "$kind  ·  $label", Group.WEB, "web") {
            val url = Uri.parse(
                if (engine == "google") "https://www.google.com/search?q=" + Uri.encode(q) else "https://duckduckgo.com/?q=" + Uri.encode(q),
            )
            val tries = buildList {
                if (useBit) {
                    add(Intent(Intent.ACTION_VIEW, url).setPackage(bitBrowser))
                    add(Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, q).setPackage(bitBrowser))
                }
                if (engine == "bit") add(Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, q))
                add(Intent(Intent.ACTION_VIEW, url))
            }
            val intent = tries.firstOrNull { it.resolveActivity(pm) != null }
            if (intent == null) say("No browser found to search the web.") else start(intent, "the web")
        }
    }

    companion object {
        private val LOOKUPS = java.util.concurrent.Executors.newSingleThreadExecutor()

        /** One of bitlauncher's own settings: its name, words people might type, and where it lives. */
        class Spot(val name: String, val page: String, val section: String, vararg val words: String)

        val LAUNCHER_SETTINGS = listOf(
            Spot("Grid size", "HOME SCREEN", "GRID", "columns", "rows", "7x9", "layout"),
            Spot("Lock layout", "HOME SCREEN", "LOCK LAYOUT", "unlock layout"),
            Spot("Unfolded screen", "HOME SCREEN", "UNFOLDED", "fold", "inner", "taskbar", "bigger dock", "desk clock"),
            Spot("Dock style", "HOME SCREEN", "DOCK", "shelf"),
            Spot("Icon size", "HOME SCREEN", "ICON SIZE", "bigger icons", "small icons"),
            Spot("Day and night themes", "LOOK", "THEME", "dark mode", "light mode", "light theme", "auto theme"),
            Spot("Labels", "HOME SCREEN", "LABELS", "names"),
            Spot("Page transition", "HOME SCREEN", "PAGE TRANSITION", "cube", "dissolve", "canvas", "swipe"),
            Spot("Home clock", "HOME SCREEN", "HOME CLOCK", "clock"),
            Spot("Gestures", "HOME SCREEN", "GESTURES", "swipe down", "double-tap", "double tap", "pinch"),
            Spot("Work and shift mode", "HOME SCREEN", "SHIFT MODE", "shift", "work"),
            Spot("Accent colour", "LOOK", "ACCENT COLOUR", "color", "colour"),
            Spot("Theme and my theme", "LOOK", "THEME", "dark", "colours", "colors"),
            Spot("Pixel detail", "LOOK", "PIXEL DETAIL", "128", "fine", "chunky", "ultra", "sharp"),
            Spot("Icon look", "LOOK", "ICON LOOK", "icon", "coins", "cartridge", "blocks", "mono"),
            Spot("Icon pack", "LOOK", "ICON PACK", "nova"),
            Spot("Animations", "LOOK", "ANIMATIONS", "motion"),
            Spot("Startup animation", "LOOK", "STARTUP ANIMATION", "boot"),
            Spot("Bitter Searcher", "DRAWER & SEARCH", "BITTER SEARCHER", "search", "google", "duckduckgo"),
            Spot("App drawer", "DRAWER & SEARCH", "APP DRAWER", "contacts", "drawer"),
            Spot("Scene and time of day", "SCENE, PET & WEATHER", "SCENE", "wallpaper", "night", "prairie"),
            Spot("Weather", "SCENE, PET & WEATHER", "WEATHER", "fahrenheit", "celsius", "rain"),
            Spot("Pixel pet", "SCENE, PET & WEATHER", "PET", "cat", "dog", "dragon", "bunny"),
            Spot("Keyboard look", "KEYBOARD", "KEYBOARD LOOK", "keys"),
            Spot("Keyboard options", "KEYBOARD", "KEYBOARD OPTIONS", "number row", "glide", "autocorrect"),
            Spot("Emoji and clipboard", "KEYBOARD", "EMOJI AND CLIPBOARD", "clipboard", "emoji"),
            Spot("One-handed keyboard", "KEYBOARD", "ONE-HANDED", "one hand"),
            Spot("Ringtones, alarms and chimes", "SOUNDS & HAPTICS", "RINGTONES, ALARMS & CHIMES", "sound", "alarm"),
            Spot("Haptics", "SOUNDS & HAPTICS", "HAPTICS", "buzz", "vibrate", "vibration"),
            Spot("Notifications and pop-ups", "LOCK & NOTIFICATIONS", "NOTIFICATIONS", "popup", "pop-up", "dots"),
            Spot("Lock screen", "LOCK & NOTIFICATIONS", "LOCK SCREEN", "google", "charging"),
            Spot("Dots per app", "LOCK & NOTIFICATIONS", "NOTIFICATIONS", "mute dots", "badge"),
            Spot("Updates", "ACCOUNT & BACKUP", "UPDATES", "new version", "version"),
            Spot("Crash notes", "ACCOUNT & BACKUP", "CRASH NOTES", "bug", "crash"),
            Spot("Backup", "ACCOUNT & BACKUP", "BACKUP", "restore", "export"),
            Spot("128bit account", "ACCOUNT & BACKUP", "128BIT ACCOUNT", "sign in", "family"),
        )
    }
}

/**
 * Bitter Searcher's own screen, opened by its widget (or the All Apps widget): every app A–Z with
 * the search box on top. Works whether or not bitlauncher is your home app.
 */
class SearchActivity : Activity() {
    companion object {
        const val EXTRA_MODE = "mode" // "search" (keyboard up) or "apps"
    }

    private lateinit var apps: AppList
    private lateinit var drawer: DrawerView
    private lateinit var search: BitterSearch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Pixel.load(this)
        val prefs = Prefs(this)
        IconStyles.current = prefs.iconStyle
        IconStyles.accent = prefs.accent
        IconStyles.tile = prefs.iconTile
        val icons = IconCache(this)
        drawer = DrawerView(this) { view, entry ->
            view.tagItem = entry.key
            view.sprite = icons.get(entry.key)
            view.label = entry.label
            view.accent = prefs.accent
            view.iconSizeDp = prefs.iconDp()
            view.showLabel = prefs.labels
            view.setOnClickListener { open(entry) }
        }
        val usage = Usage(this)
        drawer.openedCount = { usage.count(it.key) }
        drawer.setAccent(prefs.accent)
        drawer.onOpenFirst = { open(it) }
        search = BitterSearch(this) { finish() }
        drawer.answersFor = { q, matches -> search.answers(q, matches) }
        drawer.onPullRelease = { _, _ -> finish() }
        val title = Pixel.label(this, "BITTER SEARCHER", 10f, prefs.accent)
        val root = FrameLayout(this).apply {
            setBackgroundColor(Pixel.BG)
            addView(drawer, FrameLayout.LayoutParams(-1, -1))
            addView(title, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { leftMargin = Pixel.dpi(context, 18) })
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            (title.layoutParams as FrameLayout.LayoutParams).topMargin = bars.top + Pixel.dpi(this, 12)
            title.requestLayout()
            drawer.setPadding(0, bars.top + Pixel.dpi(this, 36), 0, 0)
            drawer.setBottomInset(bars.bottom)
            insets
        }
        val searchMode = intent.getStringExtra(EXTRA_MODE) != "apps"
        val view = if (searchMode) BitterSearchView(this, icons, { visibleApps(prefs) }, ::open, search) else null
        if (view != null) {
            root.removeView(drawer)
            root.addView(view, 0, FrameLayout.LayoutParams(-1, -1))
            root.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
                (title.layoutParams as FrameLayout.LayoutParams).topMargin = bars.top + Pixel.dpi(this, 12)
                title.requestLayout()
                view.setPadding(view.paddingLeft, bars.top + Pixel.dpi(this, 36), view.paddingRight, bars.bottom)
                insets
            }
        }
        setContentView(root)
        Pixel.barIcons(window)
        apps = AppList(this, icons) {
            if (view != null) view.render() else drawer.setApps(visibleApps(prefs))
        }
        apps.start()
        if (view != null) {
            view.post { view.showKeyboard() }
        } else {
            drawer.visibility = View.VISIBLE
            drawer.reset()
        }
    }

    private fun visibleApps(prefs: Prefs): List<AppEntry> {
        if (!::apps.isInitialized) return emptyList()
        val hidden = prefs.hidden
        return apps.apps.filter { it.key.id() !in hidden }
    }

    private fun open(entry: AppEntry) {
        try {
            val user = apps.userFor(entry.key) ?: throw IllegalStateException()
            apps.launcher.startMainActivity(apps.component(entry.key), user, null, null)
            Usage(this).record(entry.key)
            finish()
        } catch (e: Exception) {
            Pixel.say(this, "${entry.label} can't be opened. It may have been uninstalled or disabled.")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        apps.stop()
        search.close()
    }
}

/** Draws the two home-screen widgets as crisp pixel bitmaps, sized to the widget. */
object SearchWidgets {
    private val MAGNIFIER = arrayOf(".###..", "#...#.", "#...#.", "#...#.", ".###..", "....##", ".....#")
    private val GRID = arrayOf("##.##.##", "##.##.##", "........", "##.##.##", "##.##.##", "........", "##.##.##", "##.##.##")

    fun render(context: Context, wPx: Int, hPx: Int, label: String, sprite: Array<String>, accent: Int, icon: Bitmap? = null): Bitmap {
        val bmp = Bitmap.createBitmap(wPx.coerceAtLeast(8), hPx.coerceAtLeast(8), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val panel = PanelDrawable(context, withAlpha(Pixel.PANEL, 235), accent)
        panel.setBounds(0, 0, bmp.width, bmp.height)
        panel.draw(c)
        val u = (bmp.height / 14).coerceAtLeast(2).toFloat()
        val p = Paint()
        val sx = u * 3
        if (icon != null) {
            // The 64x64 pixel icon, a whole-number size so its pixels stay square.
            val side = (bmp.height * 0.62f / 64).toInt().coerceAtLeast(1) * 64f
            val top = (bmp.height - side) / 2f
            c.drawBitmap(icon, null, android.graphics.RectF(sx, top, sx + side, top + side), Paint().apply { isFilterBitmap = false })
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Pixel.font(context); color = Pixel.INK
                textSize = (bmp.height * 0.26f).coerceAtMost(Pixel.dp(context, 16f)); letterSpacing = 0.06f
            }
            val tx = sx + side + u * 3
            if (tx < bmp.width - u * 4) c.drawText(label, tx, bmp.height / 2f + text.textSize / 2.6f, text)
            return bmp
        }
        val sy = (bmp.height - sprite.size * u) / 2f - u * 0.5f
        p.color = accent
        for (r in sprite.indices) for (col in sprite[r].indices) if (sprite[r][col] == '#') {
            c.drawRect(sx + col * u, sy + r * u, sx + (col + 1) * u, sy + (r + 1) * u, p)
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Pixel.font(context)
            color = Pixel.INK
            textSize = (bmp.height * 0.26f).coerceAtMost(Pixel.dp(context, 16f))
            letterSpacing = 0.06f
        }
        val tx = sx + sprite[0].length * u + u * 3
        if (tx < bmp.width - u * 4) c.drawText(label, tx, bmp.height / 2f + text.textSize / 2.6f, text)
        return bmp
    }

    fun update(context: Context, manager: AppWidgetManager, ids: IntArray, mode: String) {
        val prefs = Prefs(context)
        Pixel.load(context)
        val d = context.resources.displayMetrics.density
        for (id in ids) {
            val o = manager.getAppWidgetOptions(id)
            val w = (o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, if (mode == "apps") 110 else 280) * d).toInt()
            val h = (o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 48) * d).toInt().coerceAtMost((72 * d).toInt())
            val bmp = if (mode == "apps") render(context, w, h, "ALL APPS", GRID, prefs.accent, PixelIcons.get(context, "folder"))
                else render(context, w, h, "BITTER SEARCHER", MAGNIFIER, prefs.accent, PixelIcons.get(context, "search"))
            val views = RemoteViews(context.packageName, R.layout.widget_image)
            views.setImageViewBitmap(R.id.widget_image, bmp)
            views.setContentDescription(R.id.widget_image, if (mode == "apps") "All apps" else "Bitter Searcher")
            val open = Intent(context, SearchActivity::class.java).putExtra(SearchActivity.EXTRA_MODE, mode)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            views.setOnClickPendingIntent(R.id.widget_image, PendingIntent.getActivity(context, if (mode == "apps") 2 else 1, open,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            manager.updateAppWidget(id, views)
        }
    }

    /** Redraw every placed widget (after the accent or theme changes). */
    fun refreshAll(context: Context) {
        val m = AppWidgetManager.getInstance(context) ?: return
        update(context, m, m.getAppWidgetIds(ComponentName(context, BitterSearchWidget::class.java)), "search")
        update(context, m, m.getAppWidgetIds(ComponentName(context, AllAppsWidget::class.java)), "apps")
        PixelWidgets.refreshAll(context)
    }
}

/** The Bitter Searcher bar for any home screen. */
class BitterSearchWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = SearchWidgets.update(context, manager, ids, "search")
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) =
        SearchWidgets.update(context, manager, intArrayOf(id), "search")
}

/** A button that opens every app, A–Z, for any home screen. */
class AllAppsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = SearchWidgets.update(context, manager, ids, "apps")
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) =
        SearchWidgets.update(context, manager, intArrayOf(id), "apps")
}

/** Photos, videos and music by name, from the phone's media store. Only with permission, only on the phone. */
object FileSearch {
    data class Found(val name: String, val kind: String, val uri: Uri, val mime: String)

    fun permissions(): Array<String> = if (android.os.Build.VERSION.SDK_INT >= 33)
        arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO, android.Manifest.permission.READ_MEDIA_AUDIO)
        else arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)

    fun allowed(c: Context) = permissions().any { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun find(c: Context, q: String, on: Boolean, max: Int = 4): List<Found> {
        if (!on || q.length < 2 || !allowed(c)) return emptyList()
        val out = mutableListOf<Found>()
        val kinds = listOf(
            Triple(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Photo", "image/*"),
            Triple(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "Video", "video/*"),
            Triple(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "Music", "audio/*"),
        )
        for ((base, kind, mime) in kinds) {
            if (out.size >= max) break
            try {
                c.contentResolver.query(
                    base,
                    arrayOf(android.provider.MediaStore.MediaColumns._ID, android.provider.MediaStore.MediaColumns.DISPLAY_NAME),
                    "${android.provider.MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                    arrayOf("%$q%"),
                    "${android.provider.MediaStore.MediaColumns.DATE_MODIFIED} DESC",
                )?.use { cur ->
                    while (cur.moveToNext() && out.size < max) {
                        out += Found(cur.getString(1) ?: continue, kind, ContentUris.withAppendedId(base, cur.getLong(0)), mime)
                    }
                }
            } catch (e: Exception) {
            }
        }
        return out
    }
}

/** Live search suggestions, fetched off the main thread and kept briefly in memory. Nothing is saved. */
object Suggest {
    private val cache = object : LinkedHashMap<String, List<String>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > 40
    }
    private val inFlight = HashSet<String>()
    private val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun cached(engine: String, q: String): List<String>? = synchronized(cache) { cache["$engine|${q.lowercase()}"] }

    fun fetch(engine: String, q: String, then: () -> Unit) {
        val key = "$engine|${q.lowercase()}"
        synchronized(cache) { if (key in cache || !inFlight.add(key)) return }
        pool.execute {
            val list = try {
                val url = if (engine == "google") "https://suggestqueries.google.com/complete/search?client=firefox&q=" + Uri.encode(q)
                    else "https://duckduckgo.com/ac/?type=list&q=" + Uri.encode(q)
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 2500
                c.readTimeout = 2500
                val body = c.inputStream.bufferedReader().use { it.readText() }
                parse(body)
            } catch (e: Exception) {
                emptyList()
            }
            synchronized(cache) {
                inFlight.remove(key)
                cache[key] = list
            }
            if (list.isNotEmpty()) main.post(then)
        }
    }

    /** Both engines answer ["what you typed", ["suggestion", ...]]. */
    fun parse(body: String): List<String> = try {
        val arr = org.json.JSONArray(body).getJSONArray(1)
        (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }.take(6)
    } catch (e: Exception) {
        emptyList()
    }
}
