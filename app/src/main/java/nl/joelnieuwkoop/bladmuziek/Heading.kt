package nl.joelnieuwkoop.bladmuziek

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Wat er boven aan het blad staat. Leeg betekent: niet gevonden. */
data class Heading(val title: String?, val by: String?, val part: String?) {
    companion object {
        private val music = Regex("""^\W*(allegr|moderat|andant|adagi|maestos|vivac|largo|lento|presto|slow|fast|swing|driving|gently|rubato|rit\b|tempo|q ?=|j ?=)|= ?c?a?\.? ?\d{2,3}""")
        private val chord = Regex("""^[A-G][#b♯♭]?(m|mi|min|maj|sus|add|dim|aug|\d|/|\(|$)[^ ]{0,9}( [A-G][#b♯♭]?\S{0,8})*$""")
        private val from = Regex("""^\W*(selections? from|music from|main theme|from\b|as performed|as recorded|van de cd|uit de|recorded|leadsheet|lead sheet|for beginner|for (concert|band|choir)|scored|transcribed|feature|liedboek|gezang \d|psalm \d+$|opwekking \d+$|\d+ cop)|musescore""")
        private val maker = Regex("""^\W*((words|lyrics|tekst|text|paroles)( and|,| en| und| et| &) ?(music|muziek|musik|musique)|music|muziek|musik|musique|melodie|melody|composed|comp(onist)?|componist|composer|tune)\b\.?\s*(by|van|von|par|:|de)?\s*:?\s*""", RegexOption.IGNORE_CASE)
        private val lyric = Regex("""^\W*((dutch|english|nederlandse?|original)\s)?(words|lyrics|tekst|text|paroles|vertaling|nederlands|translation)\b""")

        private val instrument = Regex("""mallet|vibra|vibes|xylo|marimba|glock|klokken|chime|timp|pauk|perc|synth|drum|triang|\bbells|sax|clarin|klarin|flute|fluit|hobo|oboe|trump|tromp|\bhorn|hoorn|tuba|trombone|cornet|bugel|flugel|euphon|bariton|fagot|bassoon|piano|orgel|\borgan\b|git(aa|a)r|guitar|viool|violin|cello|sopra|\balt|tenor|keyb|\bzang\b|voice|vocals""")
        private val club = Regex("""\b.?anfar.?\b|\bharmonie\b|brass ?band|orkest|orchestra""")
        private val nobody = Regex("""onbekend|unknown|publiek|anoniem""", RegexOption.IGNORE_CASE)
        private val sung = Regex("""[a-z] ?- [a-z]""")
        private val by = Regex("""^\W*(arr(anged|angement)?|bewerkt|bewerking)\b\.?:?\s*(for [^:]*?(band|orchestra|piano))?\s*(by|door|:)?\s*:?\s*""", RegexOption.IGNORE_CASE)

        /** Leest titel, maker en partij uit de woorden van de eerste bladzijde van [w] bij [h] punten. */
        fun read(words: List<Word>, w: Int, h: Int): Heading { val whole = one(words, w.toFloat(), h); if (w < h * 1.2f) return whole.first
            // Twee bladzijden naast elkaar in een pdf: dan staat de titel boven de linker, groter dan alles rond de vouw.
            val left = one(words.filter { it.x1 < w * .52f }, w / 2f, h); return if (left.second > whole.second * 1.1f) left.first else whole.first }

        private fun letters(s: String) = s.count(Char::isLetter)
        private fun one(words: List<Word>, w: Float, h: Int): Pair<Heading, Float> {
            val all = Blurb.lines(words); val stamps = all.filter { Blurb.society.containsMatchIn(it.low) }.toMutableList(); var k = 0
            // Wat vlak onder of boven 'Muziekvereniging' staat hoort bij hetzelfde stempel, zoals de naam en de plaats.
            while (k < stamps.size) { val a = stamps[k++]; for (l in all) if (l !in stamps && min(a.x1, l.x1) > max(a.x0, l.x0) && abs(a.cy - l.cy) < 5f * min(a.t, l.t) && l.t < a.t * 1.6f && l.t > a.t * .7f && !Blurb.arranger.containsMatchIn(l.low) && !Blurb.composer.containsMatchIn(l.low)) stamps += l }
            val head = all.filter { abs(it.angle) < 8 && it.cy < h * .25f && letters(it.text) >= 3 && letters(it.text) * 2 > it.text.count { c -> c != ' ' } && Blurb.score(it.low, it.tokens) < 3 && it !in stamps }
            fun mid(l: Blurb.Line) = (l.x0 + l.x1) / 2 / w
            val able = head.filter { l -> val c = mid(l); c in .3f..(.7f) && l.x0 < w * .6f && !Blurb.arranger.containsMatchIn(l.low) && !Blurb.composer.containsMatchIn(l.low) && !from.containsMatchIn(l.low) && !music.containsMatchIn(l.low) && !chord.matches(l.text.trim()) && !lyric.containsMatchIn(l.low) && !sung.containsMatchIn(l.text) && (l.words.size < 3 || l.text.any(Char::isUpperCase)) && letters(instrument.replace(l.low, "")) >= 4 }
            val big = able.maxByOrNull { it.t * (1 - abs(mid(it) - .5f)) } ?: return Heading(null, maker(head, h * .1f, h, w), part(head, h * .1f, h, w)) to 0f
            // Een lange titel loopt over twee regels van dezelfde grootte.
            val title = able.filter { it === big || (it.t > big.t * .72f && it.t < big.t * 1.25f && abs(it.cy - big.cy) < big.t * 5f && abs(mid(it) - mid(big)) < .1f) }.sortedBy { it.cy }.joinToString(" ") { it.text }
            return Heading(neat(title), maker(head.filter { it !== big }, big.cy, h, w), part(head.filter { it !== big }, big.cy, h, w)) to big.t
        }

        /** Rechts onder de titel staat wie het schreef; de arrangeur telt alleen als er niemand anders staat. */
        private fun maker(head: List<Blurb.Line>, y: Float, h: Int, w: Float): String? {
            val right = head.filter { l -> (l.x0 + l.x1) / 2 / w > .62f && l.x1 / w > .74f && l.cy < y + h * .1f && letters(l.text) >= 5 && !music.containsMatchIn(l.low) && !from.containsMatchIn(l.low) && !chord.matches(l.text.trim()) && !club.containsMatchIn(l.low.replace(by, "")) }.sortedBy { it.cy }
            val own = right.filter { !Blurb.arranger.containsMatchIn(it.low) && !Blurb.play.containsMatchIn(it.low) }
            val l = own.firstOrNull { maker.containsMatchIn(it.text) } ?: own.firstOrNull { !lyric.containsMatchIn(it.low) } ?: right.firstOrNull { Blurb.arranger.containsMatchIn(it.low) } ?: return null
            val arr = Blurb.arranger.containsMatchIn(l.low)
            val name = (if (arr) by else maker).replace(l.text, "").replace(Regex("^[a-z] (?=[A-Z])"), "").replace(Regex("""\s?/\s?"""), " / ").trim(' ', ',', '.', ':', '-', '|', '(', ')', '/')
            if (letters(name) < 4 || name.length > 60 || name.any { it.isDigit() || it in ";:=<>|" } || !name.first().isUpperCase() || nobody.matches(name)) return null
            return (if (arr) "arr. " else "") + if (name.count(Char::isUpperCase) > letters(name) * .8f) neat(name) else name
        }
        private fun part(head: List<Blurb.Line>, y: Float, h: Int, w: Float): String? =
            head.filter { it.x0 / w < .25f && it.cy < y + h * .09f && it.text.length <= 40 && instrument.containsMatchIn(it.low) && !Blurb.arranger.containsMatchIn(it.low) && !Blurb.composer.containsMatchIn(it.low) && !music.containsMatchIn(it.low) }.minByOrNull { it.cy }
                ?.let { Names.instrument(it.text.replace(Regex("""\([^)]*\)?"""), "").trim(' ', '.', ',', ':')) }

        private val small = setOf("de", "het", "een", "van", "in", "op", "en", "te", "of", "the", "a", "an", "and", "to", "for", "on", "at", "with", "der", "die", "und", "la", "le", "et", "des", "du", "voor", "met", "uit", "aan", "bij")
        /** SCHREEUWENDE LETTERS worden gewone; gewone letters blijven zoals ze zijn. */
        internal fun neat(s: String): String { val t = s.replace(Regex("""\s+"""), " ").trim(' ', '.', ',', ':', '|', '_', '~'); if (t.count(Char::isUpperCase) <= letters(t) * .7f) return t
            return t.lowercase().split(' ').mapIndexed { i, q -> if (i > 0 && q in small) q else { q.indices.joinToString("") { k -> if (q[k].isLetter() && (k == 0 || q[k - 1] == '-' || q[k - 1] == '"' || q[k - 1] == '(')) q[k].uppercase() else q[k].toString() } } }.joinToString(" ") }

        private fun bare(s: String) = Blurb.plain(s).filter { it.isLetterOrDigit() }
        /** Hoeveel twee namen op elkaar lijken, 0..1, ongeacht hoofdletters en leestekens. */
        internal fun like(a: String, b: String): Float { val x = bare(a); val y = bare(b); if (x.isEmpty() || y.isEmpty()) return 0f
            var p = IntArray(y.length + 1) { it }
            for (i in 1..x.length) { val q = IntArray(y.length + 1); q[0] = i; for (j in 1..y.length) q[j] = min(min(q[j - 1], p[j]) + 1, p[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1); p = q }
            return 1 - p[y.length] / max(x.length, y.length).toFloat() }
        private fun words(s: String) = Blurb.plain(s).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.joinToString(" ")
        /** Het langste stuk dat in beide staat. */
        private fun common(a: String, b: String): Int { var best = 0; var p = IntArray(b.length + 1); for (i in 1..a.length) { val q = IntArray(b.length + 1); for (j in 1..b.length) if (a[i - 1] == b[j - 1]) { q[j] = p[j - 1] + 1; best = max(best, q[j]) }; p = q }; return best }
        /** Is [short] alleen het begin van [full], zoals 'baby' van een langere naam? */
        private fun grown(short: String, full: String): Boolean { val a = bare(short); val b = bare(full); return a.length >= 4 && words(short).count { it == ' ' } <= 2 && b.startsWith(a) && b.length - a.length in 3..14 }
        private val empty = Regex("""^(gescand|scan|img|image|document|naamloos|untitled|noname|bladmuziek|download|file)?[\s\d._()-]*(kopie|copy)?[\s\d._()-]*$""", RegexOption.IGNORE_CASE)
    }

    /**
     * Wat hiervan iets toevoegt aan [now], de naam uit het bestand. Staat er al een maker of partij, dan blijft die.
     * Lijken de titels op elkaar, dan wint de bestandsnaam: daar zitten geen leesfouten in.
     */
    fun adds(now: Named): Heading {
        val t = title?.takeIf { val a = bare(it); val b = bare(now.title); when {
            empty.matches(now.title) || grown(now.title, it) -> true
            now.number != null -> false   // een programmastuk heeft al een verzorgde naam
            a.length < 6 || like(it, now.title) > .72f -> false
            // De bestandsnaam bevat de titel met van alles erachter.
            " ${words(it)} " in " ${words(now.title)} " -> b.length > a.length * 1.3f
            else -> common(a, b) < min(a.length, b.length) * .7f } }
        return Heading(t, by.takeIf { now.by == null }, part.takeIf { now.part == null })
    }
    /** Mag deze titel zonder vragen de naam vervangen? Alleen als de bestandsnaam niets zegt, of er maar een stukje van is. */
    fun sure(now: Named) = title != null && (empty.matches(now.title) || grown(now.title, title))
    val nothing get() = title == null && by == null && part == null
}
