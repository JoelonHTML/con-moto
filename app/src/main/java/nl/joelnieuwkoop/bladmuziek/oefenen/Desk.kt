package nl.joelnieuwkoop.bladmuziek.oefenen

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Kind(val label: String) { BEAT("Metronoom"), TUNE("Stemmen"), TAPE("Opname") }

/** Alles wat bij het oefenen van een stuk hoort. Er klinkt steeds maar een ding tegelijk. */
class Desk(ctx: Context, val practice: Practice, val id: String) {
    val metronome = Metronome(ctx); val tuner = Tuner(ctx); val tape = Tape(ctx, practice::file)
    var tool by mutableStateOf(Kind.BEAT)
    val piece get() = practice.piece(id)
    init { piece.recordings.firstOrNull()?.let(tape::load) }

    fun tempo(t: Tempo, keep: Boolean = true) { practice.change(id, keep) { it.copy(tempo = t) }; metronome.set(t) }
    fun beat() { if (metronome.on) metronome.stop() else { tape.pause(); metronome.start(piece.tempo) } }
    fun play() { metronome.stop(); tape.toggle() }
    fun change(keep: Boolean = true, f: (Recording) -> Recording) { val r = tape.now ?: return; practice.change(id, r.id, keep, f); piece.recordings.firstOrNull { it.id == r.id }?.let(tape::sound) }

    // ---- omslaan bij de opname ----
    private val follower = TurnFollower(); private var learner by mutableStateOf<TurnLearner?>(null)
    val learning get() = learner != null
    fun learn(page: Int, half: Boolean) { learner = TurnLearner(tape.now?.turns.orEmpty(), Turn(tape.at, page, half)) }
    fun learned() { val l = learner ?: return; learner = null; change { it.copy(turns = l.turns, follow = true) }; follower.reset() }
    fun touched() = follower.touched()
    /** Een paar keer per seconde zolang de opname speelt. Geeft terug waar het blad heen moet. */
    fun step(page: Int, half: Boolean): Turn? { tape.tick(); val r = tape.now ?: return null; if (!tape.playing) return null; val now = Turn(tape.at, page, half)
        learner?.let { if (it.pass(now)) change(false) { r -> r.copy(turns = it.turns) }; return null }
        return if (r.follow && r.turns.size > 1) follower.step(r.turns, now) else null }

    val strip get() = metronome.on || tape.open
    fun quiet() { metronome.stop(); tape.pause(); tuner.quiet(); tuner.silence(); if (learning) learned() }
    fun close() { quiet(); tape.release(); practice.save() }
}
