package com.dd3boh.outertune.desktop.search

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.dd3boh.outertune.desktop.Nav
import com.dd3boh.outertune.desktop.ui.MediaRow
import com.dd3boh.outertune.desktop.ui.isCurrentSong
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.graphics.Color
import com.dd3boh.outertune.desktop.ui.typingField
import com.dd3boh.outertune.desktop.ui.AppIcons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.ui.hqThumbnail
import com.dd3boh.outertune.desktop.ui.TrackMenuButton
import com.dd3boh.outertune.desktop.screens.Browse
import com.dd3boh.outertune.desktop.screens.CollectionScreen
import com.dd3boh.outertune.desktop.screens.CollectionSource
import com.dd3boh.outertune.desktop.screens.asCollection
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.AlbumItem
import com.zionhuang.innertube.models.ArtistItem
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.YTItem
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import androidx.compose.material3.TextButton
import com.dd3boh.outertune.desktop.ui.SectionHeading
import com.dd3boh.outertune.desktop.account.Account

/**
 * Phase 2 — real YouTube Music search, backed by the ported innertube module.
 */
@Composable
fun SearchScreen() {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<YTItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searchedFor by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf<List<String>>(emptyList()) }
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(SearchKind.ALL) }
    var sections by remember { mutableStateOf<List<Pair<SearchKind, List<YTItem>>>>(emptyList()) }
    var more by remember { mutableStateOf<String?>(null) }
    var loadingMore by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var editing by remember { mutableStateOf(false) }
    var latest by remember { mutableStateOf(0) } // ignore answers to older searches
    var openCollection by remember { mutableStateOf<CollectionSource?>(null) }

    LaunchedEffect(Unit) {
        history = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.dd3boh.outertune.desktop.db.AppDb.recentSearches() }.getOrDefault(emptyList())
        }
    }

    // what you type is also sent to YouTube Music's own suggestions, which fix spelling
    LaunchedEffect(query, editing) {
        if (!editing || query.trim().length < 2) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        suggestions = YouTube.searchSuggestions(query.trim()).getOrNull()?.queries.orEmpty().take(8)
    }

    fun loadMore() {
        val next = more ?: return
        val request = latest
        loadingMore = true
        scope.launch {
            YouTube.searchContinuation(next)
                .onSuccess { page ->
                    if (request != latest) return@onSuccess
                    results = (results + page.items).distinctBy { it.id }
                    more = page.continuation
                }
                .onFailure { e -> if (request == latest) error = e.message ?: "Couldn't load more" }
            loadingMore = false
        }
    }

    fun submit(isRetry: Boolean = false) {
        val q = query.trim()
        if (q.isEmpty()) return
        loading = true
        error = null
        editing = false
        suggestions = emptyList()
        val chosen = kind
        val request = ++latest
        scope.launch {
            history = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.dd3boh.outertune.desktop.db.AppDb.addSearch(q) }
                runCatching { com.dd3boh.outertune.desktop.db.AppDb.recentSearches() }.getOrDefault(emptyList())
            }
        }
        scope.launch {
            val answer: Result<Found> = if (chosen == SearchKind.ALL) {
                // one question per kind at once, so a name finds its artist, songs, videos and albums
                var googlePick: YTItem? = null
                val answers = coroutineScope {
                    // the plain search, as YouTube Music's own app does it: Google picks the top result
                    val plain = async { YouTube.searchSummary(q) }
                    val tabs = SearchKind.entries.filter { it.filter != null }
                        .map { k -> async { k to YouTube.search(query = q, filter = k.filter!!) } }
                        .awaitAll()
                    val summary = plain.await()
                    googlePick = summary.getOrNull()?.summaries?.firstNotNullOfOrNull { it.items.firstOrNull() }
                    tabs
                }
                val got = answers.mapNotNull { (k, r) -> r.getOrNull()?.items?.takeIf { it.isNotEmpty() }?.let { k to it } }
                val firstError = answers.firstNotNullOfOrNull { it.second.exceptionOrNull() }
                if (got.isEmpty() && firstError != null) {
                    Result.failure(firstError)
                } else {
                    // best match first inside each shelf, then one "Top result" across all of them
                    val ranked = got.map { (k, items) -> k to Relevance.rank(items, q) }
                    val order = listOf(SearchKind.SONGS, SearchKind.ARTISTS, SearchKind.ALBUMS, SearchKind.VIDEOS, SearchKind.PLAYLISTS)
                    val ordered = order.mapNotNull { k -> ranked.firstOrNull { it.first == k } }
                    val bias = mapOf(
                        SearchKind.ARTISTS to 0.5, SearchKind.SONGS to 0.0, SearchKind.ALBUMS to -2.0,
                        SearchKind.VIDEOS to -2.5, SearchKind.PLAYLISTS to -3.0
                    )
                    // Google's own pick wins; my scoring is only the backup when the plain search gave nothing
                    val top = googlePick ?: Relevance.topResult(
                        ordered.flatMap { (k, items) -> items.take(10).map { it to (bias[k] ?: 0.0) } }, q
                    )
                    val shelves = ordered.map { (k, items) -> k to items.filter { it.id != top?.id } }.filter { it.second.isNotEmpty() }
                    val shown = if (top != null) listOf(SearchKind.TOP to listOf(top)) + shelves else shelves
                    Result.success(Found(shown, shown.flatMap { it.second }, null))
                }
            } else {
                YouTube.search(query = q, filter = chosen.filter!!).map { Found(emptyList(), Relevance.rank(it.items, q), it.continuation) }
            }
            if (request != latest) return@launch
            answer
                .onSuccess { found ->
                    sections = found.sections
                    results = found.items
                    more = found.more
                    searchedFor = q
                    loading = false
                    // speculatively resolve the top results WHILE the user browses —
                    // by click time the URL is cached and playback is instant
                    DesktopPlayer.prefetchVideos(
                        found.items.filterIsInstance<SongItem>().take(5).map { it.id }
                    )
                }
                .onFailure { e ->
                    // a stale login: once a newer one is in, search again by itself
                    if (!isRetry && "invalid: 401" in e.message.orEmpty() && Account.awaitRefresh()) {
                        if (request == latest) submit(isRetry = true)
                        return@onFailure
                    }
                    error = e.message ?: e::class.simpleName ?: "unknown error"
                    results = emptyList()
                    loading = false
                }
        }
    }

    openCollection?.let {
        CollectionScreen(source = it, onBack = { openCollection = null })
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Spacer(Modifier.height(16.dp))
        val searchFocus = remember { FocusRequester() }
        LaunchedEffect(Nav.focusSearch) {
            if (Nav.focusSearch > 0) runCatching { searchFocus.requestFocus() }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it; editing = true },
            modifier = Modifier.focusRequester(searchFocus).typingField().fillMaxWidth(),
            placeholder = { Text("Search YouTube Music") },
            singleLine = true,
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = Color.Transparent,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = { submit() }, enabled = !loading) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Search")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() })
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SearchKind.entries.filter { it != SearchKind.TOP }.forEach { k ->
                FilterChip(
                    selected = kind == k,
                    onClick = {
                        if (kind != k) {
                            kind = k
                            results = emptyList()
                            sections = emptyList()
                            more = null
                            searchedFor = null
                            submit()
                        }
                    },
                    label = { Text(k.label) }
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        // error banner (never blanks the results — network blips recover with retry)
        if (error != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Search failed: $error",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { submit() }) { Text("Retry") }
            }
            Spacer(Modifier.height(8.dp))
        }

        when {
            editing && suggestions.isNotEmpty() -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(suggestions) { s ->
                    ListItem(
                        headlineContent = { Text(s, maxLines = 1) },
                        leadingContent = { Icon(Icons.Default.Search, contentDescription = null) },
                        modifier = Modifier.clickable {
                            query = s
                            submit()
                        }
                    )
                }
            }
            searchedFor != null && results.isEmpty() && !loading && error == null -> Text(
                "No results for \"$searchedFor\"",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            results.isEmpty() -> {
                // idle state: recent searches (Phase 4 history) + hint
                if (history.isNotEmpty()) {
                    Text(
                        "Recent searches",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    history.forEach { h ->
                        ListItem(
                            headlineContent = { Text(h, maxLines = 1) },
                            leadingContent = { Icon(AppIcons.History, contentDescription = null) },
                            modifier = Modifier.clickable {
                                query = h
                                submit()
                            }
                        )
                    }
                } else {
                    Text(
                        "Results will appear here — try an artist or song name.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            sections.isNotEmpty() -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                sections.forEach { (k, all) ->
                    val shown = all.take(k.preview)
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp)
                        ) {
                            SectionHeading(k.label, Modifier.weight(1f))
                            if (k != SearchKind.TOP) TextButton(onClick = {
                                kind = k
                                results = emptyList()
                                sections = emptyList()
                                more = null
                                searchedFor = null
                                submit()
                            }) { Text("Show all") }
                        }
                    }
                    val songs = shown.filterIsInstance<SongItem>()
                    items(shown) { item -> ResultRow(item, songs) { openCollection = it } }
                }
            }
            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                val songs = results.filterIsInstance<SongItem>()
                items(results) { item -> ResultRow(item, songs) { openCollection = it } }
                if (more != null) item {
                    OutlinedButton(
                        onClick = { loadMore() },
                        enabled = !loadingMore,
                        modifier = Modifier.padding(vertical = 12.dp)
                    ) { Text(if (loadingMore) "Loading\u2026" else "Show more") }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(item: YTItem, queue: List<SongItem>, onOpen: (CollectionSource?) -> Unit) {
    // Songs in order form the play queue; clicking one plays from there onward
    fun trackOf(s: SongItem) = DesktopPlayer.Track(
        videoId = s.id,
        title = s.title,
        artist = s.artists.orEmpty().joinToString(", ") { it.name },
        thumbnail = hqThumbnail(s.thumbnail)
    )
    when (item) {
        is SongItem -> MediaRow(
            title = item.title,
            subtitle = listOfNotNull(
                item.artists.orEmpty().joinToString(", ") { it.name }.ifEmpty { null },
                item.duration?.let { "%d:%02d".format(it / 60, it % 60) }
            ).joinToString(" \u2022 "),
            thumbnail = item.thumbnail,
            current = isCurrentSong(item.id),
            onClick = {
                val idx = queue.indexOfFirst { it.id == item.id }
                if (idx >= 0) DesktopPlayer.play(queue.map { trackOf(it) }, idx)
            },
            trailing = { TrackMenuButton(track = trackOf(item)) }
        )
        is ArtistItem -> MediaRow(
            title = item.title,
            subtitle = "Artist",
            thumbnail = item.thumbnail,
            round = true,
            onClick = { Browse.openArtist(item.id) }
        )
        is AlbumItem -> MediaRow(
            title = item.title,
            subtitle = "Album" + (item.artists.orEmpty().firstOrNull()?.let { " \u2022 ${it.name}" } ?: ""),
            thumbnail = item.thumbnail,
            onClick = { onOpen(item.asCollection()) }
        )
        is PlaylistItem -> MediaRow(
            title = item.title,
            subtitle = "Playlist",
            thumbnail = item.thumbnail,
            onClick = { onOpen(item.asCollection()) }
        )
        else -> MediaRow(title = item.title, subtitle = "", thumbnail = item.thumbnail, onClick = {})
    }
}

/** What came back: shelves for "All", or one flat list (with a way to ask for more). */
private class Found(val sections: List<Pair<SearchKind, List<YTItem>>>, val items: List<YTItem>, val more: String?)

private enum class SearchKind(val label: String, val filter: YouTube.SearchFilter?, val preview: Int) {
    ALL("All", null, 0),
    TOP("Top result", null, 1),
    SONGS("Songs", YouTube.SearchFilter.FILTER_SONG, 6),
    VIDEOS("Videos", YouTube.SearchFilter.FILTER_VIDEO, 4),
    ARTISTS("Artists", YouTube.SearchFilter.FILTER_ARTIST, 3),
    ALBUMS("Albums", YouTube.SearchFilter.FILTER_ALBUM, 4),
    PLAYLISTS("Playlists", YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST, 3),
}
