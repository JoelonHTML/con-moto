package nl.joelnieuwkoop.bladmuziek

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** De keten als geheel, op een getekend scheef blad met markeerstift en rood potlood. */
class EngineTest {
    private val w = 1200; private val h = 1000

    private fun sheet(tilt: Double, color: Boolean): IntArray { val im = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.color = Color(236, 234, 228); g.fillRect(0, 0, w, h); g.rotate(tilt, w / 2.0, h / 2.0)
        if (color) { g.color = Color(255, 235, 90); g.fillRect(180, 190, 120, 70) }
        g.color = Color(45, 45, 45); g.stroke = BasicStroke(2f)
        for (s in 0..3) { val top = 200 + s * 180; for (l in 0..4) g.drawLine(80, top + l * 14, 1120, top + l * 14)
            for (x in listOf(80, 420, 760, 1120)) g.drawLine(x, top, x, top + 56)
            for (n in 0..11) { val x = 150 + n * 80; val y = top + 7 * (n % 8); g.fillOval(x, y - 6, 17, 12); g.drawLine(x + 16, y, x + 16, y - 48) } }
        if (color) { g.color = Color(215, 40, 40); g.stroke = BasicStroke(5f); g.drawOval(600, 300, 90, 50) }
        g.dispose(); return im.getRGB(0, 0, w, h, null, 0, w) }

    private fun black(s: Shapes): BufferedImage { val im = BufferedImage(s.w, s.h, BufferedImage.TYPE_BYTE_GRAY); val g = im.createGraphics(); g.color = Color.WHITE
        for (k in 0 until s.size) { val p = Path2D.Float(Path2D.WIND_NON_ZERO); s.draw(k, object : Shapes.Pen {
            override fun move(x: Float, y: Float) = p.moveTo(x, y)
            override fun line(x: Float, y: Float) = p.lineTo(x, y)
            override fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = p.curveTo(x1, y1, x2, y2, x, y)
            override fun close() = p.closePath() }); g.fill(p) }
        g.dispose(); return im }

    private fun run(tilt: Double, color: Boolean) = Engine.run(sheet(tilt, color), w, h, emptyList(), 0, emptyList())

    /** Waar een punt van het getekende blad na scheef leggen en weer rechtzetten terechtkomt. */
    private fun CleanPage.at(x: Double, y: Double, tilt: Double): Pair<Int, Int> { val dx = x - w / 2; val dy = y - h / 2; val c = Math.cos(tilt); val s = Math.sin(tilt)
        val (u, v) = warp.toClean(((w / 2 + dx * c - dy * s) / w).toFloat(), ((h / 2 + dx * s + dy * c) / h).toFloat()); return (u * w).toInt() to (v * h).toInt() }

    @Test fun `elke noot staat er nog, ook onder markeerstift`() { val tilt = .012; val p = run(tilt, true); assertEquals(CleanPage.Kind.VORMEN, p.kind); val im = black(p.shapes!!)
        for (s in 0..3) for (n in 0..11) { val (x, y) = p.at(158.0 + n * 80, 200.0 + s * 180 + 7 * (n % 8), tilt); assertEquals("balk $s noot $n", 255, im.raster.getSample(x, y, 0)) } }

    @Test fun `scheef blad wordt recht`() { val tilt = .012; val p = run(tilt, false); val a = p.at(100.0, 200.0, tilt); val b = p.at(1100.0, 200.0, tilt); assertTrue("$a $b", Math.abs(a.second - b.second) <= 2) }

    @Test fun `rood potlood blijft rood en wordt niet zwart`() { val p = run(.012, true); assertNotNull(p.tint); val im = black(p.shapes!!); val (x, y) = p.at(645.0, 300.0, .012)
        assertTrue(p.colors.any { (it shr 16 and 255) > 180 && (it shr 8 and 255) < 110 }); assertEquals(0, (-2..2).count { im.raster.getSample(x + 12, y + it, 0) > 128 && im.raster.getSample(x + 13, y + it, 0) > 128 } / 5)
        assertNull(run(.012, false).tint) }

    private fun grey(im: BufferedImage, x: Int, y: Int) = im.raster.getSample(x, y, 0)

    @Test fun `alleen de balklijnen zijn los te verzachten`() { val s = run(.012, false).shapes!!; assertEquals(20, s.lines)
        for (k in 0 until s.size) { val wide = s.boxes[k * 4 + 2] - s.boxes[k * 4]; if (k < s.lines) assertTrue("lijn $k is $wide breed", wide > 1000) else assertTrue("vorm $k is $wide breed", wide < 200) } }

    @Test fun `een open noot tussen de lijnen blijft dicht als de lijnen weg zijn`() { val im = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color.WHITE; g.fillRect(0, 0, w, h); g.color = Color.BLACK; g.stroke = BasicStroke(3f); val gap = 20; for (l in 0..4) g.drawLine(80, 300 + l * gap, 1120, 300 + l * gap)
        for (x in listOf(80, 1120)) g.drawLine(x, 300, x, 380); g.drawOval(300, 320, 28, gap); g.drawLine(700, 300, 700, 380); g.drawLine(712, 322, 712, 338); g.dispose()
        val v = ByteArray(w * h) { (255 - (im.getRGB(it % w, it / w) and 255)).toByte() }; val staff = ScanFix.Staff(80, Array(5) { l -> FloatArray(1040) { 299.5f + l * gap } }, gap.toFloat()).also { it.thick = 3f }
        val s = Trace.shapes(v, w, h, listOf(staff)); val out = BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY); val q = out.createGraphics(); q.color = Color.WHITE
        for (k in s.lines until s.size) { val p = Path2D.Float(Path2D.WIND_NON_ZERO); s.draw(k, object : Shapes.Pen { override fun move(x: Float, y: Float) = p.moveTo(x, y); override fun line(x: Float, y: Float) = p.lineTo(x, y)
            override fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = p.curveTo(x1, y1, x2, y2, x, y); override fun close() = p.closePath() }); q.fill(p) }; q.dispose()
        for (y in listOf(320, 340)) assertTrue("de noot is open bij $y", (-2..2).any { grey(out, 314, y + it) > 128 })
        assertTrue("een maatstreep is aan een streepje geplakt", (318..342).all { grey(out, 706, it) < 128 }) }

    @Test fun `een digitaal blad geeft alleen de kale stukken lijn`() { val im = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); val g = im.createGraphics(); g.color = Color.WHITE; g.fillRect(0, 0, w, h); g.color = Color.BLACK
        for (s in 0..3) { val top = 200 + s * 180; for (l in 0..4) g.fillRect(80, top + l * 14, 1040, 2); for (x in listOf(80, 420, 760, 1118)) g.fillRect(x, top, 2, 58); for (n in 0..11) g.fillRect(150 + n * 80, top + 7 * (n % 8) - 5, 16, 12) }; g.dispose()
        val r = Engine.run(im.getRGB(0, 0, w, h, null, 0, w), w, h, emptyList(), 0, emptyList()); assertEquals(CleanPage.Kind.ORIGINEEL, r.kind); val b = black(r.bare!!)
        assertTrue("de lijn is niet bedekt", grey(b, 120, 200) > 200 && grey(b, 120, 201) > 200)
        for (s in 0..3) for (n in 0..11) for (x in 0..15) for (y in 0..11) assertTrue("noot $n wordt geraakt", grey(b, 150 + n * 80 + x, 200 + s * 180 + 7 * (n % 8) - 5 + y) < 60) }

    @Test fun `opslaan en teruglezen geeft hetzelfde blad`() { val p = run(.012, true); val a = ByteArrayOutputStream().also(p::write).toByteArray(); val b = ByteArrayOutputStream().also(CleanPage.read(ByteArrayInputStream(a))!!::write).toByteArray()
        assertArrayEquals(a, b); a[3] = 99; assertNull(CleanPage.read(ByteArrayInputStream(a))) }
}
