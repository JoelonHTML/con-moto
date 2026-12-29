# De engine achter "Scan verbeteren"

Doel: een slechte scan leest als een nieuwe uitgave. Harde eis: **er verdwijnt of verandert nooit een noot of teken dat bij de muziek hoort.** Bij twijfel blijft het staan zoals het was. De pdf zelf wordt nooit aangepast.

Alles werkt op een hele pagina, een keer berekend en daarna bewaard op schijf. Alle rekencode is gewone Kotlin zonder Android, zodat hij op de Mac te testen is.

## Stappen
1. `ScanFix`: pixels naar inktniveau (`ByteArray`, 0 = papier, 255 = inkt), notenbalken vinden (`ScanFix.Staff`), lijnen en stokken herstellen, stof weg.
2. `Guard`: vergelijkt de inkt van het origineel met het resultaat en zet terug wat ten onrechte weg is.
3. `Blurb`: overbodige tekst boven en onder (copyright, uitgever, stempels). Titel, componist, arrangeur, instrument/partij en alles wat bij het spelen hoort blijft.
4. `Straighten`: scheve en kromme pagina's recht, vuile randen en lege marges eraf. Levert een omkeerbare afbeelding `Warp`, want aantekeningen staan in coordinaten van de oorspronkelijke pagina.
5. `Trace`: inktniveau naar gladde vectorvormen. Daardoor zijn randen strak op elk zoomniveau, ook wit op zwart.

## Afspraken tussen de delen
```kotlin
object Guard { fun restore(before: ByteArray, after: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>): Int }            // past after aan, geeft aantal herstelde vormen
class Word(val text: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val angle: Float, val line: Int)       // pixels van de pagina
object Blurb { fun remove(words: List<Word>, staves: List<ScanFix.Staff>, level: ByteArray, w: Int, h: Int, page: Int): List<FloatArray> }  // te wissen vlakken x0,y0,x1,y1
class Warp { fun toClean(x: Float, y: Float): Pair<Float, Float>; fun toPage(x: Float, y: Float): Pair<Float, Float>; val crop: FloatArray } // alles 0..1 van de pagina
object Straighten { fun find(level: ByteArray, w: Int, h: Int, staves: List<ScanFix.Staff>): Warp; fun apply(level: ByteArray, w: Int, h: Int, warp: Warp): ByteArray }
object Trace { fun shapes(level: ByteArray, w: Int, h: Int): Shapes }
class Shapes(val w: Int, val h: Int, val data: FloatArray /* gesloten krommen, even-odd */) { fun write(o: java.io.OutputStream); companion object { fun read(i: java.io.InputStream): Shapes } }
```
