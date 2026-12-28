package com.hootywhooo86.bitlauncher

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Everything you can change, on one screen. Built in code: no layout inflation, no libraries. */
class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var body: LinearLayout
    private lateinit var scroller: ScrollView
    private val sections = HashMap<String, View>()

    /** The page that's open, by title; null is the menu of pages. */
    private var page: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Pixel.load(this)
        prefs = Prefs(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).also { scroller = it }.apply {
            addView(body)
            setBackgroundColor(Pixel.BG)
            setOnApplyWindowInsetsListener { v, insets ->
                val (top, bottom) = if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars())
                    bars.top to bars.bottom
                } else {
                    @Suppress("DEPRECATION")
                    insets.systemWindowInsetTop to insets.systemWindowInsetBottom
                }
                val p = Pixel.dpi(context, 20)
                body.setPadding(p, top + p, p, bottom + p)
                insets
            }
        }
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        setContentView(scroll)
        Pixel.barIcons(window)
        page = savedInstanceState?.getString("page") ?: intent.getStringExtra(EXTRA_PAGE)
        render()
        if (savedInstanceState == null) landing = intent.getStringExtra(EXTRA_SECTION)
        handleSignInReturn(intent)
    }

    /** The section to show as the screen appears. */
    private var landing: String? = null

    override fun onPause() {
        super.onPause()
        Chimes.stopPreview()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("page", page) // a theme change recreates the screen; stay on the same page
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (page == WORDS_PAGE || page == SHORTCUTS_PAGE) openPage("KEYBOARD")
        else if (page != null) openPage(null) else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun openPage(title: String?) {
        Chimes.stopPreview()
        page = title
        render()
        scroller.scrollTo(0, 0)
    }

    /** A page on the menu: its name, what's in it, and an arrow. */
    private fun pageButton(p: Page, accent: Int): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        val pad = Pixel.dpi(context, 14)
        setPadding(pad, pad, pad, pad + Pixel.dpi(context, 2))
        background = PanelDrawable(context, Pixel.PANEL, Pixel.MUTED)
        isClickable = true
        setOnClickListener { openPage(p.title) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(Pixel.label(context, p.title, 11f, accent))
            addView(TextView(context).apply {
                text = p.about
                setTextColor(Pixel.MUTED)
                textSize = 12f
                setPadding(0, Pixel.dpi(context, 4), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Pixel.label(context, ">", 14f, Pixel.INK))
    }

    override fun onResume() {
        super.onResume()
        render() // the default-home row changes after the system dialog
        landing?.let(::jumpTo)
        landing = null
    }

    private fun render() {
        body.removeAllViews()
        sections.clear()
        val accent = prefs.accent
        val open = pages.firstOrNull { it.title == page }
        if (page == WORDS_PAGE) {
            body.addView(Pixel.button(this, "< KEYBOARD", accent) { openPage("KEYBOARD") }.full())
            body.addView(Pixel.label(this, WORDS_PAGE, 16f, accent).apply { setPadding(0, Pixel.dpi(context, 16), 0, 0) })
            wordsPage(accent)
            return
        }
        if (page == SHORTCUTS_PAGE) {
            body.addView(Pixel.button(this, "< KEYBOARD", accent) { openPage("KEYBOARD") }.full())
            body.addView(Pixel.label(this, SHORTCUTS_PAGE, 16f, accent).apply { setPadding(0, Pixel.dpi(context, 16), 0, 0) })
            shortcutsPage(accent)
            return
        }

        if (open == null) {
            body.addView(Pixel.label(this, "BITLAUNCHER", 18f, accent))
            body.addView(note("Settings"))
            if (!isDefaultHome()) {
                section("HOME APP")
                body.addView(note("bitlauncher isn't your home app yet. Set it so the Home button comes here."))
                body.addView(Pixel.button(this, "SET AS HOME APP", accent) { askToBeHome() }.full())
            }
            body.addView(View(this), LinearLayout.LayoutParams(-1, Pixel.dpi(this, 12)))
            for (p in pages) body.addView(pageButton(p, accent), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Pixel.dpi(this@SettingsActivity, 8) })
            return
        }
        body.addView(Pixel.button(this, "< SETTINGS", accent) { openPage(null) }.full())
        body.addView(Pixel.label(this, open.title, 16f, accent).apply { setPadding(0, Pixel.dpi(context, 16), 0, 0) })
        open.build(accent)
    }

    private class Page(val title: String, val about: String, val build: (Int) -> Unit)

    /** Your words: what the keyboard learned from you, to look over, forget or add to. */
    private fun wordsPage(accent: Int) {
        // The keyboard saves what it learns as it goes, so the saved list is the whole story.
        val learned = prefs.kbLearned.toMutableMap()
        fun save(m: Map<String, Int>) {
            prefs.kbLearned = m
            WordList.peek()?.setLearned(m)
            render()
        }
        body.addView(note("Words the keyboard didn't know that you've typed. A word becomes yours after ${WordList.KEEP} uses, or straight away when you undo a correction or add it here. Yours are never corrected and show up in suggestions. Kept on this phone only."))
        section("ADD A WORD")
        val box = android.widget.EditText(this).apply {
            hint = "A name, a nickname, slang"
            setHintTextColor(Pixel.MUTED)
            setTextColor(Pixel.INK)
            textSize = 15f
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = PanelDrawable(context, Pixel.PANEL, Pixel.MUTED, shadow = false)
            val p = Pixel.dpi(context, 10)
            setPadding(p, p, p, p)
        }
        body.addView(box, LinearLayout.LayoutParams(-1, -2))
        body.addView(Pixel.button(this, "ADD", accent) {
            val w = box.text.toString().trim()
            when {
                w.isEmpty() -> Pixel.say(this, "Type a word first.")
                w.any { !it.isLetter() && it != '\'' } || w.length < 2 -> Pixel.say(this, "Letters only, two or more.")
                else -> { save(learned + (w to maxOf(WordList.KEEP, learned[w] ?: 0))); Pixel.say(this, "Added \u201C$w\u201D.") }
            }
        }.full())
        val mine = learned.filter { it.value >= WordList.KEEP }.toList().sortedBy { it.first.lowercase() }
        val learning = learned.filter { it.value < WordList.KEEP }.toList().sortedByDescending { it.second }
        section("YOUR WORDS (${mine.size})")
        if (mine.isEmpty()) body.addView(note("None yet."))
        for ((w, n) in mine) wordRow(w, "used $n times", "FORGET", accent) { save(learned - w) }
        section("STILL LEARNING (${learning.size})")
        body.addView(note("Typed fewer than ${WordList.KEEP} times, so they could be slips: these still get corrected. KEEP makes one yours now."))
        if (learning.isEmpty()) body.addView(note("Nothing waiting."))
        for ((w, n) in learning.take(200)) wordRow(w, if (n == 1) "once" else "$n times", "KEEP", accent) { save(learned + (w to WordList.KEEP)) }
        if (learning.isNotEmpty()) body.addView(Pixel.button(this, "FORGET ALL STILL LEARNING", accent) { save(learned.filter { it.value >= WordList.KEEP }) }.full())
    }

    /** Text shortcuts: type a short word, get the long text. */
    private fun shortcutsPage(accent: Int) {
        val all = prefs.kbShortcuts
        fun save(m: Map<String, String>) {
            prefs.kbShortcuts = m
            render()
        }
        body.addView(note("Type the short word and press space: the keyboard puts in the long text. The text waits in the middle of the strip as you type, and delete straight after puts your short word back. Kept on this phone only, left out of backups."))
        section("ADD A SHORTCUT")
        fun field(h: String, multi: Boolean) = android.widget.EditText(this).apply {
            hint = h
            setHintTextColor(Pixel.MUTED)
            setTextColor(Pixel.INK)
            textSize = 15f
            isSingleLine = !multi
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                (if (multi) android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            background = PanelDrawable(context, Pixel.PANEL, Pixel.MUTED, shadow = false)
            val p = Pixel.dpi(context, 10)
            setPadding(p, p, p, p)
        }
        val key = field("Short word, like omw", false)
        val text = field("What it becomes, like On my way!", true)
        body.addView(key, LinearLayout.LayoutParams(-1, -2))
        body.addView(text, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(this@SettingsActivity, 6) })
        body.addView(Pixel.button(this, "ADD", accent) {
            val k = key.text.toString().trim()
            val t = text.text.toString().trim()
            when {
                k.isEmpty() || t.isEmpty() -> Pixel.say(this, "Fill in both: the short word and what it becomes.")
                k.any { !it.isLetterOrDigit() && it != '\'' } || !k.any { it.isLetter() } -> Pixel.say(this, "The short word is one word: letters and numbers, no spaces.")
                WordList.peek()?.known(k) == true -> {
                    save(all.filterKeys { !it.equals(k, true) } + (k.lowercase() to t))
                    Pixel.say(this, "Added. \u201C$k\u201D is a real word too, so it'll change every time you type it.")
                }
                else -> { save(all.filterKeys { !it.equals(k, true) } + (k.lowercase() to t)); Pixel.say(this, "Added \u201C$k\u201D.") }
            }
        }.full())
        section("YOUR SHORTCUTS (${all.size})")
        if (all.isEmpty()) body.addView(note("None yet."))
        for ((k, t) in all.toList().sortedBy { it.first }) wordRow(k, t.replace('\n', ' '), "DELETE", accent) { save(all - k) }
    }

    private fun wordRow(word: String, about: String, action: String, accent: Int, run: () -> Unit) {
        body.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val pad = Pixel.dpi(context, 6)
            setPadding(0, pad, 0, pad)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply { text = word; setTextColor(Pixel.INK); textSize = 16f })
                addView(TextView(context).apply { text = about; setTextColor(Pixel.MUTED); textSize = 12f })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Pixel.button(context, action, accent) { run() })
        }, LinearLayout.LayoutParams(-1, -2))
    }


    private val pages = listOf(
        Page("HOME SCREEN", "Grid, dock, labels, gestures and work mode.") { homePage(it) },
        Page("LOOK", "Accent colour, theme, icons and animation.") { lookPage(it) },
        Page("DRAWER & SEARCH", "Bitter Searcher, the app drawer and hidden apps.") { searchPage(it) },
        Page("SCENE, PET & WEATHER", "The world behind your apps, and who lives in it.") { worldPage(it) },
        Page("KEYBOARD", "The pixel keyboard: looks, buzz and clicks.") { keyboardPage(it) },
        Page("SOUNDS & HAPTICS", "Ringtones, chimes and buzzes.") { soundPage(it) },
        Page("ALL SWITCHES", "Every on and off switch, together.") { switchesPage(it) },
        Page("LOCK & NOTIFICATIONS", "Google's lock screen with your pixel scene, dots, notification access.") { notifyPage(it) },
        Page("ACCOUNT & BACKUP", "Your 128bit account, backups, updates and crash notes.") { accountPage(it) },
    )

    private fun homePage(accent: Int) {
        section("GRID")
        row(GridSize.entries.map { g ->
            choice(g.key.replace("x", " x "), prefs.grid == g) {
                changed { prefs.grid = g }
            }
        })
        body.addView(note("Changing size never loses anything. Icons that don't fit move to the next free spot."))

        section("LOCK LAYOUT")
        body.addView(note("Locked, nothing on home can be moved, removed or added. Apps, folders and widgets still work."))
        row(listOf(
            choice("LOCKED", prefs.layoutLocked) { changed { prefs.layoutLocked = true } },
            choice("UNLOCKED", !prefs.layoutLocked) { changed { prefs.layoutLocked = false } },
        ))

        section("UNFOLDED")
        toggleRow("Own layout for the inner screen", "Unfolded, home keeps a separate layout from the front screen. It starts as a copy; after that, arrange each one however suits it. Off, both screens share one.", prefs.innerLayout) { v -> changed { prefs.innerLayout = v } }
        toggleRow("Bigger dock unfolded", "Three extra dock slots on the inner screen. Folded they're kept, just not shown.", prefs.bigDockUnfolded) { v -> changed { prefs.bigDockUnfolded = v } }
        toggleRow("Categories in the drawer", "Unfolded, the drawer lists categories down the left (Games, Social, Media...) and the apps on the right. Apps sort themselves by the category they declare.", prefs.twoPaneDrawer) { v -> changed { prefs.twoPaneDrawer = v } }
        toggleRow("Desk clock when half-folded", "Stand the Fold half open like a little laptop: home turns into a big clock with the date and weather up top, and your apps on the bottom half.", prefs.tabletop) { v -> changed { prefs.tabletop = v } }
        body.addView(note("Side by side: hold any app and pick Open side by side, then choose the second app. Android picks the direction from how you hold the phone: side by side unfolded, top and bottom when it's turned sideways or folded."))
        toggleRow("Hide Android's taskbar on home", "Unfolded, the Pixel's taskbar pops up over home and can stay stuck over the next app you open. On, home keeps it tucked away so it doesn't follow you into apps. Swipe up from the bottom edge to bring it back for a moment.", prefs.hideTaskbar) { v -> changed { prefs.hideTaskbar = v } }

        section("DOCK")
        for ((key, name) in DockStyles.ALL) body.addView(choice(name.uppercase(), prefs.dockStyle == key) { changed { prefs.dockStyle = key } }.full())

        section("ICON SIZE")
        row(listOf("SMALL", "MEDIUM", "LARGE").mapIndexed { i, label ->
            choice(label, prefs.iconSize == i) { changed { prefs.iconSize = i } }
        })

        section("LABELS")
        row(listOf(
            choice("ON", prefs.labels) { changed { prefs.labels = true } },
            choice("OFF", !prefs.labels) { changed { prefs.labels = false } },
        ))

        section("PAGE TRANSITION")
        body.addView(note("Or Canvas: no pages to flip, home is one long surface. Swipe to pan, fling to glide, and it stays wherever you leave it."))
        for ((key, name) in PageTransitions.ALL) body.addView(choice(name.uppercase(), prefs.pageTransition == key) { changed { prefs.pageTransition = key } }.full())

        section("HOME CLOCK")
        row(listOf(
            choice("ON", prefs.homeClock) { changed { prefs.homeClock = true } },
            choice("OFF", !prefs.homeClock) { changed { prefs.homeClock = false } },
        ))

        section("GESTURES")
        body.addView(note("Swipe up on a folder to open its first app. Swipe up on an app to run a shortcut you pick (hold the app, then Swipe up action)."))
        for ((label, get, set) in listOf(
            Triple("SWIPE DOWN", { prefs.gestureDown }, { v: String -> prefs.gestureDown = v }),
            Triple("DOUBLE-TAP", { prefs.gestureDouble }, { v: String -> prefs.gestureDouble = v; prefs.doubleTapLock = v == Gestures.LOCK }),
            Triple("PINCH", { prefs.gesturePinch }, { v: String -> prefs.gesturePinch = v }),
        )) {
            val current = get()
            val app = Gestures.appKey(current)
            body.addView(Pixel.label(this, label, 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
            body.addView(choice((if (app != null) "APP: ${appLabel(app)}" else Gestures.ACTIONS.firstOrNull { it.first == current }?.second ?: "Nothing").uppercase() + "  ▼", true) {
                val entries = Gestures.ACTIONS.map { (key, name) -> name.uppercase() to { changed { set(key) } } } +
                    ("AN APP..." to { pickApp { k -> changed { set(Gestures.app(k)) } } })
                chooseFrom(label, entries)
            }.full())
        }
        if (prefs.gestureDouble == Gestures.LOCK && !LockService.isEnabled(this)) {
            body.addView(note("One more step: turn on bitlauncher in Accessibility. It's only used to lock the screen, and keeps fingerprint unlock working."))
            body.addView(Pixel.button(this, "OPEN ACCESSIBILITY", accent) {
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (e: Exception) {
                    Pixel.say(this, "Open your phone's Settings, then Accessibility, and turn on bitlauncher.")
                }
            }.full())
        }

        shiftSection(accent)
    }

    private fun lookPage(accent: Int) {
        section("ACCENT COLOUR")
        body.addView(note("Free, always."))
        row(Pixel.ACCENTS.map { color ->
            View(this).apply {
                background = PanelDrawable(context, color, if (color == prefs.accentPicked) Pixel.INK else Pixel.PANEL)
                minimumHeight = Pixel.dpi(context, 40)
                setOnClickListener { changed { prefs.accent = color } }
            }
        })
        val picked = prefs.accentPicked
        val ownAccent = picked !in Pixel.ACCENTS
        body.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Pixel.dpi(context, 8), 0, 0)
            if (ownAccent) addView(View(context).apply {
                background = PanelDrawable(context, picked, Pixel.INK)
            }, LinearLayout.LayoutParams(Pixel.dpi(context, 40), Pixel.dpi(context, 40)).apply { rightMargin = Pixel.dpi(context, 8) })
            addView(Pixel.button(context, if (ownAccent) "YOUR COLOUR  ${Colors.hex(picked)}" else "PICK ANY COLOUR", accent) {
                PixelColorPicker(context, "Accent colour", picked) { c -> changed { prefs.accent = c } }.show()
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2))

        section("THEME")
        body.addView(note("Recolours panels and text everywhere. All free."))
        row(listOf(
            choice("ONE THEME", !prefs.themeAuto) { restyle { prefs.themeAuto = false } },
            choice("DAY & NIGHT", prefs.themeAuto) { restyle { prefs.themeAuto = true } },
        ))
        gap()
        if (prefs.themeAuto) {
            body.addView(note("Changes by itself when the phone goes dark. Android's Display settings can do that on a schedule or at sunset."))
            for ((label, day) in listOf("BY DAY" to true, "BY NIGHT" to false)) {
                body.addView(Pixel.label(this, label, 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
                // Light ones first by day, dark ones first by night.
                val keys = Pixel.THEMES.sortedBy { Pixel.isLight(it.bg) != day } + Pixel.custom(prefs)
                for (pair in keys.chunked(2)) { row(pair.map { t ->
                    val on = t.key == if (day) prefs.themeDay else prefs.themeNight
                    Pixel.label(this, t.name.uppercase(), 9f, t.ink).apply {
                        gravity = Gravity.CENTER
                        val p = Pixel.dpi(context, 12)
                        setPadding(p / 2, p, p / 2, p)
                        background = PanelDrawable(context, t.bg, if (on) accent else Pixel.MUTED)
                        if (on) { text = "> $text"; contentDescription = "${t.name}, chosen" }
                        isClickable = true
                        setOnClickListener { restyle { if (day) prefs.themeDay = t.key else prefs.themeNight = t.key } }
                    }
                }); gap() }
            }
        } else for (t in Pixel.THEMES) {
            body.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = PanelDrawable(context, t.panel, if (prefs.theme == t.key) accent else t.muted)
                val p = Pixel.dpi(context, 12)
                setPadding(p, p, p + Pixel.dpi(context, 2), p + Pixel.dpi(context, 2))
                isClickable = true
                setOnClickListener {
                    if (prefs.theme == t.key) return@setOnClickListener
                    restyle { prefs.theme = t.key }
                }
                // Three swatches: background, text, quiet text.
                for (c in listOf(t.bg, t.ink, t.muted)) addView(View(context).apply {
                    background = PanelDrawable(context, c, Pixel.SHADOW, shadow = false)
                }, LinearLayout.LayoutParams(Pixel.dpi(context, 18), Pixel.dpi(context, 18)).apply { rightMargin = Pixel.dpi(context, 6) })
                addView(Pixel.label(context, t.name.uppercase(), 11f, t.ink).apply {
                    setPadding(Pixel.dpi(context, 8), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (prefs.theme == t.key) addView(Pixel.label(context, "ON", 10f, accent))
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Pixel.dpi(this@SettingsActivity, 6) })
        }
        customThemeSection(accent)

        section("PIXEL DETAIL")
        body.addView(note("How fine the pixel art is. Ultra is a true 128 by 128, best with large icons; Fine is 64 by 64; Chunky is the original 32 by 32. Ultra uses more memory."))
        row(listOf(
            choice("ULTRA", prefs.pixelDetail == "ultra") { changed { prefs.pixelDetail = "ultra" } },
            choice("FINE", prefs.pixelDetail != "chunky" && prefs.pixelDetail != "ultra") { changed { prefs.pixelDetail = "fine" } },
            choice("CHUNKY", prefs.pixelDetail == "chunky") { changed { prefs.pixelDetail = "chunky" } },
        ))

        section("ICON LOOK")
        body.addView(note("Reshape every app icon to match, on home, in the drawer and inside folders."))
        body.addView(iconPreview(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Pixel.dpi(this@SettingsActivity, 10) })
        for ((key, name) in IconStyles.ALL) {
            body.addView(choice(name.uppercase(), prefs.iconStyle == key) { changed { prefs.iconStyle = key } }.full())
        }
        if (prefs.iconStyle in setOf("block", "coin", "cartridge")) {
            body.addView(Pixel.label(this, if (prefs.iconStyle == "cartridge") "CARTRIDGE COLOUR" else "TILE COLOUR", 9f, Pixel.MUTED).apply {
                setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6))
            })
            row(listOf(
                choice("EACH APP'S OWN", prefs.iconTile == 0) { changed { prefs.iconTile = 0 } },
                choice(if (prefs.iconTile != 0) "MINE  ${Colors.hex(prefs.iconTile)}" else "PICK ONE", prefs.iconTile != 0) {
                    PixelColorPicker(this, "Tile colour", prefs.iconTile.takeIf { it != 0 } ?: Pixel.PANEL) { c -> changed { prefs.iconTile = c } }.show()
                },
            ))
        }

        section("ICON PACK")
        val packs = IconPack.installed(this)
        if (packs.isEmpty()) {
            body.addView(note("No icon packs installed. Any pack made for Nova or similar launchers works; its icons get pixelated to match."))
        } else {
            body.addView(note("Icons from the pack, pixelated. Apps it doesn't cover keep their own."))
            val current = prefs.iconPack.takeIf { p -> packs.any { it.first == p } } ?: ""
            body.addView(choice("APPS' OWN ICONS", current.isEmpty()) { changed { prefs.iconPack = "" } }.full())
            for ((pkg, name) in packs) {
                body.addView(choice(name.uppercase(), current == pkg) { changed { prefs.iconPack = pkg } }.full())
            }
        }
        body.addView(note("To change one app's icon or name, hold it on home and pick Edit name & icon."))

        section("ANIMATED ICONS")
        body.addView(note("A little hop now and then. Never while the phone saves power or animations are off."))
        for ((key, name) in IconMotion.ALL) body.addView(choice(name.uppercase(), prefs.iconMotion == key) { changed { prefs.iconMotion = key } }.full())

        section("ANIMATIONS")
        body.addView(note("Smooth motion: things follow your finger and settle gently. Also off whenever your phone's \"remove animations\" is on."))
        row(listOf(
            choice("ON", prefs.animations) { changed { prefs.animations = true } },
            choice("OFF", !prefs.animations) { changed { prefs.animations = false } },
        ))

        section("STARTUP ANIMATION")
        body.addView(note("Plays when the launcher starts fresh: after the phone restarts or bitlauncher updates. Tap one to pick it and watch it."))
        for ((key, name, about) in Startup.ALL) {
            body.addView(choice(name.uppercase(), prefs.startupAnim == key) {
                changed { prefs.startupAnim = key }
                Startup.play(window.decorView as android.view.ViewGroup, key, prefs.accent)
            }.full())
            body.addView(note(about))
        }
        body.addView(choice("OFF", prefs.startupAnim == Startup.OFF) { changed { prefs.startupAnim = Startup.OFF } }.full())

    }

    private fun searchPage(accent: Int) {
        section("BITTER SEARCHER")
        body.addView(note("Your search screen: the box, a row of apps (your usual ones, then matches as you type), and answers. What you type stays on this phone until you tap a web result (unless you turn on suggestions below)."))
        body.addView(Pixel.label(this, "BAR STYLE", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 6), 0, Pixel.dpi(context, 6)) })
        row(SearchLooks.BARS.map { (k, n) -> choice(n.uppercase(), prefs.searchBar == k) { changed { prefs.searchBar = k } } })
        body.addView(Pixel.label(this, "BAR POSITION", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
        for ((k, n) in SearchLooks.POSITIONS) body.addView(choice(n.uppercase(), prefs.searchPosition == k) { changed { prefs.searchPosition = k } }.full())
        body.addView(Pixel.label(this, "APP ROW", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
        row(SearchLooks.APP_ROWS.map { (k, n) -> choice(n, prefs.searchApps == k) { changed { prefs.searchApps = k } } })
        body.addView(Pixel.label(this, "RECENT SEARCHES", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
        row(listOf(
            choice("KEEP", prefs.searchHistory) { changed { prefs.searchHistory = true } },
            choice("DON'T KEEP", !prefs.searchHistory) {
                changed { prefs.searchHistory = false }
                SearchHistory.clear(this)
            },
            choice("CLEAR NOW", false) {
                SearchHistory.clear(this)
                Pixel.say(this, "Recent searches cleared.")
            },
        ))
        body.addView(Pixel.label(this, "WEB SEARCH WITH", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
        row(SearchLooks.ENGINES.map { (k, n) -> choice(n.uppercase(), prefs.searchEngine == k) { changed { prefs.searchEngine = k } } })
        toggleRow("Suggestions as you type", "Shows what your search engine suggests. Each letter you type goes to it, so it's off unless you want it.", prefs.searchSuggest) { v -> changed { prefs.searchSuggest = v } }
        toggleRow("Money conversions", "\"20 usd in cad\". Gets the day's rates (European Central Bank) only when you type a money question. What you typed isn't sent.", prefs.searchMoney) { v -> changed { prefs.searchMoney = v } }
        body.addView(Pixel.label(this, "BAR ON HOME, UNDER THE DOCK", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
        row(listOf(
            choice("ON", prefs.homeSearchBar) { changed { prefs.homeSearchBar = true } },
            choice("OFF", !prefs.homeSearchBar) { changed { prefs.homeSearchBar = false } },
        ))
        body.addView(Pixel.label(this, "SEARCH YOUR FILES", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
        row(listOf(
            choice("ON", prefs.searchFiles && FileSearch.allowed(this)) {
                if (FileSearch.allowed(this)) changed { prefs.searchFiles = true }
                else requestPermissions(FileSearch.permissions(), REQ_FILES)
            },
            choice("OFF", !(prefs.searchFiles && FileSearch.allowed(this))) { changed { prefs.searchFiles = false } },
        ))
        body.addView(note("Find photos, videos and music by name. Read on this phone only; nothing is uploaded. Off until you allow it."))
        body.addView(Pixel.button(this, "TRY IT", accent) {
            startActivity(Intent(this, SearchActivity::class.java).putExtra(SearchActivity.EXTRA_MODE, "search"))
        }.full())

        section("APP DRAWER")
        row(listOf(
            choice("KEYBOARD ON OPEN", prefs.drawerKeyboard) { changed { prefs.drawerKeyboard = !prefs.drawerKeyboard } },
        ))
        body.addView(note("Search also does sums (12*8), conversions (5 km to mi, 3 cups to ml), money (20 usd in cad), timers (timer 10 min), alarms (alarm 7:30), the time anywhere (time in tokyo), the flashlight, phone settings and the web."))
        row(listOf(
            choice("SEARCH CONTACTS", prefs.searchContacts) {
                if (prefs.searchContacts) changed { prefs.searchContacts = false }
                else if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    changed { prefs.searchContacts = true }
                } else {
                    requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), REQ_CONTACTS)
                }
            },
        ))

        val hidden = prefs.hidden
        if (hidden.isNotEmpty()) {
            section("HIDDEN APPS")
            body.addView(note("${hidden.size} hidden, kept behind your fingerprint or PIN. They don't show in the drawer or search. You can also set a home gesture to open them."))
            body.addView(Pixel.button(this, "SHOW HIDDEN APPS", accent) { HiddenVault.open(this) }.full())
        }
    }

    private fun worldPage(accent: Int) {
        section("SCENE")
        body.addView(note("A pixel landscape behind your home screen. It slides as you swipe and follows the time of day."))
        for ((key, name) in SceneView.SCENES) {
            body.addView(choice(name.uppercase(), prefs.scene == key) { changed { prefs.scene = key } }.full())
        }
        if (prefs.scene != "none") {
            body.addView(note("Time of day. Hold the scene at one time, or let it follow the clock (and the real sunrise and sunset, with weather on)."))
            for ((key, name) in Light.TIMES) {
                body.addView(choice(name.uppercase(), prefs.sceneTime == key) { changed { prefs.sceneTime = key } }.full())
            }
            body.addView(Pixel.label(this, "ON THE PHONE'S LOCK SCREEN TOO", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
            row(listOf(
                choice("ON", prefs.lockWallpaper) {
                    changed { prefs.lockWallpaper = true }
                },
                choice("OFF", !prefs.lockWallpaper) {
                    val was = prefs.lockWallpaper
                    changed { prefs.lockWallpaper = false }
                    if (was) LockWallpaper.clear(this)
                },
            ))
            body.addView(note("Sets your phone's own lock screen wallpaper to this scene, kept in step with the time of day and weather. Your home wallpaper isn't touched. Turning it off puts your phone's own wallpaper back on the lock screen."))
            body.addView(Pixel.label(this, "SEASONS", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
            row(listOf(
                choice("ON", prefs.sceneSeasons) { changed { prefs.sceneSeasons = true } },
                choice("OFF", !prefs.sceneSeasons) { changed { prefs.sceneSeasons = false } },
            ))
            body.addView(note("Falling leaves in autumn, a flurry and snow on the dock in winter, blossom in spring, fireflies on summer nights, fireworks on New Year's Eve. By your phone's date."))
            body.addView(Pixel.label(this, "VISITORS", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
            row(listOf(
                choice("ON", prefs.sceneVisitors) { changed { prefs.sceneVisitors = true } },
                choice("OFF", !prefs.sceneVisitors) { changed { prefs.sceneVisitors = false } },
            ))
            body.addView(note("Now and then something passes through: a shooting star or a plane's blinking light at night, a deer by the tracks at dawn. Rare on purpose. Paused when the phone is saving power."))
        }

        section("WEATHER")
        body.addView(note("Rain, snow and storms in the scene, and the forecast on Today and the lock screen. Sends only a rough location to Open-Meteo (free, no account). Off, nothing goes online."))
        row(listOf(
            choice("ON", prefs.weather) {
                if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    changed { prefs.weather = true }
                } else {
                    requestPermissions(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
                }
            },
            choice("OFF", !prefs.weather) { changed { prefs.weather = false } },
        ))
        if (prefs.weather) {
            row(listOf(
                choice("°C", !prefs.fahrenheit) { changed { prefs.fahrenheit = false } },
                choice("°F", prefs.fahrenheit) { changed { prefs.fahrenheit = true } },
            ))
            val client = WeatherClient(this)
            val w = client.cached()
            body.addView(note(when {
                w != null -> "Last reading: ${WeatherCodes.describe(w.code)}, ${WeatherCodes.temp(w.tempC, prefs.fahrenheit)}" +
                    (w.place?.let { " in $it" } ?: "") + ", " + android.text.format.DateUtils.getRelativeTimeSpanString(w.fetchedAt) + "."
                else -> "No reading yet. It arrives the next time you go home."
            }))
        }

        petSection()

        trophiesSection()
    }

    private fun soundPage(accent: Int) {
        ringtonesSection(accent)

        hapticsSection(accent)
    }

    private fun keyboardOn(): Boolean = try {
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).enabledInputMethodList
            .any { it.packageName == packageName && it.serviceName.endsWith("PixelKeyboard") }
    } catch (e: Exception) {
        false
    }

    private fun keyboardChosen(): Boolean =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.let { it.startsWith(packageName) && it.endsWith("PixelKeyboard") } == true

    /** The pixel keyboard: getting it on, trying it, and how it looks, buzzes and clicks. */
    private fun keyboardPage(accent: Int) {
        section("PIXEL KEYBOARD")
        val on = keyboardOn()
        val chosen = keyboardChosen()
        body.addView(note(when {
            chosen -> "It's your keyboard now. Try it in the box below."
            on -> "Turned on. One more step: switch to it."
            else -> "Two steps: turn it on in Android's keyboard list, then switch to it. Android warns that a keyboard could collect what you type; what you type stays on this phone (only GIF searches go out, if you set that up), and it never keeps sentences or anything from password boxes."
        }))
        if (!on) body.addView(Pixel.button(this, "1. TURN IT ON", accent) {
            try {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            } catch (e: Exception) {
                Pixel.say(this, "Open your phone's Settings, then System, Keyboard, On-screen keyboard, and turn on bitlauncher pixel keyboard.")
            }
        }.full())
        if (!chosen) body.addView(Pixel.button(this, if (on) "SWITCH TO IT" else "2. SWITCH TO IT", accent) {
            if (!keyboardOn()) Pixel.say(this, "Turn it on first, in step 1.")
            else getSystemService(android.view.inputmethod.InputMethodManager::class.java).showInputMethodPicker()
        }.full())
        body.addView(android.widget.EditText(this).apply {
            hint = "Try typing here"
            setTextColor(Pixel.INK)
            setHintTextColor(Pixel.MUTED)
            background = PanelDrawable(context, Pixel.PANEL, Pixel.MUTED)
            val p = Pixel.dpi(context, 12)
            setPadding(p, p, p, p)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(this@SettingsActivity, 10) })
        body.addView(note("Hold a letter for accents, hold full stop for punctuation, slide along space to move the cursor, hold space to change keyboard, and hold comma for these settings. Password boxes get no pop-ups and no clicks."))

        section("KEYBOARD LOOK")
        for (l in KeyboardLooks.ALL) {
            body.addView(choice(l.name.uppercase(), prefs.kbLook == l.key) { changed { prefs.kbLook = l.key } }.full())
            body.addView(note(l.about))
        }
        if (prefs.kbLook == "dock") {
            val now = KeyboardLooks.look(KeyboardLooks.resolve("dock", prefs.dockStyle)).name
            body.addView(note("With your dock as it is, that's $now. Change the dock in Home Screen and the keyboard follows."))
        }
        if (prefs.kbLook == "custom") {
            body.addView(note("Tap a part to pick its colour."))
            val cols = prefs.kbColors ?: KeyboardLooks.defaults(accent)
            KeyboardLooks.PARTS.forEachIndexed { i, part ->
                body.addView(Pixel.button(this, "${part.uppercase()}  ${Colors.hex(cols[i])}", cols[i]) {
                    PixelColorPicker(this, part, cols[i]) { c ->
                        changed { prefs.kbColors = cols.copyOf().also { it[i] = c } }
                    }.show()
                }.full())
            }
            body.addView(Pixel.button(this, "START OVER FROM CLASSIC", accent) { changed { prefs.kbColors = null } }.full())
        }

        section("KEY BUZZ")
        body.addView(note("What you feel on every key. Tap one to feel it. Short ones suit fast typing best."))
        val mine = Haptics.style(prefs.hapticStyle)
        body.addView(choice("MATCH MY HAPTICS" + (mine?.let { " (${it.name.uppercase()})" } ?: " (ANDROID TAP)"), prefs.kbHaptic == "match") {
            changed { prefs.kbHaptic = "match" }
            mine?.let { Haptics.play(this, it) }
        }.full())
        for (h in Haptics.ALL) body.addView(choice(h.name.uppercase(), prefs.kbHaptic == h.key) {
            changed { prefs.kbHaptic = h.key }
            if (!Haptics.play(this, h)) Pixel.say(this, "Couldn't buzz: this phone has no vibration, or it's off in Sound settings.")
        }.full())
        body.addView(choice("ANDROID'S LIGHT TAP", prefs.kbHaptic == "android") { changed { prefs.kbHaptic = "android" } }.full())
        body.addView(choice("OFF", prefs.kbHaptic == Haptics.OFF) { changed { prefs.kbHaptic = Haptics.OFF } }.full())

        section("KEYBOARD OPTIONS")
        toggleRow("Key clicks", "Chiptune blips: one for letters, one each for space, delete and Enter. Quiet on silent, and when All sounds is off.", prefs.kbSounds) { v -> changed { prefs.kbSounds = v } }
        toggleRow("Key pop-ups", "The letter jumps up above your finger.", prefs.kbPopups) { v -> changed { prefs.kbPopups = v } }
        toggleRow("Lighter buzz when typing fast", "Keys pressed in quick succession get a short, soft tap instead of the full buzz, so fast typing feels like a patter, not a rattle.", prefs.kbSoftFast) { v -> changed { prefs.kbSoftFast = v } }
        toggleRow("Plain keyboard in some apps", "Password managers and authenticators get no suggestions, pop-ups or clicks, and teach the keyboard nothing. Terminals and code editors get no autocorrect, automatic capitals or double-space full stop.", prefs.kbSmartApps) { v -> changed { prefs.kbSmartApps = v } }
        toggleRow("Capitals automatically", "At the start of sentences, where the app asks for it.", prefs.kbAutoCap) { v -> changed { prefs.kbAutoCap = v } }
        toggleRow("Double space for full stop", null, prefs.kbDoubleSpace) { v -> changed { prefs.kbDoubleSpace = v } }

        section("WORDS")
        toggleRow("Swipe typing", "Slide your finger through the letters of a word without lifting.", prefs.kbSwipe) { v -> changed { prefs.kbSwipe = v } }
        toggleRow("Swipe trail", "A fading pixel trail follows your finger.", prefs.kbTrail) { v -> changed { prefs.kbTrail = v } }
        toggleRow("Word suggestions", "Three words above the keys. Tap one to put it in.", prefs.kbSuggest) { v -> changed { prefs.kbSuggest = v } }
        toggleRow("Autocorrect", "Fixes a typo when you press space. Press delete straight after to undo it, and it learns that word.", prefs.kbAutocorrect) { v -> changed { prefs.kbAutocorrect = v } }
        toggleRow("Next-word prediction", "After a space, three words that usually come next. Tap one to put it in.", prefs.kbPredict) { v -> changed { prefs.kbPredict = v } }
        toggleRow("Learn from my typing", "New words like names, and which two words you often put together, so predictions fit you. Pairs of words only, never whole sentences, nothing from password boxes. Kept on this phone, left out of backups.", prefs.kbLearn) { v -> changed { prefs.kbLearn = v } }
        toggleRow("Undo chip", "After a correction, what you typed waits on the strip: one tap puts it back and keeps it as a word.", prefs.kbUndoChip) { v -> changed { prefs.kbUndoChip = v } }
        toggleRow("Learn my aim", "Learns where your thumbs actually land on each key, folded and unfolded, and quietly moves the keys' touch areas to match. Kept on this phone only.", prefs.kbTouchLearn) { v -> changed { prefs.kbTouchLearn = v } }
        body.addView(Pixel.button(this, "YOUR WORDS (${prefs.kbLearned.count { it.value >= WordList.KEEP }})", accent) { openPage(WORDS_PAGE) }.full())
        body.addView(Pixel.button(this, "SHORTCUTS (${prefs.kbShortcuts.size})", accent) { openPage(SHORTCUTS_PAGE) }.full())
        val learned = prefs.kbLearned.size + prefs.kbPairs.size
        if (learned > 0) body.addView(Pixel.button(this, "FORGET WHAT IT LEARNED ($learned)", accent) {
            changed {
                prefs.kbLearned = emptyMap()
                prefs.kbPairs = emptyMap()
                WordList.peek()?.setLearned(emptyMap())
                WordList.peek()?.setPairs(emptyMap())
            }
            Pixel.say(this, "Forgot everything the keyboard learned.")
        }.full())
        val aimTaps = KeyAim.fromJson(prefs.kbAim).taps()
        if (aimTaps > 0) body.addView(Pixel.button(this, "FORGET MY AIM ($aimTaps TAPS)", accent) {
            changed { prefs.kbAim = "" }
            Pixel.say(this, "Forgot where you tap. It starts learning again.")
        }.full())
        toggleRow("Names from my contacts", "First and last names from your contacts count as words, so they're never \u201Cfixed\u201D and get their capital letter. Read on this phone each time the keyboard starts; never saved, never sent anywhere.", prefs.kbContacts && Contacts.allowed(this)) { v ->
            if (!v) changed { prefs.kbContacts = false }
            else if (Contacts.allowed(this)) changed { prefs.kbContacts = true }
            else requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), REQ_KB_CONTACTS)
        }
        body.addView(note("Word help switches itself off in password, email, web address and number boxes."))

        section("LANGUAGES")
        body.addView(note("English, plus a second language if you like. Type in either: the keyboard follows whichever one your words are in, and the space bar shows which it's on. Hold a letter for its accents (\u00F1, \u00E1, \u00FC); words missing an accent get it on space (cancion \u2192 canci\u00F3n)."))
        row((listOf("ENGLISH ONLY" to "") + WordList.LANGUAGES.map { (code, name) -> "+ ${name.uppercase()}" to code })
            .map { (label, v) -> choice(label, prefs.kbSecondLang == v) { changed { prefs.kbSecondLang = v } } })
        body.addView(note("Spanish words: FrequencyWords by Hermit Dave, from OpenSubtitles, CC BY-SA 4.0."))

        section("EMOJI AND CLIPBOARD")
        body.addView(note("Tap the smiley key, or the smiley on the strip above the keys, for emoji; the magnifier on the emoji page searches them by name. The clipboard sits at the other end of the strip: hold a clip there to pin it. The cursor key beside it opens arrows, select, copy and paste."))
        toggleRow("Pixel emoji", "Emoji drawn as chunky pixels to match the keys. What you send is a normal emoji either way.", prefs.kbPixelEmoji) { v -> changed { prefs.kbPixelEmoji = v } }
        toggleRow("Voice typing key", "A mic on the strip that switches to your phone's voice typing (Google voice typing, if it's on). Speech goes to that app, not this one; its back button returns here.", prefs.kbVoiceKey) { v -> changed { prefs.kbVoiceKey = v } }
        toggleRow("Emoji suggestions", "Type an everyday word like pizza, love or lol and its emoji waits on the right of the strip. Tap it to add it after the word.", prefs.kbEmojiSuggest) { v -> changed { prefs.kbEmojiSuggest = v } }
        toggleRow("Clipboard", "Your latest copy on the strip, one tap to paste, and your last 20 copies on the clipboard page. Kept in memory only: never saved, never backed up, gone when the phone restarts, except clips you pin, which stay on this phone (never in backups) until you unpin them. Copies Android marks as secret show as dots and can't be pinned.", prefs.kbClipboard) { v ->
            changed { prefs.kbClipboard = v }
            if (!v) Clips.clear()
        }

        section("GIFS")
        val klipy = prefs.kbGifProvider == "klipy"
        body.addView(note("Tap GIF on the strip above the keys. Pick where GIFs come from (Tenor closed to apps in 2026). Both need a free key of your own, pasted here. Only your GIF searches go to the service you pick, and only while the GIF page is open. The key stays on this phone and out of backups."))
        row(listOf("GIPHY" to "giphy", "KLIPY" to "klipy").map { (label, v) -> choice(label, prefs.kbGifProvider == v) { changed { prefs.kbGifProvider = v } } })
        body.addView(note(if (klipy) "KLIPY: sign up at partner.klipy.com and make an app to get a key. A new key is a test key, good for 100 searches an hour; ask KLIPY in the same panel to make it a full key."
            else "GIPHY: sign in at developers.giphy.com, create an API app, and paste its key here."))
        body.addView(android.widget.EditText(this).apply {
            setText(if (klipy) prefs.kbKlipyKey else prefs.kbGifKey)
            hint = if (klipy) "KLIPY app key" else "GIPHY API key"
            setHintTextColor(Pixel.MUTED)
            setTextColor(Pixel.INK)
            textSize = 15f
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = PanelDrawable(context, Pixel.PANEL, Pixel.MUTED, shadow = false)
            val p = Pixel.dpi(context, 10)
            setPadding(p, p, p, p)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) { if (klipy) prefs.kbKlipyKey = e.toString() else prefs.kbGifKey = e.toString() }
            })
        }.full())
        val site = if (klipy) "https://partner.klipy.com/" else "https://developers.giphy.com/dashboard/"
        body.addView(Pixel.button(this, if (klipy) "GET A KEY AT KLIPY" else "GET A KEY AT GIPHY", accent) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(site)))
            } catch (e: Exception) {
                Pixel.say(this, "No browser found. Open ${android.net.Uri.parse(site).host} on any device.")
            }
        }.full())

        section("SPLIT KEYS")
        body.addView(note("Splits the letters in two with a gap in the middle, so each thumb has its own half. AUTO splits when the keyboard is wide: your Fold open, or a phone on its side."))
        row(listOf("AUTO" to "auto", "ALWAYS" to "on", "NEVER" to "off").map { (label, v) -> choice(label, prefs.kbSplit == v) { changed { prefs.kbSplit = v } } })
        section("ONE-HANDED")
        body.addView(note("LEFT and RIGHT: a narrower keyboard against one side, for typing with one thumb; the spare strip beside it switches sides or goes back to full width. FLOAT: a smaller keyboard you drag anywhere by the dotted bar on top, so the app keeps the whole screen; [ ] on the bar goes back to full width. Split keys stay off while one-handed or floating."))
        row(listOf("OFF" to "off", "LEFT" to "left", "RIGHT" to "right", "FLOAT" to "float").map { (label, v) -> choice(label, prefs.kbOneHand == v) { changed { prefs.kbOneHand = v } } })
        toggleRow("Number row", "1 to 0 above the letters. Off gives the letters more room; hold Q to P for their numbers instead.", prefs.kbNumberRow) { v -> changed { prefs.kbNumberRow = v } }
        toggleRow("Repeat G and V", "Split letters go five a side with G and V on both halves, so either thumb reaches them. Off keeps the usual rows, cut down the middle.", prefs.kbSplitRepeat) { v -> changed { prefs.kbSplitRepeat = v } }
        body.addView(Pixel.label(this, "KEY HEIGHT", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
        row(listOf("SHORT", "NORMAL", "TALL").mapIndexed { i, label -> choice(label, prefs.kbHeight == i) { changed { prefs.kbHeight = i } } })
    }

    private fun switchesPage(accent: Int) {
        togglesSection(accent)
    }

    private fun notifyPage(accent: Int) {
        lockSection(accent)
        notificationSection(accent)
        if (prefs.lockScreen) pixelLockSection(accent)
    }

    /**
     * Which lock screen. Google's is the default and the one we recommend: it's the phone's own,
     * so fingerprint, PIN, calls, alarms and the always-on display all just work. bitlauncher dresses
     * it in the pixel scene. The pixel lock screen is an extra drawn over the top of Google's.
     */
    private fun lockSection(accent: Int) {
        section("LOCK SCREEN")
        row(listOf(
            choice("GOOGLE'S", !prefs.lockScreen) { changed { prefs.lockScreen = false } },
            choice("PIXEL (EXTRA)", prefs.lockScreen) { changed { prefs.lockScreen = true } },
        ))
        if (!prefs.lockScreen) {
            body.addView(note("Recommended. Your phone's own lock screen, always-on display and notifications, with nothing drawn over them, so fingerprint, calls, alarms and battery all work the way Google built them."))
            toggleRow("Pixel scene as its wallpaper", "Puts bitlauncher's pixel scene behind Google's clock, kept in step with the time of day and weather. Your home wallpaper isn't touched.", prefs.lockWallpaper) { v ->
                changed { prefs.lockWallpaper = v }
                if (!v) LockWallpaper.clear(this)
            }
            body.addView(Pixel.button(this, "GOOGLE'S LOCK SCREEN SETTINGS", accent) {
                try {
                    startActivity(Intent("android.settings.LOCK_SCREEN_SETTINGS"))
                } catch (e: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
                    } catch (e2: Exception) {
                        Pixel.say(this, "Open Settings, then Display, then Lock screen.")
                    }
                }
            }.full())
            body.addView(note("That's where its clock style, always-on display and lock screen notifications are set. Double-tap to lock still works while bitlauncher is on in Accessibility."))
        } else {
            body.addView(note("A pixel clock and your notifications, drawn in front of Google's lock screen. Swipe up to unlock with your own PIN, pattern or fingerprint. Android doesn't let any app replace the lock screen itself, so Google's can still peek through now and then."))
        }
    }

    private fun accountPage(accent: Int) {
        accountSection(accent)

        section("BACKUP")
        body.addView(note("Saves your layout and settings to a file you choose. Widgets may need adding again after a restore."))
        row(listOf(
            Pixel.button(this, "BACK UP", accent) { backup() },
            Pixel.button(this, "RESTORE", accent) { restore() },
        ))

        section("UPDATES")
        val waiting = Updates.waiting(this)
        val at = Updates.checkedAt(this)
        body.addView(note(when {
            waiting != null -> "Version $waiting is out. You have ${versionName()}."
            at > 0 -> "You have ${versionName()}. Nothing newer when last checked, ${android.text.format.DateUtils.getRelativeTimeSpanString(at)}."
            else -> "You have ${versionName()}. Not checked yet."
        }))
        row(listOfNotNull(
            if (waiting != null) Pixel.button(this, "GET $waiting", accent) { Updates.open(this) } else null,
            Pixel.button(this, "CHECK NOW", if (waiting != null) Pixel.MUTED else accent) {
                Pixel.say(this, "Checking...")
                Updates.check(this, now = true) { ok ->
                    if (isDestroyed) return@check
                    if (!ok) Pixel.say(this, "Couldn't reach the download page. Try again when you're online.")
                    else if (Updates.waiting(this) == null) Pixel.say(this, "You have the newest version.")
                    render()
                }
            },
        ))
        toggleRow("Tell me when there's a new version", "Looks at bitlauncher's public download page once a day. It only asks what the newest version is; nothing downloads until you tap.", prefs.updateCheck) { v -> changed { prefs.updateCheck = v } }

        section("CRASH NOTES")
        val notes = CrashNotes.all(this)
        CrashNotes.seen(this)
        if (notes.isEmpty()) body.addView(note("None. If bitlauncher ever crashes, what happened is saved here, on this phone only. Nothing is sent unless you share it."))
        else {
            body.addView(note("${notes.size} saved, on this phone only. The newest is below. Have a look, then share it with whoever is fixing it."))
            body.addView(TextView(this).apply {
                text = notes.first().lines().take(14).joinToString("\n")
                typeface = android.graphics.Typeface.MONOSPACE
                setTextColor(Pixel.INK)
                textSize = 11f
                setTextIsSelectable(true)
                background = PanelDrawable(context, Pixel.PANEL, Pixel.MUTED)
                val p = Pixel.dpi(context, 12)
                setPadding(p, p, p, p)
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Pixel.dpi(this@SettingsActivity, 8) })
            row(listOf(
                Pixel.button(this, "SHARE", accent) { CrashNotes.share(this) },
                Pixel.button(this, "DELETE", Pixel.MUTED) { CrashNotes.clear(this); render() },
            ))
        }

        section("ABOUT")
        body.addView(note("bitlauncher ${versionName()}. Part of the 128bit family. No ads. It goes online for the daily update check and for exchange rates when you search for money (both can be turned off), and for things you turn on yourself, like weather or your 128bit account."))
    }


    /** A new theme: every panel is coloured as it's made, so this screen starts again in it. */
    private fun restyle(change: () -> Unit) {
        change()
        prefs.touch()
        Pixel.load(this)
        SearchWidgets.refreshAll(this)
        FamilyTheme.broadcast(this)
        recreate()
    }

    private fun changed(change: () -> Unit) {
        val look = prefs.accent to prefs.theme
        change()
        prefs.touch()
        LockWallpaper.sync(this)
        SearchWidgets.refreshAll(this)
        (application as? BitApp)?.syncLockScreen()
        if (look != (prefs.accent to prefs.theme)) FamilyTheme.broadcast(this)
        render()
    }

    private fun clockText(minutes: Int): String {
        val cal = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, minutes / 60); set(java.util.Calendar.MINUTE, minutes % 60) }
        return android.text.format.DateFormat.getTimeFormat(this).format(cal.time)
    }

    private fun pickTime(current: Int, set: (Int) -> Unit) {
        android.app.TimePickerDialog(this, { _, h, m -> changed { set(h * 60 + m) } }, current / 60, current % 60,
            android.text.format.DateFormat.is24HourFormat(this)).show()
    }

    private fun shiftSection(accent: Int) {
        section("SHIFT MODE")
        body.addView(note("A second layout for work. Switch by holding empty space on home, on a schedule, or let Railtime switch it when you go on and off duty. Work starts as a copy of Home."))
        body.addView(note(if (prefs.mode == Shift.WORK) "Showing: Work layout." else "Showing: Home layout."))
        body.addView(Pixel.label(this, "SCHEDULE", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 8), 0, Pixel.dpi(context, 6)) })
        row(listOf(
            choice("ON", prefs.shiftSchedule) { changed { prefs.shiftSchedule = true; prefs.modeHeldUntil = 0L } },
            choice("OFF", !prefs.shiftSchedule) { changed { prefs.shiftSchedule = false } },
        ))
        if (!prefs.shiftSchedule) return
        val names = listOf("S", "M", "T", "W", "T", "F", "S")
        row((1..7).map { day ->
            choice(names[day - 1], day in prefs.shiftDays) {
                changed { prefs.shiftDays = if (day in prefs.shiftDays) prefs.shiftDays - day else prefs.shiftDays + day }
            }
        })
        row(listOf(
            Pixel.button(this, "FROM ${clockText(prefs.shiftStart)}", accent) { pickTime(prefs.shiftStart) { prefs.shiftStart = it } },
            Pixel.button(this, "TO ${clockText(prefs.shiftEnd)}", accent) { pickTime(prefs.shiftEnd) { prefs.shiftEnd = it } },
        ))
        body.addView(note("An end earlier than the start is an overnight shift. Switching by hand holds until the schedule next changes."))
        body.addView(Pixel.label(this, "WORK ADDRESS", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
        body.addView(android.widget.EditText(this).apply {
            setText(prefs.workAddress)
            hint = "For directions from Today's shift card"
            setHintTextColor(Pixel.MUTED)
            setTextColor(Pixel.INK)
            textSize = 15f
            isSingleLine = true
            background = PanelDrawable(context, Pixel.PANEL, Pixel.MUTED, shadow = false)
            val p = Pixel.dpi(context, 10)
            setPadding(p, p, p, p)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) {
                    prefs.workAddress = e.toString().trim()
                    prefs.touch()
                }
            })
        }.full())
        body.addView(note("Stays on this phone. DIRECTIONS TO WORK opens your maps app; bitlauncher never guesses travel times."))
    }

    private fun notificationSection(accent: Int) {
        val access = NotificationHub.hasAccess(this)
        section("NOTIFICATIONS")
        if (!access) {
            body.addView(note("Dots on icons and notifications on the pixel lock screen need notification access. Notifications stay on your phone; nothing is saved or sent."))
            body.addView(Pixel.button(this, "ALLOW NOTIFICATION ACCESS", accent) {
                try {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                } catch (e: Exception) {
                    Pixel.say(this, "Open Settings, then Notifications, then Device & app notifications, and allow bitlauncher.")
                }
            }.full())
        }
        body.addView(Pixel.label(this, "DOTS ON ICONS", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 8), 0, Pixel.dpi(context, 6)) })
        row(listOf(
            choice("NUMBERS", prefs.dots && prefs.dotNumbers) { changed { prefs.dots = true; prefs.dotNumbers = true } },
            choice("DOTS", prefs.dots && !prefs.dotNumbers) { changed { prefs.dots = true; prefs.dotNumbers = false } },
            choice("OFF", !prefs.dots) { changed { prefs.dots = false } },
        ))
        val muted = prefs.dotsMuted
        if (muted.isEmpty()) body.addView(note("To turn dots off for one noisy app, hold it on home and pick \"No dots for this app\"."))
        else {
            body.addView(note("No dots for these. Tap one to bring its dots back."))
            for (pair in muted.sortedBy { NoteCards.appName(this, it.substringBefore('/')).lowercase() }.chunked(2)) row(pair.map { key ->
                choice(NoteCards.appName(this, key.substringBefore('/')).uppercase() + "  X", false) { changed { prefs.dotsMuted = prefs.dotsMuted - key } }
            })
        }
        body.addView(Pixel.label(this, "SWIPE DOWN ON HOME OPENS", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 14), 0, Pixel.dpi(context, 6)) })
        row(listOf(
            choice("PIXEL LIST", prefs.swipeDown == "pixel") { changed { prefs.swipeDown = "pixel" } },
            choice("PHONE SHADE", prefs.swipeDown == "shade") { changed { prefs.swipeDown = "shade" } },
        ))
        body.addView(note("The pixel list: tap to open, swipe sideways to dismiss. PHONE SHADE at its top still gets you Wi-Fi, the flashlight and other quick settings."))
        body.addView(Pixel.label(this, "PIXEL POP-UPS", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 14), 0, Pixel.dpi(context, 6)) })
        for ((key, name) in NoteCards.POPUPS) {
            body.addView(choice(name.uppercase(), prefs.popups == key) { changed { prefs.popups = key } }.full())
        }
        if (prefs.popups == "everywhere" && !Popups.canDrawEverywhere(this)) {
            body.addView(note("Pop-ups over other apps need Android's \"Display over other apps\" for bitlauncher. Until then they only show on home."))
            body.addView(Pixel.button(this, "ALLOW DISPLAY OVER APPS", accent) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
                } catch (e: Exception) {
                    Pixel.say(this, "Open Settings, then Apps, then bitlauncher, and allow Display over other apps.")
                }
            }.full())
        }
        if (prefs.popups != "off") body.addView(note("Never two at once: when Android pops a notification up itself, bitlauncher stays out of the way. To get the pixel pop-up for an app instead, turn off \"Pop on screen\" for that app in Android's notification settings. Never while the phone is locked or on Do Not Disturb."))

    }

    /** Settings for the pixel lock screen, only shown while it's on. */
    private fun pixelLockSection(accent: Int) {
        section("PIXEL LOCK SCREEN")
        if (LockFixes.systemShowsLockNotifications(this)) {
            body.addView(note("Google's lock screen is still showing notifications too, so you can see them twice when it peeks through. Turn them off there; the pixel lock screen keeps showing yours."))
            body.addView(Pixel.button(this, "HIDE GOOGLE'S LOCK SCREEN NOTIFICATIONS", accent) { LockFixes.openLockNotificationSettings(this) }.full())
        }
        LockFixes.pinPadReport(this)?.let { body.addView(note(it)) }
        run {
            if (!LockService.isEnabled(this)) {
                body.addView(note("One more step, or it won't show: Android only lets bitlauncher open its lock screen when the screen turns off if bitlauncher is on in Accessibility. It reads nothing on screen; the same switch powers double-tap to lock."))
                body.addView(note("If Android says the setting is restricted: open App info for bitlauncher, tap the ⋮ menu, choose \"Allow restricted settings\", then try again."))
                body.addView(Pixel.button(this, "OPEN ACCESSIBILITY", accent) {
                    try {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    } catch (e: Exception) {
                        Pixel.say(this, "Open your phone's Settings, then Accessibility, and turn on bitlauncher.")
                    }
                }.full())
                body.addView(Pixel.button(this, "OPEN APP INFO", accent) {
                    try {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
                    } catch (e: Exception) {
                        Pixel.say(this, "Open Settings, then Apps, then bitlauncher.")
                    }
                }.full())
            } else if (prefs.lockBlocked) {
                body.addView(note("Your phone stopped the pixel lock screen from opening last time. Turning bitlauncher off and on again in Accessibility usually fixes this."))
            }
            body.addView(Pixel.label(this, "SCREEN OFF AFTER", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
            row(listOf(10 to "10 SEC", 30 to "30 SEC", 60 to "1 MIN").map { (sec, label) ->
                choice(label, prefs.lockTimeout == sec) { changed { prefs.lockTimeout = sec } }
            })
            body.addView(note("How long the pixel lock screen stays lit when nothing touches it, like Google's own."))
            toggleRow("Stay on while charging", "Keep the pixel lock screen lit while plugged in, like a bedside clock. Off: it goes dark like any other time.", prefs.lockAwakeCharging) { v ->
                changed { prefs.lockAwakeCharging = v }
            }
            body.addView(Pixel.label(this, "WHILE THE SCREEN IS OFF", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
            row(listOf(
                choice("SCREEN OFF", prefs.lockAod != "pixel") { changed { prefs.lockAod = "off" } },
                choice("PIXEL ALWAYS-ON", prefs.lockAod == "pixel") { changed { prefs.lockAod = "pixel" } },
            ))
            body.addView(note("Screen off: the pixel lock screen hides until you wake the phone. If Android's own always-on display is turned on (Settings → Display → Lock screen → Always show time and info), you'll see that instead. Pixel always-on: a dim black-and-white clock with the date and how many notifications are waiting, nothing more. It drifts a little each minute so nothing burns in. It needs Android's always-on display turned on, since that's what keeps the screen powered; the pixel clock covers it."))
            if (prefs.lockAod == "pixel" && LockFixes.systemAlwaysOn(this) == false) {
                body.addView(note("Android's always-on display is off, so the screen goes fully dark and the pixel clock can't show. Turn on Settings → Display → Lock screen → Always show time and info."))
                body.addView(choice("OPEN DISPLAY SETTINGS", false) {
                    try {
                        startActivity(android.content.Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS))
                    } catch (e: Exception) {
                        Pixel.say(this, "Open Settings, then Display, then Lock screen.")
                    }
                }.full())
            }
            body.addView(Pixel.label(this, "LOOK", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
            for (look in LockLooks.ALL) {
                body.addView(choice(look.name.uppercase(), prefs.lockStyle == look.key) { changed { prefs.lockStyle = look.key } }.full())
            }
            body.addView(note((LockLooks.ALL.firstOrNull { it.key == prefs.lockStyle } ?: LockLooks.ALL[0]).about + " PREVIEW below shows it."))
            body.addView(Pixel.label(this, "LOCK SCREEN COLOUR", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
            row(listOf(
                choice("SAME AS HOME", prefs.lockAccent == 0) { changed { prefs.lockAccent = 0 } },
                choice(if (prefs.lockAccent != 0) "MINE  ${Colors.hex(prefs.lockAccent)}" else "PICK ONE", prefs.lockAccent != 0) {
                    PixelColorPicker(this, "Lock screen colour", prefs.lockAccentOrHome) { c -> changed { prefs.lockAccent = c } }.show()
                },
            ))
            for ((label, get, set) in listOf(
                Triple("LEFT CORNER", { prefs.lockLeft }, { v: String -> prefs.lockLeft = v }),
                Triple("RIGHT CORNER", { prefs.lockRight }, { v: String -> prefs.lockRight = v }),
            )) {
                body.addView(Pixel.label(this, label, 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
                val current = get()
                val app = Corners.appKey(current)
                row(listOf(
                    choice("LIGHT", current == Corners.TORCH) { changed { set(Corners.TORCH) } },
                    choice("CAMERA", current == Corners.CAMERA) { changed { set(Corners.CAMERA) } },
                    choice("OFF", current == Corners.OFF) { changed { set(Corners.OFF) } },
                ))
                body.addView(choice(if (app != null) "APP: ${appLabel(app).uppercase()}" else "PICK AN APP", app != null) {
                    pickApp { key -> changed { set(Corners.app(key)) } }
                }.full())
            }
            body.addView(note("Press and hold a corner to use it; it fills up as you hold. Apps open as soon as you unlock (Android doesn't let apps show over the lock screen); the camera opens without unlocking."))
            body.addView(Pixel.label(this, "CLOCK FONT", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
            for ((key, name) in ClockFonts.ALL) {
                body.addView(choice(name.uppercase(), prefs.clockFont == key) { changed { prefs.clockFont = key } }.full())
            }
            body.addView(note("Used by the home screen clock too. Hold the camera or flashlight in the lock screen's bottom corners to use them. Your next alarm (within 12 hours) and next shift show on their own."))
            body.addView(Pixel.label(this, "SHOW ON LOCK SCREEN", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
            row(listOf("APP NAMES", "TITLES", "FULL TEXT").mapIndexed { i, label ->
                choice(label, prefs.lockDetail == i) { changed { prefs.lockDetail = i } }
            })
            if (prefs.lockDetail > 0 && NotificationHub.systemHidesSensitive(this)) {
                body.addView(note("Your phone is set to hide sensitive notification content on the lock screen, so only app names show. Change that in your phone's notification settings."))
            } else {
                body.addView(note("Apps that mark a notification secret never show here, and private ones only show what the app allows."))
            }
            body.addView(Pixel.label(this, "CHARGING ANIMATION", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
            body.addView(choice("OFF", prefs.chargeStyle == "off") { changed { prefs.chargeStyle = "off" } }.full())
            for ((key, name) in ChargeView.STYLES) {
                body.addView(choice(name.uppercase(), prefs.chargeStyle == key) { changed { prefs.chargeStyle = key } }.full())
            }
            body.addView(Pixel.button(this, "PREVIEW", accent) {
                startActivity(Intent(this, LockActivity::class.java))
            }.full())
        }
    }

    /** Your own theme: tap a colour to change it, then USE MY THEME. */
    private fun customThemeSection(accent: Int) {
        val mine = Pixel.custom(prefs)
        val using = !prefs.themeAuto && prefs.theme == "custom"
        body.addView(Pixel.label(this, "MY THEME", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
        val roles = listOf(Triple("bg", "BACKGROUND", mine.bg), Triple("panel", "PANELS", mine.panel), Triple("ink", "TEXT", mine.ink), Triple("muted", "QUIET TEXT", mine.muted))
        for ((role, label, c) in roles) body.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = PanelDrawable(context, Pixel.PANEL, Pixel.MUTED)
            val p = Pixel.dpi(context, 10)
            setPadding(p, p, p + Pixel.dpi(context, 2), p + Pixel.dpi(context, 2))
            isClickable = true
            setOnClickListener {
                PixelColorPicker(context, label.lowercase().replaceFirstChar { it.uppercase() }, c) { picked ->
                    // Keep the other three as they are now, so a first edit starts from the default.
                    for ((r, _, cur) in roles) if (r != role) prefs.setCustomColor(r, cur)
                    prefs.setCustomColor(role, picked)
                    prefs.touch()
                    if (Pixel.theme.key == "custom") restyle {} else render()
                }.show()
            }
            addView(View(context).apply { background = PanelDrawable(context, c, Pixel.SHADOW, shadow = false) },
                LinearLayout.LayoutParams(Pixel.dpi(context, 24), Pixel.dpi(context, 24)).apply { rightMargin = Pixel.dpi(context, 10) })
            addView(Pixel.label(context, label, 10f, Pixel.INK), LinearLayout.LayoutParams(0, -2, 1f))
            addView(Pixel.label(context, Colors.hex(c), 9f, Pixel.MUTED))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Pixel.dpi(this@SettingsActivity, 6) })
        // Say so plainly if text would be hard to read.
        if (Colors.contrast(mine.ink, mine.bg) < 4.5 || Colors.contrast(mine.ink, mine.panel) < 4.5) {
            body.addView(note("Text and background are close in brightness, so words may be hard to read. Make one lighter or darker."))
        }
        // With day and night on, it's one of the choices in each list instead.
        if (!prefs.themeAuto) body.addView(Pixel.button(this, if (using) "USING MY THEME" else "USE MY THEME", accent) {
            if (prefs.theme != "custom") restyle { prefs.theme = "custom" }
        }.full())
    }

    private fun appLabel(key: AppKey): String = try {
        val users = getSystemService(android.os.UserManager::class.java)
        val user = users.getUserForSerialNumber(key.user)
        getSystemService(android.content.pm.LauncherApps::class.java).getActivityList(key.pkg, user)
            .firstOrNull { it.componentName.className == key.cls }?.label?.toString() ?: key.pkg
    } catch (e: Exception) {
        key.pkg
    }

    /** A short pixel list of choices; tapping one runs it. */
    private fun chooseFrom(title: String, entries: List<Pair<String, () -> Unit>>) {
        val dialog = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = PanelDrawable(context, Pixel.PANEL, prefs.accent)
            val p = Pixel.dpi(context, 12)
            setPadding(p, p, p, p)
            addView(Pixel.label(context, title, 11f, prefs.accent), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Pixel.dpi(context, 8) })
            for ((name, run) in entries) addView(Pixel.label(context, name, 11f, Pixel.INK).apply {
                val q = Pixel.dpi(context, 12)
                setPadding(q, q, q, q)
                isClickable = true
                setOnClickListener { dialog.dismiss(); run() }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(box)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        dialog.show()
    }

    /** Every app on the phone, A to Z, in a pixel list; [onPick] gets the one tapped. */
    private fun pickApp(onPick: (AppKey) -> Unit) {
        val la = getSystemService(android.content.pm.LauncherApps::class.java)
        val users = getSystemService(android.os.UserManager::class.java)
        val apps = try {
            users.userProfiles.flatMap { u -> la.getActivityList(null, u).map { AppKey(it.componentName.packageName, it.componentName.className, users.getSerialNumberForUser(u)) to it.label.toString() } }
                .sortedBy { it.second.lowercase() }
        } catch (e: Exception) {
            emptyList()
        }
        if (apps.isEmpty()) {
            Pixel.say(this, "No apps found to pick from.")
            return
        }
        val dialog = android.app.Dialog(this)
        val icons = IconCache(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for ((key, name) in apps) list.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val p = Pixel.dpi(context, 10)
            setPadding(p, p, p, p)
            isClickable = true
            setOnClickListener {
                dialog.dismiss()
                onPick(key)
            }
            addView(android.widget.ImageView(context).apply {
                icons.get(key)?.let { setImageDrawable(android.graphics.drawable.BitmapDrawable(resources, it).apply { paint.isFilterBitmap = false }) }
            }, LinearLayout.LayoutParams(Pixel.dpi(context, 32), Pixel.dpi(context, 32)).apply { rightMargin = Pixel.dpi(context, 12) })
            addView(TextView(context).apply { text = name; setTextColor(Pixel.INK); textSize = 15f })
        })
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = PanelDrawable(context, Pixel.PANEL, prefs.accent)
            val p = Pixel.dpi(context, 12)
            setPadding(p, p, p, p)
            addView(Pixel.label(context, "PICK AN APP", 11f, prefs.accent), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Pixel.dpi(context, 8) })
            addView(ScrollView(context).apply { addView(list) }, LinearLayout.LayoutParams(-1, Pixel.dpi(context, 420)))
        }
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(box)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        dialog.show()
    }

    /** Five of your own apps in the chosen look. */
    private fun iconPreview(): View {
        IconStyles.current = prefs.iconStyle
        IconStyles.accent = prefs.accent
        IconStyles.tile = prefs.iconTile
        val icons = IconCache(this)
        val users = getSystemService(android.os.UserManager::class.java)
        val me = android.os.Process.myUserHandle()
        val sprites = try {
            getSystemService(android.content.pm.LauncherApps::class.java).getActivityList(null, me)
                .asSequence()
                .mapNotNull { icons.get(AppKey(it.componentName.packageName, it.componentName.className, users.getSerialNumberForUser(me))) }
                .take(5).toList()
        } catch (e: Exception) {
            emptyList()
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER
            if (sprites.isEmpty()) addView(note("Your app icons show here once home has loaded them."))
            for (s in sprites) addView(AppIconView(context).apply {
                sprite = s
                showLabel = false
            }, LinearLayout.LayoutParams(0, Pixel.dpi(context, 64), 1f))
        }
    }

    private fun section(title: String) {
        body.addView(Pixel.label(this, title, 11f, Pixel.MUTED).apply {
            setPadding(0, Pixel.dpi(context, 24), 0, Pixel.dpi(context, 8))
            sections[title] = this
        })
    }

    /** Scroll to a section further down (for switches that need setting up there). */
    private fun jumpTo(title: String) {
        if (title !in sections) {
            // It's on another page: open the page that has it.
            val owner = pages.firstOrNull { p -> page = p.title; render(); title in sections } ?: return
            page = owner.title
        }
        val v = sections[title] ?: return
        (v as? TextView)?.setTextColor(prefs.accent) // so the eye lands on it
        // Its place is only known once the page has been laid out.
        scroller.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                scroller.viewTreeObserver.removeOnPreDrawListener(this)
                scroller.scrollTo(0, (sections[title] ?: v).top)
                return true
            }
        })
        scroller.invalidate()
    }

    /** One switch: what it is on the left, ON/OFF on the right. */
    private fun toggleRow(title: String, about: String?, on: Boolean, flip: (Boolean) -> Unit) {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Pixel.dpi(context, 4), 0, Pixel.dpi(context, 4))
        }
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        text.addView(Pixel.label(this, title.uppercase(), 10f, Pixel.INK))
        if (about != null) text.addView(TextView(this).apply {
            this.text = about
            setTextColor(Pixel.MUTED)
            textSize = 12f
            setPadding(0, Pixel.dpi(context, 2), Pixel.dpi(context, 8), 0)
        })
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(choice(if (on) "ON" else "OFF", on) { flip(!on) }, LinearLayout.LayoutParams(Pixel.dpi(this, 72), -2))
        body.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    /**
     * Every on/off switch in one place. The fun ones first; then the rest of the app's switches.
     * Ones that need a permission or a choice made elsewhere can be turned off here, and turning
     * them on takes you to their own section.
     */
    private fun togglesSection(accent: Int) {
        section("TOGGLES")
        body.addView(note("Every on and off switch, together. Sounds are made once and kept in the app, never fetched, and stay quiet when your phone is on silent or vibrate."))
        body.addView(Pixel.label(this, "SOUND", 9f, accent).apply { setPadding(0, Pixel.dpi(context, 8), 0, Pixel.dpi(context, 4)) })
        for (t in Toggles.SOUND_MASTER) toggleRow(t.title, t.about, Toggles.on(prefs, t.key)) { v ->
            changed { prefs.setToggle(t.key, v) }
            if (!Sounds.audible(this)) Sounds.stopAll()
            SoundTile.refresh(this)
        }
        val master = Toggles.on(prefs, Toggles.SOUND)
        for (t in Toggles.FUN.filter { it.sound }) toggleRow(t.title, t.about + if (!master) " (All sounds is off.)" else "", Toggles.on(prefs, t.key)) { v ->
            changed { prefs.setToggle(t.key, v) }
        }
        body.addView(note(Sounds.whyQuiet(this)?.let { "Right now you won't hear anything: $it" } ?: "Sound is on. Each switch above decides its own sounds."))
        body.addView(Pixel.button(this, "TEST SOUND", accent) {
            val why = Sounds.whyQuiet(this, Toggles.UI_SOUNDS)
            if (why == null && Sounds.play(this, "sfx_trophy", Toggles.UI_SOUNDS, 0.7f)) Pixel.say(this, "Playing. If you heard nothing, turn up your phone's notification volume.")
            else Pixel.say(this, why ?: "That sound couldn't play.")
        }.full())

        body.addView(Pixel.label(this, "FUN", 9f, accent).apply { setPadding(0, Pixel.dpi(context, 14), 0, Pixel.dpi(context, 4)) })
        for (t in Toggles.FUN.filter { !it.sound }) toggleRow(t.title, t.about, Toggles.on(prefs, t.key)) { v -> changed { prefs.setToggle(t.key, v) } }
        if (prefs.goldTrain) toggleRow("Gold train", "From the cheat code. Enter it again, or turn it off here.", true) { v -> changed { prefs.goldTrain = v } }
        body.addView(Pixel.label(this, "EVERYTHING ELSE", 9f, accent).apply { setPadding(0, Pixel.dpi(context, 14), 0, Pixel.dpi(context, 4)) })
        fun simple(title: String, on: Boolean, set: (Boolean) -> Unit) = toggleRow(title, null, on) { v -> changed { set(v) } }
        fun elsewhere(title: String, on: Boolean, where: String, off: () -> Unit) =
            toggleRow(title, if (on) null else "Turn on in $where.", on) { v -> if (v) jumpTo(where) else changed { off() } }
        simple("App labels", prefs.labels) { prefs.labels = it }
        simple("Home clock", prefs.homeClock) { prefs.homeClock = it }
        simple("Animations", prefs.animations) { prefs.animations = it }
        simple("Notification dots", prefs.dots) { prefs.dots = it }
        simple("Numbers on dots", prefs.dotNumbers) { prefs.dotNumbers = it }
        simple("Seasons in the scene", prefs.sceneSeasons) { prefs.sceneSeasons = it }
        simple("Scene visitors", prefs.sceneVisitors) { prefs.sceneVisitors = it }
        simple("Search bar on home", prefs.homeSearchBar) { prefs.homeSearchBar = it }
        simple("Remember searches", prefs.searchHistory) { prefs.searchHistory = it }
        simple("Search suggestions as you type", prefs.searchSuggest) { prefs.searchSuggest = it }
        simple("Keyboard opens with drawer", prefs.drawerKeyboard) { prefs.drawerKeyboard = it }
        simple("Lock home layout", prefs.layoutLocked) { prefs.layoutLocked = it }
        simple("Fahrenheit", prefs.fahrenheit) { prefs.fahrenheit = it }
        simple("Automatic backup", prefs.autoBackup) { prefs.autoBackup = it }
        simple("Lock screen stays on while charging", prefs.lockAwakeCharging) { prefs.lockAwakeCharging = it }
        elsewhere("Weather", prefs.weather, "WEATHER") { prefs.weather = false }
        elsewhere("Pixel lock screen", prefs.lockScreen, "LOCK SCREEN") { prefs.lockScreen = false }
        elsewhere("Scene on phone lock screen", prefs.lockWallpaper, "SCENE") { prefs.lockWallpaper = false; LockWallpaper.clear(this) }
        elsewhere("Search contacts", prefs.searchContacts, "APP DRAWER") { prefs.searchContacts = false }
        elsewhere("Search your files", prefs.searchFiles, "BITTER SEARCHER") { prefs.searchFiles = false }
        elsewhere("Shift mode schedule", prefs.shiftSchedule, "SHIFT MODE") { prefs.shiftSchedule = false }
    }

    /** Chiptune ringtones, alarms and chimes to hear and add to the phone. */
    private fun ringtonesSection(accent: Int) {
        section("RINGTONES, ALARMS & CHIMES")
        body.addView(note("Chiptune ringtones, alarms and notification chimes. Tap one to hear it, then add them all to your phone and pick them in Android's Sound settings or your Clock app."))
        for (kind in Chimes.Kind.values()) {
            val tunes = Chimes.ALL.filter { it.kind == kind }
            body.addView(note(kind.words.replaceFirstChar { it.uppercase() }))
            for (three in tunes.chunked(3)) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                for (t in three) row.addView(Pixel.button(this, t.name.uppercase(), accent) { Pixel.say(this, Chimes.preview(this, t)) },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = Pixel.dpi(this@SettingsActivity, 4)
                        bottomMargin = Pixel.dpi(this@SettingsActivity, 4)
                    })
                repeat(3 - three.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
                body.addView(row)
            }
        }
        body.addView(Pixel.button(this, "ADD ALL TO PHONE SOUNDS", accent) {
            Chimes.stopPreview()
            Pixel.say(this, Chimes.addToPhone(this))
        }.full())
    }

    /** Eight buzz patterns, felt as you pick them, and where they play. */
    private fun hapticsSection(accent: Int) {
        section("HAPTICS")
        body.addView(note("Little buzzes, each with its own rhythm. Tap one to feel it and pick it. Off keeps Android's own small tap."))
        for (h in Haptics.ALL) {
            body.addView(choice(h.name.uppercase(), prefs.hapticStyle == h.key) {
                changed { prefs.hapticStyle = h.key }
                if (!Haptics.play(this, h)) Pixel.say(this, "Couldn't buzz: this phone has no vibration, or touch vibration is off in its Sound settings.")
            }.full())
            body.addView(note(h.about))
        }
        body.addView(choice("OFF", prefs.hapticStyle == Haptics.OFF) { changed { prefs.hapticStyle = Haptics.OFF } }.full())
        if (prefs.hapticStyle != Haptics.OFF) {
            body.addView(Pixel.label(this, "BUZZ WHEN", 9f, accent).apply { setPadding(0, Pixel.dpi(context, 14), 0, Pixel.dpi(context, 4)) })
            for (m in Haptics.Moment.values()) toggleRow(m.title, m.about, Haptics.momentOn(prefs, m)) { v -> changed { prefs.setToggle(m.key, v) } }
        }
    }

    private fun trophiesSection() {
        section("TROPHIES")
        val got = prefs.trophies
        body.addView(note("${got.size} of ${Trophies.ALL.size}. Earned on this phone, kept in your backup." + if (!Toggles.on(prefs, Toggles.TROPHIES)) " Achievements are off, so no new ones for now." else ""))
        for (t in Trophies.ALL) {
            val earned = t.id in got
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Pixel.dpi(context, 4), 0, Pixel.dpi(context, 4))
            }
            row.addView(TrophyIcon(this, earned), LinearLayout.LayoutParams(Pixel.dpi(this, 26), Pixel.dpi(this, 22)))
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(Pixel.dpi(context, 10), 0, 0, 0)
                addView(Pixel.label(context, if (earned) t.name else "???", 10f, if (earned) Pixel.INK else Pixel.MUTED))
                addView(TextView(context).apply { text = t.how; setTextColor(Pixel.MUTED); textSize = 12f })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            body.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /** Which pet, and its coat, each shown as it'll look on the dock. */
    private fun petSection() {
        section("PET")
        val kind = Pets.kind(prefs.petKind)
        val coat = Pets.coat(kind, prefs.petCoat)
        body.addView(note(if (Toggles.on(prefs, Toggles.PET)) "Lives on your dock, jumps from app to app and plays with them. Switch it, or what it does, in ALL SWITCHES."
            else "The pet is off. Turn it on in ALL SWITCHES."))
        fun card(label: String, selected: Boolean, preview: View, onClick: () -> Unit): View = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = Pixel.dpi(context, 6)
            setPadding(pad, pad, pad, pad)
            background = PanelDrawable(context, if (selected) withAlpha(prefs.accent, 60) else Pixel.PANEL, if (selected) prefs.accent else Pixel.MUTED)
            addView(preview, LinearLayout.LayoutParams(-1, Pixel.dpi(context, 52)))
            addView(Pixel.label(context, label.uppercase(), 9f, if (selected) prefs.accent else Pixel.INK).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2))
            isClickable = true
            setOnClickListener { onClick() }
        }
        row(Pets.ALL.map { k ->
            card(k.name, k === kind, PetPreview(this, k, Pets.coat(k, if (k === kind) coat.key else ""))) {
                changed { prefs.petKind = k.key; prefs.petCoat = "" }
            }
        })
        body.addView(Pixel.label(this, "COAT", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 12), 0, Pixel.dpi(context, 6)) })
        row(kind.coats.map { c ->
            card(c.name, c === coat, PetPreview(this, kind, c)) { changed { prefs.petCoat = c.key } }
        })
    }

    private fun note(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Pixel.MUTED)
        textSize = 13f
        setPadding(0, Pixel.dpi(context, 4), 0, Pixel.dpi(context, 8))
    }

    private fun choice(label: String, selected: Boolean, onClick: () -> Unit): TextView =
        Pixel.label(this, label, 10f, if (selected) Pixel.BG else Pixel.INK).apply {
            gravity = Gravity.CENTER
            val p = Pixel.dpi(context, 12)
            setPadding(p / 2, p, p / 2, p)
            background = PanelDrawable(context, if (selected) prefs.accent else Pixel.PANEL, if (selected) prefs.accent else Pixel.MUTED)
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun gap() = body.addView(View(this), LinearLayout.LayoutParams(-1, Pixel.dpi(this, 6)))

    private fun row(views: List<View>) {
        val row = LinearLayout(this)
        views.forEachIndexed { i, v ->
            row.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) leftMargin = Pixel.dpi(this@SettingsActivity, 6)
            })
        }
        body.addView(row)
    }

    private fun View.full(): View = apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Pixel.dpi(this@SettingsActivity, 6)
        }
    }

    // ---------------------------------------------------------------- default home

    private fun isDefaultHome(): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val current = packageManager.resolveActivity(home, 0)?.activityInfo?.packageName
        return current == packageName
    }

    private fun askToBeHome() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val roles = getSystemService(RoleManager::class.java)
                if (roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                    @Suppress("DEPRECATION")
                    startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_HOME)
                    return
                }
            }
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (e: Exception) {
            Pixel.say(this, "Open your phone's Settings, then Apps, then Default apps, and pick bitlauncher.")
        }
    }

    // ---------------------------------------------------------------- backup

    private fun backup() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, "bitlauncher-backup.json")
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_BACKUP)
    }

    private fun restore() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_RESTORE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        HiddenVault.onResult(requestCode, resultCode == RESULT_OK)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_BACKUP -> try {
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(LayoutStore.backup(this, prefs).toByteArray()) }
                Pixel.say(this, "Backed up.")
            } catch (e: Exception) {
                Pixel.say(this, "The backup couldn't be written to that file.")
            }
            REQ_RESTORE -> try {
                val text = contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                restored(LayoutStore.restore(this, prefs, text))
            } catch (e: IllegalArgumentException) {
                Pixel.say(this, e.message ?: "That file isn't a bitlauncher backup.")
            } catch (e: Exception) {
                Pixel.say(this, "That backup couldn't be read.")
            }
        }
    }

    /** After a restore: home starts fresh from the restored layout. */
    private fun restored(dropped: Int) {
        startActivity(Intent(this, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
        Pixel.say(this, if (dropped > 0) "Restored. $dropped widget${if (dropped == 1) "" else "s"} need adding again." else "Restored.")
        finish()
    }

    // ---------------------------------------------------------------- 128bit account

    private val account by lazy { FamilyAccount(this) }

    private fun accountSection(accent: Int) {
        section("128BIT ACCOUNT")
        if (!account.signedIn) {
            body.addView(note("The same account as 128bitFIT, Play and Tracker. Signed in, bitlauncher backs up your layouts and settings, and Today shows your quests and 128bit activity."))
            val email = field("EMAIL", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, accent)
            val password = field("PASSWORD", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD, accent)
            body.addView(email.full())
            body.addView(password.full())
            row(listOf(
                Pixel.button(this, "SIGN IN", accent) {
                    if (email.text.isBlank() || password.text.isEmpty()) {
                        Pixel.say(this, "Type your email and password first.")
                        return@button
                    }
                    account.signIn(email.text.toString(), password.text.toString()) { r -> afterSignIn(r) }
                },
                Pixel.button(this, "GOOGLE", accent) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(account.googleUrl())))
                    } catch (e: Exception) {
                        Pixel.say(this, "No browser found for Google sign-in.")
                    }
                },
            ))
            return
        }
        body.addView(note("Signed in as ${account.email}." + if (account.lastBackup > 0)
            " Last backup ${android.text.format.DateUtils.getRelativeTimeSpanString(account.lastBackup)}." else " Not backed up yet."))
        row(listOf(
            Pixel.button(this, "BACK UP NOW", accent) {
                account.backUp(LayoutStore.backupJson(this, prefs)) { r ->
                    Pixel.say(this, r.exceptionOrNull()?.message ?: "Backed up to your 128bit account.")
                    if (r.isSuccess) account.backupProblem = null
                    render()
                }
            },
            Pixel.button(this, "RESTORE", accent) { restoreFromAccount() },
        ))
        body.addView(Pixel.label(this, "AUTO BACKUP", 9f, Pixel.MUTED).apply { setPadding(0, Pixel.dpi(context, 10), 0, Pixel.dpi(context, 6)) })
        row(listOf(
            choice("ON", prefs.autoBackup) { changed { prefs.autoBackup = true } },
            choice("OFF", !prefs.autoBackup) { changed { prefs.autoBackup = false } },
        ))
        body.addView(note("Backs up after you change something, at most every ten minutes, when you leave home."))
        account.backupProblem?.let { body.addView(note("The last automatic backup didn't work: $it")) }
        body.addView(Pixel.button(this, "SIGN OUT", accent) {
            account.signOut()
            render()
        }.full())
    }

    private fun field(hint: String, type: Int, accent: Int) = NoDropEditText(this).apply {
        this.hint = hint
        typeface = Pixel.font(context)
        textSize = 12f
        setTextColor(Pixel.INK)
        setHintTextColor(Pixel.MUTED)
        inputType = type
        isSingleLine = true
        background = PanelDrawable(context, Pixel.BG, Pixel.MUTED)
        val p = Pixel.dpi(context, 12)
        setPadding(p, p, p, p)
    }

    private fun afterSignIn(r: Result<Unit>) {
        if (r.isFailure) {
            Pixel.say(this, r.exceptionOrNull()?.message ?: "Couldn't sign in.")
            return
        }
        Pixel.say(this, "Signed in.")
        render()
        // This phone has never backed up (a new phone, say): offer what's already in the account.
        // It asks before replacing anything.
        if (account.lastBackup == 0L) account.fetchBackup { b -> if (b.getOrNull() != null) restoreFromAccount() }
    }

    private fun restoreFromAccount() {
        account.fetchBackup { r ->
            val backup = r.getOrElse {
                Pixel.say(this, it.message ?: "Couldn't reach your 128bit account.")
                return@fetchBackup
            }
            if (backup == null) {
                Pixel.say(this, "There's no backup in your account yet.")
                return@fetchBackup
            }
            android.app.AlertDialog.Builder(this)
                .setTitle("Restore from your account?")
                .setMessage("Your home screen, Work layout and settings will be replaced with the backup.")
                .setPositiveButton("Restore") { _, _ ->
                    try {
                        restored(LayoutStore.restore(this, prefs, backup.toString()))
                    } catch (e: Exception) {
                        Pixel.say(this, "That backup couldn't be read.")
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    /** Google sign-in comes back here (bitlauncher://family-auth?code=...). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Already open: go where search pointed (it's drawn in onResume, right after this).
        intent.getStringExtra(EXTRA_PAGE)?.let { page = it }
        intent.getStringExtra(EXTRA_SECTION)?.let { landing = it }
        handleSignInReturn(intent)
    }

    private fun handleSignInReturn(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "bitlauncher") return
        val code = data.getQueryParameter("code")
        if (code == null) {
            Pixel.say(this, data.getQueryParameter("error_description") ?: "Google sign-in was cancelled.")
            return
        }
        account.finishGoogle(code) { r -> afterSignIn(r) }
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_FILES) {
            if (FileSearch.allowed(this)) changed { prefs.searchFiles = true } else Pixel.say(this, "Files stay out of search: bitlauncher wasn't allowed to see them.")
            return
        }
        if (requestCode == REQ_LOCATION) {
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) changed { prefs.weather = true }
            else Pixel.say(this, "Weather stays off: bitlauncher wasn't allowed a rough location.")
            return
        }
        if (requestCode == REQ_KB_CONTACTS) {
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) changed { prefs.kbContacts = true }
            else Pixel.say(this, "Contact names stay off: bitlauncher wasn't allowed to read contacts.")
            return
        }
        if (requestCode != REQ_CONTACTS) return
        val granted = grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) changed { prefs.searchContacts = true }
        else Pixel.say(this, "Contact search stays off: bitlauncher wasn't allowed to read contacts.")
    }

    companion object {
        const val WORDS_PAGE = "YOUR WORDS"
        const val SHORTCUTS_PAGE = "SHORTCUTS"
        private const val REQ_CONTACTS = 24
        private const val REQ_KB_CONTACTS = 26
        private const val REQ_FILES = 41
        private const val REQ_LOCATION = 25
        private const val REQ_HOME = 21
        private const val REQ_BACKUP = 22
        private const val REQ_RESTORE = 23

        /** Open Settings on one page, by its title. */
        const val EXTRA_PAGE = "page"
        /** A section to scroll to, by its title. */
        const val EXTRA_SECTION = "section"
    }
}
