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

data class Info(val url: String, val title: String, val thumb: String, val seconds: Int, val heights: List<Int>)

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
    private var task: kotlinx.coroutines.Job? = null
    private var processId = ""
    private val cache = mutableMapOf<String, Info>()
    private var warned = ""

    init { Engine.load(app); checkUpdate(false) }

    fun open(link: String) { url = link; info = null; adding = true; analyze() }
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

    fun search() = work {
        if (query.isBlank()) return@work
        results = emptyList(); message = "Searching YouTube"
        processId = "search-" + UUID.randomUUID()
        results = withContext(Dispatchers.IO) {
            try { Engine.refresh(getApplication()) } catch (e: Exception) { Engine.init(getApplication()) }
            val r = com.yausername.youtubedl_android.YoutubeDLRequest("ytsearch10:$query")
            r.addOption("--flat-playlist"); r.addOption("--dump-single-json")
            val a = JSONObject(YoutubeDL.getInstance().execute(r, processId).out).getJSONArray("entries")
            (0 until a.length()).map { a.getJSONObject(it).optString("title") to a.getJSONObject(it).getString("url") }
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
            finally { busy = false }
        }
    }

    fun analyze() = work {
        info = null
        val link = Regex("https?://\\S+").find(url)?.value ?: error("Invalid URL")
        cache[link]?.let { info = it; return@work }
        val host = Uri.parse(link).host ?: "link"
        processId = "info-" + UUID.randomUUID()
        val id = processId
        message = "$host: preparing extractor"
        val found = withContext(Dispatchers.IO) {
            try { Engine.refresh(getApplication()) } catch (e: Exception) { Engine.init(getApplication()) }
            ensureActive()
            message = "$host: reading formats (YouTube can take a while)"
            val out = Engine.attempt(link, id, { addOption("--dump-single-json") }, { isActive }) { _, _ -> }.out
            val o = JSONObject(out)
            val formats = o.optJSONArray("formats")
            val heights = (0 until (formats?.length() ?: 0)).map { formats!!.getJSONObject(it) }
                .filter { it.optString("vcodec") != "none" }.map { it.optInt("height") }
                .filter { it > 0 }.distinct().sortedDescending()
            Info(link, o.optString("title", "Untitled"), o.optString("thumbnail"), o.optInt("duration"), heights)
        }
        cache[link] = found; info = found; message = ""
    }

    fun stopAnalysis() {
        task?.cancel()
        YoutubeDL.getInstance().destroyProcessById(processId)
        message = "Analysis cancelled"
    }

    fun update() = work {
        withContext(Dispatchers.IO) { Engine.refresh(getApplication(), true) }
        cache.clear(); message = "Extractor is up to date"
    }

    fun download(format: String) {
        val i = info ?: return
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
