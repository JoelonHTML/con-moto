package nl.joelnieuwkoop.bladmuziek

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Hoe een blad er na "Scan verbeteren" uitziet. Eenmaal berekend blijft het op schijf staan; de pdf zelf verandert nooit.
 * [warp] zegt waar een punt van de pagina op het rechte blad ligt, [crop] wat er zonder lege marges overblijft (0..1 van het rechte blad).
 */
class CleanPage(val kind: Kind, val shapes: Shapes?, val tint: Shapes?, val colors: IntArray, val warp: Warp, /** Te wissen vlakken x0, y0, x1, y1, in 0..1 van de pagina. */ val erase: FloatArray,
    /** Alleen bij een blad met zijn eigen tekening: de kale stukken balklijn, zie [Trace.bare]. */ val bare: Shapes? = null) {
    /** VORMEN: opnieuw getekend. ORIGINEEL: was al goed, alleen overbodige tekst eraf. PAPIER: te onzeker of zonder balken, alleen het papier wit. */
    enum class Kind { VORMEN, ORIGINEEL, PAPIER }
    val crop get() = warp.crop

    fun write(o: OutputStream) { val d = DataOutputStream(o); d.writeInt(VERSION); d.writeByte(kind.ordinal); d.writeInt(erase.size); erase.forEach(d::writeFloat); warp.write(d)
        d.writeBoolean(shapes != null); shapes?.write(d); d.writeBoolean(tint != null); tint?.let { it.write(d); colors.forEach(d::writeInt) }; d.writeBoolean(bare != null); bare?.write(d); d.flush() }

    companion object {
        /** Ophogen zodra de engine andere bladen maakt; oude bladen worden dan opnieuw berekend. */
        const val VERSION = 6
        fun file(dir: java.io.File, page: Int) = java.io.File(dir, "$page.blad")
        /** Ligt dit blad al klaar, en van deze versie? */
        fun ready(dir: java.io.File, page: Int) = file(dir, page).let { f -> f.exists() && runCatching { DataInputStream(f.inputStream()).use { it.readInt() } == VERSION }.getOrDefault(false) }
        fun read(i: InputStream): CleanPage? { val d = DataInputStream(i); if (d.readInt() != VERSION) return null
            val kind = Kind.entries[d.readByte().toInt()]; val erase = FloatArray(d.readInt()) { d.readFloat() }; val warp = Warp.read(d)
            val shapes = if (d.readBoolean()) Shapes.read(d) else null; val tint = if (d.readBoolean()) Shapes.read(d) else null
            return CleanPage(kind, shapes, tint, IntArray(tint?.size ?: 0) { d.readInt() }, warp, erase, if (d.readBoolean()) Shapes.read(d) else null) }
    }
}

/** De hele keten achter "Scan verbeteren", zie ENGINE.md. Gewone Kotlin zonder Android, zodat hij op de Mac te testen is. */
object Engine {
    /** [px] is de hele pagina zoals hij in de pdf staat, [words] wat erop te lezen valt, [keep] titel, partij en componist die nooit weg mogen. */
    fun run(px: IntArray, w: Int, h: Int, words: List<Word>, page: Int, keep: List<String>): CleanPage {
        val p = ScanFix.read(px, w, h); val staves = p.staves
        if (staves.isEmpty()) return CleanPage(if (p.picture || p.paper.white) CleanPage.Kind.ORIGINEEL else CleanPage.Kind.PAPIER, null, null, IntArray(0), if (p.picture) Warp.none(w, h) else Straighten.find(p.level, w, h, staves).flat(w, h), FloatArray(0))
        val level = p.level.copyOf(); val rects = Blurb.remove(words, staves, level, w, h, page, keep)
        fun wipe(v: ByteArray) { for (r in rects) for (y in max(0, r[1].toInt()) until min(h, r[3].toInt())) v.fill(0, y * w + r[0].toInt().coerceIn(0, w), y * w + r[2].toInt().coerceIn(0, w)) }
        val was = level.copyOf(); val color = color(px, p, level); wipe(level); wipe(was); color?.let(::wipe)
        val all = if (color == null) was else ByteArray(w * h) { max(was[it].toInt() and 255, color[it].toInt() and 255).toByte() }
        val warp = Straighten.find(all, w, h, staves)
        val sure = p.mode == ScanFix.Mode.HERSTELD || (p.mode == ScanFix.Mode.SCHOON && !warp.still)
        if (!sure) { val erase = FloatArray(rects.size * 4) { i -> rects[i / 4][i % 4] / if (i % 2 == 0) w else h }
            return CleanPage(if (p.mode == ScanFix.Mode.SCHOON && p.paper.white) CleanPage.Kind.ORIGINEEL else CleanPage.Kind.PAPIER, null, null, IntArray(0), warp.flat(w, h), erase, Trace.bare(p.before, w, h, staves).takeIf { it.size > 0 }) }
        val shapes = Trace.shapes(Straighten.apply(level, w, h, warp), w, h, staves.map { flatten(it, warp, w, h) })
        val tint = color?.let { Trace.shapes(Straighten.apply(it, w, h, warp), w, h) }?.takeIf { it.size > 0 }
        return CleanPage(CleanPage.Kind.VORMEN, shapes, tint, tint?.let { colors(it, px, p, warp) } ?: IntArray(0), warp, FloatArray(0))
    }

    /** Alleen de uitsnede; dit blad houdt zijn eigen punten. */
    private fun Warp.flat(w: Int, h: Int) = if (still) this else Warp.none(w, h)

    /**
     * Gekleurde inkt (rood potlood, markeerstift) krijgt een eigen laag, want de rest wordt zwart. Geeft hoe sterk de kleur per punt is, en haalt
     * die kleur uit [level]. Zwart dat onder of over de kleur staat blijft in [level]: een voorteken onder markeerstift mag nooit weg. Null als er geen kleur is.
     */
    private fun color(px: IntArray, p: ScanFix.Page, level: ByteArray): ByteArray? { val w = p.w; val h = p.h; val far = ByteArray(w * h); var n = 0
        fun lum(c: Int) = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8
        for (y in 0 until h) for (x in 0 until w) { val i = y * w + x; if ((px[i] and 0xFFFFFF) == 0xFFFFFF) continue; val c = p.paper.tint(px, x, y)
            if (c != 0) { far[i] = max(1, 255 - min(c shr 16 and 255, min(c shr 8 and 255, c and 255))).toByte(); n++ } }
        if (n < w / 4) return null
        val out = ByteArray(w * h); val seen = BooleanArray(w * h); var stack = IntArray(1024); var any = false; val hist = IntArray(256)
        for (s in far.indices) { if (far[s] == 0.toByte() || seen[s]) continue; var top = 0; var k = 0; stack[top++] = s; seen[s] = true
            while (k < top) { val i = stack[k++]; val x = i % w; val y = i / w
                for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) { val j = yy * w + xx; if (far[j] != 0.toByte() && !seen[j]) { seen[j] = true; if (top == stack.size) stack = stack.copyOf(top * 2); stack[top++] = j } } }
            // Losse gekleurde puntjes (ruis van de scanner rond zwarte noten) horen bij het zwart.
            if (top < 60) continue; any = true
            fun middle(part: Float, ok: (Int) -> Boolean, v: (Int) -> Int): Int { hist.fill(0); var c = 0; for (q in 0 until top) if (ok(stack[q])) { hist[v(stack[q])]++; c++ }; var a = 0; for (q in 0..255) { a += hist[q]; if (a >= c * part) return q }; return 255 }
            val full = max(1, middle(.6f, { true }) { far[it].toInt() and 255 }); val own = middle(.5f, { (far[it].toInt() and 255) * 5 >= full * 3 }) { lum(px[it]) }
            for (q in 0 until top) { val i = stack[q]; out[i] = min(255, (far[i].toInt() and 255) * 255 / full).toByte()
                // Veel donkerder dan de kleur zelf: daar staat zwart.
                level[i] = ((level[i].toInt() and 255) * ((own * .8f - lum(px[i])) / (own * .3f + 1)).coerceIn(0f, 1f)).toInt().toByte() } }
        return out.takeIf { any } }

    /** De gemiddelde kleur onder elke gekleurde vorm. */
    private fun colors(s: Shapes, px: IntArray, p: ScanFix.Page, warp: Warp) = IntArray(s.size) { k -> val b = s.boxes; var r = 0L; var g = 0L; var bl = 0L; var n = 0; val pale = 235
        val step = max(1, (kotlin.math.sqrt((b[k * 4 + 2] - b[k * 4]) * (b[k * 4 + 3] - b[k * 4 + 1])) / 40).toInt()); var y = b[k * 4 + 1].toInt()
        while (y <= b[k * 4 + 3]) { var x = b[k * 4].toInt(); while (x <= b[k * 4 + 2]) { val (u, v) = warp.toPage((x + .5f) / p.w, (y + .5f) / p.h); val xx = (u * p.w).toInt(); val yy = (v * p.h).toInt()
            if (xx in 0 until p.w && yy in 0 until p.h) { val c = p.paper.tint(px, xx, yy); if (c != 0 && min(c shr 16 and 255, min(c shr 8 and 255, c and 255)) <= pale) { r += c shr 16 and 255; g += c shr 8 and 255; bl += c and 255; n++ } }; x += step }; y += step }
        if (n == 0) 0xFF000000.toInt() else (255 shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (bl / n).toInt() }

    /** Dezelfde balk in de punten van het rechtgezette blad. */
    internal fun flatten(s: ScanFix.Staff, warp: Warp, w: Int, h: Int): ScanFix.Staff { if (warp.still) return s
        val step = 6; val n = (s.size - 1) / step + 1; val at = Array(5) { FloatArray(n) }; val xs = Array(5) { FloatArray(n) }
        for (l in 0..4) for (i in 0 until n) { val k = min(s.size - 1, i * step); val (u, v) = warp.toClean((s.x0 + k + .5f) / w, (s.lines[l][k] + .5f) / h); xs[l][i] = u * w - .5f; at[l][i] = v * h - .5f }
        val x0 = kotlin.math.ceil(xs.maxOf { it.first() }).toInt().coerceIn(0, w - 1); val x1 = xs.minOf { it.last() }.toInt().coerceIn(x0, w - 1)
        val lines = Array(5) { l -> var i = 0; FloatArray(x1 - x0 + 1) { k -> val x = (x0 + k).toFloat(); while (i < n - 2 && xs[l][i + 1] < x) i++
            if (n < 2) at[l][0] else { val d = xs[l][i + 1] - xs[l][i]; val t = if (d <= 0f) 0f else ((x - xs[l][i]) / d).coerceIn(0f, 1f); at[l][i] + (at[l][i + 1] - at[l][i]) * t } } }
        return ScanFix.Staff(x0, lines, s.gap).also { it.thick = s.thick } }
}
