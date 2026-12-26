package com.dd3boh.outertune.desktop.playback

import com.dd3boh.outertune.desktop.local.isLocalId
import com.dd3boh.outertune.desktop.local.localFile
import com.dd3boh.outertune.desktop.playback.MpvEngine.Companion.withToolPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.ui.toTrack
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.WatchEndpoint
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * The desktop counterpart of OuterTune's PlayerConnection.
 * Owns one MpvEngine, resolves streams on demand, and exposes StateFlows for the UI.
 */
object DesktopPlayer {
    @Serializable
    data class Track(
        val videoId: String,
        val title: String,
        val artist: String?,
        val thumbnail: String?,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var engine: MpvEngine? = null

    /** Monotonic play-attempt id — watchdogs from superseded plays bail out. */
    private val playAttempt = AtomicInteger(0)

    /** Last stream error from mpv, consumed by the retry loop in playInternal. */
    private val pendingError = java.util.concurrent.atomic.AtomicReference<String?>(null)

    /** Mid-playback recoveries for the current track (cap to avoid loops). */
    private val recoveries = AtomicInteger(0)

    /** Throttle for queue-state saves. */
    private val lastSaveAt = AtomicLong(0)

    // ---- prefetch: resolve the NEXT track's URL while the current one plays ----
    // The multi-second gap between songs IS yt-dlp resolution time. Pre-resolving
    // the next track (URLs stay valid for hours) lets the advance load a direct
    // URL — skipping resolution entirely. This is what makes queue flow smooth.
    private data class CachedStream(val url: String, val fetchedAt: Long)

    private val streamCache = ConcurrentHashMap<String, CachedStream>()
    private val prefetching = ConcurrentHashMap.newKeySet<String>()

    /** In-flight speculative prefetch — killed the moment the user starts a load. */
    @Volatile
    private var prefetchProc: Process? = null

    /** Which ids the running batch is resolving (diagnostics for PlaybackLog). */
    @Volatile
    private var prefetchInFlight: Set<String> = emptySet()

    /**
     * ONE background resolution lane. Serialized on purpose: concurrent yt-dlp
     * processes (prefetch + user clicks) fight each other on a
     * low-memory machine and make clicks SLOWER.
     */
    private val resolveExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "stream-resolver").apply { isDaemon = true }
    }

    /** When a user-initiated load last started — prefetch defers to it. */
    private val lastPlayAt = AtomicLong(0)

    /** Wait until the user isn't mid-load, so prefetch never competes with a click. */
    private fun awaitQuietMoment() {
        var waited = 0
        while ((_loading.value || System.currentTimeMillis() - lastPlayAt.get() < 2_500) && waited < 10_000) {
            Thread.sleep(250); waited += 250
        }
    }

    /**
     * Batch resolve: ONE yt-dlp process for many songs. Batch mode is ~35% faster
     * than per-song calls (Python startup + player-JS parse paid once) and its
     * stdout streams progressively — top results get cached first, which is what
     * makes "browse a few seconds, then click" feel instant.
     */
    private fun enqueueResolveBatch(videoIds: List<String>) {
        val todo = videoIds
            .filterNot { it.isLocalId || streamCache.containsKey(it) || prefetching.contains(it) }
            .distinct()
        if (todo.isEmpty()) return
        val now = System.currentTimeMillis()
        streamCache.entries.removeIf { now - it.value.fetchedAt > STREAM_TTL_MS } // keep the cache small
        prefetching.addAll(todo)
        val queuedAt = System.currentTimeMillis()
        resolveExecutor.execute {
            var proc: Process? = null
            var resolved = 0
            try {
                // Speculation must never delay or compete with a real click (B13):
                // batches queued BEFORE the user's load are stale — drop them whole.
                if (lastPlayAt.get() > queuedAt) {
                    PlaybackLog.log("prefetch dropped (${todo.size} songs): queued before a click")
                    return@execute
                }
                awaitQuietMoment()
                if (_loading.value) {
                    PlaybackLog.log("prefetch dropped (${todo.size} songs): user loading")
                    return@execute // never compete with a user click
                }
                val ytdlp = MpvEngine.findYtDlp() ?: return@execute
                proc = ProcessBuilder(
                    listOf(
                        ytdlp,
                        "--print", "%(id)s\t%(url)s",
                        "--skip-download", "--no-warnings", "--ignore-errors",
                        "-f", "bestaudio",
                    ) +
                        todo.map { "https://www.youtube.com/watch?v=$it" }
                ).redirectError(ProcessBuilder.Redirect.DISCARD).withToolPath().start()
                prefetchProc = proc
                prefetchInFlight = todo.toSet()
                PlaybackLog.log("prefetch start (${todo.size} songs)")
                // stream-parse: cache each URL the moment it arrives
                proc.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val idx = line.indexOf('\t')
                        if (idx > 0) {
                            val id = line.substring(0, idx)
                            val url = line.substring(idx + 1)
                            if (url.startsWith("http")) {
                                streamCache[id] = CachedStream(url, System.currentTimeMillis())
                                resolved++
                            }
                        }
                    }
                }
                proc.waitFor(60, java.util.concurrent.TimeUnit.SECONDS)
            } finally {
                runCatching { proc?.destroy() }
                if (prefetchProc === proc) prefetchProc = null
                prefetchInFlight = emptySet()
                prefetching.removeAll(todo)
                if (proc != null) PlaybackLog.log("prefetch done: $resolved/${todo.size} resolved")
            }
        }
    }

    /** Speculative prefetch — called while the user BROWSES, before any click. */
    fun prefetchVideos(videoIds: List<String>) {
        enqueueResolveBatch(videoIds.take(3))
    }

    private fun prefetchNext() {
        val i = _queueIndex.value
        val q = _queue.value
        if (i >= 0 && i + 1 < q.size) {
            // warm the next two songs (each one costs a yt-dlp run)
            enqueueResolveBatch(q.drop(i + 1).map { it.videoId }.take(2))
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** Save where we are; for the app quitting. */
    fun save() = persistQueue()

    /** Persist queue + position so relaunching resumes where we left off. */
    private fun persistQueue() {
        val q = _queue.value
        if (q.isEmpty()) return
        runCatching {
            AppDb.saveQueueState(
                queueJson = json.encodeToString(q),
                index = _queueIndex.value,
                positionSec = _positionSec.value,
                durationSec = _durationSec.value,
            )
        }
    }

    /**
     * Phase 4: restore the last session's queue and position. Playback stays paused —
     * the mini bar shows the last song and the user hits play to resume.
     */
    fun restoreSession() {
        scope.launch {
            runCatching {
                AppDb.init()
                AppDb.getSetting(SETTING_REPEAT)?.let { name ->
                    RepeatMode.entries.firstOrNull { it.name == name }?.let { _repeat.value = it }
                }
                AppDb.getSetting(SETTING_AUTOPLAY)?.let { _autoplay.value = it != "false" }
                AppDb.getSetting(SETTING_VOLUME)?.toFloatOrNull()?.let { _volume.value = it.coerceIn(0f, 100f) }
                val saved = AppDb.loadQueueState() ?: return@launch
                val tracks = json.decodeFromString<List<Track>>(saved.queueJson)
                if (tracks.isEmpty()) return@launch
                val idx = saved.index.coerceIn(0, tracks.lastIndex)
                _queue.value = tracks
                _queueIndex.value = idx
                _currentTrack.value = tracks[idx]
                _positionSec.value = saved.positionSec
                _durationSec.value = saved.durationSec
                // Nothing is loaded until Play is pressed: starting mpv + yt-dlp at launch
                // cost memory and network for a song that may never be played, and
                // ignored downloaded copies. togglePlayPause() loads it at this position.
                loadedVideoId = null
            }
        }
    }

    // retry loop tuning
    private const val MAX_TRIES = 3
    private const val SETTING_AUTOPLAY = "autoplay_similar"
    private const val SETTING_REPEAT = "repeat_mode"
    private const val SIMILAR_BATCH = 25
    private const val SETTING_VOLUME = "volume"
    private const val STREAM_TTL_MS = 4 * 3_600_000L
    private const val SAVE_EVERY_MS = 30_000L

    /** Which song mpv actually holds (null after a session restore until Play). */
    @Volatile
    private var loadedVideoId: String? = null
    private const val POLL_MS = 400L
    private const val RESULT_PLAYING = 0
    private const val RESULT_SUPERSEDED = 1
    private const val RESULT_ERRORED = 2
    private const val RESULT_TIMED_OUT = 3

    /** Wait for either playback progress, a stream error, or timeout. */
    private suspend fun poll(attempt: Int, timeoutMs: Long): Int {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            delay(POLL_MS)
            if (attempt != playAttempt.get()) return RESULT_SUPERSEDED
            if (!_loading.value) return RESULT_PLAYING
            if (pendingError.get() != null) return RESULT_ERRORED // the caller takes the message
        }
        return RESULT_TIMED_OUT
    }

    private val _currentTrack = MutableStateFlow<Track?>(null)
    val currentTrack = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying = _isPlaying.asStateFlow()

    private val _positionSec = MutableStateFlow(0.0)
    val positionSec = _positionSec.asStateFlow()

    private val _durationSec = MutableStateFlow(0.0)
    val durationSec = _durationSec.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    // ---- queue (Phase 3.5) ----
    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    val queue = _queue.asStateFlow()

    private val _queueIndex = MutableStateFlow(-1)
    val queueIndex = _queueIndex.asStateFlow()

    // ---- shuffle / repeat / volume ----
    private val _shuffle = MutableStateFlow(false)
    val shuffle = _shuffle.asStateFlow()

    /** The queue as it was before shuffling, to restore when shuffle goes off. */
    private var unshuffled: List<Track>? = null

    private val _repeat = MutableStateFlow(RepeatMode.OFF)
    val repeat = _repeat.asStateFlow()

    private val _volume = MutableStateFlow(100f)
    val volume = _volume.asStateFlow()

    // ---- keep playing similar songs when the queue runs out ----
    private val _autoplay = MutableStateFlow(true)
    val autoplay = _autoplay.asStateFlow()

    fun setAutoplay(on: Boolean) {
        _autoplay.value = on
        scope.launch {
            runCatching { AppDb.putSetting(SETTING_AUTOPLAY, on.toString()) }
            topUpWhilePlaying()
        }
    }

    private val topUpLock = Mutex()

    private suspend fun topUpWhilePlaying() {
        if (!_isPlaying.value) return
        if (topUp()) prefetchNext()
    }

    /** YouTube Music's radio for the last queued song. True if songs were added. */
    internal suspend fun topUp(): Boolean = topUpLock.withLock {
        fun wanted() = _autoplay.value && needsMoreSongs(_queueIndex.value, _queue.value.size, _repeat.value)
        if (!wanted()) return false
        val seed = _queue.value.last().videoId
        if (seed.isLocalId) return false
        val suggested = YouTube.next(WatchEndpoint(videoId = seed))
            .onFailure { PlaybackLog.log("similar songs failed: ${it::class.simpleName}: ${it.message?.take(120)}") }
            .getOrNull()?.items?.map { it.toTrack() } ?: return false
        val before = _queue.value
        // the queue may have been replaced while we were asking
        if (!wanted() || before.lastOrNull()?.videoId != seed) return false
        val more = freshSongs(before, suggested) { it.videoId }.take(SIMILAR_BATCH)
        if (more.isEmpty()) return false
        _queue.value = before + more
        unshuffled = unshuffled?.plus(more)
        persistQueue()
        true
    }

    /** The queue ran out before (or without) a top-up: fetch now and carry on. */
    private fun continueWithSimilar() {
        val attempt = playAttempt.get()
        scope.launch {
            // false also covers a top-up that was already in flight and just finished
            topUp()
            val next = _queueIndex.value + 1
            if (_autoplay.value && attempt == playAttempt.get() && next < _queue.value.size) jumpTo(next)
        }
    }

    // ---- sleep timer ----
    private val _sleepAt = MutableStateFlow<Long?>(null)
    /** When playback will stop, in clock milliseconds. */
    val sleepAt = _sleepAt.asStateFlow()

    private val _sleepAfterSong = MutableStateFlow(false)
    val sleepAfterSong = _sleepAfterSong.asStateFlow()

    private var sleepJob: Job? = null

    fun sleepIn(minutes: Double) {
        cancelSleep()
        val at = System.currentTimeMillis() + (minutes * 60_000).toLong()
        _sleepAt.value = at
        sleepJob = scope.launch {
            // watch the clock: a single long delay would not count time the Mac spent asleep
            while (System.currentTimeMillis() < at) delay(minOf(1000, at - System.currentTimeMillis()).coerceAtLeast(1))
            _sleepAt.value = null
            stopForSleep()
        }
    }

    fun sleepAfterThisSong() {
        cancelSleep()
        _sleepAfterSong.value = true
    }

    fun cancelSleep() {
        sleepJob?.cancel()
        _sleepAt.value = null
        _sleepAfterSong.value = false
    }

    private fun stopForSleep() {
        // a song still loading would otherwise start after we stopped
        if (_loading.value) showPaused(_queueIndex.value) else engine?.setPaused(true)
    }

    private fun songEnded() {
        val i = _queueIndex.value
        val next = indexAfterSongEnds(i, _queue.value.size, _repeat.value)
        if (_sleepAfterSong.value) {
            // line the next song up without playing it
            _sleepAfterSong.value = false
            showPaused(next ?: i)
        } else if (next != null) {
            jumpTo(next)
        } else if (_autoplay.value) {
            continueWithSimilar()
        }
    }

    /** Make [index] the current song, stopped at its start. */
    private fun showPaused(index: Int) {
        val track = _queue.value.getOrNull(index) ?: return
        playAttempt.incrementAndGet() // drop a load still in flight
        engine?.setPaused(true)
        loadedVideoId = null
        _loading.value = false
        _isPlaying.value = false
        _queueIndex.value = index
        _currentTrack.value = track
        _positionSec.value = 0.0
        _durationSec.value = 0.0
    }

    fun report(message: String) {
        _error.value = message
    }

    // ---- editing the queue ----
    /** Line [track] up right after the current song. */
    fun playNext(track: Track) {
        val q = _queue.value
        val i = _queueIndex.value
        if (i !in q.indices) return play(track)
        unshuffled = unshuffled?.let { insertedNext(it, it.indexOf(q[i]).coerceAtLeast(0), track).queue }
        apply(insertedNext(q, i, track))
    }

    /** Put [track] at the end of the queue. */
    fun addToQueue(track: Track) {
        val q = _queue.value
        val i = _queueIndex.value
        if (i !in q.indices) return play(track)
        unshuffled = unshuffled?.plus(track)
        apply(Edited(q + track, i))
    }

    fun moveInQueue(from: Int, to: Int) = apply(moved(_queue.value, _queueIndex.value, from, to))

    /** The song at [from] becomes the next one. */
    fun moveToNext(from: Int) {
        val i = _queueIndex.value
        if (from != i) moveInQueue(from, if (from < i) i else i + 1)
    }

    fun removeFromQueue(at: Int) {
        val q = _queue.value
        val i = _queueIndex.value
        if (at !in q.indices || q.size < 2) return
        unshuffled = unshuffled?.let { it - q[at] }
        val edited = removed(q, i, at)
        apply(edited)
        if (at != i) return
        // the current song was taken out: carry on with what moved into its place
        if (_isPlaying.value && at < edited.queue.size) return jumpTo(edited.index)
        showPaused(edited.index)
    }

    private fun apply(edited: Edited<Track>) {
        _queue.value = edited.queue
        _queueIndex.value = edited.index
        scope.launch {
            persistQueue()
            if (_isPlaying.value) prefetchNext()
        }
    }

    /** Move within the current queue without reordering it. */
    fun jumpTo(index: Int) {
        val track = _queue.value.getOrNull(index) ?: return
        _queueIndex.value = index
        playInternal(track)
    }

    fun toggleShuffle() {
        val on = !_shuffle.value
        _shuffle.value = on
        val q = _queue.value
        val i = _queueIndex.value
        if (i !in q.indices) return
        if (on) {
            unshuffled = q
            _queue.value = shuffleUpcoming(q, i)
        } else {
            val original = unshuffled ?: return
            unshuffled = null
            _queue.value = original
            _queueIndex.value = original.indexOf(q[i]).coerceAtLeast(0)
        }
        scope.launch { persistQueue() }
        if (_isPlaying.value) prefetchNext()
    }

    fun cycleRepeat() {
        val next = RepeatMode.entries[(_repeat.value.ordinal + 1) % RepeatMode.entries.size]
        _repeat.value = next
        scope.launch {
            runCatching { AppDb.putSetting(SETTING_REPEAT, next.name) }
            topUpWhilePlaying()
        }
    }

    fun setVolume(percent: Float) {
        _volume.value = percent.coerceIn(0f, 100f)
        engine?.setVolume(_volume.value)
    }

    /** Called when the slider is let go, not on every pixel of the drag. */
    fun saveVolume() {
        val value = _volume.value
        scope.launch { runCatching { AppDb.putSetting(SETTING_VOLUME, value.toString()) } }
    }

    /** Play a whole context (search results, shelf, playlist...) starting at [startIndex]. */
    fun play(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        if (_shuffle.value) {
            // the clicked song first, then everything else in random order
            unshuffled = tracks
            _queue.value = shuffleUpcoming(listOf(tracks[startIndex]) + tracks.filterIndexed { i, _ -> i != startIndex }, 0)
            _queueIndex.value = 0
        } else {
            _queue.value = tracks
            _queueIndex.value = startIndex
        }
        playInternal(tracks[startIndex])
    }

    /** Skip to next queue entry. Returns true if there was one. */
    fun next(): Boolean {
        var i = _queueIndex.value + 1
        if (i >= _queue.value.size && _repeat.value == RepeatMode.ALL) i = 0
        return if (i in _queue.value.indices) {
            jumpTo(i)
            true
        } else {
            if (_autoplay.value) continueWithSimilar()
            false
        }
    }

    /**
     * Previous button — position-based (OuterTune-style):
     * less than 3s of the current song has played → go to the previous queue entry;
     * 3s or more → restart the current song from the start.
     * (After a restart the position is 0, so pressing again right away goes back —
     * which is exactly the double-press behavior too.)
     */
    fun previous() {
        val i = _queueIndex.value
        if (positionSec.value < 3.0 && i > 0) {
            _queueIndex.value = i - 1
            playInternal(_queue.value[i - 1])
        } else {
            seekToSeconds(0.0) // restart current song from the top
        }
    }

    /** Play a single song (queue becomes just this track). */
    fun play(track: Track) {
        unshuffled = null // an older queue must not come back when shuffle goes off
        _queue.value = listOf(track)
        _queueIndex.value = 0
        playInternal(track)
    }

    private fun playInternal(track: Track, resumeSec: Double = 0.0, isRecovery: Boolean = false) {
        _error.value = null
        _loading.value = true
        lastPlayAt.set(System.currentTimeMillis()) // prefetch defers to user loads
        // Speculation must never compete with a click (B13): kill any in-flight
        // prefetch batch so THIS resolution gets the machine to itself. Queued
        // batches older than this click drop themselves in enqueueResolveBatch.
        prefetchProc?.let { runCatching { it.destroy() } }
        prefetchProc = null
        PlaybackLog.log(
            "click ${track.videoId} \"${track.title.take(40)}\" " +
                "(cache=${streamCache.containsKey(track.videoId)}, prefetching=${prefetching.contains(track.videoId)})"
        )
        _currentTrack.value = track
        _positionSec.value = resumeSec
        _durationSec.value = 0.0
        loadedVideoId = track.videoId
        // the recovery cap only works if recoveries don't reset it (they used to)
        if (!isRecovery) recoveries.set(0)

        // Phase 4: record history + persist queue state on every track start
        scope.launch {
            runCatching { AppDb.addPlayHistory(track.videoId, track.title, track.artist, track.thumbnail) }
            persistQueue()
        }

        val attempt = playAttempt.incrementAndGet()
        scope.launch {
            try {
                ensureEngine()
                val eng = engine ?: error("engine missing")
                var lastErr: String? = null

                for (tryNo in 1..MAX_TRIES) {
                    pendingError.set(null)
                    // BEST: a DOWNLOADED file — play from disk, instant + offline.
                    // Next: the PREFETCHED direct URL (skip yt-dlp resolution = instant).
                    // Fall back to the watch URL (ytdl_hook resolves it) when absent or
                    // stale (>4h old — googlevideo URLs expire).
                    val localFile = if (track.videoId.isLocalId) localFile(track.videoId)
                    else com.dd3boh.outertune.desktop.download.DownloadManager.fileFor(track.videoId)
                    val cached = streamCache[track.videoId]
                        ?.takeIf { System.currentTimeMillis() - it.fetchedAt < STREAM_TTL_MS }
                    when {
                        localFile != null -> {
                            PlaybackLog.log("source: local file")
                            eng.load(localFile.absolutePath, resumeSec)
                        }
                        cached != null -> {
                            PlaybackLog.log("source: cached URL (warm)")
                            eng.load(cached.url, resumeSec)
                        }
                        else -> {
                            // Plain watch URL — ytdl_hook runs yt-dlp internally to resolve a
                            // fetchable googlevideo URL. Each load = fresh resolution = fresh URL,
                            // which is what makes retries effective against throttling/403s.
                            // load(startAtSec) seeks there on file-loaded — handles recovery
                            // resume and session restore without racing the resolution.
                            PlaybackLog.log("source: cold watch URL (resolve inside mpv)")
                            eng.load(
                                "https://www.youtube.com/watch?v=${track.videoId}", resumeSec,
                                useLogin = tryNo == MAX_TRIES, // last resort
                            )
                        }
                    }
                    // mpv INHERITS the paused flag across loads — a track loaded after a
                    // manual pause would start silently paused while the UI says "playing".
                    eng.setPaused(false)
                    _isPlaying.value = true

                    when (poll(attempt, 15_000)) {
                        RESULT_SUPERSEDED -> return@launch
                        RESULT_PLAYING -> {
                            PlaybackLog.log(
                                "PLAYING after ${System.currentTimeMillis() - lastPlayAt.get()}ms " +
                                    "(try $tryNo, prefetching=${prefetchInFlight.size} in flight)"
                            )
                            topUp()
                            prefetchNext() // smooth out the next advance
                            return@launch
                        }
                        RESULT_ERRORED -> {
                            PlaybackLog.log("try $tryNo errored: ${pendingError.get()}")
                            streamCache.remove(track.videoId) // cached URL may be bad — drop it
                            lastErr = pendingError.getAndSet(null) ?: lastErr
                        }
                        RESULT_TIMED_OUT -> {
                            PlaybackLog.log("try $tryNo timed out (stalled initial read?)")
                            // stalled in the throttled initial read — the proven manual
                            // workaround: nudge the seek bar, pause, resume
                            eng.seekToSeconds(resumeSec)
                            eng.setPaused(true)
                            delay(200)
                            eng.setPaused(false)
                            when (poll(attempt, 5_000)) {
                                RESULT_SUPERSEDED -> return@launch
                                RESULT_PLAYING -> {
                                    topUp()
                                    prefetchNext()
                                    return@launch
                                }
                                RESULT_ERRORED -> {
                                    streamCache.remove(track.videoId)
                                    lastErr = pendingError.getAndSet(null) ?: lastErr
                                }
                                else -> {}
                            }
                        }
                    }
                    if (tryNo < MAX_TRIES && attempt == playAttempt.get()) delay(2_000)
                }

                if (attempt == playAttempt.get()) {
                    _error.value = "Couldn't play after $MAX_TRIES attempts" +
                        (lastErr?.let { " — $it" } ?: "")
                    _loading.value = false
                    _isPlaying.value = false
                }
            } catch (t: Throwable) {
                _error.value = t.message ?: t::class.simpleName
                _loading.value = false
            }
        }
    }

    fun togglePlayPause() {
        val track = _currentTrack.value ?: return
        val eng = engine
        if (eng == null || eng.ready.value.not() || loadedVideoId != track.videoId) {
            // restored session (or mpv went away): load it now, at the saved position
            playInternal(track, _positionSec.value)
            return
        }
        val now = !_isPlaying.value
        eng.setPaused(!now) // set pause = !playing
        _isPlaying.value = now
        if (!now) scope.launch { persistQueue() }
    }

    fun seekToFraction(fraction: Float) {
        if (loadedVideoId == null) {
            // nothing loaded yet: just move where Play will start
            durationSec.value.takeIf { it > 0 }?.let { _positionSec.value = it * fraction }
            return
        }
        engine?.seekToPercent(fraction * 100f)
        // optimistic position update; mpv's time-pos observer will correct it.
        // A stream that dies on the seek is reported by mpv and recovered from there.
        durationSec.value.takeIf { it > 0 }?.let { _positionSec.value = it * fraction }
    }

    /** Seek to an absolute position in seconds. */
    fun seekToSeconds(sec: Double) {
        if (loadedVideoId == null) {
            _positionSec.value = sec
            return
        }
        engine?.seekToSeconds(sec)
    }

    /**
     * Mid-playback recovery: reload the track (fresh yt-dlp URL) resuming at [resumeSec].
     * Covers stream deaths after playback already started (e.g. throttle on seek).
     */
    private fun recoverCurrent(resumeSec: Double) {
        val track = _currentTrack.value ?: return
        if (recoveries.incrementAndGet() > 2) {
            _error.value = "Playback died repeatedly — try another song"
            _isPlaying.value = false
            return
        }
        playInternal(track, resumeSec, isRecovery = true)
    }

    /** Collectors of the current engine — cancelled when a dead engine is replaced. */
    private var engineJob: Job? = null

    @Synchronized
    private fun ensureEngine() {
        if (engine?.ready?.value == true) return
        // a previous mpv died: clean it up before starting a new one
        engine?.let { old -> runCatching { old.dispose() } }
        engineJob?.cancel()
        engine = null
        val job = Job(scope.coroutineContext[Job])
        engineJob = job
        val engineScope = CoroutineScope(scope.coroutineContext + job)
        val eng = MpvEngine().also {
            it.start()
            it.setVolume(_volume.value)
            // reflect mpv's observed state into UI flows
            engineScope.launch {
                it.isPlaying.collect { v -> _isPlaying.value = v }
            }
            engineScope.launch {
                it.positionSec.collect { v ->
                    _positionSec.value = v
                    if (v > 0 && _loading.value) _loading.value = false // actually playing now
                    // throttled queue/position save (also saved on pause, track change, exit)
                    if (v > 0 && System.currentTimeMillis() - lastSaveAt.get() > SAVE_EVERY_MS) {
                        lastSaveAt.set(System.currentTimeMillis())
                        persistQueue()
                    }
                }
            }
            engineScope.launch {
                it.durationSec.collect { v -> _durationSec.value = v }
            }
            engineScope.launch {
                it.playbackEnded.collect {
                    _isPlaying.value = false
                    // auto-advance (or repeat); stop at end of queue.
                    // NOTE: songEnded must use playInternal (via jumpTo), NOT play(track) —
                    // the latter resets the queue to a single song (that bug killed next/prev).
                    songEnded()
                }
            }
            engineScope.launch {
                it.playbackError.collect { msg ->
                    if (_loading.value) {
                        // still inside the retry loop — let it decide
                        pendingError.set(msg)
                    } else {
                        // error AFTER playback started (classic: stream died mid-seek).
                        // The retry loop has already exited — recover here instead.
                        pendingError.set(msg)
                        recoverCurrent(resumeSec = _positionSec.value)
                    }
                    _isPlaying.value = false
                }
            }
        }
        engine = eng
    }

    fun dispose() {
        persistQueue()
        engineJob?.cancel()
        engine?.dispose()
        engine = null
        scope.cancel()
    }
}
