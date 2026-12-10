/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.moodify

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import com.moodify.player.R
import com.moodify.player.constants.DjActiveSinceKey
import com.moodify.player.constants.DjActiveThemeKey
import com.moodify.player.constants.DjLastThemeKey
import com.moodify.player.constants.DjSkippedThemesKey
import com.moodify.player.constants.DjTtsEnabledKey
import com.moodify.player.constants.PodcastAutoDownloadKey
import com.moodify.player.utils.dataStore
import com.moodify.player.utils.rememberPreference

/** Moodify-specific settings: DJ narration, podcast auto-downloads,
 *  and pointers to the Deezer/RSS catalogs and AI integration. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoodifySettingsScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (djTts, onDjTtsChange) = rememberPreference(DjTtsEnabledKey, defaultValue = true)
    val (autoDownload, onAutoDownloadChange) =
        rememberPreference(PodcastAutoDownloadKey, defaultValue = false)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.moodify_settings)) },
                navigationIcon = {
                    IconButton(onClick = navController::navigateUp) {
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            SectionLabel(stringResource(R.string.dj_session))
            SwitchRow(
                title = stringResource(R.string.moodify_dj_tts),
                subtitle = stringResource(R.string.moodify_dj_tts_desc),
                checked = djTts,
                onCheckedChange = onDjTtsChange,
            )
            Text(
                stringResource(R.string.moodify_ai_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 10.dp),
            )
            Button(
                onClick = { navController.navigate("settings/ai_integration") },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.ai_integration))
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    scope.launch {
                        context.dataStore.edit { prefs ->
                            prefs.remove(DjSkippedThemesKey)
                            prefs.remove(DjLastThemeKey)
                            prefs.remove(DjActiveThemeKey)
                            prefs.remove(DjActiveSinceKey)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.moodify_clear_dj_history))
            }

            Spacer(Modifier.height(20.dp))
            SectionLabel(stringResource(R.string.rss_podcasts_title))
            SwitchRow(
                title = stringResource(R.string.moodify_podcast_auto_download),
                subtitle = stringResource(R.string.moodify_podcast_auto_download_desc),
                checked = autoDownload,
                onCheckedChange = onAutoDownloadChange,
            )
            Button(
                onClick = { navController.navigate("deezer") },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.deezer_title))
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { navController.navigate("catalog") },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.catalog_title))
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { navController.navigate("rss_podcasts") },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.rss_podcasts_title))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(vertical = 10.dp),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
