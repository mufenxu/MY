package cn.pxyb.mycontrol.data

import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * 平台数据层共享的 org.json 解析辅助与 URL 路径段编码工具。
 */
internal fun JSONArray?.platformObjects(): List<JSONObject> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) optJSONObject(index)?.let(::add)
    }
}

internal fun JSONArray?.toInts(): List<Int> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) optInt(index).takeIf { it > 0 }?.let(::add)
    }
}

internal fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) optString(index).takeIf { it.isNotBlank() }?.let(::add)
    }
}

internal fun JSONObject.nullableString(key: String): String? =
    takeIf { has(key) && !isNull(key) }?.optString(key)?.takeIf { it.isNotBlank() }

internal fun JSONObject.nullableInt(key: String): Int? =
    takeIf { has(key) && !isNull(key) }?.optInt(key)

internal fun JSONObject.displayString(key: String): String? = opt(key)
    ?.takeUnless { it == JSONObject.NULL }
    ?.toString()
    ?.trim()
    ?.takeIf { it.isNotBlank() }

internal fun JSONObject.optionalInt(key: String): Int? = opt(key)
    ?.takeUnless { it == JSONObject.NULL }
    ?.toString()
    ?.toIntOrNull()

internal fun JSONObject.optLongOrNull(key: String): Long? =
    takeIf { has(key) && !isNull(key) }?.optLong(key)?.takeIf { it != 0L }

internal fun JSONObject.optIntOrNull(key: String): Int? =
    takeIf { has(key) && !isNull(key) }?.optInt(key)

internal fun JSONObject.optDoubleOrNull(key: String): Double? =
    takeIf { has(key) && !isNull(key) }?.optDouble(key)?.takeIf { it.isFinite() }

internal fun encodePath(value: String): String =
    URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
