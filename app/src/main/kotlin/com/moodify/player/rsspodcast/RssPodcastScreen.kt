/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.rsspodcast

import android.os.Bundle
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import com.moodify.player.LocalPlayerConnection
import com.moodify.player.R
import com.moodify.player.extensions.ExtraIsPodcast
import com.moodify.player.models.MediaMetadata
import com.moodify.player.playback.queues.ListQueue
import com.moodify.player.utils.rememberPreference
import com.moodify.player.constants.PodcastAutoDownloadKey

@HiltViewModel
class RssPodcastViewModel
@Inject
constructor(
    private val repository: RssPodcastRepository,
) : ViewModel() {
    val subscriptions = repository.observeSubscriptions()

    private val _feed = MutableStateFlow<RssFeed?>(null)
    val feed: StateFlow<RssFeed?> = _feed.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _downloadingKeys = MutableStateFlow<Set<String>>(emptySet())
    val downloadingKeys: StateFlow<Set<String>> = _downloadingKeys.asStateFlow()

    fun loadFeed(url: String) {
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            runCatching { repository.fetchFeed(url) }
                .onSuccess {
                    _feed.value = it
                    if (repository.autoDownloadEnabled()) {
                        it.episodes.firstOrNull()?.let { ep -> download(ep) }
                    }
                }.onFailure { _error.value = it.message ?: "Could not load feed" }
            _busy.value = false
        }
    }

    fun addSubscription(url: String, onDone: () -> Unit, onError: (String) -> Unit) {
        _busy.value = true
        _error.value = null
        viewModelScope.launch {
            runCatching { repository.addSubscription(url) }
                .onSuccess {
                    _busy.value = false
                    onDone()
                }.onFailure {
                    _busy.value = false
                    onError(it.message ?: "Could not add feed")
                }
        }
    }

    fun removeSubscription(subscription: RssSubscription) {
        viewModelScope.launch { repository.removeSubscription(subscription) }
    }

    fun download(episode: RssEpisode) {
        if (episode.key in _downloadingKeys.value) return
        _downloadingKeys.value = _downloadingKeys.value + episode.key
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.downloadEpisode(episode) } }
                .onFailure { _error.value = it.message ?: "Download failed" }
            _downloadingKeys.value = _downloadingKeys.value - episode.key
        }
    }

    suspend fun savedPosition(episodeKey: String): Long = repository.getPosition(episodeKey)

    suspend fun savePosition(episodeKey: String, positionMs: Long) =
        repository.savePosition(episodeKey, positionMs)

    fun downloadedFile(episode: RssEpisode): File? = repository.downloadedFile(episode)
}

private fun formatDurationText(seconds: Int): String {
    if (seconds <= 0) return "--:--"
    val m = seconds / 60
    val s = seconds % 60
    return if (m >= 60) "%d:%02d:%02d".format(m / 60, m % 60, s) else "%d:%02d".format(m, s)
}

private fun episodeMediaItem(
    episode: RssEpisode,
    feedTitle: String,
    feedArtwork: String,
    downloaded: File?,
): MediaItem {
    val metadata =
        MediaMetadata(
            id = episode.key,
            title = episode.title,
            artists = listOf(MediaMetadata.Artist(id = null, name = feedTitle)),
            duration = episode.durationSec,
            thumbnailUrl = episode.artworkUrl.ifBlank { feedArtwork },
            album = MediaMetadata.Album(id = "rss-feed", title = feedTitle),
            isPodcast = true,
        )
    val uri = downloaded?.toURI()?.toString() ?: episode.streamUrl
    return MediaItem
        .Builder()
        .setMediaId(metadata.id)
        .setUri(uri)
        .setTag(metadata)
        .setMediaMetadata(
            androidx.media3.common.MediaMetadata
                .Builder()
                .setTitle(episode.title)
                .setArtist(feedTitle)
                .setAlbumTitle(feedTitle)
                .setArtworkUri(episode.artworkUrl.ifBlank { feedArtwork }.toUri())
                .setIsPlayable(true)
                .setMediaType(MEDIA_TYPE_PODCAST_EPISODE)
                .setExtras(Bundle().apply { putBoolean(ExtraIsPodcast, true) })
                .build(),
        ).build()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RssPodcastScreen(
    navController: NavController,
    viewModel: RssPodcastViewModel = hiltViewModel(),
) {
    val playerConnection = LocalPlayerConnection.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle(initialValue = emptyList())
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val downloadingKeys by viewModel.downloadingKeys.collectAsStateWithLifecycle()
    val (autoDownload) = rememberPreference(PodcastAutoDownloadKey, defaultValue = false)

    var urlText by remember { mutableStateOf("") }
    var selectedUrl by remember { mutableStateOf<String?>(null) }

    // Persist resume positions while an RSS episode is playing.
    val metadata = playerConnection?.mediaMetadata?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(playerConnection, metadata?.id) {
        val connection = playerConnection ?: return@LaunchedEffect
        val current = metadata ?: return@LaunchedEffect
        if (!current.isPodcast || !current.id.startsWith("rss:")) return@LaunchedEffect
        while (true) {
            delay(5_000)
            viewModel.savePosition(current.id, connection.player.currentPosition)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        feed?.takeIf { selectedUrl != null }?.title
                            ?: contextString(R.string.rss_podcasts_title),
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (selectedUrl != null) {
                                selectedUrl = null
                            } else {
                                navController.navigateUp()
                            }
                        },
                    ) {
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
            val currentFeed = feed
            if (selectedUrl == null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = urlText,
                        onValueChange = { urlText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(contextString(R.string.rss_podcast_add_hint)) },
                        singleLine = true,
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        enabled = !busy && urlText.isNotBlank(),
                        onClick = {
                            viewModel.addSubscription(
                                url = urlText.trim(),
                                onDone = { urlText = "" },
                                onError = { },
                            )
                        },
                    ) {
                        Icon(Icons.Filled.Add, null)
                        Text(contextString(R.string.rss_podcast_add))
                    }
                }
                if (busy) {
                    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("…")
                    }
                }
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                if (subscriptions.isEmpty()) {
                    Text(
                        contextString(R.string.rss_no_subscriptions),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(subscriptions, key = { it.url }) { sub ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedUrl = sub.url
                                    viewModel.loadFeed(sub.url)
                                }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PodcastArt(url = sub.artworkUrl, size = 52)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(sub.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    sub.url,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { viewModel.removeSubscription(sub) }) {
                                Icon(Icons.Filled.Delete, contentDescription = null)
                            }
                        }
                    }
                }
            } else if (busy && currentFeed == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (currentFeed != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PodcastArt(url = currentFeed.artworkUrl, size = 72)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            currentFeed.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (autoDownload) {
                            Text(
                                contextString(R.string.moodify_podcast_auto_download),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (currentFeed.episodes.isEmpty()) {
                    Text(
                        contextString(R.string.rss_no_episodes),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(currentFeed.episodes, key = { it.key }) { episode ->
                        val downloaded = viewModel.downloadedFile(episode) != null
                        val downloading = episode.key in downloadingKeys
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val connection = playerConnection ?: return@clickable
                                    val items =
                                        currentFeed.episodes.map { ep ->
                                            episodeMediaItem(
                                                ep,
                                                currentFeed.title,
                                                currentFeed.artworkUrl,
                                                viewModel.downloadedFile(ep),
                                            )
                                        }
                                    val index = currentFeed.episodes.indexOf(episode)
                                    connection.playQueue(
                                        ListQueue(
                                            title = currentFeed.title,
                                            items = items,
                                            startIndex = index.coerceAtLeast(0),
                                        ),
                                    )
                                    // Resume: seek once the item is ready.
                                    scope.launch {
                                        val saved = viewModel.savedPosition(episode.key)
                                        if (saved > 5_000) {
                                            delay(600)
                                            connection.player.seekTo(saved)
                                        }
                                    }
                                }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(episode.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOf(episode.published, formatDurationText(episode.durationSec))
                                        .filter { it.isNotBlank() && it != "--:--" }
                                        .joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            when {
                                downloading -> CircularProgressIndicator(Modifier.size(22.dp))
                                downloaded -> Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = contextString(R.string.rss_download),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                else -> IconButton(onClick = { viewModel.download(episode) }) {
                                    Icon(Icons.Filled.Download, contentDescription = contextString(R.string.rss_download))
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
private fun contextString(resId: Int): String =
    androidx.compose.ui.platform.LocalContext.current.getString(resId)

@Composable
private fun PodcastArt(url: String, size: Int) {
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(8.dp)),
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
                painter = painterResource(R.drawable.mic),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
