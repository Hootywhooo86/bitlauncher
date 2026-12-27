package com.hootywhooo86.bitlauncher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.GridView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

/** 0.49: smoother home, even pixels, smarter search, app pairs, icons that make room, spoken names. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Release49Test {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun key(name: String) = AppKey("com.$name", "com.$name.Main", 0)
    private fun app(name: String) = AppEntry(key(name.filter { it.isLetterOrDigit() }.lowercase()), name)

    private fun <T : View> all(v: View, c: Class<T>, out: MutableList<T> = mutableListOf()): List<T> {
        if (c.isInstance(v)) out += c.cast(v)!!
        if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), c, out)
        return out
    }

    private fun shot(b: Bitmap, name: String) {
        val dir = System.getenv("SHOT_DIR") ?: return
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun names(q: String, vararg apps: String, opened: (AppEntry) -> Int = { 0 }) =
        AppSearch.find(apps.map(::app).sortedBy { it.label }, q, opened).map { it.label }

    // ---------------------------------------------------------------- search

    @Test
    fun appSearchKnowsInitialsWordsAndSlips() {
        val phone = arrayOf("Gmail", "Google Maps", "YouTube", "YouTube Music", "WhatsApp", "Café Finder", "Calculator", "Photos")
        assertEquals(listOf("Gmail", "Google Maps"), names("gm", *phone))
        assertEquals("YouTube", names("yt", *phone).first())
        assertEquals(listOf("Google Maps"), names("goo ma", *phone))
        assertEquals(listOf("Google Maps"), names("maps", *phone))
        assertEquals("YouTube Music", names("youtubemusic", *phone).first())
        assertEquals("Café Finder", names("cafe", *phone).first())
        assertEquals(listOf("WhatsApp"), names("whastapp", *phone)) // two letters swapped
        assertEquals(listOf("Calculator"), names("calculater", *phone))
        assertEquals(listOf("Photos"), names("photso", *phone))
        // Slips never crowd out real matches, and short searches allow none.
        assertEquals(listOf("Photos"), names("phot", *phone))
        assertTrue(names("zzz", *phone).isEmpty())
        assertTrue(names("weather tomorrow", *phone).isEmpty())
    }

    @Test
    fun equalMatchesGoMostUsedFirst() {
        val opened = { a: AppEntry -> if (a.label == "Calendar") 9 else if (a.label == "Camera") 3 else 0 }
        assertEquals(listOf("Calendar", "Camera", "Calculator"), names("ca", "Calculator", "Calendar", "Camera", opened = opened))
        // Use never lifts a worse match over a better one.
        assertEquals("Maps", names("maps", "Maps", "Heat Maps") { if (it.label == "Heat Maps") 50 else 0 }.first())
    }

    @Test
    fun goOpensOnlyWhatYouClearlyMeant() {
        assertTrue(AppSearch.sure(app("Google Maps"), "gm"))
        assertTrue(AppSearch.sure(app("Google Maps"), "maps"))
        assertFalse(AppSearch.sure(app("Photos"), "photso"))
        assertFalse(AppSearch.sure(app("Snapchat"), "chat"))
    }

    @Test
    fun everySettingSearchLandsOnItsSection() {
        for (s in BitterSearch.LAUNCHER_SETTINGS) {
            val i = android.content.Intent().putExtra(SettingsActivity.EXTRA_PAGE, s.page)
            val root = Robolectric.buildActivity(SettingsActivity::class.java, i).setup().get().window.decorView
            assertTrue("${s.name}: no ${s.section} on ${s.page}", all(root, android.widget.TextView::class.java).any { it.text.toString() == s.section })
        }
        val search = BitterSearch(ctx) {}
        assertEquals("Dock style", search.answers("dock", 0).first { it.detail == "bitlauncher settings" }.title)
        search.answers("dock", 0).first { it.detail == "bitlauncher settings" }.action()
        val sent = shadowOf(ctx).nextStartedActivity
        assertEquals("DOCK", sent.getStringExtra(SettingsActivity.EXTRA_SECTION))
        assertEquals("HOME SCREEN", sent.getStringExtra(SettingsActivity.EXTRA_PAGE))
    }

    @Test
    fun settingsOpensScrolledToTheSection() {
        val i = android.content.Intent().putExtra(SettingsActivity.EXTRA_PAGE, "HOME SCREEN").putExtra(SettingsActivity.EXTRA_SECTION, "DOCK")
        val c = Robolectric.buildActivity(SettingsActivity::class.java, i).setup()
        idle()
        val scroll = { all(c.get().window.decorView, android.widget.ScrollView::class.java).first().scrollY }
        val dock = scroll()
        assertTrue(dock > 0)
        // Already open, and search points somewhere else.
        c.pause().newIntent(android.content.Intent().putExtra(SettingsActivity.EXTRA_PAGE, "HOME SCREEN").putExtra(SettingsActivity.EXTRA_SECTION, "GESTURES")).resume()
        idle()
        assertTrue(scroll() > dock)
    }

    // ---------------------------------------------------------------- the A-Z strip

    @Test
    fun theStripJumpsToALetter() {
        val drawer = DrawerView(ctx) { v, e -> v.label = e.label }
        drawer.setColumns(4)
        drawer.setAccent(Pixel.ACCENTS[0])
        val apps = ('A'..'Z').flatMap { c -> listOf(app("$c one"), app("$c two"), app("$c three")) }
        drawer.setApps(listOf(app("1Password")) + apps)
        val w = View.MeasureSpec.makeMeasureSpec(1078, View.MeasureSpec.EXACTLY)
        val h = View.MeasureSpec.makeMeasureSpec(1900, View.MeasureSpec.EXACTLY)
        drawer.measure(w, h)
        drawer.layout(0, 0, 1078, 1900)
        assertEquals('#', drawer.stripLetters().first())
        assertEquals(27, drawer.stripLetters().size)
        val strip = all(drawer, LetterStrip::class.java).single()
        val y = strip.height * (('M' - 'A' + 1) + 0.5f) / 27
        strip.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 5f, y, 0))
        drawer.measure(w, h)
        drawer.layout(0, 0, 1078, 1900)
        val grid = all(drawer, GridView::class.java).single()
        val top = (grid.adapter.getItem(grid.firstVisiblePosition + 3) as AppEntry).label
        assertTrue(top, top.startsWith("M") || top.startsWith("L"))
        val b = Bitmap.createBitmap(1078, 1900, Bitmap.Config.ARGB_8888)
        drawer.draw(Canvas(b))
        shot(b, "az_strip")
        strip.dispatchTouchEvent(MotionEvent.obtain(0, 9, MotionEvent.ACTION_UP, 5f, y, 0))
        // Searching, there's nothing to jump through.
        drawer.search.setText("one")
        assertTrue(drawer.stripLetters().isEmpty())
        // A handful of apps doesn't need it.
        drawer.search.setText("")
        drawer.setApps(apps.take(6))
        assertTrue(drawer.stripLetters().isEmpty())
    }

    // ---------------------------------------------------------------- layout

    @Test
    fun iconsStepAsideForAFolder() {
        val l = HomeLayout.empty(GridSize.SMALL)
        val folder = FolderItem("F", mutableListOf(key("a"), key("b")), 0, 0)
        val near = AppItem(key("c"), 1, 0)
        l.pages[0].addAll(listOf(folder, near))
        val moved = l.makeRoom(0, 1, 0, 1, 1, folder)!!
        assertSame(near, moved.single().item)
        assertEquals(1 to 0, moved.single().fromX to moved.single().fromY)
        assertEquals(1, Math.abs(near.x - 1) + Math.abs(near.y)) // one step away, not across the page
        assertTrue(l.isFree(0, 1, 0, 1, 1, folder))
    }

    @Test
    fun nothingMovesWhenItCantAllFit() {
        val l = HomeLayout.empty(GridSize.SMALL)
        for (y in 0 until 5) for (x in 0 until 4) l.pages[0].add(AppItem(key("a$x$y"), x, y))
        val before = l.toJson().toString()
        assertNull(l.makeRoom(0, 0, 0, 2, 2, WidgetItem(1, "p", 0, 0, 2, 2)))
        assertEquals(before, l.toJson().toString())
        // A widget swapping over icons uses the space it leaves behind.
        val m = HomeLayout.empty(GridSize.SMALL)
        val widget = WidgetItem(1, "p", 0, 0, 4, 2)
        m.pages[0].add(widget)
        for (y in 2 until 5) for (x in 0 until 4) m.pages[0].add(AppItem(key("a$x$y"), x, y))
        assertEquals(4, m.makeRoom(0, 0, 1, 4, 2, widget)!!.size)
        widget.y = 1
        val cells = m.pages[0].flatMap { i -> (0 until i.spanX).flatMap { dx -> (0 until i.spanY).map { dy -> i.x + dx to i.y + dy } } }
        assertEquals(cells.size, cells.toSet().size)
    }

    @Test
    fun foldersNameThemselves() {
        assertEquals("Games", AppCategories.folderName(listOf("GAMES", "GAMES")))
        assertEquals("Folder", AppCategories.folderName(listOf("GAMES", "SOCIAL")))
        assertEquals("Folder", AppCategories.folderName(listOf("OTHER", "OTHER")))
    }

    @Test
    fun aSaveIsSeenBeforeItReachesTheDisk() {
        val store = LayoutStore(ctx)
        for (i in 1..20) {
            val l = HomeLayout.empty(GridSize.SMALL)
            l.placeAnywhere(AppItem(key("n$i"), 0, 0))
            store.saveSoon(l) { throw it }
            assertEquals(listOf(key("n$i")), store.load(GridSize.SMALL).allApps())
        }
        // An older queued save never lands on top of a newer one.
        val last = HomeLayout.empty(GridSize.SMALL)
        last.placeAnywhere(AppItem(key("last"), 0, 0))
        store.save(last)
        Thread.sleep(300)
        assertEquals(listOf(key("last")), LayoutStore(ctx).load(GridSize.SMALL).allApps())
    }

    // ---------------------------------------------------------------- home

    private fun home(vararg items: Item, more: List<Item> = emptyList()): org.robolectric.android.controller.ActivityController<LauncherActivity> {
        val l = HomeLayout.empty(GridSize.SMALL)
        l.pages[0].addAll(items)
        if (more.isNotEmpty()) l.pages.add(more.toMutableList())
        LayoutStore(ctx).save(l)
        // Installed apps, so they aren't pruned.
        val la = shadowOf(ctx.getSystemService(android.content.pm.LauncherApps::class.java))
        assertNotNull(la)
        return Robolectric.buildActivity(LauncherActivity::class.java).setup().also { idle() }
    }

    private fun workspace(a: LauncherActivity) = all(a.window.decorView, Workspace::class.java).single()

    @Test
    fun aChangeOnOnePageLeavesTheOthersAlone() {
        val folder = FolderItem("Mine", mutableListOf(key("a"), key("b"), key("c")), 0, 0)
        val c = home(folder, more = listOf(AppItem(key("d"), 0, 0)))
        val ws = workspace(c.get())
        val one = ws.page(0)!!
        val two = ws.page(1)!!
        c.get().keepPair(key("x"), key("y")) // lands on the page in view
        idle()
        assertNotSame(one, ws.page(0))
        assertSame(two, ws.page(1))
        // Nothing changed: nothing is remade.
        val kept = ws.page(0)
        c.configurationChange()
        idle()
        assertSame(kept, ws.page(0))
    }

    @Test
    fun aPairOpensBothAndSurvivesASave() {
        val c = home()
        val a = c.get()
        a.keepPair(key("maps"), key("music"))
        idle()
        val icon = all(a.window.decorView, AppIconView::class.java).single { (it.tagItem as? FolderItem)?.isPair == true }
        assertEquals("maps + music, app pair", icon.spoken().replace("com.", ""))
        icon.performClick()
        assertEquals("com.maps", shadowOf(a).nextStartedActivity.component?.packageName)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(LauncherActivity.PAIR_DELAY_MS + 50))
        assertEquals("com.music", shadowOf(a).nextStartedActivity.component?.packageName)
        val back = LayoutStore(ctx).load(GridSize.SMALL).pages[0].single() as FolderItem
        assertTrue(back.isPair)
        // A third app makes it a folder; losing one leaves the other.
        back.apps.add(key("third"))
        assertFalse(back.isPair)
    }

    // ---------------------------------------------------------------- pixels

    @Test
    fun pixelsComeOutEvenAtAnySize() {
        // One-pixel stripes: scaled the plain way to 105, some are two wide and some one.
        val stripes = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        for (x in 0 until 64) for (y in 0 until 64) stripes.setPixel(x, y, if (x % 2 == 0) Color.WHITE else Color.BLACK)
        val even = Crisp.at(stripes, 105)
        assertEquals(105, even.width)
        // Every white stripe carries the same amount of light, within rounding.
        val light = (0 until 32).map { i ->
            val from = i * 2 * 105 / 64f
            val to = from + 105 / 64f
            (0 until 105).sumOf { x -> (minOf(x + 1f, to) - maxOf(x.toFloat(), from)).coerceAtLeast(0f).toDouble() * Color.red(even.getPixel(x, 50)) }
        }
        assertTrue("${light.min()}..${light.max()}", light.max() - light.min() < light.average() * 0.45)
        assertSame(stripes, Crisp.at(stripes, 128)) // exact multiples aren't touched
        assertEquals(128, Crisp.size(131, 150, 64))
        assertEquals(105, Crisp.size(105, 150, 64))
        assertEquals(125, Crisp.size(125, 126, 64)) // 128 wouldn't fit
    }

    private fun art(size: Int, hue: Float): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.HSVToColor(floatArrayOf(hue, 0.75f, 0.95f)) }
        c.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.22f, size * 0.22f, p)
        p.color = Color.WHITE
        p.strokeWidth = size * 0.09f
        p.style = Paint.Style.STROKE
        c.drawCircle(size / 2f, size / 2f, size * 0.25f, p)
        c.drawLine(size * 0.3f, size * 0.7f, size * 0.7f, size * 0.3f, p)
        return b
    }

    @Test
    fun iconSheet() {
        val was = IconCache.SIZE
        val out = Bitmap.createBitmap(1500, 1500, Bitmap.Config.ARGB_8888)
        val c = Canvas(out).also { it.drawColor(0xFF2A2A44.toInt()) }
        try {
            var y = 0
            for ((size, look) in listOf(64 to "sprite", 128 to "sprite", 64 to "coin", 128 to "handmade", 128 to "cartridge", 32 to "sprite")) {
                IconCache.SIZE = size
                IconStyles.current = look
                val sprites = (0 until 4).map { IconCache.pixelate(android.graphics.drawable.BitmapDrawable(ctx.resources, art(432, it * 80f))) }
                assertEquals(size, sprites[0].width)
                for ((i, dp) in listOf(40, 50, 60, 50, 60, 60).withIndex()) {
                    val v = AppIconView(ctx).apply {
                        iconSizeDp = dp
                        label = "Name ${dp}"
                        if (i < 3) sprite = sprites[i] else {
                            folderSprites = sprites
                            folderCount = 4
                            folderStyle = listOf("grid", FolderArt.PAIR, "cover")[i - 3]
                        }
                        dotCount = 2; hasDot = i == 1; isNew = i == 2
                    }
                    v.measure(View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(245, View.MeasureSpec.EXACTLY))
                    v.layout(0, 0, 240, 245)
                    c.save()
                    c.translate(i * 248f, y * 248f)
                    v.draw(c)
                    c.restore()
                }
                y++
            }
        } finally {
            IconCache.SIZE = was
            IconStyles.current = "sprite"
        }
        shot(out, "icon_sheet")
    }

    // ---------------------------------------------------------------- screen readers

    @Test
    fun iconsSayWhatTheyAre() {
        val v = AppIconView(ctx).apply { label = "Mail"; hasDot = true; dotCount = 3 }
        assertEquals("Mail, 3 notifications", v.spoken())
        val info = v.createAccessibilityNodeInfo()
        assertEquals("Mail, 3 notifications", info.contentDescription)
        assertEquals("Games, folder, 5 apps", AppIconView(ctx).apply { label = "Games"; folderSprites = listOf(null); folderCount = 5 }.spoken())
    }
}
