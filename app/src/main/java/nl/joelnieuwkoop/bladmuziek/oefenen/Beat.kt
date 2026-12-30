package nl.joelnieuwkoop.bladmuziek.oefenen

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** Maatsoort. [half] zijn de tellen met een half accent, zoals de vierde in 6/8. */
enum class Meter(val label: String, val beats: Int, vararg val half: Int) {
    NONE("Geen", 1), M24("2/4", 2), M34("3/4", 3), M44("4/4", 4), M54("5/4", 5, 3), M64("6/4", 6, 3), M22("2/2", 2), M38("3/8", 3), M58("5/8", 5, 3), M68("6/8", 6, 3), M78("7/8", 7, 2, 4), M98("9/8", 9, 3, 6), M128("12/8", 12, 3, 6, 9)
}

/** De metronoom van een stuk. [bpm] telt de noot onder de streep: in 6/8 dus achtsten. */
data class Tempo(val bpm: Int = 90, val meter: Meter = Meter.M44, val split: Int = 1, val accent: Boolean = true, val lead: Int = 0, val sound: Boolean = true, val edge: Boolean = true) {
    val word get() = when { bpm < 60 -> "Largo"; bpm < 76 -> "Adagio"; bpm < 108 -> "Andante"; bpm < 120 -> "Moderato"; bpm < 156 -> "Allegro"; bpm < 176 -> "Vivace"; else -> "Presto" }
    fun faster(n: Int) = copy(bpm = (bpm + n).coerceIn(RANGE))
    companion object { val RANGE = 30..300 }
}

enum class Level { ACCENT, HALF, BEAT, SUB }
/** Een tik op [frame], gerekend in samples vanaf de start. [bar] is negatief tijdens het aftellen. */
class Click(val frame: Long, val bar: Int, val beat: Int, val sub: Int, val level: Level) { val lead get() = bar < 0 }

/** Zet de tikken op hun plek in samples. Er wordt opgeteld in breuken, dus ook na een uur loopt hij niet uit de pas. */
class Ticker(private val rate: Int, lead: Int) {
    private var at = rate * .05; private var bar = -lead; private var beat = 0; private var sub = 0; private var step = 0.0
    val next get() = at.toLong()

    /** Een ander tempo telt meteen: wat er nog te wachten is rekt of krimpt mee. */
    fun retime(t: Tempo, now: Long) { val s = step(t); if (step != 0.0 && s != step) at = now + (at - now).coerceAtLeast(0.0) * s / step; step = s }
    private fun step(t: Tempo) = rate * 60.0 / t.bpm / t.split

    fun take(t: Tempo): Click {
        if (sub >= t.split) { sub = 0; beat++ }
        if (beat >= t.meter.beats) { beat = 0; bar++ }
        val level = when { sub > 0 -> Level.SUB; beat == 0 && t.accent && t.meter != Meter.NONE -> Level.ACCENT; t.accent && beat in t.meter.half -> Level.HALF; else -> Level.BEAT }
        return Click(at.toLong(), bar, beat, sub, level).also { step = step(t); at += step; sub++ }
    }
}

/** Maakt het geluid van de metronoom, blok voor blok. */
class ClickMixer(private val rate: Int, lead: Int) {
    private val ticker = Ticker(rate, lead); private val sounds = Level.entries.associateWith(::sound)
    private var frame = 0L; private var ring = FloatArray(0); private var at = 0

    fun fill(out: ShortArray, t: Tempo, heard: (Click) -> Unit) {
        ticker.retime(t, frame)
        for (i in out.indices) {
            if (frame >= ticker.next) { val c = ticker.take(t); heard(c); ring = sounds.getValue(c.level); at = 0 }
            out[i] = if (t.sound && at < ring.size) (ring[at] * 32767).toInt().toShort() else 0; at++; frame++
        }
    }
    /** Een houten tik: kort, hoger bij een accent, zodat hij door orgel en slagwerk heen komt. */
    private fun sound(l: Level): FloatArray {
        val (hz, loud) = when (l) { Level.ACCENT -> 1900.0 to .92; Level.HALF -> 1500.0 to .75; Level.BEAT -> 1150.0 to .7; Level.SUB -> 850.0 to .32 }
        return FloatArray((rate * .045).toInt()) { i -> val s = i / rate.toDouble(); val rise = (s / .0006).coerceAtMost(1.0); val end = ((.045 - s) / .004).coerceAtMost(1.0)
            (loud * rise * end * exp(-s * 95) * (.78 * sin(2 * PI * hz * s) + .22 * sin(2 * PI * hz * 2.41 * s) * exp(-s * 160))).toFloat() }
    }
}

/** Tempo uit tikken. Na een lange stilte begint hij opnieuw. */
class TapTempo {
    private val taps = ArrayList<Long>()
    /** Null zolang er nog maar een tik is. */
    fun tap(ms: Long): Int? {
        if (taps.isNotEmpty() && ms - taps.last() > 2200) taps.clear()
        // Een tik die veel te vroeg of te laat komt hoort bij een nieuw tempo.
        if (taps.size > 2) { val mean = (taps.last() - taps.first()) / (taps.size - 1.0); if ((ms - taps.last()) / mean !in .6..1.6) { val l = taps.last(); taps.clear(); taps += l } }
        taps += ms; if (taps.size > 9) taps.removeAt(0)
        return if (taps.size < 2 || taps.last() == taps.first()) null else (60_000.0 * (taps.size - 1) / (taps.last() - taps.first())).roundToInt().coerceIn(Tempo.RANGE)
    }
}
