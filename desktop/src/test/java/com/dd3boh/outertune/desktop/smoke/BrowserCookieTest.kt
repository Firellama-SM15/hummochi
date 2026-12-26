package com.dd3boh.outertune.desktop.smoke

import com.dd3boh.outertune.desktop.account.BrowserCookieReader
import org.junit.Test

/**
 * Does browser cookie discovery find a YouTube login on the machine running it?
 */
@org.junit.Ignore("Reads the real browser sign-in on this Mac. Run only by hand, on purpose.")
class BrowserCookieTest {
    @Test
    fun discoverAndExtract() {
        val sources = BrowserCookieReader.discover()
        println("[browser] found ${sources.size} browser(s) with a YouTube login:")
        sources.forEach { s ->
            val cookies = BrowserCookieReader.extract(s)
            val names = cookies?.split("; ")?.map { it.substringBefore("=") } ?: emptyList()
            val hasSap = names.contains("SAPISID")
            println("[browser]   ${s.label} (${s.kind}, ${s.dbPath.substringAfterLast("/")}) " +
                "cookies=${names.size} SAPISID=$hasSap")
        }
        if (sources.isNotEmpty()) {
            val first = sources.first()
            val cookies = BrowserCookieReader.extract(first)
            println("[browser] sample keys from ${first.label}: " +
                (cookies?.split("; ")?.take(8)?.joinToString { it.substringBefore("=") } ?: "none"))
        }
    }
}
