package com.steven.nightlybudget.data

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * A rolling trail of things that went wrong: crashes, failed saves, refused widget updates and
 * refused API calls. It exists because every report so far has had to travel as a screenshot. Kept
 * on the phone, never uploaded, and capped so it cannot grow without bound.
 */
object AppLog {
    private const val FILE = "app_log.txt"
    private const val KEEP_LINES = 160
    private val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
    private val lock = Any()

    /** Installs a handler that records a crash before the system handles it as usual. */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { record(app, "crash", "${error.javaClass.simpleName}: ${error.message}", error) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun record(context: Context, tag: String, message: String) =
        append(context, "$tag · $message")

    fun record(context: Context, tag: String, error: Throwable) =
        append(context, "$tag · ${error.javaClass.simpleName}: ${error.message ?: "no message"}")

    private fun record(context: Context, tag: String, message: String, error: Throwable) {
        val frames = error.stackTrace.take(4).joinToString(" | ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        append(context, "$tag · $message · $frames")
    }

    private fun append(context: Context, line: String) {
        synchronized(lock) {
            runCatching {
                val file = File(context.filesDir, FILE)
                val existing = if (file.exists()) file.readLines() else emptyList()
                val kept = (existing + "${LocalDateTime.now().format(FORMAT)} $line")
                    .takeLast(KEEP_LINES)
                file.writeText(kept.joinToString("\n"))
            }
        }
    }

    fun tail(context: Context, lines: Int = 6): String? = runCatching {
        File(context.filesDir, FILE).readLines().takeLast(lines).joinToString("\n").ifBlank { null }
    }.getOrNull()

    fun full(context: Context): String? = runCatching {
        File(context.filesDir, FILE).readText().trim().ifBlank { null }
    }.getOrNull()

    fun clear(context: Context) {
        synchronized(lock) {
            runCatching { File(context.filesDir, FILE).delete() }
        }
    }
}
