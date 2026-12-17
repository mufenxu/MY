package cn.pxyb.mycontrol.ui.feature.pickup

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class PickupShelfLayout(
    val rows: Int,
    val columns: Int,
    val walls: List<List<Offset>>,
    val regions: List<PickupShelfRegion>,
)

internal data class PickupShelfRegion(
    val id: String,
    val code: String,
    val name: String,
    val kind: PickupShelfKind,
    val minRow: Int,
    val maxRow: Int,
    val minColumn: Int,
    val maxColumn: Int,
)

internal enum class PickupShelfKind(val label: String, val marker: String) {
    Shelf("货架", ""),
    Door("大门", ""),
    Counter("出库点", "出"),
    Desk("前台", "台"),
}

@Composable
internal fun rememberPickupShelfLayouts(): State<Map<Int, PickupShelfLayout>?> {
    val context = LocalContext.current
    return produceState(initialValue = null, context) {
        value = withContext(Dispatchers.IO) {
            try {
                readPickupShelfLayouts(context)
            } catch (_: IOException) {
                emptyMap()
            } catch (_: JSONException) {
                emptyMap()
            }
        }
    }
}

private fun readPickupShelfLayouts(context: Context): Map<Int, PickupShelfLayout> {
    // 河地大几何地图公开货架数据 https://map.hgu.life/api/station.php?action=shelves
    val raw = context.assets.open("pickup-shelves.json").bufferedReader().use { it.readText() }
    return parsePickupShelfLayoutsJson(raw)
}

internal fun parsePickupShelfLayoutsJson(rawJson: String): Map<Int, PickupShelfLayout> {
    val json = JSONObject(rawJson)
    return json.keys().asSequence().associate { id ->
        val layout = json.getJSONObject(id)
        val walls = layout.getJSONArray("wall")
        val regions = layout.getJSONArray("regions")
        id.toInt() to PickupShelfLayout(
            rows = layout.getInt("rows"),
            columns = layout.getInt("cols"),
            walls = List(walls.length()) { index -> walls.getJSONArray(index).gridPoints() },
            regions = List(regions.length()) { index -> regions.getJSONObject(index).toShelfRegion() },
        )
    }
}

// 来源数组顺序为 [行, 列]，绘制坐标按 (列, 行) 保存。当前各标记的格子都组成矩形。
private fun JSONArray.gridPoints(): List<Offset> = List(length()) { index ->
    val point = getJSONArray(index)
    Offset(point.getInt(1).toFloat(), point.getInt(0).toFloat())
}

private fun JSONObject.toShelfRegion(): PickupShelfRegion {
    val cells = getJSONArray("cells").gridPoints()
    return PickupShelfRegion(
        id = getString("id"),
        code = getString("code"),
        name = getString("name"),
        kind = when (getString("kind")) {
            "shelf" -> PickupShelfKind.Shelf
            "door" -> PickupShelfKind.Door
            "counter" -> PickupShelfKind.Counter
            else -> PickupShelfKind.Desk
        },
        minRow = cells.minOf { it.y }.toInt(),
        maxRow = cells.maxOf { it.y }.toInt() + 1,
        minColumn = cells.minOf { it.x }.toInt(),
        maxColumn = cells.maxOf { it.x }.toInt() + 1,
    )
}
