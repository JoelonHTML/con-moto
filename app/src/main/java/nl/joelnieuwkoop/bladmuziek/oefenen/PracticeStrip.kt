package nl.joelnieuwkoop.bladmuziek.oefenen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import nl.joelnieuwkoop.bladmuziek.*

/** Zo hoog is de smalle balk, met de ruimte eromheen. */
val StripHeight = 74.dp

/** Blijft in beeld zolang er iets loopt: stoppen, bijsturen, of met een tik op het midden terug naar alle knoppen. */
@Composable
fun PracticeStrip(desk: Desk, accent: Color, modifier: Modifier, more: () -> Unit) = Row(modifier.fillMaxWidth().height(StripHeight).padding(horizontal = 10.dp, vertical = 5.dp).clip(RoundedCornerShape(20.dp)).background(Ink900).padding(horizontal = 7.dp),
    Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { val m = desk.metronome; val tape = desk.tape; val tight = LocalRoom.current.w < 480.dp; val dim = Color.White.copy(alpha = .14f)
    if (m.on) { val t = desk.piece.tempo
        Round(Icons.Default.Stop, "Metronoom stoppen", accent, Ink900) { m.stop() }
        Beats(t, heardNow(m), accent, Color.White.copy(alpha = .28f), Modifier.weight(1f).height(38.dp).clickable(onClickLabel = "Metronoom instellen", onClick = more).semantics { contentDescription = "Metronoom instellen" })
        Round(Icons.Default.Remove, "Langzamer", dim, Color.White) { desk.tempo(t.faster(-1)) }
        Text("${t.bpm}", Modifier.width(LocalRoom.current.grow(48.dp)), color = Color.White, style = display(22), textAlign = TextAlign.Center, maxLines = 1)
        Round(Icons.Default.Add, "Sneller", dim, Color.White) { desk.tempo(t.faster(1)) }
    } else { val r = tape.now ?: return@Row
        Round(if (tape.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (tape.playing) "Opname pauzeren" else "Opname afspelen", accent, Ink900, click = desk::play)
        Round(Icons.Default.Replay5, "5 seconden terug", dim, Color.White) { tape.seek(tape.at - 5000) }
        Slider(tape.at.toFloat(), { tape.seek(it.toLong()) }, Modifier.weight(1f).semantics { contentDescription = "Plek in de opname" }, valueRange = 0f..r.ms.coerceAtLeast(1).toFloat(), colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Ink500))
        if (!tight) Text(clock(tape.at), Modifier.width(LocalRoom.current.grow(58.dp)), color = Color.White, style = body(17, 600), textAlign = TextAlign.Center, maxLines = 1)
        if (desk.learning) { Pill("Klaar", Coral, Ink900) { desk.learned(); tape.pause() }; return@Row }
        Round(Icons.Default.Tune, "Opname instellen", dim, Color.White, click = more)
        Round(Icons.Default.Close, "Opname sluiten", dim, Color.White, click = tape::close)
    }
}

/** De rand van het scherm licht op bij elke tel, breder op de eerste. Bij een rustig scherm wisselt alleen een vlak, zonder verloop. */
@Composable
fun BeatEdge(desk: Desk, accent: Color, free: Boolean, modifier: Modifier = Modifier) { val m = desk.metronome; val c = heardNow(m) ?: return; val t = desk.piece.tempo
    val glow = remember { Animatable(0f) }
    LaunchedEffect(c) { if (Device.calm) glow.snapTo(if (c.beat % 2 == 0) 1f else 0f) else { glow.snapTo(1f); glow.animateTo(0f, tween((60_000 / t.bpm * .8f).toInt().coerceIn(120, 600))) } }
    if (t.edge) Canvas(modifier.fillMaxSize()) { val first = c.beat == 0 && t.meter != Meter.NONE; val w = (if (first) 18 else 9).dp.toPx()
        drawRect(if (first) Coral else accent, androidx.compose.ui.geometry.Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), glow.value, Stroke(w)) }
    // Aftellen zie je groot in beeld; daarna is het blad weer vrij.
    if (c.lead && free) Box(modifier.fillMaxSize(), Alignment.Center) { Box(Modifier.size(190.dp).background(Ink900.copy(alpha = .9f), CircleShape), Alignment.Center) { Text("${c.beat + 1}", color = accent, style = display(110, 800)) } }
}
