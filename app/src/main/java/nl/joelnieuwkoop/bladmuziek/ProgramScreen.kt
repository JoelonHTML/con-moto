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
fun Pill(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier, big: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Button(onClick, modifier.height(if (big) 76.dp else 60.dp).springy(src), enabled, CircleShape, ButtonDefaults.buttonColors(bg, fg), interactionSource = src, contentPadding = PaddingValues(horizontal = if (big) 32.dp else 24.dp)) {
        Text(text, style = if (big) display(25) else body(18, 600), maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgramScreen(library: Library, programs: List<Program>, current: Program?, last: String?, entrance: Entrance, choose: (String) -> Unit, onOpen: (Program, Int) -> Unit) {
    var choosing by remember { mutableStateOf(false) }; var editing by remember { mutableStateOf(false) }; var naming by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf<Score?>(null) }
    val bg by animateColorAsState(current?.let { folderColor(it.folder) } ?: Sun, tween(450), label = "map")
    Surface(Modifier.fillMaxSize(), color = bg, contentColor = Ink900) {
        if (current == null) Column(Modifier.fillMaxSize().safeDrawingPadding().padding(40.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
            Text("Nog geen programma", style = display(64, 800))
            Text("Een map met genummerde stukken wordt vanzelf een programma. Je kunt er ook zelf een maken.", Modifier.widthIn(max = 620.dp), style = body(22))
            Pill("Nieuw programma", Ink900, Color.White, big = true) { naming = true }
        } else {
            val here = current.scores.indexOfFirst { it.id == last }.coerceAtLeast(0)
            // Meteen op de goede plek beginnen: dan weet de staaf waar hij naar terug moet krimpen.
            val list = remember(current.id) { LazyListState(if (here > 5) here - 2 else 0) }
            LaunchedEffect(current.id) { delay(1200); entrance.shown = current.id }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val full = minOf(maxWidth - 72.dp, 980.dp)
                LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 48.dp, bottom = 150.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    item {
                        Column(Modifier.width(full).statusBarsPadding().padding(bottom = 26.dp)) {
                            Text("Programma", style = body(20, 600))
                            Text(current.name, style = display(if (current.name.length <= 9) 116 else if (current.name.length <= 16) 76 else 52, 800), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val n = current.scores.getOrNull(here)?.let { Names.of(it.title) }
                            Text(if (current.scores.isEmpty()) "Nog geen stukken" else "${if (current.scores.size == 1) "1 stuk" else "${current.scores.size} stukken"}${if (last != null && n != null) ", verder bij ${n.title}" else ""}", Modifier.padding(top = 6.dp, bottom = 20.dp), style = body(20, 500))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Pill(if (last != null) "Speel verder" else "Speel", Ink900, Color.White, big = true, enabled = current.scores.isNotEmpty()) { onOpen(current, here) }
                                Pill("Ander programma", Color.White, Ink900, big = true) { choosing = true }
                                if (current.setlist != null) Pill("Aanpassen", Color.White, Ink900, big = true) { editing = true }
                            }
                        }
                    }
                    itemsIndexed(current.scores, key = { i, s -> "$i-${s.id}" }) { i, s ->
                        // Elke staaf iets korter, zoals bij een xylofoon.
                        val part = 1f - .40f * i / maxOf(current.scores.size - 1, 11)
                        ProgramBar(library, s, i, i == here, bg, Modifier.width(full * part).dropIn(if (here > 5) (i - here + 3).coerceAtLeast(0) else i, current.id, remember(current.id) { entrance.shown != current.id }).grow("p$i"), { menu = s }) { onOpen(current, i) }
                    }
                }
                Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(bg))
            }
        }
    }
    if (choosing) ModalBottomSheet({ choosing = false }, sheetState = rememberModalBottomSheetState(true), containerColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 28.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Kies een programma", Modifier.padding(bottom = 8.dp), style = display(34, 800))
            programs.forEach { p -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(folderColor(p.folder)).clickable { choose(p.id); choosing = false }.padding(24.dp, 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, Modifier.weight(1f), style = display(26), maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (p.scores.size == 1) "1 stuk" else "${p.scores.size} stukken", style = body(18, 500))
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
    val n = remember(s.title) { Names.of(s.title) }; val src = remember { MutableInteractionSource() }
    val fg = if (lit) Ink900 else Color.White
    Column(modifier.springy(src).clip(RoundedCornerShape(14.dp)).background(if (lit) Color.White else Ink900).combinedClickable(src, null, onLongClick = onLong, onClick = onClick).heightIn(min = 76.dp).padding(horizontal = 22.dp, vertical = 14.dp), Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(16.dp).background(hole, CircleShape))
            Text(n.number ?: "${i + 1}", Modifier.width(78.dp).padding(end = 18.dp), color = fg, style = display(27, 800), textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1)
            Text(n.title, Modifier.weight(1f), color = fg, style = display(if (lit) 30 else 25), maxLines = if (lit) 2 else 1, overflow = TextOverflow.Ellipsis)
            n.part?.let { Text(it, Modifier.padding(start = 12.dp), color = fg, style = body(17, 500), maxLines = 1) }
            Spacer(Modifier.width(18.dp)); Box(Modifier.size(16.dp).background(hole, CircleShape))
        }
        if (lit) FirstNotes(library, s, Modifier.padding(start = 94.dp, end = 34.dp, top = 8.dp).fillMaxWidth().height(74.dp))
    }
}

@Composable
private fun EditProgram(library: Library, l: Setlist, close: () -> Unit) {
    var tab by remember { mutableIntStateOf(if (l.scores.isEmpty()) 1 else 0) }; var q by remember { mutableStateOf("") }; var sure by remember { mutableStateOf(false) }
    if (sure) return AlertDialog({ sure = false }, { TextButton({ library.deleteSetlist(l); close() }) { Text("Verwijderen", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ sure = false }) { Text("Annuleren") } },
        title = { Text("Programma ${l.name} verwijderen?") }, text = { Text("De stukken zelf blijven in je bibliotheek.") })
    fun move(i: Int, d: Int) = library.saveSetlist(l.copy(scores = l.scores.toMutableList().apply { add(i + d, removeAt(i)) }))
    AlertDialog(close, { TextButton(close) { Text("Klaar") } }, Modifier.widthIn(max = 720.dp), dismissButton = { TextButton({ sure = true }) { Text("Programma verwijderen", color = MaterialTheme.colorScheme.error) } }, title = { Text(l.name) }, text = {
        Column {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { listOf("Volgorde", "Stukken kiezen").forEachIndexed { i, t -> SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(t) } } }
            if (tab == 0) LazyColumn(Modifier.height(520.dp).padding(top = 8.dp)) { itemsIndexed(l.scores) { i, id -> library.score(id)?.let { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${Names.of(s.title).title}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton({ move(i, -1) }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, "Omhoog") }
                    IconButton({ move(i, 1) }, enabled = i < l.scores.size - 1) { Icon(Icons.Default.KeyboardArrowDown, "Omlaag") }
                    IconButton({ library.saveSetlist(l.copy(scores = l.scores.filterIndexed { k, _ -> k != i })) }) { Icon(Icons.Default.Close, "Uit programma halen") }
                } } } }
            else {
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), placeholder = { Text("Zoek een stuk") }, singleLine = true)
                val all = library.scores.filter { q.isBlank() || it.title.contains(q.trim(), true) }.sortedBy { Names.of(it.title).title.lowercase() }
                LazyColumn(Modifier.height(450.dp)) { itemsIndexed(all, key = { _, s -> s.id }) { _, s -> val on = s.id in l.scores
                    Row(Modifier.fillMaxWidth().clickable { library.saveSetlist(l.copy(scores = if (on) l.scores - s.id else l.scores + s.id)) }, verticalAlignment = Alignment.CenterVertically) { Checkbox(on, null, Modifier.padding(12.dp)); Text(Names.of(s.title).title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                } }
            }
        }
    })
}

@Composable
fun NameDialog(title: String, ok: String, close: () -> Unit, done: (String) -> Unit) {
    var t by remember { mutableStateOf("") }
    AlertDialog(close, { TextButton({ done(t.trim()) }, enabled = t.isNotBlank()) { Text(ok) } }, dismissButton = { TextButton(close) { Text("Annuleren") } }, title = { Text(title) }, text = { OutlinedTextField(t, { t = it }, singleLine = true, label = { Text("Naam") }) })
}
