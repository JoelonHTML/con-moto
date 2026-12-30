package nl.joelnieuwkoop.bladmuziek

import org.junit.Assert.*
import org.junit.Test

class GuardTest {
    private val y = 300f; private val g = 13f
    private fun sheet() = Sheet().apply { staff(120, 1480, y, false) }
    private fun staves(s: Sheet) = listOf(ScanFix.Staff(120, Array(5) { l -> FloatArray(1360) { y + l * g - .5f } }, g).also { it.thick = 1.6f })
    private fun Sheet.without(core: List<Int>, r: Int = 3): ByteArray { val v = ink(); for (i in core) for (dy in -r..r) for (dx in -r..r) v[i + dy * w + dx] = 0; return v }

    @Test fun `een gewiste noot komt terug`() { val s = sheet(); val c = s.head(500f, y - 20, 0f); val before = s.ink(); val after = s.without(c)
        assertEquals(1, Guard.restore(before, after, s.w, s.h, staves(s))); assertTrue(c.all { (after[it].toInt() and 255) > 200 }); assertTrue(Guard.judge(before, after, s.w, s.h, staves(s)).trust) }
    @Test fun `een gewiste punt en dunne boog komen terug`() { val s = sheet(); val a = s.dot(600f, y + 1.5f * g, 2.3f); val b = s.arc(700f, 800f, y - 20, 10f, 1.4f); val before = s.ink(); val after = s.without(a + b)
        for (l in 0..4) for (x in 590..610) for (d in -1..1) { val i = (y + l * g).toInt() * s.w + d * s.w + x; after[i] = before[i] }
        assertEquals(2, Guard.restore(before, after, s.w, s.h, staves(s))); assertTrue((a + b).all { (after[it].toInt() and 255) > 150 }) }
    @Test fun `stof en waas komen niet terug`() { val s = sheet(); val a = s.box(600f, y - 20, 602f, y - 19); val before = s.ink(); for (yy in 230..270) for (x in 900..960) { val i = yy * s.w + x; before[i] = (60 - 2 * maxOf(kotlin.math.abs(x - 930), kotlin.math.abs(yy - 250))).coerceAtLeast(0).toByte() }
        val after = s.without(a); assertEquals(0, Guard.restore(before, after, s.w, s.h, staves(s))) }
    @Test fun `gelijk blad verandert niet`() { val s = sheet(); s.head(500f, y, .6f); val before = s.ink(); val after = before.copyOf(); assertEquals(0, Guard.restore(before, after, s.w, s.h, staves(s))); assertArrayEquals(before, after) }
    @Test fun `een dichte lijn waar niets stond wordt afgekeurd`() { val s = Sheet(); s.head(500f, y, 0f); val before = s.ink(); val after = before.copyOf(); for (l in 0..4) for (x in 120 until 1480) after[(y + l * g).toInt() * s.w + x] = 255.toByte()
        assertFalse(Guard.judge(before, after, s.w, s.h, staves(s)).trust) }
    @Test fun `verzonnen inkt wordt afgekeurd`() { val s = sheet(); val before = s.ink(); val after = before.copyOf(); for (yy in 310..320) for (x in 400..900) after[(yy - 40) * s.w + x] = 255.toByte(); assertFalse(Guard.judge(before, after, s.w, s.h, staves(s)).trust) }
    @Test fun `een onderbroken haal wordt weer een geheel`() { val s = sheet(); val c = s.line(600f, y - 40, 625f, y - 15, 2f, .5f); val before = s.ink(); val after = before.copyOf(); for (i in after.indices) if (after[i].toInt() != 0) after[i] = 255.toByte()
        for (yy in 270..274) for (x in 600..630) after[yy * s.w + x] = 0
        assertTrue(Guard.judge(before, after, s.w, s.h, staves(s)).broken > 0); assertTrue(Guard.restore(before, after, s.w, s.h, staves(s)) > 0); assertTrue(c.all { (after[it].toInt() and 255) > 100 }); assertEquals(0, Guard.judge(before, after, s.w, s.h, staves(s)).broken) }
    @Test fun `een opengebroken notenkop sluit weer`() { val s = sheet(); val c = s.head(500f, y - 20, .66f, .68f, .5f); val before = s.ink(); val after = before.copyOf(); for (i in after.indices) if (after[i].toInt() != 0) after[i] = 255.toByte()
        val gap = c.filter { it % s.w in 498..502 && it / s.w < y - 20 }; assertTrue("${gap.size}", gap.size > 2); for (yy in 270..277) for (x in 498..502) after[yy * s.w + x] = 0
        Guard.restore(before, after, s.w, s.h, staves(s)); assertTrue(gap.count { (after[it].toInt() and 255) > 100 } >= gap.size * .8f); assertEquals(0, Guard.judge(before, after, s.w, s.h, staves(s)).broken); assertTrue((after[(y - 20).toInt() * s.w + 500].toInt() and 255) < 100) }
}
