/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.lyrics

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import com.moodify.player.constants.EnableLyricsOvhKey
import com.moodify.player.utils.dataStore
import com.moodify.player.utils.get
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * lyrics.ovh (https://lyrics.ovh): `GET /v1/{artist}/{title}` ->
 * `{"lyrics": "..."}`. Plain, unsynced text only and only a fallback:
 * [LyricsHelper] orders it last, so a synced hit from any other
 * provider always wins. No key required.
 */
object LyricsOvhLyricsProvider : LyricsProvider {
    override val name: String = "Lyrics.ovh"

    override fun isEnabled(context: Context): Boolean = context.dataStore[EnableLyricsOvhKey] ?: true

    override suspend fun getLyrics(
        id: String,
        title: String,
        artist: String,
        album: String?,
        duration: Int,
    ): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (artist.isBlank() || title.isBlank()) {
                    throw NoSuchElementException("Lyrics.ovh needs artist and title")
                }
                val url =
                    URL(
                        "https://api.lyrics.ovh/v1/${encodeSegment(artist)}/${encodeSegment(title)}",
                    )
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12_000
                    readTimeout = 12_000
                    setRequestProperty("User-Agent", "Moodify/1.0 (Android)")
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    if (connection.responseCode !in 200..299) {
                        throw NoSuchElementException("Lyrics.ovh HTTP ${connection.responseCode}")
                    }
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    val lyrics = JSONObject(body).optString("lyrics").trim()
                    if (lyrics.isEmpty()) throw IOException("Lyrics.ovh returned no lyrics")
                    lyrics
                } finally {
                    connection.disconnect()
                }
            }
        }

    // URLEncoder is form encoding ('+' for space); path segments want %20.
    private fun encodeSegment(segment: String): String =
        URLEncoder.encode(segment.trim(), "UTF-8").replace("+", "%20")
}
