package nl.joelnieuwkoop.bladmuziek

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Maakt een slechte scan leesbaar: papier wit, noten zwart, vage balklijnen hersteld, stof en scanranden weg.
 * Werkt op de pixels van een getekend blad; de pdf zelf verandert nooit.
 */
object ScanFix {
    /** Een gevonden notenbalk: van elk van de vijf lijnen de hoogte per kolom vanaf [x0], met [gap] ertussen. */
    class Staff(val x0: Int, val lines: Array<FloatArray>, val gap: Float) { var thick = (gap * .125f).coerceIn(1.5f, 4.5f); val size get() = lines[0].size; val x1 get() = x0 + size - 1; val top get() = lines[0].min(); val bottom get() = lines[4].max() }

    /** [left], [top], [right] en [bottom] zeggen welk deel van de pagina (0..1) in [px] zit, zodat alleen echte paginaranden worden opgeschoond. */
    fun clean(px: IntArray, w: Int, h: Int, left: Float = 0f, top: Float = 0f, right: Float = 1f, bottom: Float = 1f): List<Staff> {
        val n = w * h; if (n == 0 || w < 40 || h < 40) return emptyList()
        val pageW = w / (right - left); val pageH = h / (bottom - top)
        val lum = ByteArray(n) { val c = px[it]; (((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8).toByte() }
        val ink = darkness(lum, w, h, max(12, (pageW / 45).toInt()))
        // Hoe donker is de inkt op dit blad? Een vage scan krijgt zo meer hulp dan een goede.
        val hist = IntArray(256); for (v in ink) hist[v.toInt() and 255]++
        var total = 0; for (i in 50..255) total += hist[i]
        var seen = 0; var strong = 255; for (i in 255 downTo 50) { seen += hist[i]; if (seen >= total * .35f) { strong = i; break } }
        val staves = staves(ink, w, h, max(9, (pageW / 70).toInt()), max(2, (pageW / 420).roundToInt()), (strong * .13f).coerceIn(14f, 30f), pageW)
        // Eerst glad, dan pas kiezen tussen papier en inkt: zo krijgen noten vloeiende randen in plaats van trapjes.
        val stems = stems(ink, w, h, staves, max(5, (pageW / 170).toInt()), max(3, (pageW / 420).roundToInt() + 1), max(28f, min(strong, 120) * .35f))
        sharpen(ink, w, h, max(2, (pageW / 420).roundToInt())); smooth(ink, w, h); if (pageW > 1500) smooth(ink, w, h)
        val cell = max(8, (pageW / 70).toInt()); val gw = (w + cell - 1) / cell; val gh = (h + cell - 1) / cell; val top1 = IntArray(gw * gh)
        for (y in 0 until h) { val o = y / cell * gw; for (x in 0 until w) { val v = ink[y * w + x].toInt() and 255; val c = o + x / cell; if (v > top1[c]) top1[c] = v } }
        val near = FloatArray(gw * gh) { i -> val x = i % gw; val y = i / gw; var m = 0
            for (yy in max(0, y - 1)..min(gh - 1, y + 1)) for (xx in max(0, x - 1)..min(gw - 1, x + 1)) m = max(m, top1[yy * gw + xx]); max(m.toFloat(), max(60f, strong * .35f)) }
        for (y in 0 until h) { val o = y / cell * gw; for (x in 0 until w) { val i = y * w + x
            ink[i] = ((((ink[i].toInt() and 255) / near[o + x / cell] - .19f) / .28f).coerceIn(0f, 1f) * 255).toInt().toByte() } }
        for (i in 0 until n) if ((stems[i].toInt() and 255) > (ink[i].toInt() and 255)) ink[i] = stems[i]
        for (s in staves) wipe(ink, w, h, s)
        specks(ink, w, h, pageW, pageH, left * pageW, top * pageH)
        for (s in staves) rule(ink, w, h, s)
        for (i in 0 until n) {
            val c = px[i]; val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
            val d = ink[i].toInt() and 255; val v = 255 - d
            // Gekleurde inkt (een rode potloodstreep) blijft gekleurd.
            px[i] = if (d > 0 && max(r, max(g, b)) - min(r, min(g, b)) > 55) (255 shl 24) or c
            else (255 shl 24) or (v shl 16) or (v shl 8) or v
        }
        return staves
    }

    /** Zachte vervaging van een punt (1-2-1), in twee richtingen. */
    private fun smooth(v: ByteArray, w: Int, h: Int) {
        for (y in 0 until h) { val o = y * w; var p = v[o].toInt() and 255; var c = p
            for (x in 0 until w) { val q = if (x + 1 < w) v[o + x + 1].toInt() and 255 else c; v[o + x] = ((p + 2 * c + q + 2) shr 2).toByte(); p = c; c = q } }
        val up = IntArray(w) { v[it].toInt() and 255 }
        for (y in 0 until h) { val o = y * w; for (x in 0 until w) { val c = v[o + x].toInt() and 255; val q = if (y + 1 < h) v[o + w + x].toInt() and 255 else c; v[o + x] = ((up[x] + 2 * c + q + 2) shr 2).toByte(); up[x] = c } }
    }

    /** Vage stokken en maatstrepen: een smalle staande streep die over een flink stuk doorloopt, wordt weer een hele streep. */
    private fun stems(ink: ByteArray, w: Int, h: Int, staves: List<Staff>, len: Int, d: Int, lo: Float): ByteArray {
        val out = ByteArray(w * h); val zone = BooleanArray(h)
        for (s in staves) for (y in max(0, (s.top - 5 * s.gap).toInt())..min(h - 1, (s.bottom + 5 * s.gap).toInt())) zone[y] = true
        val sum = IntArray(w); val m = FloatArray(w)
        for (y in 0 until min(h, len)) for (x in 0 until w) sum[x] += min(120, ink[y * w + x].toInt() and 255)
        for (y in 0 until h) { val o = y * w
            if (y + len < h) for (x in 0 until w) sum[x] += min(120, ink[o + len * w + x].toInt() and 255)
            if (y - len - 1 >= 0) for (x in 0 until w) sum[x] -= min(120, ink[o - (len + 1) * w + x].toInt() and 255)
            if (!zone[y]) continue
            for (x in 0 until w) m[x] = sum[x] / (2f * len + 1)
            for (x in d until w - d) { val v = m[x]; if (v < lo) continue
                if (v - max(m[x - d], m[x + d]) < lo * .55f) continue
                // Er moet ter plekke of vlakbij boven en onder inkt zijn, anders groeit een stok te ver door.
                val near = (0..3).any { q -> (y - q >= 0 && (ink[o - q * w + x].toInt() and 255) > lo * .6f) } && (0..3).any { q -> (y + q < h && (ink[o + q * w + x].toInt() and 255) > lo * .6f) }
                if (near && max(ink[o + x].toInt() and 255, max(ink[o + x - 1].toInt() and 255, ink[o + x + 1].toInt() and 255)) > lo * .4f) { val top = max(v, max(max(m[x - 1], m[x + 1]), max(m[x - 2], m[x + 2]))); out[o + x] = (((v / top - .55f) / .3f).coerceIn(0f, 1f) * 255).toInt().toByte() } }
        }
        return out
    }

    /** Haalt de brokkelige balklijnen weg, maar alleen waar de lijn echt alleen loopt. Bij een noot, sleutel of boog blijft alles staan. */
    private fun wipe(v: ByteArray, w: Int, h: Int, s: Staff) {
        val th = s.thick; val r = (th / 2 + 1.5f).roundToInt(); val limit = th * 1.7f + 2f; val wide = (s.gap * .42f).roundToInt(); val far = (s.gap * .45f).roundToInt()
        fun dark(x: Int, y: Int) = y in 0 until h && (v[y * w + x].toInt() and 255) > 60
        val runs = ArrayList<Float>()
        for (l in s.lines) { val up = IntArray(l.size); val dn = IntArray(l.size); val busy = BooleanArray(l.size)
            for (k in l.indices) { val x = s.x0 + k; val c = l[k].roundToInt(); var a = c - r; var b = c + r
                while (a > c - far && dark(x, a - 1) && dark(x, a)) a--; while (b < c + far && dark(x, b + 1) && dark(x, b)) b++
                val first = (a..b).firstOrNull { dark(x, it) }; val last = (a..b).lastOrNull { dark(x, it) }
                if (first != null && last != null && last - first + 1 > limit) busy[k] = true
                if (!busy[k]) busy[k] = (c - far until a).any { dark(x, it) } || (b + 1..c + far).any { dark(x, it) }
                up[k] = a; dn[k] = b }
            val sum = IntArray(l.size + 1); for (k in l.indices) sum[k + 1] = sum[k] + if (busy[k]) 1 else 0
            for (k in l.indices) if (k % 5 == 0 && !busy[k]) { var z = 0f; for (y in max(0, up[k])..min(h - 1, dn[k])) z += (v[y * w + s.x0 + k].toInt() and 255) / 255f; if (z > .7f) runs += z }
            for (k in l.indices) if (sum[min(l.size, k + wide + 1)] == sum[max(0, k - wide)]) for (y in max(0, up[k] - 1)..min(h - 1, dn[k] + 1)) v[y * w + s.x0 + k] = 0 }
        // Neem de dikte over die de lijnen op dit blad hebben, zodat stukken rond noten er niet uitspringen.
        if (runs.size > 20) { runs.sort(); s.thick = runs[runs.size / 2].coerceIn(max(1.5f, s.gap * .1f), max(1.8f, s.gap * .2f)) }
    }

    /** Trekt de vijf lijnen opnieuw: even dik, zonder gaten, en met zachte randen ook als de balk iets scheef loopt. */
    private fun rule(v: ByteArray, w: Int, h: Int, s: Staff) {
        val th = s.thick
        for (l in s.lines) for (k in l.indices) { val c = l[k] + .5f; val a = c - th / 2; val b = c + th / 2
            for (y in max(0, a.toInt())..min(h - 1, b.toInt())) { val part = (min(b, y + 1f) - max(a, y.toFloat())).coerceIn(0f, 1f); val i = y * w + s.x0 + k
                v[i] = max(v[i].toInt() and 255, (part * 255).toInt()).toByte() } }
    }

    /** Hoeveel donkerder dan het papier eromheen, 0..255. Schaduwen en grijs papier vallen zo weg. */
    private fun darkness(lum: ByteArray, w: Int, h: Int, cell: Int): ByteArray {
        val gw = (w + cell - 1) / cell; val gh = (h + cell - 1) / cell; val paper = FloatArray(gw * gh); val hist = IntArray(256)
        for (gy in 0 until gh) for (gx in 0 until gw) {
            hist.fill(0); var c = 0
            var y = gy * cell; while (y < min(h, (gy + 1) * cell)) { var x = gx * cell; while (x < min(w, (gx + 1) * cell)) { hist[lum[y * w + x].toInt() and 255]++; c++; x += 2 }; y += 2 }
            var s = 0; var v = 255; while (v > 0) { s += hist[v]; if (s > c * .3f) break; v-- }
            paper[gy * gw + gx] = v.toFloat()
        }
        // Een cel vol inkt (dikke balk) mag niet voor papier doorgaan: neem de lichtste buur, daarna glad maken.
        fun pass(src: FloatArray, f: (FloatArray, Int) -> Float): FloatArray { val near = FloatArray(9)
            return FloatArray(src.size) { i -> val x = i % gw; val y = i / gw; var k = 0
                for (dy in -1..1) for (dx in -1..1) { val xx = x + dx; val yy = y + dy; if (xx in 0 until gw && yy in 0 until gh) near[k++] = src[yy * gw + xx] }
                f(near, k) } }
        val bg = pass(pass(paper) { a, k -> var m = 0f; for (i in 0 until k) m = max(m, a[i]); m }) { a, k -> var m = 0f; for (i in 0 until k) m += a[i]; m / k }
        val out = lum   // op dezelfde plek, dat scheelt geheugen
        for (y in 0 until h) {
            val fy = ((y + .5f) / cell - .5f).coerceIn(0f, gh - 1f); val y0 = fy.toInt(); val y1 = min(gh - 1, y0 + 1); val ty = fy - y0
            for (x in 0 until w) {
                val fx = ((x + .5f) / cell - .5f).coerceIn(0f, gw - 1f); val x0 = fx.toInt(); val x1 = min(gw - 1, x0 + 1); val tx = fx - x0
                val p = max(60f, (bg[y0 * gw + x0] * (1 - tx) + bg[y0 * gw + x1] * tx) * (1 - ty) + (bg[y1 * gw + x0] * (1 - tx) + bg[y1 * gw + x1] * tx) * ty)
                out[y * w + x] = (255 - (lum[y * w + x].toInt() and 255) * 255 / p).coerceIn(0f, 255f).toInt().toByte()
            }
        }
        return out
    }

    /** Trekt dunne lijnen uit de waas en maakt wazige randen om dikke noten juist lichter. */
    private fun sharpen(ink: ByteArray, w: Int, h: Int, rad: Int) {
        val row = ByteArray(w * h); val span = 2 * rad + 1
        for (y in 0 until h) { val o = y * w; var s = 0; for (k in -rad..rad) s += ink[o + k.coerceIn(0, w - 1)].toInt() and 255
            for (x in 0 until w) { row[o + x] = (s / span).toByte(); s += (ink[o + min(w - 1, x + rad + 1)].toInt() and 255) - (ink[o + max(0, x - rad)].toInt() and 255) } }
        val sum = IntArray(w); for (k in -rad..rad) { val o = k.coerceIn(0, h - 1) * w; for (x in 0 until w) sum[x] += row[o + x].toInt() and 255 }
        for (y in 0 until h) { val o = y * w; val add = min(h - 1, y + rad + 1) * w; val del = max(0, y - rad) * w
            for (x in 0 until w) { val v = ink[o + x].toInt() and 255; ink[o + x] = (v + (v - sum[x] / span) * 9 / 10).coerceIn(0, 255).toByte()
                sum[x] += (row[add + x].toInt() and 255) - (row[del + x].toInt() and 255) } }
    }

    /** Zoekt de notenbalken: vijf lijnen op gelijke afstand, gevolgd van links naar rechts, ook als stukken vaag of weg zijn. */
    private fun staves(ink: ByteArray, w: Int, h: Int, len: Int, gap: Int, lo: Float, pageW: Float): List<Staff> {
        val step = max(4, (pageW / 300).toInt()); val cols = (w - 1) / step + 1; val d = gap + 1
        // Per kolom de gemiddelde donkerte over een liggende strook: lijnen springen eruit, noten en letters middelen weg.
        val mean = Array(cols) { FloatArray(h) }
        for (y in 0 until h) { val o = y * w; var s = 0; var a = 0; var b = -1
            for (k in 0 until cols) { val x = k * step; val from = max(0, x - len); val to = min(w - 1, x + len)
                while (b < to) { b++; s += min(120, ink[o + b].toInt() and 255) }; while (a < from) { s -= min(120, ink[o + a].toInt() and 255); a++ }
                mean[k][y] = s / (2f * len + 1) } }
        val hit = Array(cols) { k -> val m = mean[k]; BooleanArray(h) { y -> y >= d && y < h - d && m[y] > lo * .55f && m[y] >= m[y - 1] && m[y] >= m[y + 1] && (m[y] - max(m[y - d], m[y + d]) > lo * .4f || (y >= 2 * d && y < h - 2 * d && m[y] - max(m[y - 2 * d], m[y + 2 * d]) > lo * .5f)) } }
        fun line(k: Int, y: Float, t: Int): Int { val c = y.roundToInt(); for (q in 0..t) { if (c + q in 0 until h && hit[k][c + q]) return c + q; if (c - q in 0 until h && hit[k][c - q]) return c - q }; return -1 }
        var g = 0f; var best = 0; var q = max(4f, pageW / 300)
        while (q < pageW / 45) { var c = 0; for (k in 2 until cols step 4) for (y in 0 until h) if (hit[k][y] && (1..4).all { line(k, y + it * q, 0) >= 0 }) c++; if (c > best) { best = c; g = q }; q += .25f }
        if (best < 12) return emptyList()
        val t = max(1, (g * .12f).roundToInt())
        class Spot(val y: Float, val n: Int)
        val spots = Array(cols) { k -> val l = ArrayList<Spot>()
            for (y in 0 until h) if (hit[k][y]) for (j in 0..4) { val top = y - j * g; var n = 0; var sum = 0f
                for (i in 0..4) { val at = line(k, top + i * g, t); if (at >= 0) { n++; sum += at - i * g } }
                if (n >= 3 && top > -g && top + 4 * g < h + g) { val yy = sum / n; if (l.none { abs(it.y - yy) < 1f && it.n >= n }) l += Spot(yy, n) } }
            l }
        class Run(val x0: Int, var x1: Int, val at: (Int, Int) -> Float)
        // Een zweem: minstens twee van de vijf lijnen zijn nog net te zien.
        fun haze(k: Int, top: Float, need: Int = 2): Boolean = (0..4).count { j -> val y = (top + j * g).roundToInt(); (-2..2).any { q -> val c = y + q; c - d >= 0 && c + d < h && mean[k][c] > 5f && mean[k][c] - max(mean[k][c - d], mean[k][c + d]) > 2.5f } } >= need
        val out = ArrayList<Staff>(); val found = ArrayList<Run>(); val taken = ArrayList<FloatArray>()
        for (k0 in 0 until cols) for (s0 in spots[k0]) {
            if (s0.n < 5 || taken.any { c -> !c[k0].isNaN() && abs(c[k0] - s0.y) < 3.2f * g }) continue
            val c = FloatArray(cols) { Float.NaN }; c[k0] = s0.y; val lost = max(4, cols / 40)
            for (dir in intArrayOf(1, -1)) { var y = s0.y; var slope = 0f; var miss = 0; var far = 0; var k = k0 + dir
                while (k in 0 until cols && miss < lost) { val want = y + slope * (far + 1)
                    val s = spots[k].filter { abs(it.y - want) < g * .3f }.maxByOrNull { it.n * 2 - abs(it.y - want) / g * 4 }
                    if (s == null) { if (!haze(k, want)) miss++; far++; if (far > cols / 8) break } else { val gone = far + 1; far = 0; slope = (slope * .92f + (s.y - y) / gone * .08f).coerceIn(-.4f, .4f); y = s.y; c[k] = s.y; miss = 0 }
                    k += dir } }
            val seenAt = c.indices.count { !c[it].isNaN() }; val full = c.indices.count { k -> !c[k].isNaN() && spots[k].any { abs(it.y - c[k]) < 1.5f && it.n >= 5 } }
            val a = c.indexOfFirst { !it.isNaN() }; val b = c.indexOfLast { !it.isNaN() }
            if ((b - a) * step < pageW * .06f || (a..b).count { !c[it].isNaN() } < (b - a) * .45f || full < seenAt * .4f) continue
            for (k in a..b) if (c[k].isNaN()) { var p = k; while (c[p].isNaN()) p--; var n = k; while (c[n].isNaN()) n++; c[k] = c[p] + (c[n] - c[p]) * (k - p) / (n - p) }
            taken += c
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
            if (x1 - x0 < pageW * .05f) continue
            // Elke lijn volgt zijn eigen gemeten hoogte; waar niets te meten valt geldt de gewone afstand.
            val lines = Array(5) { j -> val off = FloatArray(flat.size) { i -> val at = line(a + i, flat[i] + j * g, max(1, (g * .22f).roundToInt())); if (at < 0) Float.NaN else at - flat[i] - j * g }
                val all = off.filter { !it.isNaN() }.sorted(); val mid = if (all.isEmpty()) 0f else all[all.size / 2]
                val calm = FloatArray(off.size) { i -> val l = (max(0, i - 12)..min(off.size - 1, i + 12)).map { off[it] }.filter { !it.isNaN() }.sorted(); if (l.size < 6) mid else l[l.size / 2] }
                FloatArray(off.size) { i -> val m = min(12, min(i, off.size - 1 - i)); var z = 0f; for (q in i - m..i + m) z += calm[q]; flat[i] + j * g + z / (2 * m + 1) } }
            fun at(j: Int, x: Int): Float { val l = lines[j]; val f = x / step.toFloat() - a
                if (f > l.size - 1) { val n = min(l.size - 1, 25); return if (n < 1) l.last() else l.last() + (l.last() - l[l.size - 1 - n]) / n * (f - l.size + 1) }
                val p = max(0f, f); val k = p.toInt(); val m = min(l.size - 1, k + 1); return l[k] + (l[m] - l[k]) * (p - k) }
            found += Run(x0, x1, ::at)
        }
        // Eindigt een balk vlak voor de andere, en staat er nog een zweem van lijnen, dan loopt hij door tot dezelfde kantlijn.
        val ends = found.map { it.x1 }
        for (f in found) { val goal = ends.filter { it > f.x1 && it - f.x1 < pageW * .14f }.maxOrNull()
            if (goal != null) { val ks = (f.x1 / step + 1)..(goal / step)
                val faint = ks.count { k -> k < cols && haze(k, f.at(0, k * step)) }
                if (faint >= ks.count() * .6f) f.x1 = goal } }
        for (f in found) out += Staff(f.x0, Array(5) { j -> FloatArray(f.x1 - f.x0 + 1) { f.at(j, f.x0 + it) } }, g)
        return out
    }

    /** Haalt losse stofjes weg, en strepen die tegen de rand van de pagina zitten. Staccatopunten zijn groter en blijven. */
    private fun specks(v: ByteArray, w: Int, h: Int, pageW: Float, pageH: Float, ox: Float, oy: Float) {
        val s = pageW / 1848f; val small = max(9.5f, 16 * s * s); val seen = BooleanArray(v.size); var stack = IntArray(4096)
        val dust = ArrayList<IntArray>(); val kept = ArrayList<ByteArray>()
        fun dark(i: Int): Boolean = (v[i].toInt() and 255) >= 40

        for (start in v.indices) {
            if (seen[start] || !dark(start)) continue
            var top = 0; var size = 0; stack[top++] = start; seen[start] = true; var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
            // De stapel blijft staan als lijst van alle punten in dit vlekje.
            while (size < top) { val i = stack[size++]; val x = i % w; val y = i / w
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                for (dy in -1..1) for (dx in -1..1) { val xx = x + dx; val yy = y + dy; if (xx in 0 until w && yy in 0 until h) { val j = yy * w + xx; if (!seen[j] && dark(j)) { seen[j] = true; if (top == stack.size) stack = stack.copyOf(top * 2); stack[top++] = j } } } }
            val bw = x1 - x0 + 1; val bh = y1 - y0 + 1
            val side = x1 + ox < pageW * .025f || x0 + ox > pageW * .975f; val end = y1 + oy < pageH * .018f || y0 + oy > pageH * .982f
            // Alleen lange dunne strepen in de uiterste rand; tekst en potlood in de kantlijn blijven altijd staan.
            val edge = (side && bh > bw * 6 && bh > pageH * .02f) || (end && bw > bh * 6 && bw > pageW * .03f)
            if (edge) for (k in 0 until size) v[stack[k]] = 0
            else if (size < small) { dust += IntArray(size + 1) { if (it == 0) (y0 * w + x0) else stack[it - 1] }; kept += ByteArray(size) { v[stack[it]] } }
        }
        // Een klein vlekje vlak bij iets groters is een punt op een i of achter een noot; alleen los stof gaat weg.
        for (c in dust) for (k in 1 until c.size) v[c[k]] = 0
        val reach = max(4, (12 * s).roundToInt()); val back = dust.map { c -> val x = c[0] % w; val y = c[0] / w
            (max(0, y - reach)..min(h - 1, y + reach + 3)).any { yy -> (max(0, x - reach)..min(w - 1, x + reach + 3)).any { xx -> dark(yy * w + xx) } } }
        dust.forEachIndexed { n, c -> if (back[n]) for (k in 1 until c.size) v[c[k]] = kept[n][k - 1] }
        // Zachte randjes horen bij een noot; zonder donkere buur is het grijs dat weg mag.
        for (i in v.indices) if (!seen[i] && v[i].toInt() != 0) { val x = i % w
            if (!((x > 0 && dark(i - 1)) || (x < w - 1 && dark(i + 1)) || (i >= w && dark(i - w)) || (i + w < v.size && dark(i + w)))) v[i] = 0 }
    }
}
