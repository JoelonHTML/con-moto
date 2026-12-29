package nl.joelnieuwkoop.bladmuziek

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun landmarker(d: Delegate) {
        FaceLandmarker.createFromOptions(ctx, FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").setDelegate(d).build())
            .setRunningMode(RunningMode.VIDEO).setNumFaces(1).setOutputFaceBlendshapes(true).setOutputFacialTransformationMatrixes(true).build()).use { lm ->
            val b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
            repeat(5) { i -> assertNull(nl.joelnieuwkoop.bladmuziek.gesture.FaceFeatures.from(lm.detectForVideo(BitmapImageBuilder(b).build(), 33L * (i + 1)))) }
        }
    }
    @Test fun gezichtsmodelStartOpGpu() = landmarker(Delegate.GPU)
    @Test fun gezichtsmodelStartOpCpu() = landmarker(Delegate.CPU)

    /** De aantekening moet in de export op dezelfde plek staan, ook bij gedraaide scans. */
    @Test fun exportZetAantekeningOpDeJuistePlek() {
        PDFBoxResourceLoader.init(ctx)
        for (rot in listOf(0, 90, 180, 270)) {
            val src = File(ctx.cacheDir, "t-src.pdf"); val out = File(ctx.cacheDir, "t-out.pdf")
            PDDocument().use { d -> d.addPage(PDPage(PDRectangle.A4).apply { rotation = rot }); d.save(src) }
            val red = Color.rgb(220, 0, 0)
            out.outputStream().use { PdfExport.export(src, mapOf(0 to listOf(Stroke(red, .02f, false, floatArrayOf(.1f, .2f, .5f, .3f, .2f, .5f)))), it) }
            val b = runBlocking { val doc = PdfDoc.open(out); doc.render(0, 1000, FULL)!!.also { doc.close() } }
            val c = b.getPixel((.2f * b.width).toInt(), (.2f * b.height).toInt())
            assertTrue("draaiing $rot: ${Integer.toHexString(c)}", Color.red(c) > 180 && Color.green(c) < 60)
            assertEquals("draaiing $rot leeg", Color.WHITE, b.getPixel((.2f * b.width).toInt(), (.8f * b.height).toInt()))
            src.delete(); out.delete()
        }
    }
}
