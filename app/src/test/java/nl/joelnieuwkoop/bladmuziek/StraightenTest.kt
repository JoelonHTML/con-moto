package nl.joelnieuwkoop.bladmuziek

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class StraightenTest {
    private val w = 1000; private val h = 1300; private val g = 10f

    /** Een getekend blad: [bend] geeft hoeveel lager iets op (x, y) ligt dan het hoort, [lean] hoe schuin alles staat dat rechtop hoort. */
    private inner class Sheet(val lean: Float = 0f, val bend: (Float, Float) -> Float = { _, _ -> 0f }) {
        val level = ByteArray(w * h); val staves = ArrayList<ScanFix.Staff>()
        fun side(x: Float, y: Float) = x + lean * (y - h / 2)
        fun dot(x: Float, y: Float, v: Float) { val i = x.toInt(); val j = y.toInt(); if (i in 0 until w && j in 0 until h) level[j * w + i] = max(level[j * w + i].toInt() and 255, (v * 255).toInt().coerceIn(0, 255)).toByte() }
        fun box(x0: Float, y0: Float, x1: Float, y1: Float) { for (y in y0.toInt() until y1.toInt()) for (x in x0.toInt() until x1.toInt()) dot(x + .5f, y + .5f, 1f) }
        fun line(x0: Int, x1: Int, thick: Float, at: (Float) -> Float) { for (x in x0..x1) { val c = at(x + .5f); for (y in (c - 3).toInt()..(c + 3).toInt()) dot(x + .5f, y + .5f, min(c + thick / 2, y + 1f) - max(c - thick / 2, y.toFloat())) } }
        fun post(x: Float, y0: Float, y1: Float, thick: Float = 2f) { for (y in y0.toInt()..y1.toInt()) { val c = side(x, y + .5f); val yy = y + bend(c, y.toFloat()); for (i in (c - 3).toInt()..(c + 3).toInt()) dot(i + .5f, yy, min(c + thick / 2, i + 1f) - max(c - thick / 2, i.toFloat())) } }
        fun staff(x0: Int, x1: Int, y: Float) {
            val a = side(x0.toFloat(), y).toInt(); val b = side(x1.toFloat(), y).toInt()
            val s = Array(5) { j -> FloatArray(b - a + 1) { val yy = y + j * g; yy + bend(a + it + .5f, yy) - .5f } }
            staves += ScanFix.Staff(a, s, g); for (l in s) line(a, b, 1.6f) { l[(it - a).toInt().coerceIn(0, l.size - 1)] + .5f }
            var x = x0 + 40f; while (x < x1 - 20) { post(x, y - 20, y + 20); x += 45 }
        }
        fun ink(x0: Int, y0: Int, x1: Int, y1: Int, v: ByteArray = level) = (y0 until y1).sumOf { y -> (x0 until x1).count { (v[y * w + it].toInt() and 255) > 100 } }
        fun find() = Straighten.find(level, w, h, staves)
    }
    private fun full(s: Sheet) = s.apply { for (n in 0 until 7) staff(100, 900, 200f + n * 140) }

    /** Hoogte van een liggende lijn in kolom [x], rond [y]. */
    private fun height(v: ByteArray, x: Int, y: Float): Float { var a = 0f; var b = 0f; for (q in (y - 4).roundToInt()..(y + 4).roundToInt()) { val p = (v[q * w + x].toInt() and 255).toFloat(); a += p * (q + .5f); b += p }; return a / b }
    private fun flat(s: Sheet, warp: Warp, limit: Float) { val v = Straighten.apply(s.level, w, h, warp)
        for (t in s.staves) for (l in t.lines) { val y = warp.toClean((t.x0 + 20.5f) / w, (l[20] + .5f) / h).second * h
            val hs = (t.x0 + 12..t.x1 - 12 step 11).map { warp.toClean((it + .5f) / w, .5f).first * w }.map { it.toInt() }.filter { it in 5 until w - 5 }.map { height(v, it, y) }.sorted()
            // Stokken en noten kruisen de lijn; de grote meerderheid moet op dezelfde hoogte liggen.
            assertTrue("lijn golft ${hs[hs.size / 10]} .. ${hs[hs.size * 9 / 10]}", hs[hs.size * 9 / 10] - hs[hs.size / 10] < limit) } }
    private fun turns(warp: Warp) { for (x in 0..20) for (y in 0..20) { val (u, v) = warp.toClean(x / 20f, y / 20f); val (a, b) = warp.toPage(u, v); assertEquals(x / 20f, a, 1e-5f); assertEquals(y / 20f, b, 1e-5f) } }

    @Test fun `een recht blad blijft punt voor punt gelijk`() {
        val s = full(Sheet()); val warp = s.find(); assertTrue(warp.still); assertArrayEquals(s.level, Straighten.apply(s.level, w, h, warp)); assertEquals(.3f to .7f, warp.toPage(.3f, .7f))
    }
    @Test fun `een gedraaid blad wordt recht en de stokken staan rechtop`() {
        val s = full(Sheet(-.015f) { x, _ -> .015f * (x - w / 2) }); val warp = s.find(); assertFalse(warp.still); flat(s, warp, .35f); turns(warp)
        val (a, _) = warp.toClean((s.side(500f, 200f)) / w, 200f / h); val (b, _) = warp.toClean((s.side(500f, 1100f)) / w, 1100f / h); assertEquals("lood (was 13,5 punt scheef)", a * w, b * w, 2.5f)
    }
    @Test fun `een blad dat alleen scheefgetrokken is houdt zijn balken en krijgt rechte stokken`() {
        val s = full(Sheet(.025f)); val warp = s.find(); assertFalse(warp.still)
        val (a, _) = warp.toClean(s.side(500f, 200f) / w, 200f / h); val (b, _) = warp.toClean(s.side(500f, 1100f) / w, 1100f / h); assertEquals(a * w, b * w, 2f); flat(s, warp, .35f)
    }
    @Test fun `een bolle foto wordt vlak`() {
        val s = full(Sheet { x, y -> 14 * sin(x / w * 3.14f) * (y - h / 2) / h + .01f * (x - w / 2) }); val warp = s.find(); flat(s, warp, .5f); turns(warp)
    }
    @Test fun `twee bladzijden naast elkaar krijgen elk hun eigen hoek`() {
        val s = Sheet { x, _ -> if (x < w / 2) .012f * (x - 250) else -.015f * (x - 750) }
        for (n in 0 until 7) s.staff(40, 470, 150f + n * 150); for (n in 0 until 8) s.staff(530, 960, 120f + n * 140)
        val warp = s.find(); assertEquals(2, warp.zones.size); flat(s, warp, .4f); turns(warp); assertTrue(warp.crop[0] < .04f && warp.crop[2] > .96f)
    }
    @Test fun `bewaren en teruglezen geeft dezelfde afbeelding`() {
        val s = full(Sheet(-.01f) { x, y -> .01f * (x - w / 2) + 5 * sin(x / w * 3.14f) * y / h }); val warp = s.find(); val o = ByteArrayOutputStream(); warp.write(o); val back = Warp.read(ByteArrayInputStream(o.toByteArray()))
        assertTrue("${o.size()} bytes", o.size() < 16_000); assertArrayEquals(warp.crop, back.crop, 0f)
        for (x in 0..10) for (y in 0..10) { val a = warp.toPage(x / 10f, y / 10f); val b = back.toPage(x / 10f, y / 10f); assertEquals(a.first, b.first, 1e-5f); assertEquals(a.second, b.second, 1e-5f) }
        val p = Warp.none(w, h, floatArrayOf(.1f, .2f, .8f, .9f)); val q = ByteArrayOutputStream(); p.write(q); assertTrue(Warp.read(ByteArrayInputStream(q.toByteArray())).still)
    }
    @Test fun `zwarte rand en stippelstreep verdwijnen, muziek en potlood blijven`() {
        val s = full(Sheet()); val clean = s.level.copyOf()
        s.box(0f, 0f, 1000f, 25f); s.box(0f, 0f, 18f, 1300f); var y = 300; while (y < 1200) { s.box(975f, y.toFloat(), 978f, y + 9f); y += 14 }
        val keep = s.level.copyOf(); fun both(f: () -> Unit) { val a = s.ink(0, 0, w, h); f(); assertTrue(s.ink(0, 0, w, h) > a) }
        both { for (t in 0..40) s.box(50f + t * .2f, 400f + t, 54f + t * .2f, 401f + t) }          // potloodhaal in de kantlijn
        both { s.box(920f, 640f, 932f, 652f); s.box(936f, 640f, 940f, 652f) }                        // maatnummer
        both { s.line(300, 800, 1.6f) { 1130f } }                                                  // crescendostreep onder de laatste balk
        both { s.box(990f, 90f, 1000f, 104f); s.box(976f, 90f, 986f, 104f); s.box(960f, 90f, 971f, 104f) } // afgesneden tekst
        val warp = s.find(); val v = Straighten.apply(s.level, w, h, warp)
        assertEquals("rand boven", 0, s.ink(0, 0, 900, 24, v)); assertEquals("rand links", 0, s.ink(0, 30, 17, h, v)); assertEquals("streep", 0, s.ink(974, 300, 979, 1200, v))
        for (i in v.indices) if ((clean[i].toInt() and 255) > 100) assertEquals(clean[i], v[i])
        for (i in v.indices) if ((s.level[i].toInt() and 255) > 100 && keep[i].toInt() == 0) assertEquals("punt ${i % w},${i / w}", s.level[i], v[i])
    }
    @Test fun `met een enkele gevonden balk blijven alle maatstrepen staan`() {
        val s = Sheet(); s.staff(100, 900, 1100f); for (n in 0 until 6) for (x in 1..8) s.post(100f + x * 100, 150f + n * 140, 250f + n * 140, 3f)
        val v = Straighten.apply(s.level, w, h, s.find()); assertArrayEquals(s.level, v)
    }
    @Test fun `de uitsnede houdt alle inkt binnen`() {
        val s = full(Sheet(-.02f) { x, _ -> .02f * (x - w / 2) }); s.box(985f, 600f, 999f, 612f); s.box(970f, 600f, 982f, 612f); val warp = s.find(); val v = Straighten.apply(s.level, w, h, warp); val c = warp.crop
        assertTrue((c[2] - c[0]) * (c[3] - c[1]) < .95f)
        for (y in 0 until h) for (x in 0 until w) if ((v[y * w + x].toInt() and 255) > 60) assertTrue("$x,$y", x >= c[0] * w && x < c[2] * w && y >= c[1] * h && y < c[3] * h)
        val before = s.level.sumOf { it.toInt() and 255 }.toFloat(); val after = v.sumOf { it.toInt() and 255 } / (warp.k * warp.k); assertEquals(1f, after / before, .04f)
    }
    @Test fun `zonder balken gebeurt er niets behalve uitsnijden`() {
        val s = Sheet(); s.box(300f, 400f, 700f, 440f); val warp = s.find(); assertTrue(warp.still); assertEquals(.3f, warp.crop[0], .02f); assertEquals(.7f, warp.crop[2], .02f); assertArrayEquals(s.level, Straighten.apply(s.level, w, h, warp))
        assertArrayEquals(floatArrayOf(0f, 0f, 1f, 1f), Straighten.find(ByteArray(w * h), w, h, emptyList()).crop, 0f)
    }
}
