package nl.joelnieuwkoop.bladmuziek.gesture

/** Meet hoe snel de gezichtsherkenning op deze tablet gaat, zodat trage tablets niet vastlopen en de knipoog er toch werkt. */
class Pace {
    private var cost = 0f; private var gap = 0f; private var last = 0L; private var free = 0L

    /** Een trage tablet krijgt na elk beeld even rust; anders blijft er geen rekenkracht over om bladzijden te tekenen. */
    fun skip(now: Long) = now < free
    fun worked(start: Long, end: Long) {
        cost = mix(cost, (end - start).toFloat()); if (last in 1 until start) gap = mix(gap, (start - last).coerceAtMost(1000).toFloat()); last = start
        free = if (cost > 40f) end + (cost * .5f).toLong().coerceAtMost(60) else 0
    }
    private fun mix(a: Float, b: Float) = if (a == 0f) b else a * .8f + b * .2f

    companion object {
        /** Zo lang mag het tussen twee beelden stil zijn terwijl het vasthouden doortelt. */
        fun maxGap(interval: Float) = (interval * 3).toLong().coerceIn(250, 800)
        /** Aantal rustbeelden dat een training van [seconds] minstens moet geven bij [fps] beelden per seconde. */
        fun restFrames(fps: Float, seconds: Float) = (fps * seconds * .6f).toInt().coerceIn(30, 100)
        /** Aantal beelden dat samen een kwart seconde duurt. */
        fun quarter(frames: Int, seconds: Float) = Math.round(frames / seconds * .25f).coerceIn(2, 7)
    }
}
