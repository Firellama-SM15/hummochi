package com.dd3boh.outertune.desktop.stats

import com.dd3boh.outertune.desktop.account.HistorySync
import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Turns the player's position into "you listened to this song for N seconds".
 * A song counts once 30 seconds (or half of a short one) have really played;
 * seeking forward adds nothing.
 */
class ListenRecorder(
    private val add: (DesktopPlayer.Track, Double) -> Long,
    private val update: (Long, Double) -> Unit,
) {
    private var track: DesktopPlayer.Track? = null
    private var last = 0.0
    private var heard = 0.0
    private var row: Long? = null
    private var saved = 0.0

    fun onPosition(now: DesktopPlayer.Track?, position: Double, duration: Double, playing: Boolean) {
        val startedOver = duration > 0 && position < 2 && last > duration - 3
        if (now?.videoId != track?.videoId || startedOver) {
            flush()
            track = now
            heard = 0.0
            saved = 0.0
            row = null
        } else if (playing && position - last > 0 && position - last < 2) {
            heard += position - last
        }
        last = position
        val current = track ?: return
        val enough = if (duration > 0) minOf(30.0, duration / 2) else 30.0
        if (row == null) {
            if (heard >= enough) {
                row = add(current, heard)
                saved = heard
            }
        } else if (heard - saved >= 10) flush()
    }

    fun flush() {
        val id = row ?: return
        if (heard > saved) update(id, heard)
        saved = heard
    }
}

object Listens {
    private val recorder = ListenRecorder(
        { track, seconds -> AppDb.addListen(track, seconds).also { HistorySync.report(track.videoId) } },
        AppDb::updateListen,
    )

    fun start() {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { AppDb.init() }
            combine(DesktopPlayer.currentTrack, DesktopPlayer.positionSec, DesktopPlayer.isPlaying, ::Triple)
                .collect { (track, position, playing) ->
                    synchronized(recorder) {
                        runCatching { recorder.onPosition(track, position, DesktopPlayer.durationSec.value, playing) }
                    }
                }
        }
    }

    /** Called when the app closes, so the last seconds aren't lost. */
    fun flush() = synchronized(recorder) { runCatching { recorder.flush() } }
}
