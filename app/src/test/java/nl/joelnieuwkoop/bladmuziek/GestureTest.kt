package nl.joelnieuwkoop.bladmuziek

import nl.joelnieuwkoop.bladmuziek.gesture.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class GestureTest {
    private val rnd = Random(4)
    private fun face(l: Float, r: Float) = floatArrayOf(l, r, l - r, 0.4f).map { it + (rnd.nextFloat() - .5f) * .15f }.toFloatArray()
    private fun p(g: Gesture, v: Float = .95f) = FloatArray(3) { if (it == g.ordinal) v else (1 - v) / 2 }

    @Test fun `leert knipoog van knipperen en omlaag kijken onderscheiden`() {
        val s = buildList {
            repeat(60) { add(face(.15f, .7f) to Gesture.NEXT); add(face(.7f, .15f) to Gesture.BACK) }
            repeat(150) { add(face(.1f, .1f) to Gesture.NONE); add(face(.8f, .8f) to Gesture.NONE); add(face(.45f, .45f) to Gesture.NONE) }
        }
        val m = GestureModel.train(s)
        fun best(x: FloatArray) = Gesture.entries[m.predict(x).let { q -> q.indices.maxBy { q[it] } }]
        repeat(50) {
            assertEquals(Gesture.NEXT, best(face(.15f, .7f))); assertEquals(Gesture.BACK, best(face(.7f, .15f)))
            assertEquals(Gesture.NONE, best(face(.8f, .8f))); assertEquals(Gesture.NONE, best(face(.45f, .45f)))
        }
    }

    @Test fun `kort knipperen slaat niet om`() {
        val t = GestureTrigger()
        assertNull(t.onFrame(p(Gesture.NEXT), 1000)); assertNull(t.onFrame(p(Gesture.NEXT), 1150))
        assertNull(t.onFrame(p(Gesture.NONE), 1200)); assertNull(t.onFrame(p(Gesture.NEXT), 1300))
    }

    @Test fun `lang vasthouden slaat precies een keer om`() {
        val t = GestureTrigger()
        assertEquals(1, (1000L..6000L step 33).count { t.onFrame(p(Gesture.NEXT), it) == Gesture.NEXT })
    }

    @Test fun `na loslaten en pauze kan het opnieuw`() {
        val t = GestureTrigger(); var n = 0
        for (ms in 1000L..1400L step 33) if (t.onFrame(p(Gesture.NEXT), ms) != null) n++
        for (ms in 1433L..2900L step 33) if (t.onFrame(p(Gesture.NONE), ms) != null) n++
        for (ms in 2933L..3400L step 33) if (t.onFrame(p(Gesture.BACK), ms) != null) n++
        assertEquals(2, n)
    }

    @Test fun `gat in de beelden telt niet als vasthouden`() {
        val t = GestureTrigger()
        assertNull(t.onFrame(p(Gesture.NEXT), 1000)); assertNull(t.onFrame(p(Gesture.NEXT), 2000))
    }
}
