package com.dd3boh.outertune.desktop.account

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.local.isLocalId
import com.dd3boh.outertune.desktop.playback.PlaybackLog
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.YouTubeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Adds what is played here to the account's YouTube history, if the user said yes. */
object HistorySync {
    private const val KEY = "history_sync"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** null until the user has answered. */
    var choice by mutableStateOf<Boolean?>(null)
        private set

    // replaced in tests, so they never write to a real account
    internal var send: suspend (videoId: String) -> Unit = { videoId ->
        // ask for the song's tracking address, then visit it, which records the listen.
        // The signed-in web player comes first; the others are for when it gives no address
        // (the one the Android app uses is sometimes turned away as a bot).
        val clients = listOf(YouTubeClient.WEB_REMIX, YouTubeClient.IOS, YouTubeClient.ANDROID_VR_NO_AUTH)
        var found: Pair<String, String>? = null
        val refusals = mutableListOf<String>()
        for (client in clients) {
            val response = YouTube.player(videoId, client = client).getOrNull()
            val url = response?.playbackTracking?.videostatsPlaybackUrl?.baseUrl
            if (url != null) {
                found = client.clientName to url
                break
            }
            refusals += "${client.clientName}: ${response?.playabilityStatus?.status ?: "no answer"}"
        }
        val (client, url) = found ?: error("no tracking address (${refusals.joinToString()})")
        YouTube.registerPlayback(null, url).getOrThrow()
        PlaybackLog.log("history address from $client")
    }

    fun load() {
        runCatching {
            AppDb.init()
            choice = AppDb.getSetting(KEY)?.toBooleanStrictOrNull()
        }
    }

    fun choose(on: Boolean) {
        choice = on
        scope.launch { runCatching { AppDb.putSetting(KEY, on.toString()) } }
    }

    /** Called when a song has played long enough to count. */
    fun report(videoId: String) {
        if (choice != true || Account.session.value == null || videoId.isLocalId) return
        scope.launch {
            runCatching { send(videoId) }
                .onSuccess { PlaybackLog.log("added $videoId to YouTube history") }
                .onFailure { PlaybackLog.log("YouTube history failed: ${it.message?.take(120)}") }
        }
    }
}

/** Asked once, the first time the app is signed in. */
@Composable
fun HistorySyncQuestion() {
    val session by Account.session.collectAsState()
    if (session == null || HistorySync.choice != null) return
    AlertDialog(
        onDismissRequest = {}, // needs an answer, so it isn't asked again and again
        title = { Text("Add what you play here to your YouTube history?") },
        text = {
            Text(
                "Songs played on this Mac would then count like songs played in YouTube Music: " +
                    "for your recommendations and your YouTube Recap. You can change this in Settings."
            )
        },
        confirmButton = { TextButton(onClick = { HistorySync.choose(true) }) { Text("Yes, add them") } },
        dismissButton = { TextButton(onClick = { HistorySync.choose(false) }) { Text("No") } },
    )
}
