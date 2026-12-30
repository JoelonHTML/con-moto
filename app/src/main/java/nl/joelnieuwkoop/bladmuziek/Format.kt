package nl.joelnieuwkoop.bladmuziek

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

/** De ruimte die de app nu heeft. Gaat over het venster en niet over het apparaat, zodat ook een gedeeld scherm en draaien goed gaan. */
@Immutable
data class Room(val w: Dp, val h: Dp, val font: Float) {
    /** 1 op een tablet van 12 inch of groter, tot een half in een smal of laag venster. */
    private val k = (minOf(w, h) / 1000.dp).coerceIn(.5f, 1f)
    /** Te laag om een grote kop boven de inhoud te zetten. */
    val low = h < 720.dp
    /** Naast elkaar past niet meer: onderwerpen en bijzaken gaan boven of onder de inhoud. */
    val slim = w < 720.dp
    /** Loopt mee van [small] in het kleinste venster naar [large] op een grote tablet. */
    fun mix(small: Int, large: Int): Int = (small + (large - small) * (k - .5f) * 2).roundToInt()
    fun gap(small: Int, large: Int): Dp = mix(small, large).dp
    /** Extra hoogte voor vaste vakken als de tekst in Android groter staat. */
    fun grow(d: Dp): Dp = d * maxOf(font, 1f)
    /** Groot genoeg om de knoppen van een menuscherm onderin te zetten, binnen bereik van je hand. */
    val reach = !slim && h >= 900.dp
    /** Hoogte van de menubalk onderin, met de ruimte eronder. */
    val menuBar = if (low) 54.dp else gap(56, 64); val menuGap = if (low) 10.dp else gap(12, 22); val menu = menuBar + 14.dp + menuGap
}
val LocalRoom = staticCompositionLocalOf { Room(1056.dp, 1691.dp, 1f) }

@Composable
fun currentRoom(): Room { val s = LocalWindowInfo.current.containerDpSize; return Room(s.width, s.height, LocalDensity.current.fontScale) }

/**
 * Voor vensters met een invulveld. De standaardbreedte van Android (320 dp op een smal scherm) botst met een breder veld: de indeling blijft dan
 * eindeloos heen en weer springen. Zo bepaalt de inhoud de breedte, met een randje vrij.
 */
val FreeWidth = DialogProperties(usePlatformDefaultWidth = false)
fun Modifier.dialogEdge() = padding(horizontal = 16.dp)

/** Past deze tekst, zonder een woord doormidden te breken? */
private fun androidx.compose.ui.text.TextMeasurer.fits(t: String, s: TextStyle, w: Int, lines: Int): Boolean {
    val l = measure(t, s, maxLines = lines, constraints = Constraints(maxWidth = w))
    return !l.didOverflowHeight && (0 until l.lineCount).all { l.getLineRight(it) <= w && l.getLineEnd(it).let { e -> e >= t.length || !t[e - 1].isLetterOrDigit() || !t[e].isLetterOrDigit() } }
}

/** Een grote kop: zo groot als [size], maar kleiner als hij anders niet op [lines] regels past. */
@Composable
fun Kop(text: String, size: Int, modifier: Modifier = Modifier, lines: Int = 1) = BoxWithConstraints(modifier) {
    val m = rememberTextMeasurer(); val font = LocalDensity.current.fontScale; val w = constraints.maxWidth
    val style = remember(text, size, lines, w, font) { var s = size; while (s > 22 && !m.fits(text, display(s, 800), w, lines)) s -= 1 + s / 24; display(s, 800) }
    Text(text, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** Breedte van de breedste tekst, om vooraf te weten wat er naast elkaar past. */
@Composable
fun widest(texts: List<String>, style: TextStyle): Dp { val m = rememberTextMeasurer(); val d = LocalDensity.current; return remember(texts, style, d) { with(d) { texts.maxOf { m.measure(it, style, maxLines = 1).size.width }.toDp() } } }
