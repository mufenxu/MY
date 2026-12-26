package cn.pxyb.mycontrol.ui.feature.operations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.IncidentInfo
import cn.pxyb.mycontrol.data.ResourceExpiry
import cn.pxyb.mycontrol.data.ServiceInfo
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppNotificationButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogForm
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppGroupedCard
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.display.AppStatusBadge
import cn.pxyb.mycontrol.ui.components.feedback.AppCircularProgressIndicator
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppSkeletonList
import cn.pxyb.mycontrol.ui.components.feedback.GlassShimmerList
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPageHorizontalPadding
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.layout.ImmersiveHeader
import cn.pxyb.mycontrol.ui.components.layout.adaptiveGridColumnCount
import cn.pxyb.mycontrol.ui.components.layout.appContentWidth
import cn.pxyb.mycontrol.ui.components.layout.appGridItems
import cn.pxyb.mycontrol.ui.components.layout.useTwoPaneLayout
import cn.pxyb.mycontrol.ui.openPlatformWebLink
import cn.pxyb.mycontrol.ui.state.blocksAction
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

private enum class OperationsTab(val label: String) {
    Overview("总览"),
    Services("服务"),
    Maintenance("维护"),
}

private enum class MaintenanceSection { Projects, Network, Resources, Backup }

@Composable
fun OperationsScreen(
    state: OperationsUiState,
    contentPadding: PaddingValues,
    onRunDiagnostics: () -> Unit,
    onTriggerBackup: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenEnvReference: () -> Unit,
    requestWebLoginUrl: suspend (String) -> String,
    onMeasureNetwork: () -> Unit,
    onIncidentNote: (String, String) -> Unit,
    onIncidentMute: (String) -> Unit,
    onIncidentResolve: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onOpenGitHubProjects: () -> Unit = onOpenProjects,
    onOpenAndroidReleases: () -> Unit = onOpenProjects,
    onOpenRegistryImages: () -> Unit = onOpenProjects,
    onOpenQuickNavigator: (() -> Unit)? = null,
    focusedId: String? = null,
    onFocusConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable { mutableStateOf(OperationsTab.Overview) }
    var maintenanceSection by rememberSaveable { mutableStateOf<MaintenanceSection?>(null) }
    var openingServiceId by remember { mutableStateOf<String?>(null) }
    var serviceOpenError by remember { mutableStateOf<String?>(null) }
    var selectedServiceId by rememberSaveable { mutableStateOf<String?>(null) }
    var showDevices by rememberSaveable { mutableStateOf(false) }
    val services = remember(state.overview?.services) {
        state.overview?.services.orEmpty().sortedWith(
            compareBy<ServiceInfo> {
                when (it.state) {
                    "healthy" -> 1
                    "unmonitored" -> 2
                    else -> 0
                }
            }.thenBy { it.name },
        )
    }
    val twoPane = useTwoPaneLayout()
    val previewLimit = if (twoPane) 6 else 4
    val previewServices = remember(services, previewLimit) {
        selectOperationsPreviewServices(services, previewLimit)
    }
    fun openService(service: ServiceInfo) {
        val adminUrl = service.adminUrl?.takeIf(String::isNotBlank) ?: return
        if (openingServiceId != null) return
        openingServiceId = service.id
        serviceOpenError = null
        scope.launch {
            runCatching { requestWebLoginUrl(adminUrl) }
                .onSuccess { loginUrl ->
                    openingServiceId = null
                    openPlatformWebLink(context, loginUrl, service.name)
                }
                .onFailure { error ->
                    openingServiceId = null
                    serviceOpenError = error.message?.takeIf(String::isNotBlank) ?: "打开服务失败，请重试。"
                }
        }
    }
    var confirmBackup by remember { mutableStateOf(false) }
    var noteTarget by remember { mutableStateOf<IncidentInfo?>(null) }
    var muteTarget by remember { mutableStateOf<IncidentInfo?>(null) }
    var resolveTarget by remember { mutableStateOf<IncidentInfo?>(null) }
    var noteText by remember { mutableStateOf("") }
    val canOperate = state.user?.role in setOf("operator", "super_admin")
    val unresolvedIncidents = state.incidents.filter { it.status != "resolved" }
    val activeIncidents = unresolvedIncidents.size
    val monitoredServices = state.overview?.monitoredCount ?: 0
    val healthyServices = state.overview?.healthyCount ?: 0
    val serviceIssueCount = (monitoredServices - healthyServices).coerceAtLeast(0)
    val onlineDevices = state.iot?.devices.orEmpty().count { it.online }
    val totalDevices = state.iot?.devices.orEmpty().size
    val today = LocalDate.now()
    val upcomingResources = remember(state.resourceExpiries, today) {
        state.resourceExpiries.mapNotNull { resource ->
            val date = runCatching { LocalDate.parse(resource.expiresAt) }.getOrNull() ?: return@mapNotNull null
            val days = ChronoUnit.DAYS.between(today, date).toInt()
            (resource to days).takeIf { days <= maxOf(60, resource.advanceNoticeDays) }
        }.sortedBy { it.second }
    }
    val networkNeedsAttention = state.networkHealth.status in setOf("warning", "error")
    val backupNeedsAttention = state.backup != null && state.backup.rpoState != "healthy"
    val attentionCount = activeIncidents + serviceIssueCount + upcomingResources.size +
        (if (networkNeedsAttention) 1 else 0) + (if (backupNeedsAttention) 1 else 0)
    val attentionParts = buildList {
        if (activeIncidents > 0) add("$activeIncidents 个活动问题")
        if (serviceIssueCount > 0) add("$serviceIssueCount 项服务需关注")
        if (upcomingResources.isNotEmpty()) add("${upcomingResources.size} 个资源待续期")
        if (networkNeedsAttention) add("网络需检查")
        if (backupNeedsAttention) add("备份需检查")
    }
    val availableWidth = appContentWidth() - AppPageHorizontalPadding * 2
    val fontScale = LocalDensity.current.fontScale
    val serviceColumns = adaptiveGridColumnCount(
        maxWidth = availableWidth,
        fontScale = fontScale,
        minCellWidth = 144.dp,
        maxColumns = if (twoPane) 3 else 2,
    )
    val metricColumns = adaptiveGridColumnCount(
        maxWidth = availableWidth,
        fontScale = fontScale,
        minCellWidth = 104.dp,
        maxColumns = 3,
    )
    val quickEntryColumns = adaptiveGridColumnCount(
        maxWidth = availableWidth,
        fontScale = fontScale,
        minCellWidth = 76.dp,
        maxColumns = 4,
    )
    val contentLimit = if (twoPane) 8 else 6
    val listState = rememberLazyListState()

    fun selectTab(tab: OperationsTab, section: MaintenanceSection? = null) {
        if (selectedTab == tab && maintenanceSection == section) return
        selectedTab = tab
        maintenanceSection = section
        listState.requestScrollToItem(0)
    }

    services.firstOrNull { it.id == (focusedId ?: selectedServiceId) }?.let { service ->
        val dismiss = {
            selectedServiceId = null
            if (focusedId != null) onFocusConsumed()
        }
        OperationsServiceDialog(
            service = service,
            openEnabled = openingServiceId == null,
            onDismiss = dismiss,
            onOpenService = {
                dismiss()
                openService(service)
            },
        )
    }

    if (showDevices) {
        OperationsDevicesDialog(
            onlineDevices = onlineDevices.takeIf { state.iot != null },
            totalDevices = totalDevices,
            onDismiss = { showDevices = false },
        )
    }

    val headerSubtitle = when {
        attentionCount > 0 -> "$attentionCount 项待关注 · 系统健康与工程直达"
        state.overview != null -> "系统运行平稳 · 工程与运维指挥台"
        else -> "系统健康、提醒与工程直达"
    }

    AppSubPage(
        title = "状态",
        onBack = {},
        showBack = false,
        contentPadding = contentPadding,
        listState = listState,
        refreshing = state.refreshing,
        onRefresh = onRefresh,
        header = {
            ImmersiveHeader(
                title = "状态",
                subtitle = headerSubtitle,
                actions = {
                    if (onOpenQuickNavigator != null) {
                        AppHeaderIconButton(
                            icon = Icons.Outlined.Apps,
                            contentDescription = "快捷直达",
                            onClick = onOpenQuickNavigator,
                        )
                    }
                    AppNotificationButton(
                        unreadCount = state.unreadAlerts,
                        onClick = onOpenNotifications,
                    )
                },
            )
        },
    ) {
        state.sectionError?.let { message ->
            item(key = "section-error", contentType = "banner") {
                AppFeedbackBanner("部分状态数据暂不可用：$message", error = true, onRetry = onRefresh)
            }
        }

        serviceOpenError?.let { message ->
            item(key = "service-open-error", contentType = "banner") {
                AppFeedbackBanner(message, error = true)
            }
        }

        // 常驻分段器：总览 / 服务 / 维护 1 步直切，无需向下翻找入口。
        item(key = "tabs", contentType = "tabs") {
            AppSegmentedControl(
                options = OperationsTab.entries,
                selected = selectedTab,
                onSelect = { selectTab(it) },
                label = { it.label },
                count = { tab ->
                    when (tab) {
                        OperationsTab.Overview -> attentionCount.takeIf { it > 0 }
                        OperationsTab.Services -> services.size.takeIf { it > 0 }
                        OperationsTab.Maintenance -> upcomingResources.size.takeIf { it > 0 }
                    }
                },
            )
        }

        when (selectedTab) {
            OperationsTab.Overview -> {
                item(key = "service-health", contentType = "summary") {
                    OperationsHealthCard(
                        overview = state.overview,
                        refreshing = state.refreshing,
                        attentionCount = attentionCount,
                        attentionSummary = attentionParts.joinToString(" · "),
                        diagnostics = state.diagnostics,
                        diagnosticsBusy = "diagnostics" in state.busyActions,
                        diagnosticsEnabled = !state.busyActions.blocksAction("diagnostics"),
                        onRunDiagnostics = onRunDiagnostics,
                        showBackupAction = canOperate && state.backup?.canBackup == true,
                        backupBusy = "backup" in state.busyActions,
                        backupEnabled = !state.busyActions.blocksAction("backup"),
                        onTriggerBackup = { confirmBackup = true },
                    )
                }

                item(key = "workbench-metrics", contentType = "metrics") {
                    val network = state.networkHealth
                    val hasMeasurement = network.checkedAtMillis != null && network.status != "measuring"
                    val networkDetail = when {
                        network.status == "measuring" -> "测速中"
                        !hasMeasurement -> "等待测速"
                        !network.dnsOk -> "DNS 异常"
                        !network.apiOk -> "API 断开"
                        network.status == "healthy" -> "DNS/API 畅通"
                        else -> network.checks.firstOrNull { !it.ok }?.let { "${it.label}异常" } ?: "响应偏慢"
                    }
                    val backup = state.backup
                    val backupValue = backup?.ageHours?.let { "%.1f".format(it) } ?: "–"
                    val backupUnit = if (backup?.ageHours != null) "h前" else null
                    val backupDetail = when {
                        backup == null -> "等待数据"
                        backup.ageHours == null -> "暂无备份"
                        backupNeedsAttention -> "超 RPO 阈值"
                        else -> "RPO ${backup.rpoHours}h 正常"
                    }
                    val metrics = listOf(
                        OperationsCompactMetric(
                            id = "network",
                            title = "网络",
                            value = network.latencyMs?.takeIf { hasMeasurement && network.apiOk }?.toString() ?: "–",
                            unit = if (network.latencyMs != null && hasMeasurement && network.apiOk) "ms" else null,
                            detail = networkDetail,
                            icon = Icons.Outlined.Wifi,
                            accent = when (network.status) {
                                "error" -> ColorTokens.Red
                                "warning" -> ColorTokens.Amber
                                else -> ColorTokens.Blue
                            },
                            onClick = { selectTab(OperationsTab.Maintenance, MaintenanceSection.Network) },
                        ),
                        OperationsCompactMetric(
                            id = "devices",
                            title = "设备",
                            value = onlineDevices.toString().takeIf { state.iot != null } ?: "–",
                            unit = if (state.iot != null) "/$totalDevices" else null,
                            detail = when {
                                state.iot == null -> "等待数据"
                                totalDevices == 0 -> "暂无设备"
                                onlineDevices == totalDevices -> "全部在线"
                                else -> "${totalDevices - onlineDevices} 台离线"
                            },
                            icon = Icons.Outlined.Hub,
                            accent = if (onlineDevices < totalDevices) ColorTokens.Amber else ColorTokens.Teal,
                            onClick = { showDevices = true },
                        ),
                        OperationsCompactMetric(
                            id = "backup",
                            title = "备份",
                            value = backupValue,
                            unit = backupUnit,
                            detail = backupDetail,
                            icon = Icons.Outlined.Backup,
                            accent = when {
                                backupNeedsAttention -> ColorTokens.Amber
                                backup?.rpoState == "healthy" -> ColorTokens.Green
                                else -> ColorTokens.Indigo
                            },
                            onClick = { selectTab(OperationsTab.Maintenance, MaintenanceSection.Backup) },
                        ),
                    )
                    OperationsCompactMetricStrip(
                        metrics = metrics,
                        columns = metricColumns,
                    )
                }

                item(key = "workbench-engineering-title", contentType = "section") {
                    OperationsWorkbenchHeading("工程与运维直达", "项目与 CT8", onClick = onOpenProjects)
                }
                item(key = "workbench-engineering-grid", contentType = "quick-entries") {
                    val entries = listOf(
                        OperationsQuickEntry(
                            id = "android-releases",
                            label = "Android 发版",
                            icon = OperationsQuickReleaseIcon,
                            accent = ColorTokens.Blue,
                            onClick = onOpenAndroidReleases,
                        ),
                        OperationsQuickEntry(
                            id = "github-projects",
                            label = "GitHub 项目",
                            icon = OperationsQuickProjectsIcon,
                            accent = ColorTokens.Indigo,
                            onClick = onOpenGitHubProjects,
                        ),
                        OperationsQuickEntry(
                            id = "registry-images",
                            label = "容器镜像",
                            icon = OperationsQuickRegistryIcon,
                            accent = ColorTokens.Teal,
                            onClick = onOpenRegistryImages,
                        ),
                        OperationsQuickEntry(
                            id = "env-reference",
                            label = "环境变量",
                            icon = OperationsQuickEnvIcon,
                            accent = ColorTokens.Purple,
                            onClick = onOpenEnvReference,
                        ),
                    )
                    OperationsQuickEntryGrid(
                        entries = entries,
                        columns = quickEntryColumns,
                    )
                }

                item(key = "workbench-services-title", contentType = "section") {
                    val actionLabel = if (services.isNotEmpty()) "全部 ${services.size} 项" else "全部服务"
                    OperationsWorkbenchHeading("服务状态", actionLabel) { selectTab(OperationsTab.Services) }
                }
                if (services.isEmpty()) {
                    item(key = "workbench-services-empty", contentType = "empty") {
                        if (state.refreshing) {
                            GlassShimmerList(itemCount = 2, itemHeight = 56.dp)
                        } else {
                            AppEmptyState("暂无服务数据", detail = "下拉刷新可重新获取服务状态。")
                        }
                    }
                } else {
                    appGridItems(
                        values = previewServices,
                        columns = serviceColumns,
                        itemKey = { it.id },
                        contentType = "workbench-service",
                        expandLastRow = true,
                    ) { service ->
                        OperationsServiceTile(service, onClick = { selectedServiceId = service.id })
                    }
                }

                item(key = "workbench-resources", contentType = "resource-strip") {
                    val nearest = upcomingResources.firstOrNull()
                    val headline = nearest?.let { (resource, days) ->
                        "${resource.name} · ${resourceExpiryLabel(days)}"
                    } ?: "资源与续期"
                    val detail = when {
                        nearest != null && upcomingResources.size > 1 ->
                            "另有 ${upcomingResources.size - 1} 项资源临近到期 · 点击查看全部"
                        nearest != null -> "${nearest.first.type} · 点击查看续期清单"
                        state.resourcesAvailable -> "近期无到期域名、证书或个人资源"
                        else -> "等待同步资源续期数据"
                    }
                    OperationsResourceStrip(
                        headline = headline,
                        detail = detail,
                        urgentCount = upcomingResources.size,
                        hasCritical = upcomingResources.any { it.second <= 7 },
                        onClick = { selectTab(OperationsTab.Maintenance, MaintenanceSection.Resources) },
                    )
                }

                if (unresolvedIncidents.isNotEmpty()) {
                    item(key = "incidents-title", contentType = "section") {
                        AppSectionHeader(title = "待处理事件", subtitle = "共 $activeIncidents 项")
                    }
                    items(
                        items = unresolvedIncidents.take(contentLimit),
                        key = { "attention-incident:${it.id}" },
                        contentType = { "incident" },
                    ) { incident ->
                        OperationsIncidentCard(
                            incident = incident,
                            canOperate = canOperate,
                            onNote = { noteTarget = incident; noteText = "" },
                            onMute = { muteTarget = incident },
                            onResolve = { resolveTarget = incident },
                        )
                    }
                }
            }

            OperationsTab.Services -> {
                item(key = "services-title", contentType = "section") {
                    AppSectionHeader(title = "服务监控", subtitle = "${services.size} 项服务 · 点击卡片查看或打开管理页")
                }
                if (services.isEmpty()) {
                    item(key = "services-empty", contentType = "empty") {
                        if (state.refreshing) {
                            GlassShimmerList(itemCount = 2, itemHeight = 72.dp)
                        } else {
                            AppEmptyState("暂无服务数据", detail = "下拉刷新可重新获取服务状态。")
                        }
                    }
                } else {
                    items(services, key = { "service-${it.id}" }, contentType = { "service" }) { service ->
                        AppPanel {
                            AppActionRow(
                                title = service.name,
                                subtitle = listOfNotNull(
                                    service.category,
                                    service.httpStatus?.let { "HTTP $it" },
                                    service.latencyMs?.let { "$it ms" },
                                    if (!service.adminUrl.isNullOrBlank()) "点击打开" else null,
                                ).joinToString(" · "),
                                enabled = openingServiceId == null || openingServiceId == service.id,
                                onClick = if (service.adminUrl.isNullOrBlank()) null else { { openService(service) } },
                                trailingContent = {
                                    if (openingServiceId == service.id) {
                                        AppCircularProgressIndicator(Modifier.size(18.dp))
                                    } else {
                                        AppStatusBadge(service.state, label = operationsServiceStatus(service.state))
                                    }
                                },
                            )
                        }
                    }
                }
            }

            OperationsTab.Maintenance -> {
                val projectsItems: LazyListScope.() -> Unit = {
                    item(key = "projects-title", contentType = "section") {
                        AppSectionHeader(title = "工程、发布与配置", subtitle = "直达常用工程与自动化工具")
                    }
                    item(key = "projects", contentType = "card") {
                        AppGroupedCard {
                            AppActionRow(
                                title = "Android 发布管理",
                                subtitle = "安装包归档、草稿与触发构建",
                                icon = Icons.Outlined.SystemUpdate,
                                iconTint = ColorTokens.Blue.foreground,
                                onClick = onOpenAndroidReleases,
                            )
                            AppDivider()
                            AppActionRow(
                                title = "GitHub 项目",
                                subtitle = "仓库可见性与 Release 管理",
                                icon = Icons.Outlined.Code,
                                iconTint = ColorTokens.Indigo.foreground,
                                onClick = onOpenGitHubProjects,
                            )
                            AppDivider()
                            AppActionRow(
                                title = "容器镜像管理",
                                subtitle = "查看与清理阿里云 ACR 历史镜像",
                                icon = Icons.Outlined.Inventory2,
                                iconTint = ColorTokens.Teal.foreground,
                                onClick = onOpenRegistryImages,
                            )
                            AppDivider()
                            AppActionRow(
                                title = "CT8 自动化与项目总览",
                                subtitle = "查看节点状态并手动触发任务",
                                icon = Icons.Outlined.AutoMode,
                                iconTint = ColorTokens.Amber.foreground,
                                onClick = onOpenProjects,
                            )
                            AppDivider()
                            AppActionRow(
                                title = "环境变量对照表",
                                subtitle = "服务器 .env 参数中文含义速查",
                                icon = Icons.Outlined.Tune,
                                iconTint = ColorTokens.Purple.foreground,
                                onClick = onOpenEnvReference,
                            )
                        }
                    }
                }

                val networkItems: LazyListScope.() -> Unit = {
                    item(key = "checks-title", contentType = "section") {
                        AppSectionHeader(title = "检查与连通性", subtitle = "通知、DNS 与 API 状态")
                    }
                    item(key = "checks", contentType = "card") {
                        AppPanel {
                            Column {
                                OperationsStatusRow(
                                    icon = Icons.Outlined.NotificationsActive,
                                    iconTint = if (state.unreadAlerts == 0) ColorTokens.Green.foreground else ColorTokens.Red.foreground,
                                    iconBackground = if (state.unreadAlerts == 0) ColorTokens.Green.container else ColorTokens.Red.container,
                                    title = "通知中心",
                                    subtitle = if (state.unreadAlerts == 0) "当前没有未读提醒" else "${state.unreadAlerts} 条未读提醒需要查看",
                                    onClick = onOpenNotifications,
                                    trailing = "查看",
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                OperationsStatusRow(
                                    icon = Icons.Outlined.Wifi,
                                    iconTint = ColorTokens.Blue.foreground,
                                    iconBackground = ColorTokens.Sky.container,
                                    title = "远程服务器连通性",
                                    subtitle = state.networkHealth.message
                                        ?: state.networkHealth.gatewayUrl.ifBlank { "测量 DNS 解析与 API 响应延迟" },
                                    busy = state.networkHealth.status == "measuring",
                                    onClick = onMeasureNetwork,
                                    trailing = networkStatusLabel(state.networkHealth.status),
                                )
                                if (state.networkHealth.checks.isNotEmpty()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        state.networkHealth.checks.forEach { check ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(
                                                    imageVector = if (check.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                                                    contentDescription = null,
                                                    tint = if (check.ok) ColorTokens.Green.foreground else ColorTokens.Red.foreground,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Text(check.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                                                Text(
                                                    check.detail,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val resourceItems: LazyListScope.() -> Unit = {
                    item(key = "resources-title", contentType = "section") {
                        AppSectionHeader(title = "资源与续期", subtitle = "域名、证书和个人资源")
                    }
                    if (state.refreshing && upcomingResources.isEmpty()) {
                        item(key = "resources-loading", contentType = "loading") {
                            AppSkeletonList(
                                rowCount = 2,
                                leadingSize = 36.dp,
                                lineWidths = listOf(0.4f, 0.66f),
                            )
                        }
                    } else if (upcomingResources.isEmpty()) {
                        item(key = "resources-empty", contentType = "empty") {
                            if (state.resourcesAvailable) {
                                AppEmptyState("近期没有资源到期", detail = "资源接近提醒日期后会显示在这里。")
                            } else {
                                AppEmptyState("等待资源数据", detail = "下拉刷新可重新获取资源状态。")
                            }
                        }
                    } else {
                        items(
                            items = upcomingResources.take(contentLimit),
                            key = { "resource:${it.first.id}" },
                            contentType = { "resource" },
                        ) { (resource, days) ->
                            OperationsResourceCard(resource = resource, days = days)
                        }
                    }
                }

                val backupItems: LazyListScope.() -> Unit = {
                    item(key = "backup-title", contentType = "section") {
                        AppSectionHeader(title = "备份健康", subtitle = "恢复仍在桌面控制台完成")
                    }
                    item(key = "backup", contentType = "card") {
                        val backup = state.backup
                        AppPanel {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    AppIconTile(
                                        Icons.Outlined.Backup,
                                        if (backup?.rpoState == "healthy") ColorTokens.Green.foreground else ColorTokens.Amber.foreground,
                                        if (backup?.rpoState == "healthy") ColorTokens.Green.container else ColorTokens.Amber.container,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(backup?.latestName ?: "尚无可恢复备份", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            backup?.ageHours?.let { "距今 ${"%.1f".format(it)} 小时 · RPO ${backup.rpoHours} 小时" }
                                                ?: "等待首次备份结果",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    AppStatusBadge(backup?.rpoState ?: "unknown")
                                }
                                if (canOperate && backup?.canBackup == true) {
                                    AppButton(
                                        text = if ("backup" in state.busyActions) "备份提交中..." else "立即备份",
                                        onClick = { confirmBackup = true },
                                        icon = Icons.Outlined.Backup,
                                        enabled = !state.busyActions.blocksAction("backup"),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }

                listOf(
                    MaintenanceSection.Projects to projectsItems,
                    MaintenanceSection.Network to networkItems,
                    MaintenanceSection.Resources to resourceItems,
                    MaintenanceSection.Backup to backupItems,
                ).sortedByDescending { (section) -> section == maintenanceSection }
                    .forEach { (_, sectionItems) -> sectionItems() }
            }
        }
    }

    if (confirmBackup) {
        AppConfirmDialog(
            title = "立即执行平台备份？",
            detail = "备份任务将在后台运行，不会覆盖或删除现有数据。",
            confirmLabel = "确认备份",
            onDismiss = { confirmBackup = false },
            onConfirm = {
                confirmBackup = false
                onTriggerBackup()
            },
            icon = Icons.Outlined.Backup,
        )
    }
    muteTarget?.let { incident ->
        AppConfirmDialog(
            title = "将事件静音 1 小时？",
            detail = "事件：${incident.title}\n静音期间将暂停此事件的提醒，异常仍需要处理。",
            confirmLabel = "确认静音",
            icon = Icons.AutoMirrored.Outlined.VolumeOff,
            onDismiss = { muteTarget = null },
            onConfirm = { muteTarget = null; onIncidentMute(incident.id) },
        )
    }
    resolveTarget?.let { incident ->
        AppConfirmDialog(
            title = "将事件标记为已解决？",
            detail = "事件：${incident.title}\n将改变此事件的处理状态及未解决事件统计，请确认故障已经排除。",
            confirmLabel = "确认已解决",
            icon = Icons.Outlined.CheckCircle,
            onDismiss = { resolveTarget = null },
            onConfirm = { resolveTarget = null; onIncidentResolve(incident.id, "已由移动端标记解决") },
        )
    }
    noteTarget?.let { incident ->
        AppDialogForm(
            title = "记录处理进展",
            onDismissRequest = { noteTarget = null },
            onConfirm = {
                onIncidentNote(incident.id, noteText)
                noteTarget = null
            },
            confirmText = "保存记录",
            enabled = noteText.isNotBlank(),
        ) {
            AppTextField(
                value = noteText,
                onValueChange = { noteText = it.take(500) },
                label = "备注",
                placeholder = "例如：已重启服务，等待指标恢复",
                singleLine = false,
                minLines = 3,
                maxLines = 5,
            )
        }
    }
}

@Composable
private fun OperationsIncidentCard(
    incident: IncidentInfo,
    canOperate: Boolean,
    onNote: () -> Unit,
    onMute: () -> Unit,
    onResolve: () -> Unit,
) {
    AppPanel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIconTile(Icons.Outlined.ErrorOutline, ColorTokens.Red.foreground, ColorTokens.Red.container, modifier = Modifier.size(36.dp))
                Column(Modifier.weight(1f)) {
                    Text(incident.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        incident.description.ifBlank { "${incident.source} · ${incident.severity}" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AppStatusBadge(incident.status)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppSecondaryButton(
                    text = "记录",
                    onClick = onNote,
                    icon = Icons.Outlined.EditNote,
                    enabled = canOperate,
                    compact = true,
                    height = 36.dp,
                )
                AppSecondaryButton(
                    text = "静音 1 小时",
                    onClick = onMute,
                    icon = Icons.AutoMirrored.Outlined.VolumeOff,
                    enabled = canOperate,
                    compact = true,
                    height = 36.dp,
                )
                AppButton(
                    text = "解决",
                    onClick = onResolve,
                    icon = Icons.Outlined.CheckCircle,
                    enabled = canOperate,
                    compact = true,
                    height = 36.dp,
                )
            }
        }
    }
}

@Composable
private fun OperationsResourceCard(
    resource: ResourceExpiry,
    days: Int,
) {
    AppPanel {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIconTile(
                Icons.Outlined.ErrorOutline,
                if (days <= 7) ColorTokens.Red.foreground else ColorTokens.Amber.foreground,
                if (days <= 7) ColorTokens.Red.container else ColorTokens.Amber.container,
            )
            Column(Modifier.weight(1f)) {
                Text(resource.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(resource.type, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                resourceExpiryLabel(days),
                style = MaterialTheme.typography.labelLarge,
                color = if (days <= 7) ColorTokens.Red.foreground else ColorTokens.Amber.foreground,
            )
        }
    }
}

@Composable
private fun OperationsStatusRow(
    icon: ImageVector,
    iconTint: Color,
    iconBackground: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: String,
    busy: Boolean = false,
) {
    Surface(
        onClick = onClick,
        enabled = !busy,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIconTile(icon, iconTint, iconBackground, modifier = Modifier.size(36.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (busy) {
                AppCircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = iconTint,
                )
            } else {
                Text(
                    trailing,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = iconTint,
                )
            }
        }
    }
}

private fun resourceExpiryLabel(days: Int): String = when {
    days < 0 -> "已过期 ${-days} 天"
    days == 0 -> "今天到期"
    else -> "$days 天后到期"
}

private fun networkStatusLabel(status: String): String = when (status) {
    "healthy" -> "畅通"
    "warning" -> "稍慢"
    "error" -> "异常"
    "measuring" -> "测速中"
    else -> "未测速"
}
