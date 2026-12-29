package nl.joelnieuwkoop.bladmuziek.gesture

import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import kotlin.jvm.optionals.getOrNull
import kotlin.math.asin
import kotlin.math.atan2

/** Zet een gezichtsmeting om in de kenmerken waarop het persoonlijke model traint. */
object FaceFeatures {
    private val shapes = listOf(
        "eyeBlinkLeft", "eyeBlinkRight", "eyeSquintLeft", "eyeSquintRight", "eyeWideLeft", "eyeWideRight",
        "eyeLookDownLeft", "eyeLookDownRight", "cheekSquintLeft", "cheekSquintRight",
        "browDownLeft", "browDownRight", "browInnerUp", "browOuterUpLeft", "browOuterUpRight",
        "mouthSmileLeft", "mouthSmileRight", "mouthLeft", "mouthRight", "mouthPucker",
        "mouthStretchLeft", "mouthStretchRight", "jawOpen", "jawLeft", "jawRight",
    )
    /** Blendshapes + verschil tussen de ogen + hoofdstand (gier, knik, rol). */
    val size = shapes.size + 2 + 3

    fun from(r: FaceLandmarkerResult): FloatArray? {
        val s = r.faceBlendshapes().getOrNull()?.firstOrNull()?.associate { it.categoryName() to it.score() } ?: return null
        val out = FloatArray(size)
        shapes.forEachIndexed { i, n -> out[i] = s[n] ?: 0f }
        var k = shapes.size
        out[k++] = out[0] - out[1]
        out[k++] = out[2] - out[3]
        // 4x4-matrix, kolom voor kolom opgeslagen.
        r.facialTransformationMatrixes().getOrNull()?.firstOrNull()?.let { m ->
            out[k] = atan2(-m[2], m[10]).takeIf { it.isFinite() } ?: 0f
            out[k + 1] = asin(m[6].coerceIn(-1f, 1f))
            out[k + 2] = atan2(m[1], m[5])
        }
        return out
    }
    fun blinkLeft(f: FloatArray) = f[0]
    fun blinkRight(f: FloatArray) = f[1]
}
