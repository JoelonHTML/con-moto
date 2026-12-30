package nl.joelnieuwkoop.bladmuziek.oefenen

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Luistert mee en geeft de toonhoogte door. Het geluid blijft in het werkgeheugen en is na een tiende seconde weer weg. */
class Tuner(private val ctx: Context) {
    /** Precieze noot, 69 is de A; null als er niets duidelijks klinkt. */
    var heard by mutableStateOf<Float?>(null); private set
    var failed by mutableStateOf(false); private set
    @Volatile private var run = 0
    @Volatile var a = 440f

    @SuppressLint("MissingPermission") // het scherm vraagt eerst toestemming
    fun listen() {
        val me = ++run; failed = false; heard = null
        Thread({
            val rate = 48000; val find = PitchFinder(rate); val hop = 2400; var rec: AudioRecord? = null
            try {
                val audio = ctx.getSystemService(AudioManager::class.java); val raw = audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
                // Ruisonderdrukking voor spraak vervormt lange tonen, dus zo onbewerkt mogelijk.
                val r = AudioRecord(if (raw) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), rate / 5 * 2)).also { rec = it }
                check(r.state == AudioRecord.STATE_INITIALIZED); r.startRecording(); check(r.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                val x = FloatArray(find.size); val b = ShortArray(hop); val needle = Needle(); var full = 0
                while (run == me) {
                    val n = r.read(b, 0, hop); check(n >= 0) { "lezen: $n" }; if (n == 0) continue
                    System.arraycopy(x, n, x, 0, x.size - n); for (i in 0 until n) x[x.size - n + i] = b[i] / 32768f
                    full += n; if (full < x.size) continue
                    val v = needle.see(find.find(x)?.let { Note.exact(it, a) }, SystemClock.elapsedRealtime()); if (run == me) heard = v
                }
            } catch (e: Exception) { Log.e("Tuner", "microfoon", e); if (run == me) failed = true } finally { rec?.run { runCatching { stop() }; release() } }
        }, "Stemapparaat").start()
    }
    fun quiet() { run++; heard = null }

    // ---- referentietoon ----
    var tone by mutableStateOf(false); private set
    @Volatile var midi = 69
    private var out: Out? = null
    fun play() { if (tone) return; val m = ToneMaker(Speaker.rate(ctx)); val mine = java.util.concurrent.atomic.AtomicBoolean(true); going = mine
        val o = Speaker.make(ctx, true, ::silence) { b -> m.fill(b, Note.hz(midi, a), mine.get()) }; if (o.start()) { out = o; tone = true } }
    private var going = java.util.concurrent.atomic.AtomicBoolean()
    /** Laat de toon kort uitsterven in plaats van af te kappen. */
    fun silence() { if (!tone) return; tone = false; going.set(false); val o = out; out = null; android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ o?.stop() }, 400) }
}
