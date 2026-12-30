package nl.joelnieuwkoop.bladmuziek.oefenen

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentLinkedQueue

/** Het ritme loopt op de klok van het geluid; het beeld kijkt welke tik je nu hoort. Stil is hetzelfde, maar dan met lege samples. */
class Metronome(private val ctx: Context) {
    var on by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    @Volatile private var tempo = Tempo()
    private var out: Out? = null; private var queue = ConcurrentLinkedQueue<Click>(); private var now: Click? = null
    private val rate = Speaker.rate(ctx)

    fun start(t: Tempo) {
        stop(); tempo = t; val q = ConcurrentLinkedQueue<Click>(); queue = q; val mix = ClickMixer(rate, t.lead)
        val o = Speaker.make(ctx, t.sound, ::stop) { b -> mix.fill(b, tempo, q::add); true }
        failed = !o.start(); if (!failed) { out = o; on = true }
    }
    /** Mag tijdens het lopen; alleen voor geluid aan of uit begint hij opnieuw. */
    fun set(t: Tempo) { val again = on && t.sound != tempo.sound; tempo = t; if (again) start(t.copy(lead = 0)) }
    fun stop() { on = false; now = null; out?.stop(); out = null }

    /** De tel die nu klinkt. Een nieuw beeld is er pas na een ruime honderdste seconde, dus zoveel kijkt hij vooruit. */
    fun heard(): Click? { val at = place(); if (at >= 0) while (true) { val c = queue.peek() ?: break; if (c.frame > at) break; queue.poll(); if (c.sub == 0) now = c }; return now }
    /** Zoveel milliseconden kan het beeld wachten tot er weer iets te zien is. */
    fun rest(): Long { val at = place(); val c = queue.peek(); return if (at < 0 || c == null) 10 else ((c.frame - at) * 1000 / rate).coerceIn(1, 40) }
    private fun place() = (out?.position() ?: -1).let { if (it < 0) -1 else it + rate * 12 / 1000 }
}
