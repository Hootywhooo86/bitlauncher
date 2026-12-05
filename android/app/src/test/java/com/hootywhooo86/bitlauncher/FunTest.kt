package com.hootywhooo86.bitlauncher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FunTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun shoot(b: Bitmap, name: String) = System.getenv("SHOT_DIR")?.let { dir ->
        File(dir, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun texts(v: View, out: MutableList<String> = mutableListOf()): List<String> {
        if (v is TextView) out += v.text.toString()
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    @Test
    fun soundsAreOffAndTheRestOnUntilYouSayOtherwise() {
        val prefs = Prefs(ctx)
        for (t in Toggles.FUN) assertEquals(t.title, !t.sound, Toggles.on(prefs, t.key))
        assertEquals(13, Toggles.FUN.size)
        assertEquals("keys are unique", Toggles.FUN.size, Toggles.FUN.map { it.key }.toSet().size)
    }

    @Test
    fun togglesTrophiesAndTheGoldTrainSurviveABackup() {
        val prefs = Prefs(ctx)
        prefs.setToggle(Toggles.PET, false)
        prefs.setToggle(Toggles.UI_SOUNDS, true)
        prefs.trophies = setOf("deer", "wish")
        prefs.setStat("trains", 42)
        prefs.goldTrain = true
        val json = prefs.toJson()
        prefs.setToggle(Toggles.PET, true)
        prefs.setToggle(Toggles.UI_SOUNDS, false)
        prefs.trophies = emptySet()
        prefs.setStat("trains", 0)
        prefs.goldTrain = false
        prefs.restore(json)
        assertFalse(Toggles.on(prefs, Toggles.PET))
        assertTrue(Toggles.on(prefs, Toggles.UI_SOUNDS))
        assertEquals(setOf("deer", "wish"), prefs.trophies)
        assertEquals(42, prefs.stat("trains"))
        assertTrue(prefs.goldTrain)
    }

    @Test
    fun everySoundTheCodeAsksForIsBundled() {
        val names = listOf(
            "sfx_drawer", "sfx_launch", "sfx_page", "sfx_flap", "sfx_unlock", "sfx_trophy", "sfx_cheat", "sfx_cartridge",
            "sfx_hit", "sfx_defeat", "sfx_meow", "sfx_station", "sfx_horn", "sfx_howl",
            "chime_coin", "chime_heart", "chime_oneup", "chime_bell",
            "amb_crickets", "amb_rain", "amb_wind",
            "voice_ready", "voice_lowhp", "voice_charged", "voice_announce1", "voice_announce2", "voice_announce3",
        )
        for (n in names) assertNotEquals(n, 0, Sounds.res(ctx, n))
    }

    @Test
    fun soundsStaySilentWhenTheirToggleIsOff() {
        assertFalse(Sounds.play(ctx, "sfx_launch", Toggles.UI_SOUNDS))
        assertFalse(Sounds.play(ctx, "voice_ready", Toggles.VOICE))
    }

    @Test
    fun theMoonIsFullWhenItReallyIs() {
        fun utc(y: Int, m: Int, d: Int, h: Int) = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(y, m - 1, d, h, 0) }.timeInMillis
        assertTrue(Moon.isFull(utc(2026, 1, 3, 10)))  // full moon 3 Jan 2026
        assertTrue(Moon.isFull(utc(2026, 12, 24, 1))) // and 24 Dec 2026
        assertFalse(Moon.isFull(utc(2026, 1, 18, 19))) // new moon
        assertFalse(Moon.isFull(utc(2026, 1, 10, 12)))
    }

    @Test
    fun surprisesAreOnePerDayAndAllTurnUp() {
        val seen = (0 until 60).map { Surprises.forDay(20_000 + it) }
        assertEquals(Surprises.KINDS.toSet(), seen.toSet())
        assertEquals(Surprises.forDay(20_123), Surprises.forDay(20_123))
        for (d in 0 until 60) {
            val k = Surprises.forDay(d)
            val h = Surprises.hourFor(d, k)
            if (k == "ufo") assertEquals(20, h) else assertTrue(h in 9..17)
        }
    }

    @Test
    fun trophiesAreEarnedOnceAndNotAtAllWhenOff() {
        val got = mutableListOf<String>()
        Trophies.onUnlock = { got += it.id }
        try {
            assertTrue(Trophies.earn(ctx, "deer"))
            assertFalse(Trophies.earn(ctx, "deer"))
            assertFalse("no such trophy", Trophies.earn(ctx, "nope"))
            repeat(99) { Trophies.sceneEvent(ctx, "train") }
            assertFalse(Trophies.has(ctx, "trainspotter"))
            Trophies.sceneEvent(ctx, "train")
            assertTrue(Trophies.has(ctx, "trainspotter"))
            repeat(25) { Trophies.launched(ctx, "app$it") }
            assertTrue(Trophies.has(ctx, "explorer"))
            Prefs(ctx).setToggle(Toggles.TROPHIES, false)
            assertFalse(Trophies.earn(ctx, "wish"))
            assertEquals(listOf("deer", "first_train", "trainspotter", "explorer"), got)
        } finally {
            Trophies.onUnlock = null
            Prefs(ctx).setToggle(Toggles.TROPHIES, true)
        }
    }

    @Test
    fun nightOwlAndEarlyBird() {
        fun at(h: Int) = Calendar.getInstance().apply { set(2026, 5, 1, h, 30) }.timeInMillis
        Trophies.cameHome(ctx, at(13))
        assertFalse(Trophies.has(ctx, "night_owl"))
        Trophies.cameHome(ctx, at(2))
        Trophies.cameHome(ctx, at(5))
        assertTrue(Trophies.has(ctx, "night_owl"))
        assertTrue(Trophies.has(ctx, "early_bird"))
    }

    @Test
    fun theCheatCodeTogglesTheGoldTrain() {
        val activity = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        idle()
        val prefs = Prefs(activity)
        assertFalse(prefs.goldTrain)
        "UUDDLRLRT".forEach { activity.cheatInput(it) }
        assertFalse("not yet", prefs.goldTrain)
        activity.cheatInput('T')
        assertTrue(prefs.goldTrain)
        assertTrue(Trophies.has(activity, "cheater"))
        // A wrong move starts again.
        "UUDDX".forEach { activity.cheatInput(it) }
        "LRLRTT".forEach { activity.cheatInput(it) }
        assertTrue("still on", prefs.goldTrain)
        "UUDDLRLRTT".forEach { activity.cheatInput(it) }
        assertFalse(prefs.goldTrain)
    }

    @Test
    fun theBriefSaysHelloAndTheTime() {
        val activity = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        idle()
        val morning = Calendar.getInstance().apply { set(2026, 11, 5, 8, 15) }.timeInMillis
        val text = activity.briefText(morning)
        assertTrue(text, text.startsWith("Good morning. It's "))
        assertTrue(text, text.contains("Saturday, December 5"))
        val night = Calendar.getInstance().apply { set(2026, 11, 5, 22, 0) }.timeInMillis
        assertTrue(activity.briefText(night).startsWith("Good evening."))
    }

    @Test
    fun theBossTakesSixHitsAndOnlyThenUninstalls() {
        val activity = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        idle()
        val icon = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        Canvas(icon).apply {
            val q = android.graphics.Paint().apply { isAntiAlias = true }
            q.color = 0xFF3DDC84.toInt(); drawCircle(24f, 24f, 22f, q)
            q.color = 0xFFFFFFFF.toInt(); drawCircle(24f, 24f, 15f, q)
            q.color = 0xFF1B2A3A.toInt(); drawRect(22f, 12f, 26f, 26f, q); drawRect(22f, 22f, 33f, 26f, q)
        }
        var defeated = false
        val dialog = BossFight.show(activity, "Clock", icon, 0xFF7C5CFF.toInt(), { defeated = true })
        idle()
        fun find(v: View): BossView? {
            if (v is BossView) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
            return null
        }
        val boss = find(dialog.window!!.decorView)!!
        repeat(5) { boss.performClick() }
        assertEquals(1, boss.hp)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertFalse(defeated)

        // A picture of the fight mid-way.
        val b = Bitmap.createBitmap(480, 440, Bitmap.Config.ARGB_8888)
        b.eraseColor(Pixel.PANEL)
        boss.layout(0, 0, 480, 440)
        boss.draw(Canvas(b))
        shoot(b, "boss.png")
        assertEquals("the icon is drawn solid, not faded", 0xFF3DDC84.toInt(), b.getPixel(132, 240))

        boss.performClick()
        assertEquals(0, boss.hp)
        boss.performClick()
        assertEquals("no hits past zero", 0, boss.hp)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertTrue(defeated)
        assertFalse(dialog.isShowing)
        assertTrue(Trophies.has(activity, "boss"))
    }

    @Test
    fun settingsHasEveryToggleInOnePlace() {
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        idle()
        val all = texts(activity.window.decorView)
        assertTrue(all.any { it.equals("TOGGLES", ignoreCase = true) })
        for (t in Toggles.FUN) assertTrue(t.title, all.any { it.equals(t.title, ignoreCase = true) })
        assertTrue(all.any { it.contains("ADD CHIMES", ignoreCase = true) })
    }

    @Test
    fun petSheet() {
        // Every pose, both ways, at phone size, plus the trophy cup earned and not.
        val pet = PetView(ctx)
        val sprites = listOf(PetView.SIT, PetView.WALK_A, PetView.WALK_B, PetView.SLEEP)
        val u = 12
        val b = Bitmap.createBitmap(sprites.size * 20 * u + 2 * 60 + 40, 16 * u, Bitmap.Config.ARGB_8888)
        b.eraseColor(Pixel.BG)
        val c = Canvas(b)
        val p = android.graphics.Paint()
        sprites.forEachIndexed { i, map ->
            val top = (16 - map.size) * u
            for (r in map.indices) for (col in map[r].indices) {
                val color = PetView.ink(map[r][col])
                if (color == 0) continue
                p.color = color
                val x = i * 20 * u + col * u
                c.drawRect(x.toFloat(), (top + r * u).toFloat(), (x + u).toFloat(), (top + (r + 1) * u).toFloat(), p)
            }
        }
        listOf(true, false).forEachIndexed { i, earned ->
            val t = TrophyIcon(ctx, earned)
            t.layout(0, 0, 60, 60)
            c.save()
            c.translate((sprites.size * 20 * u + i * 70).toFloat(), 40f)
            t.draw(c)
            c.restore()
        }
        shoot(b, "pet.png")
        // And the live view draws without a size problem.
        pet.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY))
        pet.layout(0, 0, 600, 80)
        assertTrue(pet.catX in 0f..600f)
        pet.draw(Canvas(Bitmap.createBitmap(600, 80, Bitmap.Config.ARGB_8888)))
    }

    @Test
    fun goldAndRainbowTrainsLookDifferent() {
        assertNotEquals(TrainArt.GOLD.toList(), TrainArt.RAINBOW.toList())
    }
}
