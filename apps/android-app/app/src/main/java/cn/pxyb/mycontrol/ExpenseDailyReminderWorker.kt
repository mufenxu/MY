package cn.pxyb.mycontrol

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cn.pxyb.mycontrol.data.ExpenseDailyReminderConfig
import cn.pxyb.mycontrol.data.accountStorageScope
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

class ExpenseDailyReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val scope = inputData.getString("scope") ?: return Result.failure()
        val container = (applicationContext as MyControlApplication).container
        val session = container.sessionStore.captureRequestSession()
        if (session.accountScope != scope || session.username == null) return Result.success()

        val config = container.expenseLedgerStore.readDailyReminder(session.username)
        if (!config.enabled) return Result.success()

        val today = LocalDate.now()
        var recordedToday = false
        if (session.credentials != null) {
            val snapshot = try {
                container.expenseLedgerRepository.readForReminder(scope)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (snapshot != null) {
                recordedToday = snapshot.entries.any { !it.kind.accountOnly && it.date == today }
            }
        }

        if (!recordedToday) {
            container.sessionStore.withRequestSession(session) {
                AlertNotifier(applicationContext).apply { setAccount(session.username) }
                    .notifyDailyExpenseReminder(today)
            }
        }

        ExpenseDailyReminderScheduler.scheduleNext(applicationContext, session.username, config, forceTomorrow = true)
        return Result.success()
    }
}

internal object ExpenseDailyReminderScheduler {
    private fun workName(scope: String): String = "expense-daily-reminder:$scope"

    @Synchronized
    fun scheduleNext(
        context: Context,
        username: String?,
        config: ExpenseDailyReminderConfig,
        forceTomorrow: Boolean = false,
    ) {
        val scope = accountStorageScope(username) ?: return
        val manager = WorkManager.getInstance(context)
        val name = workName(scope)
        if (!config.enabled) {
            manager.cancelUniqueWork(name)
            return
        }
        val now = ZonedDateTime.now()
        val targetTime = LocalTime.of(config.hour.coerceIn(0, 23), config.minute.coerceIn(0, 59))
        var nextTrigger = now.toLocalDate().atTime(targetTime).atZone(now.zone)
        if (forceTomorrow || !nextTrigger.isAfter(now)) {
            nextTrigger = nextTrigger.plusDays(1)
        }
        val delayMs = (nextTrigger.toInstant().toEpochMilli() - now.toInstant().toEpochMilli()).coerceAtLeast(1_000L)
        val request = OneTimeWorkRequestBuilder<ExpenseDailyReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("scope" to scope))
            .build()
        manager.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request)
    }

    @Synchronized
    fun cancel(context: Context, username: String?) {
        val scope = accountStorageScope(username) ?: return
        WorkManager.getInstance(context).cancelUniqueWork(workName(scope))
    }
}
