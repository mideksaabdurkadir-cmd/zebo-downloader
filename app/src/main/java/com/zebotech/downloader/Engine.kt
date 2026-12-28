package com.zebotech.downloader

import android.content.Context
import android.util.Log
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class Job(val id: String, val url: String, val format: String, val title: String, val thumb: String,
    val status: String = "Waiting", val percent: Float = 0f, val detail: String = "", val uri: String = "",
    val created: Long = System.currentTimeMillis(), val finished: Long = 0, val size: Long = 0)

object Engine {
    val jobs = MutableStateFlow<List<Job>>(emptyList())
    private var ready = false
    private var app: Context? = null
    var aria2Error = "not started"
        private set

    private val initLock = Any()
    private val updateLock = Any()

    fun init(c: Context) = synchronized(initLock) {
        if (ready) return@synchronized
        YoutubeDL.getInstance().init(c.applicationContext)
        FFmpeg.getInstance().init(c.applicationContext)
        aria2Error = try { Aria2c.getInstance().init(c.applicationContext); "" } catch (e: Exception) { e.message ?: "unavailable" }
        ready = true
    }

    private fun prefs(c: Context) = c.getSharedPreferences("zebo", Context.MODE_PRIVATE)

    /** YouTube changes often, so use the nightly yt-dlp and check once a day. */
    fun refresh(c: Context, force: Boolean = false) = synchronized(updateLock) {
        init(c)
        if (!force && System.currentTimeMillis() - prefs(c).getLong("updated", 0) < 86_400_000) return@synchronized
        YoutubeDL.getInstance().updateYoutubeDL(c.applicationContext, YoutubeDL.UpdateChannel.NIGHTLY)
        prefs(c).edit().putLong("updated", System.currentTimeMillis()).apply()
    }

    /** Separate attempts: default clients first, then fallbacks. */
    fun attempt(url: String, id: String, setup: YoutubeDLRequest.() -> Unit,
        stillWanted: () -> Boolean, progress: (Float, String) -> Unit): YoutubeDLResponse {
        val youtube = url.contains("youtu")
        val clients = if (youtube) listOf("", "android", "web_safari", "tv") else listOf("")
        var last: Exception? = null
        for (client in clients) {
            if (!stillWanted()) break
            try {
                val r = YoutubeDLRequest(url)
                r.addOption("--no-playlist")
                r.addOption("--socket-timeout", "15")
                if (client.isNotEmpty()) r.addOption("--extractor-args", "youtube:player_client=$client")
                r.setup()
                if (client.isNotEmpty()) progress(0f, "Trying $client client (quality may be lower)")
                return YoutubeDL.getInstance().execute(r, id) { p, _, line -> progress(p, line) }
            } catch (e: Exception) {
                Log.w("ZEBO", "client '$client' failed: ${e.message}")
                last = e
            }
        }
        throw last ?: Exception("Cancelled")
    }

    @Synchronized fun load(c: Context) {
        if (app != null) return
        app = c.applicationContext
        val a = JSONArray(prefs(c).getString("jobs", "[]"))
        jobs.value = (0 until a.length()).map { n ->
            val o = a.getJSONObject(n)
            val s = o.getString("status")
            Job(o.getString("id"), o.getString("url"), o.getString("format"), o.getString("title"), o.getString("thumb"),
                if (s in listOf("Waiting", "Downloading", "Processing")) "Paused" else s,
                o.getDouble("percent").toFloat(), o.getString("detail"), o.getString("uri"),
                o.optLong("created"), o.optLong("finished"), o.optLong("size"))
        }
    }

    private fun persist() {
        val c = app ?: return
        val a = JSONArray()
        jobs.value.forEach {
            a.put(JSONObject().put("id", it.id).put("url", it.url).put("format", it.format).put("title", it.title)
                .put("thumb", it.thumb).put("status", it.status).put("percent", it.percent.toDouble())
                .put("detail", it.detail).put("uri", it.uri)
                .put("created", it.created).put("finished", it.finished).put("size", it.size))
        }
        prefs(c).edit().putString("jobs", a.toString()).apply()
    }

    @Synchronized fun change(id: String, f: (Job) -> Job) {
        val old = jobs.value.find { it.id == id } ?: return
        val new = f(old)
        jobs.value = jobs.value.map { if (it.id == id) new else it }
        if (new.status != old.status) persist()
    }

    @Synchronized fun add(j: Job) { jobs.value = listOf(j) + jobs.value; persist() }
    @Synchronized fun remove(id: String) { jobs.value = jobs.value.filter { it.id != id }; persist() }
}
