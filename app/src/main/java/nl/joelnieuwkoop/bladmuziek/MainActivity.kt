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
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import nl.joelnieuwkoop.bladmuziek.gesture.WinkController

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
        PDFBoxResourceLoader.init(applicationContext)
        library = Library(applicationContext); wink = WinkController(applicationContext); prefs = ViewPrefs(applicationContext); updater = Updater(applicationContext)
        if (savedInstanceState == null) receive(intent)
        setContent { StavenTheme { Surface { App() } } }
    }
    /** Vraag de hoogste beeldsnelheid die het scherm bij deze resolutie kan; bij terugkeer opnieuw, want de instelling kan veranderd zijn. */
    override fun onResume() {
        super.onResume()
        display?.let { d -> val now = d.mode; d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate }
            ?.let { m -> window.attributes = window.attributes.apply { preferredDisplayModeId = m.modeId; preferredRefreshRate = m.refreshRate } } }
    }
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

    /** Bluetoothpedalen melden zich als toetsenbord. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val d = when (e.keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER -> 1
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> -1
            else -> 0
        }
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
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> camera = ok; training = ok; if (!ok) notice = "Zonder camera werkt de knipoog niet. Tikken, vegen en een pedaal werken wel." }
        val train = { if (camera) training = true else ask.launch(Manifest.permission.CAMERA) }

        fun report(r: Library.ImportResult) {
            if (prefs.autoClean) r.added.forEach { library.update(it.copy(clean = true)) }
            notice = listOfNotNull(if (r.added.isNotEmpty()) "${r.added.size} toegevoegd" else null, if (r.double > 0) "${r.double} had je al" else null, if (r.failed.isNotEmpty()) "Niet gelukt: ${r.failed.joinToString()}" else null).joinToString(" · ").ifEmpty { null }
        }
        val importTree: (Uri) -> Unit = { u -> scope.launch { busy = true; runCatching { library.importTree(u) }.onSuccess { report(it) }.onFailure { android.util.Log.e("Import", "map", it); notice = "Deze map kon niet worden gelezen. Is de tablet online?" }; busy = false } }
        // Scannen gaat via de documentscanner van Google op de tablet zelf: die vindt de bladranden en zet het blad recht.
        var scanned by remember { mutableStateOf<Uri?>(null) }
        val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> if (r.resultCode == RESULT_OK) com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pdf?.let { scanned = it.uri } }
        fun scan() {
            val o = com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setPageLimit(60)
                .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_PDF).setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
            com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(o).getStartScanIntent(this@MainActivity)
                .addOnSuccessListener { scanner.launch(androidx.activity.result.IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener { android.util.Log.e("Scan", "start", it); notice = "De scanner kon niet starten. De eerste keer moet de tablet online zijn." }
        }
        suspend fun inbox() { if (!busy) { busy = true; try { report(library.importInbox()) } finally { busy = false } } }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { inbox() } }
        LaunchedEffect(Unit) { incoming.collect { u -> incoming.resetReplayCache(); busy = true; val r = library.importUris(u, ""); busy = false; report(r); r.added.singleOrNull()?.let { playing = Playing(listOf(it), 0, null, null) } } }
        LaunchedEffect(Unit) { updater.checkQuietly() }
        LaunchedEffect(notice) { if (notice != null) { delay(6000); notice = null } }

        LocalConfiguration.current.orientation // opnieuw tekenen bij draaien
        val rotation = display?.rotation ?: 0
        val wantCamera = camera && (training || (playing != null && wink.enabled && wink.model != null))
        DisposableEffect(wantCamera) { if (wantCamera) wink.start(this@MainActivity, rotation); onDispose { wink.stop() } }
        LaunchedEffect(rotation) { wink.rotate(rotation) }

        val p = playing
        // Zolang de app open is gaat het scherm nooit vanzelf uit, ook niet in het menu of tijdens het trainen.
        LaunchedEffect(prefs.awake) { val f = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON; if (prefs.awake) window.addFlags(f) else window.clearFlags(f) }
        scanned?.let { u -> ScanDialog(library.folders, { scanned = null }) { t, m -> scanned = null; scope.launch { busy = true; val x = library.importScan(u, t, m); busy = false; if (x == null) notice = "De scan kon niet worden opgeslagen" else playing = Playing(listOf(x), 0, null, null) } } }
        SideEffect { reading = p != null && !training }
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
                val places = remember { mutableStateMapOf<Tab, Rect>() }; val at = places[tab]
                val x by animateFloatAsState(at?.left ?: 0f, spring(.68f, 420f), label = "x"); val wide by animateFloatAsState(at?.width ?: 0f, spring(.8f, 420f), label = "breed")
                Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp).background(animateColorAsState(if (tab == Tab.PIECES || tab == Tab.SETTINGS) Ink500 else Ink900, label = "menu").value, CircleShape).padding(7.dp)
                    .drawBehind { if (at != null) drawRoundRect(Color.White, Offset(x, 0f), Size(wide, size.height), CornerRadius(size.height / 2)) }, Arrangement.spacedBy(4.dp)) {
                    Tab.entries.forEach { t -> val on = tab == t; val c by animateColorAsState(if (on) Ink900 else Color.White, label = "tekst")
                        Row(Modifier.onPlaced { places[t] = it.boundsInParent() }.height(64.dp).clip(CircleShape).selectable(on, role = Role.Tab) { tab = t }.padding(horizontal = 22.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            val fresh = t == Tab.SETTINGS && updater.state is Updater.State.Found
                            Box { if (fresh) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-3).dp).size(12.dp).background(Coral, CircleShape)); Icon(when (t) { Tab.PROGRAM -> Icons.Default.FilterList; Tab.PIECES -> Icons.Default.GridView; Tab.SETTINGS -> Icons.Default.Settings }, if (fresh) "Nieuwe versie" else null, tint = c) }; Text(t.label, color = c, style = body(19, 600))
                        } }
                }
                if (notice != null && tab != Tab.PIECES) Text(notice!!, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 116.dp, start = 24.dp, end = 24.dp).background(Color.White, RoundedCornerShape(16.dp)).padding(22.dp, 14.dp), color = Ink900, style = body(18, 500))
            }
        } } } }
    }
}
