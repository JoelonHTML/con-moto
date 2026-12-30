package nl.joelnieuwkoop.bladmuziek

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** Iets wat je kunt toevoegen. */
class AddWay(val icon: ImageVector, val title: String, val sub: String, val go: () -> Unit)

/** Een rond plusje dat een kruisje wordt, met de keuzes als staven erboven. Is daar geen plaats, dan komen ze eronder. */
@Composable
fun AddButton(ways: List<AddWay>) {
    val room = LocalRoom.current; var open by remember { mutableStateOf(false) }; val src = remember { MutableInteractionSource() }
    val shown = remember { MutableTransitionState(false) }; shown.targetState = open
    val turn by animateFloatAsState(if (open) 45f else 0f, spring(.55f, 420f), label = "plus")
    Box {
        Box(Modifier.springy(src).size(if (room.reach) room.menuBar else 56.dp).clip(CircleShape).background(Ink700).clickable(src, null, role = Role.Button) { open = !open }, Alignment.Center) {
            Icon(Icons.Default.Add, "Toevoegen", Modifier.size(30.dp).rotate(turn), Color.White) }
        if (shown.currentState || shown.targetState) {
            val gap = with(LocalDensity.current) { 12.dp.roundToPx() }; var up by remember { mutableStateOf(true) }
            val place = remember(gap) { object : PopupPositionProvider {
                override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                    val above = anchorBounds.top - gap - popupContentSize.height; up = above >= 0
                    return IntOffset((anchorBounds.right - popupContentSize.width).coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)), if (above >= 0) above else (anchorBounds.bottom + gap).coerceAtMost(maxOf(0, windowSize.height - popupContentSize.height)))
                } } }
            Popup(place, { open = false }, PopupProperties(focusable = true)) {
                val from = TransformOrigin(1f, if (up) 1f else 0f); val full = minOf(room.grow(340.dp), room.w - 48.dp)
                AnimatedVisibility(shown, enter = scaleIn(spring(.72f, 480f), .6f, from) + fadeIn(tween(120)), exit = scaleOut(tween(140), .85f, from) + fadeOut(tween(120))) {
                    Surface(Modifier.padding(4.dp), RoundedCornerShape(26.dp), Ink900, Color.White, shadowElevation = 8.dp, border = BorderStroke(1.dp, Ink500)) {
                        Column(Modifier.padding(10.dp).width(full), Arrangement.spacedBy(8.dp), Alignment.End) {
                            ways.forEachIndexed { i, w -> val s = remember { MutableInteractionSource() }
                                // De staaf het dichtst bij de knop springt het eerst op, en is ook de langste.
                                val near = if (up) ways.size - 1 - i else i
                                Row(Modifier.animateEnterExit(slideInVertically(spring(.6f, 380f - near * 90f)) { if (up) it else -it } + fadeIn(tween(160, near * 45))).width(full * (1f - near * .07f)).springy(s).clip(RoundedCornerShape(16.dp))
                                    .background(palette.bars[i % 5]).clickable(s, null, role = Role.Button) { open = false; w.go() }.heightIn(min = 68.dp).padding(14.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                                    Box(Modifier.size(44.dp).background(Ink900, CircleShape), Alignment.Center) { Icon(w.icon, null, Modifier.size(24.dp), palette.bars[i % 5]) }
                                    Column { Text(w.title, color = Ink900, style = display(20)); Text(w.sub, color = Ink900, style = body(15, 500)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
