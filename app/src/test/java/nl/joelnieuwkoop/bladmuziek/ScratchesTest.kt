package nl.joelnieuwkoop.bladmuziek

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Verzonnen bladen: drie balken met een paar noten, en daaroverheen wat een scanner of een uitgever er neerzet. */
class ScratchesTest {
    private val w = 1000; private val h = 1400; private val g = 12f
    private val staves = listOf(300, 600, 900).map { y -> ScanFix.Staff(80, Array(5) { l -> FloatArray(840) { y + l * g } }, g) }
    private fun page() = ByteArray(w * h).also { v -> for (s in staves) for (l in s.lines) for (x in s.x0..s.x1) for (d in 0..1) v[(l[0].toInt() + d) * w + x] = -1
        for (s in staves) for (x in 150..850 step 100) { box(v, x, s.top.toInt() + 14, 14, 11); box(v, x + 12, s.top.toInt() - 25, 2, 45) } }
    private fun box(v: ByteArray, x: Int, y: Int, bw: Int, bh: Int) { for (yy in y until y + bh) for (xx in x until x + bw) v[yy * w + xx] = -1 }
    private fun ink(v: ByteArray, y0: Int, y1: Int) = (y0 * w until y1 * w).count { v[it].toInt() != 0 }

    @Test fun `rij losse puntjes van de scanner gaat weg en de noten blijven`() {
        val clean = page(); val v = page(); val r = Random(4); var x = 40; while (x < 960) { box(v, x, 480, r.nextInt(1, 4), 1); x += r.nextInt(5, 19) }
        assertTrue(Scratches.wipe(v, w, h, staves, 0) > 60); assertArrayEquals(clean, v)
    }
    @Test fun `gelijkmatige streepjes zijn getekend en blijven`() {
        val v = page(); for (x in 200..700 step 20) box(v, x, 480, 10, 2); val was = v.copyOf()
        assertEquals(0, Scratches.wipe(v, w, h, staves, 0)); assertArrayEquals(was, v)
    }
    @Test fun `stippen achter en onder noten blijven ook op een blad met strepen`() {
        val v = page(); for (x in 170..870 step 100) { box(v, x, 318, 4, 4); box(v, x - 14, 370, 4, 4) }; val dots = v.copyOf(); val r = Random(7); var x = 30; while (x < 970) { box(v, x, 500, r.nextInt(1, 4), 1); x += r.nextInt(5, 19) }
        Scratches.wipe(v, w, h, staves, 0); assertArrayEquals(dots, v)
    }
    @Test fun `titel met smalle letters in de bovenrand blijft`() {
        val v = page(); for (k in 0..11) if (k % 3 == 0) box(v, 300 + k * 14, 24, 2, 16) else box(v, 300 + k * 14, 28, 9, 12); val r = Random(9); var x = 30; while (x < 970) { box(v, x, 220, r.nextInt(1, 4), 1); x += r.nextInt(5, 19) }
        val was = ink(v, 20, 45); Scratches.wipe(v, w, h, staves, 0); assertEquals(was, ink(v, 20, 45)); assertEquals(0, ink(v, 215, 225))
    }
    @Test fun `een schoon blad verandert niet`() { val v = page(); assertEquals(0, Scratches.wipe(v, w, h, staves, 0)); assertArrayEquals(page(), v) }
}
