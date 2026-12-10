/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.catalog

import java.util.concurrent.atomic.AtomicLong

/**
 * PC-method generation guard (ported from the desktop's
 * generation-tagged async pattern in `YtDlp`/`PlayerController`):
 * every new search bumps the generation, and a result is only
 * applied while its generation is still current — stale responses
 * from superseded queries are dropped on arrival instead of
 * overwriting fresher ones. Pure and thread-safe.
 */
class GenerationGuard {
    private val generation = AtomicLong(0)

    /** Starts a new generation and returns its token. */
    fun next(): Long = generation.incrementAndGet()

    /** Invalidates every outstanding token (e.g. query cleared). */
    fun invalidate() {
        generation.incrementAndGet()
    }

    fun isCurrent(token: Long): Boolean = generation.get() == token

    fun current(): Long = generation.get()
}
