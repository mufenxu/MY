package cn.pxyb.mycontrol.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import cn.pxyb.mycontrol.data.ExpenseSearchFilter
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseAccountDetailsScreen
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseAccountsScreen
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseLedgerPage
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseLedgerScreen
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseReviewScreen
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseReviewSection
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseTool
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseToolsScreen
import cn.pxyb.mycontrol.ui.feature.tools.FileTransferScreen
import java.time.YearMonth

internal fun NavGraphBuilder.personalRoutes(shell: ShellRouteContext) {
  composable(AppRoute.FileTransfer) {
    FileTransferScreen(shell.contentPadding, shell.navigateBackFromSubScreen, shell.viewModel::openFileTransferSocket)
  }
  composable(AppRoute.ExpenseLedger) {
    ExpenseLedgerRoute(shell, ExpenseLedgerPage.Home)
  }
  composable(AppRoute.ExpenseCalendar) {
    ExpenseLedgerRoute(shell, ExpenseLedgerPage.Calendar)
  }
  composable(AppRoute.ExpenseMonthDetails) {
    ExpenseLedgerRoute(shell, ExpenseLedgerPage.MonthDetails)
  }
  composable(AppRoute.ExpenseTools) {
    val ledger = shell.viewModel.expenseLedger
    val state by ledger.state.collectAsStateWithLifecycle()
    ExpenseToolsScreen(state, ledger, shell.contentPadding, shell.navigateBackFromSubScreen)
  }
  composable(AppRoute.ExpenseAccounts) {
    val ledger = shell.viewModel.expenseLedger
    val state by ledger.state.collectAsStateWithLifecycle()
    LaunchedEffect(ledger) { if (!state.loaded) ledger.load() }
    ExpenseAccountsScreen(state, ledger, shell.contentPadding, shell.navigateBackFromSubScreen) { id ->
      ledger.openAccountDetails(id)
      shell.navigateToSubScreen(AppRoute.ExpenseAccountDetails)
    }
  }
  composable(AppRoute.ExpenseAccountDetails) {
    val ledger = shell.viewModel.expenseLedger
    val state by ledger.state.collectAsStateWithLifecycle()
    LaunchedEffect(ledger) { if (!state.loaded) ledger.load() }
    ExpenseAccountDetailsScreen(state, ledger, shell.contentPadding, shell.navigateBackFromSubScreen,
      onTrackReceivable = { entry ->
        ledger.openReview(ExpenseReviewSection.Receivables, YearMonth.from(entry.date), entry.backupId)
        shell.navigateToSubScreen(AppRoute.ExpenseReview)
      },
      onOpenCredit = { id ->
        ledger.openReview(ExpenseReviewSection.Credit, YearMonth.now(), accountId = id)
        shell.navigateToSubScreen(AppRoute.ExpenseReview)
      })
  }
  composable(AppRoute.ExpenseReview) {
    val ledger = shell.viewModel.expenseLedger
    val state by ledger.state.collectAsStateWithLifecycle()
    LaunchedEffect(ledger) { if (!state.loaded) ledger.load() }
    ExpenseReviewScreen(state, ledger, shell.contentPadding, shell.navigateBackFromSubScreen,
      onOpenUnlinked = { month ->
        ledger.openAccountDetails(null, month)
        shell.navigateToSubScreen(AppRoute.ExpenseAccountDetails)
      },
      onOpenRecurring = { month ->
        ledger.openTool(ExpenseTool.Recurring, month, onlyDueInMonth = true)
        shell.navigateToSubScreen(AppRoute.ExpenseTools)
      },
      onOpenAccount = { id ->
        ledger.openAccountDetails(id)
        shell.navigateToSubScreen(AppRoute.ExpenseAccountDetails)
      })
  }
}

@Composable
private fun ExpenseLedgerRoute(shell: ShellRouteContext, page: ExpenseLedgerPage) {
  val ledger = shell.viewModel.expenseLedger
  val state by ledger.state.collectAsStateWithLifecycle()
  LaunchedEffect(ledger) {
    if (page == ExpenseLedgerPage.Home || !state.loaded) ledger.load()
  }
  ExpenseLedgerScreen(
    state = state,
    ledger = ledger,
    contentPadding = shell.contentPadding,
    page = page,
    onBack = shell.navigateBackFromSubScreen,
    onOpenTools = { tool, month ->
      ledger.openTool(tool, month)
      shell.navigateToSubScreen(AppRoute.ExpenseTools)
    },
    onOpenCalendar = { month ->
      ledger.openCalendar(month)
      shell.navigateToSubScreen(AppRoute.ExpenseCalendar)
    },
    onOpenMonthDetails = { month ->
      ledger.openMonthDetails(month)
      shell.navigateToSubScreen(AppRoute.ExpenseMonthDetails)
    },
    onOpenAccounts = { shell.navigateToSubScreen(AppRoute.ExpenseAccounts) },
    onOpenSearch = { filter: ExpenseSearchFilter ->
      ledger.openReview(ExpenseReviewSection.Search, YearMonth.now(), filter = filter)
      shell.navigateToSubScreen(AppRoute.ExpenseReview)
    },
    onOpenReview = { section, month, expenseId ->
      ledger.openReview(section, month, expenseId)
      shell.navigateToSubScreen(AppRoute.ExpenseReview)
    },
    initialMonth = when (page) {
      ExpenseLedgerPage.Home -> null
      ExpenseLedgerPage.Calendar -> state.calendarMonth
      ExpenseLedgerPage.MonthDetails -> state.reportMonth
    },
  )
}
