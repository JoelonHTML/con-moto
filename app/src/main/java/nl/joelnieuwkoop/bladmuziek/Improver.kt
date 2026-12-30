package nl.joelnieuwkoop.bladmuziek

import android.os.Process
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

/**
 * Zet verbeterde bladen vast klaar, zodat een stuk meteen goed opengaat in plaats van te verspringen zodra het rekenwerk klaar is.
 * Loopt op een enkele thread die altijd voorrang geeft aan het scherm.
 */
object Improver {
    /** Hoeveel stukken er nog aan de beurt komen. */
    var left by mutableIntStateOf(0); private set
    private val lane by lazy { Executors.newSingleThreadExecutor { r -> Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "vooruit") }.asCoroutineDispatcher() }
    /** Een blad dat niet lukt proberen we pas weer als de app opnieuw start. */
    private val failed = HashSet<String>()

    /** [scores] op volgorde van belang; [rest] is de adempauze tussen twee bladen. */
    suspend fun run(library: Library, scores: List<Score>, rest: Long) {
        val todo = kotlinx.coroutines.withContext(lane) { scores.filter { s -> s.id !in failed && (0 until s.pages).any { !CleanPage.ready(library.improved(s.id), it) } } }
        try { todo.forEachIndexed { i, s -> left = todo.size - i
            try { val d = PdfDoc.open(library.file(s), library.improved(s.id), s.keep)
                try { for (p in 0 until d.count) if (!CleanPage.ready(library.improved(s.id), p)) { d.improve(p, lane); if (!CleanPage.ready(library.improved(s.id), p)) failed += s.id; delay(rest) } } finally { d.close() }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failed += s.id; Log.w("Improver", "stuk overgeslagen", e) } }
        } finally { left = 0 }
    }
}

/** Titel, partij en componist blijven altijd op het blad staan. */
val Score.keep get() = named.let { listOfNotNull(it.title, it.part, it.by) }
