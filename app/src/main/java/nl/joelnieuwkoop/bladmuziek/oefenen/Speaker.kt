package nl.joelnieuwkoop.bladmuziek.oefenen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat

/** Waar geluid uit komt. In de schermtests staat hier een stille versie, zie [Speaker.make]. */
interface Out {
    /** Geeft false als er geen geluid mogelijk is. */
    fun start(): Boolean
    fun stop()
    /** Het sample dat je nu hoort, of -1 als dat nog niet bekend is. */
    fun position(): Long
}

/** Schrijft op een eigen thread berekend geluid weg. [fill] geeft false als het klaar is, [lost] meldt dat iets anders het geluid overneemt. */
class Speaker private constructor(private val ctx: Context, private val focus: Boolean, private val lost: () -> Unit, private val fill: (ShortArray) -> Boolean) : Out {
    @Volatile private var run = false
    @Volatile private var track: AudioTrack? = null
    private val stamp = AudioTimestamp(); private var asked = 0L; private var stamped = false
    private val main = Handler(Looper.getMainLooper()); private val audio = ctx.getSystemService(AudioManager::class.java)
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(KIND).setOnAudioFocusChangeListener({ if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) lost() }, main).build()
    // Gaat de koptelefoon eruit, dan moet de zaal niet ineens meeluisteren.
    private val unplugged = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = lost() }

    override fun start(): Boolean {
        val rate = rate(ctx); val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = runCatching { AudioTrack.Builder().setAudioAttributes(KIND).setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min, rate / 10 * 2)).setTransferMode(AudioTrack.MODE_STREAM).build().also { it.play() } }.onFailure { Log.e("Speaker", "start", it) }.getOrNull() ?: return false
        if (focus && audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { t.release(); return false }
        track = t; run = true; ContextCompat.registerReceiver(ctx, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED)
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO); val block = ShortArray(rate / 100)
            while (run) { val more = fill(block); val n = t.write(block, 0, block.size); if (n < 0) { Log.e("Speaker", "schrijven: $n"); main.post(lost); break }; if (!more) break }
            // Wat al klaarstond laten uitklinken, behalve als er gestopt is.
            runCatching { if (run) { t.stop(); Thread.sleep(150) } else { t.pause(); t.flush() } }; track = null; t.release()
        }, "Geluid").start()
        return true
    }
    override fun stop() { if (!run) return; run = false; runCatching { ctx.unregisterReceiver(unplugged) }; if (focus) audio.abandonAudioFocusRequest(request) }

    override fun position(): Long { val t = track ?: return -1; val now = System.nanoTime()
        // Het toestel weet precies welk sample er klinkt. Een paar keer per seconde vragen is genoeg, daartussen loopt de klok door.
        return try { if (!stamped || now - asked > 300_000_000) { stamped = t.getTimestamp(stamp); asked = now }
            if (stamped) stamp.framePosition + (now - stamp.nanoTime) * t.sampleRate / 1_000_000_000 else -1 } catch (e: IllegalStateException) { -1 } }

    companion object {
        private val KIND = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        fun rate(ctx: Context) = ctx.getSystemService(AudioManager::class.java).getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()?.takeIf { it in 22050..96000 } ?: 48000
        var make: (Context, Boolean, () -> Unit, (ShortArray) -> Boolean) -> Out = ::Speaker
    }
}
