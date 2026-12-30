package nl.joelnieuwkoop.bladmuziek

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Een uitgebrachte versie op GitHub. */
data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String?) {
    companion object {
        private const val HOME = "https://github.com/$REPO/releases/download/"

        /** Leest het antwoord van GitHub. Geeft null als er geen bruikbaar app-bestand van onze eigen repo bij zit. */
        fun parse(json: String): Release? {
            val o = JSONObject(json); if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
            val a = o.getJSONArray("assets"); val v = o.getString("tag_name").removePrefix("v")
            return List(a.length()) { a.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") && it.getString("browser_download_url").startsWith(HOME) }
                ?.let { Release(v, o.optString("body").trim(), it.getString("browser_download_url"), it.getLong("size"), it.optString("digest").takeIf { d -> d.startsWith("sha256:") }?.removePrefix("sha256:")) }
        }

        /** 1.10 is nieuwer dan 1.9; iets onleesbaars is nooit nieuwer. */
        fun newer(a: String, than: String): Boolean {
            fun parts(s: String) = s.split(".").map { it.toIntOrNull() }.takeIf { null !in it }?.filterNotNull()
            val x = parts(a) ?: return false; val y = parts(than) ?: return false
            for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
            return false
        }
    }
}

/** De plek waar de versies staan. */
const val REPO = "JoelonHTML/con-moto"

/**
 * Zoekt en plaatst nieuwe versies. Dit is het enige in de app dat internet gebruikt: er wordt alleen iets opgehaald, nooit iets van jou verstuurd.
 * Android zelf weigert een bestand dat niet met dezelfde sleutel is ondertekend als de app die er al staat.
 */
class Updater(private val ctx: Context) {
    sealed interface State {
        data object Idle : State
        data object Looking : State
        data object Latest : State
        data class Found(val r: Release) : State
        data class Loading(val r: Release, val part: Float) : State
        data object Installing : State
        data class Failed(val why: String) : State
    }
    private val prefs = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)
    val version: String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
    var auto by mutableStateOf(prefs.getBoolean("vanzelf", true)); private set
    var state by mutableStateOf<State>(State.Idle); private set
    fun changeAuto(b: Boolean) { auto = b; prefs.edit().putBoolean("vanzelf", b).apply() }

    /** Vanzelf hooguit een keer per dag, en dan zonder melding als er geen internet is. */
    suspend fun checkQuietly() {
        if (!auto || state != State.Idle || System.currentTimeMillis() - prefs.getLong("gekeken", 0) < 20 * 3600_000L) return
        check(); if (state !is State.Found) state = State.Idle
    }

    suspend fun check() {
        if (state is State.Loading || state == State.Installing) return
        state = State.Looking
        state = try {
            val r = withContext(Dispatchers.IO) { open("https://api.github.com/repos/$REPO/releases/latest").let { c -> try { if (c.responseCode == 404) null else { if (c.responseCode != 200) throw IOException("antwoord ${c.responseCode}"); Release.parse(c.inputStream.bufferedReader().readText()) } } finally { c.disconnect() } } }
            prefs.edit().putLong("gekeken", System.currentTimeMillis()).apply()
            if (r != null && Release.newer(r.version, version)) State.Found(r) else State.Latest
        } catch (e: IOException) { State.Failed("Ik kan GitHub niet bereiken. Is de tablet online?") } catch (e: org.json.JSONException) { State.Failed("Ik snap het antwoord van GitHub niet.") }
    }

    private val scope = kotlinx.coroutines.MainScope()
    fun start(r: Release) { scope.launch { install(r) } }

    /** Haalt de versie op, controleert hem en geeft hem aan Android. */
    private suspend fun install(r: Release) {
        if (state is State.Loading || state == State.Installing) return
        state = State.Loading(r, 0f)
        val f = File(ctx.cacheDir, "update.apk")
        try {
            withContext(Dispatchers.IO) {
                val md = MessageDigest.getInstance("SHA-256"); val c = open(r.url); var n = 0L; var shown = 0
                try {
                    if (c.responseCode != 200) throw IOException("antwoord ${c.responseCode}")
                    c.inputStream.use { i -> f.outputStream().use { o -> val b = ByteArray(1 shl 16)
                        while (true) { val k = i.read(b); if (k < 0) break; ensureActive(); o.write(b, 0, k); md.update(b, 0, k); n += k
                            val pct = (n * 100 / r.size.coerceAtLeast(1)).toInt(); if (pct != shown) { shown = pct; withContext(Dispatchers.Main) { state = State.Loading(r, pct / 100f) } } } } }
                } finally { c.disconnect() }
                if (n != r.size || (r.sha256 != null && !md.digest().joinToString("") { "%02x".format(it) }.equals(r.sha256, true))) throw IOException("bestand niet compleet")
            }
            state = State.Installing
            withContext(Dispatchers.IO) { handOver(f) }
        } catch (e: IOException) { android.util.Log.e("Updater", "ophalen", e); state = State.Failed("Het ophalen is niet gelukt. Probeer het nog eens.") }
        finally { f.delete(); if (state is State.Loading) state = State.Idle }
    }

    private fun open(u: String) = (URL(u).openConnection() as HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 20_000; setRequestProperty("User-Agent", "ConMoto"); setRequestProperty("Accept", if ("api." in u) "application/vnd.github+json" else "*/*") }

    private fun handOver(f: File) {
        val pi = ctx.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(ctx.packageName); setSize(f.length()); if (android.os.Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED) }
        val id = pi.createSession(p); val action = "${ctx.packageName}.GEPLAATST.$id"
        pi.openSession(id).use { s ->
            s.openWrite("con-moto.apk", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            ContextCompat.registerReceiver(ctx, object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                        // Android wil eerst zelf een bevestiging; daarna komt er nog een bericht.
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> { IntentCompat.getParcelableExtra(i, Intent.EXTRA_INTENT, Intent::class.java)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; return }
                        PackageInstaller.STATUS_SUCCESS -> state = State.Latest
                        PackageInstaller.STATUS_FAILURE_ABORTED -> state = State.Idle
                        else -> { android.util.Log.e("Updater", "plaatsen $st ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}"); state = State.Failed(if (st == PackageInstaller.STATUS_FAILURE_STORAGE) "Er is te weinig ruimte op de tablet." else "Android kon de nieuwe versie niet plaatsen.") }
                    }
                    ctx.unregisterReceiver(this)
                }
            }, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
            s.commit(PendingIntent.getBroadcast(ctx, id, Intent(action).setPackage(ctx.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
        }
    }
}
