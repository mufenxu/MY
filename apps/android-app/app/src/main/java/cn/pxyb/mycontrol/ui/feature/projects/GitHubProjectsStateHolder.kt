package cn.pxyb.mycontrol.ui.feature.projects

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.data.GitHubProfileRecord
import cn.pxyb.mycontrol.data.GitHubReleaseRecord
import cn.pxyb.mycontrol.data.GitHubRepositoryRecord
import cn.pxyb.mycontrol.data.PlatformApi
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * GitHub 域的界面状态。
 *
 * 迁移自 [cn.pxyb.mycontrol.ui.AppUiState] 的 7 个平铺字段：仓库、账号资料与 Releases
 * 三份数据各自带「已加载」标记，切换仓库时靠 [releasesRepoFullName] 判断是否需要清空列表。
 */
@Immutable
data class GitHubProjectsUiState(
    val repositories: List<GitHubRepositoryRecord> = emptyList(),
    val repositoriesLoaded: Boolean = false,
    val profile: GitHubProfileRecord? = null,
    val profileLoaded: Boolean = false,
    val releases: List<GitHubReleaseRecord> = emptyList(),
    val releasesLoaded: Boolean = false,
    val releasesRepoFullName: String? = null,
    val repositoriesError: String? = null,
    val profileError: String? = null,
    val releasesError: String? = null,
    val visibilityBusy: Boolean = false,
    val releasesBusy: Boolean = false,
)

/**
 * 切到 [fullName] 这个仓库时的状态转移。
 *
 * 只有目标仓库与当前不同才清空列表：同一仓库下拉刷新时保留旧列表，
 * 避免界面在请求返回前闪成空白。
 */
internal fun GitHubProjectsUiState.switchingReleasesTo(fullName: String): GitHubProjectsUiState = copy(
    releases = if (releasesRepoFullName == fullName) releases else emptyList(),
    releasesLoaded = false,
    releasesRepoFullName = fullName,
    releasesError = null,
)

class GitHubProjectsStateHolder(
    parentScope: CoroutineScope,
    private val api: PlatformApi,
    private val canRequest: () -> Boolean,
    private val onError: (String?) -> Unit,
    private val onMessage: (String) -> Unit,
    private val confirmationMutex: Mutex,
    onSessionExpired: (String) -> Unit,
) : FeatureStateHolder<GitHubProjectsUiState>(parentScope, GitHubProjectsUiState(), onSessionExpired) {
    private var repositoriesJob: Job? = null
    private var profileJob: Job? = null
    private var releasesJob: Job? = null

    override fun clearPendingState(current: GitHubProjectsUiState): GitHubProjectsUiState =
        current.copy(visibilityBusy = false, releasesBusy = false)

    fun loadRepositories() {
        if (!canRequest() || repositoriesJob?.isActive == true) return
        repositoriesJob = scope.launch {
            mutableState.update { it.copy(repositoriesError = null, repositoriesLoaded = false) }
            runCatching { api.github.repositories() }
                .onSuccess { repositories ->
                    mutableState.update {
                        it.copy(repositories = repositories, repositoriesLoaded = true)
                    }
                }
                .onFailure { error ->
                    handleRequestFailure(error)
                    mutableState.update { it.copy(repositoriesError = error.message ?: "GitHub 仓库加载失败。") }
                }
        }
    }

    fun loadProfile() {
        if (!canRequest() || profileJob?.isActive == true) return
        profileJob = scope.launch {
            mutableState.update { it.copy(profileError = null, profileLoaded = false) }
            runCatching { api.github.profile() }
                .onSuccess { profile ->
                    mutableState.update { it.copy(profile = profile, profileLoaded = true) }
                }
                .onFailure { error ->
                    handleRequestFailure(error)
                    mutableState.update { it.copy(profileError = error.message ?: "GitHub 账号资料加载失败。") }
                }
        }
    }

    fun refresh() {
        loadProfile()
        loadRepositories()
    }

    /**
     * 加载某个仓库的 Releases。切换仓库时会先清空上一仓库的列表，
     * 重复加载同一仓库则保留现有内容直到新结果返回。
     */
    fun loadReleases(owner: String, repo: String) {
        if (!canRequest()) return
        val fullName = "$owner/$repo"
        releasesJob?.cancel()
        releasesJob = scope.launch {
            mutableState.update { it.switchingReleasesTo(fullName) }
            runCatching { api.github.releases(owner, repo) }
                .onSuccess { releases ->
                    mutableState.update {
                        it.copy(
                            releases = releases,
                            releasesLoaded = true,
                            releasesRepoFullName = fullName,
                        )
                    }
                }
                .onFailure { error ->
                    handleRequestFailure(error)
                    mutableState.update { it.copy(releasesError = error.message ?: "GitHub 发布记录加载失败。") }
                }
        }
    }

    fun updateVisibility(
        owner: String,
        repo: String,
        visibility: String,
        confirmation: suspend () -> Boolean,
    ) {
        if (!canRequest()) return
        val current = mutableState.value
        if (current.visibilityBusy || current.releasesBusy) {
            onError("相关操作正在进行，请稍后重试。")
            return
        }
        scope.launch {
            mutableState.update { it.copy(visibilityBusy = true) }
            try {
                val confirmed = confirmationMutex.withLock { confirmation() }
                if (!confirmed) return@launch
                api.github.updateVisibility(owner, repo, visibility)
                onMessage("仓库可见性已更新。")
                loadRepositories()
            } catch (error: Throwable) {
                handleRequestFailure(error)
                onError(error.message ?: "操作失败，请稍后重试。")
            } finally {
                mutableState.update { it.copy(visibilityBusy = false) }
            }
        }
    }

    fun createRelease(
        owner: String,
        repo: String,
        tag: String,
        name: String,
        body: String,
        draft: Boolean,
        prerelease: Boolean,
        confirmation: suspend () -> Boolean,
    ) {
        if (!canRequest()) return
        val current = mutableState.value
        if (current.releasesBusy || current.visibilityBusy) {
            onError("相关操作正在进行，请稍后重试。")
            return
        }
        scope.launch {
            mutableState.update { it.copy(releasesBusy = true) }
            try {
                val confirmed = confirmationMutex.withLock { confirmation() }
                if (!confirmed) return@launch
                api.github.createRelease(owner, repo, tag, name, body, draft, prerelease)
                mutableState.update { it.copy(releasesBusy = false) }
                onMessage("Release 已创建。")
                loadReleases(owner, repo)
            } catch (error: Throwable) {
                handleRequestFailure(error)
                onError(error.message ?: "操作失败，请稍后重试。")
            } finally {
                mutableState.update { it.copy(releasesBusy = false) }
            }
        }
    }
}
