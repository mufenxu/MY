package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CurrencyYen
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cn.pxyb.mycontrol.cancelExpenseCaptureNotification
import cn.pxyb.mycontrol.data.ExpenseCaptureCandidate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.EXPENSE_AMOUNT_EXPRESSION_MAX_LENGTH
import cn.pxyb.mycontrol.data.EXPENSE_NOTE_MAX_LENGTH
import cn.pxyb.mycontrol.data.OTHER_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseAmountCalculation
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseDraft
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.ExpensePreset
import cn.pxyb.mycontrol.data.ExpenseSearchFilter
import cn.pxyb.mycontrol.data.availableExpenseYears
import cn.pxyb.mycontrol.data.calculateExpenseAmount
import cn.pxyb.mycontrol.data.dueExpenseBills
import cn.pxyb.mycontrol.data.expenseBudgetUsage
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.expenseLedgerSummary
import cn.pxyb.mycontrol.data.expenseMonthTrend
import cn.pxyb.mycontrol.data.expenseYearlySummary
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.newExpenseId
import cn.pxyb.mycontrol.data.parseExpenseDate
import cn.pxyb.mycontrol.data.parseSignedExpenseCents
import cn.pxyb.mycontrol.data.parseExpenseTags
import cn.pxyb.mycontrol.data.selectableExpenseCategories
import cn.pxyb.mycontrol.data.validExpenseTags
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogSize
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppGroupedCard
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.feedback.LocalAppFeedback
import cn.pxyb.mycontrol.ui.components.filter.AppFilterChip
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.interaction.AppSwipeAction
import cn.pxyb.mycontrol.ui.components.interaction.AppSwipeActions
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.layout.adaptiveGridColumnCount
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.awaitCancellation
import cn.pxyb.mycontrol.ui.components.picker.AppDateField

private enum class ExpenseView(val label: String) {
  Details("明细"),
  Categories("分类汇总"),
  Yearly("年度账单"),
}

internal enum class ExpenseLedgerPage(val title: String) {
  Home("记账"),
  Calendar("记账日历"),
  MonthDetails("月度明细"),
}

@Composable
internal fun ExpenseLedgerScreen(
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  contentPadding: PaddingValues,
  page: ExpenseLedgerPage,
  onBack: () -> Unit,
  onOpenTools: (ExpenseTool, YearMonth) -> Unit,
  onOpenCalendar: (YearMonth) -> Unit,
  onOpenMonthDetails: (YearMonth) -> Unit,
  onOpenAccounts: () -> Unit,
  onOpenSearch: (ExpenseSearchFilter) -> Unit,
  onOpenReview: (ExpenseReviewSection, YearMonth, String?) -> Unit,
  initialMonth: YearMonth? = null,
) {
  var draft by remember { mutableStateOf<ExpenseDraft?>(null) }
  var selectedMonth by rememberSaveable { mutableStateOf(initialMonth?.toString()) }
  var selectedDay by rememberSaveable { mutableStateOf<String?>(null) }
  var view by rememberSaveable { mutableStateOf(ExpenseView.Details) }
  val listState = rememberLazyListState()
  val context = LocalContext.current
  val feedback = LocalAppFeedback.current
  val today = LocalDate.now()
  val currentMonth = YearMonth.from(today)
  val month = selectedMonth?.let(YearMonth::parse) ?: currentMonth
  var selectedYear by rememberSaveable { mutableIntStateOf(month.year) }
  var expandedCategory by rememberSaveable(month.toString()) { mutableStateOf<String?>(null) }
  val showCalendar = page == ExpenseLedgerPage.Calendar
  val showMonthDetails = page == ExpenseLedgerPage.MonthDetails
  val date = expenseCalendarDate(month, today, selectedDay?.let(LocalDate::parse))
  val recordDate = if (page == ExpenseLedgerPage.Home) today else date
  val canRecord = !state.busy && (state.recordDraft != null || !recordDate.isAfter(today))
  val recordLabel = if (state.recordDraft == null) "记一笔" else "继续草稿"
  val settings = state.settings
  val categories = remember(settings.categories) { settings.allCategories() }
  val accountNames = remember(settings.accounts) { settings.accounts.associate { it.id to it.name } }
  val defaultAccountId = remember(state.lastAccountId, settings.accounts) {
    state.lastAccountId?.takeIf { id -> settings.accounts.any { it.id == id && !it.archived } }
  }
  val months = remember(state.entries, settings.budgets, currentMonth, month) {
    val available = settings.budgets.mapTo(mutableSetOf(currentMonth, month)) { it.month }
    state.entries.filterNot { it.kind.accountOnly }.mapTo(available) { YearMonth.from(it.date) }.sortedDescending()
  }
  val years = remember(state.entries, today) { availableExpenseYears(state.entries, today) }
  val summary = remember(state.entries, today, month) {
    expenseLedgerSummary(state.entries, today, month, null, "")
  }
  val yearlySummary = remember(state.entries, categories, selectedYear, showMonthDetails, view) {
    if (showMonthDetails && view == ExpenseView.Yearly) {
      expenseYearlySummary(state.entries, categories, selectedYear)
    } else null
  }
  val dailyNet = remember(summary.entriesByDate) {
    summary.entriesByDate.mapValues { (_, entries) -> entries.sumOf(ExpenseEntry::netCents) }
  }
  val dailyCalendarSummaries = remember(summary.entriesByDate) {
    expenseCalendarDaySummaries(summary.entriesByDate)
  }
  val due = remember(settings, state.entries, today) { dueExpenseBills(settings, state.entries, today) }
  val budgets = remember(settings, summary, month) { expenseBudgetUsage(settings, summary, month) }
  val openEditor: (ExpenseEntry?) -> Unit = { entry ->
    ledger.clearFeedback()
    draft = if (entry == null) {
      state.recordDraft ?: ExpenseDraft(
        date = recordDate.toString(),
        accountId = defaultAccountId,
        recordId = newExpenseId(),
      )
    } else ExpenseDraft(original = entry)
  }
  val repeatEntry: (ExpenseEntry) -> Unit = { entry ->
    ledger.clearFeedback()
    draft = ExpenseDraft(
      amount = formatExpenseAmount(entry.amountCents),
      date = today.toString(),
      categoryId = entry.categoryId.takeIf { id -> categories.selectableExpenseCategories().any { it.id == id } },
      note = entry.note,
      legacyPaymentMethod = entry.paymentMethod,
      accountId = entry.accountId?.takeIf { id -> settings.accounts.any { it.id == id && !it.archived } }
        ?: defaultAccountId,
      recordId = newExpenseId(),
    )
  }
  fun selectMonth(next: YearMonth) {
    selectedMonth = next.takeUnless { it == currentMonth }?.toString()
    selectedDay = null
    selectedYear = next.year
  }

  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
    if (page == ExpenseLedgerPage.Home) {
      ledger.refreshCapturedExpenses()
    }
  }
  LaunchedEffect(state.loaded, state.pendingOpenRecord, page) {
    if (page == ExpenseLedgerPage.Home && state.loaded && state.pendingOpenRecord) {
      ledger.consumeOpenRecord()
      openEditor(null)
    }
  }
  LaunchedEffect(state.loaded, state.pendingCaptureId, page) {
    val captureId = state.pendingCaptureId
    if (page == ExpenseLedgerPage.Home && state.loaded && captureId != null) {
      ledger.refreshCapturedExpenses()
      val candidate = ledger.state.value.capturedExpenses.firstOrNull { it.id == captureId }
      ledger.consumeOpenCapture()
      if (candidate != null) {
        ledger.clearFeedback()
        draft = candidate.toExpenseDraft(defaultAccountId)
      } else {
        feedback.show("该笔捕获记录已处理或已忽略。", false)
      }
    }
  }
  DisposableEffect(ledger) {
    onDispose { ledger.flushPendingDelete() }
  }

  AppSubPage(
    title = page.title,
    contentPadding = contentPadding,
    onBack = onBack,
    listState = listState,
    refreshing = state.refreshing,
    onRefresh = (ledger::load).takeIf { state.loaded },
    actions = if (state.loaded) ({
      if (showCalendar) {
        if (month != currentMonth || date != today) {
          AppHeaderIconButton(
            Icons.Outlined.Today, "回到今天",
            onClick = {
              selectedMonth = null
              selectedDay = null
            },
            enabled = !state.busy,
          )
        }
      } else if (showMonthDetails) {
        AppHeaderIconButton(Icons.Outlined.Add, recordLabel, onClick = { openEditor(null) }, enabled = canRecord)
        ExpenseCsvExportAction(ledger, summary.entriesByDate.values.flatten(), "MY-月度明细-$month.csv", !state.busy)
      } else {
        AppHeaderIconButton(
          Icons.Outlined.CalendarMonth, ExpenseLedgerPage.Calendar.title,
          onClick = { onOpenCalendar(month) }, enabled = !state.busy,
        )
        AppHeaderIconButton(
          Icons.Outlined.Settings, "账本工具",
          onClick = { onOpenTools(ExpenseTool.Templates, month) }, enabled = !state.busy,
        )
      }
    }) else null,
  ) {
    if (!state.loaded && state.error == null) {
      item { AppLoadingState("正在读取账本") }
    }
    if (state.fileBusy) {
      item(key = "file-progress") { AppLoadingState("正在处理账本文件") }
    }
    (state.fileError ?: state.message)?.let { feedback ->
      item(key = "backup-feedback") {
        AppFeedbackBanner(
          message = feedback,
          type = if (state.fileError != null) AppFeedbackType.Error else AppFeedbackType.Success,
          onDismiss = ledger::clearFeedback,
        )
      }
    }
    state.error?.takeIf { !state.loaded || draft == null }?.let { error ->
      item(key = "error") {
        AppFeedbackBanner(
          message = error,
          type = AppFeedbackType.Error,
          onRetry = if (!state.loaded) ledger::load else null,
          showCloseButton = state.loaded,
          onDismiss = ledger::clearFeedback,
        )
      }
    }
    state.pendingDeleteEntry?.let { pending ->
      item(key = "undo-delete") {
        AppPanel(containerColor = ColorTokens.Green.container) {
          Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text(
              "已删除「${pending.note.ifBlank { categories.expenseCategoryLabel(pending.categoryId) }}」¥${formatExpenseAmount(pending.amountCents)}",
              style = MaterialTheme.typography.bodyMedium,
              color = ColorTokens.Green.foreground,
              modifier = Modifier.weight(1f),
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            AppSecondaryButton("撤销", ledger::undoPendingDelete, height = 36.dp, compact = true)
          }
        }
      }
    }
    if (state.loaded && !showMonthDetails) {
      if (!showCalendar) {
        item(key = "home-month") {
          ExpenseHomeMonthSummary(
            month = month,
            currentMonth = currentMonth,
            today = today,
            summary = summary,
            categories = categories,
            enabled = !state.busy,
            onMonthChange = ::selectMonth,
            budgets = budgets,
            budgetWarnings = settings.budgetWarnings,
            onOpenBudgets = { onOpenTools(ExpenseTool.Budgets, month) },
          )
        }
        if (state.capturedExpenses.isNotEmpty()) {
          item(key = "captured-expenses") {
            ExpenseCapturedPanel(
              items = state.capturedExpenses,
              categories = categories,
              enabled = !state.busy,
              onEdit = { candidate ->
                ledger.clearFeedback()
                draft = candidate.toExpenseDraft(defaultAccountId)
              },
              onApprove = { candidate ->
                ledger.approveCapturedExpense(context, candidate, defaultAccountId)
              },
              onDismiss = { candidate ->
                ledger.dismissCapturedExpense(context, candidate.id)
              },
            )
          }
        }
        if (due.isNotEmpty()) {
          item(key = "due-bills") {
            AppPanel(containerColor = ColorTokens.Amber.container) {
              AppActionRow(
                title = "周期账单 · ${due.size} 笔待确认",
                subtitle = "${due.first().date} · ${due.first().plan.preset.name}",
                enabled = !state.busy,
                onClick = { onOpenTools(ExpenseTool.Recurring, month) },
              )
            }
          }
        }
        item(key = "home-record") {
          AppButton(
            text = recordLabel,
            onClick = { openEditor(null) },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Outlined.Add,
            enabled = canRecord,
          )
        }
        item(key = "home-quick-nav") {
          ExpenseHomeQuickNav(
            enabled = !state.busy,
            onOpenCalendar = { onOpenCalendar(month) },
            onOpenMonthDetails = { onOpenMonthDetails(month) },
            onOpenAccounts = onOpenAccounts,
            onOpenSearch = { onOpenSearch(ExpenseSearchFilter()) },
          )
        }
      }
      if (showCalendar) {
        val dayEntries = summary.entriesByDate[date].orEmpty()
        item(key = "calendar") {
          ExpenseCalendarMonth(
            month = month,
            today = today,
            selectedDate = date,
            summary = summary,
            dailySummaries = dailyCalendarSummaries,
            enabled = !state.busy,
            onMonthChange = ::selectMonth,
            onDateChange = { selectedDay = it.toString() },
            onOpenDetails = { onOpenMonthDetails(month) },
          )
        }
        item(key = "calendar-record") {
          if (state.recordDraft != null) {
            AppButton(recordLabel, onClick = { openEditor(null) }, modifier = Modifier.fillMaxWidth(), enabled = canRecord)
          } else {
            ExpenseCalendarRecordButton(date, enabled = canRecord) { openEditor(null) }
          }
        }
        item(key = "calendar-day-title") {
          ExpenseDayHeading(date, today, dailyNet[date] ?: 0L)
        }
        if (dayEntries.isEmpty()) {
          item(key = "calendar-empty-day") {
            AppEmptyState(title = if (date.isAfter(today)) "到了这一天就可以记账" else "当天还没有账目")
          }
        } else {
          item(key = "calendar-day-entries-$date") {
            AppGroupedCard {
              dayEntries.forEachIndexed { index, entry ->
                key(entry.backupId) {
                  if (index > 0) AppDivider(paddingStart = 68.dp)
                  ExpenseSwipeableLedgerEntry(
                    entry = entry,
                    categories = categories,
                    accountNames = accountNames,
                    enabled = !state.busy,
                    onClick = { openEditor(entry) },
                    onRepeat = repeatEntry,
                    onDelete = ledger::stageDelete,
                  )
                }
              }
            }
          }
        }
      } else {
        val recentEntries = summary.entriesByDate.entries.sortedByDescending { it.key }.asSequence()
          .flatMap { it.value.asSequence() }.take(8).groupBy(ExpenseEntry::date)
        if (recentEntries.isEmpty()) {
          item(key = "home-empty") {
            AppEmptyState(title = "这个月还没有账目", icon = Icons.AutoMirrored.Outlined.ReceiptLong)
          }
        }
        recentEntries.forEach { (entryDate, entries) ->
          item(key = "recent-$entryDate") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              ExpenseDayHeading(entryDate, today, dailyNet.getValue(entryDate))
              AppGroupedCard {
                entries.forEachIndexed { index, entry ->
                  key(entry.backupId) {
                    if (index > 0) AppDivider(paddingStart = 68.dp)
                    ExpenseSwipeableLedgerEntry(
                      entry = entry,
                      categories = categories,
                      accountNames = accountNames,
                      enabled = !state.busy,
                      onClick = { openEditor(entry) },
                      onRepeat = repeatEntry,
                      onDelete = ledger::stageDelete,
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
    if (state.loaded && showMonthDetails) {
      item(key = "summary") {
        ExpenseMonthSummary(month, months, currentMonth, summary, enabled = !state.busy, onMonthChange = ::selectMonth)
      }
      item(key = "month-review") {
        AppGroupedCard {
          AppActionRow("筛选流水", icon = Icons.Outlined.Search, enabled = !state.busy,
            onClick = { onOpenSearch(ExpenseSearchFilter(month)) })
          AppDivider(paddingStart = 52.dp)
          AppActionRow("月底对账", enabled = !state.busy,
            onClick = { onOpenReview(ExpenseReviewSection.MonthEnd, month, null) })
        }
      }
      item(key = "view") {
        AppSegmentedControl(ExpenseView.entries, view, { view = it }, ExpenseView::label)
      }
      if (view == ExpenseView.Yearly && yearlySummary != null) {
        item(key = "yearly-overview") {
          ExpenseYearlyOverviewCard(
            summary = yearlySummary,
            years = years,
            categories = categories,
            selectedMonth = month,
            enabled = !state.busy,
            onYearChange = { selectedYear = it },
            onSelectMonth = { target ->
              selectMonth(target)
              view = ExpenseView.Details
            },
          )
        }
      } else {
        if (summary.categoryTotals.isNotEmpty()) {
          item(key = "trend") {
            val trend = remember(state.entries, month, today) { expenseMonthTrend(state.entries, month, today) }
            ExpenseMonthTrendPanel(month, trend, enabled = !state.busy) {
              onOpenSearch(ExpenseSearchFilter(from = it, through = it))
            }
          }
        }
        if (budgets.isNotEmpty()) {
          item(key = "budgets") {
            ExpenseBudgetSummary(budgets, categories, settings.budgetWarnings) { onOpenTools(ExpenseTool.Budgets, month) }
          }
        }
        if (summary.categoryTotals.isEmpty() && summary.monthIncomeCents == 0L) {
          item(key = "empty-month") {
            AppEmptyState(
              title = "这个月还没有账目",
              icon = Icons.AutoMirrored.Outlined.ReceiptLong,
            )
          }
        } else if (view == ExpenseView.Categories && summary.categoryTotals.isNotEmpty()) {
          expenseCategorySummary(summary, categories, expandedCategory, onExpand = { expandedCategory = it }) {
            onOpenSearch(ExpenseSearchFilter(month).copy(categoryId = it))
          }
        } else {
          summary.entriesByDate.forEach { (entryDate, entries) ->
            item(key = "month-day-$entryDate") {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpenseDayHeading(entryDate, today, dailyNet.getValue(entryDate))
                AppGroupedCard {
                  entries.forEachIndexed { index, entry ->
                    key(entry.backupId) {
                      if (index > 0) AppDivider(paddingStart = 68.dp)
                      ExpenseSwipeableLedgerEntry(
                        entry = entry,
                        categories = categories,
                        accountNames = accountNames,
                        enabled = !state.busy,
                        onClick = { openEditor(entry) },
                        onRepeat = repeatEntry,
                        onDelete = ledger::stageDelete,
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

  draft?.let { current ->
    ExpenseRecordDialog(
      draft = current,
      state = state,
      categories = categories,
      ledger = ledger,
      onChange = { draft = it },
      onClose = { draft = null },
      onTrackReceivable = { entry -> onOpenReview(ExpenseReviewSection.Receivables, YearMonth.from(entry.date), entry.backupId) },
      onSaved = { entry ->
        val captureId = entry.sourceKey?.removePrefix("capture:")?.takeIf {
          entry.sourceKey.startsWith("capture:") && it.isNotBlank()
        }
        if (captureId != null) {
          cancelExpenseCaptureNotification(context, cn.pxyb.mycontrol.data.SessionStore(context).readActiveUsername(), captureId)
        }
        if (entry.kind == ExpenseKind.Transfer) feedback.show("已记录转账，可在资金账户查看。", false)
        selectMonth(YearMonth.from(entry.date))
        selectedDay = entry.date.toString()
        view = ExpenseView.Details
        listState.requestScrollToItem(0)
      },
    )
  }
}
