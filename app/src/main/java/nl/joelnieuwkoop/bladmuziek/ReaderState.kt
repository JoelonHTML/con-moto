package nl.joelnieuwkoop.bladmuziek

import androidx.compose.ui.graphics.toArgb
import android.content.Context
import android.graphics.RectF
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ViewMode(val label: String) { PAGE("Eén pagina"), TWO("Twee pagina's"), HALF("Halve pagina"), SCROLL("Scrollen") }

/** Weergave-instellingen, gelden voor alle stukken. Staand en liggend hebben elk hun eigen weergave. */
class ViewPrefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("weergave", Context.MODE_PRIVATE)
    private var portrait by mutableStateOf(mode("staand", ViewMode.PAGE))
    private var landscape by mutableStateOf(mode("liggend", ViewMode.TWO))
    var crop by mutableStateOf(p.getBoolean("bijsnijden", true)); private set
    var dark by mutableStateOf(p.getBoolean("donker", false)); private set
    fun mode(land: Boolean) = if (land) landscape else portrait
    fun setMode(land: Boolean, m: ViewMode) { if (land) landscape = m else portrait = m; p.edit().putString(if (land) "liggend" else "staand", m.name).apply() }
    fun changeCrop(b: Boolean) { crop = b; p.edit().putBoolean("bijsnijden", b).apply() }
    fun changeDark(b: Boolean) { dark = b; p.edit().putBoolean("donker", b).apply() }
    // ---- instellingen ----
    var cream by mutableStateOf(p.getBoolean("creme", false)); private set
    var tap by mutableStateOf(p.getBoolean("tikken", false)); private set
    var pedalSwap by mutableStateOf(p.getBoolean("pedaalOmgekeerd", false)); private set
    var flow by mutableStateOf(p.getBoolean("doorNaarVolgende", true)); private set
    var autoClean by mutableStateOf(p.getBoolean("nieuwOpknappen", false)); private set
    var awake by mutableStateOf(p.getBoolean("schermAan", true)); private set
    var pen by mutableStateOf(PenSettings(color = androidx.compose.ui.graphics.Color(p.getInt("penKleur", 0xFFC62828.toInt())), width = p.getFloat("penDikte", .0028f), finger = p.getBoolean("vinger", !PenWatch.supported(ctx)))); private set
    fun changeCream(b: Boolean) { cream = b; put("creme", b) }
    /** Sterkte van de balklijnen op verbeterde bladen, in stapjes zodat niet elk beeld van het schuiven bewaard hoeft. */
    fun changeStaff(v: Float) { staffInk = kotlin.math.round(v * 20) / 20f; p.edit().putFloat("notenbalk", staffInk).apply() }
    init { staffInk = p.getFloat("notenbalk", 1f) }
    fun changeTap(b: Boolean) { tap = b; put("tikken", b) }
    fun changePedalSwap(b: Boolean) { pedalSwap = b; put("pedaalOmgekeerd", b) }
    fun changeFlow(b: Boolean) { flow = b; put("doorNaarVolgende", b) }
    fun changeAutoClean(b: Boolean) { autoClean = b; put("nieuwOpknappen", b) }
    /** Eigen scanner gebruiken, ook als die van Google er is. */
    var ownScan by mutableStateOf(p.getBoolean("eigenScanner", false)); private set
    fun changeOwnScan(b: Boolean) { ownScan = b; put("eigenScanner", b) }
    /** Geen bewegingen; geldt vanaf de volgende start van het scherm, zie [Device.calm]. */
    var calm by mutableStateOf(p.getBoolean("rustig", Device.eink)); private set
    fun changeCalm(b: Boolean) { calm = b; put("rustig", b) }
    val pedals = Pedals(ctx)
    fun changeAwake(b: Boolean) { awake = b; put("schermAan", b) }
    fun changePen(s: PenSettings) { pen = s; p.edit().putInt("penKleur", s.color.toArgb()).putFloat("penDikte", s.width).putBoolean("vinger", s.finger).apply() }
    fun changePalette(c: Palette) { palette = c; p.edit().putString("palet", c.id).apply() }
    private fun put(k: String, b: Boolean) = p.edit().putBoolean(k, b).apply()
    /** De kleur van het blad zelf. */
    val sheet get() = androidx.compose.ui.graphics.Color(if (dark) 0xFF0C0C0B else if (cream) 0xFFFFF6E3 else 0xFFFFFFFF)
    init { palettes.firstOrNull { it.id == p.getString("palet", if (Device.eink) "zwartwit" else null) }?.let { palette = it } }

    private fun mode(k: String, d: ViewMode) = p.getString(k, null)?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() } ?: d
}

class ReaderState(val score: Score, val doc: PdfDoc, private val library: Library, private val onInkChanged: () -> Unit) {
    var page by mutableIntStateOf(0); private set
    /** Alleen bij halve pagina's: false = bovenste helft aan de beurt, true = een half blad verder. */
    var half by mutableStateOf(false); private set
    var zoom by mutableFloatStateOf(1f)
    var panX by mutableFloatStateOf(0f)
    var panY by mutableFloatStateOf(0f)
    val list = LazyListState()
    /** De bladen die nu getekend zijn, voor de overgang van en naar het menu. */
    val views = HashMap<Int, Shown>()
    /** Hoe ver het blad onder je vingers is ingeknepen op weg terug naar het menu; 1 is gewoon. */
    var squeeze by mutableFloatStateOf(1f)
    suspend fun unsqueeze() { if (squeeze < 1f) androidx.compose.animation.core.animate(squeeze, 1f) { v, _ -> squeeze = v } }

    // ---- bladeren ----
    fun resetZoom() { zoom = 1f; panX = 0f; panY = 0f }
    fun goTo(p: Int) { page = p.coerceIn(0, doc.count - 1); half = false; resetZoom() }
    /** Naar een onthouden plek; een half blad telt alleen in de halve weergave. */
    suspend fun show(p: Int, h: Boolean, mode: ViewMode) { if (mode == ViewMode.SCROLL) { if (p != page) { list.scrollToItem(p.coerceIn(0, doc.count - 1)); syncFromList() } } else if (p != page || h != half) { goTo(p); half = h && mode == ViewMode.HALF } }
    /** Eerste pagina van het paar bij twee pagina's naast elkaar. */
    val spread get() = page - page % 2

    /** Geeft false als er in dit stuk niets meer volgt. */
    suspend fun next(mode: ViewMode, land: Boolean): Boolean {
        when (mode) {
            ViewMode.PAGE -> { if (page >= doc.count - 1) return false; goTo(page + 1) }
            ViewMode.TWO -> { if (spread + 2 >= doc.count) return false; goTo(spread + 2) }
            ViewMode.HALF -> when {
                !half && (land || page < doc.count - 1) -> { half = true; resetZoom() }
                page < doc.count - 1 -> goTo(page + 1)
                else -> return false
            }
            ViewMode.SCROLL -> { if (!list.canScrollForward) return false; scroll(0.8f) }
        }
        return true
    }

    suspend fun back(mode: ViewMode, land: Boolean): Boolean {
        when (mode) {
            ViewMode.PAGE -> { if (page == 0) return false; goTo(page - 1) }
            ViewMode.TWO -> { if (spread == 0) return false; goTo(spread - 2) }
            ViewMode.HALF -> when {
                half -> { half = false; resetZoom() }
                page > 0 -> { goTo(page - 1); half = true }
                else -> return false
            }
            ViewMode.SCROLL -> { if (!list.canScrollBackward) return false; scroll(-0.8f) }
        }
        return true
    }
    private suspend fun scroll(part: Float) { list.scrollBy(list.layoutInfo.viewportSize.height * part); syncFromList() }
    fun syncFromList() { page = list.firstVisibleItemIndex.coerceIn(0, doc.count - 1) }

    // ---- aantekeningen ----
    val ink = mutableStateMapOf<Int, List<Ink>>().apply { putAll(library.readInk(score.id)) }
    private data class Change(val page: Int, val before: List<Ink>, val after: List<Ink>)
    private val undo = ArrayDeque<Change>(); private val redo = ArrayDeque<Change>()
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set

    fun ink(p: Int) = ink[p] ?: emptyList()
    fun commit(p: Int, before: List<Ink>, after: List<Ink>) {
        if (before === after) return
        ink[p] = after; undo.addLast(Change(p, before, after)); redo.clear(); if (undo.size > 200) undo.removeFirst(); changed()
    }
    fun undo() { undo.removeLastOrNull()?.let { ink[it.page] = it.before; redo.addLast(it); changed() } }
    fun redo() { redo.removeLastOrNull()?.let { ink[it.page] = it.after; undo.addLast(it); changed() } }
    private fun changed() { canUndo = undo.isNotEmpty(); canRedo = redo.isNotEmpty(); onInkChanged() }

    /** Hoe tekens er in dit stuk uitzien, zodra dat uitgezocht is. */
    var style by mutableStateOf<Style?>(null)

    // ---- uitsnede ----
    val crops = mutableStateMapOf<Int, RectF>()
    var clean by mutableStateOf(doc.clean); private set
    fun changeClean(on: Boolean) { doc.clean = on; clean = on }
    /** Het verbeterde blad, zodra het klaar is en als de schakelaar aan staat. */
    fun plan(p: Int) = if (clean) doc.plans[p] else null
    fun region(p: Int, crop: Boolean) = if (crop) plan(p)?.let(::cropOf) ?: crops[p] ?: FULL else FULL
    fun cropOf(c: CleanPage) = c.crop.let { r -> RectF((r[0] - .012f).coerceAtLeast(0f), (r[1] - .012f).coerceAtLeast(0f), (r[2] + .012f).coerceAtMost(1f), (r[3] + .012f).coerceAtMost(1f)) }
}
