package com.dd3boh.outertune.desktop.download

import com.dd3boh.outertune.desktop.account.YtdlCookieJar
import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.playback.MpvEngine
import com.dd3boh.outertune.desktop.playback.MpvEngine.Companion.withToolPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Downloads — the OuterTune "offline music" feature.
 *
 * Audio lands in ~/Music/OuterTune as plain files; the DB tracks what's downloaded.
 * Downloaded songs play INSTANTLY from disk (no stream resolution, works offline).
 */
object DownloadManager {

    enum class State { DOWNLOADING, DONE, FAILED }

    data class Task(
        val videoId: String,
        val title: String,
        val artist: String?,
        val thumbnail: String?,
        val state: State,
        val error: String? = null,
        val filePath: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _tasks = MutableStateFlow<Map<String, Task>>(emptyMap())
    /** All known downloads — active ones and finished ones (for UI). */
    val tasks = _tasks.asStateFlow()

    /** Queue of videoIds being processed, one at a time. */
    private val queue = ArrayDeque<String>()
    private var running = false
    private val pending = ConcurrentHashMap<String, Task>()

    val musicDir: File = File(System.getProperty("user.home"), "Music/OuterTune")

    /** Load finished downloads from the DB at startup. */
    fun restore() {
        scope.launch {
            runCatching {
                AppDb.init()
                val done = AppDb.allDownloads().associate {
                    it.videoId to Task(it.videoId, it.title, it.artist, it.thumbnail, State.DONE, filePath = it.filePath)
                }
                _tasks.update { it + done }
            }
        }
    }

    /** File on disk for a downloaded song, or null if not downloaded. */
    fun fileFor(videoId: String): File? {
        // called on every play: answer from memory, not the database
        val t = _tasks.value[videoId] ?: return null
        if (t.state != State.DONE) return null
        return t.filePath?.let(::File)?.takeIf { it.exists() }
    }

    /** Enqueue a download. Idempotent — ignores songs already downloaded/downloading. */
    fun download(videoId: String, title: String, artist: String?, thumbnail: String?) {
        // a finished download whose file was removed by hand can be fetched again
        if (fileFor(videoId) != null || pending.containsKey(videoId)) return
        val task = Task(videoId, title, artist, thumbnail, State.DOWNLOADING)
        pending[videoId] = task
        _tasks.update { it + (videoId to task) }
        scope.launch {
            synchronized(queue) {
                queue.addLast(videoId)
                if (!running) {
                    running = true
                    pump()
                }
            }
        }
    }

    /** Delete a download (file + DB + state). */
    fun delete(videoId: String) {
        scope.launch { deleteNow(videoId) }
    }

    /** Delete and wait until it is gone — for screens that reload right after. */
    suspend fun deleteNow(videoId: String) = withContext(Dispatchers.IO) {
        runCatching {
            fileFor(videoId)?.delete()
            AppDb.deleteDownload(videoId)
            pending.remove(videoId)
            synchronized(queue) { queue.remove(videoId) }
            _tasks.update { it - videoId }
        }
    }

    private fun pump() {
        scope.launch {
            while (true) {
                val videoId = synchronized(queue) {
                    queue.removeFirstOrNull() ?: run { running = false; return@launch }
                }
                val task = pending[videoId] ?: continue
                val result = runCatching { downloadOne(task) }
                // a failed save must not stop the rest of the queue
                runCatching { result.fold(
                    onSuccess = { file ->
                        // deleted while it was downloading: don't bring it back
                        if (!pending.containsKey(videoId)) {
                            file.delete()
                            return@fold
                        }
                        AppDb.upsertDownload(
                            AppDb.DownloadEntry(
                                videoId = task.videoId,
                                title = task.title,
                                artist = task.artist,
                                thumbnail = task.thumbnail,
                                filePath = file.absolutePath,
                                downloadedAt = System.currentTimeMillis(),
                            )
                        )
                        pending.remove(videoId)
                        _tasks.update { it + (videoId to task.copy(state = State.DONE, filePath = file.absolutePath)) }
                    },
                    onFailure = { e -> failed(videoId, task, e) }
                ) }.onFailure { e -> failed(videoId, task, e) }
            }
        }
    }

    private fun failed(videoId: String, task: Task, e: Throwable) {
        // a song deleted meanwhile stays gone
        if (pending.remove(videoId) == null) return
        _tasks.update { it + (videoId to task.copy(state = State.FAILED, error = e.message)) }
    }

    /** "Artist - Title", with the video id added when another song already has that name. */
    internal fun downloadName(artist: String?, title: String, videoId: String, taken: Collection<String>): String {
        val name = "${artist.orEmpty().ifEmpty { "Unknown" }} - $title"
            .replace(Regex("[/\\\\:*?\"<>|]"), "_")
            .take(120)
            .trim()
        // macOS treats names that differ only in capitals as the same file
        return if (taken.any { it.equals(name, ignoreCase = true) }) "$name [$videoId]" else name
    }

    /** One download: yt-dlp fetches the audio into ~/Music/OuterTune. */
    private fun downloadOne(task: Task): File {
        musicDir.mkdirs()
        val ytdlp = MpvEngine.findYtDlp() ?: error("yt-dlp not found (brew install yt-dlp)")
        val taken = _tasks.value.values
            .filter { it.videoId != task.videoId }
            .mapNotNull { it.filePath?.let { path -> File(path).nameWithoutExtension } }
        val baseName = downloadName(task.artist, task.title, task.videoId, taken)

        // without the login first; with it only if that fails (see MpvEngine.load)
        fun run(login: List<String>): String? {
            val proc = ProcessBuilder(
                listOf(
                    ytdlp,
                    "-x", "--audio-format", "best",
                    "--no-playlist", "--no-warnings", "--no-progress",
                    "--extractor-args", "youtube:player_client=default,-web_safari",
                    // "%" means something to yt-dlp, so a title's own is doubled
                    "-o", "${musicDir.absolutePath}/$baseName".replace("%", "%%") + ".%(ext)s",
                ) + login + "https://www.youtube.com/watch?v=${task.videoId}"
            ).redirectErrorStream(true).withToolPath().start()
            // only the last lines matter (the reason for a failure)
            val output = ArrayDeque<String>()
            proc.inputStream.bufferedReader().forEachLine {
                output.addLast(it)
                if (output.size > 20) output.removeFirst()
            }
            if (!proc.waitFor(15, java.util.concurrent.TimeUnit.MINUTES)) {
                // reading exitValue of a running process would crash the download queue
                proc.destroyForcibly()
                return "timed out"
            }
            if (proc.exitValue() == 0) return null
            return output.lastOrNull { it.isNotBlank() } ?: "unknown"
        }

        var failure = run(emptyList())
        if (failure != null && YtdlCookieJar.cookieArgs().isNotEmpty()) failure = run(YtdlCookieJar.cookieArgs())
        if (failure != null) error("download failed: $failure")
        // find what landed on disk
        // the whole name must match: "Love" is not "Love Story"
        val file = musicDir.listFiles()?.filter { it.nameWithoutExtension == baseName }?.maxByOrNull { it.lastModified() }
            ?: error("download completed but file not found")
        return file
    }
}
