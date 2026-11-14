package me.rerere.rikkahub.data.model

import android.net.Uri
import me.rerere.rikkahub.data.datastore.Settings
import java.io.File

/**
 * 备份恢复或包名迁移后，Avatar/背景可能仍指向旧应用目录的绝对 file URI。
 * 文件本身已经恢复到当前 files/upload，只要文件名/相对路径相同，就重写到当前路径。
 */
fun Settings.repairUploadFileUris(filesDir: File): Settings {
    val uploadDir = File(filesDir, "upload").canonicalFile

    fun rewrite(raw: String?): String? {
        if (raw.isNullOrBlank()) return raw
        val uri = runCatching { Uri.parse(raw) }.getOrNull()
        val path = when {
            uri?.scheme == "file" -> uri.path
            raw.startsWith("/") -> raw
            else -> null
        } ?: return raw

        val relativeInUpload = path.substringAfter("/upload/", missingDelimiterValue = "")
        val candidate = runCatching {
            if (relativeInUpload.isNotBlank()) {
                File(uploadDir, relativeInUpload).canonicalFile
            } else {
                File(uploadDir, File(path).name).canonicalFile
            }
        }.getOrNull() ?: return raw

        if (!candidate.path.startsWith(uploadDir.path + File.separator)) return raw
        return if (candidate.isFile) Uri.fromFile(candidate).toString() else raw
    }

    fun rewriteAvatar(avatar: Avatar): Avatar = when (avatar) {
        is Avatar.Image -> Avatar.Image(rewrite(avatar.url) ?: avatar.url)
        else -> avatar
    }

    return copy(
        displaySetting = displaySetting.copy(
            userAvatar = rewriteAvatar(displaySetting.userAvatar),
        ),
        assistants = assistants.map { assistant ->
            assistant.copy(
                avatar = rewriteAvatar(assistant.avatar),
                background = rewrite(assistant.background),
            )
        },
    )
}
