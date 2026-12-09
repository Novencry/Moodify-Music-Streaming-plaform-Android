/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.deezer

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Deezer public catalog API (no key required) — the Android counterpart
 * of the desktop's DeezerAlbumClient/metadata paths. Track playback
 * resolves a full-length YouTube match in [DeezerPlaybackResolver]
 * (the same approach the base uses for Spotify tracks); the 30-second
 * Deezer preview is only a fallback.
 */
data class DeezerTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val artistId: Long,
    val albumId: Long,
    val albumTitle: String,
    val coverUrl: String,
    val durationSec: Int,
    val previewUrl: String,
    val explicit: Boolean,
)

data class DeezerAlbum(
    val id: Long,
    val title: String,
    val artist: String,
    val artistId: Long,
    val coverUrl: String,
    val trackCount: Int,
    val releaseDate: String,
)

data class DeezerArtist(
    val id: Long,
    val name: String,
    val pictureUrl: String,
    val fans: Long,
)

object DeezerApi {
    private const val Base = "https://api.deezer.com"

    private val client =
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(15, TimeUnit.SECONDS)
                    readTimeout(30, TimeUnit.SECONDS)
                    writeTimeout(30, TimeUnit.SECONDS)
                    retryOnConnectionFailure(true)
                }
            }
        }

    private suspend fun getJson(path: String): JSONObject {
        val text = client.get("$Base$path").bodyAsText()
        return JSONObject(text)
    }

    private fun JSONObject.track(): DeezerTrack? {
        val id = optLong("id")
        if (id == 0L) return null
        val artist = optJSONObject("artist")
        val album = optJSONObject("album")
        return DeezerTrack(
            id = id,
            title = optString("title"),
            artist = artist?.optString("name").orEmpty(),
            artistId = artist?.optLong("id") ?: 0L,
            albumId = album?.optLong("id") ?: 0L,
            albumTitle = album?.optString("title").orEmpty(),
            coverUrl = album?.optString("cover_big")
                ?: album?.optString("cover_medium").orEmpty(),
            durationSec = optInt("duration"),
            previewUrl = optString("preview"),
            explicit = optBoolean("explicit_lyrics", false),
        )
    }

    private fun JSONObject.album(): DeezerAlbum? {
        val id = optLong("id")
        if (id == 0L) return null
        val artist = optJSONObject("artist")
        return DeezerAlbum(
            id = id,
            title = optString("title"),
            artist = artist?.optString("name").orEmpty(),
            artistId = artist?.optLong("id") ?: 0L,
            coverUrl = optString("cover_big").ifEmpty { optString("cover_medium") },
            trackCount = optInt("nb_tracks"),
            releaseDate = optString("release_date"),
        )
    }

    suspend fun searchTracks(query: String, limit: Int = 30): List<DeezerTrack> {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        val data = getJson("/search/track?q=$q&limit=$limit").optJSONArray("data") ?: return emptyList()
        return List(data.length()) { data.optJSONObject(it) }.mapNotNull { it?.track() }
    }

    suspend fun searchAlbums(query: String, limit: Int = 30): List<DeezerAlbum> {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        val data = getJson("/search/album?q=$q&limit=$limit").optJSONArray("data") ?: return emptyList()
        return List(data.length()) { data.optJSONObject(it) }.mapNotNull { it?.album() }
    }

    suspend fun searchArtists(query: String, limit: Int = 30): List<DeezerArtist> {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        val data = getJson("/search/artist?q=$q&limit=$limit").optJSONArray("data") ?: return emptyList()
        return List(data.length()) { data.optJSONObject(it) }.mapNotNull { obj ->
            val id = obj.optLong("id")
            if (id == 0L) {
                null
            } else {
                DeezerArtist(
                    id = id,
                    name = obj.optString("name"),
                    pictureUrl = obj.optString("picture_big").ifEmpty { obj.optString("picture_medium") },
                    fans = obj.optLong("nb_fan"),
                )
            }
        }
    }

    suspend fun chartTracks(limit: Int = 30): List<DeezerTrack> {
        val tracks = getJson("/chart/0/tracks?limit=$limit").optJSONObject("tracks")
        val data = tracks?.optJSONArray("data") ?: return emptyList()
        return List(data.length()) { data.optJSONObject(it) }.mapNotNull { it?.track() }
    }

    /** Returns album metadata plus its track list. */
    suspend fun albumWithTracks(albumId: Long): Pair<DeezerAlbum?, List<DeezerTrack>> {
        val root = getJson("/album/$albumId")
        val album = root.album()
        val data = root.optJSONObject("tracks")?.optJSONArray("data")
        val tracks = if (data == null) {
            emptyList()
        } else {
            List(data.length()) { data.optJSONObject(it) }.mapNotNull { it?.track() }
        }
        return album to tracks
    }

    suspend fun artistTopTracks(artistId: Long, limit: Int = 30): List<DeezerTrack> {
        val data = getJson("/artist/$artistId/top?limit=$limit").optJSONArray("data") ?: return emptyList()
        return List(data.length()) { data.optJSONObject(it) }.mapNotNull { it?.track() }
    }
}
