package nl.joelnieuwkoop.bladmuziek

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
    var menu by remember { mutableStateOf<Score?>(null) }; var adding by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) onImport(it, folder ?: "") }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(onImportTree) }
    val names = remember(library.scores) { library.scores.associate { it.id to Names.of(it.title) } }
    val tops = remember(library.scores) { library.scores.groupingBy { it.folder.substringBefore(" / ") }.eachCount().toList().sortedByDescending { it.second } }
    val subs = remember(library.scores, folder) { folder?.substringBefore(" / ")?.takeIf { it.isNotEmpty() }?.let { t -> library.folders.filter { it.startsWith("$t / ") } } ?: emptyList() }
    val shown = remember(library.scores, folder, query) {
        library.scores.filter { s -> val n = names.getValue(s.id)
            (folder == null || s.folder == folder || (folder!!.isNotEmpty() && s.folder.startsWith("$folder / "))) && query.trim().split(" ").all { q -> s.title.contains(q, true) || s.folder.contains(q, true) || n.title.contains(q, true) || n.sub.contains(q, true) }
        }.sortedWith(compareByDescending<Score> { if (query.isBlank() && folder == null) it.opened else 0L }.thenBy { names.getValue(it.id).title.lowercase() })
    }
    Surface(Modifier.fillMaxSize(), color = Ink900, contentColor = Color.White) {
        LazyVerticalGrid(GridCells.Adaptive(400.dp), Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(36.dp, 44.dp, 36.dp, 150.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.statusBarsPadding(), Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Stukken", Modifier.weight(1f), style = display(92, 800))
                        Box {
                            Pill("Toevoegen", Color.White, Ink900) { adding = true }
                            DropdownMenu(adding, { adding = false }) {
                                DropdownMenuItem({ Text("Blad scannen met de camera") }, { adding = false; onScan() }, leadingIcon = { Icon(Icons.Default.PhotoCamera, null) })
                                DropdownMenuItem({ Text("Hele map, ook van Google Drive") }, { adding = false; pickTree.launch(null) }, leadingIcon = { Icon(Icons.Default.CreateNewFolder, null) })
                                DropdownMenuItem({ Text("Losse pdf's") }, { adding = false; pick.launch(arrayOf("application/pdf")) }, leadingIcon = { Icon(Icons.Default.Add, null) })
                            }
                        }
                    }
                    library.progress?.let { (a, b) -> LinearProgressIndicator({ a / b.coerceAtLeast(1).toFloat() }, Modifier.fillMaxWidth(), color = Sun, trackColor = Ink500); Text("$a van $b binnengehaald", style = body(18)) } ?: if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Sun, trackColor = Ink500) else Unit
                    notice?.let { Text(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Sun).padding(20.dp, 14.dp), color = Ink900, style = body(18, 500)) }
                    TextField(query, { query = it }, Modifier.fillMaxWidth(), textStyle = body(20), placeholder = { Text("Titel, componist of partij", style = body(20)) }, leadingIcon = { Icon(Icons.Default.Search, null, Modifier.padding(start = 10.dp)) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Default.Close, "Wissen") } }, singleLine = true, shape = RoundedCornerShape(18.dp),
                        colors = TextFieldDefaults.colors(focusedContainerColor = Ink700, unfocusedContainerColor = Ink700, focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Sun, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            focusedPlaceholderColor = Color(0xFFC9C3DA), unfocusedPlaceholderColor = Color(0xFFC9C3DA), focusedLeadingIconColor = Color.White, unfocusedLeadingIconColor = Color.White, focusedTrailingIconColor = Color.White, unfocusedTrailingIconColor = Color.White))
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                        val top = folder?.substringBefore(" / ")
                        Chip("Alles ${library.scores.size}", Color.White, folder == null, folder != null) { folder = null }
                        tops.forEach { (f, n) -> Chip("${f.ifEmpty { "Los" }} $n", folderColor(f), top == f, folder != null) { folder = if (top == f) null else f } }
                    }
                    if (subs.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { subs.forEach { f -> Chip(f.substringAfter(" / "), folderColor(f), folder == f, folder in subs) { folder = if (folder == f) f.substringBefore(" / ") else f } } }
                    if (shown.isEmpty()) Text(if (library.scores.isEmpty()) "Nog geen bladmuziek. Tik op Toevoegen en kies je map op Google Drive." else "Niets gevonden.", Modifier.padding(vertical = 40.dp), style = body(22))
                }
            }
            itemsIndexed(shown, key = { _, s -> s.id }, span = { i, _ -> GridItemSpan(if (i % 5 == 0 && maxLineSpan == 2) 2 else 1) }) { i, s -> Tile(library, s, names.getValue(s.id), i % 5 == 0, Modifier.animateItem().grow("s${s.id}"), { menu = s }) { onOpen(s) } }
        }
        Box(Modifier.fillMaxSize()) { Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Ink900)) }
    }
    menu?.let { s -> ScoreDialog(library, s) { menu = null } }
}

@Composable
private fun Chip(t: String, c: Color, on: Boolean, dimOthers: Boolean, click: () -> Unit) = Text(t, Modifier.clip(CircleShape).background(androidx.compose.animation.animateColorAsState(if (!on && dimOthers) Ink700 else c, label = "map").value).clickable(onClick = click).heightIn(min = 52.dp).padding(22.dp, 13.dp),
    color = if (!on && dimOthers) Color.White else Ink900, style = body(18, 600), maxLines = 1)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(library: Library, s: Score, n: Named, big: Boolean, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Column(modifier.springy(src).height(if (big) 206.dp else 190.dp).clip(RoundedCornerShape(20.dp)).background(folderColor(s.folder)).combinedClickable(src, null, onLongClick = onLong, onClick = onClick).padding(22.dp, 16.dp), Arrangement.SpaceBetween) {
        FirstNotes(library, s, Modifier.fillMaxWidth().height(if (big) 84.dp else 68.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(n.title, color = Ink900, style = display(if (big) 33 else 24), maxLines = if (big) 1 else 2, overflow = TextOverflow.Ellipsis)
                Text(n.sub.ifEmpty { if (s.pages == 1) "1 pagina" else "${s.pages} pagina's" }, color = Ink900, style = body(16, 500), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(s.folder.substringAfterLast(" / ").ifEmpty { "Los" }, Modifier.padding(start = 12.dp).widthIn(max = 130.dp), color = Ink900, style = body(16, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ScoreDialog(library: Library, s: Score, close: () -> Unit) {
    var title by remember { mutableStateOf(s.title) }; var folder by remember { mutableStateOf(s.folder) }; var sure by remember { mutableStateOf(false) }
    if (sure) AlertDialog(close, { TextButton({ library.delete(s); close() }) { Text("Verwijderen", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(close) { Text("Annuleren") } },
        title = { Text("${Names.of(s.title).title} verwijderen?") }, text = { Text("Ook je aantekeningen bij dit stuk gaan weg. Dit kan niet ongedaan worden gemaakt.") })
    else AlertDialog(close, { TextButton({ library.update(s.copy(title = title.trim().ifEmpty { s.title }, folder = folder.trim())); close() }) { Text("Opslaan") } },
        dismissButton = { TextButton({ sure = true }) { Text("Verwijderen", color = MaterialTheme.colorScheme.error) } }, title = { Text("Stuk aanpassen") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text("Titel") }, supportingText = { Text("Begin met een nummer voor de plek in het programma") }); OutlinedTextField(folder, { folder = it }, label = { Text("Map") })
        } })
}

/** Na het scannen: hoe heet het, en waar hoort het? */
@Composable
fun ScanDialog(folders: List<String>, close: () -> Unit, save: (String, String) -> Unit) {
    var title by remember { mutableStateOf("") }; var folder by remember { mutableStateOf("") }
    AlertDialog({}, { TextButton({ save(title.trim(), folder.trim()) }, enabled = title.isNotBlank()) { Text("Opslaan") } }, dismissButton = { TextButton(close) { Text("Weggooien") } }, title = { Text("Je scan") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text("Titel") }, singleLine = true); OutlinedTextField(folder, { folder = it }, label = { Text("Map") }, singleLine = true)
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { folders.forEach { f -> SuggestionChip({ folder = f }, { Text(f) }) } }
        } })
}
