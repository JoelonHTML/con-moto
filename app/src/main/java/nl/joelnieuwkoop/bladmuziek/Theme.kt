@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
package nl.joelnieuwkoop.bladmuziek

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Een kleurenpalet: drie tinten inkt en vijf kleuren voor de staven. Op elke kleur moet donkere inkt goed leesbaar zijn (zie PaletteTest). */
class Palette(val id: String, val name: String, ink: List<Long>, bars: List<Long>) { val ink = ink.map { Color(it) }; val bars = bars.map { Color(it) } }
val palettes = listOf(
    Palette("zacht", "Zacht", listOf(0xFF24212E, 0xFF383445, 0xFF4D485D), listOf(0xFFF0AC98, 0xFFCDBDE6, 0xFFB0CAE8, 0xFFEFD79A, 0xFFABD8C3)),
    Palette("papier", "Papier", listOf(0xFF2B2823, 0xFF403C35, 0xFF575248), listOf(0xFFDCCDBA, 0xFFCFC9D6, 0xFFC4D0D6, 0xFFE8DDC0, 0xFFC9D5C4)),
    Palette("aarde", "Aarde", listOf(0xFF2A211C, 0xFF40332B, 0xFF58483D), listOf(0xFFD6987A, 0xFFC2A9B0, 0xFF9DB6BA, 0xFFDFC084, 0xFFA9BB94)),
    Palette("zee", "Zee", listOf(0xFF11232C, 0xFF1F3743, 0xFF33505E), listOf(0xFF86BFCB, 0xFFA9B9DE, 0xFF93C9E6, 0xFFE9DBAC, 0xFF93D2C0)),
    Palette("avond", "Avond", listOf(0xFF110F15, 0xFF211E28, 0xFF35303F), listOf(0xFFB4705F, 0xFF9682AF, 0xFF7490B5, 0xFFB99B61, 0xFF6C9E8B)),
    Palette("helder", "Helder", listOf(0xFF17151F, 0xFF2A2636, 0xFF3A3549), listOf(0xFFFF6B4A, 0xFFC79BFF, 0xFF7DB2FF, 0xFFFFC83D, 0xFF4FD6A5)),
    Palette("zwartwit", "Zwart-wit", listOf(0xFF000000, 0xFF1C1C1C, 0xFF333333), listOf(0xFFE4E4E4, 0xFFD2D2D2, 0xFFC2C2C2, 0xFFEEEEEE, 0xFFDADADA)),
)
var palette by mutableStateOf(palettes[0])

val Ink900 get() = palette.ink[0]
val Ink700 get() = palette.ink[1]
val Ink500 get() = palette.ink[2]
val Coral get() = palette.bars[0]
val Lilac get() = palette.bars[1]
val Sky get() = palette.bars[2]
val Sun get() = palette.bars[3]
val Mint get() = palette.bars[4]

private fun family(res: Int, vararg w: Int) = FontFamily(w.map { Font(res, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val Display = family(R.font.bricolage, 500, 700, 800)
val Body = family(R.font.instrument, 400, 500, 600)

fun display(size: Int, weight: Int = 700) = TextStyle(fontFamily = Display, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = if (size > 60) .94.em else 1.08.em, letterSpacing = if (size > 60) (-.03).em else 0.em)
fun body(size: Int, weight: Int = 400) = TextStyle(fontFamily = Body, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = 1.35.em)

/** Bovenste mappen op volgorde van binnenkomst; elke map houdt zo zijn eigen kleur, ook als er later mappen bij komen. */
var folderOrder by mutableStateOf(emptyList<String>())
private fun top(folder: String) = folder.substringBefore(" / ").trim().lowercase()
fun nextFolderOrder(old: List<String>, folders: List<String>) = old + folders.map(::top).filter { it.isNotEmpty() && it !in old }.distinct().sorted()

/** Kleur van de bovenste map. Losse stukken zijn geel. */
fun folderColor(folder: String): Color { val i = folderOrder.indexOf(top(folder)); return if (i < 0) Sun else listOf(Coral, Lilac, Sky, Mint, Sun)[i % 5] }

@Composable
fun StavenTheme(content: @Composable () -> Unit) = androidx.compose.runtime.CompositionLocalProvider(LocalRoom provides currentRoom()) { MaterialTheme(
    colorScheme = lightColorScheme(
        primary = Ink900, onPrimary = Color.White, primaryContainer = Sun, onPrimaryContainer = Ink900,
        secondary = Ink500, onSecondary = Color.White, secondaryContainer = Sun, onSecondaryContainer = Ink900,
        background = Color.White, onBackground = Ink900, surface = Color.White, onSurface = Ink900,
        surfaceVariant = Color(0xFFECEAF1), onSurfaceVariant = Color(0xFF565064), outline = Color(0xFF7C768D),
        surfaceContainer = Color(0xFFF6F5F9), surfaceContainerLow = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFECEAF1),
        inverseSurface = Ink900, inverseOnSurface = Color.White,
    ),
    typography = Typography(
        displayMedium = display(52, 800), displaySmall = display(40, 800), headlineSmall = display(28), titleLarge = display(26), titleMedium = display(20), titleSmall = display(18),
        bodyLarge = body(19), bodyMedium = body(17), bodySmall = body(15), labelLarge = body(17, 600), labelMedium = body(15, 600), labelSmall = body(14, 600),
    ), content = content) }

/** Een staaf veert kort in als je hem aantikt. */
@Composable
fun Modifier.springy(source: MutableInteractionSource): Modifier {
    val down by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) .965f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "veer")
    return graphicsLayer { scaleX = s; scaleY = s }
}
