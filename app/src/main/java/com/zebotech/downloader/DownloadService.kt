package com.zebotech.downloader

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.concurrent.Executors

class DownloadService : Service() {
    private val queue = Executors.newSingleThreadExecutor()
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
        pending++
        queue.execute {
            run(id, nm)
            Handler(Looper.getMainLooper()).post { if (--pending == 0) stopSelf() }
        }
        return START_NOT_STICKY
    }

    private fun run(id: String, nm: NotificationManager) {
        val job = Engine.jobs.value.find { it.id == id } ?: return
        if (job.status == "Cancelled") return
        val dir = File(cacheDir, id).apply { mkdirs() }
        try {
            Engine.init(this)
            Engine.change(id) { it.copy(status = "Downloading") }
            val r = YoutubeDLRequest(job.url)
            r.addOption("--no-playlist")
            r.addOption("-o", "${dir.absolutePath}/%(title).80s.%(ext)s")
            if (job.format.all { it.isDigit() }) {
                r.addOption("-f", "bv*[height<=${job.format}]+ba/b[height<=${job.format}]")
                r.addOption("--merge-output-format", "mp4")
            } else if (job.format == "best") {
                r.addOption("-f", "bv*+ba/b")
            } else {
                r.addOption("-x")
                r.addOption("--audio-format", job.format)
            }
            YoutubeDL.getInstance().execute(r, id) { p, eta, line ->
                val pct = p.coerceIn(0f, 100f)
                Engine.change(id) {
                    if (it.status == "Cancelled") it else it.copy(
                        status = if (line.startsWith("[Merger]") || line.startsWith("[ExtractAudio]")) "Processing" else "Downloading",
                        percent = pct, detail = line.ifBlank { "ETA ${eta}s" })
                }
                nm.notify(1, note(job.url, pct.toInt()))
            }
            if (Engine.jobs.value.find { it.id == id }?.status == "Cancelled") return
            val file = dir.listFiles()?.filter { !it.name.endsWith(".part") }?.maxByOrNull { it.length() }
                ?: error("No output file")
            val where = save(file)
            Engine.change(id) { it.copy(status = "Completed", percent = 100f, detail = where) }
        } catch (e: Exception) {
            Engine.change(id) { if (it.status == "Cancelled") it else it.copy(status = "Failed", detail = e.message?.takeLast(300) ?: "Failed") }
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun save(f: File): String {
        if (Build.VERSION.SDK_INT < 29) {
            val out = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), f.name)
            f.copyTo(out, true)
            return out.absolutePath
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
        return "Download/ZEBO/${f.name}"
    }
}
