package nl.joelnieuwkoop.bladmuziek

import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import android.content.Intent
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.joelnieuwkoop.bladmuziek.gesture.Gesture
import nl.joelnieuwkoop.bladmuziek.gesture.WinkController
import java.io.File
import kotlin.math.abs

/** Alleen de bovenste [y] pixels. */
private class TopPart(val y: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, y.coerceIn(0f, size.height)))
}
val inkColors = listOf(Color(0xFFC62828), Color(0xFF1558B0), Color(0xFF1B7A3D), Color(0xFF141414), Color(0xFFFFC400), Color(0xFFE86A00))
private val stamps = listOf("1", "2", "3", "4", "5", "I", "II", "III", "∧", "∪", "pp", "p", "mp", "mf", "f", "ff", "cresc.", "dim.", "rit.", "a tempo", "♯", "♭", "♮", "’", "V", "!")

@Composable
fun ReaderScreen(
    score: Score, library: Library, prefs: ViewPrefs, wink: WinkController, keys: SharedFlow<Int>,
    position: String?, startAtEnd: Boolean, upNext: Score?, onNextScore: (() -> Unit)?, onPrevScore: (() -> Unit)?, onTrain: () -> Unit, onClose: () -> Unit,
) {
    var doc by remember { mutableStateOf<PdfDoc?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { PdfDoc.open(library.file(score)) }.onSuccess { it.clean = library.score(score.id)?.clean == true; doc = it }.onFailure { failed = true } }
    DisposableEffect(Unit) { onDispose { doc?.close() } }
    BackHandler(onBack = onClose)
    val d = doc
    if (d == null) Box(Modifier.fillMaxSize(), Alignment.Center) {
        if (failed) Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("Dit bestand kan niet worden geopend."); TextButton(onClose) { Text("Terug") } } else CircularProgressIndicator()
    } else Reader(d, score, library, prefs, wink, keys, position, startAtEnd, upNext, onNextScore, onPrevScore, onTrain, onClose)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Reader(
    doc: PdfDoc, score: Score, library: Library, prefs: ViewPrefs, wink: WinkController, keys: SharedFlow<Int>,
    position: String?, startAtEnd: Boolean, upNext: Score?, onNextScore: (() -> Unit)?, onPrevScore: (() -> Unit)?, onTrain: () -> Unit, onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current; val activity = LocalActivity.current
    var dirty by remember { mutableIntStateOf(0) }
    val st = remember { ReaderState(score, doc, library) { dirty++ }.also { if (startAtEnd) it.goTo(doc.count - 1) } }
    var bars by remember { mutableStateOf(false) }
    val accent = folderColor(score.folder); val named = remember { Names.of(score.title) }
    var pen by remember { mutableStateOf(prefs.pen) }
    var sheet by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(score.seconds) }
    var mistake by remember { mutableStateOf<Gesture?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    // Opslaan: kort na de laatste streep, en altijd bij het sluiten of wegklikken.
    fun saveNow() { if (dirty > 0) library.writeInk(score.id, st.ink.toMap()) }
    LaunchedEffect(dirty) { if (dirty > 0) { delay(600); val copy = st.ink.toMap(); withContext(Dispatchers.IO) { library.writeInk(score.id, copy) } } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { saveNow() }
    DisposableEffect(Unit) { onDispose { saveNow() } }

    DisposableEffect(bars) {
        val c = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        c?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { c?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(prefs.sheet)) {
        val land = maxWidth > maxHeight
        val mode = prefs.mode(land)
        val vw = constraints.maxWidth.toFloat()
        val vh = constraints.maxHeight - if (upNext != null) with(androidx.compose.ui.platform.LocalDensity.current) { NEXT_BAR.toPx() } else 0f

        // Via State lezen: camera, pedaal en aanraking houden deze functies langer vast dan een hertekening.
        val modeNow by rememberUpdatedState(mode); val landNow by rememberUpdatedState(land)
        val nextScore by rememberUpdatedState(onNextScore.takeIf { prefs.flow }); val prevScore by rememberUpdatedState(onPrevScore.takeIf { prefs.flow })
        val nextNow = remember { { bars = false; scope.launch { if (!st.next(modeNow, landNow)) nextScore?.invoke() }; Unit } }
        val backNow = remember { { bars = false; scope.launch { if (!st.back(modeNow, landNow)) prevScore?.invoke() }; Unit } }

        DisposableEffect(Unit) {
            wink.onGesture = { g -> if (g == Gesture.NEXT) nextNow() else backNow(); mistake = g }
            onDispose { wink.onGesture = null }
        }
        LaunchedEffect(mistake) { if (mistake != null) { delay(4000); mistake = null } }
        LaunchedEffect(message) { if (message != null) { delay(3000); message = null } }
        LaunchedEffect(Unit) { keys.collect { if (it > 0 != prefs.pedalSwap) nextNow() else backNow() } }

        // Witranden: eerst de pagina's in beeld, dan de buren.
        LaunchedEffect(prefs.crop, st.page) {
            if (prefs.crop) (listOf(0, 1, 2, -1, -2).map { st.page + it }).filter { it in 0 until doc.count && it !in st.crops }.forEach { st.crops[it] = doc.contentBounds(it) }
        }
        fun region(p: Int) = st.region(p, prefs.crop)
        // Liggend: elke pagina in tweeen, geknipt in de witruimte tussen twee notenbalken.
        val cuts = remember(prefs.crop) { mutableStateMapOf<Int, Float>() }
        fun halfRegion(p: Int, bottom: Boolean) = region(p).let { r -> val m = cuts[p] ?: r.centerY(); if (bottom) RectF(r.left, m, r.right, r.bottom) else RectF(r.left, r.top, r.right, m) }
        LaunchedEffect(mode, land, st.page, st.crops.size, prefs.crop) {
            if (mode == ViewMode.HALF && land) for (p in st.page - 1..st.page + 1) if (p in 0 until doc.count && p !in cuts) region(p).let { r -> cuts[p] = doc.quietRow(p, r.centerY() - r.height() * .12f, r.centerY() + r.height() * .12f, r.centerY()) }
        }
        /** Breedte in pixels waarop een uitsnede in een vak past. */
        fun fit(p: Int, r: RectF, bw: Float, bh: Float) = minOf(bw, bh * doc.aspect(p, r))

        // Buurpagina's vast klaarzetten, zodat omslaan direct is.
        LaunchedEffect(st.page, st.half, mode, prefs.crop, st.crops.size, land, st.clean) {
            if (mode == ViewMode.SCROLL) return@LaunchedEffect
            val bw = if (mode == ViewMode.TWO) vw / 2 else vw
            for (o in listOf(1, 2, 3, -1, -2)) {
                val p = st.page + o; if (p !in 0 until doc.count) continue
                if (mode == ViewMode.HALF && land) for (b in listOf(false, true)) halfRegion(p, b).let { doc.render(p, fit(p, it, vw, vh).toInt(), it) }
                else region(p).let { doc.render(p, fit(p, it, bw, vh).toInt(), it) }
            }
        }

        @Composable fun Fitted(p: Int, r: RectF, bw: Float, bh: Float) {
            val d = androidx.compose.ui.platform.LocalDensity.current
            val w = fit(p, r, bw, bh).toInt(); val h = (w / doc.aspect(p, r)).toInt()
            with(d) { PageView(st, p, r, pen, prefs.dark, Modifier.requiredSize(w.toDp(), h.toDp()), prefs.cream) }
        }

        if (mode == ViewMode.SCROLL) {
            LaunchedEffect(Unit) { st.list.scrollToItem(st.page) }
            LaunchedEffect(Unit) { snapshotFlow { st.list.firstVisibleItemIndex }.collect { st.syncFromList() } }
            LaunchedEffect(auto, seconds) {
                if (!auto) return@LaunchedEffect
                val total = (0 until doc.count).sumOf { (vw / doc.aspect(it, region(it))).toDouble() }
                var last = withFrameNanos { it }
                while (st.list.canScrollForward) { val now = withFrameNanos { it }; st.list.scrollBy((total * (now - last) / 1e9 / seconds).toFloat()); last = now }
                auto = false
            }
            LazyColumn(Modifier.fillMaxSize().pointerInput(vw) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = true); if (d.type != PointerType.Touch) return@awaitEachGesture
                    while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                        if (c.isConsumed || (c.position - d.position).getDistance() > viewConfiguration.touchSlop) break
                        if (!c.pressed) { if (c.uptimeMillis - d.uptimeMillis < 400) when { prefs.tap && d.position.x > vw * .68f -> nextNow(); prefs.tap && d.position.x < vw * .32f -> backNow(); else -> bars = !bars }; break } }
                }
            }, st.list, contentPadding = PaddingValues(bottom = if (upNext != null) NEXT_BAR else 0.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(doc.count) { p ->
                    LaunchedEffect(prefs.crop) { if (prefs.crop && p !in st.crops) st.crops[p] = doc.contentBounds(p) }
                    PageView(st, p, region(p), pen, prefs.dark, Modifier.fillMaxWidth().aspectRatio(doc.aspect(p, region(p))), prefs.cream)
                }
            }
        } else Box(Modifier.fillMaxSize().pointerInput(vw, vh) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (down.type != PointerType.Touch || down.isConsumed) return@awaitEachGesture
                var multi = false; var dx = 0f; var dy = 0f; var t = down.uptimeMillis
                while (true) {
                    val e = awaitPointerEvent(); if (e.changes.any { it.isConsumed }) return@awaitEachGesture
                    if (e.changes.count { it.pressed } > 1) multi = true
                    if (multi) {
                        val z = (st.zoom * e.calculateZoom()).coerceIn(1f, 5f); val p = e.calculatePan()
                        st.zoom = z; pan(st, p.x, p.y, vw, vh)
                    } else e.changes.first().positionChange().let { dx += it.x; dy += it.y; if (st.zoom > 1.02f) pan(st, it.x, it.y, vw, vh) }
                    t = e.changes.first().uptimeMillis
                    if (e.changes.none { it.pressed }) break
                }
                if (multi) { if (st.zoom < 1.05f) st.resetZoom(); return@awaitEachGesture }
                val swipe = 56.dp.toPx()
                when {
                    st.zoom <= 1.02f && abs(dx) > swipe && abs(dx) > abs(dy) * 1.3f -> if (dx < 0) nextNow() else backNow()
                    abs(dx) < 14.dp.toPx() && abs(dy) < 14.dp.toPx() && t - down.uptimeMillis < 400 -> when {
                        prefs.tap && down.position.x > vw * .68f -> nextNow()
                        prefs.tap && down.position.x < vw * .32f -> backNow()
                        else -> bars = !bars
                    }
                }
            }
        }.graphicsLayer { scaleX = st.zoom; scaleY = st.zoom; translationX = st.panX; translationY = st.panY }, if (land) Alignment.Center else Alignment.TopCenter) {
            when (mode) {
                ViewMode.TWO -> Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Fitted(st.spread, region(st.spread), vw / 2 - 3, vh)
                    if (st.spread + 1 < doc.count) { Spacer(Modifier.width(3.dp)); Fitted(st.spread + 1, region(st.spread + 1), vw / 2 - 3, vh) }
                }
                ViewMode.HALF -> if (land) halfRegion(st.page, st.half).let { Fitted(st.page, it, vw, vh) } else {
                    Fitted(st.page, region(st.page), vw, vh)
                    // Bovenaan staat al het volgende blad, onderaan speel je het huidige uit. Beide knippen in de witruimte.
                    if (st.half && st.page + 1 < doc.count) {
                        val cur = region(st.page); val nxt = region(st.page + 1)
                        fun height(p: Int, r: RectF) = fit(p, r, vw, vh) / doc.aspect(p, r)
                        val hc = height(st.page, cur); val hn = height(st.page + 1, nxt)
                        val cut by produceState(vh * .48f to vh * .5f, st.page, cur, nxt, vh) {
                            fun onCur(y: Float) = (cur.top + y / hc * cur.height()).coerceIn(cur.top, cur.bottom)
                            val low = (doc.quietRow(st.page, onCur(vh * .38f), onCur(vh * .58f), onCur(vh * .5f)) - cur.top) / cur.height() * hc
                            fun onNxt(y: Float) = (nxt.top + y / hn * nxt.height()).coerceIn(nxt.top, nxt.bottom)
                            val up = if (hn <= low) low else ((doc.quietRow(st.page + 1, onNxt(low - vh * .13f), onNxt(low), onNxt(low)) - nxt.top) / nxt.height() * hn).coerceAtMost(low)
                            value = up to low
                        }
                        val paper = prefs.sheet
                        Box(Modifier.fillMaxSize().clip(TopPart(cut.second)).background(paper))
                        Box(Modifier.fillMaxSize().clip(TopPart(cut.first)).background(paper), Alignment.TopCenter) { Fitted(st.page + 1, nxt, vw, vh) }
                        Box(Modifier.fillMaxWidth().offset { androidx.compose.ui.unit.IntOffset(0, (cut.second - 5.dp.toPx()).toInt()) }.height(5.dp).background(accent))
                    }
                }
                else -> Fitted(st.page, region(st.page), vw, vh)
            }
        }

        // ---- balken ----
        AnimatedVisibility(bars, Modifier.align(Alignment.TopCenter), slideInVertically(spring(.8f, 700f)) { -it } + fadeIn(), slideOutVertically { -it } + fadeOut()) {
            Surface(Modifier.fillMaxWidth(), color = accent, contentColor = Ink900) {
                Row(Modifier.fillMaxWidth().padding(10.dp, 10.dp, 16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClose, Modifier.size(56.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Terug") }
                    Column(Modifier.weight(1f)) {
                        Text(listOfNotNull(named.number, named.title).joinToString("  "), style = display(26, 800), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(position, named.part, "pagina ${st.page + 1} van ${doc.count}").joinToString(", "), style = body(16, 500), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (mode == ViewMode.SCROLL) Pill(if (auto) "Pauze" else "Meescrollen", Color.White, Ink900) { auto = !auto }
                    IconButton({
                        scope.launch {
                            runCatching {
                                val dir = File(ctx.cacheDir, "export").apply { mkdirs() }
                                val f = File(dir, score.title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(80) + " (aantekeningen).pdf"); val copy = st.ink.toMap()
                                withContext(Dispatchers.IO) { f.outputStream().use { PdfExport.export(library.file(score), copy, it) } }
                                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Kopie met aantekeningen"))
                            }.onFailure { android.util.Log.e("Export", "mislukt", it); message = "Exporteren is niet gelukt" }
                        }
                    }) { Icon(Icons.Default.Share, "Kopie met aantekeningen delen") }
                    Pill("Weergave", Ink900, Color.White) { sheet = true }
                }
            }
        }
        AnimatedVisibility(bars, Modifier.align(Alignment.BottomCenter), slideInVertically(spring(.72f, 500f)) { it } + fadeIn(), slideOutVertically { it } + fadeOut()) { PenBar(pen, { pen = it; prefs.changePen(it) }, st, accent) { bars = false } }

        // ---- hierna en bladwijzer ----
        val atEnd = when (mode) { ViewMode.TWO -> st.spread + 2 >= doc.count; ViewMode.SCROLL -> !st.list.canScrollForward; ViewMode.HALF -> st.page == doc.count - 1 && (!land || st.half); else -> st.page == doc.count - 1 }
        if (upNext != null) AnimatedVisibility(atEnd && !bars && st.zoom <= 1.02f, Modifier.align(Alignment.BottomCenter), slideInVertically(spring(.75f, 400f)) { it }, slideOutVertically { it }) { UpNext(upNext, Modifier) { onNextScore?.invoke() } }
        if (doc.count in 2..40 && !bars) Column(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp), Arrangement.spacedBy(4.dp)) {
            val on = if (mode == ViewMode.TWO) st.spread..st.spread + 1 else st.page..st.page
            repeat(doc.count) { Box(Modifier.weight(1f).fillMaxWidth().background(androidx.compose.animation.animateColorAsState(if (it in on) accent else Color(0x33807A90), label = "blad").value, CircleShape)) }
        }

        // ---- knipoog ----
        if (wink.enabled && wink.model != null) WinkDot(wink, accent, Modifier.align(Alignment.TopEnd).padding(top = if (bars) 92.dp else 14.dp, end = 16.dp))
        mistake?.let { g ->
            ElevatedAssistChip(onClick = {
                mistake = null
                if (g == Gesture.NEXT) backNow() else nextNow()
                scope.launch { wink.learnFromMistake(); message = "Onthouden: dit was geen knipoog" }
            }, label = { Text("Dat was geen knipoog", Modifier.padding(8.dp)) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Undo, null) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = if (bars) 210.dp else 100.dp))
        }
        message?.let { Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 100.dp), RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.inverseSurface) { Text(it, Modifier.padding(16.dp, 10.dp)) } }

        if (sheet) ModalBottomSheet({ sheet = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 28.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (land) "Weergave liggend" else "Weergave staand", style = MaterialTheme.typography.titleLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ViewMode.entries.forEachIndexed { i, m -> SegmentedButton(mode == m, { auto = false; prefs.setMode(land, m); st.goTo(st.page) }, SegmentedButtonDefaults.itemShape(i, ViewMode.entries.size)) { Text(m.label) } }
                }
                if (mode == ViewMode.SCROLL) Column {
                    Text("Meescrollen: het hele stuk duurt ${seconds / 60}:${"%02d".format(seconds % 60)}")
                    Slider(seconds.toFloat(), { seconds = (it / 5).toInt() * 5 }, valueRange = 30f..1200f, onValueChangeFinished = { library.score(score.id)?.let { library.update(it.copy(seconds = seconds)) } })
                }
                SwitchRow("Witranden wegsnijden", "De noten worden groter", prefs.crop, prefs::changeCrop)
                SwitchRow("Scan verbeteren", "Alleen voor dit stuk: noten zwart, papier wit, vage lijnen en vlekken opgeknapt", st.clean) { on -> st.changeClean(on); library.score(score.id)?.let { library.update(it.copy(clean = on)) } }
                SwitchRow("Crème papier", "Warmer en rustiger dan wit", prefs.cream, prefs::changeCream)
                SwitchRow("Donkere stand", "Lichte noten op zwart, voor een donkere kerk of zaal", prefs.dark, prefs::changeDark)
                SwitchRow("Omslaan met knipoog", if (wink.model == null) "Nog niet getraind" else "Rechts is volgende, links is terug", wink.enabled && wink.model != null) { if (wink.model == null) { sheet = false; onTrain() } else wink.changeEnabled(it) }
                OutlinedButton({ sheet = false; onTrain() }) { Text(if (wink.model == null) "Knipoog trainen" else "Knipoog opnieuw trainen of bijstellen") }
            }
        }
    }
}

private fun pan(st: ReaderState, x: Float, y: Float, w: Float, h: Float) {
    val mx = w * (st.zoom - 1) / 2; val my = h * (st.zoom - 1) / 2
    st.panX = (st.panX + x).coerceIn(-mx, mx); st.panY = (st.panY + y).coerceIn(-my, my)
}

@Composable
fun SwitchRow(title: String, sub: String, on: Boolean, change: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { change(!on) }, verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(title); Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Switch(on, change)
}

private val NEXT_BAR = 72.dp

@Composable
private fun UpNext(s: Score, modifier: Modifier, onClick: () -> Unit) {
    val n = remember(s.id) { Names.of(s.title) }
    Row(modifier.fillMaxWidth().height(NEXT_BAR).background(folderColor(s.folder)).clickable(onClick = onClick).padding(horizontal = 30.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
        Text("Hierna", color = Ink900, style = body(18, 600)); n.number?.let { Text(it, color = Ink900, style = display(28, 800)) }
        Text(n.title, Modifier.weight(1f), color = Ink900, style = display(28), maxLines = 1, overflow = TextOverflow.Ellipsis); n.part?.let { Text(it, color = Ink900, style = body(18, 500)) }
    }
}

/** Grijs stipje: geen gezicht. Donker: ik zie je. Bij een knipoog groeit de ring vol terwijl je vasthoudt. */
@Composable
fun WinkDot(wink: WinkController, accent: Color, modifier: Modifier = Modifier) {
    val open by androidx.compose.animation.core.animateFloatAsState(if (wink.progress > 0) 1f else 0f, label = "ring")
    Canvas(modifier.size(62.dp)) {
        val at = androidx.compose.ui.geometry.Offset(size.width - 8.dp.toPx() - open * (size.width / 2 - 8.dp.toPx()), 8.dp.toPx() + open * (size.height / 2 - 8.dp.toPx()))
        if (open > 0) {
            drawCircle(Color.White, size.width / 2 * open, at)
            val e = 5.dp.toPx(); val d = (size.width - e) * open; val o = androidx.compose.ui.geometry.Offset(at.x - d / 2, at.y - d / 2)
            drawArc(Color(0xFFE6E3EC), 0f, 360f, false, o, Size(d, d), style = DrawStroke(e)); drawArc(accent, -90f, 360 * wink.progress, false, o, Size(d, d), style = DrawStroke(e))
        }
        drawCircle(if (wink.face) Ink900 else Color(0xFFA9A4B5), (5 + 6 * open).dp.toPx(), at)
    }
}

@Composable
private fun PenBar(pen: PenSettings, set: (PenSettings) -> Unit, st: ReaderState, accent: Color, onDone: () -> Unit) = Box(Modifier.fillMaxWidth().padding(20.dp), Alignment.Center) {
    Column(Modifier.widthIn(max = 1000.dp).clip(RoundedCornerShape(30.dp)).background(Ink900).padding(14.dp), Arrangement.spacedBy(12.dp)) {
        if (pen.tool == Tool.STAMP) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            stamps.forEach { s -> val on = pen.stamp == s
                Box(Modifier.height(58.dp).widthIn(min = 58.dp).clip(RoundedCornerShape(16.dp)).background(if (on) Color.White else Ink700).clickable { set(pen.copy(stamp = s)) }.padding(horizontal = 14.dp), Alignment.Center) {
                    Text(s, color = if (on) Ink900 else Color.White, fontSize = androidx.compose.ui.unit.TextUnit(23f, androidx.compose.ui.unit.TextUnitType.Sp), fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Bold)
                } }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            inkColors.forEach { c -> val on = pen.color == c && pen.tool != Tool.ERASER
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Kleur kiezen") { set(pen.copy(color = c, tool = if (pen.tool == Tool.ERASER) Tool.PEN else pen.tool)) }.border(if (on) 4.dp else 2.dp, if (on) Color.White else Ink500, CircleShape).padding(if (on) 8.dp else 6.dp).background(c, CircleShape))
            }
            Text(if (pen.tool == Tool.STAMP) "Grootte" else "Dikte", Modifier.padding(start = 10.dp), color = Color.White, style = body(16, 600))
            val sc = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Ink500)
            if (pen.tool == Tool.STAMP) Slider(pen.stampSize, { set(pen.copy(stampSize = it)) }, Modifier.weight(1f), valueRange = 0.016f..0.07f, colors = sc)
            else Slider(pen.width, { set(pen.copy(width = it)) }, Modifier.weight(1f), valueRange = 0.0012f..0.008f, colors = sc)
            BarButton("Vinger", Icons.Default.TouchApp, pen.finger) { set(pen.copy(finger = !pen.finger)) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            BarButton("Pen", Icons.Default.Edit, pen.tool == Tool.PEN) { set(pen.copy(tool = Tool.PEN)) }
            BarButton("Marker", Icons.Default.BorderColor, pen.tool == Tool.MARKER) { set(pen.copy(tool = Tool.MARKER)) }
            BarButton("Gum", Icons.Default.CleaningServices, pen.tool == Tool.ERASER) { set(pen.copy(tool = Tool.ERASER)) }
            BarButton("Tekens", Icons.Default.MusicNote, pen.tool == Tool.STAMP) { set(pen.copy(tool = Tool.STAMP)) }
            Spacer(Modifier.weight(1f))
            BarButton("Terug", Icons.AutoMirrored.Filled.Undo, false, st.canUndo, st::undo)
            BarButton("Opnieuw", Icons.AutoMirrored.Filled.Redo, false, st.canRedo, st::redo)
            Pill("Klaar", accent, Ink900, Modifier.padding(start = 8.dp), big = true, onClick = onDone)
        }
    }
}

@Composable
private fun BarButton(t: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, enabled: Boolean = true, click: () -> Unit) =
    Column(Modifier.size(82.dp, 74.dp).clip(RoundedCornerShape(18.dp)).background(if (on) Color.White else Color.Transparent).clickable(enabled, onClick = click), Arrangement.Center, Alignment.CenterHorizontally) {
        val c = (if (on) Ink900 else Color.White).copy(alpha = if (enabled) 1f else .4f)
        Icon(icon, null, Modifier.size(26.dp), c); Text(t, color = c, style = body(14, 600), maxLines = 1)
    }
