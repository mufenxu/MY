package cn.pxyb.mycontrol.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppDangerButton
import cn.pxyb.mycontrol.ui.components.button.AppInlineDangerButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppAvatar
import cn.pxyb.mycontrol.ui.components.display.AppGroupedCard
import cn.pxyb.mycontrol.ui.components.display.AppDetailRow
import cn.pxyb.mycontrol.ui.components.display.AppMetricCard
import cn.pxyb.mycontrol.ui.components.display.AppMetricDashboard
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.filter.AppFilterChip
import cn.pxyb.mycontrol.ui.components.input.AppPickerField
import cn.pxyb.mycontrol.ui.components.input.AppSelectField
import cn.pxyb.mycontrol.ui.components.input.AppSelectOption
import cn.pxyb.mycontrol.ui.components.input.AppSearchBar
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.MYControlTheme

@Preview(name = "浅色", widthDp = 390, heightDp = 1100)
@Preview(name = "大字号", widthDp = 390, heightDp = 1400, fontScale = 1.5f)
@Preview(name = "窄屏大字号", widthDp = 320, heightDp = 1800, fontScale = 1.5f)
@Composable
private fun LightComponentsPreview() = ComponentsPreview(dark = false)

@Preview(name = "深色", widthDp = 390, heightDp = 1100)
@Preview(name = "深色大字号", widthDp = 390, heightDp = 1800, fontScale = 1.5f)
@Composable
private fun DarkComponentsPreview() = ComponentsPreview(dark = true)

@Composable
private fun ComponentsPreview(dark: Boolean) {
    MYControlTheme(darkTheme = dark) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                var input by remember { mutableStateOf("小组课程研讨") }
                var selected by remember { mutableStateOf(true) }
                Text("公共组件", style = MaterialTheme.typography.headlineSmall)
                // 分区标题：右侧说明必须贴齐标题栏右边缘，用于盯住副标题对齐回归
                AppSectionHeader("接入应用", subtitle = "已接入的应用快捷访问", icon = Icons.Outlined.Apps)
                AppSectionHeader(
                    "设备与开关",
                    subtitle = "常用灯光与插座",
                    trailing = { Text("查看状态", style = MaterialTheme.typography.labelSmall) },
                )
                AppGroupedCard {
                    AppActionRow("账号与安全", subtitle = "密码、登录设备与多重验证", onClick = {},
                        trailingContent = { AppAvatar("MY") })
                    AppActionRow("名称较长的个人工作区与应用访问设置", subtitle = "检查长名称与说明在大字号下的显示", onClick = {})
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppFilterChip("已选中", selected, { selected = !selected })
                    AppFilterChip("未选中", !selected, { selected = !selected })
                    AppFilterChip("不可用", false, {}, enabled = false)
                }
                AppTextField(input, { input = it }, label = "申请主题")
                AppTextField("", {}, label = "联系电话", errorMessage = "请填写联系电话")
                AppTextField("Pxyb@2026", {}, label = "账号密码", isPassword = true)
                AppTextField("", {}, label = "备注说明", singleLine = false, minLines = 3, maxLines = 4)
                AppTextField("api.mycontrol.top", {}, label = "服务器地址", enabled = false)
                AppSearchBar(input, { input = it })
                AppPickerField("预约日期", "2026-10-03", {}, icon = Icons.Outlined.CalendarMonth)
                AppPickerField("预约日期", "2026-10-03", {}, icon = Icons.Outlined.CalendarMonth, expanded = true)
                AppSelectField(
                    "付款账户", "wx", listOf(AppSelectOption("wx", "微信支付", "默认付款方式")),
                    onValueChange = {}, expanded = false, onExpandedChange = {},
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppButton("确认", {}, modifier = Modifier.weight(1f))
                    AppSecondaryButton("取消", {}, modifier = Modifier.weight(1f))
                }
                AppButton("处理中", {}, loading = true, modifier = Modifier.fillMaxWidth())
                AppSecondaryButton("同步记录", {}, loading = true, modifier = Modifier.fillMaxWidth())
                AppDangerButton("撤销预约", {}, loading = true, modifier = Modifier.fillMaxWidth())
                AppInlineDangerButton("解绑设备", {}, loading = true)
                AppDangerButton("删除", {}, enabled = false, modifier = Modifier.fillMaxWidth())
                AppFeedbackBanner("操作已保存", autoDismissDurationMillis = null)
                AppFeedbackBanner("当前展示离线快照，联网后继续同步。", type = AppFeedbackType.Info, showCloseButton = false)
                AppFeedbackBanner("部分数据暂不可用", type = AppFeedbackType.Error, onRetry = {})
                AppMetricDashboard(metrics = listOf(
                    { AppMetricCard("待办", "12") },
                    { AppMetricCard("已完成", "8") },
                    { AppMetricCard("本月累计使用时长与资源统计", "1234567890.12", unit = "分钟",
                        icon = Icons.Outlined.Apps, trendText = "与上月相比增加，长说明允许换行") },
                    { AppMetricCard("已同步数据", "987654321", unit = "条") },
                ))
                AppPanel {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppDetailRow("编号", "MY-2026-1101", canCopy = true)
                        AppDetailRow("完整访问地址", "https://example.invalid/workspace/applications/releases/2026/11/01", canCopy = true)
                        AppDetailRow("较长的设置名称与补充说明", "长详情自动在标签下方完整换行，关键内容无需依靠省略号猜测。")
                        AppDetailRow("暂无数据", "")
                    }
                }
                // 浅底分区：卡片内的摘要与说明，深浅色下都要与卡片表面分得开
                AppPanel {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("带浅底分区的卡片", style = MaterialTheme.typography.titleSmall)
                        AppInsetPanel {
                            Text("中性分区：摘要、说明与分组字段。", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                        }
                        AppInsetPanel(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                            Text("语义色分区使用实色底，不叠加透明度。", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                // 选中态：主色细描边 + 极浅主色底，深浅色下都要能与普通卡片区分
                AppPanel(onClick = {}, selected = true) {
                    Text("选中的卡片", Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}
