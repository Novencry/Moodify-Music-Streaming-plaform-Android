/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.security.MessageDigest

/**
 * PC-method verified backups (ported from the desktop's
 * checksum-verified `.zip` bundle): every backup gains a
 * `manifest.json` entry mapping entry names to SHA-256 hex digests
 * computed while writing. Restore verifies the manifest in its
 * pre-pass — before playback stops or anything is applied — and
 * refuses a mismatched archive. Backups without a manifest (created
 * by older builds) restore exactly as before.
 */
object BackupManifest {
    const val FILENAME = "manifest.json"
    private const val FORMAT = "moodify-backup"

    private val json = Json { ignoreUnknownKeys = true }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).hex()

    /** Incremental hasher for streaming entries without buffering them. */
    class Hasher {
        private val digest = MessageDigest.getInstance("SHA-256")

        fun update(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size) {
            digest.update(bytes, offset, length)
        }

        fun hex(): String = digest.digest().hex()
    }

    fun build(entryHashes: Map<String, String>): String {
        val root =
            buildJsonObject {
                put("format", FORMAT)
                put("version", 1)
                putJsonObject("entries") {
                    entryHashes.toSortedMap().forEach { (name, hash) -> put(name, hash) }
                }
            }
        return root.toString()
    }

    /** Entry-name -> SHA-256 map, or null when [body] is not a manifest. */
    fun parse(body: String): Map<String, String>? =
        runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            if (root["format"]?.jsonPrimitive?.contentOrNull != FORMAT) {
                null
            } else {
                val entries = root["entries"]?.jsonObject ?: return null
                entries.mapValues { (_, value) -> value.jsonPrimitive.contentOrNull.orEmpty() }
            }
        }.getOrNull()

    /**
     * First entry whose actual digest differs from the manifest (or a
     * manifested entry missing from the archive), or null when intact.
     */
    fun findMismatch(expected: Map<String, String>, actual: Map<String, String>): String? {
        for ((name, hash) in expected) {
            val found = actual[name] ?: return name
            if (!found.equals(hash, ignoreCase = true)) return name
        }
        return null
    }

    private fun ByteArray.hex(): String =
        joinToString("") { "%02x".format(it) }
}
