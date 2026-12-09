/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "lyrics_sync_offset")
data class LyricsSyncOffsetEntity(
    @PrimaryKey val songId: String,
    val offsetMs: Int,
)
