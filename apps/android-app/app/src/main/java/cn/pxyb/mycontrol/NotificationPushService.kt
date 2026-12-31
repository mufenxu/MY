package cn.pxyb.mycontrol

import android.content.Context
import cn.pxyb.mycontrol.data.PlatformApi
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class NotificationPushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        // 推送只触发同步，正文和账号归属由当前登录会话确认。
        if (message.data["type"] == "inbox") OperationalSyncScheduler.runNow(this, pushOnly = true)
    }

    override fun onNewToken(token: String) {
        OperationalSyncScheduler.runNow(this, pushOnly = true, refreshPush = true)
    }
}

internal suspend fun registerPushDevice(context: Context, api: PlatformApi) = withContext(Dispatchers.IO) {
    val prefs = context.getSharedPreferences("app_notification_device", Context.MODE_PRIVATE)
    val id = synchronized(prefs) {
        prefs.getString("installation_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("installation_id", it).apply()
        }
    }
    val token = if (FirebaseApp.getApps(context).isEmpty()) "" else runCatching {
        Tasks.await(FirebaseMessaging.getInstance().token, 5, TimeUnit.SECONDS)
    }.getOrDefault("")
    api.notifications.registerDevice(id, token)
}
