package nl.joelnieuwkoop.bladmuziek

import android.graphics.RectF
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Het stukje muziek vertrekt precies uit de staaf, komt precies op zijn plek op het blad aan en hapert onderweg niet. */
@RunWith(RobolectricTestRunner::class)
class FlightTest {
    private val notes = RectF(.05f, .12f, 1f, .18f); private val small = Rect(100f, 380f, 900f, 1500f); private val big = Rect(0f, 0f, 1848f, 2614f)
    private fun same(a: Rect, b: Rect) { assertEquals(a.left, b.left, .5f); assertEquals(a.top, b.top, .5f); assertEquals(a.right, b.right, .5f); assertEquals(a.bottom, b.bottom, .5f) }
    @Test fun beginEnEindKloppen() { same(small, Glide.between(small, big, notes, 0f)); same(big, Glide.between(small, big, notes, 1f)) }
    @Test fun notenGaanInEenRechteLijn() {
        fun mid(r: Rect) = (r.left + notes.centerX() * r.width) to (r.top + notes.centerY() * r.height)
        val a = mid(small); val b = mid(big)
        for (i in 0..20) { val t = i / 20f; val m = mid(Glide.between(small, big, notes, t)); assertEquals(a.first + (b.first - a.first) * t, m.first, .5f); assertEquals(a.second + (b.second - a.second) * t, m.second, .5f) }
    }
    @Test fun groeitSteeds() { var w = 0f; for (i in 0..50) Glide.between(small, big, notes, i / 50f).width.let { assertTrue(it > w); w = it } }
    @Test fun uitsnedeValtOpZijnPlek() { val on = Rect(24f, 60f, 1824f, 2500f); val area = RectF(.08f, .05f, .94f, .97f); val r = Glide.whole(on, area)
        same(on, Rect(r.left + area.left * r.width, r.top + area.top * r.height, r.left + area.right * r.width, r.top + area.bottom * r.height)) }
}
