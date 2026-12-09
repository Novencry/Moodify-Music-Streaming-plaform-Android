/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.deezer

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.moodify.player.extensions.ExtraIsPodcast
import com.moodify.player.extensions.toMediaItem
import com.moodify.player.innertube.YouTube
import com.moodify.player.innertube.models.SongItem
import com.moodify.player.models.MediaMetadata
import com.moodify.player.models.toMediaMetadata
import com.moodify.player.spotify.SpotifyMapper

/**
 * Resolves a Deezer track to a playable item, mirroring the base's
 * SpotifyPlaybackResolver: find the best YouTube Music match by
 * title/artist/duration similarity (SpotifyMapper scoring is generic),
 * then keep Deezer's artwork/album/explicit metadata. Falls back to
 * Deezer's 30-second preview stream when no confident match exists.
 */
object DeezerPlaybackResolver {
    private const val MIN_MATCH_THRESHOLD = 0.35
    private const val CACHE_MAX_SIZE = 512

    private val mutex = Mutex()
    private val cache =
        object : LinkedHashMap<Long, MediaMetadata>(CACHE_MAX_SIZE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, MediaMetadata>?): Boolean =
                size > CACHE_MAX_SIZE
        }

    suspend fun resolveToMetadata(track: DeezerTrack): MediaMetadata? =
        withContext(Dispatchers.IO) {
            mutex.withLock { cache[track.id] }?.let { return@withContext it }

            val query = listOf(track.artist, track.title)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            val searchResult =
                YouTube
                    .search(query = query, filter = YouTube.SearchFilter.FILTER_SONG)
                    .getOrNull()
                    ?: return@withContext null

            val candidates =
                searchResult.items
                    .filterIsInstance<SongItem>()
                    .distinctBy { it.id }
            if (candidates.isEmpty()) return@withContext null

            val precomputed =
                mutex.withLock {
                    SpotifyMapper.precompute(
                        title = track.title,
                        artist = track.artist,
                        durationMs = track.durationSec * 1000,
                    )
                }

            val (best, score) =
                mutex.withLock {
                    candidates
                        .map { candidate ->
                            candidate to
                                SpotifyMapper.matchScorePrecomputed(
                                    precomputed = precomputed,
                                    candidateTitle = candidate.title,
                                    candidateArtist = candidate.artists.joinToString(" ") { it.name },
                                    candidateDurationSec = candidate.duration,
                                )
                        }.maxByOrNull { it.second }
                } ?: return@withContext null
            if (score < MIN_MATCH_THRESHOLD) return@withContext null

            val metadata =
                best.toMediaMetadata().copy(
                    thumbnailUrl = track.coverUrl.ifBlank { best.thumbnail },
                    duration = if (track.durationSec > 0) track.durationSec else best.duration ?: -1,
                    explicit = track.explicit || best.explicit,
                    album =
                        MediaMetadata.Album(
                            id = "deezer:${track.albumId}",
                            title = track.albumTitle,
                        ).takeIf { track.albumTitle.isNotBlank() } ?: best.toMediaMetadata().album,
                )

            mutex.withLock { cache[track.id] = metadata }
            metadata
        }

    suspend fun resolveToMediaItem(track: DeezerTrack): MediaItem? {
        resolveToMetadata(track)?.let { return it.toMediaItem() }
        return previewMediaItem(track)
    }

    /** 30-second Deezer preview stream (http URIs bypass the YouTube
     *  resolver in MusicService, so this plays directly). */
    fun previewMediaItem(track: DeezerTrack): MediaItem? {
        if (track.previewUrl.isBlank()) return null
        val metadata =
            MediaMetadata(
                id = "deezer-preview:${track.id}",
                title = track.title,
                artists = listOf(MediaMetadata.Artist(id = null, name = track.artist)),
                duration = track.durationSec,
                thumbnailUrl = track.coverUrl,
                album =
                    MediaMetadata.Album(
                        id = "deezer:${track.albumId}",
                        title = track.albumTitle,
                    ),
                explicit = track.explicit,
            )
        return MediaItem
            .Builder()
            .setMediaId(metadata.id)
            .setUri(track.previewUrl)
            .setTag(metadata)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata
                    .Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.albumTitle)
                    .setArtworkUri(track.coverUrl.toUri())
                    .setIsPlayable(true)
                    .setMediaType(MEDIA_TYPE_MUSIC)
                    .setExtras(Bundle().apply { putBoolean(ExtraIsPodcast, false) })
                    .build(),
            ).build()
    }

    suspend fun resolveTracks(tracks: List<DeezerTrack>): List<MediaItem> =
        tracks.mapNotNull { resolveToMediaItem(it) }
}
