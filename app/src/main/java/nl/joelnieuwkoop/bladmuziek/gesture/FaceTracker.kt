package nl.joelnieuwkoop.bladmuziek.gesture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import java.util.concurrent.Executors

/**
 * Volgt het gezicht met de frontcamera. Beelden worden alleen in het geheugen verwerkt en nooit bewaard.
 * [onFace] komt op een achtergrondthread binnen; null betekent: geen gezicht in beeld.
 */
class FaceTracker(
    private val context: Context,
    private val onFace: (FloatArray?, Long) -> Unit,
    private val onError: (String?) -> Unit,
    private val size: Size = Size(1280, 720),
) {
    private val executor = Executors.newSingleThreadExecutor()
    private var landmarker: FaceLandmarker? = null
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    @Volatile private var closed = false
    private var lastTs = 0L
    private val pace = Pace(); private var gpu = false; private var broken = 0; @Volatile private var dead = false
    private var external = false; private var info: CameraInfo? = null
    private val state = Observer<CameraState> { s -> if (s.type == CameraState.Type.OPEN) { if (!dead) onError(null) } else FaceCamera.trouble(s.error?.code)?.let(onError) }

    fun start(owner: LifecycleOwner, rotation: Int) {
        executor.execute {
            landmarker = create(Delegate.GPU)?.also { gpu = true } ?: create(Delegate.CPU)
            check()
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (closed) return@addListener
            runCatching {
                val p = future.get().also { provider = it }
                val cam = FaceCamera.choose(p) ?: run { onError(FaceCamera.NONE); return@runCatching }; external = cam.external
                val a = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setTargetRotation(turned(rotation))
                    .build().also { analysis = it }
                a.setAnalyzer(executor, ::analyze)
                info = p.bindToLifecycle(owner, cam.selector, a).cameraInfo.also { it.cameraState.observe(owner, state) }
            }.onFailure { Log.e(TAG, "camera", it); onError("De camera kon niet starten") }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Bij draaien van de tablet, zodat het gezicht rechtop bij het model aankomt. */
    fun setRotation(rotation: Int) { analysis?.targetRotation = turned(rotation) }
    /** Een losse camera draait niet mee met de tablet. */
    private fun turned(rotation: Int) = if (external) Surface.ROTATION_0 else rotation

    private fun check() { if (landmarker == null) { dead = true; onError("Gezichtsherkenning kon niet starten") } }
    private fun create(delegate: Delegate): FaceLandmarker? = runCatching {
        FaceLandmarker.createFromOptions(context, FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").setDelegate(delegate).build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumFaces(1)
            .setOutputFaceBlendshapes(true)
            .setOutputFacialTransformationMatrixes(true)
            .build())
    }.onFailure { Log.w(TAG, "landmarker $delegate", it) }.getOrNull()

    private fun analyze(image: ImageProxy) {
        image.use {
            val lm = landmarker ?: return
            val began = SystemClock.elapsedRealtime(); if (closed || pace.skip(began)) return
            val ts = it.imageInfo.timestamp / 1_000_000
            if (ts <= lastTs) return
            lastTs = ts
            runCatching {
                val raw = it.toBitmap()
                val deg = it.imageInfo.rotationDegrees
                val bmp = if (deg == 0) raw else
                    Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
                // Niet gespiegeld en alleen gedraaid: 'links' is dus in elke stand echt het linkeroog van de speler.
                onFace(FaceFeatures.from(lm.detectForVideo(BitmapImageBuilder(bmp).build(), ts)), ts)
                broken = 0
            }.onFailure { e -> Log.w(TAG, "beeld", e)
                // Sommige grafische chips starten wel maar rekenen niet: dan verder op de gewone processor.
                if (gpu && ++broken == 5) { gpu = false; runCatching { lm.close() }; landmarker = create(Delegate.CPU); check() } }
            pace.worked(began, SystemClock.elapsedRealtime())
        }
    }

    fun close() {
        closed = true
        info?.cameraState?.removeObserver(state)
        analysis?.let { a -> a.clearAnalyzer(); provider?.unbind(a) }
        executor.execute { landmarker?.close(); landmarker = null }
        executor.shutdown()
    }
    private companion object { const val TAG = "FaceTracker" }
}
