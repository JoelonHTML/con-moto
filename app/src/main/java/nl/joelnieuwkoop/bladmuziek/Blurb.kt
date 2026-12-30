package nl.joelnieuwkoop.bladmuziek

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Een gelezen woord: [x0]..[y1] is het rechte vak eromheen in pixels van de pagina, [angle] de draaiing in graden, [line] de regel. */
class Word(val text: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val angle: Float, val line: Int)

/**
 * Zoekt tekst boven en onder aan de pagina die niets met spelen te maken heeft: copyright, uitgever, bestelnummers,
 * webadressen, stempels, cd-reclame en opdrachten. Alleen wat aan woorden te herkennen is gaat weg; bij twijfel blijft het staan.
 */
object Blurb {
    /** Te wissen vlakken (x0,y0,x1,y1) die precies om de inkt van de overbodige tekst passen. [keep]: titel, partij en componist als die bekend zijn. */
    fun remove(words: List<Word>, staves: List<ScanFix.Staff>, level: ByteArray, w: Int, h: Int, page: Int, keep: List<String> = emptyList()): List<FloatArray> {
        val all = lines(words); val out = find(all, staves, w, h, page, keep)
        return if (out.isEmpty()) emptyList() else cover(out, all, staves, level, w, h)
    }

    /** Waarom een regel weg mag. STAMP en BOX nemen ook hun kader mee. */
    internal enum class Why { TEXT, CODE, STAMP, BOX }

    /** Een regel in zijn eigen richting: midden [cx],[cy], halve lengte [l] en halve hoogte [t]. */
    internal class Line(val words: List<Word>) {
        val text = words.joinToString(" ") { it.text }
        val low = plain(text); val tokens = low.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        val angle: Float = words.maxBy { it.text.length }.angle
        private val c = cos(Math.toRadians(angle.toDouble())).toFloat(); private val s = sin(Math.toRadians(angle.toDouble())).toFloat()
        val cx: Float; val cy: Float; val l: Float; val t: Float
        val x0 = words.minOf { it.x0 }; val y0 = words.minOf { it.y0 }; val x1 = words.maxOf { it.x1 }; val y1 = words.maxOf { it.y1 }
        var why: Why? = null; var mark = false   // hoort bij het beeldmerk van een uitgever
        init {
            // Uit het rechte vak en de hoek volgt de echte hoogte van de letters.
            val hs = words.filter { it.text.length > 1 }.ifEmpty { words }.map { q -> val bw = q.x1 - q.x0; val bh = q.y1 - q.y0; val a = abs(c); val b = abs(s); val d = a * a - b * b
                if (abs(d) > .25f) max(4f, (bh * a - bw * b) / d) else min(bw, bh) / 2 }.sorted()
            t = hs[hs.size / 2] / 2
            var u0 = Float.MAX_VALUE; var u1 = -Float.MAX_VALUE; var v0 = u0; var v1 = u1
            for (q in words) { val mx = (q.x0 + q.x1) / 2; val my = (q.y0 + q.y1) / 2; val u = mx * c + my * s; val v = my * c - mx * s
                val bw = q.x1 - q.x0; val bh = q.y1 - q.y0; val half = max(t, (if (abs(c) >= abs(s)) (bw - 2 * t * abs(s)) / max(.5f, abs(c)) else (bh - 2 * t * abs(c)) / abs(s)) / 2)
                u0 = min(u0, u - half); u1 = max(u1, u + half); v0 = min(v0, v - t); v1 = max(v1, v + t) }
            val u = (u0 + u1) / 2; val v = (v0 + v1) / 2; cx = u * c - v * s; cy = u * s + v * c; l = (u1 - u0) / 2
        }
        fun along(x: Float, y: Float) = (x - cx) * c + (y - cy) * s
        fun across(x: Float, y: Float) = (y - cy) * c - (x - cx) * s
        fun has(x: Float, y: Float, pu: Float, pv: Float) = abs(along(x, y)) <= l + pu && abs(across(x, y)) <= t + pv
    }

    /** Woorden per regel; een groot gat splitst, want links en rechts staat vaak iets heel anders. */
    internal fun lines(words: List<Word>): List<Line> = words.groupBy { it.line }.values.flatMap { g ->
        val a = Math.toRadians(g.maxBy { it.text.length }.angle.toDouble()); val c = cos(a); val s = sin(a)
        val o = g.sortedBy { (it.x0 + it.x1) * c + (it.y0 + it.y1) * s }; val high = Line(g).t * 2; val out = ArrayList<List<Word>>(); var part = arrayListOf(o[0])
        for (i in 1 until o.size) { val p = o[i - 1]; val q = o[i]; val gap = if (abs(c) > .7) max(q.x0 - p.x1, p.x0 - q.x1) else max(q.y0 - p.y1, p.y0 - q.y1)
            if (gap > high * 1.6f) { out += part; part = arrayListOf(q) } else part.add(q) }
        out += part; out.map(::Line) }

    // ---- woorden ----

    internal fun plain(s: String) = Normalizer.normalize(s.lowercase().replace("ß", "ss").replace("æ", "ae").replace("œ", "oe"), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

    /** Woorden die op een uitgever of rechten wijzen, met hun gewicht; 3 samen is genoeg. */
    private val weights = HashMap<String, Int>().apply {
        fun put(n: Int, s: String) = s.split(" ").forEach { put(it, n) }
        put(3, "copyright copyrighted voorbehouden vorbehalten photocopying photocopy photocopies fotokopieren fotokopie fotokopien photocopie fotocopie fotocopieren photoprint fotoprint musikverlag musikverlage muziekuitgave muziekuitgaven muziekuitgeverij musikverlags gewidmet dedicated opgedragen dedicato commissioned downloaded gedownload")
        put(2, "publishing publishers publisher published publications publication publikation uitgever uitgevers uitgeverij uitgave uitgegeven verlag verlags editeur editeurs editore editori edizioni editions edition edicion permission toestemming genehmigung erlaubnis autorisation autorizzazione authorized authorised autorisierte geautoriseerde geautoriseerd autorisee reproduced reproduction reproduzione vervielfaltigung verveelvoudigd prohibited forbidden verboden verboten interdite interdit vietata vietato reserved reserves riservati licensed licence license licentie lizenz gelicenseerd administered administrated administrated admin distributed gmbh bvba ltd limited incorporated recording aufnahme enregistrement opname registrazione illegal agents unauthorized unauthorised droits diritti kopieren kopien copying musescore")
        put(1, "music musik muziek musique musica rights rechte rechten right international secured company inc corp bv nv llc co kg srl ag songs productions legal lending hiring sole holland nederland netherlands belgium belgie belgique usa uk tous copy copies cd entertainment world worldwide countries written prior arrangement postbus")
        put(2, "chappell bernaerts molenaar haske beriato bronsheim gobelin tierolff boosey hawkes schott ricordi peermusic scherzando rundel emi sony bmg warner faber curnow bertelsmann leduc henle musicnotes polygram")
    }
    private val long = weights.keys.filter { it.length >= 7 }.groupBy { it[0] }
    /** Het adres van een uitgever, ook met een leesfout in het woord. */
    private val address = Regex("""\bpos.?.?bus\s?\d|\bpostfach\s?\d|\bboite postale\s?\d""")
    private val url = Regex("""www\s?\.|https?:|@\s?\w+|(?<![a-z])[a-z0-9-]{3,}\.\s?(com|nl|net|org|eu|info)(?![a-z])|(?<![a-z])[a-z0-9-]{6,}\.(be|de|fr|it|ch|at|co\.uk)(?![a-z])""")
    private val notUrl = Regex("""(?<![a-z])(arr|comp|cresc|decresc|dim|rit|rall|perc|feat|muz|mus)\.\s?(com|nl|net|org|eu|info|be|de|fr|it|ch|at)(?![a-z])""")
    private val sign = Regex("""©|\(c\)|(?<![a-z0-9])[o0ce]\s?(19|20)\d\d(?!\d)""")
    private val year = Regex("""(?<!\d)(19|20)\d\d(?!\d)""")
    private val phrases = listOf(
        Regex("""public domain|publiek domein|domaine public|creative commons|digital copy|licen[cs]e key|not for sale|for perusal|private use|eigen gebruik|powered by|all rights|alle rech?te|tous droits|tutti i diritti""") to 3,
        address to 3,
        Regex("""recording on|aufnahme auf|enregistrement sur|opname op|opgenomen op|recorded on|in memory of|ter nagedachtenis|in opdracht van|im auftrag|commande de|in memoriam|download\w* sheet|dedi[ea]e? a\b""") to 3,
        Regex("""^[^a-z]*[o0]?\s?(19|20)\d\d.{0,14} by |^[o0©]\s?by |p\.?\s?o\.?\s?box|written permission|no part of""") to 2)

    /** Kleine leesfouten mogen: een letter verkeerd in een lang woord, twee in een heel lang woord. */
    internal fun near(a: String, b: String): Boolean { val most = if (min(a.length, b.length) >= 10) 2 else 1; if (abs(a.length - b.length) > most) return false
        var p = IntArray(b.length + 1) { it }
        for (i in 1..a.length) { val q = IntArray(b.length + 1); q[0] = i; var low = i
            for (j in 1..b.length) { q[j] = min(min(q[j - 1], p[j]) + 1, p[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1); low = min(low, q[j]) }
            if (low > most) return false; p = q }
        return p[b.length] <= most }
    private fun weight(t: String): Int = weights[t] ?: if (t.length < 7) 0 else long[t[0]]?.firstOrNull { near(t, it) }?.let { weights[it] } ?: 0

    private fun isUrl(low: String) = url.containsMatchIn(notUrl.replace(low, " "))
    internal fun score(low: String, tokens: List<String>): Int {
        // Landen, jaartallen en 'music' tellen alleen mee naast een woord dat echt op rechten of een uitgever wijst.
        val own = tokens.distinct().map(::weight); var n = own.sum(); val soft = n; if (sign.containsMatchIn(low)) n += 3; if (isUrl(low)) n += 3; if (year.containsMatchIn(low)) n++
        if (Regex("""\bb\.\s?v\.|\bn\.\s?v\.""").containsMatchIn(low)) n++
        for ((r, p) in phrases) if (r.containsMatchIn(low)) n += p
        return if (own.any { it >= 2 } || n >= soft + 2) n else min(n, 2) }

    internal val society = Regex("""muz[il1]?[ec]?k?.{0,3}\s?v?[eə]?r[ea]n[il1]g[il1]n[gq]|muziekver\w*|musikverein|societe (royale|philharmonique|musicale)|muziekkorps|muziekkapel|stedelijke harmonie|koninklijke (harmonie|fanfare)|banda (musicale|municipal)|eigendom van|property of|eigentum d""")
    private val initials = Regex("""^[^A-Za-z]*([A-Z]\.\s?){2,}[A-Z]\.?[^A-Za-z]*$""")
    private val band = Regex("""^[^a-z]*(fanfare|harmonie|brassband|drumband|fanfareorkest|harmonieorkest)[^a-z]*$""")
    internal val composer = Regex("""\b(music|musik|muziek|musique|musica|lyrics?|words|tekst|text|paroles|composed|comp|melodie|melody)\b[^©]{0,24}?(\bby\b|\bvan\b|\bvon\b|\bpar\b|\bde\b|\bdi\b|:)|\bcomponist\b|\bcomposer\b|\bkomponist\b""")
    internal val arranger = Regex("""\barr(\.|:| )|\barranged\b|\barrangement\b[^©]{0,20}?(\bby\b|:)|\bbewerk\w+|\bbearb\w*|\bsatz\b|\btranscribed\b|\borchestrat\w+|\binstrumentati\w+|\bsetting by\b|\bharm\.""")
    /** Hier hoort iemand iets mee te doen, dus dat blijft. */
    internal val play = Regex("""mallet|vibra|xylo|marimba|glocken|klokken|bells?\b|chimes|timp|pauk|drum|cymb|percuss|perkus|slagwerk|schlag|tambour|triang|bongo|conga|shak|trombone|posaune|trump|tromp|cornet|horn\b|tuba|bugel|flugel|bariton|euphon|sax|clarin|klarin|flute|fluit|flote|oboe|hobo|fagot|bassoon|piano|orgel|organ\b|keyb|synth|guitar|gitar|strings|viool|violin|cello|sopra|\balt|tenor|\bbas(s|so)?\b|voice|vocal|zang|choir|koor|motor|pedal|pedaal|tacet|solo|tutti|\bplay\b|spelen|speel|spielen|jouer|suonare|repeat|herhal|wiederhol|repriz|\bmaat\b|\bmaten\b|\btakt|mesure|\bbars?\b|optional|ad lib|registr|sord|mute|demper|stick|stok|brush|\bfine\b|coda|segno|al fine|\bd\.?\s?[cs]\.|\bv\.?\s?s\.|cresc|dim\.|\brit\b|\brall\b|tempo|swing|refrein|couplet|chorus|verse|intro|voorspel|naspel|\bcapo\b|\bm[pf]\b|\bff\b|\bpp\b""")
    private val pageNo = Regex("""^\W*\d{1,3}\W*$|\s[-–—]?\s?\d{1,3}$|^\d{1,3}\s?[-–—]\s|\b(page|pag|pagina|seite|blz|p)\.?\s?\d""")
    private val note = Regex("""^\s*(\*+|\d{1,2}[.)])\s?\S""")
    private val names = weights.filter { it.value == 2 }.keys

    private val plate = Regex("""^([A-Z]\.\s?){2,4}\d{2,6}(\s?[-–]\s?\w)?$|^[A-Z]{2,4}\s\d{4,6}$|^([A-Z]\s){2,3}\d{4,6}$""")
    private val work = Regex("""^(BWV|HWV|KV|RV|TWV|WWV|WV|SWV|HOB|OP|NO|BPM|QR|PS)""")
    /** Bestel- of plaatnummer: minstens vijf cijfers, waarvan een reeks van vier of meer, of met punten ertussen; geen datum of tijd. */
    private fun isCode(s: String): Boolean { if (Regex("""\d:\d\d""").containsMatchIn(s)) return false; val t = s.replace(Regex("[,:;]"), "").trim(' ', '-', '.', '|', '_'); if (plate.matches(t) && !work.containsMatchIn(t)) return true; if (t.length > 20 || Regex("""^\d{1,2}[-/.]\d{1,2}[-/.](\d\d)?\d\d$""").matches(t)) return false
        return t.count(Char::isDigit) >= 5 && Regex("""^[A-Za-z]{0,5}[ .-]{0,2}\d[\dOo./ -]*[A-Za-z]?$""").matches(t) && Regex("""\d{4}|\d[./]\d{2,}""").containsMatchIn(t) }

    // ---- plaats en keuze ----

    /** Vijf regels kleine letters onder elkaar lijken soms op een notenbalk; die tellen niet mee. */
    private fun real(staves: List<ScanFix.Staff>, lines: List<Line>) = staves.filter { s -> lines.count { l -> l.cx > s.x0 && l.cx < s.x1 && l.words.size >= 5 && l.t < s.gap && l.cy > s.top - s.gap / 2 && l.cy < s.bottom + s.gap / 2 && score(l.low, l.tokens) >= 3 } < 2 }

    internal fun find(lines: List<Line>, found: List<ScanFix.Staff>, w: Int, h: Int, page: Int, keep: List<String> = emptyList()): List<Line> {
        // Zonder balken is het een titelblad of tekst; daar valt niets op te maken over boven en onder.
        if (found.isEmpty() || lines.isEmpty()) return emptyList()
        val staves = real(found, lines)
        val head = ArrayList<Line>(); val foot = ArrayList<Line>(); val side = ArrayList<Line>()
        for (l in lines) { var above = false; var below = false; var touch = false
            for (s in staves) { if (l.x1 < s.x0 - 2 * s.gap || l.x0 > s.x1 + 2 * s.gap) continue; val (a, b) = edge(s, l.x0, l.x1)
                if (l.cy < a) below = true else if (l.cy > b) above = true
                if (l.y1 - .2f * l.t > a - .6f * s.gap && l.y0 + .2f * l.t < b + .6f * s.gap) touch = true }
            if (touch) continue
            if (abs(abs(l.angle) - 90) < 12) side += l
            else if (!above && l.cy < h * .35f) head += l else if (!below && l.cy > h * .5f) foot += l }

        // Een bladzijde vol tekst is een voorwoord of uitleg, geen kop en voet.
        if (head.count { it.words.size >= 9 } > 5) return emptyList()
        val letters = { l: Line -> l.text.count(Char::isLetter) }
        val hints = keep.map { k -> plain(k).split(Regex("[^a-z0-9]+")).filter { it.length > 2 } }.filter { it.isNotEmpty() }
        fun hinted(l: Line): Boolean { val t = l.tokens.filter { it.length > 2 }; return t.isNotEmpty() && hints.any { k -> t.count { a -> k.any { it == a || (a.length > 6 && near(a, it)) } } >= max(1f, t.size * .7f) } }
        // De titel is de grootste tekst rond het midden; groot potlood in een hoek is dat niet.
        val able = head.filter { letters(it) >= 3 && !society.containsMatchIn(it.low) && !isUrl(it.low) }
        val big = (able.filter { it.x0 < w * .6f && it.x1 > w * .4f }.ifEmpty { able }).maxOfOrNull { it.t } ?: 0f
        fun title(l: Line) = l.t >= big * .8f || hinted(l)
        val top = able.filter { it.t >= big * .8f && it.x0 < w * .6f && it.x1 > w * .4f }.minOfOrNull { it.cy } ?: 0f

        // Boven aan de pagina: alleen wat zeker geen titel, naam of aanwijzing is.
        for (l in head) { val n = score(l.low, l.tokens); val who = composer.containsMatchIn(l.low) || arranger.containsMatchIn(l.low)
            l.why = when {
                society.containsMatchIn(l.low) && !hinted(l) && !who -> Why.STAMP
                title(l) -> null
                initials.matches(l.text) && l.text.any { it.isLetter() && it !in "SATBDCVMP" } -> Why.STAMP
                n >= 3 && !who && !(play.containsMatchIn(l.low) && n < 5) -> if (Regex("recording|aufnahme|enregistr|opname|download\\w* sheet").containsMatchIn(l.low) && l.t < big) Why.BOX else Why.TEXT
                n >= 6 && !arranger.containsMatchIn(l.low) -> Why.TEXT
                l.cy < top && !who && dedication(l) -> Why.TEXT
                else -> null } }
        // Een stempel zonder het woord vereniging: 'Fanfare' met alleen een naam of plaats eronder, los van de titel.
        for (l in head) if (l.why == null && band.matches(l.low) && !title(l)) {
            val by = head.filter { it !== l && beside(l, it, 1.3f) }
            if (by.isNotEmpty() && by.none { title(it) || play.containsMatchIn(it.low) || composer.containsMatchIn(it.low) || arranger.containsMatchIn(it.low) || it.text.any(Char::isDigit) }) l.why = Why.STAMP }
        grow(head) { a, b -> (a.why == Why.STAMP || a.why == Why.BOX) && beside(a, b, if (a.why == Why.STAMP) 1f else .8f) && !title(b) && letters(b) >= 2 && b.t < a.t * 1.7f && b.t > a.t * .55f &&
            !play.containsMatchIn(b.low) && !composer.containsMatchIn(b.low) && !arranger.containsMatchIn(b.low) }

        // Onder aan de pagina: losse nummers, regels met rechten, en wat daar in hetzelfde blokje bij hoort.
        // Een vastgeplakt copyrightteken leest als een O voor een naam.
        val glued = Regex("^O[A-Z][a-z]")
        for (l in foot) { val n = score(l.low, l.tokens) + if (glued.containsMatchIn(l.text) && (arranger.containsMatchIn(l.low) || composer.containsMatchIn(l.low))) 3 else 0
            l.why = when {
                note.containsMatchIn(l.text) && play.containsMatchIn(l.low) && n < 5 -> null
                society.containsMatchIn(l.low) -> Why.STAMP
                isCode(l.text) || (Regex("""^\W*(19|20)\d\d\W*$""").matches(l.text) && l.cy > h * .9f) -> Why.CODE
                n >= 3 -> Why.TEXT
                l.tokens.isNotEmpty() && l.tokens.any { it in names } && l.tokens.all { weight(it) > 0 || it in setOf("de", "the", "and", "hal", "leonard") } -> Why.TEXT
                else -> null } }
        fun dist(l: Line) = staves.filter { l.x1 > it.x0 && l.x0 < it.x1 && it.bottom < l.cy }.minOfOrNull { (l.y0 - edge(it, l.x0, l.x1).second) / it.gap } ?: 99f
        // De titel met een paginanummer onder aan elk blad: dat weet de app zelf al.
        for (l in foot) if (l.why == null && l.tokens.any { t -> t.length > 3 && hints.any { t in it } } && (big == 0f || l.t < big) && Regex("""^\d{1,2}\s?[-–—]?\s\D+$|^\D+\s?[-–—]\s?\d{1,2}$""").matches(l.low.trim()) && !play.containsMatchIn(l.low)) l.why = Why.CODE
        grow(foot) { a, b -> (a.why == Why.TEXT || a.why == Why.STAMP) && beside(a, b, 1.1f) && letters(b) >= 2 && b.t < a.t * 1.6f && b.t > a.t * .6f && dist(b) > 3.5f &&
            !note.containsMatchIn(b.text) && !pageNo.containsMatchIn(b.low) && !play.containsMatchIn(b.low) && !Regex("""[a-z] [-–] [a-z]""").containsMatchIn(b.low) }

        // Vlak boven of onder een adres staat het beeldmerk van de uitgever, met letters die vaak half gelezen zijn. Een regel ertussen kan ontbreken.
        val mark = foot.filter { address.containsMatchIn(it.low) && it.why != null }.toMutableList(); mark.forEach { it.why = Why.STAMP; it.mark = true }; var m = 0
        while (m < mark.size) { val a = mark[m++]; for (b in foot) if (b.why == null && b.x0 > mark[0].x0 - 6 * mark[0].t && b.x1 < mark[0].x1 + 6 * mark[0].t && max(b.y0 - a.y1, a.y0 - b.y1) < 9 * a.t && b.t < mark[0].t * 2.5f && dist(b) > 3.5f &&
            !note.containsMatchIn(b.text) && !pageNo.containsMatchIn(b.low) && !play.containsMatchIn(b.low) && !hinted(b)) { b.why = Why.STAMP; b.mark = true; mark += b } }

        // Dwars gedrukte tekst in de kantlijn is een stempel of een plaatregel, als er echt woorden staan.
        for (l in side) if (staves.none { l.x1 > it.x0 && l.x0 < it.x1 } && !hinted(l) && !play.containsMatchIn(l.low) && (score(l.low, l.tokens) >= 3 || society.containsMatchIn(l.low) || l.tokens.any { it.length >= 7 })) l.why = Why.STAMP

        // De componist en arrangeur blijven altijd leesbaar: staan ze boven niet, dan blijft hun naam onderaan staan.
        val known = head.filter { it.why == null }
        val name = known.any { l -> composer.containsMatchIn(l.low) } || known.any { l -> l.cx > w * .6f && l.x0 > w * .5f && !arranger.containsMatchIn(l.low) && !play.containsMatchIn(l.low) && l.text.none(Char::isDigit) &&
            l.words.count { q -> q.text.length > 2 && q.text[0].isUpperCase() && q.text.count(Char::isLetter) > 2 } >= 2 }
        val arr = known.any { arranger.containsMatchIn(it.low) }
        val out = ArrayList<Line>(); val said = ArrayList<Set<String>>()
        for (l in head + foot + side) { if (l.why == null) continue
            // Een voetregel met titel en partij blijft; alleen het webadres erin gaat weg.
            if (l in foot && l.why == Why.TEXT && (play.containsMatchIn(l.low) || arranger.containsMatchIn(l.low)) && isUrl(l.low) && !sign.containsMatchIn(l.low) && "arrangement" !in l.low && l.tokens.none { weight(it) >= 2 } && l.words.size > 3) {
                l.words.filter { isUrl(plain(it.text)) }.forEach { q -> out += Line(listOf(q)).also { it.why = Why.TEXT } }; continue }
            val cut = if (l in foot) credit(l, !name && !arr && page == 0, !arr && page == 0) else null
            if (cut != null) { val who = plain(cut.joinToString(" ") { it.text }).split(Regex("[^a-z]+")).filter { it.length > 3 }.toSet()
                if (said.none { s -> who.count { it in s } >= who.size * .7f }) { said += who; val rest = l.words - cut.toSet()
                    rest.groupBy { q -> l.words.indexOf(q) < l.words.indexOf(cut[0]) }.values.forEach { r -> out += Line(r).also { it.why = l.why } }; continue } }
            // Staat er iets doorheen gedrukt, dan zijn die woorden brij; daar blijven we af.
            if (l in head && l.words.size > 6) { var run = ArrayList<Word>(); val parts = arrayListOf(run)
                for (q in l.words) if (Regex("""[a-z][A-Z]|\\""").containsMatchIn(q.text)) { run = ArrayList(); parts += run } else run += q
                for (r in parts) if (r.isNotEmpty()) out += if (r.size == l.words.size) l else Line(r).also { it.why = l.why } }
            else out += l }
        return out
    }

    private fun dedication(l: Line): Boolean = Regex("""^\W*(to|for|voor|aan|fur|pour|a|per) .*(conductor|dirigent|directeur|director|\bmy (son|wife|father|mother|friend))|^\W*(to|aan|a) (?!the |god |de |het )[a-z]+\.? [a-z]+$""").containsMatchIn(l.low) &&
        l.words.drop(1).all { q -> !q.text[0].isLetter() || q.text[0].isUpperCase() || q.text.length <= 4 }

    /** De woorden van een regel die de componist of arrangeur noemen, tot aan het stuk over rechten; null als dat niet nodig is. */
    private fun credit(l: Line, wantName: Boolean, wantArr: Boolean): List<Word>? {
        val m = (if (wantName) composer.find(l.low) else null) ?: (if (wantArr) arranger.find(l.low) else null) ?: return null
        // Waar begint in de gewone tekst het woord met de naam?
        var at = 0; val starts = l.words.map { q -> val s = at; at += plain(q.text).length + 1; s }
        val from = starts.indexOfLast { it <= m.range.first }.coerceAtLeast(0)
        fun mark(i: Int): Boolean { val p = plain(l.words[i].text); val next = l.words.getOrNull(i + 1)?.let { plain(it.text) } ?: ""
            return '©' in p || p.split(Regex("[^a-z0-9]+")).any { weight(it) >= 2 } || Regex("""^[^a-z]*(19|20)\d\d\W*$|^(mit|with|met)$|^[-–]$""").matches(p) || (p in setOf("o", "0", "c", "it", "all", "this") && (weight(next) >= 2 || next == "rights" || next == "arrangement" || year.containsMatchIn(next))) }
        val to = (from + 1 until l.words.size).firstOrNull(::mark) ?: l.words.size
        val a = if ((0 until from).none(::mark)) 0 else from
        val cut = l.words.subList(a, to); return if (cut.size >= 3 && cut.count { it.text[0].isUpperCase() } >= 2) cut else null }

    /** Ligt [b] vlak boven, onder of naast [a], in dezelfde richting? */
    private fun beside(a: Line, b: Line, far: Float): Boolean { if (abs(a.angle - b.angle) > 9) return false
        val u = abs(a.along(b.cx, b.cy)); val v = abs(a.across(b.cx, b.cy)); val high = 2 * min(a.t, b.t)
        val over = a.l + b.l - u; return (over > .3f * 2 * min(a.l, b.l) && v - a.t - b.t < high * far) || (v < max(a.t, b.t) && -over < high * 2.5f) }

    private fun grow(l: List<Line>, ok: (Line, Line) -> Boolean) { do { var more = false
        for (b in l) if (b.why == null) { val a = l.firstOrNull { it.why != null && ok(it, b) }; if (a != null) { b.why = a.why; more = true } } } while (more) }

    /** Hoogste en laagste punt van een balk tussen twee kolommen. */
    private fun edge(s: ScanFix.Staff, x0: Float, x1: Float): Pair<Float, Float> { val a = (x0 - s.x0).toInt().coerceIn(0, s.size - 1); val b = (x1 - s.x0).toInt().coerceIn(a, s.size - 1)
        var lo = Float.MAX_VALUE; var hi = 0f; for (k in a..b step 4) { lo = min(lo, s.lines[0][k]); hi = max(hi, s.lines[4][k]) }; return lo to hi }

    // ---- inkt ----

    /** Volgt de vormen van de inkt, zodat er geen halve letters blijven en een teken dat er deels in steekt heel blijft. */
    private fun cover(gone: List<Line>, all: List<Line>, found: List<ScanFix.Staff>, level: ByteArray, w: Int, h: Int): List<FloatArray> {
        // Lijnen die het opschonen door kleine letters trok, horen bij die letters.
        val staves = real(found, all); val fake = found - staves.toSet()
        val words = gone.flatMap { it.words }.toSet(); val stay = all.mapNotNull { l -> l.words.filter { it !in words }.takeIf { it.isNotEmpty() }?.let(::Line) }
        val seen = ByteArray(w * h)   // 2 = weg, anders de ronde waarin de vorm bleef staan
        var round: Byte = 3; var stack = IntArray(4096)
        fun ink(i: Int) = (level[i].toInt() and 255) >= 40
        fun staff(x0: Int, y0: Int, x1: Int, y1: Int) = staves.any { s -> x1 >= s.x0 && x0 <= s.x1 && y1 > s.top - s.gap / 2 && y0 < s.bottom + s.gap / 2 && edge(s, x0.toFloat(), x1.toFloat()).let { (a, b) -> y1 > a - s.gap / 2 && y0 < b + s.gap / 2 } }
        val boxes = ArrayList<IntArray>()
        fun visit(start: Int, limit: Int, ok: (IntArray, Int, IntArray) -> Boolean) { if (seen[start].toInt() == 2 || seen[start] == round || !ink(start)) return
            var n = 0; var k = 0; stack[n++] = start; seen[start] = round; val b = intArrayOf(w, h, 0, 0)
            while (k < n) { val i = stack[k++]; val x = i % w; val y = i / w; b[0] = min(b[0], x); b[1] = min(b[1], y); b[2] = max(b[2], x); b[3] = max(b[3], y)
                for (dy in -1..1) for (dx in -1..1) { val xx = x + dx; val yy = y + dy; if (xx in 0 until w && yy in 0 until h) { val j = yy * w + xx
                    if (seen[j] != round && seen[j].toInt() != 2 && ink(j)) { seen[j] = round; if (n == stack.size) stack = stack.copyOf(n * 2); stack[n++] = j } } } }
            if (n < limit && !staff(b[0], b[1], b[2], b[3]) && ok(stack, n, b)) { for (q in 0 until n) seen[stack[q]] = 2; boxes += b } }
        fun around(l: Line, pu: Float, pv: Float, f: (Int) -> Unit) { val r = abs(sin(Math.toRadians(l.angle.toDouble()))).toFloat(); val c = abs(cos(Math.toRadians(l.angle.toDouble()))).toFloat()
            val ex = (l.l + pu) * c + (l.t + pv) * r; val ey = (l.l + pu) * r + (l.t + pv) * c
            for (y in max(0, (l.cy - ey).toInt())..min(h - 1, (l.cy + ey).toInt())) for (x in max(0, (l.cx - ex).toInt())..min(w - 1, (l.cx + ex).toInt())) if (l.has(x.toFloat(), y.toFloat(), pu, pv)) f(y * w + x) }
        // Potlood van een halve decimeter hoog heeft een groot vak; kleine letters die daarin vallen horen er niet bij.
        fun kept(x: Float, y: Float, most: Float = Float.MAX_VALUE) = stay.any { it.t < most && it.has(x, y, 1f, 1f) }
        // Eerst de letters zelf: vrijwel de hele vorm moet binnen de regels vallen.
        for (l in gone) around(l, l.t * .6f, l.t * .4f) { i -> visit(i, (l.l * l.t * 8).toInt() + 400) { p, n, b -> var inside = 0; var other = 0; val most = if (b[3] - b[1] < 2.8f * l.t) l.t * 1.7f else Float.MAX_VALUE
            for (q in 0 until n) { val x = (p[q] % w).toFloat(); val y = (p[q] / w).toFloat(); if (l.has(x, y, l.t * 1.6f, l.t * .7f) || gone.any { it !== l && it.has(x, y, it.t * .8f, it.t * .5f) } || fake.any { x >= it.x0 && x <= it.x1 && edge(it, x, x).let { (a, b) -> y > a - it.gap / 3 && y < b + it.gap / 3 } }) inside++; if (kept(x, y, most)) other++ }
            inside >= n * .85f && other < n * .3f } }
        // Woorden die niet gelezen zijn maar midden in zo'n blokje staan: dezelfde hoogte, en niet in een regel die blijft.
        val left = gone.toMutableList(); round = 4
        while (left.isNotEmpty()) { val block = arrayListOf(left.removeAt(0)); var k = 0
            while (k < block.size) { val a = block[k++]; val near = left.filter { beside(a, it, 1.4f) || (abs(a.across(it.cx, it.cy)) < a.t && abs(a.along(it.cx, it.cy)) - a.l - it.l < a.t * 14) }; block += near; left -= near.toSet() }
            val t = block.map { it.t }.sorted()[block.size / 2]; val a = block[0]; var u0 = 0f; var u1 = 0f; var v0 = 0f; var v1 = 0f
            for (l in block) { val u = a.along(l.cx, l.cy); val v = a.across(l.cx, l.cy); u0 = min(u0, u - l.l); u1 = max(u1, u + l.l); v0 = min(v0, v - l.t); v1 = max(v1, v + l.t) }
            val c = cos(Math.toRadians(a.angle.toDouble())).toFloat(); val s = sin(Math.toRadians(a.angle.toDouble())).toFloat()
            val xs = listOf(u0 * c - v0 * s, u0 * c - v1 * s, u1 * c - v0 * s, u1 * c - v1 * s); val ys = listOf(u0 * s + v0 * c, u0 * s + v1 * c, u1 * s + v0 * c, u1 * s + v1 * c)
            for (y in max(0, (a.cy + ys.min()).toInt())..min(h - 1, (a.cy + ys.max()).toInt())) for (x in max(0, (a.cx + xs.min()).toInt())..min(w - 1, (a.cx + xs.max()).toInt())) {
                if (!ink(y * w + x) || seen[y * w + x].toInt() == 2) continue
                val u = (x - a.cx) * c + (y - a.cy) * s; val v = (y - a.cy) * c - (x - a.cx) * s; if (u < u0 || u > u1 || v < v0 || v > v1) continue
                visit(y * w + x, (t * t * 60).toInt() + 60) { p, n, b -> b[3] - b[1] < 2.8f * t && b[2] - b[0] < 12 * t && (0 until n).count { q -> kept((p[q] % w).toFloat(), (p[q] / w).toFloat()) } < n * .3f &&
                    (0 until n).count { q -> val xx = p[q] % w - a.cx; val yy = p[q] / w - a.cy; xx * c + yy * s in u0 - 2..u1 + 2 && yy * c - xx * s in v0 - 2..v1 + 2 } > n * .9f } } }
        // Dan wat er los omheen staat: het teken voor copyright, komma's, het kader van een stempel of reclame.
        round = 5
        // Om een beeldmerk met adres heen: alles binnen het vak dat ze samen beslaan, zoals een ovaal of een tekening.
        val logo = gone.filter { it.mark }.takeIf { it.isNotEmpty() }?.let { m -> val t = m.maxOf { it.t } * 3.4f; floatArrayOf(m.minOf { it.x0 } - t, m.minOf { it.y0 } - t, m.maxOf { it.x1 } + t, m.maxOf { it.y1 } + t) }
        for (l in gone) { val frame = l.why == Why.STAMP || l.why == Why.BOX; val pu = l.t * if (frame) 3f else 2.6f; val pv = l.t * if (frame) 2.6f else .7f
            // Een kader loopt om alle regels samen heen, ook langs een korte.
            val set = if (frame) gone.filter { it === l || (it.why == l.why && beside(l, it, 1.4f)) } else emptyList(); val far = l.t * 3.4f
            val u0 = set.minOfOrNull { l.along(it.cx, it.cy) - it.l } ?: 0f; val u1 = set.maxOfOrNull { l.along(it.cx, it.cy) + it.l } ?: 0f; val v0 = set.minOfOrNull { l.across(it.cx, it.cy) - it.t } ?: 0f; val v1 = set.maxOfOrNull { l.across(it.cx, it.cy) + it.t } ?: 0f
            val look: ((Int) -> Unit) -> Unit = { f -> if (l.mark && logo != null) { for (y in max(0, logo[1].toInt())..min(h - 1, logo[3].toInt())) for (x in max(0, logo[0].toInt())..min(w - 1, logo[2].toInt())) f(y * w + x) } else around(l, pu, pv, f) }
            look { i ->
                visit(i, (l.l * l.t * 8).toInt() + 400) { p, n, b -> val bw = b[2] - b[0]; val bh = b[3] - b[1]
                    val fits = if (l.mark && logo != null && b[0] >= logo[0] && b[1] >= logo[1] && b[2] <= logo[2] && b[3] <= logo[3]) true else if (frame) (0 until n).count { q -> val x = (p[q] % w).toFloat(); val y = (p[q] / w).toFloat(); (l.along(x, y) > u0 - far && l.along(x, y) < u1 + far && l.across(x, y) > v0 - far && l.across(x, y) < v1 + far) || gone.any { it.has(x, y, it.t * 3.4f, it.t * 3.4f) } } >= n * .97f else bh < 3.4f * l.t && bw < 3.6f * l.t && l.has((b[0] + b[2]) / 2f, (b[1] + b[3]) / 2f, pu, l.t * .3f)   // anders pakt hij een ff die er net boven hangt
                    fits && (0 until n).count { q -> kept((p[q] % w).toFloat(), (p[q] / w).toFloat()) } < n * .3f && stay.none { it.cx > b[0] && it.cx < b[2] && it.cy > b[1] && it.cy < b[3] } } } }
        // Vlakken maken: een heel vak als er niets anders in staat, anders per rij om het andere heen.
        val out = ArrayList<FloatArray>(); val pad = 2
        for (b in boxes) { val x0 = max(0, b[0] - pad); val y0 = max(0, b[1] - pad); val x1 = min(w - 1, b[2] + pad); val y1 = min(h - 1, b[3] + pad)
            var free = true; for (y in y0..y1) { for (x in x0..x1) if (ink(y * w + x) && seen[y * w + x].toInt() != 2) { free = false; break }; if (!free) break }
            if (free) { out += floatArrayOf(x0.toFloat(), y0.toFloat(), x1 + 1f, y1 + 1f); continue }
            fun near(x: Int, y: Int, v: Boolean, r: Int): Boolean { for (yy in max(0, y - r)..min(h - 1, y + r)) for (xx in max(0, x - r)..min(w - 1, x + r)) { val i = yy * w + xx; if (ink(i) && (seen[i].toInt() == 2) == v) return true }; return false }
            for (y in y0..y1) { var from = -1
                for (x in x0..x1 + 1) { val wipe = x <= x1 && (seen[y * w + x].toInt() == 2 || (!ink(y * w + x) && near(x, y, true, pad) && !near(x, y, false, 1)))
                    if (wipe) { if (from < 0) from = x } else if (from >= 0) { out += floatArrayOf(from.toFloat(), y.toFloat(), x.toFloat(), y + 1f); from = -1 } } } }
        return out
    }
}
