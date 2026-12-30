package nl.joelnieuwkoop.bladmuziek
import org.junit.Assert.*
import org.junit.Test

/** Alle namen hieronder zijn verzonnen. */
class HeadingTest {
    private val list = ArrayList<Word>(); private var n = 0
    /** Een regel met het midden op [cx] (0..1 van de breedte) en letters van [size] hoog, op een blad van 1000 bij 1400. */
    private fun line(s: String, cx: Float, y: Int, size: Int = 14): HeadingTest { var x = cx * 1000 - s.length * size * .3f; for (q in s.split(' ')) { list += Word(q, x, y.toFloat(), x + q.length * size * .6f, y + size.toFloat(), 0f, n); x += (q.length + 1) * size * .6f }; n++; return this }
    private fun read() = Heading.read(list, 1000, 1400)

    @Test fun `titel maker en partij`() { line("Uit de film Het Dorp", .5f, 40).line("ZOMERAVOND AAN DE KADE", .5f, 70, 34).line("Mallet Percussion", .13f, 120).line("Muziek: Jan Voorbeeld", .85f, 120).line("arr. Piet Verzonnen", .86f, 145).line("Allegro moderato", .15f, 180)
        assertEquals(Heading("Zomeravond aan de Kade", "Jan Voorbeeld", "Mallets"), read()) }
    @Test fun `alleen een arrangeur`() { line("Zomeravond", .5f, 70, 34).line("Arranged for Concert Band by PIET VERZONNEN", .75f, 130)
        assertEquals("arr. Piet Verzonnen", read().by) }
    @Test fun `stempel van een vereniging is geen maker`() { line("Zomeravond", .5f, 70, 34).line("Muziekvereniging", .86f, 60, 16).line("De Verzinsels", .86f, 80, 16).line("Jan Voorbeeld", .87f, 150)
        assertEquals("Jan Voorbeeld", read().by) }
    @Test fun `verkeerd gelezen soort orkest is geen maker`() { line("Zomeravond", .5f, 70, 34).line("Eanfars;", .86f, 120); assertNull(read().by) }
    @Test fun `akkoorden tempo en liedtekst zijn geen titel`() { line("Gmaj7", .5f, 200, 40).line("Slowly (q = 72)", .5f, 220, 30).line("a - vond valt en al - les", .5f, 300, 28); assertNull(read().title) }
    @Test fun `titel over twee regels`() { line("DE LANGE WEG", .5f, 60, 30).line("NAAR HUIS", .5f, 98, 28); assertEquals("De Lange Weg Naar Huis", read().title) }
    @Test fun `bestandsnaam wint als de titels op elkaar lijken`() { val h = Heading("Zomerav0nd aan de Kode", "Jan Voorbeeld", null)
        assertEquals(Heading(null, "Jan Voorbeeld", null), h.adds(Names.of("3 Zomeravond aan de kade (21-Mallets)"))); assertTrue(h.adds(Names.of("Zomeravond aan de kade  Iemand")).nothing) }
    @Test fun `naam die niets zegt wordt vervangen`() { val h = Heading("Zomeravond in Mei", null, null)
        for (s in listOf("Gescand 20200101-1200", "scan", "2 zomeravond")) { assertEquals(s, h.title, h.adds(Names.of(s)).title); assertTrue(s, h.sure(Names.of(s))) }
        val other = Names.of("Voorspel"); assertEquals(h.title, h.adds(other).title); assertFalse(h.sure(other)) }
    @Test fun `rommelige bestandsnaam wordt korter en een genummerd stuk niet`() { val h = Heading("Zomeravond in Mei", null, null)
        assertEquals(h.title, h.adds(Names.of("zomeravond-in-mei-jan-voorbeeld-lead-sheet")).title); assertNull(h.adds(Names.of("3 Zomeravond in Mei en Juni")).title) }
}
