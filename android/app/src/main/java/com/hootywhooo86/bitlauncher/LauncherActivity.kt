package com.hootywhooo86.bitlauncher

import android.app.Activity
import android.app.ActivityOptions
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.MediaStore
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.ceil

class LauncherActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var store: LayoutStore
    /** Which layout is showing: Shift.HOME or Shift.WORK. */
    private var mode = Shift.HOME
    private var layoutLoadedAt = System.currentTimeMillis()
    private lateinit var icons: IconCache
    private lateinit var usage: Usage
    private lateinit var scene: SceneView
    private lateinit var today: TodayView
    private lateinit var media: MediaSource
    private val account by lazy { FamilyAccount(this) }
    private var familyEvents: List<FamilyEvent>? = null
    private var familyFetchedAt = 0L
    private var familyProblem: String? = null
    private var lastWeather: WeatherNow? = null
    private val todayWidgetViews = HashMap<Int, PixelWidgetView>()
    private var widgetForToday = false
    /** "Stack another widget": the widget spot the next picked widget joins. */
    private var widgetForStack: WidgetItem? = null
    private lateinit var weather: WeatherClient
    private lateinit var apps: AppList
    private lateinit var layout: HomeLayout

    private lateinit var root: FrameLayout
    private lateinit var workspace: Workspace
    private lateinit var dots: PageDots
    private lateinit var dock: DockView
    private lateinit var removeBar: TextView
    private lateinit var drawer: DrawerView
    private lateinit var tabletopView: TabletopView
    private lateinit var hinge: HingeWatcher
    private lateinit var folderView: FolderView
    private lateinit var emptyHint: TextView
    private lateinit var menu: PixelMenu
    private lateinit var header: android.widget.LinearLayout
    private lateinit var clock: PixelClockView
    private lateinit var dateLabel: TextView
    private val onNotifications = { refreshDots() }
    private lateinit var notePanel: NotificationPanel
    private lateinit var homeSearch: HomeSearchBar
    private lateinit var popupLayer: FrameLayout
    private val onArrival: (Note) -> Unit = { showPopup(it); if (::pet.isInitialized) petSees(it) }

    // The fun layer: pet, sounds, trophies, cheat codes, attract mode, the morning brief.
    private lateinit var pet: PetView
    private lateinit var ambience: Ambience
    private lateinit var trophyLayer: FrameLayout
    private lateinit var attractLabel: TextView
    private var tts: android.speech.tts.TextToSpeech? = null
    private var lastTouch = 0L
    private var attracting = false
    private var swallowing = false
    private var charging = false
    private var lowHpSaid = false
    private var cheat = ""
    private var lastCheatInput = 0L
    private var padActive = false
    private var padHeld = false
    private var padX = 0f
    private var padY = 0f

    private lateinit var widgetHost: PixelWidgetHost
    private lateinit var widgetManager: AppWidgetManager
    private val widgetViews = HashMap<Int, PixelWidgetView>()
    private var pendingWidget: AppWidgetProviderInfo? = null
    private var pendingWidgetId = -1

    private var openFolder: FolderItem? = null
    private var appliedTheme = ""
    private var appliedPack = ""
    private var editingIconFor: AppKey? = null
    private var appliedPrefs = -1
    private var firstRun = false
    private var insetTop = 0
    private var insetBottom = 0

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Pixel.load(this)
        prefs = Prefs(this)
        prefs.firstSeen // the first run is remembered from now on
        prefs.moveToGoogleLockOnce()
        IconStyles.current = prefs.iconStyle
        IconStyles.accent = prefs.accent
        IconStyles.tile = prefs.iconTile
        appliedTheme = themeSignature()
        appliedPack = prefs.iconPack
        icons = IconCache(this)
        usage = Usage(this)
        weather = WeatherClient(this)
        firstRun = LayoutStore(this, Shift.HOME).isFirstRun()
        mode = Shift.current(prefs)
        store = storeFor(mode)
        layout = loadLayout(mode)
        widgetManager = AppWidgetManager.getInstance(this)
        widgetHost = PixelWidgetHost(this)
        menu = PixelMenu(this, prefs.accent)

        edgeToEdge()
        buildViews()
        appliedPrefs = prefs.version

        apps = AppList(this, icons) { onAppsChanged() }
        apps.onRemoved = { ids ->
            // Uninstalled apps go, and so do shortcuts they had pinned.
            layout.removeApps { it.id() in ids || (PinnedShortcuts.isShortcut(it) && !apps.exists(it)) }
            save()
            if (seen) rebuild() else stale = true
        }
        rebuild()
        apps.start()
        Thread {
            CrashNotes.collectFromAndroid(this)
            root.post { if (Popups.homeShowing) showNotice() }
        }.start()
        Trophies.onUnlock = { t -> root.post { if (Popups.homeShowing) showTrophy(t) } }
    }

    override fun onStart() {
        super.onStart()
        seen = true
        // Apps came, went or updated while you were in another one: draw that now.
        if (stale) rebuild()
        try {
            widgetHost.startListening()
        } catch (e: Exception) {
            // Can fail while the phone is still unlocking; widgets catch up on the next start.
        }
        NotificationHub.listen(onNotifications)
        refreshDots()
        updateDate()
    }

    /** Home is on screen (at least partly). Off it, redrawing waits: you may be typing in another app. */
    private var seen = false
    private var stale = false

    override fun onStop() {
        super.onStop()
        seen = false
        autoBackup()
        // Leaving home ends the chance to undo; removed widgets are deleted for real now.
        if (::undoBar.isInitialized) dismissUndo()
        try {
            widgetHost.stopListening()
        } catch (e: Exception) {
        }
        NotificationHub.unlisten(onNotifications)
    }

    override fun onResume() {
        super.onResume()
        if (prefs.version != appliedPrefs) applyPrefs()
        if (prefs.layoutChanged > layoutLoadedAt) {
            // Something was pinned while we were away: pick up the saved layout.
            layoutLoadedAt = System.currentTimeMillis()
            layout = store.load(prefs.grid)
            rebuild()
        }
        Shift.current(prefs).let { if (it != mode) switchMode(it) }
        loadEvents()
        applyScene()
        refreshWeather()
        Popups.homeShowing = true
        hinge.start()
        taskbarHidden = null
        applyTaskbar()
        NotificationHub.onArrival(onArrival)
        lastTouch = android.os.SystemClock.uptimeMillis()
        registerReceiver(batteryWatch, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { onBattery(it) }
        Trophies.cameHome(this)
        Sounds.warm(this)
        updateFun()
        root.removeCallbacks(attractCheck)
        root.postDelayed(attractCheck, 15_000)
        Updates.check(this) { if (Popups.homeShowing) showNotice() }
        root.post { showNotice() } // once the dock has its height
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyTaskbar()
    }

    /** Whether home last asked Android to tuck the taskbar away (null: not asked yet). */
    private var taskbarHidden: Boolean? = null

    /**
     * Unfolded, the Pixel's taskbar pops up on any home screen that isn't Google's, and nothing
     * tells it to go away when an app opens, so it can sit over the app. Home asks Android to
     * keep it tucked away instead: it stays hidden on home and doesn't come along into apps.
     * A swipe up from the bottom edge still brings it (and the gesture bar) back. Folded, or
     * with the setting off, Android's bars are left alone.
     */
    internal fun wantsTaskbarHidden(): Boolean =
        prefs.hideTaskbar && resources.configuration.screenWidthDp >= 600

    /** On the big inner screen of a foldable (or a tablet), whichever way it's held. */
    internal fun innerScreen(): Boolean = resources.configuration.smallestScreenWidthDp >= 600

    /** The dock's extra slots show on the inner screen, if they're on. */
    internal fun bigDock(): Boolean = prefs.bigDockUnfolded && innerScreen()

    /** Whether home is using the inner screen's own layout right now. */
    private var usingInner = false

    /** The layout file for [mode] on the screen we're on now. */
    private fun storeFor(mode: String): LayoutStore {
        usingInner = prefs.innerLayout && innerScreen()
        return LayoutStore(this, mode, usingInner)
    }

    /**
     * Load the layout for [mode] on this screen. The first time the inner screen has its own,
     * it starts as a copy of the outer one (without widgets: each layout owns its own).
     */
    private fun loadLayout(mode: String): HomeLayout {
        if (usingInner && store.isFirstRun()) {
            val outer = LayoutStore(this, mode).let { if (it.isFirstRun() && mode == Shift.WORK) workFromHome() else it.load(prefs.grid) }
            val copy = HomeLayout.fromJson(org.json.JSONObject(outer.toJson().toString()))
            copy.pages.forEach { page -> page.removeAll { it is WidgetItem } }
            store.save(copy)
            return copy
        }
        return if (store.isFirstRun() && mode == Shift.WORK) workFromHome() else store.load(prefs.grid)
    }

    /** Folding or unfolding swaps to the other screen's layout, if they're kept apart. */
    private fun followScreen() {
        if ((prefs.innerLayout && innerScreen()) == usingInner) return
        if (::undoBar.isInitialized) dismissUndo()
        save()
        store = storeFor(mode)
        layout = loadLayout(mode)
    }

    private fun applyTaskbar() {
        if (Build.VERSION.SDK_INT < 30) return
        val hide = wantsTaskbarHidden()
        if (taskbarHidden == hide) return
        val c = window.insetsController ?: return
        taskbarHidden = hide
        if (hide) {
            c.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsets.Type.navigationBars())
        } else {
            c.show(WindowInsets.Type.navigationBars())
        }
    }

    override fun onPause() {
        super.onPause()
        hinge.stop()
        Popups.homeShowing = false
        NotificationHub.offArrival(onArrival)
        menu.dismiss()
        try { unregisterReceiver(batteryWatch) } catch (e: Exception) {}
        root.removeCallbacks(attractCheck)
        if (attracting) stopAttract()
        ambience.stop()
        tts?.stop()
    }

    /** Folding or unfolding (or rotating) re-lays out home in place; nothing is reloaded. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        menu.dismiss()
        if (themeSignature() != appliedTheme) {
            // Day turned to night (or back) and the theme follows it: start fresh in the new colours.
            Pixel.load(this)
            recreate()
            return
        }
        followScreen()
        positionChrome()
        rebuild()
        showTabletop()
    }

    /**
     * Two pages side by side when the screen is wide and not tall, like an unfolded Pixel Fold.
     * A phone, or a tablet held upright, gets one.
     */
    private fun panesFor(c: android.content.res.Configuration): Int =
        if (c.screenWidthDp >= 600 && c.screenWidthDp >= c.screenHeightDp * 0.9f) 2 else 1

    override fun onDestroy() {
        super.onDestroy()
        apps.stop()
        tts?.shutdown()
        Trophies.onUnlock = null
    }

    /** The Home button. Close whatever is open; if nothing was, go to the first page. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val alreadyHome = hasWindowFocus()
        val closedSomething = closeOverlays()
        stopPicking()
        if (alreadyHome && !closedSomething) workspace.snapTo(0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Back on the home screen closes things, and never leaves.
        if (!closeOverlays()) stopPicking()
    }

    private fun closeOverlays(): Boolean {
        var closed = false
        if (notePanel.isOpen) {
            notePanel.close()
            closed = true
        }
        if (menu.isShowing) {
            menu.dismiss()
            closed = true
        }
        if (openFolder != null) {
            closeFolder()
            closed = true
        }
        if (drawer.visibility == View.VISIBLE) {
            closeDrawer()
            closed = true
        }
        if (today.visibility == View.VISIBLE) {
            settleToday(0f, 0f)
            closed = true
        }
        if (::pageOverview.isInitialized && pageOverview.visibility == View.VISIBLE) {
            closePages()
            closed = true
        }
        if (resizing != null) {
            endResize()
            closed = true
        }
        return closed
    }

    // ---------------------------------------------------------------- views

    private fun edgeToEdge() {
        if (Build.VERSION.SDK_INT >= 30) {
            // Android 15 does this by itself; older versions need asking.
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        }
    }

    private fun buildViews() {
        root = FrameLayout(this)
        // The pixel scene sits behind everything; with "phone wallpaper" it's simply hidden.
        scene = SceneView(this)
        root.addView(scene, FrameLayout.LayoutParams(-1, -1))
        workspace = Workspace(this)
        workspace.onScrolled = { scene.setScroll(it) }
        workspace.panes = panesFor(resources.configuration)
        workspace.listener = object : Workspace.Listener {
            override fun onDrawerDrag(px: Float) = dragDrawer(px)
            override fun onDrawerRelease(px: Float, velocityY: Float) = releaseDrawer(velocityY)
            override fun onSwipeDown() = gesture(prefs.gestureDown)
            override fun onEmptyLongPress(x: Float, y: Float) = showHomeMenu(x - workspace.scrollX, y)
            override fun onPageChanged(page: Int) {
                dots.current = page / workspace.panes
                Sounds.play(this@LauncherActivity, "sfx_page", volume = 0.35f)
                Haptics.buzz(this@LauncherActivity, Haptics.Moment.PAGE)
            }

            override fun onTodayDrag(px: Float) = dragToday(px)
            override fun onTodayRelease(px: Float, velocityX: Float) = releaseToday(px, velocityX)
            override fun onDoubleTap() = gesture(prefs.gestureDouble)
            override fun onPinchIn() = gesture(prefs.gesturePinch)
            override fun stackAt(x: Float, y: Float) = stackFlipAt(x, y)
            override fun iconSwipeAt(x: Float, y: Float) = swipeActionAt(x, y)
        }
        root.addView(workspace, FrameLayout.LayoutParams(-1, -1))

        // The pixel clock and date above the grid. Tap for the phone's alarms.
        header = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        clock = PixelClockView(this, blink = false)
        clock.onTick = {
            if (::dateLabel.isInitialized) updateDate()
            if (Popups.homeShowing) {
                if (prefs.clockFont == "flap") Sounds.play(this, "sfx_flap", volume = 0.4f)
                minuteFun()
            }
        }
        clock.setOnLongClickListener { brief(); true }
        clock.setOnClickListener {
            try {
                startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
            } catch (e: Exception) {
                Pixel.say(this, "No clock app found to show alarms.")
            }
        }
        header.addView(clock, android.widget.LinearLayout.LayoutParams(0, -2))
        clock.digitColor = Pixel.WALL_INK
        dateLabel = Pixel.label(this, "", 10f, Pixel.WALL_INK).apply {
            gravity = Gravity.CENTER
            setShadowLayer(0.01f, Pixel.dp(context, 1f), Pixel.dp(context, 1f), Pixel.SHADOW)
            setPadding(0, Pixel.dpi(context, 6), 0, 0)
        }
        header.addView(dateLabel, android.widget.LinearLayout.LayoutParams(-1, -2))
        root.addView(header, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        emptyHint = Pixel.label(this, "SWIPE UP FOR ALL APPS\n\nHOLD AN APP TO PLACE IT HERE", 11f, Pixel.WALL_INK).apply {
            gravity = Gravity.CENTER
            setShadowLayer(0.01f, Pixel.dp(context, 1f), Pixel.dp(context, 1f), Pixel.SHADOW)
            visibility = View.GONE
        }
        root.addView(emptyHint, FrameLayout.LayoutParams(-1, -1))

        dots = PageDots(this)
        root.addView(dots, FrameLayout.LayoutParams(-1, Pixel.dpi(this, 20), Gravity.BOTTOM))

        dock = DockView(this)
        root.addView(dock, FrameLayout.LayoutParams(-1, 0, Gravity.BOTTOM))
        // The pet walks along the top of the dock; the drawer, Today and folders cover it.
        pet = PetView(this)
        pet.onPat = {
            Sounds.play(this, pet.kind.sound, volume = 0.6f)
            if (Trophies.count(this, "pats") >= 10) Trophies.earn(this, "pet")
        }
        pet.apps = { dockApps().map { v -> dock.x + v.x + v.width / 2f - pet.x } }
        pet.onPlay = { i -> dockApps().getOrNull(i)?.let { petPlays(it) } }
        // Tall enough over the dock for it to jump from app to app.
        root.addView(pet, FrameLayout.LayoutParams(-1, Pixel.dpi(this, PET_STRIP_DP), Gravity.BOTTOM))
        ambience = Ambience(this)
        scene.onEvent = { e -> sceneEvent(e) }
        scene.surpriseDay = { prefs.surpriseDay }
        scene.surpriseShown = { prefs.surpriseDay = it }
        // The Bitter Searcher bar belongs to home: Today, the drawer and folders cover it.
        homeSearch = HomeSearchBar(this)
        root.addView(homeSearch, FrameLayout.LayoutParams(-1, Pixel.dpi(this, 48), Gravity.BOTTOM))

        removeBar = Pixel.label(this, "DROP HERE TO REMOVE", 11f).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(removeBar, FrameLayout.LayoutParams(-1, Pixel.dpi(this, 56), Gravity.TOP))

        homeBar = HomeBar(this)
        root.addView(homeBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        drawer = DrawerView(this) { view, entry -> bindIcon(view, entry.key, Source.DRAWER) }
        drawer.visibility = View.GONE
        drawer.onOpenFirst = { launch(it.key, null) }
        drawer.answersFor = { q, matches -> searchAnswers(q, matches) }
        bitter.onMore = { if (::drawer.isInitialized) drawer.requery() }
        drawer.categoryOf = { AppCategories.of(this, it.key.pkg) }
        drawer.openedCount = { usage.count(it.key) }
        drawer.isNew = { isNewApp(it.key) }
        drawer.recentFor = {
            val hidden = prefs.hidden
            usage.recent().mapNotNull { apps.find(it) }.filter { it.key.id() !in hidden }
        }
        // Swiping down at the top of the list pulls the drawer down with the finger.
        drawer.onPullDown = { px -> drawerAnim?.cancel(); setDrawerProgress(1f - px / drawerTravel()) }
        drawer.onPullRelease = { px, vy ->
            val close = vy > flingSpeed || (vy > -flingSpeed && px > drawerTravel() * 0.25f)
            if (close) drawer.hideKeyboard()
            settleDrawer(if (close) 0f else 1f, kotlin.math.abs(vy))
        }
        root.addView(drawer, FrameLayout.LayoutParams(-1, -1))

        tabletopView = TabletopView(this)
        tabletopView.visibility = View.GONE
        tabletopView.clock.setOnClickListener {
            try {
                startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
            } catch (e: Exception) {
                Pixel.say(this, "No clock app found to show alarms.")
            }
        }
        root.addView(tabletopView, FrameLayout.LayoutParams(-1, -1))
        hinge = HingeWatcher(this) { angle -> onHinge(angle) }

        today = TodayView(this)
        today.visibility = View.GONE
        today.onPull = { px -> todayAnim?.cancel(); setTodayProgress(1f - px / todayWidth()) }
        today.onRelease = { px, vx ->
            val close = vx < -flingSpeed || (vx < flingSpeed && px > todayWidth() * 0.3f)
            settleToday(if (close) 0f else 1f, kotlin.math.abs(vx))
        }
        root.addView(today, FrameLayout.LayoutParams(-1, -1, Gravity.START))
        media = MediaSource(this) { if (today.visibility == View.VISIBLE) renderToday() }

        folderView = FolderView(this)
        folderView.visibility = View.GONE
        folderView.onClose = { closeFolder() }
        root.addView(folderView, FrameLayout.LayoutParams(-1, -1))

        notePanel = NotificationPanel(this, icons) { openPhoneShade() }
        root.addView(notePanel, FrameLayout.LayoutParams(-1, -1))
        popupLayer = FrameLayout(this)
        root.addView(popupLayer, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                insetTop = bars.top
                insetBottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                insetTop = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                insetBottom = insets.systemWindowInsetBottom
            }
            if (positionChrome() && ::apps.isInitialized) rebuild()
            notePanel.setInsets(insetTop, insetBottom)
            popupLayer.setPadding(Pixel.dpi(this, 10), insetTop + Pixel.dpi(this, 6), Pixel.dpi(this, 10), 0)
            insets
        }
        buildUndoBar()
        root.setOnDragListener { _, e -> onDrag(e) }
        setContentView(root)
        if (!Startup.played) {
            Startup.played = true
            Startup.play(root, prefs.startupAnim, prefs.accent)
        }
    }

    /**
     * Size the dock and pad the pages around the system bars.
     * True if the number of pages side by side changed, so home needs a rebuild.
     */
    private fun positionChrome(): Boolean {
        applyTaskbar()
        dock.style = prefs.dockStyle
        dock.look.accent = prefs.accent
        workspace.transition = prefs.pageTransition
        val gap = Pixel.dpi(this, 8)
        val screenW = resources.displayMetrics.widthPixels
        val panes = panesFor(resources.configuration)
        val panesChanged = panes != workspace.panes
        workspace.panes = panes
        workspace.gutter = if (workspace.panes > 1) Pixel.dpi(this, 32) else 0
        // One page's width: everything on home is sized to this, so an unfolded phone looks
        // like two phones side by side, not one phone stretched.
        val paneW = (screenW - gap * 2 - workspace.gutter * (workspace.panes - 1)) / workspace.panes

        // The cartridge dock needs room for its ridges and contacts around the icons.
        val dockHeight = Pixel.dpi(this, prefs.iconDp() + 28 + (DockDrawable.room(prefs.dockStyle).let { it.first + it.second } - 14))
        val dockSlotW = Pixel.dpi(this, prefs.iconDp() + 64)
        // The Bitter Searcher bar, if on, sits under the dock and lifts everything above it.
        val barH = if (prefs.homeSearchBar) Pixel.dpi(this, 48) else 0
        val lift = if (barH > 0) barH + gap else 0
        homeSearch.visibility = if (barH > 0) View.VISIBLE else View.GONE
        homeSearch.accent = prefs.accent
        (homeSearch.layoutParams as FrameLayout.LayoutParams).apply {
            height = barH.coerceAtLeast(1)
            width = minOf(screenW - gap * 2, Pixel.dpi(this@LauncherActivity, 560))
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setMargins(gap, 0, gap, insetBottom + gap)
        }
        homeSearch.requestLayout()
        (dock.layoutParams as FrameLayout.LayoutParams).apply {
            height = dockHeight
            // Centred, and no wider than its icons need.
            width = minOf(screenW - gap * 2, layout.dockShown(bigDock()) * dockSlotW)
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setMargins(gap, 0, gap, insetBottom + gap + lift)
        }
        (dots.layoutParams as FrameLayout.LayoutParams).bottomMargin = insetBottom + gap + dockHeight + lift
        (pet.layoutParams as FrameLayout.LayoutParams).apply {
            width = minOf(screenW - gap * 2, layout.dockShown(bigDock()) * dockSlotW)
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            // Sitting on the dock's top edge.
            bottomMargin = insetBottom + gap + lift + dockHeight - Pixel.dpi(this@LauncherActivity, 4 + DockDrawable.room(prefs.dockStyle).first)
        }
        pet.requestLayout()
        (removeBar.layoutParams as FrameLayout.LayoutParams).topMargin = insetTop

        // Clock: 55% of a page's width, so each block is a whole number of pixels.
        val clockWidth = (paneW * 0.55f).toInt()
        val block = clockWidth / (PixelGlyphs.CLOCK_W + 1)
        (clock.layoutParams as android.widget.LinearLayout.LayoutParams).width = block * (PixelGlyphs.CLOCK_W + 1)
        (header.layoutParams as FrameLayout.LayoutParams).topMargin = insetTop + gap * 2
        header.visibility = if (prefs.homeClock) View.VISIBLE else View.GONE
        clock.accent = prefs.accent
        clock.font = prefs.clockFont
        val headerHeight = if (prefs.homeClock) block * (PixelGlyphs.H + 1) + Pixel.dpi(this, 30) + gap * 2 else 0

        workspace.setPadding(gap, insetTop + gap + headerHeight, gap, insetBottom + gap * 2 + dockHeight + lift + Pixel.dpi(this, 20))
        header.requestLayout()
        // A wide screen gets more drawer columns rather than bigger gaps.
        drawer.twoPane = prefs.twoPaneDrawer && workspace.panes > 1
        val drawerW = screenW - if (drawer.twoPane) Pixel.dpi(this, SIDE_DP) else 0
        val drawerCols = maxOf(layout.cols(), drawerW / Pixel.dpi(this, prefs.iconDp() + 56))
        drawer.setColumns(if (workspace.panes > 1) drawerCols else layout.cols())
        tabletopView.setPadding(0, insetTop, 0, insetBottom)
        // Today covers the whole screen on a phone, the left page on an unfolded Fold.
        (today.layoutParams as FrameLayout.LayoutParams).width = if (workspace.panes > 1) paneW + gap * 2 else -1
        today.setInsets(insetTop, insetBottom)
        drawer.setPadding(0, insetTop, 0, 0)
        drawer.setBottomInset(insetBottom)
        folderView.setPadding(0, insetTop, 0, insetBottom)
        dock.requestLayout()
        dots.requestLayout()
        removeBar.requestLayout()
        return panesChanged
    }

    private fun applyPrefs() {
        appliedPrefs = prefs.version
        if (themeSignature() != appliedTheme) {
            // Every panel is coloured when it's made: simplest and surest to start fresh.
            Pixel.load(this)
            recreate()
            return
        }
        if (prefs.iconPack != appliedPack) {
            appliedPack = prefs.iconPack
            apps.reload()
        }
        refreshDots()
        IconStyles.current = prefs.iconStyle
        IconStyles.accent = prefs.accent
        IconStyles.tile = prefs.iconTile
        redrawIcons(drawer)
        apps.warm()
        menu = PixelMenu(this, prefs.accent)
        followScreen()
        if (layout.grid != prefs.grid) {
            layout.resize(prefs.grid)
            save()
        }
        positionChrome()
        rebuild()
    }

    /** The theme and its colours: a custom theme's colours changing counts as a new theme. */
    private fun themeSignature(): String = Pixel.themeFor(prefs, Pixel.themeKey(this, prefs)).let { "${it.key}|${it.bg}|${it.panel}|${it.ink}|${it.muted}|${prefs.pixelDetail}" }

    /** The app opened most recently from home, for the "app you used last" animation. */
    private var lastUsed: AppKey? = null

    private fun wiggleFor(key: AppKey): Int = when (prefs.iconMotion) {
        "all" -> 2
        "last" -> if (key == (lastUsed ?: usage.recent().firstOrNull().also { lastUsed = it })) 1 else 0
        else -> 0
    }

    /** After a launch, the hop moves to the app just used. */
    private fun updateWiggles(v: View) {
        if (v is AppIconView) (v.tagItem as? AppKey)?.let { v.wiggle = wiggleFor(it); if (v.isNew) v.isNew = isNewApp(it) }
        if (v is ViewGroup) for (i in 0 until v.childCount) updateWiggles(v.getChildAt(i))
    }

    /** Icons drawn somewhere home doesn't rebuild (the drawer) pick up a new look. */
    private fun redrawIcons(v: View) {
        if (v is AppIconView) v.invalidate()
        if (v is ViewGroup) for (i in 0 until v.childCount) redrawIcons(v.getChildAt(i))
    }

    // ---------------------------------------------------------------- drawing the home screen

    private var iconEdits = 0
    private var dockMade = ""

    /** Everything beyond the items themselves that changes how a page looks. */
    private fun lookNow(): String {
        val m = resources.displayMetrics
        return "${prefs.version}|${apps.revision}|$iconEdits|${layout.cols()}x${layout.rows()}|${m.density}|${resources.configuration.fontScale}"
    }

    /** The very same items, unchanged. */
    private fun mark(items: List<Item?>) = items.joinToString(";") { if (it == null) "-" else "${System.identityHashCode(it)}${it.toJson()}" }

    /**
     * Bring the pages and the dock in line with [layout]. A page that's just as it was is kept,
     * so recolouring a folder or dropping an icon only redraws where it happened.
     */
    private fun rebuild() {
        stale = false
        val accent = prefs.accent
        val keepPage = workspace.currentPage
        val look = lookNow()
        val before = (0 until workspace.pageCount).mapNotNull { workspace.page(it) }
        val reusable = before.groupBy { it.made }.mapValues { it.value.toMutableList() }
        val pages = mutableListOf<CellLayout>()
        val liveWidgets = HashSet<Int>()
        layout.pages.forEachIndexed { pageIndex, items ->
            items.forEach { w -> if (w is WidgetItem) w.all().forEach { liveWidgets.add(it.first) } }
            val made = "$look|$pageIndex|${pageIndex in layout.unlabelledPages}|${mark(items)}"
            reusable[made]?.removeFirstOrNull()?.let {
                pages += it
                return@forEachIndexed
            }
            val page = CellLayout(this, layout.cols(), layout.rows())
            page.made = made
            for (item in items) {
                val view: View = when (item) {
                    is AppItem -> AppIconView(this).also { bindIcon(it, item.app, Source.HOME, item, pageIndex = pageIndex) }
                    is FolderItem -> AppIconView(this).also { bindFolder(it, item, pageIndex) }
                    is WidgetItem -> {
                        if (item.isStack) stackView(item) else widgetView(item)
                    }
                }
                (view.parent as? ViewGroup)?.removeView(view)
                page.addView(view, CellParams(item.x, item.y, item.spanX, item.spanY))
            }
            pages += page
        }
        // Two panes: a lone last page gets an empty partner, ready to drop things on.
        while (pages.size % workspace.panes != 0) {
            val spare = "$look|spare"
            pages += reusable[spare]?.removeFirstOrNull() ?: CellLayout(this, layout.cols(), layout.rows()).apply { made = spare }
        }
        if (pages != before) {
            workspace.removeAllViews()
            pages.forEach { workspace.addView(it) }
        }
        // Forget views for widgets that are gone.
        widgetViews.keys.retainAll(liveWidgets)
        workspace.snapTo(keepPage.coerceAtMost(workspace.pageCount - 1), animate = false)

        val slots = layout.dockShown(bigDock())
        val dockItems = layout.allDock().take(slots)
        val dockMark = "$look|$slots|${mark(dockItems)}"
        if (dockMark != dockMade) {
            dock.removeAllViews()
            dock.slots = slots
        }
        if (dockMark != dockMade) dockItems.forEachIndexed { slot, item ->
            val view = AppIconView(this)
            when (item) {
                is AppItem -> bindIcon(view, item.app, Source.DOCK, item, dockIndex = slot)
                is FolderItem -> bindFolder(view, item, -1, Source.DOCK, slot)
                else -> return@forEachIndexed
            }
            view.showLabel = false
            dock.addView(view, CellParams(slot, 0))
        }

        dockMade = dockMark

        dots.accent = accent
        dots.count = workspace.screenCount
        dots.current = workspace.currentPage / workspace.panes
        drawer.setAccent(accent)
        // Closed, the drawer takes the current list as it opens.
        if (drawer.visibility == View.VISIBLE) drawer.setApps(visibleApps())
        folderView.setAccent(accent)
        emptyHint.visibility = if (layout.pages.all { it.isEmpty() }) View.VISIBLE else View.GONE
        refreshDots()
        showPicks()
    }

    private fun updateDate() {
        dateLabel.text = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(java.util.Date()).uppercase() +
            if (mode == Shift.WORK) "  ·  WORK" else ""
    }

    /** Dots on every icon (and folder) whose app has something new. Only redraws what changed. */
    private fun refreshDots() {
        val counts = if (prefs.dots) NotificationHub.dotCounts() - prefs.dotsMuted else emptyMap()
        val numbers = prefs.dotNumbers
        fun countFor(tag: Any?): Int = when (tag) {
            is AppKey -> counts["${tag.pkg}/${tag.user}"] ?: 0
            is FolderItem -> tag.apps.sumOf { counts["${it.pkg}/${it.user}"] ?: 0 }
            else -> 0
        }
        fun apply(v: AppIconView) {
            val n = countFor(v.tagItem)
            v.hasDot = n > 0
            v.dotCount = if (numbers) n else 0
        }
        for (i in 0 until workspace.pageCount) {
            val page = workspace.page(i) ?: continue
            for (j in 0 until page.childCount) (page.getChildAt(j) as? AppIconView)?.let(::apply)
        }
        for (j in 0 until dock.childCount) (dock.getChildAt(j) as? AppIconView)?.let(::apply)
    }

    /** A landed icon swells slightly and settles into place, so you can see the drop worked. */
    private fun hop(view: View) {
        if (!Pixel.motion(this)) return
        view.scaleX = 1.18f
        view.scaleY = 1.18f
        view.animate().scaleX(1f).scaleY(1f).setDuration(320)
            .setInterpolator(android.view.animation.OvershootInterpolator(2.5f)).start()
    }

    private fun hopLanded(tag: Any) {
        val views = mutableListOf<View>()
        for (i in 0 until workspace.pageCount) workspace.page(i)?.let { p -> for (j in 0 until p.childCount) views.add(p.getChildAt(j)) }
        for (j in 0 until dock.childCount) views.add(dock.getChildAt(j))
        views.firstOrNull { (it as? AppIconView)?.tagItem.let { t -> t === tag || (tag is AppKey && t == tag) } }?.let { hop(it) }
    }

    private fun visibleApps(): List<AppEntry> {
        val hidden = prefs.hidden
        return apps.apps.filter { it.key.id() !in hidden }
    }

    private var pruned = false

    private fun onAppsChanged() {
        if (!pruned && apps.loaded && apps.apps.isNotEmpty()) {
            // Apps uninstalled while the launcher wasn't running.
            pruned = true
            val before = layout.allApps().size
            layout.removeApps { !apps.exists(it) }
            if (layout.allApps().size != before) save()
        }
        if (firstRun && apps.loaded) {
            firstRun = false
            fillDefaultDock()
            save()
        }
        AppCategories.forget()
        if (seen) rebuild() else stale = true
    }

    /**
     * First run only: put the phone's own dialer, messages, browser and camera in the dock.
     * These are real installed apps, found by asking Android what handles each job.
     */
    private fun fillDefaultDock() {
        val me = getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val jobs = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        )
        var slot = 0
        for (intent in jobs) {
            if (slot >= layout.dock.size) break
            val pkg = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName ?: continue
            val entry = apps.apps.firstOrNull { it.key.pkg == pkg && it.key.user == me } ?: continue
            if (layout.dock.any { (it as? AppItem)?.app == entry.key }) continue
            layout.setDock(slot++, AppItem(entry.key, 0, 0))
        }
    }

    internal enum class Source { HOME, DOCK, DRAWER, FOLDER }

    /** What's being dragged, and where it came from. */
    internal class DragInfo(
        val source: Source,
        val app: AppKey? = null,
        val item: Item? = null,
        val folder: FolderItem? = null,
        val dockIndex: Int = -1,
        val view: View? = null,
    ) {
        val size: Pair<Int, Int> get() = (item?.spanX ?: 1) to (item?.spanY ?: 1)
    }

    private fun bindIcon(
        view: AppIconView,
        key: AppKey,
        source: Source,
        item: Item? = null,
        folder: FolderItem? = null,
        dockIndex: Int = -1,
        pageIndex: Int = -1,
    ) {
        view.tagItem = key
        view.sprite = icons.get(key)
        view.wiggle = wiggleFor(key)
        view.isNew = isNewApp(key)
        view.folderSprites = null
        view.hasDot = false
        view.label = apps.label(key)
        view.showLabel = prefs.labels && when (source) {
            Source.DOCK -> false
            Source.HOME -> pageIndex !in layout.unlabelledPages
            Source.FOLDER -> folder?.labels != false
            Source.DRAWER -> true
        }
        view.iconSizeDp = prefs.iconDp()
        view.accent = prefs.accent
        view.onWall = source == Source.HOME || source == Source.DOCK
        view.setOnClickListener { if (!pickTap(source, item)) launch(key, view) }
        view.setOnLongClickListener {
            if (picks == null) showAppMenu(view, key, source, item, folder, dockIndex)
            true
        }
        view.onDragOut = { if (picks == null) startDrag(it, DragInfo(source, key, item, folder, dockIndex, it)) }
        view.invalidate()
    }

    private fun bindFolder(view: AppIconView, folder: FolderItem, pageIndex: Int, source: Source = Source.HOME, dockIndex: Int = -1) {
        view.tagItem = folder
        view.sprite = null
        // The TV flips through up to a dozen apps; every other style shows the first four.
        view.folderSprites = folder.apps.take(if (folder.style == "tv") 12 else 4).map { icons.get(it) }
        view.folderCover = folder.cover?.let { icons.get(it) }
        view.folderTint = folder.color
        view.folderStyle = if (folder.isPair) FolderArt.PAIR else folder.style
        view.folderCount = folder.apps.size
        view.showCount = folder.showCount && !folder.isPair
        view.label = folder.name
        view.showLabel = prefs.labels && pageIndex !in layout.unlabelledPages
        view.iconSizeDp = prefs.iconDp()
        view.accent = prefs.accent
        view.onWall = true
        view.setOnClickListener { if (pickTap(source, folder)) Unit else if (folder.isPair) launchPair(folder.apps[0], folder.apps[1]) else view.playOpen { openFolder(folder) } }
        view.setOnLongClickListener {
            if (picks == null) showFolderMenu(view, folder)
            true
        }
        view.onDragOut = { if (picks == null) startDrag(it, DragInfo(source, item = folder, dockIndex = dockIndex, view = it)) }
    }

    private fun showFolderMenu(view: AppIconView, folder: FolderItem) {
        val open = PixelMenu.Entry(if (folder.isPair) "Open both" else "Open") {
            if (folder.isPair) launchPair(folder.apps[0], folder.apps[1]) else openFolder(folder)
        }
        if (prefs.layoutLocked) {
            menu.show(view, listOf(open, PixelMenu.Entry("Layout locked") { locked() }), view.iconRect())
            return
        }
        if (folder.isPair) {
            menu.show(view, listOf(
                open,
                PixelMenu.Entry("Swap sides") {
                    folder.apps.reverse()
                    if (folder.name == pairName(folder.apps[1], folder.apps[0])) folder.name = pairName(folder.apps[0], folder.apps[1])
                    saveAndRebuild()
                },
                PixelMenu.Entry("Colour") { showFolderColours(view, folder) },
                PixelMenu.Entry("Turn into a folder") {
                    unpair(folder)
                    saveAndRebuild()
                },
                PixelMenu.Entry("Remove pair") {
                    removing("${folder.name} removed. Both apps stay in the drawer") {
                        layout.remove(folder)
                        layout.allDock().indexOfFirst { it === folder }.takeIf { it >= 0 }?.let { layout.setDock(it, null) }
                    }
                },
            ), view.iconRect())
            return
        }
        val entries = mutableListOf(
            open,
            PixelMenu.Entry("Style") { showFolderStyles(view, folder) },
            PixelMenu.Entry("Colour") { showFolderColours(view, folder) },
            PixelMenu.Entry("Sort A-Z") {
                val collator = java.text.Collator.getInstance()
                folder.apps.sortWith { a, b -> collator.compare(apps.label(a), apps.label(b)) }
                saveAndRebuild()
            },
            PixelMenu.Entry("Sort by most used") {
                // Ties keep their current order, so a fresh folder doesn't shuffle.
                val order = folder.apps.sortedByDescending { usage.count(it) }
                folder.apps.clear()
                folder.apps.addAll(order)
                saveAndRebuild()
            },
            PixelMenu.Entry(if (folder.labels) "Hide labels inside" else "Show labels inside") {
                folder.labels = !folder.labels
                saveAndRebuild()
            },
        )
        entries += PixelMenu.Entry(if (folder.showCount) "Hide app count" else "Show app count") {
            folder.showCount = !folder.showCount
            saveAndRebuild()
        }
        if (folder.apps.size == 2 && folder.apps.all { mainIntent(it) != null }) entries += PixelMenu.Entry("Turn into an app pair") {
            folder.pair = true
            folder.name = pairName(folder.apps[0], folder.apps[1])
            saveAndRebuild()
            Pixel.say(this, "Tap it to open both apps in split screen.")
        }
        entries += PixelMenu.Entry("Remove folder") {
            removing("${folder.name} removed. Its apps stay in the drawer") {
                layout.remove(folder)
                layout.allDock().indexOfFirst { it === folder }.takeIf { it >= 0 }?.let { layout.setDock(it, null) }
            }
        }
        menu.show(view, entries, view.iconRect())
    }

    private fun showFolderStyles(view: AppIconView, folder: FolderItem) {
        menu.show(view, FolderArt.STYLES.map { (key, name) ->
            PixelMenu.Entry(if (folder.style == key) "$name *" else name) {
                folder.style = key
                // A big cover needs an app to show: the first, until you pick another.
                if (key == "cover" && folder.cover == null) folder.cover = folder.apps.firstOrNull()
                saveAndRebuild()
            }
        }, view.iconRect())
    }

    private fun showFolderColours(view: AppIconView, folder: FolderItem) {
        val names = listOf("Violet", "Teal", "Orange", "Blue", "Pink", "White")
        val entries = mutableListOf(PixelMenu.Entry("Plain") {
            folder.color = null
            saveAndRebuild()
        })
        Pixel.ACCENTS.forEachIndexed { i, color ->
            entries += PixelMenu.Entry(names.getOrElse(i) { "Colour ${i + 1}" }) {
                folder.color = color
                saveAndRebuild()
            }
        }
        menu.show(view, entries, view.iconRect())
    }

    /**
     * Installed in the last two days, after you started using bitlauncher, and not opened yet.
     * (So installing bitlauncher doesn't make every app on the phone say NEW.)
     */
    private fun isNewApp(key: AppKey): Boolean {
        if (PinnedShortcuts.isShortcut(key)) return false
        val installed = apps.find(key)?.installedAt ?: return false
        return newApp(installed, prefs.firstSeen, System.currentTimeMillis(), usage.count(key))
    }

    private fun saveAndRebuild() {
        save()
        rebuild()
    }

    private fun launch(key: AppKey, from: View?) {
        pairWith?.let { first ->
            if (drawer.visibility == View.VISIBLE && drawer.banner != null) {
                pairWith = null
                if (first != key) {
                    closeDrawer()
                    if (pairToKeep) keepPair(first, key) else launchPair(first, key)
                    return
                }
            }
        }
        pairWith = null
        Trophies.launched(this, key.id())
        // From the dock: it slots in like a cartridge first. About a tenth of a second.
        if (from != null && from.parent === dock && Toggles.on(prefs, Toggles.CARTRIDGE) && Pixel.motion(this)) {
            Sounds.play(this, "sfx_cartridge", volume = 0.6f)
            from.animate().translationY(Pixel.dp(this, 10f)).scaleY(0.82f).setDuration(110).withEndAction {
                launchNow(key, from)
                from.postDelayed({ from.translationY = 0f; from.scaleY = 1f }, 300)
            }.start()
            return
        }
        Sounds.play(this, "sfx_launch", volume = 0.5f)
        launchNow(key, from)
    }

    private fun launchNow(key: AppKey, from: View?) {
        val bounds = from?.let { v ->
            val r = (v as? AppIconView)?.iconRect() ?: Rect(0, 0, v.width, v.height)
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            r.offset(loc[0], loc[1])
            r
        }
        val opts = from?.let { v ->
            val r = (v as? AppIconView)?.iconRect() ?: Rect(0, 0, v.width, v.height)
            ActivityOptions.makeScaleUpAnimation(v, r.left, r.top, r.width(), r.height()).toBundle()
        }
        if (PinnedShortcuts.isShortcut(key)) {
            if (PinnedShortcuts.launch(this, key, bounds, opts)) usage.record(key).also { lastUsed = key; updateWiggles(root) }
            else Pixel.say(this, "${apps.label(key)} no longer works; its app removed it. Hold it to remove it.")
            return
        }
        try {
            val user = apps.userFor(key) ?: throw IllegalStateException()
            apps.launcher.startMainActivity(apps.component(key), user, bounds, opts)
            usage.record(key).also { lastUsed = key; updateWiggles(root) }
        } catch (e: Exception) {
            Pixel.say(this, "${apps.label(key)} can't be opened. It may have been uninstalled or disabled.")
        }
    }

    // ---------------------------------------------------------------- foldable

    /** The first app of a side-by-side pair, while the drawer waits for the second. */
    private var pairWith: AppKey? = null

    /** The pair being picked is to be kept on home, rather than opened now. */
    private var pairToKeep = false

    /** Open the drawer to pick the app that goes next to [first]: to open now, or to [keep] on home. */
    private fun pickPartner(first: AppKey, keep: Boolean = false) {
        menu.dismiss()
        pairWith = first
        pairToKeep = keep
        openDrawer()
        drawer.banner = if (keep) "PICK AN APP TO PAIR WITH ${apps.label(first).uppercase()}" else "PICK AN APP TO OPEN NEXT TO ${apps.label(first).uppercase()}"
    }

    private fun pairName(a: AppKey, b: AppKey) = "${apps.label(a)} + ${apps.label(b)}"

    /** Put an icon on home that opens [first] and [second] side by side. */
    internal fun keepPair(first: AppKey, second: AppKey) {
        if (locked()) return
        if (mainIntent(first) == null || mainIntent(second) == null) {
            Pixel.say(this, "Work apps and shortcuts can't open side by side, so they can't be paired.")
            return
        }
        val pair = FolderItem(pairName(first, second), mutableListOf(first, second), 0, 0).apply { pair = true }
        val page = layout.placeAnywhere(pair, workspace.currentPage)
        saveAndRebuild()
        workspace.snapTo(page)
        root.post { hopLanded(pair) }
    }

    /** An ordinary folder again, with an ordinary name if it still had the pair's. */
    private fun unpair(folder: FolderItem) {
        if (!folder.isPair) return
        if (folder.name == pairName(folder.apps[0], folder.apps[1])) folder.name = folderNameFor(folder.apps)
        folder.pair = false
    }

    private fun folderNameFor(keys: List<AppKey>) = AppCategories.folderName(keys.map { AppCategories.of(this, it.pkg) })

    /** The app last opened side by side with [key], if it's still installed. */
    private fun lastPartner(key: AppKey): AppKey? {
        val ids = prefs.lastPair.split("|").takeIf { it.size == 2 } ?: return null
        val other = when (key.id()) {
            ids[0] -> ids[1]
            ids[1] -> ids[0]
            else -> return null
        }
        return apps.apps.firstOrNull { it.key.id() == other }?.key
    }

    /** The intent that opens [key] directly (so Android can put it beside another app). */
    private fun mainIntent(key: AppKey): Intent? {
        if (PinnedShortcuts.isShortcut(key)) return null
        val me = getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        if (key.user != me) return null // a work-profile app can only be opened through Android's launcher service
        return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(apps.component(key))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    }

    /**
     * Open [first], then [second] beside it in split screen. Android decides the direction from
     * how the screen is turned: side by side when it's wider than tall (an unfolded Fold held
     * normally), top and bottom when it's taller than wide. If Android won't split, the second
     * app simply opens on its own and says so.
     */
    internal fun launchPair(first: AppKey, second: AppKey) {
        val a = mainIntent(first)
        val b = mainIntent(second)
        if (a == null || b == null) {
            Pixel.say(this, "Work apps and shortcuts can't open side by side from here. Opening ${apps.label(first)}.")
            launchNow(first, null)
            return
        }
        prefs.lastPair = "${first.id()}|${second.id()}"
        try {
            startActivity(a)
            usage.record(first)
        } catch (e: Exception) {
            Pixel.say(this, "${apps.label(first)} can't be opened.")
            return
        }
        // Give the first app a moment to come up, then ask for the second right beside it.
        root.postDelayed({
            try {
                startActivity(Intent(b).addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT))
                usage.record(second)
            } catch (e: Exception) {
                Pixel.say(this, "Android wouldn't open ${apps.label(second)} beside it.")
            }
        }, PAIR_DELAY_MS)
    }

    /** Last hinge angle the sensor gave (null: no hinge, or not heard yet). */
    private var hingeAngle: Float? = null

    private fun onHinge(angle: Float) {
        val was = hingeAngle?.let { HingeWatcher.halfOpen(it) }
        hingeAngle = angle
        if (was != HingeWatcher.halfOpen(angle)) showTabletop()
    }

    /** For tests: pretend the hinge moved. */
    internal fun hingeMoved(angle: Float) = onHinge(angle)

    /** Half-open and inner screen: home can turn with the phone, so it can stand like a laptop. */
    internal fun halfFolded(): Boolean =
        prefs.tabletop && innerScreen() && hingeAngle?.let { HingeWatcher.halfOpen(it) } == true

    /** Standing like a laptop: half-open, with the fold running across the screen. */
    internal fun inTabletop(): Boolean = halfFolded() &&
        resources.configuration.screenHeightDp > resources.configuration.screenWidthDp

    private fun showTabletop() {
        if (!::tabletopView.isInitialized) return
        // Half-open, home follows the phone round so it can stand as a laptop; flat, it stays put.
        requestedOrientation = if (halfFolded()) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_NOSENSOR
        val on = inTabletop()
        if (on) fillTabletop()
        tabletopView.visibility = if (on) View.VISIBLE else View.GONE
    }

    /** The desk clock's text and apps: the dock first, then what you open most. */
    private fun fillTabletop() {
        tabletopView.setAccent(prefs.accent)
        tabletopView.clock.font = prefs.clockFont
        val date = java.text.SimpleDateFormat("EEEE d MMMM", java.util.Locale.getDefault()).format(java.util.Date()).uppercase()
        val w = lastWeather?.takeIf { prefs.weather }
        val weatherText = w?.let { "${WeatherCodes.temp(it.tempC, prefs.fahrenheit)}  ${WeatherCodes.describe(it.code).uppercase()}" }
        tabletopView.setText(date, weatherText)
        val hidden = prefs.hidden
        val keys = LinkedHashSet<AppKey>()
        layout.allDock().forEach { (it as? AppItem)?.app?.let(keys::add) }
        usage.recent().filter { apps.exists(it) && it.id() !in hidden }.forEach { keys.add(it) }
        val cols = TABLETOP_COLS
        val list = keys.toList().take(cols * 2)
        tabletopView.apps.removeAllViews()
        list.chunked(cols).forEach { rowKeys ->
            val row = LinearLayout(this)
            rowKeys.forEach { key ->
                val v = AppIconView(this)
                bindIcon(v, key, Source.DRAWER)
                row.addView(v, LinearLayout.LayoutParams(0, Pixel.dpi(this, 96), 1f))
            }
            repeat(cols - rowKeys.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            tabletopView.apps.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        if (list.isEmpty()) tabletopView.apps.addView(Pixel.label(this, "OPEN SOME APPS AND THEY'LL WAIT HERE", 10f, Pixel.MUTED).apply { gravity = Gravity.CENTER })
    }

    // ---------------------------------------------------------------- 128bit account

    /** The family feed for Today, fetched at most every five minutes. */
    private fun refreshFamily() {
        if (!account.signedIn || System.currentTimeMillis() - familyFetchedAt < 5 * 60_000L) return
        familyFetchedAt = System.currentTimeMillis()
        account.events(80) { r ->
            r.onSuccess { familyEvents = it; familyProblem = null }
            r.onFailure { familyProblem = it.message; familyFetchedAt = 0L }
            if (today.visibility == View.VISIBLE) renderToday()
        }
    }

    /** Leaving home after a change: back it up, at most every ten minutes. */
    private fun autoBackup() {
        if (!prefs.autoBackup || !account.signedIn) return
        val now = System.currentTimeMillis()
        if (changedAt <= account.lastBackup || now - account.lastBackup < 10 * 60_000L) return
        // Home closes as an app opens: gathering the backup mustn't slow that down.
        Work.io.execute {
            val json = LayoutStore.backupJson(this, prefs)
            root.post { account.backUp(json) { r -> account.backupProblem = r.exceptionOrNull()?.message } }
        }
    }

    // ---------------------------------------------------------------- page overview

    private lateinit var pageOverview: PageOverview

    private fun openPages() {
        menu.dismiss()
        if (locked()) return
        if (!::pageOverview.isInitialized) {
            pageOverview = PageOverview(this)
            root.addView(pageOverview, FrameLayout.LayoutParams(-1, -1))
            pageOverview.onClose = { closePages() }
            pageOverview.onGoTo = { i ->
                closePages()
                workspace.snapTo(i)
            }
            pageOverview.onMove = { from, to ->
                layout.movePage(from, to)
                saveAndRebuild()
                showPages()
            }
            pageOverview.onDelete = { i ->
                if (layout.pages.getOrNull(i).isNullOrEmpty()) {
                    layout.removePage(i)
                    saveAndRebuild()
                } else {
                    removing("Page ${i + 1} deleted") {
                        layout.removePage(i).filterIsInstance<WidgetItem>().forEach { w -> w.all().forEach { deleteWidgetLater(it.first) } }
                    }
                }
                showPages()
            }
            pageOverview.onAdd = {
                layout.pages.add(mutableListOf())
                saveAndRebuild()
                showPages()
            }
        }
        pageOverview.setInsets(insetTop, insetBottom)
        showPages()
        pageOverview.visibility = View.VISIBLE
        pageOverview.bringToFront()
        if (::undoBar.isInitialized) undoBar.bringToFront()
        if (Pixel.motion(this)) {
            pageOverview.alpha = 0f
            pageOverview.scaleX = 1.08f
            pageOverview.scaleY = 1.08f
            pageOverview.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(Ease.enter).start()
        }
    }

    /** A picture of each page, small enough to keep memory low. */
    private fun showPages() {
        val cols = if (workspace.panes > 1) 4 else 3
        val cellW = (root.width - Pixel.dpi(this, 24)) / cols
        val first = workspace.page(0)
        val ratio = if (first != null && first.width > 0) first.height / first.width.toFloat() else 1.6f
        val pictures = layout.pages.indices.map { i ->
            val page = workspace.page(i) ?: return@map null
            if (page.width == 0 || page.height == 0) return@map null
            val scale = (cellW / page.width.toFloat()).coerceAtMost(1f)
            Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { bmp ->
                val c = Canvas(bmp)
                c.scale(scale, scale)
                page.draw(c)
            }
        }
        pageOverview.show(pictures, prefs.accent, cols, ratio, cellW)
    }

    private fun closePages() {
        if (Pixel.motion(this)) pageOverview.animate().alpha(0f).setDuration(150).withEndAction { pageOverview.visibility = View.GONE }.start()
        else pageOverview.visibility = View.GONE
    }

    // ---------------------------------------------------------------- resizing widgets

    private var resizing: ResizeFrame? = null

    private fun startResize(item: WidgetItem) {
        menu.dismiss()
        val pageIndex = layout.pages.indexOfFirst { it.contains(item) }
        val page = workspace.page(pageIndex) ?: return
        val loc = IntArray(2)
        page.getLocationInWindow(loc)
        val rootLoc = IntArray(2)
        root.getLocationInWindow(rootLoc)
        val (minW, minH) = minCells(widgetManager.getAppWidgetInfo(item.widgetId))
        val frame = ResizeFrame(this).apply {
            cellLeft = (loc[0] - rootLoc[0] + page.paddingLeft).toFloat()
            cellTop = (loc[1] - rootLoc[1] + page.paddingTop).toFloat()
            cellW = page.cellWidth()
            cellH = page.cellHeight()
            cols = layout.cols()
            rows = layout.rows()
            this.minW = minW.coerceAtMost(cols)
            this.minH = minH.coerceAtMost(rows)
            accent = prefs.accent
            x = item.x; y = item.y; w = item.w; h = item.h
            canFit = { x, y, w, h -> layout.isFree(pageIndex, x, y, w, h, item) }
            onResize = { x, y, w, h ->
                item.x = x; item.y = y; item.w = w; item.h = h
                saveAndRebuild()
                bringToFront()
            }
            onDone = { endResize() }
        }
        root.addView(frame, FrameLayout.LayoutParams(-1, -1))
        resizing = frame
    }

    private fun endResize() {
        resizing?.let { root.removeView(it) }
        resizing = null
    }

    // ---------------------------------------------------------------- undo

    private lateinit var homeBar: HomeBar
    private lateinit var undoBar: android.widget.LinearLayout
    private lateinit var undoText: TextView
    private var undoSnapshot: String? = null
    private var undoAfterDrag: String? = null
    private var undoAfterDragText = ""
    /** Widgets removed but not yet deleted: deleting one can't be undone, so it waits for the undo bar. */
    private val widgetsToDelete = mutableListOf<Int>()
    private val hideUndo = Runnable { dismissUndo() }

    private fun buildUndoBar() {
        undoText = Pixel.label(this, "", 10f, Pixel.INK)
        undoBar = android.widget.LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = PanelDrawable(context, Pixel.PANEL, prefs.accent)
            val p = Pixel.dpi(context, 12)
            setPadding(p + Pixel.dpi(context, 4), p / 2, p / 2, p / 2 + Pixel.dpi(context, 2))
            visibility = View.GONE
            isClickable = true
            addView(undoText, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            addView(Pixel.button(context, "UNDO", prefs.accent) { undo() })
        }
        root.addView(undoBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    }

    // ---------------------------------------------------------------- picking several icons

    /** The icons and folders ticked so far, or null when not picking. */
    private var picks: LinkedHashSet<Item>? = null

    private fun startPicking(first: Item?) {
        if (locked()) return
        dismissUndo()
        picks = LinkedHashSet(listOfNotNull(first))
        showPicks()
    }

    private fun stopPicking() {
        if (picks == null) return
        picks = null
        homeBar.hide()
        showPicks()
        showNotice()
    }

    /** True if the tap was for ticking an icon rather than opening it. */
    private fun pickTap(source: Source, item: Item?): Boolean {
        val p = picks ?: return false
        if (source != Source.HOME || item == null) {
            Pixel.say(this, "Pick icons on your pages. Tap DONE to go back to opening apps.")
            return true
        }
        if (!p.remove(item)) p.add(item)
        Haptics.press(workspace)
        showPicks()
        return true
    }

    private fun showPicks() {
        val p = picks
        if (p != null) p.retainAll(layout.pages.flatten().toSet()) // the layout may have changed underneath
        for (i in 0 until workspace.pageCount) {
            val page = workspace.page(i) ?: continue
            val items = layout.pages.getOrNull(i) ?: emptyList<Item>()
            for (j in 0 until page.childCount) {
                val v = page.getChildAt(j) as? AppIconView ?: continue
                val at = v.layoutParams as? CellParams ?: continue
                v.picked = if (p == null) null else items.firstOrNull { it.x == at.x && it.y == at.y } in p
            }
        }
        if (p == null) return
        val text = when (p.size) {
            0 -> "Tap the icons you want"
            1 -> "1 picked. Tap more, or swipe to another page"
            else -> "${p.size} picked. Swipe to a page to move them there"
        }
        homeBar.show("pick", text, barBottom(), prefs.accent, listOf(
            "MOVE HERE" to { movePicks() },
            "FOLDER" to { folderPicks() },
            "REMOVE" to { removePicks() },
            "DONE" to { stopPicking() },
        ))
    }

    /** The picked items in reading order, or null (having said so) if there are fewer than [least]. */
    private fun picked(least: Int): List<Item>? {
        val p = picks ?: return null
        if (p.size < least) {
            Pixel.say(this, if (least == 1) "Tap an icon to pick it first." else "Pick at least two for a folder.")
            return null
        }
        return layout.pages.flatMap { page -> page.filter { it in p }.sortedWith(compareBy({ it.y }, { it.x })) }
    }

    private fun movePicks() {
        val items = picked(1) ?: return
        val page = workspace.currentPage
        val where = mutableSetOf<Int>()
        stopPicking()
        removing(if (items.size == 1) "1 moved" else "${items.size} moved") {
            while (layout.pages.size <= page) layout.pages.add(mutableListOf())
            items.forEach { layout.remove(it) }
            items.forEach { where += layout.placeAnywhere(it, page) }
        }
        if (where.any { it != page }) Pixel.say(this, "That page filled up, so the rest went on the next one.")
    }

    private fun folderPicks() {
        val items = picked(2) ?: return
        // Picking a folder too means "put the others in it"; it keeps its name and look.
        val into = items.firstOrNull { it is FolderItem && !it.isPair } as? FolderItem
        val apps = items.flatMap { if (it is FolderItem) it.apps.toList() else listOfNotNull((it as? AppItem)?.app) }.distinct()
        if (apps.size < 2) {
            Pixel.say(this, "Those are all the same app. Pick two different ones.")
            return
        }
        stopPicking()
        removing("${apps.size} apps in a folder") {
            if (into != null) {
                items.forEach { if (it !== into) layout.remove(it) }
                into.apps.addAll(apps.filter { it !in into.apps })
            } else {
                val first = items.first()
                val page = layout.pages.first { first in it }
                items.forEach { layout.remove(it) }
                page.add(FolderItem(folderNameFor(apps), apps.toMutableList(), first.x, first.y))
            }
        }
    }

    private fun removePicks() {
        val items = picked(1) ?: return
        stopPicking()
        removing(if (items.size == 1) "1 removed" else "${items.size} removed") { items.forEach { layout.remove(it) } }
    }

    // ---------------------------------------------------------------- news: an update, a crash note

    private fun barBottom() = insetBottom + Pixel.dpi(this, 16) + dock.height + if (prefs.homeSearchBar) homeSearch.height else 0

    /** One card at a time, and only on a quiet home screen. A crash note first, then a new version. */
    private fun showNotice() {
        if (picks != null || isFinishing) return
        val version = Updates.toMention(this)
        when {
            CrashNotes.unseen(this) -> homeBar.show("crash", "bitlauncher stopped working earlier. What happened is saved on this phone.", barBottom(), prefs.accent, listOf(
                "SEE NOTE" to {
                    CrashNotes.seen(this)
                    homeBar.hide()
                    startActivity(Intent(this, SettingsActivity::class.java)
                        .putExtra(SettingsActivity.EXTRA_PAGE, "ACCOUNT & BACKUP").putExtra(SettingsActivity.EXTRA_SECTION, "CRASH NOTES"))
                },
                "NOT NOW" to { CrashNotes.seen(this); homeBar.hide(); showNotice() },
            ))
            version != null && prefs.updateCheck -> homeBar.show("update $version", "bitlauncher $version is out. You have ${Updates.installed(this)}.", barBottom(), prefs.accent, listOf(
                "GET IT" to { Updates.later(this); homeBar.hide(); Updates.open(this) },
                "LATER" to { Updates.later(this); homeBar.hide() },
            ))
            else -> homeBar.hide()
        }
    }

    /** Make a removal undoable for five seconds. */
    private fun removing(what: String, change: () -> Unit) {
        commitWidgetDeletes()
        val before = layout.toJson().toString()
        change()
        save()
        rebuild()
        showUndo(what, before)
    }

    private fun deleteWidgetLater(id: Int) {
        widgetsToDelete += id
        widgetViews.remove(id)
    }

    private fun commitWidgetDeletes() {
        widgetsToDelete.forEach { widgetHost.deleteAppWidgetId(it) }
        widgetsToDelete.clear()
    }

    private fun showUndo(what: String, snapshot: String) {
        undoSnapshot = snapshot
        undoText.text = what.uppercase()
        val lp = undoBar.layoutParams as FrameLayout.LayoutParams
        val gap = Pixel.dpi(this, 8)
        lp.setMargins(gap, 0, gap, insetBottom + gap * 2 + dock.height)
        undoBar.layoutParams = lp
        undoBar.background = PanelDrawable(this, Pixel.PANEL, prefs.accent)
        undoBar.visibility = View.VISIBLE
        if (Pixel.motion(this)) {
            undoBar.alpha = 0f
            undoBar.translationY = Pixel.dp(this, 16f)
            undoBar.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(Ease.enter).start()
        }
        root.removeCallbacks(hideUndo)
        root.postDelayed(hideUndo, 5000)
    }

    private fun dismissUndo() {
        root.removeCallbacks(hideUndo)
        undoSnapshot = null
        commitWidgetDeletes()
        if (undoBar.visibility != View.VISIBLE) return
        if (Pixel.motion(this)) undoBar.animate().alpha(0f).setDuration(150).withEndAction { undoBar.visibility = View.GONE }.start()
        else undoBar.visibility = View.GONE
    }

    /** Put the layout back exactly as it was before the removal. Widgets still exist, so they come back too. */
    private fun undo() {
        val snap = undoSnapshot ?: return
        widgetsToDelete.clear()
        undoSnapshot = null
        layout = HomeLayout.fromJson(org.json.JSONObject(snap))
        layout.resize(prefs.grid)
        save()
        stopPicking()
        rebuild()
        dismissUndo()
    }

    // ---------------------------------------------------------------- shift mode

    /** The first time Work is used, it starts as a copy of Home (without widgets: each layout owns its own). */
    private fun workFromHome(): HomeLayout {
        val copy = HomeLayout.fromJson(org.json.JSONObject(LayoutStore(this, Shift.HOME).load(prefs.grid).toJson().toString()))
        copy.pages.forEach { page -> page.removeAll { it is WidgetItem } }
        LayoutStore(this, Shift.WORK).save(copy)
        Pixel.say(this, "Work layout made from a copy of Home. Change it however you like.")
        return copy
    }

    private fun switchMode(newMode: String) {
        if (::undoBar.isInitialized) dismissUndo() // an undo belongs to the layout it came from
        save()
        closeOverlays()
        mode = newMode
        prefs.mode = newMode
        store = storeFor(newMode)
        layout = loadLayout(newMode)
        positionChrome()
        rebuild()
        updateDate()
        workspace.snapTo(0, animate = false)
    }

    // ---------------------------------------------------------------- scene and weather

    private fun applyScene() {
        val key = prefs.scene
        scene.visibility = if (key == "none") View.GONE else View.VISIBLE
        scene.scene = key
        scene.accent = prefs.accent
        scene.timeOfDay = prefs.sceneTime
        scene.seasons = prefs.sceneSeasons
        scene.visitors = prefs.sceneVisitors
        scene.weatherEvents = Toggles.on(prefs, Toggles.WEATHER_EVENTS)
        scene.surprises = Toggles.on(prefs, Toggles.SURPRISE)
        scene.goldTrain = prefs.goldTrain
        dock.look.snow = prefs.sceneSeasons && Seasons.now() == Seasons.WINTER
        LockWallpaper.sync(this)
    }

    /** Fetch weather if it's on and stale; then let everything that shows it update. */
    private fun refreshWeather() {
        if (!prefs.weather) {
            scene.sky = null
            onWeather(null)
            return
        }
        weather.cached()?.let { applyWeather(it) }
        weather.refreshIfStale { it?.let(::applyWeather) ?: onWeather(null) }
    }

    private fun applyWeather(w: WeatherNow) {
        scene.sunrise = w.sunrise
        scene.sunset = w.sunset
        scene.sky = w.sky
        onWeather(w)
    }

    private fun onWeather(w: WeatherNow?) {
        lastWeather = w
        if (today.visibility == View.VISIBLE) renderToday()
    }

    // ---------------------------------------------------------------- Today

    private var todayAnim: android.animation.ValueAnimator? = null

    private fun todayWidth() = (if (today.width > 0) today.width else root.width).toFloat().coerceAtLeast(1f)

    private fun setTodayProgress(progress: Float) {
        val p = progress.coerceIn(0f, 1f)
        today.translationX = -todayWidth() * (1f - p)
        today.alpha = 0.4f + 0.6f * p
        for (v in listOf(workspace, dock, dots, header)) v.alpha = 1f - 0.5f * p
        homeSearch.alpha = 1f - p
        homeBar.alpha = 1f - p
        Pixel.barIcons(window, p > 0.5f)
        homeSearch.visibility = if (p > 0.98f || !prefs.homeSearchBar) View.GONE else View.VISIBLE
    }

    private fun todayProgress() = if (today.visibility != View.VISIBLE) 0f else 1f + today.translationX / todayWidth()

    private fun prepareToday() {
        todayAnim?.cancel()
        if (today.visibility == View.VISIBLE) return
        menu.dismiss()
        refreshFamily()
        renderToday()
        media.start()
        setTodayProgress(0f)
        today.visibility = View.VISIBLE
    }

    private fun dragToday(px: Float) {
        prepareToday()
        setTodayProgress(px / todayWidth())
    }

    private fun releaseToday(px: Float, velocityX: Float) {
        val open = velocityX > flingSpeed || (velocityX > -flingSpeed && px / todayWidth() > 0.3f)
        settleToday(if (open) 1f else 0f, kotlin.math.abs(velocityX))
    }

    private fun settleToday(target: Float, velocity: Float) {
        todayAnim?.cancel()
        val from = todayProgress()
        val done = {
            if (target == 0f) {
                today.visibility = View.GONE
                media.stop()
                setTodayProgress(0f)
                for (v in listOf(workspace, dock, dots, header)) v.alpha = 1f
                homeSearch.alpha = 1f
                homeSearch.visibility = if (prefs.homeSearchBar) View.VISIBLE else View.GONE
            }
        }
        if (!Pixel.motion(this) || from == target) {
            setTodayProgress(target)
            done()
            return
        }
        val w = todayWidth()
        todayAnim = android.animation.ValueAnimator.ofFloat(from, target).apply {
            duration = Ease.finishDuration(kotlin.math.abs(target - from) * w, w, velocity)
            interpolator = if (target == 1f) Ease.move else Ease.exit
            addUpdateListener { setTodayProgress(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) { if (!cancelled) done() }
            })
            start()
        }
    }

    /** Fill Today: date, weather, calendar, now playing, then your widgets and the add button. */
    /** What's next on the calendar, read in the background; null until it has been. */
    private var coming: List<UpcomingEvent>? = null
    private var eventsAt = 0L

    /** Read the calendar if it's been a few seconds, and redraw Today only if something changed. */
    private fun loadEvents() {
        if (!CalendarSource.hasPermission(this)) {
            coming = null
            eventsAt = 0L
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (coming != null && now - eventsAt < 5_000) return
        eventsAt = now
        Work.io.execute {
            val list = CalendarSource.upcoming(this)
            root.post {
                if (list == coming) return@post
                coming = list
                if (today.visibility == View.VISIBLE) renderToday()
            }
        }
    }

    private fun renderToday() {
        val accent = prefs.accent
        val cards = today.cards
        // Widget views are kept and moved, not re-made, so they don't flicker or lose state.
        for (v in todayWidgetViews.values) (v.parent as? ViewGroup)?.removeView(v)
        cards.removeAllViews()
        cards.addView(Pixel.label(this, java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault()).format(java.util.Date()).uppercase(), 11f, accent))
        cards.addView(Pixel.label(this, java.text.SimpleDateFormat("d MMMM", java.util.Locale.getDefault()).format(java.util.Date()).uppercase(), 20f, Pixel.INK).apply {
            setPadding(0, Pixel.dpi(context, 6), 0, Pixel.dpi(context, 16))
        })
        if (editingToday) {
            renderTodayEditor(cards, accent)
            return
        }
        val asked = !CalendarSource.hasPermission(this)
        val events = if (asked) null else coming
        loadEvents()
        val hidden = prefs.todayHidden
        for (key in TodayOrder.order(prefs)) {
            if (key in hidden) continue
            val card: View? = when (key) {
                "glance" -> Glance.build(this, prefs, lastWeather.takeIf { prefs.weather }, events.orEmpty())?.let {
                    Pixel.label(this, it.uppercase(), 10f, Pixel.INK).apply {
                        setLineSpacing(Pixel.dp(context, 5f), 1f)
                        setPadding(0, 0, 0, Pixel.dpi(context, 14))
                    }
                }
                "weather" -> TodayCards.weather(this, accent, lastWeather.takeIf { prefs.weather },
                    if (prefs.weather) weather.problem else null, prefs.fahrenheit) { startActivity(Intent(this, SettingsActivity::class.java)) }
                // Allowed but not read yet: nothing for a moment, rather than "nothing coming up".
                "events" -> if (!asked && events == null) null else TodayCards.events(this, accent, events,
                    onAsk = { requestPermissions(arrayOf(android.Manifest.permission.READ_CALENDAR), REQ_CALENDAR) },
                    onOpen = { e ->
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, e.id))
                                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin)
                                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, e.end))
                        } catch (ex: Exception) {
                            Pixel.say(this, "No calendar app found to open that event.")
                        }
                    })
                "media" -> media.current()?.let { TodayCards.media(this, accent, it) }
                "ticket" -> Tickets.next(this)?.let { t ->
                    android.widget.LinearLayout(this).apply {
                        orientation = android.widget.LinearLayout.VERTICAL
                        addView(TicketView.make(context, t, accent))
                        val address = prefs.workAddress
                        if (t.kind == "SHIFT" && address.isNotBlank()) addView(Pixel.button(context, "DIRECTIONS TO WORK", accent) {
                            Commute.directions(this@LauncherActivity, address)
                        }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(context, 8) })
                    }
                }
                "notes" -> QuickNotes.card(this, accent)
                "onthisday" -> OnThisDay.card(this, accent) { requestPermissions(arrayOf(OnThisDay.permission()), REQ_PHOTOS) }
                "family" -> TodayCards.family(this, accent, account.signedIn, familyEvents, familyProblem) {
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
                else -> null
            }
            if (card != null) cards.addView(card, android.widget.LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Pixel.dpi(this@LauncherActivity, 14) })
        }

        val stored = prefs.todayWidgets
        for ((id, _, hDp) in stored) {
            val v = todayWidgetView(id) ?: continue
            cards.addView(v, android.widget.LinearLayout.LayoutParams(-1, Pixel.dpi(this, hDp)).apply { bottomMargin = Pixel.dpi(this@LauncherActivity, 10) })
        }
        // Forget widgets whose app is gone.
        val live = stored.filter { widgetManager.getAppWidgetInfo(it.first) != null }
        if (live.size != stored.size) {
            stored.filterNot { it in live }.forEach { widgetHost.deleteAppWidgetId(it.first); todayWidgetViews.remove(it.first) }
            prefs.todayWidgets = live
        }
        cards.addView(Pixel.button(this, "+ ADD WIDGET", accent) {
            widgetForToday = true
            showWidgetPicker()
        }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(this@LauncherActivity, 4) })
        if (stored.isEmpty()) cards.addView(Pixel.label(this, "PUT RAILTIME, FIT OR ANY WIDGET HERE", 9f, Pixel.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, Pixel.dpi(context, 10), 0, 0)
        })
        cards.addView(Pixel.button(this, "EDIT CARDS", Pixel.MUTED) {
            editingToday = true
            renderToday()
        }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(this@LauncherActivity, 10) })
    }

    /** Today's card editor: move cards up and down, show or hide them. */
    private var editingToday = false

    private fun renderTodayEditor(cards: android.widget.LinearLayout, accent: Int) {
        cards.addView(Pixel.label(this, "EDIT CARDS", 11f, accent).apply { setPadding(0, 0, 0, Pixel.dpi(context, 10)) })
        val hidden = prefs.todayHidden
        val order = TodayOrder.order(prefs)
        order.forEachIndexed { i, key ->
            val shown = key !in hidden
            cards.addView(android.widget.LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = PanelDrawable(context, Pixel.PANEL, if (shown) withAlpha(accent, 160) else withAlpha(Pixel.MUTED, 90))
                val p = Pixel.dpi(context, 10)
                setPadding(p, p, p + Pixel.dpi(context, 2), p + Pixel.dpi(context, 2))
                addView(Pixel.label(context, TodayOrder.name(key).uppercase(), 10f, if (shown) Pixel.INK else Pixel.MUTED), android.widget.LinearLayout.LayoutParams(0, -2, 1f))
                fun small(text: String, enabled: Boolean, run: () -> Unit) = addView(Pixel.label(context, text, 10f, if (enabled) Pixel.INK else withAlpha(Pixel.MUTED, 90)).apply {
                    val q = Pixel.dpi(context, 9)
                    setPadding(q, q, q, q)
                    isClickable = enabled
                    if (enabled) setOnClickListener { run(); renderToday() }
                })
                small("▲", i > 0) { TodayOrder.move(prefs, key, -1) }
                small("▼", i < order.size - 1) { TodayOrder.move(prefs, key, 1) }
                small(if (shown) "HIDE" else "SHOW", true) {
                    prefs.todayHidden = if (shown) hidden + key else hidden - key
                }
            }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Pixel.dpi(this@LauncherActivity, 6) })
        }
        cards.addView(Pixel.button(this, "DONE", accent) {
            editingToday = false
            renderToday()
        }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(this@LauncherActivity, 8) })
    }

    private fun todayWidgetView(id: Int): PixelWidgetView? {
        todayWidgetViews[id]?.let { return it }
        val info = widgetManager.getAppWidgetInfo(id) ?: return null
        val v = widgetHost.createView(this, id, info) as PixelWidgetView
        v.onLongPress = { showTodayWidgetMenu(it, id) }
        v.onDragOut = {}
        todayWidgetViews[id] = v
        return v
    }

    private fun showTodayWidgetMenu(view: View, id: Int) {
        if (locked()) return
        fun edit(change: (MutableList<Triple<Int, String, Int>>, Int) -> Unit) {
            val list = prefs.todayWidgets.toMutableList()
            val i = list.indexOfFirst { it.first == id }
            if (i < 0) return
            change(list, i)
            prefs.todayWidgets = list
            renderToday()
        }
        menu.show(view, listOf(
            PixelMenu.Entry("Move up") { edit { l, i -> if (i > 0) l.add(i - 1, l.removeAt(i)) } },
            PixelMenu.Entry("Move down") { edit { l, i -> if (i < l.size - 1) l.add(i + 1, l.removeAt(i)) } },
            PixelMenu.Entry("Taller") { edit { l, i -> l[i] = l[i].copy(third = (l[i].third + 40).coerceAtMost(600)) } },
            PixelMenu.Entry("Shorter") { edit { l, i -> l[i] = l[i].copy(third = (l[i].third - 40).coerceAtLeast(60)) } },
            PixelMenu.Entry("Remove") {
                edit { l, i -> l.removeAt(i) }
                widgetHost.deleteAppWidgetId(id)
                todayWidgetViews.remove(id)
            },
        ))
    }

    // ---------------------------------------------------------------- gestures

    private val homeTorch by lazy { Torch(this) {} }

    /** Run what a gesture is set to do (see Gestures.ACTIONS). */
    private fun gesture(action: String) {
        Gestures.appKey(action)?.let { key ->
            launch(key, null)
            return
        }
        when (action) {
            Gestures.NOTIFICATIONS -> openNotifications()
            Gestures.SHADE -> openPhoneShade()
            Gestures.SEARCH -> startActivity(Intent(this, SearchActivity::class.java).putExtra(SearchActivity.EXTRA_MODE, "search"))
            Gestures.DRAWER -> openDrawer()
            Gestures.PAGES -> openPages()
            Gestures.LOCK -> lockNow()
            Gestures.TORCH -> homeTorch.toggle()
            Gestures.HIDDEN -> HiddenVault.open(this)
            else -> {}
        }
    }

    private fun lockNow() {
        if (LockService.lock()) return
        if (Build.VERSION.SDK_INT < 28) {
            Pixel.say(this, "Double-tap to lock needs Android 9 or newer.")
            return
        }
        Pixel.say(this, "To lock with a double tap, turn on bitlauncher in Accessibility.")
        try {
            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (e: Exception) {
        }
    }

    /** The swipe-up action of the home icon under (x, y) in the workspace, if it has one. */
    private fun swipeActionAt(x: Float, y: Float): (() -> Unit)? {
        val wsLoc = IntArray(2)
        workspace.getLocationInWindow(wsLoc)
        val loc = IntArray(2)
        for (i in workspace.visiblePages()) {
            val page = workspace.page(i) ?: continue
            for (j in 0 until page.childCount) {
                val v = page.getChildAt(j) as? AppIconView ?: continue
                v.getLocationInWindow(loc)
                val left = loc[0] - wsLoc[0]
                val top = loc[1] - wsLoc[1]
                if (x < left || x > left + v.width || y < top || y > top + v.height) continue
                val folder = v.tagItem as? FolderItem
                if (folder != null && folder.isPair) return { launchPair(folder.apps[0], folder.apps[1]) }
                if (folder != null) return folder.apps.firstOrNull()?.let { first -> { launch(first, v) } }
                val item = layout.pages.getOrNull(i)?.firstOrNull { it is AppItem && it.app == v.tagItem } as? AppItem
                val shortcut = item?.swipe ?: return null
                return { runShortcut(item.app, shortcut) }
            }
        }
        return null
    }

    private fun shortcutsOf(key: AppKey): List<android.content.pm.ShortcutInfo> = try {
        val user = apps.userFor(key)
        if (user == null || !apps.launcher.hasShortcutHostPermission()) emptyList()
        else apps.launcher.getShortcuts(
            LauncherApps.ShortcutQuery().setPackage(key.pkg).setActivity(apps.component(key))
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST),
            user,
        )?.filter { it.isEnabled } ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    private fun runShortcut(key: AppKey, id: String) {
        val sc = shortcutsOf(key).firstOrNull { it.id == id }
        if (sc == null) {
            Pixel.say(this, "${apps.label(key)} no longer offers that shortcut. Pick another in its menu.")
            return
        }
        try {
            apps.launcher.startShortcut(sc, null, null)
        } catch (e: Exception) {
            Pixel.say(this, "That shortcut couldn't be opened.")
        }
    }

    private fun showSwipeMenu(view: AppIconView, item: AppItem) {
        val shortcuts = shortcutsOf(item.app)
        if (shortcuts.isEmpty()) {
            Pixel.say(this, if (apps.launcher.hasShortcutHostPermission()) "${apps.label(item.app)} doesn't offer shortcuts to swipe to."
            else "Set bitlauncher as your home app first; Android only shares app shortcuts with it.")
            return
        }
        val entries = mutableListOf(PixelMenu.Entry(if (item.swipe == null) "None (opens drawer) *" else "None (opens drawer)") {
            item.swipe = null
            save()
        })
        for (sc in shortcuts.take(6)) {
            val name = (sc.shortLabel ?: sc.id).toString()
            entries += PixelMenu.Entry(if (item.swipe == sc.id) "$name *" else name) {
                item.swipe = sc.id
                save()
                Pixel.say(this, "Swipe up on ${apps.label(item.app)} now runs $name.")
            }
        }
        menu.show(view, entries, view.iconRect())
    }

    // ---------------------------------------------------------------- your names and icons

    private fun showEditMenu(view: AppIconView, key: AppKey) {
        val entries = mutableListOf(
            PixelMenu.Entry("Rename") { renameApp(key) },
            PixelMenu.Entry("Pick icon from photos") {
                editingIconFor = key
                val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(pick, REQ_ICON)
                } catch (e: Exception) {
                    Pixel.say(this, "No photo picker found on this phone.")
                }
            },
        )
        if (key.id() in prefs.renamed || icons.hasCustom(key)) entries += PixelMenu.Entry("Reset name & icon") {
            prefs.renamed = prefs.renamed - key.id()
            icons.clearCustom(key)
            apps.reload()
        }
        menu.show(view, entries, view.iconRect())
    }

    private fun renameApp(key: AppKey) {
        val field = android.widget.EditText(this).apply {
            setText(apps.label(key))
            setSelectAllOnFocus(true)
            isSingleLine = true
            setTextColor(Pixel.INK)
            background = PanelDrawable(context, Pixel.BG, prefs.accent)
            val p = Pixel.dpi(context, 12)
            setPadding(p, p, p, p)
        }
        val dialog = android.app.Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = PanelDrawable(context, Pixel.PANEL, prefs.accent)
            val p = Pixel.dpi(context, 18)
            setPadding(p, p, p, p)
            addView(Pixel.label(context, "RENAME", 12f, prefs.accent).apply { setPadding(0, 0, 0, Pixel.dpi(context, 12)) })
            addView(field)
            addView(Pixel.button(context, "SAVE", prefs.accent) {
                val name = field.text.toString().trim()
                prefs.renamed = if (name.isEmpty()) prefs.renamed - key.id() else prefs.renamed + (key.id() to name)
                dialog.dismiss()
                apps.reload()
            }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(context, 12) })
        }
        dialog.setContentView(box)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.85f).toInt().coerceAtMost(Pixel.dpi(this, 420)), -2)
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        field.requestFocus()
    }

    /** A picked photo becomes the app's icon: scaled down on load, then pixelated like any other. */
    private fun useIconFrom(uri: Uri) {
        val key = editingIconFor ?: return
        editingIconFor = null
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 192) sample *= 2
            val bmp = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: throw IllegalArgumentException()
            // Centre-crop to a square so a photo fills the icon.
            val side = minOf(bmp.width, bmp.height)
            val square = android.graphics.Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
            icons.setCustom(key, android.graphics.drawable.BitmapDrawable(resources, square))
            iconEdits++
            rebuild()
            drawer.refresh()
        } catch (e: Exception) {
            Pixel.say(this, "That picture couldn't be read. Try a JPG or PNG.")
        }
    }

    // ---------------------------------------------------------------- search

    /** Everything search can do besides open apps: Bitter Searcher. */
    private val bitter by lazy { BitterSearch(this) { closeDrawer() } }

    private fun searchAnswers(q: String, appMatches: Int): List<DrawerView.Answer> = bitter.answers(q, appMatches)

    // ---------------------------------------------------------------- drawer and folders

    private var drawerAnim: android.animation.ValueAnimator? = null
    private val flingSpeed by lazy { Pixel.dp(this, 500f) }

    /** How far the drawer travels on its way in. It also fades, so it needn't cross the whole screen. */
    private fun drawerTravel() = (root.height * 0.45f).coerceAtLeast(1f)

    /** Place the drawer at [progress]: 0 hidden, 1 open. Home recedes a little behind it. */
    private fun setDrawerProgress(progress: Float) {
        val p = progress.coerceIn(0f, 1f)
        drawer.translationY = drawerTravel() * (1f - p)
        drawer.alpha = p
        val scale = 1f - 0.05f * p
        workspace.scaleX = scale
        workspace.scaleY = scale
        for (v in listOf(workspace, dock, dots, header)) v.alpha = 1f - 0.6f * p
        homeSearch.alpha = 1f - p
        homeBar.alpha = 1f - p
        Pixel.barIcons(window, p > 0.5f)
    }

    private fun drawerProgress() = drawer.alpha

    private fun prepareDrawer() {
        drawerAnim?.cancel()
        if (drawer.visibility == View.VISIBLE) return
        Sounds.play(this, "sfx_drawer", volume = 0.45f)
        menu.dismiss()
        drawer.cellHeight = Pixel.dpi(this, prefs.iconDp() + 40)
        drawer.open(visibleApps())
        setDrawerProgress(0f)
        drawer.visibility = View.VISIBLE
    }

    /** The finger is pulling the drawer up from home: it follows exactly. */
    private fun dragDrawer(px: Float) {
        prepareDrawer()
        setDrawerProgress(px / drawerTravel())
    }

    /** Let go: open if it went far enough or was flung up, otherwise slide back. */
    private fun releaseDrawer(velocityY: Float) {
        val open = velocityY < -flingSpeed || (velocityY < flingSpeed && drawerProgress() > 0.3f)
        settleDrawer(if (open) 1f else 0f, kotlin.math.abs(velocityY))
    }

    /** Finish the drawer's journey from wherever it is, at a speed that matches the finger. */
    private fun settleDrawer(target: Float, velocity: Float) {
        drawerAnim?.cancel()
        val from = drawerProgress()
        if (target == 1f && from < 1f) Haptics.buzz(this, Haptics.Moment.DRAWER)
        val done = {
            if (target == 0f) {
                drawer.visibility = View.GONE
                drawer.reset()
                setDrawerProgress(0f)
            } else if (prefs.drawerKeyboard) {
                drawer.showKeyboard()
            }
        }
        if (!Pixel.motion(this) || from == target) {
            setDrawerProgress(target)
            done()
            return
        }
        val travel = drawerTravel()
        drawerAnim = android.animation.ValueAnimator.ofFloat(from, target).apply {
            duration = Ease.finishDuration(kotlin.math.abs(target - from) * travel, travel, velocity)
            interpolator = if (target == 1f) Ease.move else Ease.exit
            addUpdateListener { setDrawerProgress(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) { if (!cancelled) done() }
            })
            start()
        }
    }

    private fun openDrawer() {
        prepareDrawer()
        settleDrawer(1f, 0f)
    }

    private fun closeDrawer() {
        if (drawer.visibility != View.VISIBLE) return
        drawer.hideKeyboard()
        settleDrawer(0f, 0f)
    }

    /** Gone at once, no animation (a drag is taking over). */
    private fun hideDrawerNow() {
        drawerAnim?.cancel()
        drawer.hideKeyboard()
        drawer.visibility = View.GONE
        drawer.reset()
        setDrawerProgress(0f)
    }

    private fun openFolder(folder: FolderItem) {
        openFolder = folder
        folderView.title.setText(folder.name)
        fillFolder(folder)
        folderView.visibility = View.VISIBLE
        if (Pixel.motion(this)) folderView.popIn()
    }

    /** (Re)lay the open folder's icons, dimming the one being dragged around inside it. */
    private fun fillFolder(folder: FolderItem) {
        val cell = Pixel.dpi(this, prefs.iconDp() + if (folder.labels) 40 else 20)
        folderView.setAccent(prefs.accent, folder.color)
        folderView.setInventory(folder.style == "bag")
        folderView.locked = prefs.layoutLocked
        folderView.setIcons(folder.apps.map { key -> AppIconView(this).also { bindIcon(it, key, Source.FOLDER, folder = folder) } }, cell)
        // Dragged to a new spot inside: that's the folder's order now (and its cover, if the first four changed).
        folderView.onReordered = { icons ->
            val order = icons.mapNotNull { it.tagItem as? AppKey }
            if (order != folder.apps && order.size == folder.apps.size) {
                folder.apps.clear()
                folder.apps.addAll(order)
                saveAndRebuild()
            }
        }
        folderView.onDragStart = { menu.dismiss() }
        // Dragged out past the edge: the folder closes and the same drag carries on to home or the dock.
        folderView.onDragLeave = { v ->
            val key = v.tagItem as? AppKey
            menu.dismiss()
            closeFolder()
            if (key != null) startDrag(v, DragInfo(Source.FOLDER, key, null, folder, -1, v))
        }
        refreshFolderDots(folder)
    }

    private fun refreshFolderDots(folder: FolderItem) {
        val with = if (prefs.dots) NotificationHub.appsWithDots() - prefs.dotsMuted else emptySet()
        folderView.icons().forEach { v -> (v.tagItem as? AppKey)?.let { v.hasDot = "${it.pkg}/${it.user}" in with } }
    }

    private fun closeFolder() {
        val folder = openFolder ?: return
        val name = folderView.title.text.toString().trim()
        if (name.isNotEmpty() && name != folder.name) {
            folder.name = name
            save()
            rebuild()
        }
        folderView.hideKeyboard()
        openFolder = null
        if (Pixel.motion(this)) folderView.popOut { folderView.visibility = View.GONE } else folderView.visibility = View.GONE
    }

    /** Swipe down on home: bitlauncher's pixel notifications, or the phone's own shade if chosen. */
    private fun openNotifications() {
        if (prefs.swipeDown == "shade") return openPhoneShade()
        menu.dismiss()
        notePanel.accent = prefs.accent
        notePanel.open()
    }

    /** A new notification while home is in front: a pixel card slides in at the top. */
    private fun showPopup(note: Note) {
        if (prefs.popups == "off" || notePanel.isOpen || !Popups.phoneInUse(this)) return
        popupLayer.removeAllViews()
        lateinit var card: PopupCard
        card = PopupCard(this, icons, note, prefs.accent) { popupLayer.removeView(card) }
        popupLayer.addView(card, FrameLayout.LayoutParams(minOf(root.width - Pixel.dpi(this, 20), Pixel.dpi(this, 480)).coerceAtLeast(1), -2, Gravity.CENTER_HORIZONTAL))
        card.show()
    }

    @Suppress("WrongConstant")
    private fun openPhoneShade() {
        try {
            val service = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(service)
        } catch (e: Exception) {
            Pixel.say(this, "This phone doesn't let launchers open notifications. Swipe down from the top edge instead.")
        }
    }

    // ---------------------------------------------------------------- menus

    private fun showHomeMenu(x: Float, y: Float) {
        // The page under the finger: the right one of a pair if it was on the right half.
        val page = workspace.currentPage + if (workspace.panes > 1 && x > workspace.width / 2f) 1 else 0
        val labelsHere = page !in layout.unlabelledPages
        val at = Rect(x.toInt(), y.toInt(), x.toInt(), y.toInt())
        val switchLayout = PixelMenu.Entry(if (mode == Shift.WORK) "Switch to Home layout" else "Switch to Work layout") {
            val next = if (mode == Shift.WORK) Shift.HOME else Shift.WORK
            Shift.hold(prefs, next)
            appliedPrefs = prefs.version
            switchMode(next)
        }
        if (prefs.layoutLocked) {
            menu.show(workspace, listOf(
                PixelMenu.Entry("Unlock layout") {
                    prefs.layoutLocked = false
                    folderView.locked = false
                    Pixel.say(this, "Layout unlocked.")
                },
                switchLayout,
                PixelMenu.Entry("Settings") { startActivity(Intent(this, SettingsActivity::class.java)) },
            ), at)
            return
        }
        menu.show(workspace, listOf(
            PixelMenu.Entry("Widgets") { showWidgetPicker() },
            PixelMenu.Entry("Pages") { openPages() },
            PixelMenu.Entry("Pick several icons") { startPicking(null) },
            PixelMenu.Entry("Lock layout") {
                prefs.layoutLocked = true
                folderView.locked = true
                Pixel.say(this, "Layout locked. Apps still open as normal.")
            },
            switchLayout,
            PixelMenu.Entry(if (labelsHere) "Hide labels on this page" else "Show labels on this page") {
                while (page >= layout.pages.size) layout.pages.add(mutableListOf())
                if (labelsHere) layout.unlabelledPages.add(page) else layout.unlabelledPages.remove(page)
                saveAndRebuild()
            },
            PixelMenu.Entry("Wallpaper") {
                try {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"))
                } catch (e: Exception) {
                    Pixel.say(this, "No wallpaper picker found on this phone.")
                }
            },
            PixelMenu.Entry("Settings") { startActivity(Intent(this, SettingsActivity::class.java)) },
        ), at)
    }

    /** True (and says so) if the layout is locked and can't be changed right now. */
    private fun locked(): Boolean {
        if (!prefs.layoutLocked) return false
        Pixel.say(this, "The layout is locked. Unlock it from the home screen's menu (hold empty space).")
        return true
    }

    private fun showAppMenu(view: AppIconView, key: AppKey, source: Source, item: Item?, folder: FolderItem?, dockIndex: Int) {
        val entries = mutableListOf<PixelMenu.Entry>()
        val pinned = PinnedShortcuts.isShortcut(key)
        if (!pinned) entries += shortcutEntries(key)
        if (prefs.layoutLocked) {
            // Locked: open its shortcuts or info, nothing that changes home.
            if (!pinned) entries += PixelMenu.Entry("App info") { apps.openAppInfo(key, null) }
            entries += PixelMenu.Entry("Layout locked") { locked() }
            menu.show(view, entries, view.iconRect())
            return
        }
        when (source) {
            Source.DRAWER -> {
                entries += PixelMenu.Entry("Add to home") {
                    val page = layout.placeAnywhere(AppItem(key, 0, 0), workspace.currentPage)
                    save()
                    closeDrawer()
                    rebuild()
                    workspace.snapTo(page)
                }
                entries += PixelMenu.Entry("Hide from drawer") {
                    prefs.hidden = prefs.hidden + key.id()
                    drawer.setApps(visibleApps())
                    Pixel.say(this, "${apps.label(key)} hidden. Show it again in Settings.")
                }
            }
            Source.HOME -> entries += PixelMenu.Entry("Swipe up action") {
                (item as? AppItem)?.let { showSwipeMenu(view, it) }
            }
            else -> {}
        }
        when (source) {
            Source.HOME -> entries += PixelMenu.Entry("Remove from home") {
                removing("${apps.label(key)} removed") { item?.let { layout.remove(it) } }
            }
            Source.DOCK -> entries += PixelMenu.Entry("Remove from dock") {
                removing("${apps.label(key)} removed from the dock") { layout.setDock(dockIndex, null) }
            }
            Source.FOLDER -> entries += if (folder?.cover == key && folder.style == "cover") PixelMenu.Entry("Stop using as cover") {
                folder.cover = null
                folder.style = "grid"
                saveAndRebuild()
            } else PixelMenu.Entry("Use as folder cover") {
                folder?.cover = key
                folder?.style = "cover"
                saveAndRebuild()
            }
            Source.DRAWER -> {}
        }
        if (source == Source.FOLDER) {
            entries += PixelMenu.Entry("Remove from folder") {
                closeFolder()
                removing("${apps.label(key)} taken out of ${folder!!.name}") { removeFromFolder(folder, key) }
            }
        }
        if (!pinned) {
            entries += PixelMenu.Entry("Open side by side…") { pickPartner(key) }
            if (source != Source.FOLDER) entries += PixelMenu.Entry("Make an app pair…") { pickPartner(key, keep = true) }
            lastPartner(key)?.let { other ->
                entries += PixelMenu.Entry("Open with ${apps.label(other)}") { launchPair(key, other) }
            }
        }
        if (source == Source.HOME) entries += PixelMenu.Entry("Pick several…") { startPicking(item) }
        val dotKey = "${key.pkg}/${key.user}"
        if (!pinned && prefs.dots) entries += PixelMenu.Entry(if (dotKey in prefs.dotsMuted) "Show its dots" else "No dots for this app") {
            val off = dotKey !in prefs.dotsMuted
            prefs.dotsMuted = if (off) prefs.dotsMuted + dotKey else prefs.dotsMuted - dotKey
            refreshDots()
            Pixel.say(this, "${apps.label(key)} ${if (off) "won't show dots" else "shows dots again"}.")
        }
        entries += PixelMenu.Entry("Edit name & icon") { showEditMenu(view, key) }
        entries += PixelMenu.Entry("App info") {
            if (pinned) {
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", key.pkg, null)))
                } catch (e: Exception) {
                    Pixel.say(this, "Couldn't open app info.")
                }
            } else {
                apps.openAppInfo(key, null)
            }
        }
        if (!pinned && canUninstall(key)) entries += PixelMenu.Entry("Uninstall") { uninstall(key) }
        menu.show(view, entries, view.iconRect())
    }

    /** The app's own shortcuts ("New message"). Android only allows this for the default home app. */
    private fun shortcutEntries(key: AppKey): List<PixelMenu.Entry> {
        val launcher = apps.launcher
        return try {
            if (!launcher.hasShortcutHostPermission()) return emptyList()
            val user = apps.userFor(key) ?: return emptyList()
            val query = LauncherApps.ShortcutQuery()
                .setPackage(key.pkg)
                .setActivity(apps.component(key))
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
            (launcher.getShortcuts(query, user) ?: emptyList())
                .filter { it.isEnabled }
                .sortedBy { (if (it.isDeclaredInManifest) 0 else 1000) + it.rank }
                .take(4)
                .map { sc ->
                    PixelMenu.Entry((sc.shortLabel ?: sc.id).toString()) {
                        try {
                            launcher.startShortcut(sc, null, null)
                        } catch (e: Exception) {
                            Pixel.say(this, "That shortcut couldn't be opened.")
                        }
                    }
                }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun canUninstall(key: AppKey): Boolean = try {
        val user = apps.userFor(key) ?: throw IllegalStateException("profile gone")
        val info = apps.launcher.getApplicationInfo(key.pkg, 0, user)
        info.flags and ApplicationInfo.FLAG_SYSTEM == 0 && key.pkg != packageName
    } catch (e: Exception) {
        false
    }

    private fun uninstall(key: AppKey) {
        if (Toggles.on(prefs, Toggles.BOSS)) {
            BossFight.show(this, apps.label(key), icons.get(key), prefs.accent) { uninstallNow(key) }
            return
        }
        uninstallNow(key)
    }

    private fun uninstallNow(key: AppKey) {
        try {
            startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", key.pkg, null))
                .putExtra(Intent.EXTRA_USER, apps.userFor(key)))
        } catch (e: Exception) {
            Pixel.say(this, "Couldn't start the uninstall for ${apps.label(key)}.")
        }
    }

    private fun removeFromFolder(folder: FolderItem, key: AppKey) {
        folder.apps.remove(key)
        layout.dissolveIfSmall(folder)
    }

    // ---------------------------------------------------------------- drag and drop

    private var dragTarget: DropTarget = DropTarget.None
    private var landed: Any? = null
    private val pageFlip = Runnable { flipPageDuringDrag() }
    private var flipDirection = 0

    internal sealed class DropTarget {
        object None : DropTarget()
        object Remove : DropTarget()
        class Dock(val slot: Int) : DropTarget()
        class Cell(val page: Int, val x: Int, val y: Int) : DropTarget()
    }

    private fun startDrag(view: View, info: DragInfo) {
        menu.dismiss()
        if (locked()) return
        val shadow = (view as? AppIconView)?.shadowBuilder() ?: View.DragShadowBuilder(view)
        if (info.source == Source.DRAWER) {
            // Hide at once: the search box would otherwise take the drop as text mid-animation.
            hideDrawerNow()
        }
        val started = view.startDragAndDrop(null, shadow, info, View.DRAG_FLAG_OPAQUE)
        if (!started) return
        if (info.source != Source.DRAWER) {
            removeBar.background = PanelDrawable(this, withAlpha(Pixel.PANEL, 230), Pixel.MUTED)
            removeBar.visibility = View.VISIBLE
        }
        if (info.source == Source.HOME || info.source == Source.DOCK) view.alpha = 0.25f
    }

    private fun onDrag(e: DragEvent): Boolean {
        val info = e.localState as? DragInfo ?: return false
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> return true
            DragEvent.ACTION_DRAG_LOCATION -> {
                dragTarget = targetAt(e.x, e.y, info)
                showTarget(dragTarget, info)
                val edge = Pixel.dp(this, 24f)
                val dir = when {
                    dragTarget is DropTarget.Cell && e.x < edge -> -1
                    dragTarget is DropTarget.Cell && e.x > root.width - edge -> 1
                    else -> 0
                }
                if (dir != flipDirection) {
                    flipDirection = dir
                    root.removeCallbacks(pageFlip)
                    if (dir != 0) root.postDelayed(pageFlip, 550)
                }
            }
            DragEvent.ACTION_DROP -> {
                landed = null
                val ok = drop(info, targetAt(e.x, e.y, info))
                if (ok && landed == null) landed = (info.item as? FolderItem) ?: info.singleApp()
                return ok
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                root.removeCallbacks(pageFlip)
                flipDirection = 0
                clearTargets()
                removeBar.visibility = View.GONE
                info.view?.alpha = 1f
                layout.trimEmptyPages()
                save()
                rebuild()
                landed?.let { tag -> root.post { hopLanded(tag) } }
                landed = null
                stepped.takeIf { it.isNotEmpty() }?.let { m -> root.post { slideAside(m) } }
                stepped = emptyList()
                undoAfterDrag?.let { showUndo(undoAfterDragText, it) }
                undoAfterDrag = null
            }
        }
        return true
    }

    /** What the last drop pushed aside. */
    private var stepped: List<HomeLayout.Moved> = emptyList()

    /** Show the icons that made room gliding from where they were. */
    private fun slideAside(moved: List<HomeLayout.Moved>) {
        if (!Pixel.motion(this)) return
        for (m in moved) {
            val page = workspace.page(layout.pages.indexOfFirst { it.contains(m.item) }) ?: continue
            val v = (0 until page.childCount).map { page.getChildAt(it) }
                .firstOrNull { (it.layoutParams as? CellParams)?.let { p -> p.x == m.item.x && p.y == m.item.y } == true } ?: continue
            v.translationX = (m.fromX - m.item.x) * page.cellWidth()
            v.translationY = (m.fromY - m.item.y) * page.cellHeight()
            v.animate().translationX(0f).translationY(0f).setDuration(280).setInterpolator(Ease.move).start()
        }
    }

    private fun flipPageDuringDrag() {
        val next = workspace.currentPage + flipDirection * workspace.panes
        if (next < 0) return
        // Dragging past the last screen makes a new one (a page, or a pair of pages).
        while (next + workspace.panes > workspace.pageCount) workspace.addView(CellLayout(this, layout.cols(), layout.rows()))
        dots.count = workspace.screenCount
        workspace.snapTo(next)
        root.postDelayed(pageFlip, 900)
    }

    private fun targetAt(x: Float, y: Float, info: DragInfo): DropTarget {
        if (removeBar.visibility == View.VISIBLE && y < removeBar.bottom) return DropTarget.Remove
        if (y >= dock.top && y <= dock.bottom) return DropTarget.Dock(dock.slotAt(x - dock.left))
        val rootLoc = IntArray(2)
        root.getLocationInWindow(rootLoc)
        val loc = IntArray(2)
        // With two pages on screen, the one under the finger (or the nearer one, over the gutter).
        val index = workspace.visiblePages().minByOrNull { i ->
            val p = workspace.page(i)!!
            p.getLocationInWindow(loc)
            val left = loc[0] - rootLoc[0]
            when {
                x < left -> left - x
                x > left + p.width -> x - left - p.width
                else -> 0f
            }
        } ?: return DropTarget.None
        val page = workspace.page(index)!!
        page.getLocationInWindow(loc)
        val px = (x - (loc[0] - rootLoc[0])).coerceIn(0f, page.width - 1f)
        val py = y - (loc[1] - rootLoc[1])
        if (py < 0 || py > page.height) return DropTarget.None
        var (cx, cy) = page.cellAt(px, py)
        val (w, h) = info.size
        cx = (cx - (w - 1) / 2).coerceIn(0, layout.cols() - w)
        cy = (cy - (h - 1) / 2).coerceIn(0, layout.rows() - h)
        return DropTarget.Cell(index, cx, cy)
    }

    private fun showTarget(target: DropTarget, info: DragInfo) {
        val accent = prefs.accent
        removeBar.setTextColor(if (target is DropTarget.Remove) accent else Pixel.INK)
        for (i in 0 until workspace.pageCount) {
            val page = workspace.page(i) ?: continue
            if (target is DropTarget.Cell && target.page == i) {
                val (w, h) = info.size
                page.showDropHint(target.x, target.y, w, h, accent)
            } else {
                page.clearDropHint()
            }
        }
        dock.highlight = target is DropTarget.Dock
        dock.invalidate()
    }

    private fun clearTargets() {
        for (i in 0 until workspace.pageCount) workspace.page(i)?.clearDropHint()
        dock.highlight = false
        dock.invalidate()
    }

    /** The dragged app, if what's being dragged is a single app. */
    private fun DragInfo.singleApp(): AppKey? = when {
        item is AppItem -> item.app
        item == null -> app
        else -> null
    }

    /** Take the dragged thing out of where it came from. */
    private fun removeFromSource(info: DragInfo) {
        when (info.source) {
            Source.HOME -> info.item?.let { layout.remove(it) }
            Source.DOCK -> if (info.dockIndex >= 0) layout.setDock(info.dockIndex, null)
            Source.FOLDER -> if (info.folder != null && info.app != null) removeFromFolder(info.folder, info.app)
            Source.DRAWER -> {}
        }
    }

    internal fun drop(info: DragInfo, target: DropTarget): Boolean {
        when (target) {
            DropTarget.None -> return false
            DropTarget.Remove -> {
                // The undo bar shows once the drag has finished (see ACTION_DRAG_ENDED).
                commitWidgetDeletes()
                undoAfterDrag = layout.toJson().toString()
                undoAfterDragText = when (val it = info.item) {
                    is WidgetItem -> "Widget removed"
                    is FolderItem -> "${it.name} removed"
                    else -> info.singleApp()?.let { "${apps.label(it)} removed" } ?: "Removed"
                }
                removeFromSource(info)
                (info.item as? WidgetItem)?.all()?.forEach { deleteWidgetLater(it.first) }
                return true
            }
            is DropTarget.Dock -> {
                val slot = target.slot
                val occupant = layout.dockItem(slot)
                val draggedFolder = info.item as? FolderItem
                val app = info.singleApp()
                if (draggedFolder == null && app == null) {
                    Pixel.say(this, "Only apps and folders fit in the dock.")
                    return false
                }
                // What goes in the slot: the same item if it was already one (keeps its settings).
                val piece: Item = draggedFolder ?: (info.item as? AppItem) ?: AppItem(app!!, slot, 0)
                when {
                    occupant === piece -> return false // dropped back where it was
                    occupant == null -> {
                        removeFromSource(info)
                        layout.setDock(slot, piece)
                    }
                    // Re-arranging the dock: the two swap.
                    info.source == Source.DOCK -> {
                        layout.setDock(info.dockIndex, occupant)
                        layout.setDock(slot, piece)
                    }
                    // From a folder onto a dock app: they trade places.
                    info.source == Source.FOLDER && occupant is AppItem && app != null && info.folder != null -> {
                        val folder = info.folder
                        val at = folder.apps.indexOf(app)
                        if (at < 0) return false
                        folder.apps[at] = occupant.app
                        layout.setDock(slot, AppItem(app, slot, 0))
                    }
                    // An app onto a dock app: a new folder, right there in the dock.
                    occupant is AppItem && app != null -> {
                        if (occupant.app == app) return false
                        removeFromSource(info)
                        val made = FolderItem(folderNameFor(listOf(occupant.app, app)), mutableListOf(occupant.app, app), slot, 0)
                        layout.setDock(slot, made)
                        landed = made
                    }
                    // An app onto a dock folder: in it goes.
                    occupant is FolderItem && app != null -> {
                        if (occupant === info.folder || occupant.apps.contains(app)) return false
                        removeFromSource(info)
                        unpair(occupant)
                        occupant.apps.add(app)
                        landed = occupant
                    }
                    else -> {
                        Pixel.say(this, "That dock spot is taken. Move what's there first.")
                        return false
                    }
                }
                return true
            }
            is DropTarget.Cell -> {
                while (target.page >= layout.pages.size) layout.pages.add(mutableListOf())
                val (w, h) = info.size
                val moving = info.item
                val occupant = layout.itemAt(target.page, target.x, target.y)?.takeIf { it !== moving }
                val app = info.singleApp()
                when {
                    layout.isFree(target.page, target.x, target.y, w, h, moving) -> {
                        removeFromSource(info)
                        val item = moving ?: AppItem(app!!, 0, 0)
                        item.x = target.x
                        item.y = target.y
                        layout.pages[target.page].add(item)
                    }
                    occupant is AppItem && app != null && w == 1 -> {
                        if (occupant.app == app) return false
                        removeFromSource(info)
                        val page = layout.pages[target.page]
                        page.remove(occupant)
                        val made = FolderItem(folderNameFor(listOf(occupant.app, app)), mutableListOf(occupant.app, app), occupant.x, occupant.y)
                        page.add(made)
                        landed = made
                    }
                    occupant is FolderItem && app != null -> {
                        if (occupant === info.folder || occupant.apps.contains(app)) return false
                        removeFromSource(info)
                        unpair(occupant)
                        occupant.apps.add(app)
                        landed = occupant
                    }
                    // One icon on a widget: it goes right beside the widget.
                    occupant is WidgetItem && w == 1 && h == 1 -> {
                        val spot = layout.nearestFree(target.page, target.x, target.y, ignore = setOfNotNull(moving))
                        if (spot == null) {
                            Pixel.say(this, "That page is full.")
                            return false
                        }
                        removeFromSource(info)
                        val item = moving ?: AppItem(app!!, 0, 0)
                        item.x = spot.first
                        item.y = spot.second
                        layout.pages[target.page].add(item)
                    }
                    // Anything else: what's there steps aside.
                    else -> {
                        val moved = moving?.let { layout.makeRoom(target.page, target.x, target.y, w, h, it) }
                        if (moved == null || moving == null) {
                            Pixel.say(this, "There isn't enough room on that page.")
                            return false
                        }
                        removeFromSource(info)
                        moving.x = target.x
                        moving.y = target.y
                        layout.pages[target.page].add(moving)
                        stepped = moved
                    }
                }
                return true
            }
        }
    }

    // ---------------------------------------------------------------- widgets

    private fun widgetView(item: WidgetItem): View {
        widgetViews[item.widgetId]?.let {
            it.tagItem = item
            return it
        }
        val info = widgetManager.getAppWidgetInfo(item.widgetId)
        if (info == null) {
            // The app that made this widget is gone. Say so; long-press removes it.
            return Pixel.label(this, "WIDGET UNAVAILABLE\nHOLD TO REMOVE", 9f, Pixel.MUTED).apply {
                gravity = Gravity.CENTER
                background = PanelDrawable(context, withAlpha(Pixel.PANEL, 200), Pixel.MUTED)
                setOnLongClickListener {
                    menu.show(this, listOf(PixelMenu.Entry("Remove") {
                        removing("Widget removed") {
                            this@LauncherActivity.layout.remove(item)
                            item.all().forEach { deleteWidgetLater(it.first) }
                        }
                    }))
                    true
                }
            }
        }
        val view = hostView(item.widgetId)!!
        view.tagItem = item
        view.onLongPress = { showWidgetMenu(it, item) }
        view.onDragOut = { v -> startDrag(v, DragInfo(Source.HOME, item = item, view = v)) }
        return view
    }

    /** The hosted view for one widget id, made once and kept. Null if its app is gone. */
    private fun hostView(id: Int): PixelWidgetView? {
        widgetViews[id]?.let { return it }
        val info = widgetManager.getAppWidgetInfo(id) ?: return null
        return (widgetHost.createView(this, id, info) as PixelWidgetView).also { widgetViews[id] = it }
    }

    /** A stack: every widget in it, one showing, flipped by swiping up and down on it. */
    private fun stackView(item: WidgetItem): View {
        val stack = StackView(this)
        stack.tag = item
        stack.accent = prefs.accent
        val pages = item.all().map { (id, _) ->
            val v: View = hostView(id)?.also { hv ->
                hv.tagItem = item
                hv.onLongPress = { showWidgetMenu(it, item, id) }
                hv.onDragOut = { startDrag(stack, DragInfo(Source.HOME, item = item, view = stack)) }
            } ?: Pixel.label(this, "WIDGET UNAVAILABLE\nHOLD TO REMOVE", 9f, Pixel.MUTED).apply {
                gravity = Gravity.CENTER
                background = PanelDrawable(context, withAlpha(Pixel.PANEL, 200), Pixel.MUTED)
                setOnLongClickListener { showWidgetMenu(this, item, id); true }
            }
            (v.parent as? ViewGroup)?.removeView(v)
            v
        }
        stack.setPages(pages, item.showing)
        stack.onFlip = { i ->
            item.showing = i
            save()
        }
        return stack
    }

    /** [shownId] is the widget the finger is on (for stacks: the one showing). */
    private fun showWidgetMenu(view: View, item: WidgetItem, shownId: Int = item.widgetId) {
        if (locked()) return
        val entries = mutableListOf(
            PixelMenu.Entry("Resize") { startResize(item) },
            PixelMenu.Entry("Stack another widget") {
                widgetForStack = item
                showWidgetPicker()
            },
        )
        if (item.isStack) {
            entries += PixelMenu.Entry("Remove this one") {
                removing("Widget taken off the stack") {
                    item.without(shownId)?.let { layout.replace(item, it) }
                    deleteWidgetLater(shownId)
                }
            }
            entries += PixelMenu.Entry("Remove whole stack") {
                removing("Stack removed") {
                    layout.remove(item)
                    item.all().forEach { deleteWidgetLater(it.first) }
                }
            }
        } else {
            entries += PixelMenu.Entry("Remove") {
                removing("Widget removed") {
                    layout.remove(item)
                    item.all().forEach { deleteWidgetLater(it.first) }
                }
            }
        }
        menu.show(view, entries)
    }

    /** The stack under (x, y) in the workspace, as a way to flip it. */
    private fun stackFlipAt(x: Float, y: Float): ((Int) -> Unit)? {
        val wsLoc = IntArray(2)
        workspace.getLocationInWindow(wsLoc)
        val loc = IntArray(2)
        for (i in workspace.visiblePages()) {
            val page = workspace.page(i) ?: continue
            for (j in 0 until page.childCount) {
                val v = page.getChildAt(j) as? StackView ?: continue
                v.getLocationInWindow(loc)
                val left = loc[0] - wsLoc[0]
                val top = loc[1] - wsLoc[1]
                if (x >= left && x <= left + v.width && y >= top && y <= top + v.height) return { dir -> v.flip(dir) }
            }
        }
        return null
    }

    private fun cellSize(): Pair<Float, Float> {
        val page = workspace.page(workspace.currentPage)
        val cw = page?.cellWidth()?.takeIf { it > 0 } ?: (root.width / layout.cols().toFloat())
        val ch = page?.cellHeight()?.takeIf { it > 0 } ?: (root.height * 0.7f / layout.rows())
        return cw to ch
    }

    /** How many cells a widget needs by default. */
    private fun defaultCells(info: AppWidgetProviderInfo): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0 && info.targetCellHeight > 0) {
            return info.targetCellWidth.coerceAtMost(layout.cols()) to info.targetCellHeight.coerceAtMost(layout.rows())
        }
        val (cw, ch) = cellSize()
        val w = ceil(info.minWidth / cw).toInt().coerceIn(1, layout.cols())
        val h = ceil(info.minHeight / ch).toInt().coerceIn(1, layout.rows())
        return w to h
    }

    private fun minCells(info: AppWidgetProviderInfo?): Pair<Int, Int> {
        if (info == null) return 1 to 1
        val (cw, ch) = cellSize()
        val mw = if (info.minResizeWidth > 0) info.minResizeWidth else info.minWidth
        val mh = if (info.minResizeHeight > 0) info.minResizeHeight else info.minHeight
        val resizable = info.resizeMode
        val w = if (resizable and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0) ceil(mw / cw).toInt() else defaultCells(info).first
        val h = if (resizable and AppWidgetProviderInfo.RESIZE_VERTICAL != 0) ceil(mh / ch).toInt() else defaultCells(info).second
        return w.coerceAtLeast(1) to h.coerceAtLeast(1)
    }

    private fun showWidgetPicker() {
        val users = getSystemService(android.os.UserManager::class.java).userProfiles
        val providers = users.flatMap { widgetManager.getInstalledProvidersForProfile(it) }
        if (providers.isEmpty()) {
            Pixel.say(this, "None of your apps offer widgets.")
            return
        }
        WidgetPicker(this, prefs.accent, providers, { defaultCells(it) }, cellSize(), icons) { addWidget(it) }.show()
    }

    private fun addWidget(info: AppWidgetProviderInfo) {
        val id = widgetHost.allocateAppWidgetId()
        pendingWidget = info
        pendingWidgetId = id
        val allowed = try {
            widgetManager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)
        } catch (e: Exception) {
            false
        }
        if (allowed) {
            configureWidget()
        } else {
            val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            @Suppress("DEPRECATION")
            startActivityForResult(ask, REQ_BIND)
        }
    }

    private fun configureWidget() {
        val info = pendingWidget ?: return
        if (info.configure != null) {
            try {
                widgetHost.startAppWidgetConfigureActivityForResult(this, pendingWidgetId, 0, REQ_CONFIG, null)
                return
            } catch (e: Exception) {
                // No usable setup screen: place it with its defaults.
            }
        }
        placeWidget()
    }

    private fun placeWidget() {
        val info = pendingWidget ?: return
        widgetForStack?.let { target ->
            widgetForStack = null
            layout.replace(target, target.with(pendingWidgetId, info.provider.flattenToString()))
            pendingWidget = null
            pendingWidgetId = -1
            saveAndRebuild()
            return
        }
        if (widgetForToday) {
            widgetForToday = false
            val (_, h) = defaultCells(info)
            val hDp = ((h * cellSize().second) / resources.displayMetrics.density).toInt().coerceIn(80, 400)
            prefs.todayWidgets = prefs.todayWidgets + Triple(pendingWidgetId, info.provider.flattenToString(), hDp)
            pendingWidget = null
            pendingWidgetId = -1
            renderToday()
            return
        }
        val (w, h) = defaultCells(info)
        val item = WidgetItem(pendingWidgetId, info.provider.flattenToString(), 0, 0, w, h)
        val page = layout.placeAnywhere(item, workspace.currentPage)
        pendingWidget = null
        pendingWidgetId = -1
        save()
        rebuild()
        workspace.snapTo(page)
    }

    private fun cancelWidget() {
        widgetForToday = false
        widgetForStack = null
        if (pendingWidgetId != -1) widgetHost.deleteAppWidgetId(pendingWidgetId)
        pendingWidget = null
        pendingWidgetId = -1
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PHOTOS) {
            if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED && !OnThisDay.allowed(this)) Pixel.say(this, "On this day stays empty: bitlauncher wasn't allowed to see photos.")
            if (today.visibility == View.VISIBLE) renderToday()
        }
        if (requestCode == REQ_CALENDAR) {
            if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) Pixel.say(this, "Calendar stays hidden: bitlauncher wasn't allowed to read it.")
            if (today.visibility == View.VISIBLE) renderToday()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        HiddenVault.onResult(requestCode, resultCode == RESULT_OK)
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK) configureWidget() else {
                cancelWidget()
                Pixel.say(this, "The widget wasn't added because permission was declined.")
            }
            REQ_CONFIG -> if (resultCode == RESULT_OK) placeWidget() else cancelWidget()
            REQ_ICON -> data?.data?.takeIf { resultCode == RESULT_OK }?.let { useIconFrom(it) }
        }
    }

    private var changedAt = 0L

    private fun save() {
        changedAt = System.currentTimeMillis()
        store.saveSoon(layout) {
            runOnUiThread { Pixel.say(this, "Couldn't save your home screen layout. The phone may be out of space.") }
        }
    }

    // ---------------------------------------------------------------- fun

    /** Re-apply the fun toggles: pet, ambience. Called on resume and each minute. */
    private fun updateFun() {
        val night = scene.isNightNow
        pet.visibility = if (Toggles.on(prefs, Toggles.PET)) View.VISIBLE else View.GONE
        pet.kind = Pets.kind(prefs.petKind)
        pet.coat = Pets.coat(pet.kind, prefs.petCoat)
        pet.hopsApps = Toggles.on(prefs, Toggles.PET_HOPS)
        pet.night = night
        val loop = if (Toggles.on(prefs, Toggles.AMBIENCE) && Popups.homeShowing && !attracting)
            Ambience.pick(prefs.scene, scene.sky, night, Seasons.now()) else null
        ambience.set(loop)
        if (!Toggles.on(prefs, Toggles.SOUND)) tts?.stop()
    }

    /** The dock's icons, left to right. */
    private fun dockApps(): List<AppIconView> =
        (0 until dock.childCount).map { dock.getChildAt(it) }.filterIsInstance<AppIconView>()
            .sortedBy { (it.layoutParams as CellParams).x }

    /** The pet has landed on [icon]: the icon plays along. */
    private fun petPlays(icon: View) {
        if (!Pixel.motion(this)) return
        icon.animate().cancel()
        icon.pivotX = icon.width / 2f
        icon.pivotY = icon.height.toFloat()
        if (pet.kind.flies) {
            // A puff of fire: it shakes and glows for a moment.
            icon.animate().rotation(-8f).setDuration(60).withEndAction {
                icon.animate().rotation(8f).setDuration(80).withEndAction {
                    icon.animate().rotation(-4f).setDuration(70).withEndAction {
                        icon.animate().rotation(0f).setDuration(70).start()
                    }.start()
                }.start()
            }.start()
            if (kotlin.random.Random.nextInt(3) == 0) Sounds.play(this, pet.kind.sound, volume = 0.35f)
        } else {
            // Landed on: a squash, then a little bounce back.
            icon.animate().scaleY(0.84f).scaleX(1.08f).setDuration(70).withEndAction {
                icon.animate().scaleY(1f).scaleX(1f).setDuration(220).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
            }.start()
        }
    }

    /** A notification came in: if its app is on the dock, the pet goes to see. */
    private fun petSees(note: Note) {
        val i = if (Toggles.on(prefs, Toggles.PET_VISITS)) dockApps().indexOfFirst { v ->
            when (val t = v.tagItem) {
                is AppKey -> t.pkg == note.pkg
                is FolderItem -> t.apps.any { it.pkg == note.pkg }
                else -> false
            }
        } else -1
        if (i >= 0) pet.visit(i) else pet.hop()
    }

    private fun minuteFun() {
        updateFun()
        // Under a full moon the wolf on the hill howls, now and then.
        if (scene.fx.wolf && kotlin.random.Random.nextInt(12) == 0) Sounds.play(this, "sfx_howl", Toggles.AMBIENCE, 0.4f)
    }

    private fun sceneEvent(e: String) {
        Trophies.sceneEvent(this, e)
        when (e) {
            "train" -> {
                if (::pet.isInitialized) pet.watch()
                if (prefs.scene == "railway" && Popups.homeShowing) {
                    if (Toggles.on(prefs, Toggles.ANNOUNCER) && Sounds.play(this, "sfx_station", Toggles.ANNOUNCER, 0.5f)) {
                        val lines = listOf("voice_announce1", "voice_announce2", "voice_announce3").filter { Sounds.res(this, it) != 0 }
                        if (lines.isNotEmpty()) root.postDelayed({ Sounds.play(this, lines.random(), Toggles.ANNOUNCER, 0.7f) }, 2400)
                    } else Sounds.play(this, "sfx_horn", Toggles.AMBIENCE, 0.3f)
                }
            }
            "star" -> if (::pet.isInitialized) pet.chase()
        }
    }

    private val batteryWatch = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) = onBattery(intent)
    }

    private fun onBattery(intent: Intent) {
        val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        charging = intent.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
        val pct = if (level < 0) 100 else level * 100 / scale
        if (pct <= 15 && !charging && !lowHpSaid) lowHpSaid = Sounds.play(this, "voice_lowhp", Toggles.VOICE, 0.8f) || true
        if (charging || pct > 20) lowHpSaid = false
        if (!charging && attracting) stopAttract()
    }

    // Attract mode: charging and left alone on home, the scene plays itself.

    private val attractCheck = object : Runnable {
        override fun run() {
            if (!Popups.homeShowing) return
            val idle = android.os.SystemClock.uptimeMillis() - lastTouch
            if (!attracting && charging && idle > 60_000 && Toggles.on(prefs, Toggles.ATTRACT) && prefs.scene != "none" &&
                drawer.visibility != View.VISIBLE && today.visibility != View.VISIBLE && !notePanel.isOpen && openFolder == null) startAttract()
            root.postDelayed(this, 15_000)
        }
    }

    private var attractStep = 0
    private val attractCycle = object : Runnable {
        override fun run() {
            if (!attracting) return
            scene.timeOfDay = listOf("dawn", "day", "dusk", "night")[attractStep % 4]
            if (attractStep % 2 == 0) scene.startTrain()
            scene.maybeVisit(1)
            attractStep++
            root.postDelayed(this, 7000)
        }
    }

    private val attractBlink = object : Runnable {
        override fun run() {
            if (!attracting) return
            attractLabel.visibility = if (attractLabel.visibility == View.VISIBLE) View.INVISIBLE else View.VISIBLE
            root.postDelayed(this, 600)
        }
    }

    private fun startAttract() {
        attracting = true
        attractStep = 0
        for (v in listOf(workspace, dock, dots, header, homeSearch, pet)) v.animate().alpha(0.08f).setDuration(600).start()
        if (!::attractLabel.isInitialized) {
            attractLabel = Pixel.label(this, "PRESS ANY BUTTON", 13f, Pixel.WALL_INK).apply {
                gravity = Gravity.CENTER
                setShadowLayer(0.01f, Pixel.dp(context, 2f), Pixel.dp(context, 2f), Pixel.SHADOW)
            }
            root.addView(attractLabel, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        }
        attractLabel.visibility = View.VISIBLE
        ambience.stop()
        Trophies.earn(this, "coin")
        root.post(attractCycle)
        root.postDelayed(attractBlink, 600)
    }

    private fun stopAttract() {
        attracting = false
        root.removeCallbacks(attractCycle)
        root.removeCallbacks(attractBlink)
        if (::attractLabel.isInitialized) attractLabel.visibility = View.GONE
        for (v in listOf(workspace, dock, dots, header, homeSearch, pet)) v.animate().alpha(1f).setDuration(250).start()
        applyScene()
        updateFun()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        lastTouch = android.os.SystemClock.uptimeMillis()
        if (e.actionMasked == MotionEvent.ACTION_DOWN && attracting) {
            // The touch that wakes it is only that: it doesn't also open something.
            stopAttract()
            swallowing = true
        }
        if (swallowing) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) swallowing = false
            return true
        }
        if (clockPad(e)) return true
        return super.dispatchTouchEvent(e)
    }

    // The cheat pad: swipes and taps that start on the home clock, when cheat codes are on.

    private val padHold = Runnable {
        if (padActive) {
            padHeld = true
            brief()
        }
    }

    private fun clockPad(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                padActive = false
                if (!Toggles.on(prefs, Toggles.CHEATS) || header.visibility != View.VISIBLE || header.alpha < 0.9f) return false
                if (drawer.visibility == View.VISIBLE || today.visibility == View.VISIBLE || notePanel.isOpen || openFolder != null) return false
                val r = Rect()
                if (!clock.getGlobalVisibleRect(r) || !r.contains(e.rawX.toInt(), e.rawY.toInt())) return false
                padActive = true
                padHeld = false
                padX = e.rawX
                padY = e.rawY
                root.postDelayed(padHold, 600)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!padActive) return false
                if (kotlin.math.hypot(e.rawX - padX, e.rawY - padY) > Pixel.dp(this, 12f)) root.removeCallbacks(padHold)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!padActive) return false
                padActive = false
                root.removeCallbacks(padHold)
                if (padHeld || e.actionMasked == MotionEvent.ACTION_CANCEL) return true
                val dx = e.rawX - padX
                val dy = e.rawY - padY
                val far = Pixel.dp(this, 36f)
                val input = when {
                    kotlin.math.hypot(dx, dy) < far -> 'T'
                    kotlin.math.abs(dy) > kotlin.math.abs(dx) -> if (dy < 0) 'U' else 'D'
                    else -> if (dx < 0) 'L' else 'R'
                }
                cheatInput(input)
                return true
            }
        }
        return padActive
    }

    /** Up up down down left right left right, tap tap. Anything off the code does what it normally would. */
    internal fun cheatInput(input: Char) {
        val code = "UUDDLRLRTT"
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastCheatInput > 4000) cheat = ""
        lastCheatInput = now
        val next = cheat + input
        if (code.startsWith(next)) {
            cheat = next
            if (next == code) {
                cheat = ""
                cheatUnlocked()
            } else Sounds.play(this, "sfx_page", volume = 0.3f)
            return
        }
        cheat = if (input == 'U') "U" else ""
        when (input) {
            'T' -> clock.performClick()
            'D' -> gesture(prefs.gestureDown)
            'L' -> workspace.snapTo((workspace.currentPage + workspace.panes).coerceAtMost(workspace.pageCount - 1))
            'R' -> workspace.snapTo((workspace.currentPage - workspace.panes).coerceAtLeast(0))
        }
    }

    private fun cheatUnlocked() {
        prefs.goldTrain = !prefs.goldTrain
        scene.goldTrain = prefs.goldTrain
        Sounds.play(this, "sfx_cheat", volume = 0.7f)
        Trophies.earn(this, "cheater")
        Pixel.say(this, if (prefs.goldTrain) "Cheat on: gold train." else "Cheat off: the gold train goes back to the yard.")
        if (prefs.goldTrain && prefs.scene == "railway") scene.startTrain()
    }

    // The morning brief: hold the clock.

    private fun brief() {
        if (!Toggles.on(prefs, Toggles.BRIEF)) return
        Sounds.whyQuiet(this)?.let { Pixel.say(this, "No brief: $it"); return }
        val text = briefText()
        val ready = tts
        if (ready != null) {
            ready.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "brief")
            return
        }
        tts = android.speech.tts.TextToSpeech(this) { status ->
            if (status == android.speech.tts.TextToSpeech.SUCCESS) tts?.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "brief")
            else Pixel.say(this, "This phone has no speaking voice installed. Add one in Settings, Accessibility, Text-to-speech.")
        }
    }

    internal fun briefText(now: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
        val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val hello = when (hour) {
            in 4..11 -> "Good morning."
            in 12..17 -> "Good afternoon."
            else -> "Good evening."
        }
        val time = android.text.format.DateFormat.getTimeFormat(this).format(cal.time)
        val date = java.text.SimpleDateFormat("EEEE, MMMM d", java.util.Locale.getDefault()).format(cal.time)
        val parts = mutableListOf("$hello It's $time on $date.")
        lastWeather?.let { w ->
            fun t(c: Double) = Math.round(if (prefs.fahrenheit) c * 9 / 5 + 32 else c)
            parts += "It's ${t(w.tempC)} degrees and ${WeatherCodes.describe(w.code).lowercase()}, with a high of ${t(w.highC)} and a low of ${t(w.lowC)}."
        }
        val next = CalendarSource.upcoming(this, 1).firstOrNull()
        if (next != null) parts += "Next: ${next.title}, ${CalendarSource.whenText(this, next, now)}."
        else if (CalendarSource.hasPermission(this)) parts += "Nothing on your calendar."
        return parts.joinToString(" ")
    }

    // Trophy banner.

    private fun showTrophy(t: Trophies.Trophy) {
        if (!::trophyLayer.isInitialized) {
            trophyLayer = FrameLayout(this)
            root.addView(trophyLayer, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        }
        Sounds.play(this, "sfx_trophy", volume = 0.6f)
        trophyLayer.removeAllViews()
        val banner = android.widget.LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val p = Pixel.dpi(context, 12)
            setPadding(p, p, p, p)
            background = PanelDrawable(context, Pixel.PANEL, prefs.accent)
            addView(TrophyIcon(context, true), android.widget.LinearLayout.LayoutParams(Pixel.dpi(context, 30), Pixel.dpi(context, 30)))
            addView(android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(Pixel.dpi(context, 12), 0, 0, 0)
                addView(Pixel.label(context, "TROPHY UNLOCKED", 8f, prefs.accent))
                addView(Pixel.label(context, t.name, 12f, Pixel.INK))
                addView(Pixel.label(context, t.how, 8f, Pixel.MUTED))
            })
        }
        trophyLayer.addView(banner, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL).apply { topMargin = insetTop + Pixel.dpi(this@LauncherActivity, 8) })
        banner.translationY = -Pixel.dp(this, 120f)
        banner.animate().translationY(0f).setDuration(260).withEndAction {
            banner.animate().translationY(-Pixel.dp(this, 160f)).setStartDelay(3200).setDuration(260).withEndAction { trophyLayer.removeView(banner) }.start()
        }.start()
    }

    companion object {
        /** How long the first app of a pair gets before the second opens beside it. */
        const val PAIR_DELAY_MS = 450L
        const val TABLETOP_COLS = 5
        const val PET_STRIP_DP = 84
        private const val REQ_BIND = 11
        private const val REQ_CONFIG = 12
        private const val REQ_ICON = 13
        private const val REQ_CALENDAR = 14
        private const val REQ_PHOTOS = 15
    }
}
