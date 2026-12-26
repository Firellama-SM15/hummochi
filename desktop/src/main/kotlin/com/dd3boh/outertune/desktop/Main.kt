package com.dd3boh.outertune.desktop

import com.dd3boh.outertune.desktop.ui.AppIcons
import com.dd3boh.outertune.desktop.ui.SpaceBar
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import com.dd3boh.outertune.desktop.ui.AppTheme
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import com.dd3boh.outertune.desktop.account.Account
import okio.Path.Companion.toOkioPath
import com.dd3boh.outertune.desktop.home.HomeScreen
import com.dd3boh.outertune.desktop.player.NowPlayingBar
import com.dd3boh.outertune.desktop.player.PlayerScreen
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.playback.StreamResolver
import com.dd3boh.outertune.desktop.screens.Browse
import com.dd3boh.outertune.desktop.screens.BrowseOverlay
import com.dd3boh.outertune.desktop.screens.LibraryScreen
import com.dd3boh.outertune.desktop.screens.QueueScreen
import com.dd3boh.outertune.desktop.screens.SettingsScreen
import com.dd3boh.outertune.desktop.search.SearchScreen

/** Where the app is, shared with the keyboard shortcuts. */
object Nav {
    var dest by mutableStateOf(Dest.HOME)
    var playerExpanded by mutableStateOf(false)
    /** Bumped to move the cursor into the search box. */
    var focusSearch by mutableStateOf(0)

    fun go(to: Dest) {
        Browse.stack.clear()
        playerExpanded = false
        dest = to
    }
}

enum class Dest(val label: String) {
    HOME("Home"),
    SEARCH("Search"),
    LIBRARY("Library"),
    QUEUE("Queue"),
    STATS("Stats"),
    SETTINGS("Settings")
}

fun main() {
    // Start-up work runs here, once. Inside application {} it would run again
    // whenever that part of the screen is redrawn.
    // first, before anything is written there
    com.dd3boh.outertune.desktop.db.DataFolder.lock()
    // Region fallback for unsupported YTM regions
    StreamResolver.applyDeviceLocale()
    // yt-dlp cookie jar BEFORE anything spawns mpv — stream resolution must carry
    // the login from the very first play (bot-check fix, see YtdlCookieJar)
    Account.ensureCookieJar()
    Account.watchForRefusals()
    // Phase 4: resume last session's queue + position (paused)
    DesktopPlayer.restoreSession()
    com.dd3boh.outertune.desktop.playback.MediaControls.start()
    // Cmd+Q ends the app without closing the window first, so save from here too
    Runtime.getRuntime().addShutdownHook(Thread {
        com.dd3boh.outertune.desktop.stats.Listens.flush()
        DesktopPlayer.save()
    })
    // Login restore — cookie auth makes home personal AND resolution polite
    Account.restore()
    // Downloads restore — remember what's on disk
    com.dd3boh.outertune.desktop.download.DownloadManager.restore()
    com.dd3boh.outertune.desktop.ui.Appearance.load()
    com.dd3boh.outertune.desktop.account.Likes.start()
    com.dd3boh.outertune.desktop.account.HistorySync.load()
    com.dd3boh.outertune.desktop.stats.Listens.start()
    app()
}

private fun app() = application {

    // Image caches: decoded art lives in native memory, so cap it; art seen before
    // reloads from disk instead of the network.
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder().maxSizeBytes(32L * 1024 * 1024).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(java.io.File(System.getProperty("user.home"), ".outertune/image-cache").toOkioPath())
                    .maxSizeBytes(150L * 1024 * 1024)
                    .build()
            }
            .build()
    }

    val spaceBar = remember { SpaceBar { DesktopPlayer.togglePlayPause() } }

    val shortcuts = remember { com.dd3boh.outertune.desktop.ui.Shortcuts() }

    Window(
        onPreviewKeyEvent = { spaceBar.handle(it) || shortcuts.handle(it) },
        onCloseRequest = {
            com.dd3boh.outertune.desktop.stats.Listens.flush()
            DesktopPlayer.dispose()
            exitApplication()
        },
        title = "Hummochi",
        state = rememberWindowState(width = 1200.dp, height = 800.dp)
    ) {
        AppTheme {
            // Live-resize exposes native regions the OS clears before Compose repaints;
            // tint that clear colour to the surface so the gap never reads as white.
            val surface = MaterialTheme.colorScheme.surface
            SideEffect { window.background = java.awt.Color(surface.toArgb()) }
            Surface(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        topBar = {
                            com.dd3boh.outertune.desktop.account.SignInBanner {
                                Browse.stack.clear()
                                Nav.dest = Dest.SETTINGS
                            }
                        },
                        bottomBar = { NowPlayingBar(onExpand = { Nav.playerExpanded = true }) }
                    ) { padding ->
                        Row(modifier = Modifier.padding(padding).fillMaxSize()) {
                            NavigationRail(
                                modifier = Modifier.fillMaxHeight(),
                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                Spacer(Modifier.height(12.dp))
                                Dest.entries.forEach { d ->
                                    NavigationRailItem(
                                        selected = Nav.dest == d,
                                        onClick = { Nav.go(d) },
                                        icon = {
                                            Icon(
                                                when (d) {
                                                    Dest.HOME -> Icons.Rounded.Home
                                                    Dest.SEARCH -> Icons.Rounded.Search
                                                    Dest.LIBRARY -> AppIcons.LibraryMusic
                                                    Dest.QUEUE -> AppIcons.PlaylistPlay
                                                    Dest.STATS -> AppIcons.Stats
                                                    Dest.SETTINGS -> Icons.Rounded.Settings
                                                },
                                                contentDescription = d.label
                                            )
                                        },
                                        label = { Text(d.label) }
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    AnimatedContent(
                                        targetState = Nav.dest,
                                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                                        label = "screen"
                                    ) { target ->
                                        when (target) {
                                            Dest.HOME -> HomeScreen()
                                            Dest.SEARCH -> SearchScreen()
                                            Dest.LIBRARY -> LibraryScreen()
                                            Dest.QUEUE -> QueueScreen()
                                            Dest.STATS -> com.dd3boh.outertune.desktop.stats.StatsScreen()
                                            Dest.SETTINGS -> SettingsScreen()
                                        }
                                    }
                                }
                                BrowseOverlay(Modifier.matchParentSize())
                            }
                        }
                    }
                    // full player overlay — slides up from the mini bar
                    AnimatedVisibility(
                        visible = Nav.playerExpanded,
                        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        PlayerScreen(onCollapse = { Nav.playerExpanded = false })
                    }
                    com.dd3boh.outertune.desktop.stats.RecapOverlay(Modifier.fillMaxSize())
                    com.dd3boh.outertune.desktop.account.HistorySyncQuestion()
                }
            }
        }
    }
}
