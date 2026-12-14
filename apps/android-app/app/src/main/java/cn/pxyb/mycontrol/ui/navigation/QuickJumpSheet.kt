package cn.pxyb.mycontrol.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.button.AppDialogSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.filter.AppFilterBar
import cn.pxyb.mycontrol.ui.components.filter.AppFilterChip
import cn.pxyb.mycontrol.ui.components.input.AppSearchBar
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens

/**
 * 快捷直达触发请求：
 * - [initialTab] 为 null 表示打开全功能命令板；
 * - 指定 [MainTab] 时聚焦该域的全部深层子功能（如长按底栏对应 Tab 触发）。
 */
internal data class QuickJumpRequest(val initialTab: MainTab?)

private val quickJumpTabOptions: List<MainTab?> = listOf(
    null,
    MainTab.Operations,
    MainTab.Overview,
    MainTab.Tools,
    MainTab.Profile,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickJumpSheet(
    request: QuickJumpRequest,
    recentRoutes: List<String>,
    onSelectRoute: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember(request) { mutableStateOf(request.initialTab) }
    var query by remember(request) { mutableStateOf("") }
    val filteredEntries = remember(selectedTab, query) {
        filterQuickJumpEntries(quickJumpCatalog, selectedTab, query)
    }
    val recentEntries = remember(recentRoutes) {
        val byRoute = quickJumpCatalog.associateBy { it.route }
        recentRoutes.mapNotNull { byRoute[it] }
    }
    val title = selectedTab?.let { "${quickJumpTabLabel(it)} · 快捷直达" } ?: "全功能快捷直达"
    val subtitle = if (selectedTab == null) {
        "一步直达各模块子页面 · 长按底栏也可按域快选"
    } else {
        "免去逐层点选 · 输入关键词可跨模块搜索"
    }

    AppDialog(
        title = title,
        subtitle = subtitle,
        icon = Icons.Outlined.Apps,
        onDismissRequest = onDismiss,
        centerOnPhone = false,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        footer = {
            AppDialogSecondaryButton(
                text = "关闭",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppSearchBar(
                query = query,
                onQueryChange = { query = it.take(40) },
                placeholder = "搜索功能名，如：发版、镜像、选座、水控、记账",
            )

            AppFilterBar(
                items = quickJumpTabOptions,
                selectedItem = selectedTab,
                onItemSelected = { selectedTab = it },
                labelProvider = { quickJumpTabLabel(it) },
                contentPadding = PaddingValues(horizontal = 0.dp),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (query.isBlank() && selectedTab == null && recentEntries.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "最近访问",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { heading() },
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            recentEntries.forEach { entry ->
                                AppFilterChip(
                                    label = entry.title,
                                    selected = false,
                                    onClick = { onSelectRoute(entry.route) },
                                )
                            }
                        }
                    }
                }

                if (filteredEntries.isEmpty()) {
                    AppEmptyState(
                        title = "未找到匹配功能",
                        detail = "试试输入更简短的关键词，如“镜像”“选座”“验证器”。",
                    )
                } else {
                    val grouped = if (selectedTab == null && query.isBlank()) {
                        listOf(MainTab.Operations, MainTab.Overview, MainTab.Tools, MainTab.Profile)
                            .mapNotNull { tab ->
                                val items = filteredEntries.filter { it.group == tab }
                                if (items.isEmpty()) null else tab to items
                            }
                    } else {
                        listOf(selectedTab to filteredEntries)
                    }

                    grouped.forEach { (groupTab, items) ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (groupTab != null && selectedTab == null && query.isBlank()) {
                                Text(
                                    text = quickJumpTabLabel(groupTab),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(horizontal = 2.dp)
                                        .semantics { heading() },
                                )
                            }
                            AppInsetPanel {
                                Column {
                                    items.forEachIndexed { index, entry ->
                                        if (index > 0) AppDivider()
                                        AppActionRow(
                                            title = entry.title,
                                            subtitle = entry.subtitle,
                                            icon = quickJumpIconForRoute(entry.route),
                                            iconTint = quickJumpTintForGroup(entry.group),
                                            onClick = { onSelectRoute(entry.route) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun quickJumpTintForGroup(group: MainTab) = when (group) {
    MainTab.Operations -> ColorTokens.Blue.foreground
    MainTab.Overview -> ColorTokens.Teal.foreground
    MainTab.Tools -> ColorTokens.Amber.foreground
    MainTab.Profile -> ColorTokens.Indigo.foreground
    MainTab.Notifications -> ColorTokens.Purple.foreground
}
