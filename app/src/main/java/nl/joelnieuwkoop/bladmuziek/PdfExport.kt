package nl.joelnieuwkoop.bladmuziek

import android.graphics.Color
import android.graphics.Path
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.OutputStream

/** Schrijft een kopie waarin de aantekeningen als scherpe lijnen over de originele noten liggen. */
object PdfExport {
    fun export(src: File, ink: Map<Int, List<Ink>>, out: OutputStream) = PDDocument.load(src, MemoryUsageSetting.setupMixed(32L shl 20)).use { doc ->
        for ((n, items) in ink) {
            if (n >= doc.numberOfPages || items.isEmpty()) continue
            val page = doc.getPage(n); val box = page.cropBox; val rot = ((page.rotation % 360) + 360) % 360
            val w = if (rot % 180 == 0) box.width else box.height
            val h = if (rot % 180 == 0) box.height else box.width
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { c ->
                // Van 'linksboven, y omlaag' op de gedraaide pagina naar pdf-ruimte.
                val l = box.lowerLeftX; val b = box.lowerLeftY
                c.transform(when (rot) {
                    90 -> Matrix(0f, 1f, 1f, 0f, l, b)
                    180 -> Matrix(-1f, 0f, 0f, 1f, l + box.width, b)
                    270 -> Matrix(0f, -1f, -1f, 0f, l + box.width, b + box.height)
                    else -> Matrix(1f, 0f, 0f, -1f, l, b + box.height)
                })
                c.setLineCapStyle(1); c.setLineJoinStyle(1)
                items.forEach { draw(c, it, w, h) }
            }
        }
        doc.save(out)
    }

    private fun draw(c: PDPageContentStream, i: Ink, w: Float, h: Float) {
        val r = Color.red(i.color) / 255f; val g = Color.green(i.color) / 255f; val b = Color.blue(i.color) / 255f
        c.saveGraphicsState()
        when (i) {
            is Stamp -> {
                c.setNonStrokingColor(r, g, b)
                polygons(InkDraw.stampPath(i, w, h)).forEach { p -> p.forEachIndexed { n, (x, y) -> if (n == 0) c.moveTo(x, y) else c.lineTo(x, y) }; c.closePath() }
                c.fill()
            }
            is Stroke -> {
                c.setStrokingColor(r, g, b); val a = i.pts
                fun end(k: Int) = c.lineTo(a[k] * w + if (a.size == 3) .01f else 0f, a[k + 1] * h)
                if (i.marker) {
                    c.setGraphicsStateParameters(PDExtendedGraphicsState().apply { strokingAlphaConstant = 90 / 255f; blendMode = BlendMode.MULTIPLY })
                    c.setLineWidth(i.width * w); c.moveTo(a[0] * w, a[1] * h)
                    if (a.size == 3) end(0) else for (k in 3 until a.size step 3) end(k)
                    c.stroke()
                } else if (a.size == 3) { c.setLineWidth(InkDraw.penWidth(i, a[2]) * w); c.moveTo(a[0] * w, a[1] * h); end(0); c.stroke() }
                else for (k in 3 until a.size step 3) {
                    c.setLineWidth(InkDraw.penWidth(i, (a[k + 2] + a[k - 1]) / 2) * w)
                    c.moveTo(a[k - 3] * w, a[k - 2] * h); end(k); c.stroke()
                }
            }
        }
        c.restoreGraphicsState()
    }

    /** Elke contour apart, zodat gaatjes in letters open blijven. */
    private fun polygons(p: Path): List<List<Pair<Float, Float>>> {
        val a = p.approximate(0.05f); val out = mutableListOf<MutableList<Pair<Float, Float>>>(); var last = -1f
        for (k in a.indices step 3) {
            // Een nieuwe contour begint met een sprong op dezelfde afstand.
            if (out.isEmpty() || (a[k] == last && out.last().last() != a[k + 1] to a[k + 2])) out += mutableListOf<Pair<Float, Float>>()
            out.last() += a[k + 1] to a[k + 2]; last = a[k]
        }
        return out
    }
}
