package nl.joelnieuwkoop.bladmuziek

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.joelnieuwkoop.bladmuziek.gesture.FaceCamera
import nl.joelnieuwkoop.bladmuziek.gesture.WinkController

private enum class Topic(val label: String) { VIEW("Weergave"), TURN("Omslaan"), WINK("Knipoog"), PEN("Aantekeningen"), SCAN("Scans"), COLOR("Kleuren"), SCREEN("Scherm"), LIBRARY("Bibliotheek"), ABOUT("Updates") }

/** Instellingen per onderwerp: links de onderwerpen als staven, rechts wat erbij hoort. */
@Composable
fun SettingsScreen(library: Library, prefs: ViewPrefs, wink: WinkController, updater: Updater, onTrain: () -> Unit, onScan: () -> Unit, onImportTree: (Uri) -> Unit, tell: (String) -> Unit) {
    var topic by rememberSaveable { mutableStateOf(if (updater.state is Updater.State.Found) Topic.ABOUT else Topic.VIEW) }; val room = LocalRoom.current
    InBar(Tab.SETTINGS) { BarPart(beside = { Text("Con Moto ${updater.version}", Modifier.padding(end = 18.dp), Color.White.copy(alpha = .7f), style = body(17, 500), maxLines = 1) }) }
    Surface(Modifier.fillMaxSize(), color = Ink900, contentColor = Color.White) {
        Parts(room, Modifier.fillMaxSize().safeDrawingPadding().padding(room.gap(14, 36), if (room.low) 14.dp else room.gap(16, 44), room.gap(14, 36), (if (room.reach) room.menuBar + 20.dp + room.menuGap else room.menu) + if (room.low) 10.dp else room.gap(12, 24)),
            { Kop("Instellingen", room.mix(42, 84)) }, { Topics(topic) { topic = it } }) {
            Surface(Modifier.fillMaxSize(), RoundedCornerShape(room.gap(18, 26)), color = Color.White, contentColor = Ink900) {
                AnimatedContent(topic, transitionSpec = { (slideInVertically(spring(.9f, 500f)) { it / 14 } + fadeIn()) togetherWith fadeOut() }, label = "inhoud") { t ->
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room.gap(16, 36), room.gap(16, 30)), Arrangement.spacedBy(room.gap(16, 24))) {
                        Kop(t.label, room.mix(28, 40))
                        when (t) {
                            Topic.VIEW -> View(prefs)
                            Topic.TURN -> Turn(prefs)
                            Topic.WINK -> Wink(wink, onTrain)
                            Topic.PEN -> Pen(prefs)
                            Topic.SCAN -> Scan(library, prefs, onScan, tell)
                            Topic.COLOR -> Colors(prefs)
                            Topic.SCREEN -> Screen(prefs)
                            Topic.LIBRARY -> Books(library, onImportTree, tell)
                            Topic.ABOUT -> About(updater)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Kop, onderwerpen en inhoud. Breed genoeg: onderwerpen links van de inhoud. Smal: erboven. In een laag venster staat de kop boven de onderwerpen, zodat de inhoud de hele hoogte krijgt.
 * Eén indeling met steeds dezelfde drie onderdelen: bij draaien of een gedeeld scherm blijft de inhoud dus staan waar hij stond.
 */
@Composable
private fun Parts(room: Room, modifier: Modifier, head: @Composable () -> Unit, topics: @Composable () -> Unit, body: @Composable () -> Unit) {
    // De breedste staaf bepaalt de kolom; elke staaf is iets smaller dan de vorige (zie Topics).
    val name = display(room.mix(17, 22)); val column = maxOf(room.gap(190, 270), Topic.entries.mapIndexed { i, t -> (widest(listOf(t.label), name) + 40.dp) / topicPart(i) }.max())
    Layout({ Box { head() }; Box { topics() }; Box { body() } }, modifier) { (h, t, b), c ->
        val w = c.maxWidth; val gap = room.gap(12, 28).roundToPx(); val free = c.copy(minWidth = 0, minHeight = 0)
        if (room.slim) {
            val hp = h.measure(free); val tp = t.measure(free); val top = hp.height + tp.height + gap * 2
            val bp = b.measure(Constraints.fixed(w, (c.maxHeight - top).coerceAtLeast(0)))
            layout(w, c.maxHeight) { hp.place(0, 0); tp.place(0, hp.height + gap); bp.place(0, top) }
        } else {
            val side = column.roundToPx().coerceAtMost(w / 2); val x = side + room.gap(16, 24).roundToPx()
            val hp = h.measure(if (room.low) free.copy(maxWidth = side) else free); val under = hp.height + gap; val y = if (room.low) 0 else under
            val tp = t.measure(Constraints(side, side, 0, (c.maxHeight - under).coerceAtLeast(0))); val bp = b.measure(Constraints.fixed((w - x).coerceAtLeast(0), (c.maxHeight - y).coerceAtLeast(0)))
            layout(w, c.maxHeight) { hp.place(0, 0); bp.place(x, y)
                // Op een hoog scherm staan de onderwerpen onderin, dicht bij je hand en het menu.
                tp.place(0, if (c.maxHeight > w) c.maxHeight - tp.height else under) }
        }
    }
}
private fun topicPart(i: Int) = .9f - i * .022f

/** De onderwerpen als staven: onder elkaar en steeds iets korter, of op een smal scherm als een muurtje boven de inhoud. */
@Composable
private fun Topics(topic: Topic, choose: (Topic) -> Unit) {
    val room = LocalRoom.current
    val bar: @Composable (Int, Topic, Modifier) -> Unit = { i, t, m -> val on = t == topic; val src = remember { MutableInteractionSource() }
        Row(m.springy(src).heightIn(min = if (room.low) 50.dp else room.gap(50, 64)).clip(RoundedCornerShape(room.gap(11, 13))).background(animateColorAsState(if (on) Color.White else palette.bars[i % 5], label = "onderwerp").value)
            .selectable(on, src, null, role = Role.Tab) { choose(t) }.padding(horizontal = if (room.slim) 14.dp else 20.dp), if (room.slim) Arrangement.Center else Arrangement.Start, Alignment.CenterVertically) { Text(t.label, color = Ink900, style = display(room.mix(17, 22)), maxLines = 1) }
    }
    if (!room.slim) Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Topic.entries.forEachIndexed { i, t -> val here = remember { BringIntoViewRequester() }
            LaunchedEffect(topic, room) { if (t == topic) here.bringIntoView() }
            bar(i, t, Modifier.bringIntoViewRequester(here).fillMaxWidth(animateFloatAsState(if (t == topic) 1f else topicPart(i), spring(.6f, 400f), label = "staaf").value)) }
    } else if (room.w >= 560.dp) {
        // Elke rij vult de volle breedte; een langer woord krijgt een langere staaf.
        val wide = Topic.entries.map { widest(listOf(it.label), display(room.mix(17, 22))) + 30.dp }; val free = room.w - room.gap(14, 36) * 2
        val rows = remember(wide, free) { val most = generateSequence(1) { it + 1 }.first { n -> wide.indices.chunked((wide.size + n - 1) / n).all { r -> r.map { wide[it] + 6.dp }.reduce { a, b -> a + b } <= free } }; wide.indices.chunked((wide.size + most - 1) / most) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { rows.forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { r.forEach { i -> bar(i, Topic.entries[i], Modifier.weight(wide[i].value)) } } } }
    }
    // Heel smal: een rij die je opzij schuift. Hoe verder naar rechts, hoe korter de staaf.
    else Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
        Topic.entries.forEachIndexed { i, t -> val here = remember { BringIntoViewRequester() }
            LaunchedEffect(topic, room) { if (t == topic) here.bringIntoView() }
            bar(i, t, Modifier.bringIntoViewRequester(here)) }
    }
}

@Composable private fun Note(t: String) = Text(t, style = body(17), color = MaterialTheme.colorScheme.onSurfaceVariant)
@Composable private fun Head(t: String) = Text(t, style = display(22))

@Composable
private fun Tune(label: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) = Column {
    Text(label, style = body(18, 600)); Slider(value, set, valueRange = range, colors = SliderDefaults.colors(thumbColor = Ink900, activeTrackColor = Ink900, inactiveTrackColor = Ink900.copy(alpha = .18f)))
}

@Composable
private fun View(p: ViewPrefs) {
    Note("Zo opent een stuk. Kies je in de lezer iets anders, dan onthoudt de app dat voor dat stuk.")
    for (land in listOf(false, true)) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Head(if (land) "Tablet liggend" else "Tablet staand")
        ModeTiles(p.mode(land)) { p.setMode(land, it) }
    }
    SwitchRow("Witranden wegsnijden", "De noten worden groter", p.crop, p::changeCrop)
    StaffStrength(p)
    SwitchRow("Donkere stand", "Lichte noten op zwart, voor een donkere kerk of zaal", p.dark, p::changeDark)
    SwitchRow("Crème papier", "Warmer en rustiger dan wit; werkt niet samen met donker", p.cream, p::changeCream)
}

/** De vier weergaven, twee aan twee. */
@Composable
fun ModeTiles(now: ViewMode, set: (ViewMode) -> Unit) { val room = LocalRoom.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { ViewMode.entries.chunked(2).forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { row.forEach { m -> val on = now == m
        Box(Modifier.weight(1f).height(room.gap(52, 60)).clip(RoundedCornerShape(13.dp)).background(if (on) Ink900 else Ink900.copy(alpha = .07f)).selectable(on, role = Role.RadioButton) { set(m) }, Alignment.Center) { Text(m.label, color = if (on) Color.White else Ink900, style = body(room.mix(16, 18), 600), maxLines = 1) } } } } }
}

@Composable
private fun Turn(p: ViewPrefs) {
    SwitchRow("Omslaan door te tikken", "Tik rechts voor volgende en links voor terug. Uit: een tik laat overal de knoppen zien", p.tap, p::changeTap)
    SwitchRow("Doorgaan naar het volgende stuk", "Na de laatste bladzijde van een programma", p.flow, p::changeFlow)
    SwitchRow("Pedaal omdraaien", "Wissel de linker- en rechterkant van je bluetoothpedaal", p.pedalSwap, p::changePedalSwap)
    Pedal(p.pedals)
}

/** Aanleren op het scherm zelf: een los venster zou de toetsen van het pedaal wegvangen. */
@Composable
private fun Pedal(p: Pedals) {
    DisposableEffect(Unit) { onDispose { p.stop() } }
    Head("Pedaal")
    if (p.step == 0) {
        Note("Koppel het in de bluetooth-instellingen van de tablet, daarna werkt het meestal meteen. Kan het pedaal kiezen tussen standen, neem dan pijltjes of Page Up en Page Down." + if (p.learned) " Je hebt zelf een pedaal aangeleerd." else "")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(if (p.learned) "Opnieuw leren" else "Pedaal leren", Ink900, Color.White, onClick = p::learn)
            if (p.learned) Pill("Vergeten", Ink900.copy(alpha = .09f), Ink900, onClick = p::forget)
        }
    } else {
        Text(if (p.step == 1) "Trap op het pedaal voor de volgende bladzijde" else if (p.same) "Dat was hetzelfde pedaal. Trap op het andere" else "Trap nu op het pedaal voor terug", style = display(26))
        Pill("Stoppen", Ink900.copy(alpha = .09f), Ink900, onClick = p::stop)
    }
}

@Composable
private fun Wink(w: WinkController, onTrain: () -> Unit) {
    val c = w.config; val ctx = LocalContext.current
    if (!remember { FaceCamera.exists(ctx) }) { Note("${FaceCamera.NONE}, dus knipogen kan hier niet. Tikken, vegen en een pedaal werken wel."); return }
    if (w.model == null) Note("De app kent je knipoog nog niet. Trainen duurt ongeveer 40 seconden.")
    else {
        SwitchRow("Omslaan met knipoog", "Rechts is volgende, links is terug", w.enabled, w::changeEnabled)
        Tune("Vasthouden: ${"%.2f".format(c.holdMs / 1000f)} seconde", c.holdMs.toFloat(), 120f..800f) { w.changeConfig(c.copy(holdMs = it.toLong())) }
        Tune("Zekerheid: ${(c.threshold * 100).toInt()}% (hoger geeft minder valse omslagen)", c.threshold, .5f..0.98f) { w.changeConfig(c.copy(threshold = it)) }
        Tune("Rust na het omslaan: ${"%.1f".format(c.cooldownMs / 1000f)} seconde", c.cooldownMs.toFloat(), 500f..3000f) { w.changeConfig(c.copy(cooldownMs = it.toLong())) }
    }
    Pill(if (w.model == null) "Knipoog trainen" else "Uitproberen of opnieuw trainen", Ink900, Color.White, onClick = onTrain)
    Note("Camerabeelden worden nooit bewaard. Alleen getallen over je gezicht blijven op deze tablet.")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Pen(p: ViewPrefs) {
    val s = p.pen
    Head("Kleur waarmee je begint")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { inkColors.forEach { c -> val on = s.color == c
        Box(Modifier.size(56.dp).clip(CircleShape).clickable(onClickLabel = "Kleur kiezen") { p.changePen(s.copy(color = c)) }.border(if (on) 4.dp else 1.dp, if (on) Ink900 else Ink900.copy(alpha = .25f), CircleShape).padding(9.dp).background(c, CircleShape)) } }
    Tune("Dikte van de pen", s.width, .0012f..0.008f) { p.changePen(s.copy(width = it)) }
    Box(Modifier.fillMaxWidth().height(28.dp), Alignment.CenterStart) { Box(Modifier.fillMaxWidth(.6f).height((s.width * 1000).dp.coerceAtLeast(1.dp)).background(s.color, CircleShape)) }
    SwitchRow("Tekenen met je vinger", "Zolang de knoppen in beeld zijn. Uit: alleen de pen tekent", s.finger) { p.changePen(s.copy(finger = it)) }
    Note("Houd de knop op je pen ingedrukt om te gummen, of draai een pen met een gum om. Zonder pen teken je met je vinger.")
}

@Composable
private fun Scan(l: Library, p: ViewPrefs, onScan: () -> Unit, tell: (String) -> Unit) {
    Pill("Blad scannen met de camera", Ink900, Color.White, onClick = onScan)
    SwitchRow("Nieuwe stukken opknappen", "Zet 'Scan verbeteren' vanzelf aan bij alles wat je toevoegt", p.autoClean, p::changeAutoClean)
    if (hasGoogle(LocalContext.current)) SwitchRow("Eigen scanner gebruiken", "Ook zonder internet; je wijst zelf de hoeken aan als dat nodig is", p.ownScan, p::changeOwnScan)
    val n = l.scores.count { it.clean }
    Head("Alle stukken tegelijk"); Note("'Scan verbeteren' staat nu aan bij $n van de ${l.scores.size} stukken. Je originele pdf's veranderen nooit.")
    if (Improver.left > 0) Note(if (Improver.left == 1) "Nog 1 stuk wordt klaargezet." else "Nog ${Improver.left} stukken worden klaargezet, zodat ze straks meteen goed opengaan.")
    Pills {
        Pill("Overal aan", Ink900.copy(alpha = .09f), Ink900) { l.cleanAll(true); tell("Alle stukken worden opgeknapt") }
        Pill("Overal uit", Ink900.copy(alpha = .09f), Ink900) { l.cleanAll(false); tell("Alle stukken zijn weer zoals gescand") }
    }
}

@Composable
private fun Colors(p: ViewPrefs) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { val room = LocalRoom.current
    val names = maxOf(room.grow(room.gap(84, 120)), widest(palettes.map { it.name }, display(room.mix(20, 24))))
    palettes.forEach { c -> val on = palette.id == c.id; val src = remember { MutableInteractionSource() }
        Row(Modifier.fillMaxWidth().springy(src).height(room.grow(room.gap(76, 92))).clip(RoundedCornerShape(18.dp)).background(c.ink[0]).border(if (on) 5.dp else 0.dp, if (on) c.bars[3] else Color.Transparent, RoundedCornerShape(18.dp)).selectable(on, src, null, role = Role.RadioButton) { p.changePalette(c) }.padding(room.gap(14, 24), room.gap(12, 16)),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Column(Modifier.width(names)) { Text(c.name, color = Color.White, style = display(room.mix(20, 24))); if (on) Text("Gekozen", color = Color.White, style = body(15, 500)) }
            c.bars.forEachIndexed { i, b -> Box(Modifier.weight(1f).fillMaxHeight(1f - i * .13f).background(b, RoundedCornerShape(9.dp))) }
        }
    }
}

@Composable
private fun Screen(p: ViewPrefs) {
    val ctx = LocalContext.current; val d = LocalView.current.display
    SwitchRow("Scherm aan houden", "De tablet valt niet uit zolang de app open is", p.awake, p::changeAwake)
    val act = androidx.activity.compose.LocalActivity.current
    SwitchRow("Rustig scherm", "Geen bewegingen, voor een e-inkt-scherm of als je dat prettiger vindt", p.calm) { p.changeCalm(it); act?.recreate() }
    if (d != null) { val now = d.refreshRate.toInt(); val saving = remember { ctx.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode }
        Head("Beeldsnelheid"); Note("Het scherm loopt nu op $now beelden per seconde." + (if (now < 90) " Kan je tablet meer? Zet dan in de scherminstellingen vloeiende bewegingen aan (bij Samsung: Adaptief)." else "") + if (saving) " Energiebesparing staat aan en houdt de snelheid laag." else "")
        Pill("Scherminstellingen openen", Ink900.copy(alpha = .09f), Ink900) { runCatching { ctx.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) } } }
}

@Composable
private fun Books(l: Library, onImportTree: (Uri) -> Unit, tell: (String) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var busy by remember { mutableStateOf(false) }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(onImportTree) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u -> if (u != null) scope.launch { busy = true; runCatching { l.backup(u) }.onSuccess { tell("Reservekopie gemaakt") }.onFailure { android.util.Log.e("Kopie", "maken", it); tell("De reservekopie is niet gelukt. Is er genoeg ruimte?") }; busy = false } }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) scope.launch { busy = true; runCatching { l.restore(u) }.onSuccess { tell(if (it == 0) "Er ontbrak niets" else "$it stukken teruggezet") }.onFailure { android.util.Log.e("Kopie", "terugzetten", it); tell("Dit bestand is geen reservekopie van Con Moto") }; busy = false } }
    Note("${l.scores.size} stukken, ${l.scores.sumOf { it.pages }} bladzijden en ${l.setlists.size} eigen programma's.")
    Pill("Map toevoegen", Ink900, Color.White) { tree.open(ctx, null) }
    Head("Titel en componist"); Note("Leest van elk stuk wat er boven aan het blad staat. Je ziet eerst wat er gevonden is; er verandert niets vanzelf.")
    var at by remember { mutableIntStateOf(-1) }; var found by remember { mutableStateOf<List<Proposal>?>(null) }
    if (at >= 0) { LinearProgressIndicator({ at / l.scores.size.coerceAtLeast(1).toFloat() }, Modifier.fillMaxWidth(), color = Ink900); Note("$at van ${l.scores.size} gelezen") }
    Pill("Van het blad lezen", Ink900, Color.White, enabled = at < 0 && l.scores.isNotEmpty()) { scope.launch { val out = ArrayList<Proposal>(); try { l.scores.forEachIndexed { i, s -> at = i; l.heading(s)?.let { out += Proposal.of(s, it) } } } finally { at = -1 }
        if (out.isEmpty()) tell("Alle namen zijn al compleet") else found = out } }
    found?.let { f -> ProposalDialog(f, { found = null }) { yes -> found = null; l.rename(yes.groupBy({ it.score.id }, { it::apply })); tell("${yes.size} namen overgenomen") } }
    Head("Reservekopie"); Note("Alle stukken, aantekeningen en programma's in een bestand. Bewaar het bijvoorbeeld op Google Drive. Terugzetten vult alleen aan wat ontbreekt.")
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Ink900)
    Pills {
        Pill("Kopie maken", Ink900, Color.White, enabled = !busy) { save.open(ctx, "Con Moto ${java.time.LocalDate.now()}.zip") }
        Pill("Terugzetten", Ink900.copy(alpha = .09f), Ink900, enabled = !busy) { load.open(ctx, arrayOf("application/zip", "application/octet-stream")) }
    }
}

@Composable
private fun About(u: Updater) {
    val scope = rememberCoroutineScope()
    Head("Con Moto ${u.version}")
    when (val s = u.state) {
        Updater.State.Idle -> {}
        Updater.State.Looking -> { Note("Even kijken op GitHub"); LinearProgressIndicator(Modifier.fillMaxWidth(), color = Ink900) }
        Updater.State.Latest -> Note("Je hebt de nieuwste versie.")
        is Updater.State.Found -> {
            Text("Versie ${s.r.version} staat klaar", style = body(19, 600)); if (s.r.notes.isNotEmpty()) Note(s.r.notes)
            Pill("Bijwerken (${s.r.size / 1_000_000} MB)", Ink900, Color.White) { u.start(s.r) }
            Note("De app sluit even. Je bladmuziek, aantekeningen en knipoog blijven staan.")
        }
        is Updater.State.Loading -> { Note("Versie ${s.r.version} ophalen: ${(s.part * 100).toInt()}%"); LinearProgressIndicator({ s.part }, Modifier.fillMaxWidth(), color = Ink900) }
        Updater.State.Installing -> Note("Android plaatst de nieuwe versie. Vraagt de tablet om toestemming, kies dan Bijwerken.")
        is Updater.State.Failed -> Note(s.why)
    }
    // Altijd te vinden, behalve terwijl er al iets loopt.
    if (u.state !is Updater.State.Loading && u.state != Updater.State.Installing) { val found = u.state is Updater.State.Found
        Pill("Zoeken naar updates", if (found) Ink900.copy(alpha = .09f) else Ink900, if (found) Ink900 else Color.White, enabled = u.state != Updater.State.Looking) { scope.launch { u.check() } } }
    SwitchRow("Zelf zoeken naar nieuwe versies", "Hooguit een keer per dag; plaatsen gebeurt pas als jij tikt", u.auto, u::changeAuto)
    Head("Privacy"); Note("De app gebruikt internet alleen om nieuwe versies op te halen. Je bladmuziek, aantekeningen en knipoog blijven op deze tablet, tenzij je zelf iets deelt of een reservekopie maakt.")
    Head("Over"); Note("Con moto betekent: met beweging. Lettertypen: Bricolage Grotesque en Instrument Sans, beide met de SIL Open Font License.")
}
