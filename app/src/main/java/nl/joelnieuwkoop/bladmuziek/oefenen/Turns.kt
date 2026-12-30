package nl.joelnieuwkoop.bladmuziek.oefenen

/** Op [ms] in de opname stond bladzijde [page] voor, eventueel een half blad verder. */
data class Turn(val ms: Long, val page: Int, val half: Boolean = false) { fun same(o: Turn) = page == o.page && half == o.half; val place get() = page * 2 + if (half) 1 else 0 }

/** Onthoudt tijdens het spelen wanneer je omslaat. Wat er al stond wordt alleen vervangen op het stuk dat nu voorbijkomt. */
class TurnLearner(var turns: List<Turn>, start: Turn) {
    private var at = start.ms
    init { add(start) }
    fun add(t: Turn) { turns = (turns.filter { it.ms != t.ms } + t).sortedBy { it.ms } }
    /** Ga verder tot [now]. Geeft true als er iets veranderde. Na een sprong begint het op de nieuwe plek opnieuw. */
    fun pass(now: Turn): Boolean {
        val was = turns; val from = at; at = now.ms
        if (now.ms < from || now.ms > from + JUMP) { add(now); return turns != was }
        turns = turns.filterNot { it.ms in from + 1..now.ms }
        if (turns.lastOrNull { it.ms <= now.ms }?.same(now) != true) add(now)
        return turns != was
    }
}

/** Slaat om op de onthouden momenten. Alles is in tijd van de opname, dus het klopt bij elk tempo. */
class TurnFollower {
    private var at = -1L; private var own = false
    /** Je sloeg zelf om: dat gaat voor. */
    fun touched() { own = true }
    fun reset() { at = -1; own = false }
    /** Waar het blad nu heen moet, of null als het goed staat. */
    fun step(turns: List<Turn>, now: Turn): Turn? {
        val was = at; at = now.ms; val t = turns.lastOrNull { it.ms <= now.ms } ?: return null
        val jumped = was < 0 || now.ms < was || now.ms > was + JUMP
        if (!jumped && t.ms <= was) return null
        // Was je de opname al voor, dan niet terugslaan.
        val ahead = !jumped && own && now.place > t.place; own = false
        return t.takeIf { !ahead && !it.same(now) }
    }
}
private const val JUMP = 1500L
