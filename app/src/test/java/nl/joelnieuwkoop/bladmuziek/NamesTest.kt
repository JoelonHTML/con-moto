package nl.joelnieuwkoop.bladmuziek
import org.junit.Assert.*
import org.junit.Test
class NamesTest {
    @Test fun `een lege map laat je los`() {
        val all = listOf("Orgel", "Band / Zomer", "Band / Winter")
        assertEquals("Orgel", standing("Orgel", all)); assertEquals("Band", standing("Band", all)); assertEquals("Band / Zomer", standing("Band / Zomer", all))
        assertEquals("Band", standing("Band / Herfst", all)); assertNull(standing("Dienst", all)); assertNull(standing("", all)); assertNull(standing(null, all)); assertEquals("", standing("", all + ""))
    }
    private fun n(s: String) = Names.of(s).let { listOf(it.number, it.title, it.part, it.by) }
    @Test fun `programmastukken`() {
        assertEquals(listOf("11.2", "Voorbeeld Rhapsody", "Mallets", null), n("11 2 Voorbeeld Rhapsody (21-Mallets)"))
        assertEquals(listOf("1", "De Molen", "Mallets", null), n("1 Molen, De (21-Mallet)"))
        assertEquals(listOf("11.1", "Cirkel", null, null), n("11 1 cirkel"))
        assertEquals(listOf("10", "Waarom zing je zo", "Chimes", null), n("10 Waarom zing je zo (21 chimes sc)"))
        assertEquals(listOf(null, "Band on Stage", "Mallets", null), n("Band on Stage (21-Mallet Perc)-1"))
        assertEquals(listOf("8", "Zomer Lied", "Xylofoon", "met jan"), n("8 Zomer Lied (21-Xylophone) met jan"))
    }
    @Test fun `arrangeur is geen titel`() = assertEquals(listOf("15", "Heuvels", "Synthesizer", "arr Jan Voorbeeld"), n("15 Heuvels - arr Jan Voorbeeld (22 synthesizer strings)"))
    @Test fun `orgelstukken`() {
        assertEquals(listOf(null, "Lied in de avond", null, "Jan van Voorbeeld"), n("Lied in de avond  Jan van Voorbeeld 1700000000000"))
        assertEquals(listOf(null, "Als de zon weer schijnt", null, "Zanger"), n("Zanger - Als de zon weer schijnt"))
        assertEquals(listOf(null, "Een nieuw lied (C)", null, "Lied 123"), n("Lied 123 - Een nieuw lied (C)"))
        assertEquals(listOf(null, "Zachtjes gaat de wind j voorbeeld", null, null), n("zachtjes-gaat-de-wind-j-voorbeeld"))
        assertEquals(listOf(null, "Honderd liedjes", null, "456, Bundel"), n("456 - honderd liedjes  Bundel"))
        assertEquals(listOf(null, "Loop met mij mee 1", null, null), n("Loop met mij mee - 1"))
        assertEquals(listOf(null, "Gescand 20200101-1200", null, null), n("Gescand 20200101-1200"))
        assertEquals(listOf(null, "1-Chord Oefen Guide 2020", null, "PDF For Print"), n("1-Chord Oefen Guide 2020 - PDF For Print"))
    }
    @Test fun `map met nummers wordt programma op volgorde`() {
        fun s(t: String, f: String) = Score(t, t, f, 1, t)
        val p = Programs.all(listOf(s("12 C", "Band / Feest"), s("11 2 B", "Band / Feest"), s("2 A", "Band / Feest"), s("Los", "Orgel"), s("Vast", "Orgel"), s("Drie", "Orgel")), emptyList())
        assertEquals(listOf("Feest"), p.map { it.name }); assertEquals(listOf("2 A", "11 2 B", "12 C"), p[0].scores.map { it.title })
    }
    @Test fun `een map houdt zijn kleur als er mappen bij komen`() {
        val one = nextFolderOrder(emptyList(), listOf("Piano", "Band / Feest", "", "Orgel")); assertEquals(listOf("band", "orgel", "piano"), one)
        assertEquals(one + "accordeon", nextFolderOrder(one, listOf("Accordeon", "Piano")))
    }
    @Test fun `zelf aanpassen houdt de bestandsnaam en het nummer`() {
        val s = Score("a", "3 Molenlied (21-Mallets)", "Band", 1, "h"); assertEquals("3 Molenlied", Names.full(s.named))
        assertEquals(s, Names.edit(s, "3 Molenlied", "", "Mallets", "Band"))
        val a = Names.edit(s, "3 Lied van de Molen - deel 2", "Jan Voorbeeld", "", "Orgel")
        assertEquals(Named("3", "Lied van de Molen - deel 2", null, "Jan Voorbeeld"), a.named); assertEquals("3 Molenlied (21-Mallets)", a.title); assertEquals("Orgel", a.folder)
        val b = Names.edit(s, "4 1 Molenlied", "", "Mallets", "Band"); assertEquals(Named("4.1", "Molenlied", "Mallets", null), b.named)
        assertEquals(Named(null, "Molenlied", "Mallets", null), Names.edit(s, "Molenlied", "", "Mallets", "Band").named)
    }
}
