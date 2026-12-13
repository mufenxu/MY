package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.data.EXPENSE_NAME_MAX_LENGTH
import cn.pxyb.mycontrol.data.EXPENSE_NOTE_MAX_LENGTH
import cn.pxyb.mycontrol.data.ExpenseDraft
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseAccountType
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.accountDelta
import cn.pxyb.mycontrol.data.balanceOf
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.newExpenseId
import cn.pxyb.mycontrol.data.parseExpenseDate
import cn.pxyb.mycontrol.data.parseSignedExpenseCents
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogSize
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.input.AppSwitch
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

@Composable
internal fun ExpenseAccountsScreen(
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  contentPadding: PaddingValues,
  onBack: () -> Unit,
  onOpenDetails: (String?) -> Unit,
) {
  var creating by remember { mutableStateOf(false) }
  val today = LocalDate.now()
  val accounts = state.settings.accounts
  val sortedAccounts = remember(accounts) { accounts.sortedBy(ExpenseAccount::archived) }
  val balances = remember(state.snapshot, today) {
    accounts.associate { it.id to state.snapshot.balanceOf(it, today) }
  }
  val unlinked = remember(state.entries) { state.entries.count { it.accountId == null } }
  val create = {
    ledger.clearFeedback()
    creating = true
  }

  AppSubPage(
    title = "资金账户",
    contentPadding = contentPadding,
    onBack = onBack,
    refreshing = state.refreshing,
    onRefresh = ledger::load,
    actions = {
      if (state.loaded && accounts.isNotEmpty()) {
        AppHeaderIconButton(Icons.Outlined.Add, "新建账户", onClick = create, enabled = !state.busy)
      }
    },
  ) {
    if (!creating && (!state.loaded || state.error != null)) {
      item { ExpenseAccountLoadStatus(state, ledger) }
    }
    if (state.loaded && accounts.isEmpty()) {
      item {
        AppEmptyState(title = "还没有资金账户", icon = Icons.Outlined.AccountBalanceWallet,
          actionText = "新建账户", onAction = create.takeUnless { state.busy })
      }
    }
    if (accounts.isNotEmpty()) {
      item(key = "net-assets") {
        val netAssets = balances.values.sum()
        val totalAssets = balances.values.filter { it > 0L }.sum()
        val totalLiabilities = balances.values.filter { it < 0L }.sumOf { -it }
        val colors = MaterialTheme.colorScheme
        AppPanel {
          Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text("账面净资产", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
              Text(
                text = buildAnnotatedString {
                  withStyle(SpanStyle(color = colors.onSurfaceVariant, fontSize = MaterialTheme.typography.titleMedium.fontSize)) {
                    if (netAssets < 0L) append("−")
                    append("¥")
                  }
                  append('\u202F')
                  append(formatExpenseAmount(abs(netAssets)))
                },
                style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurface,
              )
            }
            ExpenseTearDivider()
            AppInsetPanel {
              Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text("总资产", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                  Text(
                    "¥${formatExpenseAmount(totalAssets)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    color = ColorTokens.Green.foreground,
                  )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text("总负债", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                  Text(
                    "¥${formatExpenseAmount(totalLiabilities)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (totalLiabilities > 0L) ColorTokens.Red.foreground else colors.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
    }
    items(sortedAccounts, key = ExpenseAccount::id, contentType = { "expense-account" }) { account ->
      val accountBalance = balances.getValue(account.id)
      AppPanel {
        AppActionRow(
          title = account.name,
          subtitle = account.type.label + if (account.archived) " · 已归档" else "",
          onClick = { onOpenDetails(account.id) },
          enabled = !state.busy,
          leadingContent = { ExpenseAccountTypeIcon(account.type) },
          trailingContent = {
            Text(
              accountBalanceLabel(account, accountBalance),
              style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
              color = when {
                accountBalance < 0L -> ColorTokens.Red.foreground
                accountBalance > 0L -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              },
            )
          },
        )
      }
    }
    if (state.loaded && unlinked > 0) {
      item(key = "unlinked") {
        AppPanel {
          AppActionRow(title = "未关联账户的账目", subtitle = "$unlinked 笔", enabled = !state.busy,
            onClick = { onOpenDetails(null) })
        }
      }
    }
  }

  if (creating) {
    ExpenseAccountForm(null, state, ledger) { creating = false }
  }
}

@Composable
internal fun ExpenseAccountDetailsScreen(
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  contentPadding: PaddingValues,
  onBack: () -> Unit,
  onTrackReceivable: (ExpenseEntry) -> Unit,
  onOpenCredit: (String) -> Unit,
) {
  val id = state.selectedAccountId
  if (id == null) {
    UnlinkedExpensesScreen(state, ledger, contentPadding, onBack)
    return
  }
  val account = state.settings.accounts.firstOrNull { it.id == id }
  val today = LocalDate.now()
  var editing by remember(id) { mutableStateOf(false) }
  var adjusting by remember(id) { mutableStateOf(false) }
  var draft by remember(id) { mutableStateOf<ExpenseDraft?>(null) }
  val accounts = state.settings.accounts
  val names = remember(accounts) { accounts.associate { it.id to it.name } }
  val entries = remember(state.entries, id) {
    state.entries.filter { it.accountId == id || it.targetAccountId == id }
  }

  AppSubPage(
    title = account?.name ?: "账户流水",
    contentPadding = contentPadding,
    onBack = onBack,
    refreshing = state.refreshing,
    onRefresh = ledger::load,
    actions = {
      if (account != null) {
        AppHeaderIconButton(Icons.Outlined.Edit, "编辑账户", enabled = !state.busy, onClick = {
          ledger.clearFeedback()
          editing = true
        })
      }
    },
  ) {
    if (!editing && !adjusting && draft == null && (!state.loaded || state.error != null)) {
      item { ExpenseAccountLoadStatus(state, ledger) }
    }
    if (state.loaded && account == null) {
      item { AppEmptyState(title = "此账户已不可用") }
    }
    if (account != null) {
      item(key = "balance") {
        val balance = remember(state.snapshot, account, today) { state.snapshot.balanceOf(account, today) }
        AppPanel {
          Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(account.type.label + if (account.archived) " · 已归档" else "",
              style = MaterialTheme.typography.labelLarge)
            Text(accountBalanceLabel(account, balance), style = MaterialTheme.typography.headlineMedium)
            Text("期初 ${account.openingDate} · ¥${formatExpenseAmount(account.openingBalanceCents)}",
              style = MaterialTheme.typography.bodyMedium)
            if (!account.archived) {
              Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (accounts.any { !it.archived && it.id != account.id }) {
                  AppSecondaryButton("转账", enabled = !state.busy, modifier = Modifier.weight(1f), height = 40.dp, onClick = {
                    ledger.clearFeedback()
                    draft = ExpenseDraft(kind = ExpenseKind.Transfer, accountId = account.id)
                  })
                }
                AppSecondaryButton("余额调整", enabled = !state.busy, modifier = Modifier.weight(1f), height = 40.dp, onClick = {
                  ledger.clearFeedback()
                  adjusting = true
                })
              }
            }
          }
        }
      }
      if (account.type == ExpenseAccountType.CreditCard) {
        item(key = "credit-bills") {
          AppPanel {
            AppActionRow("信用卡账单", enabled = !state.busy, onClick = { onOpenCredit(account.id) })
          }
        }
      }
      if (entries.isEmpty()) item(key = "empty") { AppEmptyState(title = "此账户还没有流水") }
      items(entries, key = ExpenseEntry::backupId) { entry ->
        val counterpart = if (entry.accountId == id) entry.targetAccountId else entry.accountId
        val direction = if (entry.accountId == id) "转出至" else "转入自"
        val details = buildList {
          add(entry.date.toString())
          if (entry.date < account.openingDate) add("期初前")
          if (entry.kind == ExpenseKind.Transfer) add("$direction ${names[counterpart].orEmpty()}")
          if (entry.note.isNotBlank()) add(entry.note)
        }
        val delta = entry.accountDelta(id)
        AppPanel {
          AppActionRow(
            title = entry.kind.label,
            subtitle = details.joinToString(" · "),
            enabled = !state.busy,
            onClick = {
              ledger.clearFeedback()
              draft = ExpenseDraft(original = entry)
            },
            trailingContent = {
              val sign = if (delta < 0) "−" else "+"
              Text(
                "$sign¥${formatExpenseAmount(abs(delta))}",
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                color = if (delta < 0) MaterialTheme.colorScheme.onSurface else ColorTokens.Green.foreground,
              )
            },
          )
        }
      }
    }
  }

  if (account != null && editing) ExpenseAccountForm(account, state, ledger) { editing = false }
  if (account != null && adjusting) ExpenseAccountAdjustment(account, state, ledger) { adjusting = false }
  draft?.let {
    val categories = remember(state.settings.categories) { state.settings.allCategories() }
    ExpenseRecordDialog(it, state, categories, ledger,
      onChange = { next -> draft = next }, onClose = { draft = null }, onTrackReceivable = onTrackReceivable)
  }
}

@Composable
private fun UnlinkedExpensesScreen(
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  padding: PaddingValues,
  onBack: () -> Unit,
) {
  var month by remember(state.unlinkedMonth) { mutableStateOf(state.unlinkedMonth) }
  var payment by remember { mutableStateOf<String?>(null) }
  var selected by remember { mutableStateOf(emptySet<String>()) }
  var accountId by remember { mutableStateOf<String?>(null) }
  val accounts = state.settings.accounts.filterNot(ExpenseAccount::archived)
  val unlinked = remember(state.entries) { state.entries.filter { it.accountId == null } }
  val months = remember(unlinked) { unlinked.map { YearMonth.from(it.date) }.distinct().sortedDescending() }
  val payments = remember(unlinked) { unlinked.map(ExpenseEntry::paymentMethod).distinct().sorted() }
  val filtered = remember(unlinked, month, payment) {
    unlinked.filter { (month == null || YearMonth.from(it.date) == month) && (payment == null || it.paymentMethod == payment) }
  }
  val filteredIds = remember(filtered) { filtered.mapTo(HashSet(), ExpenseEntry::backupId) }
  val chosen = remember(filteredIds, selected) { selected.intersect(filteredIds) }
  val target = accounts.firstOrNull { it.id == accountId }
  val categories = remember(state.settings.categories) { state.settings.allCategories() }

  AppSubPage(
    title = "关联旧账目",
    contentPadding = padding,
    onBack = onBack,
    refreshing = state.refreshing,
    onRefresh = ledger::load,
  ) {
    if (!state.loaded || state.error != null) item { ExpenseAccountLoadStatus(state, ledger) }
    if (state.loaded && unlinked.isEmpty()) {
      item { AppEmptyState(title = "没有未关联的账目") }
    } else if (state.loaded) {
      item(key = "filters") {
        AppPanel {
          Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExpenseChoice("月份", month, listOf(null to "全部月份") + months.map { it to it.toString() }, !state.busy) {
              month = it
            }
            ExpenseChoice("原支付方式", payment,
              listOf(null to "全部") + payments.map { it to it.ifBlank { "未填写" } }, !state.busy) {
              payment = it
            }
            if (accounts.isEmpty()) {
              Text("创建资金账户后即可关联旧账目。", style = MaterialTheme.typography.bodyMedium)
            } else {
              ExpenseAccountChoice("归入账户", accounts, target?.id, !state.busy, optional = false) { accountId = it }
              target?.let {
                Text("期初日期 ${it.openingDate}，此前的账目只计入历史流水。",
                  style = MaterialTheme.typography.bodySmall)
              }
              Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val allSelected = chosen.isNotEmpty() && chosen.size == filteredIds.size
                AppSecondaryButton(if (allSelected) "取消全选" else "全选筛选结果",
                  modifier = Modifier.weight(1f), enabled = !state.busy && filtered.isNotEmpty(), height = 36.dp, compact = true,
                  onClick = { selected = if (allSelected) emptySet() else filteredIds })
                AppButton("关联 ${chosen.size} 笔", modifier = Modifier.weight(1f), loading = state.busy, height = 36.dp, compact = true,
                  enabled = target != null && chosen.isNotEmpty(), onClick = {
                    target?.let { ledger.assignUnlinked(chosen, it.id) { selected = emptySet() } }
                  })
              }
            }
          }
        }
      }
      if (filtered.isEmpty()) item { AppEmptyState(title = "没有符合筛选条件的账目") }
      items(filtered, key = ExpenseEntry::backupId) { entry ->
        AppPanel {
          val title = entry.note.ifBlank { categories.expenseCategoryLabel(entry.categoryId) }
          AppActionRow(
            title = title,
            subtitle = listOf(entry.date.toString(), entry.kind.label, "¥${formatExpenseAmount(entry.amountCents)}",
              entry.paymentMethod.takeIf(String::isNotBlank)).filterNotNull().joinToString(" · "),
            trailingContent = {
              val checked = entry.backupId in chosen
              AppSwitch(checked, { next ->
                selected = if (next) chosen + entry.backupId else chosen - entry.backupId
              }, enabled = !state.busy && accounts.isNotEmpty(),
                modifier = Modifier.semantics { contentDescription = "选择账目 $title" })
            },
          )
        }
      }
    }
  }
}

@Composable
private fun ExpenseAccountForm(
  account: ExpenseAccount?,
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  onClose: () -> Unit,
) {
  val today = LocalDate.now()
  val id = remember(account?.id) { account?.id ?: newExpenseId() }
  var name by remember(id) { mutableStateOf(account?.name.orEmpty()) }
  var type by remember(id) { mutableStateOf(account?.type ?: ExpenseAccountType.Cash) }
  var date by remember(id) { mutableStateOf((account?.openingDate ?: today).toString()) }
  var balance by remember(id) { mutableStateOf(account?.let { formatExpenseAmount(it.openingBalanceCents) } ?: "0.00") }
  val openingDate = account?.openingDate ?: parseExpenseDate(date)?.takeUnless { it > today }
  val cents = parseSignedExpenseCents(balance)
  val close = { ledger.clearFeedback(); onClose() }
  AppDialog(title = if (account == null) "新建账户" else "编辑账户",
    size = AppDialogSize.Form, onDismissRequest = { if (!state.busy) close() }) {
    Column(
      Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      AppTextField(name, { name = it.take(EXPENSE_NAME_MAX_LENGTH) }, label = "账户名称", enabled = !state.busy)
      ExpenseChoice("类型", type, ExpenseAccountType.entries.map { it to it.label }, !state.busy) { type = it }
      if (account == null) {
        ExpenseToolDateField("期初日期", date, today, !state.busy, allowFuture = false,
          error = "请输入今天或更早的日期。".takeIf { openingDate == null }) { date = it }
        AccountBalanceField("期初余额（元）", balance, !state.busy) { balance = it }
        Text("填写期初日记账前的余额，欠款填负数。", style = MaterialTheme.typography.bodySmall)
      }
      state.error?.let { AppFeedbackBanner(it, type = AppFeedbackType.Error, onDismiss = ledger::clearFeedback) }
      ExpenseEditorButtons(close, state.busy, name.isNotBlank() && openingDate != null && cents != null) {
        ledger.saveAccount(ExpenseAccount(id, name, type, requireNotNull(openingDate), requireNotNull(cents),
          archived = account?.archived == true), close)
      }
      if (account != null) {
        AppSecondaryButton(if (account.archived) "恢复使用" else "归档账户",
          enabled = !state.busy, modifier = Modifier.fillMaxWidth(), height = 40.dp, onClick = {
            ledger.saveAccount(account.copy(archived = !account.archived), close)
          })
      }
    }
  }
}

@Composable
private fun ExpenseAccountAdjustment(
  account: ExpenseAccount,
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  onClose: () -> Unit,
) {
  val today = LocalDate.now()
  var date by remember(account.id) { mutableStateOf(today.toString()) }
  var actual by remember(account.id) { mutableStateOf("") }
  var note by remember(account.id) { mutableStateOf("") }
  val day = parseExpenseDate(date)?.takeIf { it in account.openingDate..today }
  val cents = parseSignedExpenseCents(actual)
  val current = remember(state.snapshot, account, day) { day?.let { state.snapshot.balanceOf(account, it) } }
  val close = { ledger.clearFeedback(); onClose() }
  AppDialog(title = "余额调整", size = AppDialogSize.Form, onDismissRequest = { if (!state.busy) close() }) {
    Column(
      Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      ExpenseToolDateField("调账日期", date, today, !state.busy, allowFuture = false,
        error = "请选择期初日期至今天之间的日期。".takeIf { day == null }) { date = it }
      current?.let { Text("该日账面余额 ¥${formatExpenseAmount(it)}", style = MaterialTheme.typography.bodyMedium) }
      AccountBalanceField("实际余额（元）", actual, !state.busy) { actual = it }
      AppTextField(note, { note = it.take(EXPENSE_NOTE_MAX_LENGTH) }, label = "备注（选填）", enabled = !state.busy)
      if (cents != null && current != null) {
        val change = cents - current
        Text(
          if (change == 0L) "实际余额与账面余额一致。"
          else "将记录一笔余额${if (change > 0) "增加" else "减少"} ¥${formatExpenseAmount(abs(change))}",
          style = MaterialTheme.typography.bodySmall,
        )
      }
      state.error?.let { AppFeedbackBanner(it, type = AppFeedbackType.Error, onDismiss = ledger::clearFeedback) }
      ExpenseEditorButtons(close, state.busy, day != null && cents != null && cents != current) {
        ledger.adjustAccount(account.id, requireNotNull(day), requireNotNull(cents), note.trim(), close)
      }
    }
  }
}

@Composable
internal fun AccountBalanceField(label: String, value: String, enabled: Boolean, onChange: (String) -> Unit) {
  AppTextField(value, { onChange(it.take(16)) }, label = label, placeholder = "欠款填负数", enabled = enabled,
    errorMessage = "请输入金额，最多两位小数。".takeIf { value.isNotBlank() && parseSignedExpenseCents(value) == null })
}

@Composable
private fun ExpenseAccountLoadStatus(state: ExpenseLedgerUiState, ledger: ExpenseLedgerStateHolder) {
  val error = state.error
  if (error != null) {
    AppFeedbackBanner(error, type = AppFeedbackType.Error,
      onRetry = if (state.loaded) null else ledger::load, onDismiss = ledger::clearFeedback)
  } else {
    AppLoadingState("正在读取账本")
  }
}

private fun accountBalanceLabel(account: ExpenseAccount, balance: Long): String = when {
  account.type == ExpenseAccountType.CreditCard && balance < 0L -> "欠款 ¥${formatExpenseAmount(abs(balance))}"
  account.type == ExpenseAccountType.CreditCard && balance > 0L -> "溢缴 ¥${formatExpenseAmount(balance)}"
  else -> "余额 ¥${formatExpenseAmount(balance)}"
}

@Composable
private fun ExpenseAccountTypeIcon(type: ExpenseAccountType) {
  val (icon, accent) = when (type) {
    ExpenseAccountType.Cash -> Icons.Outlined.Payments to ColorTokens.Green
    ExpenseAccountType.DebitCard -> Icons.Outlined.AccountBalance to ColorTokens.Blue
    ExpenseAccountType.Wallet -> Icons.Outlined.AccountBalanceWallet to ColorTokens.Teal
    ExpenseAccountType.CreditCard -> Icons.Outlined.CreditCard to ColorTokens.Amber
  }
  Box(
    Modifier.size(38.dp).clip(CircleShape).background(accent.container),
    contentAlignment = Alignment.Center,
  ) {
    Icon(icon, contentDescription = null, tint = accent.foreground, modifier = Modifier.size(20.dp))
  }
}
