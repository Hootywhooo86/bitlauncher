package com.hootywhooo86.bitlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.OverScroller
import kotlin.math.abs

/** Where a child sits on the grid. */
class CellParams(var x: Int, var y: Int, var w: Int = 1, var h: Int = 1) : ViewGroup.LayoutParams(0, 0)

/** One home-screen page: a cols x rows grid. Children are placed by [CellParams]. */
class CellLayout(context: Context, var cols: Int, var rows: Int) : ViewGroup(context) {
    private val highlight = Paint().apply { style = Paint.Style.STROKE }
    private var hint: Rect? = null

    /** What's on this page and how it looked when it was made: the same again means it can stay. */
    var made = ""

    init {
        setWillNotDraw(false)
        clipChildren = false
    }

    fun cellWidth() = (width - paddingLeft - paddingRight) / cols.toFloat()
    fun cellHeight() = (height - paddingTop - paddingBottom) / rows.toFloat()

    /** The cell under a point in this view's coordinates. */
    fun cellAt(x: Float, y: Float): Pair<Int, Int> {
        val cx = ((x - paddingLeft) / cellWidth()).toInt().coerceIn(0, cols - 1)
        val cy = ((y - paddingTop) / cellHeight()).toInt().coerceIn(0, rows - 1)
        return cx to cy
    }

    /** Outline the cells a drop would land in, or clear with null. */
    fun showDropHint(x: Int, y: Int, w: Int, h: Int, color: Int) {
        val cw = cellWidth()
        val ch = cellHeight()
        hint = Rect(
            (paddingLeft + x * cw).toInt(), (paddingTop + y * ch).toInt(),
            (paddingLeft + (x + w) * cw).toInt(), (paddingTop + (y + h) * ch).toInt(),
        )
        highlight.color = color
        highlight.strokeWidth = Pixel.dp(context, 2f)
        invalidate()
    }

    fun clearDropHint() {
        if (hint != null) {
            hint = null
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight) / cols.toFloat()
        val ch = (h - paddingTop - paddingBottom) / rows.toFloat()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams as CellParams
            child.measure(
                MeasureSpec.makeMeasureSpec((cw * lp.w).toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((ch * lp.h).toInt(), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = cellWidth()
        val ch = cellHeight()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams as CellParams
            val left = (paddingLeft + lp.x * cw).toInt()
            val top = (paddingTop + lp.y * ch).toInt()
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        }
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        hint?.let {
            val inset = highlight.strokeWidth
            canvas.drawRect(it.left + inset, it.top + inset, it.right - inset, it.bottom - inset, highlight)
        }
    }

    override fun checkLayoutParams(p: LayoutParams?) = p is CellParams
    override fun generateDefaultLayoutParams(): LayoutParams = CellParams(0, 0)
}

/**
 * The home pages side by side. Swipe left and right between pages, up for the app drawer,
 * down for notifications; long-press empty space for the home menu.
 */
class Workspace(context: Context) : ViewGroup(context) {
    interface Listener {
        /** The finger is pulling the drawer up; [px] is how far, from where it started. */
        fun onDrawerDrag(px: Float)

        /** The finger let go of the drawer; [velocityY] is negative going up. */
        fun onDrawerRelease(px: Float, velocityY: Float)
        fun onSwipeDown()
        fun onEmptyLongPress(x: Float, y: Float)

        /** Swiping right from the first page pulls out the Today page: [px] so far, then the release. */
        fun onTodayDrag(px: Float)
        fun onTodayRelease(px: Float, velocityX: Float)

        /** Double tap on empty space. */
        fun onDoubleTap()

        /** Two fingers pinching inward: show all pages. */
        fun onPinchIn()

        /** If a widget stack is at (x, y), return how to flip it (+1 next, -1 previous). */
        fun stackAt(x: Float, y: Float): ((Int) -> Unit)?

        /** If the icon at (x, y) has a swipe-up action, return it: the swipe runs it instead of opening the drawer. */
        fun iconSwipeAt(x: Float, y: Float): (() -> Unit)?
        fun onPageChanged(page: Int)
    }

    var listener: Listener? = null
    var currentPage = 0
        private set

    private val scroller = OverScroller(context, android.view.animation.DecelerateInterpolator(1.6f))
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var pinch = 1f
    private var pinching = false
    private val scaler = android.view.ScaleGestureDetector(context, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
            pinch *= d.scaleFactor
            if (pinch < 0.8f && pinching) {
                pinching = false // once per pinch
                listener?.onPinchIn()
            }
            return true
        }
    })
    private var mode = 0 // 0 none, 1 pages, 2 vertical (drawer), 3 swipe up on an icon, 4 Today
    private var iconAction: (() -> Unit)? = null
    private var stackFlip: ((Int) -> Unit)? = null
    private var lastTapAt = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var moved = false
    private var longPressFired = false
    private val longPress = Runnable {
        longPressFired = true
        Haptics.press(this)
        listener?.onEmptyLongPress(downX + scrollX, downY)
    }

    val pageCount: Int get() = childCount

    /**
     * Pages on screen at once: 1 on a phone, 2 side by side on a wide screen (an unfolded
     * Pixel Fold), like the Pixel launcher. Swiping then moves a whole pair.
     */
    var panes = 1
        set(v) {
            if (field == v) return
            field = v
            currentPage = (currentPage / v) * v
            requestLayout()
        }

    /** The space between the two pages of a pair. */
    var gutter = 0

    /** Screens to swipe through: pairs of pages when there are two panes. */
    val screenCount: Int get() = (childCount + panes - 1) / panes

    /** Told the scroll position in screens (0 = first), for the scene's parallax. */
    var onScrolled: ((Float) -> Unit)? = null

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (width > 0) onScrolled?.invoke(l / width.toFloat())
        followCanvas()
        applyTransition()
    }

    /** How pages move between each other (see PageTransitions.ALL). */
    var transition = "slide"
        set(v) {
            val wasFree = field == PageTransitions.CANVAS
            field = v
            // Leaving the canvas: line back up on a page.
            if (wasFree && !free && width > 0) snapTo(currentPage, animate = false)
            applyTransition()
        }

    private val dissolveCols = 12
    private val dissolveRows = 20
    private val dissolveRank by lazy { PageTransitions.dissolveOrder(dissolveCols, dissolveRows) }
    private val clip = android.graphics.Path()

    /** Where page [i] sits against the screen: 0 on screen, -1 one screen left, +1 one right. */
    private fun offsetOf(i: Int): Float = if (width == 0) 0f else ((i / panes) * width - scrollX) / width.toFloat()

    /** Set each page's transform for the current scroll; at rest every page is plain. */
    private fun applyTransition() {
        val motion = Pixel.motion(context)
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val o = offsetOf(i)
            val near = abs(o) < 1f
            v.rotationY = 0f
            v.scaleX = 1f
            v.scaleY = 1f
            v.alpha = 1f
            v.translationX = 0f
            if (!motion || !near || o == 0f) continue
            val inScreen = v.left - (i / panes) * width // the page's x within its screen
            when (transition) {
                "cube" -> {
                    // Turn about the shared edge, like the faces of a box.
                    v.cameraDistance = width * 8f
                    v.pivotX = if (o < 0) (width - inScreen).toFloat() else (-inScreen).toFloat()
                    v.pivotY = v.height / 2f
                    v.rotationY = 90f * o
                }
                "stack" -> if (o < 0) {
                    // The page leaving stays put, shrinks and fades; the next one slides over it.
                    v.translationX = -o * width
                    val s = 1f - 0.15f * -o
                    v.scaleX = s
                    v.scaleY = s
                    v.alpha = 1f + o
                }
                "dissolve" -> v.translationX = -o * width // both pages stay put; dispatchDraw picks blocks
            }
        }
        invalidate()
    }

    override fun drawChild(canvas: android.graphics.Canvas, child: View, drawingTime: Long): Boolean {
        if (transition != "dissolve" || !Pixel.motion(context)) return super.drawChild(canvas, child, drawingTime)
        val i = indexOfChild(child)
        val o = offsetOf(i)
        if (o == 0f || abs(o) >= 1f) return super.drawChild(canvas, child, drawingTime)
        // How far the swipe has got from the left page to the right one, 0 to 1. The right page
        // shows the blocks whose turn has come, the left page the rest, so together they always
        // fill the screen exactly, whichever way you swipe.
        val p = if (o < 0) -o else 1f - o
        val cutoff = (p * dissolveCols * dissolveRows).toInt()
        val bw = width / dissolveCols.toFloat()
        val bh = height / dissolveRows.toFloat()
        val showRank: (Int) -> Boolean = if (o > 0) { r -> r < cutoff } else { r -> r >= cutoff }
        clip.reset()
        for (r in 0 until dissolveRows) for (c in 0 until dissolveCols) {
            if (showRank(dissolveRank[r * dissolveCols + c])) {
                val x = scrollX + c * bw
                clip.addRect(x, r * bh, x + bw + 0.5f, (r + 1) * bh + 0.5f, android.graphics.Path.Direction.CW)
            }
        }
        canvas.save()
        canvas.clipPath(clip)
        val drawn = super.drawChild(canvas, child, drawingTime)
        canvas.restore()
        return drawn
    }


    fun page(i: Int): CellLayout? = getChildAt(i) as? CellLayout

    /** Pages currently on screen. */
    fun visiblePages(): IntRange {
        if (!free || width == 0) return currentPage until minOf(currentPage + panes, childCount)
        // On the canvas the view can straddle two screens: every page any part of which shows.
        val first = (scrollX.coerceAtLeast(0) / width) * panes
        val last = ((scrollX + width - 1).coerceAtLeast(0) / width) * panes + panes
        return first.coerceAtMost(childCount) until minOf(last, childCount)
    }

    /** Canvas mode: no pages to snap to, just one surface that stays where you leave it. */
    val free: Boolean get() = transition == PageTransitions.CANVAS

    private fun maxScroll() = ((screenCount - 1) * width).coerceAtLeast(0)

    /** On the canvas, the page nearest the middle of the screen counts as the current one. */
    private fun followCanvas() {
        if (!free || width == 0 || childCount == 0) return
        val near = (((scrollX + width / 2) / width) * panes).coerceIn(0, ((screenCount - 1) * panes).coerceAtLeast(0))
        if (near != currentPage) {
            currentPage = near
            listener?.onPageChanged(near)
        }
    }

    private fun paneWidth() = (width - paddingLeft - paddingRight - gutter * (panes - 1)) / panes

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val pw = (w - paddingLeft - paddingRight - gutter * (panes - 1)) / panes
        val cw = MeasureSpec.makeMeasureSpec(pw, MeasureSpec.EXACTLY)
        val ch = MeasureSpec.makeMeasureSpec(h - paddingTop - paddingBottom, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(cw, ch)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val pw = paneWidth()
        for (i in 0 until childCount) {
            val left = (i / panes) * width + paddingLeft + (i % panes) * (pw + gutter)
            getChildAt(i).layout(left, paddingTop, left + pw, b - t - paddingBottom)
        }
        if (scroller.isFinished && !free) scrollTo((currentPage / panes) * width, 0)
        else if (scroller.isFinished && scrollX > maxScroll()) scrollTo(maxScroll(), 0)
    }

    fun snapTo(page: Int, animate: Boolean = true, velocityX: Float = 0f) {
        val target = ((page.coerceIn(0, (childCount - 1).coerceAtLeast(0))) / panes) * panes
        val changed = target != currentPage
        currentPage = target
        val screenX = (target / panes) * width
        if (animate && width > 0) {
            // A fast fling lands quickly; a slow drag glides the rest of the way.
            val dx = screenX - scrollX
            val duration = Ease.finishDuration(abs(dx).toFloat(), width.toFloat(), abs(velocityX))
            scroller.startScroll(scrollX, 0, dx, 0, duration.toInt())
            postInvalidateOnAnimation()
        } else {
            scroller.forceFinished(true)
            scrollTo(screenX, 0)
        }
        if (changed) listener?.onPageChanged(target)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, 0)
            postInvalidateOnAnimation()
        }
    }

    /** On the first page, a swipe to the right pulls out Today instead of bouncing. */
    private fun horizontalMode(right: Boolean): Int = if (right && currentPage == 0 && scrollX <= 0) 4 else 1

    /** Swiping up from an icon with an action runs it; otherwise vertical swipes are the drawer and the shade. */
    private fun verticalMode(up: Boolean): Int {
        // A swipe that starts on a widget stack flips the stack.
        stackFlip = listener?.stackAt(downX, downY)
        if (stackFlip != null) return 6
        iconAction = if (up) listener?.iconSwipeAt(downX, downY) else null
        return if (iconAction != null) 3 else 2
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        // A second finger means a pinch, whatever the first one was doing.
        if (e.pointerCount >= 2) {
            startPinch()
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                lastX = e.x
                mode = 0
                longPressFired = false
                if (!scroller.isFinished) {
                    mode = 1 // catch a page mid-scroll
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(e.x - downX)
                val dy = abs(e.y - downY)
                if (dx > slop && dx > dy) mode = horizontalMode(e.x > downX)
                else if (dy > slop && dy > dx) mode = verticalMode(e.y < downY)
                if (mode != 0) {
                    lastX = e.x
                    return true
                }
            }
        }
        return false
    }

    private fun startPinch() {
        if (mode == 5) return
        mode = 5
        pinch = 1f
        pinching = true
        removeCallbacks(longPress)
        if (!scroller.isFinished) snapTo(currentPage)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.pointerCount >= 2) startPinch()
        if (mode == 5) {
            scaler.onTouchEvent(e)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                mode = 0
                snapTo(currentPage)
            }
            return true
        }
        if (velocity == null) velocity = VelocityTracker.obtain()
        velocity?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                lastX = e.x
                longPressFired = false
                if (mode == 0) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                scroller.forceFinished(true)
                moved = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(e.x - downX)
                val dy = abs(e.y - downY)
                if (dx > slop || dy > slop) moved = true
                if (mode == 0) {
                    if (dx > slop && dx > dy) mode = horizontalMode(e.x > downX) else if (dy > slop && dy > dx) mode = verticalMode(e.y < downY)
                    if (mode != 0) removeCallbacks(longPress)
                }
                if (mode == 1) {
                    // Past the first or last page, resist: the page moves a third as far as the finger.
                    val maxX = ((screenCount - 1) * width).coerceAtLeast(0)
                    var delta = lastX - e.x
                    if (scrollX < 0 || scrollX > maxX) delta /= 3f
                    scrollTo((scrollX + delta).toInt().coerceIn(-width / 4, maxX + width / 4), 0)
                } else if (mode == 2 && e.y < downY) {
                    listener?.onDrawerDrag(downY - e.y)
                } else if (mode == 4) {
                    listener?.onTodayDrag((e.x - downX).coerceAtLeast(0f))
                }
                lastX = e.x
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                val v = velocity
                v?.computeCurrentVelocity(1000)
                val vx = v?.xVelocity ?: 0f
                val vy = v?.yVelocity ?: 0f
                if (mode == 1 && free) {
                    // Glide on with the fling and stop wherever it runs out; back inside the edges if pulled past them.
                    val maxX = maxScroll()
                    if (scrollX < 0 || scrollX > maxX) {
                        val to = scrollX.coerceIn(0, maxX)
                        scroller.startScroll(scrollX, 0, to - scrollX, 0, 260)
                    } else if (abs(vx) > minFling / 4) {
                        scroller.fling(scrollX, 0, -vx.toInt(), 0, 0, maxX, 0, 0, width / 8, 0)
                    }
                    postInvalidateOnAnimation()
                } else if (mode == 1) {
                    val page = when {
                        vx < -minFling -> currentPage + panes
                        vx > minFling -> currentPage - panes
                        else -> ((scrollX + width / 2) / width.coerceAtLeast(1)) * panes
                    }
                    snapTo(page, velocityX = vx)
                } else if (mode == 2) {
                    val dy = e.y - downY
                    if (dy < 0) listener?.onDrawerRelease(-dy, if (e.actionMasked == MotionEvent.ACTION_UP) vy else 0f)
                    else if (e.actionMasked == MotionEvent.ACTION_UP && (dy > slop * 3 || vy > minFling)) listener?.onSwipeDown()
                } else if (mode == 4) {
                    listener?.onTodayRelease((e.x - downX).coerceAtLeast(0f), if (e.actionMasked == MotionEvent.ACTION_UP) vx else 0f)
                } else if (mode == 6) {
                    val dy = e.y - downY
                    if (e.actionMasked == MotionEvent.ACTION_UP && (abs(dy) > slop * 2 || abs(vy) > minFling)) stackFlip?.invoke(if (dy < 0) 1 else -1)
                } else if (mode == 3) {
                    if (e.actionMasked == MotionEvent.ACTION_UP && (e.y - downY < -slop * 3 || vy < -minFling)) iconAction?.invoke()
                } else if (e.actionMasked == MotionEvent.ACTION_UP && !moved && !longPressFired) {
                    // A tap on empty space: two close together is a double tap.
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastTapAt < ViewConfiguration.getDoubleTapTimeout() &&
                        abs(e.x - lastTapX) < slop * 4 && abs(e.y - lastTapY) < slop * 4
                    ) {
                        lastTapAt = 0L
                        listener?.onDoubleTap()
                    } else {
                        lastTapAt = now
                        lastTapX = e.x
                        lastTapY = e.y
                    }
                }
                mode = 0
                v?.recycle()
                velocity = null
            }
        }
        return true
    }
}

/** The fixed row at the bottom. One slot per column, no labels. */
class DockView(context: Context) : ViewGroup(context) {
    var slots = 5
    val look = DockDrawable(context, "panel")

    /** Dock style (see DockStyles.ALL). */
    var style: String
        get() = look.style
        set(v) {
            look.style = v
            val (top, bottom) = DockDrawable.room(v)
            val side = Pixel.dpi(context, if (v == "cartridge") 12 else 6)
            setPadding(side, Pixel.dpi(context, top), side + Pixel.dpi(context, 2), Pixel.dpi(context, bottom))
            invalidate()
        }

    /** Lit in the accent while something is dragged over it. */
    var highlight: Boolean
        get() = look.highlight
        set(v) { look.highlight = v; invalidate() }

    init {
        background = look
        val p = Pixel.dpi(context, 6)
        setPadding(p, p, p + Pixel.dpi(context, 2), p + Pixel.dpi(context, 2))
    }

    fun slotAt(x: Float): Int =
        ((x - paddingLeft) / ((width - paddingLeft - paddingRight) / slots.toFloat())).toInt().coerceIn(0, slots - 1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val sw = (w - paddingLeft - paddingRight) / slots
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(sw, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h - paddingTop - paddingBottom, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val sw = (width - paddingLeft - paddingRight) / slots
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val slot = (child.layoutParams as CellParams).x
            val left = paddingLeft + slot * sw
            child.layout(left, paddingTop, left + sw, paddingTop + child.measuredHeight)
        }
    }

    override fun checkLayoutParams(p: LayoutParams?) = p is CellParams
    override fun generateDefaultLayoutParams(): LayoutParams = CellParams(0, 0)
}

/** Page dots: little squares, the current one in the accent. */
class PageDots(context: Context) : View(context) {
    var count = 1
        set(v) { field = v; invalidate() }
    var current = 0
        set(v) {
            if (v != field && Pixel.motion(context)) pop()
            field = v
            invalidate()
        }
    var accent = Pixel.ACCENTS[0]
    private val paint = Paint()
    private val size = Pixel.dp(context, 6f)
    private var grow = 0f

    /** The new page's dot swells a little and settles. */
    private fun pop() {
        android.animation.ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 260
            interpolator = Ease.move
            addUpdateListener { grow = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (count <= 1) return
        val gap = size
        val total = count * size + (count - 1) * gap
        var x = (width - total) / 2
        val y = (height - size) / 2
        for (i in 0 until count) {
            paint.color = if (i == current) accent else withAlpha(Pixel.WALL_INK, 110)
            val g = if (i == current) grow * size / 3f else 0f
            canvas.drawRect(x - g, y - g, x + size + g, y + size + g, paint)
            x += size + gap
        }
    }
}
