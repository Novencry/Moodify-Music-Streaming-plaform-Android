/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.updates

import android.content.Context
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import com.moodify.player.constants.WhatsNewPendingKey
import com.moodify.player.constants.WhatsNewVersionKey
import com.moodify.player.utils.Updater
import com.moodify.player.utils.dataStore
import javax.inject.Inject

class WhatsNewRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun registerVersion(version: String): Boolean {
        val registered = context.dataStore.edit { preferences ->
            val previousVersion = preferences[WhatsNewVersionKey]
            if (previousVersion == null || !Updater.isSameVersion(previousVersion, version)) {
                preferences[WhatsNewVersionKey] = version
                preferences[WhatsNewPendingKey] = true
            }
        }
        return registered[WhatsNewPendingKey] == true
    }

    suspend fun acknowledge(version: String) {
        context.dataStore.edit { preferences ->
            val registeredVersion = preferences[WhatsNewVersionKey]
            check(registeredVersion != null && Updater.isSameVersion(registeredVersion, version)) {
                "Cannot acknowledge a different installed version"
            }
            preferences[WhatsNewPendingKey] = false
        }
    }

    suspend fun getRelease(version: String) = Updater.getReleaseForVersion(version).getOrThrow()

    companion object {
        val LOCAL_PREFERENCE_KEYS = setOf(WhatsNewVersionKey.name, WhatsNewPendingKey.name)
    }
}
