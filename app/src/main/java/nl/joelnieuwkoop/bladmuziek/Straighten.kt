package nl.joelnieuwkoop.bladmuziek

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Omkeerbare afbeelding tussen de oorspronkelijke pagina en de rechtgezette pagina. Beide zijn even groot; alles is 0..1 van de pagina.
 * Binnenin wordt gerekend in punten van [w] x [h]: page x = u + leun(u, v), page y = v + zak(x, v).
 */
class Warp internal constructor(internal val w: Float, internal val h: Float, internal val zones: List<Zone>, internal val cut0: Float, internal val cut1: Float,
    internal val ox: Float, internal val oy: Float, internal val k: Float, val crop: FloatArray) {

    /**
     * Een blad: de hele pagina, of een van de twee helften van een opengeslagen boek. Op elke hoogte uit [rows] (een balklijn, recht)
     * staat in [sag] per knoop tussen [xa] en [xb] hoeveel lager die lijn op de pagina ligt. [a], [b], [c]: hoe schuin de stokken staan.
     */
    internal class Zone(val xa: Float, val xb: Float, val rows: FloatArray, val sag: Array<FloatArray>, val a: Float, val b: Float, val c: Float) {
        val knots get() = if (sag.isEmpty()) 0 else sag[0].size

        fun lean(x: Double, y: Double, w: Float, h: Float): Double { val d = y - h / 2; return (a + b * (x / w - .5)) * d + c * d * d / (2 * h) }

        fun segment(v: Double): Int { var lo = 0; var hi = rows.size - 1; while (hi - lo > 1) { val m = (lo + hi) / 2; if (rows[m] <= v) lo = m else hi = m }; return lo }

        fun drop(x: Double, v: Double): Double {
            if (rows.isEmpty()) return 0.0
            val f = ((x - xa) / (xb - xa) * (knots - 1)).coerceIn(0.0, knots - 1.0); val i = min(f.toInt(), knots - 2); val t = f - i
            fun at(r: Int) = sag[r][i] + (sag[r][i + 1] - sag[r][i]) * t
            if (rows.size == 1 || v <= rows[0]) return at(0)
            if (v >= rows.last()) return at(rows.size - 1)
            val s = segment(v); val q = (v - rows[s]) / (rows[s + 1] - rows[s]); return at(s) + (at(s + 1) - at(s)) * q
        }
    }

    /** Recht genoeg: de pagina houdt zijn eigen punten, alleen [crop] en vuil tellen. */
    val still get() = zones.isEmpty()

    /** Vuil dat [Straighten.apply] weghaalt: y, x0, x1 in punten van de pagina. Alleen direct na [Straighten.find] bekend, wordt niet bewaard. */
    internal var dirt = IntArray(0)

    internal fun mix(x: Double): Double { if (zones.size < 2 || x <= cut0) return 0.0; if (x >= cut1) return 1.0; val t = (x - cut0) / (cut1 - cut0); return t * t * (3 - 2 * t) }
    internal fun lean(x: Double, y: Double): Double { val m = mix(x); return (if (m < 1) zones[0].lean(x, y, w, h) * (1 - m) else 0.0) + (if (m > 0) zones[1].lean(x, y, w, h) * m else 0.0) }
    internal fun drop(x: Double, v: Double): Double { val m = mix(x); return (if (m < 1) zones[0].drop(x, v) * (1 - m) else 0.0) + (if (m > 0) zones[1].drop(x, v) * m else 0.0) }

    /** Van recht naar oorspronkelijk. */
    fun toPage(x: Float, y: Float): Pair<Float, Float> {
        if (still) return x to y
        val u = ox + x.toDouble() * w / k; val v = oy + y.toDouble() * h / k; val px = u + lean(u, v)
        return (px / w).toFloat() to ((v + drop(px, v)) / h).toFloat()
    }

    /** Van oorspronkelijk naar recht: voor aantekeningen, die in de maten van de pagina bewaard zijn. */
    fun toClean(x: Float, y: Float): Pair<Float, Float> {
        if (still) return x to y
        val (u, v) = flat(x.toDouble() * w, y.toDouble() * h); return ((u - ox) * k / w).toFloat() to ((v - oy) * k / h).toFloat()
    }

    internal fun flat(px: Double, py: Double): Pair<Double, Double> {
        // De verschuiving verandert veel langzamer dan de plek zelf, dus herhaald invullen loopt snel naar het antwoord.
        var v = py - drop(px, py); for (n in 0 until 60) { val q = py - drop(px, v); val d = abs(q - v); v = q; if (d < 1e-5) break }
        var u = px - lean(px, v); for (n in 0 until 60) { val q = px - lean(u, v); val d = abs(q - u); u = q; if (d < 1e-5) break }
        return u to v
    }

    fun write(o: OutputStream) {
        val d = DataOutputStream(o); d.writeByte(1); crop.forEach(d::writeFloat); d.writeByte(zones.size); if (still) { d.flush(); return }
        for (f in floatArrayOf(w, h, cut0, cut1, ox, oy, k)) d.writeFloat(f)
        for (z in zones) {
            val top = max(1e-6f, z.sag.maxOf { r -> r.maxOf { abs(it) } })
            for (f in floatArrayOf(z.xa, z.xb, z.a, z.b, z.c, top)) d.writeFloat(f)
            d.writeShort(z.rows.size); d.writeShort(z.knots); z.rows.forEach(d::writeFloat)
            for (r in z.sag) for (s in r) d.writeShort((s / top * 32767).roundToInt())
        }
        d.flush()
    }

    companion object {
        fun none(w: Int, h: Int, crop: FloatArray = floatArrayOf(0f, 0f, 1f, 1f)) = Warp(w.toFloat(), h.toFloat(), emptyList(), 0f, 0f, 0f, 0f, 1f, crop)

        fun read(i: InputStream): Warp {
            val d = DataInputStream(i); require(d.readByte().toInt() == 1); val crop = FloatArray(4) { d.readFloat() }; val n = d.readByte().toInt()
            if (n == 0) return none(1, 1, crop)
            val f = FloatArray(7) { d.readFloat() }
            val zones = List(n) { val z = FloatArray(6) { d.readFloat() }; val rows = d.readUnsignedShort(); val knots = d.readUnsignedShort(); val at = FloatArray(rows) { d.readFloat() }
                Zone(z[0], z[1], at, Array(rows) { FloatArray(knots) { d.readShort() * z[5] / 32767 } }, z[2], z[3], z[4]) }
            return Warp(f[0], f[1], zones, f[2], f[3], f[4], f[5], f[6], crop)
        }
    }
}

/** Zet scheve en kromme pagina's recht op grond van de gevonden notenbalken, haalt vuile randen weg en snijdt lege marges af. */
object Straighten {
    private const val KNOTS = 97

    /** [level] (0 = papier, 255 = inkt) wordt alleen gelezen. */
    fun find(level: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>): Warp {
        if (w < 40 || h < 40) return Warp.none(w, h)
        val good = real(staves)
        // Alleen op een blad dat zeker bladmuziek is; anders zijn kaders, tekst en maatstrepen niet van krassen te onderscheiden.
        val ink = level.copyOf(); val sheet = good.size >= 3 && good.count { it.size > w * .3f } >= 3 && good[0].gap < w / 75f
        val dirt = if (!sheet) IntArray(0) else Grime(ink, w, h, good).clean()
        // Wat overblijft bepaalt de uitsnede.
        val left = FloatArray(h) { Float.NaN }; val right = FloatArray(h) { Float.NaN }; val up = IntArray(w) { -1 }; val down = IntArray(w) { -1 }; val runs = Runs(ink, w, h)
        for (i in 0 until runs.n) { val y = runs.y[i]
            if (left[y].isNaN()) left[y] = runs.a[i].toFloat(); right[y] = runs.b[i] + 1f
            for (x in runs.a[i]..runs.b[i]) { if (up[x] < 0) up[x] = y; down[x] = y + 1 } }
        val shape = shape(runs, w, h, good)
        val box = floatArrayOf(1e9f, 1e9f, -1e9f, -1e9f)
        fun add(x: Float, y: Float) { val (u, v) = if (shape == null) x.toDouble() to y.toDouble() else shape.flat(x.toDouble(), y.toDouble())
            box[0] = min(box[0], u.toFloat()); box[1] = min(box[1], v.toFloat()); box[2] = max(box[2], u.toFloat()); box[3] = max(box[3], v.toFloat()) }
        for (y in 0 until h) if (!left[y].isNaN()) { add(left[y], y + .5f); add(right[y], y + .5f) }
        for (x in 0 until w) if (up[x] >= 0) { add(x + .5f, up[x].toFloat()); add(x + .5f, down[x].toFloat()) }
        if (box[2] < box[0]) return Warp.none(w, h).also { it.dirt = dirt }
        // Past alles nog op het blad? Eerst schuiven, en alleen als het echt niet anders kan een fractie kleiner.
        var k = 1f; var ox = 0f; var oy = 0f
        if (shape != null) { val m = 3f; k = min(1f, min((w - 2 * m) / (box[2] - box[0]), (h - 2 * m) / (box[3] - box[1])))
            fun shift(a: Float, b: Float, size: Int): Float { val s = size / k; val e = m / k; return if (a - e < 0) a - e else if (b + e > s) b + e - s else 0f }
            ox = shift(box[0], box[2], w); oy = shift(box[1], box[3], h) }
        val pad = w * .012f
        fun part(v: Float, o: Float, size: Int, d: Float) = (((v - o) * k + d) / size).coerceIn(0f, 1f)
        val crop = floatArrayOf(part(box[0], ox, w, -pad), part(box[1], oy, h, -pad), part(box[2], ox, w, pad), part(box[3], oy, h, pad))
        val warp = if (shape == null) Warp.none(w, h, crop) else Warp(w.toFloat(), h.toFloat(), shape.zones, shape.cut0, shape.cut1, ox, oy, k, crop)
        warp.dirt = dirt; return warp
    }

    /** Geeft het schone, rechte blad, even groot als [level]. */
    fun apply(level: ByteArray, w: Int, h: Int, warp: Warp): ByteArray {
        val src = level.copyOf(); if (w == warp.w.toInt() && h == warp.h.toInt()) wash(src, w, h, warp.dirt)
        if (warp.still) return src
        val fx = w / warp.w; val fy = h / warp.h
        // Eerst elke kolom omhoog of omlaag, dan elke rij opzij: precies de twee stappen van Warp.toPage.
        val mid = ByteArray(w * h); val shift = FloatArray(w)
        for (y in 0 until h) { val v = warp.oy + (y + .5f) / fy / warp.k; drops(warp, v, shift, fx)
            for (x in 0 until w) { val s = (v + shift[x]) * fy - .5f; val i = floor(s).toInt(); if (i < -1 || i > h - 1) continue
                val o = i * w + x
                val p1 = if (i >= 0) src[o].toInt() and 255 else 0; val p2 = if (i + 1 < h) src[o + w].toInt() and 255 else 0
                val p0 = if (i >= 1) src[o - w].toInt() and 255 else 0; val p3 = if (i + 2 < h) src[o + 2 * w].toInt() and 255 else 0
                if (p0 or p1 or p2 or p3 == 0) continue
                mid[y * w + x] = cubic(p0, p1, p2, p3, ((s - i) * 256).toInt()) } }
        val out = ByteArray(w * h)
        for (y in 0 until h) { val v = (warp.oy + (y + .5f) / fy / warp.k).toDouble(); val o = y * w
            // De leunhoek verloopt vloeiend: om de zestien punten uitrekenen is genoeg, in de rug van een boek vaker.
            val step = if (warp.zones.size > 1) 4 else 16
            var x = 0; while (x < w) { fun at(p: Int): Float { val u = warp.ox + (p + .5) / fx / warp.k; return ((u + warp.lean(u, v)) * fx - .5).toFloat() }
                val s0 = at(x); val ds = (at(x + step) - s0) / step; val end = min(w, x + step); var n = 0
                while (x < end) { val s = s0 + ds * n; val i = floor(s).toInt(); if (i in -1 until w) {
                    val p1 = if (i >= 0) mid[o + i].toInt() and 255 else 0; val p2 = if (i + 1 < w) mid[o + i + 1].toInt() and 255 else 0
                    val p0 = if (i >= 1) mid[o + i - 1].toInt() and 255 else 0; val p3 = if (i + 2 < w) mid[o + i + 2].toInt() and 255 else 0
                    if (p0 or p1 or p2 or p3 != 0) out[o + x] = cubic(p0, p1, p2, p3, ((s - i) * 256).toInt()) }
                    x++; n++ } } }
        return out
    }

    private val weight = IntArray(257 * 4).also { for (i in 0..256) { val t = i / 256.0; val t2 = t * t; val t3 = t2 * t
        val a = ((-t3 + 2 * t2 - t) / 2 * 4096).roundToInt(); val c = ((-3 * t3 + 4 * t2 + t) / 2 * 4096).roundToInt(); val d = ((t3 - t2) / 2 * 4096).roundToInt()
        it[i * 4] = a; it[i * 4 + 1] = 4096 - a - c - d; it[i * 4 + 2] = c; it[i * 4 + 3] = d } }
    /** Kromme door vier punten (Catmull-Rom): randen blijven scherp, zonder spookrandje op wit papier. */
    private fun cubic(p0: Int, p1: Int, p2: Int, p3: Int, t: Int): Byte { val q = t * 4; return ((p0 * weight[q] + p1 * weight[q + 1] + p2 * weight[q + 2] + p3 * weight[q + 3] + 2048) shr 12).coerceIn(0, 255).toByte() }

    /** De zakking voor een hele rij in een keer. */
    private fun drops(warp: Warp, v: Float, out: FloatArray, fx: Float) {
        val row = warp.zones.map { z -> val r = z.rows; val n = r.size; val s = z.segment(v.toDouble()); val q = if (n == 1 || v <= r[0]) 0f else if (v >= r[n - 1]) 1f else (v - r[s]) / (r[s + 1] - r[s])
            val a = z.sag[s]; val b = z.sag[min(n - 1, s + 1)]; FloatArray(z.knots) { a[it] + (b[it] - a[it]) * q } }
        fun at(z: Int, x: Float): Float { val zone = warp.zones[z]; val r = row[z]; val f = ((x - zone.xa) / (zone.xb - zone.xa) * (r.size - 1)).coerceIn(0f, r.size - 1f); val i = min(f.toInt(), r.size - 2); return r[i] + (r[i + 1] - r[i]) * (f - i) }
        for (x in out.indices) { val p = (x + .5f) / fx; val m = warp.mix(p.toDouble()).toFloat(); out[x] = if (m == 0f) at(0, p) else if (m == 1f) at(1, p) else at(0, p) * (1 - m) + at(1, p) * m }
    }

    /** Wist het vuil, met de zachte randjes eromheen. */
    private fun wash(v: ByteArray, w: Int, h: Int, d: IntArray) {
        for (i in d.indices step 3) v.fill(0, d[i] * w + d[i + 1], d[i] * w + d[i + 2] + 1)
        for (i in d.indices step 3) for (y in max(0, d[i] - 2)..min(h - 1, d[i] + 2)) for (x in max(0, d[i + 1] - 2)..min(w - 1, d[i + 2] + 2)) { val o = y * w + x; if ((v[o].toInt() and 255) < DARK) v[o] = 0 }
    }

    /** Echte notenbalken: geen snippers, en geen tweede balk die half over een langere heen ligt. */
    private fun real(all: List<ScanFix.Staff>): List<ScanFix.Staff> {
        val out = ArrayList<ScanFix.Staff>()
        for (s in all.sortedByDescending { it.size }) { val c = s.lines[2].average()
            if (s.size < 10 * s.gap || out.any { o -> min(o.x1, s.x1) - max(o.x0, s.x0) > 0 && abs(o.lines[2].average() - c) < 5 * s.gap }) continue
            out += s }
        return out.sortedBy { it.top }
    }

    // ---- vorm ----

    private class Fit(val xc: Float, val yc: Float, val sx: Float, val sy: Float, val p: DoubleArray, val pow: Int) {
        fun raw(x: Float, y: Float): Double { val a = ((x - xc) / sx).toDouble(); val b = ((y - yc) / sy).toDouble(); var s = 0.0; var i = 0; var ya = 1.0
            for (n in 0 until p.size / pow) { var xa = a; for (m in 0 until pow) { s += p[i++] * xa * ya; xa *= a }; ya *= b }; return s }
    }

    private fun shape(ink: Runs, w: Int, h: Int, staves: List<ScanFix.Staff>): Warp? {
        if (staves.isEmpty()) return null
        val cut = spread(staves, w)
        val parts = if (cut == null) listOf(staves) else listOf(staves.filter { it.x1 <= cut.first }, staves.filter { it.x0 >= cut.second })
        val stems = Stems.find(ink, h, staves)
        val full = parts.mapIndexed { i, s -> zone(s, stems, w, h, if (i == 0) 0f else cut!!.first.toFloat(), if (cut == null || i == 1) w.toFloat() else cut.second.toFloat()) }
        if (full.all { it.second }) return null
        fun warp(z: List<Warp.Zone>) = Warp(w.toFloat(), h.toFloat(), z, cut?.first?.toFloat() ?: 0f, cut?.second?.toFloat() ?: 0f, 0f, 0f, 1f, floatArrayOf(0f, 0f, 1f, 1f))
        return warp(full.map { it.first }).takeIf { safe(it) }
    }

    /** Twee pagina's naast elkaar: alle balken liggen links of rechts van een strook in het midden. */
    private fun spread(s: List<ScanFix.Staff>, w: Int): Pair<Int, Int>? {
        for (c in s.sortedBy { it.x1 }) { val l = s.filter { it.x1 <= c.x1 }; val r = s.filter { it.x1 > c.x1 }; if (l.size < 3 || r.size < 3) continue
            val a = c.x1; val b = r.minOf { it.x0 }; if (b - a > 6 && (a + b) / 2f / w in .35f..0.65f) return a to b }
        return null
    }

    /** De vorm van een blad, en of het eigenlijk al recht is. */
    private fun zone(staves: List<ScanFix.Staff>, stems: List<FloatArray>, w: Int, h: Int, xa: Float, xb: Float): Pair<Warp.Zone, Boolean> {
        val gap = staves[0].gap; val xc = (staves.minOf { it.x0 } + staves.maxOf { it.x1 }) / 2f; val yc = h / 2f; val half = (xb - xa) / 2; val high = h / 2f
        val few = staves.count { it.size > half * .5f } < 2
        // Vloeiende hoofdvorm van alle balken samen; elke balk mag op zijn eigen hoogte liggen.
        var used = staves; var fit = fit(used, xc, yc, half, high, if (few) 1 else 3, if (few) 1 else 3)
        for (n in 0 until 3) { val keep = used.filter { s -> off(s, fit) < max(2.5f, gap * .3f) }; if (keep.size == used.size || keep.size < 2) break; used = keep; fit = fit(used, xc, yc, half, high, 3, 3) }
        if (few && used.any { off(it, fit) > 1.2f * w / 1848 }) return Warp.Zone(xa, xb, FloatArray(0), emptyArray(), 0f, 0f, 0f) to true
        val bases = used.associateWith { s -> val c = DoubleArray(5) { j -> var t = 0.0; var n = 0; for (i in 0 until s.size step 8) { t += s.lines[j][i] - fit.raw((s.x0 + i).toFloat(), s.lines[2][i]); n++ }; t / n }
            val m = c.average(); val g = ((c[4] - c[0]) * 2 + (c[3] - c[1])) / 10; FloatArray(5) { (m + (it - 2) * g).toFloat() } }
        // Balken naast elkaar vormen samen een rij.
        val groups = ArrayList<ArrayList<ScanFix.Staff>>()
        for (s in used.sortedBy { bases[it]!![2] }) { val g = groups.lastOrNull(); if (g != null && g.all { min(it.x1, s.x1) < max(it.x0, s.x0) } && abs(bases[g[0]]!![2] - bases[s]!![2]) < 4 * gap) g += s else groups += arrayListOf(s) }
        val rows = ArrayList<Float>(); val sag = ArrayList<FloatArray>()
        for (g in groups) { g.sortBy { it.x0 }; val base = bases[g.maxBy { it.size }]!!
            for (j in 0..4) { val r = FloatArray(KNOTS) { Float.NaN }; val main = FloatArray(KNOTS) { k -> fit.raw(xa + (xb - xa) * k / (KNOTS - 1), base[2]).toFloat() }
                if (!few) for (s in g) for (k in 0 until KNOTS) { val i = (xa + (xb - xa) * k / (KNOTS - 1) - .5f) - s.x0; if (i < 0 || i > s.size - 1) continue
                    val n = min(s.size - 2, i.toInt()); r[k] = s.lines[j][n] + (s.lines[j][n + 1] - s.lines[j][n]) * (i - n) - bases[s]!![j] - main[k] }
                // Buiten de balk loopt de hoofdvorm door, aansluitend op het laatste gemeten punt.
                val known = r.indices.filter { !r[it].isNaN() }
                for (k in r.indices) if (r[k].isNaN()) { val a = known.lastOrNull { it < k }; val b = known.firstOrNull { it > k }
                    r[k] = if (a == null && b == null) 0f else if (a == null) r[b!!] else if (b == null) r[a] else r[a] + (r[b] - r[a]) * (k - a) / (b - a) }
                rows += base[j] + .5f; sag += FloatArray(KNOTS) { main[it] + r[it] } } }
        val lean = lean(stems.filter { it[0] in xa..xb }, w, h, used, fit)
        // Hoeveel wijkt een balk van begin tot eind af van een rechte liggende lijn?
        val bend = used.map { s -> val v = (0..12).map { fit.raw(s.x0 + (s.size - 1) * it / 12f, bases[s]!![2]) }; v.max() - v.min() }.sorted()
        val wave = used.filter { it.size > half * 1.2f }.map { s -> val l = s.lines[2]; val v = (0..12).map { val c = (s.size - 1) * it / 12; var t = 0f; for (d in -40..40) t += l[(c + d).coerceIn(0, l.size - 1)]; t / 81 }; v.max() - v.min() }.maxOrNull() ?: 0f
        val still = bend[(bend.size - 1) * 4 / 5] < 1.3f && bend.last() < 2.2f && wave < 2.5f && (few || abs(lean[0]) < .006f)
        return Warp.Zone(xa, xb, rows.toFloatArray(), sag.toTypedArray(), lean[0], lean[1], lean[2]) to still
    }

    private fun off(s: ScanFix.Staff, f: Fit): Float { var m = 0.0; var n = 0; val r = DoubleArray((s.size + 15) / 16) { val i = it * 16; (s.lines[2][i] - f.raw((s.x0 + i).toFloat(), s.lines[2][i])).also { v -> m += v; n++ } }
        m /= n; var q = 0.0; for (v in r) q += (v - m) * (v - m); return kotlin.math.sqrt(q / n).toFloat() }

    /** Kleinste kwadraten: x tot de macht [px], waarvan de sterkte met de hoogte mag verlopen ([py] termen). */
    private fun fit(staves: List<ScanFix.Staff>, xc: Float, yc: Float, sx: Float, sy: Float, px: Int, py: Int): Fit {
        val n = px * py; val m = Array(n) { DoubleArray(n + 1) }; val t = DoubleArray(n)
        for (s in staves) { val pts = (0 until s.size step 16).toList(); val rows = pts.map { i -> val a = ((s.x0 + i - xc) / sx).toDouble(); val b = ((s.lines[2][i] - yc) / sy).toDouble()
                DoubleArray(n + 1) { q -> if (q == n) s.lines[2][i].toDouble() else { var v = 1.0; repeat(q % px + 1) { v *= a }; repeat(q / px) { v *= b }; v } } }
            val mean = DoubleArray(n + 1) { q -> rows.sumOf { it[q] } / rows.size }
            for (r in rows) { for (q in 0 until n) t[q] = r[q] - mean[q]; for (i in 0 until n) { for (j in 0 until n) m[i][j] += t[i] * t[j]; m[i][n] += t[i] * (r[n] - mean[n]) } } }
        // Een lichte rem op de hogere machten, zodat weinig balken geen wilde bochten geven.
        val all = staves.sumOf { it.size / 16.0 }; for (i in 0 until n) m[i][i] += all * (if (i == 0) 1e-7 else if (i / px == 0) 1e-4 else 1e-3)
        return Fit(xc, yc, sx, sy, solve(m, n), px)
    }

    private fun solve(m: Array<DoubleArray>, n: Int): DoubleArray {
        for (i in 0 until n) { val p = (i until n).maxBy { abs(m[it][i]) }; val r = m[p]; m[p] = m[i]; m[i] = r; if (abs(r[i]) < 1e-12) continue
            for (q in 0 until n) if (q != i) { val f = m[q][i] / r[i]; if (f != 0.0) for (c in i..n) m[q][c] -= f * r[c] } }
        return DoubleArray(n) { if (abs(m[it][it]) < 1e-12) 0.0 else m[it][n] / m[it][it] }
    }

    /**
     * Hoe schuin staat alles wat rechtop hoort? Scanners trekken een blad vaak scheef zonder het te draaien, dus haaks op de balken klopt niet altijd.
     * Gemeten aan het begin van de balken (die staan onder elkaar) en aan de stokken en maatstrepen; anders haaks.
     */
    private fun lean(stems: List<FloatArray>, w: Int, h: Int, staves: List<ScanFix.Staff>, fit: Fit): FloatArray {
        var len = 0f; var turn = 0f; for (s in staves) { val y = s.lines[2].average().toFloat(); turn += (fit.raw(s.x1.toFloat(), y) - fit.raw(s.x0.toFloat(), y)).toFloat(); len += s.size }
        val square = -turn / len; val edge = edge(staves, h)
        var mid = edge ?: square; var sum = 0f; var n = 0
        for (round in 0 until 4) { sum = 0f; n = 0; var t = 0f; for (s in stems) if (abs(s[2] - mid) < .05f) { t += s[2] * s[3]; sum += s[3]; n++ }; if (n == 0) break; mid = t / sum }
        val a = when { edge == null -> if (n >= 30) mid else square; n >= 60 && abs(edge - mid) > .005f -> mid; n < 15 || abs(edge - mid) > .012f -> edge
            else -> { val q = min(1f, n / 100f); (edge * 2 + mid * q) / (2 + q) } }
        if (abs(a - square) > .05f) return floatArrayOf(square, 0f, 0f)
        if (n < 60) return floatArrayOf(a, 0f, 0f)
        // Loopt de schuinte zelf ook weg (foto van opzij)? Alleen meenemen als dat duidelijk boven de ruis uitkomt.
        val m = Array(2) { DoubleArray(3) }; var noise = 0.0; var all = 0.0
        for (s in stems) { val e = (s[2] - mid).toDouble(); if (abs(e) >= .05) continue; val x = s[0] / w - .5; val y = s[1] / h - .5; val q = s[3].toDouble(); all += q; noise += q * e * e
            m[0][0] += q * x * x; m[0][1] += q * x * y; m[1][0] += q * x * y; m[1][1] += q * y * y; m[0][2] += q * x * e; m[1][2] += q * y * e }
        val sure = kotlin.math.sqrt(noise / all) * 4 / kotlin.math.sqrt(n * .08); m[0][0] += all * 2e-3; m[1][1] += all * 2e-3; val p = solve(m, 2)
        return floatArrayOf(a, if (abs(p[0]) > sure) p[0].toFloat() else 0f, if (abs(p[1]) > sure) p[1].toFloat() else 0f)
    }

    /** De schuine lijn door het begin van de balken; inspringende balken doen niet mee. */
    private fun edge(staves: List<ScanFix.Staff>, h: Int): Float? {
        val near = staves[0].gap * .3f; val p = staves.filter { it.x0 > 3 }.map { s -> floatArrayOf(s.lines[2][0], s.x0.toFloat()) }; var best = emptyList<FloatArray>(); var off = 0f
        for (a in p) for (b in p) if (b[0] - a[0] > h * .25f) { val k = (b[1] - a[1]) / (b[0] - a[0]); if (abs(k) > .06f) continue
            val on = p.filter { abs(it[1] - a[1] - k * (it[0] - a[0])) < near }; val o = on.sumOf { abs(it[1] - a[1] - k * (it[0] - a[0])).toDouble() }.toFloat() / on.size
            if (on.size > best.size || on.size == best.size && o < off) { best = on; off = o } }
        if (best.size < 4 || best.size < staves.size * .6f) return null
        val my = best.map { it[0] }.average(); val mx = best.map { it[1] }.average(); if (best.maxOf { it[0] } - best.minOf { it[0] } < h * .35f) return null
        return (best.sumOf { (it[0] - my) * (it[1] - mx) } / best.sumOf { (it[0] - my) * (it[0] - my) }).toFloat()
    }

    /** Geen vouwen, geen sterke vervorming: anders liever niets doen. */
    private fun safe(a: Warp): Boolean {
        for (z in a.zones) { if (abs(z.a) + abs(z.b) / 2 + abs(z.c) / 2 > .12f) return false
            for (r in z.rows.indices) for (k in 0 until z.knots) {
                if (k > 0 && abs(z.sag[r][k] - z.sag[r][k - 1]) > .12f * (z.xb - z.xa) / (z.knots - 1)) return false
                if (r > 0) { val d = z.rows[r] - z.rows[r - 1]; if (d <= .5f || abs(z.sag[r][k] - z.sag[r - 1][k]) > .3f * d) return false } } }
        if (a.zones.size == 2) { val d = a.cut1 - a.cut0; for (n in 0..8) { val v = a.h * n / 8.0; val x = (a.cut0 + a.cut1) / 2.0
            if (abs(a.zones[0].lean(x, v, a.w, a.h) - a.zones[1].lean(x, v, a.w, a.h)) * 1.5 > .7 * d) return false } }
        return true
    }
}

private const val DARK = 40

/** Alle inkt als liggende streepjes, per rij van links naar rechts. */
private class Runs(v: ByteArray, val w: Int, val h: Int) {
    var y = IntArray(1 shl 16); var a = IntArray(1 shl 16); var b = IntArray(1 shl 16); var n = 0; val row = IntArray(h + 1)
    init { for (r in 0 until h) { row[r] = n; val o = r * w; var x = 0
            while (x < w) { if (v[o + x].toInt() and 255 < DARK) { x++; continue }; val s = x; while (x < w && v[o + x].toInt() and 255 >= DARK) x++
                if (n == y.size) { y = y.copyOf(n * 2); a = a.copyOf(n * 2); b = b.copyOf(n * 2) }; y[n] = r; a[n] = s; b[n++] = x - 1 } }
        row[h] = n }
}

/** Dunne staande streepjes in de buurt van de balken: x, y, schuinte (dx/dy) en gewicht. */
private object Stems {
    fun find(r: Runs, h: Int, staves: List<ScanFix.Staff>): List<FloatArray> {
        val out = ArrayList<FloatArray>(); val g = staves[0].gap; val thin = max(4f, g * .5f); val jump = (g * .4f).toInt() + 1; val zone = BooleanArray(h)
        for (s in staves) for (y in max(0, (s.top - 4 * g).toInt())..min(h - 1, (s.bottom + 4 * g).toInt())) zone[y] = true
        // Volg elk smal streepje naar de rij eronder, zolang het recht door blijft lopen.
        val sum = DoubleArray(5); var used = BooleanArray(r.n)
        for (i in 0 until r.n) { if (used[i] || !zone[r.y[i]] || r.b[i] - r.a[i] + 1 > thin) continue
            sum.fill(0.0); var c = i; val y0 = r.y[i]; var x = 0.0
            while (true) { used[c] = true; x = (r.a[c] + r.b[c]) / 2.0; val y = (r.y[c] - y0).toDouble(); sum[0] += 1.0; sum[1] += y; sum[2] += x; sum[3] += y * y; sum[4] += x * y
                // Over een kruisende balklijn mag hij heen springen.
                var next = -1; var d = 1; while (next < 0 && d <= jump && r.y[c] + d < h) { val m = r.y[c] + d++; for (q in r.row[m] until r.row[m + 1]) { if (r.a[q] > x + 1.6) break; if (abs((r.a[q] + r.b[q]) / 2.0 - x) < 1.6 && r.b[q] - r.a[q] + 1 <= thin) { next = q; break } } }
                if (next < 0 || used[next]) break; c = next }
            val n = sum[0]; val tall = r.y[c] - y0 + 1; if (tall < 2.4 * g || n < tall * .6) continue
            val d = sum[3] - sum[1] * sum[1] / n; val k = (sum[4] - sum[1] * sum[2] / n) / d; if (abs(k) > .12) continue
            out += floatArrayOf((sum[2] / n).toFloat(), (y0 + tall / 2f), k.toFloat(), min(tall / g, 8f)) }
        return out
    }
}

/** Vuil dat bij het scannen hoort en niet bij de muziek. Werkt op een kopie [v] en onthoudt wat er weg is. Bij twijfel blijft iets staan. */
private class Grime(private val v: ByteArray, private val w: Int, private val h: Int, private val staves: List<ScanFix.Staff>) {
    private val g = staves[0].gap
    private var out = IntArray(3 * 1024); private var n = 0
    /** Hoe ver de marge links en rechts loopt, per rij: tot net voor de balken in de buurt. */
    private val lo = IntArray(h); private val hi = IntArray(h)
    private class Spot(var x0: Int, var y0: Int, var x1: Int, var y1: Int, var area: Int) { val bw get() = x1 - x0 + 1; val bh get() = y1 - y0 + 1 }
    private var letters = emptyList<Spot>()
    /** Er is een duidelijke scanstreep gevonden: dan zijn losse stukjes langs de rand dat ook. */
    private var worn = false
    private class Line(val slant: Float, val at: Float, val rows: Int)

    init {
        val x0 = staves.minOf { it.x0 }; val x1 = staves.maxOf { it.x1 }
        for (y in 0 until h) { var a = Int.MAX_VALUE; var b = -1
            for (s in staves) if (y > s.top - 8 * g && y < s.bottom + 8 * g) { a = min(a, s.x0); b = max(b, s.x1) }
            lo[y] = ((if (b < 0) x0 else a) - .5f * g).toInt(); hi[y] = ((if (b < 0) x1 else b) + .5f * g).toInt() }
    }

    private fun wipe(y: Int, a: Int, b: Int) { if (n + 3 > out.size) out = out.copyOf(n * 2); out[n++] = y; out[n++] = a; out[n++] = b; v.fill(0, y * w + a, y * w + b + 1) }
    private fun dark(x: Int, y: Int) = (v[y * w + x].toInt() and 255) >= DARK

    fun clean(): IntArray {
        border()
        val (_, first) = spots(); letters = first.filter { it.bw >= .5f * g && it.bh >= .5f * g && it.bh < 14 * g && it.bw < 14 * g && (it.bh < 5 * g || it.bw > .25f * it.bh) && (it.bw < 5 * g || it.bh > .25f * it.bw) }
        val left = streaks(false, h, { 0 }, { lo[it] }); val right = streaks(false, h, { hi[it] }, { w - 1 })
        // Een crescendo of een 8va-streep onder de laatste balk lijkt op een kras: liggend alleen in de uiterste rand en ver van de balken.
        val top = max(0, min((h * .06f).toInt(), (staves.minOf { it.top } - 10 * g).toInt())); val end = min(h - 1, max((h * .955f).toInt(), (staves.maxOf { it.bottom } + 10 * g).toInt()))
        streaks(true, w, { 0 }, { top }); streaks(true, w, { end }, { h - 1 })
        crumbs(left, right)
        return out.copyOf(n)
    }

    /** Zwarte scanranden en perforatiegaten: massief donker dat vanaf de paginarand naar binnen loopt. */
    private fun border() {
        val c = max(4, (g / 3).roundToInt()); val gw = w / c; val gh = h / c; val full = BooleanArray(gw * gh)
        val depth = (min(w, h) * .09f / c).toInt()
        fun near(x: Int, y: Int) = x < depth || y < depth || x >= gw - depth || y >= gh - depth
        for (y in 0 until gh) for (x in 0 until gw) { if (!near(x, y)) continue; var m = 0; for (yy in y * c until (y + 1) * c) for (xx in x * c until (x + 1) * c) if (dark(xx, yy)) m++; full[y * gw + x] = m >= c * c * .92f }
        for (s in staves) for (y in max(0, ((s.top - g) / c).toInt())..min(gh - 1, ((s.bottom + g) / c).toInt())) for (x in max(gw / 32, ((s.x0 - 2 * g) / c).toInt())..min(gw - 1 - gw / 32, ((s.x1 + .5f * g) / c).toInt())) full[y * gw + x] = false
        val seen = BooleanArray(gw * gh); val hit = BooleanArray(gw * gh)
        for (s in 0 until gw * gh) { val sx = s % gw; val sy = s / gw; if (seen[s] || !full[s] || !(sx <= 1 || sy <= 1 || sx >= gw - 2 || sy >= gh - 2)) continue
            val q = ArrayList<Int>(); q += s; seen[s] = true; var i = 0
            while (i < q.size) { val x = q[i] % gw; val y = q[i++] / gw; for (dy in -1..1) for (dx in -1..1) { val xx = x + dx; val yy = y + dy; if (xx in 0 until gw && yy in 0 until gh) { val j = yy * gw + xx; if (full[j] && !seen[j]) { seen[j] = true; q += j } } } }
            // Een vette letter die door de paginarand is afgesneden is nergens een hele notenbalkafstand dik.
            // Aan de balken zelf komt alleen een lange zwarte rand; een balk die van het papier loopt, blijft heel.
            val x0 = q.minOf { it % gw } * c; val x1 = q.maxOf { it % gw } * c + c; val y0 = q.minOf { it / gw } * c; val y1 = q.maxOf { it / gw } * c + c
            if (max(x1 - x0, y1 - y0) < 6 * g && staves.any { y1 > it.top - 2 * g && y0 < it.bottom + 2 * g && x1 > it.x0 - 2 * g && x0 < it.x1 + g }) continue
            if (q.any { j -> val x = j % gw; val y = j / gw; x < gw - 2 && y < gh - 2 && (0..8).all { seen[(y + it / 3) * gw + x + it % 3] } }) for (j in q) hit[j] = true }
        if (hit.none { it }) return
        // Een hokje ruimer, want de rand zelf vult zijn laatste hokjes niet.
        for (y in 0 until h) { val gy = min(gh - 1, y / c); var x = 0
            while (x < w) { fun on(p: Int): Boolean { val gx = min(gw - 1, p / c); for (dy in -1..1) for (dx in -1..1) { val yy = gy + dy; val xx = gx + dx; if (yy in 0 until gh && xx in 0 until gw && hit[yy * gw + xx]) return true }; return false }
                if (!dark(x, y)) { x++; continue }; val s = x; while (x < w && dark(x, y) && on(x)) x++; if (x > s) wipe(y, s, x - 1) else x++ } }
        // Rafels die nu los in de buurt liggen.
        val (runs, all) = spots(); val far = (1.5f * g / c).toInt() + 1
        val loose = all.map { s -> s.bw < g && s.bh < g && (max(0, s.y0 / c - far)..min(gh - 1, s.y1 / c + far)).any { y -> (max(0, s.x0 / c - far)..min(gw - 1, s.x1 / c + far)).any { x -> hit[y * gw + x] } } }
        for (i in 0 until runs.n) if (loose[mark[i]]) wipe(runs.y[i], runs.a[i], runs.b[i])
    }

    /**
     * Lange dunne strepen (ook gestippeld) in de marge: een schaduw van de papierrand of een krasje op het glas.
     * [flip]: liggend in plaats van staand. De strook loopt per rij van [from] tot [to]. Geeft de sterkste streep terug.
     */
    private fun streaks(flip: Boolean, len: Int, from: (Int) -> Int, to: (Int) -> Int): Line? {
        val wide = if (flip) h else w; val thin = if (flip) max(3f, .3f * g) else .5f * g
        fun on(p: Int, q: Int) = if (flip) dark(p, q) else dark(q, p)
        // Smalle stukjes per rij, aan elkaar geregen tot draden.
        val p = ArrayList<Int>(); val a = ArrayList<Int>(); val b = ArrayList<Int>(); val id = ArrayList<Int>(); val size = ArrayList<Int>()
        var prev = 0; var here = 0
        for (r in 0 until len) { val old = prev; prev = here; val end = min(wide - 1, to(r)); var q = max(0, from(r)); if (q in 1..end && on(r, q) && on(r, q - 1)) while (q <= end && on(r, q)) q++
            while (q <= end) { if (!on(r, q)) { q++; continue }; val s = q; while (q < wide && on(r, q)) q++
                if (q - s > thin || q - 1 > end) continue
                val up = (old until prev).firstOrNull { a[it] <= q && b[it] >= s - 1 }
                val t = if (up == null) { size += 0; size.size - 1 } else id[up]
                p += r; a += s; b += q - 1; id += t; size[t]++ }
            here = p.size; if (p.size > 400_000) return null }
        val used = BooleanArray(p.size); var best: Line? = null; val lines = ArrayList<Line>(); val bin = max(3f, .45f * g); val nb = (wide * 1.2f / bin).toInt() + 4
        for (round in 0 until 10) {
            var top = 0; var slant = 0f; var spot = 0f; val sum = IntArray(nb)
            for (st in -9..9) { val k = st * .005f; sum.fill(0); val off = if (k > 0) k * len else 0f
                for (i in p.indices) if (!used[i]) { val f = ((a[i] + b[i]) / 2f - k * p[i] + off) / bin; if (f >= 0 && f < nb) sum[f.toInt()]++ }
                for (i in 1 until nb) if (sum[i] + sum[i - 1] > top) { top = sum[i] + sum[i - 1]; slant = k; spot = i * bin - off } }
            if (top < 4 * g) break
            val inBand = IntArray(size.size); for (i in p.indices) if (!used[i] && abs((a[i] + b[i]) / 2f - slant * p[i] - spot) <= bin) inBand[id[i]]++
            val mine = p.indices.filter { !used[it] && inBand[id[it]] >= size[id[it]] * .4f }.sortedBy { p[it] }
            if (mine.isEmpty()) break
            for (i in p.indices) if (!used[i] && inBand[id[i]] > 0 && abs((a[i] + b[i]) / 2f - slant * p[i] - spot) <= bin) used[i] = true
            // Ligt er een zekere streep op deze lijn, dan horen de losse stukjes in het verlengde er ook bij.
            var total = 0; for (pass in 0..1) { var s = 0; var again = false
                while (s < mine.size) { var e = s; var rows = 1; while (e + 1 < mine.size && p[mine[e + 1]] - p[mine[e]] <= 4 * g) { e++; if (p[mine[e]] != p[mine[e - 1]]) rows++ }
                    val r0 = p[mine[s]]; val r1 = p[mine[e]]; val long = r1 - r0 + 1; val q = (s..e).sumOf { (a[mine[it]] + b[mine[it]]) / 2.0 }.toFloat() / (e - s + 1)
                    val sure = lines.any { abs(it.at + it.slant * (r0 + r1) / 2 - q) < 1.5f * g }
                    // Een enkele haal kan met de hand gezet zijn; een kras is veel langer of valt in stukjes uiteen.
                    val least = if (sure) 1.5f else if (breaks(mine, s, e, p, a, b, ::on) >= 4) 8f else 25f
                    if (rows > long * .3f && long > least * g && !music(flip, r0, r1, q, sure) && !frame(flip, r0, r1, slant, spot, wide) && alone(flip, r0, r1, slant, spot, wide)) {
                        for (i in s..e) { val m = mine[i]; used[m] = true; if (flip) for (y in a[m]..b[m]) wipe(y, p[m], p[m]) else wipe(p[m], a[m], b[m]) }
                        total += rows; if (best == null || total > best.rows) best = Line(slant, spot, total); if (total > 40 * g) worn = true; if (long > 25 * g) { lines += Line(slant, spot, rows); worn = true; again = true } }
                    s = e + 1 }
                if (!again) break } }
        return best
    }

    /** In hoeveel losse stukjes valt de streep uiteen? Waar een dwarse lijn kruist is het geen onderbreking. */
    private fun breaks(mine: List<Int>, s: Int, e: Int, p: List<Int>, a: List<Int>, b: List<Int>, on: (Int, Int) -> Boolean): Int {
        var n = 0; for (i in s until e) { val r0 = p[mine[i]]; val r1 = p[mine[i + 1]]; if (r1 - r0 > 1) { val q = (a[mine[i]] + b[mine[i]]) / 2; if ((r0 + 1 until r1).any { !on(it, q) }) n++ } }
        return n
    }

    /** Vlak naast de balken kan het een accolade, haak of maatstreep zijn. Een kras loopt daar voorbij de eerste of laatste balk door. */
    private fun music(flip: Boolean, r0: Int, r1: Int, q: Float, sure: Boolean): Boolean {
        if (flip) return false; val near = staves.filter { q > it.x0 - 4.5f * g && q < it.x1 + g && it.bottom > r0 - 4 * g && it.top < r1 + 4 * g }; if (near.isEmpty()) return false
        return !sure && r0 > staves.minOf { it.top } - 3 * g && r1 < staves.maxOf { it.bottom } + 3 * g
    }

    /** De rand van een tabel of kader: daar komen steeds dwarse lijnen op uit. */
    private fun frame(flip: Boolean, r0: Int, r1: Int, slant: Float, spot: Float, wide: Int): Boolean {
        val d = (if (slant * r0 + spot < wide / 2f) 1 else -1); var n = 0; var on = false
        for (r in r0..r1) { val c = (slant * r + spot).toInt(); val line = (1..6).all { t -> val q = c + (d * t * .5f * g).toInt(); q in 0 until wide && (-1..1).any { z -> r + z in 0 until (if (flip) w else h) && (if (flip) dark(r + z, q) else dark(q, r + z)) } }
            if (line && !on) n++; on = line }
        return n >= if (flip) 1 else 5
    }

    /** Staan er letters of tekens tegenaan, dan is het geen losse streep. */
    private fun alone(flip: Boolean, r0: Int, r1: Int, slant: Float, spot: Float, wide: Int): Boolean {
        // Een regel kleine tekst heeft vlak boven en onder het midden ook inkt, een streep niet.
        if (flip) { var busy = 0; for (r in r0..r1) { val c = slant * r + spot; if ((3..9).any { t -> val o = (t * .1f * g).toInt(); val a = (c - o).toInt(); val b = (c + o).toInt(); (a >= 0 && dark(r, a)) || (b < h && dark(r, b)) }) busy++ }
            if (busy > (r1 - r0) * .12f) return false }
        var sum = 0; val d = 1.5f * g
        for (s in letters) { val a = max(r0, if (flip) s.x0 else s.y0); val b = min(r1, if (flip) s.x1 else s.y1); if (b < a) continue
            val c = slant * (a + b) / 2 + spot; val near = if (flip) s.y0 else s.x0; val far = if (flip) s.y1 else s.x1
            // Een rafelig stuk van de streep zelf telt niet als letter, en wat buiten de papierrand ligt ook niet.
            if (!flip && c < wide * .05f && far < c + .8f * g || !flip && c > wide * .95f && near > c - .8f * g) continue
            if (near > c - .8f * g && far < c + .8f * g && (if (flip) s.bw > 1.3f * s.bh else s.bh > 1.3f * s.bw)) continue
            if (far > c - d && near < c + d) sum += b - a + 1 }
        return sum < (r1 - r0) * .3f
    }

    /** Losse kruimels en randjes tegen de paginarand, zonder letter of teken in de buurt. */
    private fun crumbs(left: Line?, right: Line?) {
        val (runs, all) = spots(); val big = all.filter { max(it.bw, it.bh) >= .55f * g && min(it.bw, it.bh) >= .15f * g }
        fun lonely(s: Spot, d: Float) = big.none { it !== s && it.x1 > s.x0 - d && it.x0 < s.x1 + d && it.y1 > s.y0 - d && it.y0 < s.y1 + d }
        val top = staves.minOf { it.top } - 8 * g; val end = staves.maxOf { it.bottom } + 8 * g
        // Bleek potlood valt in losse stukjes uiteen: staan er meer bij elkaar, dan is het geen stofje.
        fun company(s: Spot, d: Float, f: (Spot) -> Boolean) = all.count { it !== s && it.x1 > s.x0 - d && it.x0 < s.x1 + d && it.y1 > s.y0 - d && it.y0 < s.y1 + d && f(it) }
        fun strip(s: Spot) = min(s.x1 + 1, w - s.x0) < w * .012f || min(s.y1 + 1, h - s.y0) < h * .009f
        val bad = BooleanArray(all.size) { i -> val s = all[i]; val small = max(s.bw, s.bh) < .45f * g; val y = (s.y0 + s.y1) / 2; val x = (s.x0 + s.x1) / 2
            val side = min(s.x1 + 1, w - s.x0); val tall = min(s.y1 + 1, h - s.y0); val edge = min(min(s.x0, s.y0), min(w - 1 - s.x1, h - 1 - s.y1)) <= 1
            val away = s.x1 < lo[y] - g || s.x0 > hi[y] + g || y < top || y > end
            val near = side < w * .04f || tall < h * .03f; val thin = min(s.bw, s.bh) < .4f * g
            // Voorbij de rand van het papier, of op de streep zelf.
            fun past(l: Line?, right: Boolean): Boolean { if (l == null || l.rows < h * .15f) return false; val c = l.spotAt(y); if (min(c, w - c) > w * .05f) return false
                // Een letter die toevallig op de streep staat, heeft buren aan de kant van de muziek.
                if (s.x0 > c - g && s.x1 < c + g) return s.bh < 8 * g && (s.bw < .4f * g || s.bh < .5f * g || big.none { it !== s && it.y1 >= s.y0 && it.y0 <= s.y1 && it.bh > .7f * g && (if (right) it.x1 <= s.x0 && it.x1 > s.x0 - 1.5f * g else it.x0 >= s.x1 && it.x0 < s.x1 + 1.5f * g) })
                return (small || s.bh < .8f * g) && (if (right) s.x0 > c - g else s.x1 < c + g) }
            when { !near && !away -> false
                past(left, false) || past(right, true) -> true
                strip(s) -> lonely(s, 1.6f * g) && company(s, 4 * g) { !strip(it) } == 0
                edge && s.bw < 2 * g && s.bh < 3 * g && s.area > .6f * s.bw * s.bh -> lonely(s, 1.2f * g)
                near && away && worn && (small || thin || side < w * .03f && s.bw < .7f * g && s.bh > 3 * s.bw) -> lonely(s, 2 * g)
                near && away && small -> lonely(s, 3.5f * g) && company(s, 4 * g) { true } < 3
                else -> false } }
        for (i in 0 until runs.n) if (bad[mark[i]]) wipe(runs.y[i], runs.a[i], runs.b[i])
    }
    private fun Line.spotAt(y: Int) = at + slant * y

    /** Bij elke streep uit de laatste [spots] het nummer van de vlek. */
    private var mark = IntArray(0)

    /** Alle samenhangende vlekken. */
    private fun spots(): Pair<Runs, List<Spot>> {
        val r = Runs(v, w, h); val up = IntArray(r.n) { it }
        fun root(i: Int): Int { var a = i; while (up[a] != a) { up[a] = up[up[a]]; a = up[a] }; return a }
        for (y in 1 until h) { var q = r.row[y - 1]; val e = r.row[y]
            for (i in r.row[y] until r.row[y + 1]) { while (q < e && r.b[q] < r.a[i] - 1) q++; var t = q
                while (t < e && r.a[t] <= r.b[i] + 1) { val a = root(i); val b = root(t); if (a != b) up[max(a, b)] = min(a, b); t++ } } }
        val list = ArrayList<Spot>(); mark = IntArray(r.n)
        for (i in 0 until r.n) { val a = root(i)
            if (a == i) { mark[i] = list.size; list += Spot(r.a[i], r.y[i], r.b[i], r.y[i], 0) } else mark[i] = mark[a]
            val s = list[mark[i]]; s.x0 = min(s.x0, r.a[i]); s.x1 = max(s.x1, r.b[i]); s.y1 = r.y[i]; s.area += r.b[i] - r.a[i] + 1 }
        return r to list
    }
}
