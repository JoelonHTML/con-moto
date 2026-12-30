package nl.joelnieuwkoop.bladmuziek

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.geometry.Size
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

class MainActivity : ComponentActivity() {
    private lateinit var library: Library; private lateinit var wink: WinkController; private lateinit var prefs: ViewPrefs; private lateinit var updater: Updater
    private val keys = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    private val incoming = MutableSharedFlow<List<Uri>>(replay = 1)
    private var reading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        Device.init(applicationContext)
        // De app maakt zelf ruimte voor het toetsenbord. Zonder deze stand schuift Android het hele scherm ook nog eens omhoog, en voor Android 11 horen we anders de hoogte niet.
        @Suppress("DEPRECATION") window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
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

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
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
        // Verbeterde bladen vast klaarzetten: eerst het gekozen programma, dan wat je het laatst speelde. Met een stuk open gaat het rustiger aan.
        val better = remember(library.scores) { library.scores.filter { it.clean }.map { it.id } }; val open = playing?.let { it.scores[it.index].id }
        LaunchedEffect(better, open, training) { if (training) return@LaunchedEffect; delay(if (open == null) 2500 else 8000); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { library.dropOld() }
            val first = Programs.all(library.scores, library.setlists).let { l -> l.firstOrNull { it.id == chosen } ?: l.firstOrNull() }?.scores.orEmpty().map { it.id }.toSet()
            Improver.run(library, library.scores.filter { it.clean && it.id != open }.sortedWith(compareBy<Score> { it.id !in first }.thenByDescending { it.opened }), if (open == null) 50 else 2500) }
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
        val stage = remember { Stage() }; val bar = remember { Bar() }
        CompositionLocalProvider(LocalStage provides stage, LocalBar provides bar) { AnimatedContent(screen, Modifier.fillMaxSize().background(Ink900), {
            // Onderweg tekent FlightLayer; het oude scherm blijft staan tot het blad alles bedekt.
            if (stage.busy && targetState == Screen.READ) ContentTransform(EnterTransition.None, fadeOut(tween(1, 600)), -1f)
            else if (stage.busy && targetState == Screen.HOME) EnterTransition.None togetherWith ExitTransition.None
            else if (targetState == Screen.TRAIN) (slideInVertically(spring(.85f, 380f)) { it } + fadeIn()) togetherWith fadeOut(tween(250))
            else if (initialState == Screen.TRAIN) fadeIn(tween(200)) togetherWith (slideOutVertically(tween(300)) { it } + fadeOut(tween(300)))
            else fadeIn(tween(260)) togetherWith fadeOut(tween(260))
        }, label = "scherm") { sc -> when (sc) {
            Screen.TRAIN -> TrainScreen(wink) { training = false }
            Screen.READ -> last?.let { r -> Box(Modifier.fillMaxSize().background(prefs.sheet)) { key(r.scores[r.index].id, r.index) {
                LaunchedEffect(Unit) { r.program?.let { memo.edit().putString("laatste-$it", r.scores[r.index].id).apply() }; library.score(r.scores[r.index].id)?.let { library.update(it.copy(opened = System.currentTimeMillis())) } }
                ReaderScreen(r.scores[r.index], library, prefs, wink, keys, r.list?.let { "$it, stuk ${r.index + 1} van ${r.scores.size}" }, r.atEnd, r.scores.getOrNull(r.index + 1),
                    if (r.index < r.scores.size - 1) ({ playing = r.copy(index = r.index + 1, atEnd = false) }) else null,
                    if (r.index > 0) ({ playing = r.copy(index = r.index - 1, atEnd = true) }) else null, { train() }, { stage.close(hot, library.thumb(applicationContext, r.scores[r.index])); playing = null })
            } } }
            Screen.HOME -> Box(Modifier.fillMaxSize()) {
                val programs = remember(library.scores, library.setlists) { Programs.all(library.scores, library.setlists) }
                val current = programs.firstOrNull { it.id == chosen } ?: programs.firstOrNull()
                AnimatedContent(tab, Modifier.fillMaxSize(), { val d = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(spring(.9f, 420f)) { d * it / 5 } + fadeIn(tween(220))) togetherWith (slideOutHorizontally(tween(220)) { -d * it / 5 } + fadeOut(tween(180))) }, label = "tab") { t -> keep.SaveableStateProvider(t.name) {
                    if (t == Tab.PIECES) LibraryScreen(library, busy, notice, { u, f -> scope.launch { busy = true; val r = library.importUris(u, f); busy = false; report(r) } },
                        importTree, { scan() }) { stage.open("s${it.id}", library.thumb(applicationContext, it)); playing = Playing(listOf(it), 0, null, null) }
                    else if (t == Tab.SETTINGS) SettingsScreen(library, prefs, wink, updater, { train() }, { scan() }, importTree) { notice = it }
                    else ProgramScreen(library, programs, current, current?.let { memo.getString("laatste-${it.id}", null) }, entrance, { chosen = it; memo.edit().putString("gekozen", it).apply() }) { pr, i -> stage.open("p$i", library.thumb(applicationContext, pr.scores[i])); playing = Playing(pr.scores, i, pr.name, pr.id) }
                    } }
                HomeBar(tab, updater.state is Updater.State.Found, Modifier.align(Alignment.BottomCenter)) { tab = it }
                if (notice != null && tab != Tab.PIECES) Text(notice!!, Modifier.align(Alignment.BottomCenter).padding(bottom = barSpace() + 16.dp, start = 24.dp, end = 24.dp).background(Color.White, RoundedCornerShape(16.dp)).padding(22.dp, 14.dp), color = Ink900, style = body(18, 500))
            }
        } }
            FlightLayer(stage, prefs.sheet, if (prefs.dark) invert else if (prefs.cream) warm else null, prefs.dark)
        }
        if (scanning) ScanScreen({ scanning = false; dropScan() }) { scanning = false; scanned = it }
        // Thuis staat de melding boven het menu; in de lezer zou je hem anders missen.
        if (notice != null && screen == Screen.READ) Box(Modifier.fillMaxSize().navigationBarsPadding().padding(24.dp, 40.dp), Alignment.BottomCenter) { Text(notice!!, Modifier.background(Color.White, RoundedCornerShape(16.dp)).border(2.dp, Ink900, RoundedCornerShape(16.dp)).padding(22.dp, 14.dp), color = Ink900, style = body(18, 500)) }
    }

    /** De foto's van onze eigen scanner zijn na het opslaan of weggooien niet meer nodig. */
    private fun dropScan() { ScanJob.folder(this).deleteRecursively() }
}
