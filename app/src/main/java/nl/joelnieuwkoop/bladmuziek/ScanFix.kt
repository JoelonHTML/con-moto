package nl.joelnieuwkoop.bladmuziek

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Maakt een slechte scan leesbaar: papier wit, noten zwart met strakke randen, balklijnen heel en even dik, stof weg.
 * Een blad dat al schoon is (een digitale pdf) blijft zoals het is. Bij twijfel krijgt een blad alleen wit papier.
 * Werkt op de pixels van een getekend blad; de pdf zelf verandert nooit.
 */
object ScanFix {
    /** Een gevonden notenbalk: van elk van de vijf lijnen de hoogte per kolom vanaf [x0], met [gap] ertussen en [thick] als lijndikte. */
    class Staff(val x0: Int, val lines: Array<FloatArray>, val gap: Float) {
        var thick = (gap * .125f).coerceIn(1.2f, 4.5f)
        /** Kolommen waar het origineel met opzet geen lijn heeft (wit vlak achter tekst); daar komt er ook geen. */
        internal var open: BooleanArray? = null
        val size get() = lines[0].size; val x1 get() = x0 + size - 1; val top get() = lines[0].min(); val bottom get() = lines[4].max()
    }

    enum class Mode { SCHOON, HERSTELD, VOORZICHTIG }

    /** Het opgeknapte blad: [level] is 0 (papier) tot 255 (inkt), [before] de inkt van het origineel, [restored] wat [Guard] heeft teruggezet. */
    class Page internal constructor(val w: Int, val h: Int, val level: ByteArray, val before: ByteArray, val staves: List<Staff>, val mode: Mode, val restored: Int, val verdict: Guard.Verdict?, internal val paper: Paper, internal val picture: Boolean = false)

    /** [left], [top], [right] en [bottom] zeggen welk deel van de pagina (0..1) in [px] zit, zodat alleen echte paginaranden worden opgeschoond. */
    fun clean(px: IntArray, w: Int, h: Int, left: Float = 0f, top: Float = 0f, right: Float = 1f, bottom: Float = 1f): List<Staff> {
        if (w < 40 || h < 40) return emptyList()
        val p = read(px, w, h, left, top, right, bottom); paint(px, p); return p.staves
    }

    /** Alles behalve het terugschrijven naar pixels: het inktniveau, de balken en het oordeel. */
    fun read(px: IntArray, w: Int, h: Int, left: Float = 0f, top: Float = 0f, right: Float = 1f, bottom: Float = 1f): Page {
        val pageW = w / (right - left); val pageH = h / (bottom - top)
        val paper = Paper(px, w, h, max(12, (pageW / 45).toInt())); val raw = paper.ink(px)
        val strong = strong(raw); val noise = noise(raw)
        var staves = StaffFinder(raw, w, h, pageW, strong).find()
        // Zonder balken en met veel tussentonen is het een omslag of foto: niet aankomen.
        if (staves.isEmpty() && (raw.count { (it.toInt() and 255) in 30..strong * 3 / 4 } > raw.size * .12f || px.count { lum(it) in 40..165 } > px.size * .3f)) return Page(w, h, raw, raw, staves, Mode.SCHOON, 0, null, paper, true)
        if (staves.isEmpty()) return Page(w, h, gentle(raw, noise, strong), raw, staves, if (noise < 2) Mode.SCHOON else Mode.VOORZICHTIG, 0, null, paper)
        val tidy = measure(raw, w, h, staves) && paper.white
        if (tidy) return Page(w, h, raw, raw, staves, Mode.SCHOON, 0, null, paper)
        // Eerst de strepen van de scanner weg, daarna opnieuw kijken waar de balken precies lopen.
        if (left <= 0f && top <= 0f && right >= 1f && bottom >= 1f && Scratches.wipe(raw, w, h, staves, noise) > 0) { val again = StaffFinder(raw, w, h, pageW, strong).find(); if (again.size >= staves.size) { staves = again; measure(raw, w, h, staves) } }
        val gap = staves.map { it.gap }.sorted().let { it[it.size / 2] }
        for (s in staves) holes(raw, w, h, s, strong)
        val ink = raw.copyOf(); smooth(ink, w, h)
        val level = decide(ink, w, h, staves, gap, strong, noise)
        bridge(level, ink, w, h, staves, noise)
        dust(level, raw, ink, w, h, staves, gap, strong, pageW, pageH, left * pageW, top * pageH)
        for (s in staves) rule(level, w, h, s)
        val back = Guard.restore(raw, level, w, h, staves); val verdict = Guard.judge(raw, level, w, h, staves)
        if (!verdict.trust) return Page(w, h, gentle(raw, noise, strong), raw, staves, Mode.VOORZICHTIG, back, verdict, paper)
        return Page(w, h, level, raw, staves, Mode.HERSTELD, back, verdict, paper)
    }

    /** Zet het blad terug in de pixels. Gekleurde inkt (rood potlood, markeerstift) houdt zijn kleur. */
    fun paint(px: IntArray, p: Page) {
        if (p.picture || p.mode == Mode.SCHOON && p.paper.white) return
        for (y in 0 until p.h) for (x in 0 until p.w) { val i = y * p.w + x; val v = 255 - (p.level[i].toInt() and 255); val c = if (v == 255 && lum(px[i]) > 235) 0 else p.paper.tint(px, x, y)
            px[i] = if (c != 0) c else (255 shl 24) or (v shl 16) or (v shl 8) or v }
    }

    // ---------------------------------------------------------------- papier en inkt

    /** De kleur van het papier per vakje. Schaduw, vergeling en grijs papier vallen zo weg. */
    internal class Paper(px: IntArray, private val w: Int, private val h: Int, private val cell: Int) {
        private val gw = (w + cell - 1) / cell; private val gh = (h + cell - 1) / cell
        private val bg = Array(4) { FloatArray(gw * gh) }   // helderheid, rood, groen, blauw
        val white: Boolean
        init {
            val hist = IntArray(256)
            for (gy in 0 until gh) for (gx in 0 until gw) { val at = gy * gw + gx
                fun each(f: (Int) -> Unit) { var y = gy * cell; while (y < min(h, (gy + 1) * cell)) { var x = gx * cell; while (x < min(w, (gx + 1) * cell)) { f(px[y * w + x]); x += 2 }; y += 2 } }
                hist.fill(0); var c = 0; each { hist[lum(it)]++; c++ }
                var s = 0; var v = 255; while (v > 0) { s += hist[v]; if (s > c * .3f) break; v-- }
                var r = 0; var g = 0; var b = 0; var n = 0; each { if (abs(lum(it) - v) <= 2) { r += it shr 16 and 255; g += it shr 8 and 255; b += it and 255; n++ } }
                bg[0][at] = v.toFloat(); bg[1][at] = r / max(1f, n.toFloat()); bg[2][at] = g / max(1f, n.toFloat()); bg[3][at] = b / max(1f, n.toFloat())
            }
            // Een vakje vol inkt of markeerstift mag niet voor papier doorgaan: neem de lichtste buur, daarna glad.
            val best = IntArray(gw * gh) { i -> var m = i; near(i) { if (bg[0][it] > bg[0][m]) m = it }; m }
            for (q in 0..3) { val light = FloatArray(gw * gh) { bg[q][best[it]] }; for (i in light.indices) { var m = 0f; var k = 0; near(i) { m += light[it]; k++ }; bg[q][i] = m / k } }
            white = (0..3).all { q -> bg[q].all { it >= 254f } }
        }
        private inline fun near(i: Int, f: (Int) -> Unit) { val x = i % gw; val y = i / gw; for (yy in max(0, y - 1)..min(gh - 1, y + 1)) for (xx in max(0, x - 1)..min(gw - 1, x + 1)) f(yy * gw + xx) }
        private fun at(q: Int, x: Int, y: Int): Float { val g = bg[q]
            val fy = ((y + .5f) / cell - .5f).coerceIn(0f, gh - 1f); val y0 = fy.toInt(); val y1 = min(gh - 1, y0 + 1); val ty = fy - y0
            val fx = ((x + .5f) / cell - .5f).coerceIn(0f, gw - 1f); val x0 = fx.toInt(); val x1 = min(gw - 1, x0 + 1); val tx = fx - x0
            return (g[y0 * gw + x0] * (1 - tx) + g[y0 * gw + x1] * tx) * (1 - ty) + (g[y1 * gw + x0] * (1 - tx) + g[y1 * gw + x1] * tx) * ty }

        /** Hoeveel donkerder dan het papier eromheen, 0..255. */
        fun ink(px: IntArray): ByteArray { val out = ByteArray(w * h)
            if (white) { for (i in out.indices) out[i] = (255 - lum(px[i])).toByte(); return out }
            val row = FloatArray(w)
            for (y in 0 until h) { if (y % 4 == 0) for (x in 0 until w) row[x] = 255f / max(60f, at(0, x, y)); val o = y * w
                for (x in 0 until w) out[o + x] = (255 - lum(px[o + x]) * row[x]).coerceIn(0f, 255f).toInt().toByte() }
            return out }

        /** De kleur van een gekleurde pixel, gezien op wit papier; 0 als de pixel gewoon grijs of zwart is. */
        fun tint(px: IntArray, x: Int, y: Int): Int { val c = px[y * w + x]
            if (white) return if (span(c) > 45) c else 0
            if (span(c) < 18 && lum(c) < 100) return 0
            // Kleur moet een vlekje vormen, of een duidelijk gekleurde haal: een los flets randje van de scanner telt niet.
            val r = 255 / max(60f, at(1, x, y)); val g = 255 / max(60f, at(2, x, y)); val b = 255 / max(60f, at(3, x, y))
            fun on(c: Int) = (255 shl 24) or (min(255f, (c shr 16 and 255) * r).toInt() shl 16) or (min(255f, (c shr 8 and 255) * g).toInt() shl 8) or min(255f, (c and 255) * b).toInt()
            val o = on(c); if (span(o) <= 28 && lum(o) <= 120) return 0
            var n = 0; var full = 0; for (dy in -2..2 step 2) for (dx in -2..2 step 2) { val xx = x + dx; val yy = y + dy; if (xx in 0 until w && yy in 0 until h) { val q = span(on(px[yy * w + xx])); if (q > 38) n++; if (q > 110) full++ } }
            if (full == 0 && n > 0) for (dy in -1..1) for (dx in -1..1) { val xx = x + dx; val yy = y + dy; if (xx in 0 until w && yy in 0 until h && span(on(px[yy * w + xx])) > 90) full++ }
            // Het lichte randje naast een kleurhaal hoort bij die haal en wordt geen zwart.
            return if ((n >= 4 && span(o) > 45) || (full >= 2 && span(o) > 28) || (full >= 1 && lum(o) > 120)) o else 0 }
        private fun span(c: Int): Int { val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255; return max(r, max(g, b)) - min(r, min(g, b)) }
    }
    private fun lum(c: Int) = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8

    /** Hoe donker is stevige inkt op dit blad? */
    private fun strong(ink: ByteArray): Int { val hist = IntArray(256); for (v in ink) hist[v.toInt() and 255]++
        var total = 0; for (i in 50..255) total += hist[i]; var seen = 0; for (i in 255 downTo 50) { seen += hist[i]; if (seen >= total * .3f) return i }; return 255 }
    /** Hoe onrustig is het papier: het niveau waar zes van de zeven punten papier onder blijven. */
    private fun noise(ink: ByteArray): Int { val hist = IntArray(48); var n = 0; for (v in ink) { val q = v.toInt() and 255; if (q < 48) { hist[q]++; n++ } }
        var s = 0; for (i in hist.indices) { s += hist[i]; if (s > n * .86f) return i }; return 48 }

    /** Voorzichtig: papier wit en inkt donkerder, verder niets. */
    private fun gentle(raw: ByteArray, noise: Int, strong: Int): ByteArray { if (noise < 2 && strong > 235) return raw
        val lo = min(24f, noise * 1.3f + 1f); val hi = max(lo + 60f, strong * .92f); val map = ByteArray(256) { (((it - lo) / (hi - lo)).coerceIn(0f, 1f) * 255).toInt().toByte() }
        return ByteArray(raw.size) { map[raw[it].toInt() and 255] } }

    /** Zachte vervaging van een punt (1-2-1), in twee richtingen. */
    private fun smooth(v: ByteArray, w: Int, h: Int) {
        for (y in 0 until h) { val o = y * w; var p = v[o].toInt() and 255; var c = p
            for (x in 0 until w) { val q = if (x + 1 < w) v[o + x + 1].toInt() and 255 else c; v[o + x] = ((p + 2 * c + q + 2) shr 2).toByte(); p = c; c = q } }
        val up = IntArray(w) { v[it].toInt() and 255 }
        for (y in 0 until h) { val o = y * w; for (x in 0 until w) { val c = v[o + x].toInt() and 255; val q = if (y + 1 < h) v[o + w + x].toInt() and 255 else c; v[o + x] = ((up[x] + 2 * c + q + 2) shr 2).toByte(); up[x] = c } }
    }

    /** Het hoogste ([sign] 1) of laagste (-1) niveau binnen [r] punten, door steeds te verdubbelen. */
    internal fun reach(src: ByteArray, w: Int, h: Int, r: Int, sign: Int): ByteArray {
        val span = 2 * r + 1; val a = src.copyOf(); val flip = if (sign < 0) 255 else 0
        if (flip != 0) for (i in a.indices) a[i] = (255 - (a[i].toInt() and 255)).toByte()
        fun pass(rows: Boolean) { val n = if (rows) h else w; var have = 1
            // Venster [i, i+have) groeit; ter plekke, want er wordt alleen vooruit gelezen.
            while (have < span) { val d = min(have, span - have)
                if (rows) for (y in 0 until n - d) { val o = y * w; val q = o + d * w; for (x in 0 until w) if ((a[q + x].toInt() and 255) > (a[o + x].toInt() and 255)) a[o + x] = a[q + x] }
                else for (y in 0 until h) { val o = y * w; for (x in 0 until n - d) if ((a[o + x + d].toInt() and 255) > (a[o + x].toInt() and 255)) a[o + x] = a[o + x + d] }
                have += d }
            // Schuif het venster terug zodat het om het punt heen ligt.
            if (rows) { for (y in h - 1 downTo r) System.arraycopy(a, (y - r) * w, a, y * w, w) }
            else for (y in 0 until h) System.arraycopy(a, y * w, a, y * w + r, w - r) }
        pass(false); pass(true)
        if (flip != 0) for (i in a.indices) a[i] = (255 - (a[i].toInt() and 255)).toByte()
        return a
    }

    // ---------------------------------------------------------------- kiezen tussen papier en inkt

    /**
     * Legt de rand van elke vorm halverwege tussen het lichtste en donkerste punt vlakbij. Zo blijven gaten in open noten open,
     * worden dikke noten niet dikker, en houdt een vage lijn zijn eigen dikte.
     */
    private fun decide(ink: ByteArray, w: Int, h: Int, staves: List<Staff>, gap: Float, strong: Int, noise: Int): ByteArray {
        val r = max(2, (gap * .27f).roundToInt()); val hi = reach(ink, w, h, r, 1); val lo = reach(ink, w, h, r, -1)
        // Wat overblijft als alles smaller dan een dunne haal is weggehaald. Steekt een punt daar ver bovenuit, dan zit hij op een haal, hoe vaag ook.
        val slim = max(2, (gap * .2f).roundToInt()); val wide = reach(reach(ink, w, h, slim, -1), w, h, slim, 1)
        // Op een wazig blad is een lijn een brede grijze band; daar zou deze proef de waas zelf voor een haal aanzien.
        val band = ArrayList<Int>(); for (s in staves) for (l in s.lines) for (k in 0 until s.size step 7) { val c = l[k].roundToInt(); val x = s.x0 + k; if (c < r + 2 || c >= h - r - 2) continue; val v = ink[c * w + x].toInt() and 255; if (v < 40) continue
            var n = 1; for (z in intArrayOf(1, -1)) { var q = 1; while (q <= r + 1 && (ink[(c + z * q) * w + x].toInt() and 255) * 2 > v) { n++; q++ } }; if (n < gap * .6f) band += n }
        band.sort(); val hazy = band.size > 20 && band[band.size / 2] > max(3f, gap * .26f)
        // Hoe sterk de balklijnen zijn, per vak: waar het blad vaag is mag ook een vaag teken nog meetellen.
        val cell = max(16, (gap * 5).roundToInt()); val gw = (w + cell - 1) / cell; val gh = (h + cell - 1) / cell; val line = FloatArray(gw * gh) { -1f }
        val all = ArrayList<Float>()
        for (s in staves) for (gx in s.x0 / cell..min(gw - 1, s.x1 / cell)) { val v = ArrayList<Float>()
            for (x in max(s.x0, gx * cell)..min(s.x1, gx * cell + cell - 1) step 3) for (l in s.lines) { val y = l[x - s.x0].roundToInt(); if (y in 1 until h - 1) v += max(ink[(y - 1) * w + x].toInt() and 255, max(ink[y * w + x].toInt() and 255, ink[(y + 1) * w + x].toInt() and 255)).toFloat() }
            if (v.size < 5) continue; v.sort(); val q = v[v.size / 3]; all += q
            for (gy in max(0, (s.top - 4 * gap).toInt() / cell)..min(gh - 1, (s.bottom + 4 * gap).toInt() / cell)) { val i = gy * gw + gx; if (line[i] < 0 || q < line[i]) line[i] = q } }
        all.sort(); val usual = if (all.isEmpty()) 100f else all[all.size / 4]
        val floor = FloatArray(gw * gh) { i -> val l = if (line[i] < 0) usual else line[i]; (noise * 1.6f + 18f).coerceIn(26f, max(26f, l * .45f)) }
        // Een grijze veeg van het kopieerapparaat is veel zwakker dan de balklijnen eromheen; een vervaagd teken is ongeveer even zwak.
        val least = FloatArray(gw * gh) { i -> max(noise * 1.3f + 9f, (if (line[i] < 0) usual else line[i]) * .24f) }
        val flat = strong * .2f; val solid = strong * .5f; val out = ByteArray(w * h); val weak = ByteArray(w * h); var todo = IntArray(4096); var n0 = 0
        fun step(v: Int, t: Float, base: Float, d: Float) = ((v - t) / max(8f, min(d * .42f, (t - base) * 1.2f)) + .5f).coerceIn(0f, 1f)
        for (y in 0 until h) { val o = y * w; val g = y / cell * gw
            for (x in 0 until w) { val i = o + x; val m = hi[i].toInt() and 255; val low = floor[g + x / cell]; val v = ink[i].toInt() and 255; val faint = max(least[g + x / cell], low * .5f); if (v < min(faint, low)) continue
                var l = 0f
                if (m >= low) { val n = lo[i].toInt() and 255; val d = (m - n).toFloat(); var t = n + d * .5f; var base = n.toFloat()
                    // Midden in een dikke noot of balk is er geen rand vlakbij: daar beslist het niveau zelf.
                    if (d < flat) { t = solid + (t - solid) * (d / flat); base = min(base, t * .5f) }
                    if (t < low) t = low; l = step(v, t, base, d) }
                // Is er rondom nergens iets lichts, dan is het een dik zwart vlak met korrel erin (meermaatsrust, waardestreep).
                if (!hazy && l < 1 && (lo[i].toInt() and 255) >= strong * .5f && !valley(ink, w, h, x, y, r, gap)) l = 1f
                // Een dunne haal wordt gemeten aan zijn eigen sterkte, niet aan de zwarte noot of stok ernaast.
                val under = wide[i].toInt() and 255
                if (!hazy && l < 1 && under * 5 < v * 3 && x > 0 && y > 0 && x < w - 1 && y < h - 1) { var top = 0; for (dy in -1..1) for (dx in -1..1) top = max(top, ink[i + dy * w + dx].toInt() and 255)
                    val c = max(faint, under + (top - under) * .55f); val q = step(v, c, under.toFloat(), (top - under).toFloat())
                    // Onder de gewone grens telt hij alleen mee als hij vastzit aan inkt die zeker is.
                    if (q > l) { if (v >= low) l = q else if (q > .4f) weak[i] = (q * 255).toInt().toByte() } }
                out[i] = (l * 255).toInt().toByte() } }
        for (i in out.indices) if (weak[i].toInt() != 0 && i >= w + 1 && i < out.size - w - 1) { var hit = false; for (dy in -1..1) for (dx in -1..1) if ((out[i + dy * w + dx].toInt() and 255) > 127) hit = true
            if (hit) { if (n0 == todo.size) todo = todo.copyOf(n0 * 2); todo[n0++] = i } }
        while (n0 > 0) { val i = todo[--n0]; if (weak[i].toInt() == 0) continue; out[i] = max(out[i].toInt() and 255, weak[i].toInt() and 255).toByte(); weak[i] = 0; if (i < w + 1 || i >= out.size - w - 1) continue
            for (dy in -1..1) for (dx in -1..1) { val j = i + dy * w + dx; if (weak[j].toInt() != 0) { if (n0 == todo.size) todo = todo.copyOf(n0 * 2); todo[n0++] = j } } }
        return out
    }

    /** Een grijze kier tussen twee waardestrepen of maatstrepen: een heel lijntje is lichter dan wat er aan beide kanten langs loopt. Bij korrel in een zwart vlak is dat niet zo. */
    private fun valley(ink: ByteArray, w: Int, h: Int, x: Int, y: Int, r: Int, gap: Float): Boolean { val half = max(2, (gap * .45f).roundToInt()); if (x < half + r || y < half + r || x >= w - half - r || y >= h - half - r) return true
        for ((d, side) in arrayOf(1 to w, w to 1)) { fun row(o: Int): Int { var s = 0; for (k in -half..half) s += ink[y * w + x + o * side + k * d].toInt() and 255; return s }
            val all = IntArray(2 * r + 1) { row(it - r) }; var at = 0; for (k in all.indices) if (all[k] < all[at]) at = k
            var a = 0; var b = 0; for (k in 0 until at) a = max(a, all[k]); for (k in at + 1 until all.size) b = max(b, all[k]); if (all[at] < min(a, b) * .82f) return true }
        return false }

    /**
     * Maakt een gestippelde stok, maatstreep of haak weer een geheel. Alleen als de haal dun is, over een flink stuk grotendeels zwart is met ergens een stuk langer dan een punt,
     * en het origineel in de gaatjes nog een zweem inkt heeft. Een echte stippellijn (8va, crescendo) heeft wit tussen de streepjes en blijft zo.
     */
    private fun bridge(v: ByteArray, ink: ByteArray, w: Int, h: Int, staves: List<Staff>, noise: Int) {
        for (s in staves) { val g = s.gap; val x0 = max(3, s.x0 - g.toInt()); val x1 = min(w - 4, s.x1 + g.toInt()); val y0 = max(3, (s.top - 4 * g).toInt()); val y1 = min(h - 4, (s.bottom + 4 * g).toInt())
            // De balklijnen zelf tellen niet mee als bewijs, anders lijken twee stippen onder elkaar een streep.
            val on = BooleanArray(y1 + 1); val half = max(1, (g * .2f).roundToInt())
            for (x in x0..x1) { val c = (x - s.x0).coerceIn(0, s.size - 1); on.fill(false); for (l in s.lines) { val y = l[c].roundToInt(); for (q in y - half..y + half) if (q in 0..y1) on[q] = true }
                stitch(v, ink, x, w, 1, y0, y1, g, g * 2, noise, on) }
            // Liggende halen (haken van triolen) alleen buiten de balk; erin zijn het balklijnen, en die krijgen hun eigen beurt.
            for (y in y0..y1) { if (y > s.top - g * .4f && y < s.bottom + g * .4f) continue; stitch(v, ink, y * w, 1, w, x0, x1, g, g * 1.2f, noise, null) } }
    }

    /** Eén rij of kolom: begint op [o], punten liggen [d] uit elkaar en [side] wijst naar opzij. */
    private fun stitch(v: ByteArray, ink: ByteArray, o: Int, d: Int, side: Int, from: Int, to: Int, g: Float, need: Float, noise: Int, skip: BooleanArray?) {
        val thin = max(3, (g * .32f).roundToInt()); val blank = max(1, (g * .3f).roundToInt()); val low = max(7, noise + 5)
        fun dark(i: Int) = (v[i].toInt() and 255) > 127
        fun slim(i: Int): Boolean { var a = 0; while (a <= thin && i - (a + 1) * side >= 0 && dark(i - (a + 1) * side)) a++; var b = 0; while (b <= thin && i + (b + 1) * side < v.size && dark(i + (b + 1) * side)) b++; return a + b + 1 <= thin }
        fun hint(i: Int, low: Int): Boolean { val c = max(ink[i].toInt() and 255, max(ink[i - side].toInt() and 255, ink[i + side].toInt() and 255)); val e = thin * side; if (i < e || i + e >= ink.size) return false; return c >= low && c * 2 > (ink[i - e].toInt() and 255) + (ink[i + e].toInt() and 255) + low }
        var p = from
        while (p <= to) { if (!dark(o + p * d)) { p++; continue }
            // Loop door zolang er inkt of een zweem is; onthoud de gaten.
            val a = p; var end = p; var black = 0; var narrow = 0; var hint = 0; var hole = 0; var none = 0; var row = 0; var longest = 0; var hint0 = 0; var hole0 = 0; var holes = 0; var mass = 0
            while (p <= to) { val i = o + p * d; if (skip != null && skip[p]) { if (dark(i)) { end = p; hint0 = hint; hole0 = hole } } else if (dark(i)) { black++; mass += ink[i].toInt() and 255; hint0 = hint; hole0 = hole; longest = max(longest, ++row); if (slim(i)) narrow++; end = p; none = 0 } else { if (hint(i, low)) hint++ else none++; if (row > 0 || hole == hole0) holes++; row = 0; if (none > blank) break; hole++ }; p++ }
            val n = end - a + 1; if (n >= need && hole0 > 0 && black >= (black + hole0) * .6f && hint0 >= hole0 * .4f && narrow >= black * .7f && longest > g * .5f) {
                // Hoe zwarter de haal, hoe duidelijker de rest in het gat moet zijn; alleen een haal met veel gaatjes mag er een paar heel witte tussen hebben.
                val pale = mass / black < 110; val rest = max(low, mass / black / (if (skip != null || pale) 8 else 4)); val dots = (skip != null || pale) && holes >= 4
                var q = a; while (q <= end) { if (dark(o + q * d)) { q++; continue }; var z = q; while (!dark(o + z * d)) z++
                    // Aan beide kanten van het gat moet de haal zelf dun zijn, anders zou een kier tussen twee tekens dichtgaan.
                    var seen = 0; for (k in q until z) if (hint(o + k * d, rest)) seen++
                    var ok = z - q <= g * .8f && (seen * 5 >= (z - q) * 3 || dots && z - q <= blank); var u = q - 1; var l = z; if (skip != null) { while (u > a && skip[u]) u--; while (l < end && skip[l]) l++ }
                    for (k in intArrayOf(u, l)) if (skip?.get(k) != true && !slim(o + k * d)) ok = false
                    if (ok) for (k in q until z) v[o + k * d] = 255.toByte(); q = z } }
            p = max(p, end + 1) } }

    // ---------------------------------------------------------------- balklijnen

    /**
     * Meet de lijnen na: precieze hoogte, dikte, en waar het origineel ze bewust weglaat. Geeft true als alle lijnen al volmaakt
     * gelijkmatig zijn; dat kan alleen bij een digitaal blad, en dan hoeft er niets hersteld te worden.
     */
    private fun measure(raw: ByteArray, w: Int, h: Int, staves: List<Staff>): Boolean {
        val rough = ArrayList<Float>(); var free = 0; var gone = 0
        for (s in staves) { val n = s.size; val far = (s.gap * .42f).roundToInt(); val off = Array(5) { FloatArray(n) { Float.NaN } }; val sum = Array(5) { FloatArray(n) { Float.NaN } }
            for ((j, l) in s.lines.withIndex()) for (k in 0 until n) { val x = s.x0 + k; val c = l[k].roundToInt(); if (c - far < 0 || c + far >= h) continue
                // Alleen kolommen waar de lijn vrij loopt: aan beide kanten licht.
                var top = 0; var at = c; for (y in c - far / 2 - 1..c + far / 2 + 1) { val q = raw[y * w + x].toInt() and 255; if (q > top) { top = q; at = y } }
                val e0 = raw[(c - far) * w + x].toInt() and 255; val e1 = raw[(c + far) * w + x].toInt() and 255; val base = min(e0, e1)
                if (max(e0, e1) < 24) { free++; if (top < 24) gone++ }
                if (top < 24 || max(e0, e1) > top * .4f) continue
                var z = 0f; var m = 0f; var wide = 0; for (y in max(c - far, at - far / 2 - 1)..min(c + far, at + far / 2 + 1)) { val q = max(0, (raw[y * w + x].toInt() and 255) - base); z += q; m += q * y; if (q > (top - base) * .5f) wide++ }
                if (z > 0 && wide <= s.gap * .34f + 1) { off[j][k] = m / z - l[k]; sum[j][k] = z / 255f } }
            // Alle lijnen golven samen (papierdoorvoer); elke lijn apart wijkt hoogstens langzaam af.
            val each = Array(5) { j -> calm(off[j], (s.gap * 9).toInt()) }; val both = FloatArray(n) { k -> var a = 0f; var c = 0; for (j in 0..4) if (!off[j][k].isNaN()) { a += off[j][k] - each[j][k]; c++ }; if (c < 2) Float.NaN else a / c }
            val wave = calm(both, (s.gap * 1.6f).toInt(), true); for (j in 0..4) for (k in 0 until n) s.lines[j][k] += each[j][k] + wave[k]
            val good = ArrayList<Float>(); for (j in 0..4) for (k in 0 until n step 2) if (!sum[j][k].isNaN()) good += sum[j][k]
            if (good.size < 20) { rough += 1f; continue }
            // Onregelmatigheid per lijn (lijn 1 en 2 kunnen op een digitaal blad anders op het raster vallen).
            for (j in 0..4) { val g = sum[j].filter { !it.isNaN() }.sorted(); if (g.size < 20) { continue }; val mid = g[g.size / 2]; rough += (g[(g.size * .9f).toInt()] - g[(g.size * .1f).toInt()]) / max(.3f, mid) }
        }
        rough.sort(); return rough.size >= 5 && gone < free * .04f && rough[(rough.size * .7f).toInt()] < .06f
    }

    /** Zoekt stukken waar de hele balk met scherpe randen ophoudt en weer begint (wit vlak achter tekst, sprong naar het coda). */
    private fun holes(raw: ByteArray, w: Int, h: Int, s: Staff, strong: Int) { val n = s.size; val count = IntArray(n); val far = max(2, (s.gap * .2f).roundToInt())
        for (l in s.lines) for (k in 0 until n) { val c = l[k].roundToInt(); var top = 0; for (y in max(0, c - far)..min(h - 1, c + far)) top = max(top, raw[y * w + s.x0 + k].toInt() and 255); if (top > strong * .15f) count[k]++ }
        val edge = (s.gap * .8f).toInt(); var k = 0
        while (k < n) { if (count[k] > 1) { k++; continue }; var e = k; while (e < n && count[e] <= 1) e++
            if (e - k > s.gap * 1.5f && k > edge && e < n - edge && count.slice(k - edge until k).count { it >= 4 } > edge * .7f && count.slice(e until e + edge).count { it >= 4 } > edge * .7f) { val o = s.open ?: BooleanArray(n).also { s.open = it }; for (q in k until e) o[q] = true }
            k = e } }

    /** Vloeiende lijn door metingen met gaten: eerst de middelste waarde per vakje (tegen uitschieters), dan glad. Met [shy] weegt een plek met weinig metingen minder, en gaat de lijn daar naar nul. */
    private fun calm(v: FloatArray, r: Int, shy: Boolean = false): FloatArray { val bin = max(2, r / 4); val n = (v.size + bin - 1) / bin; val mid = FloatArray(n) { Float.NaN }; val seen = FloatArray(n) { 1f }; val buf = FloatArray(bin)
        for (b in 0 until n) { var c = 0; for (k in b * bin until min(v.size, (b + 1) * bin)) if (!v[k].isNaN()) buf[c++] = v[k]; if (c >= max(1, bin / 5)) { buf.sort(0, c); mid[b] = buf[c / 2] }; if (shy) seen[b] = min(1f, c * 2f / bin) }
        val soft = FloatArray(n); for (b in 0 until n) { var a = 0f; var c = 0f; var all = 0f; var q = 4; while (c == 0f && q < 4 * n) { for (d in -q..q) { val i = b + d; if (i !in 0 until n) continue; val g = 1f - abs(d) / (q + 1f); all += g; if (!mid[i].isNaN()) { a += mid[i] * g * seen[i]; c += g * seen[i] } }; q *= 3; if (shy) break }; soft[b] = if (c > 0) a / (if (shy) max(c, all * .7f) else c) else 0f }
        return FloatArray(v.size) { k -> val f = ((k + .5f) / bin - .5f).coerceIn(0f, n - 1f); val i = f.toInt(); val j = min(n - 1, i + 1); soft[i] + (soft[j] - soft[i]) * (f - i) } }

    /** Vervangt elke balklijn waar hij vrij loopt door een strakke lijn van vaste dikte. Bij een noot, sleutel of boog blijft alles staan. */
    private fun rule(v: ByteArray, w: Int, h: Int, s: Staff) {
        fun at(x: Int, y: Int) = if (y in 0 until h) v[y * w + x].toInt() and 255 else 0
        val far = (s.gap * .45f).roundToInt(); val n = s.size
        val sum = ArrayList<Float>(); val lo = Array(5) { IntArray(n) }; val hi = Array(5) { IntArray(n) { -1 } }
        for ((j, l) in s.lines.withIndex()) for (k in 0 until n) { val x = s.x0 + k; val c = l[k].roundToInt()
            var y = -1; for (d in intArrayOf(0, 1, -1, 2, -2)) if (at(x, c + d) > 100) { y = c + d; break }; if (y < 0) { lo[j][k] = 1; hi[j][k] = 0; continue }
            var a = y; while (a > c - far && at(x, a - 1) > 24 && at(x, a - 1) <= at(x, a) + 40) a--; var b = y; while (b < c + far && at(x, b + 1) > 24 && at(x, b + 1) <= at(x, b) + 40) b++
            lo[j][k] = a; hi[j][k] = b
            if (k % 4 == 0 && b - a < far && at(x, a - 1) < 25 && at(x, b + 1) < 25) { var z = 0f; for (q in a..b) z += at(x, q) / 255f; sum += z } }
        if (sum.size > 20) { sum.sort(); s.thick = sum[sum.size / 2].coerceIn(max(1.1f, s.gap * .07f), max(1.8f, s.gap * .3f)) }
        val th = s.thick; val thick = max(.9f, s.gap * .08f); val shift = max(.7f, s.gap * .06f); val state = ByteArray(n)
        // Op een kleine balk is een waardestreep maar een punt dikker dan een lijn: vanaf hier telt het als teken.
        val beam = max(th * 1.15f, s.gap * .4f)
        for ((j, l) in s.lines.withIndex()) {
            for (k in 0 until n) { val x = s.x0 + k; val c = l[k] + .5f; val a = lo[j][k]; val b = hi[j][k]; if (b < a) { state[k] = 1; continue }
                // Een losse lijn: dun genoeg, en precies om het midden. Alles wat dikker is of ernaast ligt hoort bij een teken (een boog die de lijn raakt).
                var z = 0f; var m = 0f; for (y in a..b) { val q = at(x, y) / 255f; z += q; m += q * (y + .5f) }; val free = at(x, a - 1) < 25 && at(x, b + 1) < 25; val off = abs(m / max(.1f, z) - c)
                state[k] = if (!free) 0 else if (z <= min(beam, th + thick) && off <= shift) 1 else if (z <= min(beam, max(th * 1.5f, th + thick * 2)) && off <= shift * 2) 2 else 0 }
            // Een iets dikker of verschoven stukje is een rafel als het kort is met aan beide kanten vrije lijn, of juist langer dan elk teken dat zo dun is (de balkjes van een kruis zijn kort en staan tegen stokjes).
            // Loopt er vlak naast de lijn iets door (de punt van een boog die de lijn kruist), dan is het geen rafel.
            fun linked(q: Int): Boolean { if (q !in 0 until n || hi[j][q] < lo[j][q]) return false; val x = s.x0 + q; for (d in 1..3) if (at(x, lo[j][q] - d) > 100 || at(x, hi[j][q] + d) > 100) return true; return false }
            var k = 0; while (k < n) { if (state[k].toInt() != 2) { k++; continue }; var e = k; while (e < n && state[e].toInt() == 2) e++
                val ragged = e - k > s.gap * 1.8f || e - k < s.gap * .8f && (k == 0 || state[k - 1].toInt() == 1) && (e == n || state[e].toInt() == 1) && !linked(k - 1) && !linked(k - 2) && !linked(e) && !linked(e + 1); for (q in k until e) state[q] = if (ragged) 1 else 0; k = e }
            // Een teken dat schuin de lijn in loopt houdt ook zijn laatste stukje: ga door zolang er aan die kant nog iets uitsteekt.
            fun over(q: Int, up: Boolean) = hi[j][q] >= lo[j][q] && (if (up) at(s.x0 + q, (l[q] + .5f - th / 2 - .6f).toInt()) else at(s.x0 + q, (l[q] + .5f + th / 2 + .6f).toInt())) > 130
            for (step in intArrayOf(1, -1)) for (up in booleanArrayOf(true, false)) { var q = if (step > 0) 0 else n - 1; var left = 0
                while (q in 0 until n) { if (state[q].toInt() == 0) left = s.gap.toInt() else if (left > 0 && over(q, up)) { state[q] = 3; left-- } else left = 0; q += step } }
            for (q in 0 until n) if (state[q].toInt() == 1) for (y in max(0, lo[j][q])..min(h - 1, hi[j][q])) v[y * w + s.x0 + q] = 0
        }
        for (l in s.lines) for (k in 0 until n) { if (s.open?.get(k) == true) continue; val x = s.x0 + k; val c = l[k] + .5f; val a = c - th / 2; val b = c + th / 2
            for (y in max(0, a.toInt())..min(h - 1, b.toInt())) { val part = (min(b, y + 1f) - max(a, y.toFloat())).coerceIn(0f, 1f); val i = y * w + x; v[i] = max(v[i].toInt() and 255, (part * 255).toInt()).toByte() } }
    }

    // ---------------------------------------------------------------- stof

    /** Haalt losse stofjes weg, en strepen die tegen de rand van de pagina zitten. Staccatopunten zijn groter en blijven. */
    private fun dust(v: ByteArray, raw: ByteArray, ink: ByteArray, w: Int, h: Int, staves: List<Staff>, gap: Float, strong: Int, pageW: Float, pageH: Float, ox: Float, oy: Float) {
        val seen = BooleanArray(v.size); var stack = IntArray(4096); val small = gap * gap * .05f; val spots = ArrayList<IntArray>(); val kept = ArrayList<ByteArray>()
        fun dark(i: Int): Boolean = (v[i].toInt() and 255) >= 60
        val area = floatArrayOf(staves.minOf { it.x0 } - 2 * gap, staves.minOf { it.top } - 6 * gap, staves.maxOf { it.x1 } + 2 * gap, staves.maxOf { it.bottom } + 6 * gap)
        for (start in v.indices) {
            if (seen[start] || !dark(start)) continue
            var top = 0; var size = 0; stack[top++] = start; seen[start] = true; var x0 = w; var x1 = 0; var y0 = h; var y1 = 0; var mass = 0; var top0 = 0; var top1 = 0
            // De stapel blijft staan als lijst van alle punten in dit vlekje.
            while (size < top) { val i = stack[size++]; val x = i % w; val y = i / w; val z = raw[i].toInt() and 255; mass += z; if (z > top0) top0 = z; top1 = max(top1, ink[i].toInt() and 255)
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                for (dy in -1..1) for (dx in -1..1) { val xx = x + dx; val yy = y + dy; if (xx in 0 until w && yy in 0 until h) { val j = yy * w + xx; if (!seen[j] && dark(j)) { seen[j] = true; if (top == stack.size) stack = stack.copyOf(top * 2); stack[top++] = j } } } }
            val bw = x1 - x0 + 1; val bh = y1 - y0 + 1
            val side = x1 + ox < pageW * .025f || x0 + ox > pageW * .975f; val end = y1 + oy < pageH * .018f || y0 + oy > pageH * .982f
            // Alleen lange dunne strepen in de uiterste rand; tekst en potlood in de kantlijn blijven altijd staan.
            val edge = (side && bh > bw * 6 && bh > pageH * .02f) || (end && bw > bh * 6 && bw > pageW * .03f)
            // Korrel: losse zwarte puntjes van een punt breed, ook als ze samen een streep lijken te vormen. In een echte haal raken de punten elkaar.
            fun loose(): Boolean { var c = 0; var n = 0; for (k in 0 until size) { val i = stack[k]; if ((raw[i].toInt() and 255) * 2 <= top0) continue; c++; val x = i % w; val y = i / w
                for (dy in -1..1) for (dx in -1..1) if ((dx != 0 || dy != 0) && x + dx in 0 until w && y + dy in 0 until h && (raw[i + dy * w + dx].toInt() and 255) * 3 > top0) n++ }; return n < c * 1.2f }
            val grain = top0 > strong * .7f && top1 < strong * .45f && (max(bw, bh) < gap * 3 || y1 < area[1] || y0 > area[3] || x1 < area[0] || x0 > area[2]) && loose()
            // Een stippelstreep van de scanner niet tot een dichte streep maken: die blijft zoals hij was.
            fun dotted(): Boolean { if (bh > gap * .35f || bw < gap * .5f) return false; val top = IntArray(bw); for (k in 0 until size) { val i = stack[k]; val x = i % w - x0; top[x] = max(top[x], raw[i].toInt() and 255) }; return top.count { it * 5 < top0 * 2 } > bw * .4f }
            if (edge || grain) for (k in 0 until size) v[stack[k]] = 0
            else if (dotted()) for (k in 0 until size) v[stack[k]] = raw[stack[k]]
            else if (mass / (strong * 1f) < small && max(bw, bh) < gap * .6f) { spots += IntArray(size + 1) { if (it == 0) (y0 * w + x0) else stack[it - 1] }; kept += ByteArray(size) { v[stack[it]] } }
        }
        // Een klein vlekje vlak bij iets groters is een punt op een i of achter een noot; alleen los stof gaat weg.
        for (c in spots) for (k in 1 until c.size) v[c[k]] = 0
        val reach = max(4, (gap * .8f).roundToInt()); val back = spots.map { c -> val x = c[0] % w; val y = c[0] / w
            (max(0, y - reach)..min(h - 1, y + reach + 3)).any { yy -> (max(0, x - reach)..min(w - 1, x + reach + 3)).any { xx -> dark(yy * w + xx) } } }
        spots.forEachIndexed { n, c -> if (back[n]) for (k in 1 until c.size) v[c[k]] = kept[n][k - 1] }
        // Zachte randjes horen bij een noot; zonder donkere buur is het grijs dat weg mag.
        for (i in v.indices) if (!seen[i] && v[i].toInt() != 0) { val x = i % w
            if (!((x > 0 && dark(i - 1)) || (x < w - 1 && dark(i + 1)) || (i >= w && dark(i - w)) || (i + w < v.size && dark(i + w)))) v[i] = 0 }
    }
}
