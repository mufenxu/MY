package cn.pxyb.mycontrol.ui.feature.google

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.pxyb.mycontrol.data.GoogleAccountRecord
import cn.pxyb.mycontrol.data.GoogleAliasRecord
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.clipboard.rememberAppClipboard
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogSize
import cn.pxyb.mycontrol.ui.components.display.AppAvatar
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppStatusBadge
import cn.pxyb.mycontrol.ui.components.display.statusStyle
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens

private val DetailPadding = 16.dp

/** 弹窗形态：头部主色块承担身份，主操作固定在底部，正文滚动。 */
@Composable
internal fun GoogleAccountDetailDialog(
    account: GoogleAccountRecord,
    busy: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleArchive: () -> Unit,
    onAddAlias: () -> Unit,
    onEditAlias: (GoogleAliasRecord) -> Unit,
    onDeleteAlias: (GoogleAliasRecord) -> Unit,
) {
    AppDialog(
        onDismissRequest = onDismiss,
        size = AppDialogSize.Form,
        contentPadding = PaddingValues(0.dp),
        footer = {
            GoogleAccountActionBar(
                account = account,
                busy = busy,
                onEdit = onEdit,
                onDelete = onDelete,
                onToggleArchive = onToggleArchive,
            )
        },
        content = {
            GoogleAccountDetail(
                account = account,
                busy = busy,
                onEdit = onEdit,
                onDelete = onDelete,
                onToggleArchive = onToggleArchive,
                onAddAlias = onAddAlias,
                onEditAlias = onEditAlias,
                onDeleteAlias = onDeleteAlias,
                onDismiss = onDismiss,
            )
        },
    )
}

/**
 * 邮箱详情正文：身份块 → 台账信息 → 别名。
 *
 * [inlineActions] 为真时把主操作渲染在正文顶部（平板双栏详情没有弹窗底栏可以承载），
 * 为假时由 [AppDialog] 的 footer 固定展示，避免两处各写一份按钮。
 */
@Composable
internal fun GoogleAccountDetail(
    account: GoogleAccountRecord,
    busy: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleArchive: () -> Unit,
    onAddAlias: () -> Unit,
    onEditAlias: (GoogleAliasRecord) -> Unit,
    onDeleteAlias: (GoogleAliasRecord) -> Unit,
    onDismiss: (() -> Unit)? = null,
    inlineActions: Boolean = false,
    scrollable: Boolean = true,
) {
    val clipboard = rememberAppClipboard()
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.verticalScroll(scrollState) else Modifier)
            .padding(bottom = DetailPadding),
    ) {
        GoogleAccountHero(
            account = account,
            onCopyEmail = { clipboard.copy(account.primaryEmail, label = "主邮箱") },
            onDismiss = onDismiss,
        )
        Column(
            modifier = Modifier.padding(horizontal = DetailPadding, vertical = DetailPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (inlineActions) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GoogleAccountActionBar(
                        account = account,
                        busy = busy,
                        onEdit = onEdit,
                        onDelete = onDelete,
                        onToggleArchive = onToggleArchive,
                        withDivider = false,
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }
            GoogleAccountInfoPanel(account)
            GoogleAliasSection(
                account = account,
                busy = busy,
                onAddAlias = onAddAlias,
                onEditAlias = onEditAlias,
                onDeleteAlias = onDeleteAlias,
            )
        }
    }
}

/** 主色实色头块：头像、主邮箱（点按复制）、显示名与标签、结论式状态读数。 */
@Composable
private fun GoogleAccountHero(
    account: GoogleAccountRecord,
    onCopyEmail: () -> Unit,
    onDismiss: (() -> Unit)?,
) {
    val emailStyle = statusStyle(accountStatusKey(account.emailStatus))
    val openAiStyle = statusStyle(openAiStatusKey(account.openAiStatus))
    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
    val subtitle = account.displayName
    val interactionSource = remember { MutableInteractionSource() }

    Box(modifier = Modifier.fillMaxWidth()) {
        AppInsetPanel(
            modifier = Modifier.padding(
                start = DetailPadding,
                end = DetailPadding,
                top = 6.dp,
            ),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Column(
                modifier = Modifier.padding(
                    start = 14.dp,
                    end = if (onDismiss != null) 46.dp else 14.dp,
                    top = 14.dp,
                    bottom = 14.dp,
                ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppAvatar(name = account.primaryEmail, size = 44.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 32.dp)
                                .combinedClickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    role = Role.Button,
                                    onClickLabel = "复制主邮箱",
                                    onLongClickLabel = "复制主邮箱",
                                    onClick = onCopyEmail,
                                    onLongClick = onCopyEmail,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = account.primaryEmail,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (-0.2).sp,
                                ),
                                color = onHero,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = null,
                                tint = onHero.copy(alpha = 0.65f),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = onHero.copy(alpha = 0.75f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    HeroStatusReading(
                        label = "邮箱",
                        value = accountStatusLabel(account.emailStatus),
                        dotColor = emailStyle.foreground,
                        contentColor = onHero,
                    )
                    HeroStatusReading(
                        label = "OpenAI",
                        value = openAiStatusLabel(account.openAiStatus),
                        dotColor = openAiStyle.foreground,
                        contentColor = onHero,
                    )
                    if (account.archived) {
                        Text(
                            text = "已归档",
                            style = MaterialTheme.typography.labelMedium,
                            color = onHero.copy(alpha = 0.6f),
                        )
                    }
                }
            }
        }
        if (onDismiss != null) {
            AppHeaderIconButton(
                icon = Icons.Outlined.Close,
                contentDescription = "关闭",
                onClick = onDismiss,
                size = 32.dp,
                iconSize = 18.dp,
                useTopBarIcon = false,
                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = DetailPadding + 8.dp),
            )
        }
    }
}

/**
 * 头块内的状态读数。
 *
 * 这里刻意不用 AppStatusBadge：Info 语义的徽章本身就是 primaryContainer 底，
 * 叠在主色头块上会糊成一片，改用「语义色点 + 文字」既保住结论的可读性也不抢头块的色。
 */
@Composable
private fun HeroStatusReading(
    label: String,
    value: String,
    dotColor: Color,
    contentColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(modifier = Modifier.size(7.dp).background(dotColor, CircleShape))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor.copy(alpha = 0.68f),
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor.copy(alpha = 0.95f),
            maxLines = 1,
        )
    }
}

/** 台账式信息区：检查日期 / 最近确认 / 标签 / 备注，缺项整行不渲染。 */
@Composable
private fun GoogleAccountInfoPanel(account: GoogleAccountRecord) {
    val now = System.currentTimeMillis()
    val entries = buildList {
        account.nextReviewAt?.let { at ->
            val overdue = at <= now
            add(
                InfoEntry(
                    icon = Icons.Outlined.CalendarMonth,
                    label = "检查日期",
                    value = if (overdue) "已到期 · ${reviewLabel(at)}" else reviewLabel(at),
                    overdue = overdue,
                ),
            )
        }
        account.lastCheckedAt?.let {
            add(
                InfoEntry(
                    icon = Icons.Outlined.Schedule,
                    label = "最近确认",
                    value = formatDeskTime(it),
                ),
            )
        }
        account.tags.takeIf { it.isNotEmpty() }?.let {
            add(
                InfoEntry(
                    icon = Icons.Outlined.Sell,
                    label = "标签",
                    value = it.joinToString(" · "),
                ),
            )
        }
        account.note.takeIf { it.isNotBlank() }?.let {
            add(
                InfoEntry(
                    icon = Icons.AutoMirrored.Outlined.Notes,
                    label = "备注",
                    value = it,
                    multiline = true,
                ),
            )
        }
    }
    if (entries.isEmpty()) return

    AppInsetPanel {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
            entries.forEachIndexed { index, entry ->
                if (index > 0) AppDivider(paddingStart = 0.dp, paddingEnd = 0.dp)
                InfoRow(entry)
            }
        }
    }
}

private data class InfoEntry(
    val icon: ImageVector,
    val label: String,
    val value: String,
    val overdue: Boolean = false,
    val multiline: Boolean = false,
)

@Composable
private fun InfoRow(entry: InfoEntry) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .padding(vertical = if (entry.multiline) 10.dp else 0.dp),
        verticalAlignment = if (entry.multiline) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val leadingPadding = if (entry.multiline) 2.dp else 0.dp
        Icon(
            imageVector = entry.icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = leadingPadding)
                .size(16.dp),
        )
        Text(
            text = entry.label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier
                .padding(top = leadingPadding)
                .width(64.dp),
        )
        Text(
            text = entry.value,
            style = MaterialTheme.typography.bodyMedium,
            color = if (entry.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (entry.overdue) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = if (entry.multiline) 4 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 别名区：标题说明 + 添加入口 + 每项一张浅底小卡。 */
@Composable
private fun GoogleAliasSection(
    account: GoogleAccountRecord,
    busy: Boolean,
    onAddAlias: () -> Unit,
    onEditAlias: (GoogleAliasRecord) -> Unit,
    onDeleteAlias: (GoogleAliasRecord) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "邮箱别名",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = "候选地址需手动确认，第三方服务不保证接受。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppSecondaryButton(
                text = "添加",
                onClick = onAddAlias,
                icon = Icons.Outlined.Add,
                enabled = !busy,
                compact = true,
                height = 36.dp,
            )
        }
        if (account.aliases.isEmpty()) {
            AppEmptyState("暂无别名", detail = "可以添加一个 Gmail +tag 候选地址。")
        } else {
            account.aliases.forEach { alias ->
                GoogleAliasCard(
                    alias = alias,
                    busy = busy,
                    onEdit = { onEditAlias(alias) },
                    onDelete = { onDeleteAlias(alias) },
                )
            }
        }
    }
}

@Composable
private fun GoogleAliasCard(
    alias: GoogleAliasRecord,
    busy: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val clipboard = rememberAppClipboard()
    AppInsetPanel {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AppIconTile(
                    icon = Icons.Outlined.AlternateEmail,
                    tint = MaterialTheme.colorScheme.primary,
                    background = MaterialTheme.colorScheme.primaryContainer,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = alias.address,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${aliasTypeLabel(alias.aliasType)} · 别名${aliasStatusLabel(alias.aliasStatus)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        AppStatusBadge(
                            status = openAiStatusKey(alias.openAiStatus),
                            label = openAiStatusLabel(alias.openAiStatus),
                        )
                    }
                }
            }
            if (alias.note.isNotBlank()) {
                Text(
                    text = alias.note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            AppDivider(paddingStart = 0.dp, paddingEnd = 0.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = alias.lastVerifiedAt?.let { "确认于 ${formatDeskTime(it)}" } ?: "尚未确认",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppHeaderIconButton(
                        icon = Icons.Outlined.ContentCopy,
                        contentDescription = "复制别名",
                        onClick = { clipboard.copy(alias.address, label = "别名地址") },
                        size = 36.dp,
                        iconSize = 18.dp,
                        useTopBarIcon = false,
                        enabled = !busy,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                    AppHeaderIconButton(
                        icon = Icons.Outlined.Edit,
                        contentDescription = "编辑别名",
                        onClick = onEdit,
                        size = 36.dp,
                        iconSize = 18.dp,
                        useTopBarIcon = false,
                        enabled = !busy,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                    AppHeaderIconButton(
                        icon = Icons.Outlined.DeleteOutline,
                        contentDescription = "删除别名",
                        onClick = onDelete,
                        size = 36.dp,
                        iconSize = 18.dp,
                        useTopBarIcon = false,
                        enabled = !busy,
                        iconTint = MaterialTheme.colorScheme.error,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                }
            }
        }
    }
}

/** 主操作行：删除 / 归档 为 48dp 圆形图标，编辑为主胶囊。弹窗底栏与平板详情共用。 */
@Composable
private fun GoogleAccountActionBar(
    account: GoogleAccountRecord,
    busy: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleArchive: () -> Unit,
    withDivider: Boolean = true,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (withDivider) {
            AppDivider(paddingStart = 0.dp, paddingEnd = 0.dp)
            Spacer(Modifier.height(12.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppHeaderIconButton(
                icon = Icons.Outlined.DeleteOutline,
                contentDescription = "删除邮箱",
                onClick = onDelete,
                size = 48.dp,
                iconSize = 22.dp,
                useTopBarIcon = false,
                enabled = !busy,
                iconTint = MaterialTheme.colorScheme.error,
                containerColor = ColorTokens.Red.container,
                borderColor = ColorTokens.Red.border,
            )
            AppHeaderIconButton(
                icon = if (account.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                contentDescription = if (account.archived) "恢复邮箱" else "归档邮箱",
                onClick = onToggleArchive,
                size = 48.dp,
                iconSize = 22.dp,
                useTopBarIcon = false,
                enabled = !busy,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            AppButton(
                text = "编辑邮箱",
                onClick = onEdit,
                icon = Icons.Outlined.Edit,
                enabled = !busy,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
