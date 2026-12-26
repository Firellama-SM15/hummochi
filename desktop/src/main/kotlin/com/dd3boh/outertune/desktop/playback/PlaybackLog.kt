package com.dd3boh.outertune.desktop.playback

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tiny timestamped log (~/.outertune/playback.log) for click-to-audio latency.
 *
 * WHY: clicking a song could take 7-10s before it was heard,
 * while standalone probes of every component were ~4s. Component timing can't see
 * scheduling/queueing inside the app — so the app now records its own timeline
 * (click → source → file-loaded → PLAYING, plus prefetch start/drop/done).
 * Read this file BEFORE guessing at playback latency again. Best-effort, capped,
 * never throws.
 */
object PlaybackLog {
    private val file = File(System.getProperty("user.home"), ".outertune/playback.log")
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun log(msg: String) {
        runCatching {
            file.parentFile?.mkdirs()
            if (file.length() > 200_000) file.delete()
            file.appendText("${fmt.format(Date())}  $msg\n")
        }
    }
}
