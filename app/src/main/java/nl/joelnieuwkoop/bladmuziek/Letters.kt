package nl.joelnieuwkoop.bladmuziek

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.ln

/** Hoe tekens er in een stuk uitzien. [gap] is de balkafstand, relatief aan de paginabreedte. */
class Style(val gap: Float, val glyphs: Map<String, Glyph>)

/**
 * Zorgt dat gestempelde tekens eruitzien als de druk van het stuk: eerst wat er op de eigen bladen staat, dan wat daarvan samen te stellen is,
 * dan het best lijkende uit een ander stuk van jezelf. Cijfers en woorden die er niet staan komen in het lettertype dat er het dichtst bij zit.
 * Alles blijft op de tablet.
 */
class Letters(private val ctx: Context, private val library: Library) {
    private val dir = File(ctx.filesDir, "tekens")
    private class Seen(val gap: Float, val own: Map<String, Glyph>, val digit: Face?, val word: Face?)
    /** Een lettertype met een grootte, in balkafstanden. */
    private class Face(val family: String, val style: Int, val em: Float)

    /** Eerst het stuk zelf; [show] krijgt daarna telkens een vollediger setje. Zoekt in hooguit [more] andere stukken als er nog iets mist. */
    suspend fun learn(score: Score, doc: PdfDoc, page: Int, more: Int = 6, show: (Style) -> Unit) = withContext(Dispatchers.Default) {
        val me = stored(score.id) ?: study(doc, (listOf(page) + (0 until doc.count)).distinct().take(4)).also { keep(score.id, it) }
        if (me.gap <= 0f) return@withContext
        val kast = dir.listFiles().orEmpty().filter { it.name != "${score.id}.txt" }.mapNotNull { stored(it.nameWithoutExtension) }.map { it.own }.toMutableList()
        suspend fun out() { val s = Style(me.gap, faces(me) + Lettering.borrow(me.own, kast)); withContext(Dispatchers.Main) { show(s) } }
        out(); var n = 0
        val rest = library.scores.filter { it.id != score.id && !File(dir, "${it.id}.txt").exists() }.sortedBy { if (it.folder == score.folder) 0 else 1 }
        for (o in rest) { if (n >= more || Lettering.dynamics.all { t -> t in me.own || kast.any { t in it } }) break; n++
            val s = runCatching { val d = PdfDoc.open(library.file(o), null, emptyList()); try { study(d, listOf(0)) } finally { d.close() } }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; Seen(0f, emptyMap(), null, null) }
            keep(o.id, s); if (s.own.isNotEmpty()) { kast += s.own; out() } }
    }

    private suspend fun study(doc: PdfDoc, pages: List<Int>): Seen { val all = ArrayList<Glyph>(); val text = ArrayList<Glyph>(); val gaps = ArrayList<Float>()
        for (p in pages) { doc.study(p) { px, w, h, words -> val r = ScanFix.read(px, w, h); if (r.staves.isNotEmpty()) { gaps += r.staves.map { it.gap }.sorted()[r.staves.size / 2] / w; all += Lettering.find(r.level, w, h, r.staves, words); text += Lettering.samples(r.level, w, h, r.staves, words) } }
            if (Lettering.dynamics.count { t -> all.any { it.text == t } } >= 4 && text.size >= 4) break }
        val (digits, words) = text.partition { it.text[0].isDigit() }
        return Seen(gaps.sorted().getOrElse(gaps.size / 2) { 0f }, Lettering.best(all), face(digits.filter { it.h in .8f..2.6f }), face(words)) }

    /** Welk lettertype lijkt het meest op [l]? */
    private fun face(l: List<Glyph>): Face? { if (l.isEmpty()) return null; val some = l.take(12)
        val c = listOf("serif", "sans-serif", "sans-serif-condensed").flatMap { f -> (0..3).map { f to it } }
        val best = c.maxBy { (f, s) -> some.sumOf { q -> val o = draw(q.text, f, s, 1.8f, false); if (o == null) 0.0 else (q.like(o) - abs(ln((q.w / q.h) / (o.w / o.h)))).toDouble() } }
        val em = some.mapNotNull { q -> draw(q.text, best.first, best.second, 1f, false)?.let { q.h / it.h } }.sorted(); return if (em.isEmpty()) null else Face(best.first, best.second, em[em.size / 2].coerceIn(1.2f, 3.2f)) }

    private fun faces(s: Seen): Map<String, Glyph> { val out = LinkedHashMap<String, Glyph>()
        val word = s.word ?: Face("serif", Typeface.ITALIC, 2.2f); val digit = s.digit ?: Face(word.family, Typeface.BOLD, 1.9f)
        for (t in listOf("1", "2", "3", "4", "5", "I", "II", "III", "V")) draw(t, digit.family, digit.style, digit.em, true)?.let { out[t] = it }
        for (t in Lettering.terms) (s.own[t] ?: draw(t, word.family, word.style, word.em, true))?.let { out[t] = it }
        // Staat het nergens in je muziek, dan de vette schuine schreefletter waar deze tekens van afstammen.
        for (t in Lettering.dynamics) draw(t, "serif", Typeface.BOLD_ITALIC, 2.9f, true)?.let { out[t] = it }
        return out }

    private val types = HashMap<String, Typeface>()
    /** Rechtstreeks uit de letterbestanden: wie op een Samsung een eigen lettertype kiest, krijgt dat anders ook voor "serif". */
    private fun type(family: String, style: Int): Typeface = types.getOrPut("$family $style") { val bold = style and Typeface.BOLD != 0; val lean = style and Typeface.ITALIC != 0
        val file = File("/system/fonts", if (family == "serif") "NotoSerif-${if (bold && lean) "BoldItalic" else if (bold) "Bold" else if (lean) "Italic" else "Regular"}.ttf" else "Roboto-Regular.ttf")
        val own = if (!file.exists()) null else runCatching { if (family == "serif") Typeface.createFromFile(file) else Typeface.Builder(file).setFontVariationSettings("'wght' ${if (bold) 700 else 400}, 'ital' ${if (lean) 1 else 0}, 'wdth' ${if (family.endsWith("condensed")) 75 else 100}").build() }.getOrNull()
        own ?: Typeface.create(Typeface.create(family, Typeface.NORMAL), style) }

    /** [text] in een lettertype van de tablet. [shape]: ook de omtrek, niet alleen het raster om te vergelijken. */
    private fun draw(text: String, family: String, style: Int, em: Float, shape: Boolean): Glyph? { val g = if (shape) 48f else 20f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type(family, style); textSize = em * g; color = Color.BLACK }
        val path = android.graphics.Path(); p.getTextPath(text, 0, text.length, 0f, 0f, path); val b = RectF(); path.computeBounds(b, true); if (b.isEmpty) return null
        val w = b.width().toInt() + 9; val h = b.height().toInt() + 9; path.offset(4f - b.left, 4f - b.top); val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas(bmp).drawPath(path, p)
        val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h); bmp.recycle(); val own = ByteArray(w * h) { (px[it] ushr 24).toByte() }
        return if (shape) Lettering.glyph(text, own, w, h, g) else Glyph(text, "", b.width() / g, b.height() / g, Lettering.mask(own, w, h, 4f, 4f, 4f + b.width(), 4f + b.height())) }

    // ---- bewaren ----
    private fun line(f: Face?) = if (f == null) "-" else "${f.family} ${f.style} ${f.em}"
    private fun face(s: String) = s.split(' ').takeIf { it.size == 3 }?.let { Face(it[0], it[1].toInt(), it[2].toFloat()) }
    private fun keep(id: String, s: Seen) { runCatching { dir.mkdirs(); val t = File(dir, "$id.tmp"); t.writeText("$VERSION\n${s.gap}\n${line(s.digit)}\n${line(s.word)}\n" + Lettering.write(s.own.values)); t.renameTo(File(dir, "$id.txt")) } }
    private fun stored(id: String): Seen? = runCatching { val l = File(dir, "$id.txt").readLines(); if (l[0] != VERSION) null else Seen(l[1].toFloat(), Lettering.read(l.drop(4).joinToString("\n")).associateBy { it.text }, face(l[2]), face(l[3])) }.getOrNull()
    private companion object { const val VERSION = "3" }
}
