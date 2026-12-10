package com.moodify.player.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupManifestTest {
    @Test
    fun sha256KnownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            BackupManifest.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
        val hasher = BackupManifest.Hasher()
        hasher.update("a".toByteArray(Charsets.UTF_8))
        hasher.update("bc".toByteArray(Charsets.UTF_8))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            hasher.hex(),
        )
    }

    @Test
    fun buildParseRoundTrip() {
        val hashes = mapOf("settings.xml" to "aa11", "moodify.db" to "bb22")
        val parsed = BackupManifest.parse(BackupManifest.build(hashes))
        assertEquals(hashes, parsed)
    }

    @Test
    fun mismatchDetection() {
        val expected = mapOf("settings.xml" to "aa11", "moodify.db" to "bb22")
        assertNull(BackupManifest.findMismatch(expected, expected))
        assertEquals(
            "moodify.db",
            BackupManifest.findMismatch(expected, mapOf("settings.xml" to "aa11", "moodify.db" to "tampered")),
        )
        // Manifested entry missing from the archive (truncated backup).
        assertEquals(
            "moodify.db",
            BackupManifest.findMismatch(expected, mapOf("settings.xml" to "aa11")),
        )
        // Extra unmanifested entries are fine (e.g. future additions).
        assertNull(
            BackupManifest.findMismatch(
                expected,
                expected + ("future.bin" to "cc33"),
            ),
        )
    }

    @Test
    fun nonManifestBodiesParseToNull() {
        assertNull(BackupManifest.parse("not json"))
        assertNull(BackupManifest.parse("{}"))
        assertNull(BackupManifest.parse("""{"format":"something-else","entries":{}}"""))
    }
}
