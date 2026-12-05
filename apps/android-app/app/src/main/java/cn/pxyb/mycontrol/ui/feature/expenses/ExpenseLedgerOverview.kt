package cn.pxyb.mycontrol.ui.feature.expenses

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseBudgetUsage
import cn.pxyb.mycontrol.data.ExpenseLedgerSummary
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.ui.components.button.AppDialogPrimaryButton
import cn.pxyb.mycontrol.ui.components.button.AppDialogSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.feedback.AppLinearProgressIndicator
import cn.pxyb.mycontrol.ui.components.input.AppSelectField
import cn.pxyb.mycontrol.ui.components.input.AppSelectOption
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

@Composable
internal fun ExpenseHomeMonthSummary(
  month: YearMonth,
  currentMonth: YearMonth,
  summary: ExpenseLedgerSummary,
  enabled: Boolean,
  onMonthChange: (YearMonth) -> Unit,
) {
  val period = if (month == currentMonth) "本月" else "当月"
  val amountFormat = remember {
    NumberFormat.getNumberInstance(Locale.SIMPLIFIED_CHINESE).apply {
      minimumFractionDigits = 2
      maximumFractionDigits = 2
    }
  }
  AppPanel {
    Column(
      Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
          "${month.year}年${month.monthValue}月",
          modifier = Modifier.weight(1f),
          style = MaterialTheme.typography.titleSmall,
        )
        AppHeaderIconButton(
          Icons.Outlined.ChevronLeft, "上个月", onClick = { onMonthChange(month.minusMonths(1)) },
          enabled = enabled && (month.year > 1 || month.monthValue > 1),
        )
        AppHeaderIconButton(
          Icons.Outlined.ChevronRight, "下个月", onClick = { onMonthChange(month.plusMonths(1)) },
          enabled = enabled && month < currentMonth,
        )
      }
      ExpenseHomeSummaryMetric("${period}净支出", summary.monthCents, amountFormat, emphasized = true)
      AppDivider(paddingStart = 0.dp, paddingEnd = 0.dp)
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ExpenseHomeSummaryMetric("${period}收入", summary.monthIncomeCents, amountFormat, Modifier.weight(1f))
        ExpenseHomeSummaryMetric(
          "${period}结余",
          summary.monthIncomeCents - summary.monthCents,
          amountFormat,
          modifier = Modifier.weight(1f),
          isBalance = true,
        )
      }
    }
  }
}

@Composable
private fun ExpenseHomeSummaryMetric(
  label: String,
  cents: Long,
  amountFormat: NumberFormat,
  modifier: Modifier = Modifier,
  emphasized: Boolean = false,
  isBalance: Boolean = false,
) {
  val typography = MaterialTheme.typography
  val colors = MaterialTheme.colorScheme
  val hasDeficit = isBalance && cents < 0
  val sign = when {
    cents < 0 -> "−"
    isBalance && cents > 0 -> "+"
    else -> ""
  }
  Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(label, style = typography.labelMedium, color = colors.onSurfaceVariant)
    Text(
      text = buildAnnotatedString {
        withStyle(
          SpanStyle(
            color = if (hasDeficit) colors.error else colors.onSurfaceVariant,
            fontSize = if (emphasized) typography.headlineSmall.fontSize else typography.bodySmall.fontSize,
          ),
        ) { append("${sign}¥") }
        append('\u202F')
        append(amountFormat.format(BigDecimal.valueOf(cents, 2).abs()))
      },
      style = if (emphasized) typography.displayMedium else typography.titleMedium,
      color = if (hasDeficit) colors.error else colors.onSurface,
    )
  }
}

@Composable
internal fun ExpenseMonthSummary(
  month: YearMonth,
  months: List<YearMonth>,
  currentMonth: YearMonth,
  summary: ExpenseLedgerSummary,
  enabled: Boolean,
  onMonthChange: (YearMonth) -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val periodLabel = if (month == currentMonth) "本月" else "当月"
  var choosingMonth by remember { mutableStateOf(false) }
  val options = remember(months, currentMonth) {
    months.map { option ->
      val dateLabel = "${option.year}年${option.monthValue}月"
      AppSelectOption(option, if (option == currentMonth) "$dateLabel · 本月" else dateLabel)
    }
  }
  AppPanel(containerColor = colors.primaryContainer) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      AppSelectField(
        label = "查账月份",
        value = month,
        options = options,
        onValueChange = onMonthChange,
        expanded = choosingMonth,
        onExpandedChange = { choosingMonth = it },
        enabled = enabled,
      )
      Text("${periodLabel}净支出", style = MaterialTheme.typography.labelLarge, color = colors.onPrimaryContainer)
      Text("¥${formatExpenseAmount(summary.monthCents)}", style = MaterialTheme.typography.headlineLarge,
        color = colors.onPrimaryContainer)
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("${periodLabel}收入", style = MaterialTheme.typography.labelMedium, color = colors.onPrimaryContainer)
          Text("¥${formatExpenseAmount(summary.monthIncomeCents)}", style = MaterialTheme.typography.titleSmall,
            color = colors.onPrimaryContainer)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("${periodLabel}收支结余", style = MaterialTheme.typography.labelMedium, color = colors.onPrimaryContainer)
          Text("¥${formatExpenseAmount(summary.monthIncomeCents - summary.monthCents)}",
            style = MaterialTheme.typography.titleSmall, color = colors.onPrimaryContainer)
        }
      }
      if (summary.monthReturnedCents > 0) {
        Text(
          "支出 ¥${formatExpenseAmount(summary.monthGrossCents)} · 抵扣 ¥${formatExpenseAmount(summary.monthReturnedCents)}",
          style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer,
        )
      }
      if (month == currentMonth) {
        Text("今日净支出 ¥${formatExpenseAmount(summary.todayCents)}",
          style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
      }
    }
  }
}

@Composable
internal fun ExpenseCategorySummary(
  summary: ExpenseLedgerSummary,
  categories: List<ExpenseCategory>,
  onSelect: (String) -> Unit,
) {
  val formatter = remember {
    NumberFormat.getPercentInstance(Locale.SIMPLIFIED_CHINESE).apply { maximumFractionDigits = 1 }
  }
  val totals = remember(summary.categoryTotals) { summary.categoryTotals.entries.sortedByDescending { it.value.netCents } }
  val gross = summary.monthGrossCents
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    totals.forEach { (category, total) ->
      val ratio = if (gross == 0L) 0.0 else total.spentCents.toDouble() / gross
      val detail = buildList {
        if (gross > 0) add("原支出占比 ${formatter.format(ratio)}")
        if (total.returnedCents > 0) add("抵扣 ¥${formatExpenseAmount(total.returnedCents)}")
      }.joinToString(" · ")
      val label = categories.expenseCategoryLabel(category)
      AppPanel {
        Column {
          AppActionRow(
            title = label,
            subtitle = detail,
            onClick = { onSelect(category) },
            leadingContent = { ExpenseCategoryIcon(category, label) },
            trailingContent = {
              Text("¥${formatExpenseAmount(total.netCents)}", style = MaterialTheme.typography.titleSmall)
            },
          )
          if (gross > 0) {
            AppLinearProgressIndicator(
              progress = { ratio.toFloat() },
              modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
              animateProgress = false,
            )
          }
        }
      }
    }
  }
}

@Composable
internal fun ExpenseBudgetSummary(
  budgets: List<ExpenseBudgetUsage>,
  categories: List<ExpenseCategory>,
  warnings: Boolean,
  onManage: () -> Unit,
) {
  AppPanel {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("月预算", style = MaterialTheme.typography.titleMedium)
      budgets.forEach { usage ->
        val title = usage.budget.categoryId?.let(categories::expenseCategoryLabel) ?: "整月总预算"
        val balance = when {
          usage.remainingCents < 0 -> "已超出 ¥${formatExpenseAmount(-usage.remainingCents)}"
          warnings && usage.nearLimit -> "接近上限，剩余 ¥${formatExpenseAmount(usage.remainingCents)}"
          else -> "剩余 ¥${formatExpenseAmount(usage.remainingCents)}"
        }
        AppActionRow(title, subtitle = "已用 ¥${formatExpenseAmount(usage.usedCents)} · $balance", onClick = onManage)
      }
    }
  }
}

@Composable
internal fun ExpenseBackupAction(
  today: LocalDate,
  enabled: Boolean,
  onExport: (Uri) -> Unit,
  onRestore: (Uri) -> Unit,
) {
  var open by remember { mutableStateOf(false) }
  val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
    it?.let(onExport)
  }
  val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
    it?.let(onRestore)
  }
  AppHeaderIconButton(Icons.Outlined.FolderOpen, "备份与恢复", onClick = { open = true }, enabled = enabled)
  if (open) {
    AppDialog(
      title = "备份与恢复",
      icon = Icons.Outlined.FolderOpen,
      onDismissRequest = { open = false },
      footer = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          AppDialogSecondaryButton(
            text = "从备份恢复",
            modifier = Modifier.weight(1f),
            enabled = enabled,
            onClick = {
              open = false
              restorePicker.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
            },
          )
          AppDialogPrimaryButton(
            text = "导出备份",
            modifier = Modifier.weight(1f),
            enabled = enabled,
            onClick = {
              open = false
              exportPicker.launch("MY-记账备份-$today.json")
            },
          )
        }
      },
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("导出当前账号的账目和账本设置。备份文件中可直接查看金额和备注。", style = MaterialTheme.typography.bodyMedium)
        Text("恢复时合并到当前账号，同一笔记录以云端版本为准。", style = MaterialTheme.typography.bodyMedium)
      }
    }
  }
}
