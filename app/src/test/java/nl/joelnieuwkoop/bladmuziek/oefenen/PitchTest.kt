package nl.joelnieuwkoop.bladmuziek.oefenen

import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.sin

class PitchTest {
    private val rate = 48000; private val find = PitchFinder(rate); private val dice = Random(7)
    /** [parts]: hoe sterk elke boventoon is, te beginnen bij de grondtoon. */
    private fun sound(hz: Double, vararg parts: Double, noise: Double = 0.0, loud: Double = .2): FloatArray { val p = DoubleArray(parts.size) { dice.nextDouble() * 6 }
        return FloatArray(find.size) { i -> (loud * (parts.indices.sumOf { h -> if (hz * (h + 1) < rate / 2) parts[h] * sin(2 * PI * hz * (h + 1) * i / rate + p[h]) else 0.0 } + noise * dice.nextGaussian())).toFloat() } }
    private fun cents(a: Float?, hz: Double) = if (a == null) Double.NaN else 1200 * log2(a / hz)
    private fun check(max: Double, midi: IntRange, make: (Double) -> FloatArray) { val bad = midi.mapNotNull { m -> val hz = Note.hz(m, 440f) * 1.004; val c = cents(find.find(make(hz)), hz); if (abs(c) <= max) null else "${Note(m, 0f).name}${Note(m, 0f).octave}: $c" }; assertTrue(bad.toString(), bad.isEmpty()) }

    @Test fun `zuivere toon over het hele klavier`() = check(1.0, 24..108) { sound(it, 1.0) }
    @Test fun `piano en orgel met boventonen`() = check(1.0, 24..108) { sound(it, .7, .5, .35, .25, .15, .1) }
    @Test fun `lage snaar met zwakke grondtoon`() = check(1.5, 24..55) { sound(it, .08, .6, .5, .5, .3, .3, .2) }
    @Test fun `open orgelpijp met vooral even boventonen`() = check(1.5, 36..90) { sound(it, .5, .8, .1, .3) }
    @Test fun `met ruis van de zaal`() = check(3.0, 28..96) { sound(it, .8, .4, .2, noise = .08) }
    @Test fun `zachte toon telt mee`() = check(1.0, 40..90) { sound(it, .7, .3, loud = .004) }
    @Test fun `ruis en stilte zijn geen noot`() { repeat(30) { assertNull(find.find(FloatArray(find.size) { (dice.nextGaussian() * .1).toFloat() })) }; assertNull(find.find(FloatArray(find.size))) }
    @Test fun `eigen referentietoon is zuiver`() { for (m in 36..96 step 5) { val t = ToneMaker(rate); val b = ShortArray(rate); val hz = Note.hz(m, 442f); t.fill(b, hz, true); val c = cents(find.find(FloatArray(find.size) { b[rate - find.size + it] / 32768f }), hz.toDouble()); assertEquals("noot $m", 0.0, c, 1.0)
        assertTrue(b.maxOf { abs(it.toInt()) } < 32000) } }
    @Test fun `toon sterft uit zonder tik`() { val t = ToneMaker(rate); val b = ShortArray(rate / 2); t.fill(b, 440f, true); val before = b.last().toInt(); assertFalse(t.fill(b, 440f, false)); assertTrue(abs(b[0] - before) < 3000); assertTrue(abs(b.last().toInt()) < 20) }

    @Test fun `namen en andere hoogte van de A`() { assertEquals(Note(69, 0f), Note.of(440f, 440f)); assertEquals("A", Note.of(442f, 442f).name); assertEquals(4, Note(60, 0f).octave); assertEquals("Bes", Note(70, 0f).name); assertEquals(7.85f, Note.of(442f, 440f).cents, .05f)
        assertEquals(-1, Note(3, 0f).octave) }
    @Test fun `naald is rustig maar volgt een nieuwe noot`() { val n = Needle(); var t = 0L; fun see(v: Float?) = n.see(v, t).also { t += 50 }
        repeat(6) { see(60f) }; assertEquals(60f, see(72f)!!, .01f); assertEquals(60f, see(60f)!!, .01f); repeat(3) { see(64f) }; assertEquals(64f, see(64f)!!, .01f)
        assertNotNull(see(null)); t += 2000; assertNull(see(null)) }
}
