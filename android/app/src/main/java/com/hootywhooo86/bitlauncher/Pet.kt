package com.hootywhooo86.bitlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import kotlin.random.Random

/**
 * The pixel pets. Each is a few hand-drawn poses, all facing right, in letters:
 * o outline, b body, h lit, s shade, w belly, e eye, p nose, z closed eye, g wing, k horn.
 * A coat swaps the colours, never the drawing.
 */
object Pets {
    class Coat(val key: String, val name: String, val colors: Map<Char, Int>) {
        fun ink(ch: Char): Int = colors[ch] ?: 0
    }

    class Kind(
        val key: String,
        val name: String,
        val sit: Array<String>,
        /** What it does at an app: kneads, sniffs, puffs fire, nibbles. Swaps with [sit]. */
        val act: Array<String>,
        val moveA: Array<String>,
        val moveB: Array<String>,
        val sleep: Array<String>,
        val sound: String,
        /** Flies between apps instead of jumping, and hovers as it goes. */
        val flies: Boolean = false,
        /** Gets about in little bounces. */
        val bounces: Boolean = false,
        val coats: List<Coat>,
    ) {
        val cols = listOf(sit, act, moveA, moveB, sleep).maxOf { m -> m.maxOf { it.length } }
    }

    private fun c(v: Long) = v.toInt()

    private fun coats(base: Map<Char, Int>, vararg list: Triple<String, String, Map<Char, Int>>) =
        list.map { (k, n, over) -> Coat(k, n, base + over) }

    val CAT_SIT = arrayOf(
        "...........o...o",
        "..........oho.oho",
        "..........obbbbbo",
        "..........obebebo",
        "..o.......obbpbbo",
        ".obo.......owwwo.",
        ".obo......obbbbo.",
        "..obo....obhbbbo.",
        "...obo..obhbbbbo.",
        "....oobbbhbbbsbo.",
        ".....obbbbbbssso.",
        ".....oooooooooo..",
    )
    val CAT_PAW = arrayOf(
        "...........o...o",
        "..........oho.oho",
        "..........obbbbbo",
        "..........obebebo",
        "..o.......obbpbbo",
        ".obo.......owwwo.",
        ".obo......obbbbooo",
        "..obo....obhbbbobbo",
        "...obo..obhbbbboooo",
        "....oobbbhbbbsbo.",
        ".....obbbbbbssso.",
        ".....oooooooooo..",
    )
    val CAT_WALK_A = arrayOf(
        "...........o...o.",
        "o.........oho.oho",
        "so........obbbbbo",
        ".so.......obebebo",
        "..sooooooobbbpbbo",
        "..obhhhhbbbbbwwo.",
        "..obhbbbbbbbbbbo.",
        "..obbbbbbbbbbsbo.",
        "...osssssssssso..",
        "...ob.ob..ob.ob..",
        "...oo.oo..oo.oo..",
    )
    val CAT_WALK_B = arrayOf(
        "...........o...o.",
        "o.........oho.oho",
        "so........obbbbbo",
        ".so.......obebebo",
        "..sooooooobbbpbbo",
        "..obhhhhbbbbbwwo.",
        "..obhbbbbbbbbbbo.",
        "..obbbbbbbbbbsbo.",
        "...osssssssssso..",
        "..ob.ob....ob.ob.",
        "..oo.oo....oo.oo.",
    )
    val CAT_SLEEP = arrayOf(
        ".....oooooo.....",
        "...oobbbbbboo...",
        "..obhhbbbbbbbo..",
        ".obhbbbbbbo.o.o.",
        ".obbbbbbbbohoho.",
        "osbbbbbbbbbzbzbo",
        "osbbbbbbbbbbpbbo",
        ".ossssssssssssso",
        "..ooooooooooooo.",
    )
    val DOG_SIT = arrayOf(
        "...........oooo....",
        "..........ohhbbo...",
        ".........obbbbbbo..",
        "........oobbebbbbo.",
        "........osobbbbbbbpo",
        "........osobbbbwwoo",
        "..oo....osoobbwwo..",
        "..obo....obbbbwwo..",
        "...obo..obhbbbwwo..",
        "....oobbhbbbbbwwo..",
        ".....obbbbbbsbbso..",
        ".....ooooooooooooo.",
    )
    val DOG_SNIFF = arrayOf(
        "...................",
        "...................",
        "..oo.......oooo....",
        "..obo.....ohhbbo...",
        "...obo...obbbbbbo..",
        "....oooooobbbbbbbo.",
        "...obhhhhosbbebbbo.",
        "...obhbbbosbbbbbbpo",
        "...obbbbbbosbbbwwoo",
        "....osssssssoowwo..",
        "....ob.ob..ob.ob...",
        "....oo.oo..oo.oo...",
    )
    val DOG_WALK_A = arrayOf(
        "............oooo...",
        ".oo........ohhbbo..",
        "..obo.....obbbbbbo.",
        "...obo...oobbebbbbo",
        "....ooooosobbbbbbbpo",
        "...obhhhhosobbbbwwoo",
        "...obhbbbbsoobbwwo.",
        "...obbbbbbbbbbbbo..",
        "....osssssssssso...",
        "....ob.ob..ob.ob...",
        "....oo.oo..oo.oo...",
    )
    val DOG_WALK_B = arrayOf(
        "............oooo...",
        "..oo.......ohhbbo..",
        "..obo.....obbbbbbo.",
        "...obo...oobbebbbbo",
        "....ooooosobbbbbbbpo",
        "...obhhhhosobbbbwwoo",
        "...obhbbbbsoobbwwo.",
        "...obbbbbbbbbbbbo..",
        "....osssssssssso...",
        "...ob.ob....ob.ob..",
        "...oo.oo....oo.oo..",
    )
    val DOG_SLEEP = arrayOf(
        ".........oooo.....",
        "...oooooohhbbo....",
        "..obhhbbbbbbbbo...",
        ".obhbbbbbbsbbbbo..",
        ".obbbbbbbbsbzzbbo.",
        "osbbbbbbbbsobbbbpo",
        "osbbbbbbbbbsowwwo.",
        ".osssssssssssooo..",
        "..ooooooooooooo...",
    )
    val DRAGON_SIT = arrayOf(
        "...........k..k...",
        "..........okookoo.",
        "..........obbbbbbo",
        "..........obebbbbpo",
        "..........obbbbbwoo",
        "....ooo....owwwwo..",
        "...oggggo.obwwbbo..",
        "..oggggggobbwwbbo..",
        "...ogggggbbbwwbbo..",
        "o...oggobhbbwwbbo..",
        "so..oobbhbbbbbbsoo.",
        ".soobbbbbbbbbbbsko.",
        "..ooooooooooooooo..",
    )
    val DRAGON_FLY_A = arrayOf(
        ".......ooooo.......",
        "......ogggggo......",
        ".....ogggggggo..k..k",
        "......oggggggo.okookoo",
        ".......ogggggo.obbbbbbo",
        "o.......oggggo.obebbbbpo",
        "so...ooooooooooobbbbbwoo",
        ".sooobhhhhbbbbbbbbwwo..",
        "..obbbbbbbbbbbbbwwwo...",
        "...osssssssssssssso....",
        "....okoo......okoo.....",
    )
    val DRAGON_FLY_B = arrayOf(
        "....................",
        ".......................",
        "................k..k",
        "...............okookoo",
        "...............obbbbbbo",
        "o..............obebbbbpo",
        "so...ooooooooooobbbbbwoo",
        ".sooobhhoggggggobbbwwo..",
        "..obbbboggggggggobwwo...",
        "...osssssogggggggsso....",
        "....okoo..ooggggo.......",
        "...........oooo.........",
    )
    val DRAGON_SLEEP = arrayOf(
        ".....ooooooo........",
        "...oogggggggoo......",
        "..oggggggggggo.k..k.",
        ".obbbbbbbbbbbookookoo",
        ".obhbbbbbbbbbbobbbbbbo",
        "osbbbbbbbbbbbbobzbbbbpo",
        "osbbbbbbbbbbbbbowwwwoo.",
        ".ossssssssssssssoooo...",
        "..oooooooooooooooo.....",
    )
    val BUNNY_SIT = arrayOf(
        "..........oo.oo",
        ".........obo.obo",
        ".........obpoopo",
        ".........obpoopo",
        ".........obboobo",
        "........obbbbbbbo",
        "........obebbbbbo",
        "........obbbbbpbo",
        "...oo....obbbwwo.",
        "..owwo..obhbbwwo.",
        "..owwoobbhbbbwwo.",
        "...oobbbbbbbbbbo.",
        "....obbbbbbbssso.",
        "....ooooooooooo..",
    )
    val BUNNY_HOP = arrayOf(
        ".........oo.oo...",
        "........obo.obo..",
        "........obpoopo..",
        ".........obpoopo.",
        ".........obbbbbbo",
        "........obebbbbbo",
        "..oo....obbbbbpbo",
        ".owwoooobbbbbbwo.",
        ".owwobhhbbbbbwwo.",
        "..oobhbbbbbbbbo..",
        "...obbbbbbbssso..",
        "...obo.....obbo..",
        "...oo.......ooo..",
    )
    val BUNNY_SLEEP = arrayOf(
        ".......oooo.......",
        ".....oobbbboooooo.",
        "...oobhbbbbbppppoo",
        "..obhbbbbbbbbbbbbo",
        ".obbbbbbbbbbbbzbbo",
        "owwbbbbbbbbbbbbpbo",
        "owwbbbbbbbbbbbbbo.",
        ".ossssssssssssso..",
        "..ooooooooooooo...",
    )

    private val CAT_BASE = mapOf('o' to c(0xFF2A1F4A), 'b' to c(0xFFE8A55A), 'h' to c(0xFFFFD39A), 's' to c(0xFFB06A3A),
        'w' to c(0xFFF4F1FF), 'e' to c(0xFF1B2A3A), 'p' to c(0xFFF4A3B8), 'z' to c(0xFF2A1F4A), 'k' to c(0xFFFFF1C8))
    private val DOG_BASE = mapOf('o' to c(0xFF2A1F4A), 'b' to c(0xFFC98A4B), 'h' to c(0xFFE8B678), 's' to c(0xFF7A4A26),
        'w' to c(0xFFF4EAD8), 'e' to c(0xFF1B2A3A), 'p' to c(0xFF1B1424), 'z' to c(0xFF2A1F4A))
    private val DRAGON_BASE = mapOf('o' to c(0xFF1C2A2A), 'b' to c(0xFF4FBF6A), 'h' to c(0xFF9BE39A), 's' to c(0xFF2E7D4A),
        'w' to c(0xFFE8E2A0), 'e' to c(0xFFE5484D), 'p' to c(0xFF1C2A2A), 'z' to c(0xFF1C2A2A), 'g' to c(0xFF8FD9C8), 'k' to c(0xFFFFF1C8))
    private val BUNNY_BASE = mapOf('o' to c(0xFF3A3450), 'b' to c(0xFFF2F0F6), 'h' to c(0xFFFFFFFF), 's' to c(0xFFC9C4D8),
        'w' to c(0xFFFFFFFF), 'e' to c(0xFF1B2A3A), 'p' to c(0xFFF4A3B8), 'z' to c(0xFF3A3450))

    val ALL = listOf(
        Kind("cat", "Cat", CAT_SIT, CAT_PAW, CAT_WALK_A, CAT_WALK_B, CAT_SLEEP, "sfx_meow", coats = coats(CAT_BASE,
            Triple("ginger", "Ginger", emptyMap()),
            Triple("grey", "Grey", mapOf('b' to c(0xFF9A9AB0), 'h' to c(0xFFC8C8DA), 's' to c(0xFF6A6A84))),
            Triple("black", "Black", mapOf('o' to c(0xFF120E20), 'b' to c(0xFF3A3550), 'h' to c(0xFF5E587C), 's' to c(0xFF26223A), 'e' to c(0xFFFFD34D), 'z' to c(0xFF120E20))),
        )),
        Kind("dog", "Dog", DOG_SIT, DOG_SNIFF, DOG_WALK_A, DOG_WALK_B, DOG_SLEEP, "sfx_woof", coats = coats(DOG_BASE,
            Triple("golden", "Golden", emptyMap()),
            Triple("chocolate", "Chocolate", mapOf('b' to c(0xFF7A4A2E), 'h' to c(0xFFA0684A), 's' to c(0xFF4E2C1A))),
            Triple("husky", "Husky", mapOf('b' to c(0xFF8A94A8), 'h' to c(0xFFC4CCDA), 's' to c(0xFF5A6278), 'e' to c(0xFF6FC3FF))),
        )),
        Kind("dragon", "Dragon", DRAGON_SIT, DRAGON_SIT, DRAGON_FLY_A, DRAGON_FLY_B, DRAGON_SLEEP, "sfx_roar", flies = true, coats = coats(DRAGON_BASE,
            Triple("green", "Green", emptyMap()),
            Triple("red", "Red", mapOf('b' to c(0xFFD9534A), 'h' to c(0xFFF29A7A), 's' to c(0xFF8E2E2E), 'g' to c(0xFFF2C46B), 'w' to c(0xFFF2D98A), 'e' to c(0xFFFFD34D), 'o' to c(0xFF2A1416), 'p' to c(0xFF2A1416), 'z' to c(0xFF2A1416))),
            Triple("purple", "Purple", mapOf('b' to c(0xFF8A5CD6), 'h' to c(0xFFB89CF0), 's' to c(0xFF5A3A9A), 'g' to c(0xFFF4A3B8), 'e' to c(0xFFFFD34D), 'o' to c(0xFF1E1438), 'p' to c(0xFF1E1438), 'z' to c(0xFF1E1438))),
        )),
        Kind("bunny", "Bunny", BUNNY_SIT, BUNNY_HOP, BUNNY_SIT, BUNNY_HOP, BUNNY_SLEEP, "sfx_squeak", bounces = true, coats = coats(BUNNY_BASE,
            Triple("snow", "Snow", emptyMap()),
            Triple("brown", "Brown", mapOf('b' to c(0xFFB08A6A), 'h' to c(0xFFD4B494), 's' to c(0xFF7A5A44), 'w' to c(0xFFF4EAD8))),
            Triple("grey", "Grey", mapOf('b' to c(0xFF9EA0B0), 'h' to c(0xFFC8CAD6), 's' to c(0xFF6E7084), 'w' to c(0xFFF4F1FF))),
        )),
    )

    fun kind(key: String): Kind = ALL.firstOrNull { it.key == key } ?: ALL[0]
    fun coat(kind: Kind, key: String): Coat = if (key == GOLD) gold(kind) else kind.coats.firstOrNull { it.key == key } ?: kind.coats[0]

    /** The cheat code's prize, worn over whichever coat you picked. */
    const val GOLD = "gold"
    private fun gold(kind: Kind) = Coat(GOLD, "Gold", kind.coats[0].colors + mapOf('b' to 0xFFF2C14E.toInt(), 'h' to 0xFFFFF0A8.toInt(), 's' to 0xFFB8791A.toInt()))

    /** The coat it's wearing now. */
    fun worn(kind: Kind, prefs: Prefs): Coat = coat(kind, if (prefs.goldPet) GOLD else prefs.petCoat)

    /** One pose, its bottom-left at ([left], [bottom]), one sprite pixel = [u]. */
    // Each pose is drawn once into a tiny bitmap (one pixel per sprite pixel) and then just
    // stamped, scaled up without smoothing, instead of a few hundred rectangles every frame.
    private val poses = HashMap<String, android.graphics.Bitmap>()
    private val src = android.graphics.Rect()
    private val dst = android.graphics.RectF()

    fun pose(map: Array<String>, coat: Coat, facingRight: Boolean): android.graphics.Bitmap {
        val key = "${System.identityHashCode(map)}:${coat.key}:$facingRight"
        return poses.getOrPut(key) {
            if (poses.size > 96) poses.clear()
            val cols = map.maxOf { it.length }
            val bmp = android.graphics.Bitmap.createBitmap(cols, map.size, android.graphics.Bitmap.Config.ARGB_8888)
            for (r in map.indices) for (col in map[r].indices) {
                val color = coat.ink(map[r][col])
                if (color == 0) continue
                bmp.setPixel(if (facingRight) col else cols - 1 - col, r, color)
            }
            bmp
        }
    }

    fun draw(c: Canvas, p: Paint, map: Array<String>, coat: Coat, left: Float, bottom: Float, u: Float, facingRight: Boolean = true) {
        val bmp = pose(map, coat, facingRight)
        p.color = Color.BLACK
        p.isFilterBitmap = false
        p.isAntiAlias = false
        src.set(0, 0, bmp.width, bmp.height)
        dst.set(left, bottom - bmp.height * u, left + bmp.width * u, bottom)
        c.drawBitmap(bmp, src, dst, p)
    }
}

/** A pet standing still, for Settings. */
class PetPreview(context: Context, val kind: Pets.Kind, val coat: Pets.Coat) : View(context) {
    private val p = Paint()
    override fun onDraw(c: Canvas) {
        val map = kind.sit
        val u = minOf(width / (kind.cols + 2f), height / (map.size + 2f)).let { kotlin.math.floor(it) }.coerceAtLeast(1f)
        val w = map.maxOf { it.length } * u
        Pets.draw(c, p, map, coat, (width - w) / 2, (height + map.size * u) / 2, u)
    }
}

/**
 * The pet that lives on the dock. It wanders, sits, naps at night and chases
 * shooting stars, and it jumps from app to app along the dock, playing with each one it lands
 * on: the icon squashes, wiggles or (with the dragon) gets a puff of fire. When an app on the
 * dock gets a notification, it goes over to that one. Tap it for a heart.
 *
 * Only the pet itself takes touches; the rest of this strip lets them through to home. It ticks
 * only while it's moving, so a sitting or sleeping pet costs nothing.
 */
class PetView(context: Context) : View(context) {
    enum class Mood { SIT, WALK, SLEEP, HOP, JUMP, PLAY }

    var kind: Pets.Kind = Pets.ALL[0]
        set(v) { if (field !== v) { field = v; coat = Pets.coat(v, coat.key); clampX(); invalidate() } }
    var coat: Pets.Coat = Pets.ALL[0].coats[0]
        set(v) { field = v; invalidate() }

    /** Jump between the apps on the dock by itself. */
    var hopsApps = true

    /** The middle of each app on the dock, left to right, in this view's pixels. */
    var apps: () -> List<Float> = { emptyList() }

    /** It has landed on the app at this index of [apps], and is playing with it. */
    var onPlay: (Int) -> Unit = {}

    /** Patted: count it (for the trophy) and make its noise. */
    var onPat: () -> Unit = {}

    var mood = Mood.SIT
        private set
    /** Where the pet is, in this view's pixels (its left edge). */
    var petX = -1f
        private set
    /** The app it's on, or -1. */
    var onApp = -1
        private set

    private var target = 0f
    private var facingRight = true
    // Counted in ticks of TICK ms, but fractional: the pet moves on every screen refresh.
    private var frame = 0f
    private var hopT = 0f
    private var speed = 0.55f
    private var jumpFrom = 0f
    private var jumpTo = 0f
    private var jumpT = 0f
    private var jumpN = 1
    private var jumpApp = -1
    private var playT = 0f
    private var heartT = -1f
    private val flames = ArrayList<FloatArray>() // x, y, vx, vy, life
    private val unit get() = Pixel.dp(context, 1.6f)
    private val p = Paint()
    private val main = Handler(Looper.getMainLooper())
    private var ticking = false
    var night = false
        set(v) {
            if (field == v) return
            field = v
            if (v && mood != Mood.WALK && mood != Mood.JUMP) settle(Mood.SLEEP)
            else if (!v && mood == Mood.SLEEP) settle(Mood.SIT)
        }

    private val loop = FrameLoop { dt ->
        if (!ticking) return@FrameLoop false
        step(dt / TICK)
        invalidate()
        ticking
    }

    private val idle = Runnable { decide() }

    private fun petW() = kind.sit.maxOf { it.length } * unit
    private fun maxX() = (width - petW()).coerceAtLeast(0f)
    private fun clampX() { if (width > 0) petX = petX.coerceIn(0f, maxX()) }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (petX < 0 || petX > maxX()) petX = (w * 0.7f).coerceAtMost(maxX())
        target = petX
        onApp = -1
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        main.postDelayed(idle, 4000)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopTicking()
        main.removeCallbacks(idle)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        main.removeCallbacks(idle)
        if (visibility != VISIBLE) stopTicking() else main.postDelayed(idle, 3000)
    }

    private fun startTicking() {
        if (ticking) return
        if (!Pixel.motion(context)) {
            // No motion: skip straight to where it was going.
            finishNow()
            return
        }
        ticking = true
        loop.start()
    }

    private fun stopTicking() {
        ticking = false
        loop.stop()
    }

    private fun finishNow() {
        when (mood) {
            Mood.WALK -> { petX = target; settle(Mood.SIT) }
            Mood.JUMP -> land()
            Mood.HOP, Mood.PLAY -> settle(if (night) Mood.SLEEP else Mood.SIT)
            else -> {}
        }
        heartT = -1f
        flames.clear()
        invalidate()
    }

    private fun settle(m: Mood) {
        mood = m
        if (heartT < 0 && flames.isEmpty()) stopTicking()
        invalidate()
        main.removeCallbacks(idle)
        // Off screen, it has nowhere to wander; onAttachedToWindow picks the plans back up.
        if (isAttachedToWindow) main.postDelayed(idle, if (m == Mood.SLEEP) 60_000L else 5000L + Random.nextLong(9_000L))
    }

    /** What next: over to an app, wander somewhere, or stay put. */
    private fun decide() {
        if (width == 0) return
        if (night && mood != Mood.HOP) { settle(Mood.SLEEP); return }
        val spots = apps()
        if (hopsApps && spots.isNotEmpty() && Random.nextInt(5) < 3) {
            // Usually the next app along; now and then anywhere on the dock.
            val i = if (onApp in spots.indices && Random.nextInt(3) > 0) {
                val dir = if (onApp == 0) 1 else if (onApp == spots.size - 1) -1 else if (Random.nextBoolean()) 1 else -1
                (onApp + dir).coerceIn(0, spots.size - 1)
            } else Random.nextInt(spots.size)
            goTo(i)
            return
        }
        if (Random.nextInt(3) == 0) { settle(Mood.SIT); return }
        onApp = -1
        walkTo(Random.nextFloat() * maxX())
    }

    fun walkTo(x: Float, fast: Boolean = false) {
        target = x.coerceIn(0f, maxX())
        main.removeCallbacks(idle)
        facingRight = target > petX
        mood = Mood.WALK
        speed = if (fast) 1.4f else 0.55f
        startTicking()
    }

    /** Over to the app at [index] of [apps], in one jump (or flight), then play with it. */
    fun goTo(index: Int) {
        val spots = apps()
        if (width == 0 || index !in spots.indices) return
        val x = (spots[index] - petW() / 2).coerceIn(0f, maxX())
        // A plan from before (a wander it was about to start) mustn't cut this jump short.
        main.removeCallbacks(idle)
        jumpApp = index
        if (kotlin.math.abs(x - petX) < unit * 2) { petX = x; land(); return }
        facingRight = x > petX
        jumpFrom = petX
        jumpTo = x
        jumpT = 0f
        val dist = kotlin.math.abs(x - petX) / unit
        jumpN = (10 + dist / (if (kind.flies) 2.2f else 3f)).toInt().coerceIn(10, 60)
        mood = Mood.JUMP
        startTicking()
    }

    /** Something came in for the app at [index]: wake up and go and see. */
    fun visit(index: Int) {
        if (mood == Mood.SLEEP) mood = Mood.SIT
        goTo(index)
    }

    private fun land() {
        petX = jumpTo.takeIf { mood == Mood.JUMP } ?: petX
        onApp = jumpApp
        mood = Mood.PLAY
        playT = 0f
        if (onApp >= 0) onPlay(onApp)
        if (kind.flies) puff()
        if (!ticking && Pixel.motion(context)) startTicking() else if (!Pixel.motion(context)) settle(Mood.SIT)
    }

    /** Something arrived: a hop. */
    fun hop() {
        if (width == 0) return
        mood = Mood.HOP
        hopT = 0f
        startTicking()
    }

    /** A shooting star: dash after it. */
    fun chase() {
        if (width == 0 || mood == Mood.JUMP) return
        onApp = -1
        walkTo(if (petX < width / 2) maxX() else 0f, fast = true)
    }

    /** The dragon's puff of fire, from its mouth, down at the app. */
    private fun puff() {
        val u = unit
        val mouthX = if (facingRight) petX + petW() else petX
        val mouthY = height - kind.sit.size * u + 4 * u
        repeat(10) {
            val dir = if (facingRight) 1f else -1f
            flames += floatArrayOf(mouthX, mouthY, dir * (0.6f + Random.nextFloat() * 1.2f) * u, (0.2f + Random.nextFloat() * 0.9f) * u, 10f + Random.nextInt(8))
        }
    }

    /** Move on by [k] ticks (fractional: one screen refresh is about a fifth of a tick at 120 Hz). */
    private fun step(k: Float) {
        frame += k
        val u = unit
        when (mood) {
            Mood.WALK -> {
                val dx = target - petX
                val s = speed * u * k
                if (kotlin.math.abs(dx) <= s) {
                    petX = target
                    settle(Mood.SIT)
                } else petX += if (dx > 0) s else -s
            }
            Mood.JUMP -> {
                jumpT = (jumpT + k).coerceAtMost(jumpN.toFloat())
                petX = jumpFrom + (jumpTo - jumpFrom) * (jumpT / jumpN)
                if (jumpT >= jumpN) land()
            }
            Mood.HOP -> {
                hopT += k
                if (hopT > 10) settle(if (night) Mood.SLEEP else Mood.SIT)
            }
            Mood.PLAY -> {
                val before = playT
                playT += k
                if (kind.flies && before < 14 && playT >= 14) puff()
                if (playT >= PLAY_TICKS) settle(if (night) Mood.SLEEP else Mood.SIT)
            }
            else -> {}
        }
        if (heartT >= 0) {
            heartT += k
            if (heartT > 24) heartT = -1f
        }
        if (flames.isNotEmpty()) {
            val it = flames.iterator()
            while (it.hasNext()) {
                val f = it.next()
                f[0] += f[2] * k; f[1] += f[3] * k; f[4] -= k
                if (f[4] <= 0) it.remove()
            }
        }
        if (!moving() && heartT < 0 && flames.isEmpty()) stopTicking()
    }

    private fun moving() = mood == Mood.WALK || mood == Mood.JUMP || mood == Mood.HOP || mood == Mood.PLAY

    private fun sprite(): Array<String> = when (mood) {
        Mood.WALK -> if ((frame / 6).toInt() % 2 == 0) kind.moveA else kind.moveB
        Mood.JUMP -> if (kind.flies) (if ((frame / 3).toInt() % 2 == 0) kind.moveA else kind.moveB) else kind.moveB
        Mood.PLAY -> if ((playT / 5).toInt() % 2 == 0) kind.act else kind.sit
        Mood.SLEEP -> kind.sleep
        else -> kind.sit
    }

    /** How far off the ground it is right now. */
    private fun lift(): Float {
        val u = unit
        return when (mood) {
            Mood.HOP -> kotlin.math.sin(hopT / 10f * Math.PI).toFloat() * 6 * u
            Mood.JUMP -> {
                val t = jumpT / jumpN
                val room = (height - kind.moveA.size * u - u * 2).coerceAtLeast(u * 4)
                val peak = minOf(room, (if (kind.flies) 16 else 8) * u + kotlin.math.abs(jumpTo - jumpFrom) * 0.12f)
                kotlin.math.sin(t * Math.PI).toFloat() * peak
            }
            Mood.WALK -> if (kind.bounces) kotlin.math.abs(kotlin.math.sin(frame / 6f * Math.PI)).toFloat() * 3 * u
                else if (kind.flies) 6 * u + kotlin.math.sin(frame / 4f).toFloat() * u else 0f
            else -> 0f
        }
    }

    override fun onDraw(c: Canvas) {
        if (petX < 0) return
        val u = unit
        val map = sprite()
        val cols = map.maxOf { it.length }
        // Keep the body over the same spot whichever pose is showing.
        val left = petX + (petW() - cols * u) / 2
        val bottom = height - lift()
        // A soft shadow on the ground, smaller the higher it is.
        val shrink = (lift() / (u * 4)).coerceAtMost(cols / 3f)
        p.color = withAlpha(Pixel.SHADOW, 90)
        c.drawRect(left + (2 + shrink) * u, height - u, left + (cols - 2 - shrink) * u, height.toFloat(), p)
        Pets.draw(c, p, map, coat, left, bottom, u, facingRight)
        val top = bottom - map.size * u
        if (mood == Mood.SLEEP) {
            // Zzz, drifting up.
            p.color = withAlpha(Pixel.INK, 200)
            val zx = left + (if (facingRight) cols + 1 else -4) * u
            val zy = top - 3 * u
            for (i in 0..1) {
                val s = u * (1 + i)
                val ox = zx + i * 4 * u
                val oy = zy - i * 5 * u
                c.drawRect(ox, oy, ox + 3 * s, oy + s, p)
                c.drawRect(ox + s, oy + s, ox + 2 * s, oy + 2 * s, p)
                c.drawRect(ox, oy + 2 * s, ox + 3 * s, oy + 3 * s, p)
            }
        }
        if (heartT >= 0) {
            p.color = 0xFFE5484D.toInt()
            val hx = left + cols * u / 2 - 3.5f * u
            val hy = top - (4 + heartT / 3f) * u
            for ((r, line) in HEART.withIndex()) for ((col, ch) in line.withIndex()) if (ch == 'x')
                c.drawRect(hx + col * u, hy + r * u, hx + (col + 1) * u, hy + (r + 1) * u, p)
        }
        for (f in flames) {
            p.color = when {
                f[4] > 12 -> 0xFFFFF1C8.toInt()
                f[4] > 7 -> 0xFFFFD34D.toInt()
                f[4] > 3 -> 0xFFFF9F1C.toInt()
                else -> 0xFFE5484D.toInt()
            }
            val s = if (f[4] > 7) u * 1.5f else u
            c.drawRect(f[0], f[1], f[0] + s, f[1] + s, p)
        }
    }

    private fun onPet(x: Float, y: Float): Boolean {
        val pad = unit * 4
        val h = kind.sit.size * unit
        val bottom = height - lift()
        return x >= petX - pad && x <= petX + petW() + pad && y >= bottom - h - pad * 2 && y <= bottom + pad
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) return onPet(e.x, e.y)
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            if (mood == Mood.SLEEP) mood = Mood.SIT
            heartT = 0f
            if (mood != Mood.JUMP && mood != Mood.WALK) hop() else startTicking()
            onPat()
        }
        return true
    }

    companion object {
        const val TICK = 40L
        const val PLAY_TICKS = 32
        private val HEART = arrayOf(".xx.xx.", "xxxxxxx", "xxxxxxx", ".xxxxx.", "..xxx..", "...x...")
    }
}
