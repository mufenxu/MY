package cn.pxyb.mycontrol.ui.navigation

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseLedgerScreen
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseToolsScreen

internal fun NavGraphBuilder.personalRoutes(shell: ShellRouteContext) {
  composable(AppRoute.ExpenseLedger) {
    val ledger = shell.viewModel.expenseLedger
    val state by ledger.state.collectAsStateWithLifecycle()
    LaunchedEffect(ledger) { ledger.load() }
    ExpenseLedgerScreen(
      state = state,
      contentPadding = shell.contentPadding,
      onBack = shell.navigateBackFromSubScreen,
      onRetry = ledger::load,
      onSave = ledger::save,
      onDelete = ledger::delete,
      onExportBackup = ledger::exportBackup,
      onRestoreBackup = ledger::restoreBackup,
      onClearFeedback = ledger::clearFeedback,
      onOpenTools = { tool, month ->
        ledger.openTool(tool, month)
        shell.navigateToSubScreen(AppRoute.ExpenseTools)
      },
    )
  }
  composable(AppRoute.ExpenseTools) {
    val ledger = shell.viewModel.expenseLedger
    val state by ledger.state.collectAsStateWithLifecycle()
    ExpenseToolsScreen(state, ledger, shell.contentPadding, shell.navigateBackFromSubScreen)
  }
}
