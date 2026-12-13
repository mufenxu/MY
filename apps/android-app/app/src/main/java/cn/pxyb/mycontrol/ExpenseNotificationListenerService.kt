package cn.pxyb.mycontrol

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import cn.pxyb.mycontrol.data.ExpenseLedgerStore
import cn.pxyb.mycontrol.data.SessionStore
import cn.pxyb.mycontrol.data.accountStorageScope
import cn.pxyb.mycontrol.data.parsePaymentNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ExpenseNotificationListenerService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotification = sbn ?: return
        val sourcePackage = statusBarNotification.packageName ?: return
        if (sourcePackage == packageName) return
        val notification = statusBarNotification.notification ?: return
        val flags = notification.flags
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        // 在通知回调线程仅提取纯文本载荷，避免跨线程持有系统 StatusBarNotification 且零磁盘/Keystore IO。
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val text = bigText?.takeIf(String::isNotBlank)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val postTime = statusBarNotification.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        val appContext = applicationContext

        serviceScope.launch {
            runCatching {
                val container = (appContext as? MyControlApplication)?.container
                val sessionStore = container?.sessionStore ?: SessionStore(appContext)
                val username = sessionStore.readActiveUsername() ?: return@launch
                val store = container?.expenseLedgerStore ?: ExpenseLedgerStore(appContext)
                val config = store.readAutoCaptureConfig(username)
                if (!config.enabled) return@launch

                val candidate = parsePaymentNotification(
                    packageName = sourcePackage,
                    title = title,
                    text = text,
                    subText = subText,
                    config = config,
                    nowMillis = postTime,
                ) ?: return@launch

                if (!store.appendCapturedExpense(username, candidate)) return@launch
                AlertNotifier(appContext).apply { setAccount(username) }.notifyExpenseCapture(candidate)
            }
        }
    }
}

internal fun hasNotificationListenerPermission(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
    if (flat.isBlank()) return false
    val expected = ComponentName(context, ExpenseNotificationListenerService::class.java)
    return flat.split(':').any { raw ->
        ComponentName.unflattenFromString(raw.trim()) == expected
    }
}

internal fun expenseCaptureNotificationId(accountScope: String, captureId: String): Int =
    ("expense-capture:$accountScope:$captureId").hashCode()

internal fun cancelExpenseCaptureNotification(context: Context, username: String?, captureId: String) {
    val scope = accountStorageScope(username) ?: return
    val id = expenseCaptureNotificationId(scope, captureId)
    context.getSystemService(NotificationManager::class.java)?.cancel(id)
    cancelEmptyNotificationGroupSummaries(context, id)
}
