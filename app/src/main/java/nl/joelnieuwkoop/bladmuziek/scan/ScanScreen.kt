package nl.joelnieuwkoop.bladmuziek.scan

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import nl.joelnieuwkoop.bladmuziek.*
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.hypot

private const val MOST = 60

/**
 * Eigen scanner, voor tablets zonder die van Google: fotograferen, hoeken nakijken, volgende blad.
 * Alles gebeurt op de tablet zelf; [done] krijgt een pdf met een bladzijde per foto.
 */
@Composable
fun ScanScreen(close: () -> Unit, job: ScanJob = LocalContext.current.applicationContext.let { remember { ScanJob(it) } }, done: (Uri) -> Unit) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<ScanPage?>(null) }      // het blad waarvan je de hoeken bekijkt
    var again by remember { mutableStateOf<ScanPage?>(null) }     // het blad dat je opnieuw fotografeert
    var busy by remember { mutableStateOf<String?>(null) }; var problem by remember { mutableStateOf<String?>(null) }; var leaving by remember { mutableStateOf(false) }

    fun leave() { if (job.pages.isEmpty()) close() else leaving = true }
    fun shot(f: File) { scope.launch {
        busy = "Randen zoeken"; val p = ScanPage(f); job.find(p, Quad.START)
        val old = again?.let { job.pages.indexOf(it) } ?: -1; again = null
        if (old >= 0) { job.remove(job.pages[old]); job.pages.add(old, p) } else job.pages.add(p)
        busy = null; open = p
    } }
    fun import(l: List<Uri>) { scope.launch {
        var missed = 0
        l.take(MOST - job.pages.size).forEachIndexed { i, u -> busy = "Foto ${i + 1} van ${l.size}"; val f = job.copy(u); if (f == null) missed++ else { val p = ScanPage(f); job.find(p, Quad.ALL); if (job.flatten(p)) job.pages.add(p) else { missed++; f.delete() } } }
        busy = null; problem = if (missed == 0) null else if (missed == 1) "Een foto kon niet worden gelezen" else "$missed foto's konden niet worden gelezen"
    } }
    fun accept(p: ScanPage) { scope.launch { busy = "Rechtzetten"; if (job.flatten(p)) { open = null; problem = null } else problem = "Rechtzetten is niet gelukt. Versleep de hoeken of maak de foto opnieuw."; busy = null } }
    fun finish() { scope.launch { busy = "Opslaan"; val u = job.pdf(); busy = null; if (u != null) done(u) else problem = "De scan kon niet worden gemaakt. Is er nog ruimte op de tablet?" } }

    /** Terug zonder keuze: een blad dat nog niet is goedgekeurd gaat weg, een ander houdt zijn oude hoeken. */
    fun drop(p: ScanPage) { if (p.sheet == null) job.remove(p) else p.quad = p.used ?: p.quad; open = null; again = null }
    BackHandler { if (busy == null) (open ?: again)?.let(::drop) ?: leave() }

    Surface(Modifier.fillMaxSize(), color = Ink900, contentColor = Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val land = maxWidth > maxHeight; val side = if (maxWidth < 1100.dp) 300.dp else 400.dp; val small = minOf(maxWidth, maxHeight) < 700.dp; val gap = if (small) 20.dp else 32.dp
            val head = display(if (small) 38 else 56, 800); val p = open
            val picture: @Composable (Modifier) -> Unit = { m -> if (p != null) Corners(job, p, m) else Shoot(busy == null, job.pages.size < MOST, m, job::file, ::shot, ::import) }
            val words: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (p != null) "Kloppen de hoeken?" else if (again != null) "Opnieuw" else if (job.pages.isEmpty()) "Blad scannen" else "Volgende blad", style = head)
                    Text(problem ?: if (p != null) (if (p.found) "Versleep een hoek als hij niet goed ligt." else "Ik zie de randen niet goed. Sleep de vier hoeken naar de hoeken van het blad.")
                        else if (job.pages.isEmpty()) "Leg het blad plat op een donkere ondergrond en houd de tablet er recht boven." else "Tik op een blad om het bij te stellen of weg te halen.", Modifier.widthIn(max = 640.dp), style = body(if (small) 18 else 20))
                }
            }
            val actions: @Composable () -> Unit = {
                if (p != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val free = busy == null; val quiet = Color.White.copy(alpha = .14f)
                    Pill("Goed zo", Mint, Ink900, big = !small, enabled = free) { accept(p) }
                    Pill("Opnieuw", Color.White, Ink900, big = !small, enabled = free) { again = p; open = null }
                    Pill("Draai", quiet, Color.White, big = !small, enabled = free) { p.quad = p.quad.turned() }
                    Pill("Hele foto", quiet, Color.White, big = !small, enabled = free) { p.quad = Quad.ALL }
                    Pill("Weghalen", quiet, Color.White, big = !small, enabled = free) { job.remove(p); open = null }
                } else Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (job.pages.isNotEmpty()) Strip(job, again) { if (busy == null) { again?.let(::drop); if (it in job.pages) open = it } }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (again == null && job.pages.isNotEmpty()) Pill(if (job.pages.size == 1) "Klaar, 1 blad" else "Klaar, ${job.pages.size} bladen", Mint, Ink900, big = !small, enabled = busy == null) { finish() }
                        Pill(if (again != null) "Toch niet" else "Stoppen", Color.White.copy(alpha = .14f), Color.White, big = !small, enabled = busy == null) { again?.let(::drop) ?: leave() }
                    }
                }
            }
            if (land) Row(Modifier.fillMaxSize().padding(gap), Arrangement.spacedBy(gap)) {
                picture(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(side).fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.spacedBy(gap)) { words(); actions() }
            } else Column(Modifier.fillMaxSize().padding(gap), Arrangement.spacedBy(gap)) { words(); picture(Modifier.weight(1f).fillMaxWidth()); actions() }

            busy?.let { Row(Modifier.align(Alignment.Center).background(Color.White, RoundedCornerShape(18.dp)).padding(26.dp, 18.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(28.dp), Ink900, 4.dp); Text(it, color = Ink900, style = body(20, 600)) } }
        }
    }
    if (leaving) AlertDialog({ leaving = false }, { TextButton(close) { Text("Weggooien") } }, dismissButton = { TextButton({ leaving = false }) { Text("Verder scannen") } }, title = { Text("Scan weggooien?") }, text = { Text(if (job.pages.size == 1) "Het blad dat je hebt gefotografeerd wordt niet bewaard." else "De ${job.pages.size} bladen die je hebt gefotografeerd worden niet bewaard.") })
}

/** De bladen tot nu toe, op volgorde. */
@Composable
private fun Strip(job: ScanJob, now: ScanPage?, choose: (ScanPage) -> Unit) {
    val list = rememberLazyListState(); LaunchedEffect(job.pages.size) { if (job.pages.isNotEmpty()) list.animateScrollToItem(job.pages.size - 1) }
    LazyRow(Modifier.fillMaxWidth(), list, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(job.pages) { i, p ->
            Box(Modifier.size(88.dp, 118.dp).clip(RoundedCornerShape(12.dp)).background(Ink700).border(if (p === now) 4.dp else 0.dp, if (p === now) Sun else Color.Transparent, RoundedCornerShape(12.dp)).clickable(onClickLabel = "Blad ${i + 1} bekijken") { choose(p) }, Alignment.Center) {
                p.thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                Text("${i + 1}", Modifier.align(Alignment.BottomStart).padding(6.dp).background(Ink900, CircleShape).padding(9.dp, 1.dp), color = Color.White, style = body(15, 600))
            }
        }
    }
}

/** Het zoekerbeeld met de ontspanknop. Zonder camera of toestemming kun je nog steeds foto's kiezen. */
@Composable
private fun Shoot(free: Boolean, room: Boolean, modifier: Modifier, file: () -> File, shot: (File) -> Unit, import: (List<Uri>) -> Unit) {
    val ctx = LocalContext.current; val owner = LocalLifecycleOwner.current; val scope = rememberCoroutineScope(); val rotation = rememberRotation()
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) import(it) }
    var camera by remember { mutableStateOf<Camera?>(null) }; var trouble by remember { mutableStateOf<String?>(null) }; var lamp by remember { mutableStateOf(false) }; var taking by remember { mutableStateOf(false) }
    val view = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val capture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setFlashMode(ImageCapture.FLASH_MODE_OFF).setTargetRotation(rotation).setResolutionSelector(ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO))
            .setResolutionStrategy(ResolutionStrategy(if (Device.budget.roomy) Size(4000, 3000) else Size(3264, 2448), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()).build()
    }
    val any = remember { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    LaunchedEffect(Unit) { if (!allowed && any) ask.launch(Manifest.permission.CAMERA) }
    LaunchedEffect(rotation) { capture.targetRotation = rotation }
    LaunchedEffect(lamp, camera) { runCatching { camera?.cameraControl?.enableTorch(lamp) } }
    DisposableEffect(owner, allowed) {
        var gone = false; var provider: ProcessCameraProvider? = null; val preview = Preview.Builder().setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)).build()).build()
        if (allowed) ProcessCameraProvider.getInstance(ctx).let { f -> f.addListener({ if (!gone) runCatching {
            val p = f.get().also { provider = it }; preview.surfaceProvider = view.surfaceProvider
            // Liefst de achtercamera; een tablet die er geen heeft gebruikt wat er wel is.
            val which = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA).firstOrNull { p.hasCamera(it) } ?: p.availableCameraInfos.first().cameraSelector
            camera = p.bindToLifecycle(owner, which, preview, capture); trouble = null
        }.onFailure { android.util.Log.e("Scan", "camera", it); trouble = "De camera kon niet starten. Kies een foto van het blad." } }, ContextCompat.getMainExecutor(ctx)) }
        onDispose { gone = true; camera = null; provider?.unbind(preview, capture) }
    }
    fun shoot() { if (taking || camera == null) return; taking = true; scope.launch {
        val f = file()
        val ok = kotlinx.coroutines.suspendCancellableCoroutine { c -> capture.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) { if (c.isActive) c.resume(true) }
            override fun onError(e: ImageCaptureException) { android.util.Log.e("Scan", "foto", e); if (c.isActive) c.resume(false) }
        }) }
        taking = false; if (ok) { trouble = null; shot(f) } else { f.delete(); trouble = "De foto is niet gelukt. Probeer het nog eens." }
    } }

    val choose = { pick.open(ctx, arrayOf("image/*")) }
    Box(modifier.clip(RoundedCornerShape(26.dp)).background(Color.Black)) {
        if (allowed && camera != null) AndroidView({ view }, Modifier.fillMaxSize())
        else Column(Modifier.align(Alignment.Center).widthIn(max = 520.dp).padding(28.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
            Text(trouble ?: if (!any) "Deze tablet heeft geen camera. Kies een foto van het blad." else if (!allowed) "Geef toestemming voor de camera, of kies een foto van het blad." else "De camera start", style = body(20))
            if (!allowed && any) Pill("Camera toestaan", Color.White, Ink900) { ask.launch(Manifest.permission.CAMERA) }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(18.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Pill("Foto kiezen", Ink900.copy(alpha = .8f), Color.White, enabled = free && room) { choose() }
            if (camera != null) Box(Modifier.size(88.dp).clip(CircleShape).background(Color.White.copy(alpha = if (free && room && !taking) 1f else .4f)).padding(7.dp).border(4.dp, Ink900, CircleShape).clickable(free && room && !taking, onClickLabel = "Foto maken") { shoot() }.semantics { contentDescription = "Foto maken" })
            if (camera?.cameraInfo?.hasFlashUnit() == true) Pill(if (lamp) "Lamp uit" else "Lamp aan", if (lamp) Sun else Ink900.copy(alpha = .8f), if (lamp) Ink900 else Color.White) { lamp = !lamp } else Spacer(Modifier.width(120.dp))
        }
        if (trouble != null && camera != null) Text(trouble!!, Modifier.align(Alignment.TopCenter).padding(18.dp).background(Color.White, RoundedCornerShape(16.dp)).padding(20.dp, 12.dp), color = Ink900, style = body(18, 500))
    }
}

/** De foto met vier hoeken om te verslepen. Tijdens het slepen laat een loep zien wat er onder je vinger ligt. */
@Composable
private fun Corners(job: ScanJob, p: ScanPage, modifier: Modifier) {
    val img by produceState<ImageBitmap?>(null, p) { value = job.preview(p)?.asImageBitmap() }
    var held by remember(p) { mutableIntStateOf(-1) }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(26.dp)).background(Color.Black).clipToBounds(), Alignment.Center) {
        val b = img; if (b == null) { CircularProgressIndicator(color = Color.White); return@BoxWithConstraints }
        // Op de foto zelf blijft een rand vrij, zodat hoeken aan de zijkant goed te pakken zijn.
        val pad = 26.dp; val d = androidx.compose.ui.platform.LocalDensity.current
        val area = with(d) { val aw = constraints.maxWidth - 2 * pad.toPx(); val ah = constraints.maxHeight - 2 * pad.toPx(); val s = minOf(aw / b.width, ah / b.height).coerceAtLeast(.01f); Rect(Offset((constraints.maxWidth - b.width * s) / 2, (constraints.maxHeight - b.height * s) / 2), androidx.compose.ui.geometry.Size(b.width * s, b.height * s)) }
        fun at(q: Quad, i: Int) = Offset(area.left + q.x(i) * area.width, area.top + q.y(i) * area.height)
        val line = Sun
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Foto met vier hoeken om te verslepen" }.pointerInput(p, area) {
            detectDragGestures({ o -> held = (0..3).minBy { (at(p.quad, it) - o).getDistance() }.takeIf { (at(p.quad, it) - o).getDistance() < 90.dp.toPx() } ?: -1 }, { held = -1 }, { held = -1 }) { c, move ->
                if (held >= 0) { c.consume(); val q = p.quad.moved(held, p.quad.x(held) + move.x / area.width, p.quad.y(held) + move.y / area.height); if (q.convex()) p.quad = q }
            }
        }) {
            drawImage(b, dstOffset = IntOffset(area.left.toInt(), area.top.toInt()), dstSize = IntSize(area.width.toInt(), area.height.toInt()))
            val q = p.quad; val edge = Path().apply { moveTo(at(q, 0).x, at(q, 0).y); for (i in 1..3) lineTo(at(q, i).x, at(q, i).y); close() }
            drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(area); addPath(edge) }, Color.Black.copy(alpha = .5f))
            drawPath(edge, line, style = Stroke(4.dp.toPx()))
            // Een balkje boven aan het blad: daar komt de bovenkant.
            val a = at(q, 0); val z = at(q, 1); drawLine(line, a + (z - a) * .35f, a + (z - a) * .65f, 14.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
            for (i in 0..3) { drawCircle(Color.White, 17.dp.toPx(), at(q, i)); drawCircle(line, 12.dp.toPx(), at(q, i)) }
            if (held >= 0) {
                val r = 84.dp.toPx(); val at = at(q, held); val m = 14.dp.toPx(); val here = Offset(if (at.x < size.width / 2) size.width - r - m else r + m, r + m); val zoom = 2.6f
                clipPath(Path().apply { addOval(Rect(here, r)) }) {
                    drawRect(Color.Black)
                    drawImage(b, dstOffset = IntOffset((here.x - q.x(held) * area.width * zoom).toInt(), (here.y - q.y(held) * area.height * zoom).toInt()), dstSize = IntSize((area.width * zoom).toInt(), (area.height * zoom).toInt()))
                    for (n in listOf(held + 1, held + 3)) { val v = at(q, n and 3) - at; val l = hypot(v.x, v.y).coerceAtLeast(1f); drawLine(line, here, here + v / l * (r * 1.2f), 3.dp.toPx()) }
                }
                drawCircle(Color.White, r, here, style = Stroke(5.dp.toPx()))
            }
        }
    }
}
