package cn.pxyb.mycontrol.data

import java.time.LocalDate
import java.time.YearMonth

internal enum class ExpenseReceivableKind(val label: String) {
  Reimbursement("待报销"), Advance("代垫待收"),
}

internal data class ExpenseReceivable(
  val expenseId: String,
  val kind: ExpenseReceivableKind,
  val expectedCents: Long,
  val note: String,
)

internal data class ExpenseCreditBill(
  val id: String,
  val accountId: String,
  val statementDate: LocalDate,
  val dueDate: LocalDate,
  val amountCents: Long,
  val reminderDays: Int?,
  val paymentIds: Set<String> = emptySet(),
) {
  fun reminderDate(): LocalDate? = reminderDays?.let { dueDate.minusDays(it.toLong()) }
}

internal data class ExpenseBalanceCheck(
  val accountId: String,
  val date: LocalDate,
  val actualCents: Long,
) {
  val month: YearMonth get() = YearMonth.from(date)
}

internal data class ExpenseTracking(
  val tags: Map<String, Set<String>> = emptyMap(),
  val receivables: List<ExpenseReceivable> = emptyList(),
  val creditBills: List<ExpenseCreditBill> = emptyList(),
  val balanceChecks: List<ExpenseBalanceCheck> = emptyList(),
)

internal fun parseExpenseTags(text: String): Set<String> = text.split(',', '，')
  .map(String::trim).filter(String::isNotEmpty).toSet()

internal fun validExpenseTags(tags: Set<String>): Boolean =
  tags.size <= 10 && tags.all { it.isNotBlank() && it == it.trim() && it.length <= 20 && ',' !in it && '，' !in it }

internal fun ExpenseLedgerSnapshot.receivablePaid(receivable: ExpenseReceivable): Long =
  entries.asSequence().filter { it.parentBackupId == receivable.expenseId && it.kind == ExpenseKind.Reimbursement }
    .sumOf(ExpenseEntry::amountCents)

internal fun ExpenseLedgerSnapshot.creditBillRemaining(bill: ExpenseCreditBill): Long =
  (bill.amountCents - entries.asSequence().filter { it.backupId in bill.paymentIds && it.pays(bill) }
    .sumOf(ExpenseEntry::amountCents)).coerceAtLeast(0L)

internal fun ExpenseEntry.pays(bill: ExpenseCreditBill): Boolean =
  kind == ExpenseKind.Transfer && targetAccountId == bill.accountId && date >= bill.statementDate

internal fun ExpenseLedgerSnapshot.saveReceivable(item: ExpenseReceivable): ExpenseLedgerSnapshot {
  val source = entries.firstOrNull { it.backupId == item.expenseId && it.kind == ExpenseKind.Spending }
    ?: throw ExpenseLedgerException("原支出已不存在。")
  if (item.expectedCents !in 1..source.amountCents || item.note.length > 80) {
    throw ExpenseLedgerException("预计收回金额不能超过原支出。")
  }
  return changeTracking { copy(receivables = receivables.filterNot { it.expenseId == item.expenseId } + item) }
}

internal fun ExpenseLedgerSnapshot.removeReceivable(expenseId: String): ExpenseLedgerSnapshot =
  changeTracking { copy(receivables = receivables.filterNot { it.expenseId == expenseId }) }

internal fun ExpenseLedgerSnapshot.saveCreditBill(bill: ExpenseCreditBill): ExpenseLedgerSnapshot {
  if (settings.accounts.none { it.id == bill.accountId && it.type == ExpenseAccountType.CreditCard }) {
    throw ExpenseLedgerException("请选择信用卡账户。")
  }
  if (bill.statementDate.year !in 1..9999 || bill.dueDate.year !in 1..9999 || bill.dueDate < bill.statementDate ||
    bill.amountCents !in 1..EXPENSE_AMOUNT_MAX_CENTS || (bill.reminderDays != null && bill.reminderDays !in 0..30)
  ) throw ExpenseLedgerException("请检查账单日期和应还金额。")
  val others = settings.tracking?.creditBills.orEmpty().filterNot { it.id == bill.id }
  if (others.any { it.accountId == bill.accountId && it.statementDate == bill.statementDate }) {
    throw ExpenseLedgerException("这张信用卡在同一账单日已有账单。")
  }
  val available = entries.filter { it.pays(bill) }.mapTo(HashSet(), ExpenseEntry::backupId)
  if (bill.paymentIds.any { it !in available } || others.any { other -> other.paymentIds.any { it in bill.paymentIds } }) {
    throw ExpenseLedgerException("部分转账已变化或已关联其他账单，请重新选择。")
  }
  return changeTracking { copy(creditBills = others + bill) }
}

internal fun ExpenseLedgerSnapshot.removeCreditBill(id: String): ExpenseLedgerSnapshot =
  changeTracking { copy(creditBills = creditBills.filterNot { it.id == id }) }

internal fun ExpenseLedgerSnapshot.saveBalanceCheck(check: ExpenseBalanceCheck): ExpenseLedgerSnapshot {
  val account = settings.accounts.firstOrNull { it.id == check.accountId }
    ?: throw ExpenseLedgerException("该资金账户已不存在。")
  if (check.date < account.openingDate || check.actualCents !in -EXPENSE_AMOUNT_MAX_CENTS..EXPENSE_AMOUNT_MAX_CENTS) {
    throw ExpenseLedgerException("请检查对账日期和实际余额。")
  }
  return changeTracking {
    copy(balanceChecks = balanceChecks.filterNot { it.accountId == check.accountId && it.month == check.month } + check)
  }
}

internal data class ExpenseSearchFilter(
  val query: String = "",
  val tag: String? = null,
  val categoryId: String? = null,
  val accountId: String? = null,
  val kind: ExpenseKind? = null,
  val from: LocalDate? = null,
  val through: LocalDate? = null,
) {
  constructor(month: YearMonth) : this(from = month.atDay(1), through = month.atEndOfMonth())
}

internal fun ExpenseLedgerSnapshot.searchExpenses(keyword: String, tag: String?): List<ExpenseEntry> =
  searchExpenses(ExpenseSearchFilter(query = keyword, tag = tag))

internal fun ExpenseLedgerSnapshot.searchExpenses(filter: ExpenseSearchFilter): List<ExpenseEntry> {
  val query = filter.query.trim()
  val tags = settings.tracking?.tags.orEmpty()
  val categories = settings.allCategories().associateBy(ExpenseCategory::id)
  val accounts = settings.accounts.associate { it.id to it.name }
  return entries.filter { entry ->
    val category = categories[entry.categoryId]
    val parent = categories[category?.parentId]
    (filter.from == null || entry.date >= filter.from) &&
      (filter.through == null || entry.date <= filter.through) &&
      (filter.kind == null || entry.kind == filter.kind) &&
      (filter.categoryId == null || entry.categoryId == filter.categoryId || category?.parentId == filter.categoryId) &&
      (filter.accountId == null || filter.accountId == entry.accountId.orEmpty() || filter.accountId == entry.targetAccountId) &&
      (filter.tag == null || filter.tag in tags[entry.backupId].orEmpty()) && (query.isEmpty() ||
      sequenceOf(entry.note, category?.label, parent?.label, accounts[entry.accountId], accounts[entry.targetAccountId], entry.paymentMethod)
        .filterNotNull().any { it.contains(query, ignoreCase = true) } ||
      tags[entry.backupId].orEmpty().any { it.contains(query, ignoreCase = true) })
  }
}

internal fun ExpenseLedgerSnapshot.withExpenseTags(id: String, tags: Set<String>): ExpenseLedgerSnapshot {
  if (!validExpenseTags(tags)) throw ExpenseLedgerException("每笔最多 10 个标签，每个不超过 20 字。")
  if (tags.isEmpty() && settings.tracking == null) return this
  return changeTracking { copy(tags = if (tags.isEmpty()) this.tags - id else this.tags + (id to tags)) }
}

internal fun ExpenseLedgerSnapshot.cleanExpenseTracking(incoming: ExpenseTracking? = null): ExpenseLedgerSnapshot {
  val current = settings.tracking
  if (current == null && incoming == null) return this
  val byId = entries.associateBy(ExpenseEntry::backupId)
  val accounts = settings.accounts.associateBy(ExpenseAccount::id)
  val usedPayments = HashSet<String>()
  val bills = (current?.creditBills.orEmpty() + incoming?.creditBills.orEmpty())
    .distinctBy(ExpenseCreditBill::id).distinctBy { it.accountId to it.statementDate }
    .filter { accounts[it.accountId]?.type == ExpenseAccountType.CreditCard }
    .map { bill -> bill.copy(paymentIds = bill.paymentIds.filterTo(LinkedHashSet()) { id ->
      byId[id]?.pays(bill) == true && usedPayments.add(id)
    }) }
  return copy(settings = settings.copy(tracking = ExpenseTracking(
    tags = (incoming?.tags.orEmpty() + current?.tags.orEmpty()).filterKeys(byId::containsKey),
    receivables = (current?.receivables.orEmpty() + incoming?.receivables.orEmpty()).distinctBy(ExpenseReceivable::expenseId)
      .filter { item -> byId[item.expenseId]?.let { it.kind == ExpenseKind.Spending && item.expectedCents <= it.amountCents } == true },
    creditBills = bills,
    balanceChecks = (current?.balanceChecks.orEmpty() + incoming?.balanceChecks.orEmpty()).distinctBy { it.accountId to it.month }
      .filter { row -> accounts[row.accountId]?.let { row.date >= it.openingDate } == true },
  )))
}

private fun ExpenseLedgerSnapshot.changeTracking(change: ExpenseTracking.() -> ExpenseTracking): ExpenseLedgerSnapshot =
  copy(settings = settings.copy(tracking = (settings.tracking ?: ExpenseTracking()).change()))
