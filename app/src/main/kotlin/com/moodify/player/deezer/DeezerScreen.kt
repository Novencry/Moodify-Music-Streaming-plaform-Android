/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.deezer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import com.moodify.player.LocalPlayerConnection
import com.moodify.player.R
import com.moodify.player.playback.queues.ListQueue

private fun formatDurationText(seconds: Int): String {
    if (seconds <= 0) return "--:--"
    val m = seconds / 60
    val s = seconds % 60
    return if (m >= 60) "%d:%02d:%02d".format(m / 60, m % 60, s) else "%d:%02d".format(m, s)
}

private enum class DeezerMode(val labelRes: Int) {
    TRACKS(R.string.deezer_tab_tracks),
    ALBUMS(R.string.deezer_tab_albums),
    ARTISTS(R.string.deezer_tab_artists),
}

/**
 * Deezer catalog browsing (public API, no key): chart/search tracks,
 * albums and artists. Tapping a track resolves it to a full-length
 * YouTube Music stream (see DeezerPlaybackResolver); albums and
 * artists resolve their track lists the same way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeezerScreen(navController: NavController) {
    val playerConnection = LocalPlayerConnection.current
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(DeezerMode.TRACKS) }
    var tracks by remember { mutableStateOf<List<DeezerTrack>>(emptyList()) }
    var albums by remember { mutableStateOf<List<DeezerAlbum>>(emptyList()) }
    var artists by remember { mutableStateOf<List<DeezerArtist>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var resolving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var openAlbum by remember { mutableStateOf<Pair<DeezerAlbum, List<DeezerTrack>>?>(null) }
    var openArtistTracks by remember { mutableStateOf<Pair<DeezerArtist, List<DeezerTrack>>?>(null) }

    suspend fun loadChart() {
        loading = true
        error = null
        runCatching { DeezerApi.chartTracks() }
            .onSuccess { tracks = it }
            .onFailure { error = it.message ?: "Could not load Deezer chart" }
        loading = false
    }

    suspend fun runSearch() {
        val q = query.trim()
        if (q.isEmpty()) {
            loadChart()
            return
        }
        loading = true
        error = null
        openAlbum = null
        openArtistTracks = null
        runCatching {
            when (mode) {
                DeezerMode.TRACKS -> tracks = DeezerApi.searchTracks(q)
                DeezerMode.ALBUMS -> albums = DeezerApi.searchAlbums(q)
                DeezerMode.ARTISTS -> artists = DeezerApi.searchArtists(q)
            }
        }.onFailure { error = it.message ?: "Deezer search failed" }
        loading = false
    }

    LaunchedEffect(Unit) { loadChart() }

    fun playTracks(list: List<DeezerTrack>, startIndex: Int, title: String) {
        if (playerConnection == null || resolving) return
        resolving = true
        scope.launch {
            runCatching {
                val items = DeezerPlaybackResolver.resolveTracks(list)
                if (items.isNotEmpty()) {
                    val start = startIndex.coerceIn(0, items.lastIndex)
                    playerConnection.playQueue(
                        ListQueue(title = title, items = items, startIndex = start),
                    )
                }
            }.onFailure { error = it.message ?: "Could not play" }
            resolving = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.deezer_title)) },
                navigationIcon = {
                    IconButton(onClick = navController::navigateUp) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.deezer_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                DeezerMode.entries.forEachIndexed { index, entry ->
                    SegmentedButton(
                        selected = mode == entry,
                        onClick = {
                            mode = entry
                            openAlbum = null
                            openArtistTracks = null
                            scope.launch { runSearch() }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, DeezerMode.entries.size),
                        label = { Text(stringResource(entry.labelRes)) },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = { scope.launch { runSearch() } },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.search))
            }
            if (resolving) {
                Row(
                    Modifier.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.deezer_resolving))
                }
            }
            error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }

            when {
                openAlbum != null -> {
                    val (album, albumTracks) = openAlbum!!
                    TrackListHeader(title = album.title, subtitle = album.artist) {
                        playTracks(albumTracks, 0, album.title)
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(albumTracks.withIndex().toList(), key = { "album-${it.value.id}" }) { (index, track) ->
                            DeezerTrackRow(track) { playTracks(albumTracks, index, album.title) }
                        }
                    }
                }

                openArtistTracks != null -> {
                    val (artist, artistTracks) = openArtistTracks!!
                    TrackListHeader(title = artist.name, subtitle = null) {
                        playTracks(artistTracks, 0, artist.name)
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(artistTracks.withIndex().toList(), key = { "artist-${it.value.id}" }) { (index, track) ->
                            DeezerTrackRow(track) { playTracks(artistTracks, index, artist.name) }
                        }
                    }
                }

                loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                mode == DeezerMode.TRACKS -> {
                    if (query.isBlank()) {
                        Text(
                            stringResource(R.string.deezer_chart_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                    if (tracks.isEmpty() && query.isNotBlank()) {
                        Text(
                            stringResource(R.string.deezer_no_results),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(tracks.withIndex().toList(), key = { "track-${it.value.id}" }) { (index, track) ->
                            DeezerTrackRow(track) { playTracks(tracks, index, track.title) }
                        }
                    }
                }

                mode == DeezerMode.ALBUMS -> {
                    if (albums.isEmpty()) {
                        Text(
                            stringResource(R.string.deezer_no_results),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(albums, key = { it.id }) { album ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scope.launch {
                                            loading = true
                                            runCatching { DeezerApi.albumWithTracks(album.id) }
                                                .onSuccess { (meta, albumTracks) ->
                                                    openAlbum = (meta ?: album) to albumTracks
                                                }.onFailure { error = it.message }
                                            loading = false
                                        }
                                    }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AlbumArt(url = album.coverUrl, size = 52)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOf(album.artist, album.releaseDate.take(4))
                                            .filter { it.isNotBlank() }
                                            .joinToString(" · "),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                else -> {
                    if (artists.isEmpty()) {
                        Text(
                            stringResource(R.string.deezer_no_results),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(artists, key = { it.id }) { artist ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scope.launch {
                                            loading = true
                                            runCatching { DeezerApi.artistTopTracks(artist.id) }
                                                .onSuccess { openArtistTracks = artist to it }
                                                .onFailure { error = it.message }
                                            loading = false
                                        }
                                    }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AlbumArt(url = artist.pictureUrl, size = 52)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "%,d fans".format(artist.fans),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackListHeader(title: String, subtitle: String?, onPlayAll: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            subtitle?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Button(onClick = onPlayAll) {
            Icon(Icons.Filled.PlayArrow, null)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.deezer_play_all))
        }
    }
}

@Composable
private fun DeezerTrackRow(track: DeezerTrack, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AlbumArt(url = track.coverUrl, size = 52)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(track.artist, track.albumTitle)
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (track.durationSec > 0) {
            Text(
                formatDurationText(track.durationSec),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AlbumArt(url: String, size: Int) {
    Box(
        Modifier
            .size(size.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.music_note),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
