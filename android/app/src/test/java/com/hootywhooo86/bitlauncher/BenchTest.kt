package com.hootywhooo86.bitlauncher
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import java.io.File
import kotlin.random.Random
class BenchTest {
    /** Slow: run by hand to retune WordList's weights. */
    @Ignore("tuning tool") @Test fun grid() {
        val out = StringBuilder()
        for (cw in listOf(4f, 6f, 8f, 10f)) for (indel in listOf(0.8f, 0.9f)) for (np in listOf(6f)) {
            WordList.COST_W = cw; WordList.INDEL = indel; WordList.NAME_PEN = np
            val r = run(false, 1500, 6000)
            out.append("cw=$cw indel=$indel np=$np -> $r\n")
        }
        File("/tmp/claude-0/-home-user/0dffd511-e104-5b62-a269-933043288bae/scratchpad/grid.txt").writeText(out.toString())
        WordList.COST_W = 8f; WordList.INDEL = 0.8f; WordList.NAME_PEN = 6f
    }
    /** Made-up slips on the 400 commonest words: at least 88% fixed, and real words left alone. */
    @Test fun typosOnCommonWordsGetFixed() {
        val r = run(false, 400, 3000)
        val fixed = Regex("ALL ([0-9.]+)%").find(r)!!.groupValues[1].toFloat()
        val fp = Regex("fp=([0-9]+)").find(r)!!.groupValues[1].toInt()
        assertTrue(r, fixed >= 88f)
        assertTrue(r, fp <= 4) // only "cant" -> "can't" style fixes
    }
    fun run(write: Boolean, n: Int, real: Int): String {
        val l = KeyboardWordsTest.list
        val all = File("src/main/assets/keyboard/en_words.txt").readLines().filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.substringBefore(' ') }
        val top = all.filter { w -> w.all { it in 'a'..'z' } && w.length >= 2 }.take(n)
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val pos = HashMap<Char, Pair<Int, Int>>()
        rows.forEachIndexed { r, s -> s.forEachIndexed { c, ch -> pos[ch] = r to c } }
        fun nb(ch: Char): List<Char> = pos.keys.filter { o -> o != ch && WordList.near(o, ch) }
        val rnd = Random(7)
        val kinds = listOf("sub", "del", "ins", "swap", "dbl")
        val stats = HashMap<String, IntArray>() // fixed, wrong, left
        val sampleMiss = HashMap<String, MutableList<String>>()
        for (w in top) for (kind in kinds) {
            val i = rnd.nextInt(w.length)
            val typo = when (kind) {
                "sub" -> { val n = nb(w[i]); if (n.isEmpty()) continue; w.substring(0, i) + n.random(rnd) + w.substring(i + 1) }
                "del" -> { if (w.length < 3) continue; w.removeRange(i, i + 1) }
                "ins" -> { val n = nb(w[i]); if (n.isEmpty()) continue; w.substring(0, i) + n.random(rnd) + w.substring(i) }
                "swap" -> { if (w.length < 3 || i == w.length - 1 || w[i] == w[i + 1]) continue; w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2) }
                else -> w.substring(0, i + 1) + w[i] + w.substring(i + 1)
            }
            if (l.known(typo)) continue
            val got = l.autocorrect(typo, null)
            val s = stats.getOrPut(kind) { IntArray(3) }
            when {
                got != null && got.lowercase() == w -> s[0]++
                got != null -> { s[1]++; sampleMiss.getOrPut("$kind-wrong") { ArrayList() }.let { if (it.size < 25) it += "$typo->$got($w)" } }
                else -> { s[2]++; sampleMiss.getOrPut("$kind-left") { ArrayList() }.let { if (it.size < 25) it += "$typo($w)" } }
            }
        }
        val sb = StringBuilder()
        var tf = 0; var tt = 0
        for ((k, s) in stats) { val t = s.sum(); tf += s[0]; tt += t; sb.append("$k: fixed ${s[0] * 100 / t}% wrong ${s[1] * 100 / t}% left ${s[2] * 100 / t}% (n=$t)\n") }
        sb.append("ALL fixed ${tf * 1000 / tt / 10.0}%\n")
        // False changes: correct common words typed as-is.
        val fp = ArrayList<String>()
        for (w in all.take(real)) { val g = l.autocorrect(w, null); if (g != null && g != w && !(w == w.lowercase() && g.lowercase() == w)) fp += "$w->$g" }
        sb.append("false changes on $real real words: ${fp.size}: ${fp.take(40)}\n")
        for ((k, v) in sampleMiss) sb.append("$k: $v\n")
        if (write) File("/tmp/claude-0/-home-user/0dffd511-e104-5b62-a269-933043288bae/scratchpad/bench.txt").writeText(sb.toString())
        return "ALL ${tf * 1000 / tt / 10.0}% " + stats.entries.joinToString { "${it.key}=${it.value[0] * 100 / it.value.sum()}" } + " fp=${fp.size}"
    }
}
