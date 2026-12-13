package cn.pxyb.mycontrol.data

import java.io.IOException
import kotlinx.coroutines.CancellationException

internal const val CAMPUS_API_PATH = "/apps/campus/api"
internal const val CAMPUS_TIMETABLE_PATH = "$CAMPUS_API_PATH/academic/timetable"
internal const val CAMPUS_GPA_PATH = "$CAMPUS_API_PATH/academic/gpa"
internal const val CAMPUS_FREE_CLASSROOMS_PATH = "$CAMPUS_API_PATH/academic/free-classrooms"
internal const val CAMPUS_ACADEMIC_INTEGRATIONS_PATH = "$CAMPUS_API_PATH/academic/integrations"
internal const val CAMPUS_ACADEMIC_REMINDER_PATH = "$CAMPUS_API_PATH/academic/reminder"
internal const val CAMPUS_SUMMARY_PATH = "$CAMPUS_API_PATH/campus/summary"
internal const val CAMPUS_IDENTITY_CARD_CODE_PATH = "$CAMPUS_API_PATH/identity-card/code"
internal const val CAMPUS_WATER_PATH = "$CAMPUS_API_PATH/campus/water"
internal const val CAMPUS_RECHARGE_LINK_PATH = "$CAMPUS_API_PATH/campus/recharge-link"
internal const val CAMPUS_WATER_VALVE_PATH = "$CAMPUS_API_PATH/campus/water-valve"
internal const val CAMPUS_WATER_VALVE_BIND_PATH = "$CAMPUS_WATER_VALVE_PATH/bind"
internal const val CAMPUS_WATER_VALVE_OPEN_PATH = "$CAMPUS_WATER_VALVE_PATH/open"
internal const val CAMPUS_WATER_VALVE_CLOSE_PATH = "$CAMPUS_WATER_VALVE_PATH/close"
internal const val CAMPUS_WATER_VALVE_UNBIND_PATH = "$CAMPUS_WATER_VALVE_PATH/unbind"
internal const val CAMPUS_WATER_VALVE_REORDER_PATH = "$CAMPUS_WATER_VALVE_PATH/reorder"
internal const val CAMPUS_ENERGY_SUMMARY_PATH = "$CAMPUS_API_PATH/energy/summary"
internal const val CAMPUS_LIBROOM_SPACES_PATH = "$CAMPUS_API_PATH/campus/libroom/spaces"
internal const val CAMPUS_LIBROOM_RULES_PATH = "$CAMPUS_API_PATH/campus/libroom/rules"
internal const val CAMPUS_LIBROOM_AVAILABILITY_PATH = "$CAMPUS_API_PATH/campus/libroom/availability"
internal const val CAMPUS_LIBROOM_RESERVATIONS_PATH = "$CAMPUS_API_PATH/campus/libroom/reservations"
internal const val CAMPUS_LIBROOM_AUTO_RESERVATIONS_PATH = "$CAMPUS_API_PATH/campus/libroom/auto-reservations"
internal const val CAMPUS_LIBROOM_OFFICIAL_WEBVIEW_LOGIN_PATH = "$CAMPUS_API_PATH/campus/libroom/official-webview-login"
internal const val CAMPUS_LIBRARY_SEAT_OVERVIEW_PATH = "$CAMPUS_API_PATH/campus/library-seat/overview"
internal const val CAMPUS_LIBRARY_SEAT_AREAS_PATH = "$CAMPUS_API_PATH/campus/library-seat/areas"
internal const val CAMPUS_LIBRARY_SEAT_SEATS_PATH = "$CAMPUS_API_PATH/campus/library-seat/seats"
internal const val CAMPUS_LIBRARY_SEAT_RESERVATIONS_PATH = "$CAMPUS_API_PATH/campus/library-seat/reservations"
internal const val CAMPUS_LIBRARY_SEAT_RESERVATIONS_HISTORY_PATH = "$CAMPUS_API_PATH/campus/library-seat/reservations/history"
internal const val CAMPUS_LIBRARY_SEAT_OFFICIAL_WEBVIEW_LOGIN_PATH = "$CAMPUS_API_PATH/campus/library-seat/official-webview-login"
internal const val CAMPUS_LIBRARY_SEAT_WAITLISTS_PATH = "$CAMPUS_API_PATH/campus/library-seat/waitlists"
internal const val CAMPUS_LIBRARY_SEAT_CURRENT_USE_PATH = "$CAMPUS_API_PATH/campus/library-seat/current-use"
internal const val CAMPUS_LIBRARY_SEAT_CURRENT_USE_CHECK_IN_PATH = "$CAMPUS_LIBRARY_SEAT_CURRENT_USE_PATH/check-in"
internal const val CAMPUS_LIBRARY_SEAT_CURRENT_USE_LEAVE_PATH = "$CAMPUS_LIBRARY_SEAT_CURRENT_USE_PATH/leave"
internal const val CAMPUS_LIBRARY_SEAT_CURRENT_USE_STOP_PATH = "$CAMPUS_LIBRARY_SEAT_CURRENT_USE_PATH/stop"
internal const val CAMPUS_LIBRARY_SEAT_TIMELINE_PATH = "$CAMPUS_API_PATH/campus/library-seat/timeline"
internal const val CAMPUS_LIBRARY_SEAT_BREACHES_PATH = "$CAMPUS_API_PATH/campus/library-seat/breaches"
internal const val CAMPUS_LIBRARY_SEAT_DOOR_LOGS_PATH = "$CAMPUS_API_PATH/campus/library-seat/door-logs"

/** 学校账号「手机号 + 短信验证码」登录通道。 */
internal const val CAMPUS_SMS_SEND_PATH = "$CAMPUS_API_PATH/auth/login/sms/send"
internal const val CAMPUS_SMS_VERIFY_PATH = "$CAMPUS_API_PATH/auth/login/sms/verify"

/**
 * 学校账号（统一身份认证）失效的服务端语义 code。
 *
 * 由 campus-service 在响应出口归一：教务、能耗、用户中心、研讨间、座位预约等
 * 各连接器抛出的 401 文案不同，但都表示「只有用户重新登录学校账号才能恢复」。
 */
internal const val SCHOOL_ACCOUNT_REQUIRED = "SCHOOL_ACCOUNT_REQUIRED"

internal fun shouldInvalidatePlatformSession(status: Int, code: String): Boolean =
    status == 401 && code in setOf(
        "UNAUTHORIZED",
        "PLATFORM_SESSION_REQUIRED",
        "ACCOUNT_DISABLED",
        "SESSION_REFRESH_INVALID",
        "DEVICE_BINDING_REQUIRED",
        "DEVICE_KEY_UNAVAILABLE",
        "DEVICE_RISK_DETECTED",
    )

/**
 * 刷新访问令牌失败后，是否应当放弃本地会话。
 *
 * 只有两类情况才清除：服务端明确判定会话失效（与 [shouldInvalidatePlatformSession] 同一组语义 code），
 * 或失败出在本机、这份凭据已无法继续使用（响应结构不符、新凭据无法保存）。
 * 断网、超时、网关重启时的 5xx、限流和协程取消都只是暂时的：保留凭据，下一次请求再刷新。
 * 若响应丢失而服务端其实已经换发，下一次刷新会被服务端识别为重用并返回 401，届时再清除。
 */
internal fun refreshFailureEndsSession(error: Throwable): Boolean = when (error) {
    is CancellationException, is IOException -> false
    is ApiException -> shouldInvalidatePlatformSession(error.status, error.code)
    else -> true
}

/**
 * 学校账号失效：应弹出短信登录弹窗，**不能**清掉平台会话。
 *
 * 两者必须分开：平台会话失效要回到登录页，学校账号失效只是校园数据取不到，
 * 应用其余功能仍然可用。把它并入 [shouldInvalidatePlatformSession] 会让用户
 * 在校园会话过期时被整个踢出应用。
 */
internal fun isSchoolAccountRequired(status: Int, code: String): Boolean =
    status == 401 && code == SCHOOL_ACCOUNT_REQUIRED

/** 仅幂等读取方法允许弱网自动重试，避免 POST/PUT/DELETE 重复提交产生副作用。 */
internal fun isRetryableMethod(method: String): Boolean =
    method.equals("GET", ignoreCase = true) || method.equals("HEAD", ignoreCase = true)

/** 仅限流或上游瞬时不可用状态码触发受控重试。 */
internal fun isRetryableStatus(status: Int): Boolean =
    status == 429 || status == 502 || status == 503 || status == 504

/** TLS/证书校验失败属于环境或安全问题，重试无意义；其余 IO 异常允许幂等重试。 */
internal fun isRetryableIoException(error: IOException): Boolean =
    error !is javax.net.ssl.SSLException

/**
 * 计算幂等重试等待时长（毫秒）。
 * 优先尊重数字秒级 Retry-After（封顶 5 秒防阻塞交互），否则按 350ms / 900ms 指数退避。
 */
internal fun computeRetryDelayMillis(attempt: Int, retryAfterHeader: String? = null): Long {
    val parsedSeconds = retryAfterHeader?.trim()?.toLongOrNull()
    if (parsedSeconds != null && parsedSeconds > 0L) {
        return (parsedSeconds * 1_000L).coerceIn(250L, 5_000L)
    }
    return when {
        attempt <= 0 -> 350L
        attempt == 1 -> 900L
        else -> 1_800L
    }
}

/** 将底层网络异常归类为用户可理解的中文提示。 */
internal fun describeNetworkError(error: IOException): String = when (error) {
    is javax.net.ssl.SSLException -> "安全连接验证失败，请检查设备时间或网络环境。"
    is java.net.UnknownHostException -> "无法解析服务器地址，请检查网络连接。"
    is java.net.ConnectException -> "无法连接到服务器，请检查网络或稍后重试。"
    is java.io.InterruptedIOException -> "请求超时，当前网络较慢，请稍后重试。"
    else -> "网络连接失败，请检查网络后重试。"
}
