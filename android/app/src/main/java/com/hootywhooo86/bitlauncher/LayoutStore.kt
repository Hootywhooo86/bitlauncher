package com.hootywhooo86.bitlauncher

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Keeps the home layout on disk. Writes go to a temp file and are renamed into place, and the
 * previous good copy is kept, so a crash mid-write can't lose anyone's home screen.
 */
class LayoutStore(context: Context, mode: String = Shift.HOME, inner: Boolean = false) {
    // Home keeps its original file name, so layouts from before shift mode carry straight on.
    // The inner screen's own layout (an unfolded Fold, if you've asked for one) sits beside it.
    private val name = (if (mode == Shift.HOME) "layout" else "layout.$mode") + if (inner) ".inner" else ""
    private val file = File(context.filesDir, "$name.json")
    private val previous = File(context.filesDir, "$name.prev.json")

    fun load(grid: GridSize): HomeLayout {
        // Saved a moment ago and still on its way to disk.
        waiting[file.path]?.let { text ->
            try {
                return HomeLayout.fromJson(JSONObject(text)).also { it.resize(grid) }
            } catch (e: Exception) {
            }
        }
        for (f in listOf(file, previous)) {
            try {
                if (f.exists()) return HomeLayout.fromJson(JSONObject(f.readText())).also { it.resize(grid) }
            } catch (e: Exception) {
                // Corrupt: fall through to the previous copy.
            }
        }
        return HomeLayout.empty(grid)
    }

    /** True if there's no saved layout yet (first run). */
    fun isFirstRun(): Boolean = !waiting.containsKey(file.path) && !file.exists() && !previous.exists()

    fun save(layout: HomeLayout) {
        val text = layout.toJson().toString()
        synchronized(lock) {
            waiting.remove(file.path) // an older save still queued mustn't land on top of this one
            write(text)
        }
    }

    /**
     * Save without holding up the screen. The layout is copied now and written in the background;
     * [load] sees it straight away. [failed] is called (in the background) if it can't be written.
     */
    fun saveSoon(layout: HomeLayout, failed: (Exception) -> Unit) {
        waiting[file.path] = layout.toJson().toString()
        writer.execute {
            synchronized(lock) {
                val text = waiting[file.path] ?: return@execute // a newer save already covered it
                try {
                    write(text)
                } catch (e: Exception) {
                    failed(e)
                }
                waiting.remove(file.path, text)
            }
        }
    }

    private fun write(text: String) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        if (file.exists()) file.copyTo(previous, overwrite = true)
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()
        private val lock = Any()
        /** Layouts saved but not on disk yet, by file. */
        private val waiting = java.util.concurrent.ConcurrentHashMap<String, String>()

        /** A backup is both layouts (Home and, if you've made one, Work) plus settings. */
        fun backupJson(context: Context, prefs: Prefs): JSONObject {
            val home = LayoutStore(context, Shift.HOME)
            val work = LayoutStore(context, Shift.WORK)
            return JSONObject()
                .put("app", "bitlauncher")
                .put("backup", 1)
                .put("layout", home.load(prefs.grid).toJson())
                .put("settings", prefs.toJson())
                .put("notes", QuickNotes.text(context))
                .also { o -> if (!work.isFirstRun()) o.put("work", work.load(prefs.grid).toJson()) }
                .also { o ->
                    for ((key, store) in listOf("inner" to LayoutStore(context, Shift.HOME, true), "workInner" to LayoutStore(context, Shift.WORK, true))) {
                        if (!store.isFirstRun()) o.put(key, store.load(prefs.grid).toJson())
                    }
                }
        }

        fun backup(context: Context, prefs: Prefs): String = backupJson(context, prefs).toString(2)

        /** Put a backup in place: layouts saved, settings applied. Returns how many widgets need adding again. */
        fun restore(context: Context, prefs: Prefs, text: String): Int {
            val (layout, settings) = parseBackup(text)
            val o = JSONObject(text)
            var dropped = dropDeadWidgets(context, layout)
            prefs.grid = layout.grid
            prefs.restore(settings)
            LayoutStore(context, Shift.HOME).save(layout)
            if (o.has("notes")) QuickNotes.save(context, o.getString("notes"))
            o.optJSONObject("work")?.let {
                val work = HomeLayout.fromJson(it)
                dropped += dropDeadWidgets(context, work)
                LayoutStore(context, Shift.WORK).save(work)
            }
            for ((key, mode) in listOf("inner" to Shift.HOME, "workInner" to Shift.WORK)) {
                o.optJSONObject(key)?.let {
                    val inner = HomeLayout.fromJson(it)
                    dropped += dropDeadWidgets(context, inner)
                    LayoutStore(context, mode, true).save(inner)
                }
            }
            return dropped
        }

        /** Widget ids only mean something on the phone that made them. Drop the ones that don't exist here. */
        private fun dropDeadWidgets(context: Context, layout: HomeLayout): Int {
            val manager = android.appwidget.AppWidgetManager.getInstance(context)
            var dropped = 0
            for (page in layout.pages) {
                val dead = page.filterIsInstance<WidgetItem>().filter { manager.getAppWidgetInfo(it.widgetId) == null }
                dropped += dead.size
                page.removeAll(dead)
            }
            return dropped
        }

        /** Parse a backup. Throws with a readable message if it isn't one. */
        fun parseBackup(text: String): Pair<HomeLayout, JSONObject> {
            val o = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw IllegalArgumentException("That file isn't a bitlauncher backup.")
            }
            if (o.optString("app") != "bitlauncher" || !o.has("layout")) {
                throw IllegalArgumentException("That file isn't a bitlauncher backup.")
            }
            return HomeLayout.fromJson(o.getJSONObject("layout")) to (o.optJSONObject("settings") ?: JSONObject())
        }
    }
}
