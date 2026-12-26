package com.dd3boh.outertune.desktop.player

import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.WatchEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.math.abs

/** [timeSec] is null for plain (untimed) lyrics. */
data class LyricLine(val timeSec: Double?, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean, val source: String)

/**
 * Lyrics, best first: timed from LRCLIB (the phone app's source), then plain from
 * LRCLIB, then plain from YouTube Music itself.
 */
object LyricsFetcher {
    @Serializable
    private data class Found(
        val trackName: String = "",
        val duration: Double? = null,
        val plainLyrics: String? = null,
        val syncedLyrics: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val http by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build() }
    private val cache = object : LinkedHashMap<String, Lyrics>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics>) = size > 30
    }

    /** Null = none found. Throws when nothing could be reached (e.g. offline). */
    suspend fun fetch(videoId: String, title: String, artist: String?, durationSec: Double): Lyrics? {
        synchronized(cache) { cache[videoId] }?.let { return it }
        return withContext(Dispatchers.IO) {
            val lrclib = runCatching { fromLrcLib(title, artist, durationSec) }
            val found = lrclib.getOrNull()?.takeIf { it.synced }
                ?: lrclib.getOrNull()
                ?: runCatching { fromYouTube(videoId) }.getOrElse { failure ->
                    if (lrclib.isFailure) throw failure else null
                }
            found?.also { synchronized(cache) { cache[videoId] = it } }
        }
    }

    /** YouTube titles carry extras like "(Official Video)" that lyric sites don't. */
    internal fun cleanTitle(title: String) = title
        .replace(Regex("""\s*[(\[][^)\]]*(official|video|audio|lyric|visuali[sz]er|feat\.?|ft\.|remaster)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifEmpty { title }

    private fun fromLrcLib(title: String, artist: String?, durationSec: Double): Lyrics? {
        val name = cleanTitle(title)
        val singer = artist?.substringBefore(",")?.substringBefore(" & ")?.trim().orEmpty()
        // only a recording of the same length is safe: timings (and sometimes words) differ
        fun List<Found>.sameLength() = filter { it.duration != null && abs(it.duration - durationSec) <= 3 }
        var hits = search("track_name" to name, "artist_name" to singer).sameLength()
        if (hits.isEmpty()) {
            // looser search, but then the title has to match too
            hits = search("q" to "$singer $name").sameLength()
                .filter { it.trackName.contains(name, ignoreCase = true) || name.contains(it.trackName, ignoreCase = true) }
        }
        hits.firstNotNullOfOrNull { it.syncedLyrics?.let(::parseSynced)?.takeIf { l -> l.isNotEmpty() } }
            ?.let { return Lyrics(it, synced = true, source = "LRCLIB") }
        return hits.firstNotNullOfOrNull { it.plainLyrics?.takeIf { p -> p.isNotBlank() } }
            ?.let { Lyrics(plainLines(it), synced = false, source = "LRCLIB") }
    }

    private fun search(vararg params: Pair<String, String>): List<Found> {
        val query = params.filter { it.second.isNotBlank() }
            .joinToString("&") { "${it.first}=${URLEncoder.encode(it.second.trim(), "UTF-8")}" }
        val request = HttpRequest.newBuilder(URI("https://lrclib.net/api/search?$query"))
            .timeout(Duration.ofSeconds(12))
            .header("User-Agent", "Hummochi-Desktop")
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 200) { "lyrics service answered ${response.statusCode()}" }
        return json.decodeFromString(response.body())
    }

    private suspend fun fromYouTube(videoId: String): Lyrics? {
        val endpoint = YouTube.next(WatchEndpoint(videoId = videoId)).getOrThrow().lyricsEndpoint ?: return null
        val text = YouTube.lyrics(endpoint).getOrThrow()?.takeIf { it.isNotBlank() } ?: return null
        return Lyrics(plainLines(text), synced = false, source = "YouTube Music")
    }

    private fun plainLines(text: String) = text.trim().lines().map { LyricLine(null, it.trim()) }

    private val STAMP = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    /** LRC format: "[mm:ss.xx] words", sometimes several stamps on one line. */
    internal fun parseSynced(lrc: String): List<LyricLine> = lrc.lines().flatMap { line ->
        val stamps = STAMP.findAll(line).toList()
        val text = line.replace(STAMP, "").trim()
        stamps.map {
            val (min, sec, frac) = it.destructured
            LyricLine(min.toInt() * 60 + sec.toInt() + if (frac.isEmpty()) 0.0 else "0.$frac".toDouble(), text)
        }
    }.sortedBy { it.timeSec }
}
