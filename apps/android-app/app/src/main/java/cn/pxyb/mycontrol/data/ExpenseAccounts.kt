package cn.pxyb.mycontrol.data

import java.time.LocalDate

internal enum class ExpenseAccountType(val label: String) {
  Cash("现金"), DebitCard("储蓄卡"), Wallet("电子钱包"), CreditCard("信用卡"),
}

internal data class ExpenseAccount(
  val id: String,
  val name: String,
  val type: ExpenseAccountType,
  val openingDate: LocalDate,
  val openingBalanceCents: Long,
  val archived: Boolean = false,
)

internal fun ExpenseEntry.accountDelta(accountId: String): Long = when {
  kind == ExpenseKind.Transfer && targetAccountId == accountId -> amountCents
  this.accountId != accountId -> 0L
  kind == ExpenseKind.Transfer || kind == ExpenseKind.Spending || kind == ExpenseKind.BalanceDecrease -> -amountCents
  else -> amountCents
}

internal fun ExpenseLedgerSnapshot.balanceOf(account: ExpenseAccount, through: LocalDate): Long {
  if (through < account.openingDate) return 0L
  return account.openingBalanceCents + entries.asSequence()
    .filter { it.date >= account.openingDate && it.date <= through }
    .sumOf { it.accountDelta(account.id) }
}

internal fun ExpenseLedgerSnapshot.saveAccount(account: ExpenseAccount): ExpenseLedgerSnapshot {
  val name = account.name.trim()
  if (name.isEmpty() || name.length > EXPENSE_NAME_MAX_LENGTH) throw ExpenseLedgerException("请输入有效的账户名称。")
  if (account.openingBalanceCents !in -EXPENSE_AMOUNT_MAX_CENTS..EXPENSE_AMOUNT_MAX_CENTS ||
    account.openingDate.year !in 1..9999
  ) throw ExpenseLedgerException("请检查期初日期和期初余额。")
  val existing = settings.accounts.firstOrNull { it.id == account.id }
  if (account.type != ExpenseAccountType.CreditCard && settings.tracking?.creditBills.orEmpty().any { it.accountId == account.id }) {
    throw ExpenseLedgerException("此账户仍有关联的信用卡账单，请先处理账单。")
  }
  val saved = existing?.copy(name = name, type = account.type, archived = account.archived) ?: account.copy(name = name)
  val accounts = if (existing == null) settings.accounts + saved
    else settings.accounts.map { if (it.id == saved.id) saved else it }
  return copy(settings = settings.copy(accounts = accounts))
}

internal fun ExpenseLedgerSnapshot.assignUnlinkedExpenses(ids: Set<String>, accountId: String): ExpenseLedgerSnapshot {
  if (settings.accounts.none { it.id == accountId && !it.archived }) {
    throw ExpenseLedgerException("请选择可用的资金账户。")
  }
  val matched = entries.filter { it.backupId in ids && it.accountId == null && !it.kind.accountOnly }
  if (matched.isEmpty()) throw ExpenseLedgerException("没有可关联的账目。")
  val selected = matched.mapTo(HashSet(), ExpenseEntry::backupId)
  return copy(entries = entries.map { if (it.backupId in selected) it.copy(accountId = accountId) else it })
}

internal fun ExpenseLedgerSnapshot.adjustAccountBalance(
  accountId: String,
  date: LocalDate,
  actualCents: Long,
  note: String,
): ExpenseLedgerSnapshot {
  val account = settings.accounts.firstOrNull { it.id == accountId && !it.archived }
    ?: throw ExpenseLedgerException("请选择可用的资金账户。")
  if (date < account.openingDate) throw ExpenseLedgerException("调账日期不能早于账户期初日期。")
  val delta = actualCents - balanceOf(account, date)
  if (delta == 0L) throw ExpenseLedgerException("实际余额与账面余额一致。")
  if (delta !in -EXPENSE_AMOUNT_MAX_CENTS..EXPENSE_AMOUNT_MAX_CENTS) {
    throw ExpenseLedgerException("本次余额调整金额超出范围。")
  }
  return saveExpense(ExpenseEntry(
    date, kotlin.math.abs(delta), OTHER_EXPENSE_CATEGORY, note,
    kind = if (delta > 0L) ExpenseKind.BalanceIncrease else ExpenseKind.BalanceDecrease,
    accountId = accountId,
  ))
}

internal fun ExpenseEntry.validateAccountLinks(accounts: Map<String, ExpenseAccount>) {
  val account = accounts[accountId]
  if (accountId != null && account == null) throw ExpenseLedgerException("付款或到账账户已不存在。")
  if (kind == ExpenseKind.Transfer) {
    val target = accounts[targetAccountId]
    if (account == null || target == null || account.id == target.id) {
      throw ExpenseLedgerException("请选择不同的转出和转入账户。")
    }
    if (date < account.openingDate || date < target.openingDate) {
      throw ExpenseLedgerException("转账日期不能早于任一账户的期初日期。")
    }
  } else if (targetAccountId != null || ((kind.accountOnly || kind == ExpenseKind.Income) && account == null)) {
    throw ExpenseLedgerException("请选择有效的资金账户。")
  } else if (kind.accountOnly && date < requireNotNull(account).openingDate) {
    throw ExpenseLedgerException("调账日期不能早于账户期初日期。")
  }
}
