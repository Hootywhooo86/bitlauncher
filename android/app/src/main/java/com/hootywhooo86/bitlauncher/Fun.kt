package com.hootywhooo86.bitlauncher

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import java.util.Calendar

/**
 * Every on/off switch for the fun parts, in one list, so Settings can show them all in one
 * TOGGLES section and backups carry them. Sounds start off (nobody wants a surprise blip on a
 * bus); the quiet visual things start on.
 */
object Toggles {
    data class Toggle(val key: String, val title: String, val about: String, val default: Boolean, val sound: Boolean = false)

    /** The master switch: off, and nothing in bitlauncher makes a sound. */
    const val SOUND = "sound"
    /** Keep quiet while the phone is on silent or vibrate. */
    const val QUIET_ON_SILENT = "quietOnSilent"
    const val UI_SOUNDS = "uiSounds"
    const val VOICE = "voice"
    const val ANNOUNCER = "announcer"
    const val AMBIENCE = "ambience"
    const val BRIEF = "brief"
    const val PET = "pet"
    const val PET_HOPS = "petHops"
    const val PET_VISITS = "petVisits"
    const val TROPHIES = "trophies"
    const val CHEATS = "cheats"
    const val CARTRIDGE = "cartridgeLaunch"
    const val ATTRACT = "attract"
    const val BOSS = "boss"
    const val WEATHER_EVENTS = "weatherEvents"
    const val SURPRISE = "surprise"

    /** The two that sit above the sound switches and govern all of them. */
    val SOUND_MASTER = listOf(
        Toggle(SOUND, "All sounds", "The master switch. Off, and bitlauncher makes no sound at all, whatever the switches below say. Also a Quick Settings tile.", true),
        Toggle(QUIET_ON_SILENT, "Quiet on silent or vibrate", "Follow your phone's ringer: no sounds while it's on silent or vibrate. Turn off to hear them anyway.", true),
    )

    val FUN = listOf(
        Toggle(UI_SOUNDS, "Interface sounds", "Soft 8-bit blips for the drawer, launching, pages, the split-flap clock and unlocking.", false, sound = true),
        Toggle(VOICE, "Player 1 voice", "\"Player one, ready\" when you unlock, \"Low HP\" at 15% battery, \"Fully charged\" on the lock screen.", false, sound = true),
        Toggle(ANNOUNCER, "Station announcer", "On the Railway scene, a station chime and announcement when a train comes through.", false, sound = true),
        Toggle(AMBIENCE, "Scene sounds", "Quiet loops behind home: crickets on summer nights, rain in the rain, wind in the Rockies, a distant horn, a wolf at full moon.", false, sound = true),
        Toggle(BRIEF, "Morning brief", "Hold the home clock to hear the time, the weather and what's next, in your phone's own voice.", true),
        Toggle(PET, "Pixel pet", "A cat, dog, dragon or bunny that lives on your dock. It naps at night, chases shooting stars and watches trains. Tap it. Pick one under PET.", true),
        Toggle(PET_HOPS, "Pet plays with apps", "The pet jumps from app to app along the dock and plays with each one: a paw, a sniff, a nibble, a puff of fire.", true),
        Toggle(PET_VISITS, "Pet checks notifications", "When an app on the dock gets a notification, the pet goes over to it.", true),
        Toggle(TROPHIES, "Achievements", "Pixel trophies for little things: seeing the deer, staying up late, spotting 100 trains. All on this phone, nothing to grind.", true),
        Toggle(CHEATS, "Cheat codes", "Swipe on the home clock: up, up, down, down, left, right, left, right, then tap twice.", true),
        Toggle(CARTRIDGE, "Cartridge launch", "Apps from the dock slot in like a game cartridge before they open. Quicker than a blink.", true),
        Toggle(ATTRACT, "Attract mode", "Left on home while charging, the scene plays itself like an arcade machine waiting for a player. Any touch ends it.", true),
        Toggle(BOSS, "Boss fight to uninstall", "Uninstalling an app from home turns it into a boss to defeat first. Android still asks to confirm.", true),
        Toggle(WEATHER_EVENTS, "Weather events", "A rainbow after rain, lightning bolts in storms, a full moon with a wolf on the hill.", true),
        Toggle(SURPRISE, "Daily surprise", "One small thing each day in the scene: a balloon, a UFO, a kite, a rainbow train.", true),
    )

    val ALL get() = SOUND_MASTER + FUN

    fun on(prefs: Prefs, key: String): Boolean = prefs.toggle(key, ALL.firstOrNull { it.key == key }?.default ?: false)
    fun on(context: Context, key: String): Boolean = on(Prefs(context), key)
}

/**
 * The launcher's sounds: short 8-bit effects in a SoundPool, made once with ElevenLabs and kept
 * in the app, so nothing goes online to play them. Silent when the phone is on silent or vibrate.
 */
object Sounds {
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private val loaded = HashSet<Int>()
    private val pending = HashMap<Int, Float>()
    /** The last few streams started, so switching sound off can cut them. */
    private val streams = ArrayDeque<Int>()

    private fun started(sid: Int) {
        if (sid == 0) return
        streams.addLast(sid)
        while (streams.size > 8) streams.removeFirst()
    }

    /** Is the phone's ringer on (not silent or vibrate)? */
    fun ringerOn(context: Context): Boolean {
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        return am.ringerMode == AudioManager.RINGER_MODE_NORMAL
    }

    /** May bitlauncher make a noise right now: the master switch, and the ringer if that's followed. */
    fun audible(context: Context): Boolean {
        val prefs = Prefs(context)
        if (!Toggles.on(prefs, Toggles.SOUND)) return false
        return ringerOn(context) || !Toggles.on(prefs, Toggles.QUIET_ON_SILENT)
    }

    /** Why a sound wouldn't play right now, in one sentence; null if it would. */
    fun whyQuiet(context: Context, toggle: String? = null): String? {
        val prefs = Prefs(context)
        return when {
            !Toggles.on(prefs, Toggles.SOUND) -> "All sounds is off."
            !ringerOn(context) && Toggles.on(prefs, Toggles.QUIET_ON_SILENT) -> "Your phone is on silent or vibrate. Turn off \"Quiet on silent or vibrate\" to hear them anyway."
            toggle != null && !Toggles.on(prefs, toggle) -> "That sound's switch is off."
            else -> null
        }
    }

    /** Stop whatever is playing now, for when sound is switched off. */
    fun stopAll() {
        try { for (sid in streams) pool?.stop(sid) } catch (e: Exception) {}
        streams.clear()
        pending.clear()
    }

    private fun pool(): SoundPool = pool ?: SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build())
        .build().also { p ->
            p.setOnLoadCompleteListener { sp, id, status ->
                if (status == 0) {
                    loaded.add(id)
                    pending.remove(id)?.let { v -> started(sp.play(id, v, v, 1, 0, 1f)) }
                }
            }
            pool = p
        }

    /** A raw resource by name, or 0 if this build doesn't have it. */
    fun res(context: Context, name: String): Int = context.resources.getIdentifier(name, "raw", context.packageName)

    /** Play [name] if [toggle] is on and the phone isn't silenced. True if it started (or will once loaded). */
    fun play(context: Context, name: String, toggle: String = Toggles.UI_SOUNDS, volume: Float = 0.6f): Boolean {
        if (!Toggles.on(context, toggle) || !audible(context)) return false
        val res = res(context, name)
        if (res == 0) return false
        return try {
            val p = pool()
            val id = ids.getOrPut(name) { p.load(context.applicationContext, res, 1) }
            if (id in loaded) started(p.play(id, volume, volume, 1, 0, 1f)) else pending[id] = volume
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Load the short ones ahead of time, so the first tap isn't silent. */
    fun warm(context: Context) {
        if (!Toggles.on(context, Toggles.UI_SOUNDS)) return
        try {
            val p = pool()
            for (n in listOf("sfx_drawer", "sfx_launch", "sfx_page", "sfx_cartridge")) {
                val r = res(context, n)
                if (r != 0) ids.getOrPut(n) { p.load(context.applicationContext, r, 1) }
            }
        } catch (e: Exception) {
        }
    }
}

/** One looping background sound at a time, faded in quietly. */
class Ambience(private val context: Context) {
    private var player: MediaPlayer? = null
    var current: String? = null
        private set

    fun set(name: String?) {
        val want = name?.takeIf { Sounds.audible(context) && Sounds.res(context, it) != 0 }
        if (want == current) return
        stop()
        if (want == null) return
        try {
            player = MediaPlayer.create(context, Sounds.res(context, want))?.apply {
                isLooping = true
                setVolume(0.35f, 0.35f)
                start()
            }
            current = want
        } catch (e: Exception) {
            player = null
        }
    }

    fun stop() {
        try {
            player?.stop()
            player?.release()
        } catch (e: Exception) {
        }
        player = null
        current = null
    }

    companion object {
        /** Which loop suits the scene right now, or null for quiet. */
        fun pick(scene: String, sky: Sky?, night: Boolean, season: String): String? = when {
            scene == "none" -> null
            sky == Sky.RAIN || sky == Sky.STORM -> "amb_rain"
            scene == "rockies" -> "amb_wind"
            night && season != Seasons.WINTER -> "amb_crickets"
            else -> null
        }
    }
}

/** Where the moon is in its month: 0 new, 0.5 full. */
object Moon {
    private const val SYNODIC = 29.530588853
    private const val REF_NEW = 947182440000L // a new moon: 6 January 2000, 18:14 UTC

    fun phase(at: Long = System.currentTimeMillis()): Double {
        val days = (at - REF_NEW) / 86_400_000.0
        return ((days / SYNODIC) % 1.0 + 1.0) % 1.0
    }

    /** About a day either side of full. */
    fun isFull(at: Long = System.currentTimeMillis()) = kotlin.math.abs(phase(at) - 0.5) < 0.034
}

/** Pixel trophies. Earned on this phone only; nothing leaves it. */
object Trophies {
    data class Trophy(val id: String, val name: String, val how: String)

    val ALL = listOf(
        Trophy("first_train", "ALL ABOARD", "See a train go by."),
        Trophy("trainspotter", "TRAINSPOTTER", "See 100 trains."),
        Trophy("night_owl", "NIGHT OWL", "Visit home between midnight and 4 am."),
        Trophy("early_bird", "EARLY BIRD", "Visit home between 5 and 6 am."),
        Trophy("wish", "MAKE A WISH", "Catch a shooting star."),
        Trophy("deer", "OH DEER", "Meet the deer at dawn."),
        Trophy("plane", "RED-EYE", "Spot the night plane."),
        Trophy("rainbow", "OVER THE RAINBOW", "See a rainbow after rain."),
        Trophy("full_moon", "HOWL", "See the full moon."),
        Trophy("fireworks", "HAPPY NEW YEAR", "Watch the New Year fireworks."),
        Trophy("surprise", "SURPRISE!", "Find a daily surprise."),
        Trophy("regular", "REGULAR", "Find 7 daily surprises."),
        Trophy("pet", "GOOD KITTY", "Pat your pet 10 times."),
        Trophy("cheater", "CHEATER", "Enter the cheat code."),
        Trophy("boss", "BOSS SLAYER", "Defeat an app boss."),
        Trophy("coin", "INSERT COIN", "Let attract mode start."),
        Trophy("explorer", "EXPLORER", "Open 25 different apps from home."),
    )

    /** Called with a newly earned trophy, wherever it was earned; home shows the banner. */
    var onUnlock: ((Trophy) -> Unit)? = null

    fun has(context: Context, id: String) = id in Prefs(context).trophies

    /** Earn [id] if it's new. True if it was. */
    fun earn(context: Context, id: String): Boolean {
        val prefs = Prefs(context)
        if (!Toggles.on(prefs, Toggles.TROPHIES)) return false
        val t = ALL.firstOrNull { it.id == id } ?: return false
        val got = prefs.trophies
        if (id in got) return false
        prefs.trophies = got + id
        onUnlock?.invoke(t)
        return true
    }

    /** Add one to a counter; returns the new count. */
    fun count(context: Context, stat: String, by: Int = 1): Int {
        val prefs = Prefs(context)
        val n = prefs.stat(stat) + by
        prefs.setStat(stat, n)
        return n
    }

    /** Something happened in the scene: count it and hand out what it earns. */
    fun sceneEvent(context: Context, event: String) {
        when (event) {
            "train" -> {
                earn(context, "first_train")
                if (count(context, "trains") >= 100) earn(context, "trainspotter")
            }
            "star" -> earn(context, "wish")
            "deer" -> earn(context, "deer")
            "plane" -> earn(context, "plane")
            "rainbow" -> earn(context, "rainbow")
            "full_moon" -> earn(context, "full_moon")
            "fireworks" -> earn(context, "fireworks")
            "surprise" -> {
                earn(context, "surprise")
                if (count(context, "surprises") >= 7) earn(context, "regular")
            }
        }
    }

    /** Coming home: the clock trophies. */
    fun cameHome(context: Context, at: Long = System.currentTimeMillis()) {
        val h = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.HOUR_OF_DAY)
        if (h in 0..3) earn(context, "night_owl")
        if (h == 5) earn(context, "early_bird")
    }

    fun launched(context: Context, id: String) {
        val prefs = Prefs(context)
        if (!Toggles.on(prefs, Toggles.TROPHIES)) return
        val seen = prefs.appsOpened
        if (id in seen) return
        prefs.appsOpened = seen + id
        if (seen.size + 1 >= 25) earn(context, "explorer")
    }
}

/** A little pixel trophy cup, gold when earned and grey when not. */
class TrophyIcon(context: Context, var earned: Boolean) : android.view.View(context) {
    private val p = android.graphics.Paint()

    override fun onDraw(c: android.graphics.Canvas) {
        val u = minOf(width, height) / CUP.size.toFloat()
        val ox = (width - u * CUP[0].length) / 2
        for ((r, line) in CUP.withIndex()) for ((col, ch) in line.withIndex()) {
            val gold = when (ch) {
                'o' -> 0xFF2A1F4A.toInt()
                'y' -> 0xFFF2C14E.toInt()
                'h' -> 0xFFFFF1C9.toInt()
                's' -> 0xFFB8862B.toInt()
                else -> continue
            }
            p.color = if (earned || ch == 'o') gold else blend(gold, Pixel.MUTED, 0.85f)
            c.drawRect(ox + col * u, r * u, ox + (col + 1) * u, (r + 1) * u, p)
        }
    }

    companion object {
        val CUP = arrayOf(
            "oo.oooooooo.oo",
            "oyoyhyyyyysoyo",
            "oyoyhyyyyysoyo",
            ".ooyhyyyyyso o".replace(' ', 'o'),
            "...oyyyyyso...",
            "....oyyyso....",
            ".....oyso.....",
            "......os......",
            ".....oyso.....",
            "....oyyyso....",
            "....oooooo....",
        )
    }
}

/**
 * The game chimes, copied into the phone's own notification sounds (Notifications/bitlauncher),
 * so Android can play one for any app you choose. bitlauncher doesn't play them itself: a
 * launcher can't change another app's sound without doubling it up.
 */
object Chimes {
    enum class Kind(val folder: String, val column: String, val words: String) {
        NOTIFICATION("Notifications/bitlauncher", android.provider.MediaStore.Audio.Media.IS_NOTIFICATION, "notification sounds"),
        RINGTONE("Ringtones/bitlauncher", android.provider.MediaStore.Audio.Media.IS_RINGTONE, "ringtones"),
        ALARM("Alarms/bitlauncher", android.provider.MediaStore.Audio.Media.IS_ALARM, "alarm sounds"),
    }
    data class Tune(val res: String, val name: String, val kind: Kind)

    val ALL = listOf(
        Tune("chime_coin", "Coin", Kind.NOTIFICATION), Tune("chime_heart", "Heart", Kind.NOTIFICATION),
        Tune("chime_oneup", "1-UP", Kind.NOTIFICATION), Tune("chime_bell", "Bell", Kind.NOTIFICATION),
        Tune("chime_pluck", "Pluck", Kind.NOTIFICATION), Tune("chime_gem", "Gem", Kind.NOTIFICATION),
        Tune("chime_menu", "Menu Select", Kind.NOTIFICATION), Tune("chime_bubble", "Bubble", Kind.NOTIFICATION),
        Tune("chime_key", "Key Get", Kind.NOTIFICATION), Tune("chime_marimba", "Marimba", Kind.NOTIFICATION),
        Tune("chime_laser", "Zap", Kind.NOTIFICATION), Tune("chime_save", "Save Point", Kind.NOTIFICATION),
        Tune("chime_jump", "Jump", Kind.NOTIFICATION), Tune("chime_chest", "Treasure", Kind.NOTIFICATION),
        Tune("chime_potion", "Potion", Kind.NOTIFICATION), Tune("chime_star", "Star", Kind.NOTIFICATION),
        Tune("chime_door", "Unlock", Kind.NOTIFICATION), Tune("chime_text", "Dialogue", Kind.NOTIFICATION),
        Tune("chime_warp", "Warp", Kind.NOTIFICATION), Tune("chime_checkpoint", "Checkpoint", Kind.NOTIFICATION),
        Tune("chime_ring", "Ring", Kind.NOTIFICATION), Tune("chime_pause", "Pause", Kind.NOTIFICATION),
        Tune("chime_quest", "Quest", Kind.NOTIFICATION), Tune("chime_fairy", "Fairy", Kind.NOTIFICATION),
        Tune("ring_pixelpluck", "Pixel Pluck", Kind.RINGTONE), Tune("ring_coinpluck", "Coin Pluck", Kind.RINGTONE),
        Tune("ring_glitchbell", "Glitch Bell", Kind.RINGTONE), Tune("ring_marimbaboy", "Marimba Boy", Kind.RINGTONE),
        Tune("ring_mainmenu", "Main Menu", Kind.RINGTONE), Tune("ring_powerup", "Power Up", Kind.RINGTONE),
        Tune("ring_itemget", "Item Get", Kind.RINGTONE), Tune("ring_droplet", "Droplet", Kind.RINGTONE),
        Tune("ring_combo", "Combo", Kind.RINGTONE), Tune("ring_overclock", "Overclock", Kind.RINGTONE),
        Tune("ring_bosswarp", "Boss Warp", Kind.RINGTONE), Tune("ring_saveroom", "Save Room", Kind.RINGTONE),
        Tune("ring_kartrace", "Kart Race", Kind.RINGTONE), Tune("ring_dungeon", "Dungeon", Kind.RINGTONE),
        Tune("ring_starship", "Starship", Kind.RINGTONE), Tune("ring_puzzle", "Puzzle Drop", Kind.RINGTONE),
        Tune("ring_victory", "Victory", Kind.RINGTONE), Tune("ring_skyisland", "Sky Island", Kind.RINGTONE),
        Tune("ring_arcade", "Arcade", Kind.RINGTONE), Tune("ring_secret", "Secret Found", Kind.RINGTONE),
        Tune("ring_pocket", "Pocket", Kind.RINGTONE), Tune("ring_ringring", "Ring Ring", Kind.RINGTONE),
        Tune("ring_super", "Super", Kind.RINGTONE), Tune("ring_neon", "Neon", Kind.RINGTONE),
        Tune("ring_turbo", "Turbo", Kind.RINGTONE), Tune("ring_blast", "Blast", Kind.RINGTONE),
        Tune("ring_village", "Village", Kind.RINGTONE), Tune("ring_lobit", "Lo-Bit", Kind.RINGTONE),
        Tune("ring_moonlit", "Moonlit", Kind.RINGTONE),
        Tune("alarm_rooster", "Rooster", Kind.ALARM), Tune("alarm_levelup", "Level Up", Kind.ALARM),
        Tune("alarm_redalert", "Red Alert", Kind.ALARM),
    )

    /** Tunes from an earlier version, taken back out of the phone's sounds when the new ones go in. */
    val RETIRED = listOf("Overworld", "Cartridge", "Starlight", "Sunrise", "Wake Up")

    private var preview: android.media.MediaPlayer? = null

    /** Plays one tune through the media volume, or stops the one playing. Returns what it did. */
    fun preview(context: Context, tune: Tune): String {
        stopPreview()
        val id = Sounds.res(context, tune.res)
        if (id == 0) return "That tune isn't in this build."
        val why = Sounds.whyQuiet(context)
        if (why != null) return why
        preview = android.media.MediaPlayer.create(context, id)?.apply {
            setOnCompletionListener { stopPreview() }
            start()
        }
        return if (preview != null) "Playing ${tune.name}." else "That tune couldn't play."
    }

    fun stopPreview() {
        preview?.let { try { it.stop() } catch (e: Exception) {}; it.release() }
        preview = null
    }

    /** Adds every tune to the phone's own sound lists. Returns one honest sentence about what happened. */
    fun addToPhone(context: Context): String {
        if (android.os.Build.VERSION.SDK_INT < 29) return "Adding sounds needs Android 10 or newer."
        val resolver = context.contentResolver
        val collection = android.provider.MediaStore.Audio.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val added = HashMap<Kind, Int>()
        var already = 0
        for (old in RETIRED) try {
            resolver.delete(collection, "${android.provider.MediaStore.Audio.Media.DISPLAY_NAME} = ?", arrayOf("bitlauncher $old.ogg"))
        } catch (e: Exception) {
            // Not ours to remove (or already gone): leave it.
        }
        for (tune in ALL) {
            val file = "bitlauncher ${tune.name}.ogg"
            val exists = try {
                resolver.query(collection, arrayOf(android.provider.MediaStore.Audio.Media._ID),
                    "${android.provider.MediaStore.Audio.Media.DISPLAY_NAME} = ?", arrayOf(file), null)?.use { it.count > 0 } ?: false
            } catch (e: Exception) {
                false
            }
            if (exists) { already++; continue }
            val id = Sounds.res(context, tune.res)
            if (id == 0) continue
            try {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, file)
                    put(android.provider.MediaStore.Audio.Media.TITLE, "bitlauncher ${tune.name}")
                    put(android.provider.MediaStore.Audio.Media.MIME_TYPE, "audio/ogg")
                    put(android.provider.MediaStore.Audio.Media.RELATIVE_PATH, tune.kind.folder)
                    put(tune.kind.column, 1)
                    put(android.provider.MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(collection, values) ?: continue
                resolver.openOutputStream(uri)?.use { out -> context.resources.openRawResource(id).use { it.copyTo(out) } }
                resolver.update(uri, android.content.ContentValues().apply { put(android.provider.MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
                added[tune.kind] = (added[tune.kind] ?: 0) + 1
            } catch (e: Exception) {
                return "Couldn't add the sounds: the phone didn't allow it."
            }
        }
        val total = added.values.sum()
        return when {
            total > 0 -> "Added " + Kind.values().filter { (added[it] ?: 0) > 0 }.joinToString(", ") { "${added[it]} ${it.words}" } +
                ". Pick them in Android's Sound settings, or in your Clock app for alarms."
            already > 0 -> "They're already in your phone's sounds."
            else -> "No sounds to add in this build."
        }
    }
}
