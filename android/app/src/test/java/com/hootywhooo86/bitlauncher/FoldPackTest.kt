package com.hootywhooo86.bitlauncher

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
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
import java.time.Duration

/** The Fold pack: bigger dock, inner layout, drawer categories, desk clock, side by side. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoldPackTest {
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private inline fun <reified T : View> find(v: View): T? = findOf(v, T::class.java)

    private fun <T : View> findOf(v: View, c: Class<T>): T? {
        if (c.isInstance(v)) return c.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) findOf(v.getChildAt(i), c)?.let { return it }
        return null
    }

    private fun shot(v: View, name: String) {
        val dir = System.getenv("SHOT_DIR") ?: return
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        Canvas(b).also { it.drawColor(0xFF1A1A2E.toInt()); v.draw(it) }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun wideDockSlotsSaveAndStayOutOfTheNormalDock() {
        val l = HomeLayout.empty(GridSize.SMALL)
        assertEquals(4, l.dock.size)
        assertEquals(4, l.dockShown(false))
        assertEquals(7, l.dockShown(true))
        val maps = AppKey("maps", "Main", 0)
        l.setDock(5, AppItem(maps, 0, 0))
        assertEquals(maps, l.dockApp(5))
        assertTrue(maps in l.allApps())
        val back = HomeLayout.fromJson(l.toJson())
        assertEquals(maps, back.dockApp(5))
        assertEquals(4, back.dock.size)
        // Uninstalled apps leave the extra slots too.
        back.removeApps { it == maps }
        assertEquals(null, back.dockItem(5))
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun unfoldingShowsTheBiggerDockAndItsOwnLayout() {
        val ctx = RuntimeEnvironment.getApplication()
        Prefs(ctx).innerLayout = true
        val outer = HomeLayout.empty(GridSize.MEDIUM)
        outer.placeAnywhere(AppItem(AppKey("front.only", "Main", 0), 0, 0))
        LayoutStore(ctx).save(outer)

        val controller = Robolectric.buildActivity(LauncherActivity::class.java).setup()
        idle()
        val dock = find<DockView>(controller.get().window.decorView)!!
        assertEquals(5, dock.slots)
        assertTrue(LayoutStore(ctx, Shift.HOME, inner = true).isFirstRun())

        RuntimeEnvironment.setQualifiers("w841dp-h701dp")
        controller.configurationChange()
        idle()
        assertEquals(8, dock.slots)
        // The inner screen started as a copy of the front one.
        val inner = LayoutStore(ctx, Shift.HOME, inner = true)
        assertFalse(inner.isFirstRun())
        assertTrue(AppKey("front.only", "Main", 0) in inner.load(GridSize.MEDIUM).allApps())
        // ...and changing it leaves the front screen's alone.
        val changed = inner.load(GridSize.MEDIUM)
        changed.placeAnywhere(AppItem(AppKey("inner.only", "Main", 0), 0, 0))
        inner.save(changed)
        RuntimeEnvironment.setQualifiers("w411dp-h891dp")
        controller.configurationChange()
        idle()
        assertEquals(5, dock.slots)
        assertFalse(AppKey("inner.only", "Main", 0) in LayoutStore(ctx).load(GridSize.MEDIUM).allApps())
    }

    @Test
    fun appsSortThemselvesIntoCategories() {
        assertEquals("GAMES", AppCategories.forCategory(ApplicationInfo.CATEGORY_UNDEFINED, isGame = true))
        assertEquals("SOCIAL", AppCategories.forCategory(ApplicationInfo.CATEGORY_SOCIAL, false))
        assertEquals("MEDIA", AppCategories.forCategory(ApplicationInfo.CATEGORY_VIDEO, false))
        assertEquals("TRAVEL", AppCategories.forCategory(ApplicationInfo.CATEGORY_MAPS, false))
        assertEquals("OTHER", AppCategories.forCategory(ApplicationInfo.CATEGORY_UNDEFINED, false))
    }

    @Test
    @Config(qualifiers = "w841dp-h701dp-xxhdpi")
    fun drawerListsCategoriesDownTheLeft() {
        val ctx = RuntimeEnvironment.getApplication()
        val names = listOf("Chess" to "GAMES", "Chat" to "SOCIAL", "Tube" to "MEDIA", "Maps" to "TRAVEL", "Notes" to "WORK", "Puzzle" to "GAMES", "Clock" to "OTHER")
        val entries = names.mapIndexed { i, (n, _) -> AppEntry(AppKey("pkg$i", "Main", 0), n) }
        val cats = entries.zip(names).associate { (e, p) -> e.key to p.second }
        val drawer = DrawerView(ctx) { v, e -> v.label = e.label }
        drawer.categoryOf = { cats.getValue(it.key) }
        drawer.twoPane = true
        drawer.setColumns(6)
        drawer.setApps(entries)
        val counts = drawer.categoryCounts().toMap()
        assertEquals(7, counts["ALL"])
        assertEquals(2, counts["GAMES"])
        assertFalse("NEWS" in counts) // empty categories aren't listed
        drawer.pickCategory("GAMES")
        drawer.measure(View.MeasureSpec.makeMeasureSpec(2208, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1840, View.MeasureSpec.EXACTLY))
        drawer.layout(0, 0, 2208, 1840)
        val grid = find<android.widget.GridView>(drawer)!!
        assertEquals(2, grid.adapter.count)
        // Typing searches everything, whatever's picked.
        drawer.search.setText("ma")
        assertEquals(1, grid.adapter.count)
        drawer.search.setText("")
        drawer.measure(View.MeasureSpec.makeMeasureSpec(2208, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1840, View.MeasureSpec.EXACTLY))
        drawer.layout(0, 0, 2208, 1840)
        assertTrue(find<android.widget.ScrollView>(drawer)!!.visibility == View.VISIBLE)
        shot(drawer, "drawer_categories")
        // Off (or folded): one plain list.
        drawer.twoPane = false
        assertEquals(7, grid.adapter.count)
    }

    @Test
    @Config(qualifiers = "sw701dp-w701dp-h841dp-xxhdpi")
    fun halfFoldedLikeALaptopShowsTheDeskClock() {
        val home = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        idle()
        val desk = find<TabletopView>(home.window.decorView)!!
        assertEquals(View.GONE, desk.visibility)
        home.hingeMoved(95f)
        idle()
        assertTrue(home.inTabletop())
        assertEquals(View.VISIBLE, desk.visibility)
        shot(home.window.decorView, "tabletop")
        // Opened flat again: normal home.
        home.hingeMoved(178f)
        idle()
        assertEquals(View.GONE, desk.visibility)
        // Switched off in settings: never.
        Prefs(home).tabletop = false
        home.hingeMoved(95f)
        assertFalse(home.inTabletop())
        Prefs(home).tabletop = true
    }

    @Test
    @Config(qualifiers = "w841dp-h701dp-xxhdpi")
    fun sideBySideOpensTheSecondAppAdjacent() {
        val controller = Robolectric.buildActivity(LauncherActivity::class.java).setup()
        idle()
        val home = controller.get()
        val maps = AppKey("com.maps", "com.maps.Main", 0)
        val music = AppKey("com.music", "com.music.Main", 0)
        home.launchPair(maps, music)
        val first = shadowOf(home).nextStartedActivity
        assertNotNull(first)
        assertEquals("com.maps", first.component?.packageName)
        assertEquals(0, first.flags and Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(LauncherActivity.PAIR_DELAY_MS + 50))
        val second = shadowOf(home).nextStartedActivity
        assertEquals("com.music", second.component?.packageName)
        assertTrue(second.flags and Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT != 0)
        assertEquals("${maps.id()}|${music.id()}", Prefs(home).lastPair)
    }
}
