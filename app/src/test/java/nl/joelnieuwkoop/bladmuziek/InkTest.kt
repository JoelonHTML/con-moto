package nl.joelnieuwkoop.bladmuziek
import org.junit.Assert.*
import org.junit.Test
class InkTest {
    @Test fun `aantekeningen overleven opslaan en laden`() {
        val s = Stroke(-65536, .003f, true, floatArrayOf(.1f, .2f, .5f, .3f, .4f, .9f)); val t = Stamp(-1, .03f, "♯", .5f, .6f)
        val r = InkJson.read(InkJson.write(mapOf(0 to listOf(s, t), 7 to listOf(t), 9 to emptyList())))
        assertEquals(setOf(0, 7), r.keys)
        val a = r[0]!![0] as Stroke; assertArrayEquals(s.pts, a.pts, 1e-4f); assertTrue(a.marker); assertEquals(s.color, a.color)
        assertEquals("♯", (r[0]!![1] as Stamp).text); assertNull((r[0]!![1] as Stamp).look)
        val k = Stamp(-1, .01f, "mf", .5f, .6f, "M 0 0 L 1 1 Z"); assertEquals(k.look, (InkJson.read(InkJson.write(mapOf(0 to listOf(k))))[0]!![0] as Stamp).look)
    }
    @Test fun `gum raakt alleen wat eronder zit`() {
        val s = Stroke(0, .002f, false, floatArrayOf(.1f, .5f, .5f, .9f, .5f, .5f))
        assertTrue(InkDraw.hit(s, .5f, .503f, .008f, 1.4f)); assertFalse(InkDraw.hit(s, .5f, .52f, .008f, 1.4f)); assertFalse(InkDraw.hit(s, .95f, .5f, .008f, 1.4f))
    }
}
