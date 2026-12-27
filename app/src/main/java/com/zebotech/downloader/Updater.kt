package com.zebotech.downloader

import android.app.*
import android.content.*
import androidx.core.content.FileProvider
import androidx.work.*
import org.json.JSONObject
import java.io.File
import java.net.URL

data class Release(val version: Int, val apk: String)

object Updater {
    private const val API = "https://api.github.com/repos/mideksaabdurkadir-cmd/zebo-downloader/releases/latest"

    fun check(): Release? {
        val o = JSONObject(URL(API).readText())
        val v = o.getString("tag_name").removePrefix("v").toInt()
        if (v <= BuildConfig.VERSION_CODE) return null
        return Release(v, o.getJSONArray("assets").getJSONObject(0).getString("browser_download_url"))
    }

    fun download(c: Context, r: Release): File {
        val f = File(c.cacheDir, "update.apk")
        URL(r.apk).openStream().use { i -> f.outputStream().use { i.copyTo(it) } }
        return f
    }

    fun install(c: Context, apk: File) {
        val uri = FileProvider.getUriForFile(c, c.packageName + ".files", apk)
        c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

class UpdateWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val r = try { Updater.check() } catch (e: Exception) { return Result.success() } ?: return Result.success()
        val c = applicationContext
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("up", "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(2, Notification.Builder(c, "up").setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("ZEBO DOWNLOADER update").setContentText("Version ${r.version} is ready. Tap to update.")
            .setContentIntent(open).setAutoCancel(true).build())
        return Result.success()
    }
}
