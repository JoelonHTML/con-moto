package nl.joelnieuwkoop.bladmuziek.gesture

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.util.Log
import android.util.Size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.joelnieuwkoop.bladmuziek.write
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Verbindt camera, persoonlijk model en omslaan. Alle zichtbare toestand leeft op de hoofdthread. */
class WinkController(private val ctx: Context, private val size: Size = Size(1280, 720)) {
    private val prefs = ctx.getSharedPreferences("knipoog", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val modelFile = AtomicFile(File(ctx.filesDir, "knipoog-model.json"))
    private val sampleFile = AtomicFile(File(ctx.filesDir, "knipoog-metingen.json"))
    private var tracker: FaceTracker? = null
    private val trigger = GestureTrigger()
    private val recent = ArrayDeque<Pair<Long, FloatArray>>()

    var model by mutableStateOf(runCatching { GestureModel.fromJson(modelFile.readFully().decodeToString()) }.getOrNull()?.takeIf { it.size == FaceFeatures.size }); private set
    var enabled by mutableStateOf(prefs.getBoolean("aan", true)); private set
    var config by mutableStateOf(TriggerConfig(prefs.getFloat("drempel", .8f), prefs.getLong("vast", 250), prefs.getLong("pauze", 1200))); private set
    var face by mutableStateOf(false); private set
    var blinkLeft by mutableFloatStateOf(0f); private set
    var blinkRight by mutableFloatStateOf(0f); private set
    var progress by mutableFloatStateOf(0f); private set
    var error by mutableStateOf<String?>(null); private set
    var fps by mutableFloatStateOf(0f); private set

    var onGesture: ((Gesture) -> Unit)? = null
    /** Tijdens het trainen gaan metingen hierheen en wordt er niet omgeslagen. */
    var recorder: ((FloatArray?) -> Unit)? = null
    private var lastTs = 0L

    init { trigger.config = config }

    fun changeEnabled(on: Boolean) { enabled = on; prefs.edit().putBoolean("aan", on).apply() }
    fun changeConfig(c: TriggerConfig) {
        config = c; trigger.config = c
        prefs.edit().putFloat("drempel", c.threshold).putLong("vast", c.holdMs).putLong("pauze", c.cooldownMs).apply()
    }

    fun start(owner: LifecycleOwner, rotation: Int) {
        if (tracker != null) return
        error = null; trigger.reset(); recent.clear()
        tracker = FaceTracker(ctx, { f, ts -> main.post { frame(f, ts) } }, { main.post { error = it } }, size).also { it.start(owner, rotation) }
    }
    fun rotate(rotation: Int) { tracker?.setRotation(rotation) }
    fun stop() { tracker?.close(); tracker = null; face = false; progress = 0f; blinkLeft = 0f; blinkRight = 0f; error = null; lastTs = 0; fps = 0f }

    private fun frame(f: FloatArray?, ts: Long) {
        if (tracker == null) return
        if (lastTs in 1 until ts && ts - lastTs < 2000) { fps = if (fps == 0f) 1000f / (ts - lastTs) else fps * .9f + 1000f / (ts - lastTs) * .1f; trigger.maxGap = Pace.maxGap(1000 / fps) }
        lastTs = ts
        face = f != null
        recorder?.let { it(f) }
        if (f == null) { progress = 0f; trigger.reset(); return }
        blinkLeft = FaceFeatures.blinkLeft(f); blinkRight = FaceFeatures.blinkRight(f)
        recent.addLast(ts to f)
        while (recent.isNotEmpty() && ts - recent.first().first > 1200) recent.removeFirst()
        if (recorder != null) return
        val m = model ?: return
        val g = trigger.onFrame(m.predict(f), ts)
        progress = trigger.progress
        if (g != null) { lastTrigger = recent.filter { ts - it.first <= config.holdMs + 60 }.map { it.second }; onGesture?.invoke(g) }
    }

    private var lastTrigger: List<FloatArray> = emptyList()

    /** 'Dat was geen knipoog': de laatste beelden tellen voortaan als gewoon spelen. */
    suspend fun learnFromMistake() {
        val wrong = lastTrigger; if (wrong.isEmpty()) return
        lastTrigger = emptyList()
        val all = withContext(Dispatchers.IO) { loadSamples() }
        if (all.isEmpty()) return
        // Zwaarder laten meetellen dan een enkel los beeld uit de training.
        val extra = wrong.flatMap { f -> List(3) { f to Gesture.NONE } }
        fit(all + extra)
    }

    suspend fun fit(samples: List<Pair<FloatArray, Gesture>>) {
        val m = withContext(Dispatchers.Default) { GestureModel.train(samples) }
        withContext(Dispatchers.IO) {
            sampleFile.write(JSONArray(samples.map { (f, g) -> JSONObject().put("g", g.name).put("f", JSONArray(f.map { Math.round(it * 1e4) / 1e4 })) }).toString())
            modelFile.write(m.toJson())
        }
        trigger.reset(); model = m
    }

    private fun loadSamples(): List<Pair<FloatArray, Gesture>> = runCatching {
        val a = JSONArray(sampleFile.readFully().decodeToString())
        List(a.length()) { i -> a.getJSONObject(i).let { o -> o.getJSONArray("f").let { f -> FloatArray(f.length()) { f.getDouble(it).toFloat() } } to Gesture.valueOf(o.getString("g")) } }
    }.onFailure { Log.w("Wink", "geen metingen", it) }.getOrDefault(emptyList())
}
