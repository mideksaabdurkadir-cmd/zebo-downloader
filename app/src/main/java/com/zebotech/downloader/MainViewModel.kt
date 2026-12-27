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
    private var task: kotlinx.coroutines.Job? = null
    private var processId = ""
    private val cache = mutableMapOf<String, Info>()
    private var warned = ""

    init { Engine.load(app) }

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
        val key = "${i.url} $format"
        if (warned != key && Engine.jobs.value.any { it.url == i.url && it.format == format && it.status != "Cancelled" }) {
            warned = key; message = "Already in your list. Tap again to download anyway."; return
        }
        val j = Job(UUID.randomUUID().toString(), i.url, format, i.title, i.thumb)
        Engine.add(j); start(j.id); tab = 1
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
