package nl.joelnieuwkoop.bladmuziek

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.pow
import kotlin.math.roundToInt

/** Waar een staaf op het scherm staat, met het stukje muziek erin. */
class Spot(val color: Color, val ink: Color) { var bar: LayoutCoordinates? = null; var notes: LayoutCoordinates? = null }
/** Een blad zoals het in de lezer staat: [area] is het deel van de bladzijde dat je ziet. */
class Shown(val page: Int, val area: RectF, val image: () -> Bitmap?, val place: () -> LayoutCoordinates?, val inks: () -> List<Ink>)
/** De hele eerste bladzijde in het klein, en waar daarop het stukje uit de staaf staat. */
class Thumb(val image: Bitmap, val notes: RectF)

/** Rekenwerk van de vlucht, los van het scherm: een blad dat om hetzelfde stukje muziek heen groeit. */
object Glide {
    /** Het hele blad op het scherm, als [area] daarvan precies in [on] valt. */
    fun whole(on: Rect, area: RectF): Rect { val w = on.width / area.width(); val h = on.height / area.height(); val l = on.left - area.left * w; val t = on.top - area.top * h; return Rect(l, t, l + w, t + h) }
    /** Tussen klein [a] en groot [b], waarbij [notes] in een rechte lijn van zijn plek in de staaf naar zijn plek op het blad gaat. */
    fun between(a: Rect, b: Rect, notes: RectF, t: Float): Rect {
        val w = a.width * (b.width / a.width).pow(t); val h = a.height * (b.height / a.height).pow(t); val x = notes.centerX(); val y = notes.centerY()
        val cx = mix(a.left + x * a.width, b.left + x * b.width, t); val cy = mix(a.top + y * a.height, b.top + y * b.height, t); return Rect(cx - x * w, cy - y * h, cx - x * w + w, cy - y * h + h)
    }
    fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun mix(a: Rect, b: Rect, t: Float) = Rect(mix(a.left, b.left, t), mix(a.top, b.top, t), mix(a.right, b.right, t), mix(a.bottom, b.bottom, t))
}

/** Laat de aangetikte staaf doorvloeien naar het blad, en bij terug weer krimpen. */
class Stage {
    private val spots = HashMap<String, Spot>()
    /** Het blad dat nu in de lezer staat. */
    var reader: (() -> Shown?)? = null
    /** Er is iets onderweg; tot het zover is blijft het vorige scherm staan. */
    var busy by mutableStateOf(false); private set
    var opening by mutableStateOf(false); private set
    internal var trip by mutableIntStateOf(0); private set
    internal var key: String? = null; internal var load: (suspend () -> Thumb?)? = null

    fun spot(key: String, color: Color, ink: Color) = spots[key]?.takeIf { it.color == color && it.ink == ink } ?: Spot(color, ink).also { n -> spots[key]?.let { n.bar = it.bar; n.notes = it.notes }; spots[key] = n }
    fun find(key: String?) = spots[key]?.takeIf { it.bar?.isAttached == true }
    fun gone(key: String, s: Spot) { if (spots[key] === s) spots.remove(key) }

    /** Aanroepen vlak voordat het scherm wisselt. Zonder staaf om uit te vertrekken gebeurt er niets bijzonders. */
    fun open(k: String?, thumb: suspend () -> Thumb?) { if (Device.calm || find(k) == null) return; key = k; load = thumb; opening = true; busy = true; trip++ }
    fun close(k: String?, thumb: suspend () -> Thumb?) { if (Device.calm || k == null || reader?.invoke()?.image?.invoke() == null) return; lookNow = reader?.invoke()?.let(Look::of); key = k; load = thumb; opening = false; busy = true; trip++ }
    /** Het blad zoals het stond op het moment van sluiten: daarna is de lezer weg. */
    internal var lookNow: Look? = null
    internal fun land() { busy = false; lookNow = null }
}
val LocalStage = staticCompositionLocalOf<Stage?> { null }

/** Deze staaf kan uitgroeien tot een blad. */
@Composable
fun Modifier.grow(key: String, color: Color, ink: Color): Modifier { val s = LocalStage.current ?: return this; val spot = s.spot(key, color, ink)
    DisposableEffect(key, spot) { onDispose { s.gone(key, spot) } }; return onGloballyPositioned { spot.bar = it } }
/** Het stukje muziek binnen die staaf. */
@Composable
fun Modifier.notesOf(key: String): Modifier { val s = LocalStage.current ?: return this; return onGloballyPositioned { s.find(key)?.notes = it } }

private fun LayoutCoordinates.onScreen(): Rect? = if (isAttached) findRootCoordinates().localBoundingBoxOf(this, false).takeIf { it.width > 1 && it.height > 1 } else null
/** Een blad met zijn plek op het scherm, vastgelegd op één moment. */
internal class Look(val image: Bitmap, val page: Int, val area: RectF, val on: Rect, val inks: List<Ink>) {
    companion object { fun of(s: Shown): Look? { val i = s.image() ?: return null; val on = s.place()?.onScreen() ?: return null; return Look(i, s.page, s.area, on, s.inks()) } }
}
private val glide = CubicBezierEasing(.3f, .05f, .1f, 1f)

/** Maakt van het blad alleen de inkt, in de kleur die er op dat moment bij past. Zo loopt de kleur van de staaf over in die van het papier. */
private fun inkOnly(c: Color) = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(0f, 0f, 0f, 0f, c.red * 255, 0f, 0f, 0f, 0f, c.green * 255, 0f, 0f, 0f, 0f, c.blue * 255, -.51f, -1f, -.19f, 0f, 382f)))

/** Tekent wat er onderweg is, boven alle schermen. */
@Composable
fun FlightLayer(stage: Stage, sheet: Color, paper: ColorFilter?, dark: Boolean) {
    if (!stage.busy) return
    val t = remember { Animatable(if (stage.opening) 0f else 1f) }; val leave = remember { Animatable(1f) }
    var thumb by remember { mutableStateOf<Thumb?>(null) }; var frame by remember { mutableIntStateOf(0) }
    // Terug begint met het blad zelf, vanaf het allereerste beeld; anders zie je even wit.
    val route = remember { Route().also { r -> stage.lookNow?.let { r.look = it; r.whole = Glide.whole(it.on, it.area) } } }
    LaunchedEffect(stage.trip) {
        // Staan bewegingen uit in Android, dan meteen naar het volgende scherm.
        if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) { stage.land(); return@LaunchedEffect }
        leave.snapTo(1f)
        if (stage.opening) {
            stage.find(stage.key)?.let(route::from); val fetch = launch { stage.load?.invoke()?.let { if (route.look == null) thumb = it } }; withTimeoutOrNull(70) { fetch.join() }
            val watch = launch { while (true) { androidx.compose.runtime.withFrameNanos { }; stage.reader?.invoke()?.let { r -> route.to(r); if (thumb == null && route.look == null) route.look = Look.of(r) }; frame++ } }
            t.animateTo(1f, tween(520, easing = glide))
            // Pas loslaten als het echte blad er staat, dat iets scherper is dan dit.
            withTimeoutOrNull(1500) { while (stage.reader?.invoke()?.image?.invoke() == null) delay(16) }; delay(110)
            leave.animateTo(0f, tween(130)); watch.cancel()
        } else {
            route.look = stage.lookNow; route.whole = stage.lookNow?.let { Glide.whole(it.on, it.area) }; launch { thumb = stage.load?.invoke() }
            // Het vorige scherm moet er eerst weer staan, dan pas weet de staaf waar hij is.
            val found = withTimeoutOrNull(350) { while (stage.find(stage.key)?.bar?.onScreen() == null) delay(8); delay(16); true } == true
            if (found) { val watch = launch { while (true) { stage.find(stage.key)?.let(route::from); frame++; androidx.compose.runtime.withFrameNanos { } } }; t.animateTo(0f, tween(440, easing = glide)); watch.cancel() } else leave.animateTo(0f, tween(200))
        }
        stage.land()
    }
    // Tijdens de vlucht telt een tik niet, anders open je per ongeluk een ander stuk.
    Canvas(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } }.graphicsLayer { alpha = leave.value * (t.value / .1f).coerceIn(0f, 1f) }) {
        frame; val p = t.value; val bar = route.bar ?: Rect(Offset.Zero, size); val full = Rect(Offset.Zero, size); val r = Glide.mix(bar, full, p)
        val round = Path().apply { addRoundRect(RoundRect(r, CornerRadius(16.dp.toPx() * (1 - p)))) }; val shift = (p * 1.5f).coerceAtMost(1f)
        val th = thumb; val look = route.look; val image = look?.image ?: th?.image; val area = look?.area ?: FULL
        clipPath(round) {
            drawRect(lerp(route.color, sheet, shift), r.topLeft, r.size)
            if (image != null) {
                // Van een latere bladzijde is er geen stukje in de staaf; dan houdt hij de bovenkant vast.
                val notes = if (look != null && look.page > 0 || th == null) RectF(area.left, area.top, area.right, area.top + area.height() * .1f) else th.notes
                val ratio = look?.let { it.on.height / area.height() / (it.on.width / area.width()) } ?: (image.height.toFloat() / image.width)
                val big = route.whole ?: fit(size, ratio); val spot = route.notes ?: Rect(bar.left + bar.width * .05f, bar.top + bar.height * .2f, bar.right - bar.width * .05f, bar.bottom - bar.height * .2f)
                val h = spot.height / notes.height(); val small = Rect(Offset(spot.left - notes.left * h / ratio, spot.top - notes.top * h), Size(h / ratio, h)); val at = Glide.between(small, big, notes, p)
                val hole = Glide.mix(spot, full, p); val seen = if (route.notes != null) 1f else (p * 3f).coerceAtMost(1f); val real = ((p - .7f) / .3f).coerceIn(0f, 1f)
                val to = IntOffset((at.left + area.left * at.width).roundToInt(), (at.top + area.top * at.height).roundToInt()); val dst = IntSize((area.width() * at.width).roundToInt().coerceAtLeast(1), (area.height() * at.height).roundToInt().coerceAtLeast(1)); val b = image.asImageBitmap()
                clipRect(hole.left, hole.top, hole.right, hole.bottom) {
                    if (real < 1f) drawImage(b, dstOffset = to, dstSize = dst, alpha = seen, colorFilter = inkOnly(lerp(route.ink, if (dark) Color(0xFFECE8E0) else Color(0xFF17151F), shift)))
                    if (real > 0f) drawImage(b, dstOffset = to, dstSize = dst, alpha = real, colorFilter = paper)
                    if (look != null && real > 0f && look.inks.isNotEmpty()) drawIntoCanvas { c -> val n = c.nativeCanvas; n.saveLayerAlpha(null, (real * 255).toInt()); n.translate(at.left, at.top); look.inks.forEach { InkDraw.draw(n, it, at.width, at.height) }; n.restore() }
                }
            }
        }
    }
}
/** Zolang de lezer nog laadt: passend in het scherm, bovenaan als er hoogte over is. */
private fun fit(s: Size, ratio: Float): Rect { val w = minOf(s.width, s.height / ratio); val h = w * ratio; val l = (s.width - w) / 2; val t = if (s.width > s.height) (s.height - h) / 2 else 0f; return Rect(l, t, l + w, t + h) }

/** Begin en eind van de reis. Schuift de lezer of de lijst onderweg nog iets op, dan glijdt het doel rustig mee. */
private class Route {
    var bar: Rect? = null; var notes: Rect? = null; var color = Color.White; var ink = Color.Black; var whole: Rect? = null; var look: Look? = null
    fun from(s: Spot) { bar = s.bar?.onScreen()?.let { near(bar, it) } ?: bar; notes = s.notes?.onScreen()?.let { near(notes, it) }; color = s.color; ink = s.ink }
    fun to(s: Shown) { s.place()?.onScreen()?.let { whole = near(whole, Glide.whole(it, s.area)) } }
    private fun near(was: Rect?, to: Rect) = if (was == null) to else Glide.mix(was, to, .3f)
}

/** Voor het laden van de voorkant bij een stuk. */
fun Library.thumb(ctx: Context, s: Score): suspend () -> Thumb? = { runCatching { Cover.thumb(ctx, this, s) }.getOrNull() }
