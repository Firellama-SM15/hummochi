package com.dd3boh.outertune.desktop.smoke

import com.dd3boh.outertune.desktop.account.BrowserCookieReader
import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * Find the exact request shape account_menu accepts: try SAPISID from different
 * domains, with/without dataSync, etc. Prints which combo works.
 */
@org.junit.Ignore("Reads the real browser sign-in on this Mac. Run only by hand, on purpose.")
class LoginVariantsTest {
    @Test
    fun tryVariants(): Unit = runBlocking {
        // EXACTLY what the app does at startup (Main.kt) — this was missing!
        com.dd3boh.outertune.desktop.playback.StreamResolver.applyDeviceLocale()
        println("[var] locale: gl=${YouTube.locale.gl} hl=${YouTube.locale.hl}")

        val source = BrowserCookieReader.discover().firstOrNull() ?: return@runBlocking
        val cookieStr = BrowserCookieReader.extract(source) ?: return@runBlocking

        // get raw per-domain cookies for variant testing
        val conn = java.sql.DriverManager.getConnection(
            "jdbc:sqlite:" + java.io.File(source.dbPath).absolutePath.replace(
                source.dbPath, source.dbPath
            )
        )
        // simpler: re-read sapisid values by domain via a temp copy
        conn.close()

        // page config
        val hc = (java.net.URL("https://music.youtube.com/").openConnection() as java.net.HttpURLConnection).apply {
            setRequestProperty("cookie", cookieStr)
            setRequestProperty("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15")
        }
        val html = hc.inputStream.bufferedReader().readText()
        hc.disconnect()
        val dataSync = Regex("\"DATASYNC_ID\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)?.substringBefore("||")
        val visitor = Regex("\"VISITOR_DATA\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
        println("[var] pageConfig: datasync=$dataSync")

        // Variant 1: current shape (as Account does now)
        YouTube.cookie = cookieStr
        YouTube.useLoginForBrowse = true
        YouTube.dataSyncId = dataSync
        YouTube.visitorData = visitor
        tryVariant("V1 full (visitor+datasync)", cookieStr, dataSync, visitor)

        // Variant 2: no visitorData
        tryVariant("V2 no visitorData", cookieStr, dataSync, null)

        // Variant 3: no dataSync
        tryVariant("V3 no datasync", cookieStr, null, visitor)

        // Variant 4: neither
        tryVariant("V4 bare cookie", cookieStr, null, null)

        // Variant 5: test a WORKING logged-in endpoint (library) to see if cookie is good at all
        YouTube.cookie = cookieStr
        YouTube.useLoginForBrowse = true
        YouTube.dataSyncId = dataSync
        YouTube.visitorData = visitor
        val lib = YouTube.library("FEmusic_liked_playlists")
        println("[var] V5 library(liked_playlists): " + (lib.isSuccess))
        lib.onFailure { println("[var]   library error: ${it.message?.take(200)}") }
    }

    private suspend fun tryVariant(name: String, cookie: String, dataSync: String?, visitor: String?) {
        YouTube.cookie = cookie
        YouTube.useLoginForBrowse = true
        YouTube.dataSyncId = dataSync
        YouTube.visitorData = visitor
        val r = YouTube.accountInfo()
        r.fold(
            onSuccess = { println("[var] $name -> SUCCESS! name='${it.name}'") },
            onFailure = { println("[var] $name -> FAIL: ${it.message?.take(120)}") }
        )
    }
}
