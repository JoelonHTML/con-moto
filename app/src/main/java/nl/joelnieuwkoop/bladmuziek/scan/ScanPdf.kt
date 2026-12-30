package nl.joelnieuwkoop.bladmuziek.scan

import java.io.File
import java.io.OutputStream

/** Schrijft foto's (jpeg) achter elkaar in een pdf, een per bladzijde. Blad voor blad naar de schijf, dus ook zestig bladen passen in een klein geheugen. */
object ScanPdf {
    class Page(val jpeg: File, val w: Int, val h: Int)

    fun write(pages: List<Page>, to: OutputStream) {
        require(pages.isNotEmpty())
        val out = to.buffered(); var at = 0L; val where = ArrayList<Long>()
        fun put(s: String) { val b = s.toByteArray(Charsets.ISO_8859_1); out.write(b); at += b.size }
        fun obj(s: String) { where += at; put("${where.size} 0 obj\n$s\nendobj\n") }
        put("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n")
        obj("<</Type/Catalog/Pages 2 0 R>>")
        val kids = pages.indices.joinToString(" ") { "${3 + it * 3} 0 R" }
        obj("<</Type/Pages/Count ${pages.size}/Kids[$kids]>>")
        pages.forEachIndexed { i, p ->
            // De langste kant is die van A4.
            val s = 842f / maxOf(p.w, p.h); fun pt(v: Int) = "%.2f".format(java.util.Locale.ROOT, v * s)
            val n = 3 + i * 3; val draw = "q ${pt(p.w)} 0 0 ${pt(p.h)} 0 0 cm /I Do Q"
            obj("<</Type/Page/Parent 2 0 R/MediaBox[0 0 ${pt(p.w)} ${pt(p.h)}]/Resources<</XObject<</I ${n + 2} 0 R>>>>/Contents ${n + 1} 0 R>>")
            obj("<</Length ${draw.length}>>\nstream\n$draw\nendstream")
            where += at; put("${n + 2} 0 obj\n<</Type/XObject/Subtype/Image/Width ${p.w}/Height ${p.h}/ColorSpace/DeviceRGB/BitsPerComponent 8/Filter/DCTDecode/Length ${p.jpeg.length()}>>\nstream\n")
            p.jpeg.inputStream().use { at += it.copyTo(out) }; put("\nendstream\nendobj\n")
        }
        val xref = at; put("xref\n0 ${where.size + 1}\n0000000000 65535 f \n"); where.forEach { put("%010d 00000 n \n".format(java.util.Locale.ROOT, it)) }
        put("trailer\n<</Size ${where.size + 1}/Root 1 0 R>>\nstartxref\n$xref\n%%EOF\n"); out.flush()
    }
}
