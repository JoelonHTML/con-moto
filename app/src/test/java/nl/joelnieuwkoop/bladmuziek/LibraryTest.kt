package nl.joelnieuwkoop.bladmuziek

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class LibraryTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private fun write(json: String) = File(ctx.filesDir, "bibliotheek.json").writeText(json)
    private val old = """{"version":1,"scores":[{"id":"a","title":"3 Molenlied (21-Mallets)","folder":"Band","pages":2,"hash":"h","opened":5,"seconds":200,"clean":true}],"setlists":[]}"""

    @Test fun `een oude bibliotheek opent zonder verlies`() { write(old); val s = Library(ctx).score("a")!!
        assertEquals(Score("a", "3 Molenlied (21-Mallets)", "Band", 2, "h", 5, 200, true), s); assertFalse(s.ownView); assertEquals("Mallets", s.named.part) }
    @Test fun `naam en weergave per stuk blijven bewaard`() { write(old); val l = Library(ctx)
        val s = l.score("a")!!.copy(name = "Lied", by = "Jan Voorbeeld", part = "", portrait = ViewMode.HALF, crop = false); l.update(s); val back = Library(ctx).score("a")!!
        assertEquals(s, back); assertNull(back.landscape); assertNull(back.named.part); assertTrue(back.ownView)
        l.update(back.copy(portrait = null, crop = null)); assertFalse(Library(ctx).score("a")!!.ownView) }
    @Test fun `gevonden namen gaan alleen naar het gekozen stuk`() { write(old.replace("}],", "},{\"id\":\"b\",\"title\":\"scan\",\"folder\":\"\",\"pages\":1,\"hash\":\"i\",\"opened\":0,\"seconds\":180}],")); val l = Library(ctx)
        val p = Proposal.of(l.score("b")!!, Heading("Zomeravond", "Jan Voorbeeld", null)); assertEquals(listOf("Titel", "Componist"), p.map { it.what }); assertTrue(p.all { it.on })
        val was = l.score("a"); l.rename(p.groupBy({ it.score.id }, { it::apply })); assertEquals(was, l.score("a")); assertEquals("Zomeravond", Library(ctx).score("b")!!.named.title) }
    @Test fun `de voorkant is die van het blad dat de lezer toont`() { write(old); val l = Library(ctx); val s = l.score("a")!!
        assertEquals("nog niet klaargezet", "", Cover.look(l, s)); val f = CleanPage.file(l.improved("a"), 0); f.parentFile!!.mkdirs()
        f.outputStream().use { CleanPage(CleanPage.Kind.PAPIER, null, null, IntArray(0), Warp.none(100, 140), FloatArray(0)).write(it) }
        val full = Cover.look(l, s, 1f); assertNotEquals("", full); assertNotEquals("de sterkte van de balk telt mee", full, Cover.look(l, s, .4f))
        l.update(s.copy(clean = false)); assertEquals("verbeteren staat uit", "", Cover.look(l, l.score("a")!!)) }
}
