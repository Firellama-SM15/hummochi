package com.dd3boh.outertune.desktop.playback

import com.dd3boh.outertune.desktop.account.YtdlCookieJar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicInteger

/** mpv sends this as its UA — proven to fetch yt-dlp-resolved googlevideo URLs in full. */
private const val BROWSER_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

/**
 * Desktop playback engine — wraps an mpv subprocess, controlled over its JSON IPC socket.
 *
 * Stream resolution is delegated to mpv's built-in yt-dlp integration (ytdl_hook):
 * we feed mpv the plain watch URL and yt-dlp resolves a fully-fetchable googlevideo URL.
 * (Direct innertube `player()` URLs were range-restricted — full fetches 403'd;
 * yt-dlp's TVHTML5+nsig URLs fetch completely. Verified in StreamResolutionTest.)
 *
 * NOTE (Phase 6): this uses a UNIX domain socket (macOS/Linux). Windows mpv uses named
 * pipes — swap the transport when we target Windows, engine logic stays identical.
 */
class MpvEngine(
    private val socketFile: File = File(System.getProperty("user.home"), ".outertune/mpv.sock"),
    /** Extra mpv flags (tests use --ao=null to stay silent). */
    private val extraArgs: List<String> = emptyList(),
) {
    // ---- state observed from mpv ----
    val isPlaying = MutableStateFlow(false)
    val positionSec = MutableStateFlow(0.0)
    val durationSec = MutableStateFlow(0.0)
    val playbackEnded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val playbackError = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val ready = MutableStateFlow(false)

    // "playing" = a file is loaded AND not paused. Pause alone isn't enough: after a
    // song ends, the next one starts without the pause flag changing, so the playing
    // state (and the position polling that depends on it) never came back.
    private var paused = false
    private var fileActive = false
    private fun updatePlaying() { isPlaying.value = fileActive && !paused }

    private var process: Process? = null
    private var channel: SocketChannel? = null
    private var writer: OutputStreamWriter? = null
    private var readerThread: Thread? = null
    private val requestSeq = AtomicInteger(0)
    private val logLines = ConcurrentLinkedDeque<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var shutdownHook: Thread? = null

    /** Last mpv stderr lines — surfaced in error messages for debugging. */
    fun recentLog(): String = logLines.joinToString("\n")

    @Synchronized
    fun start() {
        if (process?.isAlive == true) return

        val isWin = System.getProperty("os.name").lowercase().contains("win")
        val mpvName = if (isWin) "mpv.exe" else "mpv"
        val mpvBin = listOf(
            System.getenv("MPV_PATH"),
            "/opt/homebrew/bin/$mpvName", // macOS Homebrew (Apple Silicon)
            "/usr/local/bin/$mpvName",    // macOS Homebrew (Intel) / Linux
            "/usr/bin/$mpvName",          // Linux package manager
        ).plus(
            System.getenv("PATH")?.split(File.pathSeparator)?.map { "$it/$mpvName" } ?: emptyList()
        ).firstOrNull { it != null && File(it).canExecute() }
            ?: run {
                throw IllegalStateException(
                    "mpv not found. Install with: brew install mpv (macOS) or your package manager"
                )
            }

        socketFile.parentFile?.mkdirs()
        socketFile.delete() // stale socket from a crashed run

        // googlevideo refuses some User-Agents, so one browser UA is set for every load.
        val ytdl = findYtDlp()
            ?: throw IllegalStateException(
                "yt-dlp not found — playback needs it for stream resolution. Install: brew install yt-dlp"
            )

        val args = mutableListOf(
            mpvBin,
            "--idle=yes",                 // stay alive between tracks
            "--no-config",                // deterministic behavior regardless of user config
            "--vo=null",                  // audio only — never open a video window
            "--input-terminal=no",        // don't read keystrokes from stdin
            "--input-ipc-server=${socketFile.absolutePath}",
            "--user-agent=$BROWSER_UA",   // proven fetcher for yt-dlp-resolved URLs
            "--volume=100",
            "--input-media-keys=no",      // media keys belong to MediaControls
            "--msg-level=all=warn",
            // stream resolution: hand mpv the watch URL, let ytdl_hook/yt-dlp resolve it
            // (mpv 0.42: ytdl path is a script-opt, not a top-level option)
            "--script-opts=ytdl_hook-ytdl_path=$ytdl",
            "--ytdl-format=bestaudio/best",
        )
        args += extraArgs
        val process = ProcessBuilder(args)
            // merge stdout+stderr — mpv prints status/verbose output on BOTH streams;
            // draining only one fills the pipe and deadlocks the player
            .redirectErrorStream(true).withToolPath().start()
        this.process = process
        // never leave an orphan mpv behind if the app is force-quit
        shutdownHook = Thread { runCatching { process.destroyForcibly() } }.also {
            runCatching { Runtime.getRuntime().addShutdownHook(it) }
        }

        // drain combined output so the pipe never blocks mpv; keep last lines for diagnostics
        Thread {
            BufferedReader(InputStreamReader(process.inputStream)).use { r ->
                var line: String?
                while (r.readLine().also { line = it } != null) {
                    logLines.addLast(line ?: "")
                    while (logLines.size > 40) logLines.pollFirst()
                }
            }
        }.apply { isDaemon = true; name = "mpv-stderr" }.start()

        // wait for mpv to create the socket, then connect
        val deadline = System.currentTimeMillis() + 8_000
        var ch: SocketChannel? = null
        while (System.currentTimeMillis() < deadline) {
            if (!socketFile.exists()) { Thread.sleep(100); continue }
            if (!process.isAlive) {
                throw IllegalStateException("mpv exited early. log:\n${recentLog()}")
            }
            try {
                ch = SocketChannel.open(StandardProtocolFamily.UNIX)
                ch.connect(UnixDomainSocketAddress.of(socketFile.absolutePath))
                break
            } catch (_: Throwable) {
                ch?.close(); ch = null
                Thread.sleep(100)
            }
        }
        val connected = ch ?: throw IllegalStateException(
            "could not connect to mpv IPC. log:\n${recentLog()}"
        )
        channel = connected
        writer = OutputStreamWriter(Channels.newOutputStream(connected), Charsets.UTF_8)

        // observe the properties the UI needs
        // time-pos is NOT observed: mpv would push ~19 updates/sec. It is polled
        // twice a second, and only while playing (see the poller below).
        send("""{"command":["observe_property",1,"pause"]}""")
        send("""{"command":["observe_property",3,"duration"]}""")

        readerThread = Thread {
            val reader = BufferedReader(InputStreamReader(Channels.newInputStream(connected), Charsets.UTF_8))
            try {
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val l = line ?: continue
                    handleLine(l)
                }
            } catch (_: Throwable) {
                // channel closed — engine disposed or mpv died
            }
            // mpv is gone: mark the engine dead so the player starts a fresh one
            ready.value = false
            isPlaying.value = false
        }.apply { isDaemon = true; name = "mpv-ipc-reader" }
        readerThread?.start()

        ready.value = true
        scope.launch {
            isPlaying.collectLatest { playing ->
                while (playing) {
                    pollPosition()
                    delay(500)
                }
            }
        }
    }

    private fun handleLine(line: String) {
        val obj = try {
            Json.parseToJsonElement(line).jsonObject
        } catch (_: Throwable) {
            return
        }
        val event = obj["event"]?.jsonPrimitive?.content ?: run {
            val requestId = obj["request_id"]?.jsonPrimitive?.intOrNull
            val err = obj["error"]?.jsonPrimitive?.content
            when (requestId) {
                REQ_DURATION -> if (err == "success") {
                    obj["data"]?.jsonPrimitive?.content?.toDoubleOrNull()?.let { durationSec.value = it }
                }
                REQ_POSITION -> if (err == "success") {
                    obj["data"]?.jsonPrimitive?.content?.toDoubleOrNull()?.let { positionSec.value = it }
                }
                // only a rejected loadfile is a playback failure; a seek on an idle
                // player also "fails", and used to make the song reload
                REQ_LOAD -> if (err != null && err != "success") {
                    playbackError.tryEmit("mpv command failed: $err")
                }
            }
            return
        }
        when (event) {
            "property-change" -> {
                val name = obj["name"]?.jsonPrimitive?.content ?: return
                val data = obj["data"]
                when (name) {
                    "pause" -> {
                        val p = data?.jsonPrimitive?.content
                        if (p != null) { paused = p == "true"; updatePlaying() }
                    }
                    "duration" -> {
                        data?.jsonPrimitive?.content?.toDoubleOrNull()?.let { durationSec.value = it }
                    }
                }
            }
            "end-file" -> {
                val reason = obj["reason"]?.jsonPrimitive?.content ?: "unknown"
                fileActive = false
                updatePlaying()
                if (reason == "eof") {
                    playbackEnded.tryEmit(Unit)
                } else if (reason == "error") {
                    val detail = obj["file_error"]?.jsonPrimitive?.content ?: "unknown"
                    PlaybackLog.log("mpv end-file error: $detail")
                    playbackError.tryEmit("mpv playback error: $detail")
                }
            }
            "file-loaded" -> {
                fileActive = true
                updatePlaying()
                PlaybackLog.log("file-loaded (kick-seek to $startAtSec)")
                // Kick a seek NOW: mpv's initial read is a plain GET, which
                // googlevideo throttles to a crawl (~40KB/s -> ~25s of silence before
                // audio starts). A seek forces a RANGED request (bytes=N-), the fast
                // path — this automates the manual "nudge the seek bar" workaround.
                // Also handles session resume: seeking straight to the saved position
                // (instead of a timed seek that races yt-dlp resolution and gets lost).
                send("""{"command":["seek",${startAtSec},"absolute","exact"]}""")
            }
            // after a load or seek lands: refresh the position right away
            "playback-restart" -> { pollPosition(); pollDuration() }
            "file-error" -> {
                val detail = obj["error"]?.jsonPrimitive?.content ?: "unknown"
                playbackError.tryEmit("mpv file error: $detail")
            }
        }
    }

    /** Load a new stream URL, replacing the current one. [startAtSec] seeks there once ready. */
    private var startAtSec = 0.0

    /**
     * [useLogin] hands the sign-in to yt-dlp. Off by default: with a login YouTube
     * serves it a different player that yt-dlp currently often can't unlock, so
     * nothing plays. It is only worth trying for songs that fail without it.
     */
    fun load(url: String, startAtSec: Double = 0.0, useLogin: Boolean = false) {
        this.startAtSec = startAtSec
        durationSec.value = 0.0 // unknown until the new file reports it
        val login = if (useLogin && YtdlCookieJar.file.isFile) "cookies=${YtdlCookieJar.file.absolutePath}" else ""
        send("""{"command":["set_property","ytdl-raw-options",${jsonEscape(login)}]}""")
        PlaybackLog.log("mpv load ${url.take(48)} start=$startAtSec")
        send("""{"command":["loadfile",${jsonEscape(url)},"replace"],"request_id":$REQ_LOAD}""")
    }

    // Asked for as well as observed: mpv stays silent when the next file has the
    // same length as the last one (same song again, repeat one).
    private fun pollDuration() =
        send("""{"command":["get_property","duration"],"request_id":$REQ_DURATION}""")

    private fun pollPosition() =
        send("""{"command":["get_property","time-pos"],"request_id":$REQ_POSITION}""")

    /** 0..100, mpv's own volume (the system volume is untouched). */
    fun setVolume(percent: Float) =
        send("""{"command":["set_property","volume",${percent.coerceIn(0f, 100f)}]}""")

    fun setPaused(paused: Boolean) = send("""{"command":["set_property","pause",$paused]}""")

    fun seekToPercent(percent: Float) =
        send("""{"command":["seek",${percent.coerceIn(0f, 100f)},"absolute-percent","exact"]}""")

    /** Seek to an absolute position in seconds (recovery resume, restarts). */
    fun seekToSeconds(sec: Double) =
        send("""{"command":["seek",${sec.coerceAtLeast(0.0)},"absolute","exact"]}""")

    @Synchronized
    private fun send(payload: String) {
        val w = writer ?: return
        try {
            w.write(payload + "\n")
            w.flush()
        } catch (t: Throwable) {
            playbackError.tryEmit("mpv IPC write failed: ${t.message}")
        }
    }

    private fun jsonEscape(s: String): String = buildString {
        append('"')
        for (c in s) when (c) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(c)
        }
        append('"')
    }

    @Synchronized
    fun dispose() {
        try { send("""{"command":["quit"]}""") } catch (_: Throwable) {}
        Thread.sleep(150)
        scope.cancel()
        try { process?.destroyForcibly() } catch (_: Throwable) {}
        shutdownHook?.let { runCatching { Runtime.getRuntime().removeShutdownHook(it) } }
        try { channel?.close() } catch (_: Throwable) {}
        try { socketFile.delete() } catch (_: Throwable) {}
        ready.value = false
    }

    companion object {
        private const val REQ_POSITION = 2
        private const val REQ_LOAD = 10
        private const val REQ_DURATION = 3

        /**
         * An app opened from the Dock doesn't see Homebrew's folder, so yt-dlp can't
         * find what it needs itself (deno, ffmpeg). Give the helper programs that folder.
         */
        fun ProcessBuilder.withToolPath(): ProcessBuilder = apply {
            environment()["PATH"] = toolPath(environment()["PATH"])
        }

        internal fun toolPath(current: String?): String =
            (listOf("/opt/homebrew/bin", "/usr/local/bin") + (current ?: "/usr/bin:/bin").split(File.pathSeparator))
                .distinct().joinToString(File.pathSeparator)

        /** Explicit yt-dlp location — GUI-launched processes often lack Homebrew in PATH. */
        fun findYtDlp(): String? {
            val exe = if (System.getProperty("os.name").lowercase().contains("win")) "yt-dlp.exe" else "yt-dlp"
            val candidates = mutableListOf(
                System.getenv("YT_DLP_PATH"),
                "/opt/homebrew/bin/$exe",        // macOS Homebrew (Apple Silicon)
                "/usr/local/bin/$exe",           // macOS Homebrew (Intel) / Linux
                "/usr/bin/$exe",                 // Linux package manager
                "/snap/bin/$exe",                // Linux snap
            )
            System.getenv("PATH")?.split(File.pathSeparator)?.forEach { candidates += "$it/$exe" }
            return candidates.filterNotNull().firstOrNull { File(it).canExecute() }
        }
    }
}
