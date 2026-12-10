package com.moodify.player.catalog

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationGuardTest {
    @Test
    fun newerGenerationSupersedesOlder() {
        val guard = GenerationGuard()
        val first = guard.next()
        assertTrue(guard.isCurrent(first))
        val second = guard.next()
        assertFalse(guard.isCurrent(first))
        assertTrue(guard.isCurrent(second))
    }

    @Test
    fun invalidateDropsOutstandingTokens() {
        val guard = GenerationGuard()
        val token = guard.next()
        guard.invalidate()
        assertFalse(guard.isCurrent(token))
        val fresh = guard.next()
        assertTrue(guard.isCurrent(fresh))
    }
}
