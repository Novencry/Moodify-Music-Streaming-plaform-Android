/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.catalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Desktop-catalog parity for Android (the PC app's Jamendo/iTunes/
 * MusicBrainz paths): one track shape every catalog maps into.
 * [streamUrl] is a directly playable http(s) URL when the catalog
 * offers one (Jamendo full track, iTunes 30 s preview) and blank for
 * metadata-only sources (MusicBrainz), which resolve to YouTube.
 */
enum class CatalogSource(val label: String) {
    JAMENDO("Jamendo"),
    ITUNES("iTunes"),
    MUSICBRAINZ("MusicBrainz"),
    RADIOBROWSER("Live Radio"),
}

data class CatalogTrack(
    val id: String,
    val source: CatalogSource,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String? = null,
    val artworkUrl: String = "",
    val durationSec: Int = 0,
    val streamUrl: String = "",
    val explicit: Boolean = false,
) {
    /** Stable cache/identity key, unique across catalogs. */
    val cacheKey: String get() = "${source.name.lowercase()}:$id"
}

/**
 * Pure JSON -> [CatalogTrack] parsers for the three catalogs
 * (kotlinx.serialization element tree, no Android dependencies —
 * unit-testable on the JVM like the desktop's pure parser cores).
 * Malformed entries are skipped, never guessed.
 */
object CatalogParsers {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonObject?.str(key: String): String =
        this?.get(key)?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

    private fun JsonObject?.int(key: String): Int =
        this?.get(key)?.jsonPrimitive?.intOrNull ?: 0

    private fun JsonObject?.long(key: String): Long =
        this?.get(key)?.jsonPrimitive?.longOrNull ?: 0L

    /** Jamendo v3.0 tracks payload: `{results:[{id,name,artist_name,album_name,album_id,duration,audio,image}]}`. */
    fun parseJamendo(body: String): List<CatalogTrack> =
        runCatching {
            val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray
            results.orEmpty().mapNotNull { element ->
                val obj = element.jsonObject
                val id = obj.str("id")
                val title = obj.str("name")
                val audio = obj.str("audio")
                if (id.isBlank() || title.isBlank() || audio.isBlank()) {
                    null
                } else {
                    CatalogTrack(
                        id = id,
                        source = CatalogSource.JAMENDO,
                        title = title,
                        artist = obj.str("artist_name"),
                        album = obj.str("album_name"),
                        albumId = obj.str("album_id").ifBlank { null },
                        artworkUrl = obj.str("image").replace("width=300", "width=600"),
                        durationSec = obj.int("duration"),
                        streamUrl = audio,
                    )
                }
            }
        }.getOrDefault(emptyList())

    /** iTunes Search API payload: `{resultCount, results:[{trackId,trackName,artistName,collectionName,collectionId,artworkUrl100,trackTimeMillis,previewUrl,trackExplicitness}]}`. */
    fun parseITunes(body: String): List<CatalogTrack> =
        runCatching {
            val results = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray
            results.orEmpty().mapNotNull { element ->
                val obj = element.jsonObject
                val id = obj.long("trackId")
                val title = obj.str("trackName")
                if (id == 0L || title.isBlank()) {
                    null
                } else {
                    val durationMs = obj["trackTimeMillis"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    CatalogTrack(
                        id = id.toString(),
                        source = CatalogSource.ITUNES,
                        title = title,
                        artist = obj.str("artistName"),
                        album = obj.str("collectionName"),
                        albumId = obj.long("collectionId").takeIf { it != 0L }?.toString(),
                        artworkUrl = obj.str("artworkUrl100").replace("100x100bb", "600x600bb"),
                        durationSec = (durationMs / 1000).toInt(),
                        streamUrl = obj.str("previewUrl"),
                        explicit = obj.str("trackExplicitness").equals("explicit", true),
                    )
                }
            }
        }.getOrDefault(emptyList())

    /**
     * MusicBrainz recording search: `{recordings:[{id,title,length,releases:[{id,title}],artist-credit:[{name}]}]}`.
     * Metadata-only (no stream); duration `length` is milliseconds.
     */
    /**
     * Radio Browser stations payload: a bare array of
     * `{stationuuid,name,url_resolved,url,country,tags,favicon}`.
     * Live streams: duration 0, [streamUrl] plays directly (the
     * resolver treats this source like Jamendo, never a YT search).
     */
    fun parseRadioBrowser(body: String): List<CatalogTrack> =
        runCatching {
            val stations = json.parseToJsonElement(body).jsonArray
            stations.mapNotNull { element ->
                val obj = element.jsonObject
                val id = obj.str("stationuuid")
                val title = obj.str("name")
                val stream =
                    obj.str("url_resolved").ifBlank { obj.str("url") }
                if (id.isBlank() || title.isBlank() || !stream.startsWith("http")) {
                    null
                } else {
                    val tags = obj.str("tags")
                    CatalogTrack(
                        id = id,
                        source = CatalogSource.RADIOBROWSER,
                        title = title,
                        artist =
                            obj.str("country").ifBlank {
                                tags.substringBefore(",").trim()
                            },
                        album = tags,
                        artworkUrl = obj.str("favicon"),
                        durationSec = 0,
                        streamUrl = stream,
                    )
                }
            }
        }.getOrDefault(emptyList())

    fun parseMusicBrainz(body: String): List<CatalogTrack> =
        runCatching {
            val recordings = json.parseToJsonElement(body).jsonObject["recordings"]?.jsonArray
            recordings.orEmpty().mapNotNull { element ->
                val obj = element.jsonObject
                val id = obj.str("id")
                val title = obj.str("title")
                if (id.isBlank() || title.isBlank()) {
                    null
                } else {
                    val artist =
                        obj["artist-credit"]?.jsonArray?.firstOrNull()?.jsonObject?.str("name").orEmpty()
                    val release =
                        obj["releases"]?.jsonArray?.firstOrNull()?.jsonObject
                    val lengthMs = obj["length"]?.jsonPrimitive?.longOrNull ?: 0L
                    CatalogTrack(
                        id = id,
                        source = CatalogSource.MUSICBRAINZ,
                        title = title,
                        artist = artist,
                        album = release.str("title"),
                        albumId = release.str("id").ifBlank { null },
                        durationSec = (lengthMs / 1000).toInt(),
                    )
                }
            }
        }.getOrDefault(emptyList())
}
