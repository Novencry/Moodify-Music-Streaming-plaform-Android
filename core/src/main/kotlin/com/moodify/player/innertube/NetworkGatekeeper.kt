/*
 * Moodify Android (2026) - based on ArchiveTune
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.innertube

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

object NetworkGatekeeper : Interceptor {
    private val connectionBlocked = AtomicBoolean(true)

    val isConnectionBlocked: Boolean
        get() = connectionBlocked.get()

    fun setConnectionBlocked(blocked: Boolean) {
        connectionBlocked.set(blocked)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        if (connectionBlocked.get()) {
            throw IOException(
                "Connection blocked by Moodify Remote. This app could not be verified as an " +
                    "official Moodify build. Install an official build from " +
                    "https://github.com/Novencry/Moodify-Music-Streaming-plaform-Android or https://t.me/MoodifyGC.",
            )
        }
        return chain.proceed(chain.request())
    }
}

object NetworkGatekeeperControl {
    fun allowConnections() {
        NetworkGatekeeper.setConnectionBlocked(false)
    }
}
