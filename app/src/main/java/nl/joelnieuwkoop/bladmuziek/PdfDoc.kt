package nl.joelnieuwkoop.bladmuziek

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.SizeF
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

val FULL = RectF(0f, 0f, 1f, 1f)

/** Een geopende pdf. PdfRenderer kan maar een pagina tegelijk aan, dus alles loopt over een enkele wachtrij. */
@OptIn(ExperimentalCoroutinesApi::class)
class PdfDoc private constructor(private val renderer: PdfRenderer, private val store: File?, private val keep: List<String>) {
    private val lane = Dispatchers.IO.limitedParallelism(1)
    private var closed = false
    val count = renderer.pageCount
    lateinit var sizes: List<SizeF>; private set

    /** Staat "Scan verbeteren" aan voor dit stuk? */
    var clean = false
    private data class Key(val page: Int, val width: Int, val region: RectF, val plan: CleanPage?)
    private val cache = object : LruCache<Key, Bitmap>(Device.budget.cacheKb) {
        override fun sizeOf(key: Key, value: Bitmap) = value.byteCount / 1024
    }
    private val inkBounds = ConcurrentHashMap<Int, RectF>()

    fun aspect(page: Int, r: RectF) = (sizes[page].width * r.width()) / (sizes[page].height * r.height())
    fun cached(page: Int, width: Int, region: RectF, plan: CleanPage? = null): Bitmap? = cache.get(Key(page, width, region, plan))

    /** Tekent [region] van een pagina; met [plan] is dat een stuk van het verbeterde blad. [store] uit voor een los stukje dat niet in de voorraad hoeft. */
    suspend fun render(page: Int, width: Int, region: RectF, plan: CleanPage? = null, store: Boolean = true): Bitmap? {
        if (page !in 0 until count || width <= 0) return null
        cached(page, width, region, plan)?.let { return it }
        return withContext(lane) {
            if (closed) return@withContext null
            val w = Device.budget.width(width, 1 / aspect(page, region))
            cached(page, width, region, plan) ?: (try { make(page, w, region, plan) } catch (e: OutOfMemoryError) { cache.evictAll(); make(page, (w / 2).coerceAtLeast(1), region, plan) }).also { if (store) cache.put(Key(page, width, region, plan), it) }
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

    private fun make(page: Int, width: Int, r: RectF, plan: CleanPage?): Bitmap = when (plan?.kind) {
        null -> draw(page, width, r)
        CleanPage.Kind.VORMEN -> { val h = (width / aspect(page, r)).roundToInt().coerceAtLeast(1)
            Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(Color.WHITE); val c = Canvas(b); val all = RectF(0f, 0f, width.toFloat(), h.toFloat())
                val (ink, tint) = drawers.getOrPut(plan) { ShapesDraw(plan.shapes!!) to plan.tint?.let(::ShapesDraw) }
                tint?.draw(c, r, all, colors = plan.colors); ink.draw(c, r, all) } }
        CleanPage.Kind.ORIGINEEL -> draw(page, width, r).also { erase(it, r, plan.erase) }
        CleanPage.Kind.PAPIER -> cleaned(page, minOf(width, Device.budget.cleanWidth), r).also { erase(it, r, plan.erase) }
    }
    private val drawers = HashMap<CleanPage, Pair<ShapesDraw, ShapesDraw?>>()

    /** Overbodige tekst eraf, net iets ruimer zodat er geen grijze rand blijft staan. */
    private fun erase(b: Bitmap, r: RectF, rects: FloatArray) { if (rects.isEmpty()) return
        val c = Canvas(b); val p = Paint().apply { color = Color.WHITE }; val sx = b.width / r.width(); val sy = b.height / r.height(); val e = .8f / WIDTH * sx
        for (i in rects.indices step 4) c.drawRect((rects[i] - r.left) * sx - e, (rects[i + 1] - r.top) * sy - e, (rects[i + 2] - r.left) * sx + e, (rects[i + 3] - r.top) * sy + e, p) }

    // ---- scan verbeteren ----
    /** De verbeterde bladen die al klaar zijn. */
    val plans = mutableStateMapOf<Int, CleanPage>()
    private val work = Mutex()
    private fun plain(b: Bitmap) = CleanPage(CleanPage.Kind.PAPIER, null, null, IntArray(0), Warp.none(b.width, b.height), FloatArray(0))
    private fun file(page: Int) = store?.let { File(it, "$page.blad") }

    /** Een eerder berekend blad van schijf, zonder rekenwerk. */
    suspend fun stored(page: Int): CleanPage? = withContext(Dispatchers.IO) { file(page)?.takeIf { it.exists() }?.let { f -> runCatching { f.inputStream().buffered(1 shl 16).use(CleanPage::read) }.getOrNull() } }

    /** Het verbeterde blad; de eerste keer duurt dat een paar seconden. Lukt het niet, dan krijgt het blad alleen wit papier. Null als het stuk intussen dicht is. */
    suspend fun improve(page: Int): CleanPage? { plans[page]?.let { return it }; stored(page)?.let { return it }
        return work.withLock { stored(page) ?: withContext(Dispatchers.Default) {
            val b = withContext(lane) { if (closed) null else draw(page, WIDTH, FULL) } ?: return@withContext null
            try { val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
                Engine.run(px, b.width, b.height, PageWords.read(b), page, keep).also { r -> file(page)?.let { f -> val ok = runCatching { f.parentFile?.mkdirs(); val t = File(f.path + ".tmp"); t.outputStream().buffered(1 shl 16).use(r::write); t.renameTo(f) }; if (ok.isFailure) File(f.path + ".tmp").delete() } }
            } catch (e: OutOfMemoryError) { cache.evictAll(); plain(b) } catch (e: RuntimeException) { android.util.Log.w("Engine", "Blad $page niet verbeterd", e); plain(b) } finally { b.recycle() } } } }

    /** Wat er boven aan de eerste bladzijde staat. */
    suspend fun heading(): Heading? { val b = withContext(lane) { if (closed) null else draw(0, WIDTH, FULL) } ?: return null
        return withContext(Dispatchers.Default) { try { Heading.read(PageWords.read(b), b.width, b.height) } finally { b.recycle() } } }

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

    private val profiles = ConcurrentHashMap<Pair<Int, CleanPage?>, IntArray>()

    /** Hoogte (0..1 van de pagina) tussen [from] en [to] waar het minst staat, liefst dicht bij [near]. */
    suspend fun quietRow(page: Int, from: Float, to: Float, near: Float, plan: CleanPage? = null): Float {
        val rows = profiles[page to plan] ?: withContext(lane) {
            if (closed) return@withContext IntArray(0)
            profiles.getOrPut(page to plan) {
                val b = make(page, 480, FULL, plan); val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
                IntArray(b.height) { y -> (0 until b.width).count { x -> (px[y * b.width + x] and 255) < 200 } }
            }
        }
        return quietest(rows, from, to, near)
    }

    init { synchronized(all) { all.add(this) } }
    fun close() { synchronized(all) { all.remove(this) }; CoroutineScope(lane).launch { closed = true; renderer.close(); cache.evictAll() } }

    companion object {
        private val all = HashSet<PdfDoc>()
        /** Android vraagt geheugen terug: gooi een deel van de klaargezette bladen weg. */
        fun trim(level: Int) { val k = Device.budget.keep(level); if (k < 1f) synchronized(all) { all.toList() }.forEach { it.cache.trimToSize((it.cache.maxSize() * k).toInt()) } }

        /** Op deze breedte rekent de engine. */
        private const val WIDTH = 1848

        /** [store] is de map voor verbeterde bladen, [keep] zijn titel, partij en componist. */
        suspend fun open(file: File, store: File? = null, keep: List<String> = emptyList()): PdfDoc = withContext(Dispatchers.IO) {
            val r = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
            PdfDoc(r, store, keep).also { d -> d.sizes = List(r.pageCount) { i -> r.openPage(i).use { SizeF(it.width.toFloat(), it.height.toFloat()) } } }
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
