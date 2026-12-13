package cn.pxyb.mycontrol.core.security

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 基于 Android Keystore 的 AES-GCM 加密偏好编解码器。
 * 密钥只保存在设备安全硬件/Keystore 中，值以 "enc:v1:" 前缀落盘。
 * 进程内缓存 SecretKey 句柄以消除高频 Keystore.load() 开销，异常时自动刷新重试。
 */
class EncryptedPreferenceCodec(
    private val preferences: SharedPreferences,
    private val keyAlias: String,
) {
    /**
     * 读取并顺手迁移旧明文：迁移失败立即删除明文并记录。
     *
     * 旧行为是迁移失败时静默返回明文——明文会永久留在磁盘上，加密编解码器
     * 等于留下不加密的后门。当前所有使用方存的都是可重建的缓存/快照数据
     * （响应快照、学习日志、待办来源等），删除明文后下次请求自然重建，
     * 符合本类的加密契约。
     */
    fun read(key: String): String? = synchronized(ioLock) {
        val stored = preferences.getString(key, null) ?: return@synchronized null
        if (stored.startsWith(PREFIX)) return@synchronized decrypt(stored)

        val migrated = runCatching { encrypt(stored) }.getOrElse { error ->
            android.util.Log.e(TAG, "加密迁移失败，删除明文 key=$key", error)
            preferences.edit().remove(key).apply()
            return@synchronized null
        }
        preferences.edit().putString(key, migrated).apply()
        stored
    }

    fun write(key: String, value: String) = synchronized(ioLock) {
        preferences.edit().putString(key, encrypt(value)).apply()
    }

    fun commit(values: Map<String, String>): Boolean = synchronized(ioLock) {
        val previous = values.keys.associateWith { preferences.getString(it, null) }
        val editor = preferences.edit()
        for ((key, value) in values) editor.putString(key, encrypt(value))
        if (editor.commit()) return@synchronized true

        // commit 失败时 SharedPreferences 已更新内存，恢复旧值以免未保存的变更被下一次同步读到。
        val rollback = preferences.edit()
        for ((key, value) in previous) rollback.putString(key, value)
        rollback.apply()
        false
    }

    /** 加密原始字节数组，返回 [12 字节随机 IV + AES-GCM 密文]，供大体积加密文件存储复用。 */
    fun encryptBytes(plain: ByteArray): ByteArray = withKeyRetry { key ->
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.iv + cipher.doFinal(plain)
    }

    /** 解密 [encryptBytes] 生成的二进制载荷；密钥不匹配或内容损坏时返回 null。 */
    fun decryptBytes(payload: ByteArray): ByteArray? = runCatching {
        require(payload.size > IV_SIZE)
        withKeyRetry { key ->
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(128, payload, 0, IV_SIZE),
            )
            cipher.doFinal(payload, IV_SIZE, payload.size - IV_SIZE)
        }
    }.getOrNull()

    private fun encrypt(value: String): String {
        val encrypted = encryptBytes(value.toByteArray(StandardCharsets.UTF_8))
        return PREFIX + Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String? = runCatching {
        val bytes = Base64.decode(value.removePrefix(PREFIX), Base64.NO_WRAP)
        decryptBytes(bytes)?.let { String(it, StandardCharsets.UTF_8) }
    }.getOrNull()

    private inline fun <T> withKeyRetry(action: (SecretKey) -> T): T {
        val firstKey = getOrCreateKey()
        return try {
            action(firstKey)
        } catch (error: GeneralSecurityException) {
            // 仅在首次拿到的是旧缓存句柄时清缓存重试一次，避免 Keystore 状态更新后假死。
            keyCache.remove(keyAlias, firstKey)
            action(getOrCreateKey())
        }
    }

    private fun getOrCreateKey(): SecretKey {
        keyCache[keyAlias]?.let { return it }
        return synchronized(keyLock) {
            keyCache[keyAlias]?.let { return@synchronized it }
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val key = (keyStore.getKey(keyAlias, null) as? SecretKey)
                ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
                    init(
                        KeyGenParameterSpec.Builder(
                            keyAlias,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setRandomizedEncryptionRequired(true)
                            .build(),
                    )
                    generateKey()
                }
            keyCache[keyAlias] = key
            key
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val PREFIX = "enc:v1:"
        const val TAG = "EncryptedPreferenceCodec"
        val keyLock = Any()
        val ioLock = Any()
        val keyCache = ConcurrentHashMap<String, SecretKey>()
    }
}
