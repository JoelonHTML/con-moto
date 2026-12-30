package nl.joelnieuwkoop.bladmuziek

import android.content.Context
import android.hardware.input.InputManager
import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * Houdt bij wat de pen doet. Elk merk meldt zijn knop anders: als knop op de aanraking, of (Xiaomi, pennen met bluetooth) als toets.
 * Ook weten we zo of een aanraking vlak na de pen waarschijnlijk de muis van je hand is.
 */
object PenWatch {
    private var seen = -100_000L; private var touched = -100_000L; private var key = false; private var plain = false

    fun see(e: MotionEvent) {
        val t = e.getToolType(e.actionIndex); if (t != MotionEvent.TOOL_TYPE_STYLUS && t != MotionEvent.TOOL_TYPE_ERASER) return
        see(e.eventTime, e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE || e.actionMasked == MotionEvent.ACTION_UP, e.actionMasked == MotionEvent.ACTION_MOVE, e.buttonState)
    }
    internal fun see(time: Long, touch: Boolean, moving: Boolean, buttons: Int) { seen = time; if (touch) touched = time; if (moving && buttons and MotionEvent.BUTTON_PRIMARY == 0) plain = true }

    /** Zijknop ingedrukt? Sommige schermen melden bij elke aanraking 'hoofdknop'; die telt alleen als deze pen ook zonder kan. */
    fun button(buttons: Int) = key || buttons and SIDE != 0 || (plain && buttons and MotionEvent.BUTTON_PRIMARY != 0)

    /** De pen is of was net bij het scherm: dan tekent een vinger niet. */
    fun near(now: Long) = now - seen < 2000
    /** Een aanraking die vlak na of tijdens het schrijven begon, hoort bij de schrijvende hand en slaat niet om. */
    fun palm(down: Long) = touched > down - 400

    fun isPenKey(code: Int) = code in KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY..KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL
    /** Penknoppen die als toets binnenkomen. Geeft true als de toets bij de pen hoorde en dus geen pedaal is. */
    fun key(e: KeyEvent): Boolean {
        val page = e.keyCode == KeyEvent.KEYCODE_PAGE_UP || e.keyCode == KeyEvent.KEYCODE_PAGE_DOWN
        if (!isPenKey(e.keyCode) && !(page && XIAOMI && (key || near(e.eventTime)))) return false
        key = e.action == KeyEvent.ACTION_DOWN; return true
    }

    /** Kan dit scherm met een pen overweg? Zo niet, dan staat tekenen met de vinger vanzelf aan. */
    fun supported(ctx: Context) = runCatching { val m = ctx.getSystemService(InputManager::class.java); m.inputDeviceIds.any { m.getInputDevice(it)?.supportsSource(InputDevice.SOURCE_STYLUS) == true } }.getOrDefault(true)

    private const val SIDE = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_TERTIARY
    private val XIAOMI = Build.MANUFACTURER.equals("Xiaomi", true)

    /** Pennen zonder drukmeting geven steeds 0 of steeds 1. Dan is een gewone, gelijkmatige lijn beter dan een dunne of een vette. [pts] = x, y, druk ... */
    fun even(pts: FloatArray): FloatArray {
        if (pts.size < 3) return pts
        val p = pts[2]; if (p > .001f && p < .999f) return pts
        for (i in 5 until pts.size step 3) if (kotlin.math.abs(pts[i] - p) > .001f) return pts
        for (i in 2 until pts.size step 3) pts[i] = .5f
        return pts
    }
}
