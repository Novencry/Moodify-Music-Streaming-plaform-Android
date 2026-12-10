/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.playback.stream

/**
 * PC-method cache-tier quality policy, ported from the desktop's
 * `YtDlp::qualityTier` / `adaptiveTierForBandwidth` / `pickCachedAudio`
 * (pure, unit-tested there; same thresholds here):
 *
 *  - quality tiers 1 (Low) .. 4 (Very High); index 0 = Automatic,
 *    which follows measured bandwidth;
 *  - a cached/resolved copy is reused only when its tier is at
 *    least the current setting's tier (raising quality re-resolves
 *    instead of silently serving the old low tier forever);
 *  - the bandwidth estimator is an EMA (PC: current*0.65 + sample*0.35,
 *    first sample taken as-is).
 *
 * Android keeps these semantics for stream-format selection: the
 * target bitrates below are the ones `YTPlayerUtils` already used
 * (70/160/320 kbps), expressed through tiers so raising the quality
 * setting has one obvious place to take effect.
 */
object CacheTierPolicy {
    const val TIER_LOW = 1
    const val TIER_NORMAL = 2
    const val TIER_HIGH = 3
    const val TIER_VERY_HIGH = 4

    /** Settings quality index -> tier. 0 = Automatic (see overload). */
    fun tierForQualityIndex(index: Int): Int =
        when (index) {
            1 -> TIER_LOW
            2 -> TIER_NORMAL
            3 -> TIER_HIGH
            4 -> TIER_VERY_HIGH
            else -> if (index == 0) adaptiveTierForBandwidth(0.0) else TIER_VERY_HIGH
        }

    /** Settings quality index with a measured bandwidth for Automatic. */
    fun tierForQualityIndex(index: Int, measuredBytesPerSec: Double): Int =
        if (index == 0) adaptiveTierForBandwidth(measuredBytesPerSec) else tierForQualityIndex(index)

    /**
     * Adaptive tier from measured download bandwidth (bytes/sec).
     * Unmeasured (0) starts at High — a sane first stream. Thresholds
     * match the desktop exactly.
     */
    fun adaptiveTierForBandwidth(bytesPerSec: Double): Int =
        when {
            bytesPerSec <= 0 -> TIER_HIGH
            bytesPerSec < 700 * 1024 -> TIER_LOW
            bytesPerSec < 2.5 * 1024 * 1024 -> TIER_NORMAL
            bytesPerSec < 6.0 * 1024 * 1024 -> TIER_HIGH
            else -> TIER_VERY_HIGH
        }

    /** Target bitrate (bps) each tier aims at when picking a format. */
    fun targetBitrateBps(tier: Int): Int =
        when (tier.coerceIn(TIER_LOW, TIER_VERY_HIGH)) {
            TIER_LOW -> 70_000
            TIER_NORMAL -> 128_000
            TIER_HIGH -> 160_000
            else -> 320_000
        }

    /** A cached copy serves the request only at or above its tier. */
    fun isCachedTierSufficient(cachedTier: Int, requestedTier: Int): Boolean =
        cachedTier >= requestedTier

    /** Best reusable tier among [cachedTiers], or null when none qualifies. */
    fun pickBestCachedTier(cachedTiers: List<Int>, minTier: Int): Int? =
        cachedTiers.filter { isCachedTierSufficient(it, minTier) }.maxOrNull()

    /** Cache-file tag carrying the tier (PC: "<id>.q<tier>.<ext>"). */
    fun audioFileTag(tier: Int): String = "q${tier.coerceIn(TIER_LOW, TIER_VERY_HIGH)}"
}

/**
 * Exponential-moving-average bandwidth estimator (PC `noteDownloadSpeed`):
 * first positive sample is taken as-is, later samples blend 65/35 so a
 * single fast/slow probe cannot whipsaw the Automatic tier.
 */
class BandwidthEstimator {
    private var estimateBps: Double = 0.0

    @Synchronized
    fun addSample(bytesPerSec: Double) {
        if (bytesPerSec <= 0) return
        estimateBps = if (estimateBps <= 0) bytesPerSec else estimateBps * 0.65 + bytesPerSec * 0.35
    }

    @Synchronized
    fun estimate(): Double = estimateBps

    @Synchronized
    fun reset() {
        estimateBps = 0.0
    }
}
