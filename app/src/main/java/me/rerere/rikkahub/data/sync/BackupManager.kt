package me.rerere.rikkahub.data.sync

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.data.datastore.FileWhitelistPreset
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.migration.SettingsJsonMigrator
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.SQLiteConfiguration
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.files.MediaCreationFiles
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.repairUploadFileUris
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@Serializable
private data class BackupWhitelist(
    val version: Int = 1,
    val presets: List<FileWhitelistPreset> = emptyList(),
    val files: List<BackupWhitelistFile> = emptyList(),
)

@Serializable
private data class BackupWhitelistFile(
    val path: String,
    val reason: String,
)

private data class WhitelistedFile(
    val file: File,
    val relativePath: String,
    val reason: String,
)

private const val WHITELIST_ENTRY = "whitelist.json"

/** Shared archive format and restore lifecycle for local, WebDAV and S3 backups. */
class BackupManager(
    private val context: Context,
    private val database: AppDatabase,
    private val settingsStore: SettingsStore,
    private val json: Json,
) {
    private val restoreMutex = Mutex()

    suspend fun createBackup(includeDatabase: Boolean, includeFiles: Boolean): File = withContext(Dispatchers.IO) {
        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val archive = File.createTempFile("backup_${timestamp}_", ".zip", context.cacheDir)
        val staging = Files.createTempDirectory(context.cacheDir.toPath(), "backup-").toFile()
        try {
            val settings = settingsStore.awaitLoaded()
            val whitelistedFiles = if (
                FileWhitelistPreset.BEAUTIFICATION in settings.enabledFileWhitelistPresets
            ) {
                collectBeautificationFiles(settings)
            } else {
                emptyList()
            }
            val writtenEntries = mutableSetOf<String>()

            ZipOutputStream(FileOutputStream(archive)).use { zip ->
                zip.putNextEntry(ZipEntry("settings.json"))
                val settingsJson = json.encodeSettings(settings, settingsStore.launchCountFlow.first())
                zip.write(settingsJson.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                // The manifest is intentionally separate from settings.json: old RK ignores
                // unknown root entries, while modified RK can restore only this allow-list
                // when the ordinary "files" option is unchecked.
                zip.putNextEntry(ZipEntry(WHITELIST_ENTRY))
                val whitelistJson = json.encodeToString(
                    BackupWhitelist(
                        presets = settings.enabledFileWhitelistPresets.toList(),
                        files = whitelistedFiles.map {
                            BackupWhitelistFile(
                                path = "upload/${it.relativePath}",
                                reason = it.reason,
                            )
                        },
                    )
                )
                zip.write(whitelistJson.toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                if (includeDatabase) {
                    val snapshot = File(staging, SQLiteConfiguration.DATABASE_NAME)
                    DatabaseBackup.createSnapshot(database.openHelper.writableDatabase, snapshot)
                    addFile(zip, snapshot, DatabaseBackup.ARCHIVE_DATABASE)
                }
                if (includeFiles) {
                    for (folder in ATTACHMENT_FOLDERS) {
                        val directory = File(context.filesDir, folder)
                        val files = if (folder in NESTED_ATTACHMENT_FOLDERS) directory.walkTopDown().asSequence()
                        else directory.listFiles().orEmpty().asSequence()
                        for (file in files.filter { it.isFile }) {
                            currentCoroutineContext().ensureActive()
                            // A media result still being downloaded is incomplete and gets renamed when it finishes.
                            if (folder == FileFolders.MEDIA_CREATION &&
                                file.name.endsWith(MediaCreationFiles.PARTIAL_SUFFIX)
                            ) continue
                            val relative = file.relativeTo(directory).invariantSeparatorsPath
                            PendingRestore.resolveInside(directory, relative)
                            val entryName = "$folder/$relative"
                            if (writtenEntries.add(entryName)) {
                                addFile(zip, file, entryName)
                            }
                        }
                    }
                }

                // Whitelisted files are always included, even when includeFiles is false.
                for (whitelisted in whitelistedFiles) {
                    val entryName = "upload/${whitelisted.relativePath}"
                    if (writtenEntries.add(entryName)) {
                        addFile(zip, whitelisted.file, entryName)
                    }
                }
            }
            archive
        } catch (e: Throwable) {
            archive.delete()
            throw e
        } finally {
            staging.deleteRecursively()
        }
    }

    suspend fun stageRestore(archive: File, includeDatabase: Boolean, includeFiles: Boolean) =
        withContext(Dispatchers.IO) {
            restoreMutex.withLock {
                val restore = pendingRestore(context)
                val staging = restore.createStagingDirectory()
                try {
                    val payload = File(staging, "payload")
                    val stagedDatabase = File(payload, "database/${SQLiteConfiguration.DATABASE_NAME}")
                    val stagedWal = File(stagedDatabase.path + "-wal")
                    val seen = mutableSetOf<String>()
                    var restoredEntries = 0
                    ZipFile(archive).use { zip ->
                        val whitelistPaths = if (includeFiles) emptySet() else readWhitelist(zip)
                        for (entry in zip.entries()) {
                            currentCoroutineContext().ensureActive()
                            if (entry.isDirectory) continue
                            val target = when (entry.name) {
                                "settings.json" -> File(staging, "settings.json")
                                WHITELIST_ENTRY -> null
                                DatabaseBackup.ARCHIVE_DATABASE -> if (includeDatabase) stagedDatabase else null
                                DatabaseBackup.WAL -> if (includeDatabase) stagedWal else null
                                DatabaseBackup.SHM -> null // Rebuilt by SQLite; never restore shared-memory state.
                                else -> if (
                                    (includeFiles && isAttachment(entry.name)) ||
                                    (!includeFiles && entry.name in whitelistPaths && isAttachment(entry.name))
                                ) {
                                    PendingRestore.resolveInside(File(payload, "files"), entry.name)
                                } else null
                            } ?: continue
                            require(seen.add(entry.name)) { "Duplicate backup entry: ${entry.name}" }
                            check(target.parentFile!!.isDirectory || target.parentFile!!.mkdirs()) {
                                "Cannot create backup staging directory"
                            }
                            zip.getInputStream(entry).use { input ->
                                FileOutputStream(target).use { output ->
                                    input.copyTo(output)
                                    output.fd.sync()
                                }
                            }
                            restoredEntries++
                        }
                    }
                    require(restoredEntries > 0) { "No selected data found in the backup" }
                    require(!stagedWal.exists() || stagedDatabase.exists()) { "Backup WAL has no matching database" }
                    if (stagedDatabase.exists()) {
                        DatabaseBackup.normalize(context, stagedDatabase)
                        // Reject unsupported schemas before publishing; run supported old migrations on the copy.
                        val room = AppDatabaseFactory.create(context, stagedDatabase.absolutePath)
                        try {
                            DatabaseBackup.checkpoint(room.openHelper.writableDatabase)
                        } finally {
                            room.close()
                        }
                        DatabaseBackup.removeSidecars(stagedDatabase)
                    }

                    val settingsFile = File(staging, "settings.json")
                    if (settingsFile.exists()) {
                        val migrated = SettingsJsonMigrator.migrate(settingsFile.readText())
                        val settings = json.decodeFromString<Settings>(migrated)
                        require(!settings.init) { "Backup contains uninitialized settings" }
                        // Persist the migrated value once, including generated IDs, for restart/retry consistency.
                        PendingRestore.writeDurably(settingsFile, json.encodeSettings(settings, json.launchCountOf(migrated)))
                    }
                    currentCoroutineContext().ensureActive()
                    restore.publish(staging)
                } finally {
                    staging.deleteRecursively()
                }
            }
        }

    private fun collectBeautificationFiles(settings: Settings): List<WhitelistedFile> {
        val uploadDir = runCatching {
            File(context.filesDir, FileFolders.UPLOAD).canonicalFile
        }.getOrNull() ?: return emptyList()
        if (!uploadDir.isDirectory) return emptyList()

        val references = buildList<Pair<String?, String>> {
            add(
                (settings.displaySetting.userAvatar as? Avatar.Image)?.url to "user_avatar"
            )
            settings.assistants.forEach { assistant ->
                add(
                    (assistant.avatar as? Avatar.Image)?.url to "assistant_avatar"
                )
                add(assistant.background to "assistant_background")
            }
        }

        return references.mapNotNull { (rawUrl, reason) ->
            val raw = rawUrl?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return@mapNotNull null
            if (uri.scheme != "file") return@mapNotNull null
            val file = uri.path?.let(::File)?.canonicalFile ?: return@mapNotNull null
            if (!file.isFile) return@mapNotNull null
            val relativePath = runCatching {
                file.relativeTo(uploadDir).invariantSeparatorsPath
            }.getOrNull()?.takeIf { it.isNotBlank() && it != ".." && !it.startsWith("../") }
                ?: return@mapNotNull null
            WhitelistedFile(
                file = file,
                relativePath = relativePath,
                reason = reason,
            )
        }.distinctBy { it.relativePath }
    }

    private fun readWhitelist(zip: ZipFile): Set<String> {
        val entry = zip.getEntry(WHITELIST_ENTRY) ?: return emptySet()
        val manifest = runCatching {
            zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { reader ->
                json.decodeFromString<BackupWhitelist>(reader.readText())
            }
        }.getOrElse { error ->
            throw IllegalArgumentException("Invalid backup whitelist: ${error.message}", error)
        }
        return manifest.files.map { file ->
            val path = file.path
            require(
                path.startsWith("upload/") &&
                    path.length > "upload/".length &&
                    '\\' !in path &&
                    path.split('/').none { it.isBlank() || it == "." || it == ".." }
            ) { "Invalid backup whitelist path: $path" }
            path
        }.toSet()
    }

    private fun isAttachment(name: String): Boolean {
        val folder = name.substringBefore('/')
        if (folder !in ATTACHMENT_FOLDERS || '/' !in name) return false
        val relative = name.substringAfter('/')
        require(relative.isNotBlank()) { "Invalid backup attachment: $name" }
        require(folder in NESTED_ATTACHMENT_FOLDERS || '/' !in relative) { "Invalid backup attachment: $name" }
        return true
    }

    private fun addFile(zip: ZipOutputStream, file: File, name: String) {
        zip.putNextEntry(ZipEntry(name))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    companion object {
        private val ATTACHMENT_FOLDERS =
            listOf(FileFolders.UPLOAD, FileFolders.SKILLS, FileFolders.FONTS, FileFolders.MEDIA_CREATION)

        /** Backed up with their subdirectories; the other folders only contain top-level files. */
        private val NESTED_ATTACHMENT_FOLDERS = setOf(FileFolders.SKILLS, FileFolders.MEDIA_CREATION)

        // 启动次数不在 Settings 里，备份文件里仍放在 settings.json 的这个字段，和旧备份保持一致
        private const val LAUNCH_COUNT_KEY = "launchCount"

        private fun Json.encodeSettings(settings: Settings, launchCount: Int): String {
            val fields = encodeToJsonElement(settings).jsonObject + (LAUNCH_COUNT_KEY to JsonPrimitive(launchCount))
            return encodeToString(JsonObject(fields))
        }

        // 更早的备份没有这个字段，按 0 恢复，和它还在 Settings 里时的默认值一致
        private fun Json.launchCountOf(settingsJson: String): Int =
            parseToJsonElement(settingsJson).jsonObject[LAUNCH_COUNT_KEY]?.jsonPrimitive?.intOrNull ?: 0

        private fun pendingRestore(context: Context) = PendingRestore(
            root = File(context.noBackupFilesDir, "backup-restore"),
            databaseFile = context.getDatabasePath(SQLiteConfiguration.DATABASE_NAME),
            filesDir = context.filesDir,
        )

        /** Must finish before Koin, Room, SettingsStore or any background consumers are initialized. */
        suspend fun applyPendingRestore(context: Context, json: Json): Boolean = withContext(Dispatchers.IO) {
            pendingRestore(context).apply { settingsJson ->
                val settings = json.decodeFromString<Settings>(settingsJson)
                SettingsStore.restoreBeforeInitialization(
                    context = context,
                    settings = settings.repairUploadFileUris(context.filesDir),
                    launchCount = json.launchCountOf(settingsJson),
                )
            }
        }

        /**
         * 备份里的 Avatar/背景保存的是原设备/原包名的绝对 file URI。
         * 恢复后文件位于当前应用的 files/upload，必须把 URI 重写到当前路径，
         * 否则存储管理能看到文件，但头像/背景读取不到。
         */
        private fun Settings.rewriteRestoredFileUris(context: Context): Settings {
            val uploadDir = File(context.filesDir, FileFolders.UPLOAD).canonicalFile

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
    }
}
