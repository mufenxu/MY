package cn.pxyb.mycontrol.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 阿里云容器镜像仓库（ACR）域数据访问：镜像目录、批量删除与清理计划。
 */
class RegistryRepository internal constructor(private val http: PlatformHttpClient) {

    suspend fun images(refresh: Boolean = false): AcrImageCatalog = withContext(Dispatchers.IO) {
        val path = if (refresh) "$ACR_IMAGES_PATH?refresh=1" else ACR_IMAGES_PATH
        parseAcrImageCatalog(http.execute(path, timeoutSeconds = 45).json)
    }

    suspend fun deleteImages(tags: List<String>): AcrImageMutation = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("confirm", true)
            .put("tags", JSONArray().apply { tags.forEach { put(it) } })
        parseAcrImageMutation(http.execute("$ACR_IMAGES_PATH/delete", "POST", body, timeoutSeconds = 180).json)
    }

    suspend fun pruneImages(
        keep: Int,
        prefixes: List<String> = emptyList(),
        includeUnknown: Boolean = false,
        dryRun: Boolean = true,
    ): AcrImageMutation = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("keep", keep)
            .put("includeUnknown", includeUnknown)
            .put("dryRun", dryRun)
            .put("confirm", !dryRun)
        if (prefixes.isNotEmpty()) {
            body.put("prefixes", JSONArray().apply { prefixes.forEach { put(it) } })
        }
        parseAcrImageMutation(http.execute("$ACR_IMAGES_PATH/prune", "POST", body, timeoutSeconds = 180).json)
    }

    private companion object {
        const val ACR_IMAGES_PATH = "/api/acr/images"
    }
}

internal fun parseAcrImageCatalog(json: JSONObject): AcrImageCatalog {
    val timeline = json.optJSONObject("commitTimeline") ?: JSONObject()
    val limits = json.optJSONObject("limits") ?: JSONObject()
    return AcrImageCatalog(
        repository = json.optString("repository"),
        registry = json.optString("registry"),
        tagCount = json.optInt("tagCount"),
        credentialsConfigured = json.optBoolean("credentialsConfigured"),
        canDelete = json.optBoolean("canDelete"),
        timelineAvailable = timeline.optBoolean("available"),
        unknownTimelineTags = timeline.optInt("unknownTags"),
        protectedTags = json.optJSONArray("protectedTags").platformObjects().map { item ->
            AcrProtectedTag(
                tag = item.optString("tag"),
                reason = item.optString("reason", "protected"),
                digest = item.nullableString("digest"),
            )
        },
        groups = json.optJSONArray("groups").platformObjects().map { group ->
            AcrImageGroup(
                prefix = group.optString("prefix"),
                tags = group.optJSONArray("tags").platformObjects().map { item ->
                    AcrImageTag(
                        tag = item.optString("tag"),
                        revision = item.nullableString("revision"),
                        createdAt = item.nullableString("createdAt"),
                    )
                },
            )
        },
        otherTags = json.optJSONArray("otherTags").toStringList(),
        maxBatch = limits.optInt("maxBatch", 60),
        fetchedAt = json.nullableString("fetchedAt"),
    )
}

internal fun parseAcrImageMutation(json: JSONObject): AcrImageMutation = AcrImageMutation(
    deleted = json.optJSONArray("deleted").toAcrOutcomes(),
    skipped = json.optJSONArray("skipped").toAcrOutcomes(),
    failed = json.optJSONArray("failed").toAcrOutcomes(),
    plan = json.optJSONArray("plan").toAcrPlannedTags(),
    planned = json.optInt("planned"),
    remaining = json.optInt("remaining"),
)

private fun JSONArray?.toAcrPlannedTags(): List<AcrPlannedTag> = platformObjects().map { item ->
    AcrPlannedTag(
        tag = item.optString("tag"),
        prefix = item.nullableString("prefix"),
        createdAt = item.nullableString("createdAt"),
    )
}

private fun JSONArray?.toAcrOutcomes(): List<AcrImageOutcome> = platformObjects().map { item ->
    AcrImageOutcome(
        tag = item.optString("tag"),
        digest = item.nullableString("digest"),
        reason = item.nullableString("reason"),
    )
}
