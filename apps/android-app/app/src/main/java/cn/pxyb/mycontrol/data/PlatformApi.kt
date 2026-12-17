package cn.pxyb.mycontrol.data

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
    internal val heatPump = HeatPumpRepository(http)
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
}
