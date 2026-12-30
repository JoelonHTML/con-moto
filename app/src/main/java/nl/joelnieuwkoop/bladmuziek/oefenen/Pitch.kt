package nl.joelnieuwkoop.bladmuziek.oefenen

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Noot [midi] (69 is de A) en hoeveel honderdsten van een halve toon het ernaast zit. */
data class Note(val midi: Int, val cents: Float) {
    val name get() = NAMES[Math.floorMod(midi, 12)]; val other get() = OTHER[Math.floorMod(midi, 12)]; val octave get() = Math.floorDiv(midi, 12) - 1
    companion object {
        val NAMES = listOf("C", "Cis", "D", "Es", "E", "F", "Fis", "G", "Gis", "A", "Bes", "B")
        private val OTHER = listOf(null, "Des", null, "Dis", null, null, "Ges", null, "As", null, "Ais", null)
        fun exact(hz: Float, a: Float) = 69 + 12 * log2(hz / a)
        fun of(hz: Float, a: Float) = of(exact(hz, a))
        fun of(exact: Float) = exact.roundToInt().let { Note(it, (exact - it) * 100) }
        fun hz(midi: Int, a: Float) = a * 2f.pow((midi - 69) / 12f)
    }
}

/**
 * Zoekt de toonhoogte met YIN: bij welke verschuiving lijkt het geluid het meest op zichzelf? Daarna wordt over steeds meer trillingen gemeten,
 * waardoor ook hoge tonen tot op een honderdste van een halve toon kloppen. Het venster past twee trillingen van de laagste A van een piano.
 */
class PitchFinder(private val rate: Int, low: Float = 26f, high: Float = 4600f) {
    private val most = ceil(rate / low).toInt(); private val least = (rate / high).toInt().coerceAtLeast(2); private val window = (rate * .085).toInt()
    val size = window + most + 2
    private val d = FloatArray(most + 2); private val x = FloatArray(size)

    fun find(sound: FloatArray): Float? {
        val mean = sound.average().toFloat(); for (i in x.indices) x[i] = sound[i] - mean
        var power = 0f; for (v in x) power += v * v
        if (sqrt(power / size) < .0008f) return null
        for (lag in 1..most + 1) { var s = 0f; for (i in 0 until window) { val e = x[i] - x[i + lag]; s += e * e }; d[lag] = s }
        // Genormeerd op het gemiddelde tot daar: 0 is een volmaakte herhaling.
        var sum = 0f; var best = 0; var low = 1f; var hit = 0
        for (lag in 1..most) { sum += d[lag]; if (lag < least || sum == 0f) continue; val n = d[lag] * lag / sum
            if (hit > 0) { if (n < low) { low = n; hit = lag } else break } else if (n < .12f) { hit = lag; low = n } else if (n < low) { low = n; best = lag } }
        val lag = if (hit > 0) hit else if (low < .28f) best else return null
        if (lag <= least) return null
        val limit = maxOf(d[lag] * 3, power / size * window * .7f)
        val wide = (lag * .02f).toInt().coerceAtLeast(1); var period = valley(lag, wide); var total = period; var n = 1; val slack = maxOf(2f, period * .08f)
        while (total * 2 + slack + wide + 1 < most) { val from = (total * 2 - slack).toInt(); val to = ceil(total * 2 + slack).toInt()
            val at = (from..to).minBy { d[it] }; if (at == from || at == to || d[at] > limit) break; total = valley(at, wide); n *= 2; period = total / n }
        return rate / period
    }
    /** Het echte dal ligt tussen de metingen in. Een parabool door [k] punten aan elke kant middelt de ruis eruit. */
    private fun valley(i: Int, k: Int): Float { val w = minOf(k, i - 1, most + 1 - i); var s0 = 0.0; var s1 = 0.0; var s2 = 0.0; var q2 = 0.0; var q4 = 0.0
        for (j in -w..w) { val v = (d[i + j] - d[i]).toDouble(); val q = j.toDouble() * j; s0 += v; s1 += v * j; s2 += v * q; q2 += q; q4 += q * q }
        val n = 2 * w + 1; val bend = (n * s2 - q2 * s0) / (n * q4 - q2 * q2); return if (bend <= 0) i.toFloat() else (i - s1 / q2 / (2 * bend)).toFloat().coerceIn(i - w - 1f, i + w + 1f) }
}

/** Maakt de aanwijzer rustig: een enkele uitschieter telt niet, een nieuwe noot wel meteen, en na het loslaten blijft hij even staan. */
class Needle(private val hold: Long = 1500) {
    private val last = ArrayDeque<Float>(); private var odd = 0; private var seen = 0L
    fun see(exact: Float?, ms: Long): Float? {
        if (exact == null) { if (ms - seen > hold) last.clear(); return middle() }
        val m = middle()
        if (m != null && abs(exact - m) > .6f) { if (++odd < 3) return m; last.clear() }
        odd = 0; seen = ms; last.addLast(exact); if (last.size > 7) last.removeFirst(); return middle()
    }
    private fun middle(): Float? { if (last.isEmpty()) return null; val s = last.sorted(); val cut = s.size / 4; return s.subList(cut, s.size - cut).average().toFloat() }
}

/** Een zachte orgelachtige toon. Aan, uit en van noot wisselen gaat zonder tik. */
class ToneMaker(private val rate: Int) {
    private var phase = 0.0; private var loud = 0.0; private var now = 0.0
    /** Geeft false als hij helemaal is weggestorven. */
    fun fill(out: ShortArray, hz: Float, on: Boolean): Boolean {
        if (now == 0.0) now = hz.toDouble()
        for (i in out.indices) {
            now += (hz - now) * .002; loud += ((if (on) .5 else .0) - loud) * .0012; phase = (phase + now / rate) % 1.0
            var s = 0.0; for (h in PARTS.indices) if (now * (h + 1) < rate * .45) s += PARTS[h] * sin(2 * PI * phase * (h + 1))
            out[i] = (s * loud * 32767).toInt().toShort()
        }
        return on || loud > .0005
    }
    private companion object { val PARTS = doubleArrayOf(.62, .3, .16, .1, .05, .04) }
}
