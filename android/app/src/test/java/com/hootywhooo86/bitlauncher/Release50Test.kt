package com.hootywhooo86.bitlauncher

import android.app.AlarmManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import android.provider.AlarmClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

/** 0.50: search that answers, day and night themes, pixel widgets, picking several icons, quieter dots, updates, crash notes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Release50Test {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun key(name: String) = AppKey("com.$name", "com.$name.Main", 0)
    private val rates = """{"amount":1.0,"base":"EUR","date":"2026-12-28","rates":{"USD":1.0,"CAD":1.5,"JPY":160.0,"GBP":0.8}}"""

    private fun <T : View> all(v: View, c: Class<T>, out: MutableList<T> = mutableListOf()): List<T> {
        if (c.isInstance(v)) out += c.cast(v)!!
        if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), c, out)
        return out
    }

    private fun tap(root: View, text: String) = all(root, TextView::class.java).first { it.text.toString() == text && it.isShown }.performClick()
    private fun says(root: View, text: String) = all(root, TextView::class.java).any { it.isShown && it.text.toString().contains(text, true) }

    private fun shot(b: Bitmap, name: String) {
        val dir = System.getenv("SHOT_DIR") ?: return
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shot(v: View, name: String, wall: Int = Pixel.BG) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        b.eraseColor(wall)
        v.draw(Canvas(b))
        shot(b, name)
    }

    @After
    fun clear() {
        NotificationHub.replaceAll(emptyList())
        Prefs(ctx).apply { themeAuto = false; theme = "default" }
        Pixel.load(ctx)
    }

    // ---------------------------------------------------------------- reading what was typed

    @Test
    fun timersAreReadTheWaysPeopleSayThem() {
        for ((q, s) in listOf("timer 10 min" to 600, "10 min timer" to 600, "timer 10" to 600, "set a timer for 5 minutes" to 300, "timer 1h 30m" to 5400,
            "timer 1 hour and 15 min" to 4500, "timer 90 seconds" to 90, "timer 1.5 h" to 5400, "45s timer" to 45)) assertEquals(q, s, Ask.timer(q))
        for (q in listOf("timer", "10 min", "timer app", "timer 10 apples", "timer 0", "timer 30 hours", "egg timer 10")) assertNull(q, Ask.timer(q))
        assertEquals("1 h 30 min", Ask.length(5400))
        assertEquals("45 s", Ask.length(45))
    }

    @Test
    fun alarmsAreReadToo() {
        assertEquals(7 to 30, Ask.alarm("alarm 7:30"))
        assertEquals(19 to 30, Ask.alarm("alarm 7:30 pm"))
        assertEquals(0 to 0, Ask.alarm("set an alarm for 12am"))
        assertEquals(12 to 15, Ask.alarm("alarm 12:15 pm"))
        assertEquals(6 to 45, Ask.alarm("wake me up at 6:45"))
        assertEquals(22 to 0, Ask.alarm("alarm 22"))
        for (q in listOf("alarm", "alarm 25", "alarm 7:80", "alarm 13 pm", "7:30")) assertNull(q, Ask.alarm(q))
    }

    @Test
    fun moneyIsReadInWordsCodesAndSigns() {
        fun m(q: String, home: String = "CAD") = Ask.money(q, home)
        assertEquals(Ask.Money(20.0, "USD", "CAD"), m("20 usd in cad"))
        assertEquals(Ask.Money(20.0, "USD", "CAD"), m("20usd to cad"))
        assertEquals(Ask.Money(20.0, "USD", "CAD"), m("20 usd"))
        assertEquals(Ask.Money(20.0, "USD", "CAD"), m("$20 in cad")) // your own dollars into themselves is no question
        assertEquals(Ask.Money(20.0, "CAD", "EUR"), m("$20 in euros"))
        assertEquals(Ask.Money(20.0, "USD", "EUR"), m("$20 in euros", "EUR"))
        assertEquals(Ask.Money(1250.5, "GBP", "USD"), m("£1,250.50 to us dollars"))
        assertEquals(Ask.Money(5.0, "CAD", "JPY"), m("5 bucks in yen"))
        assertEquals(Ask.Money(100.0, "JPY", "CAD"), m("¥100"))
        for (q in listOf("20", "$20", "20 cad", "5 km to mi", "20 pounds", "20 apples in cad", "windows 11", "2 try", "usd in cad")) {
            if (q == "2 try") continue // Turkish lira, fairly enough
            assertNull(q, m(q))
        }
        val t = RateTable.parse(rates)
        assertEquals(30.0, t.convert(Ask.Money(20.0, "USD", "CAD"))!!, 1e-9)
        assertEquals(12.5, t.convert(Ask.Money(10.0, "GBP", "EUR"))!!, 1e-9)
        assertNull(t.convert(Ask.Money(10.0, "GBP", "ZAR")))
    }

    // ---------------------------------------------------------------- answers

    @Test
    fun searchAnswersFirstAndActs() {
        Rates.put(ctx, rates)
        val s = BitterSearch(ctx) {}
        val money = s.answers("20 usd in cad", 0)
        assertEquals("= 30.00 CAD", money.first().title)
        assertTrue(money.first().detail, money.first().detail.contains("28 Dec"))
        assertFalse("an answer doesn't need the web", money.any { it.group == DrawerView.Group.WEB })
        assertEquals("= 3,200 JPY", s.answers("20 usd to yen", 0).first().title)

        s.answers("timer 10 min", 0).first().action()
        val timer = shadowOf(ctx).nextStartedActivity
        assertEquals(AlarmClock.ACTION_SET_TIMER, timer.action)
        assertEquals(600, timer.getIntExtra(AlarmClock.EXTRA_LENGTH, 0))
        s.answers("alarm 7:30 pm", 0).first().action()
        val alarm = shadowOf(ctx).nextStartedActivity
        assertEquals(19, alarm.getIntExtra(AlarmClock.EXTRA_HOUR, -1))
        assertEquals(30, alarm.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))

        assertTrue(s.answers("flashlight", 0).first().title.startsWith("Turn the flashlight"))
        assertTrue(s.answers("batt", 0).first().title.startsWith("Search")) // only the start of it: still a web search first
        assertTrue(s.answers("batt", 0).any { it.title.startsWith("Battery ") })
        s.close()

        Prefs(ctx).searchMoney = false
        val off = s.answers("20 usd in cad", 0).first()
        assertTrue(off.detail, off.detail.contains("off"))
        off.action()
        assertTrue(Prefs(ctx).searchMoney)
    }

    private fun searchScreen(): Pair<android.app.Activity, BitterSearchView> {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val apps = listOf("Maps", "Messages", "Music", "Camera", "Calendar", "Gmail").map { AppEntry(key(it.lowercase()), it) }
        val v = BitterSearchView(a, IconCache(a), { apps }, {}, BitterSearch(a) {})
        a.setContentView(v)
        v.setBackgroundColor(Pixel.BG)
        idle()
        return a to v
    }

    @Test
    fun theSearchScreenGroupsAndMarks() {
        Rates.put(ctx, rates)
        for (theme in listOf("default", "paper")) {
            Prefs(ctx).theme = theme
            Pixel.load(ctx)
            SearchHistory.clear(ctx)
            for (q in listOf("tattoo shops", "hockey scores", "20 usd in cad")) SearchHistory.add(ctx, q)
            NotificationHub.replaceAll(listOf(Note("a", "com.messages", 0, "Sam", "Music later?", android.app.Notification.VISIBILITY_PUBLIC, null, null, false, false, 1L)))
            val (a, v) = searchScreen()
            assertTrue(says(v, "timer 10 min"))
            shot(a.window.decorView, "s50_blank_$theme")
            v.field.setText("20 usd in cad"); idle()
            assertTrue(says(v, "= 30.00 CAD"))
            assertTrue("no apps, no empty row", all(v, AppIconView::class.java).none { it.isShown })
            shot(a.window.decorView, "s50_money_$theme")
            v.field.setText("music"); idle()
            assertTrue(says(v, "ON THIS PHONE") && says(v, "WEB") && says(v, "SEARCH IN"))
            assertFalse("Go opens the app, so no answer claims it", says(v, "GO"))
            shot(a.window.decorView, "s50_music_$theme")
            v.field.setText("dark"); idle()
            assertTrue(all(v, TextView::class.java).any { it.isShown && it.text.toString() == "GO" })
            shot(a.window.decorView, "s50_dark_$theme")
            v.field.setText("timer 10 min"); idle()
            shot(a.window.decorView, "s50_timer_$theme")
            all(v, TextView::class.java).first { it.contentDescription == "Clear" }.performClick()
            assertEquals("", v.field.text.toString())
        }
    }

    // ---------------------------------------------------------------- themes

    @Test
    fun everyThemeCanBeRead() {
        for (t in Pixel.THEMES) {
            for (on in listOf(t.bg, t.panel)) {
                assertTrue("${t.name} text", Colors.contrast(t.ink, on) >= 4.5)
                assertTrue("${t.name} quiet text ${Colors.contrast(t.muted, on)}", Colors.contrast(t.muted, on) >= 3.5)
            }
            Prefs(ctx).theme = t.key
            Pixel.load(ctx)
            for (c in Pixel.ACCENTS) {
                Prefs(ctx).accent = c
                assertEquals("the pick itself is kept", c, Prefs(ctx).accentPicked)
                assertTrue("${t.name} accent", Colors.contrast(Prefs(ctx).accent, t.bg) >= if (Pixel.isLight()) 3.9 else 2.5)
            }
        }
        Prefs(ctx).accent = Pixel.ACCENTS[0]
    }

    @Test
    fun themesFollowThePhone() {
        val prefs = Prefs(ctx)
        prefs.themeAuto = true
        prefs.themeDay = "paper"
        prefs.themeNight = "amber"
        RuntimeEnvironment.setQualifiers("+notnight")
        Pixel.load(ctx)
        assertEquals("paper", Pixel.theme.key)
        RuntimeEnvironment.setQualifiers("+night")
        Pixel.load(ctx)
        assertEquals("amber", Pixel.theme.key)
        prefs.themeAuto = false
        Pixel.load(ctx)
        assertEquals("default", Pixel.theme.key)
    }

    @Test
    fun lightThemeScreens() {
        Prefs(ctx).theme = "paper"
        Pixel.load(ctx)
        for ((page, name) in listOf(null to "menu", "LOOK" to "look", "ACCOUNT & BACKUP" to "account", "LOCK & NOTIFICATIONS" to "notes")) {
            val i = android.content.Intent().putExtra(SettingsActivity.EXTRA_PAGE, page)
            val a = Robolectric.buildActivity(SettingsActivity::class.java, i).setup().get()
            idle()
            shot(a.window.decorView, "l50_settings_$name")
        }
        val c = home(AppItem(key("maps"), 0, 0), AppItem(key("music"), 1, 0), FolderItem("Mine", mutableListOf(key("a"), key("b")), 2, 0))
        shot(c.get().window.decorView, "l50_home", 0xFF24324A.toInt())
        val lock = Robolectric.buildActivity(LockActivity::class.java).setup().get()
        idle()
        shot(lock.window.decorView, "l50_lock")
        Prefs(ctx).themeAuto = true
        val look = Robolectric.buildActivity(SettingsActivity::class.java, android.content.Intent().putExtra(SettingsActivity.EXTRA_PAGE, "LOOK").putExtra(SettingsActivity.EXTRA_SECTION, "THEME")).setup().get()
        idle()
        assertTrue(says(look.window.decorView, "BY NIGHT"))
        shot(look.window.decorView, "l50_daynight")
    }

    // ---------------------------------------------------------------- home

    private fun home(vararg items: Item, more: List<Item> = emptyList()): org.robolectric.android.controller.ActivityController<LauncherActivity> {
        val l = HomeLayout.empty(GridSize.SMALL)
        l.pages[0].addAll(items)
        if (more.isNotEmpty()) l.pages.add(more.toMutableList())
        LayoutStore(ctx).save(l)
        return Robolectric.buildActivity(LauncherActivity::class.java).setup().also { idle() }
    }

    private fun saved() = LayoutStore(ctx).load(GridSize.SMALL)
    private fun icons(a: LauncherActivity) = all(all(a.window.decorView, Workspace::class.java).single(), AppIconView::class.java)
    private fun pick(a: LauncherActivity, vararg names: String) {
        val m = LauncherActivity::class.java.getDeclaredMethod("startPicking", Item::class.java).apply { isAccessible = true }
        m.invoke(a, null)
        for (n in names) icons(a).first { (it.tagItem as? AppKey) == key(n) }.performClick()
        idle()
    }

    @Test
    fun severalIconsBecomeAFolder() {
        val a = home(AppItem(key("a"), 0, 0), AppItem(key("b"), 1, 0), AppItem(key("c"), 2, 0)).get()
        pick(a, "a", "c")
        assertNull("ticking an icon doesn't open it", shadowOf(a).nextStartedActivity)
        assertEquals(listOf(true, false, true), icons(a).map { it.picked })
        shot(a.window.decorView, "h50_pick", 0xFF24324A.toInt())
        val root = a.window.decorView
        tap(root, "FOLDER"); idle()
        val page = saved().pages[0]
        val folder = page.filterIsInstance<FolderItem>().single()
        assertEquals(listOf(key("a"), key("c")), folder.apps)
        assertEquals(0 to 0, folder.x to folder.y)
        assertEquals(2, page.size)
        assertTrue("picking is over", icons(a).all { it.picked == null })
        tap(root, "UNDO"); idle()
        assertEquals(3, saved().pages[0].size)
    }

    @Test
    fun severalIconsMoveOrGoTogether() {
        val a = home(AppItem(key("a"), 0, 0), AppItem(key("b"), 1, 0), more = listOf(AppItem(key("d"), 0, 0))).get()
        pick(a, "a", "b")
        all(a.window.decorView, Workspace::class.java).single().snapTo(1, animate = false)
        tap(a.window.decorView, "MOVE HERE"); idle()
        assertEquals(setOf(key("a"), key("b"), key("d")), saved().pages[1].map { (it as AppItem).app }.toSet())
        assertEquals("nothing on top of anything", 3, saved().pages[1].map { it.x to it.y }.toSet().size)
        assertTrue(saved().pages[0].isEmpty())
        pick(a, "d", "a")
        tap(a.window.decorView, "REMOVE"); idle()
        assertEquals(listOf(key("b")), saved().allApps())
        pick(a)
        tap(a.window.decorView, "FOLDER") // nothing picked: says so, changes nothing
        assertEquals(listOf(key("b")), saved().allApps())
        tap(a.window.decorView, "DONE")
        assertTrue(icons(a).all { it.picked == null })
    }

    @Test
    fun oneNoisyAppCanLoseItsDots() {
        val v = android.app.Notification.VISIBILITY_PUBLIC
        NotificationHub.replaceAll(listOf(Note("a", "com.a", 0, "Hi", "x", v, null, null, false, false, 1L), Note("b", "com.b", 0, "Hi", "x", v, null, null, false, false, 1L)))
        Prefs(ctx).apply { dots = true; dotsMuted = setOf("com.a/0") }
        val a = home(AppItem(key("a"), 0, 0), AppItem(key("b"), 1, 0), FolderItem("F", mutableListOf(key("a"), key("z")), 2, 0)).get()
        assertEquals(listOf(false, true, false), icons(a).map { it.hasDot })
        val back = Prefs(ctx).let { p -> p.toJson().also { _ -> p.dotsMuted = emptySet() }.also { p.restore(it) }; p.dotsMuted }
        assertEquals("it's in the backup", setOf("com.a/0"), back)
    }

    @Test
    fun looksThatAreGoneBecomeNormalOnes() {
        val prefs = Prefs(ctx)
        prefs.apply { scene = "railway"; dockStyle = "rail"; kbLook = "rail"; lockStyle = "departures"; chargeStyle = "train" }
        fun now() = listOf(prefs.scene, prefs.dockStyle, prefs.kbLook, prefs.lockStyle, prefs.chargeStyle)
        val normal = listOf("prairie", "panel", "classic", "classic", "battery")
        assertEquals(normal, now())
        // An old backup too.
        prefs.restore(org.json.JSONObject().put("scene", "railway").put("dockStyle", "rail").put("chargeStyle", "train"))
        assertEquals(normal, now())
        for ((key, list) in listOf(prefs.scene to SceneView.SCENES, prefs.dockStyle to DockStyles.ALL, prefs.chargeStyle to ChargeView.STYLES)) assertTrue(key, list.any { it.first == key })
        prefs.apply { scene = "none" }
    }

    // ---------------------------------------------------------------- updates and crash notes

    @Test
    fun aNewVersionIsMentionedOnce() {
        assertTrue(Updates.newer("0.50.0", "0.49.0"))
        assertTrue(Updates.newer("v0.50.0", "0.9.9"))
        assertTrue(Updates.newer("1.0", "0.99.9"))
        assertFalse(Updates.newer("0.50.0", "0.50.0"))
        assertFalse(Updates.newer("0.49.9", "0.50.0"))
        assertFalse(Updates.newer("nightly", "0.50.0"))
        // Home would ask GitHub for real, and the true answer would replace this one.
        ctx.getSharedPreferences("updates", android.content.Context.MODE_PRIVATE).edit().putLong("tried", System.currentTimeMillis()).commit()
        Updates.found(ctx, "v99.1.0")
        val a = home(AppItem(key("a"), 0, 0)).get()
        assertTrue(says(a.window.decorView, "99.1.0 is out"))
        shot(a.window.decorView, "h50_update", 0xFF24324A.toInt())
        tap(a.window.decorView, "GET IT")
        assertEquals(Updates.PAGE, shadowOf(a).nextStartedActivity.dataString)
        assertNull(Updates.toMention(ctx))
        assertEquals("Settings still has it", "99.1.0", Updates.waiting(ctx))
        Updates.found(ctx, "v99.2.0")
        assertEquals("the next one is news again", "99.2.0", Updates.toMention(ctx))
        Updates.found(ctx, "v0.1.0")
        assertNull(Updates.waiting(ctx))
    }

    @Test
    fun aCrashLeavesANoteAndStillCrashes() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        try {
            CrashNotes.clear(ctx)
            var passedOn: Throwable? = null
            Thread.setDefaultUncaughtExceptionHandler { _, e -> passedOn = e }
            CrashNotes.install(ctx)
            CrashNotes.install(ctx) // twice still means one note
            val boom = IllegalStateException("boom")
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), boom)
            assertEquals("Android still hears about it", boom, passedOn)
            assertTrue(CrashNotes.unseen(ctx))
            assertTrue(CrashNotes.all(ctx).single().contains("boom") && CrashNotes.all(ctx).single().contains("Release50Test"))
            repeat(7) { CrashNotes.write(ctx, "again $it", "trace") }
            assertEquals(5, CrashNotes.all(ctx).size)
            assertTrue(CrashNotes.all(ctx).first().startsWith("again 6"))
            val a = home(AppItem(key("a"), 0, 0)).get()
            assertTrue(says(a.window.decorView, "stopped working"))
            tap(a.window.decorView, "SEE NOTE")
            assertEquals("CRASH NOTES", shadowOf(a).nextStartedActivity.getStringExtra(SettingsActivity.EXTRA_SECTION))
            assertFalse(CrashNotes.unseen(ctx))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
            CrashNotes.clear(ctx)
        }
    }

    // ---------------------------------------------------------------- widgets

    private fun reading(at: Long) {
        val day = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val raw = """{"latitude":52.4,"longitude":-113.7,"utc_offset_seconds":0,"current":{"temperature_2m":-8.2,"apparent_temperature":-12,"weather_code":73,"wind_speed_10m":9},
            "daily":{"temperature_2m_max":[-4],"temperature_2m_min":[-15],"sunrise":["${day}T00:01"],"sunset":["${day}T23:59"]}}"""
        File(ctx.filesDir, "weather.json").writeText(org.json.JSONObject().put("raw", raw).put("at", at).put("place", "Here").toString())
    }

    @Test
    fun widgetsDrawAtEverySize() {
        reading(System.currentTimeMillis())
        @Suppress("DEPRECATION")
        ctx.sendStickyBroadcast(android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED).putExtra("level", 76).putExtra("scale", 100).putExtra("plugged", 0))
        assertEquals(76 to false, PixelWidgets.battery(ctx))
        for (theme in listOf("default", "paper")) {
            Prefs(ctx).apply { this.theme = theme; weather = true }
            Pixel.load(ctx)
            val sheet = Bitmap.createBitmap(1500, 1500, Bitmap.Config.ARGB_8888)
            val c = Canvas(sheet).also { it.drawColor(0xFF5A6B85.toInt()) }
            var y = 10f
            for ((kind, _) in PixelWidgets.KINDS) {
                var x = 10f
                for ((w, h) in listOf(720 to 340, 420 to 160, 300 to 300)) {
                    val b = PixelWidgets.render(ctx, kind, w, h)
                    assertEquals(w to h, b.width to b.height)
                    c.drawBitmap(b, x, y, Paint())
                    x += w + 15
                }
                y += 360
            }
            shot(sheet, "w50_$theme")
            if (theme == "default") for ((kind, w, h) in listOf(Triple("clock", 480, 260), Triple("weather", 480, 300), Triple("battery", 400, 200), Triple("pet", 300, 300))) {
                shot(PixelWidgets.render(ctx, kind, w, h), "preview_$kind")
            }
        }
        // Off says so; it never makes a number up.
        Prefs(ctx).weather = false
        shot(PixelWidgets.render(ctx, "weather", 480, 200), "w50_weather_off")
    }

    @Test
    fun theAlarmOnlyRunsWhileAWidgetIsPlaced() {
        val alarms = shadowOf(ctx.getSystemService(AlarmManager::class.java))
        PixelWidgets.schedule(ctx)
        assertNull(alarms.peekNextScheduledAlarm())
        val m = shadowOf(android.appwidget.AppWidgetManager.getInstance(ctx))
        val id = m.createWidget(ClockWidget::class.java, R.layout.widget_image)
        PixelWidgets.schedule(ctx)
        val next = alarms.peekNextScheduledAlarm()
        assertNotNull(next)
        assertEquals("never wakes the phone", AlarmManager.RTC, next!!.type)
        assertTrue("on the next minute", next.triggerAtTime - System.currentTimeMillis() in 0..61_000)
        assertNotNull(m.getViewFor(id))
        assertNotEquals(0, id)
        var finished = false
        PixelWidgets.tick(ctx) { finished = true }
        idle()
        assertTrue(finished)
    }
}
