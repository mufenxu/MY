package cn.pxyb.mycontrol.ui.feature.expenses

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FileDownload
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseCategoryTotal
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseBudgetUsage
import cn.pxyb.mycontrol.data.ExpenseLedgerSummary
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.groupedCategoryTotals
import cn.pxyb.mycontrol.ui.components.button.AppDialogPrimaryButton
import cn.pxyb.mycontrol.ui.components.button.AppDialogSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.feedback.AppLinearProgressIndicator
import cn.pxyb.mycontrol.ui.components.input.AppSelectField
import cn.pxyb.mycontrol.ui.components.input.AppSelectOption
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

// 首页月度总览卡片：上段是净支出大数字 + 分类环，虚线撕口，下段是收入 / 结余、今日/日均与可选本月预算进度。
@Composable
internal fun ExpenseHomeMonthSummary(
  month: YearMonth,
  currentMonth: YearMonth,
  today: LocalDate,
  summary: ExpenseLedgerSummary,
  categories: List<ExpenseCategory>,
  enabled: Boolean,
  onMonthChange: (YearMonth) -> Unit,
  budgets: List<ExpenseBudgetUsage> = emptyList(),
  budgetWarnings: Boolean = true,
  onOpenBudgets: (() -> Unit)? = null,
) {
  val period = if (month == currentMonth) "本月" else "当月"
  val amountFormat = remember {
    NumberFormat.getNumberInstance(Locale.SIMPLIFIED_CHINESE).apply {
      minimumFractionDigits = 2
      maximumFractionDigits = 2
    }
  }
  val averageDays = if (month == currentMonth) today.dayOfMonth else month.lengthOfMonth()
  val dailyAverage = remember(summary.monthCents, averageDays) {
    BigDecimal.valueOf(summary.monthCents, 2)
      .divide(BigDecimal(averageDays), 2, RoundingMode.HALF_UP).movePointRight(2).longValueExact()
  }
  AppPanel {
    Column(
      Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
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
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("${period}净支出", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          Text(
            text = buildAnnotatedString {
              withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = MaterialTheme.typography.headlineSmall.fontSize)) {
                if (summary.monthCents < 0) append("−")
                append("¥")
              }
              append('\u202F')
              append(amountFormat.format(BigDecimal.valueOf(summary.monthCents, 2).abs()))
            },
            style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        ExpenseHomeCategoryRing(summary, categories, Modifier.size(100.dp))
      }
      ExpenseTearDivider()
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          ExpenseHomeStatLine("${period}收入", summary.monthIncomeCents, amountFormat)
          ExpenseHomeStatLine("${period}结余", summary.monthIncomeCents - summary.monthCents, amountFormat, isBalance = true)
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
          if (month == currentMonth) {
            ExpenseHomeStatLine("今日支出", summary.todayCents, amountFormat, dot = false)
          }
          ExpenseHomeStatLine("日均", dailyAverage, amountFormat, dot = false)
        }
      }
      val totalBudget = remember(budgets) { budgets.firstOrNull { it.budget.categoryId == null } }
      if (totalBudget != null) {
        val ratio = if (totalBudget.budget.amountCents <= 0L) 0f
        else (totalBudget.usedCents.toFloat() / totalBudget.budget.amountCents.toFloat()).coerceIn(0f, 1f)
        val remainingDays = if (month == currentMonth) (month.lengthOfMonth() - today.dayOfMonth + 1).coerceAtLeast(1) else 0
        val dailyAllowance = if (remainingDays > 0 && totalBudget.remainingCents > 0L) totalBudget.remainingCents / remainingDays else null
        val statusColor = when {
          totalBudget.remainingCents < 0L -> ColorTokens.Red.foreground
          budgetWarnings && totalBudget.nearLimit -> ColorTokens.Amber.foreground
          else -> MaterialTheme.colorScheme.primary
        }
        val statusText = when {
          totalBudget.remainingCents < 0L -> "已超支 ¥${formatExpenseAmount(-totalBudget.remainingCents)}"
          dailyAllowance != null -> "剩 ¥${formatExpenseAmount(totalBudget.remainingCents)} · 日均可花 ¥${formatExpenseAmount(dailyAllowance)}"
          else -> "剩余 ¥${formatExpenseAmount(totalBudget.remainingCents)}"
        }
        AppInsetPanel(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(
              if (onOpenBudgets != null && enabled) {
                Modifier.clickable(role = Role.Button, onClick = onOpenBudgets)
              } else Modifier,
            ),
        ) {
          Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text(
                "${period}总预算 ¥${formatExpenseAmount(totalBudget.budget.amountCents)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                statusText,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            AppLinearProgressIndicator(
              progress = { ratio },
              modifier = Modifier.fillMaxWidth(),
              color = statusColor,
              animateProgress = false,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ExpenseHomeStatLine(
  label: String,
  cents: Long,
  amountFormat: NumberFormat,
  isBalance: Boolean = false,
  dot: Boolean = true,
) {
  val colors = MaterialTheme.colorScheme
  val valueColor = when {
    cents < 0 -> ColorTokens.Red.foreground
    cents > 0 -> ColorTokens.Green.foreground
    else -> colors.onSurfaceVariant
  }
  val sign = when {
    cents < 0 -> "−"
    isBalance && cents > 0 -> "+"
    else -> ""
  }
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    if (dot) Box(Modifier.size(8.dp).background(valueColor, CircleShape))
    Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    Text(
      "$sign¥${amountFormat.format(BigDecimal.valueOf(cents, 2).abs())}",
      style = MaterialTheme.typography.titleSmall,
      color = valueColor,
    )
  }
}

/** 票据撕口：贯穿卡片的圆点虚线，替代实色分割线。 */
@Composable
internal fun ExpenseTearDivider(modifier: Modifier = Modifier) {
  val color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
  Canvas(modifier.fillMaxWidth().height(2.dp)) {
    val y = size.height / 2
    drawLine(
      color = color,
      start = Offset(1.dp.toPx(), y),
      end = Offset(size.width - 1.dp.toPx(), y),
      strokeWidth = 2.dp.toPx(),
      cap = StrokeCap.Round,
      pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 7.dp.toPx())),
    )
  }
}

private const val EXPENSE_RING_MAX_SLICES = 5

private data class ExpenseRingSlice(val label: String, val cents: Long, val color: Color)

/**
 * 分类环：按净支出从大到小切片，内置分类沿用列表图标的成组色，超出 5 类折进「其他」。
 * 环心显示占比最高的分类。
 */
@Composable
private fun ExpenseHomeCategoryRing(
  summary: ExpenseLedgerSummary,
  categories: List<ExpenseCategory>,
  modifier: Modifier = Modifier,
) {
  val colors = MaterialTheme.colorScheme
  val percentFormat = remember {
    NumberFormat.getPercentInstance(Locale.SIMPLIFIED_CHINESE).apply { maximumFractionDigits = 1 }
  }
  val ranked = remember(summary.categoryTotals, categories) {
    summary.groupedCategoryTotals(categories).entries.filter { it.value.netCents > 0 }.sortedByDescending { it.value.netCents }
  }
  // 自定义分类没有固定语义色，按排名轮流取备选色，保证相邻切片可区分。
  val fallbackColors = listOf(colors.primary, ColorTokens.Amber.foreground, ColorTokens.Indigo.foreground, ColorTokens.Cyan.foreground)
  var fallbackIndex = 0
  val leading = ranked.take(EXPENSE_RING_MAX_SLICES).map { (categoryId, total) ->
    val color = expenseCategoryAccent(categoryId)?.foreground ?: fallbackColors[fallbackIndex++ % fallbackColors.size]
    ExpenseRingSlice(categories.expenseCategoryLabel(categoryId), total.netCents, color)
  }
  val rest = ranked.drop(EXPENSE_RING_MAX_SLICES)
  val slices = if (rest.isEmpty()) leading else leading.dropLast(1) + ExpenseRingSlice(
    "其他", rest.sumOf { it.value.netCents } + leading.last().cents, colors.onSurfaceVariant,
  )
  val total = ranked.sumOf { it.value.netCents }
  val top = slices.firstOrNull()
  val topRatio = if (total <= 0L || top == null) 0.0 else top.cents.toDouble() / total
  val description = when {
    total <= 0L -> "暂无支出"
    else -> "支出构成：" + slices.joinToString("、") { "${it.label} ${percentFormat.format(it.cents.toDouble() / total)}" }
  }

  Box(modifier, contentAlignment = Alignment.Center) {
    Canvas(Modifier.matchParentSize().semantics { contentDescription = description }) {
      val stroke = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
      val inset = stroke.width / 2 + 1.dp.toPx()
      val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
      val topLeft = Offset(inset, inset)
      drawArc(
        color = colors.surfaceContainerHigh,
        startAngle = 0f, sweepAngle = 360f, useCenter = false,
        topLeft = topLeft, size = arcSize,
        style = Stroke(stroke.width),
      )
      if (total > 0L) {
        val gap = if (slices.size > 1) 10f else 0f
        var start = -90f
        slices.forEach { slice ->
          val sweep = slice.cents.toDouble() / total * 360.0
          drawArc(
            color = slice.color,
            startAngle = start + gap / 2,
            sweepAngle = (sweep - gap).toFloat().coerceAtLeast(0.5f),
            useCenter = false, topLeft = topLeft, size = arcSize, style = stroke,
          )
          start += sweep.toFloat()
        }
      }
    }
    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
      Text(
        if (top == null) "支出构成" else top.label,
        style = MaterialTheme.typography.labelSmall,
        color = colors.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
      )
      Text(
        if (top == null) "暂无" else percentFormat.format(topRatio),
        style = MaterialTheme.typography.titleMedium,
        color = colors.onSurface,
      )
    }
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
  val amountFormat = remember {
    NumberFormat.getNumberInstance(Locale.SIMPLIFIED_CHINESE).apply {
      minimumFractionDigits = 2
      maximumFractionDigits = 2
    }
  }
  var choosingMonth by remember { mutableStateOf(false) }
  val options = remember(months, currentMonth) {
    months.map { option ->
      val dateLabel = "${option.year}年${option.monthValue}月"
      AppSelectOption(option, if (option == currentMonth) "$dateLabel · 本月" else dateLabel)
    }
  }
  val balance = summary.monthIncomeCents - summary.monthCents
  AppPanel {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      AppSelectField(
        label = "查账月份",
        value = month,
        options = options,
        onValueChange = onMonthChange,
        expanded = choosingMonth,
        onExpandedChange = { choosingMonth = it },
        enabled = enabled,
      )
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${periodLabel}净支出", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Text(
          text = buildAnnotatedString {
            withStyle(SpanStyle(color = colors.onSurfaceVariant, fontSize = MaterialTheme.typography.headlineSmall.fontSize)) {
              if (summary.monthCents < 0L) append("−")
              append("¥")
            }
            append('\u202F')
            append(amountFormat.format(BigDecimal.valueOf(summary.monthCents, 2).abs()))
          },
          style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
          color = colors.onSurface,
        )
      }
      ExpenseTearDivider()
      AppInsetPanel {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${periodLabel}收入", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Text(
              "+¥${formatExpenseAmount(summary.monthIncomeCents)}",
              style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
              color = if (summary.monthIncomeCents > 0L) ColorTokens.Green.foreground else colors.onSurfaceVariant,
            )
          }
          Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${periodLabel}收支结余", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Text(
              (if (balance < 0L) "−¥" else if (balance > 0L) "+¥" else "¥") + formatExpenseAmount(kotlin.math.abs(balance)),
              style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
              color = when {
                balance < 0L -> ColorTokens.Red.foreground
                balance > 0L -> ColorTokens.Green.foreground
                else -> colors.onSurfaceVariant
              },
            )
          }
        }
      }
      if (summary.monthReturnedCents > 0 || month == currentMonth) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          if (summary.monthReturnedCents > 0) {
            Text(
              "原支出 ¥${formatExpenseAmount(summary.monthGrossCents)} · 抵扣 ¥${formatExpenseAmount(summary.monthReturnedCents)}",
              style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
              color = colors.onSurfaceVariant,
            )
          }
          if (month == currentMonth) {
            Text(
              "今日 ¥${formatExpenseAmount(summary.todayCents)}",
              style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
              color = colors.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

internal fun LazyListScope.expenseCategorySummary(
  summary: ExpenseLedgerSummary,
  categories: List<ExpenseCategory>,
  expandedId: String?,
  onExpand: (String?) -> Unit,
  onSelect: (String) -> Unit,
) {
  val totals = summary.groupedCategoryTotals(categories).entries.sortedByDescending { it.value.netCents }
  val groups = categories.groupBy(ExpenseCategory::parentId)
  val gross = summary.monthGrossCents
  totals.forEach { (id, total) ->
    val children = groups[id].orEmpty().mapNotNull { child ->
      summary.categoryTotals[child.id]?.let { child to it }
    }.sortedByDescending { it.second.netCents }
    val expanded = id == expandedId
    item(key = "category-total-$id") {
      val formatter = remember {
        NumberFormat.getPercentInstance(Locale.SIMPLIFIED_CHINESE).apply { maximumFractionDigits = 1 }
      }
      val ratio = if (gross == 0L) 0.0 else total.spentCents.toDouble() / gross
      val label = categories.expenseCategoryLabel(id)
      AppPanel {
        Column {
          AppActionRow(
            title = label,
            subtitle = listOfNotNull(
              "原支出占比 ${formatter.format(ratio)}".takeIf { gross > 0 },
              expenseCategoryReturnedLabel(total),
            ).joinToString(" · "),
            onClick = { onSelect(id) },
            leadingContent = { ExpenseCategoryIcon(id, label) },
            trailingContent = {
              Column(horizontalAlignment = Alignment.End) {
                ExpenseMoney(total.netCents)
                if (children.isNotEmpty()) {
                  ExpenseCategoryExpandButton(label, expanded) { onExpand(id.takeUnless { expanded }) }
                }
              }
            },
          )
          if (gross > 0) {
            AppLinearProgressIndicator(
              progress = { ratio.toFloat() },
              modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
              animateProgress = false,
            )
          }
          if (expanded && children.isNotEmpty()) {
            val direct = summary.categoryTotals[id]
            val subtotals = if (direct == null) children else listOf(null to direct) + children
            ExpenseSubcategoryGrid(subtotals, { it.first?.id ?: "direct" }, minCellWidth = 88.dp) { (child, subtotal) ->
              ExpenseSubcategoryTile(
                title = child?.label ?: "未细分",
                amount = "¥${formatExpenseAmount(subtotal.netCents)}",
                detail = expenseCategoryReturnedLabel(subtotal),
                onClick = child?.let { { onSelect(it.id) } },
              ) {
                ExpenseCategoryIcon(child?.id ?: id, child?.label ?: label, child?.parentId, circular = true)
              }
            }
          }
        }
      }
    }
  }
}

private fun expenseCategoryReturnedLabel(total: ExpenseCategoryTotal): String? =
  "抵扣 ¥${formatExpenseAmount(total.returnedCents)}".takeIf { total.returnedCents > 0 }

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
internal fun ExpenseCsvExportAction(
  ledger: ExpenseLedgerStateHolder,
  entries: List<ExpenseEntry>,
  filename: String,
  enabled: Boolean,
) {
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
    if (uri != null) ledger.exportCsv(uri, entries)
  }
  AppHeaderIconButton(Icons.Outlined.FileDownload, "导出 CSV", enabled = enabled && entries.isNotEmpty(),
    onClick = { picker.launch(filename) })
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
