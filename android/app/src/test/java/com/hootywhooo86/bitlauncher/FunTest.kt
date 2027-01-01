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
        assertEquals(14, Toggles.FUN.size)
        assertEquals("keys are unique", Toggles.FUN.size, Toggles.FUN.map { it.key }.toSet().size)
    }

    @Test
    fun togglesTrophiesAndTheGoldPetSurviveABackup() {
        val prefs = Prefs(ctx)
        prefs.setToggle(Toggles.PET, false)
        prefs.setToggle(Toggles.UI_SOUNDS, true)
        prefs.trophies = setOf("deer", "wish")
        prefs.setStat("surprises", 42)
        prefs.goldPet = true
        val json = prefs.toJson()
        prefs.setToggle(Toggles.PET, true)
        prefs.setToggle(Toggles.UI_SOUNDS, false)
        prefs.trophies = emptySet()
        prefs.setStat("surprises", 0)
        prefs.goldPet = false
        prefs.restore(json)
        assertFalse(Toggles.on(prefs, Toggles.PET))
        assertTrue(Toggles.on(prefs, Toggles.UI_SOUNDS))
        assertEquals(setOf("deer", "wish"), prefs.trophies)
        assertEquals(42, prefs.stat("surprises"))
        assertTrue(prefs.goldPet)
    }

    @Test
    fun everySoundTheCodeAsksForIsBundled() {
        val names = listOf(
            "sfx_drawer", "sfx_launch", "sfx_page", "sfx_flap", "sfx_unlock", "sfx_trophy", "sfx_cheat", "sfx_cartridge",
            "sfx_hit", "sfx_defeat", "sfx_meow", "sfx_woof", "sfx_roar", "sfx_squeak", "sfx_howl",
            "chime_coin", "chime_heart", "chime_oneup", "chime_bell",
            "amb_crickets", "amb_rain", "amb_wind",
            "voice_ready", "voice_lowhp", "voice_charged",
        )
        for (n in names) assertNotEquals(n, 0, Sounds.res(ctx, n))
    }

    @Test
    fun soundsStaySilentWhenTheirToggleIsOff() {
        assertFalse(Sounds.play(ctx, "sfx_launch", Toggles.UI_SOUNDS))
        assertFalse(Sounds.play(ctx, "voice_ready", Toggles.VOICE))
    }

    @Test
    fun theMasterSwitchSilencesEverything() {
        val prefs = Prefs(ctx)
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        am.ringerMode = android.media.AudioManager.RINGER_MODE_NORMAL
        prefs.setToggle(Toggles.UI_SOUNDS, true)
        prefs.setToggle(Toggles.VOICE, true)
        try {
            assertTrue("on by default", Toggles.on(prefs, Toggles.SOUND))
            assertTrue(Sounds.play(ctx, "sfx_launch"))
            assertEquals(null, Sounds.whyQuiet(ctx, Toggles.UI_SOUNDS))

            prefs.setToggle(Toggles.SOUND, false)
            assertFalse(Sounds.audible(ctx))
            assertFalse(Sounds.play(ctx, "sfx_launch"))
            assertFalse(Sounds.play(ctx, "voice_ready", Toggles.VOICE))
            assertEquals("All sounds is off.", Sounds.whyQuiet(ctx, Toggles.UI_SOUNDS))
            // Ambience stays off too.
            val amb = Ambience(ctx)
            amb.set("amb_rain")
            assertEquals(null, amb.current)
            prefs.setToggle(Toggles.SOUND, true)

            // One switch off: only its sounds stop.
            prefs.setToggle(Toggles.UI_SOUNDS, false)
            assertFalse(Sounds.play(ctx, "sfx_launch"))
            assertTrue(Sounds.play(ctx, "voice_ready", Toggles.VOICE))
            assertEquals("That sound's switch is off.", Sounds.whyQuiet(ctx, Toggles.UI_SOUNDS))
        } finally {
            prefs.setToggle(Toggles.SOUND, true)
            prefs.setToggle(Toggles.UI_SOUNDS, false)
            prefs.setToggle(Toggles.VOICE, false)
        }
    }

    @Test
    fun onVibrateItsYourChoice() {
        val prefs = Prefs(ctx)
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        prefs.setToggle(Toggles.UI_SOUNDS, true)
        try {
            am.ringerMode = android.media.AudioManager.RINGER_MODE_VIBRATE
            assertFalse("quiet on vibrate by default", Sounds.play(ctx, "sfx_launch"))
            assertTrue(Sounds.whyQuiet(ctx)!!.contains("vibrate"))
            prefs.setToggle(Toggles.QUIET_ON_SILENT, false)
            assertTrue("heard anyway", Sounds.play(ctx, "sfx_launch"))
        } finally {
            am.ringerMode = android.media.AudioManager.RINGER_MODE_NORMAL
            prefs.setToggle(Toggles.QUIET_ON_SILENT, true)
            prefs.setToggle(Toggles.UI_SOUNDS, false)
        }
    }

    @Test
    fun theQuickSettingsTileFlipsAllSounds() {
        val tile = Robolectric.buildService(SoundTile::class.java).create().get()
        tile.onClick()
        assertFalse(Toggles.on(Prefs(ctx), Toggles.SOUND))
        tile.onClick()
        assertTrue(Toggles.on(Prefs(ctx), Toggles.SOUND))
    }

    @Test
    fun theSoundSwitchesAreBackedUp() {
        val prefs = Prefs(ctx)
        prefs.setToggle(Toggles.SOUND, false)
        prefs.setToggle(Toggles.QUIET_ON_SILENT, false)
        val json = prefs.toJson()
        prefs.setToggle(Toggles.SOUND, true)
        prefs.setToggle(Toggles.QUIET_ON_SILENT, true)
        prefs.restore(json)
        assertFalse(Toggles.on(prefs, Toggles.SOUND))
        assertFalse(Toggles.on(prefs, Toggles.QUIET_ON_SILENT))
        prefs.setToggle(Toggles.SOUND, true)
        prefs.setToggle(Toggles.QUIET_ON_SILENT, true)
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
            repeat(6) { Trophies.sceneEvent(ctx, "surprise") }
            assertFalse(Trophies.has(ctx, "regular"))
            Trophies.sceneEvent(ctx, "surprise")
            assertTrue(Trophies.has(ctx, "regular"))
            repeat(25) { Trophies.launched(ctx, "app$it") }
            assertTrue(Trophies.has(ctx, "explorer"))
            Prefs(ctx).setToggle(Toggles.TROPHIES, false)
            assertFalse(Trophies.earn(ctx, "wish"))
            assertEquals(listOf("deer", "surprise", "regular", "explorer"), got)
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
    fun theCheatCodeTogglesTheGoldPet() {
        val activity = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        idle()
        val prefs = Prefs(activity)
        assertFalse(prefs.goldPet)
        "UUDDLRLRT".forEach { activity.cheatInput(it) }
        assertFalse("not yet", prefs.goldPet)
        activity.cheatInput('T')
        assertTrue(prefs.goldPet)
        assertTrue(Trophies.has(activity, "cheater"))
        prefs.setToggle(Toggles.PET, true)
        // A wrong move starts again.
        "UUDDX".forEach { activity.cheatInput(it) }
        "LRLRTT".forEach { activity.cheatInput(it) }
        assertTrue("still on", prefs.goldPet)
        "UUDDLRLRTT".forEach { activity.cheatInput(it) }
        assertFalse(prefs.goldPet)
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
        val all = listOf("ALL SWITCHES", "SCENE, PET & WEATHER", "SOUNDS & HAPTICS").flatMap { page ->
            val activity = Robolectric.buildActivity(SettingsActivity::class.java, android.content.Intent().putExtra(SettingsActivity.EXTRA_PAGE, "$page")).setup().get()
            idle()
            texts(activity.window.decorView)
        }
        assertTrue(all.any { it.equals("TOGGLES", ignoreCase = true) })
        for (t in Toggles.FUN) assertTrue(t.title, all.any { it.equals(t.title, ignoreCase = true) })
        for (k in Pets.ALL) assertTrue(k.name, all.any { it.equals(k.name, ignoreCase = true) })
        for (t in Toggles.SOUND_MASTER) assertTrue(t.title, all.any { it.equals(t.title, ignoreCase = true) })
        assertTrue(all.any { it.equals("TEST SOUND", ignoreCase = true) })
        assertTrue(all.any { it.contains("ADD ALL TO PHONE SOUNDS", ignoreCase = true) })
    }

    @Test
    fun petSheet() {
        // Every pet in every coat, sitting, playing, moving and asleep, at about phone size.
        val u = 8f
        val poses = { k: Pets.Kind -> listOf(k.sit, k.act, k.moveA, k.moveB, k.sleep) }
        val cellW = 27 * u
        val rows = Pets.ALL.flatMap { k -> k.coats.map { k to it } }
        val b = Bitmap.createBitmap((cellW * 5).toInt(), (rows.size * 17 * u).toInt(), Bitmap.Config.ARGB_8888)
        b.eraseColor(Pixel.BG)
        val c = Canvas(b)
        val p = android.graphics.Paint()
        rows.forEachIndexed { r, (k, coat) ->
            poses(k).forEachIndexed { i, map -> Pets.draw(c, p, map, coat, i * cellW + u, (r + 1) * 17 * u - u, u) }
        }
        shoot(b, "pets.png")
        for (k in Pets.ALL) {
            assertEquals(k.name, 3, k.coats.size)
            for (map in poses(k)) for (line in map) for (ch in line) assertTrue("${k.key} '$ch'", ch == '.' || k.coats.all { it.ink(ch) != 0 })
        }
    }

    @Test
    fun trophyCups() {
        val b = Bitmap.createBitmap(140, 60, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        listOf(true, false).forEachIndexed { i, earned ->
            val t = TrophyIcon(ctx, earned)
            t.layout(0, 0, 60, 60)
            c.save(); c.translate(i * 70f, 0f); t.draw(c); c.restore()
        }
        shoot(b, "cups.png")
    }

    private fun petOnDock(kind: String): Pair<PetView, MutableList<Int>> {
        val pet = PetView(ctx)
        pet.kind = Pets.kind(kind)
        val played = mutableListOf<Int>()
        pet.apps = { listOf(60f, 180f, 300f, 420f, 540f) }
        pet.onPlay = { played += it }
        pet.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY))
        pet.layout(0, 0, 600, 220)
        return pet to played
    }

    @Test
    fun everyPetJumpsToAnAppAndPlaysWithIt() {
        for (k in Pets.ALL) {
            val (pet, played) = petOnDock(k.key)
            pet.goTo(1)
            assertEquals(PetView.Mood.JUMP, pet.mood)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            assertEquals(k.key, listOf(1), played)
            // It stands over the app's middle.
            val w = k.sit.maxOf { it.length } * Pixel.dp(ctx, 1.6f)
            assertEquals(1, pet.onApp)
            assertEquals(k.key, 180f, pet.petX + w / 2, 1f)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            assertEquals("done playing", PetView.Mood.SIT, pet.mood)
            // A notification for the last app: off it goes.
            pet.visit(4)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
            assertEquals(k.key, listOf(1, 4), played)
        }
    }

    @Test
    fun midJumpPictures() {
        // Each pet half-way through a jump between two apps, then the dragon's puff of fire.
        val sheet = Bitmap.createBitmap(600, 220 * (Pets.ALL.size + 1), Bitmap.Config.ARGB_8888)
        sheet.eraseColor(Pixel.BG)
        val c = Canvas(sheet)
        Pets.ALL.forEachIndexed { i, k ->
            val (pet, _) = petOnDock(k.key)
            pet.goTo(0)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4))
            pet.goTo(4)
            repeat(40) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PetView.TICK)); if (pet.petX > 250f) return@repeat }
            c.save(); c.translate(0f, i * 220f); pet.draw(c); c.restore()
        }
        val (dragon, _) = petOnDock("dragon")
        dragon.goTo(2)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PetView.TICK * 60))
        c.save(); c.translate(0f, Pets.ALL.size * 220f); dragon.draw(c); c.restore()
        shoot(sheet, "pet-jumps.png")
    }

    @Test
    fun theDockedPetCanBeTurnedOffFromAppsAndKeepsItsPick() {
        val prefs = Prefs(ctx)
        prefs.petKind = "dragon"
        prefs.petCoat = "red"
        val json = prefs.toJson()
        prefs.petKind = "cat"; prefs.petCoat = ""
        prefs.restore(json)
        assertEquals("dragon", prefs.petKind)
        assertEquals("red", Pets.coat(Pets.kind(prefs.petKind), prefs.petCoat).key)
        assertEquals("unknown falls back to the cat", "cat", Pets.kind("unicorn").key)
        prefs.petKind = "cat"; prefs.petCoat = ""
    }

    @Test
    fun theGoldPetIsWornOverItsCoat() {
        val prefs = Prefs(ctx)
        val kind = Pets.kind("cat")
        val own = Pets.worn(kind, prefs)
        prefs.goldPet = true
        val gold = Pets.worn(kind, prefs)
        assertNotEquals(own.ink('b'), gold.ink('b'))
        assertEquals("same eyes", own.ink('e'), gold.ink('e'))
        prefs.goldPet = false
        assertEquals(own.key, Pets.worn(kind, prefs).key)
    }

    @Test
    fun ringtonesAlarmsAndChimesShipAndCanBeAdded() {
        for (t in Chimes.ALL) assertNotEquals("${t.res} is in the app", 0, Sounds.res(ctx, t.res))
        assertEquals(29, Chimes.ALL.count { it.kind == Chimes.Kind.RINGTONE })
        assertEquals(3, Chimes.ALL.count { it.kind == Chimes.Kind.ALARM })
        assertEquals(24, Chimes.ALL.count { it.kind == Chimes.Kind.NOTIFICATION })
        assertEquals("Ringtones/bitlauncher", Chimes.Kind.RINGTONE.folder)
        assertEquals("Alarms/bitlauncher", Chimes.Kind.ALARM.folder)
        // Whatever happens, one plain sentence comes back.
        val said = Chimes.addToPhone(ctx)
        assertTrue(said, said.endsWith("."))
    }

    @Test
    fun handMadeLookCutsThePaletteAndOutlinesInTheIconsOwnColour() {
        val s = IconCache.SIZE
        // A gradient square: dozens of colours before.
        val sprite = IntArray(s * s) { i ->
            val x = i % s
            val y = i / s
            if (x in 4 until s - 4 && y in 4 until s - 4) android.graphics.Color.rgb(40 + x * 6, 80, 200 - y * 4) else 0
        }
        val out = IconStyles.render(sprite, "handmade", 0)
        val body = out.filter { it != 0 }.toSet()
        // 5 colours, each with a light and dark edge, plus outlines: still a small palette.
        assertTrue("small palette (${body.size})", body.size <= 5 * 3 + 5)
        // The outline is a dark blue-ish shade of what it wraps, not the flat grey.
        val edge = out[3 * s + s / 2]
        val hex = Integer.toHexString(edge)
        assertNotEquals(hex, 0, edge)
        assertNotEquals(hex, Pixel.SHADOW, edge)
        assertTrue("dark $hex", maxOf(android.graphics.Color.red(edge), android.graphics.Color.green(edge), android.graphics.Color.blue(edge)) < 100)
        // Different colours get different outlines: top-left corner vs bottom-right.
        assertNotEquals(out[3 * s + 4], out[(s - 4) * s + s - 5])
        assertTrue(IconStyles.ALL.any { it.first == "handmade" })
    }

    @Test
    fun petPosesAreCachedAndDrawTheSameAsBefore() {
        val kind = Pets.ALL.first()
        val coat = kind.coats.first()
        assertTrue("one bitmap per pose", Pets.pose(kind.sit, coat, true) === Pets.pose(kind.sit, coat, true))
        val u = 4f
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        Pets.draw(Canvas(bmp), android.graphics.Paint(), kind.sit, coat, 10f, 190f, u)
        val top = 190 - kind.sit.size * u.toInt()
        for (r in kind.sit.indices) for (c in kind.sit[r].indices) {
            val want = coat.ink(kind.sit[r][c])
            if (want == 0) continue
            val got = bmp.getPixel(10 + c * u.toInt() + 1, top + r * u.toInt() + 1)
            assertEquals("pixel $r,$c", want, got)
        }
    }
}
