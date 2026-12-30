package nl.joelnieuwkoop.bladmuziek

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.delay
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Ronde knop met ruime tikmaat, in de stijl van het ontwerp. */
@Composable
fun Pill(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier, big: Boolean = false, enabled: Boolean = true, pad: androidx.compose.ui.unit.Dp? = null, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val room = LocalRoom.current
    Button(onClick, modifier.heightIn(min = if (big) room.gap(54, 76) else room.gap(52, 60)).springy(src), enabled, CircleShape, ButtonDefaults.buttonColors(bg, fg), interactionSource = src, contentPadding = PaddingValues(horizontal = pad ?: if (big) room.gap(16, 32) else room.gap(18, 24), vertical = 6.dp)) {
        Text(text, style = if (big) display(room.mix(18, 25)) else body(room.mix(16, 18), 600), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Knoppen naast elkaar, en op een smal scherm onder elkaar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Pills(gap: androidx.compose.ui.unit.Dp = 10.dp, content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** Waar je in een programma bent, voor de knoppen. */
private data class Play(val program: Program, val here: Int, val again: Boolean, val tone: Color)

@Composable
private fun PlayButtons(p: Play, a: Color, onA: Color, b: Color, onB: Color, big: Boolean, play: () -> Unit, other: () -> Unit, edit: () -> Unit) {
    val pad = if (big) null else BAR_PAD
    Pill(if (p.again) "Speel verder" else "Speel", a, onA, big = big, enabled = p.program.scores.isNotEmpty(), pad = pad, onClick = play)
    Pill("Ander programma", b, onB, big = big, pad = pad, onClick = other)
    if (p.program.setlist != null) { if (big) Pill("Aanpassen", b, onB, big = true, onClick = edit)
        else Box(Modifier.size(60.dp).clip(CircleShape).background(b).clickable(onClick = edit), Alignment.Center) { Icon(Icons.Default.Edit, "Aanpassen", tint = onB) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgramScreen(library: Library, programs: List<Program>, current: Program?, last: String?, entrance: Entrance, choose: (String) -> Unit, onOpen: (Program, Int) -> Unit) {
    var choosing by remember { mutableStateOf(false) }; var editing by remember { mutableStateOf(false) }; var naming by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf<Score?>(null) }
    val room = LocalRoom.current; val under = barSpace(); val bar = LocalBar.current
    val bg by animateColorAsState(current?.let { folderColor(it.folder) } ?: Sun, tween(450), label = "map")
    LaunchedEffect(current == null) { if (current == null) bar.parts.remove(Tab.PROGRAM) }
    Surface(Modifier.fillMaxSize(), color = bg, contentColor = Ink900) {
        if (current == null) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(room.gap(16, 40)).padding(bottom = if (room.low) room.menu else 0.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
            Kop("Nog geen programma", room.mix(40, 64), lines = 2)
            Text("Een map met genummerde stukken wordt vanzelf een programma. Je kunt er ook zelf een maken.", Modifier.widthIn(max = 620.dp), style = body(room.mix(18, 22)))
            Pill("Nieuw programma", Ink900, Color.White, big = true) { naming = true }
        } else {
            val here = current.scores.indexOfFirst { it.id == last }.coerceAtLeast(0)
            // Meteen op de goede plek beginnen: dan weet de staaf waar hij naar terug moet krimpen.
            val list = remember(current.id) { LazyListState(if (here > 5) here - 2 else 0) }
            LaunchedEffect(current.id) { delay(1200); entrance.shown = current.id }
            val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
            LaunchedEffect(current.scores, staffInk, Improver.left) { delay(1500); current.scores.forEach { s -> try { Cover.prepare(ctx, library, s) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { android.util.Log.w("Cover", s.id, e) } } }
            val play by rememberUpdatedState(Play(current, here, last != null, bg)); val open by rememberUpdatedState(onOpen)
            InBar(Tab.PROGRAM) { BarPart(side = { Pills { PlayButtons(play, play.tone, Ink900, Ink500, Color.White, false, { open(play.program, play.here) }, { choosing = true }) { editing = true } } }) }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val full = minOf(maxWidth - room.gap(14, 36) * 2, 980.dp)
                LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = room.gap(16, 48), bottom = under + 26.dp), verticalArrangement = Arrangement.spacedBy(room.gap(8, 12)), horizontalAlignment = Alignment.CenterHorizontally) {
                    item {
                        Column(Modifier.width(full).statusBarsPadding().padding(bottom = room.gap(14, 26))) {
                            Text("Programma", style = body(room.mix(16, 20), 600))
                            Kop(current.name, if (current.name.length <= 9) room.mix(60, 116) else if (current.name.length <= 16) room.mix(46, 76) else room.mix(34, 52), lines = 2)
                            val n = current.scores.getOrNull(here)?.let { it.named }
                            Text(if (current.scores.isEmpty()) "Nog geen stukken" else "${if (current.scores.size == 1) "1 stuk" else "${current.scores.size} stukken"}${if (last != null && n != null) ", verder bij ${n.title}" else ""}", Modifier.padding(top = 6.dp, bottom = room.gap(12, 20)), style = body(room.mix(16, 20), 500))
                            if (!room.reach) Pills { PlayButtons(play, Ink900, Color.White, Color.White, Ink900, true, { open(current, here) }, { choosing = true }) { editing = true } }
                        }
                    }
                    itemsIndexed(current.scores, key = { i, s -> "$i-${s.id}" }) { i, s ->
                        // Elke staaf iets korter, zoals bij een xylofoon. Op een smal scherm minder, want de titels hebben de breedte nodig.
                        val part = 1f - room.mix(12, 40) / 100f * i / maxOf(current.scores.size - 1, 11)
                        ProgramBar(library, s, i, i == here, bg, Modifier.width(full * part).dropIn(if (here > 5) (i - here + 3).coerceAtLeast(0) else i, current.id, remember(current.id) { entrance.shown != current.id }).grow("p$i", if (i == here) Color.White else Ink900, if (i == here) Ink900 else Color.White), { menu = s }) { onOpen(current, i) }
                    }
                }
                Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(bg))
            }
        }
    }
    if (choosing) ModalBottomSheet({ choosing = false }, sheetState = rememberModalBottomSheetState(true), containerColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = room.gap(16, 28)).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Kop("Kies een programma", room.mix(28, 34), Modifier.padding(bottom = 8.dp))
            programs.forEach { p -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(folderColor(p.folder)).clickable { choose(p.id); choosing = false }.padding(room.gap(16, 24), 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(p.name, Modifier.weight(1f), style = display(room.mix(20, 26)), maxLines = 2, overflow = TextOverflow.Ellipsis); Text(if (p.scores.size == 1) "1 stuk" else "${p.scores.size} stukken", style = body(room.mix(16, 18), 500))
            } }
            Pill("Nieuw programma", Ink900, Color.White, Modifier.padding(top = 8.dp)) { choosing = false; naming = true }
        }
    }
    if (naming) NameDialog("Nieuw programma", "Maken", { naming = false }) { choose(library.newSetlist(it).id); naming = false; editing = true }
    val l = current?.setlist
    if (editing && l != null) EditProgram(library, l) { editing = false }
    menu?.let { s -> ScoreDialog(library, s) { menu = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProgramBar(library: Library, s: Score, i: Int, lit: Boolean, hole: Color, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    val n = remember(s) { s.named }; val src = remember { MutableInteractionSource() }
    val fg = if (lit) Ink900 else Color.White; val room = LocalRoom.current; val slim = room.slim; val dot = room.gap(10, 16)
    val num = room.grow(room.gap(44, 60)); val after = room.gap(10, 18)
    Column(modifier.springy(src).clip(RoundedCornerShape(14.dp)).background(if (lit) Color.White else Ink900).combinedClickable(src, null, onLongClick = onLong, onClick = onClick).heightIn(min = room.gap(58, 76)).padding(horizontal = room.gap(12, 22), vertical = room.gap(8, 14)), Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(dot).background(hole, CircleShape))
            Text(n.number ?: "${i + 1}", Modifier.width(num + after).padding(end = after), color = fg, style = display(room.mix(20, 27), 800), textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1)
            // Is er weinig breedte, dan staat de partij onder de titel in plaats van ernaast.
            Column(Modifier.weight(1f)) {
                Text(n.title, color = fg, style = display(if (lit) room.mix(22, 30) else room.mix(19, 25)), maxLines = if (lit || slim) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (slim) n.part?.let { Text(it, color = fg, style = body(15, 500), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (!slim) n.part?.let { Text(it, Modifier.padding(start = 12.dp), color = fg, style = body(17, 500), maxLines = 1) }
            Spacer(Modifier.width(after)); Box(Modifier.size(dot).background(hole, CircleShape))
        }
        if (lit) FirstNotes(library, s, Modifier.padding(start = dot + num + after, end = dot + after, top = 8.dp).fillMaxWidth().height(room.gap(54, 74)).notesOf("p$i"))
    }
}

@Composable
private fun EditProgram(library: Library, l: Setlist, close: () -> Unit) {
    var tab by remember { mutableIntStateOf(if (l.scores.isEmpty()) 1 else 0) }; var q by remember { mutableStateOf("") }; var sure by remember { mutableStateOf(false) }
    if (sure) return AlertDialog({ sure = false }, { TextButton({ library.deleteSetlist(l); close() }) { Text("Verwijderen", color = MaterialTheme.colorScheme.error) } }, Modifier.dialogEdge(), properties = FreeWidth, dismissButton = { TextButton({ sure = false }) { Text("Annuleren") } },
        title = { Text("Programma ${l.name} verwijderen?") }, text = { Text("De stukken zelf blijven in je bibliotheek.") })
    fun move(i: Int, d: Int) = library.saveSetlist(l.copy(scores = l.scores.toMutableList().apply { add(i + d, removeAt(i)) }))
    AlertDialog(close, { TextButton(close) { Text("Klaar") } }, Modifier.dialogEdge().widthIn(max = 720.dp), properties = FreeWidth, dismissButton = { TextButton({ sure = true }) { Text("Programma verwijderen", color = MaterialTheme.colorScheme.error) } }, title = { Text(l.name) }, text = {
        Column {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { listOf("Volgorde", if (LocalRoom.current.w < 480.dp) "Stukken" else "Stukken kiezen").forEachIndexed { i, t -> SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(t, maxLines = 1) } } }
            if (tab == 0) LazyColumn(Modifier.height(520.dp).padding(top = 8.dp)) { itemsIndexed(l.scores) { i, id -> library.score(id)?.let { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${s.named.title}", Modifier.weight(1f), maxLines = if (LocalRoom.current.w >= 1000.dp) 1 else 2, overflow = TextOverflow.Ellipsis)
                    IconButton({ move(i, -1) }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, "Omhoog") }
                    IconButton({ move(i, 1) }, enabled = i < l.scores.size - 1) { Icon(Icons.Default.KeyboardArrowDown, "Omlaag") }
                    IconButton({ library.saveSetlist(l.copy(scores = l.scores.filterIndexed { k, _ -> k != i })) }) { Icon(Icons.Default.Close, "Uit programma halen") }
                } } } }
            else {
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), placeholder = { Text("Zoek een stuk") }, singleLine = true)
                val all = library.scores.filter { q.isBlank() || it.title.contains(q.trim(), true) || it.named.title.contains(q.trim(), true) }.sortedBy { it.named.title.lowercase() }
                LazyColumn(Modifier.height(450.dp)) { itemsIndexed(all, key = { _, s -> s.id }) { _, s -> val on = s.id in l.scores
                    Row(Modifier.fillMaxWidth().clickable { library.saveSetlist(l.copy(scores = if (on) l.scores - s.id else l.scores + s.id)) }, verticalAlignment = Alignment.CenterVertically) { Checkbox(on, null, Modifier.padding(12.dp)); Text(s.named.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                } }
            }
        }
    })
}

@Composable
fun NameDialog(title: String, ok: String, close: () -> Unit, done: (String) -> Unit) {
    var t by remember { mutableStateOf("") }
    AlertDialog(close, { TextButton({ done(t.trim()) }, enabled = t.isNotBlank()) { Text(ok) } }, Modifier.dialogEdge(), properties = FreeWidth, dismissButton = { TextButton(close) { Text("Annuleren") } }, title = { Text(title) }, text = { OutlinedTextField(t, { t = it }, singleLine = true, label = { Text("Naam") }) })
}
