package nl.joelnieuwkoop.bladmuziek

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/** De eerste notenbalk van een stuk, als doorzichtige inkt zodat hij op elke kleur past. */
object Cover {
    private val gate = Semaphore(2)

    data class Staff(val top: Int, val bottom: Int, val gap: Float)

    /** Zoekt vijf evenwijdige lijnen op gelijke afstand, in smalle stroken zodat een scheve of vage scan ook lukt. */
    fun findStaff(lum: IntArray, w: Int, h: Int): Staff? {
        val found = (0 until 11).flatMap { k ->
            val x0 = (w * (.09f + k * .07f)).toInt(); val x1 = x0 + (w * .06f).toInt()
            val lines = mutableListOf<Float>(); var start = -1
            for (y in 0..h) {
                val on = y < h && (x0 until x1).count { lum[y * w + it] < 205 } > (x1 - x0) * .7f
                if (on && start < 0) start = y
                if (!on && start >= 0) { if (y - start <= w / 150 + 2) lines += (start + y - 1) / 2f; start = -1 }
            }
            lines.windowed(5).filter { l ->
                val g = (l[4] - l[0]) / 4
                g > w / 260f && g < w / 45f && l.zipWithNext().all { (p, q) -> abs(q - p - g) < g * .22f + 1 }
            }.map { Triple(k, it[0], (it[4] - it[0]) / 4) }
        }.sortedBy { it.second }
        // Een echte balk loopt door: minstens drie stroken moeten hem op ongeveer dezelfde hoogte zien.
        val hit = found.firstOrNull { a -> found.filter { abs(it.second - a.second) < a.third * 2.2f && abs(it.third - a.third) < a.third * .15f }.map { it.first }.distinct().size >= 3 } ?: return null
        val same = found.filter { abs(it.second - hit.second) < hit.third * 2.2f && abs(it.third - hit.third) < hit.third * .15f }
        return Staff(same.minOf { it.second }.toInt(), same.maxOf { it.second + 4 * it.third }.toInt(), hit.third)
    }

    suspend fun load(ctx: Context, file: File, id: String): Bitmap? = gate.withPermit {
        withContext(Dispatchers.IO) {
            val cache = File(ctx.cacheDir, "voorkant3-$id.png")
            if (cache.exists()) return@withContext BitmapFactory.decodeFile(cache.path)
            val doc = PdfDoc.open(file)
            val page = try { doc.render(0, 1800, FULL) } finally { doc.close() } ?: return@withContext null
            val w = page.width; val h = page.height
            val lum = IntArray(w * h).also { page.getPixels(it, 0, w, 0, 0, w, h) }
            for (i in lum.indices) { val c = lum[i]; lum[i] = ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10 }
            val s = findStaff(lum, w, h)
            // Geen notenbalk (akkoordenschema, tekst): dan het begin van wat er op het blad staat.
            val first = (h / 50 until h).firstOrNull { y -> (w / 12 until w * 11 / 12).count { lum[y * w + it] < 170 } in w / 60..w / 2 } ?: 0
            val top = (s?.let { it.top - it.gap * 3.4f } ?: (first - 10f)).toInt().coerceIn(0, h - 20)
            val bottom = (s?.let { it.bottom + it.gap * 3.4f } ?: (first + w * .11f)).toInt().coerceIn(top + 10, h)
            val left = (0 until w).firstOrNull { x -> (top until bottom).count { lum[it * w + x] < 170 } > 2 }?.let { (it - 8).coerceAtLeast(0) } ?: 0
            val cw = w - left; val ch = bottom - top; val out = IntArray(cw * ch)
            for (y in 0 until ch) for (x in 0 until cw) out[y * cw + x] = (((225 - lum[(y + top) * w + x + left]) * 255 / 150).coerceIn(0, 255) shl 24) or 0x17151F
            Bitmap.createBitmap(out, cw, ch, Bitmap.Config.ARGB_8888).also { b -> val tmp = File(cache.path + ".tmp"); tmp.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; tmp.renameTo(cache) }
        }
    }
}

@Composable
fun FirstNotes(library: Library, s: Score, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current.applicationContext
    var bmp by remember(s.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(s.id) { bmp = runCatching { Cover.load(ctx, library.file(s), s.id) }.getOrNull() }
    Box(modifier.clipToBounds()) { bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), Alignment.CenterStart, ContentScale.FillHeight) } }
}
