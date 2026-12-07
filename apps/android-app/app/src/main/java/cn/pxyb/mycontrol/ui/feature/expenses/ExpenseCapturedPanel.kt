package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.ExpenseCaptureCandidate
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens

@Composable
internal fun ExpenseCapturedPanel(
  items: List<ExpenseCaptureCandidate>,
  categories: List<ExpenseCategory>,
  enabled: Boolean,
  onEdit: (ExpenseCaptureCandidate) -> Unit,
  onApprove: (ExpenseCaptureCandidate) -> Unit,
  onDismiss: (ExpenseCaptureCandidate) -> Unit,
) {
  AppPanel(containerColor = ColorTokens.Blue.container) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "自动捕获 · ${items.size} 笔待确认",
          style = MaterialTheme.typography.titleSmall,
          color = ColorTokens.Blue.foreground,
        )
        Text(
          text = "可直接一键入账，或点编辑调整分类与账户",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      items.take(5).forEachIndexed { index, item ->
        if (index > 0) AppDivider()
        ExpenseCapturedRow(
          item = item,
          categoryLabel = categories.expenseCategoryLabel(item.categoryId),
          enabled = enabled,
          onEdit = { onEdit(item) },
          onApprove = { onApprove(item) },
          onDismiss = { onDismiss(item) },
        )
      }
    }
  }
}

@Composable
private fun ExpenseCapturedRow(
  item: ExpenseCaptureCandidate,
  categoryLabel: String,
  enabled: Boolean,
  onEdit: () -> Unit,
  onApprove: () -> Unit,
  onDismiss: () -> Unit,
) {
  val prefix = when (item.kind) {
    ExpenseKind.Spending -> "-"
    ExpenseKind.Refund, ExpenseKind.Income -> "+"
    else -> ""
  }
  val amountColor = when (item.kind) {
    ExpenseKind.Spending -> MaterialTheme.colorScheme.onSurface
    ExpenseKind.Refund, ExpenseKind.Income -> ColorTokens.Green.foreground
    else -> MaterialTheme.colorScheme.onSurface
  }
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = item.note,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = listOf(item.kind.label, categoryLabel, item.sourceLabel, item.date.toString())
            .filter(String::isNotBlank)
            .joinToString(" · "),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Text(
        text = "${prefix}¥${formatExpenseAmount(item.amountCents)}",
        style = MaterialTheme.typography.titleMedium,
        color = amountColor,
        modifier = Modifier.padding(start = 8.dp),
      )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      AppButton(
        text = "一键入账",
        onClick = onApprove,
        height = 36.dp,
        compact = true,
        enabled = enabled,
        modifier = Modifier.weight(1f),
      )
      AppSecondaryButton(
        text = "编辑",
        onClick = onEdit,
        height = 36.dp,
        compact = true,
        enabled = enabled,
        modifier = Modifier.weight(1f),
      )
      AppSecondaryButton(
        text = "忽略",
        onClick = onDismiss,
        height = 36.dp,
        compact = true,
        enabled = enabled,
      )
    }
  }
}
