package nl.joelnieuwkoop.bladmuziek.oefenen

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.joelnieuwkoop.bladmuziek.write
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Een stukje om te herhalen, in milliseconden van de opname. */
data class Loop(val name: String, val a: Long, val b: Long)
/** [turns]: wanneer je omsloeg. [follow]: slaat de app daarmee zelf om? */
data class Recording(val id: String, val name: String, val file: String, val ms: Long, val speed: Float = 1f, val semis: Int = 0, val volume: Float = 1f,
    val loops: List<Loop> = emptyList(), val turns: List<Turn> = emptyList(), val follow: Boolean = true)
data class Piece(val tempo: Tempo = Tempo(), val recordings: List<Recording> = emptyList())

/** Alles om te oefenen, per stuk: metronoom en opnames. Staat los van de bibliotheek, in een eigen bestand. */
class Practice(private val dir: File) {
    private val index = AtomicFile(File(dir, "oefenen.json")); private val sounds = File(dir, "opnames")
    private var pieces by mutableStateOf(emptyMap<String, Piece>())
    /** Waar de A op staat, voor de hele app. */
    var a by mutableStateOf(440); private set

    init { if (index.baseFile.exists()) runCatching { index.readFully().decodeToString().let { val o = JSONObject(it); val p = read(o); a = o.optInt("a", 440).coerceIn(PITCH); pieces = p } }.onFailure {
        Log.e("Practice", "oefenen onleesbaar", it); index.baseFile.copyTo(File(dir, "oefenen-kapot-${System.currentTimeMillis()}.json")) } }

    fun piece(id: String) = pieces[id] ?: Piece()
    fun file(r: Recording) = File(sounds, r.file)
    /** Met [keep] false alleen in beeld, bijvoorbeeld terwijl je een schuif sleept. */
    fun change(id: String, keep: Boolean = true, f: (Piece) -> Piece) { pieces = pieces + (id to f(piece(id))); if (keep) save() }
    fun change(id: String, r: String, keep: Boolean = true, f: (Recording) -> Recording) = change(id, keep) { p -> p.copy(recordings = p.recordings.map { if (it.id == r) f(it) else it }) }
    fun tune(hz: Int) { a = hz.coerceIn(PITCH); save() }
    fun save() = index.write(write(pieces, a).toString())
    fun remove(id: String, r: Recording) { change(id) { p -> p.copy(recordings = p.recordings.filter { it.id != r.id }) }; file(r).delete() }
    fun forget(id: String) { val p = pieces[id] ?: return; pieces = pieces - id; save(); p.recordings.forEach { file(it).delete() } }

    /** Kopieert opnames naar de app. Geeft de namen terug van wat niet is gelukt. */
    suspend fun add(ctx: Context, id: String, uris: List<Uri>): List<String> { val failed = ArrayList<String>()
        for (u in uris) {
            val name = ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Opname"
            val key = UUID.randomUUID().toString(); val f = File(sounds, "$key.${extension(name)}")
            try {
                val ms = withContext(Dispatchers.IO) { sounds.mkdirs(); ctx.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use(i::copyTo) }; length(f) }
                change(id) { it.copy(recordings = it.recordings + Recording(key, name.substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { "Opname" }, f.name, ms)) }
            } catch (e: Exception) { f.delete(); if (e is kotlinx.coroutines.CancellationException) throw e; Log.w("Practice", "opname niet toegevoegd", e); failed += name }
        }
        return failed
    }
    /** Fout als er geen geluid in zit dat deze tablet kan afspelen. */
    private fun length(f: File): Long { val m = MediaMetadataRetriever()
        try { m.setDataSource(f.path); check(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"); return m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong().also { check(it > 0) } } finally { m.release() } }

    // ---- reservekopie ----
    /** Alles wat in de reservekopie hoort, met de naam in het zipbestand. */
    fun files(ids: Collection<String>) = listOf("oefenen.json" to index.baseFile) + ids.flatMap { piece(it).recordings }.map { "opnames/${it.file}" to file(it) }
    /** Vult aan wat ontbreekt: hele stukken, en opnames die een stuk nog niet had. [from] geeft het bestand uit de kopie. */
    fun merge(json: String, ids: Set<String>, from: (String) -> File) {
        val old = read(JSONObject(json)).filterKeys { it in ids }; if (old.isEmpty()) return
        fun fetch(r: Recording) = from(r.file).let { f -> f.exists() && runCatching { sounds.mkdirs(); f.copyTo(file(r), true) }.isSuccess }
        pieces = pieces + old.map { (id, p) -> val have = pieces[id]; val more = p.recordings.filter { r -> have?.recordings.orEmpty().none { it.id == r.id } && fetch(r) }
            id to if (have == null) p.copy(recordings = more) else have.copy(recordings = have.recordings + more) }
        save()
    }

    companion object {
        val PITCH = 430..450
        fun extension(name: String) = name.substringAfterLast('.', "").lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,5}")) } ?: "mp3"

        fun write(pieces: Map<String, Piece>, a: Int): JSONObject = JSONObject().put("version", 1).put("a", a).put("stukken", JSONObject().apply { pieces.forEach { (id, p) -> put(id, JSONObject().put("metronoom", p.tempo.let { t ->
            JSONObject().put("tempo", t.bpm).put("maat", t.meter.label).put("verdeling", t.split).put("accent", t.accent).put("aftellen", t.lead).put("geluid", t.sound).put("rand", t.edge) })
            .put("opnames", JSONArray(p.recordings.map { r -> JSONObject().put("id", r.id).put("naam", r.name).put("bestand", r.file).put("duur", r.ms).put("snelheid", r.speed.toDouble()).put("toon", r.semis).put("volume", r.volume.toDouble()).put("zelfOmslaan", r.follow)
                .put("herhalingen", JSONArray(r.loops.map { JSONObject().put("naam", it.name).put("a", it.a).put("b", it.b) })).put("omslagen", JSONArray(r.turns.map { JSONObject().put("ms", it.ms).put("blad", it.page).put("half", it.half) })) }))) } })

        fun read(o: JSONObject): Map<String, Piece> = o.getJSONObject("stukken").let { all -> all.keys().asSequence().associateWith { id -> val p = all.getJSONObject(id); val t = p.optJSONObject("metronoom") ?: JSONObject()
            Piece(Tempo(t.optInt("tempo", 90).coerceIn(Tempo.RANGE), Meter.entries.firstOrNull { it.label == t.optString("maat") } ?: Meter.M44, t.optInt("verdeling", 1).coerceIn(1, 4), t.optBoolean("accent", true), t.optInt("aftellen").coerceIn(0, 2), t.optBoolean("geluid", true), t.optBoolean("rand", true)),
                p.optJSONArray("opnames").objects().filter { File(it.getString("bestand")).name == it.getString("bestand") }.map { r -> Recording(r.getString("id"), r.getString("naam"), r.getString("bestand"), r.getLong("duur"), r.optDouble("snelheid", 1.0).toFloat().coerceIn(.5f, 1.5f), r.optInt("toon").coerceIn(-12, 12), r.optDouble("volume", 1.0).toFloat().coerceIn(0f, 1f),
                    r.optJSONArray("herhalingen").objects().map { Loop(it.getString("naam"), it.getLong("a"), it.getLong("b")) }, r.optJSONArray("omslagen").objects().map { Turn(it.getLong("ms"), it.getInt("blad"), it.optBoolean("half")) }, r.optBoolean("zelfOmslaan", true)) }) } }
        private fun JSONArray?.objects() = this?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()
    }
}
