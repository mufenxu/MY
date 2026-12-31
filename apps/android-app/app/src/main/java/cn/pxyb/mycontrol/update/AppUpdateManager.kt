package cn.pxyb.mycontrol.update

import androidx.compose.runtime.Immutable
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.app.DownloadManager
import androidx.core.content.FileProvider
import cn.pxyb.mycontrol.BuildConfig
import cn.pxyb.mycontrol.core.network.HttpClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.UUID

enum class AppUpdatePhase {
    Idle,
    Checking,
    Current,
    Available,
    Downloading,
    ReadyToInstall,
    InstallPermissionRequired,
    Installing,
    Error,
}

@Immutable
data class AppUpdateUiState(
    val phase: AppUpdatePhase = AppUpdatePhase.Idle,
    val info: AppUpdateInfo? = null,
    val progress: Int = 0,
    val error: String? = null,
    val downloadedApkPath: String? = null,
    /**
     * 「关于 MY Control」弹窗是否打开。弹窗可见性放在这里而不是页面局部 state：
     * 手动检查的结果由该弹窗原地呈现，根级启动提示要能看到并让位，避免两层弹窗叠在一起。
     */
    val aboutDialogVisible: Boolean = false,
    /**
     * 本会话已向用户展示过更新内容的版本号（无论来自启动提示还是「关于」弹窗）。
     * 根级启动提示据此去重：用户刚在手动弹窗里看到新版本，关闭后不应再被弹一次。
     */
    val promptedVersionCode: Int = 0,
)

sealed interface AppInstallResult {
    data object Started : AppInstallResult
    data object PermissionRequired : AppInstallResult
}

data class DismissedUpdatePrompt(
    val versionCode: Int,
    val dismissedAtMs: Long,
)

class AppUpdateManager(private val context: Context) {
    private val updatePreferences = context.getSharedPreferences("app_update_security", Context.MODE_PRIVATE)
    private val promptPreferences = context.getSharedPreferences("app_update_preferences", Context.MODE_PRIVATE)
    private val client = HttpClientProvider.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()

    fun lastSuccessfulCheckAtMs(): Long = promptPreferences.getLong(KEY_LAST_SUCCESS_CHECK_AT_MS, 0L)

    fun lastFailedCheckAtMs(): Long = promptPreferences.getLong(KEY_LAST_FAILED_CHECK_AT_MS, 0L)

    fun recordSuccessfulCheck(nowMs: Long = System.currentTimeMillis()) {
        promptPreferences.edit()
            .putLong(KEY_LAST_SUCCESS_CHECK_AT_MS, nowMs)
            .apply()
    }

    fun recordFailedCheck(nowMs: Long = System.currentTimeMillis()) {
        promptPreferences.edit()
            .putLong(KEY_LAST_FAILED_CHECK_AT_MS, nowMs)
            .apply()
    }

    fun dismissedPrompt(): DismissedUpdatePrompt? {
        val versionCode = promptPreferences.getInt(KEY_DISMISSED_VERSION_CODE, 0)
        val dismissedAtMs = promptPreferences.getLong(KEY_DISMISSED_AT_MS, 0L)
        if (versionCode <= 0 || dismissedAtMs <= 0L) return null
        return DismissedUpdatePrompt(versionCode = versionCode, dismissedAtMs = dismissedAtMs)
    }

    fun recordPromptDismissed(versionCode: Int, nowMs: Long = System.currentTimeMillis()) {
        promptPreferences.edit()
            .putInt(KEY_DISMISSED_VERSION_CODE, versionCode)
            .putLong(KEY_DISMISSED_AT_MS, nowMs)
            .apply()
    }

    fun clearDismissedPrompt() {
        promptPreferences.edit()
            .remove(KEY_DISMISSED_VERSION_CODE)
            .remove(KEY_DISMISSED_AT_MS)
            .apply()
    }

    fun cleanupInstalledUpdates() {
        val files = File(context.cacheDir, "updates").listFiles() ?: return
        val now = System.currentTimeMillis()
        files.forEach { file ->
            if (!file.isFile) return@forEach
            if (file.name.endsWith(".part")) {
                if (now - file.lastModified() > STALE_PART_MAX_AGE_MS) file.delete()
                return@forEach
            }
            val packageInfo = runCatching {
                context.packageManager.getPackageArchiveInfo(file.path, 0)
            }.getOrNull()
            if (packageInfo == null || packageInfo.longVersionCode <= BuildConfig.VERSION_CODE) {
                file.delete()
            }
        }
    }

    suspend fun fetchLatest(): AppUpdateInfo = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        manifestUrls().forEach { manifestUrl ->
            try {
                return@withContext fetchManifest(manifestUrl)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                lastError = error
            }
        }
        throw IOException("版本清单请求失败，主下载源和备用源均不可用", lastError)
    }

    suspend fun download(
        update: AppUpdateInfo,
        requireNewer: Boolean = true,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val updateDirectory = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(updateDirectory, "my-control-${update.versionName}.apk")
        if (target.isFile) {
            try {
                verifyDownloadedApk(update, target, requireNewer)
                currentCoroutineContext().ensureActive()
                onProgress(100)
                return@withContext target
            } catch (error: Throwable) {
                if (error is CancellationException || isAppUpdateSigningMismatch(error)) throw error
                target.delete()
            }
        }
        val requiredSpace = maxOf(update.apkSize * 2L, MIN_UPDATE_FREE_BYTES)
        if (updateDirectory.usableSpace < requiredSpace) {
            val requiredMb = ((requiredSpace + 1024L * 1024L - 1L) / (1024L * 1024L)).coerceAtLeast(1L)
            throw IOException("设备可用存储空间不足，请清理至少 $requiredMb MB 后重试")
        }
        val temporary = File(updateDirectory, "${target.name}.part")
        var lastError: Throwable? = null
        update.apkUrls.forEach { apkUrl ->
            try {
                downloadArtifact(apkUrl, update, temporary, onProgress)
                verifyDownloadedApk(update, temporary, requireNewer)
                if (target.exists()) target.delete()
                check(temporary.renameTo(target)) { "无法保存已验证的 APK" }
                onProgress(100)
                return@withContext target
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                lastError = error
                temporary.delete()
            }
        }
        throw IOException("APK 下载失败，主下载源和备用源均不可用", lastError)
    }

    suspend fun downloadArchive(update: AppUpdateInfo, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val existing = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "MY/my-control-${update.versionName}.apk",
            )
            if (existing.isFile) {
                try {
                    verifyDownloadedApk(update, existing, requireNewer = false)
                    currentCoroutineContext().ensureActive()
                    onProgress(100)
                    return@withContext existing
                } catch (error: Exception) {
                    if (error is CancellationException || isAppUpdateSigningMismatch(error)) throw error
                }
            }
            val fileName = if (existing.exists()) {
                "MY/my-control-${update.versionName}-${UUID.randomUUID()}.apk"
            } else {
                "MY/${existing.name}"
            }
            var lastError: Throwable? = null
            for (apkUrl in update.apkUrls) {
                try {
                    return@withContext downloadArchiveWithManager(apkUrl, update, fileName, onProgress)
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    lastError = error
                }
            }
            throw IOException("安装包下载失败，主下载源和备用源均不可用", lastError)
        }

    private suspend fun downloadArchiveWithManager(
        apkUrl: String,
        update: AppUpdateInfo,
        fileName: String,
        onProgress: (Int) -> Unit,
    ): File {
        currentCoroutineContext().ensureActive()
        val request = DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle("MY Control ${update.versionName}")
            .setDescription("正在下载历史安装包")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)

        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = manager.enqueue(request)
        val query = DownloadManager.Query().setFilterById(downloadId)
        var verified = false
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                manager.query(query).use { cursor ->
                    if (!cursor.moveToFirst()) throw IOException("系统下载任务已丢失")
                    val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val totalBytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val downloadedBytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    if (totalBytes > 0) onProgress(((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100))
                    when (status) {
                        DownloadManager.STATUS_SUCCESSFUL -> {
                            val localUri = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
                            val filePath = Uri.parse(localUri).path ?: throw IOException("系统下载地址无效")
                            val apkFile = verifyDownloadedApk(update, File(filePath), requireNewer = false)
                            currentCoroutineContext().ensureActive()
                            onProgress(100)
                            verified = true
                            return apkFile
                        }
                        DownloadManager.STATUS_FAILED -> {
                            val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                            throw IOException("系统下载失败（原因 $reason）")
                        }
                        else -> Unit
                    }
                }
                delay(500)
            }
        } finally {
            if (!verified) manager.remove(downloadId)
        }
    }

    private fun manifestUrls(): List<String> = listOf(
        BuildConfig.APP_UPDATE_MANIFEST_URL,
        BuildConfig.APP_UPDATE_MANIFEST_FALLBACK_URL,
    ).filter(String::isNotBlank).distinct()

    private fun fetchManifest(manifestUrl: String): AppUpdateInfo {
        val request = Request.Builder()
            .url(manifestUrl)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "MY-Control-Android/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("版本清单请求失败（HTTP ${response.code}）")
            val body = response.body ?: throw IOException("版本清单内容为空")
            val contentLength = body.contentLength()
            require(contentLength == -1L || contentLength in 1L..MAX_MANIFEST_BYTES) { "版本清单大小无效" }
            val source = body.source()
            require(!source.request(MAX_MANIFEST_BYTES + 1L)) { "版本清单大小无效" }
            val raw = source.readUtf8()
            require(raw.isNotBlank()) { "版本清单为空" }
            val signingInfo = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                ?: throw IOException("应用签名信息不可用")
            val trustedKeys = signingInfo.apkContentsSigners.map {
                CertificateFactory.getInstance("X.509").generateCertificate(it.toByteArray().inputStream()).publicKey
            }
            return synchronized(updateStateLock) {
                // Concurrent checks must never let an older response lower the remembered version.
                val minimumVersion = maxOf(BuildConfig.VERSION_CODE, updatePreferences.getInt("highest_seen_version", 0))
                verifySignedAppUpdateManifest(raw, trustedKeys, minimumVersion).also {
                    check(updatePreferences.edit().putInt("highest_seen_version", it.versionCode).commit()) { "无法保存更新安全状态" }
                }
            }
        }
    }

    private suspend fun downloadArtifact(
        apkUrl: String,
        update: AppUpdateInfo,
        temporary: File,
        onProgress: (Int) -> Unit,
    ) {
        val request = Request.Builder()
            .url(apkUrl)
            .header("Accept", "application/vnd.android.package-archive")
            .header("User-Agent", "MY-Control-Android/${BuildConfig.VERSION_NAME}")
            .build()
        val call = client.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("APK 下载失败（HTTP ${response.code}）")
                val body = response.body ?: throw IOException("APK 下载内容为空")
                body.byteStream().use { input ->
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        var lastProgress = -1
                        var lastEmitElapsed = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            require(total <= update.apkSize) { "APK 下载大小超过版本清单" }
                            output.write(buffer, 0, read)
                            val progress = ((total * 100L) / update.apkSize).toInt().coerceIn(0, 100)
                            val nowElapsed = SystemClock.elapsedRealtime()
                            if (progress != lastProgress &&
                                (progress == 100 || progress - lastProgress >= 2 || nowElapsed - lastEmitElapsed >= PROGRESS_THROTTLE_MS)
                            ) {
                                lastProgress = progress
                                lastEmitElapsed = nowElapsed
                                onProgress(progress)
                            }
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            call.cancel()
            throw cancelled
        }
    }

    fun install(apkFile: File): AppInstallResult {
        require(apkFile.isFile) { "待安装 APK 不存在" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return AppInstallResult.PermissionRequired
        }
        val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        return AppInstallResult.Started
    }

    fun openReleasesPage(url: String? = null) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url ?: BuildConfig.APP_RELEASES_URL)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    private fun verifyDownloadedApk(update: AppUpdateInfo, file: File, requireNewer: Boolean): File =
        verifyUpdateArtifact(
            update,
            file,
            packageIdentity(file),
            packageIdentity(context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)),
            requireNewer,
        )

    private fun packageIdentity(file: File): AppPackageIdentity {
        val packageInfo = context.packageManager.getPackageArchiveInfo(
            file.path,
            PackageManager.GET_SIGNING_CERTIFICATES,
        ) ?: throw IllegalArgumentException("APK 包信息无效")
        return packageIdentity(packageInfo)
    }

    private fun packageIdentity(packageInfo: android.content.pm.PackageInfo): AppPackageIdentity {
        val signingInfo = packageInfo.signingInfo ?: throw IllegalArgumentException("APK 签名信息缺失")
        val signers = signingInfo.apkContentsSigners
            .map { signature -> sha256(signature.toByteArray()) }
            .toSet()
        return AppPackageIdentity(packageInfo.packageName, packageInfo.longVersionCode, signers)
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString(separator = "") { byte -> "%02x".format(byte) }

    private companion object {
        val updateStateLock = Any()
        const val MAX_MANIFEST_BYTES = 512 * 1024
        const val MIN_UPDATE_FREE_BYTES = 64L * 1024L * 1024L
        const val STALE_PART_MAX_AGE_MS = 2L * 60L * 60L * 1000L
        const val PROGRESS_THROTTLE_MS = 80L
        const val KEY_LAST_SUCCESS_CHECK_AT_MS = "last_success_check_at_ms"
        const val KEY_LAST_FAILED_CHECK_AT_MS = "last_failed_check_at_ms"
        const val KEY_DISMISSED_VERSION_CODE = "dismissed_version_code"
        const val KEY_DISMISSED_AT_MS = "dismissed_at_ms"
    }
}
