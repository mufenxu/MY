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

@Composable
internal fun ExpenseRecordDialog(
  draft: ExpenseDraft,
  state: ExpenseLedgerUiState,
  categories: List<ExpenseCategory>,
  ledger: ExpenseLedgerStateHolder,
  onChange: (ExpenseDraft) -> Unit,
  onClose: () -> Unit,
  onTrackReceivable: ((ExpenseEntry) -> Unit)? = null,
  onSaved: (ExpenseEntry) -> Unit = {},
) {
  var pendingDelete by remember { mutableStateOf<ExpenseEntry?>(null) }
  var replacingDraft by remember { mutableStateOf<ExpenseDraft?>(null) }
  var discardingDraft by remember { mutableStateOf(false) }
  val today = LocalDate.now()
  val orderedRoots = remember(state.entries, categories) {
    val active = categories.selectableExpenseCategories()
    val byId = active.associateBy(ExpenseCategory::id)
    val roots = active.filter { it.parentId == null }
    val recent = state.entries.asSequence().filter { it.kind == ExpenseKind.Spending }
      .mapNotNull { entry -> byId[entry.categoryId]?.let { byId[it.parentId ?: it.id] } }
      .distinct().take(8).toList()
    (recent + roots).distinctBy(ExpenseCategory::id)
  }
  val original = state.entries.firstOrNull { it.backupId == draft.parentBackupId }
    ?: draft.original?.takeIf { it.kind == ExpenseKind.Spending }
  val remaining = original?.let { purchase ->
    purchase.amountCents - state.entries.asSequence()
      .filter { it.parentBackupId == purchase.backupId && it.backupId != draft.original?.backupId }
      .sumOf(ExpenseEntry::amountCents)
  }
  val close = {
    ledger.clearFeedback()
    onClose()
  }
  val keep = { next: ExpenseDraft ->
    ledger.keepRecordDraft(next)
    onChange(next)
  }
  val isStaged = draft.recordId != null && draft.recordId == state.recordDraft?.recordId
  key(draft.original?.backupId, draft.parentBackupId, draft.recordId) {
    val title = when {
      draft.original != null -> "编辑${draft.kind.label}"
      draft.kind.isReturn -> "登记退款或报销"
      else -> "记一笔"
    }
    ExpenseEditor(
      title = title,
      draft = draft.copy(tagText = draft.tagText
          ?: state.settings.tracking?.tags?.get(draft.original?.backupId)?.joinToString("，").orEmpty()),
      today = today,
      categories = categories,
      orderedRoots = orderedRoots,
      templates = state.settings.templates,
      accounts = state.settings.accounts,
      linkedPurchase = original,
      returnRemaining = remaining,
      busy = state.busy,
      error = state.error,
      onClearError = ledger::clearFeedback,
      onChange = keep,
      onClose = close,
      isStaged = isStaged,
      onDiscardDraft = { discardingDraft = true },
      onSave = { entry, tags, keepRecording ->
          ledger.saveRecord(entry, tags, draft.recordId) {
            if (keepRecording) {
              val nextDraft = ExpenseDraft(
                date = entry.date.toString(),
                kind = entry.kind,
                accountId = entry.accountId,
                recordId = newExpenseId(),
              )
              onChange(nextDraft)
              onSaved(entry)
            } else {
              close()
              onSaved(entry)
            }
          }
      },
      onDelete = { pendingDelete = draft.original },
      onRepeat = { entry ->
        ledger.clearFeedback()
        val next = ExpenseDraft(
          amount = formatExpenseAmount(entry.amountCents),
          date = today.toString(),
          categoryId = entry.categoryId.takeIf { id -> categories.selectableExpenseCategories().any { it.id == id } },
          note = entry.note,
          legacyPaymentMethod = entry.paymentMethod,
          accountId = entry.accountId?.takeIf { id -> state.settings.accounts.any { it.id == id && !it.archived } },
          recordId = newExpenseId(),
        )
        if (state.recordDraft == null) keep(next) else replacingDraft = next
      },
      onTrackReceivable = onTrackReceivable?.let { track ->
          { entry -> close(); track(entry) }
      },
      onRegisterReturn = { purchase, kind ->
          ledger.clearFeedback()
          onChange(ExpenseDraft(
            categoryId = purchase.categoryId, legacyPaymentMethod = purchase.paymentMethod,
            kind = kind, parentBackupId = purchase.backupId, accountId = purchase.accountId,
            amount = remaining?.takeIf { it > 0 }?.let(::formatExpenseAmount).orEmpty(),
          ))
      },
    )
  }
  pendingDelete?.let { entry ->
    val description = entry.note.ifBlank { entry.kind.label }
    AppConfirmDialog(
      title = "删除这笔${entry.kind.label}？",
      detail = "${entry.date} · $description · ¥${formatExpenseAmount(entry.amountCents)}",
      confirmLabel = "删除",
      icon = Icons.Outlined.DeleteOutline,
      danger = true,
      onDismiss = { pendingDelete = null },
      onConfirm = {
        pendingDelete = null
        close()
        ledger.delete(entry.backupId)
      },
    )
  }
  replacingDraft?.let { next ->
    AppConfirmDialog(
      title = "替换未完成的草稿？",
      detail = "将用这笔支出生成新的草稿。",
      confirmLabel = "替换草稿",
      icon = Icons.Outlined.ContentCopy,
      onDismiss = { replacingDraft = null },
      onConfirm = { replacingDraft = null; keep(next) },
    )
  }
  if (discardingDraft) {
    AppConfirmDialog(
      title = "丢弃草稿？",
      detail = "本次填写的内容将被清除。",
      confirmLabel = "丢弃草稿", icon = Icons.Outlined.DeleteOutline, danger = true,
      onDismiss = { discardingDraft = false },
      onConfirm = {
        discardingDraft = false
        ledger.clearRecordDraft(draft.recordId)
        close()
      },
    )
  }
}

@Composable
internal fun ExpenseHomeQuickNav(
  enabled: Boolean,
  onOpenCalendar: () -> Unit,
  onOpenMonthDetails: () -> Unit,
  onOpenAccounts: () -> Unit,
  onOpenSearch: () -> Unit,
) {
  AppPanel {
    Row(
      Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      ExpenseQuickNavItem(
        label = "记账日历",
        icon = Icons.Outlined.CalendarMonth,
        tint = ColorTokens.Blue.foreground,
        container = ColorTokens.Blue.container,
        enabled = enabled,
        modifier = Modifier.weight(1f),
        onClick = onOpenCalendar,
      )
      ExpenseQuickNavItem(
        label = "月度明细",
        icon = Icons.AutoMirrored.Outlined.ReceiptLong,
        tint = ColorTokens.Indigo.foreground,
        container = ColorTokens.Indigo.container,
        enabled = enabled,
        modifier = Modifier.weight(1f),
        onClick = onOpenMonthDetails,
      )
      ExpenseQuickNavItem(
        label = "资金账户",
        icon = Icons.Outlined.AccountBalanceWallet,
        tint = ColorTokens.Green.foreground,
        container = ColorTokens.Green.container,
        enabled = enabled,
        modifier = Modifier.weight(1f),
        onClick = onOpenAccounts,
      )
      ExpenseQuickNavItem(
        label = "查账",
        icon = Icons.Outlined.Search,
        tint = ColorTokens.Amber.foreground,
        container = ColorTokens.Amber.container,
        enabled = enabled,
        modifier = Modifier.weight(1f),
        onClick = onOpenSearch,
      )
    }
  }
}

@Composable
internal fun ExpenseQuickNavItem(
  label: String,
  icon: ImageVector,
  tint: Color,
  container: Color,
  enabled: Boolean,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  Column(
    modifier
      .heightIn(min = 56.dp)
      .clip(RoundedCornerShape(12.dp))
      .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
      .padding(vertical = 6.dp, horizontal = 4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(
      Modifier.size(36.dp).clip(CircleShape).background(container),
      contentAlignment = Alignment.Center,
    ) {
      Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
    Text(
      label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurface,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
internal fun ExpenseDayHeading(date: LocalDate, today: LocalDate, cents: Long) {
  val label = if (date == today) "今天 · ${expenseDayLabel(date)}" else expenseDayLabel(date)
  Row(
    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
    Text(
      "净支出 ¥${formatExpenseAmount(cents)}",
      style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
internal fun ExpenseSwipeableLedgerEntry(
  entry: ExpenseEntry,
  categories: List<ExpenseCategory>,
  accountNames: Map<String, String>,
  enabled: Boolean,
  onClick: () -> Unit,
  onRepeat: (ExpenseEntry) -> Unit,
  onDelete: (ExpenseEntry) -> Unit,
) {
  val repeatAction = if (enabled && entry.kind == ExpenseKind.Spending) {
    AppSwipeAction(
      icon = Icons.Outlined.ContentCopy,
      label = "再记一笔",
      releaseLabel = "松手再记",
      containerColor = ColorTokens.Blue.container,
      contentColor = ColorTokens.Blue.foreground,
      onTrigger = { onRepeat(entry) },
    )
  } else null
  val deleteAction = if (enabled && entry.backupId.isNotBlank()) {
    AppSwipeAction(
      icon = Icons.Outlined.DeleteOutline,
      label = "删除",
      releaseLabel = "松手删除",
      containerColor = ColorTokens.Red.container,
      contentColor = ColorTokens.Red.foreground,
      danger = true,
      onTrigger = { onDelete(entry) },
    )
  } else null
  AppSwipeActions(
    itemKey = entry.backupId.ifBlank { "${entry.date}-${entry.amountCents}-${entry.note}" },
    startAction = repeatAction,
    endAction = deleteAction,
  ) {
    ExpenseLedgerEntry(entry, categories, accountNames, enabled = enabled, onClick = onClick)
  }
}

@Composable
internal fun ExpenseLedgerEntry(
  entry: ExpenseEntry, categories: List<ExpenseCategory>, accountNames: Map<String, String>,
  enabled: Boolean, onClick: () -> Unit,
) {
  val category = categories.expenseCategoryLabel(entry.categoryId)
  val parentId = categories.firstOrNull { it.id == entry.categoryId }?.parentId
  val name = entry.note.ifBlank { if (entry.kind == ExpenseKind.Income) entry.kind.label else category }
  val account = entry.accountId?.let(accountNames::get)
    ?: entry.paymentMethod.takeIf(String::isNotBlank)
    ?: "未关联账户".takeIf { accountNames.isNotEmpty() }
  val isSpending = entry.kind == ExpenseKind.Spending
  val amountColor = when {
    isSpending -> MaterialTheme.colorScheme.onSurface
    entry.kind == ExpenseKind.Income -> ColorTokens.Green.foreground
    else -> ColorTokens.Teal.foreground
  }
  AppActionRow(
    title = if (isSpending || name == entry.kind.label) name else "${entry.kind.label} · $name",
    subtitle = listOf(category.takeIf { name != category && entry.kind != ExpenseKind.Income }, account)
      .filterNotNull().joinToString(" · ").ifBlank { null },
    enabled = enabled,
    onClick = onClick,
    leadingContent = { ExpenseCategoryIcon(entry.categoryId, category, parentId) },
    trailingContent = {
      val sign = if (isSpending) "−" else "+"
      Text(
        "$sign¥${formatExpenseAmount(entry.amountCents)}",
        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
        color = amountColor,
      )
    },
  )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ExpenseEditor(
  title: String,
  draft: ExpenseDraft,
  today: LocalDate,
  categories: List<ExpenseCategory>,
  orderedRoots: List<ExpenseCategory>,
  templates: List<ExpensePreset>,
  accounts: List<ExpenseAccount>,
  linkedPurchase: ExpenseEntry?,
  returnRemaining: Long?,
  busy: Boolean,
  error: String?,
  onClearError: () -> Unit,
  onChange: (ExpenseDraft) -> Unit,
  onClose: () -> Unit,
  isStaged: Boolean,
  onDiscardDraft: () -> Unit,
  onSave: (ExpenseEntry, Set<String>, Boolean) -> Unit,
  onDelete: () -> Unit,
  onRepeat: (ExpenseEntry) -> Unit,
  onRegisterReturn: (ExpenseEntry, ExpenseKind) -> Unit,
  onTrackReceivable: ((ExpenseEntry) -> Unit)?,
) {
  var submitted by remember { mutableStateOf(false) }
  var replaceAmountOnDigit by remember { mutableStateOf(draft.amount.isNotBlank()) }
  var showCalculationError by remember { mutableStateOf(false) }
  var showOptions by remember { mutableStateOf(false) }
  var keypadExpanded by remember { mutableStateOf(false) }
  val showTemplates = draft.original == null && draft.kind == ExpenseKind.Spending && templates.isNotEmpty()
  val isNewNormalRecord = draft.original == null && !draft.kind.isReturn
  val transfers = draft.kind == ExpenseKind.Transfer
  val requiresAccount = draft.kind == ExpenseKind.Income || draft.kind.accountOnly
  val startingAccount = accounts.firstOrNull { it.id == draft.accountId }
  val targetAccount = accounts.firstOrNull { it.id == draft.targetAccountId }
  val activeAccounts = accounts.filterNot(ExpenseAccount::archived)
  val activeCategories = remember(categories) { categories.selectableExpenseCategories() }
  val recordKinds = if (draft.kind.isReturn) {
    listOf(ExpenseKind.Refund, ExpenseKind.Reimbursement)
  } else buildList {
    add(ExpenseKind.Spending)
    if (activeAccounts.isNotEmpty() || draft.kind == ExpenseKind.Income) add(ExpenseKind.Income)
    if (activeAccounts.size >= 2 || transfers) add(ExpenseKind.Transfer)
  }
  val calculation = remember(draft.amount) { calculateExpenseAmount(draft.amount) }
  val calculationError = (calculation as? ExpenseAmountCalculation.Error)?.message
  val amountCents = (calculation as? ExpenseAmountCalculation.Value)?.cents?.takeIf { it > 0 }
  fun updateAmount(amount: String, replaceOnDigit: Boolean = false) {
    replaceAmountOnDigit = replaceOnDigit
    showCalculationError = false
    onChange(draft.copy(amount = amount))
  }
  val tags = remember(draft.tagText) { parseExpenseTags(draft.tagText.orEmpty()) }
  val date = remember(draft.date, today) {
    parseExpenseDate(draft.date)?.takeIf { !it.isAfter(today) }
  }

  val requiredAccountsPresent = (!requiresAccount || startingAccount != null) &&
    (!transfers || (targetAccount != null && startingAccount?.id != targetAccount.id))
  val beforeOpening = date != null && (listOfNotNull(startingAccount, targetAccount)
    .any { date < it.openingDate })
  val accountDateValid = !draft.kind.accountOnly || !beforeOpening
  val categoryId = if (draft.kind == ExpenseKind.Spending || draft.kind.isReturn) {
    draft.categoryId?.takeIf { id -> categories.any { it.id == id } }
  } else OTHER_EXPENSE_CATEGORY
  val validationError = when {
    amountCents == null -> calculationError?.takeIf { draft.amount.isNotBlank() }
      ?: "请输入大于 0 的金额，最多两位小数。"
    categoryId == null -> "请选择分类。"
    !requiredAccountsPresent -> if (transfers) "请选择两个不同的账户。" else "请选择资金账户。"
    date == null -> "请输入今天或更早的日期，格式为 YYYY-MM-DD。"
    !accountDateValid -> "日期不能早于所选账户的期初日期。"
    !validExpenseTags(tags) -> "每笔最多 10 个标签，每个不超过 20 字。"
    else -> null
  }

  fun submitRecord(keepRecording: Boolean) {
    submitted = true
    if (calculation is ExpenseAmountCalculation.Value) {
      updateAmount(formatExpenseAmount(calculation.cents), replaceOnDigit = true)
    }
    if (validationError == null && amountCents != null && date != null && categoryId != null) {
      onSave(
        ExpenseEntry(
          date,
          amountCents,
          categoryId,
          draft.note.trim(),
          draft.original?.backupId.orEmpty(),
          if (draft.kind == ExpenseKind.Spending || draft.kind.isReturn) draft.legacyPaymentMethod else "",
          draft.kind,
          draft.parentBackupId,
          draft.sourceKey,
          draft.accountId,
          draft.targetAccountId,
        ),
        tags,
        keepRecording,
      )
    }
  }

  AppDialog(
    onDismissRequest = { if (!busy) onClose() },
    title = title,
    size = AppDialogSize.Compact,
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
    footer = {
      val enabled = !busy
      Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (error != null) {
          AppFeedbackBanner(message = error, type = AppFeedbackType.Error, onDismiss = onClearError)
        }
        if (submitted && validationError != null) ExpenseInputError(validationError)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          AppSecondaryButton(
            if (isStaged) "暂存" else "取消",
            onClose,
            Modifier.weight(1f),
            enabled = enabled,
          )
          if (isNewNormalRecord) {
            AppSecondaryButton(
              text = "存并再记",
              onClick = { submitRecord(keepRecording = true) },
              modifier = Modifier.weight(1f),
              enabled = enabled,
            )
          }
          AppButton(
            text = if (isNewNormalRecord) "保存" else "保存账目",
            onClick = { submitRecord(keepRecording = false) },
            modifier = Modifier.weight(if (isNewNormalRecord) 1.2f else 2f),
            loading = busy,
          )
        }
      }
    },
  ) {
    val enabled = !busy
    val focusManager = LocalFocusManager.current
    val collapseKeypadOnTextFocus = Modifier.onFocusChanged { if (it.isFocused) keypadExpanded = false }
    BackHandler(enabled = keypadExpanded && enabled) {
      keypadExpanded = false
      focusManager.clearFocus()
    }
    Column(
      Modifier.fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (draft.kind in recordKinds && recordKinds.size > 1) {
        AppSegmentedControl(recordKinds, draft.kind, { kind ->
          onChange(draft.copy(kind = kind, targetAccountId = null))
        }, ExpenseKind::label, enabled = enabled && draft.original == null)
      }
      if (showTemplates) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("快捷模板", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(templates, key = ExpensePreset::id) { preset ->
              AppFilterChip(
                label = "${preset.name} ¥${formatExpenseAmount(preset.amountCents)}",
                selected = false,
                enabled = enabled,
                onClick = {
                  replaceAmountOnDigit = true
                  showCalculationError = false
                  onChange(
                    draft.copy(
                      amount = formatExpenseAmount(preset.amountCents),
                      note = preset.note,
                      categoryId = preset.categoryId.takeIf { id -> activeCategories.any { it.id == id } } ?: draft.categoryId,
                      legacyPaymentMethod = preset.paymentMethod,
                      accountId = preset.accountId?.takeIf { accountId -> activeAccounts.any { it.id == accountId } }
                        ?: draft.accountId,
                    ),
                  )
                },
              )
            }
          }
        }
      }
      if (draft.kind.isReturn && linkedPurchase != null) {
        Text("原支出 ${linkedPurchase.date} · ¥${formatExpenseAmount(linkedPurchase.amountCents)}",
          style = MaterialTheme.typography.bodyMedium)
        returnRemaining?.let {
          Text("最多可登记 ¥${formatExpenseAmount(it)}", style = MaterialTheme.typography.bodySmall)
        }
      }
      val amountLabel = when (draft.kind) {
        ExpenseKind.BalanceIncrease -> "增加金额"
        ExpenseKind.BalanceDecrease -> "减少金额"
        else -> "金额"
      }
      val amountStyle = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum")
      AppInsetPanel {
        Column(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
          Text(
            text = amountLabel,
            modifier = Modifier.padding(start = 16.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          // 保留金额字段的编辑和粘贴，用内嵌算式键盘接管软键盘输入。
          InterceptPlatformTextInput(interceptor = { _, _ -> awaitCancellation() }) {
            AppTextField(
              value = draft.amount,
              onValueChange = { updateAmount(it) },
              placeholder = "0.00",
              leadingIcon = Icons.Outlined.CurrencyYen,
              trailingIcon = {
                AppSecondaryButton(
                  text = if (keypadExpanded) "收起" else "输入",
                  onClick = {
                    val expand = !keypadExpanded
                    focusManager.clearFocus()
                    keypadExpanded = expand
                  },
                  modifier = Modifier.padding(end = 12.dp),
                  icon = Icons.Outlined.Keyboard,
                  enabled = enabled,
                  height = 36.dp,
                  compact = true,
                )
              },
              clearable = false,
              errorMessage = calculationError.takeIf { showCalculationError },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, showKeyboardOnFocus = false),
              enabled = enabled,
              textStyle = amountStyle,
              containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
              inputModifier = Modifier
                .onFocusChanged { if (it.isFocused) keypadExpanded = true }
                .semantics { contentDescription = "$amountLabel（元）" },
              placeholderTextStyle = amountStyle,
            )
          }
        }
      }
      if (keypadExpanded) {
        ExpenseAmountKeypad(draft.amount, enabled) { key ->
          if (key == "=") {
            if (calculation is ExpenseAmountCalculation.Value) {
              updateAmount(formatExpenseAmount(calculation.cents), replaceOnDigit = true)
            } else {
              showCalculationError = true
            }
          } else {
            val startingFresh = replaceAmountOnDigit && (key == "." || key.singleOrNull()?.isDigit() == true)
            val next = expenseAmountAfterKey(if (startingFresh) "" else draft.amount, key)
            if (next != draft.amount) updateAmount(next)
          }
        }
      }
      if (draft.kind == ExpenseKind.Spending) {
        ExpenseRecordCategories(categories, orderedRoots, draft.categoryId, enabled) {
          onChange(draft.copy(categoryId = it))
        }
      }
      val showAccounts = activeAccounts.isNotEmpty() || startingAccount != null || targetAccount != null
      val dateField: @Composable (Modifier) -> Unit = { modifier ->
        AppDateField(
          label = "日期",
          value = draft.date,
          valueLabel = if (date == today) "今天" else draft.date,
          pickerTitle = "选择日期",
          onValueChange = { onChange(draft.copy(date = it)) },
          modifier = modifier,
          enabled = enabled,
          today = today,
          daysCount = 1,
          pastDaysCount = ChronoUnit.DAYS.between(date ?: today, today).coerceIn(90L, 3650L).toInt(),
          compact = true,
        )
      }
      if (showAccounts || !transfers) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (showAccounts) {
            val label = when {
              transfers -> "转出账户"
              draft.kind == ExpenseKind.Spending -> "付款账户"
              draft.kind.accountOnly -> "资金账户"
              else -> "到账账户"
            }
            ExpenseAccountChoice(
              label, accounts, draft.accountId, enabled, optional = !requiresAccount,
              excludeId = draft.targetAccountId, modifier = Modifier.weight(1f), compact = true,
            ) { onChange(draft.copy(accountId = it)) }
            if (transfers) {
              ExpenseAccountChoice(
                "转入账户", accounts, draft.targetAccountId, enabled, optional = false,
                excludeId = draft.accountId, modifier = Modifier.weight(1f), compact = true,
              ) { onChange(draft.copy(targetAccountId = it)) }
            }
          }
          if (!transfers) dateField(Modifier.weight(1f))
        }
      }
      if (transfers) dateField(Modifier.fillMaxWidth())
      if (beforeOpening && !draft.kind.accountOnly) {
        Text("这笔早于期初日期，只计入历史流水。", style = MaterialTheme.typography.bodySmall)
      }
      AppTextField(
        value = draft.note,
        onValueChange = { onChange(draft.copy(note = it.take(EXPENSE_NOTE_MAX_LENGTH))) },
        label = "备注（选填）",
        placeholder = "写点什么方便以后回看…",
        enabled = enabled,
        inputModifier = collapseKeypadOnTextFocus,
      )
      AppSecondaryButton(
        text = if (showOptions) "收起选项" else "更多选项",
        onClick = { showOptions = !showOptions },
        icon = if (showOptions) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
        enabled = enabled,
        height = 36.dp,
        compact = true,
      )
      if (showOptions) {
        AppTextField(draft.tagText.orEmpty(), { onChange(draft.copy(tagText = it.take(240))) },
          label = "项目标签（选填）", placeholder = "例如：旅行，待报销", enabled = enabled,
          inputModifier = collapseKeypadOnTextFocus)
        AppTextField(draft.date, { onChange(draft.copy(date = it.take(10))) },
          label = "手动输入日期", placeholder = "YYYY-MM-DD", enabled = enabled,
          inputModifier = collapseKeypadOnTextFocus)
        if (isStaged) AppSecondaryButton("丢弃草稿", onDiscardDraft, enabled = enabled, height = 36.dp, compact = true)
      }
      draft.original?.let { record ->
        if (record.kind == ExpenseKind.Spending) {
          AppSecondaryButton("再记一笔", onClick = { onRepeat(record) },
            enabled = enabled, modifier = Modifier.fillMaxWidth(), height = 40.dp)
        }
        if (record.kind == ExpenseKind.Spending && onTrackReceivable != null) {
          AppSecondaryButton("管理待收款", onClick = { onTrackReceivable(record) },
            enabled = enabled, modifier = Modifier.fillMaxWidth(), height = 40.dp)
        }
        Row(
          Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (record.kind == ExpenseKind.Spending && (returnRemaining ?: 0) > 0) {
            AppSecondaryButton(
              "登记退款或报销", onClick = { onRegisterReturn(record, ExpenseKind.Refund) },
              enabled = enabled, modifier = Modifier.weight(1f), height = 40.dp,
            )
          }
          AppHeaderIconButton(
            Icons.Outlined.DeleteOutline, "删除这笔${record.kind.label}",
            onClick = onDelete, enabled = enabled, iconTint = MaterialTheme.colorScheme.error,
          )
        }
      }
    }
  }
}

@Composable
internal fun ExpenseRecordCategories(
  categories: List<ExpenseCategory>,
  orderedRoots: List<ExpenseCategory>,
  selectedId: String?,
  enabled: Boolean,
  onSelect: (String) -> Unit,
) {
  val available = remember(categories, selectedId) { categories.selectableExpenseCategories(selectedId) }
  val selected = available.firstOrNull { it.id == selectedId }
  val rootId = selected?.parentId ?: selected?.id
  val selectedRoot = available.firstOrNull { it.id == rootId }
  val roots = if (selectedRoot != null && selectedRoot !in orderedRoots) {
    orderedRoots + selectedRoot
  } else {
    orderedRoots
  }
  val children = if (rootId == null) emptyList() else available.filter { it.parentId == rootId }
  BoxWithConstraints(Modifier.fillMaxWidth()) {
    val spacing = 4.dp
    val columns = adaptiveGridColumnCount(maxWidth, LocalDensity.current.fontScale, 60.dp, 4, spacing)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("分类", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      roots.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing)) {
          row.forEach { category ->
            key(category.id) {
              Box(Modifier.weight(1f)) {
                val isSelected = category.id == rootId
                ExpenseSubcategoryTile(
                  title = category.label,
                  detail = "已停用".takeIf { category.archived },
                  selected = isSelected,
                  enabled = enabled,
                  onClick = { onSelect(category.id) },
                ) {
                  ExpenseCategoryIcon(category.id, category.label, circular = true, selected = isSelected)
                }
              }
            }
          }
          repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
        if (children.isNotEmpty() && row.any { it.id == rootId }) {
          AppInsetPanel {
            ExpenseSubcategoryGrid(
              children, ExpenseCategory::id,
              modifier = Modifier.padding(top = 8.dp).selectableGroup(),
            ) { child ->
              val isSelected = child.id == selectedId
              ExpenseSubcategoryTile(
                title = child.label,
                detail = "已停用".takeIf { child.archived || selectedRoot?.archived == true },
                selected = isSelected,
                enabled = enabled,
                onClick = { onSelect(child.id) },
              ) {
                ExpenseCategoryIcon(child.id, child.label, child.parentId, circular = true, selected = isSelected)
              }
            }
          }
        }
      }
    }
  }
}

private const val EXPENSE_OPERATORS = "+-−×÷*/"

internal fun expenseAmountAfterKey(amount: String, key: String): String {
  val expression = amount.trim()
  when (key) {
    "清空" -> return ""
    "⌫" -> return expression.dropLast(1)
  }
  val symbol = key.singleOrNull()
  val next = if (symbol != null && symbol in EXPENSE_OPERATORS) {
    val prefix = expression.trimEnd { it in EXPENSE_OPERATORS || it.isWhitespace() }
    if (prefix.isEmpty() && key != "−") return amount
    prefix + key
  } else {
    val operandStart = expression.indexOfLast { it in EXPENSE_OPERATORS } + 1
    val operand = expression.substring(operandStart).trim()
    val digits = when {
      key == "." && operand.isEmpty() -> "0."
      operand == "0" && key != "." -> key
      else -> operand + key
    }
    if (parseSignedExpenseCents(digits) == null) return amount
    expression.take(operandStart) + digits
  }
  return next.takeIf { it.length <= EXPENSE_AMOUNT_EXPRESSION_MAX_LENGTH } ?: amount
}

internal val expenseKeypadRows = listOf(
  listOf("7", "8", "9", "÷"),
  listOf("4", "5", "6", "×"),
  listOf("1", "2", "3", "−"),
  listOf(".", "0", "⌫", "+"),
  listOf("清空", "="),
)

internal val expenseKeyDescriptions = mapOf("÷" to "除", "×" to "乘", "−" to "减", "+" to "加", "⌫" to "退格", "=" to "等于")

@Composable
internal fun ExpenseAmountKeypad(amount: String, enabled: Boolean, onKeyPress: (String) -> Unit) {
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    expenseKeypadRows.forEach { row ->
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        row.forEach { key ->
          val description = expenseKeyDescriptions[key]
          val needsAmount = key == "⌫" || key == "清空" || key == "="
          AppSecondaryButton(
            text = key,
            onClick = { onKeyPress(key) },
            modifier = Modifier.weight(if (key == "=") 2f else 1f)
              .then(if (description == null) Modifier else Modifier.semantics { contentDescription = description }),
            enabled = enabled && (!needsAmount || amount.isNotEmpty()),
            compact = true,
          )
        }
      }
    }
  }
}
