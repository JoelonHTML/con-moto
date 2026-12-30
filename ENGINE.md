# De engine achter "Scan verbeteren"

Doel: een slechte scan leest als een nieuwe uitgave. Harde eis: **er verdwijnt of verandert nooit een noot of teken dat bij de muziek hoort.** Bij twijfel blijft het staan zoals het was. De pdf zelf wordt nooit aangepast.

Alles werkt op een hele pagina, een keer berekend en daarna bewaard op schijf. Alle rekencode is gewone Kotlin zonder Android, zodat hij op de Mac te testen is.

## Stappen
0. `Scratches`: rijen puntjes en strepen van de scanner die dwars over het blad lopen weg, en wat voorbij de rand van het papier meekwam. Loopt binnen `ScanFix.read`, voordat `Guard` kijkt. Een streep telt pas als hij uit veel losse, dunne stukjes op een lijn bestaat; gelijkmatige streepjes (pedaal, 8va, rall. - - -) zijn getekend en blijven.
1. `ScanFix`: pixels naar inktniveau (`ByteArray`, 0 = papier, 255 = inkt), notenbalken vinden (`ScanFix.Staff`), lijnen en stokken herstellen, stof weg.
2. `Guard`: vergelijkt de inkt van het origineel met het resultaat en zet terug wat ten onrechte weg is, ook het ontbrekende stukje van een gebroken haal of notenkop.
3. `Blurb`: overbodige tekst boven en onder (copyright, uitgever, stempels). Titel, componist, arrangeur, instrument/partij en alles wat bij het spelen hoort blijft. Onder de laatste balk gaan ook de makers in een blok met copyright weg als er bovenaan al een naam staat, en de titel met het paginanummer.
4. `Straighten`: scheve en kromme pagina's recht, vuile randen en lege marges eraf. Levert een omkeerbare afbeelding `Warp`, want aantekeningen staan in coordinaten van de oorspronkelijke pagina.
5. `Trace`: inktniveau naar gladde vectorvormen. Daardoor zijn randen strak op elk zoomniveau, ook wit op zwart.

De balklijnen zijn de eerste `Shapes.lines` vormen, zodat de lezer ze zachter kan tekenen dan de noten (`staffInk`). Wat er binnen een lijn van een noot liep is niet te zien; `Trace.weave` trekt schuine halen door en maakt open koppen dicht, maar alleen als het papier in de kop aan de andere kant ook smaller wordt. Een blad met zijn eigen tekening krijgt in plaats daarvan `CleanPage.bare`: stroken over de kale stukken lijn, die de lezer doorschijnend wit maakt.

`Improver` rekent alle stukken met "Scan verbeteren" vooraf uit, zodat ze meteen goed opengaan. Verandert de engine, hoog dan `CleanPage.VERSION` op.

`Engine.run` knoopt alles aan elkaar en levert een `CleanPage`. Een blad dat al scherp en recht is (een digitale pdf) houdt zijn eigen tekening en verliest alleen lege marges en overbodige tekst. Een blad dat de engine niet vertrouwt krijgt alleen wit papier. Gekleurde inkt krijgt een eigen laag; zwart onder markeerstift blijft staan. De lezer bewaart het resultaat per pagina in de cache en tekent bij inzoomen het zichtbare stuk opnieuw.

## Afspraken tussen de delen
```kotlin
object ScanFix {
    fun clean(px, w, h, left, top, right, bottom): List<Staff>      // past de pixels aan (read + paint)
    fun read(px, w, h, left, top, right, bottom): Page              // alleen rekenen: level (0 = papier, 255 = inkt), before, staves, mode, restored, verdict
    fun paint(px, page)                                             // zet level terug in de pixels; gekleurde inkt houdt zijn kleur
    enum class Mode { SCHOON, HERSTELD, VOORZICHTIG }               // digitaal en dus onveranderd / opgeknapt / alleen wit papier
}
object Guard { fun restore(before: ByteArray, after: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>): Int }            // past after aan, geeft aantal herstelde vormen
                                                                    // al aangeroepen in ScanFix.read; daarna nog eens gebruiken mag, bijvoorbeeld na Straighten.apply
class Guard.Verdict(val trust: Boolean, val lost: Int, val made: Float, val bare: Float, val broken: Int)                                         // Guard.judge(before, after, w, h, staves)
class Word(val text: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val angle: Float, val line: Int)       // pixels van de pagina
object Blurb { fun remove(words: List<Word>, staves: List<ScanFix.Staff>, level: ByteArray, w: Int, h: Int, page: Int, keep: List<String> = emptyList()): List<FloatArray> }  // te wissen vlakken x0,y0,x1,y1, precies om de inkt; keep: titel, partij en componist uit Names
class Warp { fun toClean(x: Float, y: Float): Pair<Float, Float>; fun toPage(x: Float, y: Float): Pair<Float, Float>; val crop: FloatArray } // alles 0..1 van de pagina
object Straighten { fun find(level: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>): Warp; fun apply(level: ByteArray, w: Int, h: Int, warp: Warp): ByteArray }
object Trace { fun shapes(level: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff> = emptyList()): Shapes } // staves in de coordinaten van level; elke balklijn wordt dan een strakke strook
class Shapes { val w: Int; val h: Int; val size: Int; val boxes: FloatArray; fun draw(s: Int, pen: Pen); fun write(o: java.io.OutputStream); companion object { fun read(i: java.io.InputStream): Shapes } } // elke vorm apart vullen, nonzero
class ShapesDraw(shapes: Shapes) { fun draw(canvas: Canvas, region: RectF /* 0..1 */, target: RectF, color: Int) }
```

## Tekens in de stijl van het stuk
`Lettering` zoekt in een blad de gedrukte mf, p, rit. enzovoort op en maakt er vormen van (`Glyph`, in balkafstanden). Dat gaat op twee manieren: de woorden die tekstherkenning vindt, en losse vormen tussen de balken, want f en ff leest tekstherkenning zelden. Een teken telt alleen als het lijkt op het gemiddelde van een paar honderd gedrukte voorbeelden (`marks`). `Letters` bewaart ze per stuk, vult aan uit andere stukken en kiest voor cijfers en woorden het lettertype dat er het dichtst bij zit. Een gezette stempel bewaart zijn eigen vorm, zodat hij nooit meer verandert.
