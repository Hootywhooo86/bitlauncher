package com.hootywhooo86.bitlauncher

import org.json.JSONArray
import org.json.JSONObject

/** The three grid sizes. Columns x rows of the home screen. */
enum class GridSize(val cols: Int, val rows: Int, val key: String) {
    SMALL(4, 5, "4x5"),
    MEDIUM(5, 6, "5x6"),
    LARGE(6, 7, "6x7"),
    HUGE(7, 9, "7x9");

    /** The dock has one slot per column, up to seven. */
    val dockSlots: Int get() = minOf(cols, 7)

    companion object {
        fun fromKey(key: String?): GridSize = entries.firstOrNull { it.key == key } ?: MEDIUM
    }
}

/** One launchable activity: package, activity class, and the user profile it belongs to. */
data class AppKey(val pkg: String, val cls: String, val user: Long) {
    fun id(): String = "$pkg/$cls/$user"

    fun toJson(): JSONObject = JSONObject().put("pkg", pkg).put("cls", cls).put("user", user)

    companion object {
        fun fromJson(o: JSONObject) = AppKey(o.getString("pkg"), o.getString("cls"), o.optLong("user", 0))
    }
}

sealed class Item {
    abstract var x: Int
    abstract var y: Int
    open val spanX: Int get() = 1
    open val spanY: Int get() = 1

    abstract fun toJson(): JSONObject
}

class AppItem(val app: AppKey, override var x: Int, override var y: Int) : Item() {
    /** Swipe up on the icon runs this shortcut of the app (its id), instead of opening the drawer. */
    var swipe: String? = null

    override fun toJson(): JSONObject = app.toJson().put("t", "app").put("x", x).put("y", y)
        .also { o -> swipe?.let { o.put("swipe", it) } }
}

class FolderItem(var name: String, val apps: MutableList<AppKey>, override var x: Int, override var y: Int) : Item() {
    /** Show this one app as the folder's icon instead of the 2x2 preview. */
    var cover: AppKey? = null

    /** Tint for the folder's frame; null is the plain panel. */
    var color: Int? = null

    /** Labels under the apps inside this folder. */
    var labels = true

    /** How the folder's icon looks (see FolderArt.STYLES). */
    var style = "grid"

    /** Show how many apps are inside, on the icon. */
    var showCount = false

    /** Tapping it opens its two apps side by side instead of showing what's inside. */
    var pair = false

    /** A pair needs exactly two; with a third app dropped in it's a folder again. */
    val isPair: Boolean get() = pair && apps.size == 2

    override fun toJson(): JSONObject = JSONObject()
        .put("t", "folder").put("name", name).put("x", x).put("y", y)
        .put("apps", JSONArray().also { a -> apps.forEach { a.put(it.toJson()) } })
        .put("labels", labels)
        .put("style", style)
        .put("count", showCount)
        .also { o ->
            cover?.let { o.put("cover", it.toJson()) }
            color?.let { o.put("color", it) }
            if (pair) o.put("pair", true)
        }

    /** Move the app at [from] to [to], shifting the others along. */
    fun move(from: Int, to: Int) {
        if (from !in apps.indices) return
        val app = apps.removeAt(from)
        apps.add(to.coerceIn(0, apps.size), app)
    }
}

/**
 * A hosted Android widget, or a stack of them sharing one spot (swipe up and down to flip).
 * [provider] is the flattened ComponentName, kept so a restore can say what was lost.
 */
class WidgetItem(
    val widgetId: Int,
    val provider: String,
    override var x: Int,
    override var y: Int,
    var w: Int,
    var h: Int,
) : Item() {
    override val spanX: Int get() = w
    override val spanY: Int get() = h

    /** The other widgets stacked here, after the first. Empty for a plain widget. */
    val more: MutableList<Pair<Int, String>> = mutableListOf()

    /** Which widget of the stack is showing (0 = the first). */
    var showing = 0

    /** Every widget here, first to last: (id, provider). */
    fun all(): List<Pair<Int, String>> = listOf(widgetId to provider) + more

    val isStack: Boolean get() = more.isNotEmpty()

    override fun toJson(): JSONObject = JSONObject()
        .put("t", "widget").put("id", widgetId).put("provider", provider)
        .put("x", x).put("y", y).put("w", w).put("h", h)
        .also { o ->
            if (more.isNotEmpty()) {
                o.put("more", JSONArray().also { a -> more.forEach { (id, p) -> a.put(JSONObject().put("id", id).put("provider", p)) } })
                o.put("showing", showing)
            }
        }

    /** A copy with [id] taken out of the stack (null if it was the only one). */
    fun without(id: Int): WidgetItem? {
        val rest = all().filter { it.first != id }
        if (rest.isEmpty()) return null
        return WidgetItem(rest[0].first, rest[0].second, x, y, w, h).also { copy ->
            copy.more.addAll(rest.drop(1))
            copy.showing = showing.coerceAtMost(rest.size - 1)
        }
    }

    /** A copy with [id] added on top of the stack, showing it. */
    fun with(id: Int, provider: String): WidgetItem =
        WidgetItem(widgetId, this.provider, x, y, w, h).also { copy ->
            copy.more.addAll(more)
            copy.more.add(id to provider)
            copy.showing = copy.all().size - 1
        }
}

/**
 * Everything on the home screen: pages of items on a grid, plus the dock.
 * The dock holds apps or folders ([AppItem] / [FolderItem]); an item's x is its dock slot.
 * All placement rules live here so they can be tested off-device.
 */
class HomeLayout(var grid: GridSize, val pages: MutableList<MutableList<Item>>, val dock: MutableList<Item?>) {
    /** Pages (by index) whose icons show no labels. */
    val unlabelledPages: MutableSet<Int> = mutableSetOf()

    /**
     * Extra dock slots that only show on a big screen (an unfolded Fold), after the normal ones.
     * Folded they're kept, just not shown. Slot numbers carry on from the dock's: with a 5-slot
     * dock, the first extra slot is slot 5.
     */
    val wideDock: MutableList<Item?> = MutableList(WIDE_EXTRA) { null }

    /** How many dock slots show: the normal ones, plus the extras on a big screen. */
    fun dockShown(wide: Boolean) = dock.size + if (wide) wideDock.size else 0

    /** Whatever is in a dock slot (normal or extra). */
    fun dockItem(slot: Int): Item? = if (slot < dock.size) dock.getOrNull(slot) else wideDock.getOrNull(slot - dock.size)

    /** Every dock slot in order: the normal ones, then the extras. */
    fun allDock(): List<Item?> = dock + wideDock

    init {
        if (pages.isEmpty()) pages.add(mutableListOf())
        fitDock()
    }

    fun cols() = grid.cols
    fun rows() = grid.rows

    fun itemAt(page: Int, x: Int, y: Int): Item? =
        pages.getOrNull(page)?.firstOrNull { x >= it.x && x < it.x + it.spanX && y >= it.y && y < it.y + it.spanY }

    /** True if the rectangle is on the grid and empty, ignoring [ignore] (the item being moved). */
    fun isFree(page: Int, x: Int, y: Int, w: Int, h: Int, ignore: Item? = null): Boolean {
        if (x < 0 || y < 0 || x + w > cols() || y + h > rows()) return false
        val items = pages.getOrNull(page) ?: return true
        return items.none { it !== ignore && overlaps(it, x, y, w, h) }
    }

    /** First empty spot for a w x h item on [page], reading left to right, top to bottom. */
    fun findFree(page: Int, w: Int, h: Int, ignore: Item? = null): Pair<Int, Int>? {
        for (y in 0..rows() - h) for (x in 0..cols() - w) {
            if (isFree(page, x, y, w, h, ignore)) return x to y
        }
        return null
    }

    /** The free w x h spot on [page] closest to ([x], [y]), clear of every rectangle in [keep] (x, y, w, h). */
    fun nearestFree(page: Int, x: Int, y: Int, w: Int = 1, h: Int = 1, ignore: Set<Item> = emptySet(), keep: List<IntArray> = emptyList()): Pair<Int, Int>? {
        val others = pages.getOrNull(page).orEmpty().filter { it !in ignore }
        return (0..rows() - h).flatMap { cy -> (0..cols() - w).map { cx -> cx to cy } }
            .filter { (cx, cy) ->
                others.none { overlaps(it, cx, cy, w, h) } &&
                    keep.none { cx < it[0] + it[2] && it[0] < cx + w && cy < it[1] + it[3] && it[1] < cy + h }
            }
            .minByOrNull { (cx, cy) -> (cx - x) * (cx - x) + (cy - y) * (cy - y) }
    }

    /** Something that stepped aside, and where it was. */
    class Moved(val item: Item, val fromX: Int, val fromY: Int)

    /**
     * Clear the w x h rectangle at ([x], [y]) for [moving]: whatever is there steps to the nearest
     * free spot on the same page. Either everything fits or nothing moves and this is null.
     */
    fun makeRoom(page: Int, x: Int, y: Int, w: Int, h: Int, moving: Item?): List<Moved>? {
        if (x < 0 || y < 0 || x + w > cols() || y + h > rows()) return null
        val inTheWay = pages.getOrNull(page).orEmpty().filter { it !== moving && overlaps(it, x, y, w, h) }
        val ignore = (inTheWay + listOfNotNull(moving)).toSet()
        val keep = mutableListOf(intArrayOf(x, y, w, h))
        // Biggest first, while there's still room for them.
        val spots = inTheWay.sortedByDescending { it.spanX * it.spanY }.map { item ->
            val to = nearestFree(page, item.x, item.y, item.spanX, item.spanY, ignore, keep) ?: return null
            keep += intArrayOf(to.first, to.second, item.spanX, item.spanY)
            item to to
        }
        return spots.map { (item, to) ->
            Moved(item, item.x, item.y).also {
                item.x = to.first
                item.y = to.second
            }
        }
    }

    /**
     * Put [item] in the first free spot from [startPage] on, adding a page if every page is full.
     * Returns the page it landed on.
     */
    fun placeAnywhere(item: Item, startPage: Int = 0): Int {
        clampSpan(item)
        var page = startPage.coerceIn(0, pages.size - 1)
        while (true) {
            val spot = findFree(page, item.spanX, item.spanY)
            if (spot != null) {
                item.x = spot.first
                item.y = spot.second
                pages[page].add(item)
                return page
            }
            page++
            if (page == pages.size) pages.add(mutableListOf())
        }
    }

    /** Swap one item for another in place (same page, same spot). */
    fun replace(old: Item, new: Item) {
        for (page in pages) {
            val i = page.indexOf(old)
            if (i >= 0) {
                page[i] = new
                return
            }
        }
    }

    fun remove(item: Item) {
        pages.forEach { it.remove(item) }
    }

    /** Move a whole page; "labels off" stays with the page it belongs to. */
    fun movePage(from: Int, to: Int) {
        if (from !in pages.indices) return
        val target = to.coerceIn(0, pages.size - 1)
        if (target == from) return
        val unlabelled = pages.indices.map { it in unlabelledPages }.toMutableList()
        pages.add(target, pages.removeAt(from))
        unlabelled.add(target, unlabelled.removeAt(from))
        unlabelledPages.clear()
        unlabelled.forEachIndexed { i, off -> if (off) unlabelledPages.add(i) }
    }

    /** Delete a page and everything on it (always leaving one page). Returns what was on it. */
    fun removePage(index: Int): List<Item> {
        if (index !in pages.indices) return emptyList()
        val gone = pages.removeAt(index)
        val shifted = unlabelledPages.filter { it != index }.map { if (it > index) it - 1 else it }
        unlabelledPages.clear()
        unlabelledPages.addAll(shifted)
        if (pages.isEmpty()) pages.add(mutableListOf())
        return gone
    }

        /** Drop trailing empty pages, but always keep one. */
    fun trimEmptyPages() {
        while (pages.size > 1 && pages.last().isEmpty()) pages.removeAt(pages.size - 1)
        unlabelledPages.removeAll { it >= pages.size }
    }

    /** Every app on home, in folders, and in the dock. */
    fun allApps(): List<AppKey> {
        val out = mutableListOf<AppKey>()
        pages.flatten().forEach {
            when (it) {
                is AppItem -> out.add(it.app)
                is FolderItem -> out.addAll(it.apps)
                is WidgetItem -> {}
            }
        }
        allDock().filterNotNull().forEach {
            when (it) {
                is AppItem -> out.add(it.app)
                is FolderItem -> out.addAll(it.apps)
                is WidgetItem -> {}
            }
        }
        return out
    }

    /** Remove every trace of apps that no longer exist (uninstalled, profile removed). */
    fun removeApps(gone: (AppKey) -> Boolean) {
        for (page in pages) {
            page.removeAll { it is AppItem && gone(it.app) }
            for (folder in page.filterIsInstance<FolderItem>()) {
                folder.apps.removeAll(gone)
                if (folder.cover?.let(gone) == true) folder.cover = null
            }
            dissolveSmallFolders(page)
        }
        for (i in 0 until dock.size + wideDock.size) {
            when (val d = dockItem(i)) {
                is AppItem -> if (gone(d.app)) setDock(i, null)
                is FolderItem -> {
                    d.apps.removeAll(gone)
                    if (d.cover?.let(gone) == true) d.cover = null
                }
                else -> {}
            }
        }
        dissolveDockFolders()
    }

    /** The app in a dock slot, if it holds a single app. */
    fun dockApp(slot: Int): AppKey? = (dockItem(slot) as? AppItem)?.app

    /** Put [item] in a dock slot (an app or a folder), noting the slot on it. */
    fun setDock(slot: Int, item: Item?) {
        item?.x = slot
        item?.y = 0
        if (slot < dock.size) dock[slot] = item else if (slot - dock.size < wideDock.size) wideDock[slot - dock.size] = item
    }

    /** A dock folder down to one app becomes that app; an empty one goes away. */
    fun dissolveDockFolders() {
        for (i in 0 until dock.size + wideDock.size) {
            val f = dockItem(i) as? FolderItem ?: continue
            if (f.apps.size <= 1) setDock(i, f.apps.firstOrNull()?.let { AppItem(it, i, 0) })
        }
    }

    /** Wherever this folder lives (a page or the dock), fold it away if it's down to one app. */
    fun dissolveIfSmall(folder: FolderItem) {
        pages.firstOrNull { it.contains(folder) }?.let { dissolveSmallFolders(it) }
        if (allDock().contains(folder)) dissolveDockFolders()
    }

    /** A folder with one app left becomes that app; an empty folder goes away. */
    fun dissolveSmallFolders(page: MutableList<Item>) {
        val small = page.filterIsInstance<FolderItem>().filter { it.apps.size <= 1 }
        for (f in small) {
            page.remove(f)
            f.apps.firstOrNull()?.let { page.add(AppItem(it, f.x, f.y)) }
        }
    }

    /**
     * Switch grid size without losing anything. Items that still fit stay put; the rest move to
     * the first free spot on their page or a later one. Widgets shrink to fit the new grid.
     * Dock apps that no longer fit move onto the home screen.
     */
    fun resize(newGrid: GridSize) {
        if (newGrid == grid) return
        grid = newGrid
        val displaced = mutableListOf<Pair<Int, Item>>()
        pages.forEachIndexed { index, page ->
            // Keep items that fit, larger ones first so widgets claim space before icons.
            val keep = mutableListOf<Item>()
            for (item in page.sortedWith(compareBy({ -it.spanX * it.spanY }, { it.y }, { it.x }))) {
                clampSpan(item)
                val fits = item.x + item.spanX <= cols() && item.y + item.spanY <= rows() &&
                    keep.none { overlaps(it, item.x, item.y, item.spanX, item.spanY) }
                if (fits) keep.add(item) else displaced.add(index to item)
            }
            page.clear()
            page.addAll(keep)
        }
        for ((page, item) in displaced) placeAnywhere(item, page)
        fitDock()
    }

    /** Make the dock exactly [GridSize.dockSlots] long; overflow goes onto the home screen. */
    private fun fitDock() {
        val slots = grid.dockSlots
        while (dock.size < slots) dock.add(null)
        while (dock.size > slots) {
            val item = dock.removeAt(dock.size - 1) ?: continue
            val empty = dock.indexOfFirst { it == null }
            if (empty >= 0) setDock(empty, item) else placeAnywhere(item)
        }
        dock.forEachIndexed { i, item -> item?.x = i; item?.y = 0 }
        wideDock.forEachIndexed { i, item -> item?.x = dock.size + i; item?.y = 0 }
    }

    private fun clampSpan(item: Item) {
        if (item is WidgetItem) {
            item.w = item.w.coerceIn(1, cols())
            item.h = item.h.coerceIn(1, rows())
        }
    }

    private fun overlaps(it: Item, x: Int, y: Int, w: Int, h: Int) =
        x < it.x + it.spanX && it.x < x + w && y < it.y + it.spanY && it.y < y + h

    fun toJson(): JSONObject = JSONObject()
        .put("v", 1)
        .put("grid", grid.key)
        .put("pages", JSONArray().also { a -> pages.forEach { p -> a.put(JSONArray().also { pa -> p.forEach { pa.put(it.toJson()) } }) } })
        .put("dock", JSONArray().also { a -> dock.forEach { a.put(it?.toJson() ?: JSONObject.NULL) } })
        .put("unlabelledPages", JSONArray(unlabelledPages.sorted()))
        .put("dockWide", JSONArray().also { a -> wideDock.forEach { a.put(it?.toJson() ?: JSONObject.NULL) } })

    companion object {
        /** Extra dock slots on a big screen. */
        const val WIDE_EXTRA = 3

        fun empty(grid: GridSize) = HomeLayout(grid, mutableListOf(mutableListOf()), mutableListOf())

        fun fromJson(o: JSONObject): HomeLayout {
            val grid = GridSize.fromKey(o.optString("grid"))
            val pages = mutableListOf<MutableList<Item>>()
            val pa = o.optJSONArray("pages") ?: JSONArray()
            for (i in 0 until pa.length()) {
                val page = mutableListOf<Item>()
                val items = pa.getJSONArray(i)
                for (j in 0 until items.length()) itemFromJson(items.getJSONObject(j))?.let(page::add)
                pages.add(page)
            }
            val dock = mutableListOf<Item?>()
            val da = o.optJSONArray("dock") ?: JSONArray()
            for (i in 0 until da.length()) {
                val d = da.optJSONObject(i)
                // Layouts from before folders could go in the dock saved bare apps there.
                dock.add(
                    when {
                        d == null -> null
                        d.has("t") -> itemFromJson(d)?.takeIf { it !is WidgetItem }
                        else -> AppItem(AppKey.fromJson(d), i, 0)
                    },
                )
            }
            return HomeLayout(grid, pages, dock).also { l ->
                o.optJSONArray("unlabelledPages")?.let { a -> for (i in 0 until a.length()) l.unlabelledPages.add(a.getInt(i)) }
                o.optJSONArray("dockWide")?.let { a ->
                    for (i in 0 until minOf(a.length(), WIDE_EXTRA)) {
                        a.optJSONObject(i)?.let(::itemFromJson)?.takeIf { it !is WidgetItem }?.let { l.setDock(l.dock.size + i, it) }
                    }
                }
            }
        }

        private fun itemFromJson(o: JSONObject): Item? = when (o.optString("t")) {
            "app" -> AppItem(AppKey.fromJson(o), o.getInt("x"), o.getInt("y")).apply {
                swipe = o.optString("swipe").takeIf { it.isNotEmpty() }
            }
            "folder" -> {
                val apps = mutableListOf<AppKey>()
                val a = o.getJSONArray("apps")
                for (i in 0 until a.length()) apps.add(AppKey.fromJson(a.getJSONObject(i)))
                FolderItem(o.optString("name", "Folder"), apps, o.getInt("x"), o.getInt("y")).apply {
                    cover = o.optJSONObject("cover")?.let(AppKey::fromJson)
                    color = if (o.has("color")) o.getInt("color") else null
                    labels = o.optBoolean("labels", true)
                    // Folders from before styles: one with a cover chosen was a "cover" folder.
                    style = o.optString("style").takeIf { it.isNotEmpty() } ?: if (cover != null) "cover" else "grid"
                    showCount = o.optBoolean("count", false)
                    pair = o.optBoolean("pair", false)
                }
            }
            "widget" -> WidgetItem(o.getInt("id"), o.optString("provider"), o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h")).apply {
                o.optJSONArray("more")?.let { a ->
                    for (i in 0 until a.length()) a.getJSONObject(i).let { m -> more.add(m.getInt("id") to m.optString("provider")) }
                }
                showing = o.optInt("showing", 0).coerceIn(0, more.size)
            }
            else -> null
        }
    }
}
