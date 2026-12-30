package nl.joelnieuwkoop.bladmuziek

import org.junit.Assert.*
import org.junit.Test

/** Noten en tekens rond de balklijnen van een versleten scan: alles moet er na het opknappen nog precies zo staan. */
class ScanFixMuziekTest {
    private val g = 13f; private val y = 300f
    private fun worn(lines: Int = 5, strength: Float = 1f) = Sheet().apply { for (k in 0..2) staff(120, 1480, y + k * 200, true, strength, lines) }
    private fun Sheet.fix() = pixels(ink = 40, paper = 240, noise = 3).let { it to ScanFix.read(it, w, h) }
    private fun ScanFix.Page.dark(i: Int) = (level[i].toInt() and 255) > 127
    private fun ScanFix.Page.keeps(core: List<Int>, what: String, part: Float = .92f) { val n = core.count { dark(it) }; assertTrue("$what: $n van ${core.size}", core.size > 3 && n >= core.size * part) }
    private fun ScanFix.Page.light(x: Float, y: Float, what: String) = assertFalse("$what moet open zijn", dark(y.toInt() * w + x.toInt()))
    private fun ScanFix.Page.staves(n: Int) { assertEquals("balken", n, staves.size); assertEquals(ScanFix.Mode.HERSTELD, mode) }

    @Test fun `halve noot op een lijn blijft open`() { val s = worn(); val c = s.head(400f, y + 2 * g, .62f, .66f); val stok = s.stem(407.5f, y - g, y + 2 * g); val (_, p) = s.fix()
        p.staves(3); p.keeps(c, "kop"); p.keeps(stok, "stok"); p.light(400f, y + 2 * g - 2.6f, "boven de lijn"); p.light(400f, y + 2 * g + 2.8f, "onder de lijn") }
    @Test fun `hele noot tussen de lijnen blijft open`() { val s = worn(); val c = s.head(500f, y + 1.5f * g, .55f, .8f); val (_, p) = s.fix(); p.keeps(c, "kop"); p.light(500f, y + 1.5f * g, "het gat") }
    @Test fun `lus van de solsleutel blijft open`() { val s = worn(); val c = s.ring(160f, y + 3 * g, 11f, 2.6f) + s.stem(160f, y - g, y + 5 * g, 2f); val (_, p) = s.fix(); p.keeps(c, "sleutel")
        for ((dx, dy) in listOf(-5f to -4.5f, 5f to -4.5f, -5f to 5f, 5f to 5f)) p.light(160f + dx, y + 3 * g + dy, "de lus") }
    @Test fun `punt vlak naast een lijn blijft los`() { val s = worn(); val c = s.dot(520f, y + 1.5f * g, 2.4f); s.head(500f, y + g, 0f); val (_, p) = s.fix(); p.keeps(c, "punt"); p.light(520f, y + 2 * g - 3f, "onder de punt"); p.light(520f, y + g + 2.4f, "boven de punt") }
    @Test fun `boog die een lijn raakt houdt beide einden`() { val s = worn(); val c = s.arc(600f, 760f, y + g, 13f + 3.4f, 3f); val (_, p) = s.fix(); p.keeps(c, "boog", .85f); p.light(680f, y + .55f * g, "tussen boog en lijn") }
    @Test fun `verbindingsboog tussen twee koppen blijft`() { val s = worn(); s.head(700f, y + 1.5f * g, 0f); s.head(760f, y + 1.5f * g, 0f); val c = s.arc(708f, 752f, y + 4.9f * g, -8f, 2.6f); val (_, p) = s.fix(); p.keeps(c, "boog", .85f) }
    @Test fun `fermate en staccato boven de balk blijven`() { val s = worn(); val c = s.arc(840f, 866f, y - 12f, 11f, 3f); val d = s.dot(853f, y - 14f, 2f); val e = s.dot(900f, y - 9f, 2.1f); val (_, p) = s.fix(); p.keeps(c, "boog", .85f); p.keeps(d, "punt"); p.keeps(e, "staccato") }
    @Test fun `vage maatstreep blijft in een stuk`() { val s = worn(); val c = s.box(1000f, y, 1002f, y + 4 * g, .38f); val (_, p) = s.fix(); p.keeps(c, "maatstreep", .8f) }
    @Test fun `kruis en tegenstreep houden hun balkjes`() { val s = worn(); val c = s.stem(300f, y + g - 4, y + 3 * g + 4) + s.stem(306f, y + g - 6, y + 3 * g + 2) + s.box(296f, y + 1.5f * g - 1.6f, 310f, y + 1.5f * g + 1.6f) + s.box(296f, y + 2.4f * g - 1.6f, 310f, y + 2.4f * g + 1.6f); val (_, p) = s.fix(); p.keeps(c, "kruis") }
    @Test fun `kier tussen twee waardestrepen blijft open`() { val s = worn(); val c = s.box(400f, y - 22f, 480f, y - 16f) + s.box(400f, y - 12.6f, 480f, y - 6.6f); val (_, p) = s.fix(); p.keeps(c, "strepen")
        for (x in 410..470 step 10) p.light(x.toFloat(), y - 14.3f, "de kier") }
    @Test fun `balklijnen worden doorlopend en overal even dik`() { val s = worn(); s.head(700f, y + g, 0f); val (_, p) = s.fix(); p.staves(3)
        val dik = (130 until 1470).filter { it !in 680..720 }.map { x -> var m = 0; for (d in -4..4) m += p.level[((y + 2 * g).toInt() + d) * p.w + x].toInt() and 255; m / 255f }
        assertTrue("gat in de lijn", dik.min() > 1f); assertTrue("dikte ${dik.min()} tot ${dik.max()}", dik.max() - dik.min() < .5f) }
    @Test fun `bladen naast elkaar krijgen geen lijn over de vouw`() { val s = Sheet(); for (k in 0..2) { s.staff(80, 740, y + k * 200, true); s.staff(860, 1520, y + k * 200 + 5, true) }; val (_, p) = s.fix(); p.staves(6)
        for (x in 760..840 step 5) for (d in 0..70) p.light(x.toFloat(), y - 5 + d, "de vouw") }
    @Test fun `tekst en kader worden geen balk`() { val s = worn(); val r = kotlin.random.Random(5); s.box(300f, 850f, 900f, 852f); s.box(300f, 1000f, 900f, 1002f)
        for (l in 0..6) { var x = 320f; while (x < 870f) { val n = 3 + r.nextInt(7); s.box(x, 862f + l * 19, x + 2, 874f + l * 19); s.box(x, 868f + l * 19, x + n, 870f + l * 19); x += n + 3 } }
        val (_, p) = s.fix(); p.staves(3) }
    @Test fun `slagwerk op een lijn verliest niets`() { val s = worn(lines = 1); val c = s.head(400f, y, 0f) + s.stem(407f, y - 40, y); val px = s.pixels(ink = 40, paper = 240, noise = 3); val p = ScanFix.read(px, s.w, s.h); assertEquals(0, p.staves.size); p.keeps(c, "noot") }
    @Test fun `digitaal blad blijft tot op de pixel gelijk`() { val s = Sheet(); for (k in 0..2) s.staff(120, 1480, y + k * 200, false); s.head(400f, y + 2 * g, .6f); s.arc(500f, 700f, y - 5, 14f, 3f); val px = s.pixels(ink = 0); val was = px.copyOf()
        val staves = ScanFix.clean(px, s.w, s.h); assertEquals(3, staves.size); assertArrayEquals(was, px) }
    @Test fun `gekleurd potlood over de balk houdt zijn kleur`() { val s = worn(); val px = s.pixels(ink = 40, paper = 240, noise = 3); val red = ArrayList<Int>(); for (x in 500..640) for (d in 0..3) { val i = (y.toInt() + 20 + (x - 500) / 7 + d) * s.w + x; px[i] = 0xFFD83A34.toInt(); red += i }
        ScanFix.clean(px, s.w, s.h); assertTrue(red.all { val c = px[it]; (c shr 16 and 255) - (c and 255) > 90 }) }
    @Test fun `foto zonder balken blijft onaangeroerd`() { val w = 600; val h = 500; val px = IntArray(w * h) { val x = it % w; val yy = it / w; val v = 90 + (x * 120 / w) + yy * 40 / h; (255 shl 24) or (v shl 16) or ((v - 20) shl 8) or (v - 50) }; val was = px.copyOf(); ScanFix.clean(px, w, h); assertArrayEquals(was, px) }

    // ---- vage druk: dunne halen die vastzitten aan sterkere inkt blijven in een stuk

    /** Hoeveel losse delen vormen de punten [core] in het resultaat? */
    private fun ScanFix.Page.parts(core: List<Int>): Int { val left = HashSet<Int>(); for (i in core) for (dy in -1..1) for (dx in -1..1) if (dark(i + dy * w + dx)) left += i + dy * w + dx
        var n = 0; while (left.isNotEmpty()) { val todo = ArrayDeque(listOf(left.first())); left.remove(todo.first()); var size = 1; while (todo.isNotEmpty()) { val i = todo.removeFirst(); for (dy in -1..1) for (dx in -1..1) if (left.remove(i + dy * w + dx)) { todo += i + dy * w + dx; size++ } }; if (size > 3) n++ }; return n }
    @Test fun `vage open noot op een lijn blijft gesloten en hol`() { val s = worn(strength = .5f); val c = s.head(400f, y + 2 * g, .66f, .68f, .32f); val stok = s.stem(408f, y - g, y + 2 * g, 2f); val (_, p) = s.fix()
        p.staves(3); p.keeps(c, "rand van de kop", .85f); p.keeps(stok, "stok"); assertEquals("delen van de kop", 1, p.parts(c)); p.light(400f, y + 2 * g - 2.8f, "boven de lijn"); p.light(400f, y + 2 * g + 3f, "onder de lijn") }
    @Test fun `vage dunne schuine haal door een balklijn blijft heel`() { val s = worn(strength = .5f); s.box(616f, y + 2 * g, 621f, y + 4 * g); val c = s.line(604f, y + 3.4f * g, 617f, y + 2 * g, 1.8f, .3f) + s.line(604f, y + 3.4f * g, 624f, y + 3.4f * g, 1.6f, .3f); val (_, p) = s.fix()
        p.keeps(c, "de vier", .85f); assertEquals("delen van de vier", 1, p.parts(c.filter { it % p.w < 612 })) }
    @Test fun `gestippelde maatstreep en haak worden weer een geheel`() { val s = worn(strength = .5f); val c = ArrayList<Int>(); var q = y; while (q < y + 4 * g) { c += s.box(1000f, q, 1002f, minOf(q + 6, y + 4 * g), .4f); s.box(1000f, q + 6, 1002f, q + 8, .08f); q += 8 }
        val b = ArrayList<Int>(); q = 700f; while (q < 760f) { b += s.box(q, y - 40, q + 7, y - 38, .4f); s.box(q + 7, y - 40, q + 9, y - 38, .08f); q += 9 }
        val (_, p) = s.fix(); assertEquals("maatstreep", 1, p.parts(c)); assertEquals("haak", 1, p.parts(b)) }
    @Test fun `echte stippellijn en punten onder elkaar worden geen streep`() { val s = worn(); for (k in 0..9) s.box(700f + k * 16, y - 40, 708f + k * 16, y - 38); for (k in 0..2) s.dot(520f, y + (k + .5f) * g, 2.4f); val (_, p) = s.fix()
        for (k in 0..8) p.light(712f + k * 16, y - 39, "stippellijn"); for (k in 1..2) for (d in floatArrayOf(-3f, 2.6f)) p.light(520f, y + k * g + d, "tussen de punten") }
    @Test fun `balk met een heel vaag einde loopt door tot de kantlijn`() { val s = Sheet(); s.staff(120, 1480, y, true, .6f); s.staff(120, 1150, y + 200, true, .6f); s.staff(120, 1480, y + 400, true, .6f)
        for (l in 0..4) { var x = 1150; while (x < 1470) { s.box(x.toFloat(), y + 200 + l * g - .8f, x + 6f, y + 200 + l * g + .8f, .1f + .06f * (l % 2)); x += 10 + s.rnd.nextInt(8) } }
        val (_, p) = s.fix(); p.staves(3); for (t in p.staves) assertTrue("einde ${t.x1}", t.x1 > 1465); val t = p.staves[1]; for (l in 0..4) assertEquals(y + 200 + l * g - .5f, t.lines[l][t.size - 5], 1.6f) }
    @Test fun `balk die echt eerder ophoudt wordt niet verlengd`() { val s = Sheet(); s.staff(120, 1480, y, true); s.staff(120, 1000, y + 200, true); s.staff(120, 1480, y + 400, true); s.box(1100f, y + 215, 1300f, y + 225); val (_, p) = s.fix(); p.staves(3); assertTrue(p.staves[1].x1 < 1010) }
    @Test fun `korrelig rustblok wordt dicht, kier tussen grijze strepen niet`() { val s = worn(); val c = s.box(400f, y + 1.6f * g, 700f, y + 2.4f * g); val px = s.pixels(ink = 40, paper = 240, noise = 3); val r = kotlin.random.Random(9)
        for (i in c) if (r.nextInt(4) == 0) { val v = 60 + r.nextInt(50); px[i] = (255 shl 24) or (v shl 16) or (v shl 8) or v }
        // Twee strepen met een halfgrijze kier van twee punten ertussen.
        for (yy in 0..11) for (x in 900..980) { val v = if (yy in 5..6) 135 else 40; px[(y.toInt() - 30 + yy) * s.w + x] = (255 shl 24) or (v shl 16) or (v shl 8) or v }
        val p = ScanFix.read(px, s.w, s.h); p.keeps(c, "rustblok", 1f); val open = (905..975).count { x -> !p.dark((y.toInt() - 30 + 5) * s.w + x) || !p.dark((y.toInt() - 30 + 6) * s.w + x) }; assertTrue("kier open op $open van 71", open > 66) }
    @Test fun `grijze veeg van het kopieerapparaat wordt geen streep`() { val s = worn(); s.box(500f, 100f, 505f, 1000f, .1f); s.box(480f, y - 40, 540f, y - 33); val (_, p) = s.fix(); for (yy in 120..260 step 7) if (yy !in 250..275) p.light(502f, yy.toFloat(), "de veeg") }
}
