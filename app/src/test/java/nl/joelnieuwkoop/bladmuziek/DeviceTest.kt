package nl.joelnieuwkoop.bladmuziek

import android.view.KeyEvent
import android.view.MotionEvent
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

class DeviceTest {
    private val a4 = 1.4142f
    // ---- geheugen ----
    @Test fun `een grote tablet houdt wat hij had`() { val b = Budget(11_300); assertEquals(256 * 1024, b.cacheKb); assertEquals(listOf(1, 2, 3, -1, -2), b.ahead); assertEquals(2200, b.cleanWidth)
        assertEquals(1848, b.width(1848, a4)); assertEquals(2960, b.width(2960, a4)); assertEquals(1f, b.keep(20), 0f) }

    @Test fun `een blad past altijd in de voorraad en onder de grens van Android`() {
        for (ram in listOf(900, 1900, 2800, 3700, 5600, 7500, 11_300, 15_000)) { val b = Budget(ram)
            for (r in listOf(.3f, .7f, a4, 3f, 12f)) for (w in listOf(800, 1200, 1600, 2560, 2960, 3200)) { val x = b.width(w, r); val h = (x * r).roundToInt(); val bytes = 4L * x * h
                assertTrue("$ram $r $w", x in 1..w && bytes < 100_000_000 && bytes / 1024 <= b.cacheKb && maxOf(x, h) <= 8193) }
            assertTrue("$ram", b.cacheKb <= ram * 1024 / 14)
        }
    }

    @Test fun `een gewone tablet tekent een vol blad scherp`() { assertEquals(1200, Budget(3700).width(1200, a4)); assertEquals(1600, Budget(3700).width(1600, a4)) }

    @Test fun `opruimen wordt steeds strenger`() { for (ram in listOf(3000, 12_000)) { val b = Budget(ram); val l = listOf(5, 10, 15).map(b::keep); assertEquals(l.sortedDescending(), l); val m = listOf(20, 40, 60, 80).map(b::keep); assertEquals(m.sortedDescending(), m) } }

    // ---- scherm ----
    @Test fun `hoogste beeldsnelheid bij dezelfde resolutie`() {
        val now = Device.Mode(1, 1848, 2960, 60f)
        assertEquals(3, Device.fastest(now, listOf(now, Device.Mode(2, 1848, 2960, 90f), Device.Mode(3, 1848, 2960, 120f), Device.Mode(4, 924, 1480, 144f)))!!.id)
        assertEquals(1, Device.fastest(now, listOf(now))!!.id); assertNull(Device.fastest(now, emptyList()))
    }
    @Test fun `e-inkt wordt herkend, gewone tablets niet`() { assertTrue(Device.eink("ONYX", "Onyx", "NoteMax")); assertTrue(Device.eink("Boyue", "Boyue", "x")); assertFalse(Device.eink("samsung", "samsung", "SM-X910")); assertFalse(Device.eink("LENOVO", "Lenovo", "TB-J716F")) }

    // ---- pedalen ----
    private fun d(code: Int, shift: Boolean = false, n: Int = 0, b: Int = 0) = Pedals.direction(code, shift, n, b)
    @Test fun `gangbare pedaalstanden`() {
        for (k in listOf(KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MEDIA_NEXT)) assertEquals("$k", 1, d(k))
        for (k in listOf(KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS)) assertEquals("$k", -1, d(k))
        for (k in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_A, 0)) assertEquals("$k", 0, d(k))
        assertEquals(-1, d(KeyEvent.KEYCODE_SPACE, true))
    }
    @Test fun `aangeleerd pedaal gaat voor`() {
        // Stand spatie en enter: beide zouden vooruit gaan.
        assertEquals(-1, d(KeyEvent.KEYCODE_SPACE, n = KeyEvent.KEYCODE_ENTER, b = KeyEvent.KEYCODE_SPACE)); assertEquals(1, d(KeyEvent.KEYCODE_ENTER, n = KeyEvent.KEYCODE_ENTER, b = KeyEvent.KEYCODE_SPACE))
        assertEquals(1, d(KeyEvent.KEYCODE_VOLUME_UP, n = KeyEvent.KEYCODE_VOLUME_UP, b = KeyEvent.KEYCODE_VOLUME_DOWN)); assertEquals(1, d(KeyEvent.KEYCODE_PAGE_DOWN, n = KeyEvent.KEYCODE_VOLUME_UP, b = KeyEvent.KEYCODE_VOLUME_DOWN))
    }

    // ---- pen ----
    @Test fun `pen zonder druk krijgt een gewone lijn`() {
        assertEquals(.5f, PenWatch.even(floatArrayOf(0f, 0f, 1f, .1f, .1f, 1f))[2], 0f); assertEquals(.5f, PenWatch.even(floatArrayOf(0f, 0f, 0f, .1f, .1f, 0f))[5], 0f)
        val real = floatArrayOf(0f, 0f, 1f, .1f, .1f, .8f); assertArrayEquals(real.copyOf(), PenWatch.even(real), 0f)
        val half = floatArrayOf(0f, 0f, .3f, .1f, .1f, .3f); assertArrayEquals(half.copyOf(), PenWatch.even(half), 0f)
    }
    @Test fun `hoofdknop alleen gumt niet bij pennen die hem altijd melden`() {
        PenWatch.see(1000, true, true, MotionEvent.BUTTON_PRIMARY); assertFalse(PenWatch.button(MotionEvent.BUTTON_PRIMARY)); assertTrue(PenWatch.button(MotionEvent.BUTTON_STYLUS_PRIMARY)); assertTrue(PenWatch.button(MotionEvent.BUTTON_SECONDARY)); assertFalse(PenWatch.button(0))
        assertTrue(PenWatch.palm(1100)); assertTrue(PenWatch.palm(900)); assertFalse(PenWatch.palm(1500)); assertTrue(PenWatch.near(2500)); assertFalse(PenWatch.near(4000))
        PenWatch.see(5000, true, true, 0); assertTrue(PenWatch.button(MotionEvent.BUTTON_PRIMARY))
    }
}
