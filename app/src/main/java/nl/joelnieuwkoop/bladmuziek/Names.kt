package nl.joelnieuwkoop.bladmuziek

/** Wat er uit een bestandsnaam te halen is. De naam zelf blijft bewaard; dit is alleen hoe hij getoond wordt. */
data class Named(val number: String?, val title: String, val part: String?, val by: String?) {
    val sub get() = listOfNotNull(part, by).joinToString(", ")
    /** Volgorde in een programma: 11.2 komt na 11.1 en voor 12. */
    val order: Int get() = number?.split(".")?.let { it[0].toInt() * 100 + (it.getOrNull(1)?.toInt() ?: 0) } ?: Int.MAX_VALUE
}

object Names {
    private val leading = Regex("""^(\d{1,2})(?:[ .](\d))?\s+(?:-\s+)?(?=\D)""")
    private val partIn = Regex("""\((\d{1,2})\s*[- ]\s*([^)]*)\)?""")
    private val article = Regex("""^(.*), (De|Het|Een|The|A)$""", RegexOption.IGNORE_CASE)

    fun of(raw: String): Named {
        var s = raw.trim()
        s = s.replace(Regex("""\s+\d{10,}$"""), "")                       // tijdstempel van een download
        val n = leading.find(s); val number = n?.let { it.groupValues[1] + if (it.groupValues[2].isEmpty()) "" else ".${it.groupValues[2]}" }
        if (n != null) s = s.substring(n.range.last + 1)
        var part: String? = null; var extra = ""
        partIn.find(s)?.let { m ->
            part = instrument(m.groupValues[2])
            extra = s.substring(m.range.last + 1).replace(Regex("""^-\d+|\bkopie\b"""), "").trim()
            s = s.substring(0, m.range.first)
        }
        if (' ' !in s.trim() && s.count { it == '-' } >= 2) s = s.replace('-', ' ')
        val bits = s.split(Regex("""\s{2,}|\s+-\s+""")).map { it.trim(' ', '-') }.filter { it.isNotEmpty() }.toMutableList()
        if (bits.size > 1 && bits.drop(1).none { b -> b.any(Char::isLetter) }) { val t = bits.joinToString(" "); bits.clear(); bits += t }
        // 'Zanger - Een lied met woorden' en 'Lied 123 - Een ander lied': eerst de bron, dan de titel.
        if (bits.size > 1 && (bits[0].none(Char::isLetter) || Regex("""^(opw\w*|gezang|psalm|lied)\.? \d+$""", RegexOption.IGNORE_CASE).matches(bits[0]) ||
                (' ' !in bits[0] && bits[1].count { it == ' ' } >= 2 && !bits[1].startsWith("arr", true)))) bits.add(1, bits.removeAt(0))
        var title = bits.firstOrNull() ?: raw.trim()
        article.find(title)?.let { title = "${it.groupValues[2]} ${it.groupValues[1]}" }
        title = title.replaceFirstChar { it.uppercase() }
        val by = (bits.drop(1) + extra).filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { null }
        return Named(number, title, part, by)
    }

    /** De titel zonder het nummer ervoor. */
    fun rest(s: String) = s.trim().let { t -> leading.find(t)?.let { t.substring(it.range.last + 1) } ?: t }

    /** Wat iemand zelf invult bij "Stuk aanpassen". De bestandsnaam blijft staan zolang het nummer hetzelfde is. */
    fun edit(s: Score, title: String, by: String, part: String, folder: String): Score { val now = s.named; val t = title.trim().ifEmpty { full(now) }; val number = of(t).number
        return s.copy(title = if (number == now.number) s.title else t, name = if (t == full(now)) s.name else rest(t),
            by = if (number != now.number || by.trim() != now.by.orEmpty()) by.trim() else s.by, part = if (number != now.number || part.trim() != now.part.orEmpty()) part.trim() else s.part, folder = folder.trim()) }
    fun full(n: Named) = listOfNotNull(n.number, n.title).joinToString(" ")

    internal fun instrument(s: String): String? {
        val l = s.lowercase()
        return when {
            "xylo" in l -> "Xylofoon"; "vibra" in l || "vibes" in l -> "Vibrafoon"; "klok" in l || "glock" in l -> "Klokkenspel"
            "chime" in l -> "Chimes"; "marimba" in l -> "Marimba"; "mall" in l -> "Mallets"; "timp" in l || "pauk" in l -> "Pauken"
            "synth" in l -> "Synthesizer"; "perc" in l -> "Percussie"
            else -> s.trim().replaceFirstChar { it.uppercase() }.ifEmpty { null }
        }
    }
}

/** Een speelvolgorde: een map met genummerde stukken, of een zelfgemaakte lijst. */
data class Program(val id: String, val name: String, val folder: String, val scores: List<Score>, val setlist: Setlist?)

object Programs {
    fun all(scores: List<Score>, setlists: List<Setlist>): List<Program> {
        val own = setlists.map { l -> val s = l.scores.mapNotNull { id -> scores.firstOrNull { it.id == id } }; Program(l.id, l.name, s.firstOrNull()?.folder ?: "", s, l) }
        val auto = scores.filter { it.folder.isNotEmpty() }.groupBy { it.folder }.filter { (_, l) -> l.size >= 3 && l.count { Names.of(it.title).number != null } * 2 >= l.size }
            .map { (f, l) -> Program("map:$f", f.substringAfterLast(" / "), f, l.sortedWith(compareBy({ it.named.order }, { it.title.lowercase() })), null) }
        return own + auto.sortedBy { it.name.lowercase() }
    }
}
