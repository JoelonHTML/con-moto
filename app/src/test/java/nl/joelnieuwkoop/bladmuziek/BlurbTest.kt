package nl.joelnieuwkoop.bladmuziek

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Alle namen en teksten hieronder zijn verzonnen. */
class BlurbTest {
    private val w = 1000; private val h = 1400

    /** Een blad met balken van 300 tot 1100; elke letter is een blokje inkt. */
    private inner class Sheet(staves: Boolean = true) {
        val level = ByteArray(w * h); val words = ArrayList<Word>(); private var line = 0; private val at = HashMap<Word, List<Int>>()
        val staves = if (!staves) emptyList() else listOf(300, 600, 1060).map { y -> ScanFix.Staff(60, Array(5) { l -> FloatArray(880) { y + l * 10f } }, 10f) }
        init { for (s in this.staves) for (l in s.lines) for (x in s.x0..s.x1) level[l[0].toInt() * w + x] = -1 }
        fun dot(x: Int, y: Int, bw: Int, bh: Int) { for (yy in y until y + bh) for (xx in x until x + bw) level[yy * w + xx] = -1 }
        /** Tekst vanaf (x,y), [size] hoog, eventueel gedraaid om dat punt. */
        fun text(s: String, x: Int, y: Int, size: Int = 14, angle: Float = 0f): Sheet { val c = cos(Math.toRadians(angle.toDouble())); val r = sin(Math.toRadians(angle.toDouble())); val step = size * .6; var u = 0.0
            for (t in s.split(' ')) { val ink = ArrayList<Int>(); var x0 = 9999f; var y0 = 9999f; var x1 = 0f; var y1 = 0f
                for (i in t.indices) for (a in 0..(step * 4 * .7).toInt()) for (b in 0..size * 4) { val uu = u + i * step + a / 4.0; val v = b / 4.0; val xx = (x + uu * c - v * r).toInt(); val yy = (y + uu * r + v * c).toInt()
                    if (xx in 0 until w && yy in 0 until h) { ink += yy * w + xx; level[yy * w + xx] = -1; x0 = minOf(x0, xx.toFloat()); y0 = minOf(y0, yy.toFloat()); x1 = maxOf(x1, xx + 1f); y1 = maxOf(y1, yy + 1f) } }
                val q = Word(t, x0, y0, x1, y1, angle, line); words += q; at[q] = ink; u += (t.length + 1) * step }
            line++; return this }
        /** De woorden waarvan alle inkt weg is; een half weggehaald woord is altijd fout. */
        fun gone(page: Int = 0, keep: List<String> = emptyList()): String { val m = BooleanArray(w * h); for (q in Blurb.remove(words, staves, level, w, h, page, keep)) for (y in q[1].toInt() until q[3].toInt()) for (x in q[0].toInt() until q[2].toInt()) m[y * w + x] = true
            wiped = m; return words.filter { q -> val n = at[q]!!.count { m[it] }; assertTrue("half weg: ${q.text}", n == 0 || n == at[q]!!.size); n > 0 }.joinToString(" ") { it.text } }
        var wiped = BooleanArray(0)
        fun head() = text("Zomeravond", 380, 60, 40).text("Mallets", 60, 120, 18).text("Jan Voorbeeld", 740, 120, 18).text("arr. Piet Verzonnen", 700, 150, 18)
    }

    @Test fun `titel componist en partij blijven en copyright gaat weg`() {
        val s = Sheet().head().text("© Copyright 2004 by Verzonnen Music Publishing Ltd.", 250, 1250).text("All Rights Reserved. Used by Permission.", 280, 1270).text("2", 500, 1330)
        assertEquals("© Copyright 2004 by Verzonnen Music Publishing Ltd. All Rights Reserved. Used by Permission.", s.gone())
    }
    @Test fun `rechten in vijf talen en met leesfouten`() {
        for (t in listOf("Alle rechten voorbehouden", "Kopiëren verboden", "Alle Rechte vorbehalten", "Vervielfältigung verboten", "Tous droits réservés", "Reproduction interdite", "Tutti i diritti riservati", "Copyrlght 1998 Verzonnen", "Intemational Copyrigbt Secured", "www.verzonnen-muziek.nl", "No part of this publication may be reproduced"))
            assertEquals(t, Sheet().head().text(t, 300, 1260).gone())
    }
    @Test fun `aanwijzingen onderaan blijven`() {
        for (t in listOf("D.S. al Fine", "D.C. al Coda", "* play with soft mallets", "1. rechterhand rond centrale C", "Mallets", "V.S.", "cresc. poco a poco", "3x herhalen", "Trillers beginnen op de bovennoot", "2/4", "BWV 846", "16:48:50"))
            assertEquals(t, "", Sheet().head().text(t, 300, 1260).gone())
    }
    @Test fun `titel met paginanummer onderaan gaat weg en bovenaan blijft de titel`() {
        assertEquals("Zomeravond - 2", Sheet().text("Zomeravond", 380, 60, 40).text("Mallets", 60, 120, 18).text("Zomeravond - 2", 60, 1300, 12).gone(keep = listOf("Zomeravond")))
    }
    @Test fun `makers onderaan gaan weg als er bovenaan al een naam staat`() {
        fun s() = Sheet().text("Zomeravond", 380, 60, 40).text("arranged by Piet Verzonnen", 600, 150, 18)
        assertEquals("Music by Jan Voorbeeld © 2012 Verzonnen Music Company", s().text("Music by Jan Voorbeeld", 200, 1230, 12).text("© 2012 Verzonnen Music Company", 200, 1248, 12).gone())
    }
    @Test fun `liedtekst en strofen blijven ook vlak boven het copyright`() {
        val s = Sheet().head().text("a - vond valt en al - les zwijgt", 200, 1118).text("2. De maan komt op en al wat leeft", 200, 1160).text("© 2011 Verzonnen Songs", 400, 1290)
        assertEquals("© 2011 Verzonnen Songs", s.gone())
    }
    @Test fun `bestelnummer gaat weg en datum maatnummer en jaartal in de titel niet`() {
        assertEquals("04001197", Sheet().head().text("04001197", 60, 1300).gone()); assertEquals("02.3465.06", Sheet().head().text("02.3465.06", 800, 1300).gone()); assertEquals("H.U. 574", Sheet().head().text("H.U. 574", 480, 1300).gone())
        assertEquals("", Sheet().head().text("152", 60, 1300).text("26-10-2025", 700, 1300).gone())
        assertEquals("", Sheet().text("Zomer 1969", 380, 60, 40).text("Publisher in the rain", 380, 110, 34).gone())
    }
    @Test fun `adres van de uitgever gaat weg ook met een leesfout`() {
        for (t in listOf("Postbus 123 - 1234 AB Verzonnen", "Pos!bus 123 - 1234 AB Verzcnnen", "Postfach 99 Verzonnen")) assertEquals(t, Sheet().head().text(t, 600, 1250).gone())
        assertEquals("Verz Muz Postbus 123 - 1234 AB Verzonnen", Sheet().head().text("Verz Muz", 660, 1215).text("Postbus 123 - 1234 AB Verzonnen", 600, 1260).text("D.C. al Fine", 100, 1215).gone())
        assertEquals("Verz Muz Postbus 123 - 1234 AB Verzonnen", Sheet().head().text("Verz Muz", 660, 1182).text("Postbus 123 - 1234 AB Verzonnen", 600, 1250).text("D.C. al Fine", 100, 1182).gone())
    }
    @Test fun `gedraaid stempel gaat heel weg en wat ernaast staat blijft`() {
        val s = Sheet().head().text("Muziekvereniging", 600, 110, 20, -28f).text("Verzonnen", 640, 125, 20, -28f)
        assertEquals("Muziekvereniging Verzonnen", s.gone())
    }
    @Test fun `opdracht boven de titel gaat weg en ondertitel blijft`() {
        val s = Sheet().text("Dedicated to my son Karel", 400, 30, 14).text("Zomeravond", 380, 60, 40).text("for Vibraphone and Band", 400, 115, 16)
        assertEquals("Dedicated to my son Karel", s.gone())
    }
    @Test fun `reclame voor een cd gaat weg met kader en al`() {
        val s = Sheet().head().text("Recording on / Opname op", 420, 190, 14).text("CD Verzonnen Bergen", 440, 210, 14)
        s.dot(412, 182, 230, 2); s.dot(412, 232, 230, 2); s.dot(412, 182, 2, 52); s.dot(640, 182, 2, 52)
        assertEquals("Recording on / Opname op CD Verzonnen Bergen", s.gone()); assertTrue(s.wiped[183 * w + 500]); assertTrue(s.wiped[200 * w + 413])
    }
    @Test fun `naam die alleen onderaan staat blijft op de eerste bladzijde`() {
        fun s() = Sheet().text("Zomeravond", 380, 60, 40).text("Words and Music by Jan Voorbeeld © 2004 Verzonnen Publishing", 200, 1260)
        assertEquals("© 2004 Verzonnen Publishing", s().gone(0)); assertTrue(s().gone(1).startsWith("Words and Music"))
    }
    @Test fun `voetregel met partij verliest alleen het webadres`() =
        assertEquals("www.verzonnen.nl", Sheet().text("Zomeravond / Mallets 2 / arr. Piet Verzonnen www.verzonnen.nl", 200, 1300).gone(1))
    @Test fun `sterkteteken vlak boven de voetregel blijft`() {
        val s = Sheet().head().text("© 2013 Verzonnen Publishing B.V., The Netherlands", 200, 1250, 12); s.dot(230, 1220, 26, 28)
        s.gone(); assertFalse(s.wiped[1235 * w + 240])
    }
    @Test fun `tekst die een balk raakt blijft`() = assertEquals("", Sheet().head().text("All Rights Reserved Copyright", 300, 1095).gone())
    @Test fun `wat de lezer in een blokje oversloeg gaat mee`() {
        val s = Sheet().head().text("© 2004 by Verzonnen Music Publishing Ltd.", 250, 1250).text("This arrangement © 2009 Verzonnen Publishing", 250, 1270).text("All Rights Reserved. Used by Permission.", 250, 1290)
        s.words.removeAll { it.text == "arrangement" }; s.gone(); assertTrue(s.wiped[1275 * w + 320])
    }
    @Test fun `bekende titel wint van de woordenlijst`() =
        assertEquals("", Sheet().text("Zomeravond", 380, 60, 40).text("Harmonie van Verboden Edition", 60, 200, 16).gone(0, listOf("Harmonie van Verboden Edition")))
    @Test fun `zonder balken of zonder woorden gebeurt er niets`() {
        assertEquals("", Sheet(false).text("Copyright 2004 Verzonnen Publishing", 300, 1260).gone()); assertTrue(Blurb.remove(emptyList(), Sheet().staves, ByteArray(w * h), w, h, 0).isEmpty())
    }
}
