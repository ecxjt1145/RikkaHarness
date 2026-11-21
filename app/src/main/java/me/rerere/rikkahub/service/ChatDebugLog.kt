package me.rerere.rikkahub.service

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 聊天链路诊断日志。
 *
 * 同时写 logcat 和 filesDir/chat_debug.log，方便在无法看到 UI 错误时定位
 * “发送/重新生成后 loading 闪一下就结束”的问题。
 */
object ChatDebugLog {
    private const val TAG = "ChatDebug"
    private const val FILE_NAME = "chat_debug.log"
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun log(context: Context, message: String, error: Throwable? = null) {
        val line = buildString {
            append(timeFormat.format(Date()))
            append(' ')
            append(message)
            if (error != null) {
                append(" | ")
                append(error.javaClass.name)
                append(": ")
                append(error.message)
            }
        }
        if (error == null) Log.i(TAG, line) else Log.e(TAG, line, error)
        synchronized(lock) {
            runCatching {
                File(context.filesDir, FILE_NAME).appendText(line + "\n")
            }
        }
    }

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }
}
