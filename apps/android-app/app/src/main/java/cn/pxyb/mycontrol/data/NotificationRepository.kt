package cn.pxyb.mycontrol.data

import android.os.Build
import cn.pxyb.mycontrol.BuildConfig
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 通知域数据访问：应用通知分页、状态变更、通知偏好设置与轮询设备注册。
 */
class NotificationRepository internal constructor(private val http: PlatformHttpClient) {

    suspend fun list(
        limit: Int = 50,
        cursor: String? = null,
        unreadOnly: Boolean = false,
    ): AppNotificationPage = withContext(Dispatchers.IO) {
        val query = buildList {
            add("limit=${limit.coerceIn(1, 100)}")
            cursor?.takeIf(String::isNotBlank)?.let { add("cursor=${encodePath(it)}") }
            if (unreadOnly) add("unreadOnly=true")
        }.joinToString("&")
        http.execute("/api/app/notifications?$query").json.toAppNotificationPage()
    }

    suspend fun listAll(maxItems: Int = 200): List<AppAlertRecord> = withContext(Dispatchers.IO) {
        val result = mutableListOf<AppAlertRecord>()
        var cursor: String? = null
        repeat(3) {
            val page = list(limit = 100, cursor = cursor)
            result += page.items
            if (result.size >= maxItems || page.nextCursor == null) return@withContext result.take(maxItems)
            cursor = page.nextCursor
        }
        result.take(maxItems)
    }

    suspend fun markRead(id: String) = withContext(Dispatchers.IO) {
        http.execute("/api/app/notifications/${encodePath(id)}/read", "POST", JSONObject())
        Unit
    }

    suspend fun markUnread(id: String) = withContext(Dispatchers.IO) {
        http.execute("/api/app/notifications/${encodePath(id)}/unread", "POST", JSONObject())
        Unit
    }

    suspend fun snooze(id: String, snoozedUntilMillis: Long) = withContext(Dispatchers.IO) {
        http.execute(
            "/api/app/notifications/${encodePath(id)}/snooze",
            "POST",
            JSONObject().put("snoozedUntil", Instant.ofEpochMilli(snoozedUntilMillis).toString()),
        )
        Unit
    }

    suspend fun archive(id: String) = withContext(Dispatchers.IO) {
        http.execute("/api/app/notifications/${encodePath(id)}", "DELETE")
        Unit
    }

    suspend fun markAllRead() = withContext(Dispatchers.IO) {
        http.execute("/api/app/notifications/read-all", "POST", JSONObject())
        Unit
    }

    suspend fun clearRead() = withContext(Dispatchers.IO) {
        http.execute("/api/app/notifications/clear-read", "POST", JSONObject())
        Unit
    }

    suspend fun preference(): AppNotificationPreference = withContext(Dispatchers.IO) {
        http.execute("/api/app/preferences").json
            .optJSONObject("preference")
            ?.toAppNotificationPreference()
            ?: AppNotificationPreference()
    }

    suspend fun savePreference(preference: AppNotificationPreference) = withContext(Dispatchers.IO) {
        http.execute(
            "/api/app/preferences",
            "PUT",
            JSONObject()
                .put("enabled", preference.enabled)
                .put(
                    "quietHours",
                    JSONObject()
                        .put("enabled", preference.quietHoursEnabled)
                        .put("startHour", preference.quietStartHour)
                        .put("endHour", preference.quietEndHour),
                )
                .put("timezoneOffsetMinutes", preference.timezoneOffsetMinutes),
        )
        Unit
    }

    suspend fun registerDevice(installationId: String, token: String = "") = withContext(Dispatchers.IO) {
        http.execute(
            "/api/app/devices",
            "POST",
            JSONObject()
                .put("installationId", installationId)
                .put("provider", if (token.isBlank()) "poll" else "fcm")
                .put("token", token)
                .put("appVersion", BuildConfig.VERSION_NAME)
                .put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}".trim()),
        )
        Unit
    }
}
