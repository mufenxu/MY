package cn.pxyb.mycontrol.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * GitHub 项目管理域数据访问：仓库列表、账号资料、可见性切换与 Release 管理。
 */
class GitHubRepository internal constructor(private val http: PlatformHttpClient) {

    suspend fun repositories(): List<GitHubRepositoryRecord> = withContext(Dispatchers.IO) {
        http.execute("/apps/core/api/ct8/repos").json
            .optJSONArray("repositories")
            .platformObjects()
            .map { it.toGitHubRepositoryRecord() }
    }

    suspend fun profile(): GitHubProfileRecord? = withContext(Dispatchers.IO) {
        http.execute("/apps/core/api/ct8/profile").json
            .optJSONObject("profile")
            ?.toGitHubProfileRecord()
    }

    suspend fun updateVisibility(
        owner: String,
        repo: String,
        visibility: String,
    ): GitHubRepositoryRecord = withContext(Dispatchers.IO) {
        val body = JSONObject().put("visibility", visibility)
        val repository = http.execute(
            "/apps/core/api/ct8/repos/${encodePath(owner)}/${encodePath(repo)}/visibility",
            "PATCH",
            body,
        ).json.optJSONObject("repository")
        repository?.toGitHubRepositoryRecord()
            ?: throw ApiException("服务器未返回更新后的仓库信息。", 502, "INVALID_RESPONSE")
    }

    suspend fun releases(owner: String, repo: String): List<GitHubReleaseRecord> = withContext(Dispatchers.IO) {
        http.execute("/apps/core/api/ct8/repos/${encodePath(owner)}/${encodePath(repo)}/releases").json
            .optJSONArray("releases")
            .platformObjects()
            .map { it.toGitHubReleaseRecord() }
    }

    suspend fun createRelease(
        owner: String,
        repo: String,
        tag: String,
        name: String,
        body: String,
        draft: Boolean,
        prerelease: Boolean,
    ): GitHubReleaseRecord = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("tag", tag)
            .put("name", name)
            .put("body", body)
            .put("draft", draft)
            .put("prerelease", prerelease)
        val release = http.execute(
            "/apps/core/api/ct8/repos/${encodePath(owner)}/${encodePath(repo)}/releases",
            "POST",
            payload,
        ).json.optJSONObject("release")
        release?.toGitHubReleaseRecord()
            ?: throw ApiException("服务器未返回新建的发行版本。", 502, "INVALID_RESPONSE")
    }
}

internal fun JSONObject.toGitHubRepositoryRecord(): GitHubRepositoryRecord = GitHubRepositoryRecord(
    name = optString("name"),
    fullName = optString("full_name", optString("fullName", optString("name"))),
    description = nullableString("description"),
    visibility = optString("visibility", if (optBoolean("private")) "private" else "public"),
    isPrivate = optBoolean("private"),
    htmlUrl = nullableString("html_url") ?: nullableString("htmlUrl"),
    language = nullableString("language"),
    defaultBranch = nullableString("default_branch") ?: nullableString("defaultBranch"),
    updatedAt = nullableString("updated_at") ?: nullableString("updatedAt"),
    starCount = optInt("stargazers_count", 0),
    forkCount = optInt("forks_count", 0),
    fork = optBoolean("fork"),
    archived = optBoolean("archived"),
)

internal fun JSONObject.toGitHubProfileRecord(): GitHubProfileRecord = GitHubProfileRecord(
    login = optString("login"),
    name = nullableString("name"),
    avatarUrl = nullableString("avatar_url") ?: nullableString("avatarUrl"),
    htmlUrl = nullableString("html_url") ?: nullableString("htmlUrl"),
    bio = nullableString("bio"),
    publicRepos = nullableInt("public_repos"),
    followers = nullableInt("followers"),
    following = nullableInt("following"),
)

internal fun JSONObject.toGitHubReleaseRecord(): GitHubReleaseRecord = GitHubReleaseRecord(
    tagName = optString("tag_name"),
    name = nullableString("name"),
    body = nullableString("body"),
    draft = optBoolean("draft"),
    prerelease = optBoolean("prerelease"),
    publishedAt = nullableString("published_at") ?: nullableString("created_at"),
    htmlUrl = nullableString("html_url"),
    targetCommitish = nullableString("target_commitish"),
    assetsCount = optInt("assets_count", 0),
)
