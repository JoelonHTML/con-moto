package nl.joelnieuwkoop.bladmuziek.oefenen

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class BeatTest {
    private val rate = 48000
    /** Speelt [seconds] af zonder geluid te maken en geeft de tikken en de samples terug. */
    private fun run(seconds: Double, lead: Int = 0, tempo: (Double) -> Tempo): Pair<List<Click>, ShortArray> { val m = ClickMixer(rate, lead); val c = ArrayList<Click>(); val all = ShortArray((seconds * rate).toInt() / 480 * 480); val b = ShortArray(480)
        for (i in 0 until all.size / 480) { m.fill(b, tempo(i * .01), c::add); b.copyInto(all, i * 480) }; return c to all }

    @Test fun `loopt na een uur nog precies gelijk`() { val t = Tempo(97, Meter.M34, 3); val k = Ticker(rate, 0); var last = k.take(t); repeat(97 * 3 * 60) { last = k.take(t) }
        assertEquals(rate * .05 + 3600.0 * rate, last.frame.toDouble(), 1.5) }
    @Test fun `tikken klinken op hun eigen sample`() { val (c, s) = run(5.0) { Tempo(120) }; assertEquals(10, c.size)
        for (k in c) { val f = k.frame.toInt(); assertTrue((maxOf(0, f - 200) until f).all { s[it] == 0.toShort() }); assertTrue((f until f + 60).any { abs(s[it].toInt()) > 3000 }) }
        c.zipWithNext { a, b -> assertEquals(24000, b.frame - a.frame) } }
    @Test fun `accenten volgen de maatsoort`() { val (c, _) = run(4.0) { Tempo(240, Meter.M68) }
        assertEquals(listOf(Level.ACCENT, Level.BEAT, Level.BEAT, Level.HALF, Level.BEAT, Level.BEAT, Level.ACCENT), c.take(7).map { it.level }); assertEquals(listOf(0, 1), c.map { it.bar }.distinct().take(2))
        assertTrue(run(2.0) { Tempo(240, accent = false) }.first.all { it.level == Level.BEAT }) }
    @Test fun `onderverdeling zit ertussen`() { val (c, _) = run(2.2) { Tempo(60, split = 3) }; assertEquals(listOf(0, 1, 2, 0, 1, 2), c.take(6).map { it.sub }); assertEquals(16000, c[1].frame - c[0].frame) }
    @Test fun `aftellen gaat vooraf`() { val (c, _) = run(8.0, 2) { Tempo(120, Meter.M34) }; assertEquals(6, c.count { it.lead }); assertEquals(0 to 0, c.first { !it.lead }.let { it.bar to it.beat }) }
    @Test fun `stil is echt stil maar telt wel`() { val (c, s) = run(3.0) { Tempo(120, sound = false) }; assertEquals(6, c.size); assertTrue(s.all { it == 0.toShort() }) }
    @Test fun `ander tempo telt meteen`() { val (c, _) = run(4.0) { Tempo(if (it < 1) 30 else 300) }; val after = c.filter { it.frame > rate }; assertTrue(after.first().frame < rate * 1.2); after.zipWithNext { a, b -> assertEquals(9600.0, (b.frame - a.frame).toDouble(), 1.0) } }
    @Test fun `van maatsoort en verdeling wisselen loopt niet vast`() { val (c, _) = run(6.0) { if (it < 3) Tempo(300, Meter.M128, 4) else Tempo(300, Meter.M22, 1) }; assertTrue(c.filter { it.frame > 3.3 * rate }.all { it.beat < 2 && it.sub == 0 }) }
    @Test fun `geluid vervormt niet`() { val (_, s) = run(2.0) { Tempo(300, split = 4) }; assertTrue(s.maxOf { abs(it.toInt()) } in 15000..32000) }

    @Test fun `meetikken`() { val t = TapTempo(); assertNull(t.tap(1000)); assertEquals(120, t.tap(1500)); t.tap(2010); t.tap(2490); assertEquals(120, t.tap(3000))
        assertNull(t.tap(9000)); assertEquals(60, t.tap(10000)) }
    @Test fun `meetikken pakt een nieuw tempo snel op`() { val t = TapTempo(); var at = 0L; repeat(6) { t.tap(at); at += 1000 }; at -= 1000; var n: Int? = 0; repeat(4) { at += 400; n = t.tap(at) }; assertEquals(150, n) }
    @Test fun `meetikken blijft binnen de grenzen`() { val t = TapTempo(); t.tap(0); assertEquals(300, t.tap(60)); assertNull(TapTempo().let { it.tap(5); it.tap(5) }) }
}
