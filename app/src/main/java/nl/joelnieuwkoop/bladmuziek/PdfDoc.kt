package nl.joelnieuwkoop.bladmuziek

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.SizeF
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

val FULL = RectF(0f, 0f, 1f, 1f)

/** Een geopende pdf. PdfRenderer kan maar een pagina tegelijk aan, dus alles loopt over een enkele wachtrij. */
@OptIn(ExperimentalCoroutinesApi::class)
class PdfDoc private constructor(private val renderer: PdfRenderer) {
    private val lane = Dispatchers.IO.limitedParallelism(1)
    private var closed = false
    val count = renderer.pageCount
    lateinit var sizes: List<SizeF>; private set

    /** Slechte scans opknappen bij het tekenen. */
    var clean = false
    private data class Key(val page: Int, val width: Int, val region: RectF, val clean: Boolean)
    private val cache = object : LruCache<Key, Bitmap>(256 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap) = value.byteCount / 1024
    }
    private val inkBounds = ConcurrentHashMap<Int, RectF>()

    fun aspect(page: Int, r: RectF) = (sizes[page].width * r.width()) / (sizes[page].height * r.height())
    fun cached(page: Int, width: Int, region: RectF): Bitmap? = cache.get(Key(page, width, region, clean))

    suspend fun render(page: Int, width: Int, region: RectF): Bitmap? {
        if (page !in 0 until count || width <= 0) return null
        cached(page, width, region)?.let { return it }
        return withContext(lane) {
            if (closed) return@withContext null
            val c = clean
            // Opknappen kost geheugen en tijd; boven 2200 punten breed zie je het verschil niet meer.
            cached(page, width, region) ?: (if (c) cleaned(page, minOf(width, 2200), region) else draw(page, width, region)).also { cache.put(Key(page, width, region, c), it) }
        }
    }

    private fun draw(page: Int, width: Int, r: RectF): Bitmap = renderer.openPage(page).use { p ->
        val scale = width / (p.width * r.width())
        val h = (p.height * r.height() * scale).roundToInt().coerceAtLeast(1)
        Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.WHITE)
            val m = Matrix().apply { setScale(scale, scale); postTranslate(-r.left * p.width * scale, -r.top * p.height * scale) }
            p.render(it, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    private fun cleaned(page: Int, width: Int, r: RectF): Bitmap = draw(page, width, r).also { b ->
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        ScanFix.clean(px, b.width, b.height, r.left, r.top, r.right, r.bottom); b.setPixels(px, 0, b.width, 0, 0, b.width, b.height)
    }

    /** Het deel van de pagina waar echt iets op staat, met een smal randje eromheen. */
    suspend fun contentBounds(page: Int): RectF = inkBounds[page] ?: withContext(lane) {
        if (closed) return@withContext FULL
        inkBounds.getOrPut(page) {
            val b = draw(page, 480, FULL)
            val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
            findContent(px, b.width, b.height)
        }
    }

    private val profiles = ConcurrentHashMap<Int, IntArray>()

    /** Hoogte (0..1 van de pagina) tussen [from] en [to] waar het minst staat, liefst dicht bij [near]. */
    suspend fun quietRow(page: Int, from: Float, to: Float, near: Float): Float {
        val rows = profiles[page] ?: withContext(lane) {
            if (closed) return@withContext IntArray(0)
            profiles.getOrPut(page) {
                val b = draw(page, 480, FULL); val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
                IntArray(b.height) { y -> (0 until b.width).count { x -> (px[y * b.width + x] and 255) < 200 } }
            }
        }
        return quietest(rows, from, to, near)
    }

    fun close() { CoroutineScope(lane).launch { closed = true; renderer.close(); cache.evictAll() } }

    companion object {
        suspend fun open(file: File): PdfDoc = withContext(Dispatchers.IO) {
            val r = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
            PdfDoc(r).also { d -> d.sizes = List(r.pageCount) { i -> r.openPage(i).use { SizeF(it.width.toFloat(), it.height.toFloat()) } } }
        }

        fun quietest(rows: IntArray, from: Float, to: Float, near: Float): Float {
            if (rows.isEmpty()) return near
            val a = (from * rows.size).toInt().coerceIn(2, rows.size - 3); val b = (to * rows.size).toInt().coerceIn(a, rows.size - 3)
            // Een strook van vijf rijen telt, zodat de snede midden in de witruimte komt.
            return (a..b).minByOrNull { y -> (-2..2).sumOf { rows[y + it] } * 10f + kotlin.math.abs(y / rows.size.toFloat() - near) * 300f }!! / rows.size.toFloat()
        }

        fun findContent(px: IntArray, w: Int, h: Int): RectF {
            fun dark(x: Int, y: Int): Boolean { val c = px[y * w + x]; return ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) < 3 * 205 }
            // Ook lichte scans moeten meetellen; minstens 2 donkere puntjes per rij of kolom, zodat een stofje op een scan niet meetelt.
            val rows = (0 until h).filter { y -> (0 until w).count { dark(it, y) } >= 2 }
            val cols = (0 until w).filter { x -> (0 until h).count { dark(x, it) } >= 2 }
            if (rows.isEmpty() || cols.isEmpty()) return FULL
            val pad = 0.012f
            val r = RectF((cols.first() / w.toFloat() - pad).coerceAtLeast(0f), (rows.first() / h.toFloat() - pad).coerceAtLeast(0f),
                ((cols.last() + 1) / w.toFloat() + pad).coerceAtMost(1f), ((rows.last() + 1) / h.toFloat() + pad).coerceAtMost(1f))
            return if (r.width() < 0.3f || r.height() < 0.15f) FULL else r
        }
    }
}
