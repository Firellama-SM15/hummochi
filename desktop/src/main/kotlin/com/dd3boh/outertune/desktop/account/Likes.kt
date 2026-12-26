package com.dd3boh.outertune.desktop.account

import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.playback.PlaybackLog
import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Which songs are liked on the signed-in YouTube Music account. */
object Likes {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _liked = MutableStateFlow<Set<String>>(emptySet())
    val liked = _liked.asStateFlow()

    /** Clicks made since sign-in; they win over a list that is still loading. */
    private val changes = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** Tells YouTube; true if it accepted. Replaced in tests, so they never touch an account. */
    internal var send: suspend (videoId: String, like: Boolean) -> Boolean = { id, like ->
        YouTube.likeVideo(id, like)
            .onFailure { PlaybackLog.log("like failed: ${it.message?.take(120)}") }
            .isSuccess
    }

    fun start() {
        scope.launch {
            Account.session.collectLatest { session ->
                changes.clear()
                _liked.value = emptySet()
                if (session != null) load()
            }
        }
    }

    /** "LM" is the Liked Songs playlist, newest first. */
    private suspend fun load() {
        val page = YouTube.playlist("LM").getOrNull() ?: return
        val ids = page.songs.mapTo(mutableSetOf()) { it.id }
        show(ids)
        var more = page.songsContinuation
        var pages = 0
        while (more != null && pages++ < 50) {
            val next = YouTube.playlistContinuation(more).getOrNull() ?: break
            next.songs.forEach { ids += it.id }
            show(ids)
            more = next.continuation
        }
    }

    private fun show(loaded: Set<String>) {
        _liked.value = loaded.toMutableSet().apply { changes.forEach { (id, like) -> if (like) add(id) else remove(id) } }
    }

    private fun mark(videoId: String, like: Boolean) {
        changes[videoId] = like
        _liked.update { if (like) it + videoId else it - videoId }
    }

    /** The heart flips at once and flips back if YouTube refuses. */
    fun toggle(videoId: String) {
        val like = videoId !in _liked.value
        mark(videoId, like)
        scope.launch {
            if (!send(videoId, like)) {
                mark(videoId, !like)
                Account.recheck()
                DesktopPlayer.report(if (like) "Couldn't like that song. Try again." else "Couldn't remove the like. Try again.")
            }
        }
    }
}
