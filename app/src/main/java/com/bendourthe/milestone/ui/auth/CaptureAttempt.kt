package com.bendourthe.milestone.ui.auth

import android.content.Context
import android.util.AtomicFile
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.FileOutputStream

/** Fixed diagnostics only. Never includes a bank URL, identifier, nonce, page text or exception text. */
internal enum class CaptureIssue(val label: String) {
    CLOSED("Capture window closed"), BUSY("Capture already running"), STALE("Page changed during capture"),
    UNSUPPORTED("Frame capture unavailable"), AMBIGUOUS("Frame is hidden or ambiguous"),
    NOT_READY("Offers frame did not become ready"), TIMEOUT("Offers frame did not reply"),
    INVALID_REPLY("Frame snapshot was rejected"), CHANNEL_CLOSED("Frame connection closed"),
    SCRIPT_UNAVAILABLE("Capture script unavailable"), SNAPSHOT_FAILED("Page snapshot failed"), SAVE_FAILED("File could not be saved")
}

internal object CaptureAttempt {
    const val FILE_NAME = "capture-last-attempt.json"
    enum class Status { STARTED, SAVED_MAIN, SAVED_FRAME, FAILED }

    fun record(context: Context, status: Status, issue: CaptureIssue? = null): Boolean {
        val bytes = buildJsonObject {
            put("version", 1)
            put("status", status.name)
            put("updated_at_ms", System.currentTimeMillis())
            issue?.let { put("issue", it.name) }
        }.toString().toByteArray(Charsets.UTF_8)
        val file = AtomicFile(File(context.filesDir, FILE_NAME))
        var stream: FileOutputStream? = null
        return try {
            stream = file.startWrite()
            stream.write(bytes)
            file.finishWrite(stream)
            true
        } catch (_: Exception) {
            stream?.let { file.failWrite(it) }
            false
        }
    }
}
