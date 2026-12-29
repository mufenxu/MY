package cn.pxyb.mycontrol.data

import android.content.Context
import cn.pxyb.mycontrol.core.security.EncryptedPreferenceCodec

/**
 * AI 助手对话历史的账号隔离存储。
 *
 * 与工作台其它本机数据一致，历史内容经 Android Keystore AES-GCM 加密后落盘，
 * 并按账号哈希分键，切换账号或退出后不会串号。对话 JSON 的序列化由控制器负责。
 */
class AssistantHistoryStore(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val codec = EncryptedPreferenceCodec(preferences, KEY_ALIAS)

    fun read(username: String?): String? = scopedStorageKey(username, KEY_HISTORY)?.let(codec::read)

    fun write(username: String?, value: String) {
        val key = scopedStorageKey(username, KEY_HISTORY) ?: return
        codec.write(key, value)
    }

    fun clear(username: String?) {
        val key = scopedStorageKey(username, KEY_HISTORY) ?: return
        preferences.edit().remove(key).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "assistant_history"
        const val KEY_ALIAS = "mycontrol_assistant_history_key"
        const val KEY_HISTORY = "conversations_v1"
    }
}
