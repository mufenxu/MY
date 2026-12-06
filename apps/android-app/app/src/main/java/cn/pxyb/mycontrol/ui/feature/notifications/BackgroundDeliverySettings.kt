package cn.pxyb.mycontrol.ui.feature.notifications

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.pxyb.mycontrol.AlertNotifier
import cn.pxyb.mycontrol.BackgroundSyncResult
import cn.pxyb.mycontrol.OperationalSyncScheduler
import cn.pxyb.mycontrol.PersonalReminderScheduler
import cn.pxyb.mycontrol.PlannedPersonalReminder
import cn.pxyb.mycontrol.data.SessionStore
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class DeliveryDiagnostics(val nextReminder: PlannedPersonalReminder?, val syncResult: BackgroundSyncResult?)

@Composable
internal fun BackgroundDeliverySettings(username: String?, courseReminderMinutes: Int) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val manager = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    var unrestricted by remember { mutableStateOf(manager.isIgnoringBatteryOptimizations(context.packageName)) }
    var message by remember { mutableStateOf<String?>(null) }
    var testInProgress by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val formatter = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    val diagnostics by produceState<DeliveryDiagnostics?>(null, username, revision) {
        value = username?.let { account ->
            withContext(Dispatchers.IO) {
                DeliveryDiagnostics(
                    PersonalReminderScheduler.nextPlannedReminder(context, account),
                    OperationalSyncScheduler.readLastResult(context, account),
                )
            }
        }
    }
    DisposableEffect(owner, context) {
        val stores = listOf(PersonalReminderScheduler.PREFERENCES_NAME, OperationalSyncScheduler.PREFERENCES_NAME)
            .map { context.getSharedPreferences(it, Context.MODE_PRIVATE) }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        stores.forEach { it.registerOnSharedPreferenceChangeListener(listener) }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                unrestricted = manager.isIgnoringBatteryOptimizations(context.packageName)
                revision++
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            stores.forEach { it.unregisterOnSharedPreferenceChangeListener(listener) }
        }
    }
    fun open(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
                .onFailure { message = "请手动打开系统设置 → 应用管理 → MY，检查自启动与电池限制。" }
        }
    }
    AppPanel {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("后台提醒", style = MaterialTheme.typography.titleMedium)
            Text("课程提前 $courseReminderMinutes 分钟提醒，待办按各自设置的时间提醒。")
            Text("${if (unrestricted) "系统电池优化已豁免" else "系统电池优化仍可能限制后台运行"}。后台同步通常以 15 分钟为周期，系统可能延迟执行，本地提醒也不保证准点。")
            if (SessionStore(context).isLockEnabled()) Text("应用锁已开启：后台暂停网络同步，已保存到本机的课程和待办仍可安排本地提醒。", style = MaterialTheme.typography.bodySmall)
            diagnostics?.let { status ->
                val nextReminder = status.nextReminder?.let { "${formatter.format(Date(it.triggerAt))} · ${it.title}" } ?: "暂无未来计划"
                val lastSync = status.syncResult?.let { "${formatter.format(Date(it.at))} · ${it.summary}" } ?: "暂无记录"
                Text("下一条计划提醒 · $nextReminder", style = MaterialTheme.typography.bodySmall)
                Text("最近一次后台同步 · $lastSync", style = MaterialTheme.typography.bodySmall)
            }
            AppSecondaryButton("发送本机测试通知", enabled = !testInProgress, height = 40.dp, onClick = {
                testInProgress = true
                message = null
                scope.launch {
                    val posted = withContext(Dispatchers.IO) { AlertNotifier(context).postTestScheduleNotification() }
                    message = if (posted) "测试通知已交给系统，请查看通知栏。"
                    else "无法发送测试通知，请检查系统通知权限和「日程与提醒」通知类别。"
                    testInProgress = false
                }
            })
            if (Build.MANUFACTURER.equals("xiaomi", true) || Build.MANUFACTURER.equals("redmi", true)) {
                Text("小米手机：允许自启动，将省电策略设为“无限制”，并可在最近任务中锁定应用。强行停止应用后需手动打开才能恢复后台任务。")
                AppSecondaryButton("打开自启动设置", height = 40.dp, onClick = {
                    open(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")))
                })
            }
            AppSecondaryButton("查看电池优化设置", height = 40.dp, onClick = { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) })
            AppSecondaryButton("打开应用系统设置", height = 40.dp, onClick = { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) })
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
