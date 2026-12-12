/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.catalog

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC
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
 * Provider-chain resolution for desktop-catalog tracks, mirroring
 * DeezerPlaybackResolver's contract:
 *  1. Jamendo tracks carry a full-length direct http stream — play it
 *     as-is (http URIs bypass the YouTube resolver in MusicService).
 *  2. Otherwise find the best YouTube Music match by
 *     title/artist/duration (SpotifyMapper scoring is generic).
 *  3. Fall back to the catalog's preview stream (iTunes 30 s).
 */
object CatalogPlaybackResolver {
    private const val MIN_MATCH_THRESHOLD = 0.35
    private const val CACHE_MAX_SIZE = 512

    private val mutex = Mutex()
    private val cache =
        object : LinkedHashMap<String, MediaMetadata>(CACHE_MAX_SIZE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaMetadata>?): Boolean =
                size > CACHE_MAX_SIZE
        }

    suspend fun resolveToMetadata(track: CatalogTrack): MediaMetadata? =
        withContext(Dispatchers.IO) {
            mutex.withLock { cache[track.cacheKey] }?.let { return@withContext it }

            val query =
                listOf(track.artist, track.title)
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
                    thumbnailUrl = track.artworkUrl.ifBlank { best.thumbnail },
                    duration = if (track.durationSec > 0) track.durationSec else best.duration ?: -1,
                    explicit = track.explicit || best.explicit,
                    album =
                        MediaMetadata.Album(
                            id = "${track.source.name.lowercase()}:${track.albumId ?: track.id}",
                            title = track.album,
                        ).takeIf { track.album.isNotBlank() } ?: best.toMediaMetadata().album,
                )

            mutex.withLock { cache[track.cacheKey] = metadata }
            metadata
        }

    suspend fun resolveToMediaItem(track: CatalogTrack): MediaItem? {
        // Jamendo audio is the full track, not a preview: play directly.
        // Live radio stations likewise play their stream as-is — a
        // YouTube search for a station name would be wrong.
        if (
            (track.source == CatalogSource.JAMENDO ||
                track.source == CatalogSource.RADIOBROWSER) &&
            track.streamUrl.isNotBlank()
        ) {
            return directMediaItem(track)
        }
        resolveToMetadata(track)?.let { return it.toMediaItem() }
        return if (track.streamUrl.isNotBlank()) directMediaItem(track) else null
    }

    /** Direct http(s) stream from the catalog (Jamendo full / iTunes preview). */
    fun directMediaItem(track: CatalogTrack): MediaItem? {
        if (track.streamUrl.isBlank()) return null
        val metadata =
            MediaMetadata(
                id = "${track.source.name.lowercase()}:${track.id}",
                title = track.title,
                artists = listOf(MediaMetadata.Artist(id = null, name = track.artist)),
                duration = track.durationSec,
                thumbnailUrl = track.artworkUrl,
                album =
                    MediaMetadata.Album(
                        id = "${track.source.name.lowercase()}:${track.albumId ?: track.id}",
                        title = track.album,
                    ),
                explicit = track.explicit,
            )
        return MediaItem
            .Builder()
            .setMediaId(metadata.id)
            .setUri(track.streamUrl)
            .setTag(metadata)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata
                    .Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setArtworkUri(track.artworkUrl.toUri())
                    .setIsPlayable(true)
                    .setMediaType(MEDIA_TYPE_MUSIC)
                    .setExtras(Bundle().apply { putBoolean(ExtraIsPodcast, false) })
                    .build(),
            ).build()
    }

    suspend fun resolveTracks(tracks: List<CatalogTrack>): List<MediaItem> =
        tracks.mapNotNull { resolveToMediaItem(it) }
}
