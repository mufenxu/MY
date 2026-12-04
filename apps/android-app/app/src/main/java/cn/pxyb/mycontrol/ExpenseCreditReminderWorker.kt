package cn.pxyb.mycontrol

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cn.pxyb.mycontrol.data.ExpenseLedgerSnapshot
import cn.pxyb.mycontrol.data.accountStorageScope
import cn.pxyb.mycontrol.data.creditBillRemaining
import cn.pxyb.mycontrol.data.parseExpenseDate
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

class ExpenseCreditReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val scope = inputData.getString("scope") ?: return Result.failure()
        val id = inputData.getString("billId") ?: return Result.failure()
        val due = parseExpenseDate(inputData.getString("dueDate").orEmpty()) ?: return Result.failure()
        val reminder = parseExpenseDate(inputData.getString("reminderDate").orEmpty()) ?: return Result.failure()
        val name = ExpenseCreditReminderScheduler.workName(scope, id, due, reminder)
        val container = (applicationContext as MyControlApplication).container
        val session = container.sessionStore.captureRequestSession()
        if (session.accountScope != scope || session.username == null || LocalDate.now() > due) return Result.success()

        // The device can lock the app's network credentials in the background.
        // A locally scheduled reminder still works with the last synchronized due date.
        if (session.credentials != null) {
            val snapshot = try {
                container.expenseLedgerRepository.readForReminder(scope)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (snapshot != null) {
                val bill = snapshot.settings.tracking?.creditBills?.firstOrNull { it.id == id }
                if (bill == null || bill.dueDate != due || bill.reminderDate() != reminder ||
                    snapshot.creditBillRemaining(bill) == 0L) return Result.success()
            }
        }
        return container.sessionStore.withRequestSession(session) {
            if (ExpenseCreditReminderScheduler.isScheduled(applicationContext, scope, name)) {
                AlertNotifier(applicationContext).apply { setAccount(session.username) }
                    .notifyCreditBill(id, due, reminder)
            }
            Result.success()
        }
    }
}

internal object ExpenseCreditReminderScheduler {
    private const val PREFERENCES = "expense_credit_reminder_schedule"

    fun workName(scope: String, id: String, due: LocalDate, reminder: LocalDate): String =
        "expense-credit:$scope:$id:$due:$reminder"

    fun isScheduled(context: Context, scope: String, work: String): Boolean =
        work in context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getStringSet(scope, emptySet()).orEmpty()

    @Synchronized
    fun schedule(context: Context, scope: String, snapshot: ExpenseLedgerSnapshot) {
        val now = ZonedDateTime.now()
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val previous = preferences.getStringSet(scope, emptySet()).orEmpty()
        val jobs = snapshot.settings.tracking?.creditBills.orEmpty().mapNotNull { bill ->
            val reminder = bill.reminderDate() ?: return@mapNotNull null
            if (bill.dueDate < now.toLocalDate() || snapshot.creditBillRemaining(bill) == 0L) return@mapNotNull null
            val trigger = reminder.atTime(9, 0).atZone(now.zone).toInstant().toEpochMilli()
            val work = OneTimeWorkRequestBuilder<ExpenseCreditReminderWorker>()
                .setInitialDelay((trigger - now.toInstant().toEpochMilli()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("scope" to scope, "billId" to bill.id, "dueDate" to bill.dueDate.toString(),
                    "reminderDate" to reminder.toString()))
                .build()
            workName(scope, bill.id, bill.dueDate, reminder) to work
        }
        if (previous.isEmpty() && jobs.isEmpty()) return
        val next = jobs.mapTo(HashSet()) { it.first }
        preferences.edit().putStringSet(scope, next).apply()
        val manager = WorkManager.getInstance(context)
        (previous - next).forEach { manager.cancelUniqueWork(it) }
        jobs.forEach { (name, request) -> manager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request) }
    }

    @Synchronized
    fun cancel(context: Context, username: String?) {
        val scope = accountStorageScope(username) ?: return
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val pending = preferences.getStringSet(scope, emptySet()).orEmpty()
        if (pending.isEmpty()) return
        preferences.edit().remove(scope).apply()
        val manager = WorkManager.getInstance(context)
        pending.forEach { manager.cancelUniqueWork(it) }
    }
}
