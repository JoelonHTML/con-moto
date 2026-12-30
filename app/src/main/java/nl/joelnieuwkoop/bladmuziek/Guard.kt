package nl.joelnieuwkoop.bladmuziek

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * De bewaker: vergelijkt de inkt van voor en na het opknappen. Een teken bij de balken dat is weggevallen of in stukken ligt komt terug,
 * en een blad waarvan de uitkomst niet te vertrouwen is wordt afgekeurd (dan krijgt het alleen wit papier).
 */
object Guard {
    /** Het oordeel: [lost] tekens die nog missen, [broken] halen die nog onderbroken zijn, [made] deel van de inkt dat uit het niets kwam, [bare] deel van de balklijnen zonder spoor in het origineel. */
    class Verdict(val trust: Boolean, val lost: Int, val made: Float, val bare: Float, val broken: Int = 0)

    /** Zet weggevallen tekens en weggevallen stukjes van halen terug in [after]; geeft het aantal. */
    fun restore(before: ByteArray, after: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>): Int { val gone = lost(before, after, w, h, staves)
        for (c in gone) { val peak = c.maxOf { before[it].toInt() and 255 }; val seen = HashSet<Int>(); var x0 = w; var x1 = 0; var y0 = h; var y1 = 0; val todo = ArrayDeque<Int>()
            for (i in c) { seen += i; todo += i; x0 = min(x0, i % w); x1 = max(x1, i % w); y0 = min(y0, i / w); y1 = max(y1, i / w) }
            // Ook de zachte rand eromheen, tot vlak buiten het verloren stuk, zodat het weer aansluit.
            while (todo.isNotEmpty()) { val i = todo.removeFirst(); val v = before[i].toInt() and 255; after[i] = max(after[i].toInt() and 255, min(255, v * 290 / peak)).toByte()
                for (dy in -1..1) for (dx in -1..1) { val x = i % w + dx; val y = i / w + dy; if (x < max(0, x0 - 3) || x > min(w - 1, x1 + 3) || y < max(0, y0 - 3) || y > min(h - 1, y1 + 3)) continue
                    val j = y * w + x; if ((before[j].toInt() and 255) * 5 > peak * 2 && seen.add(j)) todo += j } } }
        // Pas daarna de breuken: een stukje dat twee delen verbond, of de rand van een open noot sloot.
        val cuts = cuts(before, after, w, h, staves)
        for (c in cuts) { val peak = c.maxOf { before[it].toInt() and 255 }; for (i in c) after[i] = max(after[i].toInt() and 255, (150 + 105 * (before[i].toInt() and 255) / peak)).toByte() }
        return gone.size + cuts.size }

    fun judge(before: ByteArray, after: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>): Verdict {
        if (staves.isEmpty()) return Verdict(true, 0, 0f, 0f)
        val missing = lost(before, after, w, h, staves).size; val broken = cuts(before, after, w, h, staves).size; val strong = strong(before); val near = near(w, h, staves); val pale = max(16, strong / 6)
        // Uit het niets: inkt waar het origineel in de hele omtrek papier was. Een dichtgelopen notenkop valt hier ook onder.
        var ink = 0; var made = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) { val i = y * w + x; if (near[i].toInt() != 1 || (after[i].toInt() and 255) < 160) continue; ink++
            if ((before[i].toInt() and 255) < pale && around(before, i, w) < pale) made++ }
        var cols = 0; var bare = 0
        for (s in staves) for (l in s.lines) for (k in 0 until s.size step 2) { if (s.open?.get(k) == true) continue; val x = s.x0 + k; val c = l[k].roundToInt(); if (x !in 0 until w || c < 2 || c >= h - 2) continue; cols++
            var top = 0; for (y in c - 2..c + 2) top = max(top, before[y * w + x].toInt() and 255); if (top < 8) bare++ }
        val m = made / max(1f, ink.toFloat()); val b = bare / max(1f, cols.toFloat())
        return Verdict(missing == 0 && broken <= 2 * staves.size && m < .03f && b < .45f, missing, m, b, broken) }

    private fun around(v: ByteArray, i: Int, w: Int): Int { var m = 0; for (dy in -1..1) for (dx in -1..1) m = max(m, v[i + dy * w + dx].toInt() and 255); return m }

    /** Hoe donker is stevige inkt op dit blad? */
    private fun strong(v: ByteArray): Int { val hist = IntArray(256); for (q in v) hist[q.toInt() and 255]++; var all = 0; for (i in 50..255) all += hist[i]
        var s = 0; for (i in 255 downTo 50) { s += hist[i]; if (s >= all * .3f) return i }; return 255 }

    /** 1 = bij een balk (waar muziek staat), 2 = op een balklijn zelf, 0 = elders. */
    private fun near(w: Int, h: Int, staves: List<ScanFix.Staff>): ByteArray { val out = ByteArray(w * h)
        for (s in staves) { val out4 = (s.gap * 5).toInt(); val x0 = max(0, (s.x0 - s.gap * 1.5f).toInt()); val x1 = min(w - 1, (s.x1 + s.gap * 1.5f).toInt())
            for (y in max(0, s.top.toInt() - out4)..min(h - 1, s.bottom.toInt() + out4)) for (x in x0..x1) if (out[y * w + x].toInt() == 0) out[y * w + x] = 1
            val half = s.thick / 2 + 1.2f; for (l in s.lines) for (k in 0 until s.size) { val x = s.x0 + k; if (x in 0 until w) for (y in max(0, (l[k] - half).roundToInt())..min(h - 1, (l[k] + half).roundToInt())) out[y * w + x] = 2 } }
        return out }

    /** Vormen bij de balken die in [before] duidelijk staan en in [after] nergens vlakbij. Stof, korrel en vegen tellen niet. */
    private fun lost(before: ByteArray, after: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>): List<IntArray> {
        if (staves.isEmpty()) return emptyList()
        val strong = strong(before); val gap = staves.map { it.gap }.sorted()[staves.size / 2]; val near = near(w, h, staves); val r = if (gap < 9) 1 else 2; val low = max(30, (strong * .22f).roundToInt())
        val gone = BooleanArray(w * h)
        for (y in r until h - r) for (x in r until w - r) { val i = y * w + x; if (near[i].toInt() != 1 || (before[i].toInt() and 255) < low || (after[i].toInt() and 255) >= 100) continue
            var hit = false; var dy = -r; while (dy <= r && !hit) { for (dx in -r..r) if ((after[i + dy * w + dx].toInt() and 255) >= 100) { hit = true; break }; dy++ }; gone[i] = !hit }
        val out = ArrayList<IntArray>(); var stack = IntArray(1024)
        for (start in gone.indices) { if (!gone[start]) continue; var top = 0; var n = 0; stack[top++] = start; gone[start] = false; var x0 = w; var x1 = 0; var y0 = h; var y1 = 0; var mass = 0; var peak = 0
            while (n < top) { val i = stack[n++]; val x = i % w; val y = i / w; val v = before[i].toInt() and 255; mass += v; peak = max(peak, v); x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                for (dy in -1..1) for (dx in -1..1) { val j = i + dy * w + dx; if (gone[j]) { gone[j] = false; if (top == stack.size) stack = stack.copyOf(top * 2); stack[top++] = j } } }
            val long = max(x1 - x0, y1 - y0) + 1; if (n < 4 || (long < gap * .5f && mass < peak * gap * gap * .08f)) continue
            // De waas om een noot loopt op naar de noot toe; een verloren teken heeft zelf een top.
            val own = (0 until n).count { k -> val i = stack[k]; val x = i % w; val y = i / w; val v = before[i].toInt() and 255; if (v * 5 < peak * 4) return@count false; var m = 0
                for (yy in max(0, y - r - 1)..min(h - 1, y + r + 1)) for (xx in max(0, x - r - 1)..min(w - 1, x + r + 1)) m = max(m, before[yy * w + xx].toInt() and 255); v * 20 >= m * 19 }
            if (own < max(1f, long * .25f)) continue
            // Korrel bestaat uit losse punten; een teken hangt samen. Een veeg heeft nergens een scherpe rand.
            var close = 0; var dark = 0; var sharp = false
            for (k in 0 until n) { val i = stack[k]; val v = before[i].toInt() and 255; if (v * 2 <= peak) continue; dark++
                for (dy in -1..1) for (dx in -1..1) if ((dx or dy) != 0 && (before[i + dy * w + dx].toInt() and 255) * 3 > peak) close++
                if (!sharp) for (d in intArrayOf(1, w)) { val a = i - 2 * d; val b = i + 2 * d; if (a >= 0 && b < before.size && v - min(before[a].toInt() and 255, before[b].toInt() and 255) > peak * .5f) sharp = true } }
            if (sharp && close >= dark * 2) out += stack.copyOf(n) }
        return out }

    /** Stukjes van een dunne haal die in [before] doorliep en in [after] een gat laat: aan weerskanten ligt nog inkt, maar die delen raken elkaar niet meer. */
    private fun cuts(before: ByteArray, after: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>): List<IntArray> {
        if (staves.isEmpty()) return emptyList()
        val strong = strong(before); val gap = staves.map { it.gap }.sorted()[staves.size / 2]; val near = near(w, h, staves); val low = max(24, (strong * .16f).roundToInt()); val far = max(2, (gap * .2f).roundToInt()) + 1
        val gone = BooleanArray(w * h); val dirs = intArrayOf(1, w, w + 1, w - 1)
        for (y in far until h - far) for (x in far until w - far) { val i = y * w + x; val v = before[i].toInt() and 255; if (v < low || near[i].toInt() != 1 || (after[i].toInt() and 255) >= 100) continue
            // Op een haal: in een richting is het aan beide kanten duidelijk lichter.
            gone[i] = dirs.any { d -> val q = if (d == 1 || d == w) far else max(2, far * 3 / 4); max(before[i - q * d].toInt() and 255, before[i + q * d].toInt() and 255) * 2 < v } }
        val out = ArrayList<IntArray>(); var stack = IntArray(1024); val most = (gap * gap).toInt()
        for (start in gone.indices) { if (!gone[start]) continue; var top = 0; var n = 0; stack[top++] = start; gone[start] = false; var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
            while (n < top) { val i = stack[n++]; val x = i % w; val y = i / w; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                for (dy in -1..1) for (dx in -1..1) { val j = i + dy * w + dx; if (gone[j]) { gone[j] = false; if (top == stack.size) stack = stack.copyOf(top * 2); stack[top++] = j } } }
            if (n < 2 || n > most) continue
            // Hoeveel losse delen raken het stukje, gezien in een klein venster eromheen?
            val a0 = max(0, x0 - 2); val b0 = max(0, y0 - 2); val ww = min(w - 1, x1 + 2) - a0 + 1; val hh = min(h - 1, y1 + 2) - b0 + 1; val part = IntArray(ww * hh); var parts = 0; val todo = IntArray(ww * hh)
            for (k in 0 until n) { val i = stack[k]; for (dy in -1..1) for (dx in -1..1) { val j = i + dy * w + dx; if ((after[j].toInt() and 255) < 100) continue; val s = (j / w - b0) * ww + j % w - a0; if (part[s] != 0) continue
                parts++; var t = 0; todo[t++] = s; part[s] = parts
                while (t > 0) { val q = todo[--t]; for (ey in -1..1) for (ex in -1..1) { val px = q % ww + ex; val py = q / ww + ey; if (px !in 0 until ww || py !in 0 until hh) continue; val z = py * ww + px
                    if (part[z] == 0 && (after[(py + b0) * w + px + a0].toInt() and 255) >= 100) { part[z] = parts; todo[t++] = z } } } } }
            if (parts >= 2) out += stack.copyOf(n) }
        return out }
}
