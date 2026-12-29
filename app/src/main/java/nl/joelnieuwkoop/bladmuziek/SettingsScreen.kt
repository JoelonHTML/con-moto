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
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.joelnieuwkoop.bladmuziek.gesture.WinkController

private enum class Topic(val label: String) { VIEW("Weergave"), TURN("Omslaan"), WINK("Knipoog"), PEN("Aantekeningen"), SCAN("Scans"), COLOR("Kleuren"), SCREEN("Scherm"), LIBRARY("Bibliotheek"), ABOUT("Updates") }

/** Instellingen per onderwerp: links de onderwerpen als staven, rechts wat erbij hoort. */
@Composable
fun SettingsScreen(library: Library, prefs: ViewPrefs, wink: WinkController, updater: Updater, onTrain: () -> Unit, onScan: () -> Unit, onImportTree: (Uri) -> Unit, tell: (String) -> Unit) {
    var topic by rememberSaveable { mutableStateOf(if (updater.state is Updater.State.Found) Topic.ABOUT else Topic.VIEW) }
    Surface(Modifier.fillMaxSize(), color = Ink900, contentColor = Color.White) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(36.dp, 44.dp, 36.dp, 124.dp), Arrangement.spacedBy(28.dp)) {
            Text("Instellingen", style = display(84, 800))
            Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(24.dp)) {
                Column(Modifier.width(270.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Topic.entries.forEachIndexed { i, t -> val on = t == topic; val src = remember { MutableInteractionSource() }
                        val part by animateFloatAsState(if (on) 1f else .9f - i * .022f, spring(.6f, 400f), label = "staaf")
                        Row(Modifier.fillMaxWidth(part).springy(src).height(64.dp).clip(RoundedCornerShape(13.dp)).background(animateColorAsState(if (on) Color.White else palette.bars[i % 5], label = "onderwerp").value)
                            .selectable(on, src, null, role = Role.Tab) { topic = t }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) { Text(t.label, color = Ink900, style = display(22), maxLines = 1) }
                    }
                }
                Surface(Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(26.dp), color = Color.White, contentColor = Ink900) {
                    AnimatedContent(topic, transitionSpec = { (slideInVertically(spring(.9f, 500f)) { it / 14 } + fadeIn()) togetherWith fadeOut() }, label = "inhoud") { t ->
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(36.dp, 30.dp), Arrangement.spacedBy(24.dp)) {
                            Text(t.label, style = display(40, 800))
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
}

@Composable private fun Note(t: String) = Text(t, style = body(17), color = MaterialTheme.colorScheme.onSurfaceVariant)
@Composable private fun Head(t: String) = Text(t, style = display(22))

@Composable
private fun Tune(label: String, value: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) = Column {
    Text(label, style = body(18, 600)); Slider(value, set, valueRange = range, colors = SliderDefaults.colors(thumbColor = Ink900, activeTrackColor = Ink900, inactiveTrackColor = Ink900.copy(alpha = .18f)))
}

@Composable
private fun View(p: ViewPrefs) {
    for (land in listOf(false, true)) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Head(if (land) "Tablet liggend" else "Tablet staand")
        ViewMode.entries.chunked(2).forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { row.forEach { m -> val on = p.mode(land) == m
            Box(Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(13.dp)).background(if (on) Ink900 else Ink900.copy(alpha = .07f)).selectable(on, role = Role.RadioButton) { p.setMode(land, m) }, Alignment.Center) { Text(m.label, color = if (on) Color.White else Ink900, style = body(18, 600), maxLines = 1) } } } }
    }
    SwitchRow("Witranden wegsnijden", "De noten worden groter", p.crop, p::changeCrop)
    SwitchRow("Donkere stand", "Lichte noten op zwart, voor een donkere kerk of zaal", p.dark, p::changeDark)
    SwitchRow("Crème papier", "Warmer en rustiger dan wit; werkt niet samen met donker", p.cream, p::changeCream)
}

@Composable
private fun Turn(p: ViewPrefs) {
    SwitchRow("Omslaan door te tikken", "Rechts is volgende, links is terug, in het midden komen de knoppen", p.tap, p::changeTap)
    SwitchRow("Doorgaan naar het volgende stuk", "Na de laatste bladzijde van een programma", p.flow, p::changeFlow)
    SwitchRow("Pedaal omdraaien", "Wissel de linker- en rechterkant van je bluetoothpedaal", p.pedalSwap, p::changePedalSwap)
    Note("Vegen werkt altijd. Een pedaal koppel je in de bluetooth-instellingen van de tablet, daarna werkt het meteen.")
}

@Composable
private fun Wink(w: WinkController, onTrain: () -> Unit) {
    val c = w.config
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

@Composable
private fun Pen(p: ViewPrefs) {
    val s = p.pen
    Head("Kleur waarmee je begint")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { inkColors.forEach { c -> val on = s.color == c
        Box(Modifier.size(56.dp).clip(CircleShape).clickable(onClickLabel = "Kleur kiezen") { p.changePen(s.copy(color = c)) }.border(if (on) 4.dp else 1.dp, if (on) Ink900 else Ink900.copy(alpha = .25f), CircleShape).padding(9.dp).background(c, CircleShape)) } }
    Tune("Dikte van de pen", s.width, .0012f..0.008f) { p.changePen(s.copy(width = it)) }
    Box(Modifier.fillMaxWidth().height(28.dp), Alignment.CenterStart) { Box(Modifier.fillMaxWidth(.6f).height((s.width * 1000).dp.coerceAtLeast(1.dp)).background(s.color, CircleShape)) }
    SwitchRow("Tekenen met je vinger", "Uit: je vinger bladert en alleen de pen tekent", s.finger) { p.changePen(s.copy(finger = it)) }
    Note("Houd de knop op de S Pen ingedrukt om te gummen.")
}

@Composable
private fun Scan(l: Library, p: ViewPrefs, onScan: () -> Unit, tell: (String) -> Unit) {
    Pill("Blad scannen met de camera", Ink900, Color.White, onClick = onScan)
    SwitchRow("Nieuwe stukken opknappen", "Zet 'Scan verbeteren' vanzelf aan bij alles wat je toevoegt", p.autoClean, p::changeAutoClean)
    val n = l.scores.count { it.clean }
    Head("Alle stukken tegelijk"); Note("'Scan verbeteren' staat nu aan bij $n van de ${l.scores.size} stukken. Je originele pdf's veranderen nooit.")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill("Overal aan", Ink900.copy(alpha = .09f), Ink900) { l.cleanAll(true); tell("Alle stukken worden opgeknapt") }
        Pill("Overal uit", Ink900.copy(alpha = .09f), Ink900) { l.cleanAll(false); tell("Alle stukken zijn weer zoals gescand") }
    }
}

@Composable
private fun Colors(p: ViewPrefs) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    palettes.forEach { c -> val on = palette.id == c.id; val src = remember { MutableInteractionSource() }
        Row(Modifier.fillMaxWidth().springy(src).height(92.dp).clip(RoundedCornerShape(18.dp)).background(c.ink[0]).border(if (on) 5.dp else 0.dp, if (on) c.bars[3] else Color.Transparent, RoundedCornerShape(18.dp)).selectable(on, src, null, role = Role.RadioButton) { p.changePalette(c) }.padding(24.dp, 16.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Column(Modifier.width(120.dp)) { Text(c.name, color = Color.White, style = display(24)); if (on) Text("Gekozen", color = Color.White, style = body(15, 500)) }
            c.bars.forEachIndexed { i, b -> Box(Modifier.weight(1f).fillMaxHeight(1f - i * .13f).background(b, RoundedCornerShape(9.dp))) }
        }
    }
}

@Composable
private fun Screen(p: ViewPrefs) {
    val ctx = LocalContext.current; val d = LocalView.current.display
    SwitchRow("Scherm aan houden", "De tablet valt niet uit zolang de app open is", p.awake, p::changeAwake)
    if (d != null) { val now = d.refreshRate.toInt(); val saving = remember { ctx.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode }
        Head("Beeldsnelheid"); Note("Het scherm loopt nu op $now beelden per seconde." + (if (now < 90) " Kan je tablet meer? Zet dan in de scherminstellingen vloeiende bewegingen aan (bij Samsung: Adaptief)." else "") + if (saving) " Energiebesparing staat aan en houdt de snelheid laag." else "")
        Pill("Scherminstellingen openen", Ink900.copy(alpha = .09f), Ink900) { ctx.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) } }
}

@Composable
private fun Books(l: Library, onImportTree: (Uri) -> Unit, tell: (String) -> Unit) {
    val scope = rememberCoroutineScope(); var busy by remember { mutableStateOf(false) }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(onImportTree) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u -> if (u != null) scope.launch { busy = true; runCatching { l.backup(u) }.onSuccess { tell("Reservekopie gemaakt") }.onFailure { android.util.Log.e("Kopie", "maken", it); tell("De reservekopie is niet gelukt. Is er genoeg ruimte?") }; busy = false } }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) scope.launch { busy = true; runCatching { l.restore(u) }.onSuccess { tell(if (it == 0) "Er ontbrak niets" else "$it stukken teruggezet") }.onFailure { android.util.Log.e("Kopie", "terugzetten", it); tell("Dit bestand is geen reservekopie van Con Moto") }; busy = false } }
    Note("${l.scores.size} stukken, ${l.scores.sumOf { it.pages }} bladzijden en ${l.setlists.size} eigen programma's.")
    Pill("Map toevoegen", Ink900, Color.White) { tree.launch(null) }
    Head("Reservekopie"); Note("Alle stukken, aantekeningen en programma's in een bestand. Bewaar het bijvoorbeeld op Google Drive. Terugzetten vult alleen aan wat ontbreekt.")
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Ink900)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill("Kopie maken", Ink900, Color.White, enabled = !busy) { save.launch("Con Moto ${java.time.LocalDate.now()}.zip") }
        Pill("Terugzetten", Ink900.copy(alpha = .09f), Ink900, enabled = !busy) { load.launch(arrayOf("application/zip", "application/octet-stream")) }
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
