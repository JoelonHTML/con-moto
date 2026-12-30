@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package nl.joelnieuwkoop.bladmuziek.oefenen

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import java.io.File
import kotlin.math.pow

/** Speelt een opname. De speler zelf komt er pas als je op afspelen tikt. */
class Tape(private val ctx: Context, private val file: (Recording) -> File) {
    private var player: ExoPlayer? = null; private var mark: PlayerMessage? = null
    var now by mutableStateOf<Recording?>(null); private set
    var playing by mutableStateOf(false); private set
    /** Plek in de opname, in milliseconden bij gewoon tempo. */
    var at by mutableLongStateOf(0); private set
    var loop by mutableStateOf<Loop?>(null); private set
    /** Er is afgespeeld en nog niet weggeklikt: de balk blijft in beeld. */
    var open by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set

    fun load(r: Recording) {
        if (now?.id == r.id) return
        now = r; at = 0; loop = null; failed = false; playing = false; player?.run { stop(); clearMediaItems() }; mark?.cancel(); mark = null
    }
    private fun ready(): ExoPlayer? { val r = now ?: return null
        val p = player ?: build().also { player = it }
        if (p.mediaItemCount == 0 || p.playbackState == Player.STATE_IDLE) { p.setMediaItem(MediaItem.fromUri(Uri.fromFile(file(r))), at); p.prepare(); sound(r); mark() }
        return p
    }
    // De index van het bestand zelf gebruiken: anders klopt de plek niet bij mp3's met wisselende kwaliteit.
    private fun build() = ExoPlayer.Builder(ctx, DefaultMediaSourceFactory(ctx, DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING).setConstantBitrateSeekingEnabled(true)))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true).setHandleAudioBecomingNoisy(true).build().apply {
            addListener(object : Player.Listener {
                // Tijdens een sprong is het even stil; dat telt niet als stoppen.
                override fun onEvents(p: Player, e: Player.Events) { playing = p.playWhenReady && p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE && (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING); tick() }
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) loop?.let { seekTo(it.a) } ?: run { pause(); seekTo(0); at = 0 } }
                override fun onPlayerError(e: PlaybackException) { Log.e("Tape", "afspelen", e); failed = true; playing = false }
            }) }

    fun play() { failed = false; val p = ready() ?: return; loop?.let { if (at < it.a - 50 || at >= it.b - 50) p.seekTo(it.a) }; open = true; p.play() }
    fun pause() { player?.pause(); tick() }
    fun toggle() = if (playing) pause() else play()
    fun close() { pause(); open = false }
    /** De opname is weg. */
    fun drop() { mark?.cancel(); mark = null; player?.run { stop(); clearMediaItems() }; now = null; loop = null; at = 0; failed = false }
    fun seek(ms: Long) { at = ms.coerceIn(0, now?.ms ?: 0); player?.takeIf { it.mediaItemCount > 0 }?.seekTo(at) }
    /** Snelheid en toonhoogte staan los van elkaar. */
    fun sound(r: Recording) { now = r; player?.run { playbackParameters = PlaybackParameters(r.speed, 2f.pow(r.semis / 12f)); volume = r.volume } }
    fun repeat(l: Loop?) { loop = l; mark(); if (l != null && at !in l.a until l.b) seek(l.a) }
    /** De speler springt zelf terug zodra hij bij B is; dat is veel preciezer dan het vanaf het scherm bijhouden. */
    private fun mark() { mark?.cancel(); mark = null; val l = loop ?: return; val p = player ?: return
        mark = p.createMessage { _, _ -> if (loop == l) p.seekTo(l.a) }.setLooper(Looper.getMainLooper()).setPosition(l.b).setDeleteAfterDelivery(false).send() }
    fun tick() { player?.takeIf { it.mediaItemCount > 0 && it.playbackState != Player.STATE_IDLE }?.let { at = it.currentPosition } }
    fun release() { mark?.cancel(); mark = null; player?.release(); player = null; playing = false; open = false }
}
