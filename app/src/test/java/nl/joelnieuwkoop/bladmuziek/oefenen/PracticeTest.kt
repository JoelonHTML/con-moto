package nl.joelnieuwkoop.bladmuziek.oefenen

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.joelnieuwkoop.bladmuziek.Library
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class PracticeTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val tape = Recording("r1", "Generale", "r1.mp3", 61_000, .75f, -2, .5f, listOf(Loop("Solo", 1000, 9000)), listOf(Turn(0, 0), Turn(30_000, 0, true)), false)
    private val piece = Piece(Tempo(132, Meter.M68, 2, false, 2, false, false), listOf(tape))
    private fun score(id: String) = """{"id":"$id","title":"Lied $id","folder":"","pages":1,"hash":"h$id","opened":0,"seconds":180}"""
    private fun library(vararg ids: String) = File(ctx.filesDir, "bibliotheek.json").writeText("""{"version":1,"scores":[${ids.joinToString { score(it) }}],"setlists":[]}""")
    private fun sound(name: String, text: String = "geluid") = File(ctx.filesDir, "opnames").apply { mkdirs() }.resolve(name).writeText(text)

    @Test fun `alles komt terug zoals het was`() { val p = Practice(ctx.filesDir); p.change("a") { piece }; p.tune(443); val back = Practice(ctx.filesDir); assertEquals(piece, back.piece("a")); assertEquals(443, back.a); assertEquals(Piece(), back.piece("b")) }
    @Test fun `vreemde waarden worden netjes begrensd`() { val p = Practice.read(JSONObject("""{"stukken":{"a":{"metronoom":{"tempo":9000,"maat":"17/3","verdeling":0},"opnames":[{"id":"x","naam":"n","bestand":"../../weg.mp3","duur":5}]},"b":{}}}"""))
        assertEquals(Tempo(300), p["a"]!!.tempo); assertTrue(p["a"]!!.recordings.isEmpty()); assertEquals(Piece(), p["b"]) }
    @Test fun `een kapot bestand wordt bewaard`() { File(ctx.filesDir, "oefenen.json").writeText("{kapot"); assertEquals(Piece(), Practice(ctx.filesDir).piece("a")); assertTrue(ctx.filesDir.list()!!.any { it.startsWith("oefenen-kapot") }) }
    @Test fun `stuk weg is opname weg`() { library("a", "b"); sound("r1.mp3"); val l = Library(ctx); l.practice.change("a") { piece }; l.delete(l.score("a")!!); assertFalse(File(ctx.filesDir, "opnames/r1.mp3").exists()); assertEquals(Piece(), Practice(ctx.filesDir).piece("a")) }
    @Test fun `extensie blijft veilig`() { assertEquals("mp3", Practice.extension("Lied.MP3")); assertEquals("mp3", Practice.extension("zonder")); assertEquals("mp3", Practice.extension("a.b/../c")); assertEquals("m4a", Practice.extension("a.b.m4a")) }
    @Test fun `onleesbaar bestand wordt niet toegevoegd`() = runBlocking { val f = File(ctx.cacheDir, "geen geluid.mp3").apply { writeText("tekst") }; val p = Practice(ctx.filesDir)
        assertEquals(1, p.add(ctx, "a", listOf(Uri.fromFile(f))).size); assertTrue(p.piece("a").recordings.isEmpty()); assertTrue(File(ctx.filesDir, "opnames").list().orEmpty().isEmpty()) }

    @Test fun `reservekopie neemt opnames mee en vult alleen aan`() = runBlocking {
        library("a", "b"); listOf("a", "b").forEach { File(ctx.filesDir, "pdf").apply { mkdirs() }.resolve("$it.pdf").writeText("x") }; sound("r1.mp3"); sound("r2.mp3", "tweede")
        val l = Library(ctx); val second = tape.copy(id = "r2", file = "r2.mp3"); l.practice.change("a") { piece }; l.practice.change("b") { Piece(recordings = listOf(second)) }
        val zip = File(ctx.cacheDir, "kopie.zip"); l.backup(Uri.fromFile(zip))
        // Stuk a is helemaal weg, stuk b heeft intussen een ander tempo en geen opname meer.
        l.delete(l.score("a")!!); l.practice.remove("b", second); l.practice.change("b") { it.copy(tempo = Tempo(70)) }
        assertEquals(1, l.restore(Uri.fromFile(zip))); val p = Practice(ctx.filesDir)
        assertEquals(piece, p.piece("a")); assertEquals("geluid", p.file(tape).readText()); assertEquals(70, p.piece("b").tempo.bpm); assertEquals(listOf(second), p.piece("b").recordings); assertEquals("tweede", p.file(second).readText()) }
    @Test fun `oude reservekopie zonder oefenen werkt nog`() = runBlocking { library("a"); File(ctx.filesDir, "pdf").apply { mkdirs() }.resolve("a.pdf").writeText("x"); val l = Library(ctx); val zip = File(ctx.cacheDir, "oud.zip"); l.backup(Uri.fromFile(zip)); l.delete(l.score("a")!!); File(ctx.filesDir, "oefenen.json").delete()
        assertEquals(1, l.restore(Uri.fromFile(zip))); assertEquals(Piece(), l.practice.piece("a")) }
}
