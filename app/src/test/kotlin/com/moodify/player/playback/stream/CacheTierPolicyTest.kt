package com.moodify.player.playback.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheTierPolicyTest {
    @Test
    fun adaptiveTierMatchesDesktopThresholds() {
        // Exact PC YtDlp::adaptiveTierForBandwidth values.
        assertEquals(3, CacheTierPolicy.adaptiveTierForBandwidth(0.0))
        assertEquals(1, CacheTierPolicy.adaptiveTierForBandwidth(500.0 * 1024))
        assertEquals(2, CacheTierPolicy.adaptiveTierForBandwidth(1.5 * 1024 * 1024))
        assertEquals(3, CacheTierPolicy.adaptiveTierForBandwidth(4.0 * 1024 * 1024))
        assertEquals(4, CacheTierPolicy.adaptiveTierForBandwidth(20.0 * 1024 * 1024))
    }

    @Test
    fun qualityIndexMapsToTiersAndTargets() {
        assertEquals(1, CacheTierPolicy.tierForQualityIndex(1))
        assertEquals(2, CacheTierPolicy.tierForQualityIndex(2))
        assertEquals(3, CacheTierPolicy.tierForQualityIndex(3))
        assertEquals(4, CacheTierPolicy.tierForQualityIndex(4))
        // Automatic follows measured bandwidth.
        assertEquals(1, CacheTierPolicy.tierForQualityIndex(0, 500.0 * 1024))
        assertEquals(4, CacheTierPolicy.tierForQualityIndex(0, 20.0 * 1024 * 1024))
        // Targets are the long-standing YTPlayerUtils bitrates.
        assertEquals(70_000, CacheTierPolicy.targetBitrateBps(CacheTierPolicy.TIER_LOW))
        assertEquals(160_000, CacheTierPolicy.targetBitrateBps(CacheTierPolicy.TIER_HIGH))
        assertEquals(320_000, CacheTierPolicy.targetBitrateBps(CacheTierPolicy.TIER_VERY_HIGH))
        assertEquals("q2", CacheTierPolicy.audioFileTag(2))
    }

    @Test
    fun cachedTierMustMeetRequestedTier() {
        assertTrue(CacheTierPolicy.isCachedTierSufficient(4, 1))
        assertTrue(!CacheTierPolicy.isCachedTierSufficient(1, 4))
        assertEquals(3, CacheTierPolicy.pickBestCachedTier(listOf(1, 3, 2), 2))
        assertNull(CacheTierPolicy.pickBestCachedTier(listOf(1), 4))
        assertNull(CacheTierPolicy.pickBestCachedTier(emptyList(), 1))
    }

    @Test
    fun bandwidthEstimatorEmaFirstSampleWinsThenBlends() {
        val estimator = BandwidthEstimator()
        assertEquals(0.0, estimator.estimate(), 0.0)
        estimator.addSample(1_000_000.0)
        assertEquals(1_000_000.0, estimator.estimate(), 0.0)
        estimator.addSample(2_000_000.0)
        // 0.65*1e6 + 0.35*2e6 = 1.35e6 (PC noteDownloadSpeed weights).
        assertEquals(1_350_000.0, estimator.estimate(), 0.0)
        estimator.addSample(0.0)
        assertEquals(1_350_000.0, estimator.estimate(), 0.0)
        estimator.reset()
        assertEquals(0.0, estimator.estimate(), 0.0)
    }
}
