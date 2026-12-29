package nl.joelnieuwkoop.bladmuziek

import org.junit.Assert.*
import org.junit.Test

class ScanFixTest {
    private val w = 1200; private val h = 1000
    private fun page(paper: Int) = IntArray(w * h) { rgb(paper) }
    private fun rgb(v: Int) = (255 shl 24) or (v shl 16) or (v shl 8) or v
    private fun IntArray.box(x: Int, y: Int, bw: Int, bh: Int, v: Int) { for (yy in y until y + bh) for (xx in x until x + bw) this[yy * w + xx] = rgb(v) }
    private fun IntArray.at(x: Int, y: Int) = this[y * w + x] and 255
    private fun IntArray.staff(y: Int, v: Int, gap: Boolean) { for (l in 0..4) for (x in 100 until 1100) if (!gap || x % 24 > 7) box(x, y + l * 12, 1, 2, v) }

    @Test fun `grijs papier wordt wit en inkt zwart`() {
        val p = page(190); p.staff(300, 90, false); p.box(400, 318, 14, 11, 60); ScanFix.clean(p, w, h)
        assertEquals(255, p.at(50, 50)); assertTrue(p.at(406, 323) < 40); assertTrue(p.at(800, 300) < 120)
    }
    @Test fun `gaten in een balklijn worden gevuld`() {
        val p = page(255); p.staff(300, 120, true); ScanFix.clean(p, w, h)
        val lit = (200 until 1000).count { x -> (300..301).any { p.at(x, it) < 150 } }
        assertTrue("$lit van 800", lit > 740)
    }
    @Test fun `een losse streep wordt geen balklijn`() {
        val p = page(255); p.staff(300, 60, false); for (x in 100 until 1100) if (x % 24 > 7) p.box(x, 700, 1, 2, 120)
        ScanFix.clean(p, w, h); assertTrue((200 until 1000).count { p.at(it, 700) > 200 } > 130)
    }
    @Test fun `stof verdwijnt maar punten en kantlijntekst blijven`() {
        val p = page(255); p.staff(300, 60, false)
        p.box(600, 800, 1, 1, 0); p.box(500, 318, 14, 11, 0); p.box(518, 321, 4, 4, 0); p.box(6, 330, 2, 12, 0)
        ScanFix.clean(p, w, h)
        assertEquals("stofje", 255, p.at(600, 800)); assertTrue("punt achter noot", p.at(519, 322) < 60); assertTrue("letter in kantlijn", p.at(6, 336) < 90)
    }
    @Test fun `rode potloodstreep blijft rood`() {
        val p = page(255); p.staff(300, 60, false); for (y in 600..610) for (x in 300..360) p[y * w + x] = 0xFFE03030.toInt()
        ScanFix.clean(p, w, h); assertEquals(0xFFE03030.toInt(), p[605 * w + 330])
    }
}
