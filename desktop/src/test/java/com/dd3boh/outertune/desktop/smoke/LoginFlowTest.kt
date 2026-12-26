package com.dd3boh.outertune.desktop.smoke

import com.dd3boh.outertune.desktop.account.BrowserCookieReader
import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * Full login flow, stage by stage — the exact code path the
 * sign-in button runs. Prints WHERE it fails.
 */
@org.junit.Ignore("Reads the real browser sign-in on this Mac. Run only by hand, on purpose.")
class LoginFlowTest {
    @Test
    fun fullLoginFlow(): Unit = runBlocking {
        // stage 1: discovery
        val sources = BrowserCookieReader.discover()
        println("[login] stage1 discover: ${sources.size} source(s) " + sources.map { it.label })
        if (sources.isEmpty()) return@runBlocking

        // stage 2: extraction
        val source = sources.first()
        val cookies = BrowserCookieReader.extract(source)
        println("[login] stage2 extract: len=${cookies?.length} hasSAPISID=${cookies?.contains("SAPISID")}")
        if (cookies == null) return@runBlocking

        // stage 3: apply cookie
        YouTube.cookie = cookies
        YouTube.useLoginForBrowse = true
        println("[login] stage3 applied cookie")

        // stage 3.5: page config (what Account.fetchPageConfig does)
        val cookieStr = cookies
        runCatching {
            val conn = (java.net.URL("https://music.youtube.com/").openConnection() as java.net.HttpURLConnection).apply {
                setRequestProperty("cookie", cookieStr)
                setRequestProperty("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15")
                connectTimeout = 15_000
                readTimeout = 15_000
            }
            val html = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            val dataSync = Regex("\"DATASYNC_ID\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                ?.substringBefore("||")
            val visitor = Regex("\"VISITOR_DATA\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            println("[login] stage3.5 pageConfig: datasync=${dataSync?.take(20)} visitor=${visitor?.take(20)}")
            if (dataSync != null) YouTube.dataSyncId = dataSync
            if (visitor != null) YouTube.visitorData = visitor
        }.onFailure { println("[login] stage3.5 pageConfig FAILED: ${it.message}") }

        // stage 4: verify (what fetchProfile does)
        val t0 = System.currentTimeMillis()
        val result = YouTube.accountInfo()
        val ms = System.currentTimeMillis() - t0
        result.fold(
            onSuccess = { info ->
                println("[login] stage4 accountInfo OK in ${ms}ms: name='${info.name}' handle=${info.channelHandle}")
            },
            onFailure = { e ->
                println("[login] stage4 accountInfo FAILED in ${ms}ms: ${e::class.simpleName}: ${e.message?.take(600)}")
                // print the underlying cause chain — the real error is usually nested
                var cause: Throwable? = e.cause
                while (cause != null) {
                    println("[login]   caused by: ${cause::class.simpleName}: ${cause.message?.take(300)}")
                    cause = cause.cause
                }
            }
        )
    }
}
