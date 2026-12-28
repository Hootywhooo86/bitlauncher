package com.hootywhooo86.bitlauncher

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Looks once a day for a newer bitlauncher on its public download page. Nothing is sent but the
 * request itself, and nothing downloads until you tap. Off in Settings, it never asks.
 */
object Updates {
    const val PAGE = "https://github.com/Hootywhooo86/bitlauncher/releases/latest"
    private const val API = "https://api.github.com/repos/Hootywhooo86/bitlauncher/releases/latest"
    private const val DAY = 24 * 3600_000L
    private fun sp(c: Context) = c.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    fun installed(c: Context): String = try {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "0"
    } catch (e: Exception) {
        "0"
    }

    /** Is version [a] newer than [b]? "0.50.0" beats "0.9.3"; anything unreadable is never newer. */
    fun newer(a: String, b: String): Boolean {
        fun parts(v: String): List<Int>? = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
        val x = parts(a) ?: return false
        val y = parts(b) ?: return false
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    /** The version waiting on the download page, if it's newer than this one. */
    fun waiting(c: Context): String? = sp(c).getString("latest", null)?.takeIf { newer(it, installed(c)) }

    /** The same, unless you already said "later" to it: home mentions each version once. */
    fun toMention(c: Context): String? = waiting(c)?.takeIf { it != sp(c).getString("later", null) }

    fun later(c: Context) = sp(c).edit().putString("later", waiting(c)).apply()

    fun found(c: Context, version: String) = sp(c).edit().putString("latest", version.removePrefix("v")).putLong("at", System.currentTimeMillis()).apply()

    /** When it last heard back, or 0. */
    fun checkedAt(c: Context): Long = sp(c).getLong("at", 0)

    /** Ask if it's been a day (or [now]). [done] gets true if the page answered. */
    fun check(c: Context, now: Boolean = false, done: (Boolean) -> Unit) {
        val app = c.applicationContext
        val t = System.currentTimeMillis()
        if (!now && (!Prefs(app).updateCheck || t - sp(app).getLong("tried", 0) < DAY)) return
        sp(app).edit().putLong("tried", t).apply()
        Thread {
            val tag = try {
                Net.get(API)?.let { JSONObject(it).getString("tag_name") }
            } catch (e: Exception) {
                null
            }
            main.post {
                if (tag != null) found(app, tag)
                done(tag != null)
            }
        }.start()
    }

    fun open(c: Context) = try {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Pixel.say(c, "No browser found to open the download page.")
    }
}

/**
 * If bitlauncher crashes, what happened is written to a file on this phone. It's never sent by
 * itself: Settings shows it, and you choose whether to share it.
 */
object CrashNotes {
    private const val KEEP = 5
    private const val LINE = "\n----------------------------------------\n"
    private fun file(c: Context) = File(c.filesDir, "crash-notes.txt")
    private fun sp(c: Context) = c.getSharedPreferences("crashes", Context.MODE_PRIVATE)

    /** Listen for crashes from now on, then let Android handle them as usual. */
    fun install(c: Context) {
        val app = c.applicationContext ?: c
        // Started twice in one process: take the old one's place rather than stacking on it.
        val now = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(Catcher(app, if (now is Catcher) now.next else now))
    }

    private class Catcher(private val app: Context, val next: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, e: Throwable) {
            try {
                write(app, "Crash on ${thread.name}", e.stackTraceToString())
            } catch (again: Throwable) {
                // Nothing may stop the crash reaching Android.
            }
            next?.uncaughtException(thread, e)
        }
    }

    fun write(c: Context, what: String, trace: String) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val note = "$what\n$time\nbitlauncher ${Updates.installed(c)}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n\n${trace.trim().take(12_000)}"
        file(c).writeText((listOf(note) + all(c)).take(KEEP).joinToString(LINE))
        sp(c).edit().putBoolean("unseen", true).commit() // the app is about to end
    }

    /** The notes kept, newest first. */
    fun all(c: Context): List<String> = try {
        file(c).takeIf { it.exists() }?.readText()?.split(LINE)?.filter { it.isNotBlank() } ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    /** Something stopped since you last looked. */
    fun unseen(c: Context) = sp(c).getBoolean("unseen", false) && all(c).isNotEmpty()

    fun seen(c: Context) = sp(c).edit().putBoolean("unseen", false).apply()

    fun clear(c: Context) {
        file(c).delete()
        seen(c)
    }

    /** Freezes and native crashes never reach [install]; Android 11 and newer remembers them for us. */
    fun collectFromAndroid(c: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            val since = sp(c).getLong("read", 0)
            sp(c).edit().putLong("read", System.currentTimeMillis()).apply()
            if (since == 0L) return // the first look: older trouble isn't news
            val ends = c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 8)
            for (e in ends.filter { it.timestamp > since }.sortedBy { it.timestamp }) {
                val what = when (e.reason) {
                    ApplicationExitInfo.REASON_ANR -> "Froze"
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
                    else -> continue
                }
                val trace = if (e.reason == ApplicationExitInfo.REASON_ANR) e.traceInputStream?.bufferedReader()?.use { it.readText() } else null
                write(c, what, listOfNotNull(e.description, trace?.substringAfter("\"main\"", "")?.take(6000)).joinToString("\n"))
            }
        } catch (e: Exception) {
            // Only extra detail; the launcher works without it.
        }
    }

    /** Hand the notes to whichever app you pick. */
    fun share(c: Context) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "bitlauncher crash note")
            .putExtra(Intent.EXTRA_TEXT, all(c).joinToString(LINE))
        try {
            c.startActivity(Intent.createChooser(send, "Send crash note").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Pixel.say(c, "No app on this phone can send text.")
        }
    }
}
