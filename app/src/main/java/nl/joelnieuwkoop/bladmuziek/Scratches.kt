package nl.joelnieuwkoop.bladmuziek

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Strepen van de scanner die dwars over het blad lopen: rijen heel kleine puntjes en streepjes, precies op een lijn. En wat er voorbij de rand van
 * het papier nog meekwam, zoals stukjes balk van het blad ernaast. Dit gebeurt voor al het andere, want het hoort nergens bij: [Guard] zou het anders terugzetten.
 * Een puntje telt alleen als het los staat en dunner is dan een balklijn hoort te zijn; een punt achter een noot, een 8va-streep of een crescendo is dikker.
 */
internal object Scratches {
    /** Een los streepje: van [a] tot [b] langs de streep, van [c] tot [d] dwars erop. */
    private class Bit(val a: Int, val b: Int, val c: Int, val d: Int, val runs: IntArray) { val mid get() = (c + d) / 2f; val at get() = (a + b) / 2f; var gone = false }
    /** Een gevonden streep, als punten met hun hoogte. */
    private class Chain(val bits: List<Bit>) { val a = bits.first().a; val b = bits.last().b
        fun height(x: Float): Float { val i = bits.binarySearchBy(x) { it.at }.let { if (it < 0) -it - 1 else it }; val p = bits.subList(max(0, i - 4), min(bits.size, i + 4)); return p.map { it.mid }.sorted()[p.size / 2] } }

    /** Wist de strepen uit [v]; geeft terug hoeveel punten er weg zijn. */
    fun wipe(v: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>, noise: Int): Int {
        if (staves.isEmpty()) return 0
        val g = staves.map { it.gap }.sorted()[staves.size / 2]; if (g < 7) return 0; val dark = max(48, noise * 2 + 20)
        // Hoe ver de meeste balken lopen; eentje die doorloopt in rommel aan de rand telt niet.
        val x0 = staves.map { it.x0 }.sorted()[staves.size / 4]; val x1 = staves.map { it.x1 }.sorted()[staves.size * 3 / 4]
        fun line(x: Int, y: Float) = staves.any { s -> x >= s.x0 - 2 * g && x <= s.x1 + 2 * g && s.lines.any { abs(it[(x - s.x0).coerceIn(0, s.size - 1)] - y) < .3f * g } }
        var n = 0; var streak = false
        val flat = bits(v, w, h, false, dark, max(2, (.2f * g).roundToInt()))
        // Twee keer: ligt er een streep vlak naast een andere, dan komt die tevoorschijn als de eerste weg is.
        for (round in 0..1) { val rows = chains(flat, g, 10, false) { !line(it.at.toInt(), it.mid) }
            // Vijf evenwijdige rijen op balkafstand zijn een vage balk die niet herkend is.
            val lines = rows.filter { r -> val m = (r.a + r.b) / 2f; val y = r.height(m); rows.count { o -> o !== r && o.a < m && o.b > m && (1..4).any { k -> abs(abs(o.height(m) - y) - k * g) < .15f * g } } < 3 }
            for (r in lines) { if (even(r.bits, g)) continue; streak = true; n += drop(v, w, flat, r, g) { !line(it.at.toInt(), it.mid) }; n += stuck(v, w, h, r, g, dark) { x, y -> line(x, y) } } }
        // Boven en onder de muziek mag een streep ook uit langere, rafelige stukken bestaan: dat is de rand van het papier.
        val top = staves.minOf { it.top } - 8 * g; val end = staves.maxOf { it.bottom } + 8 * g
        for (l in long(bits(v, w, h, false, dark, max(3, (.42f * g).roundToInt())), g, w) { it.mid < top || it.mid > end }.let { all -> all.filter { l ->
            // Veel lijnen vlak boven elkaar is een vlak of een tekening, geen streep.
            all.count { o -> o !== l && o[0].a < l.last().b && o.last().b > l[0].a && abs(o[o.size / 2].mid - l[l.size / 2].mid) < 1.5f * g } < 3 } }) if (!even(l, g)) for (b in l) n += erase(v, w, b)
        val side = bits(v, w, h, true, dark, max(3, (.42f * g).roundToInt())); val columns = chains(side, g, 14, true) { it.mid < x0 - 2 * g || it.mid > x1 + 1.5f * g }
        if (columns.sumOf { it.b - it.a } > h * .1f) streak = true
        for (c in columns) n += drop(v, w, side, c, g) { it.mid < x0 - 1.5f * g || it.mid > x1 + g }
        for (right in listOf(false, true)) { n += beyond(v, w, h, columns.filter { if (right) it.bits[0].mid > w * .94f else it.bits[0].mid < w * .06f }, right, g, dark)
            // Een korrelige rand: veel losse kruimels onder elkaar, zonder iets groters ertussen.
            val near = side.filter { !it.gone && it.b - it.a < 1.5f * g && if (right) it.c > max(x1 + 2 * g, w * .95f) else it.d < min(x0 - 2 * g, w * .05f) }.sortedBy { it.a }
            for ((i, b) in near.withIndex()) { var c = 0; var j = i - 1; while (j >= 0 && b.a - near[j].b < 2.5f * g) { c++; j-- }; j = i + 1; while (j < near.size && near[j].a - b.b < 2.5f * g) { c++; j++ }; if (c >= 6) n += erase(v, w, b) } }
        if (n < 12 * g) return n
        n += rim(v, w, h, staves, g, dark)
        // Zo'n scanner strooit ook losse puntjes van een of twee punten groot. Daar is geen enkel muziekteken zo klein.
        if (streak) for (b in flat) if (!b.gone && b.b - b.a < .16f * g && b.d - b.c < .16f * g && !line(b.a, b.mid)) { val r = (.35f * g).roundToInt(); var free = true
            for (y in max(0, b.c - r)..min(h - 1, b.d + r)) for (x in max(0, b.a - r)..min(w - 1, b.b + r)) if ((y < b.c || y > b.d || x < b.a || x > b.b) && (v[y * w + x].toInt() and 255) >= dark) free = false
            if (free) n += erase(v, w, b) }
        return n
    }

    /** Even lange streepjes met even grote gaten zijn getekend: een pedaal- of octaaflijn, of de streepjes achter rall. en cresc. */
    private fun even(l: List<Bit>, g: Float): Boolean {
        if (l.size < 4) return false; val size = l.map { it.b - it.a + 1 }.sorted()[l.size / 2]; val gaps = l.zipWithNext { a, b -> b.a - a.b }; val gap = gaps.sorted()[gaps.size / 2]; if (size < .3f * g) return false
        return l.count { abs(it.b - it.a + 1 - size) <= max(1.5f, size * .2f) } >= l.size * .8f && gaps.count { abs(it - gap) <= max(1.5f, gap * .25f) } >= gaps.size * .75f
    }

    /** Alle losse dunne streepjes. [stand]: staand in plaats van liggend. */
    private fun bits(v: ByteArray, w: Int, h: Int, stand: Boolean, dark: Int, thin: Int): List<Bit> {
        val len = if (stand) h else w; val wide = if (stand) w else h
        fun on(p: Int, q: Int) = (v[if (stand) p * w + q else q * w + p].toInt() and 255) >= dark
        val out = ArrayList<Bit>(); val seen = BooleanArray(w * h); var stack = IntArray(256)
        for (p in 0 until len) for (q in 0 until wide) { if (seen[q * len + p] || !on(p, q)) continue
            var top = 0; var k = 0; stack[top++] = q * len + p; seen[q * len + p] = true; var a = p; var b = p; var c = q; var d = q
            while (k < top) { val i = stack[k++]; val x = i % len; val y = i / len; a = min(a, x); b = max(b, x); c = min(c, y); d = max(d, y)
                for (yy in max(0, y - 1)..min(wide - 1, y + 1)) for (xx in max(0, x - 1)..min(len - 1, x + 1)) { val j = yy * len + xx; if (!seen[j] && on(xx, yy)) { seen[j] = true; if (top == stack.size) stack = stack.copyOf(top * 2); stack[top++] = j } } }
            if (d - c + 1 <= thin + (b - a) * .03f) out += Bit(a, b, c, d, IntArray(top) { val i = stack[it]; if (stand) i % len * w + i / len else i }) }
        return out.sortedBy { it.at }
    }

    /** Rijgt puntjes op dezelfde hoogte aan elkaar tot strepen. */
    private fun chains(all: List<Bit>, g: Float, least: Int, edge: Boolean, ok: (Bit) -> Boolean): List<Chain> {
        val fine = max(2f, .16f * g); val dots = all.filter { !it.gone && it.d - it.c + 1 <= fine && it.b - it.a < 1.2f * g && ok(it) }; if (dots.size < least) return emptyList()
        val next = IntArray(dots.size) { -1 }; val first = BooleanArray(dots.size) { true }
        for (i in dots.indices) { var best = -1; var off = 9f; var j = i + 1
            while (j < dots.size && dots[j].at - dots[i].at < 3.5f * g) { val dy = abs(dots[j].mid - dots[i].mid); val far = dy + (dots[j].at - dots[i].at) / (3.5f * g) * .8f; if (dy <= 1.1f && first[j] && far < off) { best = j; off = far }; j++ }
            if (best >= 0) { next[i] = best; first[best] = false } }
        val out = ArrayList<Chain>()
        for (i in dots.indices) { if (!first[i]) continue; val l = ArrayList<Bit>(); var j = i; while (j >= 0) { l += dots[j]; j = next[j] }
            if (l.size < least || l.last().b - l[0].a < 9 * g) continue; val c = Chain(l)
            // Vlak boven en onder een streep is het leeg; in een korrelig of grijs vlak liggen overal puntjes.
            if (edge) { out += c; continue }
            var near = 0; for (d in dots) if (d.a >= c.a && d.b <= c.b) { val o = abs(d.mid - c.height(d.at)); if (o > 2.5f && o < .8f * g) near++ }
            if (near > l.size * 1.3f) continue
            out += c }
        return out
    }

    /** Wist een streep, met de langere stukken ertussen en in het verlengde. */
    private fun drop(v: ByteArray, w: Int, all: List<Bit>, c: Chain, g: Float, ok: (Bit) -> Boolean): Int {
        val y0 = c.height(c.a.toFloat()); val y1 = c.height(c.b.toFloat()); var n = 0
        fun on(b: Bit, y: Float) = abs(b.c - y) <= 2.2f && abs(b.d - y) <= 2.2f
        fun gone(b: Bit) { n += erase(v, w, b) }
        for (b in all) if (!b.gone && b.b >= c.a && b.a <= c.b && ok(b) && on(b, c.height(b.at)) && (b.b - b.a < 6 * g || on(b, c.height(b.a.toFloat())) || on(b, c.height(b.b.toFloat())))) gone(b)
        // In het verlengde: zolang er om de zoveel nog een stukje op dezelfde lijn ligt.
        var x = c.b.toFloat(); var y = y1; for (b in all) if (b.a > c.b && !b.gone) { if (b.a - x > 25 * g) break; if (ok(b) && abs(b.mid - y) <= (if (b.b - b.a > 2 * g) 3f else 2.2f) && b.d - b.c < 5) { x = b.b.toFloat(); y += (b.mid - y) * .3f; gone(b) } }
        x = c.a.toFloat(); y = y0; for (b in all.asReversed()) if (b.b < c.a && !b.gone) { if (x - b.b > 25 * g) break; if (ok(b) && abs(b.mid - y) <= (if (b.b - b.a > 2 * g) 3f else 2.2f) && b.d - b.c < 5) { x = b.a.toFloat(); y += (b.mid - y) * .3f; gone(b) } }
        return n
    }

    private fun erase(v: ByteArray, w: Int, b: Bit): Int { if (b.gone) return 0; b.gone = true
        for (i in b.runs) for (dy in -1..1) for (dx in -1..1) { val j = i + dy * w + dx; if (j in v.indices && ((v[j].toInt() and 255) < 48 || (dx == 0 && dy == 0))) v[j] = 0 }; return b.runs.size }

    /** Lijnen van losse langere stukken, samen minstens een kwart van het blad breed en op veel plekken onderbroken. */
    private fun long(all: List<Bit>, g: Float, w: Int, ok: (Bit) -> Boolean): List<List<Bit>> {
        val l = all.filter { !it.gone && ok(it) }; val used = HashSet<Bit>(); val out = ArrayList<List<Bit>>()
        for (s in l) { if (s in used) continue; val mine = arrayListOf(s); var last = s
            for (b in l) { if (b.a <= last.b || b in used) continue; if (b.a - last.b > 4 * g) break; if (abs(b.mid - last.mid) <= 2.5f + (b.b - last.a) * .012f) { mine += b; last = b } }
            if (mine.size >= 5 && last.b - s.a > w * .06f && (last.b - s.a > w * .25f || mine.count { it.b - it.a < g } >= 5)) { out += mine; used += mine } }
        return out
    }

    /** Stukken van de streep die aan een kader of stok vastzitten: lang, dun en precies op de lijn. Een hulplijntje is daar te kort voor. */
    private fun stuck(v: ByteArray, w: Int, h: Int, c: Chain, g: Float, dark: Int, line: (Int, Float) -> Boolean): Int {
        val from = max(0, (c.a - 30 * g).toInt()); val to = min(w - 1, (c.b + 30 * g).toInt()); val hit = IntArray(to - from + 1) { -1 }; val size = IntArray(to - from + 1)
        fun look(x: Int, y: Float): Float { if (line(x, y)) return y
            for (o in intArrayOf(0, -1, 1, -2, 2)) { val q = y.roundToInt() + o; if (q !in 0 until h || (v[q * w + x].toInt() and 255) < dark) continue
                var a = q; while (a > 0 && (v[(a - 1) * w + x].toInt() and 255) >= dark) a--; var b = q; while (b < h - 1 && (v[(b + 1) * w + x].toInt() and 255) >= dark) b++
                if (b - a < max(3f, .3f * g)) { hit[x - from] = a; size[x - from] = b - a + 1; return y + ((a + b) / 2f - y) * .15f }; break }
            return y }
        for (x in max(from, c.a)..min(to, c.b)) look(x, c.height(x.toFloat()))
        // Voorbij het gevonden stuk loopt de streep vaak heel licht schuin door.
        var y = c.height(c.a.toFloat()); for (x in c.a - 1 downTo from) y = look(x, y); y = c.height(c.b.toFloat()); for (x in c.b + 1..to) y = look(x, y)
        var n = 0; var x = 0; while (x < hit.size) { if (hit[x] < 0) { x++; continue }; val s = x; while (x < hit.size && hit[x] >= 0 && (x == s || abs(hit[x] - hit[x - 1]) <= 2)) x++
            if (x - s < 5 * g) continue; for (k in s until x) for (q in max(0, hit[k] - 1)..min(h - 1, hit[k] + size[k])) { v[q * w + from + k] = 0; n++ } }
        return n
    }

    /** Kleine of platte restjes in de uiterste rand van een blad met strepen, met niets van de muziek of tekst in de buurt. */
    private fun rim(v: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>, g: Float, dark: Int): Int {
        val up = (h * .04f).toInt(); val down = (h * .985f).toInt(); val lo = (w * .03f).toInt(); val hi = (w * .97f).toInt(); var n = 0; val seen = BooleanArray(w * h); var stack = IntArray(256)
        fun on(i: Int) = (v[i].toInt() and 255) >= dark
        fun outer(x: Int, y: Int) = y < up || y > down || x < lo || x > hi
        val small = ArrayList<IntArray>(); val box = ArrayList<IntArray>(); val letters = ArrayList<IntArray>()
        for (s in 0 until w * h) { if (!outer(s % w, s / w) || seen[s] || !on(s)) continue
            var top = 0; var k = 0; stack[top++] = s; seen[s] = true; var x0 = s % w; var x1 = x0; var y0 = s / w; var y1 = y0
            while (k < top) { val i = stack[k++]; val x = i % w; val y = i / w; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) { val j = yy * w + xx; if (!seen[j] && on(j)) { seen[j] = true; if (top == stack.size) stack = stack.copyOf(top * 2); stack[top++] = j } } }
            // Iets ter grootte van een letter of cijfer blijft, en alles wat er vlak naast staat ook: een l, een i of een streepje.
            // Een lange dunne haal is geen letter, en wat tegen de zijkant van het papier plakt ook niet.
            val slim = min(x1 - x0, y1 - y0); val far = max(x1 - x0, y1 - y0); val stuck = x1 < w * .025f || x0 > w * .975f
            if (slim >= .45f * g && !(slim < .9f * g && far > 6 * slim) && !(stuck && slim < 1.2f * g)) letters += intArrayOf(x0, y0, x1, y1) else { small += stack.copyOf(top); box += intArrayOf(x0, y0, x1, y1) } }
        val r = (2.5f * g).toInt()
        for ((i, b) in box.withIndex()) { val (x0, y0, x1, y1) = b
            if (letters.any { it[0] - r < x1 && it[2] + r > x0 && it[1] - g < y1 && it[3] + g > y0 }) continue
            if (staves.any { y1 > it.top - 4 * g && y0 < it.bottom + 4 * g && x1 > it.x0 - 2 * g && x0 < it.x1 + g }) continue
            var free = true
            for (y in max(0, y0 - r)..min(h - 1, y1 + r)) for (x in max(0, x0 - r)..min(w - 1, x1 + r)) if (!outer(x, y) && on(y * w + x)) free = false
            if (free) for (q in small[i]) for (dy in -1..1) for (dx in -1..1) { val j = q + dy * w + dx; if (j in v.indices && (!on(j) || (dx == 0 && dy == 0))) { if (on(j)) n++; v[j] = 0 } } }
        return n
    }

    /** Loopt er een lange streep langs de rand van het blad, dan is dat de rand van het papier. Wat daar voorbij ligt hoort niet bij dit blad. */
    private fun beyond(v: ByteArray, w: Int, h: Int, edge: List<Chain>, right: Boolean, g: Float, dark: Int): Int {
        if (edge.sumOf { it.b - it.a } < h * .15f) return 0
        val d = if (right) 1 else -1; val at = IntArray(h); val list = edge.sortedBy { it.a }
        for (y in 0 until h) { val c = list.minBy { if (y < it.a) it.a - y else if (y > it.b) y - it.b else 0 }; at[y] = (c.height(y.toFloat().coerceIn(c.a.toFloat(), c.b.toFloat())) - d * .45f * g).roundToInt().coerceIn(0, w - 1) }
        fun on(x: Int, y: Int) = x in 0 until w && (v[y * w + x].toInt() and 255) >= dark
        // Loopt er muziek door tot over de rand, dan blijft alles staan.
        var cross = 0; for (y in 0 until h) if ((0..(1.5f * g).toInt()).all { on(at[y] - d * it, y) } && (0..(.5f * g).toInt()).all { on(at[y] + d * it, y) }) cross++
        if (cross > 4) return 0
        var n = 0; for (y in 0 until h) { var x = at[y]; while (x in 0 until w) { if (v[y * w + x].toInt() != 0) { if (on(x, y)) n++; v[y * w + x] = 0 }; x += d } }
        return n
    }
}
