package nl.joelnieuwkoop.bladmuziek

import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Leest de woorden op een pagina, helemaal op de tablet zelf: het model zit in de app en er gaat niets naar buiten.
 * Geef het blad zoals het in de pdf staat, niet de opgeschoonde versie; daarop leest hij kleine letters slechter.
 */
object PageWords {
    private val reader by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private const val EDGE = .24f

    /** Duurt ongeveer een halve seconde en mag niet op de hoofdthread. Lukt het lezen niet, dan komt er een lege lijst. */
    fun read(page: Bitmap): List<Word> = try {
        val w = page.width; val h = page.height; val cut = (h * EDGE).toInt(); val safe = h * .015f
        val out = ArrayList<Word>()
        fun add(b: Bitmap, scale: Float, top: Int, ok: (Float) -> Boolean) { val from = (out.lastOrNull()?.line ?: -1) + 1; var n = from
            for (k in Tasks.await(reader.process(InputImage.fromBitmap(b, 0))).textBlocks) for (l in k.lines) { for (e in l.elements) { val r = e.boundingBox ?: continue
                if (ok(r.exactCenterY() / scale + top)) out += Word(e.text, r.left / scale, r.top / scale + top, r.right / scale, r.bottom / scale + top, e.angle, n) }; n++ } }
        // Kop en voet staan vol kleine letters: die lezen we vergroot. De hele pagina is er voor de rest.
        if (cut > 32) {
            val zoom = (2960f / w).coerceIn(1f, 2f); val m = Matrix().apply { setScale(zoom, zoom) }
            for (top in intArrayOf(0, h - cut)) { val b = Bitmap.createBitmap(page, 0, top, w, cut, m, true)
                try { add(b, zoom, top) { y -> if (top == 0) y < cut - safe else y > top + safe } } finally { if (b !== page) b.recycle() } }
        }
        add(page, 1f, 0) { y -> cut <= 32 || (y >= cut - safe && y <= h - cut + safe) }
        out
    } catch (e: Exception) { emptyList() }
}
