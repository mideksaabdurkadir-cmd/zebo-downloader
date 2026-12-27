package com.zebotech.downloader

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Info(val url: String, val title: String, val thumb: String, val seconds: Int, val heights: List<Int>, val extras: List<String>)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    var url by mutableStateOf("")
    var info by mutableStateOf<Info?>(null)
    var message by mutableStateOf("")
    var busy by mutableStateOf(false)
    var tab by mutableStateOf(0)
    var adding by mutableStateOf(false)
    var selected by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var results by mutableStateOf(listOf<Pair<String, String>>())
    var page by mutableStateOf("https://www.google.com")
    private val prefs = app.getSharedPreferences("zebo", 0)
    var wifiOnly by mutableStateOf(prefs.getBoolean("wifi", false))
    var update by mutableStateOf<Release?>(null)
    var accent by mutableStateOf(prefs.getInt("accent", 0))
    var mode by mutableStateOf(prefs.getInt("mode", 2))
    var font by mutableStateOf(prefs.getInt("font", 0))
    var icon by mutableStateOf(prefs.getInt("icon", 0))

    fun look(key: String, v: Int) {
        prefs.edit().putInt(key, v).apply()
        when (key) { "accent" -> accent = v; "mode" -> mode = v; "font" -> font = v; else -> applyIcon(v) }
    }

    private fun applyIcon(v: Int) {
        val c = getApplication<Application>()
        val names = listOf("IconOrange", "IconLime", "IconCyan")
        // Enable the new icon first so the app always has a launcher entry.
        (listOf(v) + names.indices.filter { it != v }).forEach {
            c.packageManager.setComponentEnabledSetting(android.content.ComponentName(c, "${c.packageName}.${names[it]}"),
                if (it == v) 1 else 2, android.content.pm.PackageManager.DONT_KILL_APP)
        }
        icon = v
    }
    private var task: kotlinx.coroutines.Job? = null
    private var processId = ""
    private val cache = mutableMapOf<String, Info>()
    private var warned = ""

    init {
        Engine.load(app); checkUpdate(false)
        // Update the extractor in the background so links are never held up by it.
        viewModelScope.launch(Dispatchers.IO) { try { Engine.refresh(app) } catch (e: Exception) { } }
    }

    fun open(link: String) { if (busy) stopAnalysis(); url = link; info = null; adding = true; analyze() }
    fun setWifi(v: Boolean) { wifiOnly = v; prefs.edit().putBoolean("wifi", v).apply() }

    fun checkUpdate(manual: Boolean) {
        viewModelScope.launch {
            try {
                update = withContext(Dispatchers.IO) { Updater.check() }
                if (manual && update == null) message = "You have the latest version"
            } catch (e: Exception) { if (manual) message = "Update check failed" }
        }
    }

    fun install(r: Release) = work {
        message = "Downloading update"
        val apk = withContext(Dispatchers.IO) { Updater.download(getApplication(), r) }
        Updater.install(getApplication(), apk); message = ""
    }

    /** Direct YouTube search request: skips starting Python. yt-dlp is the fallback. */
    private fun quickSearch(q: String): List<Pair<String, String>> {
        val c = java.net.URL("https://www.youtube.com/youtubei/v1/search?prettyPrint=false").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        val client = JSONObject().put("clientName", "WEB").put("clientVersion", "2.20261201.00.00")
        val body = JSONObject().put("context", JSONObject().put("client", client)).put("query", q)
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val found = mutableListOf<Pair<String, String>>()
        fun walk(x: Any?) {
            if (x is JSONObject) {
                val v = x.optJSONObject("videoRenderer")
                if (v != null) {
                    val title = v.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                    found.add((title ?: "Video") to "https://www.youtube.com/watch?v=" + v.getString("videoId"))
                } else x.keys().forEach { walk(x.opt(it)) }
            } else if (x is org.json.JSONArray) (0 until x.length()).forEach { walk(x.opt(it)) }
        }
        walk(JSONObject(c.inputStream.bufferedReader().readText()))
        return found.take(20)
    }

    fun search() = work {
        if (query.isBlank()) return@work
        results = emptyList(); message = "Searching YouTube"
        processId = "search-" + UUID.randomUUID()
        val text = query
        results = withContext(Dispatchers.IO) {
            val quick = try { quickSearch(text) } catch (e: Exception) { emptyList() }
            quick.ifEmpty {
                Engine.init(getApplication())
                val r = com.yausername.youtubedl_android.YoutubeDLRequest("ytsearch10:$text")
                r.addOption("--flat-playlist"); r.addOption("--dump-single-json")
                val a = JSONObject(YoutubeDL.getInstance().execute(r, processId).out).getJSONArray("entries")
                (0 until a.length()).map { a.getJSONObject(it).optString("title") to a.getJSONObject(it).getString("url") }
            }
        }
        message = ""
    }

    private fun work(block: suspend CoroutineScope.() -> Unit) {
        if (busy) return
        busy = true; message = ""
        task = viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message?.takeLast(300) ?: "Failed" }
            finally { if (task === coroutineContext[kotlinx.coroutines.Job]) busy = false }
        }
    }

    fun analyze() = work {
        info = null
        val link = Regex("https?://\\S+").find(url)?.value ?: error("Invalid URL")
        cache[link]?.let { info = it; return@work }
        val host = Uri.parse(link).host ?: "link"
        processId = "info-" + UUID.randomUUID()
        val id = processId
                val found = withContext(Dispatchers.IO) {
            message = "$host: starting engine"
            Engine.init(getApplication())
            ensureActive()
            message = "$host: reading formats"
            fun dump() = JSONObject(Engine.attempt(link, id, { addOption("--dump-single-json") }, { isActive }) { _, _ -> }.out)
            fun formats(o: JSONObject) = o.optJSONArray("formats").let { f ->
                (0 until (f?.length() ?: 0)).map { f!!.getJSONObject(it) } }
            val o = dump()
            var all = formats(o)
            fun heights() = all.filter { it.optString("vcodec") != "none" }.map { it.optInt("height") }
                .filter { it > 0 }.distinct().sortedDescending()
            // Facebook does not always send every quality: ask once more and merge.
            if ((link.contains("facebook") || link.contains("fb.watch")) && heights().size < 3) {
                message = "$host: checking for more qualities"
                try { all = all + formats(dump()) } catch (e: Exception) { ensureActive() }
            }
            val extras = all.map { it.optString("format_id") }.filter { it == "sd" || it == "hd" }.distinct()
            Info(link, o.optString("title", "Untitled"), o.optString("thumbnail"), o.optInt("duration"), heights(), extras)
        }
        cache[link] = found; info = found; message = ""
    }

    fun stopAnalysis() {
        task?.cancel()
        YoutubeDL.getInstance().destroyProcessById(processId)
        busy = false; message = "Cancelled"
    }

    fun update() = work {
        withContext(Dispatchers.IO) { Engine.refresh(getApplication(), true) }
        cache.clear(); message = "Extractor is up to date"
    }

    fun download(format: String) {
        val link = Regex("https?://\\S+").find(url)?.value ?: return
        // Without analysis yet, start with the link; the title is filled in from the file.
        val i = info ?: Info(link, "Link: " + (Uri.parse(link).host ?: ""), "", 0, emptyList(), emptyList())
        if (info == null && busy) stopAnalysis()
        val net = getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)
        if (wifiOnly && net.isActiveNetworkMetered) { message = "Wi-Fi only is on. Connect to Wi-Fi."; return }
        val key = "${i.url} $format"
        if (warned != key && Engine.jobs.value.any { it.url == i.url && it.format == format && it.status != "Cancelled" }) {
            warned = key; message = "Already in your list. Tap again to download anyway."; return
        }
        val j = Job(UUID.randomUUID().toString(), i.url, format, i.title, i.thumb)
        Engine.add(j); start(j.id); tab = 0; adding = false
    }

    private fun start(id: String) {
        getApplication<Application>().startForegroundService(
            Intent(getApplication(), DownloadService::class.java).putExtra("id", id))
    }

    fun resume(id: String) {
        if (id in DownloadService.running) return
        Engine.change(id) { it.copy(status = "Waiting", detail = "") }
        start(id)
    }

    fun stop(id: String, status: String) {
        Engine.change(id) { it.copy(status = status) }
        YoutubeDL.getInstance().destroyProcessById(id)
    }

    fun delete(j: Job) {
        try { if (j.uri.isNotEmpty()) getApplication<Application>().contentResolver.delete(Uri.parse(j.uri), null, null) }
        catch (e: Exception) { message = "Could not delete the file" }
        File(getApplication<Application>().filesDir, "partial/${j.id}").deleteRecursively()
        Engine.remove(j.id)
    }
}
