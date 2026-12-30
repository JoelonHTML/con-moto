package nl.joelnieuwkoop.bladmuziek

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import nl.joelnieuwkoop.bladmuziek.gesture.FaceCamera
import nl.joelnieuwkoop.bladmuziek.gesture.WinkController
import nl.joelnieuwkoop.bladmuziek.scan.ScanJob
import nl.joelnieuwkoop.bladmuziek.scan.ScanScreen

private data class Playing(val scores: List<Score>, val index: Int, val list: String?, val program: String?, val atEnd: Boolean = false)
private enum class Screen { HOME, READ, TRAIN }
private enum class Tab(val label: String) { PROGRAM("Programma"), PIECES("Stukken"), SETTINGS("Instellingen") }

class MainActivity : ComponentActivity() {
    private lateinit var library: Library; private lateinit var wink: WinkController; private lateinit var prefs: ViewPrefs; private lateinit var updater: Updater
    private val keys = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    private val incoming = MutableSharedFlow<List<Uri>>(replay = 1)
    private var reading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        Device.init(applicationContext)
        // Voor Android 11 krijgt de app alleen zo te horen hoe hoog het toetsenbord is.
        if (android.os.Build.VERSION.SDK_INT < 30) @Suppress("DEPRECATION") window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        PDFBoxResourceLoader.init(applicationContext)
        library = Library(applicationContext); wink = if (Device.budget.roomy) WinkController(applicationContext) else WinkController(applicationContext, android.util.Size(640, 480)); prefs = ViewPrefs(applicationContext); Device.calm = prefs.calm; updater = Updater(applicationContext)
        if (savedInstanceState == null) receive(intent)
        // Op een rustig scherm duren alle bewegingen nul seconden.
        setContent(if (Device.calm) window.decorView.createLifecycleAwareWindowRecomposer(NoMotion, lifecycle) else null) { StavenTheme { Surface { App() } } }
    }
    override fun onResume() { super.onResume(); askFastest() }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); PdfDoc.trim(level) }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean { PenWatch.see(e); return super.dispatchTouchEvent(e) }
    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean { PenWatch.see(e); return super.dispatchGenericMotionEvent(e) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }
    override fun onDestroy() { wink.stop(); super.onDestroy() }

    private fun receive(i: Intent) {
        val u = when (i.action) {
            Intent.ACTION_VIEW -> listOfNotNull(i.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
            else -> emptyList()
        }
        if (u.isNotEmpty()) incoming.tryEmit(u)
    }

    /** Bluetoothpedalen melden zich als toetsenbord, en de knop van sommige pennen ook. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (prefs.pedals.catch(e) || PenWatch.key(e)) return true
        val d = prefs.pedals.direction(e)
        if (!reading || d == 0) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) keys.tryEmit(d)
        return true
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, ExperimentalSharedTransitionApi::class)
    @Composable
    private fun App() {
        val scope = rememberCoroutineScope()
        var playing by remember { mutableStateOf<Playing?>(null) }
        var tab by remember { mutableStateOf(Tab.PROGRAM) }
        val memo = remember { getSharedPreferences("programma", MODE_PRIVATE) }
        var chosen by remember { mutableStateOf(memo.getString("gekozen", null)) }
        var training by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }; var notice by remember { mutableStateOf<String?>(null) }
        var camera by remember { mutableStateOf(ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> camera = ok; training = ok; if (!ok) notice = "Zonder camera werkt de knipoog niet. Tikken, vegen en een pedaal werken wel. Toestaan kan bij de app-instellingen van de tablet." }
        val train = { if (!FaceCamera.exists(this)) notice = "${FaceCamera.NONE}. Tikken, vegen en een pedaal werken wel." else if (camera) training = true else ask.launch(Manifest.permission.CAMERA) }

        fun report(r: Library.ImportResult) {
            if (prefs.autoClean) r.added.forEach { library.update(it.copy(clean = true)) }
            scope.launch { library.complete(r.added) }
            notice = listOfNotNull(if (r.added.isNotEmpty()) "${r.added.size} toegevoegd" else null, if (r.double > 0) "${r.double} had je al" else null, if (r.failed.isNotEmpty()) "Niet gelukt: ${r.failed.joinToString()}" else null).joinToString(" · ").ifEmpty { null }
        }
        val importTree: (Uri) -> Unit = { u -> scope.launch { busy = true; runCatching { library.importTree(u) }.onSuccess { report(it) }.onFailure { android.util.Log.e("Import", "map", it); notice = "Deze map kon niet worden gelezen. Is de tablet online?" }; busy = false } }
        // Scannen gaat via de documentscanner van Google op de tablet zelf: die vindt de bladranden en zet het blad recht.
        var scanned by remember { mutableStateOf<Uri?>(null) }
        val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> if (r.resultCode == RESULT_OK) com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pdf?.let { scanned = it.uri } }
        var scanning by remember { mutableStateOf(false) }
        fun scan() {
            // Zonder Google op de tablet, of als die scanner niet start, nemen we onze eigen.
            if (prefs.ownScan || !hasGoogle(this)) { scanning = true; return }
            runCatching {
            val o = com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setPageLimit(60)
                .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_PDF).setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
            com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(o).getStartScanIntent(this@MainActivity)
                .addOnSuccessListener { scanner.launch(androidx.activity.result.IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener { android.util.Log.e("Scan", "start", it); scanning = true }
            }.onFailure { android.util.Log.e("Scan", "start", it); scanning = true }
        }
        suspend fun inbox() { if (!busy) { busy = true; try { report(library.importInbox()) } finally { busy = false } } }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { inbox() } }
        LaunchedEffect(Unit) { incoming.collect { u -> incoming.resetReplayCache(); busy = true; val r = library.importUris(u, ""); busy = false; report(r); r.added.singleOrNull()?.let { playing = Playing(listOf(it), 0, null, null) } } }
        LaunchedEffect(Unit) { updater.checkQuietly() }
        LaunchedEffect(notice) { if (notice != null) { delay(6000); notice = null } }

        val rotation = rememberRotation { askFastest() }
        val wantCamera = camera && (training || (playing != null && wink.enabled && wink.model != null))
        DisposableEffect(wantCamera) { if (wantCamera) wink.start(this@MainActivity, rotation); onDispose { wink.stop() } }
        LaunchedEffect(rotation) { wink.rotate(rotation) }

        val p = playing
        // Zolang de app open is gaat het scherm nooit vanzelf uit, ook niet in het menu of tijdens het trainen.
        LaunchedEffect(prefs.awake) { val f = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON; if (prefs.awake) window.addFlags(f) else window.clearFlags(f) }
        scanned?.let { u -> ScanDialog(library.folders, { scanned = null; dropScan() }, { library.heading(u) }) { t, m -> scanned = null; scope.launch { busy = true; val x = library.importScan(u, t, m); dropScan(); busy = false; if (x == null) notice = "De scan kon niet worden opgeslagen" else { playing = Playing(listOf(x), 0, null, null); library.complete(listOf(x)) } } } }
        SideEffect { reading = p != null && !training && !scanning }
        // Tijdens het terugkrimpen is er even geen stuk meer gekozen; het blad moet dan nog wel getekend worden.
        var last by remember { mutableStateOf<Playing?>(null) }; if (p != null && last != p) last = p
        val hot = last?.let { if (it.program != null) "p${it.index}" else "s${it.scores[it.index].id}" }
        val entrance = remember { Entrance() }; val keep = rememberSaveableStateHolder()
        val screen = if (training) Screen.TRAIN else if (p != null) Screen.READ else Screen.HOME
        SharedTransitionLayout { AnimatedContent(screen, Modifier.fillMaxSize().background(Ink900), {
            if (targetState == Screen.TRAIN) (slideInVertically(spring(.85f, 380f)) { it } + fadeIn()) togetherWith fadeOut(tween(250))
            else if (initialState == Screen.TRAIN) fadeIn(tween(200)) togetherWith (slideOutVertically(tween(300)) { it } + fadeOut(tween(300)))
            else fadeIn(tween(260)) togetherWith fadeOut(tween(260))
        }, label = "scherm") { sc -> CompositionLocalProvider(LocalGrow provides Grow(this@SharedTransitionLayout, this)) { when (sc) {
            Screen.TRAIN -> TrainScreen(wink) { training = false }
            Screen.READ -> last?.let { r -> Box(Modifier.fillMaxSize().grow(hot).background(prefs.sheet)) { key(r.scores[r.index].id, r.index) {
                LaunchedEffect(Unit) { r.program?.let { memo.edit().putString("laatste-$it", r.scores[r.index].id).apply() }; library.score(r.scores[r.index].id)?.let { library.update(it.copy(opened = System.currentTimeMillis())) } }
                ReaderScreen(r.scores[r.index], library, prefs, wink, keys, r.list?.let { "$it, stuk ${r.index + 1} van ${r.scores.size}" }, r.atEnd, r.scores.getOrNull(r.index + 1),
                    if (r.index < r.scores.size - 1) ({ playing = r.copy(index = r.index + 1, atEnd = false) }) else null,
                    if (r.index > 0) ({ playing = r.copy(index = r.index - 1, atEnd = true) }) else null, { train() }, { playing = null })
            } } }
            Screen.HOME -> Box(Modifier.fillMaxSize()) {
                val programs = remember(library.scores, library.setlists) { Programs.all(library.scores, library.setlists) }
                val current = programs.firstOrNull { it.id == chosen } ?: programs.firstOrNull()
                val screens = this@AnimatedContent
                AnimatedContent(tab, Modifier.fillMaxSize(), { val d = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(spring(.9f, 420f)) { d * it / 5 } + fadeIn(tween(220))) togetherWith (slideOutHorizontally(tween(220)) { -d * it / 5 } + fadeOut(tween(180))) }, label = "tab") { t -> keep.SaveableStateProvider(t.name) {
                    // De groei-animatie hoort bij het wisselen van scherm, niet van tab.
                    CompositionLocalProvider(LocalGrow provides if (t == tab) Grow(this@SharedTransitionLayout, screens) else null) {
                    if (t == Tab.PIECES) LibraryScreen(library, busy, notice, { u, f -> scope.launch { busy = true; val r = library.importUris(u, f); busy = false; report(r) } },
                        importTree, { scan() }) { playing = Playing(listOf(it), 0, null, null) }
                    else if (t == Tab.SETTINGS) SettingsScreen(library, prefs, wink, updater, { train() }, { scan() }, importTree) { notice = it }
                    else ProgramScreen(library, programs, current, current?.let { memo.getString("laatste-${it.id}", null) }, entrance, { chosen = it; memo.edit().putString("gekozen", it).apply() }) { pr, i -> playing = Playing(pr.scores, i, pr.name, pr.id) }
                    } } }
                Menu(tab, updater.state is Updater.State.Found, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { tab = it }
                if (notice != null && tab != Tab.PIECES) Text(notice!!, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = LocalRoom.current.menu + 16.dp, start = 24.dp, end = 24.dp).background(Color.White, RoundedCornerShape(16.dp)).padding(22.dp, 14.dp), color = Ink900, style = body(18, 500))
            }
        } } } }
        if (scanning) ScanScreen({ scanning = false; dropScan() }) { scanning = false; scanned = it }
        // Thuis staat de melding boven het menu; in de lezer zou je hem anders missen.
        if (notice != null && screen == Screen.READ) Box(Modifier.fillMaxSize().navigationBarsPadding().padding(24.dp, 40.dp), Alignment.BottomCenter) { Text(notice!!, Modifier.background(Color.White, RoundedCornerShape(16.dp)).border(2.dp, Ink900, RoundedCornerShape(16.dp)).padding(22.dp, 14.dp), color = Ink900, style = body(18, 500)) }
    }

    /** De foto's van onze eigen scanner zijn na het opslaan of weggooien niet meer nodig. */
    private fun dropScan() { ScanJob.folder(this).deleteRecursively() }
}

/** De menubalk onderin. Wordt het krap, dan krimpt eerst de tekst, dan gaan de pictogrammen weg, en op het laatst heeft alleen de gekozen tab nog een naam. */
@Composable
private fun Menu(tab: Tab, found: Boolean, modifier: Modifier, choose: (Tab) -> Unit) {
    val room = LocalRoom.current; val names = Tab.entries.map { it.label }
    val wide = names.sumOf { widest(listOf(it), body(19, 600)).value.toDouble() }.dp; val tight = names.sumOf { widest(listOf(it), body(16, 600)).value.toDouble() }.dp
    val free = room.w - 24.dp - 22.dp   // marge naast de balk, en wat de balk zelf nodig heeft
    val step = when { free >= wide + (34 + 44).dp * 3 -> 0; free >= tight + (30 + 28).dp * 3 -> 1; free >= tight + 20.dp * 3 -> 2; else -> 3 }
    val places = remember { mutableStateMapOf<Tab, Rect>() }; val at = places[tab]
    val x by animateFloatAsState(at?.left ?: 0f, spring(.68f, 420f), label = "x"); val wideNow by animateFloatAsState(at?.width ?: 0f, spring(.8f, 420f), label = "breed")
    Row(modifier.padding(bottom = room.menuGap).background(animateColorAsState(if (tab == Tab.PIECES || tab == Tab.SETTINGS) Ink500 else Ink900, label = "menu").value, CircleShape).padding(7.dp)
        .drawBehind { if (at != null) drawRoundRect(Color.White, Offset(x, 0f), Size(wideNow, size.height), CornerRadius(size.height / 2)) }, Arrangement.spacedBy(4.dp)) {
        Tab.entries.forEach { t -> val on = tab == t; val c by animateColorAsState(if (on) Ink900 else Color.White, label = "tekst"); val named = step < 3 || on
            Row(Modifier.onPlaced { places[t] = it.boundsInParent() }.height(room.menuBar).widthIn(min = 60.dp).clip(CircleShape).selectable(on, role = Role.Tab) { choose(t) }.padding(horizontal = if (step == 0) 22.dp else if (step == 2) 10.dp else 14.dp), Arrangement.spacedBy(if (step == 0) 10.dp else 6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                val fresh = found && t == Tab.SETTINGS
                 Box { if (fresh) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-3).dp).size(12.dp).background(Coral, CircleShape))
                     if (step != 2) Icon(when (t) { Tab.PROGRAM -> Icons.Default.FilterList; Tab.PIECES -> Icons.Default.GridView; Tab.SETTINGS -> Icons.Default.Settings }, listOfNotNull(t.label.takeIf { !named }, "Nieuwe versie".takeIf { fresh }).joinToString(", ").ifEmpty { null }, tint = c) else if (fresh) Spacer(Modifier.size(12.dp)) }
                if (named) Text(t.label, color = c, style = body(if (step == 0) 19 else 16, 600), maxLines = 1)
            } }
    }
}
