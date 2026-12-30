package nl.joelnieuwkoop.bladmuziek

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Onthoudt welk programma al is binnengevallen, zodat het niet bij elke terugkeer opnieuw gebeurt. */
class Entrance { var shown: String? = null }

/** Staven vallen een voor een op hun plek, met een klein naveertje. */
@Composable
fun Modifier.dropIn(i: Int, key: String, play: Boolean): Modifier {
    val a = remember(key) { Animatable(if (play) 0f else 1f) }
    LaunchedEffect(key) { if (a.value < 1f) { delay(i * 38L); a.animateTo(1f, spring(.6f, 340f)) } }
    return graphicsLayer { val t = a.value; alpha = (t * 2).coerceIn(0f, 1f); translationY = (t - 1) * 70.dp.toPx(); rotationZ = (1 - t) * if (i % 2 == 0) -2.5f else 2.5f }
}
