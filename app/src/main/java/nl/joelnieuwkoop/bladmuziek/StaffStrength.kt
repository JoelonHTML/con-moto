package nl.joelnieuwkoop.bladmuziek

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Hoe sterk de vijf lijnen zijn, met een maat ernaast die meteen meeverandert in de kleuren van het blad. */
@Composable
fun StaffStrength(prefs: ViewPrefs) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("Sterkte van de notenbalk"); Text("Zachtere lijnen, zodat de noten opvallen. Bij stukken met Scan verbeteren aan", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        val ink = if (prefs.dark) Color.White else Color.Black
        Canvas(Modifier.size(150.dp, 76.dp).clip(RoundedCornerShape(13.dp)).background(prefs.sheet).background(Ink900.copy(alpha = .04f))) {
            val gap = 9.dp.toPx(); val top = (size.height - gap * 4) / 2; val thin = 1.2.dp.toPx()
            for (l in 0..4) drawLine(ink.copy(alpha = staffInk), Offset(0f, top + l * gap), Offset(size.width, top + l * gap), thin)
            for ((i, line) in listOf(3f, 2f, 2.5f, 1.5f).withIndex()) { val x = size.width * (.16f + i * .22f); val y = top + line * gap
                rotate(-20f, Offset(x, y)) { drawOval(ink, Offset(x - gap * .62f, y - gap * .44f), Size(gap * 1.24f, gap * .88f)) }
                val up = line >= 2f; val sx = if (up) x + gap * .56f else x - gap * .56f; drawLine(ink, Offset(sx, y), Offset(sx, y + if (up) -gap * 3 else gap * 3), thin * 1.3f) }
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Slider(staffInk, prefs::changeStaff, Modifier.weight(1f).semantics { contentDescription = "Sterkte van de notenbalk" }, valueRange = .15f..1f, colors = SliderDefaults.colors(thumbColor = Ink900, activeTrackColor = Ink900, inactiveTrackColor = Ink900.copy(alpha = .18f)))
        Text("${(staffInk * 100).roundToInt()}%", style = body(17, 600))
    }
}
