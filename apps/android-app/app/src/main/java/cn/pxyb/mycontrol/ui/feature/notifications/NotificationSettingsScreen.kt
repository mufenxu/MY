package cn.pxyb.mycontrol.ui.feature.notifications

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.AlertPreferences
import cn.pxyb.mycontrol.data.COURSE_REMINDER_LEAD_OPTIONS
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.display.AppSwitchRow
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.filter.AppFilterChip
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.picker.AppTimeSettingRow

@Composable
fun NotificationSettingsScreen(
    preferences: AlertPreferences,
    notificationsEnabled: Boolean,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRequestNotifications: () -> Unit,
    onSave: (AlertPreferences, (String?) -> Unit) -> Unit,
    username: String? = null,
) {
    var remoteEnabled by rememberSaveable(preferences.remoteEnabled) { mutableStateOf(preferences.remoteEnabled) }
    var quietEnabled by rememberSaveable(preferences.quietHoursEnabled) { mutableStateOf(preferences.quietHoursEnabled) }
    var quietStart by rememberSaveable { mutableStateOf(preferences.quietStartHour) }
    var quietEnd by rememberSaveable { mutableStateOf(preferences.quietEndHour) }
    var severity by rememberSaveable { mutableStateOf(preferences.severityFilter) }
    var incidentAlerts by rememberSaveable { mutableStateOf(preferences.incidentAlerts) }
    var iotAlerts by rememberSaveable { mutableStateOf(preferences.iotAlerts) }
    var campusAlerts by rememberSaveable { mutableStateOf(preferences.campusAlerts) }
    var backupAlerts by rememberSaveable { mutableStateOf(preferences.backupAlerts) }
    var dailyBriefEnabled by rememberSaveable { mutableStateOf(preferences.dailyBriefEnabled) }
    var morningHour by rememberSaveable { mutableStateOf(preferences.morningBriefHour) }
    var eveningHour by rememberSaveable { mutableStateOf(preferences.eveningBriefHour) }
    var classFocusEnabled by rememberSaveable { mutableStateOf(preferences.classFocusEnabled) }
    // 这一项会被后台同步按服务端的值刷新，跟着最新偏好重置，避免把旧值当成未保存的修改再写回去。
    var courseReminderMinutes by rememberSaveable(preferences.courseReminderMinutes) {
        mutableStateOf(preferences.courseReminderMinutes)
    }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val draft = preferences.copy(
        remoteEnabled = remoteEnabled,
        quietHoursEnabled = quietEnabled,
        quietStartHour = quietStart,
        quietEndHour = quietEnd,
        severityFilter = severity,
        incidentAlerts = incidentAlerts,
        iotAlerts = iotAlerts,
        campusAlerts = campusAlerts,
        backupAlerts = backupAlerts,
        dailyBriefEnabled = dailyBriefEnabled,
        morningBriefHour = morningHour,
        eveningBriefHour = eveningHour,
        classFocusEnabled = classFocusEnabled,
        courseReminderMinutes = courseReminderMinutes,
    )

    AppSubPage(
        title = "通知设置",
        subtitle = "免打扰、业务订阅与每日简报",
        contentPadding = contentPadding,
        onBack = onBack,
    ) {
        item(key = "background-delivery") { BackgroundDeliverySettings(username, preferences.courseReminderMinutes) }
        item(key = "permission") {
            AppPanel {
                AppActionRow(
                    title = "系统通知权限",
                    subtitle = if (notificationsEnabled) "已开启" else "未开启，点击允许通知",
                    icon = Icons.Outlined.NotificationsActive,
                    onClick = if (notificationsEnabled) null else onRequestNotifications,
                    trailingContent = null,
                )
            }
        }
        item(key = "quiet-title") { AppSectionHeader(title = "免打扰与专注", subtitle = "设置普通提醒的接收时段") }
        item(key = "quiet") {
            AppPanel {
                AppSwitchRow("接收平台提醒", remoteEnabled, { remoteEnabled = it }, enabled = !saving, subtitle = "关闭后保留收件箱，暂停平台推送和外部渠道提醒")
                AppDivider()
                AppSwitchRow("启用安静时段", quietEnabled, { quietEnabled = it }, enabled = !saving, subtitle = "安静时段仍保留通知历史")
                if (quietEnabled) {
                    AppDivider()
                    AppTimeSettingRow("开始时间", quietStart, enabled = !saving, pickerTitle = "安静时段开始") { quietStart = it }
                    AppDivider()
                    AppTimeSettingRow("结束时间", quietEnd, enabled = !saving, pickerTitle = "安静时段结束") { quietEnd = it }
                }
                AppDivider()
                AppSwitchRow("上课专注模式", classFocusEnabled, { classFocusEnabled = it }, enabled = !saving, subtitle = "上课期间静音普通提醒，紧急故障仍会通知")
            }
        }
        item(key = "course-reminder-title") {
            AppSectionHeader(title = "课前提醒", subtitle = "上课前多久提醒，校园服务的课程提醒同步使用这个时间")
        }
        item(key = "course-reminder") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                COURSE_REMINDER_LEAD_OPTIONS.forEach { minutes ->
                    AppFilterChip(
                        label = if (minutes % 60 == 0) "${minutes / 60} 小时" else "$minutes 分钟",
                        selected = courseReminderMinutes == minutes,
                        onClick = { if (!saving) courseReminderMinutes = minutes },
                    )
                }
            }
        }
        item(key = "severity-title") { AppSectionHeader(title = "告警接收级别", subtitle = "选择需要收到的告警范围") }
        item(key = "severity") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("all" to "全部告警", "critical_only" to "仅紧急故障", "none" to "全部静音").forEach { (value, label) ->
                    AppFilterChip(label = label, selected = severity == value, onClick = { if (!saving) severity = value })
                }
            }
        }
        item(key = "subscriptions-title") { AppSectionHeader(title = "业务订阅", subtitle = "按功能选择需要关注的提醒") }
        item(key = "subscriptions") {
            AppPanel {
                AppSwitchRow("系统与服务", incidentAlerts, { incidentAlerts = it }, enabled = !saving)
                AppDivider()
                AppSwitchRow("设备与自动化", iotAlerts, { iotAlerts = it }, enabled = !saving)
                AppDivider()
                AppSwitchRow("校园与课程", campusAlerts, { campusAlerts = it }, enabled = !saving)
                AppDivider()
                AppSwitchRow("备份与巡检", backupAlerts, { backupAlerts = it }, enabled = !saving)
            }
        }
        item(key = "brief-title") { AppSectionHeader(title = "每日简报", subtitle = "汇总课程、待办与需要关注的事项") }
        item(key = "brief") {
            AppPanel {
                AppSwitchRow("启用每日简报", dailyBriefEnabled, { dailyBriefEnabled = it }, enabled = !saving)
                if (dailyBriefEnabled) {
                    AppDivider()
                    AppTimeSettingRow("早报时间", morningHour, enabled = !saving) { morningHour = it }
                    AppDivider()
                    AppTimeSettingRow("晚报时间", eveningHour, enabled = !saving) { eveningHour = it }
                }
            }
        }
        saveError?.let { message -> item(key = "save-error") { AppFeedbackBanner(message, error = true) } }
        item(key = "save") {
            AppButton(
                text = "保存设置",
                loading = saving,
                enabled = !saving && draft != preferences,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    saving = true
                    saveError = null
                    onSave(draft) { error ->
                        saving = false
                        saveError = error
                    }
                },
            )
        }
    }
}
