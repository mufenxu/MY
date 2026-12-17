package cn.pxyb.mycontrol.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import cn.pxyb.mycontrol.ui.feature.tools.HeatPumpScreen
import cn.pxyb.mycontrol.ui.feature.tools.HeatPumpSettingsScreen
import cn.pxyb.mycontrol.ui.feature.tools.HeatPumpStateHolder
import cn.pxyb.mycontrol.ui.feature.tools.PumpPage

@Composable
internal fun PumpLifecycle(pump: HeatPumpStateHolder, page: PumpPage) {
    LifecycleResumeEffect(pump, page) {
        pump.resume(page)
        onPauseOrDispose { pump.cancelPending() }
    }
}

internal fun NavGraphBuilder.heatPumpRoutes(shell: ShellRouteContext) = with(shell) {
    val pump = viewModel.heatPump
    composable(AppRoute.HeatPump) {
        PumpLifecycle(pump, PumpPage.Detail)
        val state by pump.state.collectAsStateWithLifecycle()
        HeatPumpScreen(
            state, contentPadding, navigateBackFromSubScreen,
            onSettings = { navigateToSubScreen(AppRoute.HeatPumpSettings) },
            onRefresh = { pump.refresh(PumpPage.Detail) },
            onControl = pump::control,
            onLoadWeek = pump::loadWeek,
        )
    }
    composable(AppRoute.HeatPumpSettings) {
        PumpLifecycle(pump, PumpPage.Settings)
        val state by pump.state.collectAsStateWithLifecycle()
        HeatPumpSettingsScreen(
            state, contentPadding, navigateBackFromSubScreen,
            onRefresh = { pump.refresh(PumpPage.Settings) },
            onEdit = pump::edit, onSave = pump::save,
        )
    }
}
