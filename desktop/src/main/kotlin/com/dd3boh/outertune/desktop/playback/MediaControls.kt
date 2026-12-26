package com.dd3boh.outertune.desktop.playback

import com.dd3boh.outertune.desktop.ui.cardThumbnail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.Writer
import kotlin.math.abs

/**
 * Media keys + Control Center on macOS, through the helper in native/MediaControls.swift.
 * The helper starts on the first song that plays, so just opening the app doesn't
 * take the play key away from another player.
 */
object MediaControls {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var helper: Writer? = null

    private data class Shown(val id: String, val playing: Boolean, val duration: Double, val position: Double, val at: Long)

    fun start() {
        val binary = System.getProperty("compose.application.resources.dir")
            ?.let { File(it, "outertune-media") }
            ?.takeIf { it.canExecute() } ?: return
        scope.launch {
            var shown: Shown? = null
            combine(
                DesktopPlayer.currentTrack, DesktopPlayer.isPlaying,
                DesktopPlayer.durationSec, DesktopPlayer.positionSec,
            ) { track, playing, duration, position ->
                Shown(track?.videoId.orEmpty(), playing, duration, position, System.currentTimeMillis())
            }.collect { now ->
                val track = DesktopPlayer.currentTrack.value ?: return@collect
                if (helper == null && !now.playing) return@collect
                // macOS advances the clock itself: only tell it about changes and seeks
                val last = shown
                if (last != null && last.id == now.id && last.playing == now.playing && last.duration == now.duration) {
                    val expected = last.position + if (last.playing) (now.at - last.at) / 1000.0 else 0.0
                    if (abs(now.position - expected) < 2.0) return@collect
                }
                shown = now
                val line = buildJsonObject {
                    put("title", track.title)
                    put("artist", track.artist.orEmpty())
                    put("artwork", track.thumbnail?.let { JsonPrimitive(cardThumbnail(it)) } ?: JsonPrimitive(null as String?))
                    put("duration", now.duration)
                    put("position", now.position)
                    put("playing", now.playing)
                }.toString()
                runCatching {
                    val out = helper ?: launchHelper(binary).also { helper = it }
                    out.write(line + "\n")
                    out.flush()
                }.onFailure { helper = null } // it died: start a new one next time
            }
        }
    }

    private fun launchHelper(binary: File): Writer {
        val process = ProcessBuilder(binary.absolutePath)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        scope.launch {
            runCatching { process.inputStream.bufferedReader().forEachLine { handle(it) } }
        }
        return process.outputStream.bufferedWriter()
    }

    private fun handle(command: String) {
        val playing = DesktopPlayer.isPlaying.value
        when {
            command == "toggle" -> DesktopPlayer.togglePlayPause()
            command == "play" && !playing -> DesktopPlayer.togglePlayPause()
            command == "pause" && playing -> DesktopPlayer.togglePlayPause()
            command == "next" -> DesktopPlayer.next()
            command == "previous" -> DesktopPlayer.previous()
            command.startsWith("seek ") -> command.substringAfter(' ').toDoubleOrNull()?.let { DesktopPlayer.seekToSeconds(it) }
        }
    }
}
