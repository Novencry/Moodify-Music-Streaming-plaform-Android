/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.moodify

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.moodify.player.LocalPlayerConnection
import com.moodify.player.R
import com.moodify.player.ai.AiIntegrationSettingsRepository
import com.moodify.player.ai.AiServiceConfig
import com.moodify.player.ai.AiTextService
import com.moodify.player.catalog.CatalogPlaybackResolver
import com.moodify.player.catalog.CatalogSource
import com.moodify.player.catalog.CatalogTrack
import com.moodify.player.extensions.toMediaItem
import com.moodify.player.innertube.YouTube
import com.moodify.player.innertube.models.SongItem
import com.moodify.player.models.toMediaMetadata
import com.moodify.player.playback.queues.ListQueue

/**
 * Prompt-to-playlist (desktop parity: the PC app's Home prompt).
 * Pure parsing core first (PC method): the AI is asked for plain
 * `Artist - Title` lines, and [PromptPlaylistParser] tolerates the
 * numbering/bullets/markdown models actually emit.
 */
object PromptPlaylistParser {
    private val numbering = Regex("""^\s*\d+\s*[.)]\s*""")
    private val bullet = Regex("""^\s*[-•*]\s*""")

    /** (artist, title) pairs, deduped case-insensitively, capped. */
    fun parsePicks(text: String, limit: Int = 20): List<Pair<String, String>> {
        if (text.isBlank()) return emptyList()
        val seen = HashSet<String>()
        val out = mutableListOf<Pair<String, String>>()
        for (rawLine in text.lineSequence()) {
            var line = rawLine.trim()
            line = line.replace(numbering, "").replace(bullet, "").trim()
            line = line.trim('"', '\'', '`', '*').trim()
            if (line.isBlank() || line.startsWith("#")) continue
            val sep = line.indexOf(" - ")
            val artist = if (sep > 0) line.substring(0, sep).trim() else ""
            val title = if (sep > 0) line.substring(sep + 3).trim() else line
            if (title.isBlank()) continue
            val key = "$artist|$title".lowercase()
            if (!seen.add(key)) continue
            out += artist to title
            if (out.size >= limit) break
        }
        return out
    }
}

object PromptPlaylistResolver {
    private const val SYSTEM_PROMPT =
        "You build music playlists. Reply with ONLY a numbered list of real songs, " +
            "one per line, formatted exactly as 'Artist - Title'. No markdown, no " +
            "explanations, no album names. Pick well-known recordings that match " +
            "the user's request. 12 songs."

    /**
     * Build a playable queue for [prompt]: AI picks (when a provider is
     * configured) resolved to YouTube Music streams through the same
     * provider chain as the catalogs; otherwise — and whenever the AI
     * path yields nothing playable — a direct YouTube search for the
     * prompt text (the local fallback, PC-style).
     */
    suspend fun buildItems(prompt: String, config: AiServiceConfig?): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val picks =
                if (config?.canCallApi == true) {
                    withTimeoutOrNull(30_000) {
                        runCatching {
                            AiTextService.complete(
                                config = config,
                                systemPrompt = SYSTEM_PROMPT,
                                userPrompt = "Playlist request: $prompt",
                                temperature = 0.7,
                                maxTokens = 800,
                            )
                        }.getOrNull()
                    }?.let(PromptPlaylistParser::parsePicks).orEmpty()
                } else {
                    emptyList()
                }

            if (picks.isNotEmpty()) {
                val items =
                    picks.mapNotNull { (artist, title) ->
                        val track =
                            CatalogTrack(
                                id = "$artist|$title".lowercase(),
                                source = CatalogSource.MUSICBRAINZ,
                                title = title,
                                artist = artist,
                                album = "",
                            )
                        CatalogPlaybackResolver.resolveToMetadata(track)?.toMediaItem()
                    }
                if (items.isNotEmpty()) return@withContext items
            }

            YouTube
                .search(query = prompt, filter = YouTube.SearchFilter.FILTER_SONG)
                .getOrNull()
                ?.items
                ?.filterIsInstance<SongItem>()
                ?.distinctBy { it.id }
                ?.take(12)
                ?.map { it.toMediaMetadata().toMediaItem() }
                .orEmpty()
        }
}

@Composable
fun PromptPlaylistDialog(onDismiss: () -> Unit) {
    val playerConnection = LocalPlayerConnection.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf("") }
    var generating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var aiConfig by remember { mutableStateOf<AiServiceConfig?>(null) }

    LaunchedEffect(Unit) {
        aiConfig =
            runCatching {
                AiIntegrationSettingsRepository(context).currentSettings().toServiceConfig()
            }.getOrNull()
    }

    fun generate() {
        val text = prompt.trim()
        if (text.isEmpty() || generating) return
        generating = true
        error = null
        scope.launch {
            runCatching { PromptPlaylistResolver.buildItems(text, aiConfig) }
                .onSuccess { items ->
                    if (items.isEmpty()) {
                        error = "no_results"
                    } else {
                        playerConnection?.playQueue(
                            ListQueue(title = text, items = items, startIndex = 0),
                        )
                        onDismiss()
                    }
                }.onFailure { error = it.message ?: "failed" }
            generating = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!generating) onDismiss() },
        title = { Text(stringResource(R.string.prompt_playlist_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.prompt_playlist_hint)) },
                    singleLine = false,
                    minLines = 2,
                )
                Spacer(Modifier.height(8.dp))
                if (generating) {
                    Text(stringResource(R.string.prompt_playlist_generating))
                }
                error?.let {
                    Text(
                        stringResource(R.string.prompt_playlist_empty),
                        color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { generate() }, enabled = !generating && prompt.isNotBlank()) {
                if (generating) {
                    CircularProgressIndicator()
                } else {
                    Text(stringResource(R.string.prompt_playlist_generate))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !generating) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}
