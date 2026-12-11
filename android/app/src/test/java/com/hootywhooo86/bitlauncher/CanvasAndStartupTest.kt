package com.hootywhooo86.bitlauncher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CanvasAndStartupTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private fun workspace(pages: Int = 3): Workspace {
        val ws = Workspace(ctx)
        repeat(pages) { ws.addView(CellLayout(ctx, 4, 5)) }
        ws.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        ws.layout(0, 0, 400, 800)
        return ws
    }

    private fun drag(ws: Workspace, fromX: Float, toX: Float, steps: Int = 10, ms: Long = 400) {
        val t0 = SystemClock.uptimeMillis()
        ws.onTouchEvent(MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, fromX, 400f, 0))
        for (i in 1..steps) {
            val x = fromX + (toX - fromX) * i / steps
            ws.onTouchEvent(MotionEvent.obtain(t0, t0 + ms * i / steps, MotionEvent.ACTION_MOVE, x, 400f, 0))
        }
        ws.onTouchEvent(MotionEvent.obtain(t0, t0 + ms + 200, MotionEvent.ACTION_UP, toX, 400f, 0))
    }

    @Test
    fun canvasStaysWhereYouLeaveIt() {
        assertTrue(PageTransitions.ALL.any { it.first == PageTransitions.CANVAS })
        val ws = workspace()
        ws.transition = PageTransitions.CANVAS
        assertTrue(ws.free)
        drag(ws, 300f, 150f, ms = 2000) // slow: no fling
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val x = ws.scrollX
        assertTrue("moved ($x)", x > 100)
        assertNotEquals("not snapped back to a page", 0, x % 400)
        // Half way between pages, both count as on screen (taps, widgets and drops find them).
        ws.scrollTo(500, 0)
        assertEquals(1, ws.currentPage)
        assertEquals(1 until 3, ws.visiblePages())
        // Pulled past the end, it eases back inside.
        ws.scrollTo(900, 0)
        drag(ws, 200f, 100f, ms = 2000)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        repeat(60) { ws.computeScroll() }
        assertTrue("inside (${ws.scrollX})", ws.scrollX <= 800)
        // Back to pages: lines up on one again.
        ws.scrollTo(500, 0)
        ws.transition = "slide"
        assertEquals(0, ws.scrollX % 400)
    }

    @Test
    fun pagesStillSnapWithoutCanvas() {
        val ws = workspace()
        drag(ws, 300f, 150f, ms = 2000)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        repeat(200) { ws.computeScroll() }
        assertEquals(0, ws.scrollX % 400)
    }

    @Test
    fun everyStartupAnimationPlaysOnceAndGetsOutOfTheWay() {
        assertEquals(5, Startup.ALL.size)
        for ((style, _, _) in Startup.ALL) {
            val parent = FrameLayout(ctx)
            var done = false
            val v = Startup.play(parent, style, Pixel.ACCENTS[0]) { done = true }
            assertTrue(style, v != null && v.parent == parent)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Startup.duration(style).toLong() + 500))
            assertTrue("$style finished", done)
            assertEquals("$style removed itself", 0, parent.childCount)
        }
        // Off: nothing at all.
        val parent = FrameLayout(ctx)
        assertNull(Startup.play(parent, Startup.OFF, 0))
        assertEquals(0, parent.childCount)
        assertEquals("boot", Prefs(ctx).startupAnim)
    }

    @Test
    fun startupFramesCoverThenRevealHome() {
        val w = 1080
        val h = 2340
        for ((style, _, _) in Startup.ALL) {
            val v = StartupView(ctx, style, Pixel.ACCENTS[0])
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            val dir = System.getenv("SHOT_DIR")?.let { File(it, "startup/$style").apply { mkdirs() } }
            var frame = 0
            var t = 0f
            var coveredEarly = false
            var clearAtEnd = false
            while (t <= Startup.duration(style)) {
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                b.eraseColor(android.graphics.Color.rgb(40, 120, 90)) // stands in for home
                v.t = t
                v.draw(Canvas(b))
                val home = b.getPixel(w / 4, h / 4) == android.graphics.Color.rgb(40, 120, 90)
                if (t < 60f && !home) coveredEarly = true
                dir?.let { d -> File(d, "f%03d.png".format(frame)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                frame++
                t += 40f
            }
            val end = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            end.eraseColor(android.graphics.Color.rgb(40, 120, 90))
            v.t = Startup.duration(style)
            v.draw(Canvas(end))
            clearAtEnd = end.getPixel(w / 4, h / 4) == android.graphics.Color.rgb(40, 120, 90)
            assertTrue("$style hides home at first", coveredEarly)
            assertTrue("$style shows home at the end", clearAtEnd)
        }
    }
}
