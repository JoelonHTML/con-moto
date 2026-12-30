package nl.joelnieuwkoop.bladmuziek

import android.content.Context
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Bluetoothpedalen melden zich als toetsenbord. De gangbare standen werken meteen, elk ander pedaal kun je aanleren. */
class Pedals(ctx: Context) {
    private val p = ctx.getSharedPreferences("pedaal", Context.MODE_PRIVATE)
    var next by mutableIntStateOf(p.getInt("volgende", 0)); private set
    var back by mutableIntStateOf(p.getInt("terug", 0)); private set
    /** Bij het aanleren: 1 = wacht op het pedaal voor volgende, 2 = wacht op dat voor terug. */
    var step by mutableIntStateOf(0); private set
    var same by mutableStateOf(false); private set
    val learned get() = next != 0 && back != 0

    fun learn() { step = 1; same = false }
    fun stop() { step = 0; same = false }
    fun forget() { save(0, 0); stop() }
    private fun save(n: Int, b: Int) { next = n; back = b; p.edit().putInt("volgende", n).putInt("terug", b).apply() }

    private var first = 0
    /** Vangt toetsen tijdens het aanleren; geeft true als de toets op is. */
    fun catch(e: KeyEvent): Boolean {
        if (step == 0) return false
        if (e.keyCode == KeyEvent.KEYCODE_BACK || e.keyCode == KeyEvent.KEYCODE_ESCAPE) { if (e.action == KeyEvent.ACTION_UP) stop(); return true }
        if (KeyEvent.isModifierKey(e.keyCode) || e.isSystemKey() && !e.isVolume() || PenWatch.isPenKey(e.keyCode)) return false
        if (e.action != KeyEvent.ACTION_DOWN || e.repeatCount > 0) return true
        if (step == 1) { first = e.keyCode; step = 2 } else if (e.keyCode == first) same = true else { save(first, e.keyCode); stop() }
        return true
    }
    private fun KeyEvent.isVolume() = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
    private fun KeyEvent.isSystemKey() = isSystem && keyCode !in MEDIA

    fun direction(e: KeyEvent) = direction(e.keyCode, e.isShiftPressed, next, back)

    companion object {
        private val NEXT = setOf(KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_NAVIGATE_NEXT)
        private val BACK = setOf(KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_NAVIGATE_PREVIOUS)
        private val MEDIA = setOf(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP)

        /** 1 = volgende, -1 = terug, 0 = geen omslag. Wat is aangeleerd gaat voor. */
        fun direction(code: Int, shift: Boolean, next: Int, back: Int): Int = when {
            next != 0 && code == next -> 1
            back != 0 && code == back -> -1
            shift && code == KeyEvent.KEYCODE_SPACE -> -1
            code in NEXT -> 1
            code in BACK -> -1
            else -> 0
        }
    }
}
