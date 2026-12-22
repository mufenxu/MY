package cn.pxyb.mycontrol.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import cn.pxyb.mycontrol.DeepLinks
import cn.pxyb.mycontrol.R
import cn.pxyb.mycontrol.data.PersonalWorkspaceStore
import cn.pxyb.mycontrol.data.SessionStore
import cn.pxyb.mycontrol.data.TodoTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 今日待办桌面组件：读取当前账号的本地待办快照，展示未完成项与截止时间。
 *
 * 待办保存在账号隔离的加密存储里，因此组件在 IO 协程中按当前账号读取，
 * 点击整块组件打开待办列表；App 内待办变化时由 AppViewModel 触发刷新。
 */
class TodoWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, widgetIds: IntArray) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val ids = widgetIds.copyOf()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val views = buildViews(appContext)
                ids.forEach { manager.updateAppWidget(it, views) }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val MAX_ROWS = 5
        private val dueTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val dueDateFormatter = DateTimeFormatter.ofPattern("M月d日")
        private val rowIds = intArrayOf(
            R.id.widget_todo_row_1,
            R.id.widget_todo_row_2,
            R.id.widget_todo_row_3,
            R.id.widget_todo_row_4,
            R.id.widget_todo_row_5,
        )
        private val titleIds = intArrayOf(
            R.id.widget_todo_title_1,
            R.id.widget_todo_title_2,
            R.id.widget_todo_title_3,
            R.id.widget_todo_title_4,
            R.id.widget_todo_title_5,
        )
        private val dueIds = intArrayOf(
            R.id.widget_todo_due_1,
            R.id.widget_todo_due_2,
            R.id.widget_todo_due_3,
            R.id.widget_todo_due_4,
            R.id.widget_todo_due_5,
        )

        fun refresh(context: Context) {
            val appContext = context.applicationContext
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                updateAll(appContext)
            }
        }

        /** 待办组件没有独立快照，清理时按当前（可能已退出的）账号状态重绘即可。 */
        fun clear(context: Context) = refresh(context)

        private fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, TodoWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val views = buildViews(context)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        internal fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_todo_list)
            val username = runCatching { SessionStore(context).readActiveUsername() }.getOrNull()
            if (username.isNullOrBlank()) {
                showPlaceholder(context, views, context.getString(R.string.todo_widget_not_signed_in))
                return views
            }
            val tasks = runCatching {
                PersonalWorkspaceStore(context).apply { setAccount(username) }
                    .readTodoSnapshot()
                    .tasks
                    .filter { !it.completed }
                    .sortedWith(
                        compareBy<TodoTask> { it.dueAt == null }
                            .thenBy { it.dueAt ?: Long.MAX_VALUE }
                            .thenBy { if (it.priority == "high") 0 else 1 },
                    )
            }.getOrNull()
            if (tasks == null) {
                showPlaceholder(context, views, context.getString(R.string.todo_widget_empty))
                return views
            }
            if (tasks.isEmpty()) {
                showPlaceholder(context, views, context.getString(R.string.todo_widget_empty))
                return views
            }

            views.setTextViewText(R.id.widget_todo_count, context.getString(R.string.todo_widget_count, tasks.size))
            val visible = tasks.take(MAX_ROWS)
            visible.forEachIndexed { index, task ->
                views.setViewVisibility(rowIds[index], View.VISIBLE)
                views.setTextViewText(titleIds[index], task.title)
                val due = formatDue(task.dueAt)
                views.setTextViewText(dueIds[index], due)
                views.setViewVisibility(dueIds[index], if (due.isEmpty()) View.GONE else View.VISIBLE)
            }
            for (index in visible.size until MAX_ROWS) {
                views.setViewVisibility(rowIds[index], View.GONE)
            }
            val footer = if (tasks.size > visible.size) {
                context.getString(R.string.todo_widget_more, tasks.size - visible.size)
            } else {
                context.getString(R.string.todo_widget_open_app)
            }
            views.setTextViewText(R.id.widget_todo_footer, footer)
            views.setViewVisibility(R.id.widget_todo_footer, View.VISIBLE)
            views.setViewVisibility(R.id.widget_todo_empty, View.GONE)
            bindOpenIntent(context, views)
            return views
        }

        private fun showPlaceholder(context: Context, views: RemoteViews, message: String) {
            views.setTextViewText(R.id.widget_todo_count, "")
            views.setTextViewText(R.id.widget_todo_empty, message)
            views.setViewVisibility(R.id.widget_todo_empty, View.VISIBLE)
            views.setViewVisibility(R.id.widget_todo_footer, View.GONE)
            for (row in rowIds) views.setViewVisibility(row, View.GONE)
            bindOpenIntent(context, views)
        }

        private fun bindOpenIntent(context: Context, views: RemoteViews) {
            val intent = DeepLinks.openIntent(context, destination = "todos")
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_todo_root, pendingIntent)
        }

        internal fun formatDue(dueAt: Long?, now: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
            if (dueAt == null) return ""
            val due = Instant.ofEpochMilli(dueAt).atZone(zone)
            val date = due.toLocalDate()
            return when (date) {
                now -> "今天 ${due.format(dueTimeFormatter)}"
                now.plusDays(1) -> "明天 ${due.format(dueTimeFormatter)}"
                else -> "${due.format(dueDateFormatter)} ${due.format(dueTimeFormatter)}"
            }
        }
    }
}
