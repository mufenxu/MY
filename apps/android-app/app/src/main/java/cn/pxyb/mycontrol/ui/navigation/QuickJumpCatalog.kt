package cn.pxyb.mycontrol.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EventSeat
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 快捷直达目录条目，用于拍平深层多级菜单，支持跨模块搜索与底栏 Tab 长按快选。
 */
internal data class QuickJumpEntry(
    val route: String,
    val title: String,
    val subtitle: String,
    val group: MainTab,
    val keywords: List<String> = emptyList(),
)

/**
 * 全应用深层常用功能直达清单（按四大主域分组）。
 */
internal val quickJumpCatalog: List<QuickJumpEntry> = listOf(
    // 状态与工程
    QuickJumpEntry(
        route = AppRoute.AndroidReleases,
        title = "Android 发布管理",
        subtitle = "安装包归档、草稿与触发构建",
        group = MainTab.Operations,
        keywords = listOf("apk", "发版", "发布", "更新", "构建", "release"),
    ),
    QuickJumpEntry(
        route = AppRoute.GitHubProjects,
        title = "GitHub 项目",
        subtitle = "仓库可见性与 Release 管理",
        group = MainTab.Operations,
        keywords = listOf("github", "git", "仓库", "代码", "开源"),
    ),
    QuickJumpEntry(
        route = AppRoute.RegistryImages,
        title = "容器镜像管理",
        subtitle = "查看与清理阿里云 ACR 镜像",
        group = MainTab.Operations,
        keywords = listOf("docker", "acr", "镜像", "容器", "清理"),
    ),
    QuickJumpEntry(
        route = AppRoute.Projects,
        title = "项目与 CT8 任务",
        subtitle = "CT8 自动化状态与手动触发",
        group = MainTab.Operations,
        keywords = listOf("ct8", "自动化", "项目", "actions"),
    ),
    QuickJumpEntry(
        route = AppRoute.EnvReference,
        title = "环境变量对照表",
        subtitle = "服务器 .env 参数中文速查",
        group = MainTab.Operations,
        keywords = listOf("env", "环境变量", "配置", "参数"),
    ),

    // 今日与校园 / 财务
    QuickJumpEntry(
        route = AppRoute.Campus,
        title = "智慧校园",
        subtitle = "教务、宿舍与后勤统一入口",
        group = MainTab.Overview,
        keywords = listOf("校园", "campus"),
    ),
    QuickJumpEntry(
        route = AppRoute.LibrarySeatReservation,
        title = "图书馆选座",
        subtitle = "座位预约与我的预约管理",
        group = MainTab.Overview,
        keywords = listOf("图书馆", "选座", "预约", "自习"),
    ),
    QuickJumpEntry(
        route = AppRoute.CampusWaterValve,
        title = "宿舍水控",
        subtitle = "扫码启停用水与余额查看",
        group = MainTab.Overview,
        keywords = listOf("水控", "洗澡", "水阀", "宿舍"),
    ),
    QuickJumpEntry(
        route = AppRoute.Timetable,
        title = "课程表",
        subtitle = "本周课表与上课地点",
        group = MainTab.Overview,
        keywords = listOf("课表", "课程", "上课"),
    ),
    QuickJumpEntry(
        route = AppRoute.FreeClassrooms,
        title = "空教室查询",
        subtitle = "按教学楼与节次查找空教室",
        group = MainTab.Overview,
        keywords = listOf("空教室", "教室", "自习"),
    ),
    QuickJumpEntry(
        route = AppRoute.Grades,
        title = "成绩查询",
        subtitle = "学期成绩与学分绩点",
        group = MainTab.Overview,
        keywords = listOf("成绩", "绩点", "考试", "gpa"),
    ),
    QuickJumpEntry(
        route = AppRoute.Energy,
        title = "宿舍电费",
        subtitle = "剩余电量与历史用电",
        group = MainTab.Overview,
        keywords = listOf("电费", "电量", "宿舍", "能耗"),
    ),
    QuickJumpEntry(
        route = AppRoute.Chaoxing,
        title = "学习通",
        subtitle = "课程任务与签到快捷入口",
        group = MainTab.Overview,
        keywords = listOf("学习通", "超星", "签到"),
    ),
    QuickJumpEntry(
        route = AppRoute.ExpenseLedger,
        title = "记账本",
        subtitle = "日常收支记录与月度概览",
        group = MainTab.Overview,
        keywords = listOf("记账", "账单", "消费", "财务"),
    ),
    QuickJumpEntry(
        route = AppRoute.ExpenseAccounts,
        title = "记账账户",
        subtitle = "资产账户与余额管理",
        group = MainTab.Overview,
        keywords = listOf("账户", "余额", "钱包", "资产"),
    ),
    QuickJumpEntry(
        route = AppRoute.ExpenseReview,
        title = "收支复盘",
        subtitle = "周期收支汇总与分类占比",
        group = MainTab.Overview,
        keywords = listOf("复盘", "统计", "报表", "记账"),
    ),
    QuickJumpEntry(
        route = AppRoute.Todos,
        title = "待办清单",
        subtitle = "待办事项与截止提醒",
        group = MainTab.Overview,
        keywords = listOf("待办", "todo", "任务", "清单"),
    ),
    QuickJumpEntry(
        route = AppRoute.DailyNews,
        title = "每日早报",
        subtitle = "当日资讯速览",
        group = MainTab.Overview,
        keywords = listOf("早报", "新闻", "资讯"),
    ),
    QuickJumpEntry(
        route = AppRoute.MediaDownload,
        title = "媒体下载",
        subtitle = "音视频链接解析与下载",
        group = MainTab.Overview,
        keywords = listOf("下载", "视频", "音频", "媒体"),
    ),

    // 设备与场景
    QuickJumpEntry(
        route = AppRoute.Tools,
        title = "设备控制",
        subtitle = "IoT 继电器与实时在线状态",
        group = MainTab.Tools,
        keywords = listOf("设备", "iot", "开关", "继电器"),
    ),
    QuickJumpEntry(
        route = AppRoute.Scenes,
        title = "场景与联动",
        subtitle = "一键场景、自动化规则与 NFC",
        group = MainTab.Tools,
        keywords = listOf("场景", "联动", "规则", "nfc"),
    ),

    // 我的与安全
    QuickJumpEntry(
        route = AppRoute.Account,
        title = "账号与安全",
        subtitle = "密码、通行密钥与应用锁",
        group = MainTab.Profile,
        keywords = listOf("账号", "安全", "密码", "passkey", "应用锁"),
    ),
    QuickJumpEntry(
        route = AppRoute.LoginSessions,
        title = "登录会话",
        subtitle = "已登录设备管理与远程下线",
        group = MainTab.Profile,
        keywords = listOf("会话", "登录", "设备", "踢出"),
    ),
    QuickJumpEntry(
        route = AppRoute.Authenticator,
        title = "身份验证器",
        subtitle = "TOTP 动态验证码与云恢复",
        group = MainTab.Profile,
        keywords = listOf("验证器", "totp", "2fa", "验证码", "动态码"),
    ),
    QuickJumpEntry(
        route = AppRoute.GoogleAccounts,
        title = "Google 账号台",
        subtitle = "账号分组与别名管理",
        group = MainTab.Profile,
        keywords = listOf("google", "谷歌", "邮箱", "别名"),
    ),
    QuickJumpEntry(
        route = AppRoute.NotificationSettings,
        title = "通知偏好",
        subtitle = "告警推送类型与免打扰设置",
        group = MainTab.Profile,
        keywords = listOf("通知", "提醒", "推送", "告警"),
    ),
    QuickJumpEntry(
        route = AppRoute.Unicom,
        title = "联通服务",
        subtitle = "流量话费余量与活动查询",
        group = MainTab.Profile,
        keywords = listOf("联通", "流量", "话费", "手机"),
    ),
)

internal fun quickJumpIconForRoute(route: String): ImageVector = when (route) {
    AppRoute.AndroidReleases -> Icons.Outlined.SystemUpdate
    AppRoute.GitHubProjects -> Icons.Outlined.Code
    AppRoute.RegistryImages -> Icons.Outlined.Inventory2
    AppRoute.Projects -> Icons.Outlined.AutoMode
    AppRoute.EnvReference -> Icons.Outlined.Tune
    AppRoute.Campus -> Icons.Outlined.School
    AppRoute.LibrarySeatReservation -> Icons.Outlined.EventSeat
    AppRoute.CampusWaterValve -> Icons.Outlined.WaterDrop
    AppRoute.Timetable -> Icons.Outlined.CalendarMonth
    AppRoute.FreeClassrooms -> Icons.Outlined.MeetingRoom
    AppRoute.Grades -> Icons.AutoMirrored.Outlined.MenuBook
    AppRoute.Energy -> Icons.Outlined.Bolt
    AppRoute.Chaoxing -> Icons.Outlined.PlayCircleOutline
    AppRoute.ExpenseLedger -> Icons.Outlined.AccountBalanceWallet
    AppRoute.ExpenseAccounts -> Icons.Outlined.CreditCard
    AppRoute.ExpenseReview -> Icons.Outlined.PieChart
    AppRoute.Todos -> Icons.Outlined.CheckCircle
    AppRoute.DailyNews -> Icons.Outlined.Newspaper
    AppRoute.MediaDownload -> Icons.Outlined.Download
    AppRoute.Tools -> Icons.Outlined.Devices
    AppRoute.Scenes -> Icons.Outlined.AccountTree
    AppRoute.Account -> Icons.Outlined.Security
    AppRoute.LoginSessions -> Icons.Outlined.Devices
    AppRoute.Authenticator -> Icons.Outlined.Key
    AppRoute.GoogleAccounts -> Icons.Outlined.ManageAccounts
    AppRoute.NotificationSettings -> Icons.Outlined.NotificationsActive
    AppRoute.Unicom -> Icons.Outlined.SimCard
    else -> Icons.Outlined.Bolt
}

/**
 * 快捷直达过滤逻辑：
 * - 当用户输入非空搜索词时，跨全部模块检索（避免因当前选中某个 Tab 导致搜不到目标页面）；
 * - 搜索词为空时，按 [tabFilter] 过滤（null 表示全部）。
 */
internal fun filterQuickJumpEntries(
    entries: List<QuickJumpEntry>,
    tabFilter: MainTab?,
    query: String,
): List<QuickJumpEntry> {
    val trimmed = query.trim()
    if (trimmed.isNotEmpty()) {
        val tokens = trimmed.lowercase().split(Regex("\\s+")).filter(String::isNotBlank)
        return entries.filter { entry ->
            val haystack = buildString {
                append(entry.title.lowercase())
                append(' ')
                append(entry.subtitle.lowercase())
                append(' ')
                append(entry.keywords.joinToString(" ").lowercase())
            }
            tokens.all { it in haystack }
        }
    }
    return if (tabFilter == null) entries else entries.filter { it.group == tabFilter }
}

/**
 * 记录最近访问的快捷路由：去重并置顶，最多保留 [maxSize] 项。
 */
internal fun recordRecentQuickJump(
    current: List<String>,
    route: String,
    maxSize: Int = 5,
): List<String> {
    if (route.isBlank() || maxSize <= 0) return current.take(maxSize.coerceAtLeast(0))
    return (listOf(route) + current.filterNot { it == route }).take(maxSize)
}

internal fun quickJumpTabLabel(tab: MainTab?): String = when (tab) {
    null -> "全部"
    MainTab.Overview -> "今日"
    MainTab.Operations -> "状态"
    MainTab.Tools -> "设备"
    MainTab.Profile -> "我的"
    MainTab.Notifications -> "通知"
}
