package com.hootywhooo86.bitlauncher

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.util.Currency
import java.util.Locale

/** "timer 10 min", "alarm 7:30 pm" and "20 usd in cad": reading what was typed. Plain logic, tested off the phone. */
object Ask {
    // ---------------------------------------------------------------- timers

    private val part = Regex("""(\d+(?:\.\d+)?)\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)(?![a-z])""")

    /** How long a timer to start, in seconds: "timer 10 min", "5 minute timer", "timer 1h 30m", "timer 10" (minutes). */
    fun timer(q: String): Int? {
        val t = q.trim().lowercase()
        if (!Regex("""\b(timer|countdown)\b""").containsMatchIn(t)) return null
        val rest = t.replace(Regex("""\b(set|start|a|an|the|timer|countdown|for|of|and|please)\b"""), " ").trim()
        if (rest.isEmpty()) return null
        rest.toDoubleOrNull()?.let { return seconds(it * 60) }
        if (part.replace(rest, " ").isNotBlank()) return null // something else was said: not sure, so no guess
        return seconds(part.findAll(rest).sumOf { m ->
            m.groupValues[1].toDouble() * when (m.groupValues[2][0]) { 'h' -> 3600; 'm' -> 60; else -> 1 }
        })
    }

    /** Clock apps take a second up to a day. */
    private fun seconds(s: Double): Int? = s.takeIf { it in 1.0..86_400.0 }?.toInt()

    /** "1 h 30 min", "45 s". */
    fun length(seconds: Int): String = listOfNotNull(
        (seconds / 3600).takeIf { it > 0 }?.let { "$it h" },
        (seconds / 60 % 60).takeIf { it > 0 }?.let { "$it min" },
        (seconds % 60).takeIf { it > 0 }?.let { "$it s" },
    ).joinToString(" ")

    // ---------------------------------------------------------------- alarms

    private val alarmAsk = Regex("""^(?:set\s+)?(?:an?\s+)?(?:alarm|wake me(?: up)?)\s+(?:for\s+|at\s+)*(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)?$""")

    /** Hour and minute (24-hour) for "alarm 7:30", "alarm 6 pm", "wake me at 6:45". Without am or pm, hours count from midnight. */
    fun alarm(q: String): Pair<Int, Int>? {
        val m = alarmAsk.matchEntire(q.trim().lowercase()) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        val half = m.groupValues[3].take(1)
        if (min > 59) return null
        if (half.isNotEmpty()) {
            if (h !in 1..12) return null
            h = h % 12 + if (half == "p") 12 else 0
        }
        return if (h in 0..23) h to min else null
    }

    // ---------------------------------------------------------------- money

    /** An amount of money to turn into another currency, both as three-letter codes. */
    data class Money(val amount: Double, val from: String, val to: String)

    /** Every currency the exchange rates cover (the European Central Bank's daily list). */
    val CODES = setOf("AUD", "BRL", "CAD", "CHF", "CNY", "CZK", "DKK", "EUR", "GBP", "HKD", "HUF", "IDR", "ILS", "INR", "ISK", "JPY",
        "KRW", "MXN", "MYR", "NOK", "NZD", "PHP", "PLN", "RON", "SEK", "SGD", "THB", "TRY", "USD", "ZAR")
    private val DOLLARS = setOf("USD", "CAD", "AUD", "NZD", "HKD", "SGD")
    private val NAMES = mapOf(
        "us dollars" to "USD", "us dollar" to "USD", "american dollars" to "USD", "us$" to "USD", "american" to "USD",
        "canadian dollars" to "CAD", "canadian dollar" to "CAD", "canadian" to "CAD", "c$" to "CAD", "ca$" to "CAD", "loonies" to "CAD",
        "australian dollars" to "AUD", "a$" to "AUD", "au$" to "AUD", "euro" to "EUR", "euros" to "EUR", "€" to "EUR",
        "pounds" to "GBP", "pound" to "GBP", "quid" to "GBP", "sterling" to "GBP", "£" to "GBP", "yen" to "JPY", "¥" to "JPY",
        "peso" to "MXN", "pesos" to "MXN", "mexican pesos" to "MXN", "rupee" to "INR", "rupees" to "INR", "₹" to "INR",
        "yuan" to "CNY", "won" to "KRW", "₩" to "KRW", "francs" to "CHF", "baht" to "THB", "shekels" to "ILS",
    )
    private val PLAIN_DOLLAR = setOf("$", "dollar", "dollars", "bucks")
    private val money = Regex("""^([^\d\s.]{1,3})?\s*(\d+(?:\.\d+)?)\s*([^\d]*?)(?:\s*(?:\bto\b|\bin\b|\binto\b|\bas\b|=)\s*([^\d]+))?$""")

    /**
     * "20 usd in cad", "$20 to euros", "£15 in usd". A plain "$" is the phone's own dollar, or the
     * US one where that isn't dollars or is what you're turning it into. With no "in ...", it's
     * turned into the phone's own currency.
     */
    fun money(q: String, home: String = homeCurrency()): Money? {
        val m = money.matchEntire(q.trim().lowercase().replace(",", "")) ?: return null
        val before = m.groupValues[1]
        val after = m.groupValues[3].trim()
        val target = m.groupValues[4].trim()
        if (before.isNotEmpty() && after.isNotEmpty()) return null
        val fromWord = before.ifEmpty { after }
        if (fromWord.isEmpty()) return null
        val dollars = if (home in DOLLARS) home else "USD"
        val to = when {
            target.isEmpty() -> home
            target in PLAIN_DOLLAR -> dollars
            else -> code(target) ?: return null
        }
        val from = when {
            fromWord !in PLAIN_DOLLAR -> code(fromWord) ?: return null
            target.isEmpty() -> return null // "$20" is just a price
            else -> if (dollars == to) "USD" else dollars
        }
        // "20 pounds" could as well be a weight.
        if (target.isEmpty() && fromWord.startsWith("pound")) return null
        return if (from == to || to !in CODES) null else Money(m.groupValues[2].toDouble(), from, to)
    }

    private fun code(word: String): String? = NAMES[word] ?: word.uppercase().takeIf { it in CODES }

    fun homeCurrency(): String = try {
        Currency.getInstance(Locale.getDefault()).currencyCode
    } catch (e: Exception) {
        "USD"
    }
}

/** A day's exchange rates: how much of each currency one euro buys. */
class RateTable(val date: String, private val perEuro: Map<String, Double>) {
    fun convert(m: Ask.Money): Double? {
        val a = perEuro[m.from] ?: return null
        val b = perEuro[m.to] ?: return null
        return m.amount / a * b
    }

    companion object {
        fun parse(json: String): RateTable {
            val o = JSONObject(json)
            val r = o.getJSONObject("rates")
            return RateTable(o.getString("date"), r.keys().asSequence().associateWith { r.getDouble(it) } + ("EUR" to 1.0))
        }
    }
}

/**
 * The European Central Bank's daily rates, from frankfurter.dev (free, no account). Only fetched
 * when a money question is typed, and the whole list at once, so what you asked never leaves the
 * phone. Kept for half a day; with no signal the last list still answers, with its date.
 */
object Rates {
    private const val URL = "https://api.frankfurter.dev/v1/latest?base=EUR"
    private const val FRESH = 12 * 3600_000L
    private val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var fetching = false
    private var triedAt = 0L
    private var table: RateTable? = null

    /** The last try got nothing. */
    var failed = false
        private set

    private fun file(c: Context) = File(c.cacheDir, "rates.json")

    fun cached(c: Context): RateTable? = table ?: try {
        file(c).takeIf { it.exists() }?.let { RateTable.parse(it.readText()) }.also { table = it }
    } catch (e: Exception) {
        null
    }

    fun put(c: Context, json: String) {
        table = RateTable.parse(json)
        file(c).writeText(json)
    }

    /** Get new rates if these are old. [then] runs on the main thread when there's news. */
    fun refresh(c: Context, then: () -> Unit) {
        val now = System.currentTimeMillis()
        val app = c.applicationContext
        if (fetching || now - file(app).lastModified() < FRESH || now - triedAt < 15_000) return
        fetching = true
        triedAt = now
        pool.execute {
            val body = Net.get(URL)
            main.post {
                fetching = false
                failed = try {
                    put(app, body ?: throw IllegalStateException())
                    false
                } catch (e: Exception) {
                    true
                }
                then()
            }
        }
    }
}

/** One small web request, off the main thread. Says nothing about you or your phone. */
object Net {
    fun get(url: String): String? = try {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        c.setRequestProperty("User-Agent", "Mozilla/5.0")
        try {
            if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        null
    }
}
