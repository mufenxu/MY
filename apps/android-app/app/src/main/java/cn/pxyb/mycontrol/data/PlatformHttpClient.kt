package cn.pxyb.mycontrol.data

import cn.pxyb.mycontrol.BuildConfig
import cn.pxyb.mycontrol.core.network.HttpClientProvider
import java.io.IOException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

data class PlatformResult<T>(
    val value: T,
    val fromCache: Boolean,
    val cachedAtMillis: Long?,
)

internal class PlatformResponse(val json: JSONObject, val jsonArray: JSONArray, val cookie: String?)

internal fun decodePlatformJson(raw: String): Pair<JSONObject, JSONArray> {
    try {
        val tokenizer = JSONTokener(raw)
        val value = tokenizer.nextValue()
        require(tokenizer.nextClean() == '\u0000')
        return when (value) {
            is JSONObject -> value to JSONArray()
            is JSONArray -> JSONObject() to value
            else -> throw IllegalArgumentException()
        }
    } catch (_: Exception) {
        throw ApiException("服务器返回的数据格式异常，请稍后重试。", 502, "INVALID_RESPONSE")
    }
}

internal class PlatformHttpClient(
    private val sessionStore: SessionStore,
    private val snapshotStore: ResponseSnapshotStore,
) {
    private val client = HttpClientProvider.client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        // 带登录 Cookie/DPoP 的业务响应走 ResponseSnapshotStore 加密快照，绝不落明文 OkHttp 磁盘缓存。
        .cache(null)
        .build()
    private val inFlightScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightGets = ConcurrentHashMap<String, InFlightGet>()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val baseUrl = BuildConfig.PLATFORM_BASE_URL.toHttpUrl()
    private var pendingRegistration: DeviceRegistration? = null

    suspend fun beginDeviceRegistration() {
        DeviceProof.delete(pendingRegistration?.alias)
        pendingRegistration = null
        val challenge = execute("/api/auth/device/challenge", "POST", JSONObject(), authenticated = false).json
        pendingRegistration = DeviceProof.createRegistration(challenge)
    }

    fun deviceRegistration(): DeviceRegistration = pendingRegistration
        ?: throw ApiException("设备注册已过期，请重新登录。", 401, "DEVICE_REGISTRATION_MISSING")

    fun finishDeviceRegistration(alias: String, discard: Boolean = false) {
        if (pendingRegistration?.alias == alias) pendingRegistration = null
        if (discard) DeviceProof.delete(alias)
    }

    suspend fun isOffline(): Boolean = currentCoroutineContext()[RequestBatch]?.cachedAtMillis != null

    suspend fun cachedAtMillis(): Long? = currentCoroutineContext()[RequestBatch]?.cachedAtMillis

    suspend fun currentSession(): SessionRequest {
        val batch = currentCoroutineContext()[RequestBatch]
        return sessionStore.withRequestSession(batch?.session) { sessionStore.captureRequestSession() }
    }

    private suspend fun freshSession(session: SessionRequest): SessionRequest = refreshMutex.withLock {
        val current = sessionStore.withRequestSession(session) { sessionStore.captureRequestSession() }
        val credentials = current.credentials ?: throw ApiException("请先解锁应用。", 401, "UNAUTHORIZED")
        if (credentials.accessExpiresAtMillis > System.currentTimeMillis() + 60_000) return@withLock current
        try {
            // 换发一旦发出就要走完并落盘，不能随发起它的页面协程一起取消：
            // 否则服务端可能已经换发而本机还留着旧令牌，下次刷新会被判定为重用并吊销整个会话。
            withContext(NonCancellable) {
                val response = execute("/api/auth/native/refresh", "POST",
                    JSONObject().put("refreshToken", credentials.refreshToken), authenticated = false,
                    deviceKeyAlias = credentials.deviceKeyAlias, sessionGuard = current)
                val updated = response.json.getJSONObject("session")
                require(updated.optBoolean("deviceBound"))
                val accessExpiresAt = Instant.parse(updated.getString("accessExpiresAt")).toEpochMilli()
                require(accessExpiresAt > System.currentTimeMillis())
                val refreshToken = updated.getString("refreshToken")
                require(refreshToken.isNotBlank() && refreshToken != credentials.refreshToken)
                sessionStore.rotateCredentials(current, SessionCredentials(
                    requireNotNull(response.cookie), refreshToken, accessExpiresAt, credentials.deviceKeyAlias))
                sessionStore.captureRequestSession()
            }
        } catch (error: Exception) {
            // 断网、超时、网关重启、限流都不代表会话失效：保留凭据，下一次请求再刷新。
            if (refreshFailureEndsSession(error)) runCatching { invalidateSession(current) }
            throw error
        }
    }

    suspend fun invalidateSession(session: SessionRequest) {
        val endedGeneration = sessionStore.clearRequestSession(session)
        currentCoroutineContext()[RequestBatch]?.endedGeneration = endedGeneration
    }

    suspend fun <T> withRequestMetadata(
        allowCache: Boolean = true,
        block: suspend () -> T,
    ): PlatformResult<T> {
        val batch = RequestBatch(sessionStore.captureRequestSession(), allowCache)
        return withContext(batch) {
            val value = block()
            sessionStore.withRequestSession(batch.session, batch.endedGeneration) {
                PlatformResult(value, batch.cachedAtMillis != null, batch.cachedAtMillis)
            }
        }
    }

    suspend fun <T> withCachedResponses(block: suspend () -> T): PlatformResult<T> {
        val batch = RequestBatch(sessionStore.captureRequestSession(), allowCache = true, cacheOnly = true)
        return withContext(Dispatchers.IO + batch) {
            val value = block()
            sessionStore.withRequestSession(batch.session) {
                PlatformResult(value, batch.cachedAtMillis != null, batch.cachedAtMillis)
            }
        }
    }

    suspend fun execute(
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        authenticated: Boolean = true,
        timeoutSeconds: Long = 30,
        cookieOverride: String? = null,
        deviceKeyAlias: String? = null,
        sessionGuard: SessionRequest? = null,
        onAssistantDelta: ((String) -> Unit)? = null,
    ): PlatformResponse {
        try { RuntimeSecurity.requireSafeEnvironment() } catch (error: ApiException) {
            sessionStore.clear()
            throw error
        }
        val batch = currentCoroutineContext()[RequestBatch]
        if (batch?.cacheOnly == true) {
            // 预览只读展示数据；不得触发令牌刷新、鉴权判断或任何写请求。
            return sessionStore.withRequestSession(batch.session) {
                if (!authenticated || method != "GET" || path !in CACHEABLE_PATHS || path == "/api/auth/status") {
                    throw IOException("此数据不支持缓存预览。")
                }
                val snapshot = snapshotStore.read(path, scope = batch.session.accountScope)
                    ?: throw IOException("暂无有效缓存。")
                val (json, array) = decodePlatformJson(snapshot.body)
                batch.recordCache(snapshot.savedAtMillis)
                PlatformResponse(json, array, null)
            }
        }
        val cacheable = authenticated && method == "GET" &&
            (
                path in CACHEABLE_PATHS ||
                    path.startsWith(CAMPUS_LIBRARY_SEAT_OVERVIEW_PATH) ||
                    path.startsWith(CAMPUS_LIBRARY_SEAT_AREAS_PATH) ||
                    path.startsWith(CAMPUS_LIBRARY_SEAT_SEATS_PATH) ||
                    path.startsWith(CAMPUS_LIBRARY_SEAT_TIMELINE_PATH) ||
                    path.startsWith(CAMPUS_LIBRARY_SEAT_RESERVATIONS_PATH) ||
                    path.startsWith(CAMPUS_LIBRARY_SEAT_BREACHES_PATH) ||
                    path.startsWith(CAMPUS_LIBRARY_SEAT_DOOR_LOGS_PATH) ||
                    path.startsWith(CAMPUS_LIBRARY_SEAT_CURRENT_USE_PATH) ||
                    path.startsWith(CAMPUS_LIBRARY_SEAT_WAITLISTS_PATH) ||
                    path.startsWith("/apps/iot/api/devices/") && path.endsWith("/insights?range=24h")
                )
        val session = if (authenticated) {
            val requested = currentSession()
            val fresh = try {
                freshSession(requested)
            } catch (error: IOException) {
                // 断网时令牌换不了，但会话还在：和请求本身发不出去时一样，回落到本机快照。
                return sessionStore.withRequestSession(requested) {
                    if (!cacheable || batch?.allowCache == false) throw error
                    val snapshot = snapshotStore.read(path, scope = requested.accountScope) ?: throw error
                    val (json, array) = decodePlatformJson(snapshot.body)
                    batch?.recordCache(snapshot.savedAtMillis)
                    PlatformResponse(json, array, null)
                }
            }
            fresh.takeIf { !it.cookie.isNullOrBlank() }
                ?: throw ApiException("登录会话已失效，请重新登录。", 401, "UNAUTHORIZED")
        } else sessionGuard
        require(path.startsWith('/') && !path.startsWith("//"))
        val url = requireNotNull(baseUrl.resolve(path))
        require(url.isHttps && url.host == baseUrl.host && url.port == baseUrl.port && url.username.isEmpty() && url.password.isEmpty())
        val bodyBytes = if (method == "GET" || method == "HEAD") ByteArray(0) else (body ?: JSONObject()).toString().toByteArray(Charsets.UTF_8)
        val cookie = cookieOverride ?: if (authenticated) session?.cookie else null
        val proofAlias = deviceKeyAlias ?: if (authenticated) session?.credentials?.deviceKeyAlias else pendingRegistration?.alias
        val requestClient = if (timeoutSeconds == 30L) client else client.newBuilder()
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .callTimeout(timeoutSeconds + 15, TimeUnit.SECONDS)
            .build()
        val allowCache = batch?.allowCache != false
        val canCoalesce = authenticated && method == "GET" && onAssistantDelta == null &&
            cookieOverride == null && deviceKeyAlias == null && session != null

        if (canCoalesce && session != null) {
            val key = "${session.generation}|${session.accountScope}|$path|$allowCache|$timeoutSeconds"
            val outcome = runCoalescedGet(key) {
                executeWithRetry(
                    path = path,
                    method = method,
                    url = url,
                    bodyBytes = bodyBytes,
                    cookie = cookie,
                    proofAlias = proofAlias,
                    session = session,
                    requestClient = requestClient,
                    cacheable = cacheable,
                    allowCache = allowCache,
                    batch = null,
                    onAssistantDelta = null,
                )
            }
            outcome.endedGeneration?.let { batch?.endedGeneration = it }
            outcome.cachedAtMillis?.let { batch?.recordCache(it) }
            return outcome.response
        }

        val outcome = executeWithRetry(
            path = path,
            method = method,
            url = url,
            bodyBytes = bodyBytes,
            cookie = cookie,
            proofAlias = proofAlias,
            session = session,
            requestClient = requestClient,
            cacheable = cacheable,
            allowCache = allowCache,
            batch = batch,
            onAssistantDelta = onAssistantDelta,
        )
        outcome.endedGeneration?.let { batch?.endedGeneration = it }
        outcome.cachedAtMillis?.let { batch?.recordCache(it) }
        return outcome.response
    }

    private suspend fun runCoalescedGet(
        key: String,
        producer: suspend () -> ExecutionOutcome,
    ): ExecutionOutcome {
        while (true) {
            val existing = inFlightGets[key]
            if (existing != null && existing.tryAcquire()) {
                return awaitInFlight(key, existing)
            }
            val created = InFlightGet(
                deferred = inFlightScope.async(start = CoroutineStart.LAZY) {
                    producer()
                },
            )
            if (inFlightGets.putIfAbsent(key, created) == null) {
                created.deferred.invokeOnCompletion {
                    inFlightGets.remove(key, created)
                }
                created.deferred.start()
                return awaitInFlight(key, created)
            }
        }
    }

    private suspend fun awaitInFlight(key: String, entry: InFlightGet): ExecutionOutcome {
        try {
            return entry.deferred.await()
        } catch (cancel: CancellationException) {
            if (entry.releaseAndCheckEmpty()) {
                inFlightGets.remove(key, entry)
                entry.deferred.cancel(cancel)
            }
            throw cancel
        }
    }

    private suspend fun executeWithRetry(
        path: String,
        method: String,
        url: okhttp3.HttpUrl,
        bodyBytes: ByteArray,
        cookie: String?,
        proofAlias: String?,
        session: SessionRequest?,
        requestClient: okhttp3.OkHttpClient,
        cacheable: Boolean,
        allowCache: Boolean,
        batch: RequestBatch?,
        onAssistantDelta: ((String) -> Unit)?,
    ): ExecutionOutcome {
        val maxRetries = if (isRetryableMethod(method) && onAssistantDelta == null) MAX_IDEMPOTENT_RETRIES else 0
        var attempt = 0
        while (true) {
            val attemptResult = executeOnce(
                path = path,
                method = method,
                url = url,
                bodyBytes = bodyBytes,
                cookie = cookie,
                proofAlias = proofAlias,
                session = session,
                requestClient = requestClient,
                cacheable = cacheable,
                batch = batch,
                onAssistantDelta = onAssistantDelta,
            )
            when (attemptResult) {
                is AttemptResult.Success -> return attemptResult.outcome
                is AttemptResult.RetryableHttpError -> {
                    if (attempt < maxRetries) {
                        delay(computeRetryDelayMillis(attempt, attemptResult.retryAfterHeader))
                        attempt += 1
                        continue
                    }
                    throw attemptResult.error
                }
                is AttemptResult.NetworkFailure -> {
                    if (attempt < maxRetries && isRetryableIoException(attemptResult.error)) {
                        delay(computeRetryDelayMillis(attempt))
                        attempt += 1
                        continue
                    }
                    // 重试耗尽后，幂等可缓存接口平滑回落至本机加密快照。
                    if (cacheable && allowCache) {
                        val cached = sessionStore.withRequestSession(session) {
                            snapshotStore.read(path, scope = session?.accountScope)?.let { snapshot ->
                                val (json, array) = decodePlatformJson(snapshot.body)
                                ExecutionOutcome(
                                    response = PlatformResponse(json, array, null),
                                    cachedAtMillis = snapshot.savedAtMillis,
                                )
                            }
                        }
                        if (cached != null) return cached
                    }
                    throw IOException(describeNetworkError(attemptResult.error), attemptResult.error)
                }
            }
        }
    }

    private suspend fun executeOnce(
        path: String,
        method: String,
        url: okhttp3.HttpUrl,
        bodyBytes: ByteArray,
        cookie: String?,
        proofAlias: String?,
        session: SessionRequest?,
        requestClient: okhttp3.OkHttpClient,
        cacheable: Boolean,
        batch: RequestBatch?,
        onAssistantDelta: ((String) -> Unit)?,
    ): AttemptResult {
        // 每次尝试都重新构建请求并重新签发 DPoP（含独立 jti/iat），防止重试被服务端判定为重放。
        val request = Request.Builder()
            .url(url)
            .header("Accept", if (onAssistantDelta == null) "application/json" else "text/event-stream, application/json")
            .header("User-Agent", "MY-Control-Android/${BuildConfig.VERSION_NAME}")
            .header("X-Platform-Device-Id", sessionStore.readOrCreateDeviceId())
        session?.let { request.tag(SessionRequest::class.java, it) }
        cookie?.let { request.header("Cookie", it) }
        proofAlias?.let { request.header("DPoP", DeviceProof.sign(it, method, url, bodyBytes, cookie)) }
        if (method != "GET") {
            request.header("X-Platform-Request", "console")
                .header("Origin", BuildConfig.PLATFORM_BASE_URL)
        }
        request.method(method, if (method == "GET" || method == "HEAD") null else bodyBytes.toRequestBody(jsonMediaType))

        return suspendCancellableCoroutine { continuation ->
            val call = requestClient.newCall(request.build())
            continuation.invokeOnCancellation { call.cancel() }
            try {
                sessionStore.withRequestSession(session) {
                    if (!continuation.isActive) throw CancellationException("请求已取消")
                    call.enqueue(object : Callback {
                        override fun onResponse(call: Call, response: Response) {
                            try {
                                val result = response.use {
                                    if (!continuation.isActive) return
                                    val streaming = onAssistantDelta != null && response.isSuccessful &&
                                        response.header("Content-Type")?.startsWith("text/event-stream") == true
                                    val raw = if (streaming) "" else response.body?.string().orEmpty()
                                    val (json, array) = if (response.isSuccessful) {
                                        if (streaming) {
                                            val onDelta = requireNotNull(onAssistantDelta)
                                            readAssistantEvents(response) { text ->
                                                sessionStore.withRequestSession(session) {
                                                    if (continuation.isActive) onDelta(text)
                                                }
                                            } to JSONArray()
                                        } else if (response.code in setOf(204, 205) && raw.isBlank()) JSONObject() to JSONArray()
                                        else decodePlatformJson(raw)
                                    } else {
                                        runCatching { decodePlatformJson(raw) }.getOrElse { JSONObject() to JSONArray() }
                                    }
                                    sessionStore.withRequestSession(session) {
                                        if (!continuation.isActive) throw CancellationException("请求已取消")
                                        if (!response.isSuccessful) {
                                            val code = json.optString("code", "HTTP_ERROR")
                                            var endedGeneration: Long? = null
                                            if (session != null && shouldInvalidatePlatformSession(response.code, code)) {
                                                endedGeneration = sessionStore.clearRequestSession(session)
                                                batch?.endedGeneration = endedGeneration
                                            }
                                            val apiError = ApiException(
                                                json.optString("message", json.optString("error", "请求失败（HTTP ${response.code}）")),
                                                response.code, code, json.optJSONObject("details"),
                                            )
                                            if (isRetryableStatus(response.code)) {
                                                return@withRequestSession AttemptResult.RetryableHttpError(
                                                    error = apiError,
                                                    retryAfterHeader = response.header("Retry-After"),
                                                )
                                            }
                                            throw apiError
                                        }
                                        if (session != null) sessionStore.markUsed()
                                        if (cacheable) snapshotStore.write(path, raw, scope = session?.accountScope)
                                        val setCookie = response.headers.values("Set-Cookie")
                                            .map { it.substringBefore(';').trim() }
                                            .firstOrNull { it.startsWith("__Host-my_platform_session=") || it.startsWith("my_platform_session=") }
                                        AttemptResult.Success(
                                            ExecutionOutcome(PlatformResponse(json, array, setCookie)),
                                        )
                                    }
                                }
                                if (continuation.isActive) continuation.resume(result)
                            } catch (error: Exception) {
                                if (!continuation.isActive) return
                                when {
                                    error is IOException && !call.isCanceled() ->
                                        continuation.resume(AttemptResult.NetworkFailure(error))
                                    else -> continuation.resumeWithException(error)
                                }
                            }
                        }

                        override fun onFailure(call: Call, e: IOException) {
                            if (!continuation.isActive) return
                            if (call.isCanceled()) {
                                continuation.resumeWithException(CancellationException("请求已取消", e))
                            } else {
                                continuation.resume(AttemptResult.NetworkFailure(e))
                            }
                        }
                    })
                }
            } catch (error: CancellationException) {
                continuation.cancel(error)
            }
        }
    }

    private class ExecutionOutcome(
        val response: PlatformResponse,
        val cachedAtMillis: Long? = null,
        val endedGeneration: Long? = null,
    )

    private sealed interface AttemptResult {
        class Success(val outcome: ExecutionOutcome) : AttemptResult
        class RetryableHttpError(val error: ApiException, val retryAfterHeader: String?) : AttemptResult
        class NetworkFailure(val error: IOException) : AttemptResult
    }

    private class InFlightGet(val deferred: Deferred<ExecutionOutcome>) {
        private val waiters = AtomicInteger(1)

        fun tryAcquire(): Boolean {
            while (true) {
                val current = waiters.get()
                if (current <= 0 || !deferred.isActive) return false
                if (waiters.compareAndSet(current, current + 1)) return true
            }
        }

        fun releaseAndCheckEmpty(): Boolean = waiters.decrementAndGet() <= 0
    }

    private fun readAssistantEvents(response: Response, onDelta: (String) -> Unit): JSONObject {
        val source = response.body?.source()
        var type = ""
        val data = StringBuilder()
        while (source != null) {
            val line = source.readUtf8Line() ?: break
            when {
                line.startsWith("event:") -> type = line.substringAfter(':').trim()
                line.startsWith("data:") -> {
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(line.substringAfter(':').trimStart())
                }
                line.isEmpty() -> {
                    if (data.isNotEmpty()) {
                        val payload = decodePlatformJson(data.toString()).first
                        when (type) {
                            "delta" -> onDelta(payload.optString("text"))
                            "result" -> return payload
                            "error" -> throw ApiException(
                                payload.optString("message", "AI 助手响应中断，请重试。"),
                                payload.optInt("status", 502),
                                payload.optString("code", "AI_UPSTREAM_ERROR"),
                            )
                        }
                    }
                    type = ""
                    data.clear()
                }
            }
        }
        throw ApiException("AI 助手响应中断，请重试。", 502, "AI_UPSTREAM_ERROR")
    }

    private class RequestBatch(val session: SessionRequest, val allowCache: Boolean, val cacheOnly: Boolean = false) :
        AbstractCoroutineContextElement(Key) {
        @Volatile var endedGeneration: Long? = null
        @Volatile var cachedAtMillis: Long? = null
            private set

        @Synchronized fun recordCache(savedAtMillis: Long) {
            cachedAtMillis = minOf(cachedAtMillis ?: savedAtMillis, savedAtMillis)
        }

        companion object Key : CoroutineContext.Key<RequestBatch>
    }

    private companion object {
        const val MAX_IDEMPOTENT_RETRIES = 2
        val refreshMutex = Mutex()
        val CACHEABLE_PATHS = setOf(
            "/api/auth/status", "/api/operations/overview", "/api/incidents?limit=100", "/api/tasks?limit=100",
            "/api/external-apps", "/apps/core/api/todos", CAMPUS_TIMETABLE_PATH,
            "/apps/core/api/resources/expiry-summary", "/apps/iot/api/status", "/apps/iot/api/devices",
            "/apps/iot/api/automations/scenes", "/apps/iot/api/automations/rules", "/apps/iot/api/automations/runs?limit=20",
        )
    }
}
