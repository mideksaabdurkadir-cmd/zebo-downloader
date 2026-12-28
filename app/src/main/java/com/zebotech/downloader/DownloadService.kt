package com.zebotech.downloader

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.util.concurrent.Executors

class DownloadService : Service() {
    companion object { val running: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>() }
    private val queue = Executors.newFixedThreadPool(2)
    private var pending = 0
    override fun onBind(i: Intent?) = null

    private fun note(text: String, pct: Int) = Notification.Builder(this, "dl")
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle("ZEBO DOWNLOADER").setContentText(text)
        .setProgress(100, pct, pct == 0).setOnlyAlertOnce(true).build()

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val id = i?.getStringExtra("id") ?: return START_NOT_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("dl", "Downloads", NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, note("Waiting", 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(1, note("Waiting", 0))
        Engine.load(this)
        if (!running.add(id)) return START_NOT_STICKY
        pending++
        queue.execute {
            try { run(id, nm) } finally { running.remove(id) }
            Handler(Looper.getMainLooper()).post { if (--pending == 0) stopSelf() }
        }
        return START_NOT_STICKY
    }

    private fun run(id: String, nm: NotificationManager) {
        val job = Engine.jobs.value.find { it.id == id } ?: return
        if (job.status != "Waiting") return
        val dir = File(filesDir, "partial/$id").apply { mkdirs() }
        fun wanted() = Engine.jobs.value.find { it.id == id }?.status.let { it == "Downloading" || it == "Processing" }
        try {
            Engine.change(id) { it.copy(status = "Downloading") }
            Engine.init(this)
            val prefs = getSharedPreferences("zebo", 0)
            val mode = prefs.getInt("engine", 0) // 0 automatic, 1 native, 2 aria2
            val split = prefs.getInt("split", 8)
            val perServer = prefs.getInt("perServer", 8)
            val retries = prefs.getInt("retries", 10)
            if (!prefs.getBoolean("resume", true)) dir.listFiles()?.forEach { it.delete() }
            val youtube = job.url.contains("youtu")
            val useAria = Engine.aria2Error.isEmpty() && (mode == 2 || (mode == 0 && !youtube))

            fun start(aria: Boolean) {
                // The native downloader cannot safely continue a segmented aria2 file.
                if (!aria && dir.listFiles()?.any { it.name.endsWith(".aria2") } == true) dir.listFiles()?.forEach { it.delete() }
                val label = if (aria) "aria2" else "native"
                Engine.attempt(job.url, id, {
                    addOption("-o", "${dir.absolutePath}/%(title).80s.%(ext)s")
                    addOption("--retries", retries)
                    addOption("--fragment-retries", retries)
                    if (aria) {
                        addOption("--downloader", "libaria2c.so")
                        if (mode == 0) addOption("--downloader", "dash,m3u8:native")
                        addOption("--external-downloader-args",
                            "aria2c:--summary-interval=1 -x $perServer -s $split -k 1M --max-tries=$retries --retry-wait=3")
                    }
                    addOption("-N", split)
                    if (job.format.startsWith("id:")) {
                        addOption("-f", job.format.removePrefix("id:"))
                    } else if (job.format.all { it.isDigit() }) {
                        addOption("-f", "bv*[height<=${job.format}]+ba/b[height<=${job.format}]")
                        addOption("--merge-output-format", "mp4")
                    } else if (job.format == "best") {
                        addOption("-f", "bv*+ba/b")
                    } else {
                        addOption("-x")
                        addOption("--audio-format", job.format)
                    }
                }, ::wanted) { p, line ->
                    Engine.change(id) {
                        if (!wanted()) it else it.copy(
                            status = if (line.startsWith("[Merger]") || line.startsWith("[ExtractAudio]")) "Processing" else "Downloading",
                            percent = if (p < 0) it.percent else p.coerceAtMost(100f), detail = "$label: $line")
                    }
                    nm.notify(1, note(job.title, p.toInt().coerceIn(0, 100)))
                }
            }
            try {
                start(useAria)
            } catch (e: Exception) {
                if (!useAria || !wanted()) throw e
                android.util.Log.w("ZEBO", "aria2 failed, using native: ${e.message}")
                dir.listFiles()?.forEach { it.delete() }
                start(false)
            }
            if (!wanted()) return
            val file = dir.listFiles()?.filter { !it.name.endsWith(".part") && !it.name.endsWith(".aria2") }?.maxByOrNull { it.length() }
                ?: error("No output file")
            val bytes = file.length()
            val name = file.nameWithoutExtension
            val (where, uri) = save(file)
            Engine.change(id) { it.copy(title = if (it.title.startsWith("Link: ")) name else it.title, status = "Completed", percent = 100f, detail = where, uri = uri, size = bytes, finished = System.currentTimeMillis()) }
            dir.deleteRecursively()
        } catch (e: Exception) {
            if (wanted()) Engine.change(id) { it.copy(status = "Failed", detail = e.message?.takeLast(300) ?: "Failed") }
        } finally {
            if (Engine.jobs.value.none { it.id == id && it.status in listOf("Paused", "Failed", "Waiting") }) dir.deleteRecursively()
        }
    }

    private fun save(f: File): Pair<String, String> {
        if (Build.VERSION.SDK_INT < 29) {
            val out = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), f.name)
            f.copyTo(out, true)
            return out.absolutePath to ""
        }
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, f.name)
            put(MediaStore.Downloads.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension) ?: "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/ZEBO")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("Cannot create file")
        try {
            contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null); throw e
        }
        return "Download/ZEBO/${f.name}" to uri.toString()
    }
}
