/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.backup

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.Preferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import com.moodify.player.db.InternalDatabase
import com.moodify.player.db.MusicDatabase
import com.moodify.player.extensions.zipOutputStream
import com.moodify.player.updates.WhatsNewRepository
import com.moodify.player.utils.dataStore
import java.io.FileInputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

enum class BackupArchiveStep {
    EXPORT_SETTINGS,
    CHECKPOINT_DATABASE,
    COPY_DATABASE_FILE,
}

data class BackupArchiveProgress(
    val step: BackupArchiveStep,
    val fileName: String? = null,
    val percent: Int,
    val indeterminate: Boolean,
)

@Singleton
class BackupArchiveRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val operationCoordinator: BackupOperationCoordinator,
        private val modules: com.moodify.player.modules.ModuleRepository,
    ) {
        suspend fun createBackup(
            uri: Uri,
            categories: Set<BackupArchiveCategory>,
            onProgress: (BackupArchiveProgress) -> Unit = {},
        ) = withContext(Dispatchers.IO) {
            operationCoordinator.withLock {
                require(categories.isNotEmpty()) { "At least one backup category is required" }

                val includeSettings = BackupArchiveCategory.SETTINGS in categories
                val includeAccount = BackupArchiveCategory.ACCOUNT in categories
                val includeLibrary = BackupArchiveCategory.LIBRARY in categories
                val settingsExcludedKeys = if (includeAccount) emptySet() else ACCOUNT_PREFERENCE_KEYS
                val dbFile = context.getDatabasePath(InternalDatabase.DB_NAME)
                val dbFiles =
                    if (includeLibrary) {
                        listOf(
                            dbFile,
                            dbFile.resolveSibling("${InternalDatabase.DB_NAME}-wal"),
                        ).filter { it.exists() }
                    } else {
                        emptyList()
                    }

                val totalUnits = (if (includeSettings) 2 else 0) + (if (includeLibrary) 1 else 0) + dbFiles.size
                val unitSpan = 100f / totalUnits.coerceAtLeast(1)
                var completedUnits = 0
                var lastProgress: BackupArchiveProgress? = null

                fun emit(
                    step: BackupArchiveStep,
                    fileName: String? = null,
                    unitFraction: Float = 0f,
                    indeterminate: Boolean = false,
                ) {
                    val progress =
                        BackupArchiveProgress(
                            step = step,
                            fileName = fileName,
                            percent =
                                ((completedUnits + unitFraction.coerceIn(0f, 1f)) * unitSpan)
                                    .roundToInt()
                                    .coerceIn(0, 100),
                            indeterminate = indeterminate,
                        )
                    if (progress != lastProgress) {
                        lastProgress = progress
                        onProgress(progress)
                    }
                }

                val output =
                    context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IllegalStateException("Failed to open backup destination")
                // Verified backups (PC method): hash every entry while
                // writing and append manifest.json (SHA-256 per entry)
                // last; restore verifies it before applying anything.
                val entryHashes = LinkedHashMap<String, String>()
                output.buffered().zipOutputStream().use { zipStream ->
                    if (includeSettings) {
                        emit(BackupArchiveStep.EXPORT_SETTINGS, indeterminate = true)
                        val settingsHasher = BackupManifest.Hasher()
                        zipStream.putNextEntry(ZipEntry(SETTINGS_XML_FILENAME))
                        writeSettingsToXml(
                            DigestingOutputStream(zipStream, settingsHasher),
                            settingsExcludedKeys,
                        )
                        zipStream.closeEntry()
                        entryHashes[SETTINGS_XML_FILENAME] = settingsHasher.hex()
                        completedUnits++
                        val modulesHasher = BackupManifest.Hasher()
                        val modulesBytes = modules.exportPortable()
                        zipStream.putNextEntry(ZipEntry(com.moodify.player.modules.ModuleRepository.BACKUP_ENTRY))
                        modulesHasher.update(modulesBytes)
                        zipStream.write(modulesBytes)
                        zipStream.closeEntry()
                        entryHashes[com.moodify.player.modules.ModuleRepository.BACKUP_ENTRY] =
                            modulesHasher.hex()
                        completedUnits++
                    }

                    if (includeLibrary) {
                        emit(BackupArchiveStep.CHECKPOINT_DATABASE, indeterminate = true)
                        database.awaitIdle()
                        database.checkpoint()
                        completedUnits++

                        val buffer = ByteArray(BUFFER_SIZE)
                        val connection = database.openHelper.writableDatabase
                        connection.beginTransactionNonExclusive()
                        try {
                            listOf(dbFile, dbFile.resolveSibling("${InternalDatabase.DB_NAME}-wal"))
                                .filter { it.exists() }
                                .forEach { file ->
                                    val fileSize = file.length().coerceAtLeast(1L)
                                    var bytesCopied = 0L
                                    emit(BackupArchiveStep.COPY_DATABASE_FILE, file.name)
                                    val fileHasher = BackupManifest.Hasher()
                                    val hashingStream = DigestingOutputStream(zipStream, fileHasher)
                                    zipStream.putNextEntry(ZipEntry(file.name))
                                    FileInputStream(file).use { input ->
                                        while (true) {
                                            currentCoroutineContext().ensureActive()
                                            val read = input.read(buffer)
                                            if (read <= 0) break
                                            hashingStream.write(buffer, 0, read)
                                            bytesCopied += read
                                            emit(
                                                step = BackupArchiveStep.COPY_DATABASE_FILE,
                                                fileName = file.name,
                                                unitFraction = bytesCopied.toFloat() / fileSize.toFloat(),
                                            )
                                        }
                                    }
                                    zipStream.closeEntry()
                                    entryHashes[file.name] = fileHasher.hex()
                                    completedUnits++
                                }
                        } finally {
                            connection.endTransaction()
                        }
                    }

                    // Manifest last: older builds ignore unknown entries
                    // (restore filters by allowlist), so this is safe to
                    // append to every new backup.
                    zipStream.putNextEntry(ZipEntry(BackupManifest.FILENAME))
                    zipStream.write(BackupManifest.build(entryHashes).toByteArray(Charsets.UTF_8))
                    zipStream.closeEntry()
                }
            }
        }

        private suspend fun writeSettingsToXml(
            outputStream: OutputStream,
            excludedKeyNames: Set<String>,
        ) {
            val preferences =
                context.dataStore.data
                    .first()
                    .asMap()
            val serializer = android.util.Xml.newSerializer()
            serializer.setOutput(outputStream, Charsets.UTF_8.name())
            serializer.startDocument(Charsets.UTF_8.name(), true)
            serializer.startTag(null, "MoodifyBackup")
            serializer.startTag(null, "Settings")

            preferences.forEach { (key, value) ->
                if (
                    key.name !in excludedKeyNames &&
                    key.name !in WhatsNewRepository.LOCAL_PREFERENCE_KEYS &&
                    key.name !in ScheduledBackupRepository.NON_PORTABLE_PREFERENCE_KEYS
                ) {
                    serializer.writePreference(key, value)
                }
            }

            serializer.endTag(null, "Settings")
            serializer.endTag(null, "MoodifyBackup")
            serializer.endDocument()
            serializer.flush()
        }

        private fun org.xmlpull.v1.XmlSerializer.writePreference(
            key: Preferences.Key<*>,
            value: Any,
        ) {
            val tagName =
                when (value) {
                    is Boolean -> "boolean"
                    is Int -> "int"
                    is Long -> "long"
                    is Float -> "float"
                    is String -> "string"
                    is Set<*> -> "string-set"
                    else -> return
                }
            startTag(null, tagName)
            attribute(null, "name", key.name)
            if (value is Set<*>) {
                value.forEach { item ->
                    startTag(null, "item")
                    text(item.toString())
                    endTag(null, "item")
                }
            } else {
                attribute(null, "value", value.toString())
            }
            endTag(null, tagName)
        }

        companion object {
            const val SETTINGS_XML_FILENAME = "settings.xml"
            private const val BUFFER_SIZE = 64 * 1024

            val ACCOUNT_PREFERENCE_KEYS: Set<String> =
                setOf(
                    "innerTubeCookie",
                    "accountSessionIndex",
                    "visitorData",
                    "dataSyncId",
                    "poToken",
                    "poTokenGvs",
                    "poTokenPlayer",
                    "poTokenSourceUrl",
                    "webClientPoTokenEnabled",
                    "accountName",
                    "accountEmail",
                    "accountChannelHandle",
                    "useLoginForBrowse",
                    "lastfmSession",
                    "lastfmUsername",
                    "lastfmProvider",
                    "lastfmCustomEndpoint",
                    "lastfmApiKeyOverride",
                    "lastfmSecretOverride",
                    "paxsenixApiKey",
                    "listenbrainz_token",
                    "discordToken",
                    "discordUsername",
                    "discordName",
                    "proxyUsername",
                    "proxyPassword",
                    "spotify_sp_dc",
                    "spotify_sp_key",
                    "spotify_access_token",
                    "spotify_access_token_expires_at",
                    "spotify_account_name",
                    "spotify_account_avatar_url",
                )
        }
    }

enum class BackupArchiveCategory {
    LIBRARY,
    ACCOUNT,
    SETTINGS,
    DOWNLOADS,
}

/** Tees every write into a [BackupManifest.Hasher] while streaming to the zip entry. */
private class DigestingOutputStream(
    out: OutputStream,
    private val hasher: BackupManifest.Hasher,
) : FilterOutputStream(out) {
    override fun write(b: Int) {
        hasher.update(byteArrayOf(b.toByte()))
        super.write(b)
    }

    override fun write(b: ByteArray) {
        hasher.update(b)
        super.write(b)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        hasher.update(b, off, len)
        super.write(b, off, len)
    }
}
