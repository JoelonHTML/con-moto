package nl.joelnieuwkoop.bladmuziek

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Wat er gebeurt als de pen het blad raakt. */
data class PenSettings(
    val tool: Tool = Tool.PEN, val color: Color = Color(0xFFC62828), val width: Float = 0.0028f,
    val stamp: String = "1", /** Bij [STAMP] is een teken precies zo groot als in de druk. */ val stampSize: Float = STAMP, val finger: Boolean = false,
) { companion object { const val STAMP = .032f } }

/** Zwart wordt warm wit, en wit precies de achtergrond 0C0C0B, anders zie je een naad waar het blad ophoudt. */
val invert = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    -224 / 255f, 0f, 0f, 0f, 236f, 0f, -220 / 255f, 0f, 0f, 232f, 0f, 0f, -213 / 255f, 0f, 224f, 0f, 0f, 0f, 1f, 0f)))

val warm = ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(1f, .965f, .89f, 1f) })

@Composable
fun PageView(st: ReaderState, page: Int, region: RectF, pen: PenSettings, dark: Boolean, modifier: Modifier = Modifier, cream: Boolean = false) = key(page, region, st.plan(page)) {
    BoxWithConstraints(modifier.clipToBounds().background(if (dark) Color(0xFF0C0C0B) else if (cream) Color(0xFFFFF6E3) else Color.White)) {
        val w = constraints.maxWidth
        val plan = st.plan(page)
        var bmp by remember(w) { mutableStateOf(st.doc.cached(page, w, region, plan)) }
        // Eerst snel een grove versie, zodat het blad er meteen staat; de scherpe volgt direct.
        // Verandert de sterkte van de balk, dan blijft het oude beeld staan tot het nieuwe er is.
        val lines = if (plan == null) 1f else staffInk; var drawn by remember(w) { mutableFloatStateOf(lines) }
        LaunchedEffect(w, lines) { if (bmp == null || drawn != lines) { if (bmp == null && plan == null && !Device.calm) bmp = st.doc.render(page, w / 4, region); st.doc.render(page, w, region, plan, lines = lines)?.let { bmp = it; drawn = lines } } }
        // Ingezoomd: het zichtbare stuk opnieuw tekenen op de echte grootte, zodat randen strak blijven.
        var tile by remember(w) { mutableStateOf<Pair<Bitmap, RectF>?>(null) }
        var place by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
        DisposableEffect(w) { val v = Shown(page, region, { bmp }, { place }, { val warp = plan?.warp?.takeIf { !it.still }; st.ink(page).map { i -> (if (warp == null) i else i.on(warp)).let { if (dark) it.forDark() else it } } }); st.views[page] = v; onDispose { if (st.views[page] === v) st.views.remove(page) } }
        LaunchedEffect(w, lines) {
            snapshotFlow { Triple(st.zoom, st.panX, st.panY) }.collectLatest { (z) ->
                if (z < 1.05f) { tile = null; return@collectLatest }
                delay(140); val c = place?.takeIf { it.isAttached } ?: return@collectLatest; val root = c.findRootCoordinates()
                val a = c.localPositionOf(root, Offset.Zero); val b = c.localPositionOf(root, Offset(root.size.width.toFloat(), root.size.height.toFloat()))
                val part = RectF((a.x / c.size.width).coerceIn(0f, 1f), (a.y / c.size.height).coerceIn(0f, 1f), (b.x / c.size.width).coerceIn(0f, 1f), (b.y / c.size.height).coerceIn(0f, 1f))
                val px = (part.width() * c.size.width * z).toInt(); if (px < 8 || part.height() * c.size.height * z < 8) return@collectLatest
                val r = RectF(region.left + part.left * region.width(), region.top + part.top * region.height(), region.left + part.right * region.width(), region.top + part.bottom * region.height())
                st.doc.render(page, px, r, plan, store = false, lines = lines)?.let { tile = it to part }
            }
        }
        Canvas(Modifier.fillMaxSize().onGloballyPositioned { place = it }) {
            val filter = if (dark) invert else if (cream) warm else null
            bmp?.let { drawImage(it.asImageBitmap(), dstSize = IntSize(size.width.toInt(), size.height.toInt()), colorFilter = filter) }
            tile?.let { (t, p) -> drawIntoCanvas { c -> c.nativeCanvas.drawBitmap(t, null, RectF(p.left * size.width, p.top * size.height, p.right * size.width, p.bottom * size.height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { colorFilter = filter?.asAndroidColorFilter() }) } }
        }
        InkLayer(st, page, region, pen, dark, plan?.warp?.takeIf { !it.still })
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
    return when (this) { is Stroke -> if (marker) this else Stroke(n, width, false, pts); is Stamp -> Stamp(n, size, text, x, y, look) }
}

/** Dezelfde aantekening op het rechtgezette blad. */
private fun Ink.on(warp: Warp): Ink = when (this) {
    is Stamp -> warp.toClean(x, y).let { (u, v) -> Stamp(color, size, text, u, v, look) }
    is Stroke -> Stroke(color, width, marker, pts.copyOf().also { a -> for (i in 0 until a.size - 2 step 3) { val (u, v) = warp.toClean(a[i], a[i + 1]); a[i] = u; a[i + 1] = v } })
}

@Composable
private fun InkLayer(st: ReaderState, page: Int, r: RectF, penIn: PenSettings, dark: Boolean, warp: Warp?) {
    val pen by rememberUpdatedState(penIn)
    var live by remember { mutableStateOf<Ink?>(null) }
    // Aantekeningen staan in de maten van de oorspronkelijke pagina; op een rechtgezet blad schuiven ze mee.
    val saved = st.ink(page); val items = remember(saved, warp) { if (warp == null) saved else saved.map { it.on(warp) } }
    Canvas(Modifier.fillMaxSize()) { onPage(r) { c, w, h -> items.forEach { InkDraw.draw(c, if (dark) it.forDark() else it, w, h) } } }
    Box(Modifier.fillMaxSize().pointerInput(page, r, warp) {
        awaitPointerEventScope {
            while (true) {
                val first = awaitPointerEvent(PointerEventPass.Main)
                val d = first.changes.firstOrNull { it.pressed && !it.previousPressed && !it.isConsumed } ?: continue
                val stylus = d.type == PointerType.Stylus || d.type == PointerType.Eraser
                if (!stylus && (!pen.finger || first.changes.size != 1 || PenWatch.near(d.uptimeMillis))) continue
                val ratio = (size.height / r.height()) / (size.width / r.width())
                fun at(o: Offset) = (r.left + o.x / size.width * r.width() to r.top + o.y / size.height * r.height()).let { (x, y) -> warp?.toPage(x, y) ?: (x to y) }
                val erase = d.type == PointerType.Eraser || pen.tool == Tool.ERASER ||
                    (stylus && PenWatch.button(first.motionEvent?.buttonState ?: 0))
                val before = st.ink(page)
                val pts = ArrayList<Float>(256)
                fun add(o: Offset, p: Float) { val (x, y) = at(o); pts.add(x); pts.add(y); pts.add(if (stylus) p else .5f) }
                val s = pen
                fun build(): Ink = when (s.tool) {
                    Tool.STAMP -> { val k = st.style?.glyphs?.get(s.stamp); Stamp(s.color.toArgb(), if (k == null) s.stampSize else st.style!!.gap * s.stampSize / PenSettings.STAMP, s.stamp, pts[pts.size - 3], pts[pts.size - 2], k?.path) }
                    Tool.MARKER -> Stroke(s.color.toArgb(), s.width * 7, true, PenWatch.even(pts.toFloatArray()))
                    else -> Stroke(s.color.toArgb(), s.width, false, PenWatch.even(pts.toFloatArray()))
                }
                fun rub(o: Offset) { val (x, y) = at(o); st.ink(page).let { l -> l.filterNot { InkDraw.hit(it, x, y, .008f, ratio) }.let { n -> if (n.size != l.size) st.ink[page] = n } } }
                var cancelled = false
                // Een vinger tekent pas als hij echt beweegt of blijft staan; een korte tik gaat door naar het blad eronder.
                if (!stylus && s.tool != Tool.STAMP) {
                    var draws = false; var c = d
                    while (!draws) {
                        val e = awaitPointerEvent(PointerEventPass.Main); c = e.changes.firstOrNull { it.id == d.id } ?: break
                        if (c.isConsumed || e.changes.count { it.pressed } > 1) break
                        if (!c.pressed) { draws = c.uptimeMillis - d.uptimeMillis >= 400; break }
                        draws = (c.position - d.position).getDistance() > viewConfiguration.touchSlop * .7f
                    }
                    if (!draws) continue
                    if (!c.pressed) { c.consume(); if (erase) rub(d.position) else { add(d.position, .5f); st.commit(page, before, before + build()) }; if (erase) st.ink(page).let { if (it.size != before.size) st.commit(page, before, it) }; continue }
                    c.consume(); if (erase) { rub(d.position); rub(c.position) } else { add(d.position, .5f); add(c.position, .5f); live = build() }
                } else { d.consume(); if (erase) rub(d.position) else { add(d.position, d.pressure); live = build() } }
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Main)
                    val c = e.changes.firstOrNull { it.id == d.id } ?: break
                    // Tweede vinger erbij tijdens vingertekenen: dat is zoomen, geen lijn.
                    if (!stylus && e.changes.count { it.pressed } > 1) { cancelled = true; break }
                    // Afgebroken door Android: dat was een handpalm of een veeg vanaf de rand, geen lijn.
                    if (!c.pressed) { if (!stylus && c.isConsumed) cancelled = true; c.consume(); break }
                    if (erase) { c.historical.forEach { rub(it.position) }; rub(c.position) }
                    else { c.historical.forEach { add(it.position, c.pressure) }; add(c.position, c.pressure); live = build() }
                    c.consume()
                }
                if (erase) { val after = st.ink(page); if (after.size != before.size) { if (cancelled) st.ink[page] = before else st.commit(page, before, after) } }
                else if (!cancelled) live?.let { st.commit(page, before, before + it) }
                live = null
            }
        }
    }) { Canvas(Modifier.fillMaxSize()) { live?.let { l0 -> val l = if (warp == null) l0 else l0.on(warp); onPage(r) { c, w, h -> InkDraw.draw(c, if (dark) l.forDark() else l, w, h) } } } }
}
