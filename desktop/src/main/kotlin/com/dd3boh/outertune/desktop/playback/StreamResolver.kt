package com.dd3boh.outertune.desktop.playback

import com.zionhuang.innertube.YouTube
import java.util.Locale

/** Region setup for YouTube Music requests. */
object StreamResolver {
    /** Same region-fallback policy the app starts with. */
    fun applyDeviceLocale() {
        val loc = Locale.getDefault()
        val supported = setOf("US", "GB", "DE", "FR", "JP", "KR", "BR", "IN", "CA", "AU", "MX")
        // YouTube refuses search and artist pages when the language is blank, which
        // it can be when the app starts from the Dock
        val hl = loc.language.takeIf { it.isNotBlank() } ?: "en"
        YouTube.locale = com.zionhuang.innertube.models.YouTubeLocale(
            gl = loc.country.takeIf { it in supported } ?: "US",
            hl = hl,
        )
        PlaybackLog.log("YouTube region ${YouTube.locale.gl}, language $hl (system: \"$loc\")")
    }
}
