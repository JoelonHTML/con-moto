package nl.joelnieuwkoop.bladmuziek.oefenen

import org.junit.Assert.*
import org.junit.Test

class TurnsTest {
    /** Leert door af te spelen; [at] zegt welk blad er op dat moment voorstaat. */
    private fun learn(from: Long, to: Long, old: List<Turn> = emptyList(), at: (Long) -> Turn): List<Turn> { val l = TurnLearner(old, at(from).copy(ms = from)); for (t in from..to step 50) l.pass(at(t).copy(ms = t)); return l.turns }
    private val learned = learn(0, 60_000) { Turn(it, if (it < 20_000) 0 else if (it < 41_000) 1 else 2) }
    /** Speelt af en slaat om zoals de app dat doet; [own] zijn omslagen die je zelf doet. */
    private fun play(turns: List<Turn>, from: Long, to: Long, start: Turn, step: Long = 50, own: Map<Long, Turn> = emptyMap()): List<Turn> { val f = TurnFollower(); var here = start; val out = ArrayList<Turn>()
        for (t in from..to step step) { own[t]?.let { here = it; f.touched() }; f.step(turns, here.copy(ms = t))?.let { here = it; out += Turn(t, it.page, it.half) } }; return out }

    @Test fun `onthoudt de omslagen`() = assertEquals(listOf(0L to 0, 20_000L to 1, 41_000L to 2), learned.map { it.ms to it.page })
    @Test fun `slaat daarna zelf om, ook sneller of trager`() { for (s in listOf(25L, 50, 75)) assertEquals("$s", listOf(1, 2), play(learned, 0, 60_000, Turn(0, 0), s).map { it.page }) }
    @Test fun `begint op de goede bladzijde`() { assertEquals(listOf(1, 2), play(learned, 30_000, 50_000, Turn(0, 0)).map { it.page }); assertEquals(listOf(2), play(learned, 30_000, 50_000, Turn(0, 1)).map { it.page }) }
    @Test fun `eerder zelf omslaan wint`() = assertEquals(listOf(41_000L), play(learned, 0, 60_000, Turn(0, 0), own = mapOf(19_000L to Turn(0, 1))).map { it.ms })
    @Test fun `vooruit bladeren wordt niet teruggedraaid`() = assertEquals(emptyList<Turn>(), play(learned, 0, 40_000, Turn(0, 0), own = mapOf(10_000L to Turn(0, 3))))
    @Test fun `terugslaan voor een herhaling hoort erbij`() { val r = learn(0, 30_000) { Turn(it, if (it in 10_000 until 20_000) 1 else 0) }; assertEquals(listOf(1, 0), play(r, 0, 30_000, Turn(0, 0)).map { it.page }) }
    @Test fun `opnieuw leren vervangt alleen wat voorbijkomt`() { val r = learn(15_000, 30_000, learned) { Turn(it, if (it < 22_000) 0 else 1) }; assertEquals(listOf(0L, 15_000, 22_000, 41_000), r.map { it.ms }) }
    @Test fun `halve bladzijden`() { val r = learn(0, 9_000) { Turn(it, 0, it >= 5_000) }; assertEquals(listOf(true), play(r, 0, 9_000, Turn(0, 0)).map { it.half }) }
    @Test fun `terugspringen in de opname zet het blad terug`() { val f = TurnFollower(); f.step(learned, Turn(45_000, 2)); assertEquals(0, f.step(learned, Turn(5_000, 2))?.page) }
}
