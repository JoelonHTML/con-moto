package nl.joelnieuwkoop.bladmuziek.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.joelnieuwkoop.bladmuziek.Device
import java.io.File

/** Een gefotografeerd blad: de foto, waar de hoeken liggen en het rechtgezette resultaat. */
class ScanPage(val photo: File) {
    var quad by mutableStateOf(Quad.START)
    /** Zijn de hoeken vanzelf gevonden? */
    var found by mutableStateOf(false)
    /** Pas gevuld als de speler het blad heeft goedgekeurd, met de hoeken die toen golden. */
    var sheet by mutableStateOf<ScanPdf.Page?>(null)
    var used: Quad? = null
    var thumb by mutableStateOf<ImageBitmap?>(null)
}

/** De bladen van een scan. Alles staat in de tijdelijke map van de app en gaat weg zodra het stuk is opgeslagen of weggegooid. */
class ScanJob(private val ctx: Context) {
    private val dir = folder(ctx).apply { deleteRecursively(); mkdirs() }
    private val lane = Mutex(); private var n = 0
    val pages = mutableStateListOf<ScanPage>()

    fun file() = File(dir, "foto-${n++}.jpg")
    suspend fun copy(u: Uri): File? = withContext(Dispatchers.IO) { val f = file(); runCatching { ctx.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }; f }.onFailure { android.util.Log.e("Scan", "foto", it); f.delete() }.getOrNull() }

    /** Rechtop en klein genoeg om te tonen. */
    suspend fun preview(p: ScanPage): Bitmap? = work { load(p.photo, 3_000_000) }

    /** Zoekt de hoeken op de foto. Lukt dat niet, dan blijft [otherwise] staan om zelf te slepen. */
    suspend fun find(p: ScanPage, otherwise: Quad) { val q = work { load(p.photo, 1_600_000)?.let { b -> val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); val g = PageFinder.Grey.of(px, b.width, b.height); b.recycle(); PageFinder.find(g) } }; p.found = q != null; p.quad = q ?: otherwise }

    /** Trekt het blad recht en bewaart het als jpeg. */
    suspend fun flatten(p: ScanPage): Boolean {
        val q = p.quad; val roomy = Device.budget.roomy
        val done = work {
            // Elke versie een eigen naam: de vorige wordt misschien nog gelezen.
            val src = load(p.photo, if (roomy) 13_000_000 else 8_500_000) ?: return@work null; val out = File(dir, "blad-${n++}.jpg")
            val (w, h) = Perspective.size(q, src.width, src.height, Device.budget.scanSide)
            val m = Perspective.matrix(FloatArray(8) { q.p[it] * if (it % 2 == 0) src.width else src.height }, floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())) ?: return@work null
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE)
            Canvas(b).drawBitmap(src, Matrix().apply { setValues(m) }, Paint(Paint.FILTER_BITMAP_FLAG)); src.recycle()
            out.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            val s = 320f / maxOf(w, h); val t = Bitmap.createScaledBitmap(b, (w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1), true); if (t !== b) b.recycle()
            ScanPdf.Page(out, w, h) to t.asImageBitmap()
        } ?: return false
        p.sheet?.jpeg?.delete(); p.sheet = done.first; p.used = q; p.thumb = done.second; return true
    }

    fun remove(p: ScanPage) { pages.remove(p); p.photo.delete(); p.sheet?.jpeg?.delete() }

    suspend fun pdf(): Uri? = work { val f = File(dir, "scan.pdf"); f.outputStream().use { ScanPdf.write(pages.mapNotNull { it.sheet }, it) }; Uri.fromFile(f) }

    /** Een tegelijk: twee volle foto's naast elkaar is voor een kleine tablet te veel. */
    private suspend fun <T> work(block: () -> T?): T? = lane.withLock { withContext(Dispatchers.Default) { runCatching(block).onFailure { android.util.Log.e("Scan", "bewerken", it) }.getOrNull() } }

    companion object {
        fun folder(ctx: Context) = File(ctx.cacheDir, "scan")

        /** Leest een foto met hooguit [most] beeldpunten en zet hem rechtop. */
        private fun load(f: File, most: Int): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o); if (o.outWidth <= 0) return null
            var s = 1; while (o.outWidth.toLong() / s * (o.outHeight / s) > most) s *= 2
            val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
            val m = Matrix()
            when (runCatching { ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(270f); m.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(270f)
                else -> return b
            }
            return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true).also { if (it !== b) b.recycle() }
        }
    }
}
