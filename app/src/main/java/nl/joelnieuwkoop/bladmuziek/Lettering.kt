package nl.joelnieuwkoop.bladmuziek

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Een gedrukt teken als vorm. Punten in balkafstanden, met het midden op 0,0; [w] en [h] zijn de maten. */
class Glyph(val text: String, val path: String, val w: Float, val h: Float, /** De vorm op een raster van 16 bij 16, om tekens te vergelijken. */ val mask: ByteArray) {
    private val soft = soft(mask)
    /** Hoe goed twee vormen op elkaar lijken, van 0 tot 1. Iets vervaagd, want een halve punt verschoven is nog steeds dezelfde letter. */
    fun like(o: Glyph): Float { var a = 0f; var b = 0f; var ab = 0f; for (i in soft.indices) { val x = soft[i]; val y = o.soft[i]; a += x * x; b += y * y; ab += x * y }; return if (a == 0f || b == 0f) 0f else ab / kotlin.math.sqrt(a * b) }
    private fun soft(m: ByteArray) = FloatArray(256) { i -> var s = 0f; for (dy in -1..1) for (dx in -1..1) { val x = i % 16 + dx; val y = i / 16 + dy; if (x in 0..15 && y in 0..15) s += (m[y * 16 + x].toInt() and 255) * (2 - abs(dx)) * (2 - abs(dy)) }; s / 4080f }
}

/**
 * Zoekt in een blad op hoe de tekens daar gedrukt staan, zodat een gestempelde mf of rit. er net zo uitziet als die van de uitgever.
 * Gewone Kotlin, zodat het op de Mac te testen is op echte bladen.
 */
internal object Lettering {
    private const val N = 16
    /** Leesfouten die bij deze tekens vaak voorkomen. */
    private val alias = mapOf("nf" to "mf", "ngf" to "mf", "mgf" to "mf", "myf" to "mf", "inf" to "mf", "rnf" to "mf", "mf." to "mf", "P" to "p", "PP" to "pp", "Pp" to "pp", "MP" to "mp", "Inp" to "mp", "|mp" to "mp", "|pp" to "pp")
    val dynamics = listOf("pp", "p", "mp", "mf", "f", "ff"); val terms = listOf("cresc.", "dim.", "rit.", "a tempo")

    /** Alle tekens op dit blad die ook als stempel bestaan. */
    fun find(level: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>, words: List<Word>): List<Glyph> {
        if (staves.isEmpty()) return emptyList(); val g = staves.map { it.gap }.sorted()[staves.size / 2]; val out = ArrayList<Glyph>()
        val top = staves.minOf { it.top } - 6 * g; val end = staves.maxOf { it.bottom } + 6 * g
        for ((i, q) in words.withIndex()) { if (abs(q.angle) > 6 || (q.y0 + q.y1) / 2 !in top..end) continue
            var t = q.text.trim(); var x1 = q.x1; t = alias[t] ?: t
            if (t.lowercase() == "a" && words.getOrNull(i + 1)?.let { it.line == q.line && it.text.lowercase().startsWith("tempo") } == true) { t = "a tempo"; x1 = words[i + 1].x1 }
            else if (t !in dynamics) t = terms.firstOrNull { it == t || it == "$t." } ?: continue
            cut(level, w, h, staves, g, t, floatArrayOf(q.x0, q.y0, x1, q.y1), t in terms)?.takeIf { t in terms || score(it) >= .84f }?.let { out += it } }
        return out + scan(level, w, h, staves, g, words)
    }

    /** Hoe breed elk teken is ten opzichte van zijn hoogte, en hoe hoog in balkafstanden. */
    private val shape = mapOf("f" to (.5f..1.15f), "ff" to (.8f..1.7f), "p" to (.75f..1.3f), "pp" to (1.4f..2.3f), "mp" to (1.4f..2.4f), "mf" to (.95f..1.7f))
    /** Een tekstlezer slaat een losse f of p vaak over. Daarom ook elk vrijstaand vlekje tussen de balken vergelijken met de geleerde vormen. */
    private fun scan(v: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>, g: Float, words: List<Word>): List<Glyph> {
        val top = staves.minOf { it.top }.toInt(); val end = min(h - 1, (staves.maxOf { it.bottom } + 6 * g).toInt()); val seen = BooleanArray(w * h); val stack = IntArray(w * h); val spots = ArrayList<IntArray>()
        for (s in max(0, top) * w until end * w) { if (seen[s] || (v[s].toInt() and 255) < 96) continue; var n = 0; var k = 0; stack[n++] = s; seen[s] = true; val q = intArrayOf(s % w, s / w, s % w, s / w)
            while (k < n) { val i = stack[k++]; val x = i % w; val y = i / w; if (x < q[0]) q[0] = x; if (y < q[1]) q[1] = y; if (x > q[2]) q[2] = x; if (y > q[3]) q[3] = y
                for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) { val j = yy * w + xx; if (!seen[j] && (v[j].toInt() and 255) >= 96) { seen[j] = true; stack[n++] = j } } }
            if (n > .1f * g * g) spots += q }
        val size = spots.filter { q -> q[3] - q[1] in (.6f * g).toInt()..(3.9f * g).toInt() && q[2] - q[0] in (.4f * g).toInt()..(6 * g).toInt() }.sortedBy { it[0] }; val used = HashSet<IntArray>(); val out = ArrayList<Glyph>()
        fun level(a: IntArray, b: IntArray) = min(a[3], b[3]) - max(a[1], b[1]) > .3f * min(a[3] - a[1], b[3] - b[1])
        for (a in size) { if (a in used) continue; val row = arrayListOf(a); while (row.size < 3) { val z = row.last(); row += size.filter { it[0] > z[0] && it !in row && level(z, it) && it[0] - z[2] < .45f * g }.minByOrNull { it[0] } ?: break }
            for (n in row.size downTo 1) { val part = row.take(n); val b = intArrayOf(part.minOf { it[0] }, part.minOf { it[1] }, part.maxOf { it[2] }, part.maxOf { it[3] }); val r = (b[2] - b[0] + 1f) / (b[3] - b[1] + 1f)
                if ((b[3] - b[1]) / g !in 1.5f..3.9f || shape.values.none { r in it }) continue
                // Staat er vlak naast of tegenaan nog iets, dan is het een letter uit een woord of een stuk van iets anders.
                val side = (.6f * g).toInt(); var near = 0
                for (y in (b[1] + .15f * g).toInt()..(b[3] - .15f * g).toInt()) for (d in 1..side) { if (b[0] - d >= 0 && (v[y * w + b[0] - d].toInt() and 255) >= 96) near++; if (b[2] + d < w && (v[y * w + b[2] + d].toInt() and 255) >= 96) near++ }
                if (near > .04f * g * g) continue
                val c = cut(v, w, h, staves, g, "f", floatArrayOf(b[0].toFloat(), b[1].toFloat(), b[2] + 1f, b[3] + 1f), false) ?: continue
                val (t, like) = marks.filterKeys { r in shape[it]!! }.map { (t, l) -> t to l.maxOf { c.like(it) } }.maxByOrNull { it.second } ?: continue
                if (like >= .9f) { out += Glyph(t, c.path, c.w, c.h, c.mask); used += part; break } } }
        return out }

    private val expression = Regex("^(cresc|decresc|dim|rit|rall|accel|poco|molto|pi[uù]|meno|mosso|legato|stacc|sempre|simile|solo|tutti|espr|marc|pizz|arco|tempo|dolce|cantabile|rubato|sost|slow|fast|allegro|andante|moderato|maestoso|largo|adagio|opt)[a-z]*\\.?$", RegexOption.IGNORE_CASE)
    /** Speelaanwijzingen en losse cijfers op dit blad, om te zien welk lettertype er gebruikt is. */
    fun samples(level: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>, words: List<Word>): List<Glyph> {
        if (staves.isEmpty()) return emptyList(); val g = staves.map { it.gap }.sorted()[staves.size / 2]; val top = staves.minOf { it.top } - 6 * g; val end = staves.maxOf { it.bottom } + 6 * g
        return words.filter { q -> abs(q.angle) <= 6 && (q.y0 + q.y1) / 2 in top..end && (expression.matches(q.text) || Regex("[1-5]").matches(q.text)) }.take(40).mapNotNull { q -> cut(level, w, h, staves, g, q.text, floatArrayOf(q.x0, q.y0, q.x1, q.y1), true) }
    }

    /** Hoe goed een gevonden teken lijkt op hoe het er in gedrukte muziek uitziet; onder .84 is het iets anders dat verkeerd gelezen is. */
    fun score(g: Glyph): Float = marks[g.text]?.maxOf { g.like(it) } ?: 0f
    /** Gemiddelde vormen uit een paar honderd gedrukte voorbeelden, op een raster van 16 bij 16. */
    private val marks: Map<String, List<Glyph>> by lazy { listOf(
        "pp" to "00388ae9048acb3000effbbfbfff8fc005bff47feafa0df0083fe07f97f50df0052fa09f4af20fe0004f80bf0df03fb0007f60fc0ff08f5000af86f72ff2ee0000cfffd15ffef50000ff9a208fa9500002fa0000bf00000005f60000dd00000009f30000fa0000000df10005f90000009ffc006eff400000cccb008acc600000",
        "p" to "000000354359c94000000bfffffdfff30000bfffff618ffa0006f5cff9004ffd000b70bff3006ffd000400ffd000bffa000007ffa002fff500000effb00bffc000003ffff8bffc1000009fffdffe91000000eff4001000000006ffd000000000000cff9000000000006fff60000000005bffffb400000000ceedcbba10000000",
        "mp" to "07659466007549a12efdffff18ffcbf85df3eb7e28ef81db2dc1f68d31af20be0e84f3ba10bd00cd1f57f0e800da00eb4f3bc2f602f903f76f1e94fa35fb0af27c1f62ff39fe8f90211500450bfda810000000000ec00000000000003f800000000000008f60000000000000ef70000000000007ffa000000000000137500000",
        "mp" to "06c79975002547503effffff55fffff79dfdefdfbefffafcb6f5dc5fffff90fe57f1e96fc3cf31fe0bd3f6ad10ef04fd0ea7f3d903fd09fa2f7bf0fd37fe1ef54f3db0ff7bffdfc0050440680efffb10000000002ff10000000000006fb0000000000000af70000000000002ff8000000000004efff400000000003977820000",
        "mf" to "0000000000004bd4000000000004f6ea00000000000de05300000000007fb0002755645115ffe2005fcbf9e908ffa0005f78f4fa06ff20004f38e1f608f900007d0da4f30bf40000b92f57f61fe00000c54f16f54fa00000300300308f40000000000000dd00000000000723f500000000000dcd800000000000069800000000",
        "mf" to "0000000000007dd2000000000005fcf800000000000ed2e300000000006fa01004b8987807efe3003effffff4bffd40096f7cb7f04ff100035f2e69c07fb00000ae3f3d90bf600000ea8e2fa3ff100000f69a1ff7fc00000040220746f70000000000000af10000000000691e800000000000afdd1000000000004cc30000000",
        "f" to "000000000037a9a40000000005ffcefc000000001efc23d300000002cffa00100000004ffffb20000000008ffffa00000000002dff4000000000001ffd0000000000006ff7000000000000cff1000000000002ff90000000000008fe2000000000001ef7000000004d408fb000000000bfecfc100000000039bc700000000000",
        "f" to "0000000000000000000000000018deb30000000005ef8dfd000000005ffb05f700000002eff50010000019befffc6000000002afffb330000000007fff100000000000dff9000000000004fff100000000000bff9000000000002fff1000000000007ff6000000008e62efa000000000cffff900000000004eeb500000000000",
        "ff" to "00000003561015630000007b0c83e08c000002f5000c9000000007f2002f500000000cf0008f200000035ff445ef640000027fa224fd310000007f6003fa000000009f3005f800000000bf0007f500000000dd0009f200000000fb000bf000000002f6000da000000005f1000f3000006b0a53f1790000001863006750000000")
        .groupBy({ it.first }) { (t, m) -> Glyph(t, "", 1f, 1f, ByteArray(256) { (m[it].digitToInt(16) * 17).toByte() }) } }

    /** Per teken het mooiste voorbeeld, en wat er met dezelfde letters van te maken is: ff uit twee keer f, pp uit twee keer p. */
    fun best(all: List<Glyph>): Map<String, Glyph> { val out = LinkedHashMap<String, Glyph>()
        for ((t, l) in all.groupBy { it.text }) out[t] = l.maxBy { a -> (if (t in dynamics) score(a) else 0f) + if (l.size < 3) 0f else l.map { a.like(it) }.average().toFloat() }
        return complete(out) }
    fun complete(own: Map<String, Glyph>): Map<String, Glyph> { val out = LinkedHashMap(own)
        if ("ff" !in out) out["f"]?.let { out["ff"] = twice(it, "ff", .55f) }; if ("pp" !in out) out["p"]?.let { out["pp"] = twice(it, "pp", .88f) }; return out }
    private fun twice(g: Glyph, text: String, step: Float): Glyph { val d = g.w * step / 2; val w = g.w * (1 + step)
        val mask = ByteArray(N * N) { i -> val x = ((i % N + .5f) / N - .5f) * w; val y = i / N; var m = 0; for (o in floatArrayOf(-d, d)) { val k = (((x - o) / g.w + .5f) * N); if (k >= 0 && k < N) m = max(m, g.mask[y * N + k.toInt()].toInt() and 255) }; m.toByte() }
        return Glyph(text, shift(g.path, -d) + " " + shift(g.path, d), w, g.h, mask) }
    private fun shift(path: String, dx: Float): String { var x = true; return path.split(' ').joinToString(" ") { t -> if (t[0].isLetter()) { x = true; t } else { val r = if (x) num(t.toFloat() + dx) else t; x = !x; r } } }

    /** Wat [own] mist komt uit het stuk waarvan de druk er het meest op lijkt. */
    fun borrow(own: Map<String, Glyph>, others: List<Map<String, Glyph>>): Map<String, Glyph> { val out = LinkedHashMap(own)
        fun ink(g: Glyph) = g.mask.sumOf { it.toInt() and 255 } / 65280f
        fun near(o: Map<String, Glyph>): Float { val both = dynamics.filter { it in own && it in o }; return if (both.isEmpty()) .5f else both.map { own[it]!!.like(o[it]!!) - abs(ink(own[it]!!) - ink(o[it]!!)) - abs(own[it]!!.h - o[it]!!.h) * .1f }.average().toFloat() }
        val order = others.map { it to near(it) }.sortedByDescending { it.second }
        for (t in dynamics) if (t !in out) order.filter { t in it.first }.maxByOrNull { it.second + score(it.first[t]!!) * .3f }?.let { out[t] = it.first[t]!! }
        return out }

    /** Knipt het teken in [b] los van zijn omgeving. Null als het ergens aan vastzit of niet de goede maat heeft. */
    private fun cut(v: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>, g: Float, text: String, b: FloatArray, word: Boolean): Glyph? {
        val bh = b[3] - b[1]; if (bh < .5f * g || bh > 5f * g) return null; val pad = if (word) .35f * g else .8f * g
        val x0 = max(0, (b[0] - pad).toInt()); val y0 = max(0, (b[1] - pad).toInt()); val x1 = min(w - 1, (b[2] + pad).toInt()); val y1 = min(h - 1, (b[3] + pad).toInt()); val cw = x1 - x0 + 1; val ch = y1 - y0 + 1; if (cw < 4 || ch < 4) return null
        // In een balk staat het teken tussen de lijnen.
        val mid = (b[0] + b[2]) / 2; if (staves.any { mid >= it.x0 && mid <= it.x1 && b[3] > it.lines[0][(mid.toInt() - it.x0).coerceIn(0, it.size - 1)] && b[1] < it.lines[4][(mid.toInt() - it.x0).coerceIn(0, it.size - 1)] }) return null
        val part = ByteArray(cw * ch) { v[(y0 + it / cw) * w + x0 + it % cw] }; val seen = IntArray(cw * ch); val stack = IntArray(cw * ch); var id = 0; val boxes = ArrayList<IntArray>()
        for (s in part.indices) { if (seen[s] != 0 || (part[s].toInt() and 255) < 96) continue; id++; var n = 0; var k = 0; stack[n++] = s; seen[s] = id; val q = intArrayOf(s % cw, s / cw, s % cw, s / cw, 0)
            while (k < n) { val i = stack[k++]; val x = i % cw; val y = i / cw; q[0] = min(q[0], x); q[1] = min(q[1], y); q[2] = max(q[2], x); q[3] = max(q[3], y)
                for (yy in max(0, y - 1)..min(ch - 1, y + 1)) for (xx in max(0, x - 1)..min(cw - 1, x + 1)) { val j = yy * cw + xx; if (seen[j] == 0 && (part[j].toInt() and 255) >= 96) { seen[j] = id; stack[n++] = j } } }
            q[4] = n; boxes += q }
        // Wat met het midden in het gelezen vak ligt hoort erbij; raakt dat de rand van het uitgeknipte stuk, dan loopt het door in iets anders.
        val e = .25f * g; val mine = boxes.indices.filter { k -> val q = boxes[k]; val cx = x0 + (q[0] + q[2]) / 2f; val cy = y0 + (q[1] + q[3]) / 2f; q[4] > .01f * g * g && cx > b[0] - e && cx < b[2] + e && cy > b[1] - e && cy < b[3] + e }
        if (mine.isEmpty() || mine.any { k -> boxes[k].let { it[0] == 0 || it[1] == 0 || it[2] == cw - 1 || it[3] == ch - 1 } }) return null
        val a = mine.minOf { boxes[it][0] }; val c = mine.minOf { boxes[it][1] }; val d = mine.maxOf { boxes[it][2] } + 1; val f = mine.maxOf { boxes[it][3] } + 1; val gw = (d - a) / g; val gh = (f - c) / g
        if (gh !in .7f..4.5f || gw < (b[2] - b[0]) / g * .6f || (!word && gw !in .5f..6f)) return null
        // Alleen de eigen stukken, met een lege rand eromheen, zodat de vorm netjes sluit.
        val set = mine.map { it + 1 }.toHashSet(); val m = 3; val sw = d - a + 2 * m; val sh = f - c + 2 * m; val own = ByteArray(sw * sh)
        for (y in 0 until sh) for (x in 0 until sw) { val xx = a - m + x; val yy = c - m + y; if (xx !in 0 until cw || yy !in 0 until ch) continue
            var on = false; for (dy in -1..1) for (dx in -1..1) if (xx + dx in 0 until cw && yy + dy in 0 until ch && seen[(yy + dy) * cw + xx + dx] in set) on = true
            if (on) own[y * sw + x] = part[yy * cw + xx] }
        return glyph(text, own, sw, sh, g)
    }

    /** Van inkt naar een vorm in balkafstanden. */
    internal fun glyph(text: String, own: ByteArray, sw: Int, sh: Int, g: Float): Glyph? {
        val s = Trace.shapes(own, sw, sh); if (s.size == 0) return null
        val x0 = (0 until s.size).minOf { s.boxes[it * 4] }; val y0 = (0 until s.size).minOf { s.boxes[it * 4 + 1] }; val x1 = (0 until s.size).maxOf { s.boxes[it * 4 + 2] }; val y1 = (0 until s.size).maxOf { s.boxes[it * 4 + 3] }
        val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2; val b = StringBuilder()
        fun p(x: Float, y: Float) { b.append(num((x - cx) / g)).append(' ').append(num((y - cy) / g)).append(' ') }
        for (k in 0 until s.size) s.draw(k, object : Shapes.Pen {
            override fun move(x: Float, y: Float) { b.append("M "); p(x, y) }
            override fun line(x: Float, y: Float) { b.append("L "); p(x, y) }
            override fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) { b.append("C "); p(x1, y1); p(x2, y2); p(x, y) }
            override fun close() { b.append("Z ") } })
        return Glyph(text, b.trim().toString(), (x1 - x0) / g, (y1 - y0) / g, mask(own, sw, sh, x0, y0, x1, y1))
    }
    internal fun mask(own: ByteArray, sw: Int, sh: Int, x0: Float, y0: Float, x1: Float, y1: Float): ByteArray { val mask = ByteArray(N * N); val sum = FloatArray(N * N); val cnt = FloatArray(N * N)
        for (y in max(0, y0.toInt()) until min(sh, y1.toInt() + 1)) for (x in max(0, x0.toInt()) until min(sw, x1.toInt() + 1)) { val i = ((y - y0) / (y1 - y0) * N).toInt().coerceIn(0, N - 1) * N + ((x - x0) / (x1 - x0) * N).toInt().coerceIn(0, N - 1); sum[i] += (own[y * sw + x].toInt() and 255).toFloat(); cnt[i]++ }
        for (i in mask.indices) mask[i] = if (cnt[i] == 0f) 0 else (sum[i] / cnt[i]).toInt().toByte()
        return mask
    }

    fun write(l: Collection<Glyph>) = l.joinToString("\n") { g -> "${g.text}|${g.w}|${g.h}|${g.mask.joinToString("") { "%02x".format(it) }}|${g.path}" }
    fun read(s: String): List<Glyph> = s.lines().mapNotNull { l -> val p = l.split('|'); if (p.size != 5 || p[3].length != 512) null else runCatching { Glyph(p[0], p[4], p[1].toFloat(), p[2].toFloat(), ByteArray(256) { k -> p[3].substring(k * 2, k * 2 + 2).toInt(16).toByte() }) }.getOrNull() }
    private fun num(v: Float): String { val k = (v * 1000).roundToInt(); return if (k == 0) "0" else (k / 1000f).toString().removeSuffix(".0") }
}
