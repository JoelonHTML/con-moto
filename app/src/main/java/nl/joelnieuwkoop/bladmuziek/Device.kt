package nl.joelnieuwkoop.bladmuziek

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlin.math.sqrt

/** Hoeveel geheugen de bladen mogen gebruiken. [ram] = werkgeheugen van de tablet in MB. */
class Budget(ram: Int) {
    /** Een grote tablet (8 GB en meer) krijgt 256 MB, kleinere naar verhouding. Bitmaps tellen niet mee in largeHeap, dus de grens stellen we zelf. */
    val cacheKb = (ram / 28 * 1024).coerceIn(48 * 1024, 256 * 1024)
    val roomy = cacheKb >= 200 * 1024
    /** Android weigert bitmaps boven 100 MB te tekenen; een kleine tablet houdt het veel lager. */
    private val maxBytes = if (roomy) 96L shl 20 else cacheKb * 1024L / 3
    private val maxSide = if (roomy) 8192 else 4096
    /** Welke buurpagina's vast klaargezet worden. */
    val ahead = if (roomy) listOf(1, 2, 3, -1, -2) else if (cacheKb >= 90 * 1024) listOf(1, 2, -1) else listOf(1, -1)
    /** Breedte waarop een scan wordt opgeknapt: daarboven zie je geen verschil meer, en het kost veel rekenwerk. */
    val cleanWidth = if (roomy) 2200 else 1600
    /** Langste kant van een zelf gescand blad: 300 punten per inch op A4, of iets minder. */
    val scanSide = if (roomy) 3508 else 2600

    /** Grootste breedte tot en met [w] waarbij een blad met [ratio] (hoogte / breedte) nog past. */
    fun width(w: Int, ratio: Float): Int = minOf(w.toFloat(), maxSide.toFloat(), maxSide / ratio, sqrt(maxBytes / 4f / ratio)).toInt().coerceAtLeast(1)

    /** Welk deel van de voorraad blijft staan als Android om geheugen vraagt. */
    @Suppress("DEPRECATION")
    fun keep(level: Int): Float = when {
        level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> 0f
        level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> if (roomy) .5f else 0f
        level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> if (roomy) 1f else .3f
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> .3f
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> .6f
        else -> 1f
    }
}

object Device {
    var budget = Budget(12_000); private set
    /** Rustig scherm: geen bewegingen en geen grove voorbeelden, want elk beeld geeft op e-inkt een flits. */
    var calm = false

    fun init(ctx: Context) {
        val m = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        budget = Budget((m.totalMem shr 20).toInt())
    }

    /** Android zegt niet of een scherm e-inkt is; deze merken maken niets anders. Voor de rest is er een schakelaar bij Instellingen. */
    val eink get() = eink(Build.MANUFACTURER, Build.BRAND, Build.MODEL)
    fun eink(maker: String, brand: String, model: String) = listOf(maker, brand).any { it.lowercase() in setOf("onyx", "boyue", "boeye", "haoqing", "hyread") } || model.equals("lenovo sp101fu", true)

    class Mode(val id: Int, val w: Int, val h: Int, val hz: Float)
    /** De snelste stand bij de resolutie van nu; null als er niets te winnen valt. */
    fun fastest(now: Mode, all: List<Mode>): Mode? = all.filter { it.w == now.w && it.h == now.h }.maxByOrNull { it.hz }
}

/** Vraag de hoogste beeldsnelheid die het scherm bij deze resolutie kan. */
fun Activity.askFastest() {
    val d = ContextCompat.getDisplayOrDefault(this); fun of(m: android.view.Display.Mode) = Device.Mode(m.modeId, m.physicalWidth, m.physicalHeight, m.refreshRate)
    val m = Device.fastest(of(d.mode), d.supportedModes.map(::of)) ?: return
    if (window.attributes.preferredDisplayModeId != m.id) window.attributes = window.attributes.apply { preferredDisplayModeId = m.id; preferredRefreshRate = m.hz }
}

/** Stand van het scherm. Van liggend naar omgekeerd liggend verandert er niets aan de configuratie, dus luisteren we naar het scherm zelf. */
@Composable
fun rememberRotation(onChange: () -> Unit = {}): Int {
    val ctx = LocalContext.current; fun now() = ContextCompat.getDisplayOrDefault(ctx).rotation
    var r by remember { mutableIntStateOf(now()) }
    DisposableEffect(ctx) {
        val m = ctx.getSystemService(DisplayManager::class.java)
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) {}
            override fun onDisplayRemoved(id: Int) {}
            override fun onDisplayChanged(id: Int) { r = now(); onChange() }
        }
        m.registerDisplayListener(l, Handler(Looper.getMainLooper())); r = now()
        onDispose { m.unregisterDisplayListener(l) }
    }
    return r
}

/** Voor klokken die echte seconden moeten duren, ook als animaties op de tablet uit staan of sneller lopen. */
object RealTime : MotionDurationScale { override val scaleFactor get() = 1f }
object NoMotion : MotionDurationScale { override val scaleFactor get() = 0f }

/** Niet elke tablet heeft een bestandenkiezer of een app om mee te delen; zonder deze controle sluit de app dan af. */
fun <I> ActivityResultLauncher<I>.open(ctx: Context, input: I) { try { launch(input) } catch (e: android.content.ActivityNotFoundException) { android.widget.Toast.makeText(ctx, "Deze tablet heeft hier geen app voor", android.widget.Toast.LENGTH_LONG).show() } }

/** Staan de Play-diensten van Google op deze tablet? Op die van Huawei en Amazon niet. */
fun hasGoogle(ctx: Context) = runCatching { com.google.android.gms.common.GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(ctx) == com.google.android.gms.common.ConnectionResult.SUCCESS }.getOrDefault(false)
