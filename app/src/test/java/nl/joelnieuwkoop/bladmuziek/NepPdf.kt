package nl.joelnieuwkoop.bladmuziek

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter.from

/** Op de JVM bestaat er geen echte pdf-tekenaar. Deze tekent verzonnen notenbalken, op A4, zes bladzijden per stuk. */
@Implements(PdfRenderer::class)
class NepPdf {
    @RealObject lateinit var real: PdfRenderer
    @Implementation fun __constructor__(@Suppress("UNUSED_PARAMETER") f: ParcelFileDescriptor) {}
    @Implementation fun getPageCount() = 6
    @Implementation fun close() {}
    @Implementation fun openPage(i: Int): PdfRenderer.Page = ReflectionHelpers.callConstructor(PdfRenderer.Page::class.java, from(PdfRenderer::class.java, real), from(Int::class.javaPrimitiveType, i))
}

@Implements(PdfRenderer.Page::class)
class NepBlad {
    private var index = 0
    @Implementation fun __constructor__(@Suppress("UNUSED_PARAMETER") outer: PdfRenderer, i: Int) { index = i }
    @Implementation fun getIndex() = index
    @Implementation fun getWidth() = 595
    @Implementation fun getHeight() = 842
    @Implementation fun close() {}
    @Implementation fun render(b: Bitmap, @Suppress("UNUSED_PARAMETER") clip: Rect?, m: Matrix?, @Suppress("UNUSED_PARAMETER") mode: Int) {
        val c = Canvas(b); m?.let { c.concat(it) }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111111.toInt(); strokeWidth = .7f }; val r = java.util.Random(index * 31L)
        for (s in 0 until 9) { val y = 70f + s * 84
            for (l in 0..4) c.drawLine(45f, y + l * 6, 550f, y + l * 6, line)
            for (k in 0..4) (45f + k * 126.2f).let { c.drawLine(it, y, it, y + 24, line) }
            for (n in 0 until 16) { val x = 66f + n * 30.5f; val ny = y + r.nextInt(9) * 3; c.drawOval(x, ny - 2.8f, x + 7.4f, ny + 2.8f, line); c.drawLine(x + 7, ny, x + 7, ny - 20, line) }
        }
    }
}
