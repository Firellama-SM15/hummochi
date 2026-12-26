package com.dd3boh.outertune.desktop.smoke

import com.zionhuang.innertube.NewPipeUtils
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.YouTubeClient
import com.zionhuang.innertube.models.YouTubeLocale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection

/**
 * Can we resolve a fetchable stream URL IN-PROCESS (no yt-dlp subprocess)?
 *
 * yt-dlp succeeds via the TVHTML5 client + throttling-param (nsig) deobfuscation.
 * NewPipeExtractor v0.27.1 exposes exactly that: getUrlWithThrottlingParameterDeobfuscated.
 * If this passes, resolution becomes milliseconds instead of seconds.
 */
@org.junit.Ignore("Early experiment with a way of playing songs the app does not use.")
class InProcessResolveTest {

    @Test
    fun resolveWithoutYtdlp() = runBlocking {
        YouTube.locale = YouTubeLocale(gl = "US", hl = "en")
        val videoId = "Jb6gcoR266U" // Daft Punk — Around the World

        val t0 = System.currentTimeMillis()
        // sweep candidates: need playability OK + fetchable large-range URL in-process
        val candidates = listOf(
            "TVHTML5_SIMPLY_EMBEDDED" to YouTubeClient.TVHTML5_SIMPLY_EMBEDDED_PLAYER,
            "WEB_REMIX" to YouTubeClient.WEB_REMIX,
            "IOS" to YouTubeClient.IOS,
            "TVHTML5" to YouTubeClient.TVHTML5,
        )
        for ((name, client) in candidates) {
            // set visitor data once — may clear bot-checks (yt-dlp sends it)
            if (YouTube.visitorData == null) {
                YouTube.visitorData = YouTube.visitorData().getOrNull()
                println("[inproc] visitorData = ${YouTube.visitorData?.take(20)}...")
            }
            val resp = try {
                YouTube.player(
                    videoId = videoId,
                    client = client,
                    signatureTimestamp = NewPipeUtils.getSignatureTimestamp(videoId).getOrNull()
                )
            } catch (t: Throwable) {
                println("[inproc] $name -> exc ${t.message}")
                continue
            }
            val err = resp.exceptionOrNull()
            if (err != null) {
                println("[inproc] $name -> FAILURE ${err::class.simpleName}: ${err.message}")
                continue
            }
            val r = resp.getOrThrow()
            val status = r.playabilityStatus.status
            val formats = r.streamingData?.adaptiveFormats?.filter { it.isAudio } ?: emptyList()
            println("[inproc] $name -> playability=$status reason=${r.playabilityStatus.reason} formats=${formats.size}")
            if (status != "OK" || formats.isEmpty()) continue

            val best = formats.sortedByDescending { it.bitrate }.first()
            val url = NewPipeUtils.getStreamUrl(best, videoId).getOrNull()
            if (url == null) { println("[inproc] $name -> resolve failed"); continue }
            val resolveMs = System.currentTimeMillis() - t0

            val conn = (java.net.URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=0-4194303")
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", client.userAgent)
            }
            val code = conn.responseCode
            var bytes = 0L
            if (code in 200..299) {
                conn.inputStream.use { input ->
                    val buf = ByteArray(65536)
                    while (true) { val n = input.read(buf); if (n <= 0) break; bytes += n }
                }
            }
            conn.disconnect()
            println("[inproc] $name -> resolved in ${resolveMs}ms, fetch HTTP $code ($bytes bytes)")
            if (code in 200..299 && bytes > 1_000_000) {
                println("[inproc] WINNER: $name in ${resolveMs}ms")
                println("[inproc] IN_PROCESS_RESOLUTION_PASS")
                return@runBlocking
            }
        }
        error("no client produced a fast fetchable in-process URL")
    }
}
