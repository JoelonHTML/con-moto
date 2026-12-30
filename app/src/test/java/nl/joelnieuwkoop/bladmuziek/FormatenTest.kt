package nl.joelnieuwkoop.bladmuziek

import android.content.Context
import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.ComponentDialog
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import nl.joelnieuwkoop.bladmuziek.gesture.FaceFeatures
import nl.joelnieuwkoop.bladmuziek.gesture.Gesture
import nl.joelnieuwkoop.bladmuziek.gesture.GestureModel
import nl.joelnieuwkoop.bladmuziek.gesture.WinkController
import nl.joelnieuwkoop.bladmuziek.oefenen.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * De echte app in elk vensterformaat, zonder tablet of emulator. Elk scherm wordt getekend (beelden in ../proef-formaten) en gekeurd:
 * geen weggevallen tekst, geen knop buiten beeld of onder iets anders. Alle namen hier zijn verzonnen.
 */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], shadows = [NepPdf::class, NepBlad::class])
abstract class FormatenTest {
    // Animaties springen meteen naar hun eind, dat scheelt veel tijd.
    @get:Rule val rule = createEmptyComposeRule(object : MotionDurationScale { override val scaleFactor = 0f })
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val bad = mutableListOf<String>()
    private lateinit var at: String; private lateinit var app: ActivityController<MainActivity>

    private val sizes = listOf(600 to 960, 800 to 1280, 820 to 1180, 768 to 1024, 1000 to 1600, 1056 to 1691).flatMap { (a, b) -> listOf(a to b, b to a) } + listOf(636 to 800, 360 to 800, 670 to 840, 840 to 670)
    private val zomer = listOf("1 Dorpswals (21-Mallets)", "2 Molenlied (3-Klokkenspel)", "3 1 Vuurtorenmars", "3 2 De lange weg naar huis over de dijk (4-Vibrafoon)", "4 Regen op het pannendak", "5 Bakkersrag (21-Mallets)", "6 Nachttrein", "7 Kermis aan zee (22 synthesizer)", "8 Lindenlaan", "9 Oude veerpont", "10 IJsvogel (21-Xylophone)", "11 Het verloren kompas", "12 Slotmars van de vuurtorenwachters")
    private val orgel = listOf("Avondlied  J. van Verzonnen", "Voorspel in G  M. Bedacht", "Stil wordt het land", "Koraal van de vroege morgen  J. van Verzonnen", "Fantasie over een oud herderslied uit de bergen  M. Bedacht", "Naspel")
    private val names = listOf("Zomer", "Herfstconcert in de dorpskerk", "Fanfare", "Avondmuziek", "Orgel", "Piano", "Winter") + listOf("Jan van Verzonnen / M. Bedacht", "Een heel andere naam voor dit stuk") + (zomer + orgel).flatMap { t -> Names.of(t).let { listOfNotNull(it.title, it.part, it.by) } }

    private fun fill(empty: Boolean) {
        val dir = ctx.filesDir; File(dir, "pdf").mkdirs(); val all = zomer.map { it to "Fanfare / Zomer" } + orgel.map { it to "Orgel / Avondmuziek" } + listOf("Sonatine in F" to "Piano", "Los blad" to "")
        val s = if (empty) emptyList() else all.mapIndexed { i, (t, f) -> File(dir, "pdf/s$i.pdf").writeText("x"); JSONObject().put("id", "s$i").put("title", t).put("folder", f).put("pages", 6).put("hash", "h$i").put("opened", 100 - i).put("seconds", 180) }
        val l = if (empty) emptyList() else listOf(JSONObject().put("id", "herfst").put("name", "Herfstconcert in de dorpskerk").put("scores", JSONArray(listOf(3, 15, 8, 17, 0, 11).map { "s$it" })))
        File(dir, "bibliotheek.json").writeText(JSONObject().put("version", 1).put("scores", JSONArray(s)).put("setlists", JSONArray(l)).toString())
        sides(true)
        val tape = Recording("r1", "Generale repetitie in de dorpskerk", "r1.mp3", 247_000, .8f, -2, 1f, listOf(Loop("Moeilijk stukje", 30_000, 52_000), Loop("Slot", 200_000, 240_000)), listOf(Turn(0, 0), Turn(61_000, 1), Turn(130_000, 2)))
        File(dir, "oefenen.json").writeText(Practice.write(if (empty) emptyMap() else mapOf("s0" to Piece(Tempo(132, Meter.M128, 3, lead = 1), listOf(tape, tape.copy(id = "r2", name = "Alleen begeleiding")))), 440).toString())
    }
    /** Omslaan door aan de zijkant te tikken staat gewoon uit; hier is het de snelste manier om te bladeren. */
    private fun sides(on: Boolean) = ctx.getSharedPreferences("weergave", 0).edit().putBoolean("tikken", on).commit()
    private fun choose(program: String, last: String?) = ctx.getSharedPreferences("programma", 0).edit().clear().putString("gekozen", program).apply { last?.let { putString("laatste-$program", it) } }.commit()

    // ---- bediening ----
    private fun open(w: Int, h: Int, font: Float) {
        RuntimeEnvironment.setQualifiers("w${w}dp-h${h}dp-${if (w > h) "land" else "port"}-mdpi"); RuntimeEnvironment.setFontScale(font); at = "%04dx%04d-%s".format(w, h, if (font == 1f) "gewoon" else "groot")
        app = Robolectric.buildActivity(MainActivity::class.java).setup(); bars(28, 48); rule.mainClock.advanceTimeBy(1500); settle()
    }
    private var inset = 0 to 0
    private fun bars(top: Int, bottom: Int) = rule.runOnUiThread {
        val d = app.get().resources.displayMetrics.density; inset = (top * d).toInt() to (bottom * d).toInt()
        val v = app.get().findViewById<ViewGroup>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(v) { _, _ -> WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, inset.first, 0, 0)).setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, inset.second)).build() }
        v.dispatchApplyWindowInsets(android.view.WindowInsets.Builder().build())
    }
    /** Pdf's en voorkanten worden op de achtergrond getekend; daar weet de testklok niets van. */
    private fun settle(ms: Long = 30) { rule.waitForIdle(); Thread.sleep(ms); rule.waitForIdle() }
    private fun tap(t: String) { rule.onAllNodes(hasClickAction() and (hasText(t) or hasContentDescription(t) or hasAnyDescendant(hasText(t)))).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun touch(x: Float, y: Float = .5f) { rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * x, height * y)) }; settle(20) }
    /** Sluit wat bovenop ligt: een venster, een menu, of anders het scherm zelf. */
    private fun back() { rule.runOnUiThread {
        val v = WindowInspector.getGlobalWindowViews(); val d = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
        if (v.size == 1) app.get().onBackPressedDispatcher.onBackPressed() else if (d is ComponentDialog) d.onBackPressedDispatcher.onBackPressed()
        else for (a in 0..1) v.last().dispatchKeyEvent(KeyEvent(a, KeyEvent.KEYCODE_BACK))
    }; settle(20); assertEquals("$at: er ligt nog iets open", 1, WindowInspector.getGlobalWindowViews().size) }
    private fun toEnd() { rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNodes().forEach { n ->
        repeat(8) { rule.runOnUiThread { n.config.getOrElseNullable(SemanticsActions.ScrollBy) { null }?.action?.invoke(0f, 4000f) }; rule.waitForIdle() } } }

    private fun shot(name: String, end: Boolean = false) {
        rule.waitForIdle()
        val top = rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().last()
        bad += rule.runOnUiThread<List<String>> { Keuring.check(top, names.toSet(), end) }.map { "$at $name: $it" }
        rule.runOnUiThread {
            val vs = WindowInspector.getGlobalWindowViews(); val b = Bitmap.createBitmap(vs[0].width, vs[0].height, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b)
            vs.forEach { v -> val p = IntArray(2); v.getLocationOnScreen(p); if (v !== vs[0] && p[0] == 0 && p[1] == 0) { p[0] = (b.width - v.width) / 2; p[1] = (b.height - v.height) / 2 }
                if (v !== vs[0]) { c.drawColor(0x40000000); if (p[0] < 0 || p[1] < 0 || p[0] + v.width > b.width || p[1] + v.height > b.height) bad += "$at $name: het venster van ${v.width}x${v.height} valt buiten het scherm" }
                c.save(); c.translate(p[0].toFloat(), p[1].toFloat()); v.draw(c); c.restore() }
            val f = File(System.getProperty("beelden")!!, "beelden/$name").apply { mkdirs() }.resolve("$at.png"); saver.execute { f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; b.recycle() }
        }
    }
    /** Beelden wegschrijven kost de meeste tijd, dus dat loopt ernaast. */
    private val saver = ThreadPoolExecutor(2, 2, 1, TimeUnit.SECONDS, LinkedBlockingQueue(8), ThreadPoolExecutor.CallerRunsPolicy())
    @After fun wegschrijven() { saver.shutdown(); saver.awaitTermination(60, TimeUnit.SECONDS) }

    // ---- rondgang ----
    /** Een deel van de rondgang in een verse app. Loopt het vast, dan telt dat als fout en gaat de rest door. */
    private fun part(name: String, w: Int, h: Int, font: Float, block: () -> Unit) {
        runCatching { open(w, h, font); block() }.onFailure { bad += "$at $name: loopt vast, ${it.message?.lineSequence()?.take(2)?.joinToString(" ")?.take(300)} (${it.stackTrace.firstOrNull { t -> t.className.endsWith("FormatenTest") }?.lineNumber})" }
        runCatching { app.close() }
    }
    private fun walk(w: Int, h: Int, font: Float) {
        fill(true); choose("", null); part("leeg", w, h, font) { shot("leeg-programma"); tap("Stukken"); shot("leeg-stukken") }
        fill(false); choose("herfst", "s8"); part("programma", w, h, font) {
            settle(150); shot("programma-lang"); toEnd(); shot("programma-lang-eind", true)
            tap("Ander programma"); shot("kies-programma"); back()
            tap("Aanpassen"); shot("aanpassen-volgorde"); tap(if (w < 480) "Stukken" else "Stukken kiezen"); shot("aanpassen-stukken"); tap("Programma verwijderen"); shot("aanpassen-weg") }
        choose("map:Fanfare / Zomer", null); part("stukken", w, h, font) {
            settle(); shot("programma"); tap("Ander programma"); tap("Nieuw programma"); shot("nieuw-programma"); back()
            tap("Stukken"); settle(250); shot("stukken"); tap("Toevoegen"); shot("toevoegen"); back()
            rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and hasText("Dorpswals")).performSemanticsAction(SemanticsActions.OnLongClick); shot("stuk-aanpassen"); back()
            toEnd(); settle(); shot("stukken-eind", true) }
        part("instellingen", w, h, font) { tap("Instellingen")
            for (t in topics) { tap(t); shot("inst-$t"); if (t in listOf("Weergave", "Kleuren", "Updates")) { toEnd(); shot("inst-$t-eind", true) } } }
        part("lezer", w, h, font) { tap("Speel"); bars(0, 0); settle(200); reader() }
        part("trainen", w, h, font) { rest() }
    }
    private val topics = listOf("Weergave", "Omslaan", "Knipoog", "Aantekeningen", "Scans", "Kleuren", "Scherm", "Bibliotheek", "Updates")
    private fun reader() {
        shot("lezer"); touch(.5f); settle(); shot("lezer-balken"); tap("Donker"); shot("lezer-donker"); tap("Licht"); tap("Tekenen"); shot("lezer-tekenen"); tap("Tekens"); shot("lezer-tekens"); tap("Klaar"); touch(.5f)
        practise()
        tap("Weergave"); shot("lezer-weergave"); toEnd(); shot("lezer-weergave-eind", true); tap("Scrollen"); shot("lezer-weergave-scrollen"); toEnd(); shot("lezer-weergave-eigen", true); back(); settle(120); shot("lezer-scrollen")
        tap("Weergave"); tap("Eén pagina"); back(); touch(.5f); repeat(6) { if (rule.onAllNodesWithText("Hierna").fetchSemanticsNodes().isEmpty()) touch(.9f) }; settle(); shot("lezer-hierna")
        val wink = MainActivity::class.java.getDeclaredField("wink").apply { isAccessible = true }.get(app.get()) as WinkController
        rule.runOnUiThread { wink.onGesture!!(Gesture.BACK) }; touch(.5f); shot("lezer-geen-knipoog")
    }
    /** Zelfde metronoom, maar zonder geluid: hij staat stil op de eerste tel. */
    private class Silent(val fill: (ShortArray) -> Boolean) : Out { override fun start() = true.also { repeat(20) { fill(ShortArray(480)) } }; override fun stop() {}; override fun position() = 4000L }
    private fun practise() {
        Speaker.make = { _, _, _, f -> Silent(f) }
        tap("Oefenen"); shot("oefenen-metronoom"); toEnd(); shot("oefenen-metronoom-eind", true)
        tap("Opname"); shot("oefenen-opname"); tap("Herhalen vanaf hier"); toEnd(); shot("oefenen-opname-eind", true)
        tap("Stemmen"); shot("oefenen-stemmen"); toEnd(); shot("oefenen-stemmen-eind", true)
        tap("Metronoom"); tap("Start"); rule.mainClock.advanceTimeBy(700); settle(); shot("lezer-metronoom"); touch(.5f, .3f); rule.mainClock.advanceTimeBy(300); shot("lezer-metronoom-knoppen"); tap("Metronoom stoppen"); rule.mainClock.advanceTimeBy(600)
    }
    private fun rest() {
        val wink = WinkController(ctx)
        fun set(n: String, v: Any) = rule.runOnUiThread { WinkController::class.java.declaredMethods.first { it.name == "set$n" && it.parameterCount == 1 }.apply { isAccessible = true }.invoke(wink, v) }
        fun put(c: @androidx.compose.runtime.Composable () -> Unit) { rule.runOnUiThread { app.get().setContent { StavenTheme { Surface { c() } } } }; settle() }
        val found = zomer.take(5).mapIndexed { i, t -> Score("p$i", t, "Fanfare / Zomer", 2, "p$i") }.flatMap { Proposal.of(it, Heading("Een heel andere naam voor dit stuk", "Jan van Verzonnen / M. Bedacht", "Klokkenspel")) }
        put { ProposalDialog(found, {}) {} }; shot("namen-gevonden")
        put { ScanDialog(listOf("Fanfare / Zomer", "Orgel / Avondmuziek", "Piano"), {}) { _, _ -> } }; shot("scan-opslaan")
        put { androidx.compose.foundation.layout.Column { TuneDial(Note.of(69.18f), false); TuneDial(Note.of(66.02f), false) } }; shot("stemmen-wijzer")
        put { TrainScreen(wink) {} }; set("Face", true); shot("train-begin")
        tap("Begin"); rule.mainClock.advanceTimeBy(1000); shot("train-kijken"); rule.mainClock.advanceTimeBy(2500); set("BlinkRight", .7f); shot("train-rechts")
        rule.mainClock.advanceTimeBy(90_000); set("BlinkRight", 0f); shot("train-probleem", false)
        set("Model", GestureModel.train(listOf(FloatArray(FaceFeatures.size) to Gesture.NONE, FloatArray(FaceFeatures.size) { 1f } to Gesture.NEXT), epochs = 1)); put {}; put { TrainScreen(wink) {} }; shot("train-klaar")
    }

    /** Elke testklasse hieronder neemt een kwart van de formaten, zodat ze naast elkaar kunnen lopen. */
    protected fun round(quarter: Int) {
        val t = System.nanoTime(); androidx.test.espresso.IdlingPolicies.setMasterPolicyTimeout(30, TimeUnit.SECONDS)
        for (font in listOf(1f, 1.3f)) sizes.forEachIndexed { i, (w, h) -> if (i % 4 == quarter) walk(w, h, font) }
        println("rondgang ${(System.nanoTime() - t) / 1_000_000} ms")
        File(System.getProperty("beelden")!!, "beelden/keuring-$quarter.txt").writeText(bad.joinToString("\n"))
        assertTrue("${bad.size} fouten:\n" + bad.take(60).joinToString("\n"), bad.isEmpty())
    }
    /** Draaien en een gedeeld scherm: het venster verandert terwijl de app open is, en alles blijft staan zoals het stond. */
    protected fun switching() {
        fun resize(w: Int, h: Int) { RuntimeEnvironment.setQualifiers("w${w}dp-h${h}dp-${if (w > h) "land" else "port"}-mdpi"); app.configurationChange(ctx.resources.configuration); at = "wissel-%04dx%04d".format(w, h); settle(120)
            assertEquals(w, WindowInspector.getGlobalWindowViews()[0].width) }
        fun across(name: String, check: () -> Unit) = listOf(636 to 800, 360 to 800, 960 to 600, 1280 to 800).forEach { (w, h) -> resize(w, h); check(); shot(name) }
        fun text(t: String) = assertTrue("$at: '$t' is weg", rule.onAllNodes(hasText(t, substring = true)).fetchSemanticsNodes().isNotEmpty())
        val same = 1280 to 800; fill(false); choose("map:Fanfare / Zomer", "s2"); open(same.first, same.second, 1f)
        tap("Instellingen"); tap("Bibliotheek"); across("wissel-instellingen") { text("Reservekopie") }
        tap("Stukken"); rule.onNode(hasSetTextAction()).performTextInput("dijk"); across("wissel-zoeken") { text("dijk"); text("De lange weg naar huis"); rule.onAllNodesWithText("Bakkersrag").assertCountEquals(0) }
        tap("Programma"); tap("Speel verder"); bars(0, 0); settle(200); touch(.9f); touch(.9f); touch(.5f)   // twee pagina's naast elkaar: nu op 5 en 6
        across("wissel-balk") { text("pagina 5 van 6"); text("Tekenen") }; tap("Tekenen"); tap("Tekens"); across("wissel-lezer") { text("Klaar") }
        app.close(); assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
    /** De knoppen in de bovenbalk: verbeterd geldt alleen voor dit stuk en blijft onthouden, en terug kan met de knop en door het blad klein te knijpen. */
    protected fun topBar() {
        fun on(t: String) = rule.onAllNodesWithText(t).fetchSemanticsNodes().isNotEmpty()
        fun kept() = JSONObject(File(ctx.filesDir, "bibliotheek.json").readText()).getJSONArray("scores").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optBoolean("clean") }.map { it.getString("id") } }
        fill(false); choose("map:Fanfare / Zomer", null); sides(false); open(1056, 1691, 1f)
        tap("Speel"); bars(0, 0); settle(200); touch(.9f); assertTrue("een tik aan de zijkant laat de knoppen niet zien", on("Origineel")); tap("Origineel"); settle(300); assertTrue(on("Verbeterd")); assertEquals(listOf("s0"), kept())
        tap("Terug"); settle(200); assertTrue("niet terug in het menu", on("Ander programma"))
        tap("Speel verder"); settle(200); touch(.5f); assertTrue(on("Verbeterd")); tap("Verbeterd"); settle(300); assertEquals(emptyList<String>(), kept()); touch(.5f)
        fun at(d: Float) = androidx.compose.ui.geometry.Offset(d, 0f)
        fun squeeze(to: Float) {
            rule.onAllNodes(isRoot()).onFirst().performTouchInput {
                val c = center; down(0, c - at(300f)); down(1, c + at(300f))
                for (i in 1..10) { val d = 300f * (1 - (1 - to) * i / 10); updatePointerTo(0, c - at(d)); updatePointerTo(1, c + at(d)); move() }
                up(0); up(1)
            }
            settle(200)
        }
        squeeze(.9f); assertTrue("een klein kneepje mag niet sluiten", !on("Ander programma"))
        squeeze(.4f); assertTrue("knijpen gaat niet terug", on("Ander programma"))
        // Zoeken en mappen zitten in dezelfde balk als de tabs, en werken ook nog na heen en weer gaan.
        repeat(2) { tap("Stukken"); settle(); tap("Orgel 6"); settle(); assertTrue("map kiezen werkt niet", !on("Dorpswals")); tap("Alles 21"); settle(); assertTrue(on("Dorpswals"))
            rule.onNode(hasSetTextAction()).performTextInput("dijk"); settle(); assertTrue("zoeken werkt niet", !on("Dorpswals")); tap("Wissen"); settle(); assertTrue(on("Dorpswals")); tap("Programma"); settle(); assertTrue(on("Speel verder")) }
        app.close()
    }
}

class Formaten1Test : FormatenTest() { @Test fun `elk scherm in elk formaat`() = round(0) }
class Formaten2Test : FormatenTest() { @Test fun `elk scherm in elk formaat`() = round(1) }
class Formaten3Test : FormatenTest() { @Test fun `elk scherm in elk formaat`() = round(2) }
class Formaten4Test : FormatenTest() { @Test fun `elk scherm in elk formaat`() = round(3) }
class FormaatWisselTest : FormatenTest() { @Test fun `van formaat wisselen terwijl de app open is`() = switching() }
class BovenbalkTest : FormatenTest() { @Test fun `knoppen boven het blad`() = topBar() }
