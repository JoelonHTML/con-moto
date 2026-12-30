package nl.joelnieuwkoop.bladmuziek

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.roundToInt

/** Tekent [Shapes] op een canvas: alleen wat in beeld is, met gladde randen op elk zoomniveau. Niet vanaf twee threads tegelijk gebruiken. */
class ShapesDraw(val shapes: Shapes) {
    // Vormen worden pas een Path als ze voor het eerst in beeld komen.
    private val paths = arrayOfNulls<Path>(shapes.size)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private fun path(s: Int) = paths[s] ?: Path().also { p -> p.fillType = Path.FillType.WINDING
        shapes.draw(s, object : Shapes.Pen {
            override fun move(x: Float, y: Float) = p.moveTo(x, y)
            override fun line(x: Float, y: Float) = p.lineTo(x, y)
            override fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = p.cubicTo(x1, y1, x2, y2, x, y)
            override fun close() = p.close() })
        paths[s] = p }

    /** Vult [target] op het canvas met het stuk [region] van de pagina (0..1) in [color], of elke vorm in zijn eigen kleur uit [colors]. De achtergrond blijft van de aanroeper. [lines] is hoe sterk de balklijnen zijn, 0..1. */
    fun draw(canvas: Canvas, region: RectF, target: RectF, color: Int = Color.BLACK, colors: IntArray? = null, lines: Float = 1f) {
        val x0 = region.left * shapes.w; val y0 = region.top * shapes.h; val x1 = region.right * shapes.w; val y1 = region.bottom * shapes.h
        if (x1 <= x0 || y1 <= y0) return
        val save = canvas.save(); canvas.clipRect(target)
        canvas.translate(target.left, target.top); canvas.scale(target.width() / (x1 - x0), target.height() / (y1 - y0)); canvas.translate(-x0, -y0)
        for (s in 0 until shapes.size) if (shapes.touches(s, x0, y0, x1, y1)) { paint.color = colors?.get(s) ?: color; if (s < shapes.lines) paint.alpha = (255 * lines).roundToInt(); canvas.drawPath(path(s), paint) }
        canvas.restoreToCount(save) }
}
