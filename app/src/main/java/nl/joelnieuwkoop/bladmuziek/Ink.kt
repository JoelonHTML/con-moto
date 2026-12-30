package nl.joelnieuwkoop.bladmuziek

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot

enum class Tool { PEN, MARKER, ERASER, STAMP }

/** Alles is relatief aan de hele pagina (0..1), los van zoom, uitsnede en schermstand. */
sealed interface Ink { val color: Int }
/** [pts] = x, y, druk, x, y, druk ... ; [width] relatief aan de paginabreedte. */
class Stroke(override val color: Int, val width: Float, val marker: Boolean, val pts: FloatArray) : Ink
/** [look]: de vorm uit de druk van het stuk, zie [Glyph]; [size] is dan een balkafstand. Zonder [look] is [size] de lettergrootte. */
class Stamp(override val color: Int, val size: Float, val text: String, val x: Float, val y: Float, val look: String? = null) : Ink

object InkDraw {
    private val font: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC) }

    /** Tekent op [c] waar de pagina [w] x [h] groot is en linksboven op 0,0 begint. */
    fun draw(c: Canvas, ink: Ink, w: Float, h: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink.color }
        when (ink) {
            is Stamp -> c.drawPath(stampPath(ink, w, h), p)
            is Stroke -> {
                p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
                val a = ink.pts
                if (a.size < 3) return
                if (ink.marker) {
                    p.alpha = 90; if (Build.VERSION.SDK_INT >= 29) p.blendMode = BlendMode.MULTIPLY; p.strokeWidth = ink.width * w
                    val path = Path().apply {
                        moveTo(a[0] * w, a[1] * h)
                        if (a.size == 3) lineTo(a[0] * w + .1f, a[1] * h)
                        for (i in 3 until a.size step 3) lineTo(a[i] * w, a[i + 1] * h)
                    }
                    c.drawPath(path, p)
                } else if (a.size == 3) { p.strokeWidth = penWidth(ink, a[2]) * w; c.drawPoint(a[0] * w, a[1] * h, p) }
                else for (i in 3 until a.size step 3) {
                    p.strokeWidth = penWidth(ink, (a[i + 2] + a[i - 1]) / 2) * w
                    c.drawLine(a[i - 3] * w, a[i - 2] * h, a[i] * w, a[i + 1] * h, p)
                }
            }
        }
    }

    fun penWidth(s: Stroke, pressure: Float) = s.width * (0.45f + 0.9f * pressure.coerceIn(0f, 1f))

    private val looks = android.util.LruCache<String, Path>(60)
    /** Een [Glyph.path] als pad om te tekenen. */
    fun look(s: String): Path = looks[s] ?: Path().also { p -> val t = s.split(' '); var i = 0
        fun n(): Float { return t[i++].toFloat() }
        runCatching { while (i < t.size) when (t[i++]) { "M" -> p.moveTo(n(), n()); "L" -> p.lineTo(n(), n()); "C" -> p.cubicTo(n(), n(), n(), n(), n(), n()); "Z" -> p.close() } }; looks.put(s, p) }

    fun stampPath(s: Stamp, w: Float, h: Float): Path {
        if (s.look != null) return Path(look(s.look)).apply { transform(android.graphics.Matrix().apply { setScale(s.size * w, s.size * w); postTranslate(s.x * w, s.y * h) }) }
        val p = Paint().apply { typeface = font; textSize = s.size * w }
        val path = Path(); p.getTextPath(s.text, 0, s.text.length, 0f, 0f, path)
        val b = RectF().also { path.computeBounds(it, true) }
        path.offset(s.x * w - b.centerX(), s.y * h - b.centerY())
        return path
    }

    /** Raakt het gummetje (straal [r], relatief aan paginabreedte) dit onderdeel? [ratio] = hoogte / breedte. */
    fun hit(ink: Ink, x: Float, y: Float, r: Float, ratio: Float): Boolean = when (ink) {
        is Stamp -> hypot(ink.x - x, (ink.y - y) * ratio) < r + ink.size * if (ink.look == null) .5f else 1.3f
        is Stroke -> {
            val a = ink.pts; val reach = r + ink.width / 2
            if (a.size == 3) hypot(a[0] - x, (a[1] - y) * ratio) < reach
            else (3 until a.size step 3).any { i -> segment(x, y * ratio, a[i - 3], a[i - 2] * ratio, a[i], a[i + 1] * ratio) < reach }
        }
    }

    private fun segment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay; val l = dx * dx + dy * dy
        val t = if (l == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / l).coerceIn(0f, 1f)
        return hypot(px - ax - t * dx, py - ay - t * dy)
    }
}

object InkJson {
    fun write(pages: Map<Int, List<Ink>>): String = JSONObject().apply {
        put("version", 1)
        put("pages", JSONObject().also { o -> pages.forEach { (k, v) -> if (v.isNotEmpty()) o.put(k.toString(), JSONArray(v.map(::one))) } })
    }.toString()

    private fun one(i: Ink) = JSONObject().apply {
        put("c", i.color)
        when (i) {
            is Stamp -> { put("t", i.text); put("s", i.size.toDouble()); put("x", i.x.toDouble()); put("y", i.y.toDouble()); i.look?.let { put("g", it) } }
            is Stroke -> { put("w", i.width.toDouble()); put("m", i.marker); put("p", JSONArray(i.pts.map { Math.round(it * 1e5) / 1e5 })) }
        }
    }

    fun read(s: String): Map<Int, List<Ink>> {
        val pages = JSONObject(s).getJSONObject("pages")
        return pages.keys().asSequence().associate { k ->
            val a = pages.getJSONArray(k)
            k.toInt() to List(a.length()) { n ->
                val o = a.getJSONObject(n)
                if (o.has("t")) Stamp(o.getInt("c"), o.getDouble("s").toFloat(), o.getString("t"), o.getDouble("x").toFloat(), o.getDouble("y").toFloat(), if (o.has("g")) o.getString("g") else null)
                else o.getJSONArray("p").let { p -> Stroke(o.getInt("c"), o.getDouble("w").toFloat(), o.getBoolean("m"), FloatArray(p.length()) { p.getDouble(it).toFloat() }) }
            }
        }
    }
}
