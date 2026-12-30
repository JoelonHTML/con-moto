package nl.joelnieuwkoop.bladmuziek

import nl.joelnieuwkoop.bladmuziek.scan.PageFinder
import nl.joelnieuwkoop.bladmuziek.scan.Perspective
import nl.joelnieuwkoop.bladmuziek.scan.Quad
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random

class PageFinderTest {
    private val unit = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
    /** Een foto van een blad met notenbalken: [q] in 0..1, [desk] geeft de helderheid van de tafel, [light] die van het licht. */
    private fun photo(q: Quad?, w: Int = 900, h: Int = 1200, paper: Float = 225f, noise: Float = 8f, desk: (Float, Float) -> Float = { _, _ -> 90f }, light: (Float, Float) -> Float = { _, _ -> 1f }): PageFinder.Grey {
        val rnd = Random(7); val m = q?.let { Perspective.matrix(it.p, unit)!! }
        return PageFinder.Grey(w, h, FloatArray(w * h) { i -> val x = (i % w + .5f) / w; val y = (i / w + .5f) / h
            var v = desk(x, y)
            if (m != null) { val (a, b) = Perspective.map(m, x, y); if (a in 0f..1f && b in 0f..1f) {
                val staff = (b * 12) % 1f; v = if (a in .07f..0.93f && b in .08f..0.94f && staff < .4f && staff % .1f < .018f) 30f else if (a in .07f..0.93f && b in .08f..0.94f && staff in .1f..0.3f && (a * 40) % 1f < .3f) 50f else paper } }
            (v * light(x, y) + (rnd.nextFloat() - .5f) * 2 * noise).coerceIn(0f, 255f) })
    }
    private fun off(a: Quad, b: Quad) = (0..3).maxOf { hypot(a.x(it) - b.x(it), a.y(it) - b.y(it)) }
    private fun check(q: Quad, g: PageFinder.Grey, within: Float = .012f) { val f = PageFinder.find(g); assertNotNull("niets gevonden", f); assertTrue("${off(q, f!!)} mis: ${f.p.toList()}", off(q, f) < within) }

    private val straight = Quad(floatArrayOf(.12f, .1f, .88f, .1f, .88f, .9f, .12f, .9f))
    private val skew = Quad(floatArrayOf(.22f, .14f, .8f, .1f, .93f, .86f, .08f, .92f))

    @Test fun `recht blad op donkere tafel`() = check(straight, photo(straight))
    @Test fun `schuin blad`() = check(skew, photo(skew))
    @Test fun `gedraaid blad`() = Quad(floatArrayOf(.35f, .08f, .92f, .3f, .66f, .93f, .08f, .7f)).let { check(it, photo(it)) }
    @Test fun `liggende foto`() = check(straight, photo(straight, 1200, 900))
    @Test fun `schaduw over de helft`() = check(skew, photo(skew, desk = { _, _ -> 60f }, light = { x, _ -> 1f - .4f * x }))
    @Test fun `lichte houten tafel`() = check(skew, photo(skew, desk = { x, y -> 165f + 12f * kotlin.math.sin(x * 90 + y * 8) }))
    @Test fun `piano met witte toetsen onderaan`() = check(straight, photo(straight, desk = { x, y -> if (y > .95f && (x * 30) % 1f > .1f) 220f else 40f }), .02f)

    @Test fun `zonder blad liever niets dan onzin`() {
        assertNull(PageFinder.find(photo(null)))
        assertNull(PageFinder.find(photo(null, desk = { x, y -> 60f + 120f * x * y })))
        // Een blad dat de hele foto vult heeft geen randen om te vinden.
        assertNull(PageFinder.find(photo(Quad.ALL)))
        assertNull(PageFinder.find(photo(null, noise = 90f)))
    }

    @Test fun `hoeken komen met de klok mee vanaf linksboven`() {
        val q = PageFinder.ordered(floatArrayOf(.9f, .9f, .1f, .1f, .1f, .9f, .9f, .1f))
        assertArrayEquals(floatArrayOf(.1f, .1f, .9f, .1f, .9f, .9f, .1f, .9f), q.p, 1e-6f); assertTrue(q.convex())
    }

    @Test fun `een gedraaide knoop is geen blad`() {
        assertFalse(Quad(floatArrayOf(.1f, .1f, .9f, .9f, .9f, .1f, .1f, .9f)).convex())
        assertFalse(straight.moved(0, .87f, .89f).convex()); assertTrue(straight.moved(0, .2f, .3f).convex())
    }

    @Test fun `vier keer een kwartslag is weer hetzelfde`() {
        assertArrayEquals(skew.p, skew.turned().turned().turned().turned().p, 0f)
        // Na een kwartslag met de klok mee staat linksonder bovenaan.
        assertEquals(skew.x(3), skew.turned().x(0), 0f); assertEquals(skew.y(3), skew.turned().y(0), 0f)
    }

    @Test fun `perspectief legt hoek op hoek`() {
        val to = floatArrayOf(0f, 0f, 2480f, 0f, 2480f, 3508f, 0f, 3508f); val from = FloatArray(8) { skew.p[it] * if (it % 2 == 0) 3000 else 4000 }; val m = Perspective.matrix(from, to)!!
        for (i in 0..3) { val (x, y) = Perspective.map(m, from[i * 2], from[i * 2 + 1]); assertEquals(to[i * 2], x, .5f); assertEquals(to[i * 2 + 1], y, .5f) }
        assertNull(Perspective.matrix(FloatArray(8) { .5f }, to))
    }

    /** Een echt blad van [r] keer zo hoog als breed, schuin gefotografeerd met een camera met brandpuntsafstand [f]. */
    private fun shot(r: Float, tilt: Float, turn: Float, f: Float = 3200f, w: Int = 3000, h: Int = 4000): Quad {
        val ct = kotlin.math.cos(tilt); val st = kotlin.math.sin(tilt); val cz = kotlin.math.cos(turn); val sz = kotlin.math.sin(turn)
        return Quad(listOf(-.5f to -r / 2, .5f to -r / 2, .5f to r / 2, -.5f to r / 2).flatMap { (x, y) -> val a = x * cz - y * sz; val b = x * sz + y * cz; val z = 2f + b * st; listOf(.5f + f * a / z / w, .5f + f * b * ct / z / h) }.toFloatArray())
    }

    @Test fun `verhouding van het blad klopt ook schuin`() {
        for (tilt in listOf(0f, .2f, .45f)) for (turn in listOf(0f, .25f)) assertEquals("kanteling $tilt draai $turn", sqrt(2f), Perspective.ratio(shot(1.414f, tilt, turn), 3000, 4000), if (tilt > .3f) .3f else .09f)
        assertEquals(1.25f, Perspective.ratio(shot(1.25f, 0f, 0f), 3000, 4000), .01f)
        assertEquals(1 / sqrt(2f), Perspective.ratio(shot(1 / 1.42f, 0f, 0f), 3000, 4000), .001f)
    }

    @Test fun `maat blijft binnen de grens`() {
        val (w, h) = Perspective.size(straight, 3000, 4000, 3508); assertTrue(h <= 3508 && w > 2000)
        val (a, b) = Perspective.size(Quad.ALL, 400, 500, 3508); assertTrue(abs(a - 400) < 3 && abs(b - 500) < 3)
    }

    @Test fun `honderd willekeurige foto's`() {
        val rnd = Random(12); fun r(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
        var good = 0; var wrong = 0; var none = 0
        repeat(100) {
            val q = Quad(floatArrayOf(r(.03f, .27f), r(.03f, .22f), r(.73f, .97f), r(.03f, .22f), r(.76f, .97f), r(.78f, .97f), r(.03f, .24f), r(.78f, .97f)))
            val dark = r(20f, 170f); val grain = r(0f, 14f); val fall = r(-.35f, .35f); val stripe = r(10f, 120f)
            val g = photo(q, 450, 600, r(200f, 245f), r(2f, 12f), { x, y -> dark + grain * kotlin.math.sin(x * stripe + y * 9) }, { x, y -> 1f - kotlin.math.abs(fall) * (if (fall > 0) x else y) })
            val f = PageFinder.find(g); if (f == null) none++ else if (off(q, f) < .02f) good++ else { wrong++; println("mis ${off(q, f)} tafel $dark korrel $grain licht $fall") }
        }
        println("gevonden $good, niets $none, mis $wrong"); assertTrue("goed $good mis $wrong", good >= 90 && wrong <= 3)
    }
}
