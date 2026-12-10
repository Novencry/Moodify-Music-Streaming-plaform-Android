/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.moodify

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.moodify.player.R
import com.moodify.player.constants.DjTtsEnabledKey
import com.moodify.player.dj.DjNarrator
import com.moodify.player.dj.DjViewModel
import com.moodify.player.playback.PlayerConnection
import com.moodify.player.playback.queues.ListQueue
import com.moodify.player.utils.rememberPreference

/**
 * Moodify actions row on Home: DJ session (themed set + spoken/AI
 * intro, press again for the next set), Deezer catalog, desktop
 * catalogs, RSS podcasts, and prompt-to-playlist.
 */
@Composable
fun MoodifyHomeActions(
    navController: NavController,
    playerConnection: PlayerConnection,
    modifier: Modifier = Modifier,
    viewModel: DjViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    var showPrompt by remember { mutableStateOf(false) }
    val djLoading by viewModel.loading.collectAsStateWithLifecycle()
    val (djTtsEnabled) = rememberPreference(DjTtsEnabledKey, defaultValue = true)

    LaunchedEffect(viewModel, playerConnection, djTtsEnabled) {
        viewModel.events.collect { set ->
            if (set.items.isNotEmpty()) {
                playerConnection.playQueue(
                    ListQueue(
                        title = "DJ · ${set.theme.label}",
                        items = set.items,
                    ),
                )
                Toast.makeText(context, set.intro, Toast.LENGTH_LONG).show()
                if (djTtsEnabled) {
                    DjNarrator.speak(context, set.intro)
                }
            }
        }
    }

    // Two rows: five weighted buttons in one row starve each label
    // (text wraps per-character at phone widths/font scales).
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalButton(
            onClick = viewModel::onDjPressed,
            enabled = !djLoading,
            modifier = Modifier.weight(1.2f),
        ) {
            if (djLoading) {
                CircularProgressIndicator(Modifier.size(18.dp))
            } else {
                Icon(
                    painter = painterResource(R.drawable.music_note),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.dj_session), color = MaterialTheme.colorScheme.onSurface)
        }
        FilledTonalButton(
            onClick = { navController.navigate("deezer") },
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                painter = painterResource(R.drawable.album),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.deezer_title), color = MaterialTheme.colorScheme.onSurface)
        }
        FilledTonalButton(
            onClick = { navController.navigate("catalog") },
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                painter = painterResource(R.drawable.album),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.catalog_title), color = MaterialTheme.colorScheme.onSurface)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalButton(
            onClick = { navController.navigate("rss_podcasts") },
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                painter = painterResource(R.drawable.mic),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.rss_podcasts_title), color = MaterialTheme.colorScheme.onSurface)
        }
        FilledTonalButton(
            onClick = { showPrompt = true },
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                painter = painterResource(R.drawable.music_note),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.prompt_playlist_title), color = MaterialTheme.colorScheme.onSurface)
        }
    }
    }

    if (showPrompt) {
        PromptPlaylistDialog(onDismiss = { showPrompt = false })
    }
}
