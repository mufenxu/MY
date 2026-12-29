package cn.pxyb.mycontrol.ui.feature.assistant

import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.data.AssistantActionItem
import cn.pxyb.mycontrol.data.AssistantSuggestion
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantUpgradesTest {
    @Test
    fun `quick commands and greeting follow current time and inbox state`() {
        val morning = buildAssistantQuickCommands(hour = 8, pendingTodoCount = 2, unreadAlertCount = 1, activeIncidentCount = 1)
        assertTrue("今天怎么安排？" in morning)
        assertTrue("汇总未读告警" in morning)
        assertTrue("现在有哪些故障？" in morning)
        assertTrue(morning.size <= 5)

        val evening = buildAssistantQuickCommands(hour = 22, pendingTodoCount = 0, unreadAlertCount = 0, activeIncidentCount = 0)
        assertEquals("明天的日程怎么安排？", evening.first())
        assertTrue("今天有哪些安排？" in evening)

        assertEquals("早上好，今天安排平稳，可以直接提问或点下方快捷指令。", buildAssistantGreeting(8, 0, 0, 0))
        assertEquals("下午好，当前有2 项待办、1 条未读通知，可以直接提问或点下方快捷指令。", buildAssistantGreeting(15, 2, 1, 0))
    }

    @Test
    fun `markdown parser handles headings lists code fences and inline tokens`() {
        val blocks = parseAssistantMarkdown(
            """
            ## 今日安排
            - **交实验报告**：截止 18:00
            1. 查看 `课表`
            > 引用说明

            ```
            print("hi")
            ```
            """.trimIndent(),
        )
        assertEquals(5, blocks.size)
        assertEquals(AssistantMarkdownBlock.Heading("今日安排"), blocks[0])
        assertEquals(AssistantMarkdownBlock.Bullet("•", "**交实验报告**：截止 18:00"), blocks[1])
        assertEquals(AssistantMarkdownBlock.Bullet("1.", "查看 `课表`"), blocks[2])
        assertEquals(AssistantMarkdownBlock.Paragraph("引用说明"), blocks[3])
        assertEquals(AssistantMarkdownBlock.Code("print(\"hi\")"), blocks[4])

        val tokens = parseAssistantInline("看 [文档](https://example.com) 和 `code` 与 **粗体**")
        assertTrue(tokens.any { it is AssistantInlineToken.Link && it.url == "https://example.com" })
        assertTrue(tokens.any { it is AssistantInlineToken.Code && it.text == "code" })
        assertTrue(tokens.any { it is AssistantInlineToken.Bold && it.text == "粗体" })
    }

    @Test
    fun `history round trip keeps messages suggestions sources and action receipts`() {
        val messages = listOf(
            AssistantChatMessageUi(id = "u1", role = "user", content = "帮我记个待办：交实验报告"),
            AssistantChatMessageUi(
                id = "a1",
                role = "assistant",
                content = "已生成待办建议。",
                suggestions = listOf(AssistantSuggestion("今日", "today")),
                actions = listOf(
                    AssistantActionUi(
                        id = "act1",
                        action = AssistantActionItem("create_todo", "交实验报告"),
                        status = AssistantActionStatus.PendingSync,
                        result = "已保存到本机，等待待办同步。",
                        editedTitle = "交实验报告（物理）",
                        targetId = "todo-1",
                    ),
                ),
                sources = listOf(AssistantSourceUi("待办", "todos", "工作台数据", "11-02 10:00", "交实验报告")),
            ),
        )
        val record = AssistantConversationRecord(
            id = "c1",
            title = assistantConversationTitle(messages),
            updatedAtMillis = 123L,
            messages = messages,
        )
        val decoded = decodeAssistantHistory(encodeAssistantHistory(listOf(record))).single()
        assertEquals("c1", decoded.id)
        assertEquals("帮我记个待办：交实验报告", decoded.title)
        assertEquals(2, decoded.messages.size)
        val assistant = decoded.messages[1]
        assertEquals("a1", assistant.id)
        assertEquals("今日", assistant.suggestions.single().title)
        assertEquals(AssistantActionStatus.PendingSync, assistant.actions.single().status)
        assertEquals("交实验报告（物理）", assistant.actions.single().editedTitle)
        assertEquals("todo-1", assistant.actions.single().targetId)
        assertEquals("待办", assistant.sources.single().title)
        assertEquals("已生成待办建议。", assistantConversationPreview(decoded.messages))
    }

    @Test
    fun `assistant errors map new upstream codes to clear guidance`() {
        assertEquals("AI 助手配置的模型不可用，请联系管理员检查模型名称。", mapAssistantError(ApiException("x", 502, "AI_MODEL_NOT_FOUND")))
        assertEquals("AI 助手上游凭证无效，请联系管理员检查接口密钥。", mapAssistantError(ApiException("x", 503, "AI_AUTH_FAILED")))
        assertEquals("AI 模型当前请求较多，请稍后再试。", mapAssistantError(ApiException("x", 429, "AI_UPSTREAM_RATE_LIMITED")))
        assertEquals("AI 助手响应超时，请稍后再试。", mapAssistantError(ApiException("x", 504, "AI_TIMEOUT")))
        assertEquals("连接超时", mapAssistantError(IOException("连接超时")))
    }
}
