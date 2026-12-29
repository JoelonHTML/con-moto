package nl.joelnieuwkoop.bladmuziek

import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize

/** Wat er gebeurt als de pen het blad raakt. */
data class PenSettings(
    val tool: Tool = Tool.PEN, val color: Color = Color(0xFFC62828), val width: Float = 0.0028f,
    val stamp: String = "1", val stampSize: Float = 0.032f, val finger: Boolean = false,
)

private val invert = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    -0.88f, 0f, 0f, 0f, 236f, 0f, -0.88f, 0f, 0f, 232f, 0f, 0f, -0.88f, 0f, 224f, 0f, 0f, 0f, 1f, 0f)))

private val warm = ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(1f, .965f, .89f, 1f) })

@Composable
fun PageView(st: ReaderState, page: Int, region: RectF, pen: PenSettings, dark: Boolean, modifier: Modifier = Modifier, cream: Boolean = false) = key(page, region, st.clean) {
    BoxWithConstraints(modifier.clipToBounds().background(if (dark) Color(0xFF0C0C0B) else if (cream) Color(0xFFFFF6E3) else Color.White)) {
        val w = constraints.maxWidth
        var bmp by remember(w) { mutableStateOf(st.doc.cached(page, w, region)) }
        // Eerst snel een grove versie, zodat het blad er meteen staat; de scherpe volgt direct.
        LaunchedEffect(w) { if (bmp == null) { if (!st.clean) bmp = st.doc.render(page, w / 4, region); st.doc.render(page, w, region)?.let { bmp = it } } }
        Canvas(Modifier.fillMaxSize()) {
            bmp?.let { drawImage(it.asImageBitmap(), dstSize = IntSize(size.width.toInt(), size.height.toInt()), colorFilter = if (dark) invert else if (cream) warm else null) }
        }
        InkLayer(st, page, region, pen, dark)
    }
}

private fun DrawScope.onPage(r: RectF, block: (android.graphics.Canvas, Float, Float) -> Unit) = drawIntoCanvas { c ->
    val pw = size.width / r.width(); val ph = size.height / r.height()
    c.save(); c.translate(-r.left * pw, -r.top * ph); block(c.nativeCanvas, pw, ph); c.restore()
}

/** Op zwart papier zijn zwarte en donkere inkten onzichtbaar: maak die licht. */
private fun Ink.forDark(): Ink {
    val c = Color(color)
    if (0.3f * c.red + 0.59f * c.green + 0.11f * c.blue > 0.45f) return this
    val n = Color(c.red * .5f + .5f, c.green * .5f + .5f, c.blue * .5f + .5f).toArgb()
    return when (this) { is Stroke -> if (marker) this else Stroke(n, width, false, pts); is Stamp -> Stamp(n, size, text, x, y) }
}

@Composable
private fun InkLayer(st: ReaderState, page: Int, r: RectF, penIn: PenSettings, dark: Boolean) {
    val pen by rememberUpdatedState(penIn)
    var live by remember { mutableStateOf<Ink?>(null) }
    val items = st.ink(page)
    Canvas(Modifier.fillMaxSize()) { onPage(r) { c, w, h -> items.forEach { InkDraw.draw(c, if (dark) it.forDark() else it, w, h) } } }
    Box(Modifier.fillMaxSize().pointerInput(page, r) {
        awaitPointerEventScope {
            while (true) {
                val first = awaitPointerEvent(PointerEventPass.Main)
                val d = first.changes.firstOrNull { it.pressed && !it.previousPressed && !it.isConsumed } ?: continue
                val stylus = d.type == PointerType.Stylus || d.type == PointerType.Eraser
                if (!stylus && !(pen.finger && first.changes.size == 1)) continue
                val ratio = (size.height / r.height()) / (size.width / r.width())
                fun nx(o: Offset) = r.left + o.x / size.width * r.width()
                fun ny(o: Offset) = r.top + o.y / size.height * r.height()
                val erase = d.type == PointerType.Eraser || pen.tool == Tool.ERASER ||
                    (stylus && (first.buttons.isPrimaryPressed || first.buttons.isSecondaryPressed))
                val before = st.ink(page); d.consume()
                val pts = ArrayList<Float>(256)
                fun add(o: Offset, p: Float) { pts.add(nx(o)); pts.add(ny(o)); pts.add(if (stylus) p else .5f) }
                val s = pen
                fun build(): Ink = when (s.tool) {
                    Tool.STAMP -> Stamp(s.color.toArgb(), s.stampSize, s.stamp, pts[pts.size - 3], pts[pts.size - 2])
                    Tool.MARKER -> Stroke(s.color.toArgb(), s.width * 7, true, pts.toFloatArray())
                    else -> Stroke(s.color.toArgb(), s.width, false, pts.toFloatArray())
                }
                fun rub(o: Offset) { st.ink(page).let { l -> l.filterNot { InkDraw.hit(it, nx(o), ny(o), .008f, ratio) }.let { n -> if (n.size != l.size) st.ink[page] = n } } }
                if (erase) rub(d.position) else { add(d.position, d.pressure); live = build() }
                var cancelled = false
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Main)
                    val c = e.changes.firstOrNull { it.id == d.id } ?: break
                    // Tweede vinger erbij tijdens vingertekenen: dat is zoomen, geen lijn.
                    if (!stylus && e.changes.count { it.pressed } > 1) { cancelled = true; break }
                    if (!c.pressed) { c.consume(); break }
                    if (erase) { c.historical.forEach { rub(it.position) }; rub(c.position) }
                    else { c.historical.forEach { add(it.position, c.pressure) }; add(c.position, c.pressure); live = build() }
                    c.consume()
                }
                if (erase) { val after = st.ink(page); if (after.size != before.size) st.commit(page, before, after) }
                else if (!cancelled) live?.let { st.commit(page, before, before + it) }
                live = null
            }
        }
    }) { Canvas(Modifier.fillMaxSize()) { live?.let { l -> onPage(r) { c, w, h -> InkDraw.draw(c, if (dark) l.forDark() else l, w, h) } } } }
}
