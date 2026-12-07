package cn.pxyb.mycontrol.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Android 发布中心域数据访问：版本列表、草稿保存与构建触发。
 */
class AndroidReleaseRepository internal constructor(private val http: PlatformHttpClient) {

    suspend fun catalog(): AndroidReleaseCatalog = withContext(Dispatchers.IO) {
        parseAndroidReleaseCatalog(http.execute("/api/android-releases").json)
    }

    suspend fun saveDraft(versionName: String, notes: String): AndroidReleaseDraft =
        withContext(Dispatchers.IO) {
            http.execute(
                "/api/android-releases/draft",
                "PUT",
                JSONObject()
                    .put("versionName", versionName)
                    .put("notes", notes),
            ).json.toAndroidReleaseDraft()
        }

    suspend fun dispatchBuild(): AndroidReleaseDispatchResult = withContext(Dispatchers.IO) {
        val json = http.execute("/api/android-releases/build", "POST", JSONObject()).json
        AndroidReleaseDispatchResult(
            dispatched = json.optBoolean("dispatched"),
            workflow = json.optString("workflow"),
            ref = json.optString("ref"),
        )
    }
}

internal fun parseAndroidReleaseCatalog(json: JSONObject): AndroidReleaseCatalog {
    val releases = json.optJSONArray("releases").platformObjects().map { it.toAndroidReleaseRecord() }
    return AndroidReleaseCatalog(
        draft = json.optJSONObject("draft")?.toAndroidReleaseDraft(),
        releases = releases,
        latest = json.optJSONObject("latest")?.toAndroidReleaseRecord(),
        buildInProgress = json.optBoolean("buildInProgress"),
    )
}

private fun JSONObject.toAndroidReleaseDraft(): AndroidReleaseDraft = AndroidReleaseDraft(
    id = optString("id"),
    versionName = optString("versionName"),
    versionCode = optInt("versionCode"),
    tag = optString("tag"),
    notes = optString("notes"),
    createdAt = nullableString("createdAt"),
    updatedAt = nullableString("updatedAt"),
)

private fun JSONObject.toAndroidReleaseRecord(): AndroidReleaseRecord = AndroidReleaseRecord(
    id = optString("id"),
    versionName = optString("versionName"),
    versionCode = optInt("versionCode"),
    tag = optString("tag"),
    apkUrl = nullableString("apkUrl"),
    fallbackApkUrl = nullableString("fallbackApkUrl"),
    sha256 = nullableString("sha256"),
    apkSize = optLong("apkSize"),
    releaseUrl = nullableString("releaseUrl"),
    publishedAt = nullableString("publishedAt"),
    notes = optString("notes"),
    installable = optBoolean("installable"),
)
