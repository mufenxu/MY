package cn.pxyb.mycontrol.ui.feature.tools

import cn.pxyb.mycontrol.data.DeviceInfo
import cn.pxyb.mycontrol.data.IotData
import cn.pxyb.mycontrol.data.IotRepository
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update

internal class IotDataStateHolder(
    parentScope: CoroutineScope,
    private val repository: IotRepository,
    onSessionExpired: (String) -> Unit,
) : FeatureStateHolder<IotData?>(parentScope, null, onSessionExpired) {
    override fun clearPendingState(current: IotData?) = current

    suspend fun reload() {
        mutableState.value = repository.dashboard()
    }

    suspend fun reloadProgressively(): IotData {
        val result = repository.dashboard { devices ->
            mutableState.update { current ->
                devices.copy(
                    scenes = current?.scenes.orEmpty(), rules = current?.rules.orEmpty(),
                    runs = current?.runs.orEmpty(), insights = current?.insights.orEmpty(),
                )
            }
        }
        mutableState.update { result.copy(insights = it?.insights.orEmpty()) }
        return result
    }

    suspend fun reloadInsights(devices: List<DeviceInfo>) {
        val insights = repository.deviceInsights(devices)
        mutableState.update { it?.copy(insights = insights) }
    }

    fun updateDevices(devices: List<DeviceInfo>) {
        mutableState.update { it?.copy(devices = devices) }
    }
}
