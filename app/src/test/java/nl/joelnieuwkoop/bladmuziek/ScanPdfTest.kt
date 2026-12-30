package nl.joelnieuwkoop.bladmuziek

import nl.joelnieuwkoop.bladmuziek.scan.ScanPdf
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

class ScanPdfTest {
    @get:Rule val tmp = TemporaryFolder()
    /** Een echte jpeg van [w] x [h]. */
    private fun jpeg(w: Int, h: Int) = tmp.newFile().also { f -> javax.imageio.ImageIO.write(java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB).apply { createGraphics().apply { color = java.awt.Color.WHITE; fillRect(0, 0, w, h); color = java.awt.Color.BLACK; drawLine(5, 5, w - 5, h - 5); dispose() } }, "jpg", f) }

    @Test fun `elke bladzijde staat waar de inhoudsopgave zegt`() {
        val jpgs = listOf(ScanPdf.Page(jpeg(248, 350), 248, 350), ScanPdf.Page(jpeg(350, 248), 350, 248))
        val out = ByteArrayOutputStream(); ScanPdf.write(jpgs, out); val s = out.toString("ISO-8859-1")
        assertTrue(s.startsWith("%PDF-1.4")); assertTrue(s.endsWith("%%EOF\n")); assertTrue(s.contains("/Count 2/Kids[3 0 R 6 0 R]"))
        assertTrue(s.contains("/MediaBox[0 0 596.62 842.00]") && s.contains("/MediaBox[0 0 842.00 596.62]"))
        val xref = s.substringAfterLast("startxref\n").substringBefore("\n").toInt(); assertTrue(s.startsWith("xref\n0 9\n", xref))
        s.substring(xref).lines().drop(3).take(8).forEachIndexed { i, l -> assertEquals(20, l.length + 1); assertTrue(s.startsWith("${i + 1} 0 obj\n", l.take(10).toInt())) }
        // De foto's staan er byte voor byte in.
        jpgs.forEach { p -> assertTrue(s.contains(p.jpeg.readBytes().toString(Charsets.ISO_8859_1))) }
    }
}
