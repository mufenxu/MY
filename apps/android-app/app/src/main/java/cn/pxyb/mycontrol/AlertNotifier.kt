package cn.pxyb.mycontrol

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cn.pxyb.mycontrol.assistant.DailyBriefPeriod
import cn.pxyb.mycontrol.assistant.PersonalAssistantSnapshot
import cn.pxyb.mycontrol.assistant.shouldSuppressNotification
import cn.pxyb.mycontrol.data.ExpenseCaptureCandidate
import cn.pxyb.mycontrol.data.IncidentInfo
import cn.pxyb.mycontrol.data.defaultExpenseCategories
import cn.pxyb.mycontrol.data.additionalDefaultExpenseCategories
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.AppAlertRecord
import cn.pxyb.mycontrol.data.NotificationKind
import cn.pxyb.mycontrol.data.PersonalWorkspaceStore
import cn.pxyb.mycontrol.data.CampusTimetable
import cn.pxyb.mycontrol.data.TodoSnapshot
import cn.pxyb.mycontrol.data.ResourceExpiry
import cn.pxyb.mycontrol.data.PlatformTask
import cn.pxyb.mycontrol.data.SessionStore
import cn.pxyb.mycontrol.data.accountStorageScope
import cn.pxyb.mycontrol.data.isHighPriority
import cn.pxyb.mycontrol.data.kind
import cn.pxyb.mycontrol.data.REMOTE_OWNED_REMINDER_PREFIXES
import java.time.LocalTime
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class AlertNotifier(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val personalStore = PersonalWorkspaceStore(appContext)
    @Volatile private var accountScope: String? = null
    @Volatile private var accountUsername: String? = null

    init {
        val sessionStore = (appContext as? MyControlApplication)?.container?.sessionStore ?: SessionStore(appContext)
        setAccount(sessionStore.readActiveUsername())
    }

    fun setAccount(username: String?) {
        accountUsername = username?.trim()?.takeIf(String::isNotEmpty)
        accountScope = accountStorageScope(username)
        personalStore.setAccount(username)
    }

    fun ensureChannel() {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_ID, "重要告警", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "系统异常与需要立即处理的告警"
                    enableVibration(true)
                },
                NotificationChannel(CHANNEL_TASKS, "任务与待办", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "任务待办、审批与运维进度"
                },
                NotificationChannel(CHANNEL_SCHEDULE, "日程与提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "课程、资源到期与日程提醒"
                },
                NotificationChannel(CHANNEL_DEVICES, "设备消息", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "IoT 设备上下线与自动化事件"
                },
                NotificationChannel(CHANNEL_SECURITY, "安全提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "登录、会话与安全状态变更"
                },
                NotificationChannel(MESSAGE_CHANNEL_ID, "一般通知", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "其他系统消息与日常更新"
                },
            ),
        )
    }

    private fun channelIdFor(kind: NotificationKind, critical: Boolean): String = when {
        critical || kind == NotificationKind.Alert -> CHANNEL_ID
        kind == NotificationKind.Task -> CHANNEL_TASKS
        kind == NotificationKind.Schedule -> CHANNEL_SCHEDULE
        kind == NotificationKind.Device -> CHANNEL_DEVICES
        kind == NotificationKind.Security -> CHANNEL_SECURITY
        else -> MESSAGE_CHANNEL_ID
    }

    /** 记录服务端已投递的提醒命名空间，用于抑制本地重复提醒。 */
    private fun markRemoteReminderSeen(category: String) = synchronized(alertLock) {
        val prefix = REMOTE_OWNED_REMINDER_PREFIXES.firstOrNull { category.startsWith(it, ignoreCase = true) } ?: return@synchronized
        val key = scopedKey(KEY_REMOTE_REMINDER_SEEN)
        val entries = preferences.getStringSet(key, emptySet()).orEmpty()
            .filterNot { it.substringBefore('|') == prefix }
            .toMutableSet()
        entries.add("$prefix|${System.currentTimeMillis()}")
        preferences.edit().putStringSet(key, entries).apply()
    }

    /** 服务端在窗口期内已投递过该命名空间的提醒时，本地不再重复生成。 */
    private fun handledRemotely(prefix: String, windowMillis: Long = REMOTE_REMINDER_WINDOW_MS): Boolean = synchronized(alertLock) {
        val now = System.currentTimeMillis()
        preferences.getStringSet(scopedKey(KEY_REMOTE_REMINDER_SEEN), emptySet()).orEmpty().any { entry ->
            if (entry.substringBefore('|') != prefix) return@any false
            val at = entry.substringAfter('|', "").toLongOrNull() ?: return@any false
            now - at in 0..windowMillis
        }
    }

    fun evaluate(
        incidents: List<IncidentInfo>,
        tasks: List<PlatformTask>,
        seedOnly: Boolean = false,
    ) {
        if (accountScope == null) return
        ensureChannel()
        val incidentsKey = scopedKey(KEY_SEEN_INCIDENTS)
        val tasksKey = scopedKey(KEY_SEEN_TASKS)
        val hasSeenIncidents = preferences.contains(incidentsKey)
        val hasSeenTasks = preferences.contains(tasksKey)

        val seenIncidents = preferences.getStringSet(incidentsKey, emptySet()).orEmpty().toMutableSet()
        val seenTasks = preferences.getStringSet(tasksKey, emptySet()).orEmpty().toMutableSet()

        val critical = incidents.filter {
            it.status != "resolved" && it.severity.equals("critical", ignoreCase = true)
        }
        val actionable = tasks.filter { it.status == "action_required" || it.status == "failed" }

        // 初次加载/重新安装建立基线，或者 seedOnly 阶段：只记录基线 ID，不产生任何历史虚假通知
        if (!hasSeenIncidents || !hasSeenTasks || seedOnly) {
            seenIncidents.addAll(critical.map { it.id })
            seenTasks.addAll(actionable.map { it.id })
            preferences.edit()
                .putStringSet(incidentsKey, seenIncidents)
                .putStringSet(tasksKey, seenTasks)
                .apply()
            return
        }

        val newCritical = critical.filter { it.id !in seenIncidents }
        val generated = buildList {
            newCritical.forEach { incident ->
                add(
                    AppAlertRecord(
                        id = "incident:${incident.id}:${incident.updatedAt.orEmpty()}",
                        type = "incident",
                        sourceId = incident.id,
                        title = "系统异常：${incident.title}",
                        body = listOfNotNull(
                            incident.serviceId?.takeIf(String::isNotBlank),
                            incident.description.takeIf(String::isNotBlank),
                        ).joinToString(" · ").ifBlank { "请尽快确认并处理" },
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }

        if (generated.isNotEmpty()) {
            personalStore.appendAlerts(generated)
            generated.take(3).forEach(::notifyRecord)
        }

        seenIncidents.clear()
        seenIncidents.addAll(critical.map { it.id })
        seenTasks.clear()
        seenTasks.addAll(actionable.map { it.id })
        preferences.edit()
            .putStringSet(incidentsKey, seenIncidents)
            .putStringSet(tasksKey, seenTasks)
            .apply()
    }

    fun clear() {
        PersonalReminderScheduler.cancel(appContext, accountUsername)
        ResourceExpiryReminderScheduler.cancel(appContext, accountUsername)
        ExpenseCreditReminderScheduler.cancel(appContext, accountUsername)
        DailyBriefScheduler.cancel(appContext, accountUsername)
        SnoozedAlertScheduler.cancel(appContext, accountUsername)
        accountScope?.let { scope ->
            val prefix = "account_${scope}_"
            preferences.edit().apply {
                preferences.all.keys.filter { it.startsWith(prefix) }.forEach(::remove)
            }.apply()
        }
        NotificationManagerCompat.from(appContext).cancelAll()
    }

    private fun scopedKey(base: String): String = "account_${requireNotNull(accountScope)}_$base"

    fun evaluatePersonal(todos: TodoSnapshot, timetable: CampusTimetable?) {
        ensureChannel()
        val now = System.currentTimeMillis()
        val existingIds = personalStore.readAlerts().mapTo(mutableSetOf(), AppAlertRecord::id)
        val generated = buildList {
            // 服务端已下发待办提醒时不再本地重复生成，避免同一件事出现两条通知。
            if (!handledRemotely(REMOTE_TODO_PREFIX)) {
                todos.tasks.filter { task ->
                    !task.completed && task.reminderStatus != "dismissed" && task.reminderAt?.let { it <= now } == true
                }.forEach { task ->
                    val id = "todo:${task.id}:${task.reminderAt}"
                    if (id !in existingIds) {
                        add(AppAlertRecord(id, "todo", task.id, "待办提醒：${task.title}", todoReminderBody(task.dueAt), now))
                    }
                }
            }

            if (!handledRemotely(REMOTE_COURSE_PREFIX)) {
                val week = Regex("第(\\d+)周").find(timetable?.currentCalendarText.orEmpty())
                    ?.groupValues?.getOrNull(1)?.toIntOrNull()
                val today = LocalDate.now()
                // 与定时提醒用同一个提前量，否则后台同步会抢在设定时间之前把提醒发出去。
                val noticeWindowMillis = personalStore.readAlertPreferences().courseReminderMinutes * 60_000L
                timetable?.courses.orEmpty().filter { course ->
                    course.day == today.dayOfWeek.value && (week == null || course.weeks.isEmpty() || week in course.weeks)
                }.forEach { course ->
                    val start = parseCourseStart(today, course.timeRange) ?: return@forEach
                    if (now in (start - noticeWindowMillis)..start) {
                        val id = "course:$today:${course.id}"
                        if (id !in existingIds) {
                            add(
                                AppAlertRecord(
                                    id = id,
                                    type = "course",
                                    sourceId = course.id,
                                    title = "课程即将开始：${course.courseName}",
                                    body = listOf(course.timeRange, course.location).filter(String::isNotBlank).joinToString(" · "),
                                    createdAt = now,
                                ),
                            )
                        }
                    }
                }
            }
        }
        personalStore.appendAlerts(generated)
        generated.take(3).forEach(::notifyRecord)
    }

    fun notifyRecord(alert: AppAlertRecord): Boolean {
        val sessionStore = (appContext as? MyControlApplication)?.container?.sessionStore ?: SessionStore(appContext)
        val session = sessionStore.captureRequestSession()
        if (accountScope == null || session.accountScope != accountScope) return false
        return sessionStore.withRequestSession(session) {
            if (alert.read || alert.snoozedUntil?.let { it > System.currentTimeMillis() } == true) return@withRequestSession false
            if (alert.origin == "remote" && !personalStore.readAlertPreferences().remoteEnabled) return@withRequestSession false
            val alertKind = alert.kind()
            val critical = alert.isHighPriority() || alertKind == NotificationKind.Alert
            if (isSuppressed(alert.type, critical)) return@withRequestSession false
            val destination = when {
                alertKind == NotificationKind.Schedule -> "today"
                alertKind == NotificationKind.Task && alert.type != "task" -> "today"
                else -> "notifications"
            }
            val intent = DeepLinks.openIntent(appContext, destination = destination)
            val channelId = channelIdFor(alertKind, critical)
            ensureChannel()
            val posted = notify(
                notificationId = PERSONAL_BASE + alert.id.hashCode(),
                title = alert.title,
                body = alert.body,
                intent = intent,
                channelId = channelId,
                alert = alert,
            )
            if (posted && alert.origin == "remote") {
                markRemoteSeen(alert.id)
            }
            posted
        }
    }

    internal fun postTestScheduleNotification(): Boolean {
        ensureChannel()
        return notify(
            notificationId = TEST_SCHEDULE_ID,
            title = "本机提醒测试",
            body = "这是一条测试通知，用于检查「日程与提醒」通知类别。",
            intent = DeepLinks.openIntent(appContext, destination = "today"),
            channelId = CHANNEL_SCHEDULE,
        )
    }

    fun notifyScheduledPersonal(alert: AppAlertRecord) {
        val existing = personalStore.readAlerts()
        if (existing.any { it.id == alert.id }) return
        if (existing.any { it.origin == "remote" && isSamePersonalReminder(alert, it) }) return
        personalStore.appendAlerts(listOf(alert))
        notifyRecord(alert)
    }

    fun evaluateRemote(alerts: List<AppAlertRecord>) {
        if (accountScope == null) return
        ensureChannel()
        alerts.filter { it.origin == "remote" }.forEach { markRemoteReminderSeen(it.type) }
        val seen = readRemoteSeenIds().toMutableSet()
        val unread = alerts.filter { it.origin == "remote" && !it.read && it.id !in seen }
        var posted = 0
        for (alert in unread) {
            if (alerts.any { it.origin == "local" && isSamePersonalReminder(it, alert) }) {
                markRemoteSeen(alert.id)
                continue
            }
            if (notifyRecord(alert) && ++posted >= 3) break
        }
    }

    fun notifyDailyBrief(snapshot: PersonalAssistantSnapshot, period: DailyBriefPeriod): Boolean {
        val date = LocalDate.now()
        val alert = AppAlertRecord(
            id = "daily:${period.name.lowercase()}:$date",
            type = "daily",
            sourceId = period.name,
            title = if (period == DailyBriefPeriod.Morning) "早上好，今天这样安排" else "今晚收尾提醒",
            body = if (period == DailyBriefPeriod.Morning) snapshot.morningBrief else snapshot.eveningBrief,
            createdAt = System.currentTimeMillis(),
        )
        personalStore.appendAlerts(listOf(alert))
        return notifyRecord(alert)
    }

    fun evaluateResourceExpiries(resources: List<ResourceExpiry>) {
        resources.forEach(::notifyResourceExpiry)
        ResourceExpiryReminderScheduler.schedule(appContext, accountUsername, resources)
    }

    fun notifyResourceExpiry(resource: ResourceExpiry): Boolean {
        if (accountScope == null) return false
        ensureChannel()
        if (handledRemotely(REMOTE_RESOURCE_PREFIX)) return true
        val expiresAt = runCatching { LocalDate.parse(resource.expiresAt) }.getOrNull() ?: return true
        val days = ChronoUnit.DAYS.between(LocalDate.now(), expiresAt).toInt()
        if (days > resource.advanceNoticeDays.coerceAtLeast(0)) return true
        val id = "resource:${resource.id}:${resource.expiresAt}"
        val alert = AppAlertRecord(
            id = id,
            type = "resource",
            sourceId = resource.id,
            title = if (days < 0) "资源已过期：${resource.name}" else "资源即将到期：${resource.name}",
            body = when {
                days < 0 -> "已过期 ${-days} 天"
                days == 0 -> "今天到期"
                else -> "$days 天后到期"
            },
            createdAt = System.currentTimeMillis(),
        )
        val existingIds = personalStore.readAlerts().mapTo(mutableSetOf(), AppAlertRecord::id)
        if (id !in existingIds) personalStore.appendAlerts(listOf(alert))
        val postedIds = preferences.getStringSet(scopedKey(KEY_POSTED_RESOURCES), emptySet()).orEmpty().toMutableSet()
        if (id in postedIds) return true
        if (!notifyRecord(alert)) return false
        postedIds.add(id)
        preferences.edit()
            .putStringSet(scopedKey(KEY_POSTED_RESOURCES), postedIds.toList().takeLast(200).toSet())
            .apply()
        return true
    }

    internal fun notifyCreditBill(id: String, due: LocalDate, reminder: LocalDate) {
        if (accountScope == null || isSuppressed("credit_bill", false)) return
        val key = scopedKey("posted_credit_bills")
        val token = "$id:$due:$reminder"
        val posted = preferences.getStringSet(key, emptySet()).orEmpty()
        if (token in posted) return
        ensureChannel()
        if (notify(
            notificationId = ("expense-credit:${accountScope}:$token").hashCode(),
            title = "信用卡还款提醒",
            body = "还款日 $due，请到记账中核对账单。",
            intent = DeepLinks.openIntent(appContext, tab = cn.pxyb.mycontrol.ui.navigation.MainTab.Overview),
            channelId = CHANNEL_SCHEDULE,
        )) {
            preferences.edit().putStringSet(key, (posted + token).toList().takeLast(200).toSet()).apply()
        }
    }

    internal fun notifyDailyExpenseReminder(date: LocalDate) {
        if (accountScope == null || isSuppressed("expense_daily_reminder", false)) return
        val key = scopedKey("posted_expense_daily_reminders")
        val token = date.toString()
        val posted = preferences.getStringSet(key, emptySet()).orEmpty()
        if (token in posted) return
        ensureChannel()
        if (notify(
            notificationId = ("expense-daily:${accountScope}:$token").hashCode(),
            title = "今天还没有记账",
            body = "趁着还没忘记，花 5 秒记下今天的收支吧。",
            intent = DeepLinks.openIntent(appContext, destination = DeepLinks.DESTINATION_EXPENSE_RECORD),
            channelId = CHANNEL_SCHEDULE,
        )) {
            preferences.edit().putStringSet(key, (posted + token).toList().takeLast(60).toSet()).apply()
        }
    }

    internal fun notifyExpenseCapture(candidate: ExpenseCaptureCandidate): Boolean {
        val scope = accountScope ?: return false
        ensureChannel()
        val notificationId = expenseCaptureNotificationId(scope, candidate.id)
        val amountText = "¥${formatExpenseAmount(candidate.amountCents)}"
        val categoryName = (defaultExpenseCategories + additionalDefaultExpenseCategories)
            .firstOrNull { it.id == candidate.categoryId }?.label ?: "其他"
        val title = "捕获到一笔${candidate.kind.label}：$amountText"
        val body = listOf(candidate.note, categoryName, candidate.sourceLabel)
            .filter(String::isNotBlank)
            .joinToString(" · ")
        val openIntent = DeepLinks.openIntent(
            appContext,
            destination = DeepLinks.DESTINATION_EXPENSE_CAPTURE,
            captureId = candidate.id,
        )
        return notify(
            notificationId = notificationId,
            title = title,
            body = body,
            intent = openIntent,
            channelId = CHANNEL_SCHEDULE,
            configure = { builder, id ->
                builder.addAction(
                    R.drawable.ic_stat_my_notification,
                    "一键入账",
                    expenseCaptureActionPendingIntent(
                        action = NotificationActionReceiver.ACTION_APPROVE_EXPENSE_CAPTURE,
                        notificationId = id,
                        captureId = candidate.id,
                        scope = scope,
                        requestOffset = 1,
                    ),
                )
                builder.addAction(
                    R.drawable.ic_stat_my_notification,
                    "忽略",
                    expenseCaptureActionPendingIntent(
                        action = NotificationActionReceiver.ACTION_DISMISS_EXPENSE_CAPTURE,
                        notificationId = id,
                        captureId = candidate.id,
                        scope = scope,
                        requestOffset = 2,
                    ),
                )
            },
        )
    }

    private fun expenseCaptureActionPendingIntent(
        action: String,
        notificationId: Int,
        captureId: String,
        scope: String,
        requestOffset: Int,
    ): PendingIntent = PendingIntent.getBroadcast(
        appContext,
        notificationId * 31 + requestOffset,
        android.content.Intent(appContext, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(NotificationActionReceiver.EXTRA_CAPTURE_ID, captureId)
            putExtra(NotificationActionReceiver.EXTRA_ACCOUNT_SCOPE, scope)
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notify(
        notificationId: Int,
        title: String,
        body: String,
        intent: android.content.Intent,
        channelId: String = CHANNEL_ID,
        alert: AppAlertRecord? = null,
        configure: ((NotificationCompat.Builder, Int) -> Unit)? = null,
    ): Boolean {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        if (!canPostNotification(channelId)) return false
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val publicContent = publicNotificationContent()
        val publicNotification = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.ic_stat_my_notification)
            .setContentTitle(publicContent.title)
            .setContentText(publicContent.body)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        val builder = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.ic_stat_my_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(
                if (channelId == CHANNEL_ID || channelId == CHANNEL_SECURITY) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setGroup(GROUP_PREFIX + channelId)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
        alert?.let { addNotificationActions(builder, notificationId, it) }
        configure?.invoke(builder, notificationId)
        val notification = builder.build()
        return try {
            NotificationManagerCompat.from(appContext).notify(notificationId, notification)
            postGroupSummary(channelId, notificationId)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * 同一渠道有两条及以上通知时补发分组摘要，通知栏才会把它们收成一组。
     * 摘要只写条数，不带正文，锁屏上不泄露内容；提示音仍由子通知负责。
     */
    private fun postGroupSummary(channelId: String, postedId: Int) {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val groupKey = GROUP_PREFIX + channelId
        // 刚发出的那条可能还没出现在活动列表里，按编号并入后再计数。
        val childIds = runCatching { manager.activeNotifications.toList() }.getOrDefault(emptyList())
            .filter { it.notification.group == groupKey && !isGroupSummary(it) }
            .mapTo(mutableSetOf()) { it.id }
            .apply { add(postedId) }
        if (childIds.size < 2) return
        val channelName = manager.getNotificationChannel(channelId)?.name?.toString().orEmpty().ifBlank { "通知" }
        val summaryId = groupSummaryId(groupKey)
        val summary = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.drawable.ic_stat_my_notification)
            .setContentTitle(channelName)
            .setContentText("${childIds.size} 条新通知")
            .setGroup(groupKey)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    appContext,
                    summaryId,
                    DeepLinks.openIntent(appContext, destination = "notifications"),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
        // 调用方已核对通知权限；这里仍兜住权限在两次调用之间被收回的情况。
        try {
            NotificationManagerCompat.from(appContext).notify(summaryId, summary)
        } catch (_: SecurityException) {
        }
    }

    private fun addNotificationActions(
        builder: NotificationCompat.Builder,
        notificationId: Int,
        alert: AppAlertRecord,
    ) {
        if (alert.type == "todo") {
            builder.addAction(
                R.drawable.ic_stat_my_notification,
                "完成",
                notificationActionIntent(NotificationActionReceiver.ACTION_COMPLETE_TODO, notificationId, alert),
            )
        } else {
            builder.addAction(
                R.drawable.ic_stat_my_notification,
                "已读",
                notificationActionIntent(NotificationActionReceiver.ACTION_MARK_READ, notificationId, alert),
            )
        }
        builder.addAction(
            R.drawable.ic_stat_my_notification,
            "1 小时后提醒",
            notificationActionIntent(NotificationActionReceiver.ACTION_SNOOZE, notificationId, alert),
        )
        builder.addAction(
            R.drawable.ic_stat_my_notification,
            "归档",
            notificationActionIntent(NotificationActionReceiver.ACTION_ARCHIVE, notificationId, alert),
        )
    }

    private fun notificationActionIntent(
        action: String,
        notificationId: Int,
        alert: AppAlertRecord,
    ): PendingIntent {
        val intent = android.content.Intent(appContext, NotificationActionReceiver::class.java)
            .setAction(action)
            .putExtra(NotificationActionReceiver.EXTRA_ALERT_ID, alert.id)
            .putExtra(NotificationActionReceiver.EXTRA_SOURCE_ID, alert.sourceId)
            .putExtra(NotificationActionReceiver.EXTRA_REMOTE, alert.origin == "remote")
            .putExtra(NotificationActionReceiver.EXTRA_ACCOUNT_SCOPE, accountScope)
            .putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        return PendingIntent.getBroadcast(
            appContext,
            31 * notificationId + "$accountScope:$action".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun markRemoteSeen(alertId: String) = synchronized(alertLock) {
        val legacySeen = preferences.getStringSet(scopedKey(KEY_SEEN_REMOTE), emptySet()).orEmpty().toMutableSet()
        val postedSeen = preferences.getStringSet(scopedKey(KEY_SEEN_REMOTE_POSTED), emptySet()).orEmpty().toMutableSet()
        val changed = legacySeen.add(alertId) or postedSeen.add(alertId)
        if (!changed) return@synchronized
        preferences.edit()
            .putStringSet(scopedKey(KEY_SEEN_REMOTE), legacySeen.toList().takeLast(200).toSet())
            .putStringSet(scopedKey(KEY_SEEN_REMOTE_POSTED), postedSeen.toList().takeLast(200).toSet())
            .apply()
    }

    private fun canPostNotification(channelId: String): Boolean {
        val notificationManager = NotificationManagerCompat.from(appContext)
        if (!notificationManager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return true
        val channel = manager.getNotificationChannel(channelId) ?: return true
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun readRemoteSeenIds(): Set<String> {
        val legacySeen = preferences.getStringSet(scopedKey(KEY_SEEN_REMOTE), emptySet()).orEmpty()
        val postedSeen = preferences.getStringSet(scopedKey(KEY_SEEN_REMOTE_POSTED), emptySet()).orEmpty()
        return legacySeen + postedSeen
    }

    private fun sourceLabel(source: String): String = when (source) {
        "configuration" -> "配置审批"
        "incident" -> "系统异常"
        "backup" -> "数据备份"
        "notification" -> "通知任务"
        "release_build" -> "发布构建"
        else -> source
    }

    private fun isSuppressed(type: String, critical: Boolean): Boolean {
        val settings = personalStore.readAlertPreferences()
        return shouldSuppressNotification(
            settings = settings,
            classFocusUntilMillis = personalStore.readAssistantSnapshot()?.classFocusUntilMillis,
            critical = critical,
            type = type,
        )
    }

    private fun parseCourseStart(date: LocalDate, value: String): Long? {
        val match = Regex("(\\d{1,2}):(\\d{2})").find(value) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        return runCatching {
            LocalDateTime.of(date, LocalTime.of(hour, minute))
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }

    private companion object {
        val alertLock = Any()
        const val PREFERENCES = "my_control_alerts"
        const val KEY_SEEN_INCIDENTS = "seen_incidents"
        const val KEY_SEEN_TASKS = "seen_tasks"
        const val KEY_SEEN_REMOTE = "seen_remote"
        const val KEY_SEEN_REMOTE_POSTED = "seen_remote_posted_v2"
        const val KEY_POSTED_RESOURCES = "posted_resources_v1"
        const val CHANNEL_ID = "ops_alerts"
        const val MESSAGE_CHANNEL_ID = "app_notifications"
        const val CHANNEL_TASKS = "mycontrol_tasks"
        const val CHANNEL_SCHEDULE = "mycontrol_schedule"
        const val CHANNEL_DEVICES = "mycontrol_devices"
        const val CHANNEL_SECURITY = "mycontrol_security"
        const val KEY_REMOTE_REMINDER_SEEN = "remote_reminder_seen"
        const val REMOTE_REMINDER_WINDOW_MS = 36 * 60 * 60_000L
        const val REMOTE_TODO_PREFIX = "todo."
        const val REMOTE_COURSE_PREFIX = "campus."
        const val REMOTE_RESOURCE_PREFIX = "resource."
        const val INCIDENT_BASE = 41000
        const val TASK_BASE = 42000
        const val PERSONAL_BASE = 43000
        const val TEST_SCHEDULE_ID = 40101
    }
}

private const val GROUP_PREFIX = "mycontrol.group."

private fun groupSummaryId(groupKey: String): Int = 0x7F000000 or (groupKey.hashCode() and 0xFFFF)

private fun isGroupSummary(notification: android.service.notification.StatusBarNotification): Boolean =
    notification.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0

/**
 * 应用自己取消子通知后（通知按钮里的已读、归档等），清掉已经没有子通知的分组摘要。
 * 用户手动滑掉最后一条时系统会自动收走摘要，代码取消则不会。
 * [removedNotificationId] 是刚取消的那条：它可能仍在活动列表里，计数时排除。
 */
internal fun cancelEmptyNotificationGroupSummaries(context: Context, removedNotificationId: Int? = null) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    val grouped = runCatching { manager.activeNotifications.toList() }.getOrDefault(emptyList())
        .filter { it.notification.group?.startsWith(GROUP_PREFIX) == true }
    grouped.filter(::isGroupSummary).forEach { summary ->
        val children = grouped.count {
            !isGroupSummary(it) && it.notification.group == summary.notification.group && it.id != removedNotificationId
        }
        if (children == 0) manager.cancel(summary.id)
    }
}

internal data class PublicNotificationContent(
    val title: String,
    val body: String,
)

internal fun isSamePersonalReminder(local: AppAlertRecord, remote: AppAlertRecord): Boolean {
    val sameCategory = when (local.type) {
        "todo" -> remote.type.startsWith("todo.")
        "course" -> remote.type == "campus.course.reminder"
        else -> false
    }
    return sameCategory && local.sourceId.isNotBlank() && local.sourceId == remote.sourceId &&
        kotlin.math.abs(local.createdAt - remote.createdAt) <= 60 * 60_000L
}

internal fun publicNotificationContent(): PublicNotificationContent = PublicNotificationContent(
        title = "MY 有新的提醒",
        body = "解锁后查看详细内容",
    )
