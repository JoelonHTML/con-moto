package nl.joelnieuwkoop.bladmuziek

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Tab(val label: String) { PROGRAM("Programma"), PIECES("Stukken"), SETTINGS("Instellingen") }

/**
 * Wat een menuscherm in de balk onderin zet: [side] naast de tabs (of erboven als dat niet past), [above] altijd op een eigen regel, wit en vast aan de gekozen tab, [beside] alleen als er naast de tabs plek is.
 * Een scherm maakt dit één keer (zie [InBar]); wat verandert, moet de inhoud dus zelf uit een State lezen en niet als waarde vasthouden.
 */
class BarPart(val above: (@Composable () -> Unit)? = null, val side: (@Composable () -> Unit)? = null, val beside: (@Composable () -> Unit)? = null)

/** De schermen leveren hun knoppen hier aan, en [HomeBar] tekent ze. Zo blijft de balk staan als je van scherm wisselt. */
@Stable
class Bar {
    val parts = mutableStateMapOf<Tab, BarPart>()
    /** Hoogte van de balk in pixels, zodat de schermen er genoeg ruimte voor vrijhouden. */
    var height by mutableIntStateOf(0)
}
/** In de balk is minder plaats dan bovenin een scherm. */
const val FIND = "Zoek een stuk"
val BAR_PAD = 18.dp
val LocalBar = staticCompositionLocalOf { Bar() }

/** Zet de knoppen van dit scherm in de balk. */
@Composable
fun InBar(tab: Tab, make: () -> BarPart) { val bar = LocalBar.current; val part = remember { make() }; DisposableEffect(bar, part) { bar.parts[tab] = part; onDispose { } } }

/** Zoveel is er onderin bezet door de balk en de systeembalk eronder. */
@Composable
fun barSpace(): Dp { val room = LocalRoom.current; val tall = with(LocalDensity.current) { LocalBar.current.height.toDp() }
    return WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (room.reach) maxOf(tall, room.menuBar) + room.menuGap else room.menu }

/**
 * De ene balk onderin een menuscherm. Op een groot scherm zitten de knoppen van dat scherm er ook in, met de tabs altijd op dezelfde plek.
 * Op een klein scherm zijn het alleen de tabs.
 */
@Composable
fun HomeBar(tab: Tab, found: Boolean, modifier: Modifier, choose: (Tab) -> Unit) {
    val room = LocalRoom.current; val bar = LocalBar.current; val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val tight = Tab.entries.sumOf { widest(listOf(it.label), body(16, 600)).value.toDouble() }.dp + (30 + 28).dp * 3
    if (!room.reach) return Tabs(tab, found, room.w - 24.dp - 22.dp, false, modifier.padding(bottom = nav + room.menuGap).background(animateColorAsState(if (tab == Tab.PROGRAM) Ink900 else Ink500, label = "menu").value, CircleShape).padding(7.dp), choose)
    val edge = 10.dp; val gap = 10.dp; val inner = minOf(room.w - room.gap(14, 36) * 2, 1000.dp) - edge * 2
    // Naast de tabs moet alles passen wat een scherm kan aanbieden: anders verspringen ze als je wisselt.
    val pills = body(room.mix(16, 18), 600); val pill = BAR_PAD * 2
    val play = listOf("Speel verder", "Ander programma").map { widest(listOf(it), pills) + pill + gap }.reduce { a, b -> a + b } + 60.dp + gap
    val find = widest(listOf(FIND), body(room.mix(17, 20))) + 76.dp + room.menuBar + gap * 2
    val need = maxOf(play, find); val one = inner - need >= tight
    val keys = if (tab == Tab.PIECES) WindowInsets.ime.asPaddingValues().calculateBottomPadding() else 0.dp
    val swap: AnimatedContentTransitionScope<Tab>.() -> ContentTransform = { fadeIn(tween(200, 60)) togetherWith fadeOut(tween(120)) using SizeTransform(false) { _, _ -> spring(.9f, 500f) } }
    Surface(modifier.padding(bottom = maxOf(nav + room.menuGap, keys + 10.dp)).width(inner + edge * 2).onSizeChanged { bar.height = it.height }, RoundedCornerShape(room.menuBar / 2 + edge), Ink900, Color.White, shadowElevation = 6.dp, border = BorderStroke(1.dp, Ink500)) {
        Column(Modifier.padding(edge)) {
            AnimatedContent(tab, Modifier.fillMaxWidth(), swap, label = "erboven") { t -> val part = bar.parts[t]
                Column(Modifier.fillMaxWidth()) { listOfNotNull(part?.side.takeIf { !one }, part?.above).forEach { key(it) { Column(Modifier.fillMaxWidth().padding(bottom = gap), Arrangement.spacedBy(gap)) { it() } } } } }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap), Alignment.CenterVertically) {
                Tabs(tab, found, if (one) inner - need else inner, !one, Modifier.background(Ink700, CircleShape), choose, if (bar.parts[tab]?.above != null) gap else 0.dp)
                if (one) AnimatedContent(tab, Modifier.weight(1f), swap, contentAlignment = Alignment.CenterEnd, label = "ernaast") { t -> Box(Modifier.fillMaxWidth().heightIn(min = room.menuBar), Alignment.CenterEnd) { bar.parts[t]?.let { it.side ?: it.beside }?.let { key(it) { it() } } } }
            }
        }
    }
}

/** De drie tabs. Wordt het krap, dan krimpt eerst de tekst, dan gaan de pictogrammen weg, en op het laatst heeft alleen de gekozen tab nog een naam. */
@Composable
private fun Tabs(tab: Tab, found: Boolean, free: Dp, fill: Boolean, modifier: Modifier, choose: (Tab) -> Unit, neck: Dp = 0.dp) {
    val room = LocalRoom.current; val names = Tab.entries.map { it.label }
    val wide = names.sumOf { widest(listOf(it), body(19, 600)).value.toDouble() }.dp; val tight = names.sumOf { widest(listOf(it), body(16, 600)).value.toDouble() }.dp
    val step = when { free >= wide + (34 + 44).dp * 3 -> 0; free >= tight + (30 + 28).dp * 3 -> 1; free >= tight + 20.dp * 3 -> 2; else -> 3 }
    val places = remember { mutableStateMapOf<Tab, Rect>() }; val at = places[tab]
    val x by animateFloatAsState(at?.left ?: 0f, spring(.68f, 420f), label = "x"); val wideNow by animateFloatAsState(at?.width ?: 0f, spring(.8f, 420f), label = "breed")
    // De hals tussen de gekozen tab en wat er erboven bij hoort.
    val rise by androidx.compose.animation.core.animateDpAsState(neck, spring(.8f, 420f), label = "hals")
    Row(modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier)
        .drawBehind { val up = rise.toPx(); if (at != null && up > 0) { val a = x + size.height * .4f; val b = maxOf(a, x + wideNow - size.height * .4f); val low = size.height / 2
                drawPath(Path().apply { moveTo(a - up * 1.6f, -up - 1); quadraticTo(a, -up, a, up * .5f); lineTo(a, low); lineTo(b, low); lineTo(b, up * .5f); quadraticTo(b, -up, b + up * 1.6f, -up - 1); close() }, Color.White) }
            if (at != null) drawRoundRect(Color.White, Offset(x, 0f), Size(wideNow, size.height), CornerRadius(size.height / 2)) }, Arrangement.spacedBy(4.dp)) {
        Tab.entries.forEach { t -> val on = tab == t; val c by animateColorAsState(if (on) Ink900 else Color.White, label = "tekst"); val named = step < 3 || on
            Row(Modifier.then(if (fill) Modifier.weight(1f) else Modifier).onPlaced { places[t] = it.boundsInParent() }.height(room.menuBar).widthIn(min = 60.dp).clip(CircleShape).selectable(on, role = Role.Tab) { choose(t) }.padding(horizontal = if (step == 0) 22.dp else if (step == 2) 10.dp else 14.dp), Arrangement.spacedBy(if (step == 0) 10.dp else 6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                val fresh = found && t == Tab.SETTINGS
                Box { if (fresh) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-3).dp).size(12.dp).background(Coral, CircleShape))
                    if (step != 2) Icon(when (t) { Tab.PROGRAM -> Icons.Default.FilterList; Tab.PIECES -> Icons.Default.GridView; Tab.SETTINGS -> Icons.Default.Settings }, listOfNotNull(t.label.takeIf { !named }, "Nieuwe versie".takeIf { fresh }).joinToString(", ").ifEmpty { null }, tint = c) else if (fresh) Spacer(Modifier.size(12.dp)) }
                if (named) Text(t.label, color = c, style = body(if (step == 0) 19 else 16, 600), maxLines = 1)
            } }
    }
}
