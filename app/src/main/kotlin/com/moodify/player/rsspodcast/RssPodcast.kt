/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.rsspodcast

import android.content.Context
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import com.moodify.player.constants.PodcastAutoDownloadKey
import com.moodify.player.constants.PodcastPositionsKey
import com.moodify.player.constants.RssPodcastsKey
import com.moodify.player.utils.dataStore

/**
 * RSS podcast subscriptions — the Android counterpart of the desktop
 * Podcasts feature (feed subscriptions, episode lists, auto-downloads,
 * per-episode resume positions). Audio is the feed enclosure URL,
 * streamed directly (http URIs bypass the YouTube resolver in
 * MusicService) or downloaded to app files for offline playback.
 * Subscription metadata and resume positions live in DataStore as
 * JSON; episode lists are fetched from the feed on demand.
 */
data class RssSubscription(
    val url: String,
    val title: String,
    val artworkUrl: String,
)

data class RssEpisode(
    val title: String,
    val streamUrl: String,
    val durationSec: Int,
    val published: String,
    val description: String,
    val artworkUrl: String,
) {
    /** Stable key for resume positions / download file naming. */
    val key: String get() = "rss:" + sha256Hex(streamUrl).take(32)
}

data class RssFeed(
    val title: String,
    val artworkUrl: String,
    val description: String,
    val episodes: List<RssEpisode>,
)

fun sha256Hex(value: String): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

object RssParser {
    fun parse(xml: String, feedUrl: String): RssFeed {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(StringReader(xml))

        var feedTitle = ""
        var feedImage = ""
        var feedDescription = ""
        val episodes = mutableListOf<RssEpisode>()

        var curTitle = ""
        var curEnclosure = ""
        var curDate = ""
        var curDesc = ""
        var curDuration = ""
        var curImage = ""
        var inItem = false
        var tag = ""

        fun flush() {
            if (inItem && curEnclosure.isNotEmpty()) {
                episodes += RssEpisode(
                    title = curTitle.ifEmpty { "Untitled episode" },
                    streamUrl = curEnclosure,
                    durationSec = parseDuration(curDuration),
                    published = curDate,
                    description = curDesc,
                    artworkUrl = curImage,
                )
            }
            curTitle = ""; curEnclosure = ""; curDate = ""; curDesc = ""; curDuration = ""; curImage = ""
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    tag = parser.name.lowercase()
                    when (tag) {
                        "item" -> {
                            inItem = true
                        }
                        "enclosure" -> {
                            if (inItem) {
                                curEnclosure = parser.getAttributeValue(null, "url") ?: ""
                            }
                        }
                        "image" -> {
                            // iTunes <itunes:image href="..."/> at feed or episode level.
                            val href = parser.getAttributeValue(null, "href")
                            if (!href.isNullOrEmpty()) {
                                if (inItem) curImage = href else if (feedImage.isEmpty()) feedImage = href
                            }
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        when (tag) {
                            "title" -> if (inItem) curTitle = text else feedTitle = text
                            "url" -> if (!inItem && feedImage.isEmpty()) feedImage = text
                            "pubdate" -> if (inItem) curDate = text
                            "description" -> if (inItem) {
                                curDesc = text
                            } else if (feedDescription.isEmpty()) {
                                feedDescription = text
                            }
                            "duration" -> if (inItem) curDuration = text
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("item", ignoreCase = true)) {
                        flush()
                        inItem = false
                    }
                }
            }
            event = parser.next()
        }
        val fixedEpisodes =
            episodes.map { ep -> if (ep.artworkUrl.isEmpty()) ep.copy(artworkUrl = feedImage) else ep }
        return RssFeed(
            title = feedTitle.ifBlank { feedUrl },
            artworkUrl = feedImage,
            description = feedDescription,
            episodes = fixedEpisodes,
        )
    }

    private fun parseDuration(raw: String): Int {
        val t = raw.trim()
        if (t.isEmpty()) return 0
        val parts = t.split(":").mapNotNull { it.trim().toDoubleOrNull()?.toInt() }
        if (parts.isEmpty()) return t.toIntOrNull() ?: 0
        return parts.reduce { acc, v -> acc * 60 + v }
    }
}

@Singleton
class RssPodcastRepository
@Inject
constructor(
    @ApplicationContext private val context: Context,
) {
    private val http =
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(15, TimeUnit.SECONDS)
                    readTimeout(60, TimeUnit.SECONDS)
                    writeTimeout(60, TimeUnit.SECONDS)
                    retryOnConnectionFailure(true)
                }
            }
        }

    fun downloadsDir(): File =
        File(context.filesDir, "podcasts").apply { mkdirs() }

    suspend fun fetchFeed(url: String): RssFeed =
        withContext(Dispatchers.IO) {
            val response: HttpResponse =
                http.get(url) { header("User-Agent", "MoodifyAndroid/3.4.8") }
            if (response.status.value !in 200..299) {
                error("HTTP ${response.status.value} for $url")
            }
            val xml = response.bodyAsText()
            RssParser.parse(xml, url)
        }

    // -- Subscriptions (DataStore JSON) -----------------------------------

    fun observeSubscriptions(): Flow<List<RssSubscription>> =
        context.dataStore.data.map { prefs ->
            parseSubscriptions(prefs[RssPodcastsKey] ?: "[]")
        }

    suspend fun subscriptions(): List<RssSubscription> =
        parseSubscriptions(context.dataStore.data.first()[RssPodcastsKey] ?: "[]")

    suspend fun addSubscription(url: String): RssSubscription {
        val trimmed = url.trim()
        val feed = fetchFeed(trimmed)
        val sub = RssSubscription(trimmed, feed.title, feed.artworkUrl)
        val current = subscriptions().filter { it.url != trimmed }
        saveSubscriptions(current + sub)
        return sub
    }

    suspend fun removeSubscription(subscription: RssSubscription) {
        saveSubscriptions(subscriptions().filter { it.url != subscription.url })
    }

    private suspend fun saveSubscriptions(subs: List<RssSubscription>) {
        val arr =
            JSONArray().apply {
                subs.forEach { sub ->
                    put(
                        JSONObject()
                            .put("url", sub.url)
                            .put("title", sub.title)
                            .put("artworkUrl", sub.artworkUrl),
                    )
                }
            }
        context.dataStore.edit { it[RssPodcastsKey] = arr.toString() }
    }

    private fun parseSubscriptions(json: String): List<RssSubscription> =
        runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                RssSubscription(
                    url = o.optString("url"),
                    title = o.optString("title"),
                    artworkUrl = o.optString("artworkUrl"),
                )
            }.filter { it.url.isNotBlank() }
        }.getOrDefault(emptyList())

    // -- Resume positions ---------------------------------------------------

    suspend fun getPosition(episodeKey: String): Long {
        val raw = context.dataStore.data.first()[PodcastPositionsKey] ?: "{}"
        return runCatching { JSONObject(raw).optLong(episodeKey, 0L) }.getOrDefault(0L)
    }

    suspend fun savePosition(episodeKey: String, positionMs: Long) {
        context.dataStore.edit { prefs ->
            val obj = runCatching { JSONObject(prefs[PodcastPositionsKey] ?: "{}") }
                .getOrDefault(JSONObject())
            if (positionMs > 5_000) {
                obj.put(episodeKey, positionMs)
            } else {
                obj.remove(episodeKey)
            }
            prefs[PodcastPositionsKey] = obj.toString()
        }
    }

    suspend fun autoDownloadEnabled(): Boolean =
        context.dataStore.data.first()[PodcastAutoDownloadKey] ?: false

    // -- Downloads ------------------------------------------------------------

    fun downloadedFile(episode: RssEpisode): File? {
        val dir = downloadsDir()
        return dir.listFiles()?.firstOrNull { it.name.startsWith(episode.key) }
    }

    suspend fun downloadEpisode(episode: RssEpisode): File =
        withContext(Dispatchers.IO) {
            downloadedFile(episode)?.let { return@withContext it }
            val ext =
                episode.streamUrl.substringAfterLast('.', "mp3")
                    .takeWhile { it.isLetterOrDigit() }
                    .ifEmpty { "mp3" }
            val dest = File(downloadsDir(), "${episode.key}.$ext")
            val tmp = File(downloadsDir(), "${episode.key}.part")
            val conn = (URL(episode.streamUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 120_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MoodifyAndroid/3.4.8")
            }
            try {
                if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            } finally {
                conn.disconnect()
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            dest
        }

    fun deleteDownload(episode: RssEpisode) {
        downloadedFile(episode)?.delete()
    }
}
