package nl.joelnieuwkoop.bladmuziek

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Een getekend proefblad: vormen met zachte randen, daarna zo nodig versleten als een slechte scan. */
class Sheet(val w: Int = 1600, val h: Int = 1100, val gap: Float = 13f) {
    private val cover = FloatArray(w * h); val rnd = Random(7)
    /** Tekent een vorm en geeft de punten die er helemaal in liggen. */
    fun put(x0: Float, y0: Float, x1: Float, y1: Float, strength: Float = 1f, inside: (Float, Float) -> Boolean): List<Int> { val core = ArrayList<Int>()
        for (y in y0.toInt() - 1..y1.toInt() + 1) for (x in x0.toInt() - 1..x1.toInt() + 1) { if (x !in 0 until w || y !in 0 until h) continue
            var n = 0; for (j in 0..3) for (i in 0..3) if (inside(x + (i + .5f) / 4, y + (j + .5f) / 4)) n++
            if (n > 0) cover[y * w + x] = maxOf(cover[y * w + x], n / 16f * strength); if (n == 16) core += y * w + x }
        return core }
    fun box(x0: Float, y0: Float, x1: Float, y1: Float, strength: Float = 1f) = put(x0, y0, x1, y1, strength) { x, y -> x >= x0 && x < x1 && y >= y0 && y < y1 }
    fun dot(cx: Float, cy: Float, r: Float) = put(cx - r, cy - r, cx + r, cy + r) { x, y -> hypot(x - cx, y - cy) <= r }
    /** Een notenkop; [hole] is de grootte van het gat (0 = dicht). */
    fun head(cx: Float, cy: Float, hole: Float, wide: Float = .62f, strength: Float = 1f): List<Int> { val a = -.42f; val rx = gap * wide; val ry = gap * .47f
        fun oval(x: Float, y: Float, kx: Float, ky: Float): Boolean { val dx = x - cx; val dy = y - cy; val u = dx * cos(a) - dy * sin(-a); val v = dx * sin(-a) + dy * cos(a); return (u / kx) * (u / kx) + (v / ky) * (v / ky) <= 1 }
        return put(cx - gap, cy - gap, cx + gap, cy + gap, strength) { x, y -> oval(x, y, rx, ry) && (hole == 0f || !oval(x, y, rx * hole, ry * hole)) } }
    /** Een boog van [x0] naar [x1] op hoogte [y], [rise] omhoog, in het midden [thick] dik. */
    fun arc(x0: Float, x1: Float, y: Float, rise: Float, thick: Float) = put(x0, minOf(y, y - rise) - thick, x1, maxOf(y, y - rise) + thick) { px, py -> val t = (px - x0) / (x1 - x0); if (t < 0 || t > 1) false else { val m = 4 * t * (1 - t); abs(py - (y - rise * m)) <= .7f + thick / 2 * sqrt(m) } }
    /** Een rechte haal van punt naar punt. */
    fun line(ax: Float, ay: Float, bx: Float, by: Float, thick: Float, strength: Float = 1f) = put(minOf(ax, bx) - thick, minOf(ay, by) - thick, maxOf(ax, bx) + thick, maxOf(ay, by) + thick, strength) { x, y -> val dx = bx - ax; val dy = by - ay; val t = (((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f); hypot(x - ax - t * dx, y - ay - t * dy) <= thick / 2 }
    fun ring(cx: Float, cy: Float, r: Float, thick: Float) = put(cx - r - thick, cy - r - thick, cx + r + thick, cy + r + thick) { x, y -> abs(hypot(x - cx, y - cy) - r) <= thick / 2 }
    fun staff(x0: Int, x1: Int, y: Float, worn: Boolean, strength: Float = 1f, lines: Int = 5) { for (l in 0 until lines) { var x = x0; while (x < x1) { val n = if (worn) 6 + rnd.nextInt(22) else x1 - x0; box(x.toFloat(), y + l * gap - .8f, minOf(x1, x + n).toFloat(), y + l * gap + .8f, strength); x += n + if (worn) 1 + rnd.nextInt(5) else 0 } } }
    fun stem(x: Float, y0: Float, y1: Float, thick: Float = 1.8f) = box(x - thick / 2, y0, x + thick / 2, y1)

    /** Pixels: [ink] en [paper] als grijswaarde, [noise] is de korrel van het papier. */
    fun pixels(ink: Int = 20, paper: Int = 255, noise: Int = 0): IntArray { val r = Random(3)
        return IntArray(w * h) { val v = (paper + (ink - paper) * cover[it] + if (noise > 0) r.nextInt(-noise, noise + 1) else 0).toInt().coerceIn(0, 255); (255 shl 24) or (v shl 16) or (v shl 8) or v } }
    fun ink(): ByteArray = ByteArray(w * h) { (cover[it] * 235).toInt().toByte() }
}
