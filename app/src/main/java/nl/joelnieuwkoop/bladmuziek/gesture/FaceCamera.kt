package nl.joelnieuwkoop.bladmuziek.gesture

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ExperimentalLensFacing
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.annotation.OptIn as CameraOptIn

/** Welke camera het gezicht volgt en wat er aan de hand is als dat niet lukt. */
object FaceCamera {
    class Choice(val selector: CameraSelector, val external: Boolean)

    /** De frontcamera, en anders een losse usb-camera. De achtercamera kijkt de verkeerde kant op. */
    @CameraOptIn(ExperimentalLensFacing::class)
    fun choose(p: ProcessCameraProvider): Choice? =
        if (runCatching { p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)) Choice(CameraSelector.DEFAULT_FRONT_CAMERA, false)
        else p.availableCameraInfos.firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_EXTERNAL }?.let { Choice(it.cameraSelector, true) }

    /** Is er iets om een gezicht mee te zien? Vraagt geen toestemming en zet niets aan. */
    fun exists(ctx: Context): Boolean = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT) || runCatching {
        val m = ctx.getSystemService(CameraManager::class.java)
        m.cameraIdList.any { m.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK }
    }.getOrDefault(false)

    const val NONE = "Deze tablet heeft geen camera die jou kan zien"

    /** Uitleg bij een camera die niet (meer) werkt; null als er niets mis is. */
    fun trouble(code: Int?): String? = when (code) {
        null -> null
        CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Een andere app gebruikt de camera"
        CameraState.ERROR_CAMERA_DISABLED -> "De camera staat op deze tablet uit"
        CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> "Zet Niet storen uit, dan kan de camera aan"
        CameraState.ERROR_CAMERA_REMOVED -> "De camera is losgekoppeld"
        CameraState.ERROR_OTHER_RECOVERABLE_ERROR -> null
        else -> "De camera doet het nu niet"
    }
}
