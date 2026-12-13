package cn.pxyb.mycontrol.data

import androidx.compose.runtime.Immutable

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import cn.pxyb.mycontrol.core.security.EncryptedPreferenceCodec
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

@Immutable
data class ResponseSnapshot(
    val body: String,
    val savedAtMillis: Long,
)

/**
 * 接口响应加密快照存储。
 *
 * 将最高 8 MB 的接口快照从单份 SharedPreferences XML 迁移为按路径分片的加密二进制文件，
 * 每个文件采用 [8 字节 savedAtMillis][8 字节 ttlMillis][AES-GCM 密文] 固定包头，
 * 避免全量 XML 常驻堆内存与每次刷新重写整文件；同时保持对旧 SharedPreferences 条目的平滑读取迁移。
 */
class ResponseSnapshotStore(context: Context) {
    private val appContext = context.applicationContext
    private val legacyPreferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val codec = EncryptedPreferenceCodec(legacyPreferences, KEY_ALIAS)
    @Volatile private var accountScope: String? = null
    private var lastCleanupElapsedMs = 0L

    fun setAccount(username: String?) {
        accountScope = accountStorageScope(username)
    }

    fun read(path: String, scope: String? = accountScope): ResponseSnapshot? = synchronized(cacheLock) {
        if (scope == null) return@synchronized null
        val ttlMillis = snapshotTtlMillis(path)
        val now = System.currentTimeMillis()
        val file = snapshotFile(path, scope)
        if (file.isFile) {
            val snapshot = readSnapshotFile(file, now, ttlMillis)
            if (snapshot != null) return@synchronized snapshot
            file.delete()
            return@synchronized null
        }
        // 兼容迁移：读取尚未落盘为文件的旧 SharedPreferences 条目。
        val legacyKey = legacyScopedPathKey(path, scope)
        val savedAt = legacyPreferences.getLong("${legacyKey}_saved_at", 0L)
        if (savedAt == 0L) return@synchronized null
        if (!isSnapshotFresh(savedAt, now, ttlMillis)) {
            legacyPreferences.edit().remove("${legacyKey}_body").remove("${legacyKey}_saved_at").apply()
            return@synchronized null
        }
        val body = codec.read("${legacyKey}_body")?.takeIf(String::isNotBlank) ?: return@synchronized null
        runCatching {
            writeSnapshotFile(file, body, savedAt, ttlMillis)
            legacyPreferences.edit().remove("${legacyKey}_body").remove("${legacyKey}_saved_at").apply()
        }
        ResponseSnapshot(body = body, savedAtMillis = savedAt)
    }

    fun write(path: String, body: String, savedAtMillis: Long = System.currentTimeMillis(), scope: String? = accountScope): Unit = synchronized(cacheLock) {
        if (body.isBlank() || scope == null) return@synchronized
        val file = snapshotFile(path, scope)
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        if (bodyBytes.size > MAX_ENTRY_BYTES) {
            file.delete()
            removeLegacyKey(path, scope)
            return@synchronized
        }
        val previousSize = if (file.isFile) file.length() else 0L
        val ttlMillis = snapshotTtlMillis(path)
        writeSnapshotFile(file, bodyBytes, savedAtMillis, ttlMillis)
        removeLegacyKey(path, scope)
        val newSize = if (file.isFile) file.length() else 0L
        val elapsed = SystemClock.elapsedRealtime()
        // 只有新增、增大或到达清理周期时扫描；缩小和等长刷新不会突破容量上限。
        if (newSize > previousSize || elapsed - lastCleanupElapsedMs >= CLEANUP_INTERVAL_MS) {
            evictExpiredSnapshots(scope)
            lastCleanupElapsedMs = elapsed
        }
    }

    fun sizeInBytes(): Long = synchronized(cacheLock) {
        val scope = accountScope ?: return@synchronized 0L
        val fileBytes = scopeDir(scope)
            .listFiles { file -> file.isFile && file.name.endsWith(FILE_SUFFIX) }
            ?.sumOf(File::length)
            ?: 0L
        val prefix = "account_${scope}_"
        val legacyBytes = legacyPreferences.all.entries
            .filter { it.key.startsWith(prefix) }
            .sumOf { (_, value) ->
                when (value) {
                    is String -> value.toByteArray(Charsets.UTF_8).size.toLong()
                    is Long -> 8L
                    is Int -> 4L
                    else -> 16L
                }
            }
        fileBytes + legacyBytes
    }

    fun clear(scope: String? = accountScope): Unit = synchronized(cacheLock) {
        if (scope == null) return@synchronized
        scopeDir(scope).listFiles()?.forEach { it.delete() }
        scopeDir(scope).delete()
        val prefix = "account_${scope}_"
        val staleKeys = legacyPreferences.all.keys.filter { it.startsWith(prefix) }
        if (staleKeys.isNotEmpty()) {
            legacyPreferences.edit().apply {
                staleKeys.forEach(::remove)
            }.apply()
        }
    }

    private fun scopeDir(scope: String): File = File(appContext.filesDir, "$ROOT_DIR/$scope")

    private fun snapshotFile(path: String, scope: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(path.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(scopeDir(scope), "$hash$FILE_SUFFIX")
    }

    private fun legacyScopedPathKey(path: String, scope: String): String =
        "account_${scope}_" + Base64.encodeToString(
            path.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )

    private fun removeLegacyKey(path: String, scope: String) {
        val legacyKey = legacyScopedPathKey(path, scope)
        if (legacyPreferences.contains("${legacyKey}_body") || legacyPreferences.contains("${legacyKey}_saved_at")) {
            legacyPreferences.edit().remove("${legacyKey}_body").remove("${legacyKey}_saved_at").apply()
        }
    }

    private fun readSnapshotFile(file: File, nowMillis: Long, ttlMillis: Long): ResponseSnapshot? {
        val raw = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (raw.size <= HEADER_BYTES) return null
        val header = ByteBuffer.wrap(raw, 0, HEADER_BYTES)
        val savedAtMillis = header.long
        if (!isSnapshotFresh(savedAtMillis, nowMillis, ttlMillis)) return null
        val encrypted = raw.copyOfRange(HEADER_BYTES, raw.size)
        val decrypted = codec.decryptBytes(encrypted) ?: return null
        val body = String(decrypted, Charsets.UTF_8).takeIf(String::isNotBlank) ?: return null
        return ResponseSnapshot(body = body, savedAtMillis = savedAtMillis)
    }

    private fun writeSnapshotFile(target: File, body: String, savedAtMillis: Long, ttlMillis: Long) {
        writeSnapshotFile(target, body.toByteArray(Charsets.UTF_8), savedAtMillis, ttlMillis)
    }

    private fun writeSnapshotFile(target: File, bodyBytes: ByteArray, savedAtMillis: Long, ttlMillis: Long) {
        val parent = target.parentFile ?: return
        if (!parent.exists()) parent.mkdirs()
        val encrypted = codec.encryptBytes(bodyBytes)
        val payload = ByteArray(HEADER_BYTES + encrypted.size)
        ByteBuffer.wrap(payload, 0, HEADER_BYTES)
            .putLong(savedAtMillis)
            .putLong(ttlMillis)
        System.arraycopy(encrypted, 0, payload, HEADER_BYTES, encrypted.size)
        val temp = File(parent, "${target.name}.tmp")
        temp.writeBytes(payload)
        if (!temp.renameTo(target)) {
            target.writeBytes(payload)
            temp.delete()
        }
    }

    private fun readHeader(file: File): Pair<Long, Long>? = runCatching {
        if (file.length() <= HEADER_BYTES) return@runCatching null
        val buf = ByteArray(HEADER_BYTES)
        RandomAccessFile(file, "r").use { raf ->
            if (raf.read(buf) < HEADER_BYTES) return@runCatching null
        }
        val bb = ByteBuffer.wrap(buf)
        bb.long to bb.long
    }.getOrNull()

    private fun evictExpiredSnapshots(scope: String?) {
        if (scope == null) return
        val now = System.currentTimeMillis()
        val files = scopeDir(scope).listFiles { file -> file.isFile && file.name.endsWith(FILE_SUFFIX) }.orEmpty()
        data class EntryMeta(val file: File, val savedAt: Long, val size: Long)
        val retained = ArrayList<EntryMeta>(files.size)
        for (file in files) {
            val header = readHeader(file)
            if (header == null || !isSnapshotFresh(header.first, now, header.second)) {
                file.delete()
            } else {
                retained.add(EntryMeta(file, header.first, file.length()))
            }
        }
        retained.sortBy { it.savedAt }
        var bytes = retained.sumOf { it.size }
        var index = 0
        while (retained.size - index > MAX_ENTRIES || bytes > MAX_CACHE_BYTES) {
            val oldest = retained[index++]
            bytes -= oldest.size
            oldest.file.delete()
        }
        // 顺带清理该账号下已过期的旧 SharedPreferences 条目。
        val prefix = "account_${scope}_"
        val legacyEntries = legacyPreferences.all
        val expiredLegacy = legacyEntries.keys
            .filter { it.startsWith(prefix) && it.endsWith("_saved_at") }
            .map { it.removeSuffix("_saved_at") }
            .filter { key ->
                val path = runCatching {
                    String(Base64.decode(key.removePrefix(prefix), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
                }.getOrDefault("")
                !isSnapshotFresh(legacyEntries["${key}_saved_at"] as? Long ?: 0L, now, snapshotTtlMillis(path))
            }
        if (expiredLegacy.isNotEmpty()) {
            legacyPreferences.edit().apply {
                expiredLegacy.forEach { key ->
                    remove("${key}_body")
                    remove("${key}_saved_at")
                }
            }.apply()
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "operational_response_snapshots"
        const val ROOT_DIR = "response_snapshots"
        const val FILE_SUFFIX = ".enc"
        const val HEADER_BYTES = 16
        const val KEY_ALIAS = "my_control_response_snapshots_v1"
        const val MAX_ENTRY_BYTES = 512 * 1024
        const val MAX_CACHE_BYTES = 8L * 1024 * 1024
        const val MAX_ENTRIES = 128
        const val CLEANUP_INTERVAL_MS = 5 * 60_000L
        val cacheLock = Any()
    }
}

internal fun snapshotTtlMillis(path: String): Long = when {
    path.startsWith(CAMPUS_LIBRARY_SEAT_TIMELINE_PATH) || path.startsWith(CAMPUS_LIBRARY_SEAT_SEATS_PATH) ||
        path.startsWith(CAMPUS_LIBRARY_SEAT_AREAS_PATH) || path.startsWith(CAMPUS_LIBRARY_SEAT_CURRENT_USE_PATH) -> 60_000L
    path == CAMPUS_TIMETABLE_PATH || path == "/apps/core/api/todos" ||
        path.startsWith(CAMPUS_LIBRARY_SEAT_RESERVATIONS_HISTORY_PATH) -> 7L * 24 * 60 * 60_000
    path.startsWith("/api/operations/") || path.startsWith("/api/incidents") || path.startsWith("/api/tasks") ||
        path.startsWith("/apps/iot/api/status") || path.startsWith("/apps/iot/api/devices") ||
        path.startsWith(CAMPUS_LIBRARY_SEAT_RESERVATIONS_PATH) || path.startsWith(CAMPUS_LIBRARY_SEAT_WAITLISTS_PATH) -> 5 * 60_000L
    else -> 24L * 60 * 60_000
}

internal fun isSnapshotFresh(savedAtMillis: Long, nowMillis: Long, ttlMillis: Long = 7L * 24 * 60 * 60 * 1000): Boolean =
    savedAtMillis > 0L && savedAtMillis <= nowMillis && nowMillis - savedAtMillis < ttlMillis
