package cn.pxyb.mycontrol.ui.feature.tools

import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.data.HeatPumpRepository
import cn.pxyb.mycontrol.data.PumpAccess
import cn.pxyb.mycontrol.data.PumpCommand
import cn.pxyb.mycontrol.data.PumpEnergy
import cn.pxyb.mycontrol.data.PumpHealth
import cn.pxyb.mycontrol.data.PumpSample
import cn.pxyb.mycontrol.data.PumpSchedule
import cn.pxyb.mycontrol.data.PumpStatus
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import cn.pxyb.mycontrol.util.DateTimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal enum class PumpPage { Devices, Detail, Settings }

internal data class HeatPumpState(
    val access: PumpAccess? = null,
    val status: PumpStatus? = null,
    val health: PumpHealth? = null,
    val today: PumpEnergy? = null,
    val week: List<PumpEnergy>? = null,
    val history: List<PumpSample>? = null,
    val schedule: PumpSchedule? = null,
    val draft: PumpSchedule? = null,
    val refreshing: Boolean = false,
    val saving: Boolean = false,
    val pending: Boolean = false,
    val error: String? = null,
    val failed: Set<String> = emptySet(),
) {
    val canControl get() = access == PumpAccess.Manage && status?.online == true && status.power != null &&
        !pending && !refreshing && !saving && error == null
    val dirty get() = draft != null && draft != schedule
}

internal class HeatPumpStateHolder(
    parent: CoroutineScope,
    private val api: HeatPumpRepository,
    private val canRequest: () -> Boolean,
    private val onMessage: (String) -> Unit,
    private val onError: (String) -> Unit,
    onSessionExpired: (String) -> Unit,
) : FeatureStateHolder<HeatPumpState>(parent, HeatPumpState(), onSessionExpired) {
    private var backgroundRead: Job? = null

    override fun clearPendingState(current: HeatPumpState) = current.copy(
        refreshing = false, saving = false, pending = false,
        error = if (current.pending) "上次操作的结果尚未确认，请刷新设备状态。" else current.error,
    )

    fun resume(page: PumpPage) {
        if (!canRequest()) return
        refresh(page, fresh = state.value.error != null)
        if (page == PumpPage.Settings) return
        scope.launch {
            var ticks = 0
            while (isActive) {
                delay(if (page == PumpPage.Detail) 10_000L else 30_000L)
                val now = state.value
                if (!canRequest() || now.access == null || now.access == PumpAccess.Hidden) break
                if (now.pending || now.refreshing || backgroundRead?.isActive == true) continue
                backgroundRead = launch { readStatus(false) }
                if (page == PumpPage.Detail && ++ticks % 6 == 0) {
                    section("今日用电", api::today) { copy(today = it) }
                    if (ticks % 90 == 0) section("历史趋势", api::history) { copy(history = it) }
                }
            }
        }
    }

    fun refresh(page: PumpPage, fresh: Boolean = true) {
        val now = state.value
        if (!canRequest() || now.refreshing || now.pending || now.saving) return
        backgroundRead?.cancel()
        mutableState.update { it.copy(refreshing = true) }
        scope.launch {
            try {
                val access = api.access()
                if (access == PumpAccess.Hidden) {
                    mutableState.value = HeatPumpState(access = access, error = "当前账号没有空气能查看权限。")
                    return@launch
                }
                mutableState.update { it.copy(access = access, error = null) }
                if (page == PumpPage.Settings) {
                    if (!state.value.dirty) {
                        val config = api.schedule()
                        mutableState.update { it.copy(schedule = config, draft = config) }
                    }
                } else {
                    if (page == PumpPage.Detail) {
                        launch { section("今日用电", api::today) { copy(today = it) } }
                        launch { section("历史趋势", api::history) { copy(history = it) } }
                        launch { section("设备诊断", api::health) { copy(health = it) } }
                        launch { section("智能设置", api::schedule) { copy(schedule = it, draft = it) } }
                    }
                    readStatus(fresh)
                }
                mutableState.update { it.copy(refreshing = false) }
            } catch (error: Exception) {
                handleRequestFailure(error)
                val message = if (page == PumpPage.Settings) "无法读取智能设置，请重试。" else "无法读取空气能权限，请重试。"
                mutableState.update { it.copy(refreshing = false, error = message, access = null) }
            }
        }
    }

    private suspend fun <T> section(name: String, fetch: suspend () -> T, apply: HeatPumpState.(T) -> HeatPumpState) {
        try {
            val data = fetch()
            mutableState.update { it.apply(data).copy(failed = it.failed - name) }
        } catch (error: Exception) {
            handleRequestFailure(error)
            mutableState.update { it.copy(failed = it.failed + name) }
        }
    }

    fun loadWeek() {
        if (!canRequest()) return
        mutableState.update { it.copy(week = null, failed = it.failed - "七日能耗") }
        scope.launch { section("七日能耗", api::week) { copy(week = it) } }
    }

    private suspend fun readStatus(fresh: Boolean) {
        try {
            val result = api.status(fresh)
            mutableState.update { it.copy(status = result, error = null) }
        } catch (error: Exception) {
            handleRequestFailure(error)
            mutableState.update {
                if (error is ApiException && error.status == 403)
                    HeatPumpState(access = PumpAccess.Hidden, error = "当前账号没有空气能查看权限。")
                else it.copy(error = "空气能状态同步失败，请刷新后再操作。")
            }
        }
    }

    fun control(command: PumpCommand) {
        val current = state.value
        if (!canRequest() || !current.canControl) return
        if (command !is PumpCommand.Power && current.status?.power != true) return
        // 让控制指令优先，避免旧轮询结果覆盖设备确认后的状态。
        backgroundRead?.cancel()
        mutableState.update { it.copy(pending = true) }
        scope.launch {
            val outcome = try {
                val id = api.control(command)
                withTimeoutOrNull(36_000L) {
                    var attempt = 0
                    var result: String? = null
                    while (result == null) {
                        delay(1500)
                        try {
                            val status = api.status(++attempt % 3 == 0, id)
                            mutableState.update { it.copy(status = status) }
                            result = status.commandState?.takeIf { it in setOf("confirmed", "rejected", "timed_out") }
                        } catch (error: Exception) {
                            handleRequestFailure(error)
                            if (error is ApiException && error.status == 403) throw error
                        }
                    }
                    result
                }
            } catch (error: Exception) {
                handleRequestFailure(error)
                when ((error as? ApiException)?.status) {
                    403 -> "denied"
                    400, 502 -> "rejected"
                    else -> null
                }
            }
            when (outcome) {
                "confirmed" -> onMessage("空气能已确认执行指令。")
                "denied" -> {
                    mutableState.update { it.copy(access = PumpAccess.View) }
                    onError("当前账号没有空气能控制权限。")
                }
                "rejected" -> onError("控制指令被拒绝，请检查设备状态。")
                else -> onError("暂未收到设备确认，请核对最新状态后再操作。")
            }
            if (outcome != "confirmed") readStatus(true)
            mutableState.update { it.copy(pending = false) }
        }
    }

    fun edit(draft: PumpSchedule) {
        mutableState.update { if (it.saving || it.access != PumpAccess.Manage) it else it.copy(draft = draft) }
    }

    fun save() {
        val now = state.value
        val draft = now.draft ?: return
        if (!canRequest() || now.saving || now.refreshing || !now.dirty || now.access != PumpAccess.Manage ||
            draft.validationError() != null) return
        mutableState.update { it.copy(saving = true) }
        scope.launch {
            try {
                val evaluated = api.save(draft)
                mutableState.update { it.copy(schedule = draft, saving = false) }
                if (evaluated) onMessage("智能设置已保存。")
                else onError("设置已保存，但本次自动调温检查失败，请核对设备状态。")
            } catch (error: Exception) {
                handleRequestFailure(error)
                val denied = error is ApiException && error.status == 403
                mutableState.update { it.copy(saving = false, access = if (denied) PumpAccess.View else it.access) }
                onError(if (denied) "当前账号无权修改智能设置。" else "未能确认保存结果，请检查网络和温控时段。")
            }
        }
    }
}

internal fun PumpSchedule.validationError(): String? {
    if (periods.size > 12) return "最多可设置 12 个时段。"
    if (listOf(valley, peak, baseline).any { it !in 15..60 }) return "温度须在 15 至 60℃ 之间。"
    val occupied = BooleanArray(1440)
    for (period in periods) {
        if (period.target !in 15..60) return "时段温度须在 15 至 60℃ 之间。"
        val start = DateTimeUtils.parseTimeMinutes(period.start) ?: return "请选择开始时间。"
        val end = DateTimeUtils.parseTimeMinutes(period.end) ?: return "请选择结束时间。"
        if (start == end) return "开始和结束时间不能相同。"
        // 时段为左闭右开，次日部分折回当天比较，允许首尾相接。
        for (minute in start until if (end < start) end + 1440 else end) {
            if (occupied[minute % 1440]) return "温控时段有重叠，请调整起止时间。"
            occupied[minute % 1440] = true
        }
    }
    return null
}
