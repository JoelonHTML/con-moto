package nl.joelnieuwkoop.bladmuziek

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class PaletteTest {
    private fun contrast(a: Color, b: Color): Float { val x = a.luminance() + .05f; val y = b.luminance() + .05f; return maxOf(x, y) / minOf(x, y) }
    @Test fun `tekst is in elk palet goed leesbaar`() = palettes.forEach { p ->
        p.bars.forEach { assertTrue("${p.name} ${contrast(it, p.ink[0])}", contrast(it, p.ink[0]) >= 4.5f) }
        p.ink.forEach { assertTrue("${p.name} wit op inkt", contrast(Color.White, it) >= 7f) }
        assertEquals(5, p.bars.size)
    }
}
