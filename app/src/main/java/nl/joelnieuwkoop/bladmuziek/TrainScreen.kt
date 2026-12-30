package nl.joelnieuwkoop.bladmuziek

import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import nl.joelnieuwkoop.bladmuziek.gesture.Pace
import nl.joelnieuwkoop.bladmuziek.gesture.Gesture
import nl.joelnieuwkoop.bladmuziek.gesture.GestureModel
import nl.joelnieuwkoop.bladmuziek.gesture.WinkController
import kotlin.math.abs

private const val REPS = 5
private const val HOLDOUT = 2

/** Uitkomst van de controle op herhalingen die niet in de proeftraining zaten. */
data class Check(val hits: Int, val of: Int, val falsePerMinute: Float)

object Training {
    /** Mensen reageren niet precies tegelijk: houd de beelden waarin het gezicht het meest afwijkt van rust. */
    fun clearest(frames: List<FloatArray>, rest: List<FloatArray>): List<FloatArray> {
        if (frames.size < 4 || rest.isEmpty()) return frames
        val mean = FloatArray(rest[0].size) { i -> rest.map { it[i] }.average().toFloat() }
        return frames.sortedByDescending { f -> f.indices.sumOf { abs(f[it] - mean[it]).toDouble() } }.take((frames.size * .6f).toInt().coerceAtLeast(3))
    }

    private fun off(f: FloatArray, mean: FloatArray) = f.indices.sumOf { abs(f[it] - mean[it]).toDouble() }

    /** Was er echt iets te zien? De beweging moet verder van rust liggen dan je gewone gezicht meestal doet. */
    fun seen(frames: List<FloatArray>, rest: List<FloatArray>): Boolean {
        if (frames.size < 3 || rest.isEmpty()) return false
        val mean = FloatArray(rest[0].size) { i -> rest.map { it[i] }.average().toFloat() }
        val usual = rest.map { off(it, mean) }.sorted()[(rest.size * .7f).toInt().coerceAtMost(rest.size - 1)]
        return clearest(frames, rest).map { off(it, mean) }.average() > usual
    }

    fun check(rest: List<FloatArray>, reps: Map<Gesture, List<List<FloatArray>>>, threshold: Float, seconds: Float): Check {
        // Neem de laatste stukken apart, zodat het model wordt beoordeeld op beelden die het nog niet kent.
        val cut = (rest.size * .75f).toInt(); val train = rest.take(cut); val test = rest.drop(cut)
        val s = train.map { it to Gesture.NONE } + reps.flatMap { (g, l) -> l.dropLast(HOLDOUT).flatten().map { it to g } }
        val m = GestureModel.train(s)
        var hits = 0; var of = 0
        reps.forEach { (g, l) -> l.takeLast(HOLDOUT).forEach { r -> of++; if (r.count { m.predict(it)[g.ordinal] >= threshold } > r.size / 2) hits++ } }
        var run = 0; var wrong = 0; val long = Pace.quarter(rest.size, seconds)
        test.forEach { val p = m.predict(it); if (p[1] >= threshold || p[2] >= threshold) { if (++run == long) wrong++ } else run = 0 }
        return Check(hits, of, wrong / (seconds * .25f / 60))
    }
}

@Composable
fun TrainScreen(wink: WinkController, onClose: () -> Unit) {
    var step by remember { mutableIntStateOf(if (wink.model == null) 0 else 3) } // 0 uitleg, 1 bezig, 2 rekenen, 3 klaar/bijstellen
    var title by remember { mutableStateOf("") }; var sub by remember { mutableStateOf("") }
    var phase by remember { mutableIntStateOf(0) }; var aim by remember { mutableStateOf<Gesture?>(null) }; val ring = remember { Animatable(0f) }; val marks = remember { mutableStateMapOf<Gesture, Int>() }
    var go by remember { mutableStateOf(false) }
    var check by remember { mutableStateOf<Check?>(null) }; var problem by remember { mutableStateOf<String?>(null) }
    var flash by remember { mutableStateOf<Gesture?>(null) }; var flashes by remember { mutableIntStateOf(0) }
    BackHandler(onBack = onClose)
    DisposableEffect(Unit) { onDispose { wink.recorder = null; wink.onGesture = null } }

    LaunchedEffect(step) {
        if (step == 3) { wink.recorder = null; wink.onGesture = { flash = it; flashes++ } } else wink.onGesture = null
        if (step != 1) return@LaunchedEffect
        problem = null
        val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 60) }.getOrNull()
        try {
            var sink: MutableList<FloatArray>? = null
            wink.recorder = { f -> if (f != null) sink?.add(f) }
            val rest = mutableListOf<FloatArray>()
            suspend fun calm(n: Int, t: String, s: String, sec: Int) {
                phase = n; title = t; sub = s; ring.snapTo(0f); delay(1200); tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120); sink = rest
                withContext(RealTime) { ring.animateTo(1f, tween(sec * 1000, easing = LinearEasing)) }; sink = null; ring.snapTo(0f)
            }
            marks.clear()
            calm(0, "Kijk rustig", "Knipper gewoon zoals altijd.", 6)
            calm(1, "Doe alsof je speelt", "Kijk naar je handen en weer op. Beweeg zoals je normaal doet.", 8)
            val reps = mapOf(Gesture.NEXT to mutableListOf<List<FloatArray>>(), Gesture.BACK to mutableListOf())
            for ((g, side, word) in listOf(Triple(Gesture.NEXT, "rechts", "de volgende bladzijde"), Triple(Gesture.BACK, "links", "een bladzijde terug"))) {
                phase = if (g == Gesture.NEXT) 2 else 3; aim = g; title = "Knipoog $side"; sub = "Dit wordt $word. Houd vast tot de ring vol is."; delay(2600)
                val good = reps.getValue(g); var tries = 0
                while (good.size < REPS && tries < REPS + 3) {
                    tries++; delay(650); go = true; tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                    val l = mutableListOf<FloatArray>()
                    coroutineScope { launch(RealTime) { ring.animateTo(1f, tween(1150, easing = LinearEasing)) }; delay(350); sink = l; delay(800); sink = null }
                    go = false
                    // Alleen een vinkje als er echt een beweging te zien was; anders gewoon nog een keer.
                    if (Training.seen(l, rest)) { good += Training.clearest(l, rest); marks[g] = good.size; title = "Knipoog $side" } else title = "Nog een keer"
                    ring.snapTo(0f)
                }
            }
            aim = null
            step = 2
            if (rest.size < Pace.restFrames(wink.fps, 14f) || reps.values.any { it.size < REPS - 1 }) { problem = "Ik zag je gezicht te weinig. Zet de tablet iets rechter voor je of doe een lamp aan, en probeer het opnieuw."; step = 0; return@LaunchedEffect }
            title = "Even rekenen"
            check = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Training.check(rest, reps, wink.config.threshold, 14f) }
            wink.fit(rest.map { it to Gesture.NONE } + reps.flatMap { (g, l) -> l.flatten().map { it to g } })
            wink.changeEnabled(true); step = 3
        } finally { go = false; aim = null; wink.recorder = null; tone?.release() }
    }
    LaunchedEffect(flashes) { if (flash != null) { delay(900); flash = null } }

    val lit = go || flash != null
    Surface(Modifier.fillMaxSize(), color = androidx.compose.animation.animateColorAsState(if (lit) Mint else Sun, label = "kleur").value, contentColor = Ink900) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val land = maxWidth > maxHeight; val tall = maxHeight; val room = LocalRoom.current
            val head = if (land) room.mix(38, 76) else room.mix(50, 100); val side = room.gap(16, 48); val edge = room.gap(12, 40)
            // De ogen krijgen wat er naast (liggend) of tussen (staand) de tekst en de knoppen aan hoogte over is.
            val across = room.gap(16, 40); val eyesMax = if (land) (tall - edge * 2 - 170.dp).coerceAtLeast(110.dp) * 2 + across else tall * .6f + across
            val words: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(room.gap(10, 20))) {
                    if (step in 1..2) Steps(phase, if (step == 2) 1f else if (phase < 2) ring.value else (marks[if (phase == 2) Gesture.NEXT else Gesture.BACK] ?: 0) / REPS.toFloat(), step == 2)
                    Kop(when (step) { 0 -> "Leer mij je knipoog"; 1, 2 -> title; else -> when (flash) { Gesture.NEXT -> "Volgende"; Gesture.BACK -> "Terug"; else -> "Probeer maar" } }, head, lines = 2)
                    val line = when (step) {
                        0 -> "Zet de tablet neer zoals je speelt en ga achter je instrument zitten. Het duurt ongeveer 40 seconden. Lukt knipogen niet? Trek dan steeds dezelfde mondhoek op. Er worden geen beelden bewaard, alleen getallen, en die blijven op deze tablet."
                        1 -> sub; 2 -> "Ik zoek uit wat jouw knipoog anders maakt."
                        else -> check?.let { "${it.hits} van ${it.of} herkend op beelden buiten de training" + if (it.falsePerMinute == 0f) ", en niets ten onrechte omgeslagen." else ", maar er waren ook valse omslagen." + if (it.hits < it.of || it.falsePerMinute > 0) " Train nog eens, of neem een duidelijkere beweging." else "" } ?: "Rechts is volgende, links is terug."
                    }
                    Text(line, Modifier.widthIn(max = 760.dp), style = body(room.mix(16, 24)))
                    problem?.let { if (step == 0) Text(it, Modifier.widthIn(max = 760.dp).background(Ink900, RoundedCornerShape(16.dp)).padding(room.gap(16, 22), room.gap(10, 16)), color = Color.White, style = body(room.mix(16, 20), 500)) }
                }
            }
            val eyes: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(room.gap(8, 18)), Alignment.CenterHorizontally) {
                    // Als een spiegel: je linkeroog staat links.
                    Row(Modifier.widthIn(max = eyesMax).fillMaxWidth(), Arrangement.spacedBy(across)) {
                        for (g in listOf(Gesture.BACK, Gesture.NEXT)) {
                            val fill = when { step != 1 -> if (flash == g) 1f else 0f; aim == null -> ring.value; aim == g -> ring.value; else -> 0f }
                            Column(Modifier.weight(1f).graphicsLayer { alpha = if (aim == null || aim == g) 1f else .3f }, Arrangement.spacedBy(room.gap(8, 20)), Alignment.CenterHorizontally) {
                                RingEye(if (g == Gesture.BACK) wink.blinkLeft else wink.blinkRight, wink.face, fill)
                                Text(if (g == Gesture.BACK) "Terug" else "Volgende", style = display(room.mix(20, 30), 800))
                                if (step == 1 && phase >= 2) Row(Modifier.widthIn(max = 260.dp).fillMaxWidth(), Arrangement.spacedBy(room.gap(5, 10))) { repeat(REPS) { Mark(it < (marks[g] ?: 0), Modifier.weight(1f)) } }
                            }
                        }
                    }
                    Text(wink.error ?: if (wink.face) "Ik zie je" else "Ik zoek je gezicht", style = body(room.mix(16, 22), 600))
                }
            }
            val controls: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(room.gap(6, 14))) {
                    if (step == 3) {
                        val c = wink.config; val sc = SliderDefaults.colors(thumbColor = Ink900, activeTrackColor = Ink900, inactiveTrackColor = Ink900.copy(alpha = .2f))
                        Text("Vasthouden: ${"%.2f".format(c.holdMs / 1000f)} seconde", style = body(room.mix(16, 19), 600))
                        Slider(c.holdMs.toFloat(), { wink.changeConfig(c.copy(holdMs = it.toLong())) }, valueRange = 120f..800f, colors = sc)
                        Text("Zekerheid: ${(c.threshold * 100).toInt()}% (hoger geeft minder valse omslagen)", style = body(room.mix(16, 19), 600))
                        Slider(c.threshold, { wink.changeConfig(c.copy(threshold = it)) }, valueRange = 0.5f..0.98f, colors = sc)
                    }
                    Pills(12.dp) {
                        when (step) {
                            0 -> { Pill("Begin", Ink900, Color.White, big = true, enabled = wink.face) { step = 1 }; Pill("Later", Color.White, Ink900, big = true, onClick = onClose) }
                            1 -> Pill("Stoppen", Color.White, Ink900, big = true, onClick = onClose)
                            3 -> { Pill("Klaar", Ink900, Color.White, big = true, onClick = onClose); Pill("Opnieuw trainen", Color.White, Ink900, big = true) { step = 0 } }
                        }
                    }
                }
            }
            // Liggend staat alles naast elkaar, zodat het scherm precies vol is en je nooit hoeft te scrollen.
            if (land) Row(Modifier.fillMaxSize().padding(side, edge), Arrangement.spacedBy(room.gap(24, 56)), Alignment.CenterVertically) {
                Column(Modifier.weight(.8f).fillMaxHeight()) { Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { words() }; Box(Modifier.padding(top = 8.dp)) { controls() } }
                Box(Modifier.weight(1f)) { eyes() }
            } else Column(Modifier.fillMaxSize().padding(side, edge, side, room.gap(16, 48))) {
                // Past het niet (klein venster, grote letters), dan schuift dit deel en blijven de knoppen eronder in beeld.
                BoxWithConstraints(Modifier.weight(1f)) { Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = this.maxHeight), Arrangement.SpaceBetween) {
                    words(); Box(Modifier.padding(vertical = room.gap(12, 30))) { eyes() }; Spacer(Modifier) } }
                controls()
            }
        }
    }
}

/** De vier stappen van de training; de stap die loopt vult zich van links naar rechts. */
@Composable
private fun Steps(phase: Int, part: Float, all: Boolean) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    listOf("Kijken", "Spelen", "Rechts", "Links").forEachIndexed { i, t ->
        val v by animateFloatAsState(if (all || i < phase) 1f else if (i == phase) part else 0f, label = "stap")
        Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(LocalRoom.current.gap(12, 20)).background(Ink900.copy(alpha = .16f), CircleShape)) { if (v > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(v).background(Ink900, CircleShape)) }
            Text(t, color = Ink900.copy(alpha = if (all || i <= phase) 1f else .6f), style = body(LocalRoom.current.mix(15, 18), 600), maxLines = 1)
        }
    }
}

/** Het oog met een dikke ring eromheen die volloopt zolang je moet vasthouden. */
@Composable
private fun RingEye(shut: Float, seen: Boolean, fill: Float) = Box(Modifier.fillMaxWidth().aspectRatio(1f), Alignment.Center) {
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val e = size.width * .055f; val o = androidx.compose.ui.geometry.Offset(e / 2, e / 2); val z = androidx.compose.ui.geometry.Size(size.width - e, size.height - e)
        val st = androidx.compose.ui.graphics.drawscope.Stroke(e, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawArc(Ink900.copy(alpha = .14f), 0f, 360f, false, o, z, style = st)
        if (fill > 0f) drawArc(Ink900, -90f, 360 * fill, false, o, z, style = st)
    }
    BigEye(shut, seen, Modifier.fillMaxWidth(.7f))
}

/** Een open rondje dat met een veertje in een vinkje verandert. */
@Composable
private fun Mark(on: Boolean, modifier: Modifier) {
    val p by animateFloatAsState(if (on) 1f else 0f, spring(.45f, 500f), label = "vinkje")
    androidx.compose.foundation.Canvas(modifier.aspectRatio(1f)) {
        drawCircle(Ink900.copy(alpha = .16f)); if (p > 0f) { drawCircle(Ink900, size.width / 2 * p.coerceAtMost(1.15f))
            val path = androidx.compose.ui.graphics.Path().apply { moveTo(size.width * .28f, size.height * .52f); lineTo(size.width * .44f, size.height * .67f); lineTo(size.width * .72f, size.height * .36f) }
            drawPath(path, Color.White, alpha = p.coerceIn(0f, 1f), style = androidx.compose.ui.graphics.drawscope.Stroke(size.width * .11f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)) }
    }
}

/** Een groot oog dat met je eigen oog meebeweegt; [shut] loopt van 0 (open) tot 1 (dicht). */
@Composable
private fun BigEye(shut: Float, seen: Boolean, modifier: Modifier) {
    val s by androidx.compose.animation.core.animateFloatAsState(if (seen) ((shut - .12f) / .5f).coerceIn(0f, 1f) else 0f, androidx.compose.animation.core.spring(stiffness = 900f), label = "oog")
    androidx.compose.foundation.Canvas(modifier.aspectRatio(1.35f)) {
        val w = size.width; val h = size.height; val e = w * .065f; val mid = h * .45f; val st = androidx.compose.ui.graphics.drawscope.Stroke(e, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        val low = mid + h * .42f; val up = mid - h * .42f + (h * .84f) * s   // bovenste ooglid zakt tot op het onderste
        val p = androidx.compose.ui.graphics.Path().apply { moveTo(e, mid); cubicTo(w * .24f, up, w * .76f, up, w - e, mid); cubicTo(w * .76f, low, w * .24f, low, e, mid); close() }
        drawPath(p, Color.White)
        clipPath(p) { drawCircle(if (seen) Ink900 else Color(0xFFA9A4B5), w * .16f, center.copy(y = mid)); drawCircle(Color.White, w * .045f, center.copy(x = w * .555f, y = mid - h * .08f)) }
        drawPath(p, Ink900, style = st)
        if (s > .75f) { val a = (s - .75f) * 4; listOf(.24f to -.09f, .5f to 0f, .76f to .09f).forEach { (x, d) -> val y = mid + h * (if (x == .5f) .32f else .24f)
            drawLine(Ink900, androidx.compose.ui.geometry.Offset(w * x, y), androidx.compose.ui.geometry.Offset(w * (x + d * a), y + h * .19f * a), e, androidx.compose.ui.graphics.StrokeCap.Round) } }
    }
}
