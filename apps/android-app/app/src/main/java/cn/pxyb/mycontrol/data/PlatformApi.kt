package cn.pxyb.mycontrol.data

import org.json.JSONObject

/**
 * 平台 API 纯网关：统一装配 HTTP 通道与各业务域 Repository，
 * 不再直接承载具体业务接口实现与 JSON 解析逻辑。
 */
class PlatformApi(
    private val sessionStore: SessionStore,
    private val snapshotStore: ResponseSnapshotStore,
) {
    fun setAccount(username: String?) {
        snapshotStore.setAccount(username)
    }

    internal val http = PlatformHttpClient(sessionStore, snapshotStore)
    val auth = PlatformAuthRepository(http, sessionStore, snapshotStore)
    val campus = CampusRepository(http)
    val iot = IotRepository(http)
    val operations = OperationsRepository(http)
    val unicom = UnicomRepository(http)
    val notifications = NotificationRepository(http)
    val releases = AndroidReleaseRepository(http)
    val registry = RegistryRepository(http)
    val github = GitHubRepository(http)
    val workspace = WorkspaceRepository(http)

    suspend fun isOffline(): Boolean = http.isOffline()
    suspend fun cachedAtMillis(): Long? = http.cachedAtMillis()

    suspend fun <T> withRequestMetadata(allowCache: Boolean = true, block: suspend () -> T): PlatformResult<T> =
        http.withRequestMetadata(allowCache, block)

    suspend fun <T> withCachedResponses(block: suspend () -> T): PlatformResult<T> =
        http.withCachedResponses(block)

    suspend fun externalApplications(): List<ExternalApplication> = workspace.externalApplications()

    suspend fun parseMediaDownload(shareText: String): MediaDownloadTarget = workspace.parseMediaDownload(shareText)

    suspend fun launchExternalApplication(id: String): ExternalApplicationLaunch =
        workspace.launchExternalApplication(id)

    suspend fun todos(): TodoSnapshot = workspace.todos()

    suspend fun mutateTodos(revision: Int, mutations: List<TodoMutation>): TodoSnapshot =
        workspace.mutateTodos(revision, mutations)

    suspend fun dailyNews(): DailyNews = workspace.dailyNews()

    suspend fun resourceExpiries(): List<ResourceExpiry> = workspace.resourceExpiries()

    suspend fun appNotifications(
        limit: Int = 50,
        cursor: String? = null,
        unreadOnly: Boolean = false,
    ): AppNotificationPage = notifications.list(limit, cursor, unreadOnly)

    suspend fun allAppNotifications(maxItems: Int = 200): List<AppAlertRecord> =
        notifications.listAll(maxItems)

    suspend fun markAppNotificationRead(id: String) = notifications.markRead(id)

    suspend fun markAppNotificationUnread(id: String) = notifications.markUnread(id)

    suspend fun snoozeAppNotification(id: String, snoozedUntilMillis: Long) =
        notifications.snooze(id, snoozedUntilMillis)

    suspend fun archiveAppNotification(id: String) = notifications.archive(id)

    suspend fun markAllAppNotificationsRead() = notifications.markAllRead()

    suspend fun clearReadAppNotifications() = notifications.clearRead()

    suspend fun appNotificationPreference(): AppNotificationPreference = notifications.preference()

    suspend fun saveAppNotificationPreference(preference: AppNotificationPreference) =
        notifications.savePreference(preference)

    suspend fun registerAppDevice(installationId: String) = notifications.registerDevice(installationId)

    suspend fun androidReleases(): AndroidReleaseCatalog = releases.catalog()

    suspend fun saveAndroidReleaseDraft(versionName: String, notes: String): AndroidReleaseDraft =
        releases.saveDraft(versionName, notes)

    suspend fun dispatchAndroidBuild(): AndroidReleaseDispatchResult = releases.dispatchBuild()

    suspend fun acrImages(refresh: Boolean = false): AcrImageCatalog = registry.images(refresh)

    suspend fun deleteAcrImages(tags: List<String>): AcrImageMutation = registry.deleteImages(tags)

    suspend fun pruneAcrImages(
        keep: Int,
        prefixes: List<String> = emptyList(),
        includeUnknown: Boolean = false,
        dryRun: Boolean = true,
    ): AcrImageMutation = registry.pruneImages(keep, prefixes, includeUnknown, dryRun)

    suspend fun githubRepositories(): List<GitHubRepositoryRecord> = github.repositories()

    suspend fun githubProfile(): GitHubProfileRecord? = github.profile()

    suspend fun updateGitHubVisibility(
        owner: String,
        repo: String,
        visibility: String,
    ): GitHubRepositoryRecord = github.updateVisibility(owner, repo, visibility)

    suspend fun githubReleases(owner: String, repo: String): List<GitHubReleaseRecord> =
        github.releases(owner, repo)

    suspend fun createGitHubRelease(
        owner: String,
        repo: String,
        tag: String,
        name: String,
        body: String,
        draft: Boolean,
        prerelease: Boolean,
    ): GitHubReleaseRecord = github.createRelease(owner, repo, tag, name, body, draft, prerelease)

    suspend fun assistantChat(
        messages: List<AssistantChatTurn>,
        context: JSONObject,
        onDelta: (String) -> Unit,
    ): AssistantChatReply = workspace.assistantChat(messages, context, onDelta)

    suspend fun googleAccounts(): GoogleAccountSnapshot = workspace.googleAccounts()

    suspend fun replaceGoogleAccounts(
        accounts: List<GoogleAccountRecord>,
        revision: Int,
    ): GoogleAccountSnapshot = workspace.replaceGoogleAccounts(accounts, revision)

    suspend fun authenticatorVault(path: String = "", method: String = "GET", body: JSONObject? = null): JSONObject =
        workspace.authenticatorVault(path, method, body)
}
