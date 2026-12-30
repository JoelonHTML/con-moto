package nl.joelnieuwkoop.bladmuziek.gesture

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.sqrt

/** Wat de speler kan doen. NONE = gewoon spelen, knipperen, omlaag kijken. */
enum class Gesture { NONE, NEXT, BACK }

/**
 * Persoonlijk herkenningsmodel: softmax-regressie op genormaliseerde gezichtswaarden.
 * Klein genoeg om in een fractie van een seconde op de tablet te trainen.
 */
class GestureModel(
    private val mean: FloatArray,
    private val std: FloatArray,
    private val weights: Array<FloatArray>, // [klasse][kenmerk + bias]
) {
    val size get() = mean.size

    /** Kans per [Gesture], in volgorde van de enum. */
    fun predict(x: FloatArray): FloatArray {
        require(x.size == size) { "Verwacht $size kenmerken, kreeg ${x.size}" }
        val z = FloatArray(weights.size) { c ->
            var s = weights[c][size]
            for (i in 0 until size) s += weights[c][i] * norm(x, i)
            s
        }
        return softmax(z)
    }

    private fun norm(x: FloatArray, i: Int) = ((x[i] - mean[i]) / std[i]).coerceIn(-6f, 6f)

    fun toJson(): String = JSONObject().apply {
        put("version", VERSION)
        put("mean", arr(mean)); put("std", arr(std))
        put("weights", JSONArray().also { a -> weights.forEach { a.put(arr(it)) } })
    }.toString()

    companion object {
        const val VERSION = 1
        private fun arr(f: FloatArray) = JSONArray().also { a -> f.forEach { a.put(it.toDouble()) } }
        private fun floats(a: JSONArray) = FloatArray(a.length()) { a.getDouble(it).toFloat() }

        fun fromJson(s: String): GestureModel? = runCatching {
            val o = JSONObject(s)
            if (o.getInt("version") != VERSION) return null
            val w = o.getJSONArray("weights")
            GestureModel(floats(o.getJSONArray("mean")), floats(o.getJSONArray("std")), Array(w.length()) { floats(w.getJSONArray(it)) })
        }.getOrNull()

        private fun softmax(z: FloatArray): FloatArray {
            val m = z.max()
            val e = FloatArray(z.size) { exp(z[it] - m) }
            val s = e.sum()
            return FloatArray(z.size) { e[it] / s }
        }

        fun train(samples: List<Pair<FloatArray, Gesture>>, epochs: Int = 400, rate: Float = 0.3f, l2: Float = 0.002f): GestureModel {
            require(samples.isNotEmpty())
            val n = samples[0].first.size
            val classes = Gesture.entries.size
            val mean = FloatArray(n) { i -> samples.map { it.first[i] }.average().toFloat() }
            // Ondergrens: een waarde die bij het trainen toevallig stil stond mag later niet ontploffen.
            val std = FloatArray(n) { i ->
                sqrt(samples.map { (it.first[i] - mean[i]).let { d -> (d * d).toDouble() } }.average()).toFloat().coerceAtLeast(0.03f)
            }
            val xs = samples.map { (x, _) -> FloatArray(n) { ((x[it] - mean[it]) / std[it]).coerceIn(-6f, 6f) } }
            val count = IntArray(classes).also { c -> samples.forEach { c[it.second.ordinal]++ } }
            val present = count.count { it > 0 }
            val w = Array(classes) { FloatArray(n + 1) }
            repeat(epochs) {
                val grad = Array(classes) { FloatArray(n + 1) }
                xs.forEachIndexed { k, x ->
                    val y = samples[k].second.ordinal
                    // Weeg klassen gelijk: er is altijd veel meer 'gewoon spelen' dan knipoog.
                    val weight = 1f / (present * count[y])
                    val p = softmax(FloatArray(classes) { c -> var s = w[c][n]; for (i in 0 until n) s += w[c][i] * x[i]; s })
                    for (c in 0 until classes) {
                        val e = (p[c] - if (c == y) 1f else 0f) * weight
                        for (i in 0 until n) grad[c][i] += e * x[i]
                        grad[c][n] += e
                    }
                }
                for (c in 0 until classes) for (i in 0..n)
                    w[c][i] -= rate * (grad[c][i] + if (i < n) l2 * w[c][i] else 0f)
            }
            return GestureModel(mean, std, w)
        }
    }
}

/** Instellingen die bepalen wanneer een herkend gebaar echt omslaat. */
data class TriggerConfig(val threshold: Float = 0.8f, val holdMs: Long = 250, val cooldownMs: Long = 1200)

/**
 * Maakt van losse beelden een enkele omslag: het gebaar moet [TriggerConfig.holdMs] aanhouden,
 * daarna geldt een pauze en moet het gezicht eerst weer ontspannen zijn.
 */
class GestureTrigger(var config: TriggerConfig = TriggerConfig()) {
    private var current = Gesture.NONE
    private var since = 0L
    private var lastSeen = 0L
    private var blockedUntil = 0L
    private var needsRelease = false

    /** Voortgang van het vasthouden, 0..1, voor het bolletje in beeld. */
    var progress = 0f; private set

    fun onFrame(p: FloatArray, now: Long): Gesture? {
        // Gat in de beelden (gezicht kwijt, haperende camera): telt niet als vasthouden.
        if (now - lastSeen > maxGap) reset()
        lastSeen = now
        val best = Gesture.entries.maxBy { p[it.ordinal] }
        val seen = if (best != Gesture.NONE && p[best.ordinal] >= config.threshold) best else Gesture.NONE
        if (seen == Gesture.NONE) {
            current = Gesture.NONE; progress = 0f; needsRelease = false
            return null
        }
        if (needsRelease || now < blockedUntil) { progress = 0f; current = Gesture.NONE; return null }
        if (seen != current) { current = seen; since = now }
        progress = ((now - since).toFloat() / config.holdMs).coerceIn(0f, 1f)
        if (now - since < config.holdMs) return null
        blockedUntil = now + config.cooldownMs
        needsRelease = true
        current = Gesture.NONE; progress = 0f
        return seen
    }

    fun reset() { current = Gesture.NONE; progress = 0f }

    /** Hoeveel milliseconden er hooguit tussen twee beelden mag zitten; ruimer op een trage tablet, zie [Pace]. */
    var maxGap = 250L
}
