package nl.joelnieuwkoop.bladmuziek

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult

/** Zoekt in de semantiekboom van een venster naar tekst die wegvalt en knoppen die buiten beeld, te klein of onder iets anders liggen. */
object Keuring {
    private class Item(val node: SemanticsNode, val name: String, val seen: Rect, val whole: Rect, val touch: Boolean, val up: SemanticsNode?)

    private fun all(n: SemanticsNode): List<SemanticsNode> = if (!n.layoutInfo.isPlaced || n.layoutInfo.isDeactivated) emptyList() else listOf(n) + n.children.flatMap(::all)   // lijsten houden oude rijen achter de hand
    private fun parents(n: SemanticsNode) = generateSequence(n.parent) { it.parent }
    private fun vertical(n: SemanticsNode) = parents(n).firstOrNull { it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
    private fun sideways(n: SemanticsNode) = parents(n).any { it.config.contains(SemanticsProperties.HorizontalScrollAxisRange) }
    private fun name(n: SemanticsNode): String = n.config.getOrNull(SemanticsProperties.Text)?.joinToString()?.ifEmpty { null } ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: n.children.map(::name).firstOrNull { it != "?" } ?: "?"
    private fun touch(n: SemanticsNode) = n.config.let { SemanticsActions.OnClick in it || SemanticsActions.SetProgress in it || SemanticsActions.SetText in it }

    /** [own] zijn namen die de gebruiker zelf kiest: die mogen met puntjes eindigen, maar pas als er genoeg van te lezen is. [end]: er is tot het einde gescrold. */
    fun check(root: SemanticsNode, own: Set<String>, end: Boolean): List<String> {
        val bad = mutableListOf<String>(); val win = Size(root.size.width.toFloat(), root.size.height.toFloat()); val dp = root.layoutInfo.density.density
        val items = all(root).mapNotNull { n ->
            val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(); val t = touch(n) && name(n) != "Close sheet"; if (text.isNullOrEmpty() && !t) return@mapNotNull null
            val slider = SemanticsActions.SetProgress in n.config; val over = if (slider) 11 * dp else 0f   // een schuif van Material steekt onzichtbaar 10 dp uit
            val whole = Rect(n.positionInRoot, Size(n.size.width.toFloat(), n.size.height.toFloat())).let { it.copy(left = it.left + over, right = it.right - over) }; val seen = n.boundsInRoot.let { if (slider) it.intersect(whole) else it }
            if (seen.width <= 0 || seen.height <= 0) { if (vertical(n) == null && !sideways(n)) bad += "'${name(n)}' is helemaal niet te zien"; return@mapNotNull null }
            Item(n, name(n), seen, whole, t, vertical(n))
        }
        for (i in items) {
            if (i.up == null && i.whole.height - i.seen.height > 1.5f * dp) bad += "'${i.name}' is van boven of onder afgeknipt (${i.seen.height} van ${i.whole.height})"
            if (!sideways(i.node) && i.whole.width - i.seen.width > 1.5f * dp) bad += "'${i.name}' is opzij afgeknipt (${i.seen.width} van ${i.whole.width})"
            if (i.seen.left < -1 || i.seen.right > win.width + 1 || (i.up == null && (i.seen.top < -1 || i.seen.bottom > win.height + 1))) bad += "'${i.name}' ligt buiten het venster"
            if (i.touch && i.up == null && !sideways(i.node) && SemanticsActions.SetProgress !in i.node.config) i.node.touchBoundsInRoot.let { if (it.width < 47.5f * dp || it.height < 47.5f * dp) bad += "'${i.name}' is een te kleine knop (${it.width / dp} x ${it.height / dp})" }
            words(i, own)?.let { bad += it }
        }
        // Alles wat je leest of aantikt mag niet onder iets anders liggen. Een lijst mag wel onder de menubalk door schuiven, maar het laatste moet er helemaal onder vandaan kunnen.
        for ((k, a) in items.withIndex()) for (b in items.drop(k + 1)) {
            if (parents(a.node).any { it.id == b.node.id } || parents(b.node).any { it.id == a.node.id }) continue
            val o = a.seen.intersect(b.seen); if (o.width < 2.5f * dp || o.height < 2.5f * dp) continue
            if (a.up?.id != b.up?.id) { val list = if (a.up == null) b else if (b.up == null) a else null
                val last = list?.let { l -> items.filter { it.up?.id == l.up?.id }.maxOf { it.seen.bottom } }
                if (!end || list == null || list.seen.bottom < last!! - 1) continue }
            bad += "'${a.name}' en '${b.name}' liggen over elkaar (${(o.width / dp).toInt()} x ${(o.height / dp).toInt()})"
        }
        return bad.distinct()
    }

    private fun words(i: Item, own: Set<String>): String? {
        val out = mutableListOf<TextLayoutResult>(); i.node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out); val l = out.firstOrNull() ?: return null
        val t = l.layoutInput.text.text; if (t.isEmpty()) return null
        val last = l.getLineEnd(l.lineCount - 1, visibleEnd = true)
        // hasVisualOverflow slaat ook aan op afronding, dus zelf meten.
        val cut = l.isLineEllipsized(l.lineCount - 1) || last < t.trimEnd().length || (0 until l.lineCount).any { l.getLineRight(it) - l.getLineLeft(it) > l.size.width + 1.5f } || l.getLineBottom(l.lineCount - 1) > l.size.height + 2
        if (cut && !(own.any { t in it || it in t } && last >= minOf(t.length, 9))) return "tekst '$t' past niet (${l.size.width} breed, $last van ${t.length} letters)"
        for (r in 0 until l.lineCount - 1) { val e = l.getLineEnd(r); if (e in 1 until t.length && t[e - 1].isLetterOrDigit() && t[e].isLetterOrDigit()) return "'$t' breekt midden in een woord af" }
        return null
    }
}
