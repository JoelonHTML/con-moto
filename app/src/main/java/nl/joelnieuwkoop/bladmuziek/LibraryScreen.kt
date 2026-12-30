package nl.joelnieuwkoop.bladmuziek

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(library: Library, busy: Boolean, notice: String?, onImport: (List<android.net.Uri>, String) -> Unit, onImportTree: (android.net.Uri) -> Unit, onScan: () -> Unit, onOpen: (Score) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }; var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<Score?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) onImport(it, folder ?: "") }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(onImportTree) }
    val names = remember(library.scores) { library.scores.associate { it.id to it.named } }
    LaunchedEffect(library.scores) { if (library.scores.isNotEmpty()) folder = standing(folder, library.scores.map { it.folder }) }
    val tops by rememberUpdatedState(remember(library.scores) { library.scores.groupingBy { it.folder.substringBefore(" / ") }.eachCount().toList().sortedByDescending { it.second } })
    val subs by rememberUpdatedState(remember(library.scores, folder) { folder?.substringBefore(" / ")?.takeIf { it.isNotEmpty() }?.let { t -> library.folders.filter { it.startsWith("$t / ") } } ?: emptyList() })
    val shown = remember(library.scores, folder, query) {
        library.scores.filter { s -> val n = names.getValue(s.id)
            (folder == null || s.folder == folder || (folder!!.isNotEmpty() && s.folder.startsWith("$folder / "))) && query.trim().split(" ").all { q -> s.title.contains(q, true) || s.folder.contains(q, true) || n.title.contains(q, true) || n.sub.contains(q, true) }
        }.sortedWith(compareByDescending<Score> { if (query.isBlank() && folder == null) it.opened else 0L }.thenBy { names.getValue(it.id).title.lowercase() })
    }
    val room = LocalRoom.current; val side = room.gap(14, 36)
    // Vanaf ongeveer 700 dp passen er twee naast elkaar, op een grote tablet liggend drie.
    val tile = if (room.w >= 1000.dp) 400.dp else 320.dp
    val scan by rememberUpdatedState(onScan)
    val add: @Composable () -> Unit = { AddButton(listOf(
        AddWay(Icons.Default.PhotoCamera, "Scannen", "Papier, met de camera") { scan() },
        AddWay(Icons.Default.CreateNewFolder, "Hele map", "Ook van Google Drive") { pickTree.open(ctx, null) },
        AddWay(Icons.Default.PictureAsPdf, "Losse pdf's", "Een of meer tegelijk") { pick.open(ctx, arrayOf("application/pdf")) })) }
    val search: @Composable (Modifier) -> Unit = { m -> val room = LocalRoom.current
        TextField(query, { query = it }, m, textStyle = body(room.mix(17, 20)), placeholder = { Text(if (room.reach) FIND else "Titel, componist of partij", style = body(room.mix(17, 20)), maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingIcon = { Icon(Icons.Default.Search, null, Modifier.padding(start = 10.dp)) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Default.Close, "Wissen") } }, singleLine = true, shape = if (room.reach) CircleShape else RoundedCornerShape(18.dp),
            colors = TextFieldDefaults.colors(focusedContainerColor = Ink700, unfocusedContainerColor = Ink700, focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Sun, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedPlaceholderColor = Color(0xFFC9C3DA), unfocusedPlaceholderColor = Color(0xFFC9C3DA), focusedLeadingIconColor = Color.White, unfocusedLeadingIconColor = Color.White, focusedTrailingIconColor = Color.White, unfocusedTrailingIconColor = Color.White))
    }
    // Onderin zijn de mappen één wit geheel met de knop Stukken eronder, als een map die openstaat.
    val maps: @Composable () -> Unit = { val room = LocalRoom.current; val tray = room.reach; val pad = if (tray) 7.dp else 0.dp
        Column(if (tray) Modifier.fillMaxWidth().clip(RoundedCornerShape(room.menuBar / 2)).background(Color.White) else Modifier, Arrangement.spacedBy(if (tray) 0.dp else 8.dp)) {
            val top = folder?.substringBefore(" / "); val dim = !tray && folder != null
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(pad), Arrangement.spacedBy(8.dp)) {
                Chip("Alles ${library.scores.size}", if (tray) Ink900.copy(alpha = .09f) else Color.White, folder == null, dim, tray, null) { folder = null }
                tops.forEach { (f, n) -> Chip("${f.ifEmpty { "Los" }} $n", folderColor(f), top == f, dim, tray, f.ifEmpty { null }) { folder = if (top == f) null else f } }
            }
            if (subs.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(pad), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(Icons.Default.SubdirectoryArrowRight, null, Modifier.padding(start = 14.dp).size(24.dp), if (tray) Ink900 else Color.White)
                subs.forEach { f -> Chip(f.substringAfter(" / "), folderColor(f), folder == f, !tray && folder in subs, tray, f) { folder = if (folder == f) f.substringBefore(" / ") else f } } }
        }
    }
    val under = barSpace()
    InBar(Tab.PIECES) { BarPart(maps, { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { search(Modifier.weight(1f)); add() } }) }
    Surface(Modifier.fillMaxSize(), color = Ink900, contentColor = Color.White) {
        LazyVerticalGrid(GridCells.Adaptive(tile), Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(side, room.gap(16, 44), side, under + 26.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.statusBarsPadding(), Arrangement.spacedBy(room.gap(12, 16))) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Kop("Stukken", room.mix(46, 92), Modifier.weight(1f).padding(end = 12.dp))
                        if (!room.reach) add()
                    }
                    library.progress?.let { (a, b) -> LinearProgressIndicator({ a / b.coerceAtLeast(1).toFloat() }, Modifier.fillMaxWidth(), color = Sun, trackColor = Ink500); Text("$a van $b binnengehaald", style = body(18)) } ?: if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Sun, trackColor = Ink500) else Unit
                    notice?.let { Text(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Sun).padding(20.dp, 14.dp), color = Ink900, style = body(18, 500)) }
                    if (!room.reach) { search(Modifier.fillMaxWidth()); maps() }
                    if (shown.isEmpty()) Text(if (library.scores.isEmpty()) "Nog geen bladmuziek. Tik op het plusje en kies je map op Google Drive." else "Niets gevonden.", Modifier.padding(vertical = room.gap(20, 40)), style = body(room.mix(18, 22)))
                }
            }
            itemsIndexed(shown, key = { _, s -> s.id }, span = { i, _ -> GridItemSpan(if (i % 5 == 0 && maxLineSpan == 2) 2 else 1) }) { i, s -> Tile(library, s, names.getValue(s.id), i % 5 == 0, Modifier.animateItem().grow("s${s.id}", folderColor(s.folder), Ink900), { menu = s }) { onOpen(s) } }
        }
        Box(Modifier.fillMaxSize()) { Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Ink900)) }
    }
    menu?.let { s -> ScoreDialog(library, s) { menu = null } }
}

/** Een map om uit te kiezen, met een mapje ervoor als [map] er echt een is. [tray]: op de witte strook in de balk, waar de gekozen map donker is. */
@Composable
private fun Chip(t: String, c: Color, on: Boolean, dimOthers: Boolean, tray: Boolean, map: String?, click: () -> Unit) {
    val back by androidx.compose.animation.animateColorAsState(if (on && tray) Ink900 else if (!on && dimOthers) Ink700 else c, label = "map"); val ink = if (if (tray) on else !on && dimOthers) Color.White else Ink900
    Row(Modifier.clip(CircleShape).background(back).selectable(on, role = Role.Tab, onClick = click).heightIn(min = 52.dp).padding(if (map == null) 22.dp else 16.dp, 0.dp, 20.dp, 0.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (map != null) Icon(if (on) Icons.Default.FolderOpen else Icons.Default.Folder, null, Modifier.size(24.dp), ink)
        Text(t, color = ink, style = body(18, 600), maxLines = 1) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(library: Library, s: Score, n: Named, big: Boolean, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }; val room = LocalRoom.current; val notes = if (big) room.gap(60, 84) else room.gap(52, 68)
    Column(modifier.springy(src).height(notes + room.grow(90.dp) + 32.dp).clip(RoundedCornerShape(20.dp)).background(folderColor(s.folder)).combinedClickable(src, null, onLongClick = onLong, onClick = onClick).padding(room.gap(16, 22), 16.dp), Arrangement.SpaceBetween) {
        FirstNotes(library, s, Modifier.fillMaxWidth().height(notes).notesOf("s${s.id}"))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(n.title, color = Ink900, style = display(if (big) room.mix(27, 33) else room.mix(21, 24)), maxLines = if (big && !room.slim) 1 else 2, overflow = TextOverflow.Ellipsis)
                Text(n.sub.ifEmpty { if (s.pages == 1) "1 pagina" else "${s.pages} pagina's" }, color = Ink900, style = body(16, 500), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(s.folder.substringAfterLast(" / ").ifEmpty { "Los" }, Modifier.padding(start = 12.dp).widthIn(max = 130.dp), color = Ink900, style = body(16, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ScoreDialog(library: Library, s: Score, close: () -> Unit) {
    val now = remember { s.named }; var title by remember { mutableStateOf(Names.full(now)) }; var by by remember { mutableStateOf(now.by.orEmpty()) }; var part by remember { mutableStateOf(now.part.orEmpty()) }
    // Wat er op het blad staat komt eronder als knop: overnemen doe je zelf.
    var found by remember { mutableStateOf<Heading?>(null) }; LaunchedEffect(Unit) { found = library.heading(s) }
    var folder by remember { mutableStateOf(s.folder) }; var sure by remember { mutableStateOf(false) }
    if (sure) AlertDialog(close, { TextButton({ library.delete(s); close() }) { Text("Verwijderen", color = MaterialTheme.colorScheme.error) } }, Modifier.dialogEdge(), properties = FreeWidth, dismissButton = { TextButton(close) { Text("Annuleren") } },
        title = { Text("${s.named.title} verwijderen?") }, text = { Text("Ook je aantekeningen bij dit stuk gaan weg. Dit kan niet ongedaan worden gemaakt.") })
    else AlertDialog(close, { TextButton({ library.update(Names.edit(library.score(s.id) ?: s, title, by, part, folder)); close() }) { Text("Opslaan") } }, Modifier.dialogEdge(), properties = FreeWidth,
        dismissButton = { TextButton({ sure = true }) { Text("Verwijderen", color = MaterialTheme.colorScheme.error) } }, title = { Text("Stuk aanpassen") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text("Titel") }, supportingText = { Text("Begin met een nummer voor de plek in het programma") })
            OnSheet(found?.title, Names.rest(title)) { title = listOfNotNull(Names.of(title).number, it).joinToString(" ") }
            OutlinedTextField(by, { by = it }, label = { Text("Componist") }); OnSheet(found?.by, by) { by = it }
            OutlinedTextField(part, { part = it }, label = { Text("Partij") }); OnSheet(found?.part, part) { part = it }
            OutlinedTextField(folder, { folder = it }, label = { Text("Map") })
            Text("Bestand: ${s.title}", style = body(14), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } })
}

@Composable
private fun OnSheet(found: String?, now: String, take: (String) -> Unit) { if (found != null && !found.equals(now.trim(), true)) SuggestionChip({ take(found) }, { Text("Op het blad: $found", maxLines = 2, overflow = TextOverflow.Ellipsis) }) }

/** Een voorstel per regel: welke naam, van welk stuk, en of je hem wilt. */
class Proposal(val score: Score, val what: String, val value: String, on: Boolean, private val put: (Score) -> Score) { var on by mutableStateOf(on); fun apply(s: Score) = put(s)
    companion object {
        fun of(s: Score, h: Heading): List<Proposal> { val now = s.named; val more = h.adds(now); return listOfNotNull(more.title?.let { t -> Proposal(s, "Titel", t, more.sure(now)) { it.copy(name = t) } },
            more.by?.let { b -> Proposal(s, "Componist", b, true) { it.copy(by = b) } }, more.part?.let { p -> Proposal(s, "Partij", p, true) { it.copy(part = p) } }) }
    }
}

/** Alles wat er op de bladen gevonden is, om na te kijken voordat er iets verandert. */
@Composable
fun ProposalDialog(all: List<Proposal>, close: () -> Unit, apply: (List<Proposal>) -> Unit) {
    val groups = remember(all) { all.groupBy { it.score.id }.values.toList() }; val n = all.count { it.on }
    AlertDialog(close, { TextButton({ apply(all.filter { it.on }) }, enabled = n > 0) { Text("Overnemen ($n)") } }, Modifier.dialogEdge(), properties = FreeWidth, dismissButton = { TextButton(close) { Text("Annuleren") } }, title = { Text("Gevonden op het blad") },
        text = { LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text("Haal weg wat niet klopt. Een andere titel staat standaard uit.", style = body(16)) }
            items(groups.size) { i -> Column { Text(groups[i][0].score.named.title, style = display(19), maxLines = 1, overflow = TextOverflow.Ellipsis)
                groups[i].forEach { p -> Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(p.on, role = Role.Checkbox) { p.on = it }, verticalAlignment = Alignment.CenterVertically) { Checkbox(p.on, null); Spacer(Modifier.width(12.dp)); Text("${p.what}: ${p.value}", style = body(17)) } } } }
        } })
}

/** Na het scannen: hoe heet het, en waar hoort het? */
@Composable
fun ScanDialog(folders: List<String>, close: () -> Unit, read: suspend () -> Heading? = { null }, save: (String, String) -> Unit) {
    var title by remember { mutableStateOf("") }; LaunchedEffect(Unit) { val t = read()?.title; if (t != null && title.isEmpty()) title = t }; var folder by remember { mutableStateOf("") }
    AlertDialog({}, { TextButton({ save(title.trim(), folder.trim()) }, enabled = title.isNotBlank()) { Text("Opslaan") } }, Modifier.dialogEdge(), properties = FreeWidth, dismissButton = { TextButton(close) { Text("Weggooien") } }, title = { Text("Je scan") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text("Titel") }, singleLine = true); OutlinedTextField(folder, { folder = it }, label = { Text("Map") }, singleLine = true)
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { folders.forEach { f -> SuggestionChip({ folder = f }, { Text(f) }) } }
        } })
}

/** De gekozen map, of die erboven, of alles: een map verdwijnt zodra het laatste stuk eruit is. */
fun standing(folder: String?, folders: List<String>): String? = when {
    folder == null || folders.any { it == folder || folder.isNotEmpty() && it.startsWith("$folder / ") } -> folder
    " / " in folder -> standing(folder.substringBeforeLast(" / "), folders)
    else -> null
}
