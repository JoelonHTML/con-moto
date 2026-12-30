package nl.joelnieuwkoop.bladmuziek

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.awt.image.DataBufferByte
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.hypot

/** Alleen getekende vormen, geen echte bladen. */
class TraceTest {
    private class Page(val w: Int = 300, val h: Int = 200) {
        private val im = BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY)
        private val g = im.createGraphics().apply { setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE); color = Color.WHITE }
        fun rect(x: Double, y: Double, a: Double, b: Double) = apply { g.fill(Rectangle2D.Double(x, y, a, b)) }
        fun oval(x: Double, y: Double, rx: Double, ry: Double, ink: Boolean = true) = apply { g.color = if (ink) Color.WHITE else Color.BLACK; g.fill(Ellipse2D.Double(x - rx, y - ry, rx * 2, ry * 2)); g.color = Color.WHITE }
        fun poly(vararg p: Double) = apply { val s = Path2D.Double(); s.moveTo(p[0], p[1]); for (k in 2 until p.size step 2) s.lineTo(p[k], p[k + 1]); s.closePath(); g.fill(s) }
        val level: ByteArray get() = (im.raster.dataBuffer as DataBufferByte).data.copyOf()
        fun trace(staves: List<ScanFix.Staff> = emptyList()) = Trace.shapes(level, w, h, staves)
    }

    private fun path(s: Shapes, k: Int) = Path2D.Float(Path2D.WIND_NON_ZERO).also { p -> s.draw(k, object : Shapes.Pen {
        override fun move(x: Float, y: Float) = p.moveTo(x, y)
        override fun line(x: Float, y: Float) = p.lineTo(x, y)
        override fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = p.curveTo(x1, y1, x2, y2, x, y)
        override fun close() = p.closePath() }) }
    private fun ink(s: Shapes, x: Double, y: Double) = (0 until s.size).any { path(s, it).contains(x, y) }
    private fun kinds(s: Shapes, k: Int): IntArray { val n = IntArray(3); s.draw(k, object : Shapes.Pen {
        override fun move(x: Float, y: Float) { n[0]++ }
        override fun line(x: Float, y: Float) { n[1]++ }
        override fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) { n[2]++ }
        override fun close() {} }); return n }
    private fun box(s: Shapes, k: Int, x0: Double, y0: Double, x1: Double, y1: Double, d: Double = .3) = doubleArrayOf(x0, y0, x1, y1).forEachIndexed { i, v -> assertEquals("rand $i", v, s.boxes[k * 4 + i].toDouble(), d) }
    private fun staff(y: Double, x0: Int = 10, n: Int = 280, gap: Float = 14f) = ScanFix.Staff(x0, Array(5) { l -> FloatArray(n) { (y + l * gap).toFloat() - .5f } }, gap).also { it.thick = 2f }

    @Test fun leegBladGeeftNiets() { assertEquals(0, Page().trace().size); assertEquals(0, Trace.shapes(ByteArray(0), 0, 0).size); assertEquals(0, Trace.shapes(ByteArray(1), 1, 1).size); assertEquals(1, Trace.shapes(ByteArray(400) { -1 }, 20, 20).size) }

    @Test fun stokIsEenRechthoek() { val s = Page().rect(50.3, 20.0, 3.0, 80.0).trace(); assertEquals(1, s.size); assertEquals(0, kinds(s, 0)[2]); assertTrue(kinds(s, 0)[1] <= 4); box(s, 0, 50.3, 20.0, 53.3, 100.0) }

    @Test fun schuineBalkHeeftRechteRanden() { val s = Page().poly(40.0, 60.0, 200.0, 40.0, 200.0, 48.0, 40.0, 68.0).trace(); assertEquals(1, s.size); assertEquals(0, kinds(s, 0)[2])
        for (t in 5..95) { val x = 40 + 160 * t / 100.0; val y = 60 - 20 * t / 100.0; assertTrue(ink(s, x, y + .4)); assertTrue(!ink(s, x, y - .4)); assertTrue(ink(s, x, y + 7.6)); assertTrue(!ink(s, x, y + 8.4)) } }

    @Test fun rafelsVerdwijnen() { val p = Page().rect(40.0, 60.0, 180.0, 8.0); for (k in 0 until 180 step 7) p.rect(40.0 + k, 59.5, 3.0, 1.0); val s = p.trace()
        assertEquals(1, s.size); assertTrue("te veel stukken: ${s.curves}", s.curves <= 8) }

    @Test fun puntIsRond() { val s = Page().oval(80.4, 70.7, 3.0, 3.0).trace(); assertEquals(1, s.size); box(s, 0, 77.4, 67.7, 83.4, 73.7)
        val b = path(s, 0); for (a in 0 until 360 step 15) { val c = Math.cos(Math.toRadians(a.toDouble())); val d = Math.sin(Math.toRadians(a.toDouble())); assertTrue(b.contains(80.4 + 2.65 * c, 70.7 + 2.65 * d)); assertTrue(!b.contains(80.4 + 3.35 * c, 70.7 + 3.35 * d)) } }

    @Test fun openNootHoudtZijnGat() { val s = Page().oval(100.0, 100.0, 9.0, 7.0).oval(100.0, 100.0, 5.0, 2.5, false).trace(); assertEquals(1, s.size); assertEquals(2, kinds(s, 0)[0])
        assertTrue(!ink(s, 100.0, 100.0)); assertTrue(!ink(s, 103.5, 100.0)); assertTrue(ink(s, 107.0, 100.0)); assertTrue(ink(s, 100.0, 104.5)) }

    @Test fun kleinGatEnDunStreepjeBlijven() { val s = Page().rect(50.0, 50.0, 9.0, 9.0).also { it.oval(54.5, 54.5, 1.6, 1.6, false) }.rect(100.0, 80.0, 40.0, 1.0).rect(100.3, 100.0, 1.2, 30.0).trace()
        assertEquals(3, s.size); assertTrue(!ink(s, 54.5, 54.5)); assertTrue(ink(s, 120.0, 80.5)); assertTrue(ink(s, 100.9, 115.0)) }

    @Test fun smalleKierBlijftOpen() { val s = Page().rect(50.0, 50.0, 20.0, 30.0).rect(71.5, 50.0, 20.0, 30.0).oval(150.0, 60.0, 8.0, 8.0).oval(167.5, 60.0, 8.0, 8.0).trace(); assertEquals(4, s.size)
        for (y in 51..79) assertTrue(!ink(s, 70.75, y.toDouble())); assertTrue(!ink(s, 158.75, 60.0)) }

    @Test fun hoekenBlijvenHoeken() { val s = Page().rect(60.0, 60.0, 50.0, 12.0).rect(60.0, 60.0, 12.0, 60.0).trace(); assertEquals(1, s.size); assertTrue(ink(s, 60.6, 60.6)); assertTrue(ink(s, 109.4, 71.4)); assertTrue(!ink(s, 72.8, 72.8)); assertTrue(ink(s, 71.4, 119.4)) }

    @Test fun balklijnenWordenStrokenEnTekensBlijvenHeel() { val p = Page(); for (l in 0..4) { p.rect(10.0, 59.0 + 14 * l, 280.0, 2.0); for (k in 0 until 270 step 23) p.rect(10.0 + k, 58.5 + 14 * l, 7.0, 1.0) }
        // Een kop op de lijn, een open noot, een maatstreep en twee herhaalpunten aan weerszijden van een lijn.
        p.oval(60.0, 88.0, 8.5, 6.5).rect(66.0, 50.0, 2.0, 38.0).oval(120.0, 95.0, 8.5, 6.5).oval(120.0, 95.0, 5.0, 3.0, false).rect(180.0, 60.0, 3.0, 56.0).oval(230.0, 81.0, 2.5, 2.5).oval(230.0, 95.0, 2.5, 2.5)
        val s = p.trace(listOf(staff(60.0))); val lines = (0 until s.size).filter { s.boxes[it * 4 + 2] - s.boxes[it * 4] > 250 }
        assertEquals(5, lines.size); lines.forEachIndexed { l, k -> box(s, k, 10.0, 59.0 + 14 * l, 290.0, 61.0 + 14 * l, .1); assertTrue(s.boxes[k * 4 + 3] - s.boxes[k * 4 + 1] < 2.2f) }
        assertEquals("kop, open noot, streep en twee punten", 10, s.size)
        assertTrue(ink(s, 60.0, 83.0) && ink(s, 60.0, 93.0) && ink(s, 53.0, 88.0)); assertTrue(!ink(s, 120.0, 95.0)); assertTrue(ink(s, 230.0, 81.0) && ink(s, 230.0, 95.0)); assertTrue(!ink(s, 230.0, 85.0))
        for (y in 62..114) assertTrue(ink(s, 181.5, y.toDouble())) }

    @Test fun lijnDieErNietStaatWordtNietGetekend() = assertEquals(0, Page().trace(listOf(staff(60.0))).size)

    @Test fun randWijktNauwelijksAf() { val p = Page().oval(100.0, 90.0, 60.0, 40.0).oval(110.0, 85.0, 30.0, 22.0, false); val s = p.trace(); val shape = path(s, 0)
        val it = shape.getPathIterator(null, .02); val c = DoubleArray(6); while (!it.isDone) { if (it.currentSegment(c) != java.awt.geom.PathIterator.SEG_CLOSE) { val a = abs(hypot((c[0] - 100) / 60, (c[1] - 90) / 40) - 1) * 40; val b = abs(hypot((c[0] - 110) / 30, (c[1] - 85) / 22) - 1) * 22; assertTrue("${c[0]},${c[1]}", minOf(a, b) < .8) }; it.next() } }

    @Test fun schrijvenEnLezen() { val p = Page().rect(20.0, 20.0, 60.0, 5.0).oval(150.0, 100.0, 30.0, 20.0).oval(150.0, 100.0, 10.0, 8.0, false); val a = p.trace(); val o = ByteArrayOutputStream(); a.write(o); val b = Shapes.read(ByteArrayInputStream(o.toByteArray()))
        assertEquals(a.w, b.w); assertEquals(a.h, b.h); assertEquals(a.size, b.size); assertEquals(a.curves, b.curves); assertTrue(a.boxes.contentEquals(b.boxes)); val again = ByteArrayOutputStream(); b.write(again); assertTrue(o.toByteArray().contentEquals(again.toByteArray()))
        for (n in listOf(0, 3, 20, o.size() / 2, o.size() - 1)) try { Shapes.read(ByteArrayInputStream(o.toByteArray().copyOf(n).copyOfRange(0, n))); throw AssertionError("half bestand gelezen") } catch (_: java.io.IOException) {} }
}
