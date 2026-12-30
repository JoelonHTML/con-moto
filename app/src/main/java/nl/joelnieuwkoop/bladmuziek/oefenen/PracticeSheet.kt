package nl.joelnieuwkoop.bladmuziek.oefenen

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nl.joelnieuwkoop.bladmuziek.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

fun clock(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

/** Metronoom, stemapparaat en opnames, van onderen over het blad. [place] is het blad dat nu voorstaat, voor het onthouden van omslagen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PracticeSheet(desk: Desk, place: () -> Turn, close: () -> Unit) = ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { val room = LocalRoom.current
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = room.gap(16, 28)).padding(bottom = 28.dp), Arrangement.spacedBy(room.gap(14, 18))) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(room.gap(6, 10))) { Kind.entries.forEachIndexed { i, t -> val on = desk.tool == t
            Box(Modifier.weight(1f).height(room.gap(52, 62)).clip(RoundedCornerShape(13.dp)).background(animateColorAsState(if (on) Ink900 else palette.bars[i + 1], label = "tab").value).selectable(on, role = Role.Tab) { desk.tool = t }, Alignment.Center) {
                Text(t.label, color = if (on) Color.White else Ink900, style = display(room.mix(16, 22)), maxLines = 1) } } }
        when (desk.tool) { Kind.BEAT -> BeatTool(desk, close); Kind.TUNE -> TuneTool(desk); Kind.TAPE -> TapeTool(desk, place, close) }
    }
}

@Composable private fun Head(t: String) = Text(t, style = body(18, 600))
@Composable private fun Note(t: String) = Text(t, style = body(17), color = MaterialTheme.colorScheme.onSurfaceVariant)
private val soft get() = Ink900.copy(alpha = .08f)

/** Een rij keuzes, die op een smal scherm doorloopt op de volgende regel. */
@Composable
private fun <T> Choices(all: List<Pair<T, String>>, now: T, set: (T) -> Unit) = Pills(8.dp) { val room = LocalRoom.current; all.forEach { (v, t) -> val on = v == now
    Box(Modifier.heightIn(min = room.gap(50, 54)).widthIn(min = 56.dp).clip(RoundedCornerShape(13.dp)).background(if (on) Ink900 else soft).selectable(on, role = Role.RadioButton) { set(v) }.padding(horizontal = 14.dp), Alignment.Center) {
        Text(t, color = if (on) Color.White else Ink900, style = body(room.mix(16, 18), 600), maxLines = 1) } } }

@Composable
fun Round(icon: ImageVector, name: String, bg: Color = soft, fg: Color = Ink900, big: Boolean = false, enabled: Boolean = true, click: () -> Unit) =
    FilledIconButton(click, Modifier.size(if (big) 64.dp else 50.dp), enabled, CircleShape, IconButtonDefaults.filledIconButtonColors(bg, fg)) { Icon(icon, name, Modifier.size(if (big) 34.dp else 26.dp)) }

@Composable
private fun Slide(name: String, value: Float, range: ClosedFloatingPointRange<Float>, done: () -> Unit, set: (Float) -> Unit) =
    Slider(value, set, Modifier.semantics { contentDescription = name }, valueRange = range, onValueChangeFinished = done, colors = SliderDefaults.colors(thumbColor = Ink900, activeTrackColor = Ink900, inactiveTrackColor = Ink900.copy(alpha = .18f)))

// ---- metronoom ----
@Composable
private fun BeatTool(desk: Desk, close: () -> Unit) { val room = LocalRoom.current; val t = desk.piece.tempo; val m = desk.metronome; val tap = remember { TapTempo() }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(room.gap(10, 20), Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Round(Icons.Default.Remove, "Langzamer") { desk.tempo(t.faster(-1)) }
        Column(Modifier.widthIn(min = room.grow(room.gap(120, 190))), horizontalAlignment = Alignment.CenterHorizontally) { Text("${t.bpm}", style = display(room.mix(56, 92), 800)); Text(t.word, style = body(18, 500), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Round(Icons.Default.Add, "Sneller") { desk.tempo(t.faster(1)) }
    }
    Slide("Tempo", t.bpm.toFloat(), 30f..300f, { desk.practice.save() }) { desk.tempo(t.copy(bpm = it.roundToInt()), false) }
    Beats(t, if (m.on) heardNow(m) else null, Ink900, soft, Modifier.fillMaxWidth().height(room.gap(34, 48)))
    Pills {
        Pill(if (m.on) "Stoppen" else "Start", Ink900, Color.White, big = true) { val go = !m.on; desk.beat(); if (go && m.on) close() }
        Pill("Tik het tempo", Mint, Ink900, big = true) { tap.tap(SystemClock.uptimeMillis())?.let { desk.tempo(t.copy(bpm = it)) } }
    }
    if (m.failed) Note("Het geluid kon niet starten. Is er een andere app die geluid gebruikt?")
    Head("Maatsoort"); Choices(Meter.entries.map { it to it.label }, t.meter) { desk.tempo(t.copy(meter = it)) }
    Head("Onderverdeling"); Choices(listOf(1 to "Geen", 2 to "2 per tel", 3 to "3 per tel", 4 to "4 per tel"), t.split) { desk.tempo(t.copy(split = it)) }
    Head("Aftellen"); Choices(listOf(0 to "Geen", 1 to "1 maat", 2 to "2 maten"), t.lead) { desk.tempo(t.copy(lead = it)) }
    SwitchRow("Geluid", "Uit: je ziet de tel alleen", t.sound) { desk.tempo(t.copy(sound = it)) }
    SwitchRow("Accent", "De eerste tel klinkt hoger", t.accent) { desk.tempo(t.copy(accent = it)) }
    SwitchRow("Rand licht mee", "Zo zie je de tel ook vanuit je ooghoek", t.edge) { desk.tempo(t.copy(edge = it)) }
}

/** Houdt bij welke tel er klinkt. */
@Composable
fun heardNow(m: Metronome): Click? { var c by remember(m) { mutableStateOf<Click?>(null) }; LaunchedEffect(m, m.on) { c = null; while (m.on) { m.heard().let { h -> if (h !== c) c = h }; delay(m.rest()) } }; return c }

/** De maat als staven: elke tel een, de eerste het hoogst. De staaf die nu klinkt is vol. */
@Composable
fun Beats(t: Tempo, now: Click?, on: Color, off: Color, modifier: Modifier) = Row(modifier, Arrangement.spacedBy(if (t.meter.beats > 7) 4.dp else 7.dp), Alignment.Bottom) {
    repeat(t.meter.beats) { i -> val hit = now?.beat == i; val high = if (i == 0) 1f else if (i in t.meter.half) .8f else .6f
        val h by animateFloatAsState(if (hit) 1f else high, spring(.5f, 1400f), label = "tel")
        Box(Modifier.weight(1f).fillMaxHeight(h).background(if (hit) on else off, RoundedCornerShape(6.dp))) }
}

// ---- stemapparaat ----
@Composable
private fun TuneTool(desk: Desk) { val room = LocalRoom.current; val ctx = LocalContext.current; val t = desk.tuner; val a = desk.practice.a; t.a = a.toFloat()
    val mic = remember { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) }
    var ok by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }; var no by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok = it; no = !it }
    LaunchedEffect(Unit) { desk.metronome.stop(); desk.tape.pause(); if (mic && !ok) ask.open(ctx, Manifest.permission.RECORD_AUDIO) }
    // Zolang de referentietoon klinkt zou hij alleen zichzelf horen.
    DisposableEffect(ok, t.tone) { if (mic && ok && !t.tone) t.listen(); onDispose { t.quiet() } }
    DisposableEffect(Unit) { onDispose { t.silence() } }

    if (mic && ok) TuneDial(t.heard?.let(Note::of), t.tone)
    else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Note(if (!mic) "Deze tablet heeft geen microfoon. De toon hieronder werkt wel." else if (no) "Zonder microfoon kan de app je instrument niet horen. Toestaan kan ook bij de app-instellingen van de tablet. De toon hieronder werkt wel." else "Het stemapparaat luistert via de microfoon. Het geluid wordt nooit bewaard of verstuurd.")
        if (mic) Pill("Microfoon toestaan", Ink900, Color.White) { ask.open(ctx, Manifest.permission.RECORD_AUDIO) }
    }
    if (t.failed) { Note("De microfoon doet het nu niet. Gebruikt een andere app hem?"); Pill("Opnieuw proberen", Ink900, Color.White) { t.listen() } }

    Head("Toon laten horen"); var midi by remember { mutableIntStateOf(t.midi) }; fun pick(m: Int) { midi = m.coerceIn(36, 96); t.midi = midi }
    val note = Note(midi, 0f)
    Pills {
        Round(Icons.Default.KeyboardDoubleArrowLeft, "Octaaf lager") { pick(midi - 12) }; Round(Icons.Default.Remove, "Halve toon lager") { pick(midi - 1) }
        Column(Modifier.width(room.grow(112.dp)), horizontalAlignment = Alignment.CenterHorizontally) { Text("${note.name}${note.octave}", style = display(26)); Text("%.1f Hz".format(Note.hz(midi, a.toFloat())), style = body(15), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Round(Icons.Default.Add, "Halve toon hoger") { pick(midi + 1) }; Round(Icons.Default.KeyboardDoubleArrowRight, "Octaaf hoger") { pick(midi + 12) }
        Pill(if (t.tone) "Stil" else "Laat horen", if (t.tone) Coral else Ink900, if (t.tone) Ink900 else Color.White) { if (t.tone) t.silence() else t.play() }
    }
    Head("Hoogte van de A"); Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Round(Icons.Default.Remove, "A lager", enabled = a > 430) { desk.practice.tune(a - 1) }; Text("$a Hz", Modifier.width(room.grow(96.dp)), style = display(24), textAlign = TextAlign.Center); Round(Icons.Default.Add, "A hoger", enabled = a < 450) { desk.practice.tune(a + 1) } }
    Note("440 is gewoon. Staat een orgel of ensemble hoger of lager, dan stel je dat hier in voor alle stukken.")
}

/** De noot groot, en daaronder een rij staven met de aanwijzer. Binnen 5 cent is het zuiver. */
@Composable
fun TuneDial(n: Note?, tone: Boolean) { val room = LocalRoom.current; val good = n != null && abs(n.cents) <= 5; val color by animateColorAsState(if (good) Mint else soft, label = "zuiver")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(color).padding(room.gap(14, 24)), Arrangement.spacedBy(room.gap(6, 12)), Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Text(n?.name ?: "–", style = display(room.mix(76, 130), 800)); if (n != null) Text("${n.octave}", Modifier.padding(bottom = room.gap(10, 18)), style = display(room.mix(26, 40), 500)) }
        val at by animateFloatAsState((n?.cents ?: 0f).coerceIn(-50f, 50f), spring(1f, 120f), label = "naald")
        Canvas(Modifier.fillMaxWidth().height(room.gap(60, 92))) { val count = 21; val gap = size.width / count; val w = gap * .5f
            for (i in 0 until count) { val c = (i - 10) * 5; val h = size.height * if (c == 0) 1f else if (c % 25 == 0) .72f else .48f
                drawRoundRect(Ink900.copy(alpha = if (c == 0) .5f else .2f), Offset(gap * i + (gap - w) / 2, size.height - h), Size(w, h), CornerRadius(w / 2)) }
            if (n != null) { val x = size.width / 2 + at / 5 * gap; drawRoundRect(Ink900, Offset(x - 4.dp.toPx(), 0f), Size(8.dp.toPx(), size.height), CornerRadius(4.dp.toPx())) }
        }
        Text(if (tone) "De toon klinkt" else if (n == null) "Speel een noot" else if (good) "Zuiver" else "${abs(n.cents).roundToInt()} cent te ${if (n.cents < 0) "laag" else "hoog"}", style = display(room.mix(20, 26)), textAlign = TextAlign.Center)
    }
}

// ---- opname ----
@Composable
private fun TapeTool(desk: Desk, place: () -> Turn, close: () -> Unit) { val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val room = LocalRoom.current; val tape = desk.tape; val all = desk.piece.recordings
    var busy by remember { mutableStateOf(false) }; var failed by remember { mutableStateOf(emptyList<String>()) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { u -> if (u.isNotEmpty()) scope.launch { busy = true; try { val had = desk.piece.recordings.size; failed = desk.practice.add(ctx, desk.id, u); desk.piece.recordings.getOrNull(had)?.let(tape::load) } finally { busy = false } } }
    val r = all.firstOrNull { it.id == tape.now?.id }
    if (r == null) Note("Zet een mp3 of andere opname bij dit stuk. Je kunt hem langzamer of hoger afspelen, een moeilijk stukje herhalen, en het blad laten omslaan met de muziek.")
    else { if (all.size > 1) Choices(all.map { it.id to it.name.let { n -> if (n.length > 26) n.take(25) + "…" else n } }, r.id) { k -> if (desk.learning) desk.learned(); all.firstOrNull { it.id == k }?.let(tape::load) }; Player(desk, r, place, close) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Ink900)
    if (failed.isNotEmpty()) Note("Niet gelukt, hier zit geen geluid in dat deze tablet kan afspelen: ${failed.joinToString()}")
    var naming by remember { mutableStateOf(false) }; var sure by remember { mutableStateOf(false) }
    Pills {
        Pill(if (r == null) "Opname toevoegen" else "Nog een opname", if (r == null) Ink900 else soft, if (r == null) Color.White else Ink900, enabled = !busy) { pick.open(ctx, arrayOf("audio/*", "application/ogg")) }
        if (r != null) { Pill("Hernoemen", soft, Ink900) { naming = true }; Pill("Verwijderen", soft, Ink900) { sure = true } }
    }
    if (naming && r != null) NameDialog("Opname hernoemen", "Opslaan", { naming = false }) { n -> desk.change { it.copy(name = n) }; naming = false }
    if (sure && r != null) AlertDialog({ sure = false }, { TextButton({ sure = false; if (desk.learning) desk.learned(); tape.close(); desk.practice.remove(desk.id, r); tape.drop(); desk.piece.recordings.firstOrNull()?.let(tape::load) }) { Text("Verwijderen", color = MaterialTheme.colorScheme.error) } }, Modifier.dialogEdge(), properties = FreeWidth,
        dismissButton = { TextButton({ sure = false }) { Text("Annuleren") } }, title = { Text("Opname verwijderen?") }, text = { Text("Ook de herhalingen en omslagen bij deze opname gaan weg. Het bestand waar hij vandaan komt blijft staan.") })
}

@Composable
private fun Player(desk: Desk, r: Recording, place: () -> Turn, close: () -> Unit) { val room = LocalRoom.current; val tape = desk.tape
    Text(r.name, style = display(room.mix(20, 26)), maxLines = 2, overflow = TextOverflow.Ellipsis)
    Column { Track(desk, r); Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(clock(tape.at), style = body(17, 600)); Text(clock(r.ms), style = body(17, 600)) } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Round(if (tape.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (tape.playing) "Pauze" else "Afspelen", Ink900, Color.White, true, click = desk::play)
        Round(Icons.Default.Replay5, "5 seconden terug") { tape.seek(tape.at - 5000) }; Round(Icons.Default.SkipPrevious, "Naar het begin") { tape.seek(tape.loop?.a ?: 0) }
    }
    if (tape.failed) Note("Deze opname kan nu niet worden afgespeeld.")

    // Tempo in stappen van vijf procent, toon in halve tonen.
    Column { Head("Tempo: ${(r.speed * 100).roundToInt()}%"); Slide("Tempo van de opname", r.speed, .5f..1.5f, { desk.practice.save() }) { v -> desk.change(false) { it.copy(speed = (v * 20).roundToInt() / 20f) } } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Head("Toonhoogte"); Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Round(Icons.Default.Remove, "Opname halve toon lager", enabled = r.semis > -12) { desk.change { it.copy(semis = it.semis - 1) } }
        Text(when (r.semis) { 0 -> "Zoals opgenomen"; 1, -1 -> "1 halve toon ${if (r.semis > 0) "hoger" else "lager"}"; else -> "${abs(r.semis)} halve tonen ${if (r.semis > 0) "hoger" else "lager"}" }, Modifier.weight(1f, false).widthIn(min = room.grow(room.gap(130, 190))), style = body(18, 600), textAlign = TextAlign.Center)
        Round(Icons.Default.Add, "Opname halve toon hoger", enabled = r.semis < 12) { desk.change { it.copy(semis = it.semis + 1) } } } }
    Column { Head("Volume: ${(r.volume * 100).roundToInt()}%"); Slide("Volume van de opname", r.volume, 0f..1f, { desk.practice.save() }) { v -> desk.change(false) { it.copy(volume = v) } } }

    Head("Stukje herhalen"); val l = tape.loop; var naming by remember { mutableStateOf(false) }
    if (l == null) { Note("Je krijgt een A en een B op de balk die je kunt verslepen."); Pills { Pill("Herhalen vanaf hier", Ink900, Color.White) { val a = tape.at.coerceAtMost((r.ms - 1000).coerceAtLeast(0)); tape.repeat(Loop("", a, (a + 8000).coerceAtMost(r.ms))) } } }
    else { Text("Van ${clock(l.a)} tot ${clock(l.b)}" + if (l.name.isEmpty()) "" else ", ${l.name}", style = body(18, 500))
        Pills { Pill("A is hier", Lilac, Ink900) { tape.at.let { if (it < l.b - LEAST) tape.repeat(l.copy(a = it, name = "")) } }; Pill("B is hier", Lilac, Ink900) { tape.at.let { if (it > l.a + LEAST) tape.repeat(l.copy(b = it, name = "")) } }
            if (l.name.isEmpty()) Pill("Bewaren", Ink900, Color.White) { naming = true } else Pill("Vergeten", soft, Ink900) { desk.change { it.copy(loops = it.loops - l) }; tape.repeat(l.copy(name = "")) }
            Pill("Niet herhalen", soft, Ink900) { tape.repeat(null) } } }
    if (r.loops.isNotEmpty()) Choices(r.loops.map { it to it.name }, l) { tape.repeat(it) }
    if (naming && l != null) NameDialog("Dit stukje bewaren", "Bewaren", { naming = false }) { n -> val x = l.copy(name = n); desk.change { it.copy(loops = (it.loops.filter { o -> o.name != n } + x).sortedBy { o -> o.a }) }; tape.repeat(x); naming = false }

    Head("Omslaan met de muziek")
    if (desk.learning) { Note("Sla om zoals je altijd doet. Stop de opname als je klaar bent."); Pills { Pill("Klaar", Coral, Ink900) { desk.learned(); tape.pause() } } }
    else { val n = (r.turns.size - 1).coerceAtLeast(0)
        if (n > 0) SwitchRow("Zelf omslaan", if (n == 1) "1 omslag onthouden" else "$n omslagen onthouden", r.follow) { on -> desk.change { it.copy(follow = on) } } else Note("Speel de opname een keer af en sla zelf om. De app onthoudt wanneer, en doet het de volgende keer voor je. Dat klopt bij elk tempo.")
        Pills { Pill(if (n > 0) "Opnieuw onthouden" else "Omslaan onthouden", if (n > 0) soft else Ink900, if (n > 0) Ink900 else Color.White) { val p = place(); if (!tape.playing) desk.play(); desk.learn(p.page, p.half); close() }
            if (n > 0) Pill("Vergeten", soft, Ink900) { desk.change { it.copy(turns = emptyList()) } } } }
}
private const val LEAST = 500L

/** De opname als balk: waar je bent, het stukje tussen A en B, en streepjes waar het blad omslaat. */
@Composable
private fun Track(desk: Desk, r: Recording) { val tape = desk.tape; val now by rememberUpdatedState(r); val l = tape.loop; val total = r.ms.coerceAtLeast(1).toFloat()
    Canvas(Modifier.fillMaxWidth().height(76.dp).semantics { contentDescription = "Plek in de opname" }.pointerInput(r.id) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume(); val pad = 14.dp.toPx(); val w = size.width - pad * 2
            fun ms(x: Float) = ((x - pad) / w * now.ms).roundToLong().coerceIn(0, now.ms)
            fun x(ms: Long) = pad + w * ms / now.ms.coerceAtLeast(1)
            // De letters A en B staan boven de balk; daar pak je ze vast.
            val loop = tape.loop; val grip = loop?.let { listOf(true to abs(x(it.a) - d.position.x), false to abs(x(it.b) - d.position.x)).minBy { g -> g.second }.takeIf { g -> g.second < 30.dp.toPx() && d.position.y < 38.dp.toPx() }?.first }
            fun move(x: Float) { val t = ms(x); val c = tape.loop
                if (grip == null || c == null) tape.seek(t) else if (grip) tape.repeat(c.copy(name = "", a = t.coerceAtMost((c.b - LEAST).coerceAtLeast(0)))) else tape.repeat(c.copy(name = "", b = t.coerceIn((c.a + LEAST).coerceAtMost(now.ms), now.ms))) }
            move(d.position.x); horizontalDrag(d.id) { it.consume(); move(it.position.x) }
        }
    }) {
        val pad = 14.dp.toPx(); val w = size.width - pad * 2; val top = 36.dp.toPx(); val h = size.height - top - 6.dp.toPx(); val round = CornerRadius(9.dp.toPx()); fun x(ms: Long) = pad + w * (ms / total).coerceIn(0f, 1f)
        drawRoundRect(Ink900.copy(alpha = .1f), Offset(pad, top), Size(w, h), round)
        r.loops.forEach { drawRect(Lilac.copy(alpha = .45f), Offset(x(it.a), top), Size(x(it.b) - x(it.a), h)) }
        if (l != null) drawRect(Lilac, Offset(x(l.a), top), Size(x(l.b) - x(l.a), h))
        r.turns.drop(1).forEach { drawRect(Coral, Offset(x(it.ms) - 2.dp.toPx(), top), Size(4.dp.toPx(), h)) }
        drawRoundRect(Ink900, Offset(x(tape.at) - 4.dp.toPx(), top - 5.dp.toPx()), Size(8.dp.toPx(), h + 10.dp.toPx()), CornerRadius(4.dp.toPx()))
        if (l != null) for ((n, ms, side) in listOf(Triple("A", l.a, -1), Triple("B", l.b, 1))) { val apart = ((30.dp.toPx() - (x(l.b) - x(l.a))) / 2).coerceAtLeast(0f) * side; val c = (x(ms) + apart).coerceIn(pad, size.width - pad); drawCircle(Ink900, 14.dp.toPx(), Offset(c, 15.dp.toPx()))
            drawContext.canvas.nativeCanvas.drawText(n, c, 20.5.dp.toPx(), android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 16.dp.toPx(); textAlign = android.graphics.Paint.Align.CENTER; isFakeBoldText = true }) }
    }
}
