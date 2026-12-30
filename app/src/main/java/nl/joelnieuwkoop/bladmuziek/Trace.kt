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
import kotlin.math.sqrt

/**
 * De inkt van een blad als gladde vormen, scherp op elk zoomniveau. Coordinaten zijn pixels van het blad, pixel 0 loopt van 0 tot 1.
 * Een vorm is een stuk inkt met zijn gaten, of een balklijn. Vul elke vorm apart met de regel nonzero; vormen mogen elkaar overlappen.
 */
class Shapes(val w: Int, val h: Int, private val verbs: ByteArray, private val pts: FloatArray, private val verbAt: IntArray, private val ptAt: IntArray,
    /** De eerste zoveel vormen zijn balklijnen; die kunnen zachter getekend worden dan de noten. */ val lines: Int = 0) {
    val size get() = verbAt.size - 1
    /** Per vorm x0, y0, x1, y1. */
    val boxes = FloatArray(size * 4).also { b -> for (s in 0 until size) { var x0 = 1e9f; var y0 = 1e9f; var x1 = -1e9f; var y1 = -1e9f
        for (k in ptAt[s] until ptAt[s + 1] step 2) { x0 = min(x0, pts[k]); x1 = max(x1, pts[k]); y0 = min(y0, pts[k + 1]); y1 = max(y1, pts[k + 1]) }
        b[s * 4] = x0; b[s * 4 + 1] = y0; b[s * 4 + 2] = x1; b[s * 4 + 3] = y1 } }
    val curves get() = verbs.count { it == LINE || it == CUBIC }

    interface Pen { fun move(x: Float, y: Float); fun line(x: Float, y: Float); fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float); fun close() }

    fun touches(s: Int, x0: Float, y0: Float, x1: Float, y1: Float) = boxes[s * 4] <= x1 && boxes[s * 4 + 2] >= x0 && boxes[s * 4 + 1] <= y1 && boxes[s * 4 + 3] >= y0

    fun draw(s: Int, pen: Pen) { var p = ptAt[s]
        for (v in verbAt[s] until verbAt[s + 1]) when (verbs[v]) {
            MOVE -> { pen.move(pts[p], pts[p + 1]); p += 2 }
            LINE -> { pen.line(pts[p], pts[p + 1]); p += 2 }
            CUBIC -> { pen.cubic(pts[p], pts[p + 1], pts[p + 2], pts[p + 3], pts[p + 4], pts[p + 5]); p += 6 }
            else -> pen.close() } }

    /** Compact: vier tekens per byte aan soorten, en punten als verschil met het vorige punt. Lezen geeft exact hetzelfde terug. */
    fun write(o: OutputStream) { val d = DataOutputStream(o)
        fun num(v: Int) { var z = (v shl 1) xor (v shr 31); while (z and 127.inv() != 0) { d.write(z and 127 or 128); z = z ushr 7 }; d.write(z) }
        d.writeInt(MAGIC); d.writeInt(w); d.writeInt(h); d.writeInt(lines); d.writeInt(size); d.writeInt(verbs.size); d.writeInt(pts.size)
        for (s in 0 until size) num(verbAt[s + 1] - verbAt[s])
        for (k in verbs.indices step 4) { var b = 0; for (j in 0..3) if (k + j < verbs.size) b = b or (verbs[k + j].toInt() shl 2 * j); d.write(b) }
        var x = 0; var y = 0
        for (k in pts.indices step 2) { val nx = (pts[k] * UNIT).roundToInt(); val ny = (pts[k + 1] * UNIT).roundToInt(); num(nx - x); num(ny - y); x = nx; y = ny }
        d.flush() }

    companion object {
        internal const val MOVE: Byte = 0; internal const val LINE: Byte = 1; internal const val CUBIC: Byte = 2; internal const val CLOSE: Byte = 3
        /** Alle punten liggen op een raster van 1/64 pixel. */
        internal const val UNIT = 64f
        private const val MAGIC = 0x42564d32
        fun read(i: InputStream): Shapes { val d = DataInputStream(i)
            fun num(): Int { var z = 0; var s = 0; while (true) { val b = d.readUnsignedByte(); z = z or ((b and 127) shl s); if (b < 128) break; s += 7; if (s > 28) throw java.io.IOException("Beschadigd bestand") }; return (z ushr 1) xor -(z and 1) }
            if (d.readInt() != MAGIC) throw java.io.IOException("Geen vormen")
            val w = d.readInt(); val h = d.readInt(); val lines = d.readInt(); val n = d.readInt(); val nv = d.readInt(); val np = d.readInt()
            if (n < 0 || lines !in 0..n || nv < 0 || np < 0 || n > nv || nv > 1 shl 22 || np > 1 shl 24 || np % 2 != 0) throw java.io.IOException("Beschadigd bestand")
            val verbAt = IntArray(n + 1); for (s in 0 until n) { val c = num(); if (c < 1 || c > nv - verbAt[s]) throw java.io.IOException("Beschadigd bestand"); verbAt[s + 1] = verbAt[s] + c }
            val verbs = ByteArray(nv); for (k in 0 until nv step 4) { val b = d.readUnsignedByte(); for (j in 0..3) if (k + j < nv) verbs[k + j] = (b shr 2 * j and 3).toByte() }
            val pts = FloatArray(np); var x = 0; var y = 0; for (k in 0 until np step 2) { x += num(); y += num(); pts[k] = x / UNIT; pts[k + 1] = y / UNIT }
            val ptAt = IntArray(n + 1); var p = 0
            if (verbAt[n] != nv) throw java.io.IOException("Beschadigd bestand")
            for (s in 0 until n) { for (v in verbAt[s] until verbAt[s + 1]) p += when (verbs[v]) { CUBIC -> 6; CLOSE -> 0; else -> 2 }; ptAt[s + 1] = p }
            if (p != np) throw java.io.IOException("Beschadigd bestand")
            return Shapes(w, h, verbs, pts, verbAt, ptAt, lines) }
    }

    /** Bouwt vormen op. */
    internal class Builder(private val w: Int, private val h: Int) : Pen {
        private var v = ByteArray(1 shl 14); private var nv = 0; private var p = FloatArray(1 shl 16); private var np = 0; private var va = IntArray(1024); private var pa = IntArray(1024); private var n = 0; private var lines = 0
        /** Alles tot hier zijn balklijnen. */
        fun lined() { lines = n }
        private fun verb(k: Byte) { if (nv == v.size) v = v.copyOf(nv * 2); v[nv++] = k }
        private fun pt(x: Float, y: Float) { if (np + 2 > p.size) p = p.copyOf(np * 2); p[np++] = (x * UNIT).roundToInt() / UNIT; p[np++] = (y * UNIT).roundToInt() / UNIT }
        override fun move(x: Float, y: Float) { verb(MOVE); pt(x, y) }
        override fun line(x: Float, y: Float) { verb(LINE); pt(x, y) }
        override fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) { verb(CUBIC); pt(x1, y1); pt(x2, y2); pt(x, y) }
        override fun close() { verb(CLOSE) }
        fun end() { if (nv == va[n]) return; if (n + 2 > va.size) { va = va.copyOf(n * 2 + 2); pa = pa.copyOf(n * 2 + 2) }; n++; va[n] = nv; pa[n] = np }
        fun build() = Shapes(w, h, v.copyOf(nv), p.copyOf(np), va.copyOf(n + 1), pa.copyOf(n + 1), lines)
    }
}

/** Maakt van inktniveau (0 = papier, 255 = inkt) gladde omtrekken: rechte randen echt recht, bogen vloeiend, hoeken scherp. */
object Trace {
    private const val HALF = 127.5f

    /** Met [staves] (in de coordinaten van [level]) wordt elke balklijn een strakke strook en worden de tekens los van de lijnen getekend. */
    fun shapes(level: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff> = emptyList()): Shapes {
        val out = Shapes.Builder(w, h); if (w < 1 || h < 1) return out.build()
        val v = prepare(level, w, h, staves, out)
        val c = Contours(v, w, h); c.find()
        val fit = Fitter(out); val inner = c.nest()
        for (k in 0 until c.count) if (c.area[k] > 0) { fit.outline(c, k); var g = inner.first[k]; while (g >= 0) { fit.outline(c, g); g = inner.next[g] }; out.end() }
        return out.build()
    }

    /** Zet de balklijnen als stroken in [out] en geeft het inktniveau van al het andere. */
    internal fun prepare(level: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>, out: Shapes.Builder): ByteArray { val v = level.copyOf(); val fit = Fitter(out)
        for (s in staves) for (l in s.lines) if (inked(level, w, h, s.x0, l)) { ribbon(out, fit, s.x0, l, s.thick); lift(v, w, h, s.x0, l, s.thick, s.gap) }
        out.lined(); faint(v, w, h); return v }

    /** Alleen een lijn die er in het beeld ook echt staat mag een strook worden. */
    private fun inked(v: ByteArray, w: Int, h: Int, x0: Int, l: FloatArray): Boolean { var hit = 0; var all = 0
        for (k in l.indices step 3) { val x = x0 + k; val y = l[k].roundToInt(); if (x !in 0 until w) return false; all++
            for (q in -1..1) if (y + q in 0 until h && (v[(y + q) * w + x].toInt() and 255) >= 110) { hit++; break } }
        return all > 3 && hit >= all * .93f }

    /**
     * De kale stukken balklijn van een blad dat zijn eigen tekening houdt: overal waar boven en onder de lijn niets staat. Wit daaroverheen maakt
     * de lijn zachter zonder een noot te raken. De stroken zijn iets ruimer dan de lijn, zodat ook zijn grijze randje meegaat.
     */
    fun bare(level: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>): Shapes { val out = Shapes.Builder(w, h)
        for (s in staves) for (l in s.lines) if (inked(level, w, h, s.x0, l)) { val n = l.size
            /** Van waar tot waar er niets naast de lijn staat, als de strook aan elke kant [more] uitsteekt. */
            fun free(more: Float): List<FloatArray> { val half = s.thick / 2 + more; val r = ArrayList<FloatArray>()
                fun beside(k: Int): Int { val x = s.x0 + k; if (x !in 0 until w) return 255; val c = l[k] + .5f; var m = 0
                    // De rij waar de rand van de strook in valt, of een verder als de lijn daar zelf nog in ligt.
                    val a = min(floor(c - half).toInt(), floor(c - s.thick / 2 - .1f).toInt() - 1); val b = max(floor(c + half).toInt(), floor(c + s.thick / 2 + .1f).toInt() + 1)
                    for (y in intArrayOf(a, b)) if (y in 0 until h) m = max(m, level[y * w + x].toInt() and 255); return m }
                var k = 0
                while (k < n) { if (beside(k) > 40) { k++; continue }; var j = k; while (j < n && beside(j) <= 40) j++
                    // Tot halverwege een punt door, want een stok bedekt van zijn laatste kolom maar een deel.
                    val a = if (k == 0) 0f else k + .3f - (1 - beside(k - 1) / 255f); val b = if (j == n) n.toFloat() else j - .3f + (1 - beside(j) / 255f)
                    if (b - a >= 1f) r += floatArrayOf(a, b); k = j }
                return r }
            // Smal laat het minst over naast een noot die tegen de lijn ligt. Is de druk vager dan gemeten, dan heeft de lijn meer ruimte nodig.
            var more = .8f; var parts = free(more); fun List<FloatArray>.long() = sumOf { (it[1] - it[0]).toDouble() }
            for (m in floatArrayOf(1.4f, 2.1f)) { val p = free(m); if (p.long() > parts.long() * 1.1 + 8) { more = m; parts = p } }
            val half = s.thick / 2 + more; fun y(i: Float) = l[i.toInt().coerceIn(0, n - 1)] + .5f
            for ((a, b) in parts) { val knots = listOf(a) + (a.toInt() / 24 + 1..b.toInt() / 24).map { it * 24f }.filter { it > a && it < b } + b
                out.move(s.x0 + a, y(a) - half); for (i in knots.drop(1)) out.line(s.x0 + i, y(i) - half)
                for (i in knots.reversed()) out.line(s.x0 + i, y(i) + half); out.close(); out.end() } }
        out.lined(); return out.build() }

    /** Een balklijn: recht als dat kan, anders een flauwe boog. */
    private fun ribbon(out: Shapes.Builder, fit: Fitter, x0: Int, l: FloatArray, thick: Float) {
        val n = l.size; val t = thick / 2; val c = fit.gentle(x0, l)
        out.move(c[0], c[1] - t)
        for (k in 2 until c.size step 6) if (c.size == 8 && fit.flat(c)) out.line(c[6], c[7] - t) else out.cubic(c[k], c[k + 1] - t, c[k + 2], c[k + 3] - t, c[k + 4], c[k + 5] - t)
        val z = c.size; out.line(c[z - 2], c[z - 1] + t)
        for (k in z - 2 downTo 6 step 6) if (c.size == 8 && fit.flat(c)) out.line(c[0], c[1] + t) else out.cubic(c[k - 2], c[k - 1] + t, c[k - 4], c[k - 3] + t, c[k - 6], c[k - 5] + t)
        out.close(); out.end()
    }

    /** Haalt een balklijn uit het beeld. Wat er dwars doorheen loopt blijft heel; wat er tegenaan ligt loopt door tot het hart van de lijn. */
    private fun lift(v: ByteArray, w: Int, h: Int, x0: Int, l: FloatArray, thick: Float, gap: Float) {
        val n = l.size; val up = IntArray(n); val dn = IntArray(n); val tall = gap * .75f
        // up en dn zijn de eerste rijen naast de lijn; een rij waar de lijn maar net in valt telt als ernaast.
        for (k in 0 until n) { val x = x0 + k; val a = l[k] + .5f - thick / 2; val b = a + thick; up[k] = if (a - kotlin.math.floor(a) > .65f) a.toInt() else a.toInt() - 1; dn[k] = if (b - kotlin.math.floor(b) < .35f) b.toInt() else b.toInt() + 1
            if (x !in 0 until w) continue
            val pa = (up[k] + 1 - a).coerceIn(0f, 1f) * 255 + 14; val pb = (b - dn[k]).coerceIn(0f, 1f) * 255 + 14
            if (up[k] in 0 until h && (v[up[k] * w + x].toInt() and 255) <= pa) v[up[k] * w + x] = 0; if (dn[k] in 0 until h && (v[dn[k] * w + x].toInt() and 255) <= pb) v[dn[k] * w + x] = 0 }
        // Het grijze randje van de lijn zelf gaat van alles af wat ernaast ligt, anders krijgen koppen en stokken daar een uitsteeksel.
        val fringe = IntArray(n)
        for (i in 0..1) { val side = i * 2 - 1; val edge = if (i == 0) up else dn; fun edgeAt(k: Int, d: Int): Int { val x = x0 + k; val y = edge[k] + d * side; return if (x in 0 until w && y in 0 until h) v[y * w + x].toInt() and 255 else 0 }
            fun flat(k: Int) = k in 1 until n - 1 && edgeAt(k, 0).let { it < 200 && abs(it - edgeAt(k - 1, 0)) < 13 && abs(it - edgeAt(k + 1, 0)) < 13 } && edgeAt(k, 1) < 25
            var last = 0; for (k in 0 until n) { if (flat(k)) last = edgeAt(k, 0); fringe[k] = last }
            last = 0; for (k in n - 1 downTo 0) { if (flat(k)) last = edgeAt(k, 0); fringe[k] = min(fringe[k], last) }
            for (k in 0 until n) { val g = fringe[k]; val c = edgeAt(k, 0); if (g > 0 && c > 0) v[edge[k] * w + x0 + k] = (if (c <= g + 14) 0 else 255 * (c - g) / (255 - g)).toByte() } }
        // Hoe ver steekt de inkt per kolom aan beide kanten buiten de lijn?
        val high = Array(2) { FloatArray(n) }; val dots = Array(2) { BooleanArray(n) }; val rough = FloatArray(n * 2); var nr = 0
        for (i in 0..1) { val side = i * 2 - 1; val edge = if (i == 0) up else dn; val e = high[i]
            for (k in 0 until n) { val x = x0 + k; if (x !in 0 until w) continue; val base = l[k] + .5f + side * thick / 2; var y = edge[k]
                while (y in 0 until h && v[y * w + x] < 0 && abs(y + .5f - base) < tall + 1) y += side
                if (y == edge[k]) continue
                val p = v[(y - side) * w + x].toInt() and 255; val q = if (y in 0 until h) v[y * w + x].toInt() and 255 else 0
                e[k] = if (q >= 128) tall + 1 else max(.05f, side * (y - side + .5f - base) + (p - HALF) / (p - q)); if (e[k] < gap * .2f) rough[nr++] = e[k] } }
        // Rafels van de oude lijn: alleen wat er nauwelijks buiten steekt gaat weg, dus een boogje of een open noot tegen de lijn blijft.
        var small = max(.9f, gap * .08f); if (nr > n / 12) { java.util.Arrays.sort(rough, 0, nr); small = max(small, min(rough[nr / 2] + .5f, gap * .14f)) }
        for (i in 0..1) { val side = i * 2 - 1; val edge = if (i == 0) up else dn; val e = high[i]; val other = high[1 - i]
            // Wat na een paar rijen nog even donker is hoort niet bij de lijn maar bij een stok ernaast; dat blijft.
            fun clear(k: Int) { val x = x0 + k; if (x !in 0 until w) return; var y = edge[k]; var old = 255; var rest = 0; e[k] = 0f
                while (y in 0 until h) { val c = v[y * w + x].toInt() and 255; if (c == 0 || c > old) break; if (side * (y - edge[k]) >= gap * .3f) { rest = c; break }; old = c; y += side }
                while (y != edge[k]) { y -= side; if ((v[y * w + x].toInt() and 255) > rest) v[y * w + x] = rest.toByte() } }
            // Een ronde notenkop op de lijn loopt in een of twee kolommen op; dat hoort bij de kop.
            // Een uitloper die netjes naar de lijn toe afloopt is een boog; een uitloper die blijft hangen is rafel.
            fun tail(from: Int, dir: Int, j: Int) { var t = 0; while (from + dir * t != j && e[from + dir * t] <= small) t++
                if (t == 0 || from + dir * t == j) return; val body = e[from + dir * t]
                if (body < gap * .4f && t < 3 && from + dir * (t + 1) != j && e[from + dir * (t + 1)] < gap * .5f) return
                if (body < tall && t >= 3 && (0 until t).all { abs(e[from + dir * it] - body * (it + .5f) / (t + .5f)) < .42f }) return
                for (q in 0 until t) clear(from + dir * q) }
            var k = 0
            while (k < n) { if (e[k] == 0f) { clear(k); k++; continue }; var j = k; var top = 0f; while (j < n && e[j] > 0f) { top = max(top, e[j]); j++ }
                if (top <= (if (j - k < gap * 1.3f) max(small, gap * .13f) else max(small, max(1.5f, gap * .11f)))) for (q in k until j) clear(q)
                else { tail(k, 1, j); tail(j - 1, -1, k - 1)
                    // Lang laag stuk tussen twee tekens: ook rafel. Een kort stuk hoort bij een boog of open noot.
                    var q = k; while (q < j) { if (e[q] > small || e[q] == 0f) { q++; continue }; var z = q; while (z < j && e[z] > 0f && e[z] <= small) z++; if (z - q > gap) for (c in q until z) clear(c); q = z }
                    // Een punt wordt breder zodra je van de lijn af gaat; een boog of kop die doorloopt niet.
                    if (j - k < gap * .6f && top > gap * .25f && top < gap * .7f) { val y = edge[k] + side * max(1, (top * .45f).toInt()); var a = x0 + (k + j) / 2; var b = a; fun ink(x: Int) = x in 0 until w && y in 0 until h && v[y * w + x] < 0
                        if (ink(a)) { while (ink(a - 1)) a--; while (ink(b + 1)) b++; if (a < x0 + k && b >= x0 + j && b - a + 1 < gap * .75f) for (c in k until j) dots[i][c] = true } } }
                k = j }
            // Naast een stok of maatstreep die recht door de lijn gaat: het dichtgelopen hoekje.
            k = 0; while (k < n) { if (e[k] < tall) { k++; continue }; var j = k; while (j < n && e[j] >= tall) j++
                var a = -1; var b = -1; for (q in max(0, k - 2)..min(n - 1, j + 1)) if (other[q] >= tall) { if (a < 0) a = q; b = q + 1 }
                if (j - k <= gap * .35f && a >= 0 && abs(a - k) <= 1 && abs(b - j) <= 1 && (a == 0 || other[a - 1] < tall) && (b == n || other[b] < tall))
                    for (dir in intArrayOf(-1, 1)) { val s = if (dir < 0) k - 1 else j; var c = 0; while (s + dir * c in 0 until n && e[s + dir * c] > small && c < 4) c++
                        if (c in 1..2 && (0 until c).all { e[s + dir * it] < gap * .16f }) for (q in 0 until c) clear(s + dir * q) }
                k = j } }
        for (k in 0 until n) { val x = x0 + k; if (x !in 0 until w) continue; val a = if (up[k] in 0 until h) v[up[k] * w + x].toInt() and 255 else 0; val b = if (dn[k] in 0 until h) v[dn[k] * w + x].toInt() and 255 else 0; val span = dn[k] - up[k]
            // Twee punten aan weerszijden (herhaling) blijven twee punten.
            val apart = dots[0][k] && dots[1][k]
            for (y in max(0, up[k] + 1)..min(h - 1, dn[k] - 1)) { val f = (y - up[k]).toFloat() / span; v[y * w + x] = (if (apart) max(a * (1 - 2 * f), b * (2 * f - 1)) else a * (1 - f) + b * f).roundToInt().coerceIn(0, 255).toByte() } }
        weave(v, w, h, x0, gap, up, dn, dots)
    }

    /** Een stukje inkt op een rij naast de lijn, met hoeveel elk eind per rij naar de lijn toe opschuift. */
    private class Bit(val l: Float, val r: Float) { var sl = 0f; var sr = 0f; var known = false; var through = false
        /** Buigt hij naar de lijn toe steeds verder om, zoals de top van een boog? */ var bends = false
        val mid get() = (l + r) / 2; val lean get() = (sl + sr) / 2 }

    /**
     * Binnen de lijn is niet te zien wat er van de noten liep; dat valt pas op als de lijn zachter wordt dan de noten. Een haal die schuin door de
     * lijn gaat (een open kop, een boog) wordt hier doorgetrokken, en een boogje waarvan de top in de lijn ligt wordt dichtgemaakt.
     */
    private fun weave(v: ByteArray, w: Int, h: Int, x0: Int, gap: Float, up: IntArray, dn: IntArray, dots: Array<BooleanArray>) { val n = up.size
        fun row(i: Int, d: Int): List<Bit> { val e = if (i == 0) up else dn; val out = ArrayList<Bit>(); fun at(k: Int): Int { if (k !in 0 until n) return 0; val x = x0 + k; val y = e[k] + if (i == 0) -d else d; return if (x in 0 until w && y in 0 until h) v[y * w + x].toInt() and 255 else 0 }
            var k = 0; while (k < n) { if (at(k) < 128) { k++; continue }; var j = k; while (at(j) >= 128) j++
                fun part(o: Int, i: Int) = ((i - HALF) / (i - o).coerceAtLeast(1)).coerceIn(0f, 1f)
                out += Bit(k + .5f - part(at(k - 1), at(k)), j - .5f + part(at(j), at(j - 1))); k = j }
            return out }
        fun next(l: List<Bit>, b: Bit) = l.filter { it.l <= b.r + 3 && it.r >= b.l - 3 }.singleOrNull()
        val bits = Array(2) { i -> val near = row(i, 0); val far = row(i, 2); val on = row(i, 4); var f = 0
            for (b in near) { while (f < far.size && far[f].r < b.l - 3) f++; val o = far.getOrNull(f)?.takeIf { it.l <= b.r + 3 } ?: continue; if (far.getOrNull(f + 1)?.let { it.l <= b.r + 3 } == true) continue
                b.sl = (b.l - o.l) / 2; b.sr = (b.r - o.r) / 2; b.known = true
                next(on.subList(max(0, on.binarySearchBy(b.l - 40) { it.r }.let { if (it < 0) -it - 1 else it }), on.size).takeWhile { it.l < b.r + 40 }, o)?.let { e -> b.bends = abs(b.lean) > abs((o.mid - e.mid) / 2) * 1.3f + .1f } }
            near }
        /** Een open kop of de buik van een mol: het papier ertussen wordt aan de andere kant ook weer smaller. Tussen een maatstreep en een noot is dat juist andersom. */
        fun hollow(i: Int, c: Float): Boolean { val e = if (i == 0) up else dn; val m = c.toInt(); if (m !in 0 until n) return false; val far = (gap * 1.6f).toInt()
            fun ink(k: Int, d: Int): Boolean { val x = x0 + k; val y = e[m] + if (i == 0) -d else d; return x in 0 until w && y in 0 until h && v[y * w + x] < 0 }
            fun wide(f: Float): Int { val d = (gap * f).roundToInt(); if (ink(m, d)) return 0; var a = 0; while (a < far && !ink(m - a, d)) a++; var b = 0; while (b < far && !ink(m + b, d)) b++; return a + b }
            val belly = maxOf(wide(.3f), wide(.45f)); return belly in (gap * .3f).toInt()..(gap * 1.7f).toInt() && wide(.8f) < belly * .8f }
        /** Vult op kolom k en op deel f van boven naar beneden tussen links en rechts. */
        fun fill(from: Float, to: Float, l: (Float) -> Float, r: (Float) -> Float) { val a = min(l(from), l(to)); val b = max(r(from), r(to))
            for (k in max(0, a.toInt() - 1)..min(n - 1, b.toInt() + 1)) { val x = x0 + k; if (x !in 0 until w) continue; val span = (dn[k] - up[k]).toFloat()
                for (y in max(0, up[k] + 1)..min(h - 1, dn[k] - 1)) { val f = (y - up[k]) / span; if (f < from || f > to) continue
                    val c = ((min(k + 1f, r(f)) - max(k.toFloat(), l(f))) * 255).roundToInt().coerceIn(0, 255); if (c > (v[y * w + x].toInt() and 255)) v[y * w + x] = c.toByte() } } }
        var q = 0
        for (a in bits[0]) { while (q < bits[1].size && bits[1][q].r < a.l - gap * 2.5f) q++
            var z = q; while (z < bits[1].size && bits[1][z].l <= a.r + gap * 2.5f) { val b = bits[1][z++]; val m = a.mid.toInt().coerceIn(0, n - 1); if (dots[0][m] && dots[1][m]) continue
                val over = min(a.r, b.r) - max(a.l, b.l); val thin = min(a.r - a.l, b.r - b.l)
                if (over >= thin * .8f) { a.through = true; b.through = true; continue }
                val span = dn[m] - up[m]; val far = abs(a.mid - b.mid); if (!a.known && !b.known) continue
                var bad = 0f; var c = 0; if (a.known) { bad += abs(a.mid + a.lean * span - b.mid); c++ }; if (b.known) { bad += abs(b.mid + b.lean * span - a.mid); c++ }
                if (bad / c > max(1.5f, far * .45f)) continue
                a.through = true; b.through = true; fill(0f, 1f, { f -> a.l + (b.l - a.l) * f }, { f -> a.r + (b.r - a.r) * f }) } }
        for (i in 0..1) for (q in 0 until bits[i].size - 1) { val p = bits[i][q]; val o = bits[i][q + 1]; if (!p.known || !o.known || p.through && o.through) continue
            // De binnenkanten moeten naar elkaar toe lopen.
            val open = o.l - p.r; val a = p.sr; val b = -o.sl; val close = a + b; if (open > gap * 4 || close < .3f || a < -.15f || b < -.15f) continue
            if (open <= gap * 1.3f) { if (!hollow(i, (p.r + o.l) / 2)) continue
                // De poten van een kruisje lopen van elkaar af; twee kruisjes naast elkaar vormen geen boog.
                val x = bits[i].getOrNull(q - 1); val z = bits[i].getOrNull(q + 2)
                if (x != null && x.known && p.l - x.r < gap && x.lean < -.2f && p.lean > .2f || z != null && z.known && z.l - o.r < gap && z.lean > .2f && o.lean < -.2f) continue
            } else if (a < .12f || b < .12f || !p.bends || !o.bends) continue
            val span = (dn[p.r.toInt().coerceIn(0, n - 1)] - up[p.r.toInt().coerceIn(0, n - 1)]).toFloat(); if (close * span * (if (open > gap * 1.3f) 2.5f else 4.5f) < open) continue
            val mid = (p.r + o.l) / 2; fun rows(f: Float) = (if (i == 0) f else 1 - f) * span
            fill(if (i == 0) 0f else .3f, if (i == 0) .7f else 1f, { f -> min(mid, p.l + p.sl * rows(f)) }, { f -> max(mid, o.r + o.sr * rows(f)) }) }
    }

    /** Vage dunne streepjes en vage puntjes halen halve inkt net niet. Die worden opgetild, anders zouden ze verdwijnen. */
    private fun faint(v: ByteArray, w: Int, h: Int) {
        fun at(i: Int) = v[i].toInt() and 255
        val thin = java.util.BitSet(w * h); val dirs = intArrayOf(1, w, w + 1, w - 1); var list = IntArray(1024); var n = 0
        for (y in 2 until h - 2) { val o = y * w; for (x in 2 until w - 2) { val c = v[o + x].toInt(); val i = o + x
            // Een smal spleetje dat net niet dicht zit wordt een duidelijk spleetje.
            if (c in 41..127) { val u = 255 - c; for (d in dirs) if (u >= 255 - at(i - d) && u >= 255 - at(i + d) && 255 - at(i - 2 * d) < u * .5f && 255 - at(i + 2 * d) < u * .5f && 510 - at(i - d) - at(i + d) < u * .6f) { v[i] = 40; break } }
            if (v[i].toInt() in 0..55 || at(i) > 214) continue; val c0 = at(i)
            for (d in dirs) if (c0 >= at(i - d) && c0 >= at(i + d) && at(i - 2 * d) < c0 * .5f && at(i + 2 * d) < c0 * .5f && at(i - d) + at(i + d) < c0 * (if (c < 0) .6f else 1.7f)) { if (c < 0) { v[i] = 215.toByte(); break }; thin.set(i); if (n == list.size) list = list.copyOf(n * 2); list[n++] = i; break } } }
        var stack = IntArray(256); val round = intArrayOf(-w - 1, -w, -w + 1, -1, 1, w - 1, w, w + 1)
        for (k in 0 until n) { if (!thin.get(list[k])) continue; var top = 0; var done = 0; stack[top++] = list[k]; thin.clear(list[k]); var x0 = w; var x1 = 0; var y0 = h; var y1 = 0; var held = false
            while (done < top) { val i = stack[done++]; val x = i % w; val y = i / w; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                for (d in round) { val j = i + d; if (v[j] < 0) held = true else if (thin.get(j)) { thin.clear(j); if (top == stack.size) stack = stack.copyOf(top * 2); stack[top++] = j } } }
            // Een los grijs puntje tussen twee vormen is geen streepje en mag ze niet aan elkaar plakken.
            if (max(x1 - x0, y1 - y0) >= (if (held) 3 else 7)) for (q in 0 until top) v[stack[q]] = 190.toByte() }
        // Losse vlekjes die nergens donker worden, zoals een vage punt.
        val seen = java.util.BitSet(w * h)
        for (y in 1 until h - 1) { val o = y * w; for (x in 1 until w - 1) { val c = v[o + x].toInt(); val i = o + x; if (c < 64 || seen.get(i) || round.any { at(i + it) > c }) continue
            var top = 0; var done = 0; stack[top++] = i; seen.set(i); var dark = false
            while (done < top && top < 400 && !dark) { val a = stack[done++]; for (d in round) { val j = a + d; if (j < 0 || j >= v.size) continue; if (v[j] < 0) { dark = true; break }; if (v[j] >= 40 && !seen.get(j)) { seen.set(j); if (top == stack.size) stack = stack.copyOf(top * 2); stack[top++] = j } } }
            if (!dark && top in 5..399) for (q in 0 until top) v[stack[q]] = (at(stack[q]) * 215 / c).toByte() } }
    }

    /** Alle omtrekken op halve inkt, tussen de pixels in gemeten. Inkt ligt rechts van de looprichting; inkt die schuin raakt hoort bij elkaar. */
    internal class Contours(private val v: ByteArray, private val w: Int, private val h: Int) {
        var xs = FloatArray(1 shl 17); var ys = FloatArray(1 shl 17)
        /** Hoeveel de rand hier mag schuiven: naar het papier toe en naar de inkt toe. */
        var toPaper = FloatArray(1 shl 17); var toInk = FloatArray(1 shl 17)
        var from = IntArray(1024); var area = FloatArray(1024); var count = 0
        private fun at(x: Int, y: Int) = if (x < 0 || y < 0 || x >= w || y >= h) 0 else v[y * w + x].toInt() and 255

        fun find() { val seen = java.util.BitSet(w * h); var n = 0
            for (y in 0 until h) { var was = false
                for (x in 0 until w) { val dark = v[y * w + x] < 0   // 128 en hoger
                    if (dark && !was && !seen.get(y * w + x)) n = follow(x, y, n, seen)
                    was = dark } } }

        private fun follow(sx: Int, sy: Int, n0: Int, seen: java.util.BitSet): Int {
            var ax = sx; var ay = sy; var fx = 0; var fy = -1; var n = n0; var sum = 0.0
            do {
                // Het papier ligt links van de looprichting.
                val lx = fy; val ly = -fx; val bx = ax + lx; val by = ay + ly
                if (fx == 0 && fy == -1) seen.set(ay * w + ax)
                val p = at(ax, ay); val q = at(bx, by); val t = ((p - HALF) / (p - q)).coerceIn(.02f, .98f)
                if (n == xs.size) { xs = xs.copyOf(n * 2); ys = ys.copyOf(n * 2); toPaper = toPaper.copyOf(n * 2); toInk = toInk.copyOf(n * 2) }
                xs[n] = ax + .5f + lx * t; ys[n] = ay + .5f + ly * t
                // In dunne lijntjes en smalle kieren is minder ruimte om te schuiven.
                toInk[n] = room(p, ax, ay, -lx, -ly, t, true); toPaper[n] = room(q, bx, by, lx, ly, 1 - t, false)
                if (n > n0) sum += xs[n - 1].toDouble() * ys[n] - xs[n].toDouble() * ys[n - 1]
                n++
                if (at(bx + fx, by + fy) >= 128) { ax = bx + fx; ay = by + fy; val o = fx; fx = fy; fy = -o }
                else if (at(ax + fx, ay + fy) >= 128) { ax += fx; ay += fy }
                else { val o = fx; fx = -fy; fy = o }
            } while (ax != sx || ay != sy || fx != 0 || fy != -1)
            sum += xs[n - 1].toDouble() * ys[n0] - xs[n0].toDouble() * ys[n - 1]
            val s = (sum / 2).toFloat()
            // Ruis van een enkele pixel telt niet mee.
            if (s in -2.2f..1f) return n0
            if (count + 2 > from.size) { from = from.copyOf(count * 2 + 2); area = area.copyOf(count * 2 + 2) }
            from[count] = n0; area[count] = s; count++; from[count] = n; return n }

        /** Een derde van de dikte van het lijntje (of van de kier) dat hier begint, voor zover smal. */
        private fun room(first: Int, x: Int, y: Int, dx: Int, dy: Int, t: Float, ink: Boolean): Float { var a = first; var wide = t
            for (k in 1..2) { val b = at(x + k * dx, y + k * dy); if ((b >= 128) != ink) return ((wide + (a - HALF) / (a - b)) * .27f).coerceIn(.08f, 1f); a = b; wide += 1f }; return 1f }

        class Nest(val first: IntArray, val next: IntArray)
        /** Welk gat hoort bij welk stuk inkt: het kleinste dat eromheen ligt. */
        fun nest(): Nest { val box = FloatArray(count * 4); val first = IntArray(count) { -1 }; val next = IntArray(count) { -1 }
            for (c in 0 until count) { var x0 = 1e9f; var y0 = 1e9f; var x1 = -1e9f; var y1 = -1e9f
                for (i in from[c] until from[c + 1]) { x0 = min(x0, xs[i]); x1 = max(x1, xs[i]); y0 = min(y0, ys[i]); y1 = max(y1, ys[i]) }
                box[c * 4] = x0; box[c * 4 + 1] = y0; box[c * 4 + 2] = x1; box[c * 4 + 3] = y1 }
            for (g in 0 until count) if (area[g] < 0) { var best = -1; var size = 1e18f
                for (c in 0 until count) if (area[c] > 0 && box[c * 4] <= box[g * 4] && box[c * 4 + 1] <= box[g * 4 + 1] && box[c * 4 + 2] >= box[g * 4 + 2] && box[c * 4 + 3] >= box[g * 4 + 3]) {
                    val a = area[c]; if (a < size && inside(c, xs[from[g]], ys[from[g]])) { best = c; size = a } }
                if (best >= 0) { next[g] = first[best]; first[best] = g } }
            return Nest(first, next) }
        private fun inside(c: Int, x: Float, y: Float): Boolean { var r = false; var j = from[c + 1] - 1
            for (i in from[c] until from[c + 1]) { if ((ys[i] > y) != (ys[j] > y) && x < (xs[j] - xs[i]) * (y - ys[i]) / (ys[j] - ys[i]) + xs[i]) r = !r; j = i }; return r }
    }

    /**
     * Maakt van een rij meetpunten een rij lijnen en bogen. Eerst de veelhoek met de minste zijden die binnen de speling blijft,
     * dan per hoekpunt kiezen tussen scherp en vloeiend, en daarna zo weinig mogelijk bogen die samen de meetpunten volgen.
     */
    internal class Fitter(private val out: Shapes.Pen) {
        private var tol = .62f
        // Meetpunten van de huidige omtrek, drie keer rond, zodat nergens een naad zit.
        private var size = 0f; private var n = 0; private var x = FloatArray(4096); private var y = FloatArray(4096); private var give = FloatArray(4096); private var take = FloatArray(4096)
        private var sx = DoubleArray(4097); private var sy = DoubleArray(4097); private var sxx = DoubleArray(4097); private var sxy = DoubleArray(4097); private var syy = DoubleArray(4097)
        private var best = FloatArray(4096); private var prev = IntArray(4096)
        // Zijden: begin in de punten, zwaartepunt, richting, lengte, doorbuiging.
        private var m = 0; private var at = IntArray(512); private var cx = FloatArray(512); private var cy = FloatArray(512); private var dx = FloatArray(512); private var dy = FloatArray(512); private var len = FloatArray(512); private var bow = FloatArray(512); private var off = FloatArray(512); private var straight = BooleanArray(512); private var cap = BooleanArray(512); private var hook = BooleanArray(512)
        // Hoekpunt k ligt aan het begin van zijde k.
        private var vx = FloatArray(512); private var vy = FloatArray(512); private var turn = FloatArray(512); private var sharp = BooleanArray(512)
        // Knopen: vaste punten waar de rand doorheen gaat, met of zonder richting.
        private var kn = 0; private var ki = IntArray(1024); private var kx = FloatArray(1024); private var ky = FloatArray(1024); private var tx = FloatArray(1024); private var ty = FloatArray(1024); private var free = BooleanArray(1024); private var hard = BooleanArray(1024); private var rule = BooleanArray(1024)

        fun outline(c: Contours, k: Int) {
            val a = c.from[k]; n = c.from[k + 1] - a; room(3 * n + 1)
            // Begin bij de scherpste hoek, dan ligt daar een hoekpunt.
            var first = 0; var low = 2f; val r = if (n < 24) max(1, n / 6) else 4
            for (i in 0 until n) { val p = a + (i + n - r) % n; val q = a + (i + r) % n; val o = a + i
                val ux = c.xs[o] - c.xs[p]; val uy = c.ys[o] - c.ys[p]; val wx = c.xs[q] - c.xs[o]; val wy = c.ys[q] - c.ys[o]
                val d = (ux * wx + uy * wy) / sqrt((ux * ux + uy * uy) * (wx * wx + wy * wy) + 1e-9f); if (d < low) { low = d; first = i } }
            // Kleine letters verdragen minder speling dan grote tekens, anders valt het streepje van een t weg.
            var x0 = 1e9f; var y0 = 1e9f; var x1 = -1e9f; var y1 = -1e9f; for (i in a until a + n) { x0 = min(x0, c.xs[i]); x1 = max(x1, c.xs[i]); y0 = min(y0, c.ys[i]); y1 = max(y1, c.ys[i]) }
            size = max(x1 - x0, y1 - y0); tol = (.4f + (size - 14f) * .014f).coerceIn(.4f, .62f)
            for (i in 0..3 * n) { val o = a + (first + i) % n; x[i] = c.xs[o]; y[i] = c.ys[o]; give[i] = min(tol, c.toPaper[o]); take[i] = min(tol, c.toInk[o]) }
            sums()
            if (simple(c.area[k])) return
            level(); polygon(0f); if (m < 2) { raw(); return }
            caps(); sides(); corners(); if (!knots()) { raw(); return }
            curves()
        }

        private fun room(k: Int) { if (k < x.size) return; val s = k * 2
            x = FloatArray(s); y = FloatArray(s); give = FloatArray(s); take = FloatArray(s); sx = DoubleArray(s + 1); sy = DoubleArray(s + 1); sxx = DoubleArray(s + 1); sxy = DoubleArray(s + 1); syy = DoubleArray(s + 1); best = FloatArray(s); prev = IntArray(s) }
        private fun sums() { for (i in 0..3 * n) { val px = (x[i] - x[0]).toDouble(); val py = (y[i] - y[0]).toDouble()
            sx[i + 1] = sx[i] + px; sy[i + 1] = sy[i] + py; sxx[i + 1] = sxx[i] + px * px; sxy[i + 1] = sxy[i] + px * py; syy[i + 1] = syy[i] + py * py } }
        private fun raw() { out.move(x[0], y[0]); for (i in 1 until n) out.line(x[i], y[i]); out.close() }

        /** Punten, open notenkoppen en andere ovalen worden echte ovalen; losse strepen, maatstrepen en blokjes echte rechthoeken. */
        private fun simple(area: Float): Boolean {
            // Momenten van het vlak zelf, niet van de rand.
            var a = 0.0; var mx = 0.0; var my = 0.0; var xx = 0.0; var xy = 0.0; var yy = 0.0; val ox = x[0]; val oy = y[0]
            for (i in 0 until n) { val px = (x[i] - ox).toDouble(); val py = (y[i] - oy).toDouble(); val qx = (x[i + 1] - ox).toDouble(); val qy = (y[i + 1] - oy).toDouble(); val c = px * qy - qx * py
                a += c; mx += (px + qx) * c; my += (py + qy) * c; xx += (px * px + px * qx + qx * qx) * c; yy += (py * py + py * qy + qy * qy) * c; xy += (px * qy + 2 * px * py + 2 * qx * qy + qx * py) * c }
            a /= 2; if (abs(a) < .5) return false
            mx /= 6 * a; my /= 6 * a; xx = xx / (12 * a) - mx * mx; yy = yy / (12 * a) - my * my; xy = xy / (24 * a) - mx * my
            val half = (xx + yy) / 2; val dif = sqrt((xx - yy) * (xx - yy) / 4 + xy * xy); val lo = half - dif; if (lo <= 0) return false
            var ra = (2 * sqrt(half + dif)).toFloat(); var rb = (2 * sqrt(lo)).toFloat(); var ux = 1f; var uy = 0f
            if (dif > 1e-6) { val ex = xy; val ey = half + dif - xx; val l = sqrt(ex * ex + ey * ey); if (l > 1e-9) { ux = (ex / l).toFloat(); uy = (ey / l).toFloat() } else if (yy > xx) { ux = 0f; uy = 1f } }
            if (area > 0 && ra > rb * 1.5f && bar(area, rb * .8660254f, ux, uy, (mx + ox).toFloat(), (my + oy).toFloat())) return true
            if (n > 260 || ra > rb * 2.6f || (area > 0 && ra > rb * 1.75f)) return false
            if (ra < rb * 1.2f && ra < 5f) { ra = sqrt(ra * rb); rb = ra; ux = 1f; uy = 0f }
            val px = (mx + ox).toFloat(); val py = (my + oy).toFloat()
            for (i in 0 until n) { val ex = x[i] - px; val ey = y[i] - py; val p = (ex * ux + ey * uy) / ra; val q = (ey * ux - ex * uy) / rb; val f = p * p + q * q
                val g = 2 * sqrt(p * p / (ra * ra) + q * q / (rb * rb)); if (abs(f - 1) > min(.45f, (if ((f > 1) == (area > 0)) take[i] else give[i]) * 1.1f) * g) return false }
            val k = .5522848f; val s = if (area > 0) 1f else -1f
            fun fx(p: Float, q: Float) = px + p * ra * ux - q * rb * s * uy
            fun fy(p: Float, q: Float) = py + p * ra * uy + q * rb * s * ux
            out.move(fx(1f, 0f), fy(1f, 0f))
            out.cubic(fx(1f, k), fy(1f, k), fx(k, 1f), fy(k, 1f), fx(0f, 1f), fy(0f, 1f)); out.cubic(fx(-k, 1f), fy(-k, 1f), fx(-1f, k), fy(-1f, k), fx(-1f, 0f), fy(-1f, 0f))
            out.cubic(fx(-1f, -k), fy(-1f, -k), fx(-k, -1f), fy(-k, -1f), fx(0f, -1f), fy(0f, -1f)); out.cubic(fx(k, -1f), fy(k, -1f), fx(1f, -k), fy(1f, -k), fx(1f, 0f), fy(1f, 0f)); out.close()
            return true
        }

        /** Een rechthoek met halve dikte [b] langs richting ux, uy rond px, py; alleen als de hele rand er vlak langs loopt. */
        private fun bar(area: Float, b: Float, dirX: Float, dirY: Float, px: Float, py: Float): Boolean { var ux = dirX; var uy = dirY; val a = area / (4 * b); if (a < 2f) return false
            if (abs(uy) * a < .45f) { uy = 0f; ux = 1f } else if (abs(ux) * a < .45f) { ux = 0f; uy = 1f }
            val most = min(if (a > 11f) .8f else .5f, .15f + b * .6f); var sum = 0f; var c = 0
            for (i in 0 until n) { val ex = x[i] - px; val ey = y[i] - py; val p = abs(ex * ux + ey * uy) - a; val s = ey * ux - ex * uy; val q = abs(s) - b
                if (p > -1.6f && q > -1.6f) { if (max(p, q) > .8f || min(p, q) < -1.4f) return false } else if (abs(max(p, q)) > most) return false
                // Gebogen: in het midden wijkt de rand naar een kant uit.
                if (abs(ex * ux + ey * uy) < a * .4f) { sum += if (s > 0) q else -q; c++ } }
            if (c > 0 && abs(sum / c) > .3f) return false
            val ax = a * ux; val ay = a * uy; val bx = -b * uy; val by = b * ux
            out.move(px - ax - bx, py - ay - by); out.line(px + ax - bx, py + ay - by); out.line(px + ax + bx, py + ay + by); out.line(px - ax + bx, py - ay + by); out.close(); return true }

        private var lx = 0f; private var ly = 0f; private var ldx = 0f; private var ldy = 0f; private var rest = 0f
        /** Beste lijn door de punten i..j; zet zwaartepunt, richting en gemiddelde kwadratische afwijking klaar. */
        private fun line(i: Int, j: Int) { val c = j - i + 1; val mx = (sx[j + 1] - sx[i]) / c; val my = (sy[j + 1] - sy[i]) / c
            val a = (sxx[j + 1] - sxx[i]) / c - mx * mx; val b = (sxy[j + 1] - sxy[i]) / c - mx * my; val d = (syy[j + 1] - syy[i]) / c - my * my
            val half = (a + d) / 2; val dif = sqrt((a - d) * (a - d) / 4 + b * b); rest = max(0.0, half - dif).toFloat()
            var ex = b; var ey = half + dif - a; if (abs(ex) + abs(ey) < 1e-9) { ex = if (a >= d) 1.0 else 0.0; ey = 1 - ex }
            if (a > d) { ex = half + dif - d; ey = b }
            val l = sqrt(ex * ex + ey * ey); var ux = (ex / l).toFloat(); var uy = (ey / l).toFloat()
            if (ux * (x[j] - x[i]) + uy * (y[j] - y[i]) < 0) { ux = -ux; uy = -uy }
            lx = (mx + x[0]).toFloat(); ly = (my + y[0]).toFloat(); ldx = ux; ldy = uy }

        /** Vlakt lange zijden af die op wat rafels na recht zijn: stokken, maatstrepen, balken. Bogen blijven zoals ze zijn. */
        private fun level() { val x0 = x.copyOf(n + 1).min(); val y0 = y.copyOf(n + 1).min(); val x1 = (0..n).maxOf { x[it] }; val y1 = (0..n).maxOf { y[it] }; if (max(x1 - x0, y1 - y0) < 22f) return
            polygon(1.15f); var any = false
            for (k in 0 until m) { var i = at[k]; var j = at[k + 1]; val l = hyp(x[j] - x[i], y[j] - y[i]); if (l < 22f || j - i < 10) continue
                val a = i; val b = j; while (far(i, x[a], y[a]) < 2.5f) i++; while (far(j, x[b], y[b]) < 2.5f) j--; if (j - i < 6) continue
                bend(i, j); if (rest > .2f || abs(pc) > min(.4f, .2f + l * .004f)) continue
                // Een zachte overgang aan de uiteinden, zodat er geen knik ontstaat.
                for (q in i..j) { val d = (y[q] - ly) * ldx - (x[q] - lx) * ldy; x[q] += d * ldy; y[q] -= d * ldx; give[q] = tol; take[q] = tol }; any = true }
            if (any) { for (i in n..3 * n) { x[i] = x[i - n]; y[i] = y[i - n]; give[i] = give[i - n]; take[i] = take[i - n] }; sums() } }

        /** De veelhoek met zo weinig mogelijk zijden waar elk punt binnen de speling van ligt. */
        private fun polygon(least: Float) {
            java.util.Arrays.fill(best, 0, n + 1, 1e9f); best[0] = 0f
            for (i in 0 until n) { val base = best[i]
                var hx = 0f; var hy = 0f; var gx = 0f; var gy = 0f; var open = true; var reach = 0f
                for (j in i + 1..n) { val qx = x[j] - x[i]; val qy = y[j] - y[i]; val d = sqrt(qx * qx + qy * qy)
                    if (d < reach - .8f) break; if (d > reach) reach = d
                    val ok = open || (hx * qy - hy * qx <= 0 && gx * qy - gy * qx >= 0)
                    if (ok && !(i == 0 && j == n)) { val mean = if (j - i < 3) 0f else { line(i, j); rest }
                        val c = base + 1f + 3f * mean; if (c < best[j]) { best[j] = c; prev[j] = i } }
                    // De kegel van richtingen die langs alle punten tot hier gaan.
                    val gi = max(take[j], least); val go = max(give[j], least); if (d > max(gi, go)) { val s = gi / d; val k = sqrt(1 - s * s); val so = go / d; val ko = sqrt(1 - so * so)
                        val ax = qx * k - qy * s; val ay = qy * k + qx * s; val bx = qx * ko + qy * so; val by = qy * ko - qx * so
                        if (open) { hx = ax; hy = ay; gx = bx; gy = by; open = false }
                        else { if (hx * ay - hy * ax < 0) { hx = ax; hy = ay }; if (gx * by - gy * bx > 0) { gx = bx; gy = by }; if (gx * hy - gy * hx <= 0) break } } } }
            m = 0; var j = n; while (j > 0) { m++; j = prev[j] }
            if (m * 2 + 8 > at.size) { val s = m * 3 + 8; at = IntArray(s); cx = FloatArray(s); cy = FloatArray(s); dx = FloatArray(s); dy = FloatArray(s); len = FloatArray(s); bow = FloatArray(s); off = FloatArray(s); straight = BooleanArray(s); cap = BooleanArray(s); hook = BooleanArray(s); vx = FloatArray(s); vy = FloatArray(s); turn = FloatArray(s); sharp = BooleanArray(s) }
            if (m * 6 + 20 > kx.size) { val s = m * 9 + 20; ki = IntArray(s); kx = FloatArray(s); ky = FloatArray(s); tx = FloatArray(s); ty = FloatArray(s); free = BooleanArray(s); hard = BooleanArray(s); rule = BooleanArray(s) }
            at[m] = n; j = n; var k = m; while (j > 0) { j = prev[j]; at[--k] = j }
        }

        private var pa = 0f; private var pb = 0f; private var pc = 0f; private var pu = 0f
        /** Flauwe boog door de punten i..j ten opzichte van hun beste lijn: hoogte = pa + pb u + pc u u, met u van -1 tot 1 en halve lengte pu. */
        private fun bend(i: Int, j: Int) { line(i, j); var lo = 1e9f; var hi = -1e9f
            for (k in i..j) { val u = (x[k] - lx) * ldx + (y[k] - ly) * ldy; lo = min(lo, u); hi = max(hi, u) }
            pu = max(.5f, (hi - lo) / 2); val mid = (hi + lo) / 2; lx += mid * ldx; ly += mid * ldy
            var s0 = 0f; var s1 = 0f; var s2 = 0f; var s3 = 0f; var s4 = 0f; var r0 = 0f; var r1 = 0f; var r2 = 0f
            for (k in i..j) { val ex = x[k] - lx; val ey = y[k] - ly; val u = (ex * ldx + ey * ldy) / pu; val v = ey * ldx - ex * ldy; val q = u * u
                s0++; s1 += u; s2 += q; s3 += q * u; s4 += q * q; r0 += v; r1 += v * u; r2 += v * q }
            val det = s0 * (s2 * s4 - s3 * s3) - s1 * (s1 * s4 - s3 * s2) + s2 * (s1 * s3 - s2 * s2)
            if (j - i < 4 || abs(det) < 1e-3f) { pa = 0f; pb = 0f; pc = 0f; return }
            pa = (r0 * (s2 * s4 - s3 * s3) - s1 * (r1 * s4 - s3 * r2) + s2 * (r1 * s3 - s2 * r2)) / det
            pb = (s0 * (r1 * s4 - r2 * s3) - r0 * (s1 * s4 - s3 * s2) + s2 * (s1 * r2 - r1 * s2)) / det
            pc = (s0 * (s2 * r2 - s3 * r1) - s1 * (s1 * r2 - r1 * s2) + r0 * (s1 * s3 - s2 * s2)) / det }

        /** Het platte uiteinde van een stok, streep of balk: tussen twee lange zijden die terugkeren komt precies een recht stukje, hoe rond de scan het ook maakte. */
        private fun caps() { java.util.Arrays.fill(cap, 0, m * 2 + 8, false); java.util.Arrays.fill(hook, 0, m * 2 + 8, false); if (m < 2) return
            var found = 0; val out = ArrayList<FloatArray>(0); val gone = BooleanArray(m)
            for (p in 0 until m) { val a0 = at[p]; val a1 = at[p + 1]; if (a1 - a0 < 8) continue; val ux = x[a1] - x[a0]; val uy = y[a1] - y[a0]; val l = hyp(ux, uy); if (l < 8f) continue
                var q = p + 1; var short = 0f; while (q < p + m) { val s = q % m; val t = hyp(x[at[s + 1]] - x[at[s]], y[at[s + 1]] - y[at[s]]); if (t >= 8f) break; short += t; if (short > 9f || q - p > 3) break; q++ }
                val s = q % m; if (s == p) continue; val b0 = at[s] + (if (q >= m) n else 0); val b1 = at[s + 1] + (if (q >= m) n else 0); if (b1 - b0 < 8) continue
                val wx = x[b1] - x[b0]; val wy = y[b1] - y[b0]; val k = hyp(wx, wy); if (k < 8f || (ux * wx + uy * wy) / (l * k) > -.9f) continue
                var i = a1; while (i > a0 + 4 && far(i, x[a1], y[a1]) < 2f) i--; var j = b0; while (j < b1 - 4 && far(j, x[b0], y[b0]) < 2f) j++
                bend(max(a0, i - 40), i); if (abs(pc) > .4f) continue; val ax = lx; val ay = ly; val dax = ldx; val day = ldy
                bend(j, min(b1, j + 40)); if (abs(pc) > .4f) continue; val bx = lx; val by = ly; val dbx = ldx; val dby = ldy
                // Het verste punt langs de streep, en de breedte daar.
                var top = -1e9f; for (z in i..j) top = max(top, (x[z] - ax) * dax + (y[z] - ay) * day)
                val ex = ax + dax * (top - .1f); val ey = ay + day * (top - .1f); val u = ((ex - bx) * dbx + (ey - by) * dby); val gx = bx + dbx * u - ex; val gy = by + dby * u - ey; val wide = hyp(gx, gy); if (wide < (if (dax * dbx + day * dby < -.985f) .3f else 1.3f) || wide > 9f) continue
                // Een inham van papier krijgt alleen een vlak eind als de zijden echt evenwijdig lopen, zoals tussen twee balken.
                if (dax * gy - day * gx < 0 && (dax * dbx + day * dby > -.99f || min(l, k) < 12f)) continue
                // Een balk is aan het eind loodrecht afgesneden, ook als hij schuin loopt; een streepje haaks.
                val beam = wide > 3.6f && abs(dax) > .75f; val cxx = if (beam) 0f else gx / wide; val cyy = if (beam) (if (gy > 0) 1f else -1f) else gy / wide
                if (beam) { var far = -1e9f; val sg = if (dax > 0) 1f else -1f; for (z in i..j) far = max(far, x[z] * sg); val px = (far - .1f) * sg; out += floatArrayOf(0f, 0f, px, ey + gy / 2, cxx, cyy, wide) } else out += floatArrayOf(0f, 0f, ex + gx / 2, ey + gy / 2, cxx, cyy, wide)
                val o = out.last(); var i0 = i; while (i0 < j - 2 && (x[i0 + 1] - ax) * dax + (y[i0 + 1] - ay) * day < top - 1f) i0++; var i1 = j; while (i1 > i0 + 1 && (x[i1 - 1] - ax) * dax + (y[i1 - 1] - ay) * day < top - 1f) i1--
                o[0] = i0.toFloat(); o[1] = i1.toFloat(); found++; for (z in p + 1..q) gone[z % m] = true }
            // Een hoek tussen twee rechte zijden die door de scan is afgerond, wordt weer een hoek.
            var bends = 0
            for (p in 0 until m) { val a0 = at[p]; val a1 = at[p + 1]; if (a1 - a0 < 6 || gone[p] || gone[(p + 1) % m]) continue; if (hyp(x[a1] - x[a0], y[a1] - y[a0]) < 10f) continue
                var q = p + 1; var short = 0f; while (q < p + m) { val z = q % m; val t = hyp(x[at[z + 1]] - x[at[z]], y[at[z + 1]] - y[at[z]]); if (t >= 7f) break; short += t; if (short > 5f || q - p > 3 || gone[z]) break; q++ }
                val z = q % m; if (q == p + 1 || z == p || gone[z] || gone[(z + 1) % m]) continue; val b0 = at[z] + (if (q >= m) n else 0); val b1 = at[z + 1] + (if (q >= m) n else 0); if (hyp(x[b1] - x[b0], y[b1] - y[b0]) < 10f || b1 - b0 < 6) continue
                var i = a1; while (i > a0 + 4 && far(i, x[a1], y[a1]) < 1.2f) i--; var j = b0; while (j < b1 - 4 && far(j, x[b0], y[b0]) < 1.2f) j++
                bend(max(a0, i - 16), i); if (abs(pc) > .25f) continue; val ax = lx; val ay = ly; val dax = ldx; val day = ldy
                bend(j, min(b1, j + 16)); if (abs(pc) > .25f) continue; val det = dax * ldy - day * ldx; if (abs(det) < .75f) continue
                val t = ((lx - ax) * ldy - (ly - ay) * ldx) / det; val gx = ax + t * dax; val gy = ay + t * day; var best = -1; var d = 1.6f; for (c in i..j) { val e = far(c, gx, gy); if (e < d) { d = e; best = c } }
                if (best < 0) continue; bends++; out += floatArrayOf(best.toFloat(), -1f); for (c in p + 1..q) gone[c % m] = true }
            if (found == 0 && bends == 0) return
            val list = IntArray(m + 2 * found + bends); var c = 0; for (k in 0 until m) if (!gone[k]) list[c++] = at[k] % n; for (o in out) { list[c++] = o[0].toInt() % n; if (o[1] >= 0) list[c++] = o[1].toInt() % n }
            java.util.Arrays.sort(list, 0, c); var z = 0; for (k in 0 until c) if (z == 0 || list[k] != at[z - 1]) at[z++] = list[k]
            m = z; at[m] = at[0] + n
            for (o in out) { val i0 = o[0].toInt() % n; val k = java.util.Arrays.binarySearch(at, 0, m, i0); if (k >= 0 && o[1] < 0) { hook[k] = true; continue }; if (k < 0 || (at[k + 1] - o[1].toInt()) % n != 0) continue
                cap[k] = true; cx[k] = o[2]; cy[k] = o[3]; dx[k] = o[4]; dy[k] = o[5]; len[k] = o[6]; bow[k] = 0f; off[k] = 0f } }

        /** Meet elke zijde, zonder de punten vlak bij de hoeken: die zijn door de scanner rond geworden. */
        private fun sides() { for (k in 0 until m) { if (cap[k]) continue; var i = at[k]; var j = at[k + 1]; val ex = x[j] - x[i]; val ey = y[j] - y[i]; len[k] = sqrt(ex * ex + ey * ey)
            val cut = min(1.6f, len[k] * .2f); val x0 = x[i]; val y0 = y[i]; val x1 = x[j]; val y1 = y[j]
            while (j - i > 4 && far(i, x0, y0) < cut) i++; while (j - i > 4 && far(j, x1, y1) < cut) j--
            bend(i, j); cx[k] = lx; cy[k] = ly; dx[k] = ldx; dy[k] = ldy; bow[k] = pc; off[k] = pa } }
        private fun far(i: Int, px: Float, py: Float): Float { val ex = x[i] - px; val ey = y[i] - py; return sqrt(ex * ex + ey * ey) }

        private fun corners() {
            for (k in 0 until m) { val p = (k + m - 1) % m; turn[k] = kotlin.math.atan2(dx[p] * dy[k] - dy[p] * dx[k], dx[p] * dx[k] + dy[p] * dy[k]); sharp[k] = false }
            for (k in 0 until m) if (hook[k]) sharp[k] = true else if (cap[k]) { sharp[k] = true; sharp[(k + 1) % m] = true }
            // Het platte uiteinde van een stok, balk of streep: een kort stuk tussen twee lange zijden die terugkeren.
            for (k in 0 until m) { val p = (k + m - 1) % m; val q = (k + 1) % m; val t = turn[k] + turn[q]
                if (m >= 4 && len[k] < 9f && min(len[p], len[q]) > max(6f, len[k] * 1.8f) && abs(t) > 2.6f && abs(t) < 3.7f && turn[k] * turn[q] > 0 && min(abs(turn[k]), abs(turn[q])) > .7f && abs(bow[p]) < .5f && abs(bow[q]) < .5f) { sharp[k] = true; sharp[q] = true } }
            for (k in 0 until m) { val p = (k + m - 1) % m; meet(p, k)
                val l = min(len[p], len[k]) / 2; val ex = l * (dx[k] - dx[p]) / 2; val ey = l * (dy[k] - dy[p]) / 2; val soft = sqrt(ex * ex + ey * ey) / 2
                val real = near(vx[k], vy[k], at[k]); if (abs(turn[k]) > (if (soft > 2.5f) .2f else .45f) && soft - real > .55f && soft > real * 1.9f) sharp[k] = true }
            for (k in 0 until m) { if (cap[k]) { straight[k] = true; continue }; val q = (k + 1) % m; val ends = sharp[k] && sharp[q]; val sag = abs(bow[k])
                straight[k] = if (ends) sag < .45f || len[k] < 5f else { val want = len[k] * (abs(turn[k]) + abs(turn[q])) / 16; len[k] > 9f && sag < .3f && sag < want * .35f }
                if (!ends && !straight[k]) continue
                if (!straight[k]) continue
                // Bijna waterpas of bijna loodrecht is het ook, zolang dat vrijwel niets verschuift.
                val room = if (len[k] < 9f) .7f else if (len[k] < 24f) .55f else .35f; val half = len[k] / 2
                if (ends) { if (abs(dy[k]) * half < room && abs(dy[k]) < .5f) { dx[k] = if (dx[k] > 0) 1f else -1f; dy[k] = 0f } else if (abs(dx[k]) * half < room && abs(dx[k]) < .5f) { dy[k] = if (dy[k] > 0) 1f else -1f; dx[k] = 0f } } }
            for (k in 0 until m) if (sharp[k]) meet((k + m - 1) % m, k)
        }

        /** Hoekpunt k: waar de zijden p en k elkaar snijden. Bij een gebogen zijde telt alleen het stuk bij de hoek. */
        private fun meet(p: Int, k: Int, room: Float = 1.5f) { val i = at[k]; var ax = cx[p]; var ay = cy[p]; var ux = dx[p]; var uy = dy[p]; var bx = cx[k]; var by = cy[k]; var wx = dx[k]; var wy = dy[k]
            if (!straight[p] && abs(bow[p]) > .15f) { val s = at[p]; val e = at[p + 1]; var a = e; while (a > s && far(a, x[e], y[e]) < 6f) a--; var b = e; while (b - a > 4 && far(b, x[e], y[e]) < 1.2f) b--; line(a, b); ax = lx; ay = ly; ux = ldx; uy = ldy }
            if (!straight[k] && abs(bow[k]) > .15f) { val e = at[k + 1]; var b = i; while (b < e && far(b, x[i], y[i]) < 6f) b++; var a = i; while (b - a > 4 && far(a, x[i], y[i]) < 1.2f) a++; line(a, b); bx = lx; by = ly; wx = ldx; wy = ldy }
            val det = ux * wy - uy * wx; vx[k] = x[i]; vy[k] = y[i]; if (abs(det) < .12f) return
            val t = ((bx - ax) * wy - (by - ay) * wx) / det; val px = ax + t * ux; val py = ay + t * uy
            val d = near(px, py, i); if (d < (if (cap[p] || cap[k] || hook[k]) 1.7f else min(room, tight(i, turn[k] > 0)))  && far(i, px, py) < 4f) { vx[k] = px; vy[k] = py } }

        /** Vlak bij een smalle kier of in een dun lijntje mag een hoek niet uitsteken. */
        private fun tight(i: Int, out: Boolean): Float { var g = tol; for (q in -2..2) { val a = (i + q + n) % n; g = min(g, if (out) give[a] else take[a]) }; return if (g < .45f) g * 1.3f else 9f }

        /** Afstand van een plek tot de gemeten rand rond punt i. */
        private fun near(px: Float, py: Float, i: Int): Float { var d = 1e9f; for (q in -5..5) { val a = ((i + q) % n + n) % n
            val ex = x[a + 1] - x[a]; val ey = y[a + 1] - y[a]; val t = (((px - x[a]) * ex + (py - y[a]) * ey) / (ex * ex + ey * ey + 1e-9f)).coerceIn(0f, 1f); val gx = px - x[a] - t * ex; val gy = py - y[a] - t * ey; d = min(d, gx * gx + gy * gy) }; return sqrt(d) }

        private fun knot(i: Int, px: Float, py: Float, dirX: Float, dirY: Float, isFree: Boolean, isHard: Boolean, isRule: Boolean) { ki[kn] = i; kx[kn] = px; ky[kn] = py; tx[kn] = dirX; ty[kn] = dirY; free[kn] = isFree; hard[kn] = isHard; rule[kn] = isRule; kn++ }
        /** Zet hoeken en zijden om in knopen, te beginnen bij een vast punt. [rule] zegt dat vanaf die knoop een rechte lijn loopt. */
        private fun knots(): Boolean { kn = 0
            var s = -1; for (k in 0 until m) if (sharp[k]) { s = k; break }
            if (s < 0) for (k in 0 until m) if (straight[k]) { s = k; break }
            val from = if (s < 0) 0 else s
            for (z in 0 until m) { val k = (from + z) % m; val q = (k + 1) % m; val lap = if (k < from) n else 0
                if (sharp[k]) knot(at[k] + lap, vx[k], vy[k], 0f, 0f, true, true, straight[k] && sharp[q])
                if (straight[k]) { if (sharp[k] && sharp[q]) continue
                    // Een recht stuk dat vloeiend overgaat houdt iets afstand tot het hoekpunt.
                    val inset = min(len[k] * .22f, 6f); val half = len[k] / 2 - inset; var i = at[k]; var j = at[k + 1]
                    while (i < j && (x[i] - cx[k]) * dx[k] + (y[i] - cy[k]) * dy[k] < -half) i++; while (j > i && (x[j] - cx[k]) * dx[k] + (y[j] - cy[k]) * dy[k] > half) j--
                    if (sharp[k]) rule[kn - 1] = true else knot(i + lap, cx[k] - half * dx[k], cy[k] - half * dy[k], dx[k], dy[k], false, true, true)
                    if (!sharp[q]) knot(j + lap, cx[k] + half * dx[k], cy[k] + half * dy[k], dx[k], dy[k], false, true, false)
                } else if (!(sharp[k] && sharp[q] && len[k] < 6f)) { val i = at[k]; val j = at[k + 1]; var a = i
                    while (a < j - 1 && (x[a] - cx[k]) * dx[k] + (y[a] - cy[k]) * dy[k] < 0) a++
                    // Het midden van een gebogen zijde ligt op de boog, met de richting van de boog daar.
                    val slope = if (len[k] < 3f) 0f else bowSlope(k); val l = sqrt(1 + slope * slope); val o = if (len[k] < 3f) 0f else off[k]
                    if (len[k] > 1.5f) knot(a + lap, cx[k] - o * dy[k], cy[k] + o * dx[k], (dx[k] - slope * dy[k]) / l, (dy[k] + slope * dx[k]) / l, false, false, false) } }
            if (kn < 2) return false
            // Rondom vloeiend: maak van de eerste knoop een vast punt en sluit de kring.
            if (s < 0) hard[0] = true
            val c = kn; knot(ki[0] + n, kx[0], ky[0], tx[0], ty[0], free[0], true, false); return hard[0] && c > 0 }
        private fun bowSlope(k: Int): Float { var i = at[k]; var j = at[k + 1]; if (j - i < 5) return 0f; val cut = min(1.6f, len[k] * .2f); val a = i; val b = j; while (j - i > 4 && far(i, x[a], y[a]) < cut) i++; while (j - i > 4 && far(j, x[b], y[b]) < cut) j--; bend(i, j); return pb / pu }

        // Uitkomst van een boogpassing.
        private var c1x = 0f; private var c1y = 0f; private var c2x = 0f; private var c2y = 0f; private var worst = 0f; private var mean = 0f
        private var u = FloatArray(80); private var qx = FloatArray(80); private var qy = FloatArray(80); private var qo = FloatArray(80); private var qi = FloatArray(80); private var skip = BooleanArray(80)
        private var cost = FloatArray(256); private var back = IntArray(256); private var stack = IntArray(256); private var fits = Array(256) { FloatArray(5) }

        private fun curves() { out.move(kx[0], ky[0]); var a = 0
            while (a < kn - 1) { var b = a + 1; while (!hard[b]) b++
                if (rule[a] || plain(a, b)) out.line(kx[b], ky[b]) else section(a, b)
                a = b }
            out.close() }

        /** Past er tussen twee vaste punten gewoon een rechte lijn, zonder dat er een boog verloren gaat? */
        private fun plain(a: Int, b: Int): Boolean { val ex = kx[b] - kx[a]; val ey = ky[b] - ky[a]; val l = sqrt(ex * ex + ey * ey); if (l < .5f) return ki[b] - ki[a] < 4
            val ux = ex / l; val uy = ey / l; if (!free[a] && tx[a] * ux + ty[a] * uy < .995f) return false; if (!free[b] && tx[b] * ux + ty[b] * uy < .995f) return false
            var sum = 0f; var c = 0; var i = ki[a]; val e = ki[b]; val step = max(1, (e - i) / 200)
            while (i <= e) { val gx = x[i] - kx[a]; val gy = y[i] - ky[a]; val t = (gx * ux + gy * uy) / l; val d = gy * ux - gx * uy; if (abs(d) > (if (d > 0) give[i] else take[i]) * 1.05f || t < -1.5f / l || t > 1 + 1.5f / l) return false
                if (t > .25f && t < .75f) { sum += d; c++ }; i += step }
            return l < 7f || c == 0 || abs(sum / c) < .33f }

        /** Zo weinig mogelijk bogen van knoop a naar knoop b. */
        private fun section(a: Int, b: Int) { val c = b - a + 1; if (c > cost.size) { val s = c * 2; cost = FloatArray(s); back = IntArray(s); stack = IntArray(s); fits = Array(s) { FloatArray(5) } }
            for (k in 0 until c) { cost[k] = 1e9f; back[k] = -1 }; cost[0] = 0f
            for (i in 0 until c - 1) { if (cost[i] > 1e8f) continue; var miss = 0
                for (j in i + 1 until min(c, i + 14)) { fit(ki[a + i], ki[a + j], a + i, a + j); val ok = worst <= 1f
                    if (!ok && j > i + 1) { if (++miss > 1) break; continue }
                    val z = cost[i] + (if (ok) 1f + mean else if (worst < 1.35f) 2.5f + mean else 6f); if (z < cost[j]) { cost[j] = z; back[j] = i; val f = fits[j]; f[0] = c1x; f[1] = c1y; f[2] = c2x; f[3] = c2y; f[4] = worst } } }
            var t = 0; var k = c - 1; while (k > 0) { stack[t++] = k; k = back[k] }
            var i = 0; while (t > 0) { val j = stack[--t]; val f = fits[j]
                if (cost[j] - cost[i] >= 5.9f) bendAt(a + i, a + j, f) else out.cubic(f[0], f[1], f[2], f[3], kx[a + j], ky[a + j]); i = j } }

        /** Past er tussen twee buren geen boog, dan zit er een hoek tussen. */
        private fun bendAt(a: Int, b: Int, f: FloatArray) { val soft = f[4]; var top = -1; var lap = 0
            for (k in 0 until m) for (r in 0..1) { val i = at[k] + r * n; if (i > ki[a] && i < ki[b] && (top < 0 || abs(turn[k]) > abs(turn[top]))) { top = k; lap = r * n } }
            if (top < 0 || soft < 2f && abs(turn[top]) < .9f) { if (soft < 2.6f) out.cubic(f[0], f[1], f[2], f[3], kx[b], ky[b]) else follow(a, b); return }
            // De knik komt waar de bogen aan weerszijden het best passen, niet per se bij de scherpste draai.
            if (soft < 6f) { var least = 1e9f; val c = kn; free[c] = true
                for (k in 0 until m) for (r in 0..1) { val i = at[k] + r * n; if (i <= ki[a] || i >= ki[b] || abs(turn[k]) < .35f) continue
                    meet((k + m - 1) % m, k, .8f); ki[c] = i; kx[c] = vx[k]; ky[c] = vy[k]; fit(ki[a], i, a, c); var sum = max(worst, .7f); fit(i, ki[b], c, b); sum = max(sum, worst); if (sum < least - .05f) { least = sum; top = k; lap = r * n } } }
            meet((top + m - 1) % m, top, .8f); val c = kn; ki[c] = at[top] + lap; kx[c] = vx[top]; ky[c] = vy[top]; free[c] = true
            for (side in 0..1) { val p = if (side == 0) a else c; val q = if (side == 0) c else b
                if (plain(p, q)) { out.line(kx[q], ky[q]); continue }
                fit(ki[p], ki[q], p, q); if (worst < 1.7f) out.cubic(c1x, c1y, c2x, c2y, kx[q], ky[q]) else follow(p, q) } }

        /** Vangnet: waar ook dat niet past volgen we de gemeten punten zelf. */
        private fun follow(a: Int, b: Int) { for (i in ki[a] + 1 until ki[b]) out.line(x[i], y[i]); out.line(kx[b], ky[b]) }

        /** Beste boog door de meetpunten i..j tussen knoop a en b. Richtingen die vastliggen blijven vast. */
        private fun fit(i: Int, j: Int, a: Int, b: Int) {
            val x0 = kx[a]; val y0 = ky[a]; val x3 = kx[b]; val y3 = ky[b]; val ex = x3 - x0; val ey = y3 - y0; val chord = sqrt(ex * ex + ey * ey)
            var c = 0; val step = max(1f, (j - i + 1) / 60f); var f = i + .0f; var arc = 0f; var ox = x0; var oy = y0
            while (f <= j) { val k = f.toInt(); qx[c] = x[k]; qy[c] = y[k]; qo[c] = give[k]; qi[c] = take[k]
                // Bij een scherpe hoek is de meting afgerond en telt hij niet mee.
                val da = if (free[a]) hyp(qx[c] - x0, qy[c] - y0) else 9f; val db = if (free[b]) hyp(qx[c] - x3, qy[c] - y3) else 9f; skip[c] = min(da, db) < 1.5f; if (skip[c]) { if (qo[c] > .45f) qo[c] = 1.6f; if (qi[c] > .45f) qi[c] = 1.6f }
                arc += hyp(qx[c] - ox, qy[c] - oy); u[c] = arc; ox = qx[c]; oy = qy[c]; c++; f += step }
            arc += hyp(x3 - ox, y3 - oy); val third = max(arc, .01f) / 3; for (k in 0 until c) u[k] /= max(arc, .01f)
            c1x = if (free[a]) x0 + ex / 3 else x0 + tx[a] * third; c1y = if (free[a]) y0 + ey / 3 else y0 + ty[a] * third; c2x = if (free[b]) x3 - ex / 3 else x3 - tx[b] * third; c2y = if (free[b]) y3 - ey / 3 else y3 - ty[b] * third
            val fa = free[a]; val fb = free[b]
            // Onbekenden: lengte van een vaste richting, of beide coordinaten van een vrij punt.
            val need = (if (fa) 2 else 1) + (if (fb) 2 else 1)
            for (round in 0 until 4) {
                if (c * 2 >= need + 2 && chord > .5f) { var aa = 0f; var ab = 0f; var bb = 0f; var rax = 0f; var ray = 0f; var rbx = 0f; var rby = 0f
                    for (k in 0 until c) { if (skip[k]) continue; val t = u[k]; val s = 1 - t; val b0 = s * s * s; val b1 = 3 * s * s * t; val b2 = 3 * s * t * t; val b3 = t * t * t
                        val gx = qx[k] - (b0 + (if (fa) 0f else b1)) * x0 - (b3 + (if (fb) 0f else b2)) * x3; val gy = qy[k] - (b0 + (if (fa) 0f else b1)) * y0 - (b3 + (if (fb) 0f else b2)) * y3
                        aa += b1 * b1; ab += b1 * b2; bb += b2 * b2; rax += b1 * gx; ray += b1 * gy; rbx += b2 * gx; rby += b2 * gy }
                    val top = max(third * 2.6f, .3f)
                    if (fa && fb) { val det = aa * bb - ab * ab; if (det > 1e-4f) { c1x = (rax * bb - rbx * ab) / det; c1y = (ray * bb - rby * ab) / det; c2x = (rbx * aa - rax * ab) / det; c2y = (rby * aa - ray * ab) / det } }
                    else if (!fa && !fb) { val p = tx[a]; val q = ty[a]; val v = -tx[b]; val w = -ty[b]; val dd = p * v + q * w; val ra = rax * p + ray * q; val rb = rbx * v + rby * w; val det = aa * bb - ab * ab * dd * dd
                        var la = third; var lb = third; if (det > 1e-4f) { la = (ra * bb - rb * ab * dd) / det; lb = (rb * aa - ra * ab * dd) / det }
                        la = la.coerceIn(third * .15f, top); lb = lb.coerceIn(third * .15f, top); c1x = x0 + p * la; c1y = y0 + q * la; c2x = x3 + v * lb; c2y = y3 + w * lb }
                    else { // Een vast (lengte l langs p, q), een vrij punt; los het vrije punt op uit de lengte.
                        val p = if (fa) -tx[b] else tx[a]; val q = if (fa) -ty[b] else ty[a]; val ss = if (fa) bb else aa; val ff = if (fa) aa else bb; val rsx = if (fa) rbx else rax; val rsy = if (fa) rby else ray; val rfx = if (fa) rax else rbx; val rfy = if (fa) ray else rby
                        if (ff > 1e-4f) { val det = ss - ab * ab / ff; var l = if (det > 1e-4f) ((rsx - ab / ff * rfx) * p + (rsy - ab / ff * rfy) * q) / det else third
                            l = l.coerceIn(third * .15f, top); val zx = (rfx - ab * l * p) / ff; val zy = (rfy - ab * l * q) / ff
                            if (fa) { c2x = x3 + l * p; c2y = y3 + l * q; c1x = zx; c1y = zy } else { c1x = x0 + l * p; c1y = y0 + l * q; c2x = zx; c2y = zy } } }
                    // Een vrij punt mag niet terug of ver opzij schieten.
                    if (fa) { val d = hyp(c1x - x0, c1y - y0); if (d > top || (c1x - x0) * ex + (c1y - y0) * ey < -.2f * d * chord) { c1x = x0 + (c2x - x0) / 2; c1y = y0 + (c2y - y0) / 2 } }
                    if (fb) { val d = hyp(c2x - x3, c2y - y3); if (d > top || (c2x - x3) * ex + (c2y - y3) * ey > .2f * d * chord) { c2x = x3 + (c1x - x3) / 2; c2y = y3 + (c1y - y3) / 2 } } }
                // Schuif elk punt naar zijn dichtste plek op de boog.
                worst = 0f; mean = 0f; val a1 = 3 * (c1x - x0); val a2 = 3 * (c1y - y0); val b1 = 3 * (c2x - c1x); val b2 = 3 * (c2y - c1y); val d1 = 3 * (x3 - c2x); val d2 = 3 * (y3 - c2y)
                for (k in 0 until c) { var t = u[k]
                    for (z in 0..1) { val s = 1 - t; val gx = s * s * s * x0 + 3 * s * s * t * c1x + 3 * s * t * t * c2x + t * t * t * x3 - qx[k]; val gy = s * s * s * y0 + 3 * s * s * t * c1y + 3 * s * t * t * c2y + t * t * t * y3 - qy[k]
                        if (z == 1) { val k0 = max(0, k - 1); val k1 = min(c - 1, k + 1); val e = hyp(gx, gy) / (if (gx * (qy[k1] - qy[k0]) > gy * (qx[k1] - qx[k0])) qo[k] else qi[k]); if (e > worst) worst = e; mean += e * e; break }
                        val vx = s * s * a1 + 2 * s * t * b1 + t * t * d1; val vy = s * s * a2 + 2 * s * t * b2 + t * t * d2; val wx = 2 * s * (b1 - a1) + 2 * t * (d1 - b1); val wy = 2 * s * (b2 - a2) + 2 * t * (d2 - b2)
                        val den = vx * vx + vy * vy + gx * wx + gy * wy; val num = gx * vx + gy * vy; if (den > 1e-3f) t = (t - num / den).coerceIn(0f, 1f) }
                    u[k] = t }
                mean /= max(1, c)
                if (round >= 1 && worst < .5f) break }
            // Ook tussen de meetpunten mag de boog niet uitzwaaien.
            if (worst <= 1f && hyp(c1x - x0, c1y - y0) + hyp(c2x - c1x, c2y - c1y) + hyp(x3 - c2x, y3 - c2y) > arc * 1.45f + 2f) worst = 1.5f
        }
        private fun hyp(a: Float, b: Float) = sqrt(a * a + b * b)

        /** Het hart van een balklijn: een lijn als dat binnen een derde pixel kan, anders een paar flauwe bogen. Punten: begin, dan steeds twee stuurpunten en een eind. */
        fun gentle(x0: Int, l: FloatArray): FloatArray { val n = l.size; var parts = 1
            while (true) { val r = FloatArray(2 + parts * 6); var bad = 0f; val seg = (n - 1f) / parts
                fun at(f: Float): Float { val a = max(0, (f - seg * .12f).toInt()); val b = min(n - 1, (f + seg * .12f).toInt()); var s = 0f; var t = 0f; val c = b - a + 1f; val mid = (a + b) / 2f; for (k in a..b) { s += l[k]; t += l[k] * (k - mid) }; val v = if (c > 1) t / (c * (c * c - 1) / 12) else 0f; return s / c + v * (f - mid) }
                fun slope(f: Float): Float { val d = max(1f, seg * .12f); val a = max(0f, f - d); val b = min(n - 1f, f + d); return if (b > a) (at(b) - at(a)) / (b - a) else 0f }
                if (parts == 1) { // Kleinste kwadraten voor de hele lijn.
                    var s = 0.0; var t = 0.0; val mid = (n - 1) / 2.0; for (k in 0 until n) { s += l[k]; t += l[k] * (k - mid) }; val mean = s / n; val v = if (n > 1) t / (n.toDouble() * (n.toDouble() * n - 1) / 12) else 0.0
                    for (k in 0 until n) bad = max(bad, abs(l[k] - (mean + v * (k - mid))).toFloat())
                    if (bad < .34f || n < 24) { val a = (mean - v * (mid + .5)).toFloat() + .5f; val b = (mean + v * (mid + .5)).toFloat() + .5f; val w = n / 3f; return floatArrayOf(x0.toFloat(), a, x0 + w, a + (b - a) / 3, x0 + 2 * w, a + (b - a) * 2 / 3, x0 + n.toFloat(), b) } }
                bad = 0f; r[0] = x0 + .5f; r[1] = at(0f) + .5f
                for (p in 0 until parts) { val f0 = p * seg; val f1 = (p + 1) * seg; val y0 = at(f0); val y1 = at(f1); val o = 2 + p * 6
                    r[o] = x0 + .5f + f0 + seg / 3; r[o + 1] = y0 + slope(f0) * seg / 3 + .5f; r[o + 2] = x0 + .5f + f1 - seg / 3; r[o + 3] = y1 - slope(f1) * seg / 3 + .5f; r[o + 4] = x0 + .5f + f1; r[o + 5] = y1 + .5f
                    for (k in f0.toInt()..f1.toInt()) { val t = ((k - f0) / seg).coerceIn(0f, 1f); val s = 1 - t; bad = max(bad, abs(s * s * s * y0 + 3 * s * s * t * (r[o + 1] - .5f) + 3 * s * t * t * (r[o + 3] - .5f) + t * t * t * y1 - l[k])) } }
                if (bad < .34f || seg < 24) { r[0] = x0.toFloat(); r[r.size - 2] = x0 + n.toFloat(); return r }
                parts++ } }
        /** Ligt een enkele boog helemaal op een rechte lijn? */
        fun flat(c: FloatArray) = abs(c[3] - c[1] - (c[7] - c[1]) / 3) < .01f && abs(c[5] - c[1] - (c[7] - c[1]) * 2 / 3) < .01f
    }
}
