package nl.joelnieuwkoop.bladmuziek

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

data class Score(val id: String, val title: String, val folder: String, val pages: Int, val hash: String, val opened: Long = 0, val seconds: Int = 180, val clean: Boolean = false,
    /** Zelf ingevuld of van het blad gelezen; null betekent: neem wat er in [title], de naam van het bestand, staat. */
    val name: String? = null, val by: String? = null, val part: String? = null,
    /** Weergave van alleen dit stuk; null betekent: zoals in Instellingen. */
    val portrait: ViewMode? = null, val landscape: ViewMode? = null, val crop: Boolean? = null) {
    val named: Named get() = Names.of(title).let { n -> Named(n.number, name?.ifEmpty { null } ?: n.title, (part ?: n.part)?.ifEmpty { null }, (by ?: n.by)?.ifEmpty { null }) }
    val ownView get() = portrait != null || landscape != null || crop != null
}
data class Setlist(val id: String, val name: String, val scores: List<String>)

/** Bibliotheek: pdf's en aantekeningen als losse bestanden, plus een klein overzichtsbestand. */
class Library(private val ctx: Context) {
    private val pdfs = File(ctx.filesDir, "pdf").apply { mkdirs() }
    private val notes = File(ctx.filesDir, "aantekeningen").apply { mkdirs() }
    private val index = AtomicFile(File(ctx.filesDir, "bibliotheek.json"))
    /** Hier zet de Mac bestanden neer; submappen worden mappen in de app. */
    val inbox: File? = ctx.getExternalFilesDir("Import")

    /** Metronoom en opnames per stuk. */
    val practice = nl.joelnieuwkoop.bladmuziek.oefenen.Practice(ctx.filesDir)

    private val order = ctx.getSharedPreferences("mappen", Context.MODE_PRIVATE)
    var scores by mutableStateOf(emptyList<Score>()); private set
    var setlists by mutableStateOf(emptyList<Setlist>()); private set

    init { load(); colors() }

    private fun colors() {
        val old = order.getString("volgorde", "")!!.split("\n").filter { it.isNotEmpty() }; val now = nextFolderOrder(old, scores.map { it.folder })
        if (now != old) order.edit().putString("volgorde", now.joinToString("\n")).apply(); if (now != folderOrder) folderOrder = now
    }

    fun file(s: Score) = File(pdfs, "${s.id}.pdf")
    fun score(id: String) = scores.firstOrNull { it.id == id }
    val folders get() = scores.map { it.folder }.filter { it.isNotEmpty() }.distinct().sortedBy { it.lowercase() }

    private fun load() {
        if (!index.baseFile.exists()) return
        runCatching {
            val o = JSONObject(index.readFully().decodeToString())
            scores = readScores(o)
            setlists = readSetlists(o)
        }.onFailure {
            // Nooit stilletjes overschrijven: bewaar het kapotte bestand.
            Log.e("Library", "overzicht onleesbaar", it)
            index.baseFile.copyTo(File(ctx.filesDir, "bibliotheek-kapot-${System.currentTimeMillis()}.json"))
        }
    }

    private fun readScores(o: JSONObject) = o.getJSONArray("scores").objects().map { Score(it.getString("id"), it.getString("title"), it.getString("folder"), it.getInt("pages"), it.getString("hash"), it.getLong("opened"), it.getInt("seconds"), it.optBoolean("clean"),
        it.text("naam"), it.text("maker"), it.text("partij"), it.mode("staand"), it.mode("liggend"), if (it.has("bijsnijden")) it.getBoolean("bijsnijden") else null) }
    private fun readSetlists(o: JSONObject) = o.getJSONArray("setlists").objects().map { s -> Setlist(s.getString("id"), s.getString("name"), s.getJSONArray("scores").let { a -> List(a.length()) { a.getString(it) } }) }

    private fun save() {
        val o = JSONObject().put("version", 1)
            .put("scores", JSONArray(scores.map { JSONObject().put("id", it.id).put("title", it.title).put("folder", it.folder).put("pages", it.pages).put("hash", it.hash).put("opened", it.opened).put("seconds", it.seconds).put("clean", it.clean)
                .putOpt("naam", it.name).putOpt("maker", it.by).putOpt("partij", it.part).putOpt("staand", it.portrait?.name).putOpt("liggend", it.landscape?.name).putOpt("bijsnijden", it.crop) }))
            .put("setlists", JSONArray(setlists.map { JSONObject().put("id", it.id).put("name", it.name).put("scores", JSONArray(it.scores)) }))
        index.write(o.toString()); colors()
    }

    fun update(s: Score) { scores = scores.map { if (it.id == s.id) s else it }; save() }
    /** Veel stukken tegelijk, met een keer opslaan. */
    fun rename(by: Map<String, List<(Score) -> Score>>) { scores = scores.map { s -> by[s.id].orEmpty().fold(s) { a, f -> f(a) } }; save() }
    fun delete(s: Score) {
        scores = scores.filter { it.id != s.id }
        setlists = setlists.map { l -> l.copy(scores = l.scores.filter { it != s.id }) }
        save(); file(s).delete(); File(notes, "${s.id}.json").delete(); improved(s.id).deleteRecursively(); File(ctx.filesDir, "tekens/${s.id}.txt").delete(); practice.forget(s.id)
    }
    fun saveSetlist(l: Setlist) { setlists = if (setlists.any { it.id == l.id }) setlists.map { if (it.id == l.id) l else it } else setlists + l; save() }
    fun deleteSetlist(l: Setlist) { setlists = setlists.filter { it.id != l.id }; save() }
    fun newSetlist(name: String) = Setlist(UUID.randomUUID().toString(), name, emptyList()).also(::saveSetlist)

    fun readInk(id: String): Map<Int, List<Ink>> {
        val f = AtomicFile(File(notes, "$id.json"))
        if (!f.baseFile.exists()) return emptyMap()
        return runCatching { InkJson.read(f.readFully().decodeToString()) }.getOrElse {
            Log.e("Library", "aantekeningen onleesbaar", it)
            f.baseFile.copyTo(File(notes, "$id-kapot-${System.currentTimeMillis()}.json")); emptyMap()
        }
    }
    fun writeInk(id: String, ink: Map<Int, List<Ink>>) = AtomicFile(File(notes, "$id.json")).write(InkJson.write(ink))

    data class ImportResult(val added: List<Score>, val double: Int, val failed: List<String>)

    suspend fun importUris(uris: List<Uri>, folder: String): ImportResult = importAll(uris.map { u ->
        val name = ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Bladmuziek.pdf"
        Triple(name, folder) { ctx.contentResolver.openInputStream(u)!! }
    })

    /** Een blad dat net met de camera is gescand. */
    suspend fun importScan(u: Uri, title: String, folder: String): Score? = importAll(listOf(Triple(title, folder) { ctx.contentResolver.openInputStream(u)!! })).added.firstOrNull()?.copy(clean = true)?.also(::update)

    /** Leest titel, maker en partij van de eerste bladzijde, helemaal op de tablet zelf. Null als dat niet lukt. */
    suspend fun heading(s: Score): Heading? = heading { PdfDoc.open(file(s)) }
    suspend fun heading(u: Uri): Heading? { val f = File(ctx.cacheDir, "kop.pdf")
        return try { withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use(i::copyTo) } }; heading { PdfDoc.open(f) } } catch (e: java.io.IOException) { null } finally { f.delete() } }
    private suspend fun heading(open: suspend () -> PdfDoc): Heading? = try { open().let { d -> try { d.heading() } finally { d.close() } } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.w("Library", "kop niet gelezen", e); null }

    /** Vult bij nieuwe stukken aan wat de bestandsnaam niet zegt. Een titel verandert alleen als de bestandsnaam niets betekent. */
    suspend fun complete(added: List<Score>) = added.forEach { a -> val h = heading(a) ?: return@forEach; val s = score(a.id) ?: return@forEach; val now = s.named; val more = h.adds(now)
        val next = s.copy(name = s.name ?: more.title?.takeIf { more.sure(now) }, by = s.by ?: more.by, part = s.part ?: more.part); if (next != s) update(next) }

    /** Verbeterde bladen. Niet in de tijdelijke map, want die maakt Android leeg en dan verspringt het blad bij het openen weer; en niet in de reservekopie, want ze zijn opnieuw uit te rekenen. */
    fun improved(id: String) = File(ctx.noBackupFilesDir, "verbeterd/$id")
    /** Tot en met 1.5 stonden ze in de tijdelijke map. */
    fun dropOld() { File(ctx.cacheDir, "verbeterd").deleteRecursively() }
    fun cleanAll(on: Boolean) { scores = scores.map { it.copy(clean = on) }; save() }

    /** Alles in een bestand: stukken, aantekeningen, opnames en programma's. De knipoog zit er niet in, die leer je in 40 seconden opnieuw. */
    suspend fun backup(u: Uri) = withContext(Dispatchers.IO) {
        java.util.zip.ZipOutputStream(ctx.contentResolver.openOutputStream(u, "wt")!!.buffered()).use { z ->
            fun put(name: String, f: File) { if (f.exists()) { z.putNextEntry(java.util.zip.ZipEntry(name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() } }
            put("bibliotheek.json", index.baseFile); scores.forEach { put("pdf/${it.id}.pdf", file(it)); put("aantekeningen/${it.id}.json", File(notes, "${it.id}.json")) }
            practice.files(scores.map { it.id }).forEach { (name, f) -> put(name, f) }
        }
    }

    /** Zet terug wat ontbreekt. Wat er al staat blijft zoals het is, ook aantekeningen. Geeft het aantal teruggezette stukken. */
    suspend fun restore(u: Uri): Int {
        val tmp = File(ctx.cacheDir, "terugzetten").apply { deleteRecursively(); mkdirs() }
        try {
            val o = withContext(Dispatchers.IO) {
                java.util.zip.ZipInputStream(ctx.contentResolver.openInputStream(u)!!.buffered()).use { z ->
                    while (true) { val e = z.nextEntry ?: break; val m = Regex("(pdf|aantekeningen)/([\\w-]+)\\.(pdf|json)|opnames/[\\w-]+\\.[a-z0-9]{1,5}|(bibliotheek|oefenen)\\.json").matchEntire(e.name) ?: continue
                        File(tmp, m.value.replace('/', '-')).outputStream().use { z.copyTo(it) } }
                }
                JSONObject(File(tmp, "bibliotheek.json").readText())
            }
            val back = readScores(o).filter { s -> score(s.id) == null && scores.none { it.hash == s.hash && it.folder == s.folder } && File(tmp, "pdf-${s.id}.pdf").exists() }
            withContext(Dispatchers.IO) {
                back.forEach { File(tmp, "pdf-${it.id}.pdf").copyTo(file(it), true) }
                (back + scores).forEach { s -> val n = File(tmp, "aantekeningen-${s.id}.json"); val to = File(notes, "${s.id}.json"); if (n.exists() && !to.exists()) n.copyTo(to) }
            }
            scores = scores + back; setlists = setlists + readSetlists(o).filter { l -> setlists.none { it.id == l.id } }; save()
            // Oefengegevens horen bij het stuk; zijn ze onleesbaar, dan staan de stukken er toch.
            File(tmp, "oefenen.json").takeIf { it.exists() }?.let { f -> withContext(Dispatchers.IO) { runCatching { practice.merge(f.readText(), scores.map { it.id }.toSet()) { File(tmp, "opnames-$it") } }.onFailure { Log.w("Library", "oefenen niet teruggezet", it) } } }
            return back.size
        } finally { tmp.deleteRecursively() }
    }

    var progress by mutableStateOf<Pair<Int, Int>?>(null); private set

    /** Een hele map met submappen, bijvoorbeeld van Google Drive. */
    suspend fun importTree(tree: Uri): ImportResult {
        val found = withContext(Dispatchers.IO) { buildList { walk(tree, DocumentsContract.getTreeDocumentId(tree), "", this) } }
        try { return importAll(found) { n -> progress = n to found.size } } finally { progress = null }
    }

    private suspend fun walk(tree: Uri, id: String, path: String, out: MutableList<Triple<String, String, () -> InputStream>>) {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        val dirs = mutableListOf<Pair<String, String>>()
        for (attempt in 0..30) {
            // Drive geeft soms eerst een halve lijst en vult die daarna aan.
            val loading = ctx.contentResolver.query(kids, cols, null, null, null)?.use { c ->
                if (c.extras.getBoolean(DocumentsContract.EXTRA_LOADING)) true else {
                    while (c.moveToNext()) {
                        val doc = c.getString(0); val name = c.getString(1) ?: continue; val mime = c.getString(2)
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) dirs += doc to name
                        else if (mime == "application/pdf" || name.endsWith(".pdf", true)) {
                            val u = DocumentsContract.buildDocumentUriUsingTree(tree, doc)
                            out += Triple(name, path) { ctx.contentResolver.openInputStream(u)!! }
                        }
                    }
                    false
                }
            } ?: throw java.io.IOException("Map niet leesbaar")
            if (!loading) break
            if (attempt == 30) throw java.io.IOException("Map bleef laden")
            kotlinx.coroutines.delay(500)
        }
        dirs.forEach { (d, n) -> walk(tree, d, if (path.isEmpty()) n else "$path / $n", out) }
    }

    /** Haalt klaargezette bestanden binnen. Alleen wat goed is aangekomen wordt uit de importmap verwijderd. */
    suspend fun importInbox(): ImportResult {
        val root = inbox ?: return ImportResult(emptyList(), 0, emptyList())
        val files = withContext(Dispatchers.IO) { root.walkTopDown().filter { it.isFile && it.extension.equals("pdf", true) }.toList() }
        val r = importAll(files.map { f -> Triple(f.name, f.parentFile!!.relativeTo(root).path.replace("/", " / ")) { f.inputStream() } })
        withContext(Dispatchers.IO) { files.filter { it.name !in r.failed }.forEach { it.delete() } }
        return r
    }

    private suspend fun importAll(items: List<Triple<String, String, () -> InputStream>>, step: (Int) -> Unit = {}): ImportResult {
        val added = mutableListOf<Score>(); var double = 0; val failed = mutableListOf<String>()
        for ((n, item) in items.withIndex()) {
            val (name, folder, open) = item; step(n)
            val id = UUID.randomUUID().toString(); val target = File(pdfs, "$id.pdf")
            val s = runCatching {
                withContext(Dispatchers.IO) {
                    val md = MessageDigest.getInstance("SHA-256")
                    open().use { i -> target.outputStream().use { o -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n); o.write(b, 0, n) } } }
                    val doc = PdfDoc.open(target); val count = doc.count; doc.close()
                    Score(id, name.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "").replace('_', ' ').trim(), folder, count, md.digest().joinToString("") { "%02x".format(it) })
                }
            }.onFailure { Log.w("Library", "import mislukt", it) }.getOrNull()
            when {
                s == null -> { target.delete(); failed += name }
                scores.any { it.hash == s.hash && it.folder == s.folder } -> { target.delete(); double++ }
                else -> { scores = scores + s; added += s; save() }
            }
        }
        return ImportResult(added, double, failed)
    }
}

private fun JSONObject.text(k: String): String? = if (has(k)) getString(k) else null
private fun JSONObject.mode(k: String) = text(k)?.let { m -> ViewMode.entries.firstOrNull { it.name == m } }
private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
fun AtomicFile.write(s: String) { val o = startWrite(); try { o.write(s.toByteArray()); finishWrite(o) } catch (e: Exception) { failWrite(o); throw e } }
