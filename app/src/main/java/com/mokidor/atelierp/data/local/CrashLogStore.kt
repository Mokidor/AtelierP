package com.mokidor.atelierp.data.local

import android.content.Context
import android.os.Build
import com.mokidor.atelierp.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local zero-secret diagnostic store for the most recent uncaught crash.
 *
 * Records only timestamp, app version, device/SDK info, thread name, and a capped/redacted
 * stack trace to `filesDir/last_crash.txt`. Never reads or persists secrets, tokens, or prompts.
 */
object CrashLogStore {

    private const val CRASH_LOG_FILE_NAME = "last_crash.txt"
    internal const val MAX_CRASH_LOG_CHARS = 16_384
    private const val TRUNCATION_SUFFIX = "\n... [truncated to 16 KB]"

    private val installed = AtomicBoolean(false)

    private val URL_CREDENTIALS_REGEX = Regex(
        pattern = """(https?://)([^/\s:@]+):([^/\s@]+)@""",
    )
    private val SECRET_QUERY_OR_KV_REGEX = Regex(
        pattern = """(?i)([?&,\s"'](?:api[_-]?key|access[_-]?token|refresh[_-]?token|auth[_-]?token|token|authorization|password|passwd|secret|x-api-key|cookie)\s*[=:]\s*"?)(?:(?:Bearer|Basic)\s+)?([^&\s"',;\r\n]+)""",
    )
    private val BEARER_OR_BASIC_REGEX = Regex(
        pattern = """(?i)\b(Bearer|Basic)\s+[A-Za-z0-9._~+/=-]{6,}""",
    )

    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appContext = context.applicationContext ?: context
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                writeCrashReport(
                    context = appContext,
                    thread = thread,
                    throwable = throwable,
                )
            } catch (_: Throwable) {
                // Never suppress or delay delegation to the previous uncaught exception handler.
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun readLastCrashLog(context: Context): String? = runCatching {
        val appContext = context.applicationContext ?: context
        val file = crashLogFile(appContext)
        if (!file.isFile || file.length() <= 0L) return null
        val content = file.bufferedReader(StandardCharsets.UTF_8).use { reader ->
            val buffer = CharArray(MAX_CRASH_LOG_CHARS)
            val count = reader.read(buffer)
            if (count <= 0) "" else String(buffer, 0, count)
        }
        content.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun clearLastCrashLog(context: Context) {
        runCatching {
            val appContext = context.applicationContext ?: context
            val file = crashLogFile(appContext)
            if (file.exists()) {
                file.delete()
            }
        }
    }

    internal fun formatCrashReport(
        threadName: String,
        throwable: Throwable,
        timestamp: String = formatTimestamp(),
        versionName: String = BuildConfig.VERSION_NAME,
        versionCode: Int = BuildConfig.VERSION_CODE,
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        model: String = Build.MODEL.orEmpty(),
        androidRelease: String = Build.VERSION.RELEASE.orEmpty(),
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): String {
        val stackTraceWriter = StringWriter()
        PrintWriter(stackTraceWriter).use { pw ->
            throwable.printStackTrace(pw)
            pw.flush()
        }
        val sanitizedTrace = sanitizeSecrets(stackTraceWriter.toString())

        val deviceLabel = listOf(manufacturer.trim(), model.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .ifEmpty { "Unknown" }

        val fullReport = buildString {
            appendLine("Timestamp: $timestamp")
            appendLine("App: AtelierP $versionName ($versionCode)")
            appendLine("Device: $deviceLabel | Android $androidRelease (API $sdkInt)")
            appendLine("Thread: ${threadName.ifBlank { "unknown" }}")
            appendLine()
            append(sanitizedTrace)
        }

        return if (fullReport.length > MAX_CRASH_LOG_CHARS) {
            val keepLength = (MAX_CRASH_LOG_CHARS - TRUNCATION_SUFFIX.length).coerceAtLeast(0)
            fullReport.substring(0, keepLength) + TRUNCATION_SUFFIX
        } else {
            fullReport
        }
    }

    internal fun sanitizeSecrets(raw: String): String {
        var sanitized = URL_CREDENTIALS_REGEX.replace(raw, "$1[REDACTED]:[REDACTED]@")
        sanitized = SECRET_QUERY_OR_KV_REGEX.replace(sanitized, "$1[REDACTED]")
        sanitized = BEARER_OR_BASIC_REGEX.replace(sanitized, "$1 [REDACTED]")
        return sanitized
    }

    private fun writeCrashReport(context: Context, thread: Thread, throwable: Throwable) {
        val report = formatCrashReport(
            threadName = thread.name.orEmpty(),
            throwable = throwable,
        )
        val file = crashLogFile(context)
        file.parentFile?.let { parent ->
            if (!parent.exists()) {
                parent.mkdirs()
            }
        }
        val bytes = report.toByteArray(StandardCharsets.UTF_8)
        FileOutputStream(file, false).use { out ->
            out.write(bytes)
            out.flush()
            runCatching { out.fd.sync() }
        }
    }

    private fun crashLogFile(context: Context): File =
        File(context.filesDir, CRASH_LOG_FILE_NAME)

    private fun formatTimestamp(epochMillis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date(epochMillis))
}
