/*
 * Moodify Android (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package com.moodify.player.utils

import android.content.Context
import android.os.Build
import android.os.Process
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import com.moodify.player.BuildConfig
import com.moodify.player.constants.DiagnosticsEndpointKey

/**
 * Always-on anonymous diagnostics, mirroring the desktop report:
 * app/OS/device facts, a crash flag (recorded by the uncaught
 * exception handler and uploaded on the next launch), and a scrubbed
 * tail of this process's logcat. Reports queue in
 * files/diagnostics-outbox and are POSTed whenever an endpoint is
 * configured (DataStore key `moodify/diagnostics/endpoint`); with no
 * endpoint they simply accumulate locally (oldest files pruned).
 * No listening history, tokens, or personal file paths are included:
 * log lines are scrubbed for emails, bearer tokens, long encoded
 * blobs, and app-private paths before leaving the device.
 */
object AndroidDiagnostics {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var started = false

    private val client =
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(15, TimeUnit.SECONDS)
                    readTimeout(30, TimeUnit.SECONDS)
                    writeTimeout(30, TimeUnit.SECONDS)
                    retryOnConnectionFailure(true)
                }
            }
        }

    fun start(context: Context) {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
        }
        val appContext = context.applicationContext
        installCrashHandler(appContext)
        scope.launch {
            delay(5_000)
            runCatching { collectAndSend(appContext) }
        }
    }

    private fun installCrashHandler(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val dir = File(context.filesDir, "diagnostics").apply { mkdirs() }
                val stack =
                    throwable.stackTraceToString().lineSequence().take(30).joinToString("\n")
                val record =
                    JSONObject()
                        .put("at", System.currentTimeMillis())
                        .put(
                            "error",
                            "${throwable.javaClass.name}: ${throwable.message.orEmpty()}",
                        )
                        .put("thread", thread.name)
                        .put("stack", scrub(stack))
                File(dir, "crash.json").writeText(record.toString())
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private suspend fun collectAndSend(context: Context) {
        val outbox = File(context.filesDir, "diagnostics-outbox").apply { mkdirs() }
        val crashFile = File(File(context.filesDir, "diagnostics"), "crash.json")
        val crash =
            if (crashFile.exists()) {
                runCatching { JSONObject(crashFile.readText()) }.getOrNull()
            } else {
                null
            }

        val payload =
            JSONObject()
                .put("app", "MoodifyAndroid")
                .put("versionName", BuildConfig.VERSION_NAME)
                .put("versionCode", BuildConfig.VERSION_CODE)
                .put("androidSdk", Build.VERSION.SDK_INT)
                .put("androidRelease", Build.VERSION.RELEASE ?: "")
                .put("device", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                .put("locale", Locale.getDefault().toLanguageTag())
                .put("createdAt", System.currentTimeMillis())
                .put("crash", crash ?: JSONObject.NULL)
                .put("logTail", JSONArray(readLogTail()))

        val report = File(outbox, "report-${System.currentTimeMillis()}.json")
        report.writeText(payload.toString())
        if (crash != null) crashFile.delete()

        // Prune the local queue to the newest 20 reports.
        val queued = outbox.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        queued.drop(20).forEach { it.delete() }

        val endpoint = context.dataStore.getAsync(DiagnosticsEndpointKey, "").trim()
        if (endpoint.isEmpty()) return
        for (file in queued) {
            val sent =
                runCatching {
                    val response =
                        client.post(endpoint) {
                            header("Content-Type", "application/json")
                            contentType(ContentType.Application.Json)
                            setBody(file.readText())
                        }
                    response.status.value in 200..299
                }.getOrDefault(false)
            if (sent) file.delete()
        }
    }

    private fun readLogTail(): List<String> =
        runCatching {
            val process =
                ProcessBuilder(
                    "logcat",
                    "-d",
                    "-t",
                    "250",
                    "--pid=${Process.myPid()}",
                ).redirectErrorStream(true).start()
            val lines =
                process.inputStream.bufferedReader().readLines()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroy()
            lines.takeLast(120).map { scrub(it) }
        }.getOrDefault(emptyList())

    private val emailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val bearerRegex = Regex("""Bearer\s+\S+""", RegexOption.IGNORE_CASE)
    private val longBlobRegex = Regex("""[A-Za-z0-9+/=_-]{40,}""")
    private val pathRegex = Regex("""/data/(data|user)/\S+""")

    fun scrub(text: String): String =
        text
            .replace(emailRegex, "***@***")
            .replace(bearerRegex, "Bearer ***")
            .replace(pathRegex, "<app>")
            .replace(longBlobRegex, "***")
}
