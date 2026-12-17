package cn.pxyb.mycontrol.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class PumpAccess { Hidden, View, Manage }

internal data class PumpStatus(
    val online: Boolean,
    val power: Boolean?,
    val mode: String,
    val target: Int?,
    val tankTarget: Int?,
    val water: Double?,
    val outlet: Double?,
    val outdoor: Double?,
    val voltage: Double?,
    val current: Double?,
    val frequency: Double?,
    val targetFrequency: Double?,
    val defrost: Boolean,
    val fault: Int?,
    val protection: Int,
    val sensors: Map<String, Double?>,
    val updated: String,
    val source: String,
    val commandState: String?,
) {
    // 与小程序一致，开机时另计外置循环泵的 370 W。
    val watts = if (online && voltage != null && current != null && power != null)
        voltage * current * 0.985 + (if (power) 370 else 0) else null
    val cop = if (mode == "heating" && power == true && water != null && outlet != null &&
        watts != null && watts > 100) (outlet - water).coerceAtLeast(0.0) * 1395 / watts else null
    val load = if (online && frequency != null && targetFrequency != null && targetFrequency > 0)
        (frequency * 100 / targetFrequency).coerceIn(0.0, 100.0) else null
}

internal data class PumpHealth(val configured: Boolean, val connected: Boolean, val cloudSync: String)
internal data class PumpEnergy(val date: String, val kwh: Double, val cost: Double)
internal data class PumpSample(val time: String, val water: Double?, val watts: Double?)
internal data class PumpPeriod(val id: String, val start: String, val end: String, val target: Int)

internal data class PumpSchedule(
    val smart: Boolean = false,
    val valley: Int = 50,
    val peak: Int = 45,
    val timed: Boolean = false,
    val baseline: Int = 35,
    val periods: List<PumpPeriod> = emptyList(),
)

internal sealed class PumpCommand {
    class Power(val on: Boolean) : PumpCommand()
    class Mode(val heat: Boolean) : PumpCommand()
    class Targets(val water: Int?, val tank: Int?) : PumpCommand() {
        init {
            require(water != null || tank != null)
            require(water == null || water in 15..60)
            require(tank == null || tank in 20..60)
        }
    }
}

internal class HeatPumpRepository(private val http: PlatformHttpClient) {
    private suspend fun request(path: String, body: JSONObject? = null): JSONObject {
        val response = http.execute(
            "/apps/core/api/tuya/heat-pump/$path", if (body == null) "GET" else "POST", body,
        ).json
        check(response.optBoolean("success"))
        return response
    }

    suspend fun access(): PumpAccess {
        val user = http.execute("/apps/core/api/users/me").json.getJSONObject("user")
        val permissions = user.optJSONArray("permissions").toStringList()
        val admin = user.optString("role") in setOf("admin", "super_admin")
        val manage = admin || "heat_pump" in permissions || "manage_heat_pump" in permissions
        return when {
            manage && user.optString("centralRole") in setOf("operator", "super_admin") -> PumpAccess.Manage
            manage || "view_heat_pump" in permissions -> PumpAccess.View
            else -> PumpAccess.Hidden
        }
    }

    suspend fun status(fresh: Boolean, commandId: String? = null): PumpStatus = withContext(Dispatchers.IO) {
        val query = buildString {
            append("status?fresh=").append(if (fresh) 1 else 0)
            if (commandId != null) append("&commandId=").append(commandId)
        }
        val result = request(query).getJSONObject("result")
        val dp = result.optJSONArray("status").platformObjects().associate { it.getString("code") to it.opt("value") }
        fun number(key: String) = dp[key]?.toString()?.toDoubleOrNull()?.takeIf { it.isFinite() }
        fun temperature(key: String) = number(key)?.div(10)
        val mode = dp["mode"]?.toString().orEmpty()
        val command = result.optJSONObject("command") ?: result.optJSONObject("lastCommand")
        PumpStatus(
            online = result.optBoolean("online"),
            power = dp["switch"] as? Boolean,
            mode = mode,
            // 控制和服务端确认均针对 temp_set，制冷独立读数只作为诊断项展示。
            target = number("temp_set")?.toInt(),
            tankTarget = number("SET_TANK_TEMP")?.toInt(),
            water = temperature("WATER_BACK_TEMP"),
            outlet = temperature("WATER_OUT_TEMP"),
            outdoor = temperature("OUT_TEMP"),
            voltage = number("ACIN_VOL"),
            current = number("RUN_CURRENT")?.div(10),
            frequency = number("RUN_FREQUENT"),
            targetFrequency = number("TRAGE_FREQUENT"),
            defrost = dp["RUN_MODE"]?.toString() in setOf("4", "defrost"),
            fault = number("fault_num")?.toInt(),
            protection = number("pro_flag1")?.toInt() ?: 0,
            sensors = linkedMapOf(
                "制冷设温" to number("SET_COOL_TEMP"),
                "水箱温度" to temperature("WATER_TANK_TEMP"), "模块温度" to number("IPM_TEMP"),
                "排气温度" to temperature("SYS_PQ_TEMP"), "回气温度" to temperature("SYS_BACK_TEMP"),
                "盘管温度" to temperature("SYS_JIEL_TEMP"), "母线电压" to number("DCBUS_VOL"),
            ),
            updated = result.optString("lastStatusAt"),
            source = result.optString("source"),
            commandState = command?.takeIf { commandId != null && it.optString("commandId") == commandId }
                ?.optString("state"),
        )
    }

    suspend fun control(command: PumpCommand): String {
        val commands = JSONArray()
        fun add(code: String, value: Any) {
            commands.put(JSONObject().put("code", code).put("value", value))
        }
        when (command) {
            is PumpCommand.Power -> add("switch", command.on)
            is PumpCommand.Mode -> add("mode", if (command.heat) "heating" else "cold")
            is PumpCommand.Targets -> {
                command.water?.let { add("temp_set", it) }
                command.tank?.let { add("SET_TANK_TEMP", it) }
            }
        }
        return request("control", JSONObject().put("commands", commands))
            .getString("commandId").also { check(it.isNotBlank()) }
    }

    suspend fun health(): PumpHealth {
        val data = request("health").getJSONObject("result")
        return PumpHealth(
            data.optBoolean("apiConfigured") && data.optBoolean("deviceConfigured"),
            data.optJSONObject("messageConnection")?.optBoolean("connected") == true,
            if (data.isNull("lastCloudSyncAt")) "" else data.optString("lastCloudSyncAt"),
        )
    }

    suspend fun today(): PumpEnergy {
        val data = request("energy-stats").getJSONObject("result")
        return PumpEnergy("今天", data.getDouble("dailyConsumption"), data.getDouble("estimatedCost"))
    }

    suspend fun week() = request("energy-weekly").getJSONArray("result").platformObjects().map {
        PumpEnergy(it.getString("date"), it.getDouble("energy"), it.getDouble("cost"))
    }

    suspend fun history() = request("chart-data").getJSONArray("result").platformObjects().map {
        PumpSample(it.getString("time"), it.optDouble("temp").takeIf(Double::isFinite), it.optDouble("power").takeIf(Double::isFinite))
    }

    suspend fun schedule(): PumpSchedule {
        val data = request("automation").getJSONObject("automation")
        val smart = data.optJSONObject("smartSchedule")
        val heat = data.optJSONObject("heatSchedule")
        return PumpSchedule(
            smart = smart?.optBoolean("enabled") == true,
            valley = smart?.optInt("valleyTemp", 50) ?: 50,
            peak = smart?.optInt("peakTemp", 45) ?: 45,
            timed = heat?.optBoolean("enabled") == true,
            baseline = heat?.optInt("defaultTemp", 35) ?: 35,
            periods = heat?.optJSONArray("periods").platformObjects().map {
                PumpPeriod(it.optString("id"), it.getString("startTime"), it.getString("endTime"), it.getInt("targetTemp"))
            },
        )
    }

    suspend fun save(schedule: PumpSchedule): Boolean {
        val smart = JSONObject().put("enabled", schedule.smart)
            .put("valleyTemp", schedule.valley).put("peakTemp", schedule.peak)
        val periods = JSONArray()
        schedule.periods.forEach {
            periods.put(JSONObject().put("id", it.id).put("startTime", it.start)
                .put("endTime", it.end).put("targetTemp", it.target))
        }
        val heat = JSONObject().put("enabled", schedule.timed)
            .put("defaultTemp", schedule.baseline).put("periods", periods)
        val body = JSONObject().put("smartSchedule", smart).put("heatSchedule", heat)
        return request("automation", body).optJSONObject("automationRun")?.optBoolean("success") == true
    }
}
