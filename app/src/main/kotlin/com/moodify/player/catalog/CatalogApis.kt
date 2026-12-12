/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.catalog

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import java.util.concurrent.TimeUnit
import com.moodify.player.BuildConfig

/**
 * Desktop catalog clients ported from the PC app's services
 * (JamendoClient / MetadataClient iTunes search / MusicBrainzClient):
 * same endpoints and parameters, Ktor/OkHttp transport like DeezerApi.
 * Playback resolution lives in [CatalogPlaybackResolver].
 */
object CatalogApis {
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

    /** Jamendo needs a client id (free registration); blank = unconfigured, mirroring the desktop's isConfigured() gate. */
    val jamendoClientId: String get() = BuildConfig.JAMENDO_CLIENT_ID.trim()

    val isJamendoConfigured: Boolean get() = jamendoClientId.isNotEmpty()

    suspend fun searchJamendo(query: String, limit: Int = 30): List<CatalogTrack> {
        check(isJamendoConfigured) { "Jamendo client ID not configured" }
        val body =
            client
                .get("https://api.jamendo.com/v3.0/tracks/") {
                    header("User-Agent", "Moodify/1.0 (Android)")
                    parameter("client_id", jamendoClientId)
                    parameter("format", "json")
                    parameter("search", query)
                    parameter("limit", limit.coerceIn(1, 50))
                    parameter("include", "musicinfo")
                }.bodyAsText()
        return CatalogParsers.parseJamendo(body)
    }

    /** Keyless iTunes Search API (album-artwork metadata + 30 s previews). */
    suspend fun searchITunes(query: String, limit: Int = 30): List<CatalogTrack> {
        val body =
            client
                .get("https://itunes.apple.com/search") {
                    header("User-Agent", "Moodify/1.0 (Android)")
                    parameter("term", query)
                    parameter("media", "music")
                    parameter("entity", "song")
                    parameter("limit", limit.coerceIn(1, 50))
                }.bodyAsText()
        return CatalogParsers.parseITunes(body)
    }

    /** Keyless MusicBrainz recording search (proper UA required by the API etiquette). */
    suspend fun searchMusicBrainz(query: String, limit: Int = 30): List<CatalogTrack> {
        val body =
            client
                .get("https://musicbrainz.org/ws/2/recording/") {
                    header("User-Agent", "Moodify/3.4.9 (Android; https://github.com/Novencry/Moodify-Music-Streaming-plaform-Android)")
                    header("Accept", "application/json")
                    parameter("query", query)
                    parameter("fmt", "json")
                    parameter("limit", limit.coerceIn(1, 50))
                }.bodyAsText()
        return CatalogParsers.parseMusicBrainz(body)
    }

    /** Keyless Radio Browser station search (direct live stream URLs). */
    suspend fun searchRadioBrowser(query: String, limit: Int = 30): List<CatalogTrack> {
        val body =
            client
                .get("https://api.radio-browser.info/json/stations/search") {
                    // radio-browser.info asks clients to identify by name.
                    header("User-Agent", "Moodify/1.0 (Android)")
                    parameter("name", query)
                    parameter("limit", limit.coerceIn(1, 50))
                    parameter("order", "votes")
                    parameter("reverse", "true")
                    parameter("hidebroken", "true")
                }.bodyAsText()
        return CatalogParsers.parseRadioBrowser(body)
    }

    suspend fun search(source: CatalogSource, query: String, limit: Int = 30): List<CatalogTrack> =
        when (source) {
            CatalogSource.JAMENDO -> searchJamendo(query, limit)
            CatalogSource.ITUNES -> searchITunes(query, limit)
            CatalogSource.MUSICBRAINZ -> searchMusicBrainz(query, limit)
            CatalogSource.RADIOBROWSER -> searchRadioBrowser(query, limit)
        }
}
