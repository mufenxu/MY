package cn.pxyb.mycontrol.ui.feature.assistant

/** 根据当前时段与工作台数据生成助手的快捷入口与问候语，避免固定指令与真实状态脱节。 */
internal fun buildAssistantQuickCommands(
    hour: Int,
    pendingTodoCount: Int,
    unreadAlertCount: Int,
    activeIncidentCount: Int,
): List<String> = buildList {
    add(if (hour in 5..17) "今天怎么安排？" else "明天的日程怎么安排？")
    add("下一节课在哪？")
    if (pendingTodoCount > 0) add("还有哪些待办？") else add("今天有哪些安排？")
    if (unreadAlertCount > 0) add("汇总未读告警")
    if (activeIncidentCount > 0) add("现在有哪些故障？")
    add("备份和资源到期情况")
}.distinct().take(5)

internal fun buildAssistantGreeting(hour: Int, pendingTodoCount: Int, unreadAlertCount: Int, activeIncidentCount: Int): String {
    val period = when (hour) {
        in 5..10 -> "早上好"
        in 11..13 -> "中午好"
        in 14..17 -> "下午好"
        in 18..22 -> "晚上好"
        else -> "夜深了"
    }
    val facts = buildList {
        if (pendingTodoCount > 0) add("$pendingTodoCount 项待办")
        if (unreadAlertCount > 0) add("$unreadAlertCount 条未读通知")
        if (activeIncidentCount > 0) add("$activeIncidentCount 个未恢复事件")
    }
    return if (facts.isEmpty()) "$period，今天安排平稳，可以直接提问或点下方快捷指令。"
    else "$period，当前有${facts.joinToString("、")}，可以直接提问或点下方快捷指令。"
}
