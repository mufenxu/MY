package cn.pxyb.mycontrol

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.NetworkType
import androidx.work.ListenableWorker
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cn.pxyb.mycontrol.data.PlatformApi
import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.data.ResponseSnapshotStore
import cn.pxyb.mycontrol.data.SessionStore
import cn.pxyb.mycontrol.data.PersonalWorkspaceStore
import cn.pxyb.mycontrol.data.TodoRepository
import cn.pxyb.mycontrol.data.accountStorageScope
import cn.pxyb.mycontrol.data.mergeRemoteAlerts
import cn.pxyb.mycontrol.assistant.buildPersonalAssistantSnapshot
import cn.pxyb.mycontrol.assistant.buildGuardianAlerts
import cn.pxyb.mycontrol.widget.CourseWidgetProvider
import cn.pxyb.mycontrol.widget.MyControlWidgetProvider
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

class OperationalSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    private var syncFailed = false
    private var retryRequired = false

    override suspend fun doWork(): Result {
        MyControlWidgetProvider.refresh(applicationContext)
        CourseWidgetProvider.refresh(applicationContext)
        if (AppSessionLifecycle.isForeground) return Result.success()

        val container = (applicationContext as? MyControlApplication)?.container
        val sessionStore = container?.sessionStore ?: SessionStore(applicationContext)
        if (!sessionStore.hasSession() || sessionStore.isLockEnabled()) return Result.success()
        val session = sessionStore.captureRequestSession()
        val accountUsername = session.username ?: return Result.success()
        val api = container?.api ?: PlatformApi(sessionStore, ResponseSnapshotStore(applicationContext))
        val personalStore = PersonalWorkspaceStore(applicationContext).apply { setAccount(accountUsername) }
        val alertNotifier = AlertNotifier(applicationContext).apply { setAccount(accountUsername) }
        val syncPreferences = applicationContext.getSharedPreferences(OperationalSyncScheduler.PREFERENCES_NAME, Context.MODE_PRIVATE)
        val fullSyncKey = "full_sync_${session.accountScope}"
        val lastFullSync = syncPreferences.getLong(fullSyncKey, 0L)
        val now = System.currentTimeMillis()
        val fullSyncDue = inputData.getBoolean("force_full", false) || lastFullSync <= 0L ||
            lastFullSync > now || now - lastFullSync >= TimeUnit.HOURS.toMillis(1)

        val result = try {
            api.withRequestMetadata(allowCache = false) {
                sessionStore.withRequestSession(session) { }
                // 通知先独立同步，校园等服务暂不可用时仍可投递平台消息。
                optionalSync { flushNotificationMutations(api, personalStore) }
                if (inputData.getBoolean("refresh_push", false)) {
                    optionalSync { registerPushDevice(applicationContext, api) }
                }
                val remotePreference = optionalSync { api.notifications.preference() }
                val remoteNotifications = optionalSync { api.notifications.listAll() }
                if (remoteNotifications != null) {
                    val currentById = sessionStore.withRequestSession(session) {
                        personalStore.readAlerts().associateBy { it.id }
                    }
                    remoteNotifications.forEach { remote ->
                        val local = currentById[remote.id] ?: return@forEach
                        if (local.read && !remote.read) optionalSync { api.notifications.markRead(remote.id) }
                        val localSnooze = local.snoozedUntil
                        if (localSnooze != null && localSnooze != remote.snoozedUntil) {
                            optionalSync { api.notifications.snooze(remote.id, localSnooze) }
                        }
                    }
                    sessionStore.withRequestSession(session) {
                        val mergedAlerts = mergeRemoteAlerts(personalStore.readAlerts(), remoteNotifications)
                        personalStore.writeAlerts(mergedAlerts)
                        remotePreference?.let {
                            personalStore.writeAlertPreferences(personalStore.readAlertPreferences().copy(
                                remoteEnabled = it.enabled, quietHoursEnabled = it.quietHoursEnabled,
                                quietStartHour = it.quietStartHour, quietEndHour = it.quietEndHour,
                            ))
                        }
                        alertNotifier.evaluateRemote(mergedAlerts)
                    }
                }

                // 提醒、待办和课程保持 15 分钟同步；概要、设备和安全巡检每小时更新。
                if (inputData.getBoolean("push_only", false)) return@withRequestMetadata syncResult()
                val incidents = optionalSync { api.operations.incidents() }
                val tasks = optionalSync { api.operations.tasks().tasks }
                val syncedTodo = optionalSync { TodoRepository(applicationContext, api, sessionStore).sync(refresh = true).snapshot }
                val timetable = optionalSync { api.campus.campusTimetable() }
                val resources = optionalSync { api.workspace.resourceExpiries() }
                sessionStore.withRequestSession(session) {
                    if (incidents != null && tasks != null) alertNotifier.evaluate(incidents = incidents, tasks = tasks)
                    if (syncedTodo != null || timetable != null) {
                        alertNotifier.evaluatePersonal(syncedTodo ?: personalStore.readTodoSnapshot(), timetable)
                    }
                    if (resources != null) alertNotifier.evaluateResourceExpiries(resources)
                    if (timetable != null) CourseWidgetProvider.publish(applicationContext, timetable)
                    if (syncedTodo != null) PersonalReminderScheduler.schedule(applicationContext, accountUsername, syncedTodo, timetable)
                }
                if (!fullSyncDue) return@withRequestMetadata syncResult()

                val energySettings = cn.pxyb.mycontrol.ui.feature.campus.energy.EnergyStore(applicationContext, accountUsername)
                if (energySettings.read().optBoolean("enabled")) {
                    val month = java.time.YearMonth.now().toString()
                    val energy = optionalSync { api.campus.energyReport(month) }
                    if (energy != null) {
                        sessionStore.withRequestSession(session) { energySettings.record(energy, month) }
                        energySettings.notifyLowBalance(applicationContext, accountUsername,
                            energy.optJSONObject("wallet")?.optJSONObject("account")?.optString("remainingSum")?.let { cn.pxyb.mycontrol.ui.feature.campus.energy.energyNumber(it) }, api.campus)
                    }
                }
                val overview = optionalSync { api.operations.overview() }
                val iot = optionalSync { api.iot.dashboard(includeAutomations = false) }
                val backup = optionalSync { api.operations.backupQuality() }
                val security = optionalSync { api.auth.security() }
                sessionStore.withRequestSession(session) {
                    val assistant = if (timetable != null && syncedTodo != null && incidents != null &&
                        resources != null && backup != null && security != null && remoteNotifications != null
                    ) {
                        buildPersonalAssistantSnapshot(
                            timetable = timetable,
                            todos = syncedTodo,
                            incidents = incidents,
                            alerts = personalStore.readAlerts(),
                            resources = resources,
                            backup = backup,
                            security = security,
                        ).also { personalStore.writeAssistantSnapshot(it) }
                    } else {
                        personalStore.readAssistantSnapshot()
                    }
                    val guardianAlerts = buildGuardianAlerts(backup = backup, security = security)
                    personalStore.appendAlerts(guardianAlerts)
                    guardianAlerts.forEach { alertNotifier.notifyRecord(it) }
                    if (overview != null && incidents != null && iot != null) {
                        MyControlWidgetProvider.publish(
                            applicationContext,
                            overview,
                            incidents.filter { it.status != "resolved" },
                            iot,
                            assistant,
                            personalStore.readQuickScene(),
                        )
                    }
                    if (!syncFailed) syncPreferences.edit().putLong(fullSyncKey, System.currentTimeMillis()).apply()
                }
                syncResult()
            }.value
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            val transient = error is IOException || error is ApiException && error.status >= 500
            if (transient && runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        }
        OperationalSyncScheduler.recordResult(applicationContext, accountUsername, result)
        return result
    }

    private suspend fun <T> optionalSync(block: suspend () -> T): T? = try {
        block()
    } catch (error: Exception) {
        if (error is CancellationException || error is ApiException &&
            cn.pxyb.mycontrol.data.shouldInvalidatePlatformSession(error.status, error.code)) throw error
        syncFailed = true
        retryRequired = retryRequired || error is IOException || error is ApiException && error.status >= 500
        null
    }

    private fun syncResult(): Result = when {
        retryRequired && runAttemptCount < MAX_RETRY_ATTEMPTS -> Result.retry()
        syncFailed -> Result.failure()
        else -> Result.success()
    }

    private companion object {
        const val MAX_RETRY_ATTEMPTS = 3
    }
}

internal data class BackgroundSyncResult(val at: Long, val summary: String)

object OperationalSyncScheduler {
    internal const val PREFERENCES_NAME = "operational_sync"
    private const val WORK_NAME = "my-control-operational-sync"

    internal fun recordResult(context: Context, username: String, result: ListenableWorker.Result) {
        val account = accountStorageScope(username) ?: return
        val summary = when (result) {
            ListenableWorker.Result.success() -> "已完成"
            ListenableWorker.Result.retry() -> "等待重试"
            else -> "同步失败"
        }
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).edit()
            .putLong("last_sync_at:$account", System.currentTimeMillis())
            .putString("last_sync_result:$account", summary)
            .apply()
    }

    internal fun readLastResult(context: Context, username: String): BackgroundSyncResult? {
        val account = accountStorageScope(username) ?: return null
        val prefs = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        val summary = prefs.getString("last_sync_result:$account", null) ?: return null
        return BackgroundSyncResult(prefs.getLong("last_sync_at:$account", 0L), summary)
    }

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<OperationalSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun runNow(context: Context, pushOnly: Boolean = false, refreshPush: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<OperationalSyncWorker>()
            .setInputData(androidx.work.workDataOf("force_full" to !pushOnly, "push_only" to pushOnly, "refresh_push" to refreshPush))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            if (refreshPush) "$WORK_NAME-token" else if (pushOnly) "$WORK_NAME-push" else "$WORK_NAME-now",
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

}
