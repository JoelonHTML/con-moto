package nl.joelnieuwkoop.bladmuziek.scan

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Zoekt het blad op een foto. Papier is lichter dan wat eromheen ligt: neem de lichte vlek, trek er een vierhoek omheen
 * en controleer langs alle vier de zijden of het binnen echt lichter is dan buiten. Bij twijfel null, dan sleept de speler zelf.
 */
object PageFinder {
    /** Helderheid (0..255) in een rooster. */
    class Grey(val w: Int, val h: Int, val v: FloatArray) {
        operator fun get(x: Int, y: Int) = v[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)]
        fun at(x: Float, y: Float): Float { val x0 = kotlin.math.floor(x).toInt(); val y0 = kotlin.math.floor(y).toInt(); val a = x - x0; val b = y - y0
            return (this[x0, y0] * (1 - a) + this[x0 + 1, y0] * a) * (1 - b) + (this[x0, y0 + 1] * (1 - a) + this[x0 + 1, y0 + 1] * a) * b }
        /** Kleiner door te middelen; notenlijntjes vallen zo weg in het papier. */
        fun small(side: Int): Grey { val s = max(1f, max(w, h) / side.toFloat()); if (s == 1f) return this
            val nw = max(1, (w / s).toInt()); val nh = max(1, (h / s).toInt())
            return Grey(nw, nh, FloatArray(nw * nh) { i -> val x0 = (i % nw * s).toInt(); val y0 = (i / nw * s).toInt(); val x1 = min(w, max(x0 + 1, ((i % nw + 1) * s).toInt())); val y1 = min(h, max(y0 + 1, ((i / nw + 1) * s).toInt()))
                var t = 0f; for (y in y0 until y1) for (x in x0 until x1) t += v[y * w + x]; t / ((x1 - x0) * (y1 - y0)) }) }
        fun soft() = Grey(w, h, FloatArray(w * h) { i -> val x = i % w; val y = i / w; var t = 0f; for (dy in -1..1) for (dx in -1..1) t += this[x + dx, y + dy]; t / 9 })
        companion object { fun of(px: IntArray, w: Int, h: Int) = Grey(w, h, FloatArray(w * h) { val c = px[it]; ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) / 256f }) }
    }

    fun find(photo: Grey): Quad? {
        val fine = photo.small(960); val g = fine.small(240).soft()
        val best = candidates(g).map { it to score(g, it) }.filter { it.second > 0f }.maxByOrNull { it.second }?.first ?: return null
        // De tweede ronde kijkt op een scherper beeld, vlak langs de gevonden randen.
        val q = refine(fine.soft(), refine(g, best, 5f), 7f)
        return q.takeIf { it.convex() && score(g, it) > 0f }
    }

    private fun candidates(g: Grey): List<Quad> {
        val t = otsu(g); val out = ArrayList<Quad>()
        for (d in listOf(0f, -22f, -11f, 11f, 22f, 33f)) for (blob in blobs(g, t + d)) quad(hull(blob))?.let { c -> out += ordered(FloatArray(8) { if (it % 2 == 0) (c[it] + .5f) / g.w else (c[it] + .5f) / g.h }) }
        return out.filter { it.convex() }
    }

    /** De grens die licht en donker het best uit elkaar haalt. */
    private fun otsu(g: Grey): Float {
        val hist = IntArray(256); for (v in g.v) hist[v.toInt().coerceIn(0, 255)]++
        val all = hist.indices.sumOf { it.toDouble() * hist[it] }; var n = 0.0; var s = 0.0; var top = -1.0; var best = 127
        for (i in 0..254) { n += hist[i]; s += i.toDouble() * hist[i]; val m = g.v.size - n; if (n == 0.0 || m == 0.0) continue
            val d = s / n - (all - s) / m; val b = n * m * d * d; if (b > top) { top = b; best = i } }
        return best + .5f
    }

    /** De twee grootste lichte vlekken; van elke rij alleen de buitenste punten, meer is voor de omhullende niet nodig. */
    private fun blobs(g: Grey, t: Float): List<List<FloatArray>> {
        val seen = BooleanArray(g.v.size); val queue = IntArray(g.v.size); val found = ArrayList<Pair<Int, List<FloatArray>>>()
        for (start in g.v.indices) {
            if (seen[start] || g.v[start] <= t) continue
            var a = 0; var b = 0; queue[b++] = start; seen[start] = true; val lo = IntArray(g.h) { Int.MAX_VALUE }; val hi = IntArray(g.h) { -1 }
            while (a < b) { val i = queue[a++]; val x = i % g.w; val y = i / g.w; lo[y] = min(lo[y], x); hi[y] = max(hi[y], x)
                fun go(j: Int) { if (!seen[j] && g.v[j] > t) { seen[j] = true; queue[b++] = j } }
                if (x > 0) go(i - 1); if (x < g.w - 1) go(i + 1); if (y > 0) go(i - g.w); if (y < g.h - 1) go(i + g.w) }
            if (b > g.v.size * .08f) found += b to (0 until g.h).filter { hi[it] >= 0 }.flatMap { listOf(floatArrayOf(lo[it].toFloat(), it.toFloat()), floatArrayOf(hi[it].toFloat(), it.toFloat())) }
        }
        return found.sortedByDescending { it.first }.take(2).map { it.second }
    }

    private fun turn(a: FloatArray, b: FloatArray, c: FloatArray) = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])

    private fun hull(points: List<FloatArray>): List<FloatArray> {
        val s = points.sortedWith(compareBy({ it[0] }, { it[1] })); if (s.size < 3) return s
        fun half(l: List<FloatArray>) = ArrayList<FloatArray>().apply { for (p in l) { while (size >= 2 && turn(this[size - 2], this[size - 1], p) <= 0) removeAt(size - 1); add(p) }; removeAt(size - 1) }
        return half(s) + half(s.reversed())
    }

    /** De grootste vierhoek met hoeken op de omhullende. */
    private fun quad(h: List<FloatArray>): FloatArray? {
        val n = h.size; if (n < 4) return null; var top = 0f; var best: FloatArray? = null
        for (i in 0 until n) for (k in i + 2 until n) {
            var a = 0f; var ja = -1; for (j in i + 1 until k) { val v = abs(turn(h[i], h[k], h[j])); if (v > a) { a = v; ja = j } }
            var b = 0f; var jb = -1; for (j in k + 1 until n + i) { val v = abs(turn(h[i], h[k], h[j % n])); if (v > b) { b = v; jb = j % n } }
            if (ja >= 0 && jb >= 0 && a + b > top) { top = a + b; best = h[i] + h[ja] + h[k] + h[jb] }
        }
        return best
    }

    /** Met de klok mee, linksboven eerst. */
    fun ordered(c: FloatArray): Quad {
        val mx = (0..3).sumOf { c[it * 2].toDouble() }.toFloat() / 4; val my = (0..3).sumOf { c[it * 2 + 1].toDouble() }.toFloat() / 4
        val round = (0..3).sortedBy { atan2(c[it * 2 + 1] - my, c[it * 2] - mx) }; val first = (0..3).minBy { c[round[it] * 2] + c[round[it] * 2 + 1] }
        return Quad(FloatArray(8) { c[round[(first + it / 2) % 4] * 2 + it % 2] })
    }

    /** 0 als het geen blad is, anders hoe overtuigend. Elke zijde moet over het grootste deel van binnen licht naar buiten donker gaan. */
    private fun score(g: Grey, q: Quad): Float {
        if (!q.convex() || q.area < .1f) return 0f
        var real = 0   // zijden waar het verschil echt te zien is
        val sides = (0..3).map { i -> val ax = q.x(i) * g.w; val ay = q.y(i) * g.h; val bx = q.x(i + 1) * g.w; val by = q.y(i + 1) * g.h; val l = hypot(bx - ax, by - ay); val nx = -(by - ay) / l; val ny = (bx - ax) / l
            var ok = 0f; var hard = 0; for (k in 1..40) { val t = .04f + .92f * (k - .5f) / 40; val x = ax + t * (bx - ax); val y = ay + t * (by - ay); val ox = x - nx * 3; val oy = y - ny * 3
                // Loopt het blad van de foto af, dan is er aan die kant niets te vergelijken.
                ok += if (ox < 0 || oy < 0 || ox > g.w - 1 || oy > g.h - 1) .7f else if (g.at(x + nx * 3, y + ny * 3) - g.at(ox, oy) > 10f) { hard++; 1f } else 0f }
            if (hard >= 24) real++; ok / 40 }
        val mean = sides.average().toFloat(); if (real < 3 || sides.min() < .45f || mean < .65f) return 0f
        return mean * (.5f + q.area)
    }

    /** Legt elke zijde opnieuw door de punten waar het licht het hardst omslaat, hooguit [reach] punten opzij, en snijdt de zijden met elkaar. */
    private fun refine(g: Grey, q: Quad, reach: Float): Quad {
        val lines = (0..3).map { i -> val ax = q.x(i) * g.w - .5f; val ay = q.y(i) * g.h - .5f; val bx = q.x(i + 1) * g.w - .5f; val by = q.y(i + 1) * g.h - .5f; val l = hypot(bx - ax, by - ay); val dx = (bx - ax) / l; val dy = (by - ay) / l
            val at = ArrayList<FloatArray>()   // plek langs de zijde, afstand ervandaan
            for (k in 0 until 80) { val t = l * (.05f + .9f * k / 79); val steps = (reach * 2).roundToInt(); var top = 7f; var where = Float.NaN
                val jump = FloatArray(steps * 2 + 1) { s -> val o = (s - steps) / 2f; val x = ax + dx * t - dy * o; val y = ay + dy * t + dx * o
                    if (x < 3 || y < 3 || x > g.w - 4 || y > g.h - 4) 0f else g.at(x - dy * 1.5f, y + dx * 1.5f) - g.at(x + dy * 1.5f, y - dx * 1.5f) }
                for (s in jump.indices) if (jump[s] > top) { top = jump[s]; where = (s - steps) / 2f }
                if (!where.isNaN()) at += floatArrayOf(t, where) }
            var use: List<FloatArray> = at; var m = 0f; var c = 0f
            if (at.size >= 24) for (round in 0..3) {
                val n = use.size; val mt = use.sumOf { it[0].toDouble() } / n; val mo = use.sumOf { it[1].toDouble() } / n; val tt = use.sumOf { (it[0] - mt) * (it[0] - mt) }
                m = if (tt == 0.0) 0f else (use.sumOf { (it[0] - mt) * (it[1] - mo) } / tt).toFloat(); c = (mo - m * mt).toFloat()
                val off = at.map { abs(it[1] - m * it[0] - c) }.sorted(); val limit = max(.8f, off[off.size / 2] * 2.5f); use = at.filter { abs(it[1] - m * it[0] - c) <= limit }; if (use.size < 12) break
            }
            // Punt op de lijn en richting.
            floatArrayOf(ax - dy * c, ay + dx * c, dx - dy * m, dy + dx * m) }
        val p = FloatArray(8)
        for (i in 0..3) { val a = lines[(i + 3) % 4]; val b = lines[i]; val d = a[2] * b[3] - a[3] * b[2]; if (abs(d) < .1f) return q
            val s = ((b[0] - a[0]) * b[3] - (b[1] - a[1]) * b[2]) / d; p[i * 2] = ((a[0] + s * a[2] + .5f) / g.w).coerceIn(0f, 1f); p[i * 2 + 1] = ((a[1] + s * a[3] + .5f) / g.h).coerceIn(0f, 1f) }
        val out = Quad(p); return if (out.convex() && (0..7).all { abs(p[it] - q.p[it]) < .06f }) out else q
    }
}
