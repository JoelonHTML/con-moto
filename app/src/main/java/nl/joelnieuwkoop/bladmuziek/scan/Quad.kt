package nl.joelnieuwkoop.bladmuziek.scan

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** Vier hoeken van een blad op een foto, in 0..1 van de foto. Met de klok mee, te beginnen linksboven: x, y, x, y ... */
class Quad(val p: FloatArray) {
    init { require(p.size == 8) }
    fun x(i: Int) = p[(i and 3) * 2]
    fun y(i: Int) = p[(i and 3) * 2 + 1]
    fun moved(i: Int, x: Float, y: Float) = Quad(p.copyOf().also { it[i * 2] = x.coerceIn(0f, 1f); it[i * 2 + 1] = y.coerceIn(0f, 1f) })
    /** Zelfde hoeken, maar het blad komt er een kwartslag met de klok mee uit. */
    fun turned() = Quad(FloatArray(8) { p[(it + 6) % 8] })
    val area get() = abs((0..3).sumOf { (x(it) * y(it + 1) - x(it + 1) * y(it)).toDouble() }).toFloat() / 2
    /** Alle hoeken naar buiten en niet te plat; anders valt er niets recht te trekken. */
    fun convex() = area > .01f && (0..3).all { i -> val ax = x(i + 1) - x(i); val ay = y(i + 1) - y(i); val bx = x(i + 2) - x(i + 1); val by = y(i + 2) - y(i + 1); ax * by - ay * bx > .04f * hypot(ax, ay) * hypot(bx, by) }

    companion object {
        /** Beginstand als er geen blad gevonden is: een ruim kader dat je zelf bijsleept. */
        val START = Quad(floatArrayOf(.08f, .08f, .92f, .08f, .92f, .92f, .08f, .92f))
        val ALL = Quad(floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f))
    }
}

object Perspective {
    /** De 3x3-afbeelding die [from] op [to] legt (elk vier punten), rij voor rij, zoals android.graphics.Matrix hem wil. */
    fun matrix(from: FloatArray, to: FloatArray): FloatArray? {
        val a = Array(8) { DoubleArray(9) }
        for (i in 0..3) {
            val x = from[i * 2].toDouble(); val y = from[i * 2 + 1].toDouble(); val u = to[i * 2].toDouble(); val v = to[i * 2 + 1].toDouble()
            a[i * 2] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u); a[i * 2 + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
        }
        for (c in 0..7) {
            val best = (c..7).maxBy { abs(a[it][c]) }; if (abs(a[best][c]) < 1e-9) return null
            val t = a[c]; a[c] = a[best]; a[best] = t
            for (r in 0..7) if (r != c) { val f = a[r][c] / a[c][c]; if (f != 0.0) for (k in c..8) a[r][k] -= f * a[c][k] }
        }
        return FloatArray(9) { if (it == 8) 1f else (a[it][8] / a[it][it]).toFloat() }
    }

    fun map(m: FloatArray, x: Float, y: Float): Pair<Float, Float> { val w = m[6] * x + m[7] * y + m[8]; return (m[0] * x + m[1] * y + m[2]) / w to (m[3] * x + m[4] * y + m[5]) / w }

    /** Hoogte gedeeld door breedte van het echte blad. Bij een schuine foto telt het perspectief mee (Zhang en He, 'Whiteboard scanning'). */
    fun ratio(q: Quad, w: Int, h: Int): Float {
        fun len(a: Int, b: Int) = hypot((q.x(a) - q.x(b)) * w, (q.y(a) - q.y(b)) * h)
        val flat = (len(0, 3) + len(1, 2)) / (len(0, 1) + len(3, 2))
        val r = tilted(q, w, h)?.takeIf { it > flat * .6f && it < flat * 1.7f } ?: flat
        // Bijna A4? Dan is het A4; zo worden alle bladen van een stuk even groot.
        val a4 = sqrt(2f)
        return when { r > a4 * .95f && r < a4 * 1.05f -> a4; r > .95f / a4 && r < 1.05f / a4 -> 1 / a4; else -> r }
    }

    private fun tilted(q: Quad, w: Int, h: Int): Float? {
        fun m(i: Int) = doubleArrayOf((q.x(i) - .5) * w, (q.y(i) - .5) * h, 1.0)
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val m1 = m(0); val m2 = m(1); val m3 = m(3); val m4 = m(2); val c = cross(m1, m4)
        val k2 = dot(c, m3) / dot(cross(m2, m4), m3); val k3 = dot(c, m2) / dot(cross(m3, m4), m2)
        val n2 = DoubleArray(3) { k2 * m2[it] - m1[it] }; val n3 = DoubleArray(3) { k3 * m3[it] - m1[it] }
        val side = maxOf(w, h).toDouble(); val z = n2[2] * n3[2]
        // Alleen als beide richtingen echt wijken ligt de brandpuntsafstand vast.
        if (abs(n2[2]) < .02 || abs(n3[2]) < .02) return null
        val f2 = -(n2[0] * n3[0] + n2[1] * n3[1]) / z
        if (f2 < side * side * .16 || f2 > side * side * 9) return null
        return sqrt((n3[0] * n3[0] + n3[1] * n3[1] + n3[2] * n3[2] * f2) / (n2[0] * n2[0] + n2[1] * n2[1] + n2[2] * n2[2] * f2)).toFloat()
    }

    /** Maat van het rechtgezette blad: zo scherp als de foto is, met [max] als langste kant. */
    fun size(q: Quad, w: Int, h: Int, max: Int): Pair<Int, Int> {
        fun len(a: Int, b: Int) = hypot((q.x(a) - q.x(b)) * w, (q.y(a) - q.y(b)) * h)
        val r = ratio(q, w, h); var ow = maxOf(len(0, 1), len(3, 2), maxOf(len(0, 3), len(1, 2)) / r); var oh = ow * r
        val s = minOf(1f, max / maxOf(ow, oh)); ow *= s; oh *= s
        return ow.toInt().coerceAtLeast(16) to oh.toInt().coerceAtLeast(16)
    }
}
