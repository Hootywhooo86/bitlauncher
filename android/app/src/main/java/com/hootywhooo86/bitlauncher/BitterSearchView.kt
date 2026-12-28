package com.hootywhooo86.bitlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray

/** Your recent searches, on this phone only. Off in settings means none are kept. */
object SearchHistory {
    private const val MAX = 20
    private fun sp(c: Context) = c.getSharedPreferences("searchHistory", Context.MODE_PRIVATE)

    fun all(c: Context): List<String> = try {
        val a = JSONArray(sp(c).getString("q", "[]"))
        (0 until a.length()).map { a.getString(it) }
    } catch (e: Exception) {
        emptyList()
    }

    fun add(c: Context, q: String) {
        val t = q.trim()
        if (t.isEmpty() || !Prefs(c).searchHistory) return
        val list = (listOf(t) + all(c).filter { !it.equals(t, ignoreCase = true) }).take(MAX)
        sp(c).edit().putString("q", JSONArray(list).toString()).apply()
    }

    fun remove(c: Context, q: String) = sp(c).edit().putString("q", JSONArray(all(c).filter { it != q }).toString()).apply()

    fun clear(c: Context) = sp(c).edit().remove("q").apply()
}

/** Bitter Searcher's look: bar style, where the bar sits, the app row, history, the web. */
object SearchLooks {
    val BARS = listOf("panel" to "Panel", "underline" to "Underline", "plain" to "Plain")
    val POSITIONS = listOf("top" to "Top", "bottom" to "Bottom (by the keyboard)")
    val APP_ROWS = listOf(0 to "Off", 4 to "4", 5 to "5", 6 to "6")
    val ENGINES = listOf("bit" to "Bit Browser", "google" to "Google", "duck" to "DuckDuckGo")
}

/**
 * The search screen: the box, a row of apps (your usual ones, then matches as you type), and
 * below that the answers in groups, or your recent searches and things to try. Laid out
 * top-down, or bottom-up by the keyboard. Whatever the keyboard's Go will do is marked.
 */
class BitterSearchView(
    context: Context,
    private val icons: IconCache,
    private val apps: () -> List<AppEntry>,
    private val onOpenApp: (AppEntry) -> Unit,
    private val engine: BitterSearch,
) : LinearLayout(context) {
    private val prefs = Prefs(context)
    private val accent = prefs.accent
    val field = EditText(context)
    private val appRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val rowBox = LinearLayout(context).apply { orientation = VERTICAL }
    private val results = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(results) }
    private val clear = Pixel.label(context, "X", 13f, Pixel.MUTED)
    private val menu = PixelMenu(context, accent)
    private val usage = Usage(context)
    private var shownApps: List<AppEntry> = emptyList()
    private var answers: List<DrawerView.Answer> = emptyList()
    private var typed: String? = null

    init {
        orientation = VERTICAL
        val pad = dp(14)
        setPadding(pad, 0, pad, 0)
        val bar = FrameLayout(context).apply {
            val p = dp(12)
            when (prefs.searchBar) {
                "underline" -> {
                    background = UnderlineDrawable(context, accent)
                    setPadding(dp(4), p, dp(4), p)
                }
                "plain" -> setPadding(dp(4), p, dp(4), p)
                else -> {
                    background = PanelDrawable(context, Pixel.PANEL, accent)
                    setPadding(p, p, p + dp(2), p + dp(2))
                }
            }
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(PixelIcons.view(context, "search"), LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(10) })
                addView(field.apply {
                    hint = "Search or ask"
                    setHintTextColor(Pixel.MUTED)
                    setTextColor(Pixel.INK)
                    textSize = 18f
                    background = null
                    isSingleLine = true
                    imeOptions = EditorInfo.IME_ACTION_GO
                    setPadding(0, 0, 0, 0)
                }, LayoutParams(0, -2, 1f))
                addView(clear.apply {
                    gravity = Gravity.CENTER
                    isClickable = true
                    contentDescription = "Clear"
                    setOnClickListener { field.setText("") }
                }, LayoutParams(dp(40), dp(32)))
            })
        }
        rowBox.addView(appRow, LayoutParams(-1, dp(prefs.iconDp() + 40)))
        val top = prefs.searchPosition != "bottom"
        val gap = dp(10)
        if (top) {
            addView(bar, LayoutParams(-1, -2))
            addView(rowBox, LayoutParams(-1, -2).apply { topMargin = gap })
            addView(scroll, LayoutParams(-1, 0, 1f).apply { topMargin = gap })
        } else {
            // Bottom-up: results grow upwards from just above the apps and the box.
            scroll.isFillViewport = true
            results.gravity = Gravity.BOTTOM
            addView(scroll, LayoutParams(-1, 0, 1f))
            addView(rowBox, LayoutParams(-1, -2).apply { topMargin = gap })
            addView(bar, LayoutParams(-1, -2).apply { topMargin = gap; bottomMargin = gap })
        }
        engine.onMore = { render() }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = render()
        })
        field.setOnEditorActionListener { _, action, event ->
            if (action == EditorInfo.IME_ACTION_GO || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                val q = field.text.toString()
                SearchHistory.add(context, q)
                val app = goesToApp(q)
                if (app != null) onOpenApp(app) else answers.firstOrNull()?.action?.invoke()
                true
            } else false
        }
        render()
    }

    private fun dp(v: Int) = Pixel.dpi(context, v)

    /** The app Go opens, if what's typed clearly means one. */
    private fun goesToApp(q: String): AppEntry? = shownApps.firstOrNull()?.takeIf { q.isNotBlank() && AppSearch.sure(it, q) }

    fun showKeyboard() {
        field.requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
    }

    /** The apps for the row: matches when typing, your usual apps when not. */
    fun appsFor(q: String): List<AppEntry> {
        val all = apps()
        val n = prefs.searchApps
        if (n == 0) return emptyList()
        if (q.isBlank()) {
            val byId = all.associateBy { it.key.id() }
            val recent = usage.recent().mapNotNull { byId[it.id()] }
            val most = all.sortedByDescending { usage.count(it.key) }
            return (recent + most).distinctBy { it.key.id() }.take(n)
        }
        return AppSearch.find(all, q) { usage.count(it.key) }.take(n)
    }

    fun render() {
        val q = field.text.toString()
        clear.visibility = if (q.isEmpty()) INVISIBLE else VISIBLE
        if (q != typed) scroll.scrollTo(0, 0) // a new question starts at the top; late results don't jump
        typed = q
        shownApps = appsFor(q)
        val goApp = goesToApp(q)
        appRow.removeAllViews()
        for (a in shownApps) appRow.addView(AppIconView(context).apply {
            tagItem = a.key
            sprite = icons.get(a.key)
            label = a.label
            this.accent = this@BitterSearchView.accent
            iconSizeDp = prefs.iconDp()
            showLabel = true
            if (a === goApp) background = PanelDrawable(context, blend(Pixel.BG, this@BitterSearchView.accent, 0.2f), this@BitterSearchView.accent, shadow = false)
            setOnClickListener {
                if (q.isNotBlank()) SearchHistory.add(context, q)
                onOpenApp(a)
            }
            setOnLongClickListener { appMenu(this, a); true }
        }, LayoutParams(0, -1, 1f))
        // Keep empty slots, so the row's icons stay the same size. With nothing to show, no row at all.
        repeat((prefs.searchApps - shownApps.size).coerceAtLeast(0)) { appRow.addView(View(context), LayoutParams(0, -1, 1f)) }
        rowBox.visibility = if (shownApps.isEmpty()) GONE else VISIBLE

        results.removeAllViews()
        if (q.isBlank()) {
            answers = emptyList()
            blank()
            return
        }
        answers = engine.answers(q, shownApps.size)
        fun run(a: DrawerView.Answer) {
            SearchHistory.add(context, q)
            a.action()
        }
        val go = if (goApp == null) answers.firstOrNull() else null
        // Other places to look come last; everything found here comes before them.
        for ((group, list) in answers.groupBy { it.group }.toList().sortedBy { it.first == DrawerView.Group.ELSEWHERE }) when (group) {
            DrawerView.Group.ANSWER -> for (a in list) results.addView(card(a) { run(a) }, spaced())
            DrawerView.Group.ELSEWHERE -> elsewhere(list, ::run)
            else -> {
                heading(group.heading)
                panel(list.map { a -> row(a.art, a.title, a.detail, q, a.pkg, a.more, go = a === go) { run(a) } })
            }
        }
    }

    /** Nothing typed yet: what you looked for lately, and what this box can do. */
    private fun blank() {
        val history = if (prefs.searchHistory) SearchHistory.all(context) else emptyList()
        if (history.isNotEmpty()) {
            heading("RECENT")
            panel(history.take(6).map { h ->
                row("history", h, null, more = listOf("X" to {
                    SearchHistory.remove(context, h)
                    render()
                })) { ask(h) }
            })
            results.addView(Pixel.label(context, "CLEAR RECENT SEARCHES", 8f, Pixel.MUTED).apply {
                gravity = Gravity.END
                val p = dp(8)
                setPadding(p, p, p, p)
                isClickable = true
                setOnClickListener {
                    SearchHistory.clear(context)
                    render()
                }
            })
        }
        heading("TRY")
        val home = Ask.homeCurrency()
        val tries = listOf(
            "timer" to "timer 10 min", "money" to if (home == "USD") "20 eur in usd" else "20 usd in ${home.lowercase()}",
            "sum" to "15% of 80", "swap" to "5 km to mi", "alarm" to "alarm 7:30", "torch" to "flashlight",
        )
        for (pair in tries.chunked(2)) {
            val line = LinearLayout(context)
            pair.forEachIndexed { i, (art, text) ->
                line.addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = PanelDrawable(context, Pixel.PANEL, withAlpha(Pixel.MUTED, 110))
                    val p = dp(10)
                    setPadding(p, p, p, p)
                    isClickable = true
                    setOnClickListener { ask(text) }
                    addView(ArtView(context, art), LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(10) })
                    addView(TextView(context).apply {
                        this.text = text
                        setTextColor(Pixel.INK)
                        textSize = 14f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }, LayoutParams(0, -2, 1f))
                }, LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(8) })
            }
            results.addView(line, LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun ask(q: String) {
        field.setText(q)
        field.setSelection(field.length())
    }

    private fun spaced() = LayoutParams(-1, -2).apply { bottomMargin = dp(10) }

    private fun heading(text: String) = results.addView(Pixel.label(context, text, 9f, accent).apply { setPadding(dp(4), dp(8), 0, dp(8)) })

    /** Rows together on one panel, with a thin line between. */
    private fun panel(rows: List<View>) {
        results.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            background = PanelDrawable(context, Pixel.PANEL, withAlpha(Pixel.MUTED, 110))
            val p = dp(4)
            setPadding(p, p, p + dp(2), p + dp(2))
            rows.forEachIndexed { i, r ->
                if (i > 0) addView(View(context).apply { setBackgroundColor(withAlpha(Pixel.MUTED, 50)) },
                    LayoutParams(-1, dp(1)).apply { leftMargin = dp(8); rightMargin = dp(8) })
                addView(r, LayoutParams(-1, -2))
            }
        }, spaced())
    }

    /** An answer worth reading from across the room: big pixel text, and a button that says what it does. */
    private fun card(a: DrawerView.Answer, onClick: () -> Unit): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = PanelDrawable(context, blend(Pixel.PANEL, accent, 0.1f), accent)
        val p = dp(14)
        setPadding(p, p, p + dp(2), p + dp(2))
        isClickable = true
        setOnClickListener { onClick() }
        addView(ArtView(context, a.art), LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(14) })
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            val size = when { a.big == null -> 13f; a.title.length <= 9 -> 28f; a.title.length <= 15 -> 21f; else -> 15f }
            addView(Pixel.label(context, a.title.uppercase(), size, Pixel.INK).apply { maxLines = 2 })
            addView(Pixel.label(context, a.detail.substringBefore("  ·  tap to copy").uppercase(), 8f, Pixel.MUTED).apply {
                setPadding(0, dp(8), 0, 0)
                setLineSpacing(Pixel.dp(context, 3f), 1f)
            })
        }, LayoutParams(0, -2, 1f))
        a.big?.let { addView(small(it, accent, onClick), LayoutParams(-2, -2).apply { leftMargin = dp(10) }) }
    }

    /** YouTube, Maps and the rest: the same words, somewhere else. One row of buttons. */
    private fun elsewhere(list: List<DrawerView.Answer>, run: (DrawerView.Answer) -> Unit) {
        heading(DrawerView.Group.ELSEWHERE.heading)
        val line = LinearLayout(context)
        list.forEachIndexed { i, a ->
            line.addView(LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                background = PanelDrawable(context, Pixel.PANEL, withAlpha(Pixel.MUTED, 110))
                setPadding(dp(2), dp(10), dp(4), dp(10))
                isClickable = true
                contentDescription = a.title
                setOnClickListener { run(a) }
                addView(ArtView(context, a.art), LayoutParams(dp(24), dp(24)))
                val name = when (a.art) { "play" -> "YOUTUBE"; "map" -> "MAPS"; "store" -> "STORE"; else -> "WIKI" }
                addView(Pixel.label(context, name, 8f, Pixel.INK).apply { setPadding(0, dp(6), 0, 0) }, LayoutParams(-2, -2))
            }, LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(6) })
        }
        results.addView(line, spaced())
    }

    private fun small(text: String, color: Int, onClick: () -> Unit): TextView = Pixel.label(context, text, 9f, if (color == accent) Pixel.BG else Pixel.INK).apply {
        gravity = Gravity.CENTER
        background = PanelDrawable(context, if (color == accent) accent else Pixel.PANEL, color, shadow = false)
        setPadding(dp(10), dp(9), dp(10), dp(9))
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** [text] with the part that was typed in the accent. */
    private fun marked(text: String, q: String): CharSequence {
        val at = if (q.isBlank()) -1 else text.indexOf(q.trim(), ignoreCase = true)
        if (at < 0) return text
        return android.text.SpannableString(text).apply {
            setSpan(android.text.style.ForegroundColorSpan(accent), at, at + q.trim().length, 0)
        }
    }

    private fun row(art: String, title: String, detail: String?, q: String = "", pkg: String? = null, more: List<Pair<String, () -> Unit>> = emptyList(),
        go: Boolean = false, onClick: () -> Unit): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(9), dp(4), dp(9))
        isClickable = true
        foreground = context.getDrawable(android.R.drawable.list_selector_background)
        setOnClickListener { onClick() }
        // The app's own icon if it's on the row of apps this screen knows, else our picture for it.
        val sprite = pkg?.let { p -> apps().firstOrNull { it.key.pkg == p } }?.let { icons.get(it.key) }
        val picture: View = if (sprite != null) android.widget.ImageView(context).apply {
            setImageDrawable(android.graphics.drawable.BitmapDrawable(resources, sprite).apply { paint.isFilterBitmap = false })
        } else ArtView(context, art)
        addView(picture, LayoutParams(dp(26), dp(26)).apply { leftMargin = dp(2); rightMargin = dp(14) })
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(TextView(context).apply {
                text = marked(title, q)
                setTextColor(Pixel.INK)
                textSize = 16f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (detail != null) addView(Pixel.label(context, detail.uppercase(), 8f, Pixel.MUTED).apply {
                setPadding(0, dp(3), 0, 0)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }, LayoutParams(0, -2, 1f))
        for ((name, run) in more) {
            if (name == "X") addView(Pixel.label(context, "X", 10f, Pixel.MUTED).apply {
                val p = dp(10)
                setPadding(p, p, p, p)
                isClickable = true
                setOnClickListener { run() }
                contentDescription = "Remove from recent searches"
            }) else addView(small(name, Pixel.MUTED, run), LayoutParams(-2, -2).apply { leftMargin = dp(6) })
        }
        if (go) addView(Pixel.label(context, "GO", 8f, accent).apply {
            background = PanelDrawable(context, blend(Pixel.PANEL, accent, 0.2f), accent, shadow = false)
            setPadding(dp(6), dp(5), dp(6), dp(5))
            contentDescription = "Go on the keyboard opens this"
        }, LayoutParams(-2, -2).apply { leftMargin = dp(6); rightMargin = dp(4) })
    }

    private fun appMenu(view: AppIconView, a: AppEntry) {
        if (a.key.user != 0L) return // a work app: its details belong to the work profile
        val uri = android.net.Uri.fromParts("package", a.key.pkg, null)
        fun open(i: android.content.Intent, what: String) = try {
            context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Pixel.say(context, "Couldn't open $what.")
        }
        menu.show(view, listOf(
            PixelMenu.Entry("Open") { onOpenApp(a) },
            PixelMenu.Entry("App info") { open(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri), "app info") },
            PixelMenu.Entry("Uninstall") { open(android.content.Intent(android.content.Intent.ACTION_DELETE, uri), "the uninstaller") },
        ), view.iconRect())
    }
}

/** Just a line under the box, in the accent. */
class UnderlineDrawable(context: Context, private val ink: Int) : android.graphics.drawable.Drawable() {
    private val h = Pixel.dp(context, 2f)
    private val p = Paint().apply { color = ink }
    override fun draw(c: Canvas) {
        val r = bounds
        c.drawRect(r.left.toFloat(), r.bottom - h, r.right.toFloat(), r.bottom.toFloat(), p)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** The Bitter Searcher bar at the bottom of home (under the dock), drawn like its widget. */
class HomeSearchBar(context: Context) : View(context) {
    var accent = Pixel.ACCENTS[0]
        set(v) { field = v; bmp = null; invalidate() }
    private var bmp: android.graphics.Bitmap? = null

    init {
        isClickable = true
        contentDescription = "Bitter Searcher"
        setOnClickListener {
            context.startActivity(android.content.Intent(context, SearchActivity::class.java).putExtra(SearchActivity.EXTRA_MODE, "search"))
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        bmp = null
    }

    override fun onDraw(c: Canvas) {
        if (width <= 0 || height <= 0) return
        val b = bmp ?: SearchWidgets.render(context, width, height, "BITTER SEARCHER",
            arrayOf(".###..", "#...#.", "#...#.", "#...#.", ".###..", "....##", ".....#"), accent, PixelIcons.get(context, "search")).also { bmp = it }
        c.drawBitmap(b, 0f, 0f, null)
    }
}
