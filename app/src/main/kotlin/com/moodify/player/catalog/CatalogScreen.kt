/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.catalog

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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

/**
 * Desktop catalogs on Android (PC parity): Jamendo (full direct
 * streams, needs a free client id), iTunes (keyless, previews) and
 * MusicBrainz (keyless metadata). Tapping a track resolves it through
 * [CatalogPlaybackResolver] into the same Media3 pipeline as Deezer.
 * Searches are generation-guarded (PC method): a slow stale query can
 * never overwrite a fresher one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(navController: NavController) {
    val playerConnection = LocalPlayerConnection.current
    val scope = rememberCoroutineScope()
    val guard = remember { GenerationGuard() }

    val (source, setSource) = remember { mutableStateOf(CatalogSource.ITUNES) }
    val (query, setQuery) = remember { mutableStateOf("") }
    val (tracks, setTracks) = remember { mutableStateOf<List<CatalogTrack>>(emptyList()) }
    val (loading, setLoading) = remember { mutableStateOf(false) }
    val (resolving, setResolving) = remember { mutableStateOf(false) }
    val (error, setError) = remember { mutableStateOf<String?>(null) }

    fun runSearch() {
        val q = query.trim()
        val gen = guard.next()
        if (q.isEmpty()) {
            setTracks(emptyList())
            setError(null)
            return
        }
        if (source == CatalogSource.JAMENDO && !CatalogApis.isJamendoConfigured) {
            setError("Jamendo client ID not configured (set JAMENDO_CLIENT_ID in local.properties)")
            return
        }
        setLoading(true)
        setError(null)
        scope.launch {
            runCatching { CatalogApis.search(source, q) }
                .onSuccess { results ->
                    if (guard.isCurrent(gen)) setTracks(results)
                }.onFailure {
                    if (guard.isCurrent(gen)) setError(it.message ?: "Catalog search failed")
                }
            if (guard.isCurrent(gen)) setLoading(false)
        }
    }

    fun playTracks(list: List<CatalogTrack>, startIndex: Int, title: String) {
        if (playerConnection == null || resolving) return
        setResolving(true)
        scope.launch {
            runCatching {
                val items = CatalogPlaybackResolver.resolveTracks(list)
                if (items.isNotEmpty()) {
                    val start = startIndex.coerceIn(0, items.lastIndex)
                    playerConnection.playQueue(
                        ListQueue(title = title, items = items, startIndex = start),
                    )
                }
            }.onFailure { setError(it.message ?: "Could not play") }
            setResolving(false)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.catalog_title)) },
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
                onValueChange = { setQuery(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.catalog_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                CatalogSource.entries.forEachIndexed { index, entry ->
                    SegmentedButton(
                        selected = source == entry,
                        onClick = {
                            setSource(entry)
                            guard.invalidate()
                            setTracks(emptyList())
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, CatalogSource.entries.size),
                        label = { Text(entry.label) },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = { runSearch() },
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
                    Text(stringResource(R.string.catalog_resolving))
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
                loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                tracks.isEmpty() -> {
                    if (query.isNotBlank() && error == null) {
                        Text(
                            stringResource(R.string.catalog_no_results),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                }
                else -> {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(tracks.withIndex().toList(), key = { it.value.cacheKey }) { (index, track) ->
                            CatalogTrackRow(track) { playTracks(tracks, index, track.title) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogTrackRow(track: CatalogTrack, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (track.artworkUrl.isNotBlank()) {
                AsyncImage(
                    model = track.artworkUrl,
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
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(track.artist, track.album)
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
