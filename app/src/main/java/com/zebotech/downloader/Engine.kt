package com.zebotech.downloader

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.flow.MutableStateFlow

data class Job(val id: String, val url: String, val format: String, val status: String = "Waiting", val percent: Float = 0f, val detail: String = "")

object Engine {
    val jobs = MutableStateFlow<List<Job>>(emptyList())
    private var ready = false

    @Synchronized fun init(c: Context) {
        if (ready) return
        YoutubeDL.getInstance().init(c.applicationContext)
        FFmpeg.getInstance().init(c.applicationContext)
        ready = true
    }

    @Synchronized fun change(id: String, f: (Job) -> Job) {
        jobs.value = jobs.value.map { if (it.id == id) f(it) else it }
    }

    @Synchronized fun add(j: Job) { jobs.value = listOf(j) + jobs.value }
}
