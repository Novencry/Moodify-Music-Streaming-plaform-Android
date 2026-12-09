/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.widget

import androidx.glance.appwidget.GlanceAppWidget

class ArtworkNowPlayingWidgetReceiver : PlaybackWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ArtworkNowPlayingWidget()
}
