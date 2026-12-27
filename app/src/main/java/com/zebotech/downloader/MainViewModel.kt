package com.zebotech.downloader

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.mapper.VideoInfo
import kotlinx.coroutines.*
import java.util.UUID

class MainViewModel(app: Application) : AndroidViewModel(app) {
    var url by mutableStateOf("")
    var info by mutableStateOf<VideoInfo?>(null)
    var message by mutableStateOf("")
    var busy by mutableStateOf(false)
    private var analyzed = ""

    private fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true; message = ""
        viewModelScope.launch {
            try { block() } catch (e: Exception) { message = e.message?.takeLast(300) ?: "Failed" }
            busy = false
        }
    }

    fun analyze() = work {
        info = null
        val link = Regex("https?://\\S+").find(url)?.value ?: error("Invalid URL")
        info = withContext(Dispatchers.IO) { Engine.init(getApplication()); YoutubeDL.getInstance().getInfo(link) }
        analyzed = link
    }

    fun update() = work {
        withContext(Dispatchers.IO) {
            Engine.init(getApplication())
            YoutubeDL.getInstance().updateYoutubeDL(getApplication(), YoutubeDL.UpdateChannel.STABLE)
        }
        message = "Extractor is up to date"
    }

    fun download(format: String) {
        val j = Job(UUID.randomUUID().toString(), analyzed, format)
        Engine.add(j)
        getApplication<Application>().startForegroundService(
            Intent(getApplication(), DownloadService::class.java).putExtra("id", j.id))
    }

    fun cancel(id: String) {
        Engine.change(id) { it.copy(status = "Cancelled") }
        YoutubeDL.getInstance().destroyProcessById(id)
    }
}
