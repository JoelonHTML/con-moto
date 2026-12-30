package nl.joelnieuwkoop.bladmuziek

import org.junit.Assert.*
import org.junit.Test

class LetteringTest {
    private fun block(text: String, w: Int, h: Int, ok: (Int, Int) -> Boolean): Glyph { val sw = w + 8; val v = ByteArray(sw * (h + 8)); for (y in 0 until h) for (x in 0 until w) if (ok(x, y)) v[(y + 4) * sw + x + 4] = -1; return Lettering.glyph(text, v, sw, h + 8, 10f)!! }
    private val f = block("f", 20, 28) { x, y -> x in 7..12 || y in 8..11 }; private val p = block("p", 18, 18) { x, y -> x < 6 || y < 6 }

    @Test fun `vorm heeft de goede maat en staat in het midden`() { assertEquals(2f, f.w, .15f); assertEquals(2.8f, f.h, .15f); val n = f.path.split(' ').mapNotNull { it.toFloatOrNull() }; val xs = n.filterIndexed { i, _ -> i % 2 == 0 }; assertEquals(0f, (xs.min() + xs.max()) / 2, .05f) }
    @Test fun `opslaan en teruglezen geeft hetzelfde en kapotte regels tellen niet`() { val r = Lettering.read(Lettering.write(listOf(f, p)) + "\nkapot|1|2\n"); assertEquals(listOf("f", "p"), r.map { it.text }); assertEquals(f.path, r[0].path); assertArrayEquals(p.mask, r[1].mask); assertEquals(1f, f.like(r[0]), 1e-4f) }
    @Test fun `ff en pp komen uit de eigen letters`() { val r = Lettering.complete(mapOf("f" to f, "p" to p)); assertEquals(setOf("f", "p", "ff", "pp"), r.keys); assertEquals(f.h, r["ff"]!!.h, 1e-4f); assertTrue(r["ff"]!!.w > f.w * 1.3f); assertEquals(2 * f.path.count { it == 'Z' }, r["ff"]!!.path.count { it == 'Z' }) }
    @Test fun `eigen tekens gaan voor en wat mist komt uit een ander stuk`() { val r = Lettering.borrow(mapOf("f" to f), listOf(mapOf("p" to p, "f" to p))); assertSame(f, r["f"]); assertSame(p, r["p"]); assertNull(r["mf"]) }
    @Test fun `iets heel anders wordt niet goedgekeurd`() { assertTrue(Lettering.score(block("mf", 30, 24) { x, y -> x < 3 || y < 3 || x > 26 || y > 20 }) < .84f); assertTrue(Lettering.score(block("p", 26, 28) { x, y -> x < 3 || y < 3 || x > 22 || y > 24 }) < .84f) }

    @Test fun `een vorm die net buiten zijn vak steekt geeft geen fout`() {
        val own = ByteArray(12 * 10) { -1 }; val m = Lettering.mask(own, 12, 10, -1.6f, -1.4f, 13.2f, 11.7f)
        assertEquals(256, m.size); assertTrue(m.count { it.toInt() != 0 } > 100)
    }
}
