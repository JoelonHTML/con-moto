package nl.joelnieuwkoop.bladmuziek

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Zoekt notenbalken: vijf lijnen op gelijke afstand, gevolgd van links naar rechts, ook als stukken vaag of weg zijn.
 * Kleine en grote balken op een blad worden apart gezocht. Tekst, tabellen en tabulatuur (zes lijnen) vallen af.
 */
internal class StaffFinder(private val ink: ByteArray, private val w: Int, private val h: Int, private val pageW: Float, strong: Int) {
    private val len = max(9, (pageW / 70).toInt()); private val thin = max(2, (pageW / 420).roundToInt()); private val lo = (strong * .13f).coerceIn(14f, 30f)
    private val step = max(4, (pageW / 300).toInt()); private val cols = (w - 1) / step + 1; private val d = thin + 1
    private val mean = Array(cols) { FloatArray(h) }
    private val hit: Array<BooleanArray>
    private class Spot(val y: Float, val n: Int)
    private class Run(val x0: Int, var x1: Int, val g: Float, var at: (Int, Int) -> Float)

    init {
        // Per kolom de gemiddelde donkerte over een liggende strook: lijnen springen eruit, noten en letters middelen weg.
        for (y in 0 until h) { val o = y * w; var s = 0; var a = 0; var b = -1
            for (k in 0 until cols) { val x = k * step; val from = max(0, x - len); val to = min(w - 1, x + len)
                while (b < to) { b++; s += min(120, ink[o + b].toInt() and 255) }; while (a < from) { s -= min(120, ink[o + a].toInt() and 255); a++ }
                mean[k][y] = s / (2f * len + 1) } }
        hit = Array(cols) { k -> val m = mean[k]; BooleanArray(h) { y -> y >= d && y < h - d && m[y] > lo * .55f && m[y] >= m[y - 1] && m[y] >= m[y + 1] &&
            (m[y] - max(m[y - d], m[y + d]) > lo * .4f || (y >= 2 * d && y < h - 2 * d && m[y] - max(m[y - 2 * d], m[y + 2 * d]) > lo * .5f)) } }
    }

    private fun line(k: Int, y: Float, t: Int): Int { val c = y.roundToInt(); for (q in 0..t) { if (c + q in 0 until h && hit[k][c + q]) return c + q; if (c - q in 0 until h && hit[k][c - q]) return c - q }; return -1 }
    /** Een zweem: minstens [need] van de vijf lijnen zijn nog net te zien. */
    private fun haze(k: Int, top: Float, g: Float, need: Int = 2): Boolean = (0..4).count { j -> val y = (top + j * g).roundToInt(); (-2..2).any { q -> val c = y + q; c - d >= 0 && c + d < h && mean[k][c] > 5f && mean[k][c] - max(mean[k][c - d], mean[k][c + d]) > 2.5f } } >= need

    fun find(): List<ScanFix.Staff> {
        val found = ArrayList<Run>(); val taken = ArrayList<FloatArray>(); val tried = ArrayList<Float>()
        for (round in 0 until 6) {
            var g = 0f; var best = 0; var q = max(4f, pageW / 300)
            while (q < pageW / 45) { if (tried.none { abs(it - q) < .3f }) { var c = 0; for (k in 2 until cols step 4) for (y in 0 until h) if (hit[k][y] && (1..4).all { line(k, y + it * q, 0) >= 0 }) c++; if (c > best) { best = c; g = q } }; q += .25f }
            if (best < 8) break
            tried += g; val new = trace(g, taken); found += new
            // Wat bij een gevonden balk hoort telt niet meer mee bij het zoeken naar een andere maat.
            for (f in new) for (k in f.x0 / step..min(cols - 1, f.x1 / step)) for (y in max(0, (f.at(0, k * step) - f.g * .5f).toInt())..min(h - 1, (f.at(4, k * step) + f.g * .5f).toInt())) hit[k][y] = false
        }
        // Eindigt een balk voor de andere, en staat er nog een zweem van lijnen, dan loopt hij door tot dezelfde kantlijn.
        val ends = found.map { it.x1 }
        for (f in found) { val goal = ends.filter { it > f.x1 && it - f.x1 < pageW * .4f }.maxOrNull() ?: continue; val part = max(6, (f.g * .8f).roundToInt())
            // Per stukje: is er op de vijf hoogtes net iets meer inkt dan ertussen? Voorbij de laatste maatstreep is dat niet zo.
            fun faint(x: Int): Boolean { var n = 0; for (j in 0..4) { var on = 0; var by = 0; for (q in x until min(w, x + part)) { val y = f.at(j, q).roundToInt(); val z = (f.at(j, q) + f.g * .5f).roundToInt(); if (y < 2 || z >= h - 2) return false
                    on += max(v(q, y), max(v(q, y - 1), v(q, y + 1))); by += max(v(q, z), max(v(q, z - 1), v(q, z + 1))) }; if (on - by > part * 4) n++ }; return n >= 3 }
            // Of over het hele stuk samen: bij zeer flauwe druk vallen er stukjes weg, maar op vier van de vijf hoogtes blijft er meer inkt dan ertussen.
            fun traces(): Boolean { var n = 0; var sum = 0; for (j in 0..4) { var on = 0; var by = 0; for (q in f.x1 + 1..goal) { val y = f.at(j, q).roundToInt(); val z = (f.at(j, q) + f.g * .5f).roundToInt(); if (y < 2 || z >= h - 2) return false
                    on += max(v(q, y), max(v(q, y - 1), v(q, y + 1))); by += max(v(q, z), max(v(q, z - 1), v(q, z + 1))) }; val e = (on - by) / (goal - f.x1); if (e >= 2) n++; sum += min(e, 20) }; return n >= 4 && sum >= 25 }
            val bits = (f.x1 + 1..goal step part).map { faint(it) }; val last = bits.lastIndexOf(true)
            val end = f.x1
            if (goal - f.x1 > f.g && traces()) f.x1 = goal
            else if (last >= 0 && bits.take(last + 1).count { it } >= (last + 1) * .6f) f.x1 = min(goal, f.x1 + (last + 1) * part).let { if (goal - it < f.g * 1.5f) goal else it }
            if (f.x1 - end > f.g) stretch(f, end) }
        return found.sortedBy { it.at(0, (it.x0 + it.x1) / 2) }.map { f -> ScanFix.Staff(f.x0, Array(5) { j -> FloatArray(f.x1 - f.x0 + 1) { f.at(j, f.x0 + it) } }, f.g) }
    }

    /** Het bijgekomen stuk van een balk loopt recht door, met de helling waarbij de vijf lijnen samen de meeste inkt raken. */
    private fun stretch(f: Run, end: Int) { val old = f.at; val from = max(f.x0, end - (f.g * 3).toInt()); val far = max(f.x0, from - (f.x1 - f.x0) / 4); if (from - far < f.g) return
        val slope = (0..4).map { (old(it, from) - old(it, far)) / (from - far) }.average().toFloat(); var best = -1L; var tilt = slope; val most = (f.g * .3f / .25f).toInt()
        for (q in (0..most).flatMap { listOf(it, -it) }) { val t = slope + q * .25f / (f.x1 - from); var sum = 0L
            for (j in 0..4) for (x in from..f.x1 step 2) { val y = (old(j, from) + t * (x - from)).roundToInt(); if (y in 1 until h - 1) sum += 2 * v(x, y) + v(x, y - 1) + v(x, y + 1) }
            if (sum > best) { best = sum; tilt = t } }
        f.at = { j, x -> if (x <= from) old(j, x) else old(j, from) + tilt * (x - from) } }

    private fun trace(g: Float, taken: ArrayList<FloatArray>): List<Run> {
        val t = max(1, (g * .12f).roundToInt()); val found = ArrayList<Run>(); val bad = ArrayList<FloatArray>()
        val spots = Array(cols) { k -> val l = ArrayList<Spot>()
            for (y in 0 until h) if (hit[k][y]) for (j in 0..4) { val top = y - j * g; var n = 0; var sum = 0f
                for (i in 0..4) { val at = line(k, top + i * g, t); if (at >= 0) { n++; sum += at - i * g } }
                if (n >= 3 && top > -g && top + 4 * g < h + g) { val yy = sum / n; if (l.none { abs(it.y - yy) < 1f && it.n >= n }) l += Spot(yy, n) } }
            l }
        for (k0 in 0 until cols) for (s0 in spots[k0]) {
            if (s0.n < 5 || taken.any { c -> !c[k0].isNaN() && abs(c[k0] - s0.y) < 3.2f * g } || bad.any { c -> !c[k0].isNaN() && abs(c[k0] - s0.y) < .4f * g }) continue
            val c = FloatArray(cols) { Float.NaN }; c[k0] = s0.y; val lost = max(4, cols / 40)
            for (dir in intArrayOf(1, -1)) { var y = s0.y; var slope = 0f; var miss = 0; var far = 0; var k = k0 + dir
                while (k in 0 until cols && miss < lost) { val want = y + slope * (far + 1)
                    val s = spots[k].filter { abs(it.y - want) < g * .3f }.maxByOrNull { it.n * 2 - abs(it.y - want) / g * 4 }
                    if (s == null) { if (!haze(k, want, g)) miss++; far++; if (far > cols / 8) break } else { val gone = far + 1; far = 0; slope = (slope * .92f + (s.y - y) / gone * .08f).coerceIn(-.4f, .4f); y = s.y; c[k] = s.y; miss = 0 }
                    k += dir } }
            val f = shape(c, g, spots); if (f == null || !real(f)) { bad += c; continue }
            taken += c; found += f
        }
        return found
    }

    /** Maakt van losse metingen vijf vloeiende lijnen met een precies begin en eind. */
    private fun shape(c: FloatArray, g: Float, spots: Array<ArrayList<Spot>>): Run? {
        val seenAt = c.indices.count { !c[it].isNaN() }; val full = c.indices.count { k -> !c[k].isNaN() && spots[k].any { abs(it.y - c[k]) < 1.5f && it.n >= 5 } }
        val a = c.indexOfFirst { !it.isNaN() }; val b = c.indexOfLast { !it.isNaN() }
        if ((b - a) * step < max(5 * g, pageW * .03f) || (a..b).count { !c[it].isNaN() } < (b - a) * .45f || full < seenAt * .4f) return null
        for (k in a..b) if (c[k].isNaN()) { var p = k; while (c[p].isNaN()) p--; var n = k; while (c[n].isNaN()) n++; c[k] = c[p] + (c[n] - c[p]) * (k - p) / (n - p) }
        // Uitschieters eruit en glad maken; een notenbalk buigt hoogstens flauw.
        val r = 9; val med = FloatArray(b - a + 1) { i -> val l = (max(a, a + i - 4)..min(b, a + i + 4)).map { c[it] }.sorted(); l[l.size / 2] }
        val flat = FloatArray(med.size) { i -> val m = min(r, min(i, med.size - 1 - i)); var s = 0f; for (z in i - m..i + m) s += med[z]; s / (2 * m + 1) }
        // Tot waar precies loopt de balk? Tel per punt hoeveel van de vijf lijnen er echt staan.
        fun there(x: Int): Boolean { val k = ((x / step.toFloat()) - a).coerceIn(0f, flat.size - 1f).roundToInt(); var n = 0
            for (j in 0..4) { val y = (flat[k] + j * g).roundToInt(); if ((-1..1).any { z -> y + z in 0 until h && (ink[(y + z) * w + x].toInt() and 255) > lo }) n++ }; return n >= 3 }
        var x0 = a * step; var x1 = min(w - 1, b * step)
        fun solid(x: Int, dir: Int) = (0 until 10).count { val p = x + it * dir; p in 0 until w && there(p) } >= 6
        while (x0 < x1 && !(there(x0) && solid(x0, 1))) x0++; while (x1 > x0 && !(there(x1) && solid(x1, -1))) x1--
        while (x0 > 0 && there(x0 - 1)) x0--; while (x1 < w - 1 && there(x1 + 1)) x1++
        if (x1 - x0 < max(5 * g, pageW * .03f)) return null
        // Elke lijn volgt zijn eigen gemeten hoogte; waar niets te meten valt geldt de gewone afstand.
        val lines = Array(5) { j -> val off = FloatArray(flat.size) { i -> val at = line(a + i, flat[i] + j * g, max(1, (g * .22f).roundToInt())); if (at < 0) Float.NaN else at - flat[i] - j * g }
            val all = off.filter { !it.isNaN() }.sorted(); val mid = if (all.isEmpty()) 0f else all[all.size / 2]
            val calm = FloatArray(off.size) { i -> val l = (max(0, i - 12)..min(off.size - 1, i + 12)).map { off[it] }.filter { !it.isNaN() }.sorted(); if (l.size < 6) mid else l[l.size / 2] }
            FloatArray(off.size) { i -> val m = min(12, min(i, off.size - 1 - i)); var z = 0f; for (q in i - m..i + m) z += calm[q]; flat[i] + j * g + z / (2 * m + 1) } }
        fun at(j: Int, x: Int): Float { val l = lines[j]; val f = x / step.toFloat() - a
            if (f > l.size - 1) { val n = min(l.size - 1, 25); return if (n < 1) l.last() else l.last() + (l.last() - l[l.size - 1 - n]) / n * (f - l.size + 1) }
            val p = max(0f, f); val k = p.toInt(); val m = min(l.size - 1, k + 1); return l[k] + (l[m] - l[k]) * (p - k) }
        return Run(x0, x1, g, ::at)
    }

    /** Is dit echt een notenbalk? De lijnen zijn dun en lopen door, ertussen is het lichter, en er is geen zesde lijn. */
    private fun real(f: Run): Boolean {
        val g = f.g; val on = IntArray(7); val slim = IntArray(7); val gapInk = IntArray(4); var n = 0
        for (x in f.x0..f.x1 step 3) { n++
            for (j in -1..5) { val y = (if (j < 0) f.at(0, x) - g else if (j > 4) f.at(4, x) + g else f.at(j, x)).roundToInt(); if (y < 2 || y >= h - 2) continue
                var c = y; for (z in intArrayOf(1, -1, 2, -2)) if (v(x, y + z) > v(x, c)) c = y + z
                val top = v(x, c); if (top <= lo) continue; on[j + 1]++
                var a = c; while (a > 0 && c - a <= g && v(x, a - 1) > top * .5f) a--; var b = c; while (b < h - 1 && b - c <= g && v(x, b + 1) > top * .5f) b++
                if (b - a + 1 <= g * .34f + 1) slim[j + 1]++ }
            for (j in 0..3) if (v(x, (f.at(j, x) + g * .5f).roundToInt().coerceIn(0, h - 1)) > lo) gapInk[j]++ }
        val o = FloatArray(7) { on[it] / n.toFloat() }; val s = FloatArray(7) { slim[it] / n.toFloat() }; val i = gapInk.sum() / 4f / n; val wide = (f.x1 - f.x0) / pageW
        val five = on.slice(1..5).min() / n.toFloat(); val six = max(on[0], on[6]) / n.toFloat()
        // Onder elkaar gezette tekst haalt nooit vijf doorlopende lijnen; bij een kort stukje (stokken met waardestrepen) is meer bewijs nodig.
        return five >= (if (f.x1 - f.x0 > pageW * .4f) .7f else .85f) && six < .8f && slim.slice(1..5).sorted()[1] >= n * .2f && gapInk.sum() < n * 4 * .7f
    }
    private fun v(x: Int, y: Int) = ink[y * w + x].toInt() and 255
}
