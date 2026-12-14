package cn.pxyb.mycontrol.ui.feature.operations

import cn.pxyb.mycontrol.data.OverviewData
import cn.pxyb.mycontrol.data.ServiceInfo

/**
 * 计算受监控服务的健康比例（0f..1f）。
 * 未监控服务不计入分母；无受监控服务或数据尚未就绪时返回 0f。
 */
internal fun computeOperationsHealthRate(overview: OverviewData?): Float {
    val monitored = overview?.services.orEmpty().filter { it.state != "unmonitored" }
    if (monitored.isEmpty()) return 0f
    val healthy = overview?.healthyCount?.coerceIn(0, monitored.size)
        ?: monitored.count { it.state == "healthy" }
    return (healthy.toFloat() / monitored.size.toFloat()).coerceIn(0f, 1f)
}

/**
 * 为状态页总览挑选精选服务：
 * - 所有非健康且处于监控中的异常服务都会优先保留，不因上限截断而遗漏告警；
 * - 若异常服务少于 [limit]，则按原顺序补足健康/其他服务直到 [limit]。
 */
internal fun selectOperationsPreviewServices(
    services: List<ServiceInfo>,
    limit: Int,
): List<ServiceInfo> {
    if (services.isEmpty() || limit <= 0) return emptyList()
    val sorted = services.sortedWith(
        compareBy<ServiceInfo> {
            when (it.state) {
                "healthy" -> 1
                "unmonitored" -> 2
                else -> 0
            }
        }.thenBy { it.name },
    )
    val issues = sorted.filter { it.state != "healthy" && it.state != "unmonitored" }
    if (issues.size >= limit) return issues
    val issueIds = issues.mapTo(HashSet()) { it.id }
    val remainder = sorted.filter { it.id !in issueIds }.take(limit - issues.size)
    return issues + remainder
}
